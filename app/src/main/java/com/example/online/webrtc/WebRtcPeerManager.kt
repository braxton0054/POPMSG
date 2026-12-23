package com.example.online.webrtc

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Base64
import com.example.online.crypto.OnlineCrypto
import com.example.online.data.OnlineCallConnectionState
import com.example.online.data.PeerConnectionStatus
import com.example.online.util.OnlineFileHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.SecretKey

interface PeerDataCallback {
    fun onPeerStatusChanged(peerUserId: String, status: PeerConnectionStatus)
    fun onTextReceived(
        peerUserId: String,
        messageId: String,
        text: String,
        timestamp: Long,
        replyToMessageId: String? = null,
        replyToPreview: String? = null,
        expiresAtMs: Long? = null
    )
    fun onDisappearTimerChanged(peerUserId: String, seconds: Int) {}
    fun onMessageAckReceived(peerUserId: String, messageId: String)
    fun onIncomingFileStarted(
        peerUserId: String,
        fileId: String,
        messageId: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        expectedSha256: String
    )
    fun onFileProgress(
        peerUserId: String,
        fileId: String,
        messageId: String,
        fileName: String,
        bytesTransferred: Long,
        totalBytes: Long,
        isIncoming: Boolean
    )
    fun onIncomingFileCompleted(
        peerUserId: String,
        fileId: String,
        messageId: String,
        localPath: String
    )
    fun onFileCancelled(peerUserId: String, fileId: String, messageId: String, byPeer: Boolean)
    fun onFileFailed(peerUserId: String, fileId: String, messageId: String, error: String)
    fun onFileAckReceived(peerUserId: String, fileId: String, messageId: String)
    fun onPeerPublicKeyUpdated(peerUserId: String, publicKeyB64: String)
    fun onVoiceCallConnected(callId: String, peerUserId: String) {}
    fun onVoiceCallConnectionStateChanged(
        callId: String,
        peerUserId: String,
        state: OnlineCallConnectionState,
        error: String? = null
    ) {}
    fun onVoiceCallDisconnected(callId: String, peerUserId: String, reason: String) {}
}

/**
 * Direct device-to-device WebRTC DataChannel manager (STUN only, no TURN relays).
 * All chat messages and file chunks are encrypted end-to-end (ECDH P-256 -> HKDF -> AES-256-GCM)
 * BEFORE leaving the DataChannel.
 */
class WebRtcPeerManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val crypto: OnlineCrypto,
    private val signalingClient: WebRtcSignalingClient? = null,
    private val callback: PeerDataCallback
) {
    companion object {
        private const val DATA_CHANNEL_LABEL = "popmsg-e2ee-v1"
        private const val MAX_BUFFERED_AMOUNT = 1024 * 1024L // 1 MB backpressure cap
        private const val ICE_GATHER_TIMEOUT_MS = 3500L
    }

    private val turnCredentialProvider = TurnCredentialProvider()

    private suspend fun loadIceServers(): List<PeerConnection.IceServer> {
        val idToken = runCatching {
            Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
        }.getOrNull()
        return turnCredentialProvider.getWebRtcIceServers(idToken)
    }

    private val peerStatusesMap = MutableStateFlow<Map<String, PeerConnectionStatus>>(emptyMap())
    val peerStatuses: StateFlow<Map<String, PeerConnectionStatus>> = peerStatusesMap.asStateFlow()

    @Volatile
    private var localUserId: String? = null
    @Volatile
    private var localPublicKeyB64: String? = null

    private var factory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private val factoryLock = Any()

    private class CallRtcSession(
        val callId: String,
        val peerUserId: String,
        var connection: PeerConnection? = null,
        var audioSource: AudioSource? = null,
        var localAudioTrack: AudioTrack? = null,
        val pendingRemoteIce: MutableList<IcePayload> = mutableListOf(),
        var remoteDescSet: Boolean = false
    )

    @Volatile
    private var activeCallSession: CallRtcSession? = null
    private var savedAudioMode: Int? = null
    private val callRecorder = CallAudioRecorder(context)

    @Volatile
    private var lastAutoSavedRecording: File? = null

    private class PeerSession(
        val peerUserId: String,
        var peerPublicKeyB64: String,
        var connection: PeerConnection? = null,
        var dataChannel: DataChannel? = null,
        var sessionKey: SecretKey? = null,
        val gatheredIce: MutableList<IcePayload> = mutableListOf(),
        val iceGatherDone: CompletableDeferred<Unit> = CompletableDeferred(),
        val pendingRemoteIce: MutableList<IcePayload> = mutableListOf(),
        var remoteDescSet: Boolean = false
    )

    private class IncomingFileState(
        val fileId: String,
        val messageId: String,
        val fileName: String,
        val totalBytes: Long,
        val expectedSha256: String,
        val targetFile: File,
        val output: FileOutputStream,
        val digest: MessageDigest,
        var receivedBytes: Long = 0L
    )

    private val sessions = ConcurrentHashMap<String, PeerSession>()
    private val incomingFiles = ConcurrentHashMap<String, IncomingFileState>()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()

    fun configureLocalIdentity(userId: String, publicKeyB64: String) {
        localUserId = userId
        localPublicKeyB64 = publicKeyB64
    }

    fun getStatus(peerUserId: String): PeerConnectionStatus =
        peerStatusesMap.value[peerUserId] ?: PeerConnectionStatus.OFFLINE

    private fun setStatus(peerUserId: String, status: PeerConnectionStatus) {
        peerStatusesMap.value = peerStatusesMap.value.toMutableMap().apply { put(peerUserId, status) }
        callback.onPeerStatusChanged(peerUserId, status)
    }

    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        synchronized(factoryLock) {
            factory?.let { return it }
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
            val adm = JavaAudioDeviceModule.builder(context.applicationContext)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .setSamplesReadyCallback { samples ->
                    if (callRecorder.isRecording) {
                        callRecorder.writePcmFrame(
                            samples = samples.data,
                            frameSampleRate = samples.sampleRate,
                            frameChannelCount = samples.channelCount
                        )
                    }
                }
                .createAudioDeviceModule()
            audioDeviceModule = adm
            return PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
                .createPeerConnectionFactory()
                .also { factory = it }
        }
    }

    private fun getOrCreateSession(peerUserId: String, peerPublicKeyB64: String): PeerSession {
        val existing = sessions[peerUserId]
        if (existing != null) {
            if (peerPublicKeyB64.isNotBlank() && existing.peerPublicKeyB64 != peerPublicKeyB64) {
                existing.peerPublicKeyB64 = peerPublicKeyB64
                existing.sessionKey = null
            }
            return existing
        }
        return PeerSession(peerUserId, peerPublicKeyB64).also { sessions[peerUserId] = it }
    }

    private fun deriveKey(session: PeerSession): SecretKey {
        session.sessionKey?.let { return it }
        val localUid = localUserId ?: throw IllegalStateException("Not logged in")
        require(session.peerPublicKeyB64.isNotBlank()) { "Peer public key missing" }
        return crypto.deriveSessionKey(localUid, session.peerUserId, session.peerPublicKeyB64)
            .also { session.sessionKey = it }
    }

    private fun createPeerConnection(
        session: PeerSession,
        iceServers: List<PeerConnection.IceServer>
    ): PeerConnection {
        session.connection?.close()
        session.gatheredIce.clear()
        session.remoteDescSet = false

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = ensureFactory().createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                when (state) {
                    PeerConnection.IceConnectionState.CHECKING ->
                        setStatus(session.peerUserId, PeerConnectionStatus.CONNECTING)
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        if (session.dataChannel?.state() == DataChannel.State.OPEN) {
                            setStatus(session.peerUserId, PeerConnectionStatus.CONNECTED_P2P)
                        }
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED ->
                        setStatus(session.peerUserId, PeerConnectionStatus.CONNECTING)
                    PeerConnection.IceConnectionState.FAILED ->
                        setStatus(session.peerUserId, PeerConnectionStatus.UNREACHABLE_NAT)
                    PeerConnection.IceConnectionState.CLOSED ->
                        setStatus(session.peerUserId, PeerConnectionStatus.OFFLINE)
                    else -> Unit
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                if (state == PeerConnection.IceGatheringState.COMPLETE && !session.iceGatherDone.isCompleted) {
                    session.iceGatherDone.complete(Unit)
                }
            }

            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate ?: return
                val payload = IcePayload(
                    sdpMid = candidate.sdpMid ?: "",
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp
                )
                session.gatheredIce.add(payload)
                if (signalingClient?.isConnected?.value == true) {
                    signalingClient.sendIceCandidate(session.peerUserId, payload)
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}

            override fun onDataChannel(channel: DataChannel?) {
                channel ?: return
                attachDataChannel(session, channel)
            }

            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {}
        }) ?: throw IllegalStateException("Unable to start direct connection")

        session.connection = pc
        return pc
    }

    private fun attachDataChannel(session: PeerSession, channel: DataChannel) {
        session.dataChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}

            override fun onStateChange() {
                when (channel.state()) {
                    DataChannel.State.OPEN -> {
                        setStatus(session.peerUserId, PeerConnectionStatus.CONNECTED_P2P)
                    }
                    DataChannel.State.CLOSED -> {
                        if (getStatus(session.peerUserId) == PeerConnectionStatus.CONNECTED_P2P) {
                            setStatus(session.peerUserId, PeerConnectionStatus.OFFLINE)
                        }
                    }
                    else -> Unit
                }
            }

            override fun onMessage(buffer: DataChannel.Buffer) {
                val data = ByteArray(buffer.data.remaining())
                buffer.data.get(data)
                scope.launch(Dispatchers.IO) {
                    handleIncomingEnvelope(session, String(data, StandardCharsets.UTF_8))
                }
            }
        })
    }

    /**
     * Initiates a direct P2P connection via the configured signaling WebSocket.
     */
    suspend fun initiateSignaledConnection(peerUserId: String, peerPublicKeyB64: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val client = signalingClient ?: throw IllegalStateException("Signaling client not configured")
                require(client.isConnected.value) {
                    "Connection service is unavailable. Try again or use Manual Pairing."
                }
                setStatus(peerUserId, PeerConnectionStatus.SIGNALING)
                val session = getOrCreateSession(peerUserId, peerPublicKeyB64)
                val pc = createPeerConnection(session, loadIceServers())
                val init = DataChannel.Init().apply { ordered = true }
                attachDataChannel(session, pc.createDataChannel(DATA_CHANNEL_LABEL, init))

                val offer = createOfferSuspend(pc)
                setLocalDescriptionSuspend(pc, offer)
                val pub = localPublicKeyB64.orEmpty()
                client.sendOffer(peerUserId, offer.description, pub)
                Unit
            }
        }

    /**
     * Zero-server manual pairing: creates a compressed Offer + ICE code to share out-of-band.
     */
    suspend fun createManualOffer(peerUserId: String, peerPublicKeyB64: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val localUid = localUserId ?: throw IllegalStateException("Sign in first")
                val localPub = localPublicKeyB64 ?: throw IllegalStateException("Identity key missing")
                setStatus(peerUserId, PeerConnectionStatus.SIGNALING)
                val freshSession = PeerSession(peerUserId, peerPublicKeyB64).also {
                    sessions[peerUserId]?.connection?.close()
                    sessions[peerUserId] = it
                }
                val pc = createPeerConnection(freshSession, loadIceServers())
                val init = DataChannel.Init().apply { ordered = true }
                attachDataChannel(freshSession, pc.createDataChannel(DATA_CHANNEL_LABEL, init))

                val offer = createOfferSuspend(pc)
                setLocalDescriptionSuspend(pc, offer)
                withTimeoutOrNull(ICE_GATHER_TIMEOUT_MS) { freshSession.iceGatherDone.await() }

                WebRtcSignalingClient.encodeManualPacket(
                    ManualSignalPacket(
                        type = "offer",
                        fromUserId = localUid,
                        fromPublicKeyB64 = localPub,
                        sdp = offer.description,
                        iceCandidates = freshSession.gatheredIce.toList()
                    )
                )
            }
        }

    /**
     * Zero-server manual pairing: accepts peer's Offer code and returns an Answer code.
     */
    suspend fun acceptManualOfferAndCreateAnswer(
        offerCode: String,
        expectedPeerUserId: String,
        peerPublicKeyFallback: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val localUid = localUserId ?: throw IllegalStateException("Sign in first")
            val localPub = localPublicKeyB64 ?: throw IllegalStateException("Identity key missing")
            val packet = WebRtcSignalingClient.decodeManualPacket(offerCode).getOrThrow()
            require(packet.type == "offer") { "Expected an Offer code, got ${packet.type}" }
            val peerId = packet.fromUserId.ifBlank { expectedPeerUserId }
            val pubKey = packet.fromPublicKeyB64.ifBlank { peerPublicKeyFallback }
            if (pubKey.isNotBlank()) callback.onPeerPublicKeyUpdated(peerId, pubKey)

            setStatus(peerId, PeerConnectionStatus.CONNECTING)
            val session = PeerSession(peerId, pubKey).also {
                sessions[peerId]?.connection?.close()
                sessions[peerId] = it
            }
            val pc = createPeerConnection(session, loadIceServers())
            setRemoteDescriptionSuspend(pc, SessionDescription(SessionDescription.Type.OFFER, packet.sdp))
            session.remoteDescSet = true
            packet.iceCandidates.forEach { ice ->
                pc.addIceCandidate(IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate))
            }
            val answer = createAnswerSuspend(pc)
            setLocalDescriptionSuspend(pc, answer)
            withTimeoutOrNull(ICE_GATHER_TIMEOUT_MS) { session.iceGatherDone.await() }

            WebRtcSignalingClient.encodeManualPacket(
                ManualSignalPacket(
                    type = "answer",
                    fromUserId = localUid,
                    fromPublicKeyB64 = localPub,
                    sdp = answer.description,
                    iceCandidates = session.gatheredIce.toList()
                )
            )
        }
    }

    /**
     * Zero-server manual pairing: applies peer's Answer code to complete the direct P2P handshake.
     */
    suspend fun applyManualAnswer(answerCode: String, expectedPeerUserId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val packet = WebRtcSignalingClient.decodeManualPacket(answerCode).getOrThrow()
                require(packet.type == "answer") { "Expected an Answer code, got ${packet.type}" }
                val peerId = packet.fromUserId.ifBlank { expectedPeerUserId }
                if (packet.fromPublicKeyB64.isNotBlank()) {
                    callback.onPeerPublicKeyUpdated(peerId, packet.fromPublicKeyB64)
                }
                val session = sessions[peerId] ?: throw IllegalStateException("Create an Offer code first")
                if (packet.fromPublicKeyB64.isNotBlank()) {
                    session.peerPublicKeyB64 = packet.fromPublicKeyB64
                    session.sessionKey = null
                }
                val pc = session.connection ?: throw IllegalStateException("PeerConnection missing")
                setStatus(peerId, PeerConnectionStatus.CONNECTING)
                setRemoteDescriptionSuspend(pc, SessionDescription(SessionDescription.Type.ANSWER, packet.sdp))
                session.remoteDescSet = true
                packet.iceCandidates.forEach { ice ->
                    pc.addIceCandidate(IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate))
                }
                Unit
            }
        }

    fun handleSignaledOffer(fromUserId: String, sdp: String, fromPublicKeyB64: String?) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (!fromPublicKeyB64.isNullOrBlank()) {
                    callback.onPeerPublicKeyUpdated(fromUserId, fromPublicKeyB64)
                }
                val session = getOrCreateSession(fromUserId, fromPublicKeyB64.orEmpty())
                val pc = createPeerConnection(session, loadIceServers())
                setStatus(fromUserId, PeerConnectionStatus.CONNECTING)
                setRemoteDescriptionSuspend(pc, SessionDescription(SessionDescription.Type.OFFER, sdp))
                session.remoteDescSet = true
                flushPendingRemoteIce(session)
                val answer = createAnswerSuspend(pc)
                setLocalDescriptionSuspend(pc, answer)
                signalingClient?.sendAnswer(fromUserId, answer.description, localPublicKeyB64.orEmpty())
            }.onFailure {
                setStatus(fromUserId, PeerConnectionStatus.FAILED)
            }
        }
    }

    fun handleSignaledAnswer(fromUserId: String, sdp: String, fromPublicKeyB64: String?) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (!fromPublicKeyB64.isNullOrBlank()) {
                    callback.onPeerPublicKeyUpdated(fromUserId, fromPublicKeyB64)
                }
                val session = sessions[fromUserId] ?: return@runCatching
                if (!fromPublicKeyB64.isNullOrBlank()) {
                    session.peerPublicKeyB64 = fromPublicKeyB64
                    session.sessionKey = null
                }
                val pc = session.connection ?: return@runCatching
                setRemoteDescriptionSuspend(pc, SessionDescription(SessionDescription.Type.ANSWER, sdp))
                session.remoteDescSet = true
                flushPendingRemoteIce(session)
            }.onFailure {
                setStatus(fromUserId, PeerConnectionStatus.FAILED)
            }
        }
    }

    fun handleSignaledIce(fromUserId: String, ice: IcePayload) {
        val session = sessions[fromUserId] ?: return
        if (session.remoteDescSet) {
            session.connection?.addIceCandidate(IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate))
        } else {
            session.pendingRemoteIce.add(ice)
        }
    }

    private fun flushPendingRemoteIce(session: PeerSession) {
        val pc = session.connection ?: return
        session.pendingRemoteIce.forEach { ice ->
            pc.addIceCandidate(IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate))
        }
        session.pendingRemoteIce.clear()
    }

    fun isPeerConnected(peerUserId: String): Boolean =
        sessions[peerUserId]?.dataChannel?.state() == DataChannel.State.OPEN

    /**
     * Encrypts and sends a text message directly over the peer's WebRTC DataChannel.
     * Returns false when the peer is not currently connected P2P (caller MUST keep status PENDING).
     */
    fun sendTextMessage(
        peerUserId: String,
        peerPublicKeyB64: String,
        messageId: String,
        text: String,
        timestamp: Long,
        replyToMessageId: String? = null,
        replyToPreview: String? = null,
        expiresAtMs: Long? = null
    ): Boolean {
        val session = sessions[peerUserId] ?: return false
        if (session.dataChannel?.state() != DataChannel.State.OPEN) return false
        return try {
            if (peerPublicKeyB64.isNotBlank() && session.peerPublicKeyB64.isBlank()) {
                session.peerPublicKeyB64 = peerPublicKeyB64
            }
            val key = deriveKey(session)
            val payload = JSONObject()
                .put("id", messageId)
                .put("text", text)
                .put("ts", timestamp)
                .apply {
                    if (!replyToMessageId.isNullOrBlank()) put("replyId", replyToMessageId)
                    if (!replyToPreview.isNullOrBlank()) put("replyPrev", replyToPreview.take(120))
                    if (expiresAtMs != null && expiresAtMs > 0L) put("exp", expiresAtMs)
                }
                .toString()
            sendEncryptedEnvelope(session, key, "TEXT", messageId, payload)
        } catch (_: Exception) {
            false
        }
    }

    fun sendDisappearTimer(peerUserId: String, peerPublicKeyB64: String, seconds: Int): Boolean {
        val session = sessions[peerUserId] ?: return false
        if (session.dataChannel?.state() != DataChannel.State.OPEN) return false
        return try {
            if (peerPublicKeyB64.isNotBlank() && session.peerPublicKeyB64.isBlank()) {
                session.peerPublicKeyB64 = peerPublicKeyB64
            }
            val key = deriveKey(session)
            val payload = JSONObject().put("seconds", seconds.coerceAtLeast(0)).toString()
            sendEncryptedEnvelope(session, key, "DISAPPEAR_TIMER", "dt_${System.currentTimeMillis()}", payload)
        } catch (_: Exception) {
            false
        }
    }

    fun cancelFileTransfer(peerUserId: String, fileId: String, messageId: String) {
        cancelFlags[fileId]?.set(true)
        incomingFiles.remove(fileId)?.let { state ->
            runCatching { state.output.close() }
            runCatching { state.targetFile.delete() }
        }
        val session = sessions[peerUserId]
        if (session != null && session.dataChannel?.state() == DataChannel.State.OPEN) {
            runCatching {
                val key = deriveKey(session)
                val body = JSONObject().put("fileId", fileId).put("messageId", messageId).toString()
                sendEncryptedEnvelope(session, key, "FILE_CANCEL", fileId, body)
            }
        }
        callback.onFileCancelled(peerUserId, fileId, messageId, byPeer = false)
    }

    suspend fun sendFile(
        peerUserId: String,
        peerPublicKeyB64: String,
        fileId: String,
        messageId: String,
        sourceUri: Uri,
        fileName: String,
        mimeType: String,
        totalBytes: Long
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val session = sessions[peerUserId]
                ?: throw IllegalStateException("Contact is not connected yet")
            val channel = session.dataChannel
                ?: throw IllegalStateException("Direct connection is not open")
            require(channel.state() == DataChannel.State.OPEN) {
                "Peer is currently offline or not directly connected"
            }
            if (peerPublicKeyB64.isNotBlank() && session.peerPublicKeyB64.isBlank()) {
                session.peerPublicKeyB64 = peerPublicKeyB64
            }
            val key = deriveKey(session)
            val cancelFlag = AtomicBoolean(false)
            cancelFlags[fileId] = cancelFlag

            // Pre-compute SHA-256 digest for end-to-end integrity verification
            val sha256 = MessageDigest.getInstance("SHA-256").let { digest ->
                val stream = context.contentResolver.openInputStream(sourceUri)
                    ?: throw IllegalStateException("Unable to read selected file")
                stream.use { input ->
                    val buf = ByteArray(OnlineFileHelper.CHUNK_SIZE_BYTES)
                    while (true) {
                        if (cancelFlag.get()) throw InterruptedException("Transfer cancelled")
                        val read = input.read(buf)
                        if (read <= 0) break
                        digest.update(buf, 0, read)
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }

            val startPayload = JSONObject()
                .put("fileId", fileId)
                .put("messageId", messageId)
                .put("fileName", fileName)
                .put("mimeType", mimeType)
                .put("totalBytes", totalBytes)
                .put("sha256", sha256)
                .toString()

            if (!sendEncryptedEnvelope(session, key, "FILE_START", fileId, startPayload)) {
                throw IllegalStateException("Failed to send encrypted file header")
            }

            var sentBytes = 0L
            var chunkIndex = 0
            val stream = context.contentResolver.openInputStream(sourceUri)
                ?: throw IllegalStateException("Unable to open file for streaming")

            stream.use { input ->
                val buf = ByteArray(OnlineFileHelper.CHUNK_SIZE_BYTES)
                while (true) {
                    if (cancelFlag.get()) {
                        sendEncryptedEnvelope(
                            session, key, "FILE_CANCEL", fileId,
                            JSONObject().put("fileId", fileId).put("messageId", messageId).toString()
                        )
                        throw InterruptedException("Transfer cancelled")
                    }
                    if (channel.state() != DataChannel.State.OPEN) {
                        throw IllegalStateException("Connection lost during transfer")
                    }
                    // SCTP backpressure guard
                    var waited = 0
                    while (channel.bufferedAmount() > MAX_BUFFERED_AMOUNT && waited < 200) {
                        delay(20)
                        waited++
                    }
                    val read = input.read(buf)
                    if (read <= 0) break
                    val chunkBytes = if (read == buf.size) buf else buf.copyOf(read)
                    val chunkB64 = Base64.encodeToString(chunkBytes, Base64.NO_WRAP)
                    val chunkPayload = JSONObject()
                        .put("fileId", fileId)
                        .put("idx", chunkIndex++)
                        .put("data", chunkB64)
                        .toString()

                    if (!sendEncryptedEnvelope(session, key, "FILE_CHUNK", "$fileId:$chunkIndex", chunkPayload)) {
                        throw IllegalStateException("Failed to send encrypted chunk")
                    }
                    sentBytes += read
                    if (chunkIndex % 4 == 0 || sentBytes >= totalBytes) {
                        callback.onFileProgress(
                            peerUserId, fileId, messageId, fileName, sentBytes, totalBytes, isIncoming = false
                        )
                    }
                }
            }

            val endPayload = JSONObject()
                .put("fileId", fileId)
                .put("messageId", messageId)
                .put("sha256", sha256)
                .toString()
            sendEncryptedEnvelope(session, key, "FILE_END", fileId, endPayload)
            cancelFlags.remove(fileId)
            sha256
        }.onFailure { err ->
            cancelFlags.remove(fileId)
            if (err !is InterruptedException) {
                callback.onFileFailed(peerUserId, fileId, messageId, err.message ?: "File transfer failed")
            }
        }
    }

    private fun sendEncryptedEnvelope(
        session: PeerSession,
        key: SecretKey,
        type: String,
        aadRef: String,
        plainJson: String
    ): Boolean {
        val channel = session.dataChannel ?: return false
        if (channel.state() != DataChannel.State.OPEN) return false
        val aad = "$type:$aadRef"
        val ctB64 = crypto.encryptTextToBase64(key, plainJson, aad)
        val envelope = JSONObject()
            .put("t", type)
            .put("ref", aadRef)
            .put("ct", ctB64)
            .toString()
            .toByteArray(StandardCharsets.UTF_8)
        return channel.send(DataChannel.Buffer(ByteBuffer.wrap(envelope), false))
    }

    private fun handleIncomingEnvelope(session: PeerSession, rawJson: String) {
        try {
            val env = JSONObject(rawJson)
            val type = env.getString("t")
            val ref = env.getString("ref")
            val ctB64 = env.getString("ct")
            val key = deriveKey(session)
            val plain = JSONObject(crypto.decryptTextFromBase64(key, ctB64, "$type:$ref"))

            when (type) {
                "TEXT" -> {
                    val msgId = plain.getString("id")
                    val text = plain.getString("text")
                    val ts = plain.optLong("ts", System.currentTimeMillis())
                    val replyId = plain.optString("replyId", "").ifBlank { null }
                    val replyPrev = plain.optString("replyPrev", "").ifBlank { null }
                    val exp = plain.optLong("exp", 0L).takeIf { it > 0L }
                    callback.onTextReceived(session.peerUserId, msgId, text, ts, replyId, replyPrev, exp)
                    sendEncryptedEnvelope(
                        session, key, "ACK", msgId,
                        JSONObject().put("id", msgId).toString()
                    )
                }
                "DISAPPEAR_TIMER" -> {
                    val seconds = plain.optInt("seconds", 0).coerceAtLeast(0)
                    callback.onDisappearTimerChanged(session.peerUserId, seconds)
                }
                "ACK" -> {
                    val msgId = plain.getString("id")
                    callback.onMessageAckReceived(session.peerUserId, msgId)
                }
                "FILE_START" -> {
                    val fileId = plain.getString("fileId")
                    val messageId = plain.getString("messageId")
                    val rawName = plain.getString("fileName")
                    val mime = plain.optString("mimeType", "application/octet-stream")
                    val totalBytes = plain.getLong("totalBytes")
                    val expectedSha = plain.optString("sha256", "")

                    val safeName = OnlineFileHelper.sanitizeFileName(rawName)
                    if (!OnlineFileHelper.isAllowedType(safeName, mime) ||
                        totalBytes <= 0L || totalBytes > OnlineFileHelper.MAX_FILE_SIZE_BYTES
                    ) {
                        sendEncryptedEnvelope(
                            session, key, "FILE_CANCEL", fileId,
                            JSONObject().put("fileId", fileId).put("messageId", messageId).toString()
                        )
                        callback.onFileFailed(
                            session.peerUserId, fileId, messageId, "Rejected unsupported or oversized file"
                        )
                        return
                    }

                    val targetFile = OnlineFileHelper.resolveSafeLocalFile(context, fileId, safeName)
                    val state = IncomingFileState(
                        fileId = fileId,
                        messageId = messageId,
                        fileName = safeName,
                        totalBytes = totalBytes,
                        expectedSha256 = expectedSha,
                        targetFile = targetFile,
                        output = FileOutputStream(targetFile),
                        digest = MessageDigest.getInstance("SHA-256")
                    )
                    incomingFiles[fileId] = state
                    callback.onIncomingFileStarted(
                        session.peerUserId, fileId, messageId, safeName, mime, totalBytes, expectedSha
                    )
                }
                "FILE_CHUNK" -> {
                    val fileId = plain.getString("fileId")
                    val state = incomingFiles[fileId] ?: return
                    val data = Base64.decode(plain.getString("data"), Base64.NO_WRAP)
                    if (state.receivedBytes + data.size > OnlineFileHelper.MAX_FILE_SIZE_BYTES) {
                        incomingFiles.remove(fileId)
                        runCatching { state.output.close() }
                        runCatching { state.targetFile.delete() }
                        callback.onFileFailed(session.peerUserId, fileId, state.messageId, "Incoming file exceeded size cap")
                        return
                    }
                    state.output.write(data)
                    state.digest.update(data)
                    state.receivedBytes += data.size
                    callback.onFileProgress(
                        session.peerUserId, fileId, state.messageId, state.fileName,
                        state.receivedBytes, state.totalBytes, isIncoming = true
                    )
                }
                "FILE_END" -> {
                    val fileId = plain.getString("fileId")
                    val state = incomingFiles.remove(fileId) ?: return
                    state.output.flush()
                    state.output.close()
                    val actualSha = state.digest.digest().joinToString("") { "%02x".format(it) }
                    if (state.expectedSha256.isNotBlank() && !actualSha.equals(state.expectedSha256, ignoreCase = true)) {
                        runCatching { state.targetFile.delete() }
                        callback.onFileFailed(
                            session.peerUserId, fileId, state.messageId, "File integrity check failed (SHA-256 mismatch)"
                        )
                        return
                    }
                    callback.onIncomingFileCompleted(
                        session.peerUserId, fileId, state.messageId, state.targetFile.absolutePath
                    )
                    sendEncryptedEnvelope(
                        session, key, "FILE_ACK", fileId,
                        JSONObject().put("fileId", fileId).put("messageId", state.messageId).toString()
                    )
                }
                "FILE_CANCEL" -> {
                    val fileId = plain.getString("fileId")
                    val messageId = plain.optString("messageId", "")
                    incomingFiles.remove(fileId)?.let { state ->
                        runCatching { state.output.close() }
                        runCatching { state.targetFile.delete() }
                    }
                    cancelFlags[fileId]?.set(true)
                    callback.onFileCancelled(session.peerUserId, fileId, messageId, byPeer = true)
                }
                "FILE_ACK" -> {
                    val fileId = plain.getString("fileId")
                    val messageId = plain.getString("messageId")
                    callback.onFileAckReceived(session.peerUserId, fileId, messageId)
                }
            }
        } catch (_: Exception) {
            // Silently reject tampered or undecryptable frames
        }
    }

    // --- WebRTC P2P Voice Calls ---

    suspend fun startVoiceCall(
        callId: String,
        peerUserId: String,
        localPhoneNumber: String,
        localDisplayName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val client = signalingClient ?: throw IllegalStateException("Signaling client not configured")
            require(client.isConnected.value) { "Online service is reconnecting. Try again in a moment." }

            endVoiceCallInternal()
            configureAudioRouting(speakerOn = false, enterCallMode = true)

            val iceServers = loadIceServers()
            val callSession = CallRtcSession(callId = callId, peerUserId = peerUserId)
            activeCallSession = callSession
            val pc = createCallPeerConnection(callSession, iceServers)

            val rtcFactory = ensureFactory()
            val audioSource = rtcFactory.createAudioSource(MediaConstraints())
            val audioTrack = rtcFactory.createAudioTrack("popmsg-audio-$callId", audioSource)
            audioTrack.setEnabled(true)
            callSession.audioSource = audioSource
            callSession.localAudioTrack = audioTrack
            pc.addTrack(audioTrack, listOf("popmsg-call-$callId"))

            val offer = createOfferSuspend(pc)
            setLocalDescriptionSuspend(pc, offer)
            val sent = client.sendCallOffer(
                toUserId = peerUserId,
                callId = callId,
                sdp = offer.description,
                fromPublicKeyB64 = localPublicKeyB64.orEmpty(),
                fromPhoneNumber = localPhoneNumber,
                fromDisplayName = localDisplayName
            )
            require(sent) { "Unable to send Online Call offer" }
            Unit
        }.onFailure {
            endVoiceCallInternal()
        }
    }

    suspend fun answerVoiceCall(
        callId: String,
        peerUserId: String,
        remoteOfferSdp: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val client = signalingClient ?: throw IllegalStateException("Signaling client not configured")
            require(client.isConnected.value) { "Online service is reconnecting. Try again in a moment." }

            val existingPending = activeCallSession?.takeIf { it.callId == callId && it.connection == null }
            val bufferedIce = existingPending?.pendingRemoteIce?.toList().orEmpty()

            endVoiceCallInternal()
            configureAudioRouting(speakerOn = false, enterCallMode = true)

            val iceServers = loadIceServers()
            val callSession = CallRtcSession(callId = callId, peerUserId = peerUserId).apply {
                pendingRemoteIce.addAll(bufferedIce)
            }
            activeCallSession = callSession
            val pc = createCallPeerConnection(callSession, iceServers)

            val rtcFactory = ensureFactory()
            val audioSource = rtcFactory.createAudioSource(MediaConstraints())
            val audioTrack = rtcFactory.createAudioTrack("popmsg-audio-$callId", audioSource)
            audioTrack.setEnabled(true)
            callSession.audioSource = audioSource
            callSession.localAudioTrack = audioTrack
            pc.addTrack(audioTrack, listOf("popmsg-call-$callId"))

            setRemoteDescriptionSuspend(pc, SessionDescription(SessionDescription.Type.OFFER, remoteOfferSdp))
            callSession.remoteDescSet = true
            callSession.pendingRemoteIce.forEach { ice ->
                pc.addIceCandidate(IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate))
            }
            callSession.pendingRemoteIce.clear()

            val answer = createAnswerSuspend(pc)
            setLocalDescriptionSuspend(pc, answer)
            val sent = client.sendCallAnswer(peerUserId, callId, answer.description)
            require(sent) { "Unable to send Online Call answer" }
            Unit
        }.onFailure {
            endVoiceCallInternal()
        }
    }

    fun handleSignaledCallAnswer(fromUserId: String, callId: String, sdp: String) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val session = activeCallSession ?: return@runCatching
                if (session.callId != callId || session.peerUserId != fromUserId) return@runCatching
                val pc = session.connection ?: return@runCatching
                setRemoteDescriptionSuspend(pc, SessionDescription(SessionDescription.Type.ANSWER, sdp))
                session.remoteDescSet = true
                session.pendingRemoteIce.forEach { ice ->
                    pc.addIceCandidate(IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate))
                }
                session.pendingRemoteIce.clear()
            }.onFailure { err ->
                if (activeCallSession?.callId == callId) {
                    endVoiceCallInternal()
                    callback.onVoiceCallDisconnected(callId, fromUserId, err.message ?: "Call setup failed")
                }
            }
        }
    }

    fun bufferOrApplyCallIce(fromUserId: String, callId: String, ice: IcePayload) {
        val current = activeCallSession
        if (current != null && current.callId == callId && current.peerUserId == fromUserId) {
            if (current.remoteDescSet && current.connection != null) {
                current.connection?.addIceCandidate(IceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate))
            } else {
                current.pendingRemoteIce.add(ice)
            }
        } else if (current == null) {
            // Pre-buffer ICE for an incoming call awaiting user Answer
            val pendingHolder = CallRtcSession(callId = callId, peerUserId = fromUserId).apply {
                pendingRemoteIce.add(ice)
            }
            activeCallSession = pendingHolder
        }
    }

    fun setVoiceCallMuted(muted: Boolean) {
        activeCallSession?.localAudioTrack?.setEnabled(!muted)
    }

    fun setVoiceCallSpeaker(speakerOn: Boolean) {
        configureAudioRouting(speakerOn = speakerOn, enterCallMode = false)
    }

    fun startCallRecording(): Result<File> {
        lastAutoSavedRecording = null
        return callRecorder.start()
    }

    fun stopCallRecording(): File? = callRecorder.stop()

    fun consumeLastSavedRecording(): File? {
        val file = lastAutoSavedRecording
        lastAutoSavedRecording = null
        return file
    }

    fun endVoiceCall(): File? {
        val saved = endVoiceCallInternal()
        lastAutoSavedRecording = null
        return saved
    }

    private fun endVoiceCallInternal(): File? {
        val savedRecording = callRecorder.stop()
        if (savedRecording != null) {
            lastAutoSavedRecording = savedRecording
        }
        val current = activeCallSession
        activeCallSession = null
        current?.let { session ->
            runCatching { session.localAudioTrack?.setEnabled(false) }
            runCatching { session.localAudioTrack?.dispose() }
            runCatching { session.audioSource?.dispose() }
            runCatching { session.connection?.close() }
        }
        restoreAudioRouting()
        return savedRecording
    }

    private fun createCallPeerConnection(
        callSession: CallRtcSession,
        iceServers: List<PeerConnection.IceServer>
    ): PeerConnection {
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val pc = ensureFactory().createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                when (state) {
                    PeerConnection.IceConnectionState.CHECKING,
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        if (activeCallSession?.callId == callSession.callId) {
                            callback.onVoiceCallConnectionStateChanged(
                                callId = callSession.callId,
                                peerUserId = callSession.peerUserId,
                                state = OnlineCallConnectionState.CONNECTING,
                                error = null
                            )
                        }
                    }
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        if (activeCallSession?.callId == callSession.callId) {
                            callback.onVoiceCallConnectionStateChanged(
                                callId = callSession.callId,
                                peerUserId = callSession.peerUserId,
                                state = OnlineCallConnectionState.CONNECTED,
                                error = null
                            )
                            callback.onVoiceCallConnected(callSession.callId, callSession.peerUserId)
                        }
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        if (activeCallSession?.callId == callSession.callId) {
                            callback.onVoiceCallConnectionStateChanged(
                                callId = callSession.callId,
                                peerUserId = callSession.peerUserId,
                                state = OnlineCallConnectionState.FAILED,
                                error = "Could not connect on this network. Tap Retry."
                            )
                        }
                    }
                    PeerConnection.IceConnectionState.CLOSED -> {
                        if (activeCallSession?.callId == callSession.callId) {
                            endVoiceCallInternal()
                            callback.onVoiceCallDisconnected(callSession.callId, callSession.peerUserId, "Call ended")
                        }
                    }
                    else -> Unit
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}

            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate ?: return
                val payload = IcePayload(
                    sdpMid = candidate.sdpMid ?: "",
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp
                )
                if (signalingClient?.isConnected?.value == true) {
                    signalingClient.sendCallIceCandidate(callSession.peerUserId, callSession.callId, payload)
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(channel: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {}
        }) ?: throw IllegalStateException("Unable to initialize voice call connection")

        callSession.connection = pc
        return pc
    }

    @Suppress("DEPRECATION")
    private fun configureAudioRouting(speakerOn: Boolean, enterCallMode: Boolean) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (enterCallMode && savedAudioMode == null) {
                savedAudioMode = am.mode
            }
            if (enterCallMode) {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (speakerOn) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val targetDevice = am.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (targetDevice != null) {
                    am.setCommunicationDevice(targetDevice)
                }
            } else {
                am.isSpeakerphoneOn = speakerOn
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioRouting() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                am.isSpeakerphoneOn = false
            }
            savedAudioMode?.let { am.mode = it }
            savedAudioMode = null
        }
    }

    fun disconnectAll() {
        endVoiceCallInternal()
        incomingFiles.values.forEach { state ->
            runCatching { state.output.close() }
            runCatching { state.targetFile.delete() }
        }
        incomingFiles.clear()
        cancelFlags.values.forEach { it.set(true) }
        cancelFlags.clear()
        sessions.values.forEach { session ->
            runCatching { session.dataChannel?.close() }
            runCatching { session.connection?.close() }
        }
        sessions.clear()
        peerStatusesMap.value = emptyMap()
    }

    private suspend fun createOfferSuspend(pc: PeerConnection): SessionDescription {
        val deferred = CompletableDeferred<SessionDescription>()
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp != null) deferred.complete(sdp)
                else deferred.completeExceptionally(IllegalStateException("Null SDP offer"))
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {
                deferred.completeExceptionally(IllegalStateException(error ?: "createOffer failed"))
            }
            override fun onSetFailure(error: String?) {}
        }, MediaConstraints())
        return deferred.await()
    }

    private suspend fun createAnswerSuspend(pc: PeerConnection): SessionDescription {
        val deferred = CompletableDeferred<SessionDescription>()
        pc.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp != null) deferred.complete(sdp)
                else deferred.completeExceptionally(IllegalStateException("Null SDP answer"))
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {
                deferred.completeExceptionally(IllegalStateException(error ?: "createAnswer failed"))
            }
            override fun onSetFailure(error: String?) {}
        }, MediaConstraints())
        return deferred.await()
    }

    private suspend fun setLocalDescriptionSuspend(pc: PeerConnection, sdp: SessionDescription) {
        val deferred = CompletableDeferred<Unit>()
        pc.setLocalDescription(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {}
            override fun onSetSuccess() { deferred.complete(Unit) }
            override fun onCreateFailure(error: String?) {}
            override fun onSetFailure(error: String?) {
                deferred.completeExceptionally(IllegalStateException(error ?: "setLocalDescription failed"))
            }
        }, sdp)
        deferred.await()
    }

    private suspend fun setRemoteDescriptionSuspend(pc: PeerConnection, sdp: SessionDescription) {
        val deferred = CompletableDeferred<Unit>()
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {}
            override fun onSetSuccess() { deferred.complete(Unit) }
            override fun onCreateFailure(error: String?) {}
            override fun onSetFailure(error: String?) {
                deferred.completeExceptionally(IllegalStateException(error ?: "setRemoteDescription failed"))
            }
        }, sdp)
        deferred.await()
    }
}

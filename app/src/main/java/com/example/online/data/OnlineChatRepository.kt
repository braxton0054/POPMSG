package com.example.online.data

import android.content.Context
import android.net.Uri
import androidx.credentials.CredentialManager
import com.example.R
import com.example.online.crypto.OnlineCrypto
import com.example.online.crypto.OnlineSessionStore
import com.example.online.service.IncomingCallOverlayWindow
import com.example.online.service.OnlineConnectionService
import com.example.online.service.OnlineNotificationHelper
import com.example.online.webrtc.CallRingtonePlayer
import com.example.online.webrtc.CallSignalOffer
import com.example.online.webrtc.CallVoiceAnnouncer
import com.example.online.webrtc.IcePayload
import com.example.online.webrtc.PeerDataCallback
import com.example.online.webrtc.SignalingListener
import com.example.online.webrtc.WebRtcPeerManager
import com.example.online.webrtc.WebRtcSignalingClient
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Facade coordinating Online Chat's modular feature managers:
 * network/presence, auth/session, directory/contacts, P2P messaging/files, and voice calls.
 */
class OnlineChatRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(
        context.applicationContext.getString(R.string.firestore_database_id)
    )
) : PeerDataCallback {

    companion object {
        const val OUTGOING_RING_TIMEOUT_MS = 60_000L
    }

    private val auth = Firebase.auth
    private val database = OnlineDatabase.getInstance(context)
    private val dao = database.onlineDao()
    val crypto = OnlineCrypto(context)
    private val sessionStore = OnlineSessionStore(context, crypto)

    private val _events = MutableStateFlow<String?>(null)
    val events: StateFlow<String?> = _events.asStateFlow()

    private val signalingListener: SignalingListener = object : SignalingListener {
        override fun onRemoteOffer(fromUserId: String, sdp: String, fromPublicKeyB64: String?) =
            peerManager.handleSignaledOffer(fromUserId, sdp, fromPublicKeyB64)

        override fun onRemoteAnswer(fromUserId: String, sdp: String, fromPublicKeyB64: String?) =
            peerManager.handleSignaledAnswer(fromUserId, sdp, fromPublicKeyB64)

        override fun onRemoteIceCandidate(fromUserId: String, ice: IcePayload) =
            peerManager.handleSignaledIce(fromUserId, ice)

        override fun onRemoteCallOffer(offer: CallSignalOffer) =
            callManager.handleIncomingCallOffer(offer)

        override fun onRemoteCallAnswer(fromUserId: String, callId: String, sdp: String) =
            callManager.onRemoteCallAnswer(fromUserId, callId, sdp)

        override fun onRemoteCallIceCandidate(fromUserId: String, callId: String, ice: IcePayload) =
            peerManager.bufferOrApplyCallIce(fromUserId, callId, ice)

        override fun onRemoteCallEnd(fromUserId: String, callId: String) =
            callManager.onRemoteCallEnd(fromUserId, callId)

        override fun onRemoteCallDecline(fromUserId: String, callId: String) =
            callManager.onRemoteCallDecline(fromUserId, callId)

        override fun onRemoteCallRecordingChanged(fromUserId: String, callId: String, isRecording: Boolean) =
            callManager.onRemoteCallRecordingChanged(fromUserId, callId, isRecording)

        override fun onPeerPresenceUpdate(userId: String, isOnline: Boolean) {
            scope.launch(Dispatchers.IO) {
                dao.updateContactPresence(userId, isOnline, System.currentTimeMillis())
            }
        }

        override fun onSignalingAuthRejected() {
            if (auth.currentUser == null) {
                signalingClient.disconnect()
                sessionManager.clearSession()
            }
        }
    }

    private val signalingClient = WebRtcSignalingClient(scope, db, signalingListener)
    private val peerManager = WebRtcPeerManager(context, scope, crypto, signalingClient, this)
    private val ringtonePlayer = CallRingtonePlayer(context, scope)
    private val voiceAnnouncer = CallVoiceAnnouncer(context, scope)

    private val directoryManager = OnlineDirectoryManager(context, db, auth, dao)

    private val sessionManager: OnlineSessionManager = OnlineSessionManager(
        context = context,
        db = db,
        auth = auth,
        dao = dao,
        crypto = crypto,
        sessionStore = sessionStore,
        isBackgroundOnlineEnabled = { networkMonitor.isBackgroundOnlineEnabled.value },
        onSessionReady = { uid, localPub ->
            peerManager.configureLocalIdentity(uid, localPub)
            signalingClient.connect(uid)
        },
        onBeforeLogout = {
            callManager.resetForSignOutOrClose()
            signalingClient.disconnect()
            peerManager.disconnectAll()
        },
        emitEvent = ::emitEvent
    )

    private val networkMonitor: OnlineNetworkMonitor = OnlineNetworkMonitor(
        context = context,
        scope = scope,
        db = db,
        auth = auth,
        sessionFlow = sessionManager.session,
        onConnectSignaling = { uid -> signalingClient.connect(uid) },
        isSignalingConnected = { signalingClient.isConnected.value },
        onRefreshContactsPresence = { directoryManager.refreshContactsPresence() }
    )

    private val messagingManager: OnlineMessagingManager = OnlineMessagingManager(
        context = context,
        scope = scope,
        dao = dao,
        peerManager = peerManager,
        sessionFlow = sessionManager.session,
        isNotificationsEnabled = { networkMonitor.isCallNotificationsEnabled.value },
        ensureLocalConversationExists = { directoryManager.ensureLocalConversationExists(it) }
    )

    private val callManager: OnlineCallManager = OnlineCallManager(
        context = context,
        scope = scope,
        db = db,
        dao = dao,
        signalingClient = signalingClient,
        peerManager = peerManager,
        ringtonePlayer = ringtonePlayer,
        voiceAnnouncer = voiceAnnouncer,
        sessionFlow = sessionManager.session,
        isNetworkOnline = { networkMonitor.isNetworkOnline.value },
        isCallNotificationsEnabled = { networkMonitor.isCallNotificationsEnabled.value },
        resolveLocalContactDisplayName = { phone, default ->
            directoryManager.resolveLocalContactDisplayName(phone, default)
        },
        emitEvent = ::emitEvent
    )

    val session: StateFlow<OnlineAuthSession?> = sessionManager.session
    val activeTransfers: StateFlow<Map<String, FileTransferProgress>> = messagingManager.activeTransfers
    val callState: StateFlow<OnlineCallState?> = callManager.callState
    val discoveredPeersByAddressKey: StateFlow<Map<String, OnlineDirectoryUser>> =
        directoryManager.discoveredPeersByAddressKey
    val isNetworkOnline: StateFlow<Boolean> = networkMonitor.isNetworkOnline
    val networkTypeLabel: StateFlow<String> = networkMonitor.networkTypeLabel
    val isBackgroundOnlineEnabled: StateFlow<Boolean> = networkMonitor.isBackgroundOnlineEnabled
    val isCallNotificationsEnabled: StateFlow<Boolean> = networkMonitor.isCallNotificationsEnabled
    val peerStatuses: StateFlow<Map<String, PeerConnectionStatus>> = peerManager.peerStatuses
    val signalingConnected: StateFlow<Boolean> = signalingClient.isConnected

    val contactsFlow: Flow<List<OnlineContactEntity>> = dao.observeContacts()
    val conversationsFlow: Flow<List<OnlineConversationEntity>> = dao.observeConversations()
    val callLogsFlow: Flow<List<OnlineCallLogEntity>> = dao.observeCallLogs()
    val unseenMissedCallCountFlow: Flow<Int> = dao.observeUnseenMissedCallCount()

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        if (user == null) {
            callManager.resetForSignOutOrClose()
            signalingClient.disconnect()
            peerManager.disconnectAll()
            sessionManager.clearSession()
            OnlineConnectionService.syncServiceState(context, isSignedIn = false, backgroundEnabled = false)
        } else if (sessionManager.session.value?.userId != user.uid) {
            scope.launch(Dispatchers.IO) {
                sessionManager.initializeSessionForUser(
                    uid = user.uid,
                    email = user.email.orEmpty(),
                    displayName = user.displayName.orEmpty()
                )
            }
        }
    }

    init {
        OnlineNotificationHelper.ensureChannels(context)
        networkMonitor.register()
        auth.addAuthStateListener(authStateListener)
        auth.currentUser?.let { current ->
            scope.launch(Dispatchers.IO) {
                sessionManager.initializeSessionForUser(
                    uid = current.uid,
                    email = current.email.orEmpty(),
                    displayName = current.displayName.orEmpty()
                )
            }
        }
    }

    fun close() {
        networkMonitor.unregister()
        auth.removeAuthStateListener(authStateListener)
        callManager.resetForSignOutOrClose()
        signalingClient.disconnect()
        peerManager.disconnectAll()
    }

    fun onNetworkConnectivityChanged() = networkMonitor.onNetworkConnectivityChanged()

    fun onAppEnteredForeground() {
        IncomingCallOverlayWindow.dismiss(context)
        OnlineNotificationHelper.cancelIncomingCallNotification(context)
        networkMonitor.onAppEnteredForeground()
    }

    fun onAppEnteredBackground() = callManager.onAppEnteredBackground()
    fun setBackgroundOnlineEnabled(enabled: Boolean) = networkMonitor.setBackgroundOnlineEnabled(enabled)
    fun setCallNotificationsEnabled(enabled: Boolean) = networkMonitor.setCallNotificationsEnabled(enabled)
    fun observeMessages(peerUserId: String): Flow<List<OnlineMessageEntity>> = dao.observeMessages(peerUserId)
    fun observeProfile(userId: String): Flow<OnlineProfileEntity?> = dao.observeProfile(userId)
    fun isSignalingConfigured(): Boolean = signalingClient.isConfigured()

    suspend fun restoreSession() = sessionManager.restoreSession()
    suspend fun initializeSessionForUser(uid: String, email: String, displayName: String) =
        sessionManager.initializeSessionForUser(uid, email, displayName)
    suspend fun updatePhoneUsername(rawPhoneOrHandle: String) = sessionManager.updatePhoneUsername(rawPhoneOrHandle)
    suspend fun logout(credentialManager: CredentialManager? = null) = sessionManager.logout(credentialManager)

    suspend fun searchUsers(query: String) = directoryManager.searchUsers(query)
    suspend fun lookupOnlinePeerByAddress(rawAddress: String) = directoryManager.lookupOnlinePeerByAddress(rawAddress)
    suspend fun addContact(user: OnlineDirectoryUser) = directoryManager.addContact(user)
    suspend fun removeContact(userId: String) = directoryManager.removeContact(userId)
    suspend fun verifyContactKey(userId: String, verified: Boolean) = directoryManager.verifyContactKey(userId, verified)
    suspend fun refreshContactsPresence() = directoryManager.refreshContactsPresence()
    suspend fun ensureConversation(user: OnlineDirectoryUser) = directoryManager.ensureConversation(user)
    suspend fun ensureConversationFromContact(contact: OnlineContactEntity) =
        directoryManager.ensureConversationFromContact(contact)
    suspend fun getConversationByPeerId(peerUserId: String) = directoryManager.getConversationByPeerId(peerUserId)
    suspend fun clearUnread(peerUserId: String) = directoryManager.clearUnread(peerUserId)
    suspend fun deleteConversation(peerUserId: String) = directoryManager.deleteConversation(peerUserId)

    suspend fun connectPeerSignaled(peerUserId: String, peerPublicKeyB64: String): Result<Unit> =
        peerManager.initiateSignaledConnection(peerUserId, peerPublicKeyB64)
    suspend fun createManualOffer(peerUserId: String, peerPublicKeyB64: String): Result<String> =
        peerManager.createManualOffer(peerUserId, peerPublicKeyB64)
    suspend fun acceptManualOffer(offerCode: String, peerUserId: String, peerPublicKeyFallback: String): Result<String> =
        peerManager.acceptManualOfferAndCreateAnswer(offerCode, peerUserId, peerPublicKeyFallback)
    suspend fun applyManualAnswer(answerCode: String, peerUserId: String): Result<Unit> =
        peerManager.applyManualAnswer(answerCode, peerUserId)

    fun safetyNumberFor(peerPublicKeyB64: String): String {
        val myPub = sessionManager.session.value?.publicKeyB64.orEmpty()
        if (myPub.isBlank() || peerPublicKeyB64.isBlank()) return "Key unavailable"
        return OnlineCrypto.computePairSafetyNumber(myPub, peerPublicKeyB64)
    }

    suspend fun sendTextMessage(
        peer: OnlineConversationEntity,
        rawText: String,
        replyToMessageId: String? = null,
        replyToPreview: String? = null
    ) = messagingManager.sendTextMessage(peer, rawText, replyToMessageId, replyToPreview)
    suspend fun retryMessage(peer: OnlineConversationEntity, message: OnlineMessageEntity) =
        messagingManager.retryMessage(peer, message)
    suspend fun sendVoiceNote(peer: OnlineConversationEntity, file: File, durationSec: Int) =
        messagingManager.sendVoiceNote(peer, file, durationSec)
    suspend fun setDisappearTimer(peer: OnlineConversationEntity, seconds: Int) =
        messagingManager.setDisappearTimer(peer, seconds)
    suspend fun deleteMessage(peerUserId: String, messageId: String) =
        messagingManager.deleteMessage(peerUserId, messageId)
    suspend fun purgeExpiredMessages() =
        messagingManager.purgeExpiredMessages()
    suspend fun sendFile(peer: OnlineConversationEntity, uri: Uri) =
        messagingManager.sendFile(peer, uri)
    fun cancelFileTransfer(peerUserId: String, fileId: String, messageId: String) =
        messagingManager.cancelFileTransfer(peerUserId, fileId, messageId)

    suspend fun markMissedCallsSeen() = callManager.markMissedCallsSeen()
    suspend fun deleteCallLog(callId: String) = callManager.deleteCallLog(callId)
    suspend fun clearCallLogs() = callManager.clearCallLogs()
    suspend fun startOnlineCall(peerUserId: String, peerDisplayName: String, peerPhoneNumber: String) =
        callManager.startOnlineCall(peerUserId, peerDisplayName, peerPhoneNumber)
    fun answerOnlineCallAsync(expectedCallId: String? = null) {
        scope.launch { callManager.answerOnlineCall(expectedCallId) }
    }
    suspend fun answerOnlineCall(expectedCallId: String? = null) = callManager.answerOnlineCall(expectedCallId)
    fun declineOrEndOnlineCall() = callManager.declineOrEndOnlineCall()
    fun toggleCallMute() = callManager.toggleCallMute()
    fun toggleCallSpeaker() = callManager.toggleCallSpeaker()
    fun toggleCallRecording() = callManager.toggleCallRecording()
    suspend fun retryOnlineCall() = callManager.retryOnlineCall()

    fun consumeEvent() { _events.value = null }
    private fun emitEvent(msg: String) { _events.value = msg }

    // --- PeerDataCallback ---
    override fun onPeerStatusChanged(peerUserId: String, status: PeerConnectionStatus) {
        if (status == PeerConnectionStatus.CONNECTED_P2P) {
            scope.launch(Dispatchers.IO) {
                dao.updateContactPresence(peerUserId, true, System.currentTimeMillis())
                messagingManager.flushPendingQueue(peerUserId)
            }
        }
    }

    override fun onVoiceCallConnectionStateChanged(
        callId: String,
        peerUserId: String,
        state: OnlineCallConnectionState,
        error: String?
    ) = callManager.onVoiceCallConnectionStateChanged(callId, peerUserId, state, error)

    override fun onVoiceCallConnected(callId: String, peerUserId: String) =
        callManager.onVoiceCallConnected(callId, peerUserId)

    override fun onVoiceCallDisconnected(callId: String, peerUserId: String, reason: String) =
        callManager.onVoiceCallDisconnected(callId, reason)

    override fun onTextReceived(
        peerUserId: String,
        messageId: String,
        text: String,
        timestamp: Long,
        replyToMessageId: String?,
        replyToPreview: String?,
        expiresAtMs: Long?
    ) = messagingManager.onTextReceived(
        peerUserId, messageId, text, timestamp, replyToMessageId, replyToPreview, expiresAtMs
    )

    override fun onDisappearTimerChanged(peerUserId: String, seconds: Int) =
        messagingManager.onDisappearTimerChanged(peerUserId, seconds)

    override fun onMessageAckReceived(peerUserId: String, messageId: String) =
        messagingManager.onMessageAckReceived(peerUserId, messageId)

    override fun onIncomingFileStarted(
        peerUserId: String,
        fileId: String,
        messageId: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        expectedSha256: String
    ) = messagingManager.onIncomingFileStarted(
        peerUserId, fileId, messageId, fileName, mimeType, totalBytes, expectedSha256
    )

    override fun onFileProgress(
        peerUserId: String,
        fileId: String,
        messageId: String,
        fileName: String,
        bytesTransferred: Long,
        totalBytes: Long,
        isIncoming: Boolean
    ) = messagingManager.onFileProgress(fileId, messageId, fileName, bytesTransferred, totalBytes)

    override fun onIncomingFileCompleted(peerUserId: String, fileId: String, messageId: String, localPath: String) =
        messagingManager.onIncomingFileCompleted(fileId, messageId, localPath)

    override fun onFileCancelled(peerUserId: String, fileId: String, messageId: String, byPeer: Boolean) =
        messagingManager.onFileCancelled(peerUserId, fileId, messageId, byPeer)

    override fun onFileFailed(peerUserId: String, fileId: String, messageId: String, error: String) =
        messagingManager.onFileFailed(peerUserId, fileId, messageId, error)

    override fun onFileAckReceived(peerUserId: String, fileId: String, messageId: String) =
        messagingManager.onFileAckReceived(peerUserId, messageId)

    override fun onPeerPublicKeyUpdated(peerUserId: String, publicKeyB64: String) =
        messagingManager.onPeerPublicKeyUpdated(peerUserId, publicKeyB64)
}

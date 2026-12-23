package com.example.online.webrtc

import android.util.Base64
import com.example.online.data.OperationType
import com.example.online.data.handleFirestoreError
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class ManualSignalPacket(
    val type: String, // "offer" or "answer"
    val fromUserId: String,
    val fromPublicKeyB64: String,
    val sdp: String,
    val iceCandidates: List<IcePayload>
)

data class IcePayload(
    val sdpMid: String,
    val sdpMLineIndex: Int,
    val candidate: String
)

data class CallSignalOffer(
    val callId: String,
    val fromUserId: String,
    val sdp: String,
    val fromPublicKeyB64: String?,
    val fromPhoneNumber: String,
    val fromDisplayName: String
)

interface SignalingListener {
    fun onRemoteOffer(fromUserId: String, sdp: String, fromPublicKeyB64: String?)
    fun onRemoteAnswer(fromUserId: String, sdp: String, fromPublicKeyB64: String?)
    fun onRemoteIceCandidate(fromUserId: String, ice: IcePayload)
    fun onRemoteCallOffer(offer: CallSignalOffer) {}
    fun onRemoteCallAnswer(fromUserId: String, callId: String, sdp: String) {}
    fun onRemoteCallIceCandidate(fromUserId: String, callId: String, ice: IcePayload) {}
    fun onRemoteCallEnd(fromUserId: String, callId: String) {}
    fun onRemoteCallDecline(fromUserId: String, callId: String) {}
    fun onRemoteCallRecordingChanged(fromUserId: String, callId: String, isRecording: Boolean) {}
    fun onPeerPresenceUpdate(userId: String, isOnline: Boolean)
    fun onSignalingAuthRejected() {}
}

/**
 * Authenticated Cloud Firestore WebRTC signaling client (`/users/{userId}/signals/{signalId}`).
 *
 * ZERO chat messages, SMS, or files ever pass through Firestore; only ephemeral WebRTC SDP offers,
 * answers, and ICE candidates are delivered to the peer's inbox and deleted after consumption.
 * Also retains built-in zero-server manual Offer/Answer pairing codes (`POP1:...`).
 */
class WebRtcSignalingClient(
    private val scope: CoroutineScope,
    private val db: FirebaseFirestore,
    private val listener: SignalingListener
) {
    companion object {
        private const val MAX_PACKET_BYTES = 128 * 1024

        fun encodeManualPacket(packet: ManualSignalPacket): String {
            val iceArray = JSONArray()
            packet.iceCandidates.forEach { ice ->
                iceArray.put(
                    JSONObject()
                        .put("m", ice.sdpMid)
                        .put("i", ice.sdpMLineIndex)
                        .put("c", ice.candidate)
                )
            }
            val json = JSONObject()
                .put("v", 1)
                .put("t", packet.type)
                .put("u", packet.fromUserId)
                .put("k", packet.fromPublicKeyB64)
                .put("s", packet.sdp)
                .put("ice", iceArray)
                .toString()

            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(json.toByteArray(StandardCharsets.UTF_8)) }
            return "POP1:" + Base64.encodeToString(
                out.toByteArray(),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
        }

        fun decodeManualPacket(rawInput: String): Result<ManualSignalPacket> = runCatching {
            val trimmed = rawInput.trim()
            require(trimmed.startsWith("POP1:")) { "Invalid pairing code format (expected POP1:...)" }
            val b64 = trimmed.removePrefix("POP1:")
            val compressed = Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            require(compressed.size <= MAX_PACKET_BYTES) { "Pairing code exceeds size limit" }

            val jsonStr = GZIPInputStream(ByteArrayInputStream(compressed)).use { stream ->
                val buffer = ByteArrayOutputStream()
                val tmp = ByteArray(1024)
                var total = 0
                while (true) {
                    val n = stream.read(tmp)
                    if (n <= 0) break
                    total += n
                    require(total <= MAX_PACKET_BYTES) { "Decompressed pairing code too large" }
                    buffer.write(tmp, 0, n)
                }
                buffer.toString(StandardCharsets.UTF_8.name())
            }

            val obj = JSONObject(jsonStr)
            val type = obj.getString("t")
            require(type == "offer" || type == "answer") { "Unsupported signaling packet type" }
            val fromUserId = obj.getString("u")
            val fromPubKey = obj.optString("k", "")
            val sdp = obj.getString("s")
            val iceArray = obj.optJSONArray("ice") ?: JSONArray()
            val candidates = buildList {
                for (idx in 0 until iceArray.length()) {
                    val item = iceArray.getJSONObject(idx)
                    add(
                        IcePayload(
                            sdpMid = item.optString("m", ""),
                            sdpMLineIndex = item.optInt("i", 0),
                            candidate = item.getString("c")
                        )
                    )
                }
            }
            ManualSignalPacket(type, fromUserId, fromPubKey, sdp, candidates)
        }
    }

    fun isConfigured(): Boolean = true

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    @Volatile
    private var currentUserId: String? = null
    @Volatile
    private var inboxRegistration: ListenerRegistration? = null
    private val processedSignalIds = ConcurrentHashMap.newKeySet<String>()

    fun connect(userId: String) {
        if (userId.isBlank()) return
        if (currentUserId == userId && inboxRegistration != null) {
            return
        }
        disconnect()
        currentUserId = userId

        val inboxPath = "users/$userId/signals"
        val registration = db.collection("users")
            .document(userId)
            .collection("signals")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    _isConnected.value = false
                    if (currentUserId == userId) {
                        handleFirestoreError(error, OperationType.LIST, inboxPath)
                    }
                    if (error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                        error.code == FirebaseFirestoreException.Code.UNAUTHENTICATED
                    ) {
                        listener.onSignalingAuthRejected()
                    }
                    return@addSnapshotListener
                }

                _isConnected.value = true
                snapshot ?: return@addSnapshotListener
                for (change in snapshot.documentChanges) {
                    if (change.type == DocumentChange.Type.ADDED || change.type == DocumentChange.Type.MODIFIED) {
                        handleIncomingSignalDoc(userId, change.document)
                    }
                }
            }

        inboxRegistration = registration
        _isConnected.value = true
    }

    fun disconnect() {
        inboxRegistration?.remove()
        inboxRegistration = null
        currentUserId = null
        processedSignalIds.clear()
        _isConnected.value = false
    }

    fun sendOffer(toUserId: String, sdp: String, fromPublicKeyB64: String): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || sdp.isBlank()) return false
        val payload = buildMap<String, Any> {
            put("fromUserId", from)
            put("type", "offer")
            put("sdp", sdp.take(16384))
            if (fromPublicKeyB64.isNotBlank()) {
                put("fromPublicKeyB64", fromPublicKeyB64.take(512))
            }
            put("createdAt", FieldValue.serverTimestamp())
        }
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    fun sendAnswer(toUserId: String, sdp: String, fromPublicKeyB64: String): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || sdp.isBlank()) return false
        val payload = buildMap<String, Any> {
            put("fromUserId", from)
            put("type", "answer")
            put("sdp", sdp.take(16384))
            if (fromPublicKeyB64.isNotBlank()) {
                put("fromPublicKeyB64", fromPublicKeyB64.take(512))
            }
            put("createdAt", FieldValue.serverTimestamp())
        }
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    fun sendIceCandidate(toUserId: String, ice: IcePayload): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || ice.candidate.isBlank()) return false
        val payload = mapOf<String, Any>(
            "fromUserId" to from,
            "type" to "ice",
            "sdpMid" to ice.sdpMid.take(64),
            "sdpMLineIndex" to ice.sdpMLineIndex,
            "candidate" to ice.candidate.take(2048),
            "createdAt" to FieldValue.serverTimestamp()
        )
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    fun sendCallOffer(
        toUserId: String,
        callId: String,
        sdp: String,
        fromPublicKeyB64: String,
        fromPhoneNumber: String,
        fromDisplayName: String
    ): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || callId.isBlank() || sdp.isBlank()) return false
        val payload = buildMap<String, Any> {
            put("fromUserId", from)
            put("type", "call_offer")
            put("callId", callId.take(64))
            put("sdp", sdp.take(16384))
            if (fromPublicKeyB64.isNotBlank()) {
                put("fromPublicKeyB64", fromPublicKeyB64.take(512))
            }
            if (fromPhoneNumber.isNotBlank()) {
                put("fromPhoneNumber", fromPhoneNumber.take(64))
            }
            if (fromDisplayName.isNotBlank()) {
                put("fromDisplayName", fromDisplayName.take(128))
            }
            put("createdAt", FieldValue.serverTimestamp())
        }
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    fun sendCallAnswer(toUserId: String, callId: String, sdp: String): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || callId.isBlank() || sdp.isBlank()) return false
        val payload = mapOf<String, Any>(
            "fromUserId" to from,
            "type" to "call_answer",
            "callId" to callId.take(64),
            "sdp" to sdp.take(16384),
            "createdAt" to FieldValue.serverTimestamp()
        )
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    fun sendCallIceCandidate(toUserId: String, callId: String, ice: IcePayload): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || callId.isBlank() || ice.candidate.isBlank()) return false
        val payload = mapOf<String, Any>(
            "fromUserId" to from,
            "type" to "call_ice",
            "callId" to callId.take(64),
            "sdpMid" to ice.sdpMid.take(64),
            "sdpMLineIndex" to ice.sdpMLineIndex,
            "candidate" to ice.candidate.take(2048),
            "createdAt" to FieldValue.serverTimestamp()
        )
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    fun sendCallEnd(toUserId: String, callId: String): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || callId.isBlank()) return false
        val payload = mapOf<String, Any>(
            "fromUserId" to from,
            "type" to "call_end",
            "callId" to callId.take(64),
            "createdAt" to FieldValue.serverTimestamp()
        )
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    fun sendCallDecline(toUserId: String, callId: String): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || callId.isBlank()) return false
        val payload = mapOf<String, Any>(
            "fromUserId" to from,
            "type" to "call_decline",
            "callId" to callId.take(64),
            "createdAt" to FieldValue.serverTimestamp()
        )
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    fun sendCallRecordingState(toUserId: String, callId: String, isRecording: Boolean): Boolean {
        val from = currentUserId ?: return false
        if (toUserId.isBlank() || callId.isBlank()) return false
        val payload = mapOf<String, Any>(
            "fromUserId" to from,
            "type" to if (isRecording) "call_rec_start" else "call_rec_stop",
            "callId" to callId.take(64),
            "createdAt" to FieldValue.serverTimestamp()
        )
        enqueueSignalWrite(toUserId, payload)
        return true
    }

    private fun enqueueSignalWrite(toUserId: String, payload: Map<String, Any>) {
        val signalId = "sig_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val docRef = db.collection("users")
            .document(toUserId)
            .collection("signals")
            .document(signalId)
        val path = docRef.path
        scope.launch(Dispatchers.IO) {
            try {
                docRef.set(payload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, path)
            }
        }
    }

    private fun handleIncomingSignalDoc(myUserId: String, doc: DocumentSnapshot) {
        if (!processedSignalIds.add(doc.id)) return
        if (processedSignalIds.size > 512) {
            processedSignalIds.clear()
            processedSignalIds.add(doc.id)
        }

        val fromUserId = doc.getString("fromUserId").orEmpty()
        val type = doc.getString("type").orEmpty()
        if (fromUserId.isNotBlank() && fromUserId != myUserId) {
            when (type) {
                "offer" -> {
                    val sdp = doc.getString("sdp").orEmpty()
                    val pub = doc.getString("fromPublicKeyB64")?.ifBlank { null }
                    if (sdp.isNotBlank()) listener.onRemoteOffer(fromUserId, sdp, pub)
                }
                "answer" -> {
                    val sdp = doc.getString("sdp").orEmpty()
                    val pub = doc.getString("fromPublicKeyB64")?.ifBlank { null }
                    if (sdp.isNotBlank()) listener.onRemoteAnswer(fromUserId, sdp, pub)
                }
                "ice" -> {
                    val candidate = doc.getString("candidate").orEmpty()
                    if (candidate.isNotBlank()) {
                        val sdpMid = doc.getString("sdpMid").orEmpty()
                        val sdpMLineIndex = (doc.get("sdpMLineIndex") as? Number)?.toInt() ?: 0
                        listener.onRemoteIceCandidate(
                            fromUserId,
                            IcePayload(
                                sdpMid = sdpMid,
                                sdpMLineIndex = sdpMLineIndex,
                                candidate = candidate
                            )
                        )
                    }
                }
                "call_offer" -> {
                    val sdp = doc.getString("sdp").orEmpty()
                    val callId = doc.getString("callId").orEmpty()
                    val pub = doc.getString("fromPublicKeyB64")?.ifBlank { null }
                    val phone = doc.getString("fromPhoneNumber").orEmpty()
                    val dname = doc.getString("fromDisplayName").orEmpty()
                    if (sdp.isNotBlank() && callId.isNotBlank()) {
                        listener.onRemoteCallOffer(
                            CallSignalOffer(
                                callId = callId,
                                fromUserId = fromUserId,
                                sdp = sdp,
                                fromPublicKeyB64 = pub,
                                fromPhoneNumber = phone,
                                fromDisplayName = dname
                            )
                        )
                    }
                }
                "call_answer" -> {
                    val sdp = doc.getString("sdp").orEmpty()
                    val callId = doc.getString("callId").orEmpty()
                    if (sdp.isNotBlank() && callId.isNotBlank()) {
                        listener.onRemoteCallAnswer(fromUserId, callId, sdp)
                    }
                }
                "call_ice" -> {
                    val callId = doc.getString("callId").orEmpty()
                    val candidate = doc.getString("candidate").orEmpty()
                    if (callId.isNotBlank() && candidate.isNotBlank()) {
                        val sdpMid = doc.getString("sdpMid").orEmpty()
                        val sdpMLineIndex = (doc.get("sdpMLineIndex") as? Number)?.toInt() ?: 0
                        listener.onRemoteCallIceCandidate(
                            fromUserId,
                            callId,
                            IcePayload(
                                sdpMid = sdpMid,
                                sdpMLineIndex = sdpMLineIndex,
                                candidate = candidate
                            )
                        )
                    }
                }
                "call_end" -> {
                    val callId = doc.getString("callId").orEmpty()
                    if (callId.isNotBlank()) listener.onRemoteCallEnd(fromUserId, callId)
                }
                "call_decline" -> {
                    val callId = doc.getString("callId").orEmpty()
                    if (callId.isNotBlank()) listener.onRemoteCallDecline(fromUserId, callId)
                }
                "call_rec_start" -> {
                    val callId = doc.getString("callId").orEmpty()
                    if (callId.isNotBlank()) listener.onRemoteCallRecordingChanged(fromUserId, callId, true)
                }
                "call_rec_stop" -> {
                    val callId = doc.getString("callId").orEmpty()
                    if (callId.isNotBlank()) listener.onRemoteCallRecordingChanged(fromUserId, callId, false)
                }
            }
        }

        val path = doc.reference.path
        scope.launch(Dispatchers.IO) {
            try {
                doc.reference.delete().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.DELETE, path)
            }
        }
    }
}

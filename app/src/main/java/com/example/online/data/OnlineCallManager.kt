package com.example.online.data

import android.content.Context
import com.example.R
import com.example.online.service.IncomingCallOverlayWindow
import com.example.online.service.OnlineNotificationHelper
import com.example.online.webrtc.CallRingtonePlayer
import com.example.online.webrtc.CallSignalOffer
import com.example.online.webrtc.CallVoiceAnnouncer
import com.example.online.webrtc.WebRtcPeerManager
import com.example.online.webrtc.WebRtcSignalingClient
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Manages voice call state machine, ringtones, voice announcements, 60-second no-answer
 * timeout, recording notifications, call logs, and overlay/notification call alerts.
 */
internal class OnlineCallManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: FirebaseFirestore,
    private val dao: OnlineDao,
    private val signalingClient: WebRtcSignalingClient,
    private val peerManager: WebRtcPeerManager,
    private val ringtonePlayer: CallRingtonePlayer,
    private val voiceAnnouncer: CallVoiceAnnouncer,
    private val sessionFlow: StateFlow<OnlineAuthSession?>,
    private val isNetworkOnline: () -> Boolean,
    private val isCallNotificationsEnabled: () -> Boolean,
    private val resolveLocalContactDisplayName: suspend (String, String) -> String,
    private val emitEvent: (String) -> Unit
) {
    private val _callState = MutableStateFlow<OnlineCallState?>(null)
    val callState: StateFlow<OnlineCallState?> = _callState.asStateFlow()

    @Volatile
    private var pendingIncomingCallOffer: CallSignalOffer? = null
    private var noAnswerTimeoutJob: Job? = null

    fun resetForSignOutOrClose() {
        noAnswerTimeoutJob?.cancel()
        noAnswerTimeoutJob = null
        ringtonePlayer.stop()
        voiceAnnouncer.stop()
        cancelIncomingCallAlerts()
        pendingIncomingCallOffer = null
        _callState.value = null
    }

    fun onAppEnteredBackground() {
        val current = _callState.value
        if (current != null && !current.isOutgoing && current.status == OnlineCallStatus.INCOMING_RINGING) {
            showIncomingCallAlerts(
                callId = current.callId,
                peerUserId = current.peerUserId,
                displayName = current.peerDisplayName,
                phoneNumber = current.peerPhoneNumber
            )
        }
    }

    fun showIncomingCallAlerts(callId: String, peerUserId: String, displayName: String, phoneNumber: String) {
        if (OnlineNotificationHelper.canDrawOverlays(context)) {
            IncomingCallOverlayWindow.show(context, callId, peerUserId, displayName, phoneNumber)
        }
        if (isCallNotificationsEnabled()) {
            OnlineNotificationHelper.showIncomingCallNotification(context, callId, peerUserId, displayName, phoneNumber)
        }
    }

    fun cancelIncomingCallAlerts() {
        OnlineNotificationHelper.cancelIncomingCallNotification(context)
        IncomingCallOverlayWindow.dismiss(context)
    }

    fun handleIncomingCallOffer(offer: CallSignalOffer) {
        val existing = _callState.value
        if (existing != null && existing.callId != offer.callId) {
            signalingClient.sendCallDecline(offer.fromUserId, offer.callId)
            return
        }
        voiceAnnouncer.stop()
        pendingIncomingCallOffer = offer
        ringtonePlayer.startIncomingRingtone()
        scope.launch(Dispatchers.IO) {
            val contact = dao.getContact(offer.fromUserId)
            val conv = dao.getConversation(offer.fromUserId)
            var profilePhone = ""
            var profileDisplay = ""
            if (offer.fromPhoneNumber.isBlank() || contact == null) {
                try {
                    val doc = db.collection("profiles").document(offer.fromUserId).get().await()
                    if (doc.exists()) {
                        profilePhone = doc.getString("username").orEmpty()
                        profileDisplay = doc.getString("displayName").orEmpty()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            val realPhone = offer.fromPhoneNumber
                .ifBlank { contact?.username.orEmpty() }
                .ifBlank { conv?.peerUsername.orEmpty() }
                .ifBlank { profilePhone }
            val fallbackName = offer.fromDisplayName
                .ifBlank { contact?.displayName.orEmpty() }
                .ifBlank { conv?.peerDisplayName.orEmpty() }
                .ifBlank { profileDisplay }
                .ifBlank { realPhone.ifBlank { "Online User" } }
            val resolvedName = resolveLocalContactDisplayName(realPhone, fallbackName)

            if (pendingIncomingCallOffer?.callId != offer.callId) return@launch

            _callState.value = OnlineCallState(
                callId = offer.callId,
                peerUserId = offer.fromUserId,
                peerDisplayName = resolvedName,
                peerPhoneNumber = realPhone,
                isOutgoing = false,
                status = OnlineCallStatus.INCOMING_RINGING,
                statusNote = "Incoming Online Call"
            )

            if (!OnlineRepositoryProvider.isAppInForeground.value) {
                showIncomingCallAlerts(offer.callId, offer.fromUserId, resolvedName, realPhone)
            }
        }
    }

    fun onRemoteCallAnswer(fromUserId: String, callId: String, sdp: String) {
        val current = _callState.value ?: return
        if (current.callId == callId && current.peerUserId == fromUserId) {
            noAnswerTimeoutJob?.cancel()
            noAnswerTimeoutJob = null
            ringtonePlayer.stop()
            _callState.value = current.copy(
                status = OnlineCallStatus.CONNECTING,
                statusNote = "Connecting…"
            )
            peerManager.handleSignaledCallAnswer(fromUserId, callId, sdp)
        }
    }

    fun onRemoteCallEnd(fromUserId: String, callId: String) {
        val current = _callState.value
        val pending = pendingIncomingCallOffer
        if (current?.callId != callId && pending?.callId != callId) return
        noAnswerTimeoutJob?.cancel()
        noAnswerTimeoutJob = null
        ringtonePlayer.stop()
        voiceAnnouncer.stop()
        cancelIncomingCallAlerts()
        pendingIncomingCallOffer = null
        val savedRecording = peerManager.endVoiceCall()
        _callState.value = null

        val wasIncomingRinging = (current?.status == OnlineCallStatus.INCOMING_RINGING && !current.isOutgoing) ||
            (current == null && pending != null)
        val now = System.currentTimeMillis()
        if (wasIncomingRinging) {
            val peerName = current?.peerDisplayName
                ?: pending?.fromDisplayName?.ifBlank { pending.fromPhoneNumber }.orEmpty()
                    .ifBlank { "Online User" }
            val peerPhone = current?.peerPhoneNumber ?: pending?.fromPhoneNumber.orEmpty()
            recordCallLog(
                callId, fromUserId, peerName, peerPhone, false, OnlineCallOutcome.MISSED,
                current?.startedAtMs ?: now, now, 0, null, false
            )
            if (isCallNotificationsEnabled()) {
                OnlineNotificationHelper.showMissedCallNotification(context, callId, fromUserId, peerName, peerPhone)
            }
            emitEvent("Missed Online Call from $peerName")
        } else if (current != null) {
            val durationSec = current.connectedAtMs?.let { ((now - it) / 1000L).toInt().coerceAtLeast(0) } ?: 0
            val outcome = when {
                current.connectedAtMs != null ->
                    if (current.isOutgoing) OnlineCallOutcome.OUTGOING_ANSWERED else OnlineCallOutcome.INCOMING_ANSWERED
                current.isOutgoing -> OnlineCallOutcome.NO_ANSWER
                else -> OnlineCallOutcome.MISSED
            }
            recordCallLog(
                callId, current.peerUserId, current.peerDisplayName, current.peerPhoneNumber,
                current.isOutgoing, outcome, current.startedAtMs, now, durationSec,
                savedRecording?.absolutePath, outcome != OnlineCallOutcome.MISSED
            )
            emitEvent(
                if (savedRecording != null) "Online Call ended · Saved ${savedRecording.name}"
                else "Online Call ended"
            )
        }
    }

    fun onRemoteCallDecline(fromUserId: String, callId: String) {
        val current = _callState.value ?: return
        if (current.callId != callId || current.peerUserId != fromUserId) return
        noAnswerTimeoutJob?.cancel()
        noAnswerTimeoutJob = null
        ringtonePlayer.stop()
        voiceAnnouncer.stop()
        cancelIncomingCallAlerts()
        pendingIncomingCallOffer = null
        val savedRecording = peerManager.endVoiceCall()
        _callState.value = null
        recordCallLog(
            callId, current.peerUserId, current.peerDisplayName, current.peerPhoneNumber,
            current.isOutgoing, OnlineCallOutcome.DECLINED, current.startedAtMs,
            System.currentTimeMillis(), 0, savedRecording?.absolutePath, true
        )
        emitEvent(
            if (savedRecording != null) "${current.peerDisplayName} declined · Saved ${savedRecording.name}"
            else "${current.peerDisplayName} declined the Online Call"
        )
    }

    fun onRemoteCallRecordingChanged(fromUserId: String, callId: String, isRecording: Boolean) {
        val current = _callState.value ?: return
        if (current.callId != callId || current.peerUserId != fromUserId) return
        val now = System.currentTimeMillis()
        _callState.value = current.copy(
            isPeerRecording = isRecording,
            peerRecordingStartedAtMs = if (isRecording) now else null
        )
        emitEvent(
            if (isRecording) "${current.peerDisplayName} started recording this call"
            else "${current.peerDisplayName} stopped recording this call"
        )
        voiceAnnouncer.speak(
            if (isRecording) "Call recording started" else "Call recording stopped",
            maxWaitMs = 2800L
        ) {}
    }

    suspend fun startOnlineCall(
        peerUserId: String,
        peerDisplayName: String,
        peerPhoneNumber: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val me = sessionFlow.value ?: return@withContext Result.failure(
            IllegalStateException("Please sign in with Google first.")
        )
        if (_callState.value != null) {
            return@withContext Result.failure(IllegalStateException("Another call is already active."))
        }
        voiceAnnouncer.stop()
        val contact = dao.getContact(peerUserId)
        val conv = dao.getConversation(peerUserId)
        var remoteOnline: Boolean? = if (peerManager.isPeerConnected(peerUserId)) true else null
        var remotePhone = ""
        if (isNetworkOnline()) {
            runCatching {
                val doc = db.collection("profiles").document(peerUserId).get().await()
                if (doc.exists()) {
                    remotePhone = doc.getString("username").orEmpty()
                    if (remoteOnline == null) {
                        remoteOnline = doc.getBoolean("isOnline")
                    }
                    val lastSeen = (doc.get("lastSeenAt") as? Number)?.toLong() ?: 0L
                    val isOnlineVal = doc.getBoolean("isOnline") ?: false
                    dao.updateContactPresence(peerUserId, isOnlineVal, lastSeen)
                }
            }
        }
        val resolvedPhone = peerPhoneNumber
            .ifBlank { contact?.username.orEmpty() }
            .ifBlank { conv?.peerUsername.orEmpty() }
            .ifBlank { remotePhone }
        val resolvedName = resolveLocalContactDisplayName(
            resolvedPhone,
            peerDisplayName.ifBlank { contact?.displayName ?: resolvedPhone.ifBlank { peerUserId } }
        )
        val callId = "call_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val now = System.currentTimeMillis()

        val isPeerOffline = !isNetworkOnline() || (remoteOnline == false) ||
            (remoteOnline == null && contact?.isOnline == false)
        if (isPeerOffline) {
            val statusLabel = if (!isNetworkOnline()) "No Internet Connection" else "Not reachable"
            val voicePrompt = if (!isNetworkOnline()) {
                "You are offline. Turn on Wi-Fi or mobile data to place an Online Call."
            } else {
                context.getString(R.string.online_not_reachable)
            }
            _callState.value = OnlineCallState(
                callId = callId,
                peerUserId = peerUserId,
                peerDisplayName = resolvedName,
                peerPhoneNumber = resolvedPhone,
                isOutgoing = true,
                status = OnlineCallStatus.ENDED,
                startedAtMs = now,
                statusNote = statusLabel,
                isTerminating = true
            )
            recordCallLog(
                callId, peerUserId, resolvedName, resolvedPhone, true,
                OnlineCallOutcome.NOT_REACHABLE, now, now, 0, null, true
            )
            voiceAnnouncer.speak(voicePrompt) {
                if (_callState.value?.callId == callId) {
                    _callState.value = null
                }
            }
            return@withContext Result.success(Unit)
        }

        _callState.value = OnlineCallState(
            callId = callId,
            peerUserId = peerUserId,
            peerDisplayName = resolvedName,
            peerPhoneNumber = resolvedPhone,
            isOutgoing = true,
            status = OnlineCallStatus.OUTGOING_RINGING,
            startedAtMs = now,
            statusNote = "Calling…"
        )
        ringtonePlayer.startOutgoingRingback()
        noAnswerTimeoutJob?.cancel()
        noAnswerTimeoutJob = scope.launch(Dispatchers.IO) {
            delay(OnlineChatRepository.OUTGOING_RING_TIMEOUT_MS)
            handleOutgoingNoAnswerTimeout(callId)
        }
        val result = peerManager.startVoiceCall(callId, peerUserId, me.username, me.displayName)
        if (result.isFailure) {
            noAnswerTimeoutJob?.cancel()
            noAnswerTimeoutJob = null
            ringtonePlayer.stop()
            _callState.value = null
        }
        result
    }

    suspend fun answerOnlineCall(expectedCallId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val current = _callState.value
        if (expectedCallId != null && current != null && current.callId == expectedCallId &&
            (current.status == OnlineCallStatus.CONNECTING || current.status == OnlineCallStatus.ACTIVE)
        ) {
            return@withContext Result.success(Unit)
        }
        val offer = pendingIncomingCallOffer
            ?: return@withContext Result.failure(IllegalStateException("No incoming call to answer"))
        if (expectedCallId != null && offer.callId != expectedCallId) {
            return@withContext Result.failure(IllegalStateException("Call ended"))
        }
        val activeState = current ?: return@withContext Result.failure(IllegalStateException("Call ended"))
        noAnswerTimeoutJob?.cancel()
        noAnswerTimeoutJob = null
        ringtonePlayer.stop()
        voiceAnnouncer.stop()
        cancelIncomingCallAlerts()
        _callState.value = activeState.copy(
            status = OnlineCallStatus.CONNECTING,
            statusNote = "Connecting…"
        )
        val result = peerManager.answerVoiceCall(offer.callId, offer.fromUserId, offer.sdp)
        if (result.isFailure) {
            declineOrEndOnlineCall()
        }
        result
    }

    fun declineOrEndOnlineCall() {
        noAnswerTimeoutJob?.cancel()
        noAnswerTimeoutJob = null
        ringtonePlayer.stop()
        voiceAnnouncer.stop()
        cancelIncomingCallAlerts()
        val current = _callState.value
        val pending = pendingIncomingCallOffer
        pendingIncomingCallOffer = null
        if (current != null) {
            if (current.isRecording) {
                signalingClient.sendCallRecordingState(current.peerUserId, current.callId, false)
            }
            if (!current.isTerminating) {
                if (current.status == OnlineCallStatus.INCOMING_RINGING && !current.isOutgoing) {
                    signalingClient.sendCallDecline(current.peerUserId, current.callId)
                } else {
                    signalingClient.sendCallEnd(current.peerUserId, current.callId)
                }
            }
        } else if (pending != null) {
            signalingClient.sendCallDecline(pending.fromUserId, pending.callId)
        }
        val savedRecording = peerManager.endVoiceCall()
        _callState.value = null
        val now = System.currentTimeMillis()
        if (current != null && !current.isTerminating) {
            val outcome = when {
                current.connectedAtMs != null ->
                    if (current.isOutgoing) OnlineCallOutcome.OUTGOING_ANSWERED else OnlineCallOutcome.INCOMING_ANSWERED
                current.status == OnlineCallStatus.INCOMING_RINGING && !current.isOutgoing ->
                    OnlineCallOutcome.DECLINED
                current.isOutgoing -> OnlineCallOutcome.NO_ANSWER
                else -> OnlineCallOutcome.MISSED
            }
            val durationSec = current.connectedAtMs?.let { ((now - it) / 1000L).toInt().coerceAtLeast(0) } ?: 0
            recordCallLog(
                current.callId, current.peerUserId, current.peerDisplayName, current.peerPhoneNumber,
                current.isOutgoing, outcome, current.startedAtMs, now, durationSec,
                savedRecording?.absolutePath, true
            )
        }
        if (savedRecording != null) {
            emitEvent("Recording saved: ${savedRecording.name}")
        }
    }

    fun toggleCallMute() {
        val current = _callState.value ?: return
        val nextMuted = !current.isMuted
        peerManager.setVoiceCallMuted(nextMuted)
        _callState.value = current.copy(isMuted = nextMuted)
    }

    fun toggleCallSpeaker() {
        val current = _callState.value ?: return
        val nextSpeaker = !current.isSpeakerOn
        peerManager.setVoiceCallSpeaker(nextSpeaker)
        _callState.value = current.copy(isSpeakerOn = nextSpeaker)
    }

    fun toggleCallRecording() {
        val current = _callState.value ?: return
        if (current.status == OnlineCallStatus.INCOMING_RINGING ||
            current.status == OnlineCallStatus.ENDED ||
            current.status == OnlineCallStatus.FAILED
        ) return
        if (current.isRecording) {
            val savedFile = peerManager.stopCallRecording()
            signalingClient.sendCallRecordingState(current.peerUserId, current.callId, false)
            _callState.value = current.copy(isRecording = false, recordingStartedAtMs = null)
            voiceAnnouncer.speak("Call recording stopped", maxWaitMs = 2800L) {}
            emitEvent(
                if (savedFile != null) "Recording stopped & saved: ${savedFile.name}"
                else "Recording stopped"
            )
        } else {
            peerManager.startCallRecording()
                .onSuccess {
                    signalingClient.sendCallRecordingState(current.peerUserId, current.callId, true)
                    _callState.value = current.copy(
                        isRecording = true,
                        recordingStartedAtMs = System.currentTimeMillis()
                    )
                    voiceAnnouncer.speak("Call recording started", maxWaitMs = 2800L) {}
                    emitEvent("Call recording started · Both participants notified")
                }
                .onFailure { err ->
                    emitEvent(err.message ?: "Unable to record call")
                }
        }
    }

    suspend fun retryOnlineCall(): Result<Unit> {
        val current = _callState.value
            ?: return Result.failure(IllegalStateException("No call to retry"))
        val peerUserId = current.peerUserId
        val peerDisplayName = current.peerDisplayName
        val peerPhoneNumber = current.peerPhoneNumber
        noAnswerTimeoutJob?.cancel()
        noAnswerTimeoutJob = null
        ringtonePlayer.stop()
        voiceAnnouncer.stop()
        cancelIncomingCallAlerts()
        if (current.isRecording) {
            signalingClient.sendCallRecordingState(peerUserId, current.callId, false)
        }
        signalingClient.sendCallEnd(peerUserId, current.callId)
        peerManager.endVoiceCall()
        _callState.value = null
        return startOnlineCall(peerUserId, peerDisplayName, peerPhoneNumber)
    }

    fun onVoiceCallConnectionStateChanged(
        callId: String,
        peerUserId: String,
        state: OnlineCallConnectionState,
        error: String?
    ) {
        val current = _callState.value ?: return
        if (current.callId != callId || current.peerUserId != peerUserId) return
        when (state) {
            OnlineCallConnectionState.CONNECTING -> {
                _callState.value = current.copy(
                    status = if (current.connectedAtMs != null) OnlineCallStatus.ACTIVE else OnlineCallStatus.CONNECTING,
                    connectionState = OnlineCallConnectionState.CONNECTING,
                    statusNote = "Connecting…",
                    errorMessage = null
                )
            }
            OnlineCallConnectionState.CONNECTED -> {
                _callState.value = current.copy(
                    status = OnlineCallStatus.ACTIVE,
                    connectionState = OnlineCallConnectionState.CONNECTED,
                    connectedAtMs = current.connectedAtMs ?: System.currentTimeMillis(),
                    statusNote = "Connected",
                    errorMessage = null
                )
            }
            OnlineCallConnectionState.FAILED -> {
                noAnswerTimeoutJob?.cancel()
                noAnswerTimeoutJob = null
                ringtonePlayer.stop()
                _callState.value = current.copy(
                    status = OnlineCallStatus.FAILED,
                    connectionState = OnlineCallConnectionState.FAILED,
                    statusNote = "Failed",
                    errorMessage = error ?: "Could not connect on this network. Tap Retry."
                )
                emitEvent(error ?: "Call connection failed. Tap Retry.")
            }
        }
    }

    fun onVoiceCallConnected(callId: String, peerUserId: String) {
        val current = _callState.value ?: return
        if (current.callId == callId && current.peerUserId == peerUserId) {
            noAnswerTimeoutJob?.cancel()
            noAnswerTimeoutJob = null
            ringtonePlayer.stop()
            voiceAnnouncer.stop()
            cancelIncomingCallAlerts()
            _callState.value = current.copy(
                status = OnlineCallStatus.ACTIVE,
                connectionState = OnlineCallConnectionState.CONNECTED,
                connectedAtMs = current.connectedAtMs ?: System.currentTimeMillis(),
                statusNote = "Connected",
                errorMessage = null
            )
        }
    }

    fun onVoiceCallDisconnected(callId: String, reason: String) {
        val current = _callState.value ?: return
        if (current.callId != callId) return
        noAnswerTimeoutJob?.cancel()
        noAnswerTimeoutJob = null
        ringtonePlayer.stop()
        cancelIncomingCallAlerts()
        pendingIncomingCallOffer = null
        val savedRecording = peerManager.consumeLastSavedRecording()
        if (!current.isTerminating) {
            _callState.value = null
            val now = System.currentTimeMillis()
            val outcome = when {
                current.connectedAtMs != null ->
                    if (current.isOutgoing) OnlineCallOutcome.OUTGOING_ANSWERED else OnlineCallOutcome.INCOMING_ANSWERED
                current.isOutgoing -> OnlineCallOutcome.NO_ANSWER
                else -> OnlineCallOutcome.MISSED
            }
            val durationSec = current.connectedAtMs?.let { ((now - it) / 1000L).toInt().coerceAtLeast(0) } ?: 0
            recordCallLog(
                callId, current.peerUserId, current.peerDisplayName, current.peerPhoneNumber,
                current.isOutgoing, outcome, current.startedAtMs, now, durationSec,
                savedRecording?.absolutePath, outcome != OnlineCallOutcome.MISSED
            )
        }
        emitEvent(
            if (savedRecording != null) "Online Call ended: $reason · Saved ${savedRecording.name}"
            else "Online Call ended: $reason"
        )
    }

    suspend fun markMissedCallsSeen() = withContext(Dispatchers.IO) { dao.markMissedCallsSeen() }
    suspend fun deleteCallLog(callId: String) = withContext(Dispatchers.IO) { dao.deleteCallLog(callId) }
    suspend fun clearCallLogs() = withContext(Dispatchers.IO) { dao.clearCallLogs() }

    private fun handleOutgoingNoAnswerTimeout(callId: String) {
        val current = _callState.value ?: return
        if (current.callId != callId || current.status != OnlineCallStatus.OUTGOING_RINGING) return
        ringtonePlayer.stop()
        signalingClient.sendCallEnd(current.peerUserId, callId)
        val savedRecording = peerManager.endVoiceCall()
        val now = System.currentTimeMillis()
        recordCallLog(
            callId, current.peerUserId, current.peerDisplayName, current.peerPhoneNumber,
            true, OnlineCallOutcome.NO_ANSWER, current.startedAtMs, now, 0,
            savedRecording?.absolutePath, true
        )
        _callState.value = current.copy(
            status = OnlineCallStatus.ENDED,
            statusNote = "No answer",
            isTerminating = true
        )
        voiceAnnouncer.speak(context.getString(R.string.online_no_answer)) {
            if (_callState.value?.callId == callId) {
                _callState.value = null
            }
        }
    }

    private fun recordCallLog(
        callId: String,
        peerUserId: String,
        peerDisplayName: String,
        peerPhoneNumber: String,
        isOutgoing: Boolean,
        outcome: OnlineCallOutcome,
        startedAt: Long,
        endedAt: Long,
        durationSeconds: Int,
        recordingPath: String?,
        isSeen: Boolean
    ) {
        scope.launch(Dispatchers.IO) {
            dao.insertCallLog(
                OnlineCallLogEntity(
                    callId = callId,
                    peerUserId = peerUserId,
                    peerDisplayName = peerDisplayName.ifBlank { peerPhoneNumber.ifBlank { "Online User" } },
                    peerPhoneNumber = peerPhoneNumber,
                    isOutgoing = isOutgoing,
                    outcome = outcome.name,
                    startedAt = startedAt,
                    endedAt = endedAt,
                    durationSeconds = durationSeconds,
                    recordingPath = recordingPath,
                    isSeen = isSeen
                )
            )
        }
    }
}

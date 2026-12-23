package com.example.online.ui

import android.app.Application
import android.net.Uri
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.normalizeAddressKey
import com.example.online.data.FileTransferProgress
import com.example.online.data.ManualPairingState
import com.example.online.data.OnlineAuthSession
import com.example.online.data.OnlineCallLogEntity
import com.example.online.data.OnlineCallState
import com.example.online.data.OnlineChatRepository
import com.example.online.data.OnlineContactEntity
import com.example.online.data.OnlineConversationEntity
import com.example.online.data.OnlineDirectoryUser
import com.example.online.data.OnlineHubSection
import com.example.online.data.OnlineMessageEntity
import com.example.online.data.OnlineRepositoryProvider
import com.example.online.data.PeerConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineChatViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: OnlineChatRepository = OnlineRepositoryProvider.getInstance(application)

    val session: StateFlow<OnlineAuthSession?> = repository.session
    val peerStatuses: StateFlow<Map<String, PeerConnectionStatus>> = repository.peerStatuses
    val signalingConnected: StateFlow<Boolean> = repository.signalingConnected
    val isNetworkOnline: StateFlow<Boolean> = repository.isNetworkOnline
    val networkTypeLabel: StateFlow<String> = repository.networkTypeLabel
    val isBackgroundOnlineEnabled: StateFlow<Boolean> = repository.isBackgroundOnlineEnabled
    val isCallNotificationsEnabled: StateFlow<Boolean> = repository.isCallNotificationsEnabled
    val activeTransfers: StateFlow<Map<String, FileTransferProgress>> = repository.activeTransfers
    val repoEvents: StateFlow<String?> = repository.events
    val callState: StateFlow<OnlineCallState?> = repository.callState
    val discoveredPeersByAddressKey: StateFlow<Map<String, OnlineDirectoryUser>> =
        repository.discoveredPeersByAddressKey

    val isSignalingConfigured: Boolean get() = repository.isSignalingConfigured()

    val contacts: StateFlow<List<OnlineContactEntity>> = repository.contactsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversations: StateFlow<List<OnlineConversationEntity>> = repository.conversationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val callLogs: StateFlow<List<OnlineCallLogEntity>> = repository.callLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unseenMissedCallCount: StateFlow<Int> = repository.unseenMissedCallCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _hubSection = MutableStateFlow(OnlineHubSection.CHATS)
    val hubSection: StateFlow<OnlineHubSection> = _hubSection.asStateFlow()

    private val _activeConversation = MutableStateFlow<OnlineConversationEntity?>(null)
    val activeConversation: StateFlow<OnlineConversationEntity?> = _activeConversation.asStateFlow()

    val activeMessages: StateFlow<List<OnlineMessageEntity>> = _activeConversation
        .flatMapLatest { conv ->
            if (conv == null) flowOf(emptyList()) else repository.observeMessages(conv.peerUserId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Unified SMS <-> Online inline conversation state for the open SMS ChatScreen
    private val _boundAddressKey = MutableStateFlow<String?>(null)
    private val _boundOnlineUser = MutableStateFlow<OnlineDirectoryUser?>(null)
    val boundOnlineUser: StateFlow<OnlineDirectoryUser?> = _boundOnlineUser.asStateFlow()

    private val _isCheckingOnlineUser = MutableStateFlow(false)
    val isCheckingOnlineUser: StateFlow<Boolean> = _isCheckingOnlineUser.asStateFlow()

    private val _boundOnlineConversation = MutableStateFlow<OnlineConversationEntity?>(null)
    val boundOnlineConversation: StateFlow<OnlineConversationEntity?> =
        _boundOnlineConversation.asStateFlow()

    val boundOnlineMessages: StateFlow<List<OnlineMessageEntity>> = _boundOnlineConversation
        .flatMapLatest { conv ->
            if (conv == null) flowOf(emptyList()) else repository.observeMessages(conv.peerUserId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<OnlineDirectoryUser>>(emptyList())
    val searchResults: StateFlow<List<OnlineDirectoryUser>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _isUpdatingPhone = MutableStateFlow(false)
    val isUpdatingPhone: StateFlow<Boolean> = _isUpdatingPhone.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _manualPairing = MutableStateFlow<ManualPairingState?>(null)
    val manualPairing: StateFlow<ManualPairingState?> = _manualPairing.asStateFlow()

    private val _showVerifyKeyFor = MutableStateFlow<OnlineConversationEntity?>(null)
    val showVerifyKeyFor: StateFlow<OnlineConversationEntity?> = _showVerifyKeyFor.asStateFlow()

    init {
        viewModelScope.launch {
            repository.restoreSession()
        }
        viewModelScope.launch {
            repoEvents.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    _statusMessage.value = msg
                    repository.consumeEvent()
                }
            }
        }
    }

    override fun onCleared() {
        // Keep shared repository signaling alive for background availability
        super.onCleared()
    }

    fun onGoogleSignInCompleted() {
        viewModelScope.launch {
            repository.restoreSession()
        }
    }

    fun setBackgroundOnlineEnabled(enabled: Boolean) {
        repository.setBackgroundOnlineEnabled(enabled)
    }

    fun setCallNotificationsEnabled(enabled: Boolean) {
        repository.setCallNotificationsEnabled(enabled)
    }

    fun selectHubSection(section: OnlineHubSection) {
        _hubSection.value = section
        when (section) {
            OnlineHubSection.CONTACTS -> viewModelScope.launch { repository.refreshContactsPresence() }
            OnlineHubSection.CALLS -> viewModelScope.launch { repository.markMissedCallsSeen() }
            else -> Unit
        }
    }

    fun markMissedCallsSeen() {
        viewModelScope.launch { repository.markMissedCallsSeen() }
    }

    fun deleteCallLog(callId: String) {
        viewModelScope.launch { repository.deleteCallLog(callId) }
    }

    fun clearCallLogs() {
        viewModelScope.launch { repository.clearCallLogs() }
    }

    fun openConversationByPeerId(peerUserId: String) {
        viewModelScope.launch {
            val existing = repository.getConversationByPeerId(peerUserId)
            if (existing != null) {
                openConversation(existing)
            } else {
                _hubSection.value = OnlineHubSection.CHATS
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun updatePhoneUsername(rawPhone: String) {
        if (_isUpdatingPhone.value) return
        viewModelScope.launch {
            _isUpdatingPhone.value = true
            repository.updatePhoneUsername(rawPhone)
                .onSuccess { updated ->
                    _statusMessage.value = "Online number saved: ${updated.username}"
                }
                .onFailure { err ->
                    _statusMessage.value = err.message ?: "Unable to update phone number"
                }
            _isUpdatingPhone.value = false
        }
    }

    fun logout(credentialManager: CredentialManager? = null) {
        viewModelScope.launch {
            _activeConversation.value = null
            _searchResults.value = emptyList()
            _searchQuery.value = ""
            repository.logout(credentialManager)
            _statusMessage.value = "Signed out of Online Chat"
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun runUserSearch() {
        val q = _searchQuery.value.trim()
        if (q.isEmpty()) {
            _searchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isSearching.value = true
            repository.searchUsers(q)
                .onSuccess { list ->
                    _searchResults.value = list
                    if (list.isEmpty()) {
                        _statusMessage.value = "No registered user found for '$q'"
                    }
                }
                .onFailure { err ->
                    _statusMessage.value = err.message ?: "User search failed"
                }
            _isSearching.value = false
        }
    }

    fun addContact(user: OnlineDirectoryUser) {
        viewModelScope.launch {
            repository.addContact(user)
            _statusMessage.value = "Added ${user.displayName} (${user.username}) to Online contacts"
        }
    }

    fun removeContact(userId: String) {
        viewModelScope.launch {
            repository.removeContact(userId)
        }
    }

    fun refreshPresence() {
        viewModelScope.launch {
            repository.refreshContactsPresence()
            _statusMessage.value = "Presence refreshed"
        }
    }

    fun startChatWithUser(user: OnlineDirectoryUser) {
        viewModelScope.launch {
            val conv = repository.ensureConversation(user)
            openConversation(conv)
        }
    }

    fun startChatWithContact(contact: OnlineContactEntity) {
        viewModelScope.launch {
            val conv = repository.ensureConversationFromContact(contact)
            openConversation(conv)
        }
    }

    fun openConversation(conv: OnlineConversationEntity) {
        _activeConversation.value = conv
        viewModelScope.launch {
            repository.purgeExpiredMessages()
            val refreshed = repository.getConversationByPeerId(conv.peerUserId)
            if (refreshed != null && _activeConversation.value?.peerUserId == conv.peerUserId) {
                _activeConversation.value = refreshed
            }
            repository.clearUnread(conv.peerUserId)
            if (isSignalingConfigured && peerStatuses.value[conv.peerUserId] != PeerConnectionStatus.CONNECTED_P2P) {
                repository.connectPeerSignaled(conv.peerUserId, conv.peerPublicKeyB64)
            }
        }
    }

    fun closeConversation() {
        _activeConversation.value = null
    }

    fun deleteConversation(peerUserId: String) {
        viewModelScope.launch {
            repository.deleteConversation(peerUserId)
            if (_activeConversation.value?.peerUserId == peerUserId) {
                _activeConversation.value = null
            }
        }
    }

    fun connectDirectP2P(conv: OnlineConversationEntity) {
        viewModelScope.launch {
            if (isSignalingConfigured && signalingConnected.value) {
                repository.connectPeerSignaled(conv.peerUserId, conv.peerPublicKeyB64)
                    .onSuccess { _statusMessage.value = "Connecting…" }
                    .onFailure { _statusMessage.value = it.message ?: "Connection failed" }
            } else {
                openManualPairing(conv)
            }
        }
    }

    fun bindSmsThread(rawAddress: String?, forceRefresh: Boolean = false) {
        if (rawAddress.isNullOrBlank()) {
            _boundAddressKey.value = null
            _boundOnlineUser.value = null
            _boundOnlineConversation.value = null
            _isCheckingOnlineUser.value = false
            return
        }
        val addrKey = normalizeAddressKey(rawAddress)
        if (!forceRefresh && _boundAddressKey.value == addrKey &&
            (_boundOnlineUser.value != null || _isCheckingOnlineUser.value)
        ) {
            return
        }
        _boundAddressKey.value = addrKey
        _boundOnlineUser.value = null
        _boundOnlineConversation.value = null
        viewModelScope.launch {
            _isCheckingOnlineUser.value = true
            val found = repository.lookupOnlinePeerByAddress(rawAddress)
            if (_boundAddressKey.value == addrKey) {
                _boundOnlineUser.value = found
                if (found != null) {
                    val conv = repository.ensureConversation(found)
                    if (_boundAddressKey.value == addrKey) {
                        _boundOnlineConversation.value = conv
                        repository.clearUnread(conv.peerUserId)
                    }
                }
            }
            _isCheckingOnlineUser.value = false
        }
    }

    fun activateInlineOnlineChat() {
        val conv = _boundOnlineConversation.value ?: return
        viewModelScope.launch {
            repository.clearUnread(conv.peerUserId)
            if (isSignalingConfigured && peerStatuses.value[conv.peerUserId] != PeerConnectionStatus.CONNECTED_P2P) {
                repository.connectPeerSignaled(conv.peerUserId, conv.peerPublicKeyB64)
            }
        }
    }

    fun sendTextToConversation(
        conv: OnlineConversationEntity,
        text: String,
        replyToMessageId: String? = null,
        replyToPreview: String? = null
    ) {
        viewModelScope.launch {
            repository.sendTextMessage(conv, text, replyToMessageId, replyToPreview)
        }
    }

    fun sendVoiceNoteToConversation(conv: OnlineConversationEntity, file: File, durationSec: Int) {
        viewModelScope.launch {
            repository.sendVoiceNote(conv, file, durationSec)
                .onFailure { err -> _statusMessage.value = err.message ?: "Could not send voice note" }
        }
    }

    fun setDisappearTimerForConversation(conv: OnlineConversationEntity, seconds: Int) {
        viewModelScope.launch {
            repository.setDisappearTimer(conv, seconds)
            val refreshed = repository.getConversationByPeerId(conv.peerUserId)
            if (refreshed != null) {
                if (_activeConversation.value?.peerUserId == conv.peerUserId) {
                    _activeConversation.value = refreshed
                }
                if (_boundOnlineConversation.value?.peerUserId == conv.peerUserId) {
                    _boundOnlineConversation.value = refreshed
                }
            }
        }
    }

    fun deleteOnlineMessageForConversation(conv: OnlineConversationEntity, msg: OnlineMessageEntity) {
        viewModelScope.launch {
            repository.deleteMessage(conv.peerUserId, msg.messageId)
        }
    }

    fun retryMessageForConversation(conv: OnlineConversationEntity, msg: OnlineMessageEntity) {
        viewModelScope.launch { repository.retryMessage(conv, msg) }
    }

    fun sendFileToConversation(conv: OnlineConversationEntity, uri: Uri) {
        viewModelScope.launch {
            repository.sendFile(conv, uri)
                .onFailure { err -> _statusMessage.value = err.message ?: "Could not send file" }
        }
    }

    fun cancelTransferForConversation(conv: OnlineConversationEntity, fileId: String, messageId: String) {
        repository.cancelFileTransfer(conv.peerUserId, fileId, messageId)
    }

    fun sendTextMessage(text: String, replyToMessageId: String? = null, replyToPreview: String? = null) {
        val conv = _activeConversation.value ?: return
        sendTextToConversation(conv, text, replyToMessageId, replyToPreview)
    }

    fun sendVoiceNote(file: File, durationSec: Int) {
        val conv = _activeConversation.value ?: return
        sendVoiceNoteToConversation(conv, file, durationSec)
    }

    fun setDisappearTimer(seconds: Int) {
        val conv = _activeConversation.value ?: return
        setDisappearTimerForConversation(conv, seconds)
    }

    fun deleteOnlineMessage(msg: OnlineMessageEntity) {
        val conv = _activeConversation.value ?: return
        deleteOnlineMessageForConversation(conv, msg)
    }

    fun retryMessage(msg: OnlineMessageEntity) {
        val conv = _activeConversation.value ?: return
        retryMessageForConversation(conv, msg)
    }

    fun sendFile(uri: Uri) {
        val conv = _activeConversation.value ?: return
        sendFileToConversation(conv, uri)
    }

    fun cancelTransfer(fileId: String, messageId: String) {
        val conv = _activeConversation.value ?: return
        cancelTransferForConversation(conv, fileId, messageId)
    }

    // Online Voice Calls (always carries peer's real phone number)
    fun startOnlineCall(peerUserId: String, displayName: String, phoneNumber: String) {
        viewModelScope.launch {
            repository.startOnlineCall(peerUserId, displayName, phoneNumber)
                .onFailure { err ->
                    _statusMessage.value = err.message ?: "Unable to start Online Call"
                }
        }
    }

    private val _pendingAutoAnswerCallId = MutableStateFlow<String?>(null)
    val pendingAutoAnswerCallId: StateFlow<String?> = _pendingAutoAnswerCallId.asStateFlow()

    fun requestAutoAnswerCall(callId: String?) {
        _pendingAutoAnswerCallId.value = callId ?: ""
    }

    fun clearPendingAutoAnswerCall() {
        _pendingAutoAnswerCallId.value = null
    }

    fun answerOnlineCall(expectedCallId: String? = null) {
        viewModelScope.launch {
            repository.answerOnlineCall(expectedCallId)
                .onFailure { err ->
                    _statusMessage.value = err.message ?: "Unable to answer Online Call"
                }
        }
    }

    fun declineOrEndOnlineCall() {
        repository.declineOrEndOnlineCall()
    }

    fun retryOnlineCall() {
        viewModelScope.launch {
            repository.retryOnlineCall()
                .onFailure { err ->
                    _statusMessage.value = err.message ?: "Unable to retry Online Call"
                }
        }
    }

    fun toggleCallMute() {
        repository.toggleCallMute()
    }

    fun toggleCallSpeaker() {
        repository.toggleCallSpeaker()
    }

    fun toggleCallRecording() {
        repository.toggleCallRecording()
    }

    // Manual zero-server WebRTC pairing
    fun openManualPairing(conv: OnlineConversationEntity) {
        _manualPairing.value = ManualPairingState(
            peerUserId = conv.peerUserId,
            peerDisplayName = conv.peerDisplayName,
            statusMessage = "Share a pairing code with your contact to connect directly."
        )
    }

    fun dismissManualPairing() {
        _manualPairing.value = null
    }

    private fun findConversationForPeer(peerUserId: String): OnlineConversationEntity? =
        _activeConversation.value?.takeIf { it.peerUserId == peerUserId }
            ?: _boundOnlineConversation.value?.takeIf { it.peerUserId == peerUserId }
            ?: conversations.value.firstOrNull { it.peerUserId == peerUserId }

    fun generateManualOffer() {
        val state = _manualPairing.value ?: return
        val conv = findConversationForPeer(state.peerUserId) ?: return
        viewModelScope.launch {
            _manualPairing.value = state.copy(isBusy = true, statusMessage = "Preparing pairing code…")
            repository.createManualOffer(state.peerUserId, conv.peerPublicKeyB64)
                .onSuccess { code ->
                    _manualPairing.value = _manualPairing.value?.copy(
                        isBusy = false,
                        generatedOfferCode = code,
                        statusMessage = "Offer ready! Copy and send it to ${state.peerDisplayName}, then paste their Answer code below."
                    )
                }
                .onFailure { err ->
                    _manualPairing.value = _manualPairing.value?.copy(
                        isBusy = false,
                        statusMessage = err.message ?: "Failed to create Offer"
                    )
                }
        }
    }

    fun acceptManualOffer(offerCode: String) {
        val state = _manualPairing.value ?: return
        val conv = findConversationForPeer(state.peerUserId) ?: return
        viewModelScope.launch {
            _manualPairing.value = state.copy(isBusy = true, statusMessage = "Generating Answer code…")
            repository.acceptManualOffer(offerCode, state.peerUserId, conv.peerPublicKeyB64)
                .onSuccess { answer ->
                    _manualPairing.value = _manualPairing.value?.copy(
                        isBusy = false,
                        generatedAnswerCode = answer,
                        statusMessage = "Answer ready! Send it back to ${state.peerDisplayName} to finish connecting."
                    )
                }
                .onFailure { err ->
                    _manualPairing.value = _manualPairing.value?.copy(
                        isBusy = false,
                        statusMessage = err.message ?: "Invalid Offer code"
                    )
                }
        }
    }

    fun applyManualAnswer(answerCode: String) {
        val state = _manualPairing.value ?: return
        viewModelScope.launch {
            _manualPairing.value = state.copy(isBusy = true, statusMessage = "Connecting…")
            repository.applyManualAnswer(answerCode, state.peerUserId)
                .onSuccess {
                    _manualPairing.value = _manualPairing.value?.copy(
                        isBusy = false,
                        statusMessage = "Answer applied! Establishing connection…"
                    )
                }
                .onFailure { err ->
                    _manualPairing.value = _manualPairing.value?.copy(
                        isBusy = false,
                        statusMessage = err.message ?: "Invalid Answer code"
                    )
                }
        }
    }

    // Key fingerprint verification
    fun openKeyVerification(conv: OnlineConversationEntity) {
        _showVerifyKeyFor.value = conv
    }

    fun dismissKeyVerification() {
        _showVerifyKeyFor.value = null
    }

    fun safetyNumberFor(conv: OnlineConversationEntity): String =
        repository.safetyNumberFor(conv.peerPublicKeyB64)

    fun setContactKeyVerified(userId: String, verified: Boolean) {
        viewModelScope.launch {
            repository.verifyContactKey(userId, verified)
            _statusMessage.value = if (verified) "Encryption key marked verified" else "Verification cleared"
            _showVerifyKeyFor.value = null
        }
    }
}

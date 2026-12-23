package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.AppSettingsEntity
import com.example.data.AppTab
import com.example.data.BubbleStyle
import com.example.data.ChatFilter
import com.example.data.ChatRepository
import com.example.data.DeviceContact
import com.example.data.MessageDeliveryState
import com.example.data.MmsAttachment
import com.example.data.MotionIntensity
import com.example.data.OutgoingMmsAttachment
import com.example.data.QuickReplyEntity
import com.example.data.ScheduledSmsEntity
import com.example.data.SimLineInfo
import com.example.data.SmsMessageItem
import com.example.data.SmsThread
import com.example.data.ThemeMode
import com.example.data.ThreadMetaEntity
import com.example.data.VaultPinMode
import com.example.data.WallpaperPattern
import com.example.data.gradientPairForKey
import com.example.data.normalizeAddressKey
import com.example.sms.DefaultSmsHelper
import com.example.sms.MpesaTransaction
import com.example.sms.ScamAssessment
import com.example.sms.ScheduledSmsScheduler
import com.example.sms.SmartMessageAnalyzer
import com.example.sms.SmsDataSource
import com.example.sms.SmsEventBus
import com.example.sms.SmsNotificationHelper
import com.example.sms.SmsPermissions
import com.example.ui.theme.ChatThemePreset
import com.example.util.EncryptedBackupManager
import com.example.util.VaultSecurity
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val smsDataSource = SmsDataSource(appContext)
    private val repository = ChatRepository(
        dao = AppDatabase.getInstance(application).chatDao(),
        smsDataSource = smsDataSource
    )

    private val _isDefaultSmsApp = MutableStateFlow(DefaultSmsHelper.isDefaultSmsApp(appContext))
    val isDefaultSmsApp: StateFlow<Boolean> = _isDefaultSmsApp.asStateFlow()

    private val _hasSmsPermissions = MutableStateFlow(SmsPermissions.hasRequiredSmsPermissions(appContext))
    val hasSmsPermissions: StateFlow<Boolean> = _hasSmsPermissions.asStateFlow()

    private val _hasContactsPermission = MutableStateFlow(SmsPermissions.hasReadContacts(appContext))
    val hasContactsPermission: StateFlow<Boolean> = _hasContactsPermission.asStateFlow()

    private val _hasPhoneStatePermission = MutableStateFlow(SmsPermissions.hasReadPhoneState(appContext))
    val hasPhoneStatePermission: StateFlow<Boolean> = _hasPhoneStatePermission.asStateFlow()

    private val simPrefs = appContext.getSharedPreferences("popmsg_sim_prefs", Context.MODE_PRIVATE)
    private val _activeSims = MutableStateFlow<List<SimLineInfo>>(emptyList())
    val activeSims: StateFlow<List<SimLineInfo>> = _activeSims.asStateFlow()

    private val _selectedSimSubId = MutableStateFlow<Int?>(
        simPrefs.getInt("selected_sim_sub_id", -1).takeIf { it >= 0 }
    )
    val selectedSimSubId: StateFlow<Int?> = _selectedSimSubId.asStateFlow()

    private val _hasNotificationsEnabled = MutableStateFlow(DefaultSmsHelper.areNotificationsEnabled(appContext))
    val hasNotificationsEnabled: StateFlow<Boolean> = _hasNotificationsEnabled.asStateFlow()

    private val _selectedTab = MutableStateFlow(AppTab.CHATS)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _activeAddressKey = MutableStateFlow<String?>(null)
    private val _pendingNewThread = MutableStateFlow<SmsThread?>(null)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _activeFilter = MutableStateFlow(ChatFilter.ALL)
    val activeFilter: StateFlow<ChatFilter> = _activeFilter.asStateFlow()

    private val _threads = MutableStateFlow<List<SmsThread>>(emptyList())
    val allThreads: StateFlow<List<SmsThread>> = _threads.asStateFlow()

    private val _contacts = MutableStateFlow<List<DeviceContact>>(emptyList())
    val contacts: StateFlow<List<DeviceContact>> = _contacts.asStateFlow()

    private val _providerMessages = MutableStateFlow<List<SmsMessageItem>>(emptyList())
    private val _localInFlight = MutableStateFlow<List<SmsMessageItem>>(emptyList())

    private val _isLoadingInbox = MutableStateFlow(false)
    val isLoadingInbox: StateFlow<Boolean> = _isLoadingInbox.asStateFlow()

    private val _showNewChatDialog = MutableStateFlow(false)
    val showNewChatDialog: StateFlow<Boolean> = _showNewChatDialog.asStateFlow()

    private val _threadPendingDelete = MutableStateFlow<SmsThread?>(null)
    val threadPendingDelete: StateFlow<SmsThread?> = _threadPendingDelete.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private val _vaultModalMode = MutableStateFlow<VaultPinMode?>(null)
    val vaultModalMode: StateFlow<VaultPinMode?> = _vaultModalMode.asStateFlow()

    private var openVaultAfterUnlock = false

    private var metaMap: Map<String, ThreadMetaEntity> = emptyMap()
    private var reactionMap: Map<String, String> = emptyMap()
    private var smsObserverJob: Job? = null
    private var refreshInboxJob: Job? = null
    private var refreshMessagesJob: Job? = null

    private val _mpesaTransactions = MutableStateFlow<List<MpesaTransaction>>(emptyList())
    val mpesaTransactions: StateFlow<List<MpesaTransaction>> = _mpesaTransactions.asStateFlow()

    private val _isLoadingMpesa = MutableStateFlow(false)
    val isLoadingMpesa: StateFlow<Boolean> = _isLoadingMpesa.asStateFlow()

    val scheduledSms: StateFlow<List<ScheduledSmsEntity>> = repository.scheduledSms
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val quickReplies: StateFlow<List<QuickReplyEntity>> = repository.quickReplies
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val settings: StateFlow<AppSettingsEntity> = repository.settings
        .combine(MutableStateFlow(Unit)) { entity, _ -> entity ?: AppSettingsEntity() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AppSettingsEntity()
        )

    val totalUnreadCount: StateFlow<Int> = allThreads
        .combine(MutableStateFlow(Unit)) { list, _ ->
            list.filter { !it.isHidden }.sumOf { it.unreadCount }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    val lockedThreadCount: StateFlow<Int> = allThreads
        .combine(MutableStateFlow(Unit)) { list, _ -> list.count { it.isHidden } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    val filteredThreads: StateFlow<List<SmsThread>> = combine(
        allThreads,
        searchQuery,
        activeFilter,
        isVaultUnlocked
    ) { list, query, filter, vaultUnlocked ->
        val trimmed = query.trim().lowercase()
        list.filter { thread ->
            val matchesFilter = when (filter) {
                ChatFilter.ALL -> !thread.isHidden
                ChatFilter.UNREAD -> !thread.isHidden && thread.unreadCount > 0
                ChatFilter.PINNED -> !thread.isHidden && thread.isPinned
                ChatFilter.HIDDEN -> thread.isHidden && vaultUnlocked
                ChatFilter.PERSONAL -> !thread.isHidden &&
                    SmartMessageAnalyzer.classifyThread(thread) == com.example.sms.InboxCategory.PERSONAL
                ChatFilter.TRANSACTIONS -> !thread.isHidden &&
                    SmartMessageAnalyzer.classifyThread(thread) == com.example.sms.InboxCategory.TRANSACTIONS
                ChatFilter.OTPS -> !thread.isHidden &&
                    SmartMessageAnalyzer.classifyThread(thread) == com.example.sms.InboxCategory.OTPS
                ChatFilter.PROMOTIONS -> !thread.isHidden &&
                    SmartMessageAnalyzer.classifyThread(thread) == com.example.sms.InboxCategory.PROMOTIONS
            }
            val matchesQuery = trimmed.isEmpty() ||
                thread.displayName.lowercase().contains(trimmed) ||
                thread.rawAddress.lowercase().contains(trimmed) ||
                thread.lastMessagePreview.lowercase().contains(trimmed)
            matchesFilter && matchesQuery
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val activeThreadScamAssessment: StateFlow<ScamAssessment> = combine(
        activeThread,
        activeMessages
    ) { thread, msgs ->
        if (thread == null) ScamAssessment()
        else SmartMessageAnalyzer.isAnyMessageSuspicious(
            sender = thread.rawAddress,
            bodies = msgs.filter { !it.isOutgoing }.map { it.body } + thread.lastMessagePreview
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ScamAssessment()
    )

    val activeThread: StateFlow<SmsThread?> = combine(
        _activeAddressKey,
        allThreads,
        _pendingNewThread
    ) { key, threads, pending ->
        if (key == null) null
        else threads.firstOrNull { it.addressKey == key } ?: pending?.takeIf { it.addressKey == key }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    val activeMessages: StateFlow<List<SmsMessageItem>> = combine(
        _activeAddressKey,
        _providerMessages,
        _localInFlight
    ) { key, provider, inFlight ->
        if (key == null) return@combine emptyList()
        val matchingPending = inFlight.filter { local ->
            local.addressKey == key && provider.none { real ->
                real.isOutgoing &&
                    real.body == local.body &&
                    kotlin.math.abs(real.timestamp - local.timestamp) < 120_000L
            }
        }
        (provider + matchingPending).sortedBy { it.timestamp }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    init {
        SmsNotificationHelper.ensureChannel(appContext)
        viewModelScope.launch { repository.ensureDefaultSettings() }
        viewModelScope.launch {
            repository.threadMeta.collect { list ->
                metaMap = list.associateBy { it.addressKey }
                if (_hasSmsPermissions.value) refreshInbox()
            }
        }
        viewModelScope.launch {
            repository.messageReactions.collect { list ->
                reactionMap = list.associate { it.messageKey to it.reaction }
                _providerMessages.update { msgs ->
                    msgs.map { msg -> msg.copy(reaction = reactionMap[msg.id]) }
                }
            }
        }
        viewModelScope.launch {
            SmsEventBus.incoming.collect { event ->
                val key = normalizeAddressKey(event.address)
                if (_hasSmsPermissions.value) {
                    delay(350)
                    refreshInbox()
                    if (_activeAddressKey.value == key) {
                        refreshActiveMessages()
                    }
                }
            }
        }
        viewModelScope.launch {
            SmsEventBus.status.collect { event ->
                val nextState = when {
                    event.isDeliveredEvent && event.success -> MessageDeliveryState.DELIVERED
                    !event.isDeliveredEvent && event.success -> MessageDeliveryState.SENT
                    !event.isDeliveredEvent && !event.success -> MessageDeliveryState.FAILED
                    else -> null
                }
                if (nextState != null) {
                    _localInFlight.update { list ->
                        list.map { item ->
                            if (item.id == event.messageKey) item.copy(deliveryState = nextState) else item
                        }
                    }
                    _providerMessages.update { list ->
                        list.map { item ->
                            if (item.id == event.messageKey) item.copy(deliveryState = nextState) else item
                        }
                    }
                }
                if (!event.isDeliveredEvent && !event.success) {
                    _statusBanner.value = "SMS failed to send. Check signal or phone number."
                } else {
                    delay(500)
                    refreshInbox()
                    refreshActiveMessages()
                }
            }
        }
        onPermissionsChanged()
    }

    fun onPermissionsChanged() {
        val defaultSms = DefaultSmsHelper.isDefaultSmsApp(appContext)
        val smsOk = SmsPermissions.hasRequiredSmsPermissions(appContext) || defaultSms
        val contactsOk = SmsPermissions.hasReadContacts(appContext)
        val phoneStateOk = SmsPermissions.hasReadPhoneState(appContext)
        val notifOk = DefaultSmsHelper.areNotificationsEnabled(appContext)

        _isDefaultSmsApp.value = defaultSms
        _hasSmsPermissions.value = smsOk
        _hasContactsPermission.value = contactsOk
        _hasPhoneStatePermission.value = phoneStateOk
        _hasNotificationsEnabled.value = notifOk
        smsDataSource.clearContactCache()

        if (smsOk) {
            startSmsObserver()
            refreshInbox()
        } else {
            smsObserverJob?.cancel()
            _threads.value = emptyList()
            _providerMessages.value = emptyList()
        }

        if (contactsOk) {
            refreshContacts()
        } else {
            _contacts.value = emptyList()
        }

        if (phoneStateOk) {
            refreshActiveSims()
        } else {
            _activeSims.value = emptyList()
        }
    }

    fun refreshActiveSims() {
        if (!SmsPermissions.hasReadPhoneState(appContext)) return
        viewModelScope.launch {
            val sims = repository.loadActiveSims()
            _activeSims.value = sims
            val current = _selectedSimSubId.value
            if (sims.isNotEmpty() && sims.none { it.subscriptionId == current }) {
                val defaultSub = sims.first().subscriptionId
                _selectedSimSubId.value = defaultSub
                simPrefs.edit().putInt("selected_sim_sub_id", defaultSub).apply()
            }
        }
    }

    fun selectSim(subscriptionId: Int) {
        _selectedSimSubId.value = subscriptionId
        simPrefs.edit().putInt("selected_sim_sub_id", subscriptionId).apply()
        val activeKey = _activeAddressKey.value
        if (!activeKey.isNullOrBlank()) {
            viewModelScope.launch { repository.setPreferredSim(activeKey, subscriptionId) }
        }
        val chosen = _activeSims.value.firstOrNull { it.subscriptionId == subscriptionId }
        if (chosen != null) {
            _statusBanner.value = "Sending SMS via ${chosen.fullLabel}"
        }
    }

    private fun startSmsObserver() {
        smsObserverJob?.cancel()
        smsObserverJob = viewModelScope.launch {
            repository.observeSmsChanges().collect {
                refreshInbox()
                if (_activeAddressKey.value != null) {
                    refreshActiveMessages()
                }
            }
        }
    }

    fun refreshInbox() {
        if (!SmsPermissions.hasReadSms(appContext) && !DefaultSmsHelper.isDefaultSmsApp(appContext)) return
        refreshInboxJob?.cancel()
        refreshInboxJob = viewModelScope.launch {
            _isLoadingInbox.value = true
            val currentSettings = settings.value
            val loaded = repository.loadRealThreads(
                metaMap = metaMap,
                defaultThemeId = currentSettings.defaultThemeId,
                defaultWallpaperId = currentSettings.wallpaperPatternId
            )
            _threads.value = loaded
            _isLoadingInbox.value = false
            if (_activeAddressKey.value != null) {
                refreshActiveMessages()
            }
        }
    }

    fun refreshContacts() {
        if (!SmsPermissions.hasReadContacts(appContext)) return
        viewModelScope.launch {
            _contacts.value = repository.loadRealContacts()
        }
    }

    private fun refreshActiveMessages() {
        val thread = activeThread.value ?: return
        refreshMessagesJob?.cancel()
        refreshMessagesJob = viewModelScope.launch {
            _providerMessages.value = repository.loadRealMessages(
                addressKey = thread.addressKey,
                rawAddress = thread.rawAddress,
                reactionMap = reactionMap
            )
        }
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun openThread(thread: SmsThread) {
        _activeAddressKey.value = thread.addressKey
        _pendingNewThread.value = thread
        _providerMessages.value = emptyList()
        val preferredSub = metaMap[thread.addressKey]?.preferredSimSubId
        if (preferredSub != null && _activeSims.value.any { it.subscriptionId == preferredSub }) {
            _selectedSimSubId.value = preferredSub
        } else {
            val savedGlobal = simPrefs.getInt("selected_sim_sub_id", -1).takeIf { it >= 0 }
            if (savedGlobal != null && _activeSims.value.any { it.subscriptionId == savedGlobal }) {
                _selectedSimSubId.value = savedGlobal
            }
        }
        viewModelScope.launch {
            repository.markThreadSeen(thread.addressKey)
            repository.markThreadReadInSystem(thread.rawAddress)
            _providerMessages.value = repository.loadRealMessages(
                addressKey = thread.addressKey,
                rawAddress = thread.rawAddress,
                reactionMap = reactionMap
            )
            refreshInbox()
        }
    }

    fun openThreadByAddress(rawAddress: String, displayName: String? = null, photoUri: String? = null) {
        val cleaned = rawAddress.trim()
        if (cleaned.isEmpty()) return
        val key = normalizeAddressKey(cleaned)
        val existing = _threads.value.firstOrNull { it.addressKey == key }
        if (existing != null) {
            openThread(existing)
            return
        }
        val (gs, ge) = gradientPairForKey(key)
        val meta = metaMap[key]
        val currentSettings = settings.value
        val newThread = SmsThread(
            addressKey = key,
            rawAddress = cleaned,
            displayName = displayName?.takeIf { it.isNotBlank() } ?: cleaned,
            photoUri = photoUri,
            avatarGradientStart = gs,
            avatarGradientEnd = ge,
            themeId = meta?.themeId ?: currentSettings.defaultThemeId,
            wallpaperPatternId = meta?.wallpaperPatternId ?: currentSettings.wallpaperPatternId,
            isPinned = meta?.isPinned ?: false,
            isHidden = false,
            unreadCount = 0,
            lastMessagePreview = "",
            lastMessageTime = System.currentTimeMillis()
        )
        _showNewChatDialog.value = false
        openThread(newThread)
    }

    fun openContactThread(contact: DeviceContact) {
        openThreadByAddress(contact.phoneNumber, contact.displayName, contact.photoUri)
    }

    fun closeThread() {
        _activeAddressKey.value = null
        _providerMessages.value = emptyList()
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectFilter(filter: ChatFilter) {
        if (filter == ChatFilter.HIDDEN) {
            requestOpenLockedVault()
            return
        }
        _activeFilter.value = filter
    }

    fun requestOpenLockedVault() {
        val currentSettings = settings.value
        val hasPin = !currentSettings.vaultPinHash.isNullOrBlank() &&
            !currentSettings.vaultPinSalt.isNullOrBlank()
        when {
            !hasPin -> {
                openVaultAfterUnlock = true
                _vaultModalMode.value = VaultPinMode.CREATE
            }
            !_isVaultUnlocked.value -> {
                openVaultAfterUnlock = true
                _vaultModalMode.value = VaultPinMode.UNLOCK
            }
            else -> {
                _selectedTab.value = AppTab.CHATS
                _activeFilter.value = ChatFilter.HIDDEN
            }
        }
    }

    fun requestChangeVaultPin() {
        val hasPin = !settings.value.vaultPinHash.isNullOrBlank()
        openVaultAfterUnlock = false
        _vaultModalMode.value = if (hasPin) VaultPinMode.CHANGE else VaultPinMode.CREATE
    }

    fun requestDisableVaultPin() {
        if (!settings.value.vaultPinHash.isNullOrBlank()) {
            openVaultAfterUnlock = false
            _vaultModalMode.value = VaultPinMode.DISABLE
        }
    }

    fun dismissVaultModal() {
        _vaultModalMode.value = null
        openVaultAfterUnlock = false
    }

    fun verifyVaultPin(pin: String, onResult: (ok: Boolean, remainingAttempts: Int) -> Unit) {
        viewModelScope.launch {
            val current = repository.getSettingsOnce()
            val hash = current.vaultPinHash
            val salt = current.vaultPinSalt
            if (hash.isNullOrBlank() || salt.isNullOrBlank()) {
                onResult(false, 0)
                return@launch
            }
            if (current.vaultLockoutUntil > System.currentTimeMillis()) {
                onResult(false, 0)
                return@launch
            }

            val result = withContext(Dispatchers.Default) {
                VaultSecurity.verifyPinDetailed(pin, hash, salt)
            }
            if (result.matched) {
                val upgraded = if (result.needsUpgrade) {
                    withContext(Dispatchers.Default) { VaultSecurity.hashPin(pin) }
                } else {
                    null
                }
                repository.updateSettings {
                    it.copy(
                        vaultPinHash = upgraded?.first ?: it.vaultPinHash,
                        vaultPinSalt = upgraded?.second ?: it.vaultPinSalt,
                        vaultFailedAttempts = 0,
                        vaultLockoutUntil = 0L
                    )
                }
                onResult(true, VaultSecurity.MAX_FAILED_ATTEMPTS)
            } else {
                val nextAttempts = current.vaultFailedAttempts + 1
                val remaining = (VaultSecurity.MAX_FAILED_ATTEMPTS - nextAttempts).coerceAtLeast(0)
                val lockoutDuration = VaultSecurity.lockoutDurationForAttempts(nextAttempts)
                val lockoutUntil = if (lockoutDuration > 0L) {
                    System.currentTimeMillis() + lockoutDuration
                } else {
                    0L
                }
                repository.updateSettings {
                    it.copy(
                        vaultFailedAttempts = nextAttempts,
                        vaultLockoutUntil = lockoutUntil
                    )
                }
                onResult(false, remaining)
            }
        }
    }

    fun setVaultPin(newPin: String) {
        viewModelScope.launch {
            val (hash, salt) = withContext(Dispatchers.Default) {
                VaultSecurity.hashPin(newPin)
            }
            repository.updateSettings {
                it.copy(
                    vaultPinHash = hash,
                    vaultPinSalt = salt,
                    vaultFailedAttempts = 0,
                    vaultLockoutUntil = 0L
                )
            }
            _statusBanner.value = "Vault PIN saved & encrypted"
        }
    }

    fun disableVaultPin() {
        viewModelScope.launch {
            repository.updateSettings {
                it.copy(
                    vaultPinHash = null,
                    vaultPinSalt = null,
                    vaultFailedAttempts = 0,
                    vaultLockoutUntil = 0L
                )
            }
            _isVaultUnlocked.value = false
            if (_activeFilter.value == ChatFilter.HIDDEN) {
                _activeFilter.value = ChatFilter.ALL
            }
            _statusBanner.value = "Vault PIN removed"
        }
    }

    fun onVaultUnlocked() {
        _isVaultUnlocked.value = true
        _vaultModalMode.value = null
        if (openVaultAfterUnlock) {
            openVaultAfterUnlock = false
            _selectedTab.value = AppTab.CHATS
            _activeFilter.value = ChatFilter.HIDDEN
        }
    }

    fun lockVault(closeHiddenThread: Boolean = true) {
        _isVaultUnlocked.value = false
        if (_activeFilter.value == ChatFilter.HIDDEN) {
            _activeFilter.value = ChatFilter.ALL
        }
        if (closeHiddenThread && activeThread.value?.isHidden == true) {
            _activeAddressKey.value = null
            _providerMessages.value = emptyList()
        }
    }

    fun toggleHideLockedNotifications(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(hideLockedNotifications = enabled) }
        }
    }

    fun toggleRequestDeliveryReports(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(requestDeliveryReports = enabled) }
        }
    }

    fun setShowNewChatDialog(show: Boolean) {
        _showNewChatDialog.value = show
    }

    fun requestDeleteThread(thread: SmsThread) {
        _threadPendingDelete.value = thread
    }

    fun dismissDeleteThreadDialog() {
        _threadPendingDelete.value = null
    }

    fun confirmDeleteThread(thread: SmsThread) {
        _threadPendingDelete.value = null
        viewModelScope.launch {
            if (DefaultSmsHelper.isDefaultSmsApp(appContext)) {
                val count = repository.deleteThreadFromSystem(thread.addressKey, thread.threadId)
                _statusBanner.value = if (count > 0) "Deleted $count message(s)" else "Thread cleared"
                if (_activeAddressKey.value == thread.addressKey) closeThread()
                refreshInbox()
            } else {
                repository.setHidden(thread.addressKey, true)
                _statusBanner.value = "Moved to Locked Vault (set PopMsg as Default SMS to delete from device)"
                if (!_isVaultUnlocked.value && _activeAddressKey.value == thread.addressKey) {
                    closeThread()
                }
            }
        }
    }

    fun deleteMessage(message: SmsMessageItem) {
        viewModelScope.launch {
            val providerId = message.smsProviderId
            if (providerId != null && DefaultSmsHelper.isDefaultSmsApp(appContext)) {
                val ok = repository.deleteMessageFromSystem(providerId, message.isMms)
                if (ok) {
                    _statusBanner.value = "Message deleted"
                    refreshActiveMessages()
                    refreshInbox()
                } else {
                    _statusBanner.value = "Could not delete message"
                }
            } else {
                _localInFlight.update { list -> list.filterNot { it.id == message.id } }
                _statusBanner.value = "Set PopMsg as Default SMS to delete saved messages"
            }
        }
    }

    fun markAllRead() {
        viewModelScope.launch {
            if (DefaultSmsHelper.isDefaultSmsApp(appContext)) {
                val count = repository.markAllThreadsReadInSystem()
                _statusBanner.value = if (count > 0) "Marked $count message(s) read" else "All caught up!"
            } else {
                _threads.value.forEach { repository.markThreadSeen(it.addressKey) }
                _statusBanner.value = "Marked seen in PopMsg (set Default SMS to sync system)"
            }
            refreshInbox()
        }
    }

    fun sendTestNotification() {
        val ok = SmsNotificationHelper.sendTestNotification(appContext)
        _statusBanner.value = if (ok) {
            "Test notification sent! Pull down your shade."
        } else {
            "Enable notifications first to receive SMS alerts."
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun sendSms(thread: SmsThread, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        if (!SmsPermissions.hasSendSms(appContext)) {
            _statusBanner.value = "SMS send permission is required"
            return
        }

        val tempId = "local_${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        val targetSubId = _selectedSimSubId.value
        val optimistic = SmsMessageItem(
            id = tempId,
            addressKey = thread.addressKey,
            senderName = "You",
            body = clean,
            isOutgoing = true,
            timestamp = now,
            deliveryState = MessageDeliveryState.SENDING,
            isRead = true,
            subscriptionId = targetSubId
        )
        _localInFlight.update { it + optimistic }

        viewModelScope.launch {
            val result = repository.sendRealSms(thread.rawAddress, clean, tempId, targetSubId)
            if (result.isFailure) {
                _localInFlight.update { list ->
                    list.map {
                        if (it.id == tempId) it.copy(deliveryState = MessageDeliveryState.FAILED) else it
                    }
                }
                _statusBanner.value = result.exceptionOrNull()?.message ?: "Could not send SMS"
            } else {
                if (result.getOrNull() != null) {
                    // Already written into system content://sms/sent — refresh cleanly
                    _localInFlight.update { list -> list.filterNot { it.id == tempId } }
                    refreshActiveMessages()
                    refreshInbox()
                }
            }
        }
    }

    fun sendMms(
        thread: SmsThread,
        text: String,
        attachments: List<OutgoingMmsAttachment>
    ) {
        val clean = text.trim()
        if (clean.isEmpty() && attachments.isEmpty()) return
        if (attachments.isEmpty()) {
            sendSms(thread, clean)
            return
        }
        if (!SmsPermissions.hasSendSms(appContext)) {
            _statusBanner.value = "SMS send permission is required"
            return
        }

        val tempId = "local_mms_${UUID.randomUUID()}"
        val now = System.currentTimeMillis()
        val targetSubId = _selectedSimSubId.value
        val previewParts = attachments.mapIndexed { idx, att ->
            MmsAttachment(
                partId = "local_part_$idx",
                mimeType = att.mimeType,
                uriString = att.uriString,
                fileName = att.fileName
            )
        }
        val optimistic = SmsMessageItem(
            id = tempId,
            addressKey = thread.addressKey,
            senderName = "You",
            body = clean,
            isOutgoing = true,
            timestamp = now,
            deliveryState = MessageDeliveryState.SENDING,
            isRead = true,
            subscriptionId = targetSubId,
            isMms = true,
            attachments = previewParts
        )
        _localInFlight.update { it + optimistic }

        viewModelScope.launch {
            val result = repository.sendRealMms(
                phoneNumber = thread.rawAddress,
                textBody = clean.takeIf { it.isNotEmpty() },
                attachments = attachments,
                tempId = tempId,
                subscriptionId = targetSubId
            )
            if (result.isFailure) {
                _localInFlight.update { list ->
                    list.map {
                        if (it.id == tempId) it.copy(deliveryState = MessageDeliveryState.FAILED) else it
                    }
                }
                _statusBanner.value = result.exceptionOrNull()?.message ?: "Could not send MMS"
            } else {
                if (result.getOrNull() != null) {
                    _localInFlight.update { list -> list.filterNot { it.id == tempId } }
                    refreshActiveMessages()
                    refreshInbox()
                } else {
                    _statusBanner.value = "Sending MMS…"
                }
            }
        }
    }

    fun retrySms(thread: SmsThread, failedMessage: SmsMessageItem) {
        viewModelScope.launch {
            failedMessage.smsProviderId?.let { id ->
                if (DefaultSmsHelper.isDefaultSmsApp(appContext)) {
                    repository.deleteMessageFromSystem(id, failedMessage.isMms)
                }
            }
            _localInFlight.update { it.filterNot { item -> item.id == failedMessage.id } }
            if (failedMessage.isMms && failedMessage.attachments.isNotEmpty()) {
                val outgoing = failedMessage.attachments.mapNotNull { att ->
                    val uri = att.uriString ?: return@mapNotNull null
                    OutgoingMmsAttachment(
                        uriString = uri,
                        mimeType = att.mimeType,
                        fileName = att.fileName ?: "attachment"
                    )
                }
                sendMms(thread, failedMessage.body, outgoing)
            } else {
                sendSms(thread, failedMessage.body)
            }
        }
    }

    fun sendHeartSms(thread: SmsThread) {
        sendSms(thread, "💖")
    }

    fun toggleReaction(message: SmsMessageItem, emoji: String) {
        viewModelScope.launch {
            repository.toggleReaction(message.id, emoji, message.reaction)
        }
    }

    fun togglePin(thread: SmsThread) {
        viewModelScope.launch { repository.togglePin(thread.addressKey) }
    }

    fun toggleHidden(thread: SmsThread) {
        viewModelScope.launch {
            val nowHidden = repository.toggleHidden(thread.addressKey)
            if (nowHidden) {
                val hasPin = !settings.value.vaultPinHash.isNullOrBlank()
                _statusBanner.value = if (hasPin) {
                    "Moved ${thread.displayName} to Locked Vault"
                } else {
                    "Hidden! Tap Lock icon to set a Vault PIN."
                }
                if (!_isVaultUnlocked.value && _activeAddressKey.value == thread.addressKey) {
                    _activeAddressKey.value = null
                }
            } else {
                _statusBanner.value = "Moved ${thread.displayName} back to Inbox"
            }
        }
    }

    fun setThreadTheme(addressKey: String, preset: ChatThemePreset) {
        viewModelScope.launch {
            repository.setThreadTheme(addressKey, preset.id)
        }
    }

    fun setThreadWallpaper(addressKey: String, pattern: WallpaperPattern) {
        viewModelScope.launch {
            repository.setThreadWallpaper(addressKey, pattern.id)
        }
    }

    fun updateThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.updateSettings { it.copy(themeModeId = mode.id) } }
    }

    fun updateDefaultTheme(preset: ChatThemePreset) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(defaultThemeId = preset.id) }
        }
    }

    fun updateBubbleStyle(style: BubbleStyle) {
        viewModelScope.launch { repository.updateSettings { it.copy(bubbleStyleId = style.id) } }
    }

    fun updateGlobalWallpaper(pattern: WallpaperPattern) {
        viewModelScope.launch { repository.updateSettings { it.copy(wallpaperPatternId = pattern.id) } }
    }

    fun updateMotionIntensity(intensity: MotionIntensity) {
        viewModelScope.launch { repository.updateSettings { it.copy(motionIntensityId = intensity.id) } }
    }

    // --- M-Pesa local view ---
    fun loadMpesaTransactions() {
        if (!SmsPermissions.hasReadSms(appContext) && !DefaultSmsHelper.isDefaultSmsApp(appContext)) {
            _mpesaTransactions.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isLoadingMpesa.value = true
            _mpesaTransactions.value = repository.loadMpesaTransactions()
            _isLoadingMpesa.value = false
        }
    }

    // --- Scheduled SMS ---
    fun scheduleSms(thread: SmsThread, text: String, scheduledAtMs: Long) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            _statusBanner.value = "Write a message to schedule"
            return
        }
        if (scheduledAtMs <= System.currentTimeMillis() + 5_000L) {
            _statusBanner.value = "Choose a time in the future"
            return
        }
        viewModelScope.launch {
            val id = repository.saveScheduledSms(
                ScheduledSmsEntity(
                    addressKey = thread.addressKey,
                    rawAddress = thread.rawAddress,
                    displayName = thread.displayName,
                    body = clean,
                    scheduledAtMs = scheduledAtMs,
                    subscriptionId = _selectedSimSubId.value
                )
            )
            ScheduledSmsScheduler.schedule(appContext, id, scheduledAtMs)
            val formatted = java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(scheduledAtMs))
            _statusBanner.value = "Message scheduled for $formatted"
        }
    }

    fun cancelScheduledSms(id: Long) {
        viewModelScope.launch {
            ScheduledSmsScheduler.cancel(appContext, id)
            repository.deleteScheduledSms(id)
            _statusBanner.value = "Scheduled message cancelled"
        }
    }

    // --- Quick Replies ---
    fun addQuickReply(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            repository.upsertQuickReply(clean)
        }
    }

    fun deleteQuickReply(id: Long) {
        viewModelScope.launch {
            repository.deleteQuickReply(id)
        }
    }

    // --- Encrypted Backup & Restore ---
    fun exportEncryptedBackup(uri: Uri, password: String, onDone: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            val result = EncryptedBackupManager.exportToUri(appContext, uri, password)
            onDone(result)
        }
    }

    fun importEncryptedBackup(uri: Uri, password: String, onDone: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            val result = EncryptedBackupManager.importFromUri(appContext, uri, password)
            if (result.isSuccess && _hasSmsPermissions.value) {
                refreshInbox()
            }
            onDone(result)
        }
    }
}

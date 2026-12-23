package com.example.ui.state

import android.net.Uri
import com.example.data.AppSettingsEntity
import com.example.data.BubbleStyle
import com.example.data.ChatFilter
import com.example.data.DeviceContact
import com.example.data.OutgoingMmsAttachment
import com.example.data.QuickReplyEntity
import com.example.data.ScheduledSmsEntity
import com.example.data.SimLineInfo
import com.example.data.SmsMessageItem
import com.example.data.SmsThread
import com.example.data.ThemeMode
import com.example.data.VaultPinMode
import com.example.online.data.FileTransferProgress
import com.example.online.data.OnlineAuthSession
import com.example.online.data.OnlineCallLogEntity
import com.example.online.data.OnlineContactEntity
import com.example.online.data.OnlineConversationEntity
import com.example.online.data.OnlineDirectoryUser
import com.example.online.data.OnlineHubSection
import com.example.online.data.OnlineMessageEntity
import com.example.online.data.PeerConnectionStatus
import com.example.sms.ScamAssessment
import com.example.ui.theme.ChatThemePreset
import java.io.File

data class InboxUiState(
    val threads: List<SmsThread>,
    val onlineConversations: List<OnlineConversationEntity> = emptyList(),
    val selectedAddressKey: String? = null,
    val searchQuery: String = "",
    val activeFilter: ChatFilter = ChatFilter.ALL,
    val unreadCount: Int = 0,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isNetworkOnline: Boolean = true,
    val isDefaultSmsApp: Boolean = false,
    val hasNotificationsEnabled: Boolean = true,
    val isVaultUnlocked: Boolean = false,
    val lockedCount: Int = 0
)

data class InboxEvents(
    val onSearchChange: (String) -> Unit,
    val onFilterChange: (ChatFilter) -> Unit,
    val onThreadClick: (SmsThread) -> Unit,
    val onOnlineConversationClick: (OnlineConversationEntity) -> Unit = {},
    val onTogglePin: (SmsThread) -> Unit,
    val onToggleHidden: (SmsThread) -> Unit,
    val onOpenLockedVault: () -> Unit,
    val onLockVault: () -> Unit,
    val onRequestDeleteThread: (SmsThread) -> Unit,
    val onMarkAllRead: () -> Unit,
    val onRequestDefaultSms: () -> Unit,
    val onRequestNotifications: () -> Unit,
    val onRefresh: () -> Unit,
    val onNewSmsClick: () -> Unit,
    val onOpenMpesaClick: () -> Unit = {}
)

data class CallsUiState(
    val callLogs: List<OnlineCallLogEntity>,
    val onlineContacts: List<OnlineContactEntity>,
    val isSignedIn: Boolean,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isNetworkOnline: Boolean = true
)

data class CallsEvents(
    val onCallBack: (peerUserId: String, displayName: String, phoneNumber: String) -> Unit,
    val onClearHistory: () -> Unit,
    val onRetry: () -> Unit,
    val onOpenSignIn: () -> Unit
)

data class ContactsUiState(
    val contacts: List<DeviceContact>,
    val onlineContacts: List<OnlineContactEntity> = emptyList(),
    val hasContactsPermission: Boolean,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isNetworkOnline: Boolean = true
)

data class ContactsEvents(
    val onRequestContactsPermission: () -> Unit,
    val onOpenContact: (DeviceContact) -> Unit,
    val onCallPhone: (phoneNumber: String) -> Unit = {},
    val onMessageOnlineContact: (OnlineContactEntity) -> Unit = {},
    val onCallOnlineContact: (OnlineContactEntity) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onNewSmsClick: () -> Unit
)

data class SettingsUiState(
    val settings: AppSettingsEntity,
    val isDark: Boolean,
    val hasVaultPin: Boolean,
    val isVaultUnlocked: Boolean,
    val isDefaultSmsApp: Boolean = false,
    val onlineSession: OnlineAuthSession? = null,
    val isUpdatingPhone: Boolean = false,
    val isBackgroundOnlineEnabled: Boolean = true,
    val isCallNotificationsEnabled: Boolean = true,
    val isNetworkOnline: Boolean = false,
    val quickReplies: List<QuickReplyEntity> = emptyList()
)

data class SettingsEvents(
    val onRequestDefaultSms: () -> Unit = {},
    val onOpenLockedVault: () -> Unit,
    val onChangeVaultPin: () -> Unit,
    val onDisableVaultPin: () -> Unit,
    val onToggleHideLockedNotifications: (Boolean) -> Unit,
    val onToggleRequestDeliveryReports: (Boolean) -> Unit,
    val onThemeModeChange: (ThemeMode) -> Unit,
    val onDefaultThemeChange: (ChatThemePreset) -> Unit,
    val onBubbleStyleChange: (BubbleStyle) -> Unit,
    val onToggleBackgroundOnline: (Boolean) -> Unit = {},
    val onToggleCallNotifications: (Boolean) -> Unit = {},
    val onGoogleSignInSuccess: () -> Unit = {},
    val onSignOutOnline: () -> Unit = {},
    val onUpdatePhoneUsername: (String) -> Unit = {},
    val onOpenManualPairing: () -> Unit = {},
    val onAddQuickReply: (String) -> Unit = {},
    val onDeleteQuickReply: (Long) -> Unit = {},
    val onExportBackup: (uri: Uri, password: String, onDone: (Result<Int>) -> Unit) -> Unit = { _, _, _ -> },
    val onImportBackup: (uri: Uri, password: String, onDone: (Result<Int>) -> Unit) -> Unit = { _, _, _ -> },
    val onStatusMessage: (String) -> Unit = {}
)

data class ChatUiState(
    val thread: SmsThread,
    val messages: List<SmsMessageItem>,
    val bubbleStyle: BubbleStyle,
    val isDark: Boolean,
    val showBackButton: Boolean,
    val activeSims: List<SimLineInfo> = emptyList(),
    val selectedSimSubId: Int? = null,
    val onlineSession: OnlineAuthSession? = null,
    val onlinePeer: OnlineDirectoryUser? = null,
    val isCheckingOnlinePeer: Boolean = false,
    val onlineConversation: OnlineConversationEntity? = null,
    val onlineMessages: List<OnlineMessageEntity> = emptyList(),
    val onlineTransfers: Map<String, FileTransferProgress> = emptyMap(),
    val onlinePeerStatus: PeerConnectionStatus = PeerConnectionStatus.OFFLINE,
    val isOnlineKeyVerified: Boolean = false,
    val isNetworkOnline: Boolean = true,
    val scamAssessment: ScamAssessment = ScamAssessment(),
    val quickReplies: List<QuickReplyEntity> = emptyList(),
    val scheduledForThread: List<ScheduledSmsEntity> = emptyList()
)

data class ChatEvents(
    val onBack: () -> Unit,
    val onSendSms: (text: String) -> Unit,
    val onSendMms: (text: String, attachments: List<OutgoingMmsAttachment>) -> Unit = { _, _ -> },
    val onScheduleSms: (text: String, scheduledAtMs: Long) -> Unit = { _, _ -> },
    val onCancelScheduledSms: (Long) -> Unit = {},
    val onRetryMessage: (SmsMessageItem) -> Unit,
    val onDeleteMessage: (SmsMessageItem) -> Unit,
    val onToggleReaction: (SmsMessageItem, String) -> Unit,
    val onToggleHidden: () -> Unit,
    val onDeleteThread: () -> Unit = {},
    val onThemeChange: (ChatThemePreset) -> Unit,
    val onSelectSim: (Int) -> Unit = {},
    val onSelectOnlineChannel: () -> Unit = {},
    val onRetryOnlinePeerLookup: () -> Unit = {},
    val onGoogleSignInSuccess: () -> Unit = {},
    val onConnectOnlineP2P: (OnlineConversationEntity) -> Unit = {},
    val onOpenOnlineManualPairing: (OnlineConversationEntity) -> Unit = {},
    val onOpenOnlineKeyVerification: (OnlineConversationEntity) -> Unit = {},
    val onSendOnlineText: (OnlineConversationEntity, String, String?, String?) -> Unit = { _, _, _, _ -> },
    val onSendOnlineVoiceNote: (OnlineConversationEntity, File, Int) -> Unit = { _, _, _ -> },
    val onSetOnlineDisappearTimer: (OnlineConversationEntity, Int) -> Unit = { _, _ -> },
    val onDeleteOnlineMessage: (OnlineConversationEntity, OnlineMessageEntity) -> Unit = { _, _ -> },
    val onSendOnlineFile: (OnlineConversationEntity, Uri) -> Unit = { _, _ -> },
    val onRetryOnlineMessage: (OnlineConversationEntity, OnlineMessageEntity) -> Unit = { _, _ -> },
    val onCancelOnlineTransfer: (OnlineConversationEntity, String, String) -> Unit = { _, _, _ -> },
    val onStartOnlineCall: (peerUserId: String, displayName: String, realPhoneNumber: String) -> Unit = { _, _, _ -> },
    val onMessageCopied: () -> Unit = {},
    val onError: (String) -> Unit = {}
)

data class OnlinePrivateChatUiState(
    val conversation: OnlineConversationEntity,
    val messages: List<OnlineMessageEntity>,
    val activeTransfers: Map<String, FileTransferProgress>,
    val peerStatus: PeerConnectionStatus,
    val isKeyVerified: Boolean,
    val showBackButton: Boolean
)

data class OnlinePrivateChatEvents(
    val onBack: () -> Unit,
    val onConnectP2P: () -> Unit,
    val onOpenManualPairing: () -> Unit,
    val onOpenKeyVerification: () -> Unit,
    val onDeleteConversation: () -> Unit,
    val onSendText: (text: String, replyToMessageId: String?, replyToPreview: String?) -> Unit,
    val onSendVoiceNote: (File, Int) -> Unit = { _, _ -> },
    val onSetDisappearTimer: (Int) -> Unit = {},
    val onDeleteMessage: (OnlineMessageEntity) -> Unit = {},
    val onSendFile: (Uri) -> Unit,
    val onRetryMessage: (OnlineMessageEntity) -> Unit,
    val onCancelTransfer: (fileId: String, messageId: String) -> Unit,
    val onStartCall: () -> Unit = {},
    val onError: (String) -> Unit = {}
)

data class PermissionGateUiState(
    val isDefaultSmsApp: Boolean,
    val hasSmsPermissions: Boolean,
    val hasNotificationsEnabled: Boolean,
    val hasContactsPermission: Boolean,
    val wasDeniedOnce: Boolean
)

data class PermissionGateEvents(
    val onRequestDefaultSms: () -> Unit,
    val onRequestSmsPermissions: () -> Unit,
    val onRequestNotifications: () -> Unit,
    val onRequestContacts: () -> Unit,
    val onUseOnlineOnly: () -> Unit = {}
)

data class VaultLockUiState(
    val mode: VaultPinMode,
    val lockoutUntilMs: Long,
    val failedAttempts: Int,
    val maxAttempts: Int
)

data class VaultLockEvents(
    val onVerifyPin: (pin: String, onResult: (ok: Boolean, remainingAttempts: Int) -> Unit) -> Unit,
    val onSetNewPin: (newPin: String) -> Unit,
    val onDisablePin: () -> Unit,
    val onUnlocked: () -> Unit,
    val onDismiss: () -> Unit
)

data class OnlineHubUiState(
    val session: OnlineAuthSession,
    val section: OnlineHubSection,
    val conversations: List<OnlineConversationEntity>,
    val contacts: List<OnlineContactEntity>,
    val callLogs: List<OnlineCallLogEntity>,
    val unseenMissedCallCount: Int,
    val peerStatuses: Map<String, PeerConnectionStatus>,
    val searchQuery: String,
    val searchResults: List<OnlineDirectoryUser>,
    val isSearching: Boolean,
    val isUpdatingPhone: Boolean,
    val isSignalingConfigured: Boolean,
    val signalingConnected: Boolean,
    val isNetworkOnline: Boolean,
    val networkTypeLabel: String,
    val isBackgroundOnlineEnabled: Boolean,
    val isCallNotificationsEnabled: Boolean
)

data class OnlineHubEvents(
    val onSelectSection: (OnlineHubSection) -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onSearchSubmit: () -> Unit,
    val onUpdatePhoneUsername: (String) -> Unit,
    val onAddContact: (OnlineDirectoryUser) -> Unit,
    val onRemoveContact: (String) -> Unit,
    val onRefreshPresence: () -> Unit,
    val onStartChatUser: (OnlineDirectoryUser) -> Unit,
    val onStartChatContact: (OnlineContactEntity) -> Unit,
    val onOpenConversation: (OnlineConversationEntity) -> Unit,
    val onDeleteConversation: (String) -> Unit,
    val onCallBack: (peerUserId: String, displayName: String, phoneNumber: String) -> Unit,
    val onDeleteCallLog: (String) -> Unit,
    val onClearCallLogs: () -> Unit,
    val onToggleBackgroundOnline: (Boolean) -> Unit,
    val onToggleCallNotifications: (Boolean) -> Unit,
    val onLogout: () -> Unit
)

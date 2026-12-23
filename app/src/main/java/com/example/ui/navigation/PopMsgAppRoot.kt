package com.example.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.data.AppTab
import com.example.data.BubbleStyle
import com.example.data.SmsThread
import com.example.data.ThemeMode
import com.example.online.data.OnlineConversationEntity
import com.example.online.data.PeerConnectionStatus
import com.example.online.ui.OnlineCallOverlay
import com.example.online.ui.OnlineChatRoot
import com.example.online.ui.OnlineChatViewModel
import com.example.online.ui.OnlineDialogsHost
import com.example.online.ui.OnlinePrivateChatScreen
import com.example.sms.DefaultSmsHelper
import com.example.sms.SmsPermissions
import com.example.ui.MainViewModel
import com.example.ui.components.ListEmptyState
import com.example.ui.components.NewSmsDialog
import com.example.ui.components.PopBottomNavBar
import com.example.ui.components.PopNavigationRail
import com.example.ui.components.VaultLockScreen
import com.example.ui.screens.CallsScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.InboxScreen
import com.example.ui.screens.PermissionGateScreen
import com.example.ui.screens.ThemeStudioScreen
import com.example.ui.state.CallsEvents
import com.example.ui.state.CallsUiState
import com.example.ui.state.ChatEvents
import com.example.ui.state.ChatUiState
import com.example.ui.state.ContactsEvents
import com.example.ui.state.ContactsUiState
import com.example.ui.state.InboxEvents
import com.example.ui.state.InboxUiState
import com.example.ui.state.OnlinePrivateChatEvents
import com.example.ui.state.OnlinePrivateChatUiState
import com.example.ui.state.PermissionGateEvents
import com.example.ui.state.PermissionGateUiState
import com.example.ui.state.SettingsEvents
import com.example.ui.state.SettingsUiState
import com.example.ui.state.VaultLockEvents
import com.example.ui.state.VaultLockUiState
import com.example.ui.theme.PopMotion
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.SmsIntentHelper
import com.example.util.VaultSecurity
import kotlinx.coroutines.launch

@Composable
fun PopMsgAppRoot(
    viewModel: MainViewModel,
    onlineViewModel: OnlineChatViewModel,
    isDark: Boolean,
    forceOpenOnlineGate: Boolean = false,
    onConsumeForceOpenOnlineGate: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val reduceMotion = PopThemeTokens.reduceMotion
    val popColors = PopThemeTokens.colors
    val credentialManager = remember { CredentialManager.create(context) }

    val onlineSession by onlineViewModel.session.collectAsStateWithLifecycle()
    val onlineConversations by onlineViewModel.conversations.collectAsStateWithLifecycle()
    val onlineActiveConv by onlineViewModel.activeConversation.collectAsStateWithLifecycle()
    val onlineMessages by onlineViewModel.activeMessages.collectAsStateWithLifecycle()
    val onlineTransfers by onlineViewModel.activeTransfers.collectAsStateWithLifecycle()
    val onlinePeerStatuses by onlineViewModel.peerStatuses.collectAsStateWithLifecycle()
    val onlineContacts by onlineViewModel.contacts.collectAsStateWithLifecycle()
    val onlineCallLogs by onlineViewModel.callLogs.collectAsStateWithLifecycle()
    val isUpdatingPhone by onlineViewModel.isUpdatingPhone.collectAsStateWithLifecycle()
    val bgOnline by onlineViewModel.isBackgroundOnlineEnabled.collectAsStateWithLifecycle()
    val callNotifs by onlineViewModel.isCallNotificationsEnabled.collectAsStateWithLifecycle()
    val isNetworkOnline by onlineViewModel.isNetworkOnline.collectAsStateWithLifecycle()
    val boundOnlineUser by onlineViewModel.boundOnlineUser.collectAsStateWithLifecycle()
    val isCheckingOnlineUser by onlineViewModel.isCheckingOnlineUser.collectAsStateWithLifecycle()
    val boundOnlineConversation by onlineViewModel.boundOnlineConversation.collectAsStateWithLifecycle()
    val boundOnlineMessages by onlineViewModel.boundOnlineMessages.collectAsStateWithLifecycle()
    val onlineCallState by onlineViewModel.callState.collectAsStateWithLifecycle()
    val pendingAutoAnswerCallId by onlineViewModel.pendingAutoAnswerCallId.collectAsStateWithLifecycle()
    val onlineStatusMessage by onlineViewModel.statusMessage.collectAsStateWithLifecycle()

    var showOnlineWithoutSms by remember { mutableStateOf(false) }
    val isDefaultSmsApp by viewModel.isDefaultSmsApp.collectAsStateWithLifecycle()
    val hasSmsPermissions by viewModel.hasSmsPermissions.collectAsStateWithLifecycle()
    val hasContactsPermission by viewModel.hasContactsPermission.collectAsStateWithLifecycle()
    val activeSims by viewModel.activeSims.collectAsStateWithLifecycle()
    val selectedSimSubId by viewModel.selectedSimSubId.collectAsStateWithLifecycle()
    val hasNotificationsEnabled by viewModel.hasNotificationsEnabled.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val filteredThreads by viewModel.filteredThreads.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val activeThread by viewModel.activeThread.collectAsStateWithLifecycle()
    val activeMessages by viewModel.activeMessages.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val activeFilter by viewModel.activeFilter.collectAsStateWithLifecycle()
    val unreadCount by viewModel.totalUnreadCount.collectAsStateWithLifecycle()
    val isLoadingInbox by viewModel.isLoadingInbox.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val showNewChatDialog by viewModel.showNewChatDialog.collectAsStateWithLifecycle()
    val threadPendingDelete by viewModel.threadPendingDelete.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val isVaultUnlocked by viewModel.isVaultUnlocked.collectAsStateWithLifecycle()
    val vaultModalMode by viewModel.vaultModalMode.collectAsStateWithLifecycle()
    val lockedThreadCount by viewModel.lockedThreadCount.collectAsStateWithLifecycle()

    var wasDeniedOnce by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()
    val messageCopiedText = stringResource(R.string.message_copied)
    val retryLabel = stringResource(R.string.action_retry)
    val settingsLabel = stringResource(R.string.tab_settings)
    val micRequiredText = stringResource(R.string.call_mic_required)
    val noPeerForPairing = stringResource(R.string.settings_no_online_peer_pairing)

    val showSnackbar: (message: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit =
        remember(snackbarHostState, uiScope) {
            { message, actionLabel, onAction ->
                uiScope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = actionLabel,
                        withDismissAction = true,
                        duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        onAction?.invoke()
                    }
                }
            }
        }

    val defaultSmsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ -> viewModel.onPermissionsChanged() }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        viewModel.onPermissionsChanged()
        if (!SmsPermissions.hasRequiredSmsPermissions(context)) {
            wasDeniedOnce = true
        }
    }

    val notificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.onPermissionsChanged()
        if (!DefaultSmsHelper.areNotificationsEnabled(context)) {
            runCatching { context.startActivity(DefaultSmsHelper.openNotificationSettingsIntent(context)) }
        }
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> viewModel.onPermissionsChanged() }

    val requestDefaultSms: () -> Unit = {
        runCatching {
            defaultSmsLauncher.launch(DefaultSmsHelper.createRequestDefaultSmsIntent(context))
        }.onFailure {
            showSnackbar("Unable to open Default SMS picker", retryLabel) {
                runCatching { defaultSmsLauncher.launch(DefaultSmsHelper.createRequestDefaultSmsIntent(context)) }
            }
        }
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !SmsPermissions.hasPostNotifications(context)
        ) {
            notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching {
                context.startActivity(DefaultSmsHelper.openNotificationSettingsIntent(context))
            }.onFailure {
                showSnackbar("Unable to open notification settings", retryLabel) {
                    runCatching { context.startActivity(DefaultSmsHelper.openNotificationSettingsIntent(context)) }
                }
            }
        }
    }

    val requestContacts: () -> Unit = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) }

    val autoAnswerMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val callId = pendingAutoAnswerCallId?.takeIf { it.isNotBlank() }
        onlineViewModel.clearPendingAutoAnswerCall()
        if (granted) {
            onlineViewModel.answerOnlineCall(callId)
        } else {
            showSnackbar(micRequiredText, settingsLabel) {
                runCatching { context.startActivity(DefaultSmsHelper.openAppSettingsIntent(context)) }
            }
        }
    }

    LaunchedEffect(forceOpenOnlineGate) {
        if (forceOpenOnlineGate) {
            showOnlineWithoutSms = true
            onConsumeForceOpenOnlineGate()
        }
    }

    LaunchedEffect(onlineCallState != null) {
        val hasCall = onlineCallState != null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            activity?.setShowWhenLocked(hasCall)
            activity?.setTurnScreenOn(hasCall)
        } else {
            @Suppress("DEPRECATION")
            if (hasCall) {
                activity?.window?.addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                )
            } else {
                activity?.window?.clearFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                )
            }
        }
    }

    LaunchedEffect(pendingAutoAnswerCallId) {
        val pending = pendingAutoAnswerCallId ?: return@LaunchedEffect
        val callId = pending.takeIf { it.isNotBlank() }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            onlineViewModel.clearPendingAutoAnswerCall()
            onlineViewModel.answerOnlineCall(callId)
        } else {
            autoAnswerMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            val isFailure = msg.contains("fail", ignoreCase = true) ||
                msg.contains("could not", ignoreCase = true) ||
                msg.contains("unable", ignoreCase = true) ||
                msg.contains("required", ignoreCase = true)
            showSnackbar(msg, if (isFailure) retryLabel else null, if (isFailure) ({ viewModel.refreshInbox() }) else null)
            viewModel.clearStatusBanner()
        }
    }

    LaunchedEffect(onlineStatusMessage) {
        onlineStatusMessage?.let { msg ->
            val isCallFail = msg.contains("call", ignoreCase = true) &&
                (msg.contains("fail", ignoreCase = true) || msg.contains("unable", ignoreCase = true))
            val isGeneralFail = msg.contains("fail", ignoreCase = true) ||
                msg.contains("could not", ignoreCase = true) ||
                msg.contains("unable", ignoreCase = true)
            showSnackbar(
                msg,
                if (isCallFail || isGeneralFail) retryLabel else null,
                if (isCallFail && onlineCallState != null) ({ onlineViewModel.retryOnlineCall() }) else null
            )
            onlineViewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(activeThread?.addressKey, onlineSession?.userId) {
        onlineViewModel.bindSmsThread(activeThread?.rawAddress, forceRefresh = true)
    }

    val bubbleStyle = BubbleStyle.fromId(settings.bubbleStyleId)
    val shortMs = if (reduceMotion) 0 else PopMotion.SHORT_MS
    val medMs = if (reduceMotion) 0 else PopMotion.MEDIUM_MS

    val buildInboxContent: @Composable (Dp) -> Unit = { bottomPad ->
        InboxScreen(
            state = InboxUiState(
                threads = filteredThreads,
                onlineConversations = onlineConversations,
                selectedAddressKey = activeThread?.addressKey,
                searchQuery = searchQuery,
                activeFilter = activeFilter,
                unreadCount = unreadCount,
                isLoading = isLoadingInbox,
                isNetworkOnline = isNetworkOnline,
                isDefaultSmsApp = isDefaultSmsApp,
                hasNotificationsEnabled = hasNotificationsEnabled,
                isVaultUnlocked = isVaultUnlocked,
                lockedCount = lockedThreadCount
            ),
            events = InboxEvents(
                onSearchChange = { viewModel.updateSearchQuery(it) },
                onFilterChange = { viewModel.selectFilter(it) },
                onThreadClick = {
                    onlineViewModel.closeConversation()
                    viewModel.openThread(it)
                },
                onOnlineConversationClick = {
                    viewModel.closeThread()
                    onlineViewModel.openConversation(it)
                },
                onTogglePin = { viewModel.togglePin(it) },
                onToggleHidden = { viewModel.toggleHidden(it) },
                onOpenLockedVault = { viewModel.requestOpenLockedVault() },
                onLockVault = { viewModel.lockVault() },
                onRequestDeleteThread = { viewModel.requestDeleteThread(it) },
                onMarkAllRead = { viewModel.markAllRead() },
                onRequestDefaultSms = requestDefaultSms,
                onRequestNotifications = requestNotifications,
                onRefresh = {
                    viewModel.refreshInbox()
                    onlineViewModel.refreshPresence()
                },
                onNewSmsClick = { viewModel.setShowNewChatDialog(true) }
            ),
            bottomPadding = bottomPad
        )
    }

    val buildCallsContent: @Composable (Dp) -> Unit = { bottomPad ->
        CallsScreen(
            state = CallsUiState(
                callLogs = onlineCallLogs,
                onlineContacts = onlineContacts,
                isSignedIn = onlineSession != null,
                isLoading = false,
                isNetworkOnline = isNetworkOnline
            ),
            events = CallsEvents(
                onCallBack = { uid, name, phone -> onlineViewModel.startOnlineCall(uid, name, phone) },
                onClearHistory = { onlineViewModel.clearCallLogs() },
                onRetry = { onlineViewModel.refreshPresence() },
                onOpenSignIn = { viewModel.selectTab(AppTab.SETTINGS) }
            ),
            bottomPadding = bottomPad
        )
    }

    val buildContactsContent: @Composable (Dp) -> Unit = { bottomPad ->
        ContactsScreen(
            state = ContactsUiState(
                contacts = contacts,
                onlineContacts = onlineContacts,
                hasContactsPermission = hasContactsPermission,
                isNetworkOnline = isNetworkOnline
            ),
            events = ContactsEvents(
                onRequestContactsPermission = requestContacts,
                onOpenContact = {
                    onlineViewModel.closeConversation()
                    viewModel.openContactThread(it)
                },
                onCallPhone = { phone -> SmsIntentHelper.openSystemDialer(context, phone) },
                onMessageOnlineContact = { contact ->
                    viewModel.closeThread()
                    onlineViewModel.startChatWithContact(contact)
                },
                onCallOnlineContact = { contact ->
                    onlineViewModel.startOnlineCall(contact.userId, contact.displayName, contact.username)
                },
                onRetry = {
                    viewModel.onPermissionsChanged()
                    onlineViewModel.refreshPresence()
                },
                onNewSmsClick = { viewModel.setShowNewChatDialog(true) }
            ),
            bottomPadding = bottomPad
        )
    }

    val buildSettingsContent: @Composable (Dp) -> Unit = { bottomPad ->
        ThemeStudioScreen(
            state = SettingsUiState(
                settings = settings,
                isDark = isDark,
                hasVaultPin = !settings.vaultPinHash.isNullOrBlank(),
                isVaultUnlocked = isVaultUnlocked,
                isDefaultSmsApp = isDefaultSmsApp,
                onlineSession = onlineSession,
                isUpdatingPhone = isUpdatingPhone,
                isBackgroundOnlineEnabled = bgOnline,
                isCallNotificationsEnabled = callNotifs,
                isNetworkOnline = isNetworkOnline
            ),
            events = SettingsEvents(
                onRequestDefaultSms = requestDefaultSms,
                onOpenLockedVault = { viewModel.requestOpenLockedVault() },
                onChangeVaultPin = { viewModel.requestChangeVaultPin() },
                onDisableVaultPin = { viewModel.requestDisableVaultPin() },
                onToggleHideLockedNotifications = { viewModel.toggleHideLockedNotifications(it) },
                onToggleRequestDeliveryReports = { viewModel.toggleRequestDeliveryReports(it) },
                onThemeModeChange = { viewModel.updateThemeMode(it) },
                onDefaultThemeChange = { viewModel.updateDefaultTheme(it) },
                onBubbleStyleChange = { viewModel.updateBubbleStyle(it) },
                onToggleBackgroundOnline = { onlineViewModel.setBackgroundOnlineEnabled(it) },
                onToggleCallNotifications = { onlineViewModel.setCallNotificationsEnabled(it) },
                onGoogleSignInSuccess = { onlineViewModel.onGoogleSignInCompleted() },
                onSignOutOnline = { onlineViewModel.logout(credentialManager) },
                onUpdatePhoneUsername = { onlineViewModel.updatePhoneUsername(it) },
                onOpenManualPairing = {
                    val first = onlineConversations.firstOrNull()
                    if (first != null) {
                        onlineViewModel.openManualPairing(first)
                    } else {
                        showSnackbar(noPeerForPairing, null, null)
                    }
                },
                onStatusMessage = { showSnackbar(it, null, null) }
            ),
            bottomPadding = bottomPad
        )
    }

    val buildSmsChatScreen: @Composable (SmsThread, Boolean, () -> Unit) -> Unit = { thread, showBack, onBack ->
        val isOnlineVerified = boundOnlineUser?.let { peer ->
            onlineContacts.firstOrNull { it.userId == peer.userId }?.keyVerified == true
        } ?: false
        val inlinePeerStatus = boundOnlineUser?.let { peer ->
            onlinePeerStatuses[peer.userId] ?: PeerConnectionStatus.OFFLINE
        } ?: PeerConnectionStatus.OFFLINE

        ChatScreen(
            state = ChatUiState(
                thread = thread,
                messages = activeMessages,
                bubbleStyle = bubbleStyle,
                isDark = isDark,
                showBackButton = showBack,
                activeSims = activeSims,
                selectedSimSubId = selectedSimSubId,
                onlineSession = onlineSession,
                onlinePeer = boundOnlineUser,
                isCheckingOnlinePeer = isCheckingOnlineUser,
                onlineConversation = boundOnlineConversation,
                onlineMessages = boundOnlineMessages,
                onlineTransfers = onlineTransfers,
                onlinePeerStatus = inlinePeerStatus,
                isOnlineKeyVerified = isOnlineVerified,
                isNetworkOnline = isNetworkOnline
            ),
            events = ChatEvents(
                onBack = onBack,
                onSendSms = { text -> viewModel.sendSms(thread, text) },
                onSendMms = { text, attachments -> viewModel.sendMms(thread, text, attachments) },
                onRetryMessage = { viewModel.retrySms(thread, it) },
                onDeleteMessage = { viewModel.deleteMessage(it) },
                onToggleReaction = { msg, emoji -> viewModel.toggleReaction(msg, emoji) },
                onToggleHidden = { viewModel.toggleHidden(thread) },
                onDeleteThread = { viewModel.requestDeleteThread(thread) },
                onThemeChange = { viewModel.setThreadTheme(thread.addressKey, it) },
                onSelectSim = { viewModel.selectSim(it) },
                onSelectOnlineChannel = { onlineViewModel.activateInlineOnlineChat() },
                onRetryOnlinePeerLookup = { onlineViewModel.bindSmsThread(thread.rawAddress, forceRefresh = true) },
                onGoogleSignInSuccess = { onlineViewModel.onGoogleSignInCompleted() },
                onConnectOnlineP2P = { onlineViewModel.connectDirectP2P(it) },
                onOpenOnlineManualPairing = { onlineViewModel.openManualPairing(it) },
                onOpenOnlineKeyVerification = { onlineViewModel.openKeyVerification(it) },
                onSendOnlineText = { conv, text -> onlineViewModel.sendTextToConversation(conv, text) },
                onSendOnlineFile = { conv, uri -> onlineViewModel.sendFileToConversation(conv, uri) },
                onRetryOnlineMessage = { conv, msg -> onlineViewModel.retryMessageForConversation(conv, msg) },
                onCancelOnlineTransfer = { conv, fid, mid -> onlineViewModel.cancelTransferForConversation(conv, fid, mid) },
                onStartOnlineCall = { uid, dname, phone -> onlineViewModel.startOnlineCall(uid, dname, phone) },
                onMessageCopied = { showSnackbar(messageCopiedText, null, null) },
                onError = { err -> showSnackbar(err, null, null) }
            )
        )
    }

    val buildOnlineChatScreen: @Composable (OnlineConversationEntity, Boolean, () -> Unit) -> Unit = { conv, showBack, onBack ->
        val isVerified = onlineContacts.firstOrNull { it.userId == conv.peerUserId }?.keyVerified == true
        OnlinePrivateChatScreen(
            state = OnlinePrivateChatUiState(
                conversation = conv,
                messages = onlineMessages,
                activeTransfers = onlineTransfers,
                peerStatus = onlinePeerStatuses[conv.peerUserId] ?: PeerConnectionStatus.OFFLINE,
                isKeyVerified = isVerified,
                showBackButton = showBack
            ),
            events = OnlinePrivateChatEvents(
                onBack = onBack,
                onConnectP2P = { onlineViewModel.connectDirectP2P(conv) },
                onOpenManualPairing = { onlineViewModel.openManualPairing(conv) },
                onOpenKeyVerification = { onlineViewModel.openKeyVerification(conv) },
                onDeleteConversation = { onlineViewModel.deleteConversation(conv.peerUserId) },
                onSendText = { onlineViewModel.sendTextMessage(it) },
                onSendFile = { onlineViewModel.sendFile(it) },
                onRetryMessage = { onlineViewModel.retryMessage(it) },
                onCancelTransfer = { fid, mid -> onlineViewModel.cancelTransfer(fid, mid) },
                onStartCall = {
                    onlineViewModel.startOnlineCall(conv.peerUserId, conv.peerDisplayName, conv.peerUsername)
                },
                onError = { err -> showSnackbar(err, null, null) }
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (!hasSmsPermissions) {
            if (showOnlineWithoutSms) {
                BackHandler { showOnlineWithoutSms = false }
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.statusBars)
                    ) {
                        if (onlineActiveConv == null) {
                            TextButton(
                                onClick = { showOnlineWithoutSms = false },
                                modifier = Modifier
                                    .padding(horizontal = PopSpacing.sm)
                                    .height(48.dp)
                                    .testTag("back_to_sms_gate_button")
                            ) {
                                Text(stringResource(R.string.back_to_setup))
                            }
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            OnlineChatRoot(
                                viewModel = onlineViewModel,
                                bottomPadding = PopSpacing.lg,
                                showExpandedSplit = false,
                                renderDialogs = false
                            )
                        }
                    }
                    OnlineDialogsHost(viewModel = onlineViewModel)
                }
            } else {
                PermissionGateScreen(
                    state = PermissionGateUiState(
                        isDefaultSmsApp = isDefaultSmsApp,
                        hasSmsPermissions = hasSmsPermissions,
                        hasNotificationsEnabled = hasNotificationsEnabled,
                        hasContactsPermission = hasContactsPermission,
                        wasDeniedOnce = wasDeniedOnce
                    ),
                    events = PermissionGateEvents(
                        onRequestDefaultSms = requestDefaultSms,
                        onRequestSmsPermissions = {
                            permissionsLauncher.launch(SmsPermissions.requiredPermissionArray())
                        },
                        onRequestNotifications = requestNotifications,
                        onRequestContacts = requestContacts,
                        onUseOnlineOnly = { showOnlineWithoutSms = true }
                    )
                )
            }
        } else {
            val navController = rememberNavController()
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route
            val currentTab = PopRoutes.routeToTab(currentRoute) ?: selectedTab

            val navigateToTab: (AppTab) -> Unit = { tab ->
                viewModel.selectTab(tab)
                val targetRoute = PopRoutes.tabToRoute(tab)
                navController.navigate(targetRoute) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isExpanded = maxWidth >= 840.dp

                // Keep Navigation Compose route synchronized with ViewModel tab/detail state (e.g., intents, deep links)
                LaunchedEffect(selectedTab) {
                    val target = PopRoutes.tabToRoute(selectedTab)
                    if (PopRoutes.isTopLevel(currentRoute) && currentRoute != target) {
                        navController.navigate(target) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }

                if (!isExpanded) {
                    LaunchedEffect(activeThread?.addressKey, onlineActiveConv?.peerUserId) {
                        val thread = activeThread
                        val oConv = onlineActiveConv
                        when {
                            thread != null -> {
                                val target = PopRoutes.chatThread(thread.addressKey)
                                if (currentRoute != PopRoutes.CHAT_THREAD ||
                                    PopRoutes.decodeArg(backStackEntry?.arguments?.getString(PopRoutes.ARG_ADDRESS_KEY)) != thread.addressKey
                                ) {
                                    navController.navigate(target) { launchSingleTop = true }
                                }
                            }
                            oConv != null -> {
                                val target = PopRoutes.onlineChat(oConv.peerUserId)
                                if (currentRoute != PopRoutes.ONLINE_CHAT ||
                                    PopRoutes.decodeArg(backStackEntry?.arguments?.getString(PopRoutes.ARG_PEER_USER_ID)) != oConv.peerUserId
                                ) {
                                    navController.navigate(target) { launchSingleTop = true }
                                }
                            }
                            currentRoute == PopRoutes.CHAT_THREAD || currentRoute == PopRoutes.ONLINE_CHAT -> {
                                navController.popBackStack(PopRoutes.tabToRoute(selectedTab), inclusive = false)
                            }
                        }
                    }
                }

                if (isExpanded) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        PopNavigationRail(
                            selectedTab = currentTab,
                            unreadCount = unreadCount,
                            onTabSelected = navigateToTab,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                        )
                        VerticalDivider(color = popColors.divider)
                        Box(
                            modifier = Modifier
                                .width(380.dp)
                                .fillMaxHeight()
                                .windowInsetsPadding(WindowInsets.statusBars)
                        ) {
                            TopLevelNavHost(
                                navController = navController,
                                shortMs = shortMs,
                                bottomPadding = PopSpacing.lg,
                                inboxContent = buildInboxContent,
                                callsContent = buildCallsContent,
                                contactsContent = buildContactsContent,
                                settingsContent = buildSettingsContent
                            )
                        }
                        VerticalDivider(color = popColors.divider)
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            val thread = activeThread
                            val oConv = onlineActiveConv
                            when {
                                oConv != null && thread == null ->
                                    buildOnlineChatScreen(oConv, false) { onlineViewModel.closeConversation() }
                                thread != null ->
                                    buildSmsChatScreen(thread, false) { viewModel.closeThread() }
                                else -> ListEmptyState(
                                    icon = Icons.Rounded.ChatBubbleOutline,
                                    title = stringResource(R.string.chats_select_empty),
                                    subtitle = stringResource(R.string.no_chats_subtitle)
                                )
                            }
                        }
                    }
                } else {
                    val showBottomBar = PopRoutes.isTopLevel(currentRoute) || currentRoute == null
                    Column(modifier = Modifier.fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = PopRoutes.CHATS,
                            enterTransition = { fadeIn(tween(shortMs)) },
                            exitTransition = { fadeOut(tween(shortMs)) },
                            modifier = Modifier.weight(1f)
                        ) {
                            composable(PopRoutes.CHATS) {
                                Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                                    buildInboxContent(PopSpacing.md)
                                }
                            }
                            composable(PopRoutes.CALLS) {
                                Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                                    buildCallsContent(PopSpacing.md)
                                }
                            }
                            composable(PopRoutes.CONTACTS) {
                                Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                                    buildContactsContent(PopSpacing.md)
                                }
                            }
                            composable(PopRoutes.SETTINGS) {
                                Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                                    buildSettingsContent(PopSpacing.md)
                                }
                            }
                            composable(
                                route = PopRoutes.CHAT_THREAD,
                                arguments = listOf(navArgument(PopRoutes.ARG_ADDRESS_KEY) { type = NavType.StringType }),
                                enterTransition = { slideInHorizontally(tween(medMs)) { it } + fadeIn(tween(shortMs)) },
                                exitTransition = { slideOutHorizontally(tween(medMs)) { it } + fadeOut(tween(shortMs)) },
                                popEnterTransition = { slideInHorizontally(tween(medMs)) { -it / 4 } + fadeIn(tween(shortMs)) },
                                popExitTransition = { slideOutHorizontally(tween(medMs)) { it } + fadeOut(tween(shortMs)) }
                            ) {
                                val thread = activeThread
                                if (thread != null) {
                                    buildSmsChatScreen(thread, true) {
                                        viewModel.closeThread()
                                        navController.popBackStack()
                                    }
                                }
                            }
                            composable(
                                route = PopRoutes.ONLINE_CHAT,
                                arguments = listOf(navArgument(PopRoutes.ARG_PEER_USER_ID) { type = NavType.StringType }),
                                enterTransition = { slideInHorizontally(tween(medMs)) { it } + fadeIn(tween(shortMs)) },
                                exitTransition = { slideOutHorizontally(tween(medMs)) { it } + fadeOut(tween(shortMs)) },
                                popEnterTransition = { slideInHorizontally(tween(medMs)) { -it / 4 } + fadeIn(tween(shortMs)) },
                                popExitTransition = { slideOutHorizontally(tween(medMs)) { it } + fadeOut(tween(shortMs)) }
                            ) {
                                val conv = onlineActiveConv
                                if (conv != null) {
                                    buildOnlineChatScreen(conv, true) {
                                        onlineViewModel.closeConversation()
                                        navController.popBackStack()
                                    }
                                }
                            }
                        }
                        if (showBottomBar) {
                            PopBottomNavBar(
                                selectedTab = currentTab,
                                unreadCount = unreadCount,
                                onTabSelected = navigateToTab
                            )
                        }
                    }
                }

                if (showNewChatDialog) {
                    NewSmsDialog(
                        contacts = contacts,
                        onDismiss = { viewModel.setShowNewChatDialog(false) },
                        onOpenNumber = { number, name -> viewModel.openThreadByAddress(number, name) },
                        onSelectContact = { contact -> viewModel.openContactThread(contact) }
                    )
                }

                threadPendingDelete?.let { target ->
                    AlertDialog(
                        onDismissRequest = { viewModel.dismissDeleteThreadDialog() },
                        title = {
                            Text(stringResource(if (isDefaultSmsApp) R.string.delete_thread_title else R.string.hide_thread_title))
                        },
                        text = {
                            Text(
                                stringResource(
                                    if (isDefaultSmsApp) R.string.delete_thread_body else R.string.hide_thread_body,
                                    target.displayName
                                )
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { viewModel.confirmDeleteThread(target) }) {
                                Text(
                                    stringResource(if (isDefaultSmsApp) R.string.action_delete else R.string.action_hide),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { viewModel.dismissDeleteThreadDialog() }) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    )
                }

                AnimatedVisibility(
                    visible = vaultModalMode != null,
                    enter = fadeIn(tween(shortMs)),
                    exit = fadeOut(tween(shortMs))
                ) {
                    vaultModalMode?.let { mode ->
                        VaultLockScreen(
                            state = VaultLockUiState(
                                mode = mode,
                                lockoutUntilMs = settings.vaultLockoutUntil,
                                failedAttempts = settings.vaultFailedAttempts,
                                maxAttempts = VaultSecurity.MAX_FAILED_ATTEMPTS
                            ),
                            events = VaultLockEvents(
                                onVerifyPin = { pin, onResult -> viewModel.verifyVaultPin(pin, onResult) },
                                onSetNewPin = { viewModel.setVaultPin(it) },
                                onDisablePin = { viewModel.disableVaultPin() },
                                onUnlocked = { viewModel.onVaultUnlocked() },
                                onDismiss = { viewModel.dismissVaultModal() }
                            )
                        )
                    }
                }

                OnlineDialogsHost(viewModel = onlineViewModel)
            }
        }

        OnlineCallOverlay(
            callState = onlineCallState,
            onAnswer = { onlineViewModel.answerOnlineCall() },
            onDeclineOrEnd = { onlineViewModel.declineOrEndOnlineCall() },
            onToggleMute = { onlineViewModel.toggleCallMute() },
            onToggleSpeaker = { onlineViewModel.toggleCallSpeaker() },
            onToggleRecord = { onlineViewModel.toggleCallRecording() },
            onRetryCall = { onlineViewModel.retryOnlineCall() },
            onError = { err ->
                showSnackbar(err, settingsLabel) {
                    runCatching { context.startActivity(DefaultSmsHelper.openAppSettingsIntent(context)) }
                }
            }
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = PopSpacing.md, vertical = if (activeThread == null) 88.dp else PopSpacing.md)
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(PopRadius.card),
                containerColor = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                actionColor = MaterialTheme.colorScheme.inversePrimary
            )
        }
    }
}

@Composable
private fun TopLevelNavHost(
    navController: NavHostController,
    shortMs: Int,
    bottomPadding: Dp,
    inboxContent: @Composable (Dp) -> Unit,
    callsContent: @Composable (Dp) -> Unit,
    contactsContent: @Composable (Dp) -> Unit,
    settingsContent: @Composable (Dp) -> Unit
) {
    NavHost(
        navController = navController,
        startDestination = PopRoutes.CHATS,
        enterTransition = { fadeIn(tween(shortMs)) },
        exitTransition = { fadeOut(tween(shortMs)) }
    ) {
        composable(PopRoutes.CHATS) { inboxContent(bottomPadding) }
        composable(PopRoutes.CALLS) { callsContent(bottomPadding) }
        composable(PopRoutes.CONTACTS) { contactsContent(bottomPadding) }
        composable(PopRoutes.SETTINGS) { settingsContent(bottomPadding) }
    }
}

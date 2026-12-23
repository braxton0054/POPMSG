package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import com.example.R
import com.example.data.OutgoingMmsAttachment
import com.example.data.SmsMessageItem
import com.example.sms.MmsHelper
import com.example.ui.components.ChatOnlineContent
import com.example.ui.components.ListEmptyState
import com.example.ui.components.OfflineBanner
import com.example.ui.components.PendingMmsAttachmentStrip
import com.example.ui.components.UnifiedChatChannel
import com.example.ui.state.ChatEvents
import com.example.ui.state.ChatUiState
import com.example.ui.theme.ChatThemePreset
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.SmsIntentHelper

@Composable
fun ChatScreen(
    state: ChatUiState,
    events: ChatEvents,
    modifier: Modifier = Modifier
) {
    val thread = state.thread
    if (state.showBackButton) {
        BackHandler(onBack = events.onBack)
    }

    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val preset = ChatThemePreset.fromId(thread.themeId)

    var selectedChannel by remember(thread.addressKey) { mutableStateOf(UnifiedChatChannel.SMS) }
    var draftText by remember(thread.addressKey) { mutableStateOf("") }
    var pendingMmsAttachments by remember(thread.addressKey) {
        mutableStateOf<List<OutgoingMmsAttachment>>(emptyList())
    }
    var showThemeSheet by remember(thread.addressKey) { mutableStateOf(false) }
    var selectedMessageForActions by remember(thread.addressKey) {
        mutableStateOf<SmsMessageItem?>(null)
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingMmsAttachments = pendingMmsAttachments + MmsHelper.resolveAttachmentMeta(context, uri, "image/jpeg")
        }
    }
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            pendingMmsAttachments = pendingMmsAttachments + MmsHelper.resolveAttachmentMeta(context, uri, "audio/mpeg")
        }
    }

    val selectedSim = remember(state.activeSims, state.selectedSimSubId) {
        state.activeSims.firstOrNull { it.subscriptionId == state.selectedSimSubId } ?: state.activeSims.firstOrNull()
    }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size, selectedChannel) {
        if (state.messages.isNotEmpty() && selectedChannel == UnifiedChatChannel.SMS) {
            listState.scrollToItem(state.messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
    ) {
        ChatTopBar(
            displayName = thread.displayName,
            rawAddress = thread.rawAddress,
            photoUri = thread.photoUri,
            isOnlinePeer = state.onlinePeer != null,
            isHidden = thread.isHidden,
            showBackButton = state.showBackButton,
            selectedChannel = selectedChannel,
            onBack = events.onBack,
            onCall = {
                val peer = state.onlinePeer
                if (peer != null && state.onlineSession != null) {
                    events.onStartOnlineCall(
                        peer.userId,
                        peer.displayName.ifBlank { thread.displayName },
                        peer.username.ifBlank { thread.rawAddress }
                    )
                } else {
                    SmsIntentHelper.openSystemDialer(context, thread.rawAddress)
                }
            },
            onOpenThemeSheet = { showThemeSheet = true },
            onToggleHidden = events.onToggleHidden,
            onDeleteThread = events.onDeleteThread,
            onSelectChannel = { channel ->
                selectedChannel = channel
                if (channel == UnifiedChatChannel.ONLINE) {
                    events.onSelectOnlineChannel()
                }
            }
        )

        if (selectedChannel == UnifiedChatChannel.ONLINE) {
            if (!state.isNetworkOnline) {
                OfflineBanner()
            }
            ChatOnlineContent(
                peerDisplayName = thread.displayName,
                peerRawAddress = thread.rawAddress,
                onlineSession = state.onlineSession,
                isCheckingPeer = state.isCheckingOnlinePeer,
                onlinePeer = state.onlinePeer,
                conversation = state.onlineConversation,
                messages = state.onlineMessages,
                activeTransfers = state.onlineTransfers,
                peerStatus = state.onlinePeerStatus,
                isKeyVerified = state.isOnlineKeyVerified,
                onGoogleSignInSuccess = events.onGoogleSignInSuccess,
                onRetryPeerLookup = events.onRetryOnlinePeerLookup,
                onSwitchToSmsWithInvite = { invite ->
                    draftText = invite
                    selectedChannel = UnifiedChatChannel.SMS
                },
                onSwitchToSms = { selectedChannel = UnifiedChatChannel.SMS },
                onConnectP2P = events.onConnectOnlineP2P,
                onOpenManualPairing = events.onOpenOnlineManualPairing,
                onOpenKeyVerification = events.onOpenOnlineKeyVerification,
                onSendText = events.onSendOnlineText,
                onSendFile = events.onSendOnlineFile,
                onRetryMessage = events.onRetryOnlineMessage,
                onCancelTransfer = events.onCancelOnlineTransfer,
                isNetworkOnline = state.isNetworkOnline,
                onError = events.onError,
                modifier = Modifier.weight(1f)
            )
        } else {
            if (state.messages.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    ListEmptyState(
                        icon = Icons.AutoMirrored.Rounded.Send,
                        title = stringResource(R.string.no_chats_title),
                        subtitle = stringResource(R.string.conversation_empty_sms, thread.displayName)
                    )
                }
            } else {
                val todayLabel = stringResource(R.string.date_today)
                val yesterdayLabel = stringResource(R.string.date_yesterday)
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = PopSpacing.lg, vertical = PopSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(PopSpacing.xs),
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("sms_message_list")
                ) {
                    itemsIndexed(items = state.messages, key = { _, msg -> msg.id }) { index, message ->
                        val prev = state.messages.getOrNull(index - 1)
                        val showDateHeader = prev == null || !isSameDay(prev.timestamp, message.timestamp)
                        val groupedWithPrev = !showDateHeader && prev?.isOutgoing == message.isOutgoing

                        if (showDateHeader) {
                            DateSeparator(label = formatDateHeader(message.timestamp, todayLabel, yesterdayLabel))
                        }
                        if (!groupedWithPrev && index > 0 && !showDateHeader) {
                            Spacer(Modifier.height(PopSpacing.xs))
                        }
                        FlatSmsBubbleRow(
                            message = message,
                            preset = preset,
                            bubbleStyle = state.bubbleStyle,
                            isDark = state.isDark,
                            onLongPress = { selectedMessageForActions = message },
                            onRetry = { events.onRetryMessage(message) },
                            onError = events.onError
                        )
                    }
                }
            }

            if (state.activeSims.size > 1 && selectedSim != null) {
                SimSelectorChip(
                    activeSims = state.activeSims,
                    selectedSim = selectedSim,
                    onSelectSim = events.onSelectSim
                )
            }

            PendingMmsAttachmentStrip(
                attachments = pendingMmsAttachments,
                accentColor = MaterialTheme.colorScheme.primary,
                onRemove = { target ->
                    pendingMmsAttachments = pendingMmsAttachments.filterNot { it == target }
                }
            )

            HorizontalDivider(color = PopThemeTokens.colors.divider)

            ChatComposerBar(
                draftText = draftText,
                hasAttachments = pendingMmsAttachments.isNotEmpty(),
                onDraftChange = { draftText = it },
                onAttachPhoto = {
                    imagePickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onAttachAudio = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                onSend = {
                    if (pendingMmsAttachments.isNotEmpty()) {
                        events.onSendMms(draftText, pendingMmsAttachments)
                        draftText = ""
                        pendingMmsAttachments = emptyList()
                    } else if (draftText.isNotBlank()) {
                        events.onSendSms(draftText)
                        draftText = ""
                    }
                }
            )
        }
    }

    selectedMessageForActions?.let { msg ->
        ChatMessageActionsSheet(
            message = msg,
            onReact = { emoji ->
                events.onToggleReaction(msg, emoji)
                selectedMessageForActions = null
            },
            onCopy = {
                clipboard.setText(AnnotatedString(msg.body))
                events.onMessageCopied()
                selectedMessageForActions = null
            },
            onDelete = {
                events.onDeleteMessage(msg)
                selectedMessageForActions = null
            },
            onDismiss = { selectedMessageForActions = null }
        )
    }

    if (showThemeSheet) {
        ChatThemeSheet(
            currentPreset = preset,
            isDark = state.isDark,
            onSelectPreset = events.onThemeChange,
            onDismiss = { showThemeSheet = false }
        )
    }
}

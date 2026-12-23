package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import com.example.R
import com.example.online.data.FileTransferProgress
import com.example.online.data.OnlineAuthSession
import com.example.online.data.OnlineConversationEntity
import com.example.online.data.OnlineDirectoryUser
import com.example.online.data.OnlineMessageEntity
import com.example.online.data.PeerConnectionStatus
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.mutableIntStateOf
import com.example.online.ui.DisappearTimerBanner
import com.example.online.ui.DisappearTimerDialog
import com.example.online.ui.OnlineMessageActionsSheet
import com.example.online.ui.OnlineMessageBubble
import com.example.online.ui.ReplyPreviewStrip
import com.example.online.ui.VoiceNoteRecordButton
import com.example.online.ui.formatRecordingTimer
import com.example.online.ui.onGoogleSignInClicked
import com.example.online.util.OnlineFileHelper
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.SmsIntentHelper
import java.io.File

enum class UnifiedChatChannel {
    SMS,
    ONLINE
}

@Composable
fun UnifiedCallHeaderButton(
    peerRawAddress: String,
    peerDisplayName: String,
    onlinePeer: OnlineDirectoryUser?,
    isSignedIn: Boolean,
    accentColor: Color,
    onStartOnlineCall: (peerUserId: String, displayName: String, realPhoneNumber: String) -> Unit,
    onError: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val micRequiredMsg = stringResource(R.string.call_mic_required)
    val resolvedPhoneNumber = remember(onlinePeer, peerRawAddress) {
        val candidate = onlinePeer?.username.orEmpty()
        if (candidate.any { it.isDigit() }) candidate else peerRawAddress
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && onlinePeer != null) {
            onStartOnlineCall(onlinePeer.userId, peerDisplayName, resolvedPhoneNumber)
        } else if (!granted) {
            onError(micRequiredMsg)
        }
    }

    IconButton(
        onClick = {
            if (onlinePeer != null && isSignedIn) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    onStartOnlineCall(onlinePeer.userId, peerDisplayName, resolvedPhoneNumber)
                } else {
                    audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            } else {
                SmsIntentHelper.openSystemDialer(context, peerRawAddress)
            }
        },
        modifier = Modifier.testTag("chat_call_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.Call,
            contentDescription = if (onlinePeer != null && isSignedIn) {
                stringResource(R.string.call_online)
            } else {
                stringResource(R.string.call_phone)
            },
            tint = accentColor
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatModeSwitcherBar(
    selectedChannel: UnifiedChatChannel,
    onSelectChannel: (UnifiedChatChannel) -> Unit,
    hasOnlineEnabled: Boolean,
    onlinePeerStatus: PeerConnectionStatus,
    modifier: Modifier = Modifier
) {
    val popColors = PopThemeTokens.colors
    val channels = UnifiedChatChannel.entries
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs)
            .testTag("chat_channel_switcher")
    ) {
        channels.forEachIndexed { index, channel ->
            val selected = selectedChannel == channel
            SegmentedButton(
                selected = selected,
                onClick = { onSelectChannel(channel) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = channels.size,
                    baseShape = RoundedCornerShape(PopRadius.field)
                ),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = popColors.accentContainer,
                    activeContentColor = popColors.onAccentContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                    inactiveContentColor = popColors.textMuted,
                    activeBorderColor = MaterialTheme.colorScheme.primary,
                    inactiveBorderColor = popColors.controlBorder
                ),
                modifier = Modifier
                    .height(48.dp)
                    .testTag(
                        if (channel == UnifiedChatChannel.SMS) "switch_channel_sms"
                        else "switch_channel_online"
                    ),
                label = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
                    ) {
                        Text(
                            text = if (channel == UnifiedChatChannel.SMS) {
                                stringResource(R.string.mode_sms)
                            } else {
                                stringResource(R.string.mode_online)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (channel == UnifiedChatChannel.ONLINE && hasOnlineEnabled) {
                            val dotColor = if (onlinePeerStatus == PeerConnectionStatus.CONNECTED_P2P) {
                                popColors.success
                            } else {
                                popColors.textMuted
                            }
                            Box(
                                modifier = Modifier
                                    .size(PopSpacing.sm)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun ChatOnlineContent(
    peerDisplayName: String,
    peerRawAddress: String,
    onlineSession: OnlineAuthSession?,
    isCheckingPeer: Boolean,
    onlinePeer: OnlineDirectoryUser?,
    conversation: OnlineConversationEntity?,
    messages: List<OnlineMessageEntity>,
    activeTransfers: Map<String, FileTransferProgress>,
    peerStatus: PeerConnectionStatus,
    isKeyVerified: Boolean,
    onGoogleSignInSuccess: () -> Unit,
    onRetryPeerLookup: () -> Unit,
    onSwitchToSmsWithInvite: (String) -> Unit,
    onSwitchToSms: () -> Unit,
    onConnectP2P: (OnlineConversationEntity) -> Unit,
    onOpenManualPairing: (OnlineConversationEntity) -> Unit,
    onOpenKeyVerification: (OnlineConversationEntity) -> Unit,
    onSendText: (OnlineConversationEntity, String, String?, String?) -> Unit,
    onSendVoiceNote: (OnlineConversationEntity, File, Int) -> Unit = { _, _, _ -> },
    onSetDisappearTimer: (OnlineConversationEntity, Int) -> Unit = { _, _ -> },
    onDeleteMessage: (OnlineConversationEntity, OnlineMessageEntity) -> Unit = { _, _ -> },
    onSendFile: (OnlineConversationEntity, Uri) -> Unit,
    onRetryMessage: (OnlineConversationEntity, OnlineMessageEntity) -> Unit,
    onCancelTransfer: (OnlineConversationEntity, String, String) -> Unit,
    isNetworkOnline: Boolean = true,
    onError: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val popColors = PopThemeTokens.colors
    val credentialManager = remember { CredentialManager.create(context) }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    if (onlineSession == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(PopSpacing.lg),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(PopRadius.card),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
            ) {
                Column(
                    modifier = Modifier.padding(PopSpacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = stringResource(R.string.mode_online),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = stringResource(R.string.calls_sign_in_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.calls_sign_in_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = popColors.textMuted,
                        textAlign = TextAlign.Center
                    )
                    if (!signInError.isNullOrBlank()) {
                        Text(
                            text = signInError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                    Button(
                        onClick = {
                            isSigningIn = true
                            signInError = null
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    isSigningIn = false
                                    onGoogleSignInSuccess()
                                    onRetryPeerLookup()
                                },
                                onAuthError = { msg ->
                                    isSigningIn = false
                                    signInError = msg
                                },
                                scope = scope,
                                onAuthCancelled = { isSigningIn = false }
                            )
                        },
                        enabled = !isSigningIn,
                        shape = RoundedCornerShape(PopRadius.field),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("inline_online_sign_in_button")
                    ) {
                        if (isSigningIn) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(stringResource(R.string.settings_online_sign_in))
                        }
                    }
                    TextButton(
                        onClick = onSwitchToSms,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(stringResource(R.string.mode_sms))
                    }
                }
            }
        }
        return
    }

    if (isCheckingPeer && onlinePeer == null) {
        ListLoadingState(
            message = stringResource(R.string.state_loading),
            modifier = modifier
        )
        return
    }

    if (onlinePeer == null || conversation == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(PopSpacing.lg),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(PopRadius.card),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
            ) {
                Column(
                    modifier = Modifier.padding(PopSpacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = stringResource(R.string.mode_online),
                        tint = popColors.textMuted,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = stringResource(R.string.online_peer_unavailable_title, peerDisplayName),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.online_peer_unavailable_body, peerRawAddress),
                        style = MaterialTheme.typography.bodyMedium,
                        color = popColors.textMuted,
                        textAlign = TextAlign.Center
                    )
                    val inviteMessage = stringResource(R.string.online_invite_sms_body, peerDisplayName)
                    Button(
                        onClick = { onSwitchToSmsWithInvite(inviteMessage) },
                        shape = RoundedCornerShape(PopRadius.field),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("invite_to_online_sms_button")
                    ) {
                        Text(stringResource(R.string.online_invite_via_sms))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        OutlinedButton(
                            onClick = onRetryPeerLookup,
                            shape = RoundedCornerShape(PopRadius.field),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(PopSpacing.xs))
                            Text(stringResource(R.string.action_retry))
                        }
                        OutlinedButton(
                            onClick = onSwitchToSms,
                            shape = RoundedCornerShape(PopRadius.field),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text(stringResource(R.string.mode_sms))
                        }
                    }
                }
            }
        }
        return
    }

    var draft by remember(conversation.peerUserId) { mutableStateOf("") }
    var showSearch by remember(conversation.peerUserId) { mutableStateOf(false) }
    var searchQuery by remember(conversation.peerUserId) { mutableStateOf("") }
    var showDisappearDialog by remember { mutableStateOf(false) }
    var replyingTo by remember(conversation.peerUserId) { mutableStateOf<OnlineMessageEntity?>(null) }
    var selectedMessage by remember { mutableStateOf<OnlineMessageEntity?>(null) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    var voiceCancelSignal by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onSendFile(conversation, uri)
    }

    val displayedMessages = remember(messages, showSearch, searchQuery) {
        if (!showSearch || searchQuery.isBlank()) {
            messages
        } else {
            val q = searchQuery.trim().lowercase()
            messages.filter {
                it.textBody.lowercase().contains(q) ||
                    it.fileName.orEmpty().lowercase().contains(q)
            }
        }
    }

    LaunchedEffect(displayedMessages.size, showSearch) {
        if (!showSearch && displayedMessages.isNotEmpty()) {
            listState.animateScrollToItem(displayedMessages.lastIndex)
        }
    }

    val statusColor = when (peerStatus) {
        PeerConnectionStatus.CONNECTED_P2P -> popColors.success
        PeerConnectionStatus.SIGNALING, PeerConnectionStatus.CONNECTING -> popColors.onWarningContainer
        PeerConnectionStatus.UNREACHABLE_NAT, PeerConnectionStatus.FAILED -> MaterialTheme.colorScheme.error
        PeerConnectionStatus.OFFLINE -> popColors.textMuted
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (!isNetworkOnline) {
            OfflineBanner(text = stringResource(R.string.state_offline_banner))
        }

        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PopSpacing.sm, vertical = PopSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                Box(
                    modifier = Modifier
                        .size(PopSpacing.sm)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = peerStatus.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = popColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showDisappearDialog = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = stringResource(R.string.disappear_title),
                        tint = if (conversation.disappearAfterSeconds > 0) MaterialTheme.colorScheme.primary else popColors.textMuted
                    )
                }
                IconButton(onClick = {
                    showSearch = !showSearch
                    if (!showSearch) searchQuery = ""
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.action_search),
                        tint = if (showSearch) MaterialTheme.colorScheme.primary else popColors.textMuted
                    )
                }
            }
        }

        if (showSearch) {
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(PopRadius.field))
                            .background(popColors.surfaceHigh)
                            .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
                    ) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_in_chat_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = popColors.textMuted
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            singleLine = true,
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    IconButton(onClick = {
                        if (searchQuery.isNotEmpty()) searchQuery = "" else showSearch = false
                    }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_search))
                    }
                }
            }
        }

        if (conversation.disappearAfterSeconds > 0) {
            DisappearTimerBanner(
                seconds = conversation.disappearAfterSeconds,
                onClick = { showDisappearDialog = true }
            )
        }

        if (peerStatus != PeerConnectionStatus.CONNECTED_P2P) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                ) {
                    Box(
                        modifier = Modifier
                            .size(PopSpacing.sm)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = when (peerStatus) {
                            PeerConnectionStatus.UNREACHABLE_NAT, PeerConnectionStatus.FAILED ->
                                stringResource(R.string.online_status_failed_hint, peerStatus.label)
                            PeerConnectionStatus.SIGNALING, PeerConnectionStatus.CONNECTING ->
                                peerStatus.label
                            else ->
                                stringResource(R.string.online_status_offline_hint, peerStatus.label)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = popColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (peerStatus == PeerConnectionStatus.UNREACHABLE_NAT || peerStatus == PeerConnectionStatus.FAILED) {
                        TextButton(
                            onClick = { onOpenManualPairing(conversation) },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(stringResource(R.string.online_action_pair))
                        }
                    }
                    TextButton(
                        onClick = { onConnectP2P(conversation) },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(stringResource(R.string.online_action_connect))
                    }
                }
            }
        }

        val fileNotSavedMsg = stringResource(R.string.online_file_not_saved)
        val noAppMsg = stringResource(R.string.online_no_app_to_open)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = PopSpacing.md, vertical = PopSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
        ) {
            if (displayedMessages.isEmpty()) {
                item {
                    ListEmptyState(
                        icon = Icons.Rounded.Public,
                        title = if (showSearch && searchQuery.isNotBlank()) {
                            stringResource(R.string.search_in_chat_no_matches)
                        } else {
                            stringResource(R.string.conversation_empty_sms, peerDisplayName)
                        },
                        subtitle = if (showSearch && searchQuery.isNotBlank()) {
                            stringResource(R.string.empty_search_subtitle)
                        } else {
                            stringResource(
                                R.string.online_chat_empty_subtitle,
                                onlinePeer.username.ifBlank { peerRawAddress }
                            )
                        }
                    )
                }
            }

            items(displayedMessages, key = { it.messageId }) { msg ->
                val liveTransfer = msg.fileId?.let { activeTransfers[it] }
                OnlineMessageBubble(
                    message = msg,
                    liveProgress = liveTransfer,
                    onRetry = { onRetryMessage(conversation, msg) },
                    onCancel = {
                        val fid = msg.fileId
                        if (!fid.isNullOrBlank()) onCancelTransfer(conversation, fid, msg.messageId)
                    },
                    onOpenFile = {
                        val path = msg.localFilePath
                        if (path.isNullOrBlank()) {
                            onError(fileNotSavedMsg)
                        } else {
                            OnlineFileHelper.openLocalFile(context, path, msg.fileMimeType)
                                .onFailure { err ->
                                    onError(err.message ?: noAppMsg)
                                }
                        }
                    },
                    onLongPress = { selectedMessage = msg },
                    onError = onError
                )
            }
        }

        replyingTo?.let { reply ->
            ReplyPreviewStrip(
                previewText = reply.textBody.ifBlank { reply.fileName.orEmpty() },
                onDismiss = { replyingTo = null }
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PopSpacing.sm, vertical = PopSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                if (isRecordingVoice) {
                    IconButton(onClick = { voiceCancelSignal += 1 }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.voice_cancel),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(PopRadius.field))
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error)
                        )
                        Text(
                            text = stringResource(R.string.voice_recording_timer, formatRecordingTimer(recordingSeconds)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            filePicker.launch(
                                arrayOf(
                                    "image/*", "video/*", "audio/*", "application/pdf",
                                    "application/msword", "application/vnd.openxmlformats-officedocument.*",
                                    "application/vnd.ms-*", "text/plain", "text/csv", "application/zip"
                                )
                            )
                        },
                        modifier = Modifier.testTag("inline_online_attach_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = stringResource(R.string.attach_media),
                            tint = popColors.textMuted
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(PopRadius.field))
                            .background(popColors.surfaceHigh)
                            .border(1.dp, popColors.controlBorder.copy(alpha = 0.45f), RoundedCornerShape(PopRadius.field))
                            .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = stringResource(R.string.message_placeholder),
                                style = MaterialTheme.typography.bodyLarge,
                                color = popColors.textMuted
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("inline_online_message_input")
                        )
                    }
                }

                if (draft.isNotBlank() && !isRecordingVoice) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable {
                                onSendText(
                                    conversation,
                                    draft,
                                    replyingTo?.messageId,
                                    replyingTo?.textBody?.ifBlank { replyingTo?.fileName.orEmpty() }
                                )
                                draft = ""
                                replyingTo = null
                            }
                            .testTag("inline_online_send_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.send_message),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    VoiceNoteRecordButton(
                        onVoiceRecorded = { file, dur -> onSendVoiceNote(conversation, file, dur) },
                        onRecordingStateChanged = { rec, sec ->
                            isRecordingVoice = rec
                            recordingSeconds = sec
                        },
                        onError = onError,
                        cancelSignal = voiceCancelSignal
                    )
                }
            }
        }
    }

    if (showDisappearDialog) {
        DisappearTimerDialog(
            currentSeconds = conversation.disappearAfterSeconds,
            onSelect = { onSetDisappearTimer(conversation, it) },
            onDismiss = { showDisappearDialog = false }
        )
    }

    selectedMessage?.let { msg ->
        OnlineMessageActionsSheet(
            message = msg,
            onReply = { replyingTo = msg },
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("PopMsg", msg.textBody))
            },
            onDelete = { onDeleteMessage(conversation, msg) },
            onDismiss = { selectedMessage = null }
        )
    }
}

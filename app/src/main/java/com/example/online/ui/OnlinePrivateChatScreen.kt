package com.example.online.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.online.data.FileTransferProgress
import com.example.online.data.OnlineMessageEntity
import com.example.online.data.OnlineMessageStatus
import com.example.online.data.OnlineMessageType
import com.example.online.data.OnlineTransferStatus
import com.example.online.data.PeerConnectionStatus
import com.example.online.util.OnlineFileHelper
import com.example.ui.components.ContactAvatar
import com.example.ui.components.ListEmptyState
import com.example.ui.state.OnlinePrivateChatEvents
import com.example.ui.state.OnlinePrivateChatUiState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OnlinePrivateChatScreen(
    state: OnlinePrivateChatUiState,
    events: OnlinePrivateChatEvents
) {
    val conversation = state.conversation
    val messages = state.messages
    val activeTransfers = state.activeTransfers
    val peerStatus = state.peerStatus
    val showBackButton = state.showBackButton
    val context = LocalContext.current
    val popColors = PopThemeTokens.colors

    var draft by remember { mutableStateOf("") }
    var inlineError by remember(conversation.peerUserId) { mutableStateOf<String?>(null) }
    var showOverflow by remember { mutableStateOf(false) }
    var showDisappearDialog by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember(conversation.peerUserId) { mutableStateOf("") }
    var replyingTo by remember(conversation.peerUserId) { mutableStateOf<OnlineMessageEntity?>(null) }
    var selectedMessage by remember { mutableStateOf<OnlineMessageEntity?>(null) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    var voiceCancelSignal by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    val micRequiredMsg = stringResource(R.string.call_mic_required)
    val fileNotSavedMsg = stringResource(R.string.online_file_not_saved)
    val noAppMsg = stringResource(R.string.online_no_app_to_open)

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

    BackHandler(enabled = showBackButton || showSearch) {
        if (showSearch) {
            showSearch = false
            searchQuery = ""
        } else {
            events.onBack()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) events.onSendFile(uri)
    }

    val callAudioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            inlineError = null
            events.onStartCall()
        } else {
            inlineError = micRequiredMsg
            events.onError(micRequiredMsg)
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PopSpacing.xs, vertical = PopSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showBackButton) {
                    IconButton(onClick = events.onBack, modifier = Modifier.testTag("online_chat_back")) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                }
                ContactAvatar(displayName = conversation.peerDisplayName, photoUri = null, size = 40.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = PopSpacing.sm)
                ) {
                    Text(
                        text = conversation.peerDisplayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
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
                            text = buildString {
                                if (conversation.peerUsername.isNotBlank() &&
                                    conversation.peerUsername != conversation.peerDisplayName
                                ) {
                                    append(conversation.peerUsername)
                                    append(" · ")
                                }
                                append(peerStatus.label)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = popColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = {
                        showSearch = !showSearch
                        if (!showSearch) searchQuery = ""
                    },
                    modifier = Modifier.testTag("online_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.action_search),
                        tint = if (showSearch) MaterialTheme.colorScheme.primary else popColors.textMuted
                    )
                }
                IconButton(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) events.onStartCall() else callAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    modifier = Modifier.testTag("online_call_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = stringResource(R.string.call_online),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Box {
                    IconButton(
                        onClick = { showOverflow = true },
                        modifier = Modifier.testTag("online_chat_overflow")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.action_more_options),
                            tint = popColors.textMuted
                        )
                    }
                    DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.disappear_title)) },
                            leadingIcon = { Icon(Icons.Rounded.Timer, contentDescription = null) },
                            onClick = {
                                showOverflow = false
                                showDisappearDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.verify_title)) },
                            onClick = {
                                showOverflow = false
                                events.onOpenKeyVerification()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                showOverflow = false
                                events.onDeleteConversation()
                            }
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = popColors.divider)

        if (showSearch) {
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.search_in_chat_placeholder)) },
                    singleLine = true,
                    shape = RoundedCornerShape(PopRadius.field),
                    trailingIcon = {
                        IconButton(onClick = {
                            if (searchQuery.isNotEmpty()) searchQuery = "" else showSearch = false
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_search))
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs)
                        .testTag("online_search_input")
                )
            }
            HorizontalDivider(color = popColors.divider)
        }

        if (conversation.disappearAfterSeconds > 0) {
            DisappearTimerBanner(
                seconds = conversation.disappearAfterSeconds,
                onClick = { showDisappearDialog = true }
            )
        }

        if (peerStatus != PeerConnectionStatus.CONNECTED_P2P) {
            Surface(
                color = if (peerStatus == PeerConnectionStatus.UNREACHABLE_NAT || peerStatus == PeerConnectionStatus.FAILED) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    popColors.surfaceHigh
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                ) {
                    Text(
                        text = when (peerStatus) {
                            PeerConnectionStatus.UNREACHABLE_NAT, PeerConnectionStatus.FAILED ->
                                stringResource(R.string.online_status_failed_hint, peerStatus.label)
                            PeerConnectionStatus.SIGNALING, PeerConnectionStatus.CONNECTING ->
                                stringResource(R.string.call_status_connecting)
                            else ->
                                stringResource(R.string.online_status_offline_hint, peerStatus.label)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (peerStatus == PeerConnectionStatus.UNREACHABLE_NAT || peerStatus == PeerConnectionStatus.FAILED) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (peerStatus == PeerConnectionStatus.UNREACHABLE_NAT || peerStatus == PeerConnectionStatus.FAILED) {
                        TextButton(onClick = events.onOpenManualPairing, modifier = Modifier.height(48.dp)) {
                            Text(stringResource(R.string.online_action_pair))
                        }
                    }
                    TextButton(onClick = events.onConnectP2P, modifier = Modifier.height(48.dp)) {
                        Text(stringResource(R.string.online_action_connect))
                    }
                }
            }
        }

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
                            stringResource(R.string.conversation_empty_sms, conversation.peerDisplayName)
                        },
                        subtitle = if (showSearch && searchQuery.isNotBlank()) {
                            stringResource(R.string.empty_search_subtitle)
                        } else {
                            stringResource(
                                R.string.online_chat_empty_subtitle,
                                conversation.peerUsername.ifBlank { conversation.peerDisplayName }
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
                    onRetry = { events.onRetryMessage(msg) },
                    onCancel = {
                        val fid = msg.fileId
                        if (!fid.isNullOrBlank()) events.onCancelTransfer(fid, msg.messageId)
                    },
                    onOpenFile = {
                        val path = msg.localFilePath
                        if (path.isNullOrBlank()) {
                            inlineError = fileNotSavedMsg
                            events.onError(fileNotSavedMsg)
                        } else {
                            OnlineFileHelper.openLocalFile(context, path, msg.fileMimeType)
                                .onFailure { err ->
                                    val errMsg = err.message ?: noAppMsg
                                    inlineError = errMsg
                                    events.onError(errMsg)
                                }
                        }
                    },
                    onLongPress = { selectedMessage = msg },
                    onError = { err ->
                        inlineError = err
                        events.onError(err)
                    }
                )
            }
        }

        inlineError?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(PopRadius.card),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs)
                    .testTag("online_private_chat_error_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { inlineError = null }, modifier = Modifier.height(48.dp)) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        }

        replyingTo?.let { reply ->
            ReplyPreviewStrip(
                previewText = reply.textBody.ifBlank { reply.fileName.orEmpty() },
                onDismiss = { replyingTo = null }
            )
        }

        HorizontalDivider(color = popColors.divider)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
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
                        modifier = Modifier.testTag("online_attach_file_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = stringResource(R.string.attach_media),
                            tint = popColors.textMuted
                        )
                    }

                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text(stringResource(R.string.message_placeholder)) },
                        maxLines = 4,
                        shape = RoundedCornerShape(PopRadius.field),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = popColors.controlBorder.copy(alpha = 0.45f),
                            focusedContainerColor = popColors.surfaceHigh,
                            unfocusedContainerColor = popColors.surfaceHigh
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (draft.isNotBlank()) {
                                    events.onSendText(
                                        draft,
                                        replyingTo?.messageId,
                                        replyingTo?.textBody?.ifBlank { replyingTo?.fileName.orEmpty() }
                                    )
                                    draft = ""
                                    replyingTo = null
                                }
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("online_message_input")
                    )
                }

                if (draft.isNotBlank() && !isRecordingVoice) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable {
                                events.onSendText(
                                    draft,
                                    replyingTo?.messageId,
                                    replyingTo?.textBody?.ifBlank { replyingTo?.fileName.orEmpty() }
                                )
                                draft = ""
                                replyingTo = null
                            }
                            .testTag("online_send_button"),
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
                        onVoiceRecorded = { file, dur -> events.onSendVoiceNote(file, dur) },
                        onRecordingStateChanged = { rec, sec ->
                            isRecordingVoice = rec
                            recordingSeconds = sec
                        },
                        onError = { err ->
                            inlineError = err
                            events.onError(err)
                        },
                        cancelSignal = voiceCancelSignal
                    )
                }
            }
        }
    }

    if (showDisappearDialog) {
        DisappearTimerDialog(
            currentSeconds = conversation.disappearAfterSeconds,
            onSelect = { events.onSetDisappearTimer(it) },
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
            onDelete = { events.onDeleteMessage(msg) },
            onDismiss = { selectedMessage = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnlineMessageBubble(
    message: OnlineMessageEntity,
    liveProgress: FileTransferProgress?,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onOpenFile: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    onError: (String) -> Unit = {}
) {
    val popColors = PopThemeTokens.colors
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val statusEnum = runCatching { OnlineMessageStatus.valueOf(message.status) }
        .getOrDefault(OnlineMessageStatus.PENDING)
    val transferEnum = liveProgress?.status
        ?: runCatching { OnlineTransferStatus.valueOf(message.transferStatus) }
            .getOrDefault(OnlineTransferStatus.NONE)
    val progress = liveProgress?.fraction ?: message.transferProgress

    val align = if (message.isOutgoing) Alignment.End else Alignment.Start
    val bubbleShape = RoundedCornerShape(
        topStart = PopRadius.bubble,
        topEnd = PopRadius.bubble,
        bottomStart = if (message.isOutgoing) PopRadius.bubble else PopSpacing.xs,
        bottomEnd = if (message.isOutgoing) PopSpacing.xs else PopRadius.bubble
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 290.dp)
                .clip(bubbleShape)
                .background(
                    if (message.isOutgoing) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surface
                )
                .then(
                    if (!message.isOutgoing) {
                        Modifier.border(1.dp, popColors.divider, bubbleShape)
                    } else Modifier
                )
                .then(
                    if (onLongPress != null) {
                        Modifier.combinedClickable(onClick = {}, onLongClick = onLongPress)
                    } else Modifier
                )
                .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
        ) {
            val fg = if (message.isOutgoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            Column(verticalArrangement = Arrangement.spacedBy(PopSpacing.xs)) {
                if (!message.replyToPreview.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(PopRadius.field))
                            .background(fg.copy(alpha = 0.12f))
                            .padding(horizontal = PopSpacing.sm, vertical = PopSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .height(20.dp)
                                .background(fg.copy(alpha = 0.7f))
                        )
                        Text(
                            text = message.replyToPreview,
                            style = MaterialTheme.typography.bodySmall,
                            color = fg.copy(alpha = 0.9f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                when (message.type) {
                    OnlineMessageType.VOICE.name -> {
                        OnlineVoiceNoteRow(
                            localFilePath = message.localFilePath,
                            durationSec = message.audioDurationSec,
                            foregroundColor = fg,
                            onError = onError
                        )
                        if (transferEnum == OnlineTransferStatus.TRANSFERRING) {
                            LinearProgressIndicator(
                                progress = { progress },
                                color = fg,
                                trackColor = fg.copy(alpha = 0.25f),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    OnlineMessageType.FILE.name -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.InsertDriveFile,
                                contentDescription = message.fileName ?: stringResource(R.string.attach_media),
                                tint = fg,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = message.fileName ?: stringResource(R.string.attach_media),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = fg,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = OnlineFileHelper.formatSize(message.fileSizeBytes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = fg.copy(alpha = 0.8f)
                                )
                            }
                        }

                        if (transferEnum == OnlineTransferStatus.TRANSFERRING) {
                            LinearProgressIndicator(
                                progress = { progress },
                                color = fg,
                                trackColor = fg.copy(alpha = 0.25f),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${(progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = fg
                                )
                                TextButton(onClick = onCancel, modifier = Modifier.height(48.dp)) {
                                    Icon(
                                        Icons.Rounded.Cancel,
                                        contentDescription = stringResource(R.string.action_cancel),
                                        tint = fg,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.size(PopSpacing.xs))
                                    Text(stringResource(R.string.action_cancel), color = fg)
                                }
                            }
                        } else if (transferEnum == OnlineTransferStatus.COMPLETED || !message.localFilePath.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = onOpenFile,
                                shape = RoundedCornerShape(PopRadius.field),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.FolderOpen,
                                    contentDescription = stringResource(R.string.online_open_file),
                                    tint = fg,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(PopSpacing.xs))
                                Text(stringResource(R.string.online_open_file), color = fg)
                            }
                        }

                        if (message.isOutgoing && (transferEnum == OnlineTransferStatus.FAILED ||
                                transferEnum == OnlineTransferStatus.CANCELLED ||
                                transferEnum == OnlineTransferStatus.QUEUED)
                        ) {
                            TextButton(onClick = onRetry, modifier = Modifier.height(48.dp)) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.action_retry),
                                    tint = fg,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.size(PopSpacing.xs))
                                Text(stringResource(R.string.action_retry), color = fg)
                            }
                        }
                    }

                    else -> {
                        Text(
                            text = message.textBody,
                            style = MaterialTheme.typography.bodyLarge,
                            color = fg
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .padding(horizontal = PopSpacing.xs, vertical = PopSpacing.xs)
                .then(
                    if (message.isOutgoing && (statusEnum == OnlineMessageStatus.PENDING || statusEnum == OnlineMessageStatus.FAILED)) {
                        Modifier.clickable { onRetry() }
                    } else Modifier
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
        ) {
            if (message.expiresAtMs != null) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = stringResource(R.string.disappear_title),
                    tint = popColors.textMuted,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = timeFormatter.format(Date(message.timestamp)),
                style = MaterialTheme.typography.labelSmall,
                color = popColors.textMuted
            )
            if (message.isOutgoing) {
                val (icon, label, tint) = when (statusEnum) {
                    OnlineMessageStatus.DELIVERED ->
                        Triple(Icons.Rounded.DoneAll, stringResource(R.string.status_delivered), popColors.success)
                    OnlineMessageStatus.SENT_P2P ->
                        Triple(Icons.Rounded.Check, stringResource(R.string.status_sent), popColors.textMuted)
                    OnlineMessageStatus.SENDING ->
                        Triple(Icons.Rounded.Schedule, stringResource(R.string.status_sending), popColors.textMuted)
                    OnlineMessageStatus.PENDING ->
                        Triple(Icons.Rounded.Schedule, stringResource(R.string.action_retry), popColors.onWarningContainer)
                    OnlineMessageStatus.FAILED ->
                        Triple(Icons.Rounded.ErrorOutline, stringResource(R.string.status_failed), MaterialTheme.colorScheme.error)
                }
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
                Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
                if (statusEnum == OnlineMessageStatus.FAILED) {
                    Text(
                        text = "· ${stringResource(R.string.action_retry)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

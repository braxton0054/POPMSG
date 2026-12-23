package com.example.online.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.online.data.OnlineCallLogEntity
import com.example.online.data.OnlineCallOutcome
import com.example.online.data.OnlineHubSection
import com.example.online.data.PeerConnectionStatus
import com.example.ui.components.ContactAvatar
import com.example.ui.components.ListEmptyState
import com.example.ui.components.UnreadCountBadge
import com.example.ui.state.OnlineHubEvents
import com.example.ui.state.OnlineHubUiState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.TimeFormat

@Composable
internal fun OnlineCallsSection(
    state: OnlineHubUiState,
    events: OnlineHubEvents,
    bottomPadding: Dp,
    modifier: Modifier = Modifier
) {
    var showMissedOnly by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)) {
                FilterChip(
                    selected = !showMissedOnly,
                    onClick = { showMissedOnly = false },
                    label = { Text(stringResource(R.string.calls_filter_all)) },
                    modifier = Modifier.height(48.dp).testTag("online_calls_filter_all")
                )
                FilterChip(
                    selected = showMissedOnly,
                    onClick = { showMissedOnly = true },
                    label = { Text(stringResource(R.string.calls_filter_missed)) },
                    modifier = Modifier.height(48.dp).testTag("online_calls_filter_missed")
                )
            }
            if (state.callLogs.isNotEmpty()) {
                TextButton(
                    onClick = events.onClearCallLogs,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.action_clear_all), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Spacer(Modifier.height(PopSpacing.sm))
        val displayedLogs = if (showMissedOnly) {
            state.callLogs.filter {
                it.outcome == OnlineCallOutcome.MISSED.name ||
                    it.outcome == OnlineCallOutcome.NO_ANSWER.name ||
                    it.outcome == OnlineCallOutcome.NOT_REACHABLE.name
            }
        } else {
            state.callLogs
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
        ) {
            if (displayedLogs.isEmpty()) {
                item {
                    ListEmptyState(
                        icon = Icons.Rounded.Call,
                        title = stringResource(
                            if (showMissedOnly) R.string.calls_empty_missed_title
                            else R.string.calls_empty_title
                        ),
                        subtitle = stringResource(R.string.online_calls_empty_body),
                        actionLabel = stringResource(R.string.online_go_to_chats),
                        onAction = { events.onSelectSection(OnlineHubSection.CHATS) }
                    )
                }
            }
            items(displayedLogs, key = { it.callId }) { log ->
                CallLogCard(
                    log = log,
                    onCallBack = { events.onCallBack(log.peerUserId, log.peerDisplayName, log.peerPhoneNumber) },
                    onDelete = { events.onDeleteCallLog(log.callId) }
                )
            }
        }
    }
}

@Composable
internal fun OnlineChatsSection(
    state: OnlineHubUiState,
    events: OnlineHubEvents,
    hasNotifications: Boolean,
    canDrawOverlays: Boolean,
    needsPhoneUsername: Boolean,
    onRequestNotifications: () -> Unit,
    onRequestOverlay: () -> Unit,
    bottomPadding: Dp,
    modifier: Modifier = Modifier
) {
    val popColors = PopThemeTokens.colors
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
    ) {
        if (!hasNotifications) {
            item {
                OnlinePromptCard(
                    icon = Icons.Rounded.NotificationsActive,
                    title = stringResource(R.string.online_notif_prompt_title),
                    body = stringResource(R.string.online_notif_prompt_body),
                    actionLabel = stringResource(R.string.action_allow),
                    onAction = onRequestNotifications,
                    testTag = "online_hub_notif_prompt_button"
                )
            }
        }
        if (!canDrawOverlays) {
            item {
                OnlinePromptCard(
                    icon = Icons.Rounded.Call,
                    title = stringResource(R.string.settings_overlay_title),
                    body = stringResource(R.string.settings_overlay_sub),
                    actionLabel = stringResource(R.string.action_allow),
                    onAction = onRequestOverlay,
                    testTag = "online_hub_overlay_prompt_button"
                )
            }
        }
        if (needsPhoneUsername) {
            item {
                OnlinePromptCard(
                    icon = Icons.Rounded.Phone,
                    title = stringResource(R.string.online_phone_handle_title),
                    body = stringResource(R.string.online_phone_handle_body),
                    actionLabel = stringResource(R.string.online_phone_set_number),
                    onAction = { events.onSelectSection(OnlineHubSection.PROFILE) },
                    testTag = "online_hub_phone_prompt_button"
                )
            }
        }
        if (state.conversations.isEmpty()) {
            item {
                ListEmptyState(
                    icon = Icons.Rounded.Public,
                    title = stringResource(R.string.online_no_chats_title),
                    subtitle = stringResource(R.string.online_no_chats_body),
                    actionLabel = stringResource(R.string.online_find_users),
                    onAction = { events.onSelectSection(OnlineHubSection.SEARCH) }
                )
            }
        }
        items(state.conversations, key = { it.peerUserId }) { conv ->
            val status = state.peerStatuses[conv.peerUserId] ?: PeerConnectionStatus.OFFLINE
            val dotColor = when (status) {
                PeerConnectionStatus.CONNECTED_P2P -> popColors.success
                PeerConnectionStatus.CONNECTING, PeerConnectionStatus.SIGNALING -> popColors.onWarningContainer
                PeerConnectionStatus.UNREACHABLE_NAT, PeerConnectionStatus.FAILED -> MaterialTheme.colorScheme.error
                PeerConnectionStatus.OFFLINE -> popColors.textMuted
            }
            Surface(
                shape = RoundedCornerShape(PopRadius.card),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
                    .clickable { events.onOpenConversation(conv) }
                    .testTag("online_conv_${conv.peerUserId}")
            ) {
                Row(
                    modifier = Modifier.padding(PopSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
                ) {
                    Box {
                        ContactAvatar(displayName = conv.peerDisplayName, photoUri = null, size = 44.dp)
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = conv.peerDisplayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = conv.lastMessagePreview.ifBlank { "${conv.peerUsername} · ${status.label}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = popColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (conv.unreadCount > 0) {
                        UnreadCountBadge(count = conv.unreadCount)
                    }
                    IconButton(onClick = { events.onDeleteConversation(conv.peerUserId) }) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = popColors.textMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun OnlineSearchSection(
    state: OnlineHubUiState,
    events: OnlineHubEvents,
    bottomPadding: Dp,
    modifier: Modifier = Modifier
) {
    val popColors = PopThemeTokens.colors
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = events.onSearchQueryChange,
                placeholder = { Text(stringResource(R.string.online_search_placeholder)) },
                singleLine = true,
                shape = RoundedCornerShape(PopRadius.field),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = popColors.controlBorder
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { events.onSearchSubmit() }),
                modifier = Modifier.weight(1f).testTag("online_search_input")
            )
            Button(
                onClick = events.onSearchSubmit,
                enabled = !state.isSearching && state.searchQuery.isNotBlank(),
                shape = RoundedCornerShape(PopRadius.field),
                modifier = Modifier.height(48.dp).testTag("online_search_button")
            ) {
                if (state.isSearching) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.action_search))
                }
            }
        }
        Spacer(Modifier.height(PopSpacing.sm))
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
        ) {
            items(state.searchResults, key = { it.userId }) { user ->
                val isAdded = state.contacts.any { it.userId == user.userId }
                Surface(
                    shape = RoundedCornerShape(PopRadius.card),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
                ) {
                    Row(
                        modifier = Modifier.padding(PopSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        ContactAvatar(displayName = user.displayName, photoUri = null, size = 40.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = "${user.username} · ${
                                    stringResource(if (user.isOnline) R.string.mode_online else R.string.online_status_offline)
                                }",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (user.isOnline) popColors.success else popColors.textMuted
                            )
                        }
                        if (!isAdded) {
                            IconButton(onClick = { events.onAddContact(user) }) {
                                Icon(
                                    Icons.Rounded.PersonAdd,
                                    contentDescription = stringResource(R.string.action_enable),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = { events.onStartChatUser(user) }) {
                            Icon(
                                Icons.Rounded.ChatBubbleOutline,
                                contentDescription = stringResource(R.string.action_message),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun OnlineContactsSection(
    state: OnlineHubUiState,
    events: OnlineHubEvents,
    bottomPadding: Dp,
    modifier: Modifier = Modifier
) {
    val popColors = PopThemeTokens.colors
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.online_saved_contacts_count, state.contacts.size),
                style = MaterialTheme.typography.labelLarge,
                color = popColors.textMuted
            )
            OutlinedButton(onClick = events.onRefreshPresence, modifier = Modifier.height(48.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(PopSpacing.xs))
                Text(stringResource(R.string.refresh))
            }
        }
        Spacer(Modifier.height(PopSpacing.sm))
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
        ) {
            if (state.contacts.isEmpty()) {
                item {
                    ListEmptyState(
                        icon = Icons.Rounded.Public,
                        title = stringResource(R.string.online_no_contacts_title),
                        subtitle = stringResource(R.string.online_no_contacts_body),
                        actionLabel = stringResource(R.string.online_find_users),
                        onAction = { events.onSelectSection(OnlineHubSection.SEARCH) }
                    )
                }
            }
            items(state.contacts, key = { it.userId }) { contact ->
                val p2p = state.peerStatuses[contact.userId] == PeerConnectionStatus.CONNECTED_P2P
                Surface(
                    shape = RoundedCornerShape(PopRadius.card),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
                        .clickable { events.onStartChatContact(contact) }
                ) {
                    Row(
                        modifier = Modifier.padding(PopSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        Box {
                            ContactAvatar(displayName = contact.displayName, photoUri = null, size = 40.dp)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(if (p2p || contact.isOnline) popColors.success else popColors.textMuted)
                                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
                            ) {
                                Text(
                                    text = contact.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                if (contact.keyVerified) {
                                    Icon(
                                        Icons.Rounded.VerifiedUser,
                                        contentDescription = null,
                                        tint = popColors.success,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${contact.username} · ${
                                    stringResource(
                                        if (p2p || contact.isOnline) R.string.mode_online
                                        else R.string.online_status_offline
                                    )
                                }",
                                style = MaterialTheme.typography.bodySmall,
                                color = popColors.textMuted
                            )
                        }
                        IconButton(onClick = { events.onRemoveContact(contact.userId) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = popColors.textMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun OnlineProfileSection(
    state: OnlineHubUiState,
    events: OnlineHubEvents,
    needsPhoneUsername: Boolean,
    canDrawOverlays: Boolean,
    onRequestOverlay: () -> Unit,
    bottomPadding: Dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val popColors = PopThemeTokens.colors
    val session = state.session
    var phoneInput by remember(session.username) {
        mutableStateOf(if (needsPhoneUsername) "" else session.username)
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
    ) {
        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
        ) {
            Column(
                modifier = Modifier.padding(PopSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                Text(session.displayName, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Text("${session.username} · ${session.email}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.settings_online_user_id, session.userId),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = popColors.textMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)) {
                    OutlinedButton(
                        onClick = { copyToClipboard(context, "User ID", session.userId) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(PopSpacing.xs))
                        Text(stringResource(R.string.settings_online_copy_id))
                    }
                    OutlinedButton(
                        onClick = { copyToClipboard(context, "Fingerprint", session.publicKeyFingerprint) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text(stringResource(R.string.settings_online_copy_key))
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
        ) {
            Column(
                modifier = Modifier.padding(PopSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                ) {
                    Icon(
                        imageVector = if (needsPhoneUsername) Icons.Rounded.Phone else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (needsPhoneUsername) MaterialTheme.colorScheme.primary else popColors.success
                    )
                    Text(
                        text = stringResource(R.string.settings_online_phone_hint),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    placeholder = { Text(stringResource(R.string.online_phone_hint_example)) },
                    singleLine = true,
                    shape = RoundedCornerShape(PopRadius.field),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (phoneInput.isNotBlank() && !state.isUpdatingPhone) {
                                events.onUpdatePhoneUsername(phoneInput)
                            }
                        }
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("online_phone_input")
                )
                Button(
                    onClick = { events.onUpdatePhoneUsername(phoneInput) },
                    enabled = phoneInput.isNotBlank() && !state.isUpdatingPhone,
                    shape = RoundedCornerShape(PopRadius.field),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_online_phone_button")
                ) {
                    if (state.isUpdatingPhone) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(stringResource(R.string.settings_online_phone_save))
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
        ) {
            Column(
                modifier = Modifier.padding(PopSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_always_online), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = state.isBackgroundOnlineEnabled,
                        onCheckedChange = events.onToggleBackgroundOnline,
                        modifier = Modifier.testTag("online_background_reachability_switch")
                    )
                }
                HorizontalDivider(color = popColors.divider)
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_call_alerts), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = state.isCallNotificationsEnabled,
                        onCheckedChange = events.onToggleCallNotifications,
                        modifier = Modifier.testTag("online_call_notifications_switch")
                    )
                }
                if (!canDrawOverlays) {
                    HorizontalDivider(color = popColors.divider)
                    TextButton(
                        onClick = onRequestOverlay,
                        modifier = Modifier.height(48.dp).testTag("online_profile_overlay_button")
                    ) {
                        Text(stringResource(R.string.settings_overlay_title))
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = popColors.surfaceHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(PopSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                Text(stringResource(R.string.online_privacy_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.online_privacy_body), style = MaterialTheme.typography.bodySmall, color = popColors.textMuted)
            }
        }

        Button(
            onClick = events.onLogout,
            shape = RoundedCornerShape(PopRadius.field),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("online_logout_button")
        ) {
            Text(stringResource(R.string.settings_online_sign_out))
        }
    }
}

@Composable
private fun CallLogCard(
    log: OnlineCallLogEntity,
    onCallBack: () -> Unit,
    onDelete: () -> Unit
) {
    val popColors = PopThemeTokens.colors
    val outcome = runCatching { OnlineCallOutcome.valueOf(log.outcome) }.getOrDefault(OnlineCallOutcome.MISSED)
    val isMissedOrFailed = outcome == OnlineCallOutcome.MISSED ||
        outcome == OnlineCallOutcome.NO_ANSWER ||
        outcome == OnlineCallOutcome.NOT_REACHABLE ||
        outcome == OnlineCallOutcome.DECLINED
    val icon = when (outcome) {
        OnlineCallOutcome.MISSED -> Icons.AutoMirrored.Rounded.CallMissed
        OnlineCallOutcome.INCOMING_ANSWERED, OnlineCallOutcome.DECLINED -> Icons.AutoMirrored.Rounded.CallReceived
        OnlineCallOutcome.OUTGOING_ANSWERED, OnlineCallOutcome.NO_ANSWER, OnlineCallOutcome.NOT_REACHABLE ->
            Icons.AutoMirrored.Rounded.CallMade
    }
    val tint = when {
        isMissedOrFailed -> MaterialTheme.colorScheme.error
        log.isOutgoing -> popColors.textMuted
        else -> popColors.success
    }
    val statusText = when (outcome) {
        OnlineCallOutcome.INCOMING_ANSWERED -> stringResource(R.string.call_type_incoming)
        OnlineCallOutcome.OUTGOING_ANSWERED -> stringResource(R.string.call_type_outgoing)
        OnlineCallOutcome.MISSED -> stringResource(R.string.call_type_missed)
        OnlineCallOutcome.NO_ANSWER -> stringResource(R.string.online_call_no_answer)
        OnlineCallOutcome.NOT_REACHABLE -> stringResource(R.string.online_call_not_reachable)
        OnlineCallOutcome.DECLINED -> stringResource(R.string.online_call_declined)
    }
    val durationText = if (log.durationSeconds > 0) {
        " · %02d:%02d".format(log.durationSeconds / 60, log.durationSeconds % 60)
    } else ""

    Surface(
        shape = RoundedCornerShape(PopRadius.card),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
            .testTag("online_call_log_${log.callId}")
    ) {
        Row(
            modifier = Modifier.padding(PopSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(popColors.surfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = statusText, tint = tint, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = log.peerDisplayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (outcome == OnlineCallOutcome.MISSED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$statusText$durationText · ${TimeFormat.formatConversationTime(log.startedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = popColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onCallBack,
                modifier = Modifier.testTag("call_back_${log.callId}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = stringResource(R.string.action_call_back),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = popColors.textMuted
                )
            }
        }
    }
}

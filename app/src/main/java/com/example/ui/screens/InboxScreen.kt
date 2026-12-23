package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ChatFilter
import com.example.data.SmsThread
import com.example.online.data.OnlineConversationEntity
import com.example.ui.components.ChannelBadge
import com.example.ui.components.ContactAvatar
import com.example.ui.components.ListEmptyState
import com.example.ui.components.ListErrorState
import com.example.ui.components.ListLoadingState
import com.example.ui.components.OfflineBanner
import com.example.ui.components.UnreadCountBadge
import com.example.ui.state.InboxEvents
import com.example.ui.state.InboxUiState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.TimeFormat

sealed class UnifiedChatListItem {
    abstract val sortTime: Long
    abstract val itemKey: String

    data class Sms(val thread: SmsThread) : UnifiedChatListItem() {
        override val sortTime: Long get() = thread.lastMessageTime
        override val itemKey: String get() = "sms_${thread.addressKey}"
    }

    data class Online(val conversation: OnlineConversationEntity) : UnifiedChatListItem() {
        override val sortTime: Long get() = conversation.lastMessageTime
        override val itemKey: String get() = "online_${conversation.peerUserId}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    state: InboxUiState,
    events: InboxEvents,
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val threads = state.threads
    val onlineConversations = state.onlineConversations
    val selectedAddressKey = state.selectedAddressKey
    val searchQuery = state.searchQuery
    val activeFilter = state.activeFilter
    val unreadCount = state.unreadCount
    val isLoading = state.isLoading
    val errorMessage = state.errorMessage
    val isNetworkOnline = state.isNetworkOnline
    val isDefaultSmsApp = state.isDefaultSmsApp
    val hasNotificationsEnabled = state.hasNotificationsEnabled
    val isVaultUnlocked = state.isVaultUnlocked
    val lockedCount = state.lockedCount
    val onSearchChange = events.onSearchChange
    val onFilterChange = events.onFilterChange
    val onThreadClick = events.onThreadClick
    val onOnlineConversationClick = events.onOnlineConversationClick
    val onTogglePin = events.onTogglePin
    val onToggleHidden = events.onToggleHidden
    val onOpenLockedVault = events.onOpenLockedVault
    val onLockVault = events.onLockVault
    val onRequestDeleteThread = events.onRequestDeleteThread
    val onMarkAllRead = events.onMarkAllRead
    val onRequestDefaultSms = events.onRequestDefaultSms
    val onRequestNotifications = events.onRequestNotifications
    val onRefresh = events.onRefresh
    val onNewSmsClick = events.onNewSmsClick
    var searchExpanded by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val mergedItems = remember(threads, onlineConversations, activeFilter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val smsItems = threads.map { UnifiedChatListItem.Sms(it) }
        val onlineItems = if (activeFilter == ChatFilter.HIDDEN) {
            emptyList()
        } else {
            onlineConversations.filter { conv ->
                val matchesFilter = when (activeFilter) {
                    ChatFilter.ALL -> true
                    ChatFilter.UNREAD -> conv.unreadCount > 0
                    ChatFilter.PINNED -> false
                    ChatFilter.HIDDEN -> false
                }
                val matchesQuery = q.isEmpty() ||
                    conv.peerDisplayName.lowercase().contains(q) ||
                    conv.peerUsername.lowercase().contains(q) ||
                    conv.lastMessagePreview.lowercase().contains(q)
                matchesFilter && matchesQuery
            }.map { UnifiedChatListItem.Online(it) }
        }
        (smsItems + onlineItems).sortedWith(
            compareByDescending<UnifiedChatListItem> {
                it is UnifiedChatListItem.Sms && it.thread.isPinned
            }.thenByDescending { it.sortTime }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Flat Top Bar: Title, Search, Overflow (Mark all read, Hidden chats)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = PopSpacing.lg,
                        end = PopSpacing.xs,
                        top = PopSpacing.sm,
                        bottom = PopSpacing.xs
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.tab_chats),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            searchExpanded = !searchExpanded
                            if (!searchExpanded) onSearchChange("")
                        },
                        modifier = Modifier.testTag("inbox_search_toggle")
                    ) {
                        Icon(
                            imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.action_search),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.testTag("inbox_overflow_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.action_more_options),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.mark_all_read)) },
                                leadingIcon = { Icon(Icons.Rounded.DoneAll, contentDescription = null) },
                                enabled = unreadCount > 0,
                                onClick = {
                                    showOverflowMenu = false
                                    onMarkAllRead()
                                },
                                modifier = Modifier.testTag("inbox_mark_all_read")
                            )
                            DropdownMenuItem(
                                text = {
                                    val base = stringResource(R.string.hidden_chats)
                                    Text(if (lockedCount > 0 && isVaultUnlocked) "$base ($lockedCount)" else base)
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isVaultUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenLockedVault()
                                },
                                modifier = Modifier.testTag("inbox_vault_button")
                            )
                            if (isVaultUnlocked) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.lock_vault)) },
                                    leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onLockVault()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (!isNetworkOnline) {
                OfflineBanner(text = stringResource(R.string.chats_offline_online_note))
            }

            // Actionable setup banner when default SMS or notifications are off
            AnimatedVisibility(visible = !isDefaultSmsApp || !hasNotificationsEnabled) {
                val needDefault = !isDefaultSmsApp
                Surface(
                    shape = RoundedCornerShape(PopRadius.card),
                    color = PopThemeTokens.colors.accentContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xs)
                        .clickable {
                            if (needDefault) onRequestDefaultSms() else onRequestNotifications()
                        }
                        .testTag("inbox_setup_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(PopSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
                    ) {
                        Icon(
                            imageVector = if (needDefault) Icons.Rounded.Sms else Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = PopThemeTokens.colors.onAccentContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    if (needDefault) R.string.setup_banner_default_sms_title
                                    else R.string.setup_banner_notif_title
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = PopThemeTokens.colors.onAccentContainer
                            )
                            Text(
                                text = stringResource(
                                    if (needDefault) R.string.setup_banner_default_sms_subtitle
                                    else R.string.setup_banner_notif_subtitle
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = PopThemeTokens.colors.onAccentContainer
                            )
                        }
                    }
                }
            }

            // Expandable Search Field
            AnimatedVisibility(
                visible = searchExpanded || searchQuery.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text(stringResource(R.string.search_placeholder)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.clear_search)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(PopRadius.field),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = PopThemeTokens.colors.controlBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xs)
                        .testTag("inbox_search_input")
                )
            }

            // Filter Chips: All, Unread, Pinned (Hidden opens via overflow)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                val visibleFilters = listOf(ChatFilter.ALL, ChatFilter.UNREAD, ChatFilter.PINNED)
                visibleFilters.forEach { filter ->
                    val selected = filter == activeFilter
                    val labelRes = when (filter) {
                        ChatFilter.ALL -> R.string.filter_all
                        ChatFilter.UNREAD -> R.string.filter_unread
                        ChatFilter.PINNED -> R.string.filter_pinned
                        ChatFilter.HIDDEN -> R.string.filter_hidden
                    }
                    FilterChip(
                        selected = selected,
                        onClick = { onFilterChange(filter) },
                        label = {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PopThemeTokens.colors.accentContainer,
                            selectedLabelColor = PopThemeTokens.colors.onAccentContainer,
                            containerColor = MaterialTheme.colorScheme.surface,
                            labelColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = PopThemeTokens.colors.controlBorder,
                            selectedBorderColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("filter_chip_${filter.name.lowercase()}")
                    )
                }

                if (activeFilter == ChatFilter.HIDDEN && isVaultUnlocked) {
                    FilterChip(
                        selected = true,
                        onClick = { onFilterChange(ChatFilter.ALL) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.LockOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.hidden_chats),
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_close),
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("filter_chip_hidden")
                    )
                }
            }

            if (activeFilter == ChatFilter.HIDDEN && isVaultUnlocked) {
                Surface(
                    shape = RoundedCornerShape(PopRadius.card),
                    color = PopThemeTokens.colors.surfaceHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xs)
                        .clickable(onClick = onLockVault)
                        .testTag("vault_unlocked_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(PopSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        Icon(
                            Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.vault_unlocked),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.vault_unlocked_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = PopThemeTokens.colors.textMuted
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = PopThemeTokens.colors.divider)

            // Pull-to-refresh unified list
            PullToRefreshBox(
                isRefreshing = isLoading,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    isLoading && mergedItems.isEmpty() -> {
                        ListLoadingState(message = stringResource(R.string.chats_loading))
                    }
                    errorMessage != null && mergedItems.isEmpty() -> {
                        ListErrorState(
                            message = errorMessage,
                            onRetry = onRefresh
                        )
                    }
                    mergedItems.isEmpty() -> {
                        val isFiltered = searchQuery.isNotBlank() || activeFilter != ChatFilter.ALL
                        val isVaultEmpty = activeFilter == ChatFilter.HIDDEN && searchQuery.isBlank()
                        ListEmptyState(
                            icon = if (isVaultEmpty) Icons.Rounded.Lock else Icons.Outlined.ChatBubbleOutline,
                            title = stringResource(
                                when {
                                    isVaultEmpty -> R.string.empty_vault_title
                                    isFiltered -> R.string.empty_search_title
                                    else -> R.string.no_chats_title
                                }
                            ),
                            subtitle = stringResource(
                                when {
                                    isVaultEmpty -> R.string.empty_vault_subtitle
                                    isFiltered -> R.string.empty_search_subtitle
                                    else -> R.string.no_chats_subtitle
                                }
                            ),
                            actionLabel = if (isFiltered) {
                                stringResource(R.string.show_all_messages)
                            } else {
                                stringResource(R.string.new_message)
                            },
                            onAction = {
                                if (isFiltered) {
                                    onSearchChange("")
                                    onFilterChange(ChatFilter.ALL)
                                } else {
                                    onNewSmsClick()
                                }
                            }
                        )
                    }
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = bottomPadding + 88.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("chats_list")
                        ) {
                            items(items = mergedItems, key = { it.itemKey }) { item ->
                                when (item) {
                                    is UnifiedChatListItem.Sms -> {
                                        UnifiedChatRow(
                                            displayName = item.thread.displayName,
                                            photoUri = item.thread.photoUri,
                                            preview = item.thread.lastMessagePreview.ifBlank {
                                                stringResource(R.string.no_preview_text)
                                            },
                                            timestamp = item.thread.lastMessageTime,
                                            unreadCount = item.thread.unreadCount,
                                            isOnlineChannel = false,
                                            isPinned = item.thread.isPinned,
                                            isHidden = item.thread.isHidden,
                                            isSelected = item.thread.addressKey == selectedAddressKey,
                                            isDefaultSmsApp = isDefaultSmsApp,
                                            onClick = { onThreadClick(item.thread) },
                                            onTogglePin = { onTogglePin(item.thread) },
                                            onToggleHidden = { onToggleHidden(item.thread) },
                                            onRequestDelete = { onRequestDeleteThread(item.thread) },
                                            rowTestTag = "sms_thread_card_${item.thread.addressKey}"
                                        )
                                    }
                                    is UnifiedChatListItem.Online -> {
                                        UnifiedChatRow(
                                            displayName = item.conversation.peerDisplayName,
                                            photoUri = null,
                                            preview = item.conversation.lastMessagePreview.ifBlank {
                                                stringResource(R.string.no_preview_text)
                                            },
                                            timestamp = item.conversation.lastMessageTime,
                                            unreadCount = item.conversation.unreadCount,
                                            isOnlineChannel = true,
                                            isPinned = false,
                                            isHidden = false,
                                            isSelected = false,
                                            isDefaultSmsApp = isDefaultSmsApp,
                                            onClick = { onOnlineConversationClick(item.conversation) },
                                            rowTestTag = "online_thread_card_${item.conversation.peerUserId}"
                                        )
                                    }
                                }
                                HorizontalDivider(
                                    color = PopThemeTokens.colors.divider,
                                    modifier = Modifier.padding(start = 72.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = onNewSmsClick,
            icon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
            text = {
                Text(
                    text = stringResource(R.string.new_message),
                    style = MaterialTheme.typography.labelLarge
                )
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(PopRadius.card),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = PopSpacing.lg, bottom = bottomPadding + PopSpacing.lg)
                .testTag("new_sms_fab")
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UnifiedChatRow(
    displayName: String,
    photoUri: String?,
    preview: String,
    timestamp: Long,
    unreadCount: Int,
    isOnlineChannel: Boolean,
    isPinned: Boolean,
    isHidden: Boolean,
    isSelected: Boolean,
    isDefaultSmsApp: Boolean,
    onClick: () -> Unit,
    onTogglePin: (() -> Unit)? = null,
    onToggleHidden: (() -> Unit)? = null,
    onRequestDelete: (() -> Unit)? = null,
    rowTestTag: String
) {
    var showMenu by remember { mutableStateOf(false) }
    val hasUnread = unreadCount > 0
    val hasContextMenu = onTogglePin != null || onToggleHidden != null || onRequestDelete != null
    val rowBg = if (isSelected) PopThemeTokens.colors.accentContainer.copy(alpha = 0.4f)
    else MaterialTheme.colorScheme.surface

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .background(rowBg)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (hasContextMenu) {
                        { showMenu = true }
                    } else null
                )
                .padding(horizontal = PopSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
        ) {
            ContactAvatar(
                displayName = displayName,
                photoUri = photoUri,
                size = 44.dp,
                highlightAccent = hasUnread
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    ChannelBadge(
                        label = stringResource(
                            if (isOnlineChannel) R.string.mode_online else R.string.mode_sms
                        ),
                        isOnline = isOnlineChannel
                    )
                    if (isPinned) {
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = stringResource(R.string.filter_pinned),
                            tint = PopThemeTokens.colors.textMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    if (isHidden) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = stringResource(R.string.filter_hidden),
                            tint = PopThemeTokens.colors.textMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (hasUnread) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        PopThemeTokens.colors.textMuted
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                Text(
                    text = TimeFormat.formatConversationTime(timestamp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasUnread) MaterialTheme.colorScheme.primary
                    else PopThemeTokens.colors.textMuted
                )
                if (hasUnread) {
                    UnreadCountBadge(count = unreadCount)
                } else {
                    Spacer(Modifier.height(16.dp))
                }
            }
        }

        if (hasContextMenu) {
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                onTogglePin?.let { action ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(if (isPinned) R.string.action_unpin else R.string.action_pin)
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.PushPin, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            action()
                        }
                    )
                }
                onToggleHidden?.let { action ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(if (isHidden) R.string.action_unhide else R.string.action_hide)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                if (isHidden) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            showMenu = false
                            action()
                        }
                    )
                }
                onRequestDelete?.let { action ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(
                                    if (isDefaultSmsApp) R.string.action_delete else R.string.action_hide
                                ),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showMenu = false
                            action()
                        }
                    )
                }
            }
        }
    }
}

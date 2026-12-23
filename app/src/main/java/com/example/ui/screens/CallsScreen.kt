package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.online.data.OnlineCallLogEntity
import com.example.online.data.OnlineCallOutcome
import com.example.online.data.OnlineContactEntity
import com.example.ui.components.ContactAvatar
import com.example.ui.components.ListEmptyState
import com.example.ui.components.ListErrorState
import com.example.ui.components.ListLoadingState
import com.example.ui.components.OfflineBanner
import com.example.ui.state.CallsEvents
import com.example.ui.state.CallsUiState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.TimeFormat

private enum class CallsFilter { ALL, MISSED }

@Composable
fun CallsScreen(
    state: CallsUiState,
    events: CallsEvents,
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val callLogs = state.callLogs
    val onlineContacts = state.onlineContacts
    val isSignedIn = state.isSignedIn
    val isLoading = state.isLoading
    val errorMessage = state.errorMessage
    val isNetworkOnline = state.isNetworkOnline
    val onCallBack = events.onCallBack
    val onClearHistory = events.onClearHistory
    val onRetry = events.onRetry
    val onOpenSignIn = events.onOpenSignIn
    var filter by remember { mutableStateOf(CallsFilter.ALL) }
    var showOverflow by remember { mutableStateOf(false) }
    var showStartCallPicker by remember { mutableStateOf(false) }

    val filteredLogs = remember(callLogs, filter) {
        when (filter) {
            CallsFilter.ALL -> callLogs
            CallsFilter.MISSED -> callLogs.filter {
                it.outcome == OnlineCallOutcome.MISSED.name
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top bar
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
                text = stringResource(R.string.calls_title),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            Box {
                IconButton(
                    onClick = { showOverflow = true },
                    modifier = Modifier.testTag("calls_overflow_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.action_more_options),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                DropdownMenu(
                    expanded = showOverflow,
                    onDismissRequest = { showOverflow = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.calls_clear_history)) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                        enabled = callLogs.isNotEmpty(),
                        onClick = {
                            showOverflow = false
                            onClearHistory()
                        },
                        modifier = Modifier.testTag("calls_clear_history_item")
                    )
                }
            }
        }

        if (!isNetworkOnline) {
            OfflineBanner(text = stringResource(R.string.calls_offline_note))
        }

        // All / Missed filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
        ) {
            listOf(
                CallsFilter.ALL to R.string.calls_filter_all,
                CallsFilter.MISSED to R.string.calls_filter_missed
            ).forEach { (item, labelRes) ->
                val selected = filter == item
                FilterChip(
                    selected = selected,
                    onClick = { filter = item },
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
                        .testTag("calls_filter_${item.name.lowercase()}")
                )
            }
        }

        HorizontalDivider(color = PopThemeTokens.colors.divider)

        when {
            !isSignedIn -> {
                ListEmptyState(
                    icon = Icons.Rounded.Call,
                    title = stringResource(R.string.calls_sign_in_title),
                    subtitle = stringResource(R.string.calls_sign_in_subtitle),
                    actionLabel = stringResource(R.string.settings_online_sign_in),
                    onAction = onOpenSignIn,
                    actionTestTag = "calls_sign_in_button"
                )
            }
            isLoading && callLogs.isEmpty() -> {
                ListLoadingState(message = stringResource(R.string.calls_loading))
            }
            errorMessage != null && callLogs.isEmpty() -> {
                ListErrorState(
                    message = errorMessage,
                    onRetry = onRetry
                )
            }
            filteredLogs.isEmpty() -> {
                ListEmptyState(
                    icon = Icons.Rounded.Call,
                    title = stringResource(
                        if (filter == CallsFilter.MISSED) R.string.calls_empty_missed_title
                        else R.string.calls_empty_title
                    ),
                    subtitle = stringResource(
                        if (filter == CallsFilter.MISSED) R.string.calls_empty_missed_subtitle
                        else R.string.calls_empty_subtitle
                    ),
                    actionLabel = stringResource(R.string.action_start_call),
                    onAction = { showStartCallPicker = true },
                    actionTestTag = "calls_start_call_button"
                )
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = bottomPadding + PopSpacing.lg),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("calls_list")
                ) {
                    items(filteredLogs, key = { it.callId }) { log ->
                        CallLogRow(
                            log = log,
                            onCallBack = {
                                onCallBack(log.peerUserId, log.peerDisplayName, log.peerPhoneNumber)
                            }
                        )
                        HorizontalDivider(
                            color = PopThemeTokens.colors.divider,
                            modifier = Modifier.padding(start = 72.dp)
                        )
                    }
                }
            }
        }
    }

    if (showStartCallPicker) {
        StartCallPickerDialog(
            contacts = onlineContacts,
            onDismiss = { showStartCallPicker = false },
            onSelect = { contact ->
                showStartCallPicker = false
                onCallBack(contact.userId, contact.displayName, contact.username)
            }
        )
    }
}

@Composable
private fun CallLogRow(
    log: OnlineCallLogEntity,
    onCallBack: () -> Unit
) {
    val isMissed = log.outcome == OnlineCallOutcome.MISSED.name
    val isUnreachable = log.outcome == OnlineCallOutcome.NOT_REACHABLE.name ||
        log.outcome == OnlineCallOutcome.NO_ANSWER.name
    val dirIcon = when {
        isMissed -> Icons.AutoMirrored.Rounded.CallMissed
        log.isOutgoing -> Icons.AutoMirrored.Rounded.CallMade
        else -> Icons.AutoMirrored.Rounded.CallReceived
    }
    val statusTint = if (isMissed || isUnreachable) {
        MaterialTheme.colorScheme.error
    } else {
        PopThemeTokens.colors.textMuted
    }
    val typeLabel = stringResource(
        when {
            isMissed -> R.string.call_type_missed
            isUnreachable -> R.string.call_type_unreachable
            log.isOutgoing -> R.string.call_type_outgoing
            else -> R.string.call_type_incoming
        }
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onCallBack)
            .padding(start = PopSpacing.lg, end = PopSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
    ) {
        ContactAvatar(
            displayName = log.peerDisplayName,
            size = 44.dp
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = log.peerDisplayName,
                style = MaterialTheme.typography.titleMedium,
                color = if (isMissed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                Icon(
                    imageVector = dirIcon,
                    contentDescription = typeLabel,
                    tint = statusTint,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "$typeLabel · ${TimeFormat.formatConversationTime(log.startedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = statusTint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
    }
}

@Composable
private fun StartCallPickerDialog(
    contacts: List<OnlineContactEntity>,
    onDismiss: () -> Unit,
    onSelect: (OnlineContactEntity) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(PopSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.calls_picker_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close)
                        )
                    }
                }

                if (contacts.isEmpty()) {
                    Text(
                        text = stringResource(R.string.calls_picker_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PopThemeTokens.colors.textMuted
                    )
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(PopRadius.field),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(stringResource(R.string.action_close))
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(PopSpacing.xs)
                    ) {
                        items(contacts, key = { it.userId }) { contact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(contact) }
                                    .padding(vertical = PopSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
                            ) {
                                ContactAvatar(displayName = contact.displayName, size = 40.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = contact.username,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PopThemeTokens.colors.textMuted,
                                        maxLines = 1
                                    )
                                }
                                Icon(
                                    Icons.Rounded.Call,
                                    contentDescription = stringResource(R.string.action_call),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

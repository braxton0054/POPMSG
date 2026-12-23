package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ReactionEmojis
import com.example.data.SimLineInfo
import com.example.data.SmsMessageItem
import com.example.ui.components.ContactAvatar
import com.example.ui.components.UnifiedChatChannel
import com.example.ui.theme.ChatThemePreset
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens

@Composable
internal fun ChatTopBar(
    displayName: String,
    rawAddress: String,
    photoUri: String?,
    isOnlinePeer: Boolean,
    isHidden: Boolean,
    showBackButton: Boolean,
    selectedChannel: UnifiedChatChannel,
    onBack: () -> Unit,
    onCall: () -> Unit,
    onOpenThemeSheet: () -> Unit,
    onToggleHidden: () -> Unit,
    onDeleteThread: () -> Unit,
    onSelectChannel: (UnifiedChatChannel) -> Unit
) {
    var showOverflowMenu by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PopSpacing.xs, vertical = PopSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                if (showBackButton) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("chat_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else {
                    Spacer(Modifier.width(PopSpacing.sm))
                }

                ContactAvatar(displayName = displayName, photoUri = photoUri, size = 40.dp)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = PopSpacing.xs)
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = when {
                        isOnlinePeer -> stringResource(R.string.mode_online)
                        displayName != rawAddress -> rawAddress
                        else -> stringResource(R.string.conversation_mobile_label)
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isOnlinePeer) PopThemeTokens.colors.success else PopThemeTokens.colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onCall,
                    modifier = Modifier.testTag("chat_call_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = stringResource(R.string.action_call),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.testTag("chat_overflow_button")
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
                            text = { Text(stringResource(R.string.change_theme)) },
                            leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onOpenThemeSheet()
                            },
                            modifier = Modifier.testTag("chat_theme_button")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(if (isHidden) R.string.action_unhide else R.string.action_hide))
                            },
                            leadingIcon = {
                                Icon(
                                    if (isHidden) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onToggleHidden()
                            },
                            modifier = Modifier.testTag("chat_lock_button")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            onClick = {
                                showOverflowMenu = false
                                onDeleteThread()
                            },
                            modifier = Modifier.testTag("chat_delete_button")
                        )
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xs)
            ) {
                val channels = listOf(
                    UnifiedChatChannel.SMS to stringResource(R.string.mode_sms),
                    UnifiedChatChannel.ONLINE to stringResource(R.string.mode_online)
                )
                channels.forEachIndexed { idx, (channel, label) ->
                    SegmentedButton(
                        selected = selectedChannel == channel,
                        onClick = { onSelectChannel(channel) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = idx,
                            count = channels.size,
                            baseShape = RoundedCornerShape(PopRadius.field)
                        ),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = PopThemeTokens.colors.accentContainer,
                            activeContentColor = PopThemeTokens.colors.onAccentContainer,
                            inactiveContainerColor = MaterialTheme.colorScheme.surface,
                            inactiveContentColor = PopThemeTokens.colors.textMuted,
                            activeBorderColor = MaterialTheme.colorScheme.primary,
                            inactiveBorderColor = PopThemeTokens.colors.controlBorder
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("channel_segment_${channel.name.lowercase()}")
                    ) {
                        Text(text = label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            HorizontalDivider(color = PopThemeTokens.colors.divider)
        }
    }
}

@Composable
internal fun SimSelectorChip(
    activeSims: List<SimLineInfo>,
    selectedSim: SimLineInfo,
    onSelectSim: (Int) -> Unit
) {
    var showSimMenu by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PopSpacing.lg, vertical = PopSpacing.xs)
    ) {
        Surface(
            shape = RoundedCornerShape(PopRadius.field),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .border(1.dp, PopThemeTokens.colors.controlBorder, RoundedCornerShape(PopRadius.field))
                .clickable { showSimMenu = true }
                .testTag("chat_sim_selector")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SimCard,
                    contentDescription = stringResource(R.string.sim_label),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = selectedSim.fullLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = stringResource(R.string.sim_switch),
                    tint = PopThemeTokens.colors.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        DropdownMenu(expanded = showSimMenu, onDismissRequest = { showSimMenu = false }) {
            activeSims.forEach { sim ->
                val isSelected = sim.subscriptionId == selectedSim.subscriptionId
                DropdownMenuItem(
                    text = { Text(sim.fullLabel) },
                    trailingIcon = {
                        if (isSelected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    onClick = {
                        showSimMenu = false
                        onSelectSim(sim.subscriptionId)
                    }
                )
            }
        }
    }
}

@Composable
internal fun ChatComposerBar(
    draftText: String,
    hasAttachments: Boolean,
    onDraftChange: (String) -> Unit,
    onAttachPhoto: () -> Unit,
    onAttachAudio: () -> Unit,
    onSend: () -> Unit
) {
    var showAttachMenu by remember { mutableStateOf(false) }
    val canSend = draftText.isNotBlank() || hasAttachments

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = PopSpacing.sm, vertical = PopSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
    ) {
        Box {
            IconButton(
                onClick = { showAttachMenu = true },
                modifier = Modifier.testTag("mms_attach_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AttachFile,
                    contentDescription = stringResource(R.string.attach_media),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            DropdownMenu(expanded = showAttachMenu, onDismissRequest = { showAttachMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.attach_photo)) },
                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                    onClick = {
                        showAttachMenu = false
                        onAttachPhoto()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.attach_audio)) },
                    leadingIcon = { Icon(Icons.Rounded.Audiotrack, contentDescription = null) },
                    onClick = {
                        showAttachMenu = false
                        onAttachAudio()
                    }
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(PopRadius.field))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, PopThemeTokens.colors.controlBorder.copy(alpha = 0.5f), RoundedCornerShape(PopRadius.field))
                .padding(horizontal = PopSpacing.md, vertical = PopSpacing.md),
            contentAlignment = Alignment.CenterStart
        ) {
            if (draftText.isEmpty()) {
                Text(
                    text = stringResource(if (hasAttachments) R.string.mms_caption_placeholder else R.string.message_placeholder),
                    style = MaterialTheme.typography.bodyLarge,
                    color = PopThemeTokens.colors.textMuted
                )
            }
            BasicTextField(
                value = draftText,
                onValueChange = onDraftChange,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().testTag("chat_message_input")
            )
        }

        IconButton(
            enabled = canSend,
            onClick = onSend,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (canSend) MaterialTheme.colorScheme.primary else PopThemeTokens.colors.surfaceHigh)
                .testTag("chat_send_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = stringResource(R.string.send_message),
                tint = if (canSend) MaterialTheme.colorScheme.onPrimary else PopThemeTokens.colors.textMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatMessageActionsSheet(
    message: SmsMessageItem,
    onReact: (String) -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = PopRadius.sheet, topEnd = PopRadius.sheet)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = PopSpacing.lg)
                .padding(bottom = PopSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
        ) {
            Text(stringResource(R.string.message_actions), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                ReactionEmojis.forEach { emoji ->
                    val isSelected = message.reaction == emoji
                    Surface(
                        shape = CircleShape,
                        color = if (isSelected) PopThemeTokens.colors.accentContainer else PopThemeTokens.colors.surfaceHigh,
                        modifier = Modifier
                            .size(48.dp)
                            .clickable { onReact(emoji) }
                            .testTag("react_emoji_$emoji")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(text = emoji, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            HorizontalDivider(color = PopThemeTokens.colors.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable(onClick = onCopy)
                    .padding(horizontal = PopSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                Text(stringResource(R.string.action_copy), style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable(onClick = onDelete)
                    .padding(horizontal = PopSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.action_delete), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatThemeSheet(
    currentPreset: ChatThemePreset,
    isDark: Boolean,
    onSelectPreset: (ChatThemePreset) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = PopRadius.sheet, topEnd = PopRadius.sheet)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = PopSpacing.lg)
                .padding(bottom = PopSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(PopSpacing.lg)
        ) {
            Text(stringResource(R.string.theme_sheet_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(R.string.theme_sheet_color), style = MaterialTheme.typography.labelLarge, color = PopThemeTokens.colors.textMuted)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
            ) {
                ChatThemePreset.entries.forEach { option ->
                    val selected = option == currentPreset
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(PopSpacing.xs),
                        modifier = Modifier.clickable { onSelectPreset(option) }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(option.outgoingColor(isDark))
                                .then(
                                    if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = option.onOutgoingColor(isDark),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(option.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(PopRadius.field),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text(stringResource(R.string.theme_sheet_done))
            }
        }
    }
}

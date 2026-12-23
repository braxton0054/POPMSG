package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.AppTab
import com.example.data.DeviceContact
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens

@Composable
private fun AppTab.labelRes(): Int = when (this) {
    AppTab.CHATS -> R.string.tab_chats
    AppTab.CALLS -> R.string.tab_calls
    AppTab.CONTACTS -> R.string.tab_contacts
    AppTab.SETTINGS -> R.string.tab_settings
}

private fun AppTab.iconVector(selected: Boolean) = when (this) {
    AppTab.CHATS -> if (selected) Icons.Rounded.ChatBubble else Icons.Outlined.ChatBubbleOutline
    AppTab.CALLS -> if (selected) Icons.Rounded.Call else Icons.Outlined.Call
    AppTab.CONTACTS -> if (selected) Icons.Rounded.People else Icons.Outlined.PeopleOutline
    AppTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
}

@Composable
fun PopBottomNavBar(
    selectedTab: AppTab,
    unreadCount: Int,
    onTabSelected: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(color = PopThemeTokens.colors.divider)
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            AppTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
                val label = stringResource(tab.labelRes())
                NavigationBarItem(
                    selected = isSelected,
                    onClick = { onTabSelected(tab) },
                    alwaysShowLabel = true,
                    icon = {
                        Box {
                            Icon(
                                imageVector = tab.iconVector(isSelected),
                                contentDescription = label,
                                modifier = Modifier.size(22.dp)
                            )
                            if (tab == AppTab.CHATS && unreadCount > 0 && !isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .then(Modifier)
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = CircleShape,
                                        modifier = Modifier.size(8.dp)
                                    ) {}
                                }
                            }
                        }
                    },
                    label = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PopThemeTokens.colors.onAccentContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = PopThemeTokens.colors.accentContainer,
                        unselectedIconColor = PopThemeTokens.colors.textMuted,
                        unselectedTextColor = PopThemeTokens.colors.textMuted
                    ),
                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
fun PopNavigationRail(
    selectedTab: AppTab,
    unreadCount: Int,
    onTabSelected: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationRail(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Spacer(Modifier.height(PopSpacing.lg))
        AppTab.entries.forEach { tab ->
            val selected = selectedTab == tab
            val label = stringResource(tab.labelRes())
            NavigationRailItem(
                selected = selected,
                onClick = { onTabSelected(tab) },
                alwaysShowLabel = true,
                icon = {
                    Box {
                        Icon(
                            imageVector = tab.iconVector(selected),
                            contentDescription = label
                        )
                        if (tab == AppTab.CHATS && unreadCount > 0 && !selected) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                            ) {}
                        }
                    }
                },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = PopThemeTokens.colors.onAccentContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = PopThemeTokens.colors.accentContainer,
                    unselectedIconColor = PopThemeTokens.colors.textMuted,
                    unselectedTextColor = PopThemeTokens.colors.textMuted
                ),
                modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}")
            )
        }
    }
}

@Composable
fun NewSmsDialog(
    contacts: List<DeviceContact>,
    onDismiss: () -> Unit,
    onOpenNumber: (rawNumber: String, displayName: String?) -> Unit,
    onSelectContact: (DeviceContact) -> Unit
) {
    var phoneOrQuery by remember { mutableStateOf("") }

    val matchingContacts = remember(phoneOrQuery, contacts) {
        val q = phoneOrQuery.trim().lowercase()
        if (q.isEmpty()) contacts.take(6)
        else contacts.filter {
            it.displayName.lowercase().contains(q) || it.phoneNumber.contains(q)
        }.take(6)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 2.dp,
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
                        text = stringResource(R.string.new_message),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_cancel)
                        )
                    }
                }

                OutlinedTextField(
                    value = phoneOrQuery,
                    onValueChange = { phoneOrQuery = it },
                    label = { Text(stringResource(R.string.new_chat_phone_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    shape = RoundedCornerShape(PopRadius.field),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_sms_number_input")
                )

                Button(
                    onClick = { onOpenNumber(phoneOrQuery.trim(), null) },
                    enabled = phoneOrQuery.trim().any { it.isDigit() || it.isLetter() },
                    shape = RoundedCornerShape(PopRadius.field),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_sms_thread_button")
                ) {
                    Text(
                        text = stringResource(R.string.create_chat),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                if (matchingContacts.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.your_contacts),
                        style = MaterialTheme.typography.labelMedium,
                        color = PopThemeTokens.colors.textMuted
                    )
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(PopSpacing.xs)
                    ) {
                        items(matchingContacts, key = { "${it.id}_${it.addressKey}" }) { contact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(PopRadius.card))
                                    .clickable { onSelectContact(contact) }
                                    .padding(horizontal = PopSpacing.sm, vertical = PopSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
                            ) {
                                ContactAvatar(
                                    displayName = contact.displayName,
                                    photoUri = contact.photoUri,
                                    size = 40.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = contact.phoneNumber,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PopThemeTokens.colors.textMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

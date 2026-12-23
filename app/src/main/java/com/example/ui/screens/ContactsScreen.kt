package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.example.R
import com.example.data.DeviceContact
import com.example.online.data.OnlineContactEntity
import com.example.ui.components.ChannelBadge
import com.example.ui.components.ContactAvatar
import com.example.ui.components.ListEmptyState
import com.example.ui.components.ListErrorState
import com.example.ui.components.ListLoadingState
import com.example.ui.components.OfflineBanner
import com.example.ui.state.ContactsEvents
import com.example.ui.state.ContactsUiState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens

private sealed class UnifiedContactEntry {
    abstract val displayName: String
    abstract val subtitle: String
    abstract val key: String

    data class Phone(val contact: DeviceContact) : UnifiedContactEntry() {
        override val displayName: String get() = contact.displayName
        override val subtitle: String get() = contact.phoneNumber
        override val key: String get() = "phone_${contact.id}_${contact.addressKey}"
    }

    data class Online(val contact: OnlineContactEntity) : UnifiedContactEntry() {
        override val displayName: String get() = contact.displayName
        override val subtitle: String get() = contact.username
        override val key: String get() = "online_${contact.userId}"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen(
    state: ContactsUiState,
    events: ContactsEvents,
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val contacts = state.contacts
    val onlineContacts = state.onlineContacts
    val hasContactsPermission = state.hasContactsPermission
    val isLoading = state.isLoading
    val errorMessage = state.errorMessage
    val isNetworkOnline = state.isNetworkOnline
    val onRequestContactsPermission = events.onRequestContactsPermission
    val onOpenContact = events.onOpenContact
    val onCallPhone = events.onCallPhone
    val onMessageOnlineContact = events.onMessageOnlineContact
    val onCallOnlineContact = events.onCallOnlineContact
    val onRetry = events.onRetry
    val onNewSmsClick = events.onNewSmsClick
    var query by remember { mutableStateOf("") }

    val groupedContacts = remember(contacts, onlineContacts, query) {
        val q = query.trim().lowercase()
        val phoneEntries = contacts.map { UnifiedContactEntry.Phone(it) }
        val onlineEntries = onlineContacts.map { UnifiedContactEntry.Online(it) }
        (phoneEntries + onlineEntries)
            .filter { entry ->
                q.isEmpty() ||
                    entry.displayName.lowercase().contains(q) ||
                    entry.subtitle.lowercase().contains(q)
            }
            .sortedBy { it.displayName.lowercase() }
            .groupBy { entry ->
                entry.displayName.trim().firstOrNull()?.uppercaseChar()
                    ?.takeIf { it.isLetter() }?.toString() ?: "#"
            }
            .toSortedMap()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = PopSpacing.lg,
                    end = PopSpacing.lg,
                    top = PopSpacing.sm,
                    bottom = PopSpacing.xs
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.contacts_title),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (!isNetworkOnline) {
            OfflineBanner()
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.contacts_search_placeholder)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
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
                .testTag("contacts_search_input")
        )

        when {
            !hasContactsPermission && onlineContacts.isEmpty() -> {
                ListEmptyState(
                    icon = Icons.Rounded.Contacts,
                    title = stringResource(R.string.grant_contacts_title),
                    subtitle = stringResource(R.string.grant_contacts_subtitle),
                    actionLabel = stringResource(R.string.allow_contacts),
                    onAction = onRequestContactsPermission,
                    actionTestTag = "allow_contacts_button"
                )
            }
            isLoading && groupedContacts.isEmpty() -> {
                ListLoadingState(message = stringResource(R.string.contacts_loading))
            }
            errorMessage != null && groupedContacts.isEmpty() -> {
                ListErrorState(message = errorMessage, onRetry = onRetry)
            }
            groupedContacts.isEmpty() -> {
                ListEmptyState(
                    icon = Icons.Rounded.Contacts,
                    title = stringResource(R.string.no_contacts_title),
                    subtitle = stringResource(R.string.no_contacts_subtitle),
                    actionLabel = stringResource(R.string.new_message),
                    onAction = onNewSmsClick
                )
            }
            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = bottomPadding + PopSpacing.lg),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("contacts_list")
                ) {
                    groupedContacts.forEach { (letter, entries) ->
                        stickyHeader(key = "header_$letter") {
                            Text(
                                text = letter,
                                style = MaterialTheme.typography.labelLarge,
                                color = PopThemeTokens.colors.textMuted,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                                    .padding(
                                        horizontal = PopSpacing.lg,
                                        vertical = PopSpacing.xs
                                    )
                            )
                        }
                        items(entries, key = { it.key }) { entry ->
                            when (entry) {
                                is UnifiedContactEntry.Phone -> {
                                    ContactListRow(
                                        displayName = entry.displayName,
                                        subtitle = entry.subtitle,
                                        photoUri = entry.contact.photoUri,
                                        isOnline = false,
                                        onMessage = { onOpenContact(entry.contact) },
                                        onCall = { onCallPhone(entry.contact.phoneNumber) },
                                        messageTestTag = "contact_msg_${entry.contact.addressKey}",
                                        callTestTag = "contact_call_${entry.contact.addressKey}"
                                    )
                                }
                                is UnifiedContactEntry.Online -> {
                                    ContactListRow(
                                        displayName = entry.displayName,
                                        subtitle = entry.subtitle,
                                        photoUri = null,
                                        isOnline = true,
                                        onMessage = { onMessageOnlineContact(entry.contact) },
                                        onCall = { onCallOnlineContact(entry.contact) },
                                        messageTestTag = "online_contact_msg_${entry.contact.userId}",
                                        callTestTag = "online_contact_call_${entry.contact.userId}"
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
}

@Composable
private fun ContactListRow(
    displayName: String,
    subtitle: String,
    photoUri: String?,
    isOnline: Boolean,
    onMessage: () -> Unit,
    onCall: () -> Unit,
    messageTestTag: String,
    callTestTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onMessage)
            .padding(start = PopSpacing.lg, end = PopSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
    ) {
        ContactAvatar(
            displayName = displayName,
            photoUri = photoUri,
            size = 44.dp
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
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isOnline) {
                    ChannelBadge(
                        label = stringResource(R.string.mode_online),
                        isOnline = true
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = PopThemeTokens.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onMessage,
            modifier = Modifier.testTag(messageTestTag)
        ) {
            Icon(
                imageVector = Icons.Rounded.ChatBubbleOutline,
                contentDescription = stringResource(R.string.action_message),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(
            onClick = onCall,
            modifier = Modifier.testTag(callTestTag)
        ) {
            Icon(
                imageVector = Icons.Rounded.Call,
                contentDescription = stringResource(R.string.action_call),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

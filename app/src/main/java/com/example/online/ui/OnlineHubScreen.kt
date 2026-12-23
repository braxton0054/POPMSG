package com.example.online.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.online.data.OnlineHandleHelper
import com.example.online.data.OnlineHubSection
import com.example.online.service.OnlineNotificationHelper
import com.example.sms.DefaultSmsHelper
import com.example.sms.SmsPermissions
import com.example.ui.state.OnlineHubEvents
import com.example.ui.state.OnlineHubUiState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens

@Composable
internal fun OnlineHubScreen(
    state: OnlineHubUiState,
    events: OnlineHubEvents,
    bottomPadding: Dp
) {
    val context = LocalContext.current
    val popColors = PopThemeTokens.colors
    val lifecycleOwner = LocalLifecycleOwner.current
    val needsPhoneUsername = !OnlineHandleHelper.isLikelyPhoneNumber(state.session.username)
    var canDrawOverlays by remember { mutableStateOf(OnlineNotificationHelper.canDrawOverlays(context)) }
    var hasNotifications by remember { mutableStateOf(DefaultSmsHelper.areNotificationsEnabled(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays = OnlineNotificationHelper.canDrawOverlays(context)
                hasNotifications = DefaultSmsHelper.areNotificationsEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        hasNotifications = DefaultSmsHelper.areNotificationsEnabled(context)
        if (!hasNotifications) {
            runCatching { context.startActivity(DefaultSmsHelper.openNotificationSettingsIntent(context)) }
        }
    }

    val requestNotificationsAction: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !SmsPermissions.hasPostNotifications(context)
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching { context.startActivity(DefaultSmsHelper.openNotificationSettingsIntent(context)) }
        }
    }

    val overlayHintMsg = stringResource(R.string.online_overlay_hint)
    var overlayHint by remember { mutableStateOf<String?>(null) }
    val requestOverlayAction: () -> Unit = {
        runCatching {
            overlayHint = null
            context.startActivity(OnlineNotificationHelper.openOverlaySettingsIntent(context))
        }.onFailure {
            overlayHint = overlayHintMsg
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
    ) {
        overlayHint?.let { hint ->
            Surface(
                shape = RoundedCornerShape(PopRadius.card),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = PopSpacing.sm)
                    .testTag("online_overlay_hint_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { overlayHint = null },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.online_auth_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
                ) {
                    Icon(
                        imageVector = if (state.isNetworkOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                        contentDescription = null,
                        tint = if (state.isNetworkOnline && state.signalingConnected) popColors.success else popColors.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    val netStatus = when {
                        !state.isNetworkOnline -> stringResource(R.string.online_status_offline_net)
                        state.signalingConnected -> stringResource(R.string.online_status_online_net, state.networkTypeLabel)
                        state.isSignalingConfigured -> stringResource(R.string.online_status_connecting_net, state.networkTypeLabel)
                        else -> stringResource(R.string.online_status_offline)
                    }
                    Text(
                        text = netStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.isNetworkOnline && state.signalingConnected) popColors.success else popColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = events.onLogout,
                modifier = Modifier.testTag("online_logout_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = stringResource(R.string.settings_online_sign_out),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(Modifier.height(PopSpacing.sm))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
        ) {
            val labels = listOf(
                Triple(OnlineHubSection.CHATS, stringResource(R.string.online_section_chats), 0),
                Triple(OnlineHubSection.CALLS, stringResource(R.string.online_section_calls), state.unseenMissedCallCount),
                Triple(OnlineHubSection.SEARCH, stringResource(R.string.online_section_search), 0),
                Triple(OnlineHubSection.CONTACTS, stringResource(R.string.online_section_people), 0),
                Triple(OnlineHubSection.PROFILE, stringResource(R.string.online_section_profile), 0)
            )
            labels.forEach { (sec, title, badgeCount) ->
                ModePill(
                    label = if (badgeCount > 0) "$title ($badgeCount)" else title,
                    selected = state.section == sec,
                    onClick = { events.onSelectSection(sec) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("online_section_${sec.name.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(PopSpacing.md))

        when (state.section) {
            OnlineHubSection.CALLS -> OnlineCallsSection(state, events, bottomPadding, Modifier.weight(1f))
            OnlineHubSection.CHATS -> OnlineChatsSection(
                state = state,
                events = events,
                hasNotifications = hasNotifications,
                canDrawOverlays = canDrawOverlays,
                needsPhoneUsername = needsPhoneUsername,
                onRequestNotifications = requestNotificationsAction,
                onRequestOverlay = requestOverlayAction,
                bottomPadding = bottomPadding,
                modifier = Modifier.weight(1f)
            )
            OnlineHubSection.SEARCH -> OnlineSearchSection(state, events, bottomPadding, Modifier.weight(1f))
            OnlineHubSection.CONTACTS -> OnlineContactsSection(state, events, bottomPadding, Modifier.weight(1f))
            OnlineHubSection.PROFILE -> OnlineProfileSection(
                state = state,
                events = events,
                needsPhoneUsername = needsPhoneUsername,
                canDrawOverlays = canDrawOverlays,
                onRequestOverlay = requestOverlayAction,
                bottomPadding = bottomPadding,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun OnlinePromptCard(
    icon: ImageVector,
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    val popColors = PopThemeTokens.colors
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
            horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(body, style = MaterialTheme.typography.bodySmall, color = popColors.textMuted)
            }
            TextButton(
                onClick = onAction,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag(testTag)
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
internal fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val popColors = PopThemeTokens.colors
    Surface(
        shape = RoundedCornerShape(PopRadius.field),
        color = if (selected) popColors.accentContainer else MaterialTheme.colorScheme.surface,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else popColors.divider,
                shape = RoundedCornerShape(PopRadius.field)
            )
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(vertical = PopSpacing.sm, horizontal = PopSpacing.xs),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) popColors.onAccentContainer else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

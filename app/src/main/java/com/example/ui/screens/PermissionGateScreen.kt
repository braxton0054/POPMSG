package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sms.DefaultSmsHelper
import com.example.ui.state.PermissionGateEvents
import com.example.ui.state.PermissionGateUiState
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens

private data class SetupStepData(
    val icon: ImageVector,
    val titleRes: Int,
    val bodyRes: Int,
    val ctaRes: Int,
    val done: Boolean,
    val testTag: String,
    val onAction: () -> Unit
)

/**
 * Step-by-step flat setup flow with progress indicator (Default SMS, Permissions,
 * Notifications, Contacts). "Use online chat only" lives cleanly inside the layout.
 */
@Composable
fun PermissionGateScreen(
    state: PermissionGateUiState,
    events: PermissionGateEvents,
    modifier: Modifier = Modifier
) {
    val isDefaultSmsApp = state.isDefaultSmsApp
    val hasSmsPermissions = state.hasSmsPermissions
    val hasNotificationsEnabled = state.hasNotificationsEnabled
    val hasContactsPermission = state.hasContactsPermission
    val wasDeniedOnce = state.wasDeniedOnce
    val onRequestDefaultSms = events.onRequestDefaultSms
    val onRequestSmsPermissions = events.onRequestSmsPermissions
    val onRequestNotifications = events.onRequestNotifications
    val onRequestContacts = events.onRequestContacts
    val onUseOnlineOnly = events.onUseOnlineOnly
    val context = LocalContext.current
    var skippedNotifications by remember { mutableStateOf(false) }
    var skippedContacts by remember { mutableStateOf(false) }
    var settingsError by remember { mutableStateOf<String?>(null) }

    val steps = listOf(
        SetupStepData(
            icon = Icons.Rounded.Sms,
            titleRes = R.string.setup_default_sms_title,
            bodyRes = R.string.setup_default_sms_body,
            ctaRes = R.string.setup_default_sms_cta,
            done = isDefaultSmsApp,
            testTag = "setup_default_sms_button",
            onAction = onRequestDefaultSms
        ),
        SetupStepData(
            icon = Icons.Rounded.Sms,
            titleRes = R.string.setup_permissions_title,
            bodyRes = R.string.setup_permissions_body,
            ctaRes = R.string.setup_permissions_cta,
            done = hasSmsPermissions,
            testTag = "setup_sms_perms_button",
            onAction = onRequestSmsPermissions
        ),
        SetupStepData(
            icon = Icons.Rounded.Notifications,
            titleRes = R.string.setup_notifications_title,
            bodyRes = R.string.setup_notifications_body,
            ctaRes = R.string.setup_notifications_cta,
            done = hasNotificationsEnabled || skippedNotifications,
            testTag = "setup_notif_button",
            onAction = onRequestNotifications
        ),
        SetupStepData(
            icon = Icons.Rounded.Contacts,
            titleRes = R.string.setup_contacts_title,
            bodyRes = R.string.setup_contacts_body,
            ctaRes = R.string.setup_contacts_cta,
            done = hasContactsPermission || skippedContacts,
            testTag = "setup_contacts_button",
            onAction = onRequestContacts
        )
    )

    val activeIndex = steps.indexOfFirst { !it.done }.let { if (it == -1) steps.lastIndex else it }
    var manualStepOffset by remember { mutableIntStateOf(0) }
    val currentIndex = (activeIndex + manualStepOffset).coerceIn(0, steps.lastIndex)
    val currentStep = steps[currentIndex]
    val progress = (currentIndex + 1).toFloat() / steps.size.toFloat()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .padding(horizontal = PopSpacing.xl, vertical = PopSpacing.lg)
                .widthIn(max = 480.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top progress header
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.setup_step_progress, currentIndex + 1, steps.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = PopThemeTokens.colors.textMuted
                )
                LinearProgressIndicator(
                    progress = { progress },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = PopThemeTokens.colors.surfaceHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(PopRadius.field))
                        .testTag("setup_progress_bar")
                )
            }

            // Single active step card
            Surface(
                shape = RoundedCornerShape(PopRadius.card),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(PopSpacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(
                                if (currentStep.done) PopThemeTokens.colors.successContainer
                                else PopThemeTokens.colors.accentContainer
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (currentStep.done) Icons.Rounded.CheckCircle else currentStep.icon,
                            contentDescription = null,
                            tint = if (currentStep.done) PopThemeTokens.colors.onSuccessContainer
                            else PopThemeTokens.colors.onAccentContainer,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = stringResource(currentStep.titleRes),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(currentStep.bodyRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PopThemeTokens.colors.textMuted,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Bottom action buttons (all inside the layout, never floating)
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
            ) {
                Button(
                    onClick = {
                        manualStepOffset = 0
                        currentStep.onAction()
                    },
                    shape = RoundedCornerShape(PopRadius.field),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(currentStep.testTag)
                ) {
                    Text(
                        text = stringResource(currentStep.ctaRes),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                if (currentIndex >= 2 && !currentStep.done) {
                    TextButton(
                        onClick = {
                            if (currentIndex == 2) skippedNotifications = true
                            else skippedContacts = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.setup_skip_step),
                            style = MaterialTheme.typography.labelLarge,
                            color = PopThemeTokens.colors.textMuted
                        )
                    }
                }

                if (wasDeniedOnce) {
                    val settingsErrMsg = stringResource(R.string.setup_open_settings_error)
                    OutlinedButton(
                        onClick = {
                            try {
                                settingsError = null
                                context.startActivity(DefaultSmsHelper.openAppSettingsIntent(context))
                            } catch (_: Exception) {
                                settingsError = settingsErrMsg
                            }
                        },
                        shape = RoundedCornerShape(PopRadius.field),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_app_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(PopSpacing.sm))
                        Text(stringResource(R.string.permission_settings_button))
                    }
                    settingsError?.let { errText ->
                        Text(
                            text = errText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("permission_settings_error")
                        )
                    }
                }

                TextButton(
                    onClick = onUseOnlineOnly,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("use_online_only_button")
                ) {
                    Text(
                        text = stringResource(R.string.setup_online_only),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

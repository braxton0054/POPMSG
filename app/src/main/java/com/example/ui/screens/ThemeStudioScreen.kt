package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.AppSettingsEntity
import com.example.data.BubbleStyle
import com.example.data.ThemeMode
import com.example.online.data.OnlineAuthSession
import com.example.online.data.OnlineHandleHelper
import com.example.online.service.OnlineNotificationHelper
import com.example.online.ui.onGoogleSignInClicked
import com.example.ui.state.SettingsEvents
import com.example.ui.state.SettingsUiState
import com.example.ui.theme.ChatThemePreset
import com.example.ui.theme.PopMotion
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import kotlinx.coroutines.delay

@Composable
fun ThemeStudioScreen(
    state: SettingsUiState,
    events: SettingsEvents,
    bottomPadding: Dp = 96.dp,
    modifier: Modifier = Modifier
) {
    var showThemeSubScreen by remember { mutableStateOf(false) }
    val reduceMotion = PopThemeTokens.reduceMotion
    val animDuration = if (reduceMotion) 0 else PopMotion.MEDIUM_MS

    AnimatedContent(
        targetState = showThemeSubScreen,
        transitionSpec = {
            fadeIn(tween(animDuration)) togetherWith fadeOut(tween(animDuration))
        },
        label = "settings_subscreen",
        modifier = modifier
    ) { inTheme ->
        if (inTheme) {
            ThemeAppearanceSubScreen(
                settings = state.settings,
                isDark = state.isDark,
                onBack = { showThemeSubScreen = false },
                onThemeModeChange = events.onThemeModeChange,
                onDefaultThemeChange = events.onDefaultThemeChange,
                onBubbleStyleChange = events.onBubbleStyleChange,
                bottomPadding = bottomPadding
            )
        } else {
            SettingsMainContent(
                settings = state.settings,
                hasVaultPin = state.hasVaultPin,
                isVaultUnlocked = state.isVaultUnlocked,
                isDefaultSmsApp = state.isDefaultSmsApp,
                onRequestDefaultSms = events.onRequestDefaultSms,
                onOpenLockedVault = events.onOpenLockedVault,
                onChangeVaultPin = events.onChangeVaultPin,
                onDisableVaultPin = events.onDisableVaultPin,
                onToggleHideLockedNotifications = events.onToggleHideLockedNotifications,
                onToggleRequestDeliveryReports = events.onToggleRequestDeliveryReports,
                onOpenThemeSubScreen = { showThemeSubScreen = true },
                onlineSession = state.onlineSession,
                isUpdatingPhone = state.isUpdatingPhone,
                isBackgroundOnlineEnabled = state.isBackgroundOnlineEnabled,
                isCallNotificationsEnabled = state.isCallNotificationsEnabled,
                isNetworkOnline = state.isNetworkOnline,
                onToggleBackgroundOnline = events.onToggleBackgroundOnline,
                onToggleCallNotifications = events.onToggleCallNotifications,
                onGoogleSignInSuccess = events.onGoogleSignInSuccess,
                onSignOutOnline = events.onSignOutOnline,
                onUpdatePhoneUsername = events.onUpdatePhoneUsername,
                onOpenManualPairing = events.onOpenManualPairing,
                onStatusMessage = events.onStatusMessage,
                bottomPadding = bottomPadding
            )
        }
    }
}

@Composable
private fun SettingsMainContent(
    settings: AppSettingsEntity,
    hasVaultPin: Boolean,
    isVaultUnlocked: Boolean,
    isDefaultSmsApp: Boolean,
    onRequestDefaultSms: () -> Unit,
    onOpenLockedVault: () -> Unit,
    onChangeVaultPin: () -> Unit,
    onDisableVaultPin: () -> Unit,
    onToggleHideLockedNotifications: (Boolean) -> Unit,
    onToggleRequestDeliveryReports: (Boolean) -> Unit,
    onOpenThemeSubScreen: () -> Unit,
    onlineSession: OnlineAuthSession?,
    isUpdatingPhone: Boolean,
    isBackgroundOnlineEnabled: Boolean,
    isCallNotificationsEnabled: Boolean,
    isNetworkOnline: Boolean,
    onToggleBackgroundOnline: (Boolean) -> Unit,
    onToggleCallNotifications: (Boolean) -> Unit,
    onGoogleSignInSuccess: () -> Unit,
    onSignOutOnline: () -> Unit,
    onUpdatePhoneUsername: (String) -> Unit,
    onOpenManualPairing: () -> Unit,
    onStatusMessage: (String) -> Unit,
    bottomPadding: Dp
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val popColors = PopThemeTokens.colors
    val clipboardManager = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val credentialManager = remember { CredentialManager.create(context) }

    var canDrawOverlays by remember { mutableStateOf(OnlineNotificationHelper.canDrawOverlays(context)) }
    var advancedExpanded by remember { mutableStateOf(false) }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }
    var phoneInput by remember(onlineSession?.username) {
        val current = onlineSession?.username.orEmpty()
        mutableStateOf(if (OnlineHandleHelper.isLikelyPhoneNumber(current)) current else "")
    }
    var copiedFingerprint by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFingerprint) {
        if (copiedFingerprint) {
            delay(1800L)
            copiedFingerprint = false
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays = OnlineNotificationHelper.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val activePreset = ChatThemePreset.fromId(settings.defaultThemeId)
    val themeMode = ThemeMode.fromId(settings.themeModeId)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val copiedLabel = stringResource(R.string.action_copied)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            start = PopSpacing.md,
            end = PopSpacing.md,
            top = PopSpacing.md,
            bottom = bottomPadding + navBottom
        ),
        verticalArrangement = Arrangement.spacedBy(PopSpacing.lg)
    ) {
        item {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = PopSpacing.xs)
            )
        }

        // 1. Messaging
        item {
            SettingsGroup(title = stringResource(R.string.settings_group_messaging)) {
                SettingsRowItem(
                    icon = Icons.Rounded.Sms,
                    title = stringResource(R.string.settings_default_sms),
                    subtitle = if (isDefaultSmsApp) {
                        stringResource(R.string.settings_default_sms_active)
                    } else {
                        stringResource(R.string.settings_default_sms_sub)
                    },
                    trailing = {
                        if (isDefaultSmsApp) {
                            Text(
                                text = stringResource(R.string.action_active),
                                style = MaterialTheme.typography.labelLarge,
                                color = popColors.success
                            )
                        } else {
                            TextButton(
                                onClick = onRequestDefaultSms,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("settings_set_default_sms_button")
                            ) {
                                Text(stringResource(R.string.settings_set_default))
                            }
                        }
                    }
                )
                HorizontalDivider(color = popColors.divider)
                SettingsSwitchRow(
                    icon = Icons.Rounded.DoneAll,
                    title = stringResource(R.string.settings_delivery_reports),
                    subtitle = stringResource(R.string.settings_delivery_reports_sub),
                    checked = settings.requestDeliveryReports,
                    onCheckedChange = onToggleRequestDeliveryReports,
                    testTag = "studio_delivery_reports_switch"
                )
            }
        }

        // 2. Calls and notifications
        item {
            SettingsGroup(title = stringResource(R.string.settings_group_calls)) {
                SettingsSwitchRow(
                    icon = Icons.Rounded.Public,
                    title = stringResource(R.string.settings_always_online),
                    subtitle = when {
                        onlineSession == null -> stringResource(R.string.settings_always_online_signed_out)
                        isNetworkOnline -> stringResource(R.string.settings_always_online_on)
                        else -> stringResource(R.string.settings_always_online_waiting)
                    },
                    checked = isBackgroundOnlineEnabled,
                    onCheckedChange = onToggleBackgroundOnline,
                    testTag = "studio_always_online_switch"
                )
                HorizontalDivider(color = popColors.divider)
                SettingsSwitchRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = stringResource(R.string.settings_call_alerts),
                    subtitle = stringResource(R.string.settings_call_alerts_sub),
                    checked = isCallNotificationsEnabled,
                    onCheckedChange = onToggleCallNotifications,
                    testTag = "studio_call_alerts_switch"
                )
                HorizontalDivider(color = popColors.divider)
                val overlayHint = stringResource(R.string.online_overlay_hint)
                SettingsRowItem(
                    icon = Icons.Rounded.Call,
                    title = stringResource(R.string.settings_overlay_title),
                    subtitle = stringResource(R.string.settings_overlay_sub),
                    trailing = {
                        if (canDrawOverlays) {
                            Text(
                                text = stringResource(R.string.action_active),
                                style = MaterialTheme.typography.labelLarge,
                                color = popColors.success
                            )
                        } else {
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(OnlineNotificationHelper.openOverlaySettingsIntent(context))
                                    }.onFailure {
                                        onStatusMessage(overlayHint)
                                    }
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("studio_overlay_permission_button")
                            ) {
                                Text(stringResource(R.string.action_allow))
                            }
                        }
                    }
                )
            }
        }

        // 3. Privacy and vault
        item {
            SettingsGroup(title = stringResource(R.string.settings_group_privacy)) {
                SettingsRowItem(
                    icon = if (isVaultUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                    title = stringResource(R.string.settings_vault_pin),
                    subtitle = if (hasVaultPin) {
                        stringResource(R.string.settings_vault_pin_set)
                    } else {
                        stringResource(R.string.vault_sub_create)
                    },
                    trailing = {
                        TextButton(
                            onClick = onChangeVaultPin,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("studio_change_pin_button")
                        ) {
                            Text(
                                text = if (hasVaultPin) {
                                    stringResource(R.string.settings_change_pin)
                                } else {
                                    stringResource(R.string.settings_set_pin)
                                }
                            )
                        }
                    }
                )
                HorizontalDivider(color = popColors.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                ) {
                    OutlinedButton(
                        onClick = onOpenLockedVault,
                        shape = RoundedCornerShape(PopRadius.field),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("studio_open_vault_button")
                    ) {
                        Text(
                            text = if (isVaultUnlocked) {
                                stringResource(R.string.vault_unlocked)
                            } else {
                                stringResource(R.string.settings_open_vault)
                            },
                            maxLines = 1
                        )
                    }
                    if (hasVaultPin) {
                        OutlinedButton(
                            onClick = onDisableVaultPin,
                            shape = RoundedCornerShape(PopRadius.field),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("studio_disable_pin_button")
                        ) {
                            Text(stringResource(R.string.settings_remove_pin), maxLines = 1)
                        }
                    }
                }
                HorizontalDivider(color = popColors.divider)
                SettingsSwitchRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = stringResource(R.string.settings_mask_notifications),
                    subtitle = stringResource(R.string.settings_mask_notifications_sub),
                    checked = settings.hideLockedNotifications,
                    onCheckedChange = onToggleHideLockedNotifications,
                    testTag = "studio_mask_notifications_switch"
                )
                Surface(
                    shape = RoundedCornerShape(PopRadius.field),
                    color = popColors.surfaceHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
                        .testTag("studio_vault_privacy_notice")
                ) {
                    Text(
                        text = stringResource(R.string.settings_vault_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = popColors.textMuted,
                        modifier = Modifier.padding(PopSpacing.md)
                    )
                }
            }
        }

        // 4. Appearance (navigates to Theme sub-screen with live preview)
        item {
            SettingsGroup(title = stringResource(R.string.settings_group_appearance)) {
                SettingsRowItem(
                    icon = Icons.Rounded.Palette,
                    title = stringResource(R.string.settings_theme_row),
                    subtitle = "${themeMode.label} · ${activePreset.label}",
                    onClick = onOpenThemeSubScreen,
                    testTag = "settings_open_theme_screen",
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = popColors.textMuted
                        )
                    }
                )
            }
        }

        // 5. Online account
        item {
            SettingsGroup(title = stringResource(R.string.settings_group_online)) {
                if (onlineSession == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(PopSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = popColors.textMuted,
                                modifier = Modifier.size(28.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_online_signed_out),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.calls_sign_in_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = popColors.textMuted
                                )
                            }
                        }
                        if (!signInError.isNullOrBlank()) {
                            Text(
                                text = signInError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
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
                                .testTag("settings_online_sign_in_button")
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
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(PopSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = onlineSession.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = onlineSession.email.ifBlank { onlineSession.username },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = popColors.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it },
                            label = { Text(stringResource(R.string.settings_online_phone_hint)) },
                            placeholder = { Text(stringResource(R.string.online_phone_hint_example)) },
                            singleLine = true,
                            shape = RoundedCornerShape(PopRadius.field),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = popColors.controlBorder
                            ),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Phone,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (phoneInput.isNotBlank() && !isUpdatingPhone) {
                                        onUpdatePhoneUsername(phoneInput)
                                    }
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_online_phone_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                        ) {
                            Button(
                                onClick = { onUpdatePhoneUsername(phoneInput) },
                                enabled = phoneInput.isNotBlank() && !isUpdatingPhone,
                                shape = RoundedCornerShape(PopRadius.field),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_save_phone_button")
                            ) {
                                if (isUpdatingPhone) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(stringResource(R.string.settings_online_phone_save), maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = onSignOutOnline,
                                shape = RoundedCornerShape(PopRadius.field),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("settings_online_sign_out_button")
                            ) {
                                Text(stringResource(R.string.settings_online_sign_out), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // 6. Advanced (hides pairing codes and key fingerprints)
        item {
            SettingsGroup(title = null) {
                SettingsRowItem(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.settings_advanced),
                    subtitle = stringResource(R.string.settings_advanced_sub),
                    onClick = { advancedExpanded = !advancedExpanded },
                    testTag = "settings_advanced_toggle",
                    trailing = {
                        Icon(
                            imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = popColors.textMuted
                        )
                    }
                )
                AnimatedVisibility(
                    visible = advancedExpanded,
                    enter = expandVertically(tween(PopMotion.SHORT_MS)) + fadeIn(tween(PopMotion.SHORT_MS)),
                    exit = shrinkVertically(tween(PopMotion.SHORT_MS)) + fadeOut(tween(PopMotion.SHORT_MS))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = popColors.divider)
                        SettingsRowItem(
                            icon = Icons.Rounded.Link,
                            title = stringResource(R.string.settings_manual_pairing),
                            subtitle = stringResource(R.string.settings_manual_pairing_sub),
                            onClick = onOpenManualPairing,
                            testTag = "settings_manual_pairing_row"
                        )
                        HorizontalDivider(color = popColors.divider)
                        SettingsRowItem(
                            icon = Icons.Rounded.Shield,
                            title = stringResource(R.string.settings_verify_keys),
                            subtitle = stringResource(R.string.settings_verify_keys_sub)
                        )
                        if (onlineSession != null) {
                            HorizontalDivider(color = popColors.divider)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(PopSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Key,
                                        contentDescription = null,
                                        tint = popColors.textMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_key_fingerprint),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = onlineSession.publicKeyFingerprint.ifBlank {
                                        stringResource(R.string.verify_unavailable)
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = popColors.textMuted
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(onlineSession.publicKeyFingerprint))
                                            copiedFingerprint = true
                                            onStatusMessage(copiedLabel)
                                        },
                                        shape = RoundedCornerShape(PopRadius.field),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("settings_copy_fingerprint_button")
                                    ) {
                                        Icon(
                                            imageVector = if (copiedFingerprint) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(PopSpacing.xs))
                                        Text(
                                            text = if (copiedFingerprint) copiedLabel else stringResource(R.string.settings_online_copy_key),
                                            maxLines = 1
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            clipboardManager.setText(AnnotatedString(onlineSession.userId))
                                            onStatusMessage(copiedLabel)
                                        },
                                        shape = RoundedCornerShape(PopRadius.field),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Text(stringResource(R.string.settings_online_copy_id), maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeAppearanceSubScreen(
    settings: AppSettingsEntity,
    isDark: Boolean,
    onBack: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDefaultThemeChange: (ChatThemePreset) -> Unit,
    onBubbleStyleChange: (BubbleStyle) -> Unit,
    bottomPadding: Dp
) {
    BackHandler { onBack() }

    val popColors = PopThemeTokens.colors
    val activePreset = ChatThemePreset.fromId(settings.defaultThemeId)
    val bubbleStyle = BubbleStyle.fromId(settings.bubbleStyleId)
    val themeMode = ThemeMode.fromId(settings.themeModeId)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val outgoingBg = activePreset.outgoingColor(isDark)
    val outgoingFg = activePreset.onOutgoingColor(isDark)
    val incomingBg = activePreset.incomingColor(isDark)
    val bubbleCorner = bubbleStyle.cornerDp.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PopSpacing.xs, vertical = PopSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("theme_subscreen_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
                Text(
                    text = stringResource(R.string.settings_theme_row),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        HorizontalDivider(color = popColors.divider)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PopSpacing.md,
                end = PopSpacing.md,
                top = PopSpacing.md,
                bottom = bottomPadding + navBottom
            ),
            verticalArrangement = Arrangement.spacedBy(PopSpacing.lg)
        ) {
            // Live Preview card
            item {
                Column(verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)) {
                    Text(
                        text = stringResource(R.string.settings_theme_preview_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = popColors.textMuted,
                        modifier = Modifier.padding(horizontal = PopSpacing.xs)
                    )
                    Surface(
                        shape = RoundedCornerShape(PopRadius.card),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
                            .testTag("theme_live_preview")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(PopSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = bubbleCorner,
                                            topEnd = bubbleCorner,
                                            bottomStart = PopSpacing.xs,
                                            bottomEnd = bubbleCorner
                                        )
                                    )
                                    .background(incomingBg)
                                    .border(
                                        1.dp,
                                        popColors.divider,
                                        RoundedCornerShape(
                                            topStart = bubbleCorner,
                                            topEnd = bubbleCorner,
                                            bottomStart = PopSpacing.xs,
                                            bottomEnd = bubbleCorner
                                        )
                                    )
                                    .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_theme_preview_incoming),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(
                                            RoundedCornerShape(
                                                topStart = bubbleCorner,
                                                topEnd = bubbleCorner,
                                                bottomStart = bubbleCorner,
                                                bottomEnd = PopSpacing.xs
                                            )
                                        )
                                        .background(outgoingBg)
                                        .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm)
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_theme_preview_outgoing),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = outgoingFg
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Display Mode
            item {
                SettingsGroup(title = stringResource(R.string.settings_theme_mode)) {
                    Column(
                        modifier = Modifier.padding(PopSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        val modes = ThemeMode.entries
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            modes.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = mode == themeMode,
                                    onClick = { onThemeModeChange(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = modes.size,
                                        baseShape = RoundedCornerShape(PopRadius.field)
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("theme_mode_${mode.id}"),
                                    label = { Text(mode.label, maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            }

            // Accent color swatches (flat, high contrast >= 4.5:1)
            item {
                SettingsGroup(title = stringResource(R.string.settings_theme_color)) {
                    Column(
                        modifier = Modifier.padding(PopSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        ChatThemePreset.entries.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                            ) {
                                pair.forEach { preset ->
                                    val selected = preset == activePreset
                                    val swatchBg = preset.outgoingColor(isDark)
                                    val swatchFg = preset.onOutgoingColor(isDark)
                                    Surface(
                                        shape = RoundedCornerShape(PopRadius.field),
                                        color = swatchBg,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .then(
                                                if (selected) {
                                                    Modifier.border(
                                                        2.dp,
                                                        MaterialTheme.colorScheme.onSurface,
                                                        RoundedCornerShape(PopRadius.field)
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clip(RoundedCornerShape(PopRadius.field))
                                            .clickable { onDefaultThemeChange(preset) }
                                            .testTag("theme_preset_${preset.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = PopSpacing.md),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = preset.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = swatchFg,
                                                maxLines = 1
                                            )
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = stringResource(R.string.action_active),
                                                    tint = swatchFg,
                                                    modifier = Modifier.size(18.dp)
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

            // Bubble corners
            item {
                SettingsGroup(title = stringResource(R.string.settings_theme_bubbles)) {
                    Column(
                        modifier = Modifier.padding(PopSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)
                    ) {
                        val styles = BubbleStyle.entries
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            styles.forEachIndexed { index, style ->
                                SegmentedButton(
                                    selected = style == bubbleStyle,
                                    onClick = { onBubbleStyleChange(style) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = styles.size,
                                        baseShape = RoundedCornerShape(PopRadius.field)
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("bubble_style_${style.id}"),
                                    label = { Text(style.label, maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String?,
    content: @Composable ColumnScope.() -> Unit
) {
    val popColors = PopThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(PopSpacing.sm)) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = popColors.textMuted,
                modifier = Modifier.padding(horizontal = PopSpacing.xs)
            )
        }
        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, popColors.divider, RoundedCornerShape(PopRadius.card))
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    testTag: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val popColors = PopThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = PopSpacing.md, vertical = PopSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = popColors.textMuted,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = popColors.textMuted
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val popColors = PopThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PopSpacing.md)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = popColors.textMuted,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = popColors.textMuted
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

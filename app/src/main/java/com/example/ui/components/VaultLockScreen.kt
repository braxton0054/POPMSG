package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.data.VaultPinMode
import com.example.ui.state.VaultLockEvents
import com.example.ui.state.VaultLockUiState
import com.example.ui.theme.PopMotion
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.VaultSecurity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Calm, flat 4-digit PIN lock screen with 64dp keypad buttons, clear attempts-left
 * messages, and live escalating lockout countdown.
 */
@Composable
fun VaultLockScreen(
    state: VaultLockUiState,
    events: VaultLockEvents,
    modifier: Modifier = Modifier
) {
    val mode = state.mode
    val lockoutUntilMs = state.lockoutUntilMs
    val failedAttempts = state.failedAttempts
    val maxAttempts = state.maxAttempts
    val onVerifyPin = events.onVerifyPin
    val onSetNewPin = events.onSetNewPin
    val onDisablePin = events.onDisablePin
    val onUnlocked = events.onUnlocked
    val onDismiss = events.onDismiss
    BackHandler(onBack = onDismiss)

    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val reduceMotion = PopThemeTokens.reduceMotion

    var step by remember(mode) { mutableIntStateOf(0) }
    var enteredPin by remember(mode) { mutableStateOf("") }
    var firstNewPin by remember(mode) { mutableStateOf("") }
    var errorMessage by remember(mode) { mutableStateOf<String?>(null) }
    var isSuccess by remember(mode) { mutableStateOf(false) }
    var isCheckingPin by remember(mode) { mutableStateOf(false) }

    val biometricTitle = stringResource(R.string.vault_biometric_title)
    val biometricSubtitle = stringResource(R.string.vault_biometric_subtitle)
    val msgChecking = stringResource(R.string.vault_checking_pin)
    val msgTempLocked = stringResource(R.string.vault_temp_locked)
    val msgMismatch = stringResource(R.string.vault_pin_mismatch)
    val msgOneAttempt = stringResource(R.string.vault_attempt_left_one)

    fun launchBiometricPrompt() {
        if (activity == null) return
        val executor = ContextCompat.getMainExecutor(context)
        val biometricPrompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    isSuccess = true
                    scope.launch {
                        delay(if (reduceMotion) 0L else 200L)
                        onUnlocked()
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        errorMessage = errString.toString()
                    }
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(biometricTitle)
            .setSubtitle(biometricSubtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        biometricPrompt.authenticate(promptInfo)
    }

    LaunchedEffect(mode) {
        if (mode == VaultPinMode.UNLOCK) {
            val manager = BiometricManager.from(context)
            val authFlags = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            if (manager.canAuthenticate(authFlags) == BiometricManager.BIOMETRIC_SUCCESS) {
                launchBiometricPrompt()
            }
        }
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val remainingMs = (lockoutUntilMs - nowMs).coerceAtLeast(0L)
    val isLockedOut = remainingMs > 0L

    LaunchedEffect(lockoutUntilMs) {
        while (lockoutUntilMs > System.currentTimeMillis()) {
            nowMs = System.currentTimeMillis()
            delay(500L)
        }
        nowMs = System.currentTimeMillis()
    }

    val shakeOffset = remember { Animatable(0f) }

    fun triggerError(msg: String) {
        errorMessage = msg
        enteredPin = ""
        if (!reduceMotion) {
            scope.launch {
                listOf(-16f, 16f, -10f, 10f, 0f).forEach { target ->
                    shakeOffset.animateTo(target, tween(PopMotion.SHORT_MS / 5))
                }
            }
        }
    }

    val title = when (mode) {
        VaultPinMode.UNLOCK -> stringResource(R.string.vault_title_unlock)
        VaultPinMode.CREATE -> if (step == 0) {
            stringResource(R.string.vault_title_create)
        } else {
            stringResource(R.string.vault_title_create_confirm)
        }
        VaultPinMode.CHANGE -> when (step) {
            0 -> stringResource(R.string.vault_title_change_current)
            1 -> stringResource(R.string.vault_title_change_new)
            else -> stringResource(R.string.vault_title_change_confirm)
        }
        VaultPinMode.DISABLE -> stringResource(R.string.vault_title_disable)
    }

    val attemptsLeftText = remember(failedAttempts, maxAttempts) {
        val left = (maxAttempts - failedAttempts).coerceAtLeast(0)
        if (failedAttempts > 0 && left > 0) left else null
    }

    val subtitle = when {
        isLockedOut -> stringResource(
            R.string.vault_lockout_message,
            VaultSecurity.formatLockoutDuration(remainingMs)
        )
        isCheckingPin -> msgChecking
        errorMessage != null -> errorMessage!!
        mode == VaultPinMode.UNLOCK -> stringResource(R.string.vault_sub_unlock)
        mode == VaultPinMode.CREATE -> if (step == 0) {
            stringResource(R.string.vault_sub_create)
        } else {
            stringResource(R.string.vault_sub_create_confirm)
        }
        mode == VaultPinMode.CHANGE -> when (step) {
            0 -> stringResource(R.string.vault_sub_change_current)
            1 -> stringResource(R.string.vault_sub_change_new)
            else -> stringResource(R.string.vault_sub_change_confirm)
        }
        else -> stringResource(R.string.vault_sub_disable)
    }

    fun formatWrongPin(left: Int): String = when {
        left <= 0 -> msgTempLocked
        left == 1 -> msgOneAttempt
        else -> context.getString(R.string.vault_attempts_left, left)
    }

    fun handleCompletePin(pin: String) {
        when (mode) {
            VaultPinMode.UNLOCK -> {
                if (isLockedOut) return
                isCheckingPin = true
                onVerifyPin(pin) { ok, left ->
                    isCheckingPin = false
                    if (ok) {
                        isSuccess = true
                        errorMessage = null
                        scope.launch {
                            delay(if (reduceMotion) 0L else 200L)
                            onUnlocked()
                        }
                    } else {
                        triggerError(formatWrongPin(left))
                    }
                }
            }
            VaultPinMode.CREATE -> {
                if (step == 0) {
                    firstNewPin = pin
                    enteredPin = ""
                    errorMessage = null
                    step = 1
                } else if (pin == firstNewPin) {
                    isSuccess = true
                    onSetNewPin(pin)
                    scope.launch {
                        delay(if (reduceMotion) 0L else 200L)
                        onUnlocked()
                    }
                } else {
                    firstNewPin = ""
                    step = 0
                    triggerError(msgMismatch)
                }
            }
            VaultPinMode.CHANGE -> when (step) {
                0 -> {
                    if (isLockedOut) return
                    isCheckingPin = true
                    onVerifyPin(pin) { ok, left ->
                        isCheckingPin = false
                        if (ok) {
                            enteredPin = ""
                            errorMessage = null
                            step = 1
                        } else {
                            triggerError(formatWrongPin(left))
                        }
                    }
                }
                1 -> {
                    firstNewPin = pin
                    enteredPin = ""
                    errorMessage = null
                    step = 2
                }
                else -> {
                    if (pin == firstNewPin) {
                        isSuccess = true
                        onSetNewPin(pin)
                        scope.launch {
                            delay(if (reduceMotion) 0L else 200L)
                            onDismiss()
                        }
                    } else {
                        firstNewPin = ""
                        step = 1
                        triggerError(msgMismatch)
                    }
                }
            }
            VaultPinMode.DISABLE -> {
                if (isLockedOut) return
                isCheckingPin = true
                onVerifyPin(pin) { ok, left ->
                    isCheckingPin = false
                    if (ok) {
                        isSuccess = true
                        onDisablePin()
                        scope.launch {
                            delay(if (reduceMotion) 0L else 200L)
                            onDismiss()
                        }
                    } else {
                        triggerError(formatWrongPin(left))
                    }
                }
            }
        }
    }

    fun onDigitPressed(digit: String) {
        if (isLockedOut || isCheckingPin || enteredPin.length >= 4 || isSuccess) return
        errorMessage = null
        val updated = enteredPin + digit
        enteredPin = updated
        if (updated.length == 4) {
            scope.launch {
                delay(if (reduceMotion) 0L else 100L)
                handleCompletePin(updated)
            }
        }
    }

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
                .widthIn(max = 420.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("vault_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PopSpacing.md)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSuccess) PopThemeTokens.colors.successContainer
                            else PopThemeTokens.colors.accentContainer
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSuccess) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (isSuccess) PopThemeTokens.colors.onSuccessContainer
                        else PopThemeTokens.colors.onAccentContainer,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (errorMessage != null || isLockedOut) {
                        MaterialTheme.colorScheme.error
                    } else {
                        PopThemeTokens.colors.textMuted
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("vault_status_text")
                )

                if (!isLockedOut && errorMessage == null && attemptsLeftText != null) {
                    Text(
                        text = if (attemptsLeftText == 1) {
                            stringResource(R.string.vault_attempt_left_one)
                        } else {
                            stringResource(R.string.vault_attempts_left, attemptsLeftText)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.height(PopSpacing.xs))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(PopSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                ) {
                    repeat(4) { idx ->
                        val filled = idx < enteredPin.length
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isSuccess -> PopThemeTokens.colors.success
                                        filled -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.surface
                                    }
                                )
                                .border(
                                    width = 1.5.dp,
                                    color = when {
                                        isSuccess -> PopThemeTokens.colors.success
                                        errorMessage != null -> MaterialTheme.colorScheme.error
                                        filled -> MaterialTheme.colorScheme.primary
                                        else -> PopThemeTokens.colors.controlBorder
                                    },
                                    shape = CircleShape
                                )
                        )
                    }
                }

                Spacer(Modifier.height(PopSpacing.xs))

                Surface(
                    shape = RoundedCornerShape(PopRadius.card),
                    color = PopThemeTokens.colors.surfaceHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_privacy_notice")
                ) {
                    Text(
                        text = stringResource(R.string.vault_privacy_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = PopThemeTokens.colors.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(PopSpacing.md)
                    )
                }
            }

            // 64dp flat keypad
            Column(
                verticalArrangement = Arrangement.spacedBy(PopSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = PopSpacing.lg)
            ) {
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf(if (mode == VaultPinMode.UNLOCK) "bio" else "", "0", "del")
                )
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(PopSpacing.xl)) {
                        row.forEach { key ->
                            when (key) {
                                "" -> Spacer(Modifier.size(64.dp))
                                "bio" -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = PopThemeTokens.colors.surfaceHigh,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = !isLockedOut && !isCheckingPin) {
                                                launchBiometricPrompt()
                                            }
                                            .testTag("pin_key_biometric")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Fingerprint,
                                                contentDescription = stringResource(R.string.vault_biometric_desc),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
                                    }
                                }
                                "del" -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = PopThemeTokens.colors.surfaceHigh,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .clickable(
                                                enabled = enteredPin.isNotEmpty() && !isLockedOut && !isCheckingPin
                                            ) {
                                                enteredPin = enteredPin.dropLast(1)
                                            }
                                            .testTag("pin_key_backspace")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                                contentDescription = stringResource(R.string.vault_backspace_desc),
                                                tint = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .border(
                                                1.dp,
                                                PopThemeTokens.colors.controlBorder.copy(alpha = 0.45f),
                                                CircleShape
                                            )
                                            .clip(CircleShape)
                                            .clickable(enabled = !isLockedOut && !isCheckingPin) {
                                                onDigitPressed(key)
                                            }
                                            .testTag("pin_key_$key")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = key,
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = MaterialTheme.colorScheme.onSurface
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
    }
}

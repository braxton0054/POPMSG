package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Light palette tokens
val LightBackground = Color(0xFFF7F7F9)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceHigh = Color(0xFFEEEEF2)
val LightText = Color(0xFF18181B)
val LightTextMuted = Color(0xFF5C5C66)
val LightControlBorder = Color(0xFF85858F)
val LightAccent = Color(0xFF6425D0)
val LightOnAccent = Color(0xFFFFFFFF)
val LightError = Color(0xFFB3261E)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFF9DEDC)
val LightOnErrorContainer = Color(0xFF410E0B)
val LightSuccess = Color(0xFF146C43)
val LightOnSuccess = Color(0xFFFFFFFF)
val LightSuccessContainer = Color(0xFFD7F2E4)
val LightOnSuccessContainer = Color(0xFF0A3622)
val LightAccentContainer = Color(0xFFEDE4FA)
val LightOnAccentContainer = Color(0xFF2B0070)
val LightWarningContainer = Color(0xFFFEF3C7)
val LightOnWarningContainer = Color(0xFF5C3A00)
val LightDivider = Color(0xFFE1E1E6)

// Dark palette tokens
val DarkBackground = Color(0xFF121214)
val DarkSurface = Color(0xFF1C1C20)
val DarkSurfaceHigh = Color(0xFF27272D)
val DarkText = Color(0xFFF2F2F3)
val DarkTextMuted = Color(0xFFB4B4BD)
val DarkControlBorder = Color(0xFF71717C)
val DarkAccent = Color(0xFFB99AFF)
val DarkOnAccent = Color(0xFF21005D)
val DarkError = Color(0xFFFFB4AB)
val DarkOnError = Color(0xFF690005)
val DarkErrorContainer = Color(0xFF5C1A16)
val DarkOnErrorContainer = Color(0xFFFFDAD6)
val DarkSuccess = Color(0xFF7DD8A8)
val DarkOnSuccess = Color(0xFF00391E)
val DarkSuccessContainer = Color(0xFF0F3D27)
val DarkOnSuccessContainer = Color(0xFFA6F2C9)
val DarkAccentContainer = Color(0xFF332258)
val DarkOnAccentContainer = Color(0xFFE9DDFF)
val DarkWarningContainer = Color(0xFF45300A)
val DarkOnWarningContainer = Color(0xFFFDE68A)
val DarkDivider = Color(0xFF2F2F37)

// High-contrast call control tokens (always crisp >= 4.5:1)
val CallDeclineFill = Color(0xFFB3261E)
val CallOnDecline = Color(0xFFFFFFFF)
val CallAnswerFill = Color(0xFF146C43)
val CallOnAnswer = Color(0xFFFFFFFF)
val CallRecordingBgLight = Color(0xFFF9DEDC)
val CallRecordingFgLight = Color(0xFF8C1D18)
val CallRecordingBgDark = Color(0xFF5C1A16)
val CallRecordingFgDark = Color(0xFFFFDAD6)

@Immutable
data class PopExtendedColors(
    val surfaceHigh: Color,
    val textMuted: Color,
    val controlBorder: Color,
    val divider: Color,
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val callDecline: Color,
    val onCallDecline: Color,
    val callAnswer: Color,
    val onCallAnswer: Color,
    val recordingContainer: Color,
    val onRecordingContainer: Color
)

val LightExtendedColors = PopExtendedColors(
    surfaceHigh = LightSurfaceHigh,
    textMuted = LightTextMuted,
    controlBorder = LightControlBorder,
    divider = LightDivider,
    success = LightSuccess,
    onSuccess = LightOnSuccess,
    successContainer = LightSuccessContainer,
    onSuccessContainer = LightOnSuccessContainer,
    warningContainer = LightWarningContainer,
    onWarningContainer = LightOnWarningContainer,
    accentContainer = LightAccentContainer,
    onAccentContainer = LightOnAccentContainer,
    callDecline = CallDeclineFill,
    onCallDecline = CallOnDecline,
    callAnswer = CallAnswerFill,
    onCallAnswer = CallOnAnswer,
    recordingContainer = CallRecordingBgLight,
    onRecordingContainer = CallRecordingFgLight
)

val DarkExtendedColors = PopExtendedColors(
    surfaceHigh = DarkSurfaceHigh,
    textMuted = DarkTextMuted,
    controlBorder = DarkControlBorder,
    divider = DarkDivider,
    success = DarkSuccess,
    onSuccess = DarkOnSuccess,
    successContainer = DarkSuccessContainer,
    onSuccessContainer = DarkOnSuccessContainer,
    warningContainer = DarkWarningContainer,
    onWarningContainer = DarkOnWarningContainer,
    accentContainer = DarkAccentContainer,
    onAccentContainer = DarkOnAccentContainer,
    callDecline = CallDeclineFill,
    onCallDecline = CallOnDecline,
    callAnswer = CallAnswerFill,
    onCallAnswer = CallOnAnswer,
    recordingContainer = CallRecordingBgDark,
    onRecordingContainer = CallRecordingFgDark
)

// Calm, flat conversation theme presets — all paired fills guarantee >= 4.5:1 text contrast.
enum class ChatThemePreset(
    val id: String,
    val label: String,
    val outgoingLight: Color,
    val onOutgoingLight: Color,
    val outgoingDark: Color,
    val onOutgoingDark: Color,
    val incomingTintLight: Color,
    val incomingTintDark: Color
) {
    VIOLET(
        id = "berry_pop",
        label = "Violet",
        outgoingLight = Color(0xFF6425D0),
        onOutgoingLight = Color(0xFFFFFFFF),
        outgoingDark = Color(0xFFB99AFF),
        onOutgoingDark = Color(0xFF21005D),
        incomingTintLight = Color(0xFFEEEEF2),
        incomingTintDark = Color(0xFF27272D)
    ),
    SLATE(
        id = "sky_dream",
        label = "Slate",
        outgoingLight = Color(0xFF2D4364),
        onOutgoingLight = Color(0xFFFFFFFF),
        outgoingDark = Color(0xFFA8C5EC),
        onOutgoingDark = Color(0xFF0E223D),
        incomingTintLight = Color(0xFFE9EDF3),
        incomingTintDark = Color(0xFF242933)
    ),
    FOREST(
        id = "mint_pulse",
        label = "Forest",
        outgoingLight = Color(0xFF146C43),
        onOutgoingLight = Color(0xFFFFFFFF),
        outgoingDark = Color(0xFF7DD8A8),
        onOutgoingDark = Color(0xFF00391E),
        incomingTintLight = Color(0xFFE7F1EC),
        incomingTintDark = Color(0xFF1F2B25)
    ),
    PLUM(
        id = "neon_dusk",
        label = "Plum",
        outgoingLight = Color(0xFF6D286B),
        onOutgoingLight = Color(0xFFFFFFFF),
        outgoingDark = Color(0xFFE5A4E2),
        onOutgoingDark = Color(0xFF3E0A3D),
        incomingTintLight = Color(0xFFF1EAF1),
        incomingTintDark = Color(0xFF2C232C)
    ),
    TEAL(
        id = "mango_rush",
        label = "Teal",
        outgoingLight = Color(0xFF0E5A64),
        onOutgoingLight = Color(0xFFFFFFFF),
        outgoingDark = Color(0xFF81D2DC),
        onOutgoingDark = Color(0xFF00363D),
        incomingTintLight = Color(0xFFE7F0F2),
        incomingTintDark = Color(0xFF1F292B)
    ),
    GRAPHITE(
        id = "citrus_glow",
        label = "Graphite",
        outgoingLight = Color(0xFF3F3F46),
        onOutgoingLight = Color(0xFFFFFFFF),
        outgoingDark = Color(0xFFD4D4D8),
        onOutgoingDark = Color(0xFF18181B),
        incomingTintLight = Color(0xFFEEEEF2),
        incomingTintDark = Color(0xFF27272D)
    );

    fun outgoingColor(isDark: Boolean): Color = if (isDark) outgoingDark else outgoingLight
    fun onOutgoingColor(isDark: Boolean): Color = if (isDark) onOutgoingDark else onOutgoingLight
    fun incomingColor(isDark: Boolean): Color = if (isDark) incomingTintDark else incomingTintLight

    companion object {
        fun fromId(id: String): ChatThemePreset =
            entries.firstOrNull { it.id == id } ?: VIOLET
    }
}

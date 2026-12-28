package com.jwxt.express.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Light palette — Prussian Academic Blue-Teal × Warm Paper Stone.
// Tones verified against WCAG 2.1 AA (>= 4.5:1 text, >= 3.0:1 UI borders) across surface tiers.
internal val LightPrimary = Color(0xFF1B4D6E)
internal val LightOnPrimary = Color(0xFFFFFFFF)
internal val LightPrimaryContainer = Color(0xFFCFE6F5)
internal val LightOnPrimaryContainer = Color(0xFF0A2C44)

internal val LightSecondary = Color(0xFF34566A)
internal val LightOnSecondary = Color(0xFFFFFFFF)
internal val LightSecondaryContainer = Color(0xFFD9E7F0)
internal val LightOnSecondaryContainer = Color(0xFF163142)

// Deepened from #B85D19 to #8E400C so normal text passes >= 4.5:1 on Warm Paper Stone through surfaceContainerHighest.
internal val LightTertiary = Color(0xFF8E400C)
internal val LightOnTertiary = Color(0xFFFFFFFF)
internal val LightTertiaryContainer = Color(0xFFFCE2CD)
internal val LightOnTertiaryContainer = Color(0xFF4A1F03)

// Deepened from #B3261E to #A31F18 so destructive text passes >= 4.85:1 even on surfaceContainerHighest.
internal val LightError = Color(0xFFA31F18)
internal val LightOnError = Color(0xFFFFFFFF)
internal val LightErrorContainer = Color(0xFFF9DEDC)
internal val LightOnErrorContainer = Color(0xFF410E0B)

internal val LightSurface = Color(0xFFF7F6F2)
internal val LightSurfaceDim = Color(0xFFDBD6CB)
internal val LightSurfaceBright = Color(0xFFFBFBF8)
internal val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
internal val LightSurfaceContainerLow = Color(0xFFEFECE6)
internal val LightSurfaceContainer = Color(0xFFE6E2DA)
internal val LightSurfaceContainerHigh = Color(0xFFDDD8CE)
internal val LightSurfaceContainerHighest = Color(0xFFD4CEC2)

internal val LightOnSurface = Color(0xFF191C1E)
internal val LightOnSurfaceVariant = Color(0xFF434C54)
internal val LightOutline = Color(0xFF646E77)
internal val LightOutlineVariant = Color(0xFFC5C1B8)

internal val LightInverseSurface = Color(0xFF252B31)
internal val LightInverseOnSurface = Color(0xFFF0EFEA)
internal val LightInversePrimary = Color(0xFF8CC8EE)
internal val LightScrim = Color(0xFF000000)

// Deepened from #1E6F50 to #186145 so verified-state text passes >= 4.73:1 even on surfaceContainerHighest.
internal val LightSuccess = Color(0xFF186145)
internal val LightOnSuccess = Color(0xFFFFFFFF)
internal val LightSuccessContainer = Color(0xFFCBEFE0)
internal val LightOnSuccessContainer = Color(0xFF093826)

internal val LightWarning = Color(0xFF8E400C)
internal val LightOnWarning = Color(0xFFFFFFFF)
internal val LightWarningContainer = Color(0xFFFCE2CD)
internal val LightOnWarningContainer = Color(0xFF4A1F03)

internal val LightInfo = Color(0xFF1B4D6E)
internal val LightOnInfo = Color(0xFFFFFFFF)
internal val LightInfoContainer = Color(0xFFCFE6F5)
internal val LightOnInfoContainer = Color(0xFF0A2C44)

internal val LightNeutralContainer = Color(0xFFE6E2DA)
internal val LightOnNeutralContainer = Color(0xFF394249)

// Dark palette — Deep Slate Obsidian × Light Prussian Sky.
internal val DarkPrimary = Color(0xFF8CC8EE)
internal val DarkOnPrimary = Color(0xFF0A2D45)
internal val DarkPrimaryContainer = Color(0xFF16425E)
internal val DarkOnPrimaryContainer = Color(0xFFCFE6F5)

internal val DarkSecondary = Color(0xFFADC9DC)
internal val DarkOnSecondary = Color(0xFF163345)
internal val DarkSecondaryContainer = Color(0xFF2C4759)
internal val DarkOnSecondaryContainer = Color(0xFFD6E8F5)

internal val DarkTertiary = Color(0xFFF4B860)
internal val DarkOnTertiary = Color(0xFF432800)
internal val DarkTertiaryContainer = Color(0xFF623C05)
internal val DarkOnTertiaryContainer = Color(0xFFFFE0B2)

internal val DarkError = Color(0xFFF2B8B5)
internal val DarkOnError = Color(0xFF601410)
internal val DarkErrorContainer = Color(0xFF7A1E18)
internal val DarkOnErrorContainer = Color(0xFFF9DEDC)

internal val DarkSurface = Color(0xFF111417)
internal val DarkSurfaceDim = Color(0xFF0D1013)
internal val DarkSurfaceBright = Color(0xFF36404A)
internal val DarkSurfaceContainerLowest = Color(0xFF0C0F12)
internal val DarkSurfaceContainerLow = Color(0xFF181C20)
internal val DarkSurfaceContainer = Color(0xFF20262C)
internal val DarkSurfaceContainerHigh = Color(0xFF2B333B)
internal val DarkSurfaceContainerHighest = Color(0xFF353F49)

internal val DarkOnSurface = Color(0xFFE6E9EC)
internal val DarkOnSurfaceVariant = Color(0xFFB8C1C9)
internal val DarkOutline = Color(0xFF8A96A1)
internal val DarkOutlineVariant = Color(0xFF3E4954)

internal val DarkInverseSurface = Color(0xFFE6E9EC)
internal val DarkInverseOnSurface = Color(0xFF191C1E)
internal val DarkInversePrimary = Color(0xFF1B4D6E)
internal val DarkScrim = Color(0xFF000000)

internal val DarkSuccess = Color(0xFF6ED6A6)
internal val DarkOnSuccess = Color(0xFF053823)
internal val DarkSuccessContainer = Color(0xFF124D35)
internal val DarkOnSuccessContainer = Color(0xFFB7F2D4)

internal val DarkWarning = Color(0xFFF4B860)
internal val DarkOnWarning = Color(0xFF432800)
internal val DarkWarningContainer = Color(0xFF5E3A08)
internal val DarkOnWarningContainer = Color(0xFFFFE0B2)

internal val DarkInfo = Color(0xFF8CC8EE)
internal val DarkOnInfo = Color(0xFF0A2D45)
internal val DarkInfoContainer = Color(0xFF16425E)
internal val DarkOnInfoContainer = Color(0xFFCFE6F5)

internal val DarkNeutralContainer = Color(0xFF2B333B)
internal val DarkOnNeutralContainer = Color(0xFFCBD3DA)

val JwxtLightColorScheme: ColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    inversePrimary = LightInversePrimary,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightSurface,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceContainerHigh,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceTint = LightPrimary,
    inverseSurface = LightInverseSurface,
    inverseOnSurface = LightInverseOnSurface,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    scrim = LightScrim,
    surfaceBright = LightSurfaceBright,
    surfaceDim = LightSurfaceDim,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
)

val JwxtDarkColorScheme: ColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    inversePrimary = DarkInversePrimary,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkSurface,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceContainerHigh,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceTint = DarkPrimary,
    inverseSurface = DarkInverseSurface,
    inverseOnSurface = DarkInverseOnSurface,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    scrim = DarkScrim,
    surfaceBright = DarkSurfaceBright,
    surfaceDim = DarkSurfaceDim,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
)

/**
 * Extended semantic color roles beyond core Material 3 slots for auto-login state clarity.
 * Always pair each `on*` token with its matching surface/container token, and always pair
 * color with an icon and text label so state never relies on color alone.
 */
@Immutable
data class JwxtSemanticColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val info: Color,
    val onInfo: Color,
    val infoContainer: Color,
    val onInfoContainer: Color,
    val neutralContainer: Color,
    val onNeutralContainer: Color,
    val isDark: Boolean,
)

val LightJwxtSemanticColors = JwxtSemanticColors(
    success = LightSuccess,
    onSuccess = LightOnSuccess,
    successContainer = LightSuccessContainer,
    onSuccessContainer = LightOnSuccessContainer,
    warning = LightWarning,
    onWarning = LightOnWarning,
    warningContainer = LightWarningContainer,
    onWarningContainer = LightOnWarningContainer,
    info = LightInfo,
    onInfo = LightOnInfo,
    infoContainer = LightInfoContainer,
    onInfoContainer = LightOnInfoContainer,
    neutralContainer = LightNeutralContainer,
    onNeutralContainer = LightOnNeutralContainer,
    isDark = false,
)

val DarkJwxtSemanticColors = JwxtSemanticColors(
    success = DarkSuccess,
    onSuccess = DarkOnSuccess,
    successContainer = DarkSuccessContainer,
    onSuccessContainer = DarkOnSuccessContainer,
    warning = DarkWarning,
    onWarning = DarkOnWarning,
    warningContainer = DarkWarningContainer,
    onWarningContainer = DarkOnWarningContainer,
    info = DarkInfo,
    onInfo = DarkOnInfo,
    infoContainer = DarkInfoContainer,
    onInfoContainer = DarkOnInfoContainer,
    neutralContainer = DarkNeutralContainer,
    onNeutralContainer = DarkOnNeutralContainer,
    isDark = true,
)

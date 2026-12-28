package com.jwxt.express.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val LocalJwxtSemanticColors = staticCompositionLocalOf { LightJwxtSemanticColors }

val MaterialTheme.semanticColors: JwxtSemanticColors
    @Composable
    @ReadOnlyComposable
    get() = LocalJwxtSemanticColors.current

val MaterialTheme.jwxtTextStyles: JwxtTextStyleSet
    @Composable
    @ReadOnlyComposable
    get() = JwxtTextStyles

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Root theme for 保院教务系统 (Jwxt Express).
 *
 * [dynamicColor] defaults to `false` so the verified Prussian Academic Blue-Teal /
 * Warm Paper Stone / Deep Slate Obsidian palette remains consistent across devices.
 * Callers may opt in to Android 12+ wallpaper-derived Material You colors while
 * keeping [JwxtSemanticColors] intact for success, warning, and info roles.
 */
@Composable
fun JwxtExpressTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> JwxtDarkColorScheme
        else -> JwxtLightColorScheme
    }
    val semanticColors = if (darkTheme) DarkJwxtSemanticColors else LightJwxtSemanticColors
    val reducedMotion = rememberReducedMotion()
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalJwxtSpacing provides JwxtSpacing(),
        LocalJwxtSemanticColors provides semanticColors,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = JwxtTypography,
            shapes = JwxtShapes,
            content = content,
        )
    }
}

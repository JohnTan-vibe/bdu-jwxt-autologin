package com.jwxt.express.ui.theme

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Spacing and dimensional tokens anchored to an 8dp grid with 4dp half-steps.
 * Screens should reference [MaterialTheme.spacing] instead of scattered literal dp values.
 */
@Immutable
data class JwxtSpacing(
    val none: Dp = 0.dp,
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
    val xxxl: Dp = 32.dp,
    val screenHorizontal: Dp = 16.dp,
    val screenHorizontalExpanded: Dp = 24.dp,
    val sectionGap: Dp = 24.dp,
    val listItemVertical: Dp = 12.dp,
    val listItemHorizontal: Dp = 16.dp,
    val minTouchTarget: Dp = 48.dp,
    val topBarHeight: Dp = 46.dp,
    val topBarMinHeight: Dp = 44.dp,
    val statusPillHeight: Dp = 30.dp,
    val stepBadgeSize: Dp = 28.dp,
    val progressHeight: Dp = 2.dp,
    val dividerThickness: Dp = 1.dp,
    val iconSmall: Dp = 16.dp,
    val iconStandard: Dp = 20.dp,
    val iconLarge: Dp = 24.dp,
    val maxReadableWidth: Dp = 680.dp,
)

val LocalJwxtSpacing = staticCompositionLocalOf { JwxtSpacing() }

val MaterialTheme.spacing: JwxtSpacing
    @Composable
    @ReadOnlyComposable
    get() = LocalJwxtSpacing.current

/**
 * Material 3 motion durations (ms) and easing curves.
 * Pass `LocalReducedMotion.current` into [duration] or [tweenSpec] so animations collapse
 * to instant state transitions when the user disables system animations.
 */
object JwxtMotion {
    const val Short1: Int = 100
    const val Short2: Int = 150
    const val Short3: Int = 200
    const val Medium1: Int = 250
    const val Medium2: Int = 300
    const val Long1: Int = 400

    val Standard: Easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
    val StandardDecelerate: Easing = CubicBezierEasing(0.0f, 0.0f, 0.0f, 1.0f)
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

    fun duration(durationMs: Int, reducedMotion: Boolean): Int =
        if (reducedMotion) 0 else durationMs

    fun <T> tweenSpec(
        durationMs: Int = Medium1,
        easing: Easing = Standard,
        reducedMotion: Boolean = false,
        delayMillis: Int = 0,
    ): TweenSpec<T> = tween(
        durationMillis = duration(durationMs, reducedMotion),
        delayMillis = duration(delayMillis, reducedMotion),
        easing = easing,
    )
}

/**
 * True when Android's global `ANIMATOR_DURATION_SCALE` is set to `0f` (reduced motion).
 * Never rely on animation alone to communicate state changes.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

private fun readReducedMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
}.getOrDefault(false)

@Composable
fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    var reduced by remember(context) { mutableStateOf(readReducedMotion(context)) }

    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = readReducedMotion(context)
            }
        }
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val registered = runCatching {
            resolver.registerContentObserver(uri, false, observer)
            true
        }.getOrDefault(false)
        onDispose {
            if (registered) {
                runCatching { resolver.unregisterContentObserver(observer) }
            }
        }
    }
    return reduced
}

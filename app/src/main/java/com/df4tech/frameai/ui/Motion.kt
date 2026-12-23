package com.df4tech.frameai.ui

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Motion system (ui-ux-pro-max: motion conveys meaning, 150-300ms,
 * respect reduced-motion). Springs for spatial moves (frame, panels),
 * short tweens for fades. Animations are trimmed to instant when the
 * user disabled animations system-wide or battery saver is on, so the
 * preview/editor FPS is never traded for decoration.
 */
object Motion {
    val panelSpring = spring<Float>(
        dampingRatio = 0.92f, stiffness = Spring.StiffnessMediumLow)
    val frameSpring = spring<Float>(
        dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium)
    val fadeTween = tween<Float>(durationMillis = 220)
    val pressTween = tween<Float>(durationMillis = 120)
}

@Composable
fun rememberReduceMotion(forceReduce: Boolean = false): Boolean {
    val context = LocalContext.current
    return remember(forceReduce) {
        if (forceReduce) return@remember true
        try {
            val scale = Settings.Global.getFloat(
                context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            scale == 0f || pm?.isPowerSaveMode == true
        } catch (_: Throwable) { false }
    }
}

/** Spesifikasi motion v1.5.0 terpusat (spring spasial, tween fade). */
object FrameMotion {
    val navSpring = spring<Float>(dampingRatio = 0.92f, stiffness = 240f)
    val tabSpring = spring<Float>(dampingRatio = 0.95f, stiffness = 260f)
    val panelSpring = spring<Float>(dampingRatio = 0.92f, stiffness = 220f)
    val revealTween = tween<Float>(durationMillis = 240)
    val fadeTween = tween<Float>(durationMillis = 200)
}

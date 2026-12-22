package com.df4tech.frameai.core.enhance

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * v1.3.2 color grade math — pure JVM (no Android/OpenCV types) so every
 * transform is unit-testable and the same formulas can be replayed in
 * the before/after measurement sheet.
 *
 * Diagnosis of the pale v1.3.1 look (see TEST-REPORT-v1.3.2.md):
 * saturation gain was ~1.00-1.03 for a normal photo, contrast was a
 * plain linear gain around mid-gray, and gray-world white balance fully
 * neutralized intentional warm casts. The grade now combines:
 *  - selective vibrance: weak colors boosted most, already-saturated
 *    colors protected, skin hues boosted far less (no orange faces);
 *  - a smooth S-curve (monotonic, endpoints fixed -> highlight
 *    roll-off instead of hard clipping) plus a bounded black/white
 *    point stretch measured from the photo's own luma percentiles;
 *  - bolder HSV saturation (planner caps) and partial white balance
 *    that keeps deliberate color casts;
 *  - optional teal/orange split tone for the Cinematic preset.
 * All LUTs are 256-entry, monotonic where they must be, and clamped to
 * 0..255 by construction.
 */
object ColorGrade {

    /**
     * S-curve LUT. [amount] 0 = identity, ~0.35 = lively Natural,
     * ~0.55 = strong Cinematic. Smoothstep blend: slope at mid-gray is
     * 1 + 0.5*amount, endpoints stay 0/255 (roll-off, no new clipping).
     * [blackPoint]/[whitePoint] (0..1, measured percentiles, already
     * bounded by the caller) stretch hazy blacks / dull whites first.
     */
    fun curveLut(amount: Float, blackPoint: Float = 0f, whitePoint: Float = 1f): IntArray {
        val a = amount.coerceIn(0f, 0.85f)
        val bp = blackPoint.coerceIn(0f, 0.08f)
        val wp = whitePoint.coerceIn(0.90f, 1f).coerceAtLeast(bp + 0.5f)
        return IntArray(256) { i ->
            val x0 = i / 255f
            val x = ((x0 - bp) / (wp - bp)).coerceIn(0f, 1f)
            val smooth = x * x * (3f - 2f * x)
            val y = x + (smooth - x) * a
            (y * 255f).roundToInt().coerceIn(0, 255)
        }
    }

    /**
     * Bounded black/white points from measured luma percentiles
     * (p1/p99 in 0..1). Only hazy photos are stretched: blacks that
     * already reach near 0 and whites that already reach near 1 are
     * left alone, so low-key / high-key intent survives. [strength]
     * scales how much of the measured haze is removed (intensity).
     */
    fun measuredPoints(p1: Float, p99: Float, strength: Float): Pair<Float, Float> {
        val s = strength.coerceIn(0f, 1f)
        val bp = if (p1 > 0.03f) (p1 * 0.8f).coerceAtMost(0.06f) * s else 0f
        val wp = if (p99 < 0.97f) 1f - ((1f - p99) * 0.8f).coerceAtMost(0.06f) * s else 1f
        return bp to wp
    }

    /**
     * Vibrance LUT for the HSV saturation channel (0..255).
     * s' = s * (1 + amount * (1 - s/255)): a weak color (s=64) gains
     * ~+28% at amount 0.38, a saturated color (s=230) only ~+4%, so
     * vivid areas are protected instead of clipping to neon.
     */
    fun vibranceLut(amount: Float): IntArray {
        val a = amount.coerceIn(0f, 0.9f)
        return IntArray(256) { s ->
            val gain = 1f + a * (1f - s / 255f)
            (s * gain).roundToInt().coerceIn(0, 255)
        }
    }

    /** Skin hues get only this fraction of the vibrance (anti-orange). */
    const val SKIN_VIBRANCE_FRACTION = 0.35f

    /**
     * Teal/orange split-tone channel LUTs (R, G, B order), [amount]
     * 0..1. Shadows lean teal (blue/green lifted, red pulled), highlights
     * lean warm orange (red lifted, blue pulled). Per-channel LUTs keyed
     * on the channel's own value approximate luma-keyed split toning for
     * near-neutral areas and stay gentle on saturated colors.
     */
    fun splitToneLuts(amount: Float): Array<IntArray> {
        val a = amount.coerceIn(0f, 1f)
        fun lut(shadowDelta: Float, highlightDelta: Float) = IntArray(256) { i ->
            val x = i / 255f
            val shadowW = (1f - x).pow(2)
            val highlightW = x.pow(2)
            (i + a * (shadowDelta * shadowW + highlightDelta * highlightW))
                .roundToInt().coerceIn(0, 255)
        }
        return arrayOf(
            lut(shadowDelta = -10f, highlightDelta = 14f),  // R: cool shadows, warm highlights
            lut(shadowDelta = 6f, highlightDelta = 4f),     // G: slight teal lift
            lut(shadowDelta = 16f, highlightDelta = -12f),  // B: teal shadows, warm highlights
        )
    }
}

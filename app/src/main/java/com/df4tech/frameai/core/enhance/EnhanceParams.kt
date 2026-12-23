package com.df4tech.frameai.core.enhance

import com.df4tech.frameai.domain.EnhanceParams
import com.df4tech.frameai.domain.SceneFeatures
import kotlin.math.abs

/**
 * Enhancement parameters from measured image statistics — never one blind
 * preset for every photo. [intensity] 0..1 is the user slider; 0 = original.
 * Classical image processing only: no generative AI, no fake upscale.
 */
object EnhancePlanner {

    fun plan(f: SceneFeatures, intensity: Float): EnhanceParams {
        val t = intensity.coerceIn(0f, 1f)
        fun lerp(neutral: Float, full: Float) = neutral + (full - neutral) * t

        // Exposure: pull mean luma toward 0.47, bounded so highlights
        // survive. v1.3.2: target raised from 0.45 and the downward cap
        // softened — pulling bright photos down was part of the pale look.
        val exposureFull = if (f.brightness > 0.02f)
            (0.47f / f.brightness).coerceIn(0.78f, 1.45f) else 1f
        // Linear contrast is now only a gentle helper (cap 1.10): the
        // S-curve below does the real work with highlight roll-off
        // instead of symmetric hard clipping around mid-gray.
        val contrastFull = (1f + (0.38f - f.contrast).coerceIn(-0.05f, 0.30f) * 0.35f)
            .coerceIn(0.98f, 1.10f)
        // S-curve: lively base, flatter photos get more.
        val curveFull = (0.34f + (0.38f - f.contrast).coerceIn(0f, 0.25f) * 0.5f)
            .coerceIn(0.30f, 0.47f)
        // Local contrast (CLAHE) stronger when global contrast is low.
        val claheFull = when {
            f.contrast < 0.22f -> 3.0f
            f.contrast < 0.38f -> 2.2f
            else -> 1.4f
        }
        // Saturation (v1.3.2, bolder): the old formula gave a normal
        // photo (colorfulness ~0.55) a gain of ~1.00 — the main reason
        // results looked pale. Now a normal photo gets ~1.20, dull
        // photos up to 1.40, already-colourful ones are protected
        // toward 1.04. Vibrance (below) adds selective life on top
        // without pushing saturated colors or skin into neon.
        val satFull = (1.20f
            - (f.colorfulness - 0.55f).coerceAtLeast(0f) * 0.6f
            + (0.45f - f.colorfulness).coerceAtLeast(0f) * 0.45f)
            .coerceIn(1.04f, 1.40f)
        val vibranceFull = (0.32f + (0.50f - f.colorfulness).coerceIn(-0.15f, 0.35f) * 0.5f)
            .coerceIn(0.20f, 0.50f)
        // White balance: gray-world direction, but only 55% of the way
        // (v1.3.2) — full neutralization killed deliberate warm casts
        // (sunset, tungsten) and made photos feel washed out.
        val gray = (f.redMean + f.greenMean + f.blueMean) / 3f
        fun wb(mean: Float): Float {
            if (mean <= 0.02f) return 1f
            val full = (gray / mean).coerceIn(0.86f, 1.17f)
            return (1f + (full - 1f) * 0.55f).coerceIn(0.92f, 1.09f)
        }
        // Sharpening: soft images more; already-sharp images barely touched.
        val sharpenFull = when {
            f.sharpness < 0.25f -> 0.85f
            f.sharpness < 0.55f -> 0.55f
            else -> 0.28f
        }
        // Denoise: dark + soft suggests noise; bright sharp photos skip
        // it. v1.5.6 diturunkan (0,7->0,45 / 0,35->0,22): bilateral
        // kuat menghapus tekstur halus, kalah detail dari kamera
        // bawaan; detail adaptif di bawah yang mengangkat tekstur.
        val denoiseFull = when {
            f.brightness < 0.30f && f.sharpness < 0.45f -> 0.45f
            f.brightness < 0.42f -> 0.22f
            else -> 0f
        }
        // Detail adaptif: foto lunak lebih banyak, tajam secukupnya.
        val detailFull = when {
            f.sharpness < 0.25f -> 0.8f
            f.sharpness < 0.55f -> 0.6f
            else -> 0.4f
        }
        // Straighten only a reliably detected, plausible horizon tilt.
        val tilt = f.horizonTiltDeg
        val straighten = if (tilt != null && abs(tilt) in 0.3f..10f) -tilt * t else 0f

        val notes = mutableListOf<String>()
        if (t > 0.02f) {
            if (abs(exposureFull - 1f) > 0.06f)
                notes += if (exposureFull > 1f) "eksposur dinaikkan" else "eksposur diturunkan"
            if (claheFull >= 2.2f) notes += "kontras lokal (CLAHE)"
            if (satFull > 1.06f) notes += "warna dihidupkan (vibrance + saturasi)"
            if (curveFull > 0.2f) notes += "kurva kontras S"
            if (abs(wb(f.redMean) - 1f) > 0.04f || abs(wb(f.blueMean) - 1f) > 0.04f)
                notes += "white balance dikoreksi"
            if (sharpenFull >= 0.55f) notes += "ketajaman ditambah"
            if (denoiseFull > 0f) notes += "noise diredam ringan"
            if (straighten != 0f) notes += "horizon diluruskan ${"%.1f".format(abs(straighten))}°"
        }
        return EnhanceParams(
            exposureGain = lerp(1f, exposureFull),
            contrastGain = lerp(1f, contrastFull),
            claheClip = if (t <= 0.02f) 0f else claheFull * (0.4f + 0.6f * t),
            saturationGain = lerp(1f, satFull),
            redGain = lerp(1f, wb(f.redMean)),
            greenGain = lerp(1f, wb(f.greenMean)),
            blueGain = lerp(1f, wb(f.blueMean)),
            sharpenAmount = sharpenFull * t,
            detailAmount = detailFull * t,
            denoiseStrength = denoiseFull * t,
            vibranceAmount = vibranceFull * t,
            curveAmount = curveFull * t,
            straightenDeg = straighten,
            summary = if (notes.isEmpty()) "Tanpa perubahan berarti pada intensitas ini."
                else notes.joinToString(", ").replaceFirstChar { it.uppercase() } + ".",
        )
    }
}

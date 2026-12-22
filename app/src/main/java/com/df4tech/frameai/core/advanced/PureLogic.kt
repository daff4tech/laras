package com.df4tech.frameai.core.advanced

import com.df4tech.frameai.domain.AspectChoice
import com.df4tech.frameai.domain.CandidateStyle
import com.df4tech.frameai.domain.EnhanceParams
import com.df4tech.frameai.domain.NormRect
import com.df4tech.frameai.domain.SceneFeatures
import kotlin.math.abs
import kotlin.math.exp

/** v1.3.0 pure logic (JVM-testable, no Android types). */

enum class AppMode(val label: String) { OFFLINE("Offline"), ONLINE("Online") }

enum class EnhancePreset(val label: String) {
    NATURAL("Natural"), CINEMATIC("Cinematic"), VIVID("Vivid"), MONO("Mono")
}

object PresetPlanner {
    /** Preset = measured-stat params reshaped, scaled by user intensity 0..1. */
    fun apply(base: EnhanceParams, preset: EnhancePreset, f: SceneFeatures, intensity: Float): EnhanceParams {
        val t = intensity.coerceIn(0f, 1f)
        fun mix(neutral: Float, full: Float) = neutral + (full - neutral) * t
        return when (preset) {
            // Natural: hidup tapi jujur — base grade v1.3.2 apa adanya
            // (vibrance selektif + kurva S + saturasi berani terukur).
            EnhancePreset.NATURAL -> base.copy(summary = "Natural: hidup tapi jujur. " + base.summary)
            // Cinematic: kurva lebih dalam + split tone teal/orange
            // halus + highlight roll-off dari kurva; saturasi hanya
            // diredam tipis (v1.3.1 memotongnya x0.82 -> pucat).
            EnhancePreset.CINEMATIC -> base.copy(
                contrastGain = mix(1f, (base.contrastGain * 1.04f).coerceAtMost(1.14f)),
                curveAmount = (base.curveAmount + 0.20f * t).coerceAtMost(0.62f),
                splitToneAmount = 0.55f * t,
                saturationGain = mix(1f, (base.saturationGain * 0.92f).coerceAtLeast(0.75f)),
                vibranceAmount = base.vibranceAmount * 0.85f,
                // Teal-leaning white balance: cool the reds, lift blue slightly.
                redGain = mix(1f, base.redGain * 0.96f),
                blueGain = mix(1f, base.blueGain * 1.04f),
                claheClip = base.claheClip * (0.7f + 0.5f * t),
                vignetteAmount = 0.35f * t,
                summary = "Cinematic: kontras dalam, teal/orange halus, highlight roll-off, vignette. " + base.summary)
            // Vivid: jenuh berani — saturasi + vibrance dinaikkan jelas
            // di atas Natural, tetap dilindungi vibrance selektif.
            EnhancePreset.VIVID -> base.copy(
                saturationGain = mix(1f, (base.saturationGain * 1.22f +
                    (0.6f - f.colorfulness).coerceIn(0f, 0.4f) * 0.25f).coerceAtMost(1.75f)),
                vibranceAmount = (base.vibranceAmount + 0.22f * t).coerceAtMost(0.65f),
                curveAmount = (base.curveAmount + 0.10f * t).coerceAtMost(0.55f),
                contrastGain = mix(1f, (base.contrastGain * 1.03f).coerceAtMost(1.14f)),
                sharpenAmount = (base.sharpenAmount * 1.2f).coerceAtMost(1.1f),
                summary = "Vivid: warna jenuh berani, vibrance selektif. " + base.summary)
            // Mono tetap mono: saturasi + vibrance nol, kontras kurva naik.
            EnhancePreset.MONO -> base.copy(
                saturationGain = mix(1f, 0f),
                vibranceAmount = 0f,
                splitToneAmount = 0f,
                curveAmount = (base.curveAmount + 0.14f * t).coerceAtMost(0.58f),
                contrastGain = mix(1f, (base.contrastGain * 1.06f).coerceAtMost(1.16f)),
                claheClip = base.claheClip * (0.8f + 0.6f * t),
                vignetteAmount = 0.22f * t,
                summary = "Mono: hitam-putih kontras lokal. " + base.summary)
        }
    }
}

/** A user-downloaded preset from a preset pack (see OnlineClient docs). */
data class CustomPreset(val name: String, val saturation: Float, val contrast: Float, val exposure: Float) {
    fun applyTo(base: EnhanceParams, intensity: Float): EnhanceParams {
        val t = intensity.coerceIn(0f, 1f)
        fun mix(n: Float, full: Float) = n + (full - n) * t
        return base.copy(
            saturationGain = mix(1f, (base.saturationGain * saturation).coerceIn(0f, 2f)),
            contrastGain = mix(1f, (base.contrastGain * contrast).coerceIn(0.5f, 1.6f)),
            exposureGain = mix(1f, (base.exposureGain * exposure).coerceIn(0.4f, 2f)),
            summary = "Preset unduhan \"$name\". " + base.summary)
    }
}

enum class PlatformPreset(
    val label: String, val aspect: AspectChoice,
    val safeTop: Float, val safeBottom: Float, val safeRight: Float,
) {
    NONE("Bebas", AspectChoice.RATIO_4_5, 0f, 0f, 0f),
    TIKTOK("TikTok", AspectChoice.RATIO_9_16, 0.08f, 0.20f, 0.16f),
    REELS("Reels", AspectChoice.RATIO_9_16, 0.10f, 0.22f, 0.14f),
    SHORTS("Shorts", AspectChoice.RATIO_9_16, 0.08f, 0.18f, 0.14f),
    FEED_IG("Feed IG", AspectChoice.RATIO_4_5, 0.04f, 0.06f, 0f),
}

object PlatformSafeArea {
    /** Subject (normalized in full image) vs unsafe UI bands inside [crop]. */
    fun subjectInUnsafeZone(platform: PlatformPreset, crop: NormRect, subject: NormRect?): Boolean {
        if (platform == PlatformPreset.NONE || subject == null) return false
        if (crop.width <= 0f || crop.height <= 0f) return false
        val sx0 = (subject.left - crop.left) / crop.width
        val sx1 = (subject.right - crop.left) / crop.width
        val sy0 = (subject.top - crop.top) / crop.height
        val sy1 = (subject.bottom - crop.top) / crop.height
        if (sx1 < 0f || sx0 > 1f || sy1 < 0f || sy0 > 1f) return false
        return sy0 < platform.safeTop || sy1 > 1f - platform.safeBottom ||
            sx1 > 1f - platform.safeRight
    }
    fun warning(platform: PlatformPreset): String =
        "Subjek masuk area UI ${platform.label} (atas/bawah/kanan) — bisa tertutup tombol/caption. Geser frame."
}

/** On-device learning: counts of chosen styles/presets, priority = count order. */
object LearningLogic {
    fun record(counts: Map<String, Int>, key: String): Map<String, Int> =
        counts + (key to ((counts[key] ?: 0) + 1))
    fun <T> prioritize(items: List<T>, counts: Map<String, Int>, key: (T) -> String): List<T> =
        items.sortedByDescending { counts[key(it)] ?: 0 }
    fun recommendedStyle(counts: Map<String, Int>): CandidateStyle? {
        val best = CandidateStyle.entries.maxByOrNull { counts["style:" + it.name] ?: 0 } ?: return null
        return if ((counts["style:" + best.name] ?: 0) >= 2) best else null
    }
    fun serialize(counts: Map<String, Int>): String =
        counts.entries.joinToString(";") { "${it.key}=${it.value}" }
    fun parse(s: String?): Map<String, Int> {
        if (s.isNullOrBlank()) return emptyMap()
        return s.split(";").mapNotNull { part ->
            val i = part.lastIndexOf('='); if (i <= 0) null
            else part.substring(0, i) to (part.substring(i + 1).toIntOrNull() ?: return@mapNotNull null)
        }.toMap()
    }
}

/** Adaptive policy from PowerManager thermal status (API 29+) + battery saver. */
data class ThermalPolicy(val previewMaxDim: Int, val analysisIntervalMs: Long, val heavyAllowed: Boolean)
object ThermalLogic {
    // status: 0 NONE,1 LIGHT,2 MODERATE,3 SEVERE,4 CRITICAL,5 EMERGENCY,6 SHUTDOWN; -1 unknown
    fun policy(thermalStatus: Int, powerSave: Boolean): ThermalPolicy = when {
        thermalStatus >= 3 || powerSave -> ThermalPolicy(640, 600, false)
        thermalStatus == 2 -> ThermalPolicy(900, 400, true)
        else -> ThermalPolicy(1200, 200, true)
    }
}

/** Pixel math for multi-frame merge (also the honest fallback path). */
object MergeMath {
    /** Highlight-aware weight: clipped pixels contribute less. */
    fun nightWeight(luma: Float): Float {
        val l = luma.coerceIn(0f, 1f)
        return if (l > 0.92f) 0.25f else 1f
    }
    /** Mertens-style well-exposedness weight. */
    fun exposureWeight(luma: Float): Float {
        val d = (luma.coerceIn(0f, 1f) - 0.5f) / 0.2f
        return exp(-0.5f * d * d) + 0.01f
    }
    /** Weighted average of same-size ARGB arrays. Returns null on mismatch. */
    fun mergeArgb(frames: List<IntArray>, hdr: Boolean): IntArray? {
        if (frames.isEmpty()) return null
        val n = frames[0].size
        if (frames.any { it.size != n }) return null
        val out = IntArray(n)
        for (i in 0 until n) {
            var r = 0f; var g = 0f; var b = 0f; var wSum = 0f
            for (fr in frames) {
                val c = fr[i]
                val rr = (c shr 16) and 0xFF; val gg = (c shr 8) and 0xFF; val bb = c and 0xFF
                val luma = (0.299f * rr + 0.587f * gg + 0.114f * bb) / 255f
                val w = if (hdr) exposureWeight(luma) else nightWeight(luma)
                r += rr * w; g += gg * w; b += bb * w; wSum += w
            }
            if (wSum <= 0f) wSum = 1f
            out[i] = (0xFF shl 24) or
                ((r / wSum).toInt().coerceIn(0, 255) shl 16) or
                ((g / wSum).toInt().coerceIn(0, 255) shl 8) or
                (b / wSum).toInt().coerceIn(0, 255)
        }
        return out
    }
    fun unionRects(rects: List<NormRect>): NormRect? {
        if (rects.isEmpty()) return null
        return NormRect(rects.minOf { it.left }, rects.minOf { it.top },
            rects.maxOf { it.right }, rects.maxOf { it.bottom }).clamped()
    }
    fun absDiff(a: Float, b: Float) = abs(a - b)
}

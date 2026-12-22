package com.df4tech.frameai.core.enhance

import android.graphics.Bitmap
import com.df4tech.frameai.core.advanced.EnhancePreset
import com.df4tech.frameai.domain.EnhanceParams
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * AI COLOR INTELLIGENCE v1.5.0 — lapisan REKOMENDASI warna yang terpisah
 * dari pipeline manual.
 *
 * Prinsip yang dijaga file ini:
 *  - Manual tetap utuh: file ini tidak mengubah [EnhancePlanner],
 *    `PresetPlanner`, [EnhanceEngine], atau UI. Ia hanya membaca sampel
 *    piksel dan mengembalikan saran (preset + intensitas + parameter
 *    adaptif) yang boleh dipakai atau diabaikan pengguna.
 *  - Jujur soal metodenya: ini statistik klasik terukur (histogram,
 *    persentil, gray-world parsial, heuristik kulit HSV+YCbCr), BUKAN
 *    model ML dan bukan "AI generatif". Tidak ada piksel yang dikarang.
 *  - Konservatif: semua parameter di-clamp ke rentang aman, koreksi
 *    white balance hanya parsial (cast hangat yang disengaja, mis.
 *    sunset, tidak dinetralkan habis), dan bila sampel kecil/ekstrem
 *    confidence turun serta parameter mendekati netral.
 *
 * Cara integrasi yang disarankan (pilih SATU jalur, jangan ditumpuk
 * penuh-penuh karena [EnhancePlanner] sudah melakukan eksposur/WB/
 * saturasi terukur sendiri):
 *  1. Jalur preset: set preset = [AdaptiveColorParams.suggestedPreset]
 *     dan slider intensitas = [AdaptiveColorParams.suggestedIntensity],
 *     lalu biarkan pipeline manual yang bekerja. Paling aman.
 *  2. Jalur parameter: [AdaptiveColorParams.applyTo] di atas basis
 *     netral/manual, atau [AdaptiveColorParams.toEnhanceParams] untuk
 *     parameter mandiri. Jangan menerapkan jalur 2 di atas hasil
 *     planner+preset pada kekuatan penuh (koreksi dobel).
 */

// ---------------------------------------------------------------------
// Statistik adegan
// ---------------------------------------------------------------------

/**
 * Statistik warna terukur dari sampel piksel. Semua rasio 0..1 kecuali
 * [temperatureCast]/[tintCast] (-1..1) dan [estimatedColorTemperatureK].
 * Nilai 0 pada sampel kosong — cek [sampleCount] sebelum percaya.
 */
data class SceneColorStats(
    /** Jumlah piksel yang benar-benar dianalisis (setelah stride/alpha). */
    val sampleCount: Int,
    val width: Int = 0,
    val height: Int = 0,
    /** Rata-rata luminans Rec.601, 0..1. */
    val meanLuminance: Float = 0f,
    val luminanceP05: Float = 0f,
    val luminanceP10: Float = 0f,
    val luminanceP50: Float = 0f,
    val luminanceP90: Float = 0f,
    val luminanceP95: Float = 0f,
    val luminanceP99: Float = 0f,
    /** Porsi piksel luminans < 0.18 (area bayangan). */
    val shadowRatio: Float = 0f,
    /** Porsi piksel luminans > 0.82 (area highlight). */
    val highlightRatio: Float = 0f,
    /** Porsi piksel nyaris hitam (luminans <= 0.02): detail bayangan hilang. */
    val blackClippingRatio: Float = 0f,
    /** Porsi piksel nyaris putih (luminans >= 0.98): detail highlight hilang. */
    val whiteClippingRatio: Float = 0f,
    /** Kontras RMS = simpangan baku luminans, 0..~0.5. Foto datar < ~0.12. */
    val rmsContrast: Float = 0f,
    /** Rentang dinamis terukur p95-p05, 0..1. */
    val dynamicRange: Float = 0f,
    val meanRed: Float = 0f,
    val meanGreen: Float = 0f,
    val meanBlue: Float = 0f,
    /**
     * Estimasi cast temperatur dari mean RGB: (R-B)/(R+B), -1..1.
     * Positif = cenderung hangat (merah dominan), negatif = dingin.
     * Ini cast adegan, bukan pengukuran illuminant: dinding merah atau
     * kulit dominan ikut menggesernya (lihat [dominantHueRatio]).
     */
    val temperatureCast: Float = 0f,
    /** Cast tint: positif = kehijauan, negatif = kemagenta-an. -1..1. */
    val tintCast: Float = 0f,
    /**
     * Perkiraan kasar temperatur warna (Kelvin) dari kromatisitas mean
     * RGB (McCamy). Null bila mean terlalu gelap/jenuh sehingga
     * perkiraannya tidak layak ditampilkan. Anggap ±1000K, bukan alat ukur.
     */
    val estimatedColorTemperatureK: Int? = null,
    /** Rata-rata saturasi HSV, 0..1. Foto normal umumnya ~0.25..0.40. */
    val meanSaturation: Float = 0f,
    val saturationP90: Float = 0f,
    /** Porsi piksel saturasi < 0.15 (nyaris netral). */
    val lowSaturationRatio: Float = 0f,
    /** Porsi piksel saturasi > 0.65 (warna sangat jenuh). */
    val highSaturationRatio: Float = 0f,
    /**
     * Porsi piksel yang lolos heuristik kulit konservatif (HSV DAN
     * YCbCr). Kayu/pasir/oranye lembut bisa ikut terhitung, jadi angka
     * ini hanya dipakai untuk MEMBATASI koreksi, tidak pernah untuk
     * koreksi agresif.
     */
    val skinToneRatio: Float = 0f,
    /**
     * Porsi piksel jenuh yang jatuh di bin hue terpadat (12 bin).
     * Tinggi (> ~0.6) = satu warna mendominasi adegan, sehingga asumsi
     * gray-world untuk white balance tidak bisa dipercaya penuh.
     */
    val dominantHueRatio: Float = 0f,
) {
    /** Sampel cukup besar untuk statistik yang stabil. */
    val isReliable: Boolean get() = sampleCount >= MIN_RELIABLE_SAMPLES

    companion object {
        const val MIN_RELIABLE_SAMPLES = 1024
        val EMPTY = SceneColorStats(sampleCount = 0)
    }
}

/** Karakteristik adegan yang terdeteksi dari statistik terukur. */
enum class SceneCharacteristic(val labelId: String) {
    INSUFFICIENT_DATA("Data kurang"),
    UNDEREXPOSED("Kurang cahaya"),
    OVEREXPOSED("Terlalu terang"),
    HIGHLIGHT_CLIPPING("Highlight jebol"),
    SHADOW_CLIPPING("Bayangan jebol"),
    LOW_CONTRAST_FLAT("Kontras datar"),
    HIGH_CONTRAST("Kontras tinggi"),
    WARM_CAST("Cast hangat"),
    COOL_CAST("Cast dingin"),
    GREEN_TINT("Tint hijau"),
    LOW_SATURATION("Warna lemah"),
    OVERSATURATED("Warna terlalu jenuh"),
    NEAR_MONOCHROME("Nyaris monokrom"),
    SKIN_TONES_PRESENT("Ada warna kulit"),
    BALANCED("Seimbang"),
}

/** Strategi koreksi utama yang dipilih engine untuk adegan ini. */
enum class ColorStrategy(val labelId: String) {
    /** Sampel ragu/ekstrem: nyaris tidak mengubah apa pun. */
    NEUTRAL_SAFE("Aman netral"),
    BRIGHTEN_GENTLY("Terangkan lembut"),
    PROTECT_HIGHLIGHTS("Jaga highlight"),
    LIFT_SHADOWS("Angkat bayangan"),
    ADD_CONTRAST("Tambah kontras"),
    SOFTEN_CONTRAST("Lembutkan kontras"),
    CORRECT_WARM_CAST("Koreksi cast hangat"),
    CORRECT_COOL_CAST("Koreksi cast dingin"),
    REVIVE_COLOR("Hidupkan warna"),
    TAME_SATURATION("Redam saturasi"),
    PROTECT_SKIN("Jaga warna kulit"),
    BALANCED_POLISH("Poles seimbang"),
}

// ---------------------------------------------------------------------
// Parameter adaptif
// ---------------------------------------------------------------------

/**
 * Parameter adaptif hasil rekomendasi. Netral = exposureEv 0,
 * whiteBalanceStrength 0, temperatureShift/tintShift 0, contrast 0,
 * saturationGain 1, vibranceDelta 0, curveDelta 0, recovery 0.
 * Semua nilai selalu di dalam rentang aman [clamped]; engine tidak
 * pernah mengeluarkan nilai di luar rentang ini.
 */
data class AdaptiveColorParams(
    /** Geser eksposur dalam EV, -0.60..+0.70. Gain = 2^EV. */
    val exposureEv: Float = 0f,
    /**
     * Kekuatan koreksi white balance gray-world parsial, 0..0.65.
     * 0 = tidak dikoreksi; 1 (tidak pernah dikeluarkan) = netral penuh.
     */
    val whiteBalanceStrength: Float = 0f,
    /**
     * Arah geser temperatur yang disarankan untuk slider manual,
     * -0.60..+0.60. Negatif = dinginkan (cast hangat dikoreksi),
     * positif = hangatkan. Di [applyTo] nilai ini hanya trim halus
     * 40% di atas koreksi gray-world agar tidak dobel.
     */
    val temperatureShift: Float = 0f,
    /** Geser tint -0.35..+0.35. Positif = tambah hijau, negatif = magenta. */
    val tintShift: Float = 0f,
    /** Delta kontras linear -0.15..+0.18 (gain = 1 + contrast). */
    val contrast: Float = 0f,
    /** Gain saturasi global 0.75..1.30 (1 = netral). */
    val saturationGain: Float = 1f,
    /**
     * Delta vibrance selektif -0.20..+0.35 di atas
     * [EnhanceParams.vibranceAmount]. Vibrance dipilih untuk warna
     * lemah karena warna yang sudah jenuh dan hue kulit dilindungi
     * [ColorGrade.vibranceLut].
     */
    val vibranceDelta: Float = 0f,
    /** Delta kurva S -0.15..+0.22 di atas [EnhanceParams.curveAmount]. */
    val curveDelta: Float = 0f,
    /**
     * Kebutuhan pemulihan highlight 0..1. [EnhanceParams] belum punya
     * tahap highlight-recovery lokal, jadi di [applyTo] ini dipetakan
     * secara jujur sebagai pelunakan kurva/kontras (roll-off), bukan
     * pemulihan detail yang sudah jebol — detail itu memang hilang.
     */
    val highlightRecovery: Float = 0f,
    /**
     * Kebutuhan angkat bayangan 0..1. Dipetakan ke tambahan CLAHE
     * (kontras lokal) + pelunakan kurva di [applyTo].
     */
    val shadowRecovery: Float = 0f,
    /** Seberapa kuat proteksi kulit diterapkan, 0..1 (informatif untuk UI). */
    val skinProtection: Float = 0f,
    /** Preset dasar manual yang disarankan untuk adegan ini. */
    val suggestedPreset: EnhancePreset = EnhancePreset.NATURAL,
    /** Intensitas slider manual yang disarankan, 0.30..0.85. */
    val suggestedIntensity: Float = 0.6f,
) {
    /** Salinan dengan semua nilai di-clamp ke rentang aman (NaN -> netral). */
    fun clamped(): AdaptiveColorParams = copy(
        exposureEv = exposureEv.finiteOr(0f).coerceIn(-0.60f, 0.70f),
        whiteBalanceStrength = whiteBalanceStrength.finiteOr(0f).coerceIn(0f, 0.65f),
        temperatureShift = temperatureShift.finiteOr(0f).coerceIn(-0.60f, 0.60f),
        tintShift = tintShift.finiteOr(0f).coerceIn(-0.35f, 0.35f),
        contrast = contrast.finiteOr(0f).coerceIn(-0.15f, 0.18f),
        saturationGain = saturationGain.finiteOr(1f).coerceIn(0.75f, 1.30f),
        vibranceDelta = vibranceDelta.finiteOr(0f).coerceIn(-0.20f, 0.35f),
        curveDelta = curveDelta.finiteOr(0f).coerceIn(-0.15f, 0.22f),
        highlightRecovery = highlightRecovery.finiteOr(0f).coerceIn(0f, 1f),
        shadowRecovery = shadowRecovery.finiteOr(0f).coerceIn(0f, 1f),
        skinProtection = skinProtection.finiteOr(0f).coerceIn(0f, 1f),
        suggestedIntensity = suggestedIntensity.finiteOr(0.6f).coerceIn(0.30f, 0.85f),
    )

    /**
     * Terapkan sebagai DELTA di atas [base] (basis netral/manual).
     * Field yang tidak disentuh rekomendasi warna — sharpen, denoise,
     * straighten, vignette, split tone — dipertahankan apa adanya.
     * [stats] dibutuhkan untuk gain white balance gray-world; tanpa
     * statistik, hanya trim temperatur/tint yang diterapkan.
     * [scale] 0..1 mengecilkan seluruh delta (mis. untuk preview halus).
     *
     * Pemetaan ke [EnhanceParams]:
     *  - exposureEv -> exposureGain *= 2^(EV*scale)
     *  - contrast -> contrastGain *= 1+contrast*scale (clamp 0.85..1.20)
     *  - saturationGain -> saturationGain *= gain^scale-ish (lerp ke 1)
     *  - vibranceDelta -> vibranceAmount += delta*scale (clamp 0..0.65)
     *  - curveDelta - 0.12*highlightRecovery - 0.06*shadowRecovery
     *      -> curveAmount (clamp 0..0.62)
     *  - shadowRecovery -> claheClip += 1.2*recovery*scale (clamp 0..3.5)
     *  - whiteBalanceStrength -> red/green/blueGain digeser menuju
     *    gain gray-world ter-clamp (0.82..1.22) sebesar strength,
     *    lalu trim temperatureShift/tintShift 40%.
     */
    fun applyTo(
        base: EnhanceParams,
        stats: SceneColorStats? = null,
        scale: Float = 1f,
    ): EnhanceParams {
        val p = clamped()
        val s = scale.finiteOr(0f).coerceIn(0f, 1f)
        if (s <= 0f) return base

        var redGain = base.redGain
        var greenGain = base.greenGain
        var blueGain = base.blueGain
        if (stats != null && stats.sampleCount > 0 && p.whiteBalanceStrength > 0f) {
            val gray = (stats.meanRed + stats.meanGreen + stats.meanBlue) / 3f
            fun wbTarget(mean: Float): Float =
                if (mean <= 0.02f || gray <= 0.02f) 1f
                else (gray / mean).coerceIn(0.82f, 1.22f)
            val k = p.whiteBalanceStrength * s
            redGain *= 1f + (wbTarget(stats.meanRed) - 1f) * k
            greenGain *= 1f + (wbTarget(stats.meanGreen) - 1f) * k
            blueGain *= 1f + (wbTarget(stats.meanBlue) - 1f) * k
        }
        // Trim temperatur/tint 40%: arah sama dengan koreksi utama,
        // sengaja tidak penuh agar tidak dobel dengan gray-world.
        redGain *= 1f + 0.10f * p.temperatureShift * 0.4f * s
        blueGain *= 1f - 0.10f * p.temperatureShift * 0.4f * s
        greenGain *= 1f + 0.08f * p.tintShift * 0.4f * s

        return base.copy(
            exposureGain = (base.exposureGain * 2f.pow(p.exposureEv * s))
                .coerceIn(0.55f, 1.75f),
            contrastGain = (base.contrastGain * (1f + p.contrast * s))
                .coerceIn(0.85f, 1.20f),
            claheClip = (base.claheClip + 1.2f * p.shadowRecovery * s)
                .coerceIn(0f, 3.5f),
            saturationGain = (base.saturationGain *
                (1f + (p.saturationGain - 1f) * s)).coerceIn(0f, 1.60f),
            redGain = redGain.coerceIn(0.75f, 1.30f),
            greenGain = greenGain.coerceIn(0.75f, 1.30f),
            blueGain = blueGain.coerceIn(0.75f, 1.30f),
            vibranceAmount = (base.vibranceAmount + p.vibranceDelta * s)
                .coerceIn(0f, 0.65f),
            curveAmount = (base.curveAmount +
                (p.curveDelta - 0.12f * p.highlightRecovery -
                    0.06f * p.shadowRecovery) * s).coerceIn(0f, 0.62f),
        )
    }

    /**
     * Parameter mandiri dari rekomendasi ini saja (tanpa planner).
     * Sharpen/denoise/straighten = 0 karena statistik warna tidak
     * mengukur ketajaman/noise/horizon — mengarangnya tidak jujur.
     * Preset saran ikut diwujudkan seperlunya: Mono -> saturasi 0,
     * Cinematic -> split tone + vignette halus berskala intensitas.
     */
    fun toEnhanceParams(stats: SceneColorStats? = null, summary: String = ""): EnhanceParams {
        val p = clamped()
        val neutral = EnhanceParams(
            exposureGain = 1f, contrastGain = 1f, claheClip = 0f,
            saturationGain = 1f, redGain = 1f, greenGain = 1f, blueGain = 1f,
            sharpenAmount = 0f, denoiseStrength = 0f, straightenDeg = 0f,
            summary = summary,
            vibranceAmount = 0.10f, curveAmount = 0.28f,
        )
        val applied = p.applyTo(neutral, stats)
        return when (p.suggestedPreset) {
            EnhancePreset.MONO -> applied.copy(
                saturationGain = 0f, vibranceAmount = 0f, splitToneAmount = 0f,
                vignetteAmount = 0.22f * p.suggestedIntensity,
            )
            EnhancePreset.CINEMATIC -> applied.copy(
                splitToneAmount = 0.45f * p.suggestedIntensity,
                vignetteAmount = 0.30f * p.suggestedIntensity,
                curveAmount = (applied.curveAmount + 0.10f * p.suggestedIntensity)
                    .coerceAtMost(0.62f),
            )
            EnhancePreset.VIVID -> applied.copy(
                saturationGain = (applied.saturationGain * 1.12f).coerceAtMost(1.60f),
                vibranceAmount = (applied.vibranceAmount + 0.10f * p.suggestedIntensity)
                    .coerceAtMost(0.65f),
            )
            EnhancePreset.NATURAL -> applied
        }
    }

    companion object {
        /** Rekomendasi netral: tidak mengubah apa pun. */
        val NEUTRAL = AdaptiveColorParams()
    }
}

/** Hasil rekomendasi lengkap: statistik, karakteristik, strategi, parameter. */
data class ColorRecommendation(
    val stats: SceneColorStats,
    val characteristics: Set<SceneCharacteristic>,
    val strategy: ColorStrategy,
    val params: AdaptiveColorParams,
    /** Penjelasan ringkas Bahasa Indonesia, 1-2 kalimat pendek. */
    val explanationId: String,
    /** Keyakinan heuristik 0..1 (tidak pernah 1: ini bukan model ML). */
    val confidence: Float,
) {
    val suggestedPreset: EnhancePreset get() = params.suggestedPreset
    val suggestedIntensity: Float get() = params.suggestedIntensity
}

// ---------------------------------------------------------------------
// Analyzer (statistik murni, unit-testable)
// ---------------------------------------------------------------------

/**
 * Pengukur statistik warna dari sampel piksel. Jalur IntArray/FloatArray
 * murni JVM (tanpa Bitmap) agar unit-testable; overload Bitmap hanya
 * men-downsample lalu mendelegasikan ke jalur yang sama.
 * Deterministik: input sama -> statistik sama persis.
 */
object SceneAnalyzer {

    /** Batas piksel dianalisis; sampel lebih besar di-stride deterministik. */
    const val MAX_ANALYZED_PIXELS = 262_144

    /**
     * Analisis piksel ARGB (alpha < 16 dilewati: piksel transparan
     * biasanya padding, bukan isi foto). [width]/[height] hanya
     * dicatat; statistik tidak bergantung padanya.
     */
    fun analyze(pixels: IntArray, width: Int = 0, height: Int = 0): SceneColorStats {
        if (pixels.isEmpty()) return SceneColorStats.EMPTY.copy(width = width, height = height)
        val stride = strideFor(pixels.size)
        val acc = Accumulator()
        var i = 0
        while (i < pixels.size) {
            val c = pixels[i]
            if (((c ushr 24) and 0xFF) >= 16) {
                acc.add(
                    ((c shr 16) and 0xFF) / 255f,
                    ((c shr 8) and 0xFF) / 255f,
                    (c and 0xFF) / 255f,
                )
            }
            i += stride
        }
        return acc.build(width, height)
    }

    /**
     * Analisis RGB interleaved (r,g,b,r,g,b,...). Nilai 0..1; bila ada
     * nilai > 1.5 seluruh array dianggap skala 0..255. Piksel non-finite
     * dilewati. Sisa elemen yang tidak membentuk triplet diabaikan.
     */
    fun analyzeRgb(rgb: FloatArray, width: Int = 0, height: Int = 0): SceneColorStats {
        val pixelCount = rgb.size / 3
        if (pixelCount <= 0) return SceneColorStats.EMPTY.copy(width = width, height = height)
        var scale255 = false
        for (v in rgb) if (v.isFinite() && v > 1.5f) { scale255 = true; break }
        val div = if (scale255) 255f else 1f
        val stride = strideFor(pixelCount)
        val acc = Accumulator()
        var p = 0
        while (p < pixelCount) {
            val r = rgb[p * 3]; val g = rgb[p * 3 + 1]; val b = rgb[p * 3 + 2]
            if (r.isFinite() && g.isFinite() && b.isFinite()) {
                acc.add(
                    (r / div).coerceIn(0f, 1f),
                    (g / div).coerceIn(0f, 1f),
                    (b / div).coerceIn(0f, 1f),
                )
            }
            p += stride
        }
        return acc.build(width, height)
    }

    /**
     * Analisis Bitmap dengan downsample ke sisi terpanjang
     * [maxDimension] (default 160) agar murah di perangkat. Bitmap
     * kosong/recycled/gagal dibaca -> statistik kosong (confidence
     * rendah di engine), tidak pernah melempar ke pemanggil.
     */
    fun analyze(bitmap: Bitmap, maxDimension: Int = 160): SceneColorStats {
        return try {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
                return SceneColorStats.EMPTY
            }
            val cap = maxDimension.coerceIn(16, 1024)
            val longest = max(bitmap.width, bitmap.height)
            val scaled = if (longest > cap) {
                val f = cap.toFloat() / longest
                Bitmap.createScaledBitmap(
                    bitmap,
                    max(1, (bitmap.width * f).roundToInt()),
                    max(1, (bitmap.height * f).roundToInt()),
                    true,
                )
            } else bitmap
            try {
                val pixels = IntArray(scaled.width * scaled.height)
                scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
                analyze(pixels, scaled.width, scaled.height)
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        } catch (_: Throwable) {
            SceneColorStats.EMPTY
        }
    }

    /**
     * Heuristik kulit konservatif: harus lolos HSV (hue 5..45°,
     * saturasi 0.12..0.68, value 0.15..0.98, urutan R>G>B) DAN YCbCr
     * klasik (Cb 77..127, Cr 133..173 skala 255). Input 0..1.
     */
    fun isSkinTone(r: Float, g: Float, b: Float): Boolean {
        val rr = r.coerceIn(0f, 1f); val gg = g.coerceIn(0f, 1f); val bb = b.coerceIn(0f, 1f)
        if (!(rr > gg && gg > bb)) return false
        if (rr - bb < 0.06f) return false
        val (hue, sat, value) = hsv(rr, gg, bb)
        if (hue !in 5f..45f || sat !in 0.12f..0.68f || value !in 0.15f..0.98f) return false
        val r255 = rr * 255f; val g255 = gg * 255f; val b255 = bb * 255f
        val cb = 128f - 0.168736f * r255 - 0.331264f * g255 + 0.5f * b255
        val cr = 128f + 0.5f * r255 - 0.418688f * g255 - 0.081312f * b255
        return cb in 77f..127f && cr in 133f..173f
    }

    private fun strideFor(count: Int): Int =
        if (count <= MAX_ANALYZED_PIXELS) 1
        else (count + MAX_ANALYZED_PIXELS - 1) / MAX_ANALYZED_PIXELS

    /** HSV: hue derajat 0..360, saturasi/value 0..1. */
    internal fun hsv(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        val sat = if (mx <= 0f) 0f else d / mx
        if (d <= 0f) return Triple(0f, sat, mx)
        val hue = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return Triple(if (hue < 0f) hue + 360f else hue, sat, mx)
    }

    private class Accumulator {
        private var n = 0
        private var sumLum = 0.0; private var sumLumSq = 0.0
        private var sumR = 0.0; private var sumG = 0.0; private var sumB = 0.0
        private var sumSat = 0.0
        private var shadow = 0; private var highlight = 0
        private var blackClip = 0; private var whiteClip = 0
        private var lowSat = 0; private var highSat = 0; private var skin = 0
        private val lumHist = IntArray(256)
        private val satHist = IntArray(256)
        private val hueBins = IntArray(12)
        private var saturatedPixels = 0

        fun add(r: Float, g: Float, b: Float) {
            n++
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            sumLum += lum; sumLumSq += lum.toDouble() * lum
            sumR += r; sumG += g; sumB += b
            lumHist[(lum * 255f).roundToInt().coerceIn(0, 255)]++
            if (lum < 0.18f) shadow++
            if (lum > 0.82f) highlight++
            if (lum <= 0.02f) blackClip++
            if (lum >= 0.98f) whiteClip++
            val (hue, sat, _) = hsv(r, g, b)
            sumSat += sat
            satHist[(sat * 255f).roundToInt().coerceIn(0, 255)]++
            if (sat < 0.15f) lowSat++
            if (sat > 0.65f) highSat++
            if (sat >= 0.25f) {
                saturatedPixels++
                hueBins[((hue / 30f).toInt()).coerceIn(0, 11)]++
            }
            if (isSkinTone(r, g, b)) skin++
        }

        fun build(width: Int, height: Int): SceneColorStats {
            if (n == 0) return SceneColorStats.EMPTY.copy(width = width, height = height)
            val meanLum = (sumLum / n).toFloat()
            val variance = max(0.0, sumLumSq / n - (sumLum / n) * (sumLum / n))
            val meanR = (sumR / n).toFloat()
            val meanG = (sumG / n).toFloat()
            val meanB = (sumB / n).toFloat()
            fun pct(hist: IntArray, q: Float): Float {
                val target = max(1, (q * n).roundToInt())
                var cum = 0
                for (i in hist.indices) {
                    cum += hist[i]
                    if (cum >= target) return i / 255f
                }
                return 1f
            }
            val p05 = pct(lumHist, 0.05f); val p95 = pct(lumHist, 0.95f)
            val tempCast = if (meanR + meanB > 0.01f)
                ((meanR - meanB) / (meanR + meanB)).coerceIn(-1f, 1f) else 0f
            val tintDenom = meanG + (meanR + meanB) / 2f
            val tintCast = if (tintDenom > 0.01f)
                ((meanG - (meanR + meanB) / 2f) / tintDenom).coerceIn(-1f, 1f) else 0f
            return SceneColorStats(
                sampleCount = n,
                width = width, height = height,
                meanLuminance = meanLum.coerceIn(0f, 1f),
                luminanceP05 = p05,
                luminanceP10 = pct(lumHist, 0.10f),
                luminanceP50 = pct(lumHist, 0.50f),
                luminanceP90 = pct(lumHist, 0.90f),
                luminanceP95 = p95,
                luminanceP99 = pct(lumHist, 0.99f),
                shadowRatio = shadow.toFloat() / n,
                highlightRatio = highlight.toFloat() / n,
                blackClippingRatio = blackClip.toFloat() / n,
                whiteClippingRatio = whiteClip.toFloat() / n,
                rmsContrast = sqrt(variance).toFloat().coerceIn(0f, 0.5f),
                dynamicRange = (p95 - p05).coerceIn(0f, 1f),
                meanRed = meanR.coerceIn(0f, 1f),
                meanGreen = meanG.coerceIn(0f, 1f),
                meanBlue = meanB.coerceIn(0f, 1f),
                temperatureCast = tempCast,
                tintCast = tintCast,
                estimatedColorTemperatureK = estimateKelvin(meanR, meanG, meanB),
                meanSaturation = (sumSat / n).toFloat().coerceIn(0f, 1f),
                saturationP90 = pct(satHist, 0.90f),
                lowSaturationRatio = lowSat.toFloat() / n,
                highSaturationRatio = highSat.toFloat() / n,
                skinToneRatio = skin.toFloat() / n,
                dominantHueRatio = if (saturatedPixels > 0)
                    hueBins.max().toFloat() / saturatedPixels else 0f,
            )
        }

        /**
         * McCamy CCT dari kromatisitas mean RGB (matriks sRGB D65).
         * Null bila mean gelap (<0.05) atau sangat jenuh — di sana
         * angka Kelvin hanya akan terlihat presisi padahal mengarang.
         */
        private fun estimateKelvin(r: Float, g: Float, b: Float): Int? {
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
            if (mx < 0.05f) return null
            if (mx > 0f && (mx - mn) / mx > 0.65f) return null
            fun lin(v: Float): Double {
                val x = v.coerceIn(0f, 1f).toDouble()
                return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
            }
            val lr = lin(r); val lg = lin(g); val lb = lin(b)
            val x = 0.4124 * lr + 0.3576 * lg + 0.1805 * lb
            val y = 0.2126 * lr + 0.7152 * lg + 0.0722 * lb
            val z = 0.0193 * lr + 0.1192 * lg + 0.9505 * lb
            val sum = x + y + z
            if (sum <= 0.0) return null
            val cx = x / sum; val cy = y / sum
            if (abs(0.1858 - cy) < 0.001) return null
            val nn = (cx - 0.3320) / (0.1858 - cy)
            val cct = 449.0 * nn * nn * nn + 3525.0 * nn * nn + 6823.3 * nn + 5520.33
            if (!cct.isFinite()) return null
            return cct.roundToInt().coerceIn(2500, 9000)
        }
    }
}

// ---------------------------------------------------------------------
// Engine rekomendasi (aturan adaptif konservatif)
// ---------------------------------------------------------------------

/**
 * Mengubah [SceneColorStats] menjadi [ColorRecommendation].
 * Murni fungsi dari statistik: deterministik, tanpa state, tanpa I/O.
 */
object ColorIntelligenceEngine {

    fun recommend(pixels: IntArray, width: Int = 0, height: Int = 0): ColorRecommendation =
        recommend(SceneAnalyzer.analyze(pixels, width, height))

    fun recommendRgb(rgb: FloatArray, width: Int = 0, height: Int = 0): ColorRecommendation =
        recommend(SceneAnalyzer.analyzeRgb(rgb, width, height))

    fun recommend(bitmap: Bitmap, maxDimension: Int = 160): ColorRecommendation =
        recommend(SceneAnalyzer.analyze(bitmap, maxDimension))

    fun recommend(stats: SceneColorStats): ColorRecommendation {
        val n = stats.sampleCount
        if (n < 64) {
            return ColorRecommendation(
                stats = stats,
                characteristics = setOf(SceneCharacteristic.INSUFFICIENT_DATA),
                strategy = ColorStrategy.NEUTRAL_SAFE,
                params = AdaptiveColorParams.NEUTRAL.copy(suggestedIntensity = 0.35f),
                explanationId = "Sampel foto terlalu kecil untuk dianalisis. " +
                    "Tidak ada koreksi yang disarankan.",
                confidence = if (n == 0) 0.05f else 0.15f,
            )
        }

        val mean = stats.meanLuminance
        val rms = stats.rmsContrast
        val sat = stats.meanSaturation
        val skin = stats.skinToneRatio
        val skinPresent = skin >= 0.12f
        val skinProtection = if (skinPresent)
            ((skin - 0.08f) * 3f).coerceIn(0f, 1f) else 0f

        // --- Karakteristik -------------------------------------------
        val chars = linkedSetOf<SceneCharacteristic>()
        if (mean < 0.34f) chars += SceneCharacteristic.UNDEREXPOSED
        if (mean > 0.66f) chars += SceneCharacteristic.OVEREXPOSED
        if (stats.whiteClippingRatio > 0.06f) chars += SceneCharacteristic.HIGHLIGHT_CLIPPING
        if (stats.blackClippingRatio > 0.08f) chars += SceneCharacteristic.SHADOW_CLIPPING
        if (rms < 0.12f || stats.dynamicRange < 0.35f)
            chars += SceneCharacteristic.LOW_CONTRAST_FLAT
        if (rms > 0.30f) chars += SceneCharacteristic.HIGH_CONTRAST
        if (stats.temperatureCast > 0.10f) chars += SceneCharacteristic.WARM_CAST
        if (stats.temperatureCast < -0.10f) chars += SceneCharacteristic.COOL_CAST
        if (stats.tintCast > 0.08f) chars += SceneCharacteristic.GREEN_TINT
        if (sat < 0.05f) chars += SceneCharacteristic.NEAR_MONOCHROME
        else if (sat < 0.18f) chars += SceneCharacteristic.LOW_SATURATION
        if (sat > 0.50f || stats.highSaturationRatio > 0.35f)
            chars += SceneCharacteristic.OVERSATURATED
        if (skinPresent) chars += SceneCharacteristic.SKIN_TONES_PRESENT
        if (chars.isEmpty()) chars += SceneCharacteristic.BALANCED

        // --- Keandalan: sampel kecil / adegan ekstrem -> rem ---------
        // Warna solid / nyaris hitam-putih total tidak memberi tahu
        // apa-apa soal cast atau saturasi yang "seharusnya".
        val extreme = mean < 0.03f || mean > 0.97f ||
            stats.whiteClippingRatio > 0.60f || stats.blackClippingRatio > 0.60f ||
            rms < 0.01f
        val sampleFactor = when {
            n >= SceneColorStats.MIN_RELIABLE_SAMPLES -> 1f
            n >= 256 -> 0.75f
            else -> 0.55f
        }
        val damp = sampleFactor * if (extreme) 0.4f else 1f

        // --- Eksposur: tarik mean ke ~0.46, teredam, jaga clipping ---
        var exposureEv = if (mean > 0.02f)
            (0.55f * log2(0.46f / max(mean, 0.05f))).coerceIn(-0.45f, 0.65f) else 0f
        if (abs(exposureEv) < 0.04f) exposureEv = 0f
        // Highlight sudah jebol: menaikkan eksposur hanya memperparah.
        if (stats.whiteClippingRatio > 0.25f) exposureEv = min(exposureEv, 0f)
        else if (stats.whiteClippingRatio > 0.10f) exposureEv = min(exposureEv, 0.15f)
        if (stats.blackClippingRatio > 0.25f) exposureEv = min(exposureEv, 0.50f)

        // --- Recovery -------------------------------------------------
        val highlightRecovery = when {
            stats.whiteClippingRatio > 0.06f ->
                ((stats.whiteClippingRatio - 0.04f) * 3.5f).coerceIn(0f, 0.9f)
            stats.highlightRatio > 0.30f -> 0.25f
            else -> 0f
        }
        val shadowRecovery = when {
            stats.blackClippingRatio > 0.08f ->
                ((stats.blackClippingRatio - 0.05f) * 2.5f).coerceIn(0f, 0.85f)
            mean < 0.30f && stats.shadowRatio > 0.35f -> 0.40f
            else -> 0f
        }

        // --- Kontras / kurva ------------------------------------------
        var contrast = ((0.20f - rms) * 0.55f).coerceIn(-0.06f, 0.12f)
        if (abs(contrast) < 0.015f) contrast = 0f
        var curveDelta = ((0.20f - rms) * 0.9f).coerceIn(-0.10f, 0.20f)
        if (abs(curveDelta) < 0.02f) curveDelta = 0f
        // Kurva S mendorong ujung; saat clipping tinggi jangan tambah.
        if (stats.whiteClippingRatio > 0.10f || stats.blackClippingRatio > 0.15f)
            curveDelta = min(curveDelta, 0.02f)

        // --- Saturasi / vibrance --------------------------------------
        var saturationGain: Float
        var vibranceDelta: Float
        when {
            sat < 0.05f -> { // nyaris mono: jangan karang warna
                saturationGain = 1f; vibranceDelta = 0f
            }
            sat < 0.30f -> { // warna lemah: vibrance selektif lebih dulu
                vibranceDelta = ((0.30f - sat) * 1.1f).coerceIn(0.04f, 0.35f)
                saturationGain = 1f + ((0.28f - sat).coerceAtLeast(0f) * 0.7f)
                    .coerceAtMost(0.18f)
            }
            sat > 0.45f || stats.highSaturationRatio > 0.35f -> { // jenuh berlebih
                saturationGain = 1f - ((sat - 0.45f).coerceAtLeast(0f) * 0.55f +
                    (stats.highSaturationRatio - 0.35f).coerceAtLeast(0f) * 0.25f)
                    .coerceAtMost(0.22f)
                vibranceDelta = -0.08f
            }
            else -> { saturationGain = 1f; vibranceDelta = 0.05f }
        }

        // --- White balance parsial ------------------------------------
        // Deadband 0.06: cast ringan dianggap disengaja (sunset dsb).
        // Keandalan gray-world turun bila satu hue mendominasi adegan
        // (dinding merah bukan cast) atau kulit dominan (kulit memang
        // hangat; menetralkannya membuat wajah pucat).
        val castExcess = (abs(stats.temperatureCast) - 0.06f).coerceAtLeast(0f)
        val hueDominancePenalty =
            ((stats.dominantHueRatio - 0.45f).coerceAtLeast(0f) * 1.2f).coerceAtMost(0.6f)
        val wbReliability = (1f - hueDominancePenalty) *
            (1f - 0.45f * skinProtection)
        var whiteBalanceStrength =
            (castExcess * 2.2f * wbReliability).coerceIn(0f, 0.60f)
        var temperatureShift =
            (-signOf(stats.temperatureCast) * castExcess * 1.6f * wbReliability)
                .coerceIn(-0.55f, 0.55f)
        val tintExcess = (abs(stats.tintCast) - 0.04f).coerceAtLeast(0f)
        var tintShift = (-signOf(stats.tintCast) * tintExcess * 1.2f * wbReliability)
            .coerceIn(-0.30f, 0.30f)
        if (castExcess <= 0f) { whiteBalanceStrength = 0f; temperatureShift = 0f }
        if (tintExcess <= 0f) tintShift = 0f

        // --- Proteksi kulit: batasi saturasi & temperatur ------------
        if (skinPresent) {
            saturationGain = min(saturationGain, 1.06f)
            vibranceDelta = min(vibranceDelta, 0.12f)
            temperatureShift = temperatureShift.coerceIn(-0.35f, 0.35f)
            whiteBalanceStrength = min(whiteBalanceStrength, 0.35f)
        }

        // --- Preset + intensitas saran --------------------------------
        val preset = when {
            skinPresent -> EnhancePreset.NATURAL
            SceneCharacteristic.OVERSATURATED in chars -> EnhancePreset.NATURAL
            sat < 0.05f && rms >= 0.12f -> EnhancePreset.MONO
            sat in 0.10f..0.22f && rms < 0.20f -> EnhancePreset.VIVID
            rms >= 0.22f && sat in 0.12f..0.32f &&
                stats.whiteClippingRatio <= 0.10f -> EnhancePreset.CINEMATIC
            else -> EnhancePreset.NATURAL
        }
        var intensity = 0.65f
        if (SceneCharacteristic.UNDEREXPOSED in chars ||
            SceneCharacteristic.LOW_CONTRAST_FLAT in chars ||
            SceneCharacteristic.LOW_SATURATION in chars) intensity += 0.10f
        if (SceneCharacteristic.HIGHLIGHT_CLIPPING in chars ||
            SceneCharacteristic.OVERSATURATED in chars || skinPresent) intensity -= 0.10f
        if (extreme) intensity = min(intensity, 0.45f)
        intensity = intensity.coerceIn(0.30f, 0.85f)

        // --- Redam semua delta bila ragu, lalu clamp ------------------
        val params = AdaptiveColorParams(
            exposureEv = exposureEv * damp,
            whiteBalanceStrength = whiteBalanceStrength * damp,
            temperatureShift = temperatureShift * damp,
            tintShift = tintShift * damp,
            contrast = contrast * damp,
            saturationGain = 1f + (saturationGain - 1f) * damp,
            vibranceDelta = vibranceDelta * damp,
            curveDelta = curveDelta * damp,
            highlightRecovery = highlightRecovery * damp,
            shadowRecovery = shadowRecovery * damp,
            skinProtection = skinProtection,
            suggestedPreset = preset,
            suggestedIntensity = intensity,
        ).clamped()

        // --- Confidence ------------------------------------------------
        var confidence = 0.85f * sampleFactor
        if (extreme) confidence = min(confidence, 0.35f)
        if (stats.dominantHueRatio > 0.65f) confidence -= 0.10f
        if (stats.whiteClippingRatio > 0.25f || stats.blackClippingRatio > 0.25f)
            confidence -= 0.08f
        confidence = confidence.coerceIn(0.05f, 0.92f)

        val strategy = when {
            extreme -> ColorStrategy.NEUTRAL_SAFE
            SceneCharacteristic.HIGHLIGHT_CLIPPING in chars &&
                stats.whiteClippingRatio > 0.15f -> ColorStrategy.PROTECT_HIGHLIGHTS
            skinPresent && skin >= 0.25f -> ColorStrategy.PROTECT_SKIN
            SceneCharacteristic.UNDEREXPOSED in chars -> ColorStrategy.BRIGHTEN_GENTLY
            SceneCharacteristic.SHADOW_CLIPPING in chars -> ColorStrategy.LIFT_SHADOWS
            SceneCharacteristic.OVERSATURATED in chars -> ColorStrategy.TAME_SATURATION
            SceneCharacteristic.WARM_CAST in chars -> ColorStrategy.CORRECT_WARM_CAST
            SceneCharacteristic.COOL_CAST in chars -> ColorStrategy.CORRECT_COOL_CAST
            SceneCharacteristic.LOW_CONTRAST_FLAT in chars -> ColorStrategy.ADD_CONTRAST
            SceneCharacteristic.HIGH_CONTRAST in chars -> ColorStrategy.SOFTEN_CONTRAST
            SceneCharacteristic.LOW_SATURATION in chars -> ColorStrategy.REVIVE_COLOR
            else -> ColorStrategy.BALANCED_POLISH
        }

        return ColorRecommendation(
            stats = stats,
            characteristics = chars,
            strategy = strategy,
            params = params,
            explanationId = explain(chars, strategy, skinPresent),
            confidence = confidence,
        )
    }

    /** 1-2 kalimat pendek Bahasa Indonesia dari temuan terpenting. */
    private fun explain(
        chars: Set<SceneCharacteristic>,
        strategy: ColorStrategy,
        skinPresent: Boolean,
    ): String {
        val finding = when {
            strategy == ColorStrategy.NEUTRAL_SAFE ->
                "Foto sangat ekstrem sehingga koreksi otomatis tidak aman."
            SceneCharacteristic.HIGHLIGHT_CLIPPING in chars &&
                SceneCharacteristic.UNDEREXPOSED in chars ->
                "Foto cenderung gelap, tetapi highlight-nya sudah jebol."
            SceneCharacteristic.HIGHLIGHT_CLIPPING in chars ->
                "Sebagian highlight foto sudah jebol."
            SceneCharacteristic.UNDEREXPOSED in chars -> "Foto cenderung gelap."
            SceneCharacteristic.OVEREXPOSED in chars -> "Foto cenderung terlalu terang."
            SceneCharacteristic.OVERSATURATED in chars -> "Warna foto sudah sangat jenuh."
            SceneCharacteristic.WARM_CAST in chars -> "Foto punya cast hangat yang kuat."
            SceneCharacteristic.COOL_CAST in chars -> "Foto punya cast dingin yang kuat."
            SceneCharacteristic.LOW_CONTRAST_FLAT in chars &&
                SceneCharacteristic.LOW_SATURATION in chars ->
                "Kontras dan warna foto terasa datar."
            SceneCharacteristic.LOW_CONTRAST_FLAT in chars -> "Kontras foto terasa datar."
            SceneCharacteristic.LOW_SATURATION in chars -> "Warna foto terasa lemah."
            SceneCharacteristic.NEAR_MONOCHROME in chars -> "Foto nyaris monokrom."
            else -> "Cahaya dan warna foto sudah cukup seimbang."
        }
        val action = when (strategy) {
            ColorStrategy.NEUTRAL_SAFE -> "Parameter dibiarkan mendekati netral."
            ColorStrategy.PROTECT_HIGHLIGHTS ->
                "Eksposur ditahan dan highlight dilunakkan."
            ColorStrategy.BRIGHTEN_GENTLY ->
                if (skinPresent) "Eksposur dinaikkan ringan dengan warna kulit dijaga."
                else "Eksposur dinaikkan ringan dan bayangan diangkat."
            ColorStrategy.LIFT_SHADOWS -> "Bayangan diangkat lewat kontras lokal."
            ColorStrategy.TAME_SATURATION -> "Saturasi diredam agar warna tidak neon."
            ColorStrategy.CORRECT_WARM_CAST ->
                "Cast hangat dikoreksi sebagian, suasananya tetap dijaga."
            ColorStrategy.CORRECT_COOL_CAST ->
                "Cast dingin dikoreksi sebagian agar lebih natural."
            ColorStrategy.ADD_CONTRAST -> "Kontras dan kurva ditambah secukupnya."
            ColorStrategy.SOFTEN_CONTRAST -> "Kontras dilunakkan agar tidak keras."
            ColorStrategy.REVIVE_COLOR -> "Vibrance selektif ditambah untuk menghidupkan warna."
            ColorStrategy.PROTECT_SKIN ->
                "Koreksi dibatasi agar warna kulit tetap natural."
            ColorStrategy.BALANCED_POLISH -> "Cukup poles ringan tanpa mengubah karakter foto."
        }
        return "$finding $action"
    }

    private fun log2(x: Float): Float = (ln(x.toDouble()) / ln(2.0)).toFloat()
    private fun signOf(x: Float): Float = when {
        x > 0f -> 1f; x < 0f -> -1f; else -> 0f
    }
}

private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

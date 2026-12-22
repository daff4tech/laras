package com.df4tech.frameai

import com.df4tech.frameai.core.advanced.EnhancePreset
import com.df4tech.frameai.core.enhance.AdaptiveColorParams
import com.df4tech.frameai.core.enhance.ColorIntelligenceEngine
import com.df4tech.frameai.core.enhance.ColorStrategy
import com.df4tech.frameai.core.enhance.SceneAnalyzer
import com.df4tech.frameai.core.enhance.SceneCharacteristic
import com.df4tech.frameai.domain.EnhanceParams
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/**
 * v1.5.0 AI Color Intelligence: statistik adegan + rekomendasi adaptif
 * konservatif. Semua adegan sintetis deterministik (tanpa Random),
 * pipeline manual tidak disentuh — yang diuji hanya lapisan saran.
 */
class V150ColorTests {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Adegan w x h dari fungsi piksel deterministik. */
    private fun scene(w: Int = 64, h: Int = 64, px: (Int, Int) -> Int): IntArray =
        IntArray(w * h) { i -> px(i % w, i / w) }

    /** Variasi deterministik -amp..+amp agar adegan tidak warna solid. */
    private fun vary(x: Int, y: Int, amp: Int): Int = ((x * 7 + y * 13) % (2 * amp + 1)) - amp

    private fun darkScene() = scene { x, y ->
        val v = vary(x, y, 14)
        when ((x + y) % 3) {
            0 -> argb(52 + v, 44 + v, 40 + v)
            1 -> argb(44 + v, 50 + v, 46 + v)
            else -> argb(48 + v, 42 + v, 54 + v)
        }
    }

    private fun balancedScene() = scene { x, y ->
        val v = vary(x, y, 26)
        when ((x / 8 + y / 8) % 4) {
            0 -> argb(128 + v, 118 + v, 108 + v)
            1 -> argb(104 + v, 128 + v, 112 + v)
            2 -> argb(112 + v, 116 + v, 138 + v)
            else -> argb(140 + v, 126 + v, 104 + v)
        }
    }

    // --- Analyzer ----------------------------------------------------

    @Test fun analyzerMeasuresMeanPercentilesAndClipping() {
        val half = scene { x, _ -> if (x < 32) argb(0, 0, 0) else argb(255, 255, 255) }
        val s = SceneAnalyzer.analyze(half, 64, 64)
        assertEquals(4096, s.sampleCount)
        assertEquals(0.5f, s.meanLuminance, 0.01f)
        assertEquals(0.5f, s.blackClippingRatio, 0.01f)
        assertEquals(0.5f, s.whiteClippingRatio, 0.01f)
        assertEquals(0.5f, s.shadowRatio, 0.01f)
        assertEquals(0.5f, s.highlightRatio, 0.01f)
        assertTrue(s.rmsContrast > 0.45f)
        assertTrue(s.luminanceP05 < 0.05f && s.luminanceP95 > 0.95f)
        assertTrue(s.dynamicRange > 0.9f)
        assertEquals(0f, s.meanSaturation, 0.01f)
    }

    @Test fun analyzerGradientPercentiles() {
        val grad = IntArray(256 * 16) { i ->
            val v = i % 256; argb(v, v, v)
        }
        val s = SceneAnalyzer.analyze(grad, 256, 16)
        assertEquals(0.5f, s.meanLuminance, 0.02f)
        assertEquals(0.05f, s.luminanceP05, 0.03f)
        assertEquals(0.50f, s.luminanceP50, 0.03f)
        assertEquals(0.95f, s.luminanceP95, 0.03f)
        assertTrue(s.luminanceP10 < s.luminanceP50 && s.luminanceP50 < s.luminanceP90)
    }

    @Test fun analyzerRgbMatchesArgbAndHandlesScaleAndNaN() {
        val pixels = balancedScene()
        val rgb = FloatArray(pixels.size * 3)
        val rgb255 = FloatArray(pixels.size * 3)
        pixels.forEachIndexed { i, c ->
            rgb[i * 3] = ((c shr 16) and 0xFF) / 255f
            rgb[i * 3 + 1] = ((c shr 8) and 0xFF) / 255f
            rgb[i * 3 + 2] = (c and 0xFF) / 255f
            rgb255[i * 3] = ((c shr 16) and 0xFF).toFloat()
            rgb255[i * 3 + 1] = ((c shr 8) and 0xFF).toFloat()
            rgb255[i * 3 + 2] = (c and 0xFF).toFloat()
        }
        val a = SceneAnalyzer.analyze(pixels, 64, 64)
        val b = SceneAnalyzer.analyzeRgb(rgb, 64, 64)
        val c = SceneAnalyzer.analyzeRgb(rgb255, 64, 64)
        assertEquals(a.meanLuminance, b.meanLuminance, 0.001f)
        assertEquals(a.meanSaturation, b.meanSaturation, 0.001f)
        assertEquals(a.meanLuminance, c.meanLuminance, 0.001f)
        // NaN dilewati, bukan meracuni statistik.
        val withNaN = floatArrayOf(Float.NaN, 0f, 0f, 0.5f, 0.5f, 0.5f)
        val d = SceneAnalyzer.analyzeRgb(withNaN, 2, 1)
        assertEquals(1, d.sampleCount)
        assertEquals(0.5f, d.meanLuminance, 0.01f)
    }

    @Test fun skinHeuristicAcceptsVariedTonesRejectsSaturatedColors() {
        assertTrue(SceneAnalyzer.isSkinTone(198 / 255f, 140 / 255f, 110 / 255f))
        assertTrue(SceneAnalyzer.isSkinTone(240 / 255f, 200 / 255f, 180 / 255f))
        assertTrue(SceneAnalyzer.isSkinTone(110 / 255f, 72 / 255f, 50 / 255f))
        assertFalse(SceneAnalyzer.isSkinTone(1f, 0.5f, 0f))          // oranye jenuh
        assertFalse(SceneAnalyzer.isSkinTone(0.2f, 0.8f, 0.2f))      // hijau
        assertFalse(SceneAnalyzer.isSkinTone(0.5f, 0.5f, 0.5f))      // abu netral
        assertFalse(SceneAnalyzer.isSkinTone(0.3f, 0.4f, 0.9f))      // biru
    }

    @Test fun kelvinEstimateNeutralAboveWarm() {
        val gray = SceneAnalyzer.analyze(scene { x, y ->
            val v = 128 + vary(x, y, 20); argb(v, v, v)
        })
        val warm = SceneAnalyzer.analyze(scene { x, y ->
            val v = vary(x, y, 16); argb(196 + v, 152 + v, 108 + v)
        })
        val grayK = gray.estimatedColorTemperatureK
        val warmK = warm.estimatedColorTemperatureK
        assertNotNull(grayK); assertNotNull(warmK)
        assertTrue(grayK!! in 5200..7800)
        assertTrue(warmK!! < grayK)
        assertTrue(warm.temperatureCast > 0.15f)
    }

    // --- Rekomendasi per kondisi --------------------------------------

    @Test fun darkPhotoGetsBoundedExposureLift() {
        val rec = ColorIntelligenceEngine.recommend(darkScene(), 64, 64)
        assertTrue(SceneCharacteristic.UNDEREXPOSED in rec.characteristics)
        assertEquals(ColorStrategy.BRIGHTEN_GENTLY, rec.strategy)
        assertTrue(rec.params.exposureEv in 0.25f..0.70f)
        assertTrue(rec.confidence > 0.5f)
        assertTrue(rec.explanationId.isNotBlank())
    }

    @Test fun brightClippingPhotoProtectsHighlights() {
        val bright = scene { x, y ->
            if ((x + y) % 2 == 0) argb(255, 255, 255)
            else { val v = 208 + vary(x, y, 10); argb(v, v - 4, v - 10) }
        }
        val rec = ColorIntelligenceEngine.recommend(bright, 64, 64)
        assertTrue(rec.stats.whiteClippingRatio > 0.4f)
        assertTrue(SceneCharacteristic.HIGHLIGHT_CLIPPING in rec.characteristics)
        assertTrue(rec.params.exposureEv < 0f)
        assertTrue(rec.params.highlightRecovery > 0.5f)
        assertTrue(rec.params.curveDelta <= 0.02f)
    }

    @Test fun darkPhotoWithClippedWindowDoesNotPushExposure() {
        // Gelap secara mean, tapi 20% jendela jebol: EV harus ditahan,
        // bayangan diangkat lewat recovery, bukan eksposur global.
        val mixed = scene { x, y ->
            if (x < 13) argb(255, 255, 255)
            else { val v = vary(x, y, 10); argb(46 + v, 42 + v, 40 + v) }
        }
        val rec = ColorIntelligenceEngine.recommend(mixed, 64, 64)
        assertTrue(rec.stats.whiteClippingRatio > 0.15f)
        assertTrue(rec.params.exposureEv <= 0.15f)
        assertTrue(rec.params.highlightRecovery > 0.3f)
    }

    @Test fun warmCastGetsPartialCoolingCorrection() {
        val warm = scene { x, y ->
            val v = vary(x, y, 18)
            if ((x / 8 + y / 8) % 2 == 0) argb(222 + v, 124 + v, 62 + v)
            else argb(168 + v, 156 + v, 144 + v)
        }
        val rec = ColorIntelligenceEngine.recommend(warm, 64, 64)
        assertTrue(SceneCharacteristic.WARM_CAST in rec.characteristics)
        assertTrue(rec.params.temperatureShift < 0f) // dinginkan
        assertTrue(rec.params.whiteBalanceStrength in 0.03f..0.60f) // parsial, bukan penuh
        // Pemetaan ke EnhanceParams: merah turun, biru naik.
        val applied = rec.params.applyTo(neutralBase(), rec.stats)
        assertTrue(applied.redGain < 1f)
        assertTrue(applied.blueGain > 1f)
    }

    @Test fun coolCastGetsWarmingCorrection() {
        val cool = scene { x, y ->
            val v = vary(x, y, 18)
            if ((x / 8 + y / 8) % 2 == 0) argb(72 + v, 118 + v, 196 + v)
            else argb(150 + v, 156 + v, 166 + v)
        }
        val rec = ColorIntelligenceEngine.recommend(cool, 64, 64)
        assertTrue(SceneCharacteristic.COOL_CAST in rec.characteristics)
        assertTrue(rec.params.temperatureShift > 0f)
        val applied = rec.params.applyTo(neutralBase(), rec.stats)
        assertTrue(applied.redGain > 1f)
        assertTrue(applied.blueGain < 1f)
    }

    @Test fun flatPhotoGetsAdaptiveContrast() {
        val flat = scene { x, y ->
            val v = vary(x, y, 9)
            when ((x + y) % 3) {
                0 -> argb(142 + v, 130 + v, 120 + v)
                1 -> argb(128 + v, 138 + v, 128 + v)
                else -> argb(126 + v, 130 + v, 144 + v)
            }
        }
        val rec = ColorIntelligenceEngine.recommend(flat, 64, 64)
        assertTrue(SceneCharacteristic.LOW_CONTRAST_FLAT in rec.characteristics)
        assertTrue(rec.params.contrast > 0f)
        assertTrue(rec.params.curveDelta > 0.05f)
    }

    @Test fun weakColorGetsSelectiveVibranceFirst() {
        val dull = scene { x, y ->
            val v = vary(x, y, 30)
            when ((x / 8 + y / 8) % 3) {
                0 -> argb(146 + v, 132 + v, 122 + v)
                1 -> argb(126 + v, 140 + v, 128 + v)
                else -> argb(124 + v, 130 + v, 146 + v)
            }
        }
        val rec = ColorIntelligenceEngine.recommend(dull, 64, 64)
        assertTrue(rec.stats.meanSaturation < 0.30f)
        assertTrue(rec.params.vibranceDelta > 0.08f)
        // Vibrance selektif didahulukan atas saturasi global.
        assertTrue(rec.params.vibranceDelta > rec.params.saturationGain - 1f)
    }

    @Test fun oversaturatedPhotoGetsSaturationReduced() {
        val vivid = scene { x, y ->
            when ((x / 8 + y / 8) % 4) {
                0 -> argb(246, 42, 42)
                1 -> argb(42, 214, 64)
                2 -> argb(48, 84, 246)
                else -> argb(246, 196, 24)
            }
        }
        val rec = ColorIntelligenceEngine.recommend(vivid, 64, 64)
        assertTrue(SceneCharacteristic.OVERSATURATED in rec.characteristics)
        assertEquals(ColorStrategy.TAME_SATURATION, rec.strategy)
        assertTrue(rec.params.saturationGain < 0.92f)
        assertTrue(rec.params.vibranceDelta < 0f)
        assertEquals(EnhancePreset.NATURAL, rec.suggestedPreset)
    }

    @Test fun skinHeavyPhotoLimitsSaturationAndTemperature() {
        val portrait = scene { x, y ->
            val v = vary(x, y, 10)
            when {
                x >= 48 -> argb(96 + v, 104 + v, 112 + v) // latar netral
                (x + y) % 3 == 0 -> argb(198 + v, 140 + v, 110 + v)
                (x + y) % 3 == 1 -> argb(220 + v, 165 + v, 130 + v)
                else -> argb(172 + v, 122 + v, 96 + v)
            }
        }
        val rec = ColorIntelligenceEngine.recommend(portrait, 64, 64)
        assertTrue(rec.stats.skinToneRatio > 0.4f)
        assertTrue(SceneCharacteristic.SKIN_TONES_PRESENT in rec.characteristics)
        assertTrue(rec.params.skinProtection > 0.5f)
        assertTrue(rec.params.saturationGain <= 1.06f)
        assertTrue(rec.params.vibranceDelta <= 0.12f)
        assertTrue(abs(rec.params.temperatureShift) <= 0.35f)
        assertTrue(rec.params.whiteBalanceStrength <= 0.35f)
        assertEquals(EnhancePreset.NATURAL, rec.suggestedPreset)
    }

    @Test fun balancedPhotoStaysNearNeutralWithShortExplanation() {
        val rec = ColorIntelligenceEngine.recommend(balancedScene(), 64, 64)
        assertTrue(abs(rec.params.exposureEv) <= 0.20f)
        assertTrue(rec.confidence > 0.6f)
        assertTrue(rec.suggestedIntensity in 0.30f..0.85f)
        // Penjelasan 1-2 kalimat pendek.
        assertTrue(rec.explanationId.count { it == '.' } in 1..2)
        assertTrue(rec.explanationId.length < 180)
    }

    // --- Sampel ragu / ekstrem / clamp --------------------------------

    @Test fun emptyAndTinySamplesStayNeutralLowConfidence() {
        val empty = ColorIntelligenceEngine.recommend(IntArray(0))
        assertEquals(0, empty.stats.sampleCount)
        assertTrue(empty.confidence <= 0.15f)
        assertEquals(0f, empty.params.exposureEv, 0.001f)
        assertEquals(1f, empty.params.saturationGain, 0.001f)
        assertTrue(SceneCharacteristic.INSUFFICIENT_DATA in empty.characteristics)
        assertEquals(ColorStrategy.NEUTRAL_SAFE, empty.strategy)

        val tiny = ColorIntelligenceEngine.recommend(
            intArrayOf(argb(20, 18, 16), argb(24, 22, 20), argb(18, 20, 22), argb(22, 20, 18)))
        assertTrue(tiny.confidence <= 0.15f)
        assertEquals(0f, tiny.params.exposureEv, 0.001f)

        val emptyRgb = ColorIntelligenceEngine.recommendRgb(FloatArray(0))
        assertTrue(emptyRgb.confidence <= 0.15f)
    }

    @Test fun smallSampleIsDampenedVersusLargeSameScene() {
        val large = ColorIntelligenceEngine.recommend(darkScene(), 64, 64)
        val smallPixels = darkScene().copyOf(100)
        val small = ColorIntelligenceEngine.recommend(smallPixels, 10, 10)
        assertTrue(small.confidence < large.confidence)
        assertTrue(abs(small.params.exposureEv) < abs(large.params.exposureEv))
    }

    @Test fun extremeSolidScenesAreLowConfidenceAndNearNeutral() {
        for (px in listOf(argb(255, 255, 255), argb(0, 0, 0), argb(255, 0, 0))) {
            val rec = ColorIntelligenceEngine.recommend(scene { _, _ -> px }, 64, 64)
            assertTrue("confidence ${rec.confidence}", rec.confidence <= 0.35f)
            assertTrue(abs(rec.params.exposureEv) <= 0.30f)
            assertParamsInSafeRange(rec.params)
        }
    }

    @Test fun clampedForcesSafeRangeAndNeutralizesNaN() {
        val wild = AdaptiveColorParams(
            exposureEv = 5f, whiteBalanceStrength = 2f, temperatureShift = -3f,
            tintShift = 2f, contrast = 1f, saturationGain = 4f,
            vibranceDelta = 2f, curveDelta = 1f, highlightRecovery = 3f,
            shadowRecovery = -1f, skinProtection = 2f, suggestedIntensity = 2f,
        ).clamped()
        assertParamsInSafeRange(wild)
        assertEquals(0.70f, wild.exposureEv, 0.001f)
        assertEquals(0.65f, wild.whiteBalanceStrength, 0.001f)

        val nan = AdaptiveColorParams(
            exposureEv = Float.NaN, saturationGain = Float.NaN,
            suggestedIntensity = Float.POSITIVE_INFINITY,
        ).clamped()
        assertEquals(0f, nan.exposureEv, 0.001f)
        assertEquals(1f, nan.saturationGain, 0.001f)
        assertTrue(nan.suggestedIntensity in 0.30f..0.85f)
    }

    @Test fun applyToClampsAndPreservesUnrelatedManualFields() {
        val base = neutralBase().copy(
            sharpenAmount = 0.7f, denoiseStrength = 0.4f, straightenDeg = 2.5f,
            vignetteAmount = 0.3f, splitToneAmount = 0.5f, summary = "manual",
        )
        val wild = AdaptiveColorParams(
            exposureEv = 0.7f, contrast = 0.18f, saturationGain = 1.3f,
            vibranceDelta = 0.35f, curveDelta = 0.22f, shadowRecovery = 1f,
            whiteBalanceStrength = 0.65f, temperatureShift = 0.6f,
        )
        val stats = SceneAnalyzer.analyze(darkScene(), 64, 64)
        val out = wild.applyTo(base, stats)
        assertTrue(out.exposureGain in 0.55f..1.75f)
        assertTrue(out.contrastGain in 0.85f..1.20f)
        assertTrue(out.saturationGain in 0f..1.60f)
        assertTrue(out.vibranceAmount in 0f..0.65f)
        assertTrue(out.curveAmount in 0f..0.62f)
        assertTrue(out.claheClip in 0f..3.5f)
        assertTrue(out.redGain in 0.75f..1.30f)
        assertTrue(out.blueGain in 0.75f..1.30f)
        // Field manual di luar warna tidak disentuh rekomendasi.
        assertEquals(0.7f, out.sharpenAmount, 0.001f)
        assertEquals(0.4f, out.denoiseStrength, 0.001f)
        assertEquals(2.5f, out.straightenDeg, 0.001f)
        assertEquals(0.3f, out.vignetteAmount, 0.001f)
        assertEquals(0.5f, out.splitToneAmount, 0.001f)
        assertEquals("manual", out.summary)
        // scale 0 = basis apa adanya.
        assertEquals(base, wild.applyTo(base, stats, scale = 0f))
    }

    @Test fun toEnhanceParamsMonoAndStandaloneHonesty() {
        val mono = AdaptiveColorParams(suggestedPreset = EnhancePreset.MONO)
            .toEnhanceParams(summary = "mono")
        assertEquals(0f, mono.saturationGain, 0.001f)
        assertEquals(0f, mono.vibranceAmount, 0.001f)
        // Statistik warna tidak mengukur tajam/noise/horizon: tetap 0.
        assertEquals(0f, mono.sharpenAmount, 0.001f)
        assertEquals(0f, mono.denoiseStrength, 0.001f)
        assertEquals(0f, mono.straightenDeg, 0.001f)
    }

    @Test fun recommendationIsDeterministic() {
        val pixels = balancedScene()
        val first = ColorIntelligenceEngine.recommend(pixels, 64, 64)
        val second = ColorIntelligenceEngine.recommend(pixels.copyOf(), 64, 64)
        assertEquals(first, second)
        assertEquals(
            SceneAnalyzer.analyze(pixels, 64, 64),
            SceneAnalyzer.analyze(pixels, 64, 64),
        )
    }

    @Test fun everySceneStaysInSafeRange() {
        val scenes = listOf(
            darkScene(), balancedScene(),
            scene { _, _ -> argb(255, 255, 255) },
            scene { x, y -> argb(x * 4, y * 4, (x + y) * 2) },
            scene { x, _ -> if (x < 32) argb(10, 10, 12) else argb(250, 248, 246) },
        )
        for (s in scenes) {
            val rec = ColorIntelligenceEngine.recommend(s, 64, 64)
            assertParamsInSafeRange(rec.params)
            assertTrue(rec.confidence in 0f..1f)
            assertTrue(rec.explanationId.isNotBlank())
        }
    }

    private fun assertParamsInSafeRange(p: AdaptiveColorParams) {
        assertTrue(p.exposureEv in -0.60f..0.70f)
        assertTrue(p.whiteBalanceStrength in 0f..0.65f)
        assertTrue(p.temperatureShift in -0.60f..0.60f)
        assertTrue(p.tintShift in -0.35f..0.35f)
        assertTrue(p.contrast in -0.15f..0.18f)
        assertTrue(p.saturationGain in 0.75f..1.30f)
        assertTrue(p.vibranceDelta in -0.20f..0.35f)
        assertTrue(p.curveDelta in -0.15f..0.22f)
        assertTrue(p.highlightRecovery in 0f..1f)
        assertTrue(p.shadowRecovery in 0f..1f)
        assertTrue(p.skinProtection in 0f..1f)
        assertTrue(p.suggestedIntensity in 0.30f..0.85f)
    }

    private fun neutralBase() = EnhanceParams(
        exposureGain = 1f, contrastGain = 1f, claheClip = 0f,
        saturationGain = 1f, redGain = 1f, greenGain = 1f, blueGain = 1f,
        sharpenAmount = 0f, denoiseStrength = 0f, straightenDeg = 0f,
        summary = "",
    )
}

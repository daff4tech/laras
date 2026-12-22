package com.df4tech.frameai

import com.df4tech.frameai.core.advanced.*
import com.df4tech.frameai.core.composition.CropEngine
import com.df4tech.frameai.core.enhance.EnhancePlanner
import com.df4tech.frameai.domain.*
import org.junit.Assert.*
import org.junit.Test

class V13Tests {
    private fun features(brightness: Float = 0.45f, colorfulness: Float = 0.5f) = SceneFeatures(
        brightness = brightness, contrast = 0.35f, edgeDensity = 0.3f, sharpness = 0.6f,
        colorfulness = colorfulness, horizonY = 0.4f, horizonTiltDeg = 1.5f,
        leftMass = 0.5f, topMass = 0.45f, foregroundRatio = 0.3f, source = "test")

    @Test fun presetsReshapeMeasuredParams() {
        val f = features()
        val base = EnhancePlanner.plan(f, 1f)
        val mono = PresetPlanner.apply(base, EnhancePreset.MONO, f, 1f)
        assertEquals(0f, mono.saturationGain, 0.001f)
        assertTrue(mono.vignetteAmount > 0f)
        val vivid = PresetPlanner.apply(base, EnhancePreset.VIVID, f, 1f)
        assertTrue(vivid.saturationGain > base.saturationGain)
        val cine = PresetPlanner.apply(base, EnhancePreset.CINEMATIC, f, 1f)
        assertTrue(cine.saturationGain < base.saturationGain)
        assertTrue(cine.contrastGain > base.contrastGain)
        assertTrue(cine.vignetteAmount > mono.vignetteAmount)
        // Intensity 0 = neutral for every preset.
        for (preset in EnhancePreset.entries) {
            val zero = PresetPlanner.apply(EnhancePlanner.plan(f, 0f), preset, f, 0f)
            assertEquals(1f, zero.saturationGain, 0.001f)
            assertEquals(0f, zero.vignetteAmount, 0.001f)
        }
    }

    @Test fun platformSafeAreaGeometry() {
        val crop = NormRect(0.2f, 0f, 0.8f, 1f) // 9:16-ish inside portrait
        val centerSubject = NormRect(0.4f, 0.4f, 0.6f, 0.6f)
        assertFalse(PlatformSafeArea.subjectInUnsafeZone(PlatformPreset.TIKTOK, crop, centerSubject))
        val bottomSubject = NormRect(0.4f, 0.85f, 0.6f, 0.98f)
        assertTrue(PlatformSafeArea.subjectInUnsafeZone(PlatformPreset.TIKTOK, crop, bottomSubject))
        val rightSubject = NormRect(0.68f, 0.4f, 0.79f, 0.6f)
        assertTrue(PlatformSafeArea.subjectInUnsafeZone(PlatformPreset.REELS, crop, rightSubject))
        assertFalse(PlatformSafeArea.subjectInUnsafeZone(PlatformPreset.NONE, crop, bottomSubject))
        assertEquals(AspectChoice.RATIO_9_16, PlatformPreset.TIKTOK.aspect)
        assertEquals(AspectChoice.RATIO_4_5, PlatformPreset.FEED_IG.aspect)
        // 9:16 crop generation keeps exact aspect.
        val subj = DetectedSubject(NormRect(0.4f, 0.35f, 0.6f, 0.65f), "person", 0.9f)
        CropEngine.generate(subj, features(), 0.75f, AspectChoice.RATIO_9_16).forEach {
            assertTrue(CropEngine.aspectError(it.crop, 3000, 4000, AspectChoice.RATIO_9_16) < 0.02f)
        }
    }

    @Test fun learningPrioritizesAndResets() {
        var counts = emptyMap<String, Int>()
        repeat(3) { counts = LearningLogic.record(counts, "style:CINEMATIC") }
        counts = LearningLogic.record(counts, "style:BALANCED")
        assertEquals(CandidateStyle.CINEMATIC, LearningLogic.recommendedStyle(counts))
        val ordered = LearningLogic.prioritize(CandidateStyle.entries.toList(), counts) { "style:" + it.name }
        assertEquals(CandidateStyle.CINEMATIC, ordered.first())
        assertEquals(counts, LearningLogic.parse(LearningLogic.serialize(counts)))
        assertNull(LearningLogic.recommendedStyle(emptyMap()))
        assertTrue(LearningLogic.parse("").isEmpty())
        assertTrue(LearningLogic.parse("rusak;;x=abc").isEmpty())
    }

    @Test fun thermalPolicyAdapts() {
        assertEquals(1200, ThermalLogic.policy(0, false).previewMaxDim)
        assertEquals(900, ThermalLogic.policy(2, false).previewMaxDim)
        assertEquals(640, ThermalLogic.policy(3, false).previewMaxDim)
        assertFalse(ThermalLogic.policy(4, false).heavyAllowed)
        assertEquals(640, ThermalLogic.policy(0, true).previewMaxDim) // battery saver
        assertTrue(ThermalLogic.policy(-1, false).analysisIntervalMs <= 200)
    }

    @Test fun mergeMathNightAndHdr() {
        val dark = intArrayOf(0xFF0A0A0A.toInt(), 0xFF646464.toInt())
        val bright = intArrayOf(0xFFC8C8C8.toInt(), 0xFFFAFAFA.toInt()) // 2nd clipped
        val night = MergeMath.mergeArgb(listOf(dark, bright), hdr = false)
        assertNotNull(night)
        val px0 = night?.get(0) ?: 0
        assertTrue(((px0 shr 16) and 0xFF) in 100..115) // average of 10 and 200
        val px1 = night?.get(1) ?: 0
        // Clipped frame down-weighted: result closer to 100 than to 250.
        assertTrue(((px1 shr 16) and 0xFF) < 160)
        val hdr = MergeMath.mergeArgb(listOf(dark, bright), hdr = true)
        assertNotNull(hdr)
        assertNull(MergeMath.mergeArgb(emptyList(), hdr = false))
        assertNull(MergeMath.mergeArgb(listOf(intArrayOf(1), intArrayOf(1, 2)), hdr = true))
        assertTrue(MergeMath.exposureWeight(0.5f) > MergeMath.exposureWeight(0.95f))
        val union = MergeMath.unionRects(listOf(
            NormRect(0.1f, 0.2f, 0.3f, 0.4f), NormRect(0.5f, 0.1f, 0.9f, 0.8f)))
        assertEquals(NormRect(0.1f, 0.1f, 0.9f, 0.8f), union)
    }

    @Test fun benchmarkCoreMath() {
        val f = features()
        val subj = DetectedSubject(NormRect(0.4f, 0.35f, 0.6f, 0.65f), "person", 0.9f)
        val t0 = System.nanoTime()
        repeat(1000) { CropEngine.generate(subj, f, 0.75f, AspectChoice.RATIO_9_16) }
        val cropMs = (System.nanoTime() - t0) / 1_000_000
        val frames = List(6) { IntArray(320 * 240) { 0xFF808080.toInt() } }
        val t1 = System.nanoTime()
        repeat(20) { MergeMath.mergeArgb(frames, hdr = true) }
        val mergeMs = (System.nanoTime() - t1) / 1_000_000
        println("BENCH cropGenerate x1000 = ${cropMs}ms; mergeArgb 6x320x240 x20 = ${mergeMs}ms")
        assertTrue(cropMs < 5000)
        assertTrue(mergeMs < 5000)
    }
}

class ModelCatalogTests {
    @Test fun modelCatalogLicensesAndSizes() {
        val all = com.df4tech.frameai.data.ModelCatalog.all
        assertEquals(5, all.size)
        assertTrue(all.all { it.license.isNotBlank() && it.officialPage.startsWith("https://github.com/") })
        assertEquals(5, all.first { it.id == "realesrgan-x4v3" }.approxSizeMb)
        assertEquals(208, all.first { it.id == "lama" }.approxSizeMb)
        assertEquals(123, all.first { it.id == "ddcolor-tiny" }.approxSizeMb)
        assertTrue(all.none { it.bundled }) // models download one-tap; runtime is bundled
    }

    @Test fun modelCatalogOneTapDownloadPins() {
        // v1.3.1: setup pre-configured — every model must carry a pinned
        // https direct URL, 64-hex SHA-256, and exact positive byte size
        // so the user only taps Unduh (verified vs HF metadata 2026-12-22).
        val all = com.df4tech.frameai.data.ModelCatalog.all
        val shaRe = Regex("^[0-9a-f]{64}$")
        for (m in all) {
            assertTrue(m.id, m.downloadUrl.startsWith("https://huggingface.co/"))
            assertTrue(m.id, m.downloadUrl.endsWith(".onnx"))
            assertTrue(m.id, shaRe.matches(m.sha256))
            assertTrue(m.id, m.sizeBytes > 0)
            assertTrue(m.id, m.sourceRepo.isNotBlank())
            assertEquals(m.id, m.approxSizeMb,
                Math.round(m.sizeBytes / 1_000_000.0).toInt())
        }
        assertEquals(4_866_428L, all.first { it.id == "realesrgan-x4v3" }.sizeBytes)
        assertEquals(208_044_816L, all.first { it.id == "lama" }.sizeBytes)
        assertEquals(500_737_264L, com.df4tech.frameai.data.ModelCatalog.totalBytes)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.downloadUrl }.toSet().size)
    }
}

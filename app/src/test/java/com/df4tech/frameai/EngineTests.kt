package com.df4tech.frameai

import com.df4tech.frameai.core.camera.FrameConverter
import com.df4tech.frameai.core.composition.AestheticScoringEngine
import com.df4tech.frameai.core.composition.CropEngine
import com.df4tech.frameai.core.enhance.EnhanceEngine
import com.df4tech.frameai.core.enhance.EnhancePlanner
import com.df4tech.frameai.core.storage.PhotoStore
import com.df4tech.frameai.domain.*
import org.junit.Assert.*
import org.junit.Test

class EngineTests {
    private fun features(
        horizon: Float? = 0.4f, brightness: Float = 0.45f, contrast: Float = 0.35f,
        sharpness: Float = 0.6f, colorfulness: Float = 0.5f,
        r: Float = 0.45f, g: Float = 0.45f, b: Float = 0.45f,
    ) = SceneFeatures(
        brightness = brightness, contrast = contrast, edgeDensity = 0.3f,
        sharpness = sharpness, colorfulness = colorfulness,
        horizonY = horizon, horizonTiltDeg = horizon?.let { 1.5f },
        leftMass = 0.62f, topMass = 0.45f, foregroundRatio = 0.3f, source = "test",
        redMean = r, greenMean = g, blueMean = b)
    private fun subject(cx: Float = 0.35f, cy: Float = 0.5f, conf: Float = 0.9f) =
        DetectedSubject(NormRect(cx - 0.1f, cy - 0.15f, cx + 0.1f, cy + 0.15f), "person", conf)

    @Test fun scoringRangeAndMissingRedistribution() {
        val full = AestheticScoringEngine.weights.map { (n, w) -> MetricScore(n, 0.8f, w, 1f) }
        assertEquals(80f, AestheticScoringEngine.score(full), 0.5f)
        val missing = full.map { if (it.name == "horizon") it.copy(value = null) else it }
        assertEquals(80f, AestheticScoringEngine.score(missing), 0.5f)
        assertEquals(0f, AestheticScoringEngine.score(emptyList()), 0.01f)
    }

    @Test fun threeCropsExactAspectSubjectInside() {
        // Portrait photo 3000x4000, every offered aspect.
        for (aspect in AspectChoice.entries) {
            val cands = CropEngine.generate(subject(), features(), 0.75f, aspect)
            assertEquals(3, cands.size)
            assertEquals(CandidateStyle.entries.toSet(), cands.map { it.style }.toSet())
            cands.forEach { c ->
                assertTrue(c.crop.left >= 0f && c.crop.right <= 1f &&
                    c.crop.top >= 0f && c.crop.bottom <= 1f)
                assertTrue("aspect ${aspect.label} err",
                    CropEngine.aspectError(c.crop, 3000, 4000, aspect) < 0.02f)
                assertTrue(c.subjectFullyInside)
                assertTrue(c.crop.containsFully(subject().box, 0.01f))
                assertTrue(c.score in 0f..100f)
            }
        }
    }

    @Test fun cropsDistinctStrategies() {
        val cands = CropEngine.generate(subject(), features(), 0.75f, AspectChoice.RATIO_4_5)
        assertTrue(cands.map { it.crop.width }.distinct().size >= 2)
        assertTrue(cands.map { it.crop.left }.distinct().size >= 2)
    }

    @Test fun landscapePhotoWideAspect() {
        val cands = CropEngine.generate(subject(0.5f), features(), 16f / 9f, AspectChoice.RATIO_16_9)
        cands.forEach { c ->
            assertTrue(CropEngine.aspectError(c.crop, 4000, 2250, AspectChoice.RATIO_16_9) < 0.02f)
            assertTrue(c.crop.containsFully(subject(0.5f).box, 0.01f))
        }
    }

    @Test fun hugeSubjectHonestWarning() {
        val huge = DetectedSubject(NormRect(0.02f, 0.02f, 0.98f, 0.98f), "person", 0.9f)
        val cands = CropEngine.generate(huge, features(), 0.75f, AspectChoice.RATIO_16_9)
        // 16:9 crop of a portrait frame cannot contain a near-full-frame subject.
        assertTrue(cands.any { !it.subjectFullyInside })
        assertTrue(cands.filter { !it.subjectFullyInside }
            .all { it.explanation.contains("terpotong") })
    }

    @Test fun noSubjectLowConfidenceNotFabricated() {
        val cands = CropEngine.generate(null, features(), 0.75f, AspectChoice.RATIO_4_5)
        assertEquals(3, cands.size)
        cands.forEach {
            assertTrue(it.confidence <= 0.3f)
            assertTrue(it.explanation.contains("kepercayaan rendah"))
        }
    }

    @Test fun manualMoveAndPinchClampedAspectKept() {
        val crop = CropEngine.generate(subject(), features(), 0.75f, AspectChoice.RATIO_1_1)
            .first().crop
        val moved = CropEngine.moveCrop(crop, 5f, -5f)
        assertTrue(moved.right <= 1f && moved.top >= 0f)
        assertEquals(crop.width, moved.width, 0.001f)
        val shrunk = CropEngine.scaleCrop(crop, 0.5f, 0.75f, AspectChoice.RATIO_1_1)
        assertTrue(shrunk.width < crop.width)
        assertTrue(CropEngine.aspectError(shrunk, 3000, 4000, AspectChoice.RATIO_1_1) < 0.02f)
        val grown = CropEngine.scaleCrop(crop, 10f, 0.75f, AspectChoice.RATIO_1_1)
        assertTrue(grown.left >= 0f && grown.right <= 1f && grown.top >= 0f && grown.bottom <= 1f)
        assertTrue(CropEngine.aspectError(grown, 3000, 4000, AspectChoice.RATIO_1_1) < 0.02f)
    }

    @Test fun enhanceDarkImageBrightenedBrightImageDimmed() {
        val dark = EnhancePlanner.plan(features(brightness = 0.18f), 1f)
        assertTrue(dark.exposureGain > 1.2f)
        val bright = EnhancePlanner.plan(features(brightness = 0.85f), 1f)
        assertTrue(bright.exposureGain < 0.85f)
        val zero = EnhancePlanner.plan(features(brightness = 0.18f), 0f)
        assertEquals(1f, zero.exposureGain, 0.001f)
        assertEquals(0f, zero.sharpenAmount, 0.001f)
        assertEquals(0f, zero.claheClip, 0.001f)
    }

    @Test fun enhanceWhiteBalanceAndSaturationFromStats() {
        // Warm cast: red high, blue low -> red gain down, blue gain up.
        val warm = EnhancePlanner.plan(features(r = 0.62f, g = 0.45f, b = 0.30f), 1f)
        assertTrue(warm.redGain < 1f)
        assertTrue(warm.blueGain > 1f)
        val dull = EnhancePlanner.plan(features(colorfulness = 0.1f), 1f)
        val vivid = EnhancePlanner.plan(features(colorfulness = 0.9f), 1f)
        assertTrue(dull.saturationGain > vivid.saturationGain)
        val soft = EnhancePlanner.plan(features(sharpness = 0.1f, brightness = 0.2f), 1f)
        val sharp = EnhancePlanner.plan(features(sharpness = 0.9f, brightness = 0.5f), 1f)
        assertTrue(soft.sharpenAmount > sharp.sharpenAmount)
        assertTrue(soft.denoiseStrength > 0f)
        assertEquals(0f, sharp.denoiseStrength, 0.001f)
    }

    @Test fun straightenOnlyReliableHorizon() {
        val none = EnhancePlanner.plan(features(horizon = null), 1f)
        assertEquals(0f, none.straightenDeg, 0.001f)
        val tilted = EnhancePlanner.plan(features(horizon = 0.4f), 1f) // tilt 1.5 deg
        assertEquals(-1.5f, tilted.straightenDeg, 0.01f)
        val extreme = EnhancePlanner.plan(
            features().copy(horizonTiltDeg = 25f), 1f)
        assertEquals(0f, extreme.straightenDeg, 0.001f)
    }

    @Test fun straightenSignOpenCvOppositeAndroid() {
        // Horizon tilts +1.5 deg (down to the right): planner asks for a
        // visual counter-clockwise rotation, i.e. -1.5 in Android Matrix
        // clockwise degrees. OpenCV getRotationMatrix2D is positive =
        // counter-clockwise, so it must receive +1.5 or the tilt doubles.
        val tilted = EnhancePlanner.plan(features(horizon = 0.4f), 1f)
        assertEquals(-1.5f, tilted.straightenDeg, 0.01f)
        assertEquals(1.5, EnhanceEngine.openCvRotationAngle(tilted.straightenDeg), 0.01)
        assertEquals(-2.0, EnhanceEngine.openCvRotationAngle(2f), 0.001)
    }

    @Test fun exifOrientationAllEightIncludingFlips() {
        // android.media.ExifInterface orientation constants 1..8.
        assertEquals(0 to false, PhotoStore.orientationTransform(1))   // normal
        assertEquals(0 to true, PhotoStore.orientationTransform(2))    // flip horizontal
        assertEquals(180 to false, PhotoStore.orientationTransform(3)) // rotate 180
        assertEquals(180 to true, PhotoStore.orientationTransform(4))  // flip vertical
        assertEquals(90 to true, PhotoStore.orientationTransform(5))   // transpose
        assertEquals(90 to false, PhotoStore.orientationTransform(6))  // rotate 90
        assertEquals(270 to true, PhotoStore.orientationTransform(7))  // transverse
        assertEquals(270 to false, PhotoStore.orientationTransform(8)) // rotate 270
        assertEquals(0 to false, PhotoStore.orientationTransform(0))   // undefined
    }

    @Test fun normalizationAndProminence() {
        val s = DetectedSubject(NormRect(-0.2f, 0.1f, 1.3f, 0.9f), null, 0.9f)
        val c = s.box.clamped()
        assertTrue(c.left >= 0f && c.right <= 1f)
        assertTrue(subject().prominence() > subject(conf = 0.3f).prominence())
    }

    @Test fun packNv21RespectsStridesAndInterleavesChroma() {
        val y = byteArrayOf(10, 11, 12, 13, 0x7F, 0x7F, 20, 21, 22, 23, 0x7F, 0x7F)
        val u = byteArrayOf(100, 0x7F, 101, 0x7F, 0x7F, 0x7F)
        val v = byteArrayOf(110, 0x7F, 111, 0x7F, 0x7F, 0x7F)
        val nv21 = FrameConverter.packNv21(y, u, v, 4, 2, 6, 1, 6, 2, 6, 2)
        assertArrayEquals(
            byteArrayOf(10, 11, 12, 13, 20, 21, 22, 23, 110, 100, 111, 101), nv21)
    }

    @Test fun packNv21PlanarChroma() {
        val nv21 = FrameConverter.packNv21(
            byteArrayOf(1, 2, 3, 4), byteArrayOf(50), byteArrayOf(60),
            2, 2, 2, 1, 1, 1, 1, 1)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 60, 50), nv21)
    }
}

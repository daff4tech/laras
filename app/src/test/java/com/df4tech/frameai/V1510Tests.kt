package com.df4tech.frameai

import com.df4tech.frameai.core.perf.PerfMode
import com.df4tech.frameai.core.perf.PerfTier
import com.df4tech.frameai.core.perf.PerformanceLogic
import com.df4tech.frameai.core.perf.PerformanceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.10 profil performa adaptif (laporan tester Helio G35 RAM 4 GB). */
class V1510Tests {
    private fun gb(v: Double) = (v * 1_073_741_824.0).toLong()

    @Test fun helioG35Ram4IsRingan() {
        val p = PerformanceLogic.detect(gb(4.0), 8, false,
            "MediaTek MT6765 Helio G35")
        assertEquals(PerfTier.RINGAN, p.tier)
        assertEquals(960, p.previewWidth); assertEquals(30, p.previewFpsCap)
        assertEquals(700L, p.analysisIntervalMs)
        assertEquals(80L, p.sensorIntervalMs)
        assertEquals(500L, p.exposureSampleIntervalMs)
        assertEquals(2, p.aiThreads); assertEquals(128, p.upscaleTile)
    }

    @Test fun dimensity7300Ram8StaysTinggiUnchanged() {
        val p = PerformanceLogic.detect(gb(8.0), 8, false,
            "MediaTek Dimensity 7300 MT6878")
        assertEquals(PerfTier.TINGGI, p.tier)
        // Angka v1.5.9 persis: tanpa regresi di HP utama.
        assertEquals(1920, p.previewWidth); assertEquals(0, p.previewFpsCap)
        assertEquals(640, p.analysisWidth); assertEquals(200L, p.analysisIntervalMs)
        assertEquals(1600, p.editorSourceMaxDim)
        assertEquals(6000, p.fullResMaxDim); assertEquals(4, p.aiThreads)
        assertEquals(192, p.upscaleTile); assertEquals(896, p.upscaleMaxInput)
        assertTrue(p.previewStabilizeAllowed); assertTrue(!p.reduceAnimations)
    }

    @Test fun ram6IsStandarAndLowRamIsRingan() {
        assertEquals(PerfTier.STANDAR,
            PerformanceLogic.detect(gb(6.0), 8, false, "unknown").tier)
        assertEquals(PerfTier.RINGAN,
            PerformanceLogic.detect(gb(8.0), 8, true, "unknown").tier)
        assertEquals(PerfTier.RINGAN,
            PerformanceLogic.detect(gb(3.0), 4, false, "unknown").tier)
    }

    @Test fun manualModeOverridesAndParses() {
        val detected = PerformanceProfile.TINGGI
        assertEquals(PerfTier.TINGGI,
            PerformanceLogic.resolve(PerfMode.OTOMATIS, detected).tier)
        assertEquals(PerfTier.RINGAN,
            PerformanceLogic.resolve(PerfMode.RINGAN, detected).tier)
        assertEquals(PerfTier.STANDAR,
            PerformanceLogic.resolve(PerfMode.STANDAR, detected).tier)
        assertEquals(PerfMode.RINGAN, PerformanceLogic.parseMode("RINGAN"))
        assertEquals(PerfMode.OTOMATIS, PerformanceLogic.parseMode("aneh"))
        assertEquals(PerfMode.OTOMATIS, PerformanceLogic.parseMode(null))
    }

    @Test fun fpsCapRespectedWithFreeFloor() {
        val ranges = listOf(15 to 30, 30 to 30, 15 to 60, 30 to 60)
        assertEquals(15 to 30, PerformanceLogic.pickFpsRange(ranges, 30))
        assertEquals(15 to 45, PerformanceLogic.pickFpsRange(
            listOf(15 to 60, 30 to 60), 45))
        assertEquals(15 to 60, PerformanceLogic.pickFpsRange(ranges, 0))
    }

    @Test fun ringanWorksLessThanTinggiEverywhere() {
        val r = PerformanceProfile.RINGAN; val t = PerformanceProfile.TINGGI
        assertTrue(r.previewWidth * r.previewHeight <
            t.previewWidth * t.previewHeight)
        assertTrue(r.analysisWidth * r.analysisHeight <
            t.analysisWidth * t.analysisHeight)
        assertTrue(r.editorSourceMaxDim < t.editorSourceMaxDim)
        assertTrue(r.thumbPx < t.thumbPx)
        assertTrue(r.galleryCacheMaxKb < t.galleryCacheMaxKb)
        assertTrue(r.aiTile < t.aiTile)
        assertTrue(r.upscaleMaxInput < t.upscaleMaxInput)
        assertTrue(!r.previewStabilizeAllowed && r.reduceAnimations)
    }
}

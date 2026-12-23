package com.df4tech.frameai

import com.df4tech.frameai.ui.BottomNavGeometry
import com.df4tech.frameai.ui.IslandGeometry
import com.df4tech.frameai.ui.MorphMath
import com.df4tech.frameai.ui.MotionTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regresi v1.5.4 (uji HP user): tempo morph diperlambat, label island
 * tepat di tengah pill, bar bawah dua segmen sama lebar.
 */
class V154Tests {

    @Test fun morphTempoSlowerEnterLongerThanExit() {
        assertEquals(650, MotionTuning.MORPH_OPEN_MS)
        assertEquals(520, MotionTuning.MORPH_CLOSE_MS)
        assertTrue(MotionTuning.MORPH_OPEN_MS > MotionTuning.MORPH_CLOSE_MS)
        // Island + indikator lebih lembut dari v1.5.3 (380/420).
        assertEquals(220f, MotionTuning.ISLAND_SPRING_STIFFNESS, 0.01f)
        assertEquals(0.92f, MotionTuning.ISLAND_SPRING_DAMPING, 0.001f)
        assertTrue(MotionTuning.NAV_INDICATOR_STIFFNESS < 380f)
        assertTrue(MotionTuning.GALLERY_TAB_STIFFNESS < 420f)
        assertEquals(240, MotionTuning.ISLAND_CONTENT_IN_MS)
        assertEquals(300, MotionTuning.DESTINATION_MS)
    }

    @Test fun morphInterruptReversesWithSameVelocity() {
        // Penuh dari ujung.
        assertEquals(650, MotionTuning.morphDurationMs(true, 0f, false))
        assertEquals(520, MotionTuning.morphDurationMs(false, 1f, false))
        // Interupsi di tengah: durasi sebanding jarak tersisa.
        assertEquals(325, MotionTuning.morphDurationMs(true, 0.5f, false))
        assertEquals(260, MotionTuning.morphDurationMs(false, 0.5f, false))
        assertEquals(130, MotionTuning.morphDurationMs(false, 0.25f, false))
        // Nyaris selesai: minimum agar tidak patah, progress dijepit.
        assertEquals(90, MotionTuning.morphDurationMs(true, 0.99f, false))
        assertEquals(650, MotionTuning.morphDurationMs(true, -1f, false))
        assertEquals(90, MotionTuning.morphDurationMs(false, 0f, false))
        // Reduce-motion tidak berubah: fade singkat tetap.
        assertEquals(140, MotionTuning.morphDurationMs(true, 0f, true))
        assertEquals(140, MotionTuning.morphDurationMs(false, 0.5f, true))
    }

    @Test fun morphPhasesRecalibratedForLongerDuration() {
        // v1.5.5: fase alpha v1.5.4 (0,28→0,82) diganti koreografi
        // jendela-dulu 0,62→0,98; tempo 650/520 tetap (tes di atas).
        assertEquals(0f, MorphMath.contentAlphaOpening(0.5f), 0.001f)
        assertEquals(0f, MorphMath.contentAlphaOpening(0.62f), 0.001f)
        assertEquals(1f, MorphMath.contentAlphaOpening(0.98f), 0.001f)
        // Titik selesai memudar sebelum konten masuk (p=0,30 < konten
        // terasa), dan merenggang lebih jauh dari v1.5.3 pada p sama.
        assertEquals(0f, MorphMath.dots(0.30f).alpha, 0.001f)
        assertTrue(MorphMath.dots(0.2f).spread > 1f + 2.2f * 0.2f)
        assertTrue(MorphMath.dots(0.15f).alpha in 0f..1f)
    }

    @Test fun islandLabelCenterIsPillCenterForAnyWidth() {
        // v1.5.5: divider dihapus, semua zona 48dp simetris.
        assertEquals(48f, IslandGeometry.rightZoneDp(true, false), 0.01f)
        assertEquals(48f, IslandGeometry.rightZoneDp(false, true), 0.01f)
        assertEquals(48f, IslandGeometry.rightZoneDp(false, false), 0.01f)
        // Untuk lebar konten berapa pun pusat label = pusat pill.
        for (zone in listOf(48f)) {
            for (content in listOf(40f, 62f, 120f, 220f, 300f)) {
                val pill = IslandGeometry.pillWidthDp(content, zone)
                assertEquals(pill / 2f,
                    IslandGeometry.contentCenterDp(content, zone), 0.001f)
            }
        }
    }

    @Test fun bottomNavSegmentsEqualWidthAndIndicatorAligned() {
        assertEquals(256f, BottomNavGeometry.BAR_WIDTH_DP, 0.01f)
        // Segmen dalam: (256 - 2*8) / 2 = 120dp tiap sisi, sama besar.
        assertEquals(120f, BottomNavGeometry.segmentWidthDp(), 0.01f)
        // Pusat segmen simetris terhadap tengah bar (128dp).
        val c0 = BottomNavGeometry.segmentCenterDp(0)
        val c1 = BottomNavGeometry.segmentCenterDp(1)
        assertEquals(68f, c0, 0.01f)
        assertEquals(188f, c1, 0.01f)
        assertEquals(BottomNavGeometry.BAR_WIDTH_DP / 2f, (c0 + c1) / 2f, 0.001f)
        // Indikator: inset 4dp di dalam segmennya, pusatnya = pusat segmen.
        assertEquals(112f, BottomNavGeometry.indicatorWidthDp(), 0.01f)
        for (i in 0..1) {
            val x = BottomNavGeometry.indicatorXDp(i)
            assertEquals(BottomNavGeometry.segmentCenterDp(i),
                x + BottomNavGeometry.indicatorWidthDp() / 2f, 0.001f)
        }
        // Sama lebar juga untuk lebar bar lain (logika, bukan konstanta).
        assertEquals(100f, BottomNavGeometry.segmentWidthDp(216f, 8f, 2), 0.01f)
    }
}

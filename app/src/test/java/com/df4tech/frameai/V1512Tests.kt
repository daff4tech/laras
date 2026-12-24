package com.df4tech.frameai

import com.df4tech.frameai.core.camera.AfAeLock
import com.df4tech.frameai.core.camera.AfAeLogic
import com.df4tech.frameai.core.camera.ExposureLogic
import com.df4tech.frameai.core.camera.ZoomLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** v1.5.12 zoom pil/slider, kunci AF/AE, kompensasi EV. */
class V1512Tests {
    @Test fun zoomCapsAtTenOrDeviceMax() {
        assertEquals(10f, ZoomLogic.effectiveMax(30f), 0.001f)
        assertEquals(6f, ZoomLogic.effectiveMax(6f), 0.001f)
        assertEquals(1f, ZoomLogic.effectiveMax(0.5f), 0.001f)
        assertEquals(10f, ZoomLogic.clampZoom(99f, 30f), 0.001f)
        assertEquals(1f, ZoomLogic.clampZoom(0.2f, 30f), 0.001f)
    }

    @Test fun zoomSliderLogRoundTrip() {
        for (max in listOf(4f, 6f, 10f, 30f)) {
            for (z in listOf(1f, 1.5f, 2f, 3.5f, 5f, 10f)) {
                val clamped = ZoomLogic.clampZoom(z, max)
                val back = ZoomLogic.fractionToZoom(
                    ZoomLogic.zoomToFraction(z, max), max)
                assertEquals(clamped, back, 0.01f)
            }
        }
        // Logaritmik: tengah slider = akar geometrik 1..10.
        assertEquals(3.162f, ZoomLogic.fractionToZoom(0.5f, 10f), 0.01f)
        // 1x->2x sejauh 5x->10x di slider.
        val a = ZoomLogic.zoomToFraction(2f, 10f) -
            ZoomLogic.zoomToFraction(1f, 10f)
        val b = ZoomLogic.zoomToFraction(10f, 10f) -
            ZoomLogic.zoomToFraction(5f, 10f)
        assertEquals(a, b, 0.001f)
    }

    @Test fun zoomMarksHonestToDevice() {
        assertEquals(listOf(1f, 2f, 5f, 10f), ZoomLogic.marks(30f))
        assertEquals(listOf(1f, 2f, 5f), ZoomLogic.marks(6f))
        assertEquals(listOf(1f, 2f), ZoomLogic.marks(2f))
    }

    @Test fun zoomSmoothingNeverOvershoots() {
        var cur = 1f
        repeat(60) {
            val next = ZoomLogic.smoothStep(cur, 10f, 10f)
            assertTrue(next >= cur - 0.0001f)
            assertTrue(next <= 10f)
            cur = next
        }
        assertTrue(abs(cur - 10f) < 0.05f)
        var down = 10f
        repeat(60) {
            val next = ZoomLogic.smoothStep(down, 1f, 10f)
            assertTrue(next <= down + 0.0001f)
            assertTrue(next >= 1f)
            down = next
        }
        assertTrue(abs(down - 1f) < 0.05f)
    }

    @Test fun afAeLockHonestToSupport() {
        assertEquals(AfAeLock.AF_AE, AfAeLogic.resolve(true, true))
        assertEquals(AfAeLock.AF_ONLY, AfAeLogic.resolve(true, false))
        assertEquals(AfAeLock.AE_ONLY, AfAeLogic.resolve(false, true))
        assertEquals(AfAeLock.UNSUPPORTED, AfAeLogic.resolve(false, false))
        assertTrue(AfAeLogic.isLocked(AfAeLock.AF_AE))
        assertTrue(!AfAeLogic.isLocked(AfAeLock.OFF))
        assertTrue(!AfAeLogic.isLocked(AfAeLock.UNSUPPORTED))
    }

    @Test fun exposureIndexRoundTripAndClamp() {
        assertEquals(0, ExposureLogic.fractionToIndex(0.5f, -12, 12))
        assertEquals(12, ExposureLogic.fractionToIndex(1f, -12, 12))
        assertEquals(-12, ExposureLogic.fractionToIndex(0f, -12, 12))
        assertEquals(0, ExposureLogic.fractionToIndex(0.9f, 0, 0))
        assertEquals(0.5f, ExposureLogic.indexToFraction(0, -12, 12), 0.001f)
        assertEquals(1f, ExposureLogic.indexToFraction(99, -12, 12), 0.001f)
        assertEquals(2f, ExposureLogic.evValue(12, 1f / 6f), 0.01f)
    }
}

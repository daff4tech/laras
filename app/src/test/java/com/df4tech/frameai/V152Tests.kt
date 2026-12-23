package com.df4tech.frameai

import com.df4tech.frameai.core.advanced.AiMath
import org.junit.Assert.*
import org.junit.Test

/**
 * v1.5.2 regression tests for the reported upscale bug: progress stuck
 * at 0%, Batal doing nothing, Simpan dead afterwards. The engine
 * (OnnxUpscale) and ViewModel state resets need a device, but every
 * decision they rely on — tile plan, progress fractions, cancel vs
 * fallback, size cap, peak RAM — is pure math in AiMath and pinned
 * here so the same failure cannot return silently.
 */
class V152Tests {

    @Test fun upscalePlanCapsPortraitCrop() {
        // Typical editor crop: 4:5 from the 1600px source bitmap.
        val plan = AiMath.upscalePlan(1280, 1600)
        assertTrue(plan.capped)
        assertEquals(717, plan.inputW)
        assertEquals(896, plan.inputH)
        assertEquals(2868, plan.outputW)
        assertEquals(3584, plan.outputH)
        assertEquals(AiMath.UPSCALE_MAX_OUTPUT, plan.outputH)
        // 4 cols x 5 rows of 192px tiles stepped by 176.
        assertEquals(20, plan.tiles.size)
    }

    @Test fun upscalePlanKeepsSmallPhotoUncapped() {
        val plan = AiMath.upscalePlan(800, 600)
        assertFalse(plan.capped)
        assertEquals(800, plan.inputW)
        assertEquals(3200, plan.outputW)
        assertEquals(2400, plan.outputH)
        val tiny = AiMath.upscalePlan(100, 80)
        assertFalse(tiny.capped)
        assertEquals(1, tiny.tiles.size)
        assertEquals(400, tiny.outputW)
        assertEquals(320, tiny.outputH)
    }

    @Test fun upscalePlanNeverExceedsOutputCap() {
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 896 to 896,
            897 to 100, 1600 to 1600, 200 to 5000)) {
            val plan = AiMath.upscalePlan(w, h)
            assertTrue("$w x $h", plan.outputW <= AiMath.UPSCALE_MAX_OUTPUT)
            assertTrue("$w x $h", plan.outputH <= AiMath.UPSCALE_MAX_OUTPUT)
            assertTrue(plan.inputW <= AiMath.UPSCALE_MAX_INPUT)
            assertTrue(plan.inputH <= AiMath.UPSCALE_MAX_INPUT)
            // 4x the (possibly capped) input, never more.
            assertEquals(plan.inputW * AiMath.UPSCALE_SCALE, plan.outputW)
            assertEquals(plan.inputH * AiMath.UPSCALE_SCALE, plan.outputH)
        }
        val big = AiMath.upscalePlan(4000, 3000)
        assertTrue(big.capped)
        assertEquals(896, big.inputW)
        assertEquals(672, big.inputH)
        assertEquals(3584, big.outputW)
        assertEquals(2688, big.outputH)
    }

    @Test fun upscaleTilesCoverInputExactly() {
        val plan = AiMath.upscalePlan(1280, 1600)
        val cover = IntArray(plan.inputW * plan.inputH)
        for (t in plan.tiles) {
            assertTrue(t.width in 1..AiMath.UPSCALE_TILE)
            assertTrue(t.height in 1..AiMath.UPSCALE_TILE)
            assertTrue(t.left >= 0 && t.top >= 0)
            assertTrue(t.right <= plan.inputW && t.bottom <= plan.inputH)
            for (y in t.top until t.bottom) for (x in t.left until t.right)
                cover[y * plan.inputW + x]++
        }
        // Every input pixel is processed at least once (no holes in
        // the output), and the last tiles end exactly at the edges.
        assertTrue(cover.all { it >= 1 })
        assertEquals(plan.inputW, plan.tiles.maxOf { it.right })
        assertEquals(plan.inputH, plan.tiles.maxOf { it.bottom })
    }

    @Test fun tileProgressIsMonotonicZeroToOne() {
        val total = AiMath.upscalePlan(1280, 1600).tiles.size
        var prev = -1f
        for (done in 0..total) {
            val p = AiMath.tileProgress(done, total)
            assertTrue(p in 0f..1f)
            assertTrue("progress must never go backwards", p >= prev)
            prev = p
        }
        assertEquals(0f, AiMath.tileProgress(0, total), 0.0001f)
        assertEquals(1f, AiMath.tileProgress(total, total), 0.0001f)
        // First finished tile already moves the bar off 0% — the exact
        // symptom reported on v1.5.1.
        assertTrue(AiMath.tileProgress(1, total) > 0f)
        assertEquals(1f, AiMath.tileProgress(0, 0), 0.0001f)
        assertEquals(1f, AiMath.tileProgress(99, total), 0.0001f)
    }

    @Test fun cancelNeverFallsBackToOpenCv() {
        // Batal while busy: cancelled, whatever the model did.
        assertEquals(AiMath.UpscaleAction.CANCELLED,
            AiMath.upscaleAction(cancelled = true, aiOk = false))
        assertEquals(AiMath.UpscaleAction.CANCELLED,
            AiMath.upscaleAction(cancelled = true, aiOk = true))
        // Only a genuine failure (or missing model) may fall back.
        assertEquals(AiMath.UpscaleAction.FALLBACK,
            AiMath.upscaleAction(cancelled = false, aiOk = false))
        assertEquals(AiMath.UpscaleAction.USE_AI,
            AiMath.upscaleAction(cancelled = false, aiOk = true))
    }

    @Test fun upscalePeakRamIsBounded() {
        // Worst case: square input at the cap -> 3584x3584 output.
        val square = AiMath.upscalePlan(896, 896)
        assertEquals(25, square.tiles.size)
        val peak = AiMath.upscalePeakBytes(square)
        assertEquals(126_337_024L, peak)
        assertTrue(peak < 135_000_000L)
        // v1.5.1 held a 12B/px float accumulator + 4B/px float weights
        // + outPixels + bitmap at up to 4096x4096, before nested-array
        // tensor copies: >400MB. The new peak must stay under a third.
        val oldPeak = 4096L * 4096 * (12 + 4 + 4 + 4)
        assertTrue(peak < oldPeak / 3)
        // Typical portrait crop is lighter still.
        val portrait = AiMath.upscalePlan(1280, 1600)
        assertEquals(102_600_192L, AiMath.upscalePeakBytes(portrait))
    }

    @Test fun smallerTilesMeanFinerCancelGranularity() {
        // One 192px tile is 44% less inference than one 256px tile, so
        // Batal/progress react roughly twice as fast per step.
        val ratio = (AiMath.UPSCALE_TILE * AiMath.UPSCALE_TILE).toFloat() /
            (256 * 256)
        assertTrue(ratio < 0.6f)
        assertEquals(192, AiMath.UPSCALE_TILE)
        assertEquals(16, AiMath.UPSCALE_OVERLAP)
    }
}

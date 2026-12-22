package com.df4tech.frameai

import com.df4tech.frameai.core.advanced.AiMath
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/**
 * v1.4.0: pure pre/post-processing for the on-device ONNX models.
 * Synthetic data only — graph contracts were validated separately
 * against the pinned model files (see TEST-REPORT-v1.4.0.md).
 */
class V140Tests {

    @Test fun padToMultipleRoundsUp() {
        assertEquals(512, AiMath.padToMultiple(512, 64))
        assertEquals(576, AiMath.padToMultiple(513, 64))
        assertEquals(64, AiMath.padToMultiple(1, 64))
        assertEquals(160, AiMath.padToMultiple(150, 16))
        assertEquals(150, AiMath.padToMultiple(150, 1))
    }

    @Test fun reflectIndexMirrorsWithoutEdgeRepeat() {
        // size 5: indices ... 3 4 | 0 1 2 3 4 | 3 2 1 0 1 ...
        assertEquals(0, AiMath.reflectIndex(0, 5))
        assertEquals(4, AiMath.reflectIndex(4, 5))
        assertEquals(3, AiMath.reflectIndex(5, 5))
        assertEquals(2, AiMath.reflectIndex(6, 5))
        assertEquals(1, AiMath.reflectIndex(-1, 5))
        assertEquals(2, AiMath.reflectIndex(-2, 5))
        assertEquals(4, AiMath.reflectIndex(-4, 5))
        assertEquals(3, AiMath.reflectIndex(-5, 5))
        assertEquals(0, AiMath.reflectIndex(-8, 5))
        assertEquals(0, AiMath.reflectIndex(7, 1))
        // Every reflected index lands inside for a padded tile.
        for (i in -70..600) assertTrue(AiMath.reflectIndex(i, 37) in 0 until 37)
    }

    @Test fun tilePlanCoversImageExactly() {
        val tiles = AiMath.tilePlan(2048, 1536, tile = 512, overlap = 64)
        assertTrue(tiles.isNotEmpty())
        // Full coverage: every pixel in at least one tile.
        val cover = IntArray(2048 * 1536)
        for (t in tiles) {
            assertTrue(t.width in 1..512 && t.height in 1..512)
            for (y in t.top until t.bottom) for (x in t.left until t.right)
                cover[y * 2048 + x]++
        }
        assertTrue(cover.all { it >= 1 })
        // Last tiles end exactly at the edges.
        assertEquals(2048, tiles.maxOf { it.right })
        assertEquals(1536, tiles.maxOf { it.bottom })
        // Small image = single tile; empty = none.
        assertEquals(1, AiMath.tilePlan(300, 200, 512, 64).size)
        assertTrue(AiMath.tilePlan(0, 200, 512, 64).isEmpty())
        // Odd size still covered, tiles clamped.
        val odd = AiMath.tilePlan(1000, 777, 512, 64)
        assertEquals(1000, odd.maxOf { it.right })
        assertEquals(777, odd.maxOf { it.bottom })
    }

    @Test fun edgeWeightRampsOnlyInOverlap() {
        assertEquals(1f, AiMath.edgeWeight(200, 512, atStart = false, atEnd = false, band = 64), 0.001f)
        assertTrue(AiMath.edgeWeight(0, 512, atStart = false, atEnd = false, band = 64) < 0.1f)
        assertTrue(AiMath.edgeWeight(511, 512, atStart = false, atEnd = false, band = 64) < 0.1f)
        // Image-edge tiles keep full weight at the outer edge.
        assertEquals(1f, AiMath.edgeWeight(0, 512, atStart = true, atEnd = false, band = 64), 0.001f)
        assertEquals(1f, AiMath.edgeWeight(511, 512, atStart = false, atEnd = true, band = 64), 0.001f)
        // Adjacent tile weights roughly complement in the overlap band.
        val a = AiMath.edgeWeight(480, 512, atStart = false, atEnd = false, band = 64)
        val b = AiMath.edgeWeight(32, 512, atStart = false, atEnd = false, band = 64)
        assertTrue(abs(a + b - 1f) < 0.1f)
    }

    @Test fun capLongSidePreservesAspect() {
        assertEquals(2048 to 1536, AiMath.capLongSide(4096, 3072, 2048))
        assertEquals(1000 to 500, AiMath.capLongSide(1000, 500, 2048))
        assertEquals(1536 to 2048, AiMath.capLongSide(3072, 4096, 2048))
    }

    @Test fun labAbConversionClamps() {
        assertEquals(128, AiMath.labAbToCv(0f))
        assertEquals(255, AiMath.labAbToCv(200f))
        assertEquals(0, AiMath.labAbToCv(-200f))
        assertEquals(160, AiMath.labAbToCv(32f))
    }

    @Test fun labRoundTripKeepsColor() {
        // Pure-math Lab: L* of white/black, and a/b=0 gray stays gray.
        assertEquals(100f, AiMath.labL(0xFFFFFFFF.toInt()), 0.5f)
        assertEquals(0f, AiMath.labL(0xFF000000.toInt()), 0.5f)
        val gray = AiMath.labToArgb(53.6f, 0f, 0f)
        val r = (gray shr 16) and 0xFF; val g = (gray shr 8) and 0xFF; val b = gray and 0xFF
        assertTrue(abs(r - g) <= 2 && abs(g - b) <= 2)
        assertTrue(r in 120..136) // L*=53.6 ~ mid gray 128
        // Warm a/b pushes red above blue (DDColor-style output).
        val warm = AiMath.labToArgb(60f, 30f, 40f)
        assertTrue(((warm shr 16) and 0xFF) > (warm and 0xFF))
        // L* preserved: re-measuring the merged pixel returns ~same L.
        assertEquals(60f, AiMath.labL(warm), 1.5f)
    }

    @Test fun resizePlaneBilinearInterpolates() {
        val src = floatArrayOf(0f, 1f, 2f, 3f) // 2x2
        val same = AiMath.resizePlaneBilinear(src, 2, 2, 2, 2)
        assertArrayEquals(src, same, 0.001f)
        val up = AiMath.resizePlaneBilinear(src, 2, 2, 4, 4)
        assertEquals(16, up.size)
        assertEquals(0f, up[0], 0.001f) // corner anchored
        assertEquals(3f, up[15], 0.001f)
        assertTrue(up[5] in 0.5f..1.5f) // interior blend
        val down = AiMath.resizePlaneBilinear(FloatArray(16) { it.toFloat() }, 4, 4, 2, 2)
        assertEquals(4, down.size)
        assertTrue(down.all { it in 0f..15f })
    }

    @Test fun strokeRasterizeAndBbox() {
        val w = 200; val h = 100
        // Horizontal stroke through the middle, radius 5% of width = 10px.
        val stroke = AiMath.Stroke(listOf(0.25f to 0.5f, 0.75f to 0.5f), 0.05f)
        val mask = AiMath.rasterizeStrokes(listOf(stroke), w, h)
        assertEquals(1f, mask[50 * w + 100], 0.001f) // center covered
        assertEquals(0f, mask[5 * w + 100], 0.001f) // far above untouched
        assertEquals(0f, mask[50 * w + 5], 0.001f) // left of stroke untouched
        val bbox = AiMath.maskBbox(mask, w, h)
        assertNotNull(bbox)
        // x from ~0.25*199-10=40 to ~0.75*199+10=159, y 50±10.
        assertTrue(bbox?.left in 35..45)
        assertTrue(bbox?.right in 155..165)
        assertTrue(bbox?.top in 38..44)
        assertTrue(bbox?.bottom in 57..63)
        // Fast drag (two far points) leaves no gap along the segment.
        val fast = AiMath.rasterizeStrokes(
            listOf(AiMath.Stroke(listOf(0.05f to 0.5f, 0.95f to 0.5f), 0.02f)), w, h)
        for (x in 20..180 step 10) assertTrue(fast[50 * w + x] > 0.5f)
        // Empty strokes -> empty mask, no bbox.
        val empty = AiMath.rasterizeStrokes(emptyList(), w, h)
        assertTrue(empty.all { it == 0f })
        assertNull(AiMath.maskBbox(empty, w, h))
    }

    @Test fun squareContextCentersAndClamps() {
        // Small central bbox -> square with margin, min side applied.
        val c = AiMath.squareContext(AiMath.IntRect(450, 450, 550, 550), 1000, 1000)
        assertEquals(c.width, c.height)
        assertTrue(c.width >= 256)
        assertTrue(c.left <= 450 && c.right >= 550)
        // Bbox at the corner clamps inside the image, still contains bbox.
        val corner = AiMath.squareContext(AiMath.IntRect(0, 0, 80, 80), 1000, 800)
        assertEquals(0, corner.left); assertEquals(0, corner.top)
        assertTrue(corner.right >= 80 && corner.bottom >= 80)
        assertTrue(corner.right <= 1000 && corner.bottom <= 800)
        // Wide bbox in a short image: height spans full image.
        val wide = AiMath.squareContext(AiMath.IntRect(100, 90, 900, 110), 1000, 200)
        assertEquals(200, wide.height)
        assertTrue(wide.left <= 100 && wide.right >= 900)
        // Huge bbox nearly full frame stays inside.
        val huge = AiMath.squareContext(AiMath.IntRect(10, 10, 990, 790), 1000, 800)
        assertTrue(huge.left >= 0 && huge.top >= 0)
        assertTrue(huge.right <= 1000 && huge.bottom <= 800)
    }

    @Test fun featherAndCompositeMask() {
        val w = 60; val h = 60
        val mask = FloatArray(w * h)
        for (y in 20..39) for (x in 20..39) mask[y * w + x] = 1f
        val feathered = AiMath.featherMask(mask, w, h, radius = 3)
        assertEquals(1f, feathered[30 * w + 30], 0.05f) // deep inside stays 1
        assertEquals(0f, feathered[0], 0.001f) // far outside stays 0
        val edge = feathered[30 * w + 18] // just outside the square
        assertTrue(edge in 0.01f..0.6f) // soft ramp, not a hard step
        // Erase compositing uses max(mask, feathered): inside the stroke
        // alpha stays 1 even for thin strokes, feather only expands out.
        val thin = FloatArray(w * h)
        for (x in 20..39) thin[30 * w + x] = 1f
        val thinFeather = AiMath.featherMask(thin, w, h, radius = 3)
        assertTrue(thinFeather[30 * w + 30] < 0.9f) // blur alone would ghost
        val alpha = FloatArray(w * h) { maxOf(thin[it], thinFeather[it]) }
        assertEquals(1f, alpha[30 * w + 30], 0.001f)
        // Composite: alpha 0 = base bit-identical, 1 = filled, 0.5 = mix.
        val base = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF646464.toInt())
        val filled = intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFC8C8C8.toInt())
        val out = AiMath.compositeMask(base, filled, floatArrayOf(0f, 1f, 0.5f))
        assertEquals(base[0], out[0])
        assertEquals(filled[1], out[1])
        assertEquals(150, (out[2] shr 16) and 0xFF) // (100+200)/2
    }

    @Test fun letterboxMappingIsExact() {
        // Portrait photo 3:4 in a square box: bars left/right.
        val fit = AiMath.letterboxFit(1000f, 1000f, 3000, 4000)
        assertEquals(750f, fit.dispW, 0.1f)
        assertEquals(1000f, fit.dispH, 0.1f)
        assertEquals(125f, fit.offX, 0.1f)
        assertEquals(0f, fit.offY, 0.1f)
        // Center of screen = center of photo.
        val (cx, cy) = AiMath.screenToNorm(500f, 500f, fit)
        assertEquals(0.5f, cx, 0.001f); assertEquals(0.5f, cy, 0.001f)
        // Photo corners map to 0/1; bar area clamps.
        assertEquals(0f, AiMath.screenToNorm(125f, 0f, fit).first, 0.001f)
        assertEquals(1f, AiMath.screenToNorm(875f, 1000f, fit).first, 0.001f)
        assertEquals(0f, AiMath.screenToNorm(10f, 500f, fit).first, 0.001f)
        // Landscape photo in portrait box: bars top/bottom.
        val fit2 = AiMath.letterboxFit(500f, 1000f, 4000, 3000)
        assertEquals(500f, fit2.dispW, 0.1f)
        assertEquals(375f, fit2.dispH, 0.1f)
        assertEquals(312.5f, fit2.offY, 0.1f)
        val (nx, ny) = AiMath.screenToNorm(250f, 500f, fit2)
        assertEquals(0.5f, nx, 0.001f); assertEquals(0.5f, ny, 0.001f)
    }

    @Test fun halfFloatRoundTrip() {
        assertEquals(0f, AiMath.halfToFloat(AiMath.floatToHalf(0f)), 0.0001f)
        assertEquals(1f, AiMath.halfToFloat(AiMath.floatToHalf(1f)), 0.001f)
        assertEquals(-2.5f, AiMath.halfToFloat(AiMath.floatToHalf(-2.5f)), 0.01f)
        assertEquals(0.1f, AiMath.halfToFloat(AiMath.floatToHalf(0.1f)), 0.001f)
        assertEquals(65504f, AiMath.halfToFloat(0x7BFF), 1f) // max half
        assertTrue(AiMath.halfToFloat(0x7C00).isInfinite())
        // Known encodings.
        assertEquals(0x3C00, AiMath.floatToHalf(1f))
        assertEquals(0x4000, AiMath.floatToHalf(2f))
        assertEquals(0xBC00, AiMath.floatToHalf(-1f))
    }

    @Test fun outputRangeDetection() {
        assertFalse(AiMath.looksLike255(FloatArray(1000) { it / 1000f }))
        assertTrue(AiMath.looksLike255(FloatArray(1000) { it * 0.25f }))
        assertFalse(AiMath.looksLike255(FloatArray(0)))
    }

    @Test fun erasePipelineSynthetic() {
        // End-to-end pure pipeline (no model): stroke -> mask -> bbox ->
        // context -> feather -> composite keeps outside bit-identical.
        val w = 320; val h = 240
        val base = IntArray(w * h) { 0xFF336699.toInt() }
        val filled = IntArray(w * h) { 0xFFCC8844.toInt() }
        val mask = AiMath.rasterizeStrokes(
            listOf(AiMath.Stroke(listOf(0.5f to 0.5f), 0.06f)), w, h)
        val bbox = AiMath.maskBbox(mask, w, h)
        assertNotNull(bbox)
        val ctx = AiMath.squareContext(bbox ?: AiMath.IntRect(0, 0, 1, 1), w, h)
        assertTrue(ctx.left <= (bbox?.left ?: 0) && ctx.right >= (bbox?.right ?: 0))
        val alpha = AiMath.featherMask(mask, w, h, radius = 3)
        val out = AiMath.compositeMask(base, filled, alpha)
        assertEquals(filled[120 * w + 160], out[120 * w + 160]) // stroke center replaced
        assertEquals(base[0], out[0]) // corner untouched, bit-identical
        assertEquals(base[w * h - 1], out[w * h - 1])
    }
}

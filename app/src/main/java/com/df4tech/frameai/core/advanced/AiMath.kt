package com.df4tech.frameai.core.advanced

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure pre/post-processing math for the on-device ONNX models (v1.4.0).
 * No Android or ONNX types: every function is JVM-unit-testable with
 * synthetic data (see V140Tests). The Android-side engine lives in
 * [OnnxModels] and calls into here.
 */
object AiMath {

    data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = (right - left).coerceAtLeast(0)
        val height get() = (bottom - top).coerceAtLeast(0)
    }

    /** Smallest size >= [size] that is a multiple of [multiple]. */
    fun padToMultiple(size: Int, multiple: Int): Int {
        if (multiple <= 1) return size
        return ((size + multiple - 1) / multiple) * multiple
    }

    /**
     * Reflect-pad index mapping (mirror without repeating the edge pixel,
     * OpenCV BORDER_REFLECT_101): index -1 -> 1, size -> size-2, etc.
     * Works for any overshoot by folding with period 2*(size-1).
     */
    fun reflectIndex(i: Int, size: Int): Int {
        if (size <= 1) return 0
        val period = 2 * (size - 1)
        var m = i % period
        if (m < 0) m += period
        return if (m < size) m else period - m
    }

    /**
     * Tile origins covering [w]x[h] with [tile]-sized tiles stepped by
     * tile-overlap; the last tile in each row/column is clamped so it
     * ends exactly at the image edge. Tiles may be smaller than [tile]
     * only when the image itself is. Returned rects are the *source*
     * region each tile reads (before reflect-padding to a multiple).
     */
    fun tilePlan(w: Int, h: Int, tile: Int, overlap: Int): List<IntRect> {
        if (w <= 0 || h <= 0 || tile <= 0) return emptyList()
        val step = (tile - overlap).coerceAtLeast(1)
        fun origins(size: Int): List<Int> {
            if (size <= tile) return listOf(0)
            val list = mutableListOf<Int>()
            var o = 0
            while (o + tile < size) { list += o; o += step }
            val last = size - tile
            if (list.lastOrNull() != last) list += last
            return list
        }
        val out = mutableListOf<IntRect>()
        for (y in origins(h)) for (x in origins(w)) {
            out += IntRect(x, y, min(x + tile, w), min(y + tile, h))
        }
        return out
    }

    /** Linear ramp across the overlap band; 1 in the tile interior. */
    fun edgeWeight(pos: Int, size: Int, atStart: Boolean, atEnd: Boolean, band: Int): Float {
        if (band <= 0) return 1f
        var w = 1f
        if (!atStart && pos < band) w = min(w, (pos + 1).toFloat() / (band + 1))
        if (!atEnd && pos >= size - band) w = min(w, (size - pos).toFloat() / (band + 1))
        return w.coerceIn(0.01f, 1f)
    }

    /** Cap the long side at [maxLong], preserving aspect; never upscales. */
    fun capLongSide(w: Int, h: Int, maxLong: Int): Pair<Int, Int> {
        val long = max(w, h)
        if (long <= maxLong || long <= 0) return w to h
        val s = maxLong.toFloat() / long
        return max(1, (w * s).roundToInt()) to max(1, (h * s).roundToInt())
    }

    /** CIE Lab a/b (roughly -128..127) -> OpenCV 8-bit Lab channel value. */
    fun labAbToCv(ab: Float): Int = (ab + 128f).roundToInt().coerceIn(0, 255)

    /** Rec.601 luma 0..1 from packed ARGB. */
    fun luma01(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }

    // ---- CIE Lab <-> sRGB (D65), pure math for DDColor compositing ----

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    private fun linearToSrgb(c: Float): Float =
        if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f

    private fun labF(t: Float): Float =
        if (t > 0.008856f) t.pow(1f / 3f) else 7.787f * t + 16f / 116f

    private fun labFInv(t: Float): Float {
        val t3 = t * t * t
        return if (t3 > 0.008856f) t3 else (t - 16f / 116f) / 7.787f
    }

    /** CIE L* (0..100) of a packed ARGB pixel. */
    fun labL(argb: Int): Float {
        val r = srgbToLinear(((argb shr 16) and 0xFF) / 255f)
        val g = srgbToLinear(((argb shr 8) and 0xFF) / 255f)
        val b = srgbToLinear((argb and 0xFF) / 255f)
        val y = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 1.0f // Yn = 1
        return 116f * labF(y) - 16f
    }

    /** Packed ARGB from CIE Lab (L 0..100, a/b CIE units), D65. */
    fun labToArgb(l: Float, a: Float, b: Float): Int {
        val fy = (l + 16f) / 116f
        val fx = fy + a / 500f
        val fz = fy - b / 200f
        val x = labFInv(fx) * 0.95047f
        val y = if (l > 7.9996f) fy * fy * fy else l / 903.3f
        val z = labFInv(fz) * 1.08883f
        val r = linearToSrgb(3.2406f * x - 1.5372f * y - 0.4986f * z)
        val g = linearToSrgb(-0.9689f * x + 1.8758f * y + 0.0415f * z)
        val bl = linearToSrgb(0.0557f * x - 0.2040f * y + 1.0570f * z)
        fun ch(c: Float) = (c * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(bl)
    }

    /** Bilinear resize of a single float plane. */
    fun resizePlaneBilinear(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        if (sw == dw && sh == dh) return src.copyOf()
        val out = FloatArray(dw * dh)
        if (sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) return out
        for (y in 0 until dh) {
            val sy = (y + 0.5f) * sh / dh - 0.5f
            val y0 = sy.toInt().coerceIn(0, sh - 1)
            val y1 = min(y0 + 1, sh - 1)
            val fy = (sy - y0).coerceIn(0f, 1f)
            for (x in 0 until dw) {
                val sx = (x + 0.5f) * sw / dw - 0.5f
                val x0 = sx.toInt().coerceIn(0, sw - 1)
                val x1 = min(x0 + 1, sw - 1)
                val fx = (sx - x0).coerceIn(0f, 1f)
                val top = src[y0 * sw + x0] * (1 - fx) + src[y0 * sw + x1] * fx
                val bot = src[y1 * sw + x0] * (1 - fx) + src[y1 * sw + x1] * fx
                out[y * dw + x] = top * (1 - fy) + bot * fy
            }
        }
        return out
    }

    // ---- Brush mask (LaMa erase) ----

    /** One brush stroke: normalized points (0..1 in photo space) + radius. */
    data class Stroke(val points: List<Pair<Float, Float>>, val radius: Float)

    /**
     * Rasterize strokes into a w*h mask (0..1, 1 = erase). Radius is
     * normalized to photo width; stamps are interpolated along segments
     * so fast drags leave no gaps. Soft edge: alpha falls off over the
     * outer 25% of the radius.
     */
    fun rasterizeStrokes(strokes: List<Stroke>, w: Int, h: Int): FloatArray {
        val mask = FloatArray(w * h)
        if (w <= 0 || h <= 0) return mask
        for (stroke in strokes) {
            if (stroke.points.isEmpty()) continue
            val rPx = (stroke.radius * w).coerceAtLeast(1f)
            fun stamp(cx: Float, cy: Float) {
                val x0 = max(0, (cx - rPx).toInt()); val x1 = min(w - 1, ceil(cx + rPx).toInt())
                val y0 = max(0, (cy - rPx).toInt()); val y1 = min(h - 1, ceil(cy + rPx).toInt())
                for (y in y0..y1) for (x in x0..x1) {
                    val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy))
                    if (d > rPx) continue
                    val a = if (d <= rPx * 0.75f) 1f
                        else 1f - (d - rPx * 0.75f) / (rPx * 0.25f)
                    val i = y * w + x
                    if (a > mask[i]) mask[i] = a.coerceIn(0f, 1f)
                }
            }
            var prev = stroke.points[0]
            stamp(prev.first * (w - 1), prev.second * (h - 1))
            for (p in stroke.points.drop(1)) {
                val ax = prev.first * (w - 1); val ay = prev.second * (h - 1)
                val bx = p.first * (w - 1); val by = p.second * (h - 1)
                val dist = sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay))
                val steps = max(1, ceil(dist / max(1f, rPx * 0.4f)).toInt())
                for (s in 1..steps) {
                    val t = s.toFloat() / steps
                    stamp(ax + (bx - ax) * t, ay + (by - ay) * t)
                }
                prev = p
            }
        }
        return mask
    }

    /** Bounding box of mask pixels above [threshold], or null if empty. */
    fun maskBbox(mask: FloatArray, w: Int, h: Int, threshold: Float = 0.05f): IntRect? {
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) {
            if (mask[y * w + x] > threshold) {
                if (x < l) l = x; if (x > r) r = x
                if (y < t) t = y; if (y > b) b = y
            }
        }
        if (r < 0) return null
        return IntRect(l, t, r + 1, b + 1)
    }

    /**
     * Square context crop around [bbox]: side = bbox long side grown by
     * [marginFrac] on each side (min [minSide]), centered on the bbox,
     * clamped inside the image. If the image is smaller than the square
     * on one axis, that axis spans the full image (rect, not square).
     */
    fun squareContext(
        bbox: IntRect, imgW: Int, imgH: Int,
        marginFrac: Float = 0.6f, minSide: Int = 256,
    ): IntRect {
        val long = max(bbox.width, bbox.height)
        var side = ceil(long * (1f + 2f * marginFrac)).toInt()
        side = max(side, minSide)
        side = min(side, max(imgW, imgH))
        val cx = (bbox.left + bbox.right) / 2
        val cy = (bbox.top + bbox.bottom) / 2
        val wSide = min(side, imgW); val hSide = min(side, imgH)
        val l = (cx - wSide / 2).coerceIn(0, imgW - wSide)
        val t = (cy - hSide / 2).coerceIn(0, imgH - hSide)
        return IntRect(l, t, l + wSide, t + hSide)
    }

    /** Box-blur feather: [passes] of separable blur with the given radius. */
    fun featherMask(mask: FloatArray, w: Int, h: Int, radius: Int, passes: Int = 2): FloatArray {
        if (radius <= 0 || w <= 0 || h <= 0) return mask.copyOf()
        var cur = mask.copyOf()
        repeat(passes) {
            val tmp = FloatArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var sum = 0f; var n = 0
                for (dx in -radius..radius) {
                    val sx = x + dx
                    if (sx in 0 until w) { sum += cur[y * w + sx]; n++ }
                }
                tmp[y * w + x] = sum / max(1, n)
            }
            val out = FloatArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var sum = 0f; var n = 0
                for (dy in -radius..radius) {
                    val sy = y + dy
                    if (sy in 0 until h) { sum += tmp[sy * w + x]; n++ }
                }
                out[y * w + x] = sum / max(1, n)
            }
            cur = out
        }
        return cur
    }

    /**
     * Composite [filled] over [base] where [alpha] (0..1, already
     * feathered) says so. Pixels with alpha 0 keep the base exactly —
     * untouched photo areas stay bit-identical.
     */
    fun compositeMask(base: IntArray, filled: IntArray, alpha: FloatArray): IntArray {
        val n = min(base.size, min(filled.size, alpha.size))
        val out = base.copyOf()
        for (i in 0 until n) {
            val a = alpha[i].coerceIn(0f, 1f)
            if (a <= 0f) continue
            if (a >= 1f) { out[i] = filled[i]; continue }
            val bp = base[i]; val fp = filled[i]
            fun mix(shift: Int): Int {
                val bv = (bp shr shift) and 0xFF
                val fv = (fp shr shift) and 0xFF
                return (bv + (fv - bv) * a).roundToInt().coerceIn(0, 255)
            }
            out[i] = (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
        }
        return out
    }

    // ---- Upscale plan (v1.5.2: progress + cancel + bounded RAM) ----

    /** Real-ESRGAN tile edge. 192 (was 256): each tile is 44% less work,
     *  so progress moves and Batal lands roughly twice as fast, for only
     *  ~5% more overlap recompute ((192/176)^2 vs (256/240)^2). */
    const val UPSCALE_TILE = 192
    const val UPSCALE_OVERLAP = 16
    const val UPSCALE_SCALE = 4
    /** Long-side cap on the upscale *input*; output is at most 3584px.
     *  Was 1024 -> 4096: the extra pixels cost ~30% more inference and
     *  ~4x the accumulator RAM for detail a phone screen cannot show. */
    const val UPSCALE_MAX_INPUT = 896
    const val UPSCALE_MAX_OUTPUT = UPSCALE_MAX_INPUT * UPSCALE_SCALE

    data class UpscalePlan(
        val inputW: Int, val inputH: Int,
        val outputW: Int, val outputH: Int,
        /** True when the source had to shrink to fit the input cap, so
         *  the result is 4x the capped input, not 4x the original. */
        val capped: Boolean,
        val tiles: List<IntRect>,
    )

    /** Single source of truth for upscale sizing + tiling: the engine
     *  runs exactly [UpscalePlan.tiles], so progress done/total and the
     *  cancel checks can never drift from the real work. */
    fun upscalePlan(w: Int, h: Int, tile: Int = UPSCALE_TILE,
                    overlap: Int = UPSCALE_OVERLAP,
                    maxInput: Int = UPSCALE_MAX_INPUT): UpscalePlan {
        val (iw, ih) = capLongSide(w, h, maxInput)
        return UpscalePlan(
            inputW = iw, inputH = ih,
            outputW = iw * UPSCALE_SCALE, outputH = ih * UPSCALE_SCALE,
            capped = iw != w || ih != h,
            tiles = tilePlan(iw, ih, tile, overlap),
        )
    }

    /** Monotonic 0..1 tile progress; total<=0 (nothing to do) is done. */
    fun tileProgress(done: Int, total: Int): Float =
        if (total <= 0) 1f else (done.toFloat() / total).coerceIn(0f, 1f)

    // ---- v1.5.17: progress tidak boleh diam di 0% ----
    // Akar keluhan "fitur AI stuck 0%": fase persiapan (muat foto
    // resolusi penuh + crop) tidak melaporkan apa-apa, tile pertama
    // baru dilaporkan SETELAH selesai, colorize baru melapor setelah
    // inferensi tuntas, dan fallback OpenCV tidak melapor sama sekali.
    // Skema bertahap: persiapan 1-5%, mesin AI (0..1 dari engine)
    // dipetakan ke 5-98%, 100% hanya saat hasil benar-benar diterapkan
    // (state dibersihkan pemanggil). Persen di dalam satu tile /
    // inferensi tunggal adalah estimasi tahap, bukan klaim presisi.
    const val AI_PREP_LOAD = 0.01f
    const val AI_PREP_CROP = 0.03f
    const val AI_ENGINE_START = 0.05f
    const val AI_ENGINE_END = 0.98f

    /** Petakan progress engine 0..1 ke rentang tampil 5-98%. */
    fun engineProgress(engine: Float): Float =
        AI_ENGINE_START + (AI_ENGINE_END - AI_ENGINE_START) *
            engine.coerceIn(0f, 1f)

    /** Progress saat tile [index] MULAI dikerjakan: titik tengah tile,
     *  supaya tile pertama yang lama tidak tampil 0% sepanjang jalan. */
    fun tileStartProgress(index: Int, total: Int): Float =
        if (total <= 0) 1f
        else ((index.coerceIn(0, total - 1) + 0.5f) / total).coerceIn(0f, 1f)

    /** Progress tampil tidak pernah mundur (mis. fallback OpenCV yang
     *  mulai setelah mesin AI gagal di tengah jalan). */
    fun monotonicProgress(current: Float?, next: Float): Float =
        maxOf(current ?: 0f, next.coerceIn(0f, 1f))

    enum class UpscaleAction { USE_AI, FALLBACK, CANCELLED }

    /** Batal always wins while busy and must never fall through to the
     *  OpenCV fallback; only a genuine model failure may. */
    fun upscaleAction(cancelled: Boolean, aiOk: Boolean): UpscaleAction = when {
        cancelled -> UpscaleAction.CANCELLED
        aiOk -> UpscaleAction.USE_AI
        else -> UpscaleAction.FALLBACK
    }

    /**
     * Peak Java-side bytes of the tiled upscale for [plan]: output
     * pixels + per-pixel blend-weight bytes + the output Bitmap +
     * input pixels + one tile's input/output planes. (ORT native
     * session/workspace excluded.) v1.5.1 instead held a FloatArray
     * accumulator (12B/px) + FloatArray weights (4B/px) + nested-array
     * tensor copies at up to 4096px — see TEST-REPORT-v1.5.2.md.
     */
    fun upscalePeakBytes(plan: UpscalePlan): Long {
        val outPx = plan.outputW.toLong() * plan.outputH
        val inPx = plan.inputW.toLong() * plan.inputH
        val tileIn = UPSCALE_TILE.toLong() * UPSCALE_TILE
        val tileOut = tileIn * UPSCALE_SCALE * UPSCALE_SCALE
        return outPx * 4 +          // outPixels IntArray
            outPx +                 // blend weights, 1 byte/px
            outPx * 4 +             // output Bitmap (ARGB_8888)
            inPx * 4 +              // input pixels IntArray
            tileOut * 3 * 4 +       // one tile output plane (RGB float)
            tileIn * 3 * 4          // one tile input plane (RGB float)
    }

    // ---- Letterbox fit (screen <-> photo mapping for the brush) ----

    data class Fit(val offX: Float, val offY: Float, val dispW: Float, val dispH: Float)

    /** ContentScale.Fit geometry: photo centered inside the box. */
    fun letterboxFit(boxW: Float, boxH: Float, imgW: Int, imgH: Int): Fit {
        if (boxW <= 0f || boxH <= 0f || imgW <= 0 || imgH <= 0) return Fit(0f, 0f, 0f, 0f)
        val imgAspect = imgW.toFloat() / imgH
        val boxAspect = boxW / boxH
        val dispW: Float; val dispH: Float
        if (imgAspect > boxAspect) { dispW = boxW; dispH = dispW / imgAspect }
        else { dispH = boxH; dispW = dispH * imgAspect }
        return Fit((boxW - dispW) / 2f, (boxH - dispH) / 2f, dispW, dispH)
    }

    /** Screen point -> normalized photo coords, clamped 0..1. */
    fun screenToNorm(x: Float, y: Float, fit: Fit): Pair<Float, Float> {
        if (fit.dispW <= 0f || fit.dispH <= 0f) return 0.5f to 0.5f
        return ((x - fit.offX) / fit.dispW).coerceIn(0f, 1f) to
            ((y - fit.offY) / fit.dispH).coerceIn(0f, 1f)
    }

    // ---- IEEE 754 half precision (fp16 model IO) ----

    fun halfToFloat(h: Int): Float {
        val sign = (h shr 15) and 1
        val exp = (h shr 10) and 0x1F
        val frac = h and 0x3FF
        val v = when {
            exp == 0 -> frac / 1024f * 2f.pow(-14) // subnormal (or zero)
            exp == 31 -> if (frac == 0) Float.POSITIVE_INFINITY else Float.NaN
            else -> (1f + frac / 1024f) * 2f.pow(exp - 15)
        }
        return if (sign == 1) -v else v
    }

    fun floatToHalf(f: Float): Int {
        if (f.isNaN()) return 0x7E00
        val bits = java.lang.Float.floatToRawIntBits(f)
        val sign = (bits shr 16) and 0x8000
        val exp = ((bits shr 23) and 0xFF) - 112 // rebias 127 -> 15
        val frac = bits and 0x7FFFFF
        return when {
            exp >= 31 -> sign or 0x7C00 // inf / overflow
            exp <= 0 -> {
                if (exp < -10) sign // underflow to zero
                else {
                    val m = frac or 0x800000
                    val shift = 14 - exp
                    var half = m shr shift
                    // round to nearest even
                    val rem = m and ((1 shl shift) - 1)
                    val halfway = 1 shl (shift - 1)
                    if (rem > halfway || (rem == halfway && (half and 1) == 1)) half++
                    sign or half
                }
            }
            else -> {
                var half = sign or (exp shl 10) or (frac shr 13)
                val rem = frac and 0x1FFF
                if (rem > 0x1000 || (rem == 0x1000 && (half and 1) == 1)) half++
                half
            }
        }
    }

    /** True when a float plane looks like 0..255 range rather than 0..1. */
    fun looksLike255(plane: FloatArray): Boolean {
        var maxV = 0f
        // Sample stride for speed on large planes; max is what matters.
        val step = max(1, plane.size / 65536)
        var i = 0
        while (i < plane.size) {
            val v = abs(plane[i])
            if (v > maxV) maxV = v
            i += step
        }
        return maxV > 1.5f
    }
}

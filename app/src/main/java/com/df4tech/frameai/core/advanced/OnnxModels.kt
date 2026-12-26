package com.df4tech.frameai.core.advanced

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import java.io.File
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-device inference for the downloadable models (v1.4.0), via the
 * bundled ONNX Runtime Android 1.20.0. Input/output names, shapes and
 * element types are read from the session at runtime — nothing about a
 * model's graph is assumed beyond the documented contract per feature.
 * Output tensors are read through their FloatBuffer/ShortBuffer (no
 * nested-array materialization), tiling uses overlap blending, every
 * failure returns [Outcome] with a null bitmap and an honest reason so
 * the caller can fall back to a labeled classical-CV op. Blocking;
 * call off-main. Progress + cancellation are checked between tiles.
 *
 * Measured graph contracts (validated 2026-12-22 against the exact
 * pinned files, SHA-256 matched, synthetic inference on desktop ORT):
 * - SCUNet: in "input" [1,3,H,W] float dynamic, out "output" same size,
 *   RGB 0..1. Tiled 512/overlap 64, reflect-pad to multiple of 64.
 * - NAFNet (OpenCV zoo export): in "lq" [1,3,H,W] float, out "output".
 *   The graph declares dynamic H/W but internally pads assuming 512:
 *   measured Pad-node collapse (0-size dims) at 256x256, 256x384,
 *   128x160; only 512x512 runs. So deblur tiles are exactly 512x512
 *   (reflect-padded at edges), overlap 64, output clamped 0..1.
 * - DDColor-tiny fp16: in "input" [1,3,512,512] float32 (fp16 weights,
 *   float IO), out "output" [1,2,512,512] float32 = CIE Lab a,b.
 * - LaMa: image [1,3,512,512] RGB 0..1 + mask [1,1,512,512] (1=erase),
 *   out [1,3,512,512]; input roles are picked by channel count from the
 *   session, output range (0..1 vs 0..255) auto-detected per run.
 */
object OnnxModels {

    /** bitmap null = failed/cancelled; [note] explains, for the UI. */
    data class Outcome(val bitmap: Bitmap?, val note: String)

    private const val THREADS = 4
    private const val TILE = 512
    private const val OVERLAP = 64
    /** Long-side cap for denoise/deblur/colorize working copies. */
    const val MAX_WORK_LONG = 2048

    private fun sessionOptions(threads: Int = THREADS) =
        OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads.coerceIn(1, 8))
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }

    private fun inputInfo(session: OrtSession, name: String): TensorInfo? =
        try { session.inputInfo[name]?.info as? TensorInfo } catch (_: Throwable) { null }

    /** Create a tensor from float data, converting to fp16 if the graph asks. */
    private fun makeTensor(
        env: OrtEnvironment, data: FloatArray, shape: LongArray, type: OnnxJavaType?,
    ): OnnxTensor =
        if (type == OnnxJavaType.FLOAT16) {
            val shorts = ShortArray(data.size) { AiMath.floatToHalf(data[it]).toShort() }
            OnnxTensor.createTensor(env, ShortBuffer.wrap(shorts), shape, OnnxJavaType.FLOAT16)
        } else {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape)
        }

    /** Read a float/fp16 output tensor into a flat FloatArray + its shape. */
    private fun readTensor(tensor: OnnxTensor): Pair<FloatArray, LongArray>? {
        val info = tensor.info as? TensorInfo ?: return null
        val shape = info.shape
        val count = shape.fold(1L) { acc, d -> acc * max(1L, d) }
        if (count <= 0 || count > 64_000_000L) return null
        val out = FloatArray(count.toInt())
        when (info.type) {
            OnnxJavaType.FLOAT16 -> {
                val buf = tensor.shortBuffer
                for (i in out.indices) out[i] = AiMath.halfToFloat(buf.get(i).toInt() and 0xFFFF)
            }
            else -> {
                val buf = tensor.floatBuffer
                buf.get(out)
            }
        }
        return out to shape
    }

    /**
     * Generic tiled RGB->RGB inference (denoise/deblur). [fixedTile]
     * forces exact tile size (NAFNet 512); otherwise tiles shrink at
     * edges and reflect-pad to [multiple]. Input RGB 0..1, output
     * same-size RGB (auto-scaled if it arrives in 0..255), clamped.
     */
    private fun runTiledRgb(
        modelFile: File, source: Bitmap, multiple: Int, fixedTile: Boolean,
        isCancelled: () -> Boolean, onProgress: (Float) -> Unit,
        threads: Int = THREADS, tileSize: Int = TILE,
        overlap: Int = OVERLAP,
    ): Outcome {
        if (!modelFile.exists()) return Outcome(null, "Model belum terunduh")
        if (source.width < 8 || source.height < 8) return Outcome(null, "Foto terlalu kecil")
        return try {
            val env = OrtEnvironment.getEnvironment()
            val w = source.width; val h = source.height
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            val acc = FloatArray(w * h * 3)
            val wgt = FloatArray(w * h)
            val tiles = AiMath.tilePlan(w, h, if (fixedTile) TILE else tileSize, overlap)
            if (tiles.isEmpty()) return Outcome(null, "Foto terlalu kecil")
            // v1.5.17: buat sesi model besar bisa lama — laporkan tahap
            // ini dan awal tiap tile, bukan hanya tile yang selesai,
            // supaya tampilan tidak diam di 0% selama tile pertama.
            onProgress(0.02f)
            env.createSession(modelFile.absolutePath, sessionOptions(threads)).use { session ->
                val inputName = session.inputNames.firstOrNull()
                    ?: return Outcome(null, "Model tidak valid")
                val inType = inputInfo(session, inputName)?.type
                for ((index, tile) in tiles.withIndex()) {
                    if (isCancelled()) return Outcome(null, "Dibatalkan")
                    onProgress(AiMath.tileStartProgress(index, tiles.size))
                    val tw = tile.width; val th = tile.height
                    val pw = if (fixedTile) TILE else AiMath.padToMultiple(tw, multiple)
                    val ph = if (fixedTile) TILE else AiMath.padToMultiple(th, multiple)
                    val input = FloatArray(3 * pw * ph)
                    for (y in 0 until ph) {
                        val sy = tile.top + AiMath.reflectIndex(y, th)
                        for (x in 0 until pw) {
                            val sx = tile.left + AiMath.reflectIndex(x, tw)
                            val p = pixels[sy * w + sx]
                            val i = y * pw + x
                            input[i] = ((p shr 16) and 0xFF) / 255f
                            input[pw * ph + i] = ((p shr 8) and 0xFF) / 255f
                            input[2 * pw * ph + i] = (p and 0xFF) / 255f
                        }
                    }
                    val shape = longArrayOf(1, 3, ph.toLong(), pw.toLong())
                    makeTensor(env, input, shape, inType).use { tensor ->
                        session.run(mapOf(inputName to tensor)).use { result ->
                            val outTensor = result[0] as? OnnxTensor
                                ?: return Outcome(null, "Output model tidak dikenal")
                            val (plane, outShape) = readTensor(outTensor)
                                ?: return Outcome(null, "Output model tidak dikenal")
                            if (outShape.size != 4 || outShape[1] < 3)
                                return Outcome(null, "Output model tidak dikenal")
                            val oh = outShape[2].toInt(); val ow = outShape[3].toInt()
                            if (ow <= 0 || oh <= 0) return Outcome(null, "Output model kosong")
                            val scale = if (AiMath.looksLike255(plane)) 1f / 255f else 1f
                            // Map output back onto the source tile region.
                            // Same-size models: ow==pw, oh==ph, direct copy
                            // of the unpadded corner. Any other size is
                            // nearest-sampled proportionally (defensive).
                            for (y in 0 until th) {
                                val oy = if (oh == ph) y
                                    else min(oh - 1, (y.toFloat() / th * oh).toInt())
                                val wy = AiMath.edgeWeight(
                                    y, th, tile.top == 0, tile.bottom >= h, overlap)
                                for (x in 0 until tw) {
                                    val ox = if (ow == pw) x
                                        else min(ow - 1, (x.toFloat() / tw * ow).toInt())
                                    val wgtPx = wy * AiMath.edgeWeight(
                                        x, tw, tile.left == 0, tile.right >= w, overlap)
                                    val gi = (tile.top + y) * w + (tile.left + x)
                                    val oi = oy * ow + ox
                                    acc[gi * 3] += plane[oi] * scale * wgtPx
                                    acc[gi * 3 + 1] += plane[ow * oh + oi] * scale * wgtPx
                                    acc[gi * 3 + 2] += plane[2 * ow * oh + oi] * scale * wgtPx
                                    wgt[gi] += wgtPx
                                }
                            }
                        }
                    }
                    onProgress((index + 1).toFloat() / tiles.size)
                }
            }
            val outPixels = IntArray(w * h)
            for (i in outPixels.indices) {
                val d = if (wgt[i] > 0f) wgt[i] else 1f
                val r = (acc[i * 3] / d * 255f).roundToInt().coerceIn(0, 255)
                val g = (acc[i * 3 + 1] / d * 255f).roundToInt().coerceIn(0, 255)
                val b = (acc[i * 3 + 2] / d * 255f).roundToInt().coerceIn(0, 255)
                outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(outPixels, 0, w, 0, 0, w, h)
            Outcome(out, "")
        } catch (t: Throwable) {
            Outcome(null, "Inferensi gagal (${t.message?.take(80) ?: t.javaClass.simpleName})")
        }
    }

    /** SCUNet denoise: dynamic size, pad to multiple of 64. */
    fun denoise(
        modelFile: File, source: Bitmap,
        isCancelled: () -> Boolean, onProgress: (Float) -> Unit,
        threads: Int = THREADS, tileSize: Int = TILE,
        overlap: Int = OVERLAP,
    ): Outcome = runTiledRgb(modelFile, source, multiple = 64, fixedTile = false,
        isCancelled, onProgress, threads, tileSize, overlap)

    /** NAFNet deblur: measured fixed-512 graph, exact 512 tiles. */
    fun deblur(
        modelFile: File, source: Bitmap,
        isCancelled: () -> Boolean, onProgress: (Float) -> Unit,
        threads: Int = THREADS,
    ): Outcome = runTiledRgb(modelFile, source, multiple = 16, fixedTile = true,
        isCancelled, onProgress, threads)

    /**
     * DDColor-tiny colorize: gray RGB 512x512 in, CIE Lab a/b out.
     * L* comes from the original photo (pure math, see AiMath), a/b are
     * scaled back to photo size and merged per pixel.
     */
    fun colorize(
        modelFile: File, source: Bitmap,
        isCancelled: () -> Boolean, onProgress: (Float) -> Unit,
        threads: Int = THREADS,
    ): Outcome {
        if (!modelFile.exists()) return Outcome(null, "Model belum terunduh")
        if (source.width < 8 || source.height < 8) return Outcome(null, "Foto terlalu kecil")
        return try {
            // v1.5.17: dulu progress pertama baru dikirim setelah
            // inferensi selesai (langsung 0,9) — colorize tampil
            // stuck 0% sepanjang model berjalan.
            onProgress(0.05f)
            val env = OrtEnvironment.getEnvironment()
            val size = 512
            val small = Bitmap.createScaledBitmap(source, size, size, true)
            val px = IntArray(size * size)
            small.getPixels(px, 0, size, 0, 0, size, size)
            if (small !== source) small.recycle()
            val input = FloatArray(3 * size * size)
            for (i in px.indices) {
                val gray = AiMath.luma01(px[i])
                input[i] = gray
                input[size * size + i] = gray
                input[2 * size * size + i] = gray
            }
            var aPlane: FloatArray? = null
            var bPlane: FloatArray? = null
            onProgress(0.15f)
            env.createSession(modelFile.absolutePath, sessionOptions(threads)).use { session ->
                val inputName = session.inputNames.firstOrNull()
                    ?: return Outcome(null, "Model tidak valid")
                val inType = inputInfo(session, inputName)?.type
                if (isCancelled()) return Outcome(null, "Dibatalkan")
                onProgress(0.3f)
                makeTensor(env, input, longArrayOf(1, 3, size.toLong(), size.toLong()), inType)
                    .use { tensor ->
                        session.run(mapOf(inputName to tensor)).use { result ->
                            val outTensor = result[0] as? OnnxTensor
                                ?: return Outcome(null, "Output model tidak dikenal")
                            val (plane, outShape) = readTensor(outTensor)
                                ?: return Outcome(null, "Output model tidak dikenal")
                            if (outShape.size != 4 || outShape[1] < 2)
                                return Outcome(null, "Output model tidak dikenal")
                            val oh = outShape[2].toInt(); val ow = outShape[3].toInt()
                            aPlane = AiMath.resizePlaneBilinear(
                                plane.copyOfRange(0, ow * oh), ow, oh, source.width, source.height)
                            bPlane = AiMath.resizePlaneBilinear(
                                plane.copyOfRange(ow * oh, 2 * ow * oh), ow, oh,
                                source.width, source.height)
                        }
                    }
            }
            onProgress(0.85f)
            val a = aPlane ?: return Outcome(null, "Output model kosong")
            val b = bPlane ?: return Outcome(null, "Output model kosong")
            val w = source.width; val h = source.height
            val srcPx = IntArray(w * h)
            source.getPixels(srcPx, 0, w, 0, 0, w, h)
            val outPx = IntArray(w * h)
            for (i in outPx.indices) {
                if (i % (w * 64) == 0) {
                    if (isCancelled()) return Outcome(null, "Dibatalkan")
                    onProgress(0.85f + 0.13f * i / outPx.size.coerceAtLeast(1))
                }
                outPx[i] = AiMath.labToArgb(AiMath.labL(srcPx[i]), a[i], b[i])
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(outPx, 0, w, 0, 0, w, h)
            onProgress(1f)
            Outcome(out, "")
        } catch (t: Throwable) {
            Outcome(null, "Inferensi gagal (${t.message?.take(80) ?: t.javaClass.simpleName})")
        }
    }

    /**
     * LaMa erase: [mask] is source-sized 0..1 (1 = erase). A square
     * context crop around the mask bbox is resized to the model's fixed
     * input (read from the session, 512 expected), inferred, and
     * composited back only inside the feathered mask — untouched areas
     * stay bit-identical to the source.
     */
    fun erase(
        modelFile: File, source: Bitmap, mask: FloatArray,
        isCancelled: () -> Boolean, threads: Int = THREADS,
        onProgress: (Float) -> Unit,
    ): Outcome {
        if (!modelFile.exists()) return Outcome(null, "Model belum terunduh")
        val w = source.width; val h = source.height
        if (mask.size != w * h) return Outcome(null, "Mask tidak cocok")
        val bbox = AiMath.maskBbox(mask, w, h)
            ?: return Outcome(null, "Belum ada coretan")
        return try {
            onProgress(0.05f)
            val env = OrtEnvironment.getEnvironment()
            val crop = AiMath.squareContext(bbox, w, h)
            val srcPx = IntArray(w * h)
            source.getPixels(srcPx, 0, w, 0, 0, w, h)
            // Crop pixels + mask planes.
            val cw = crop.width; val ch = crop.height
            val cropPx = IntArray(cw * ch)
            val cropMask = FloatArray(cw * ch)
            for (y in 0 until ch) for (x in 0 until cw) {
                val gi = (crop.top + y) * w + (crop.left + x)
                cropPx[y * cw + x] = srcPx[gi]
                cropMask[y * cw + x] = mask[gi]
            }
            var filledCrop: IntArray? = null
            env.createSession(modelFile.absolutePath, sessionOptions(threads)).use { session ->
                // Pick input roles by channel count from the graph itself:
                // 3-channel = image, 1-channel = mask; name is a tiebreak.
                val names = session.inputNames.toList()
                if (names.size < 2) return Outcome(null, "Model tidak valid")
                fun channels(name: String): Long =
                    inputInfo(session, name)?.shape?.getOrNull(1) ?: -1L
                val maskName = names.firstOrNull { channels(it) == 1L }
                    ?: names.firstOrNull { it.contains("mask", ignoreCase = true) }
                    ?: names[1]
                val imageName = names.firstOrNull { it != maskName && channels(it) == 3L }
                    ?: names.first { it != maskName }
                val fixedH = inputInfo(session, imageName)?.shape?.getOrNull(2) ?: -1L
                val fixedW = inputInfo(session, imageName)?.shape?.getOrNull(3) ?: -1L
                val size = if (fixedH > 0 && fixedW > 0) fixedH.toInt() else 512
                val sizeW = if (fixedW > 0) fixedW.toInt() else size
                // Resize crop to model size (bilinear per channel plane).
                fun planeOf(shift: Int): FloatArray {
                    val p = FloatArray(cw * ch)
                    for (i in p.indices) p[i] = ((cropPx[i] shr shift) and 0xFF) / 255f
                    return AiMath.resizePlaneBilinear(p, cw, ch, sizeW, size)
                }
                val rP = planeOf(16); val gP = planeOf(8); val bP = planeOf(0)
                val mP = AiMath.resizePlaneBilinear(cropMask, cw, ch, sizeW, size)
                val imageInput = FloatArray(3 * sizeW * size)
                rP.copyInto(imageInput, 0)
                gP.copyInto(imageInput, sizeW * size)
                bP.copyInto(imageInput, 2 * sizeW * size)
                // Binarize mask for the model (soft edges live in compositing).
                val maskInput = FloatArray(sizeW * size) { if (mP[it] > 0.05f) 1f else 0f }
                if (isCancelled()) return Outcome(null, "Dibatalkan")
                onProgress(0.35f)
                val imgTensor = makeTensor(env, imageInput,
                    longArrayOf(1, 3, size.toLong(), sizeW.toLong()),
                    inputInfo(session, imageName)?.type)
                val maskTensor = makeTensor(env, maskInput,
                    longArrayOf(1, 1, size.toLong(), sizeW.toLong()),
                    inputInfo(session, maskName)?.type)
                try {
                    session.run(mapOf(imageName to imgTensor, maskName to maskTensor))
                        .use { result ->
                            val outTensor = result[0] as? OnnxTensor
                                ?: return Outcome(null, "Output model tidak dikenal")
                            val (plane, outShape) = readTensor(outTensor)
                                ?: return Outcome(null, "Output model tidak dikenal")
                            if (outShape.size != 4 || outShape[1] < 3)
                                return Outcome(null, "Output model tidak dikenal")
                            val oh = outShape[2].toInt(); val ow = outShape[3].toInt()
                            val scale = if (AiMath.looksLike255(plane)) 1f / 255f else 1f
                            val rOut = AiMath.resizePlaneBilinear(
                                plane.copyOfRange(0, ow * oh), ow, oh, cw, ch)
                            val gOut = AiMath.resizePlaneBilinear(
                                plane.copyOfRange(ow * oh, 2 * ow * oh), ow, oh, cw, ch)
                            val bOut = AiMath.resizePlaneBilinear(
                                plane.copyOfRange(2 * ow * oh, 3 * ow * oh), ow, oh, cw, ch)
                            val filled = IntArray(cw * ch)
                            for (i in filled.indices) {
                                val r = (rOut[i] * scale * 255f).roundToInt().coerceIn(0, 255)
                                val g = (gOut[i] * scale * 255f).roundToInt().coerceIn(0, 255)
                                val b = (bOut[i] * scale * 255f).roundToInt().coerceIn(0, 255)
                                filled[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                            }
                            filledCrop = filled
                        }
                } finally {
                    try { imgTensor.close() } catch (_: Throwable) {}
                    try { maskTensor.close() } catch (_: Throwable) {}
                }
            }
            onProgress(0.9f)
            val filled = filledCrop ?: return Outcome(null, "Output model kosong")
            // Composite inside the feathered mask only.
            val featherR = max(2, max(cw, ch) / 128)
            val feathered = AiMath.featherMask(cropMask, cw, ch, featherR)
            // max(mask, feathered): alpha stays 1 inside the stroke (thin
            // strokes must not ghost), feather only softens outward.
            val alpha = FloatArray(cropMask.size) { max(cropMask[it], feathered[it]) }
            val composited = AiMath.compositeMask(cropPx, filled, alpha)
            val outPx = srcPx.copyOf()
            for (y in 0 until ch) for (x in 0 until cw) {
                outPx[(crop.top + y) * w + (crop.left + x)] = composited[y * cw + x]
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(outPx, 0, w, 0, 0, w, h)
            onProgress(1f)
            Outcome(out, "")
        } catch (t: Throwable) {
            Outcome(null, "Inferensi gagal (${t.message?.take(80) ?: t.javaClass.simpleName})")
        }
    }
}

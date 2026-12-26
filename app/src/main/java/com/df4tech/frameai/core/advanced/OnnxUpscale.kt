package com.df4tech.frameai.core.advanced

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/**
 * Real-ESRGAN general-x4v3 inference via bundled ONNX Runtime Android
 * 1.20.0. Model contract (verified from the pinned file): input "input"
 * float32 NCHW RGB 0..1 dynamic H/W, output "output" at 4x scale.
 *
 * v1.5.2 rewrite after the "stuck at 0%, Batal does nothing" report:
 * v1.5.1 was the only AI feature with no progress and no cancellation,
 * and it accumulated into a FloatArray of 12 bytes/output-pixel (plus
 * nested-array tensor copies) at up to 4096px — hundreds of MB and
 * minutes of silent CPU work on the user's Dimensity 7300.
 * Now, like [OnnxModels]: the tile plan comes from [AiMath.upscalePlan]
 * (192px tiles, input capped at 896px long side -> output <= 3584px),
 * cancellation is checked before the session and before every tile,
 * progress is reported per finished tile, the output tensor is read
 * through its FloatBuffer, and tiles blend directly into the output
 * pixels with a 1-byte-per-pixel cumulative weight instead of a float
 * accumulator (peak Java RAM ~126MB worst case, see
 * [AiMath.upscalePeakBytes]). [Outcome.cancelled] is distinct from a
 * failure so the caller never falls back to OpenCV after a Batal.
 * Blocking; call off-main.
 */
object OnnxUpscale {

    /** bitmap null = cancelled/failed; [note] explains, for the UI. */
    data class Outcome(
        val bitmap: Bitmap?,
        val note: String,
        val cancelled: Boolean = false,
        /** Input had to shrink to the cap: result is 4x the capped
         *  input, not 4x the original photo. Say so in the UI. */
        val capped: Boolean = false,
        val outputW: Int = 0,
        val outputH: Int = 0,
    )

    private const val THREADS = 4
    /** Blend weights are stored quantized: byte = weight * 64, so the
     *  cumulative weight of up to 4 overlapping tiles (<= ~4.0) fits. */
    private const val WEIGHT_SCALE = 64f

    fun upscale(
        modelFile: File, source: Bitmap,
        isCancelled: () -> Boolean, onProgress: (Float) -> Unit,
        threads: Int = THREADS, tile: Int = AiMath.UPSCALE_TILE,
        overlap: Int = AiMath.UPSCALE_OVERLAP,
        maxInput: Int = AiMath.UPSCALE_MAX_INPUT,
    ): Outcome {
        if (isCancelled()) return Outcome(null, "Dibatalkan", cancelled = true)
        if (!modelFile.exists()) return Outcome(null, "Model belum terunduh")
        if (source.width < 8 || source.height < 8) return Outcome(null, "Foto terlalu kecil")
        val plan = AiMath.upscalePlan(source.width, source.height, tile, overlap, maxInput)
        if (plan.tiles.isEmpty()) return Outcome(null, "Foto terlalu kecil")
        var inBmp: Bitmap? = null
        return try {
            val bmp = if (plan.capped) {
                Bitmap.createScaledBitmap(source, plan.inputW, plan.inputH, true)
                    .also { inBmp = it }
            } else source
            runTiled(modelFile, bmp, plan, isCancelled, onProgress, threads, overlap)
        } catch (t: Throwable) {
            if (isCancelled()) Outcome(null, "Dibatalkan", cancelled = true)
            else Outcome(null,
                "Inferensi gagal (${t.message?.take(80) ?: t.javaClass.simpleName})")
        } finally {
            inBmp?.recycle()
        }
    }

    private fun runTiled(
        modelFile: File, bmp: Bitmap, plan: AiMath.UpscalePlan,
        isCancelled: () -> Boolean, onProgress: (Float) -> Unit,
        threads: Int = THREADS, overlap: Int = AiMath.UPSCALE_OVERLAP,
    ): Outcome {
        val scale = AiMath.UPSCALE_SCALE
        val outW = plan.outputW
        val outH = plan.outputH
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val outPixels = IntArray(outW * outH)
        val weights = ByteArray(outW * outH)

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads.coerceIn(1, 8))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        if (isCancelled()) return Outcome(null, "Dibatalkan", cancelled = true)
        // v1.5.17: jangan laporkan 0f setelah sesi dibuat; tile
        // pertama dilaporkan saat mulai, bukan hanya saat selesai.
        onProgress(0.02f)
        env.createSession(modelFile.absolutePath, opts).use { session ->
            val inputName = session.inputNames.firstOrNull()
                ?: return Outcome(null, "Model tidak valid")
            for ((index, tile) in plan.tiles.withIndex()) {
                if (isCancelled()) return Outcome(null, "Dibatalkan", cancelled = true)
                onProgress(AiMath.tileStartProgress(index, plan.tiles.size))
                val tw = tile.width
                val th = tile.height
                val input = FloatArray(3 * tw * th)
                for (y in 0 until th) {
                    val rowBase = (tile.top + y) * bmp.width + tile.left
                    for (x in 0 until tw) {
                        val p = pixels[rowBase + x]
                        val i = y * tw + x
                        input[i] = ((p shr 16) and 0xFF) / 255f
                        input[tw * th + i] = ((p shr 8) and 0xFF) / 255f
                        input[2 * tw * th + i] = (p and 0xFF) / 255f
                    }
                }
                val shape = longArrayOf(1, 3, th.toLong(), tw.toLong())
                OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
                    session.run(mapOf(inputName to tensor)).use { result ->
                        val outTensor = result[0] as? OnnxTensor
                            ?: return Outcome(null, "Output model tidak dikenal")
                        val (plane, outShape) = readTensor(outTensor)
                            ?: return Outcome(null, "Output model tidak dikenal")
                        if (outShape.size != 4 || outShape[1] < 3)
                            return Outcome(null, "Output model tidak dikenal")
                        val oh = outShape[2].toInt()
                        val ow = outShape[3].toInt()
                        if (ow != tw * scale || oh != th * scale)
                            return Outcome(null, "Output model tidak dikenal")
                        blendTile(
                            plane, ow, oh, tile, bmp.width, bmp.height,
                            outPixels, weights, outW, overlap)
                    }
                }
                onProgress(AiMath.tileProgress(index + 1, plan.tiles.size))
            }
        }
        if (isCancelled()) return Outcome(null, "Dibatalkan", cancelled = true)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, outW, 0, 0, outW, outH)
        onProgress(1f)
        return Outcome(
            out, "", capped = plan.capped, outputW = outW, outputH = outH)
    }

    /**
     * Blend one tile's RGB float plane into [outPixels]. Interior
     * pixels are written directly; pixels a previous tile already
     * covered (overlap bands, incl. the wide overlap of the clamped
     * last tile) are averaged by cumulative edge weight — the same
     * math as the old float accumulator, at 1 byte/px of state.
     * Stored pixels are always fully normalized, so a pixel covered
     * by a single tile keeps its exact value whatever its ramp weight.
     */
    private fun blendTile(
        plane: FloatArray, ow: Int, oh: Int, tile: AiMath.IntRect,
        imgW: Int, imgH: Int,
        outPixels: IntArray, weights: ByteArray, outW: Int,
        overlap: Int = AiMath.UPSCALE_OVERLAP,
    ) {
        val scale = AiMath.UPSCALE_SCALE
        val band = overlap * scale
        val planeSize = ow * oh
        val wx = FloatArray(ow) { x ->
            AiMath.edgeWeight(x, ow, tile.left == 0, tile.right >= imgW, band)
        }
        for (y in 0 until oh) {
            val gy = tile.top * scale + y
            val wy = AiMath.edgeWeight(y, oh, tile.top == 0, tile.bottom >= imgH, band)
            val rowBase = gy * outW + tile.left * scale
            val planeRow = y * ow
            for (x in 0 until ow) {
                val w = wy * wx[x]
                val gi = rowBase + x
                val oi = planeRow + x
                val r = (plane[oi] * 255f).coerceIn(0f, 255f)
                val g = (plane[planeSize + oi] * 255f).coerceIn(0f, 255f)
                val b = (plane[2 * planeSize + oi] * 255f).coerceIn(0f, 255f)
                val prevW = (weights[gi].toInt() and 0xFF) / WEIGHT_SCALE
                outPixels[gi] = if (prevW <= 0f) {
                    argb(r, g, b)
                } else {
                    val total = prevW + w
                    val old = outPixels[gi]
                    argb(
                        (((old shr 16) and 0xFF) * prevW + r * w) / total,
                        (((old shr 8) and 0xFF) * prevW + g * w) / total,
                        ((old and 0xFF) * prevW + b * w) / total,
                    )
                }
                weights[gi] = ((prevW + w) * WEIGHT_SCALE).roundToInt()
                    .coerceIn(0, 255).toByte()
            }
        }
    }

    private fun argb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or
            (r.roundToInt().coerceIn(0, 255) shl 16) or
            (g.roundToInt().coerceIn(0, 255) shl 8) or
            b.roundToInt().coerceIn(0, 255)

    /** Read a float/fp16 output tensor via its buffer (no nested arrays). */
    private fun readTensor(tensor: OnnxTensor): Pair<FloatArray, LongArray>? {
        val info = tensor.info as? TensorInfo ?: return null
        val shape = info.shape
        val count = shape.fold(1L) { acc, d -> acc * maxOf(1L, d) }
        if (count <= 0 || count > 64_000_000L) return null
        val out = FloatArray(count.toInt())
        when (info.type) {
            OnnxJavaType.FLOAT16 -> {
                val buf = tensor.shortBuffer
                for (i in out.indices)
                    out[i] = AiMath.halfToFloat(buf.get(i).toInt() and 0xFFFF)
            }
            else -> tensor.floatBuffer.get(out)
        }
        return out to shape
    }
}

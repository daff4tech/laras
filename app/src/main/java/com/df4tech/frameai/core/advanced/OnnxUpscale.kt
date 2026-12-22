package com.df4tech.frameai.core.advanced

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Real-ESRGAN general-x4v3 inference via bundled ONNX Runtime Android
 * 1.20.0. Model contract (verified from the pinned file): input "input"
 * float32 NCHW RGB 0..1 dynamic H/W, output "output" at 4x scale.
 * Tiled (256px tiles, 16px overlap, linear blend on overlaps) so phone
 * RAM stays bounded; output capped at 4096px on the long side by
 * pre-downscaling the input when needed. Every failure path returns null
 * so the caller falls back to the labeled OpenCV upscale — a native or
 * model error must never crash the editor. Blocking; call off-main.
 */
object OnnxUpscale {
    private const val TILE = 256
    private const val OVERLAP = 16
    private const val SCALE = 4
    private const val MAX_OUT = 4096

    fun upscale(modelFile: File, source: Bitmap): Bitmap? {
        if (!modelFile.exists() || source.width < 8 || source.height < 8) return null
        return try {
            // Cap output size: pre-downscale input so 4x fits MAX_OUT.
            val maxIn = MAX_OUT / SCALE
            val inBmp = if (source.width > maxIn || source.height > maxIn) {
                val s = min(maxIn.toFloat() / source.width, maxIn.toFloat() / source.height)
                Bitmap.createScaledBitmap(
                    source,
                    (source.width * s).roundToInt().coerceAtLeast(8),
                    (source.height * s).roundToInt().coerceAtLeast(8), true)
            } else source
            try {
                runTiled(modelFile, inBmp)
            } finally {
                if (inBmp !== source) inBmp.recycle()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun runTiled(modelFile: File, bmp: Bitmap): Bitmap? {
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val outW = bmp.width * SCALE
        val outH = bmp.height * SCALE
        val acc = FloatArray(outW * outH * 3)
        val wgt = FloatArray(outW * outH)
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)

        env.createSession(modelFile.absolutePath, opts).use { session ->
            val inputName = session.inputNames.firstOrNull() ?: return null
            var ty = 0
            while (ty < bmp.height) {
                var tx = 0
                val th = min(TILE, bmp.height - ty)
                while (tx < bmp.width) {
                    val tw = min(TILE, bmp.width - tx)
                    val input = FloatArray(3 * tw * th)
                    for (y in 0 until th) {
                        for (x in 0 until tw) {
                            val p = pixels[(ty + y) * bmp.width + (tx + x)]
                            val i = y * tw + x
                            input[i] = ((p shr 16) and 0xFF) / 255f
                            input[tw * th + i] = ((p shr 8) and 0xFF) / 255f
                            input[2 * tw * th + i] = (p and 0xFF) / 255f
                        }
                    }
                    val shape = longArrayOf(1, 3, th.toLong(), tw.toLong())
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
                        session.run(mapOf(inputName to tensor)).use { result ->
                            // Output tensor [1,3,H,W] arrives as nested arrays:
                            // batch -> channel -> rows of FloatArray.
                            val out = result[0].value as? Array<*> ?: return null
                            val channels = out[0] as? Array<*> ?: return null
                            if (channels.size < 3) return null
                            val ow = tw * SCALE
                            val oh = th * SCALE
                            for (c in 0 until 3) {
                                val rows = channels[c] as? Array<*> ?: return null
                                if (rows.size < oh) return null
                                val plane = FloatArray(ow * oh)
                                for (y in 0 until oh) {
                                    val row = rows[y] as? FloatArray ?: return null
                                    if (row.size < ow) return null
                                    System.arraycopy(row, 0, plane, y * ow, ow)
                                }
                                for (y in 0 until oh) {
                                    val gy = ty * SCALE + y
                                    val wy = edgeWeight(y, oh, ty == 0, ty + th >= bmp.height)
                                    for (x in 0 until ow) {
                                        val gx = tx * SCALE + x
                                        val w = wy * edgeWeight(x, ow, tx == 0, tx + tw >= bmp.width)
                                        val gi = gy * outW + gx
                                        acc[gi * 3 + c] += plane[y * ow + x] * w
                                        if (c == 0) wgt[gi] += w
                                    }
                                }
                            }
                        }
                    }
                    if (tx + tw >= bmp.width) break
                    tx += TILE - OVERLAP
                }
                if (ty + th >= bmp.height) break
                ty += TILE - OVERLAP
            }
        }
        val outPixels = IntArray(outW * outH)
        for (i in outPixels.indices) {
            val w = if (wgt[i] > 0f) wgt[i] else 1f
            val r = (acc[i * 3] / w * 255f).roundToInt().coerceIn(0, 255)
            val g = (acc[i * 3 + 1] / w * 255f).roundToInt().coerceIn(0, 255)
            val b = (acc[i * 3 + 2] / w * 255f).roundToInt().coerceIn(0, 255)
            outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, outW, 0, 0, outW, outH)
        return out
    }

    /** Linear ramp across the overlap band; 1 in the tile interior. */
    private fun edgeWeight(pos: Int, size: Int, atStart: Boolean, atEnd: Boolean): Float {
        val band = OVERLAP * SCALE
        var w = 1f
        if (!atStart && pos < band) w = min(w, (pos + 1).toFloat() / (band + 1))
        if (!atEnd && pos >= size - band) w = min(w, (size - pos).toFloat() / (band + 1))
        return w.coerceIn(0.01f, 1f)
    }
}

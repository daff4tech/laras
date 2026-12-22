package com.df4tech.frameai.core.advanced

import android.graphics.Bitmap
import com.df4tech.frameai.core.vision.OpenCvInit
import com.df4tech.frameai.domain.NormRect
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import kotlin.math.roundToInt

/**
 * Classical-CV fallback image ops (OpenCV — honestly labeled in UI, NOT
 * the AI models). Used when a model is not downloaded yet or its ONNX
 * inference fails; every result message names the fallback used.
 */
object OfflineEngine {

    /** 2x upscale: Lanczos + unsharp. Not AI super-resolution. */
    fun upscale2x(source: Bitmap): Bitmap? {
        val w = (source.width * 2).coerceAtMost(4096)
        val h = (source.height * 2).coerceAtMost(4096)
        if (!OpenCvInit.ready) {
            return try { Bitmap.createScaledBitmap(source, w, h, true) } catch (_: Throwable) { null }
        }
        return try {
            val rgba = Mat(); val up = Mat(); val blur = Mat(); val sharp = Mat()
            try {
                Utils.bitmapToMat(source, rgba)
                Imgproc.resize(rgba, up, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_LANCZOS4)
                Imgproc.GaussianBlur(up, blur, Size(0.0, 0.0), 2.0)
                Core.addWeighted(up, 1.45, blur, -0.45, 0.0, sharp)
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(sharp, out); out
            } finally { rgba.release(); up.release(); blur.release(); sharp.release() }
        } catch (_: Throwable) { null }
    }

    /** Inpaint a normalized box (Telea). Bounds clamped; box expanded 1%. */
    fun inpaintBox(source: Bitmap, box: NormRect): Bitmap? {
        if (!OpenCvInit.ready) return null
        return try {
            val rgba = Mat(); val bgr = Mat(); val mask = Mat.zeros(source.height, source.width, CvType.CV_8UC1)
            val dst = Mat(); val outRgba = Mat()
            try {
                Utils.bitmapToMat(source, rgba)
                Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                val x = ((box.left - 0.01f) * source.width).roundToInt().coerceIn(0, source.width - 1)
                val y = ((box.top - 0.01f) * source.height).roundToInt().coerceIn(0, source.height - 1)
                val w = ((box.width + 0.02f) * source.width).roundToInt().coerceIn(1, source.width - x)
                val h = ((box.height + 0.02f) * source.height).roundToInt().coerceIn(1, source.height - y)
                Imgproc.rectangle(mask, Rect(x, y, w, h), Scalar(255.0), -1)
                Photo.inpaint(bgr, mask, dst, 6.0, Photo.INPAINT_TELEA)
                Imgproc.cvtColor(dst, outRgba, Imgproc.COLOR_BGR2RGBA)
                val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(outRgba, out); out
            } finally {
                rgba.release(); bgr.release(); mask.release(); dst.release(); outRgba.release()
            }
        } catch (_: Throwable) { null }
    }

    /** Strong denoise: fastNlMeans (tiled by OpenCV internally) + light sharpen. */
    fun denoiseStrong(source: Bitmap): Bitmap? {
        if (!OpenCvInit.ready) return null
        return try {
            val rgba = Mat(); val bgr = Mat(); val dst = Mat(); val outRgba = Mat()
            try {
                Utils.bitmapToMat(source, rgba)
                Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                Photo.fastNlMeansDenoisingColored(bgr, dst, 7f, 7f, 7, 21)
                Imgproc.cvtColor(dst, outRgba, Imgproc.COLOR_BGR2RGBA)
                val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(outRgba, out); out
            } finally { rgba.release(); bgr.release(); dst.release(); outRgba.release() }
        } catch (_: Throwable) { null }
    }

    /**
     * Light deblur fallback: strong unsharp mask (OpenCV classical CV,
     * honestly labeled "Deblur OpenCV" in UI — NOT the NAFNet model).
     * Cannot recover real motion blur; only re-crispens soft edges.
     */
    fun sharpenLight(source: Bitmap): Bitmap? {
        if (!OpenCvInit.ready) return null
        return try {
            val rgba = Mat(); val blur = Mat(); val sharp = Mat()
            try {
                Utils.bitmapToMat(source, rgba)
                Imgproc.GaussianBlur(rgba, blur, Size(0.0, 0.0), 1.6)
                Core.addWeighted(rgba, 1.9, blur, -0.9, 0.0, sharp)
                val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(sharp, out); out
            } finally { rgba.release(); blur.release(); sharp.release() }
        } catch (_: Throwable) { null }
    }

    /** Small edge-touching subjects = likely distractors (not the primary). */
    fun edgeDistractors(
        subjects: List<com.df4tech.frameai.domain.DetectedSubject>,
        primary: com.df4tech.frameai.domain.DetectedSubject?,
    ): List<com.df4tech.frameai.domain.DetectedSubject> =
        subjects.filter { s ->
            s !== primary && s.box.area < 0.12f &&
                (s.box.left < 0.03f || s.box.right > 0.97f ||
                    s.box.top < 0.03f || s.box.bottom > 0.97f)
        }
}

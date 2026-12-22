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
 * Offline fallback image ops (OpenCV classical CV — honestly labeled in UI,
 * NOT the AI models). Used until an ONNX runtime is available for the
 * downloaded Real-ESRGAN/LaMa/DDColor/SCUNet models.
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
     * Blend a cloud edit (max ~1024px, from <512 input) back to the original
     * crop resolution: upscale result, add back high-frequency detail from
     * the original. Honest limit: detail the model never saw cannot return;
     * this only re-anchors texture/sharpness of unchanged areas.
     */
    fun blendBackToOriginal(edited: Bitmap, originalCrop: Bitmap): Bitmap {
        val w = originalCrop.width; val h = originalCrop.height
        val scaled = try {
            if (edited.width == w && edited.height == h) edited
            else Bitmap.createScaledBitmap(edited, w, h, true)
        } catch (_: Throwable) { return edited }
        if (!OpenCvInit.ready) return scaled
        return try {
            val eMat = Mat(); val oMat = Mat(); val blur = Mat(); val detail = Mat()
            val outMat = Mat()
            try {
                Utils.bitmapToMat(scaled, eMat)
                Utils.bitmapToMat(originalCrop, oMat)
                Imgproc.GaussianBlur(oMat, blur, Size(0.0, 0.0), 3.0)
                Core.subtract(oMat, blur, detail)
                Core.addWeighted(eMat, 1.0, detail, 0.35, 0.0, outMat)
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(outMat, out); out
            } finally {
                eMat.release(); oMat.release(); blur.release(); detail.release(); outMat.release()
            }
        } catch (_: Throwable) { scaled }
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

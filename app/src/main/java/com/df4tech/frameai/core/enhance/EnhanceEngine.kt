package com.df4tech.frameai.core.enhance

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.df4tech.frameai.core.vision.OpenCvInit
import com.df4tech.frameai.domain.EnhanceParams
import com.df4tech.frameai.domain.NormRect
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Applies crop + classical enhancement on-device. OpenCV path when the
 * native lib loaded; honest ColorMatrix fallback otherwise (no CLAHE /
 * denoise / sharpen there — the UI summary comes from measured params,
 * and the fallback still honours exposure/contrast/saturation/WB).
 * Never throws to the caller: returns null on failure.
 */
object EnhanceEngine {

    /** Crop [source] to [crop] (normalized) and enhance. Result is a new bitmap. */
    fun cropAndEnhance(source: Bitmap, crop: NormRect, p: EnhanceParams): Bitmap? {
        return try {
            val straight = if (abs(p.straightenDeg) > 0.05f) rotate(source, p.straightenDeg) else source
            val cropped = cropBitmap(straight, crop) ?: return null
            if (straight !== source && straight !== cropped) straight.recycle()
            val out = enhance(cropped, p)
            if (out !== cropped) cropped.recycle()
            out
        } catch (_: Throwable) { null }
    }

    fun cropBitmap(source: Bitmap, crop: NormRect): Bitmap? {
        val c = crop.clamped()
        val x = (c.left * source.width).roundToInt().coerceIn(0, source.width - 1)
        val y = (c.top * source.height).roundToInt().coerceIn(0, source.height - 1)
        val w = (c.width * source.width).roundToInt().coerceIn(1, source.width - x)
        val h = (c.height * source.height).roundToInt().coerceIn(1, source.height - y)
        return try { Bitmap.createBitmap(source, x, y, w, h) } catch (_: Throwable) { null }
    }

    /**
     * Small candidate thumbnail. The editor composes these on the main
     * thread; copying the full 1600px crop there (x3 candidates) janks and
     * wastes native memory, so scale during the crop itself.
     */
    fun cropThumbnail(source: Bitmap, crop: NormRect, maxDim: Int = 320): Bitmap? {
        val c = crop.clamped()
        val x = (c.left * source.width).roundToInt().coerceIn(0, source.width - 1)
        val y = (c.top * source.height).roundToInt().coerceIn(0, source.height - 1)
        val w = (c.width * source.width).roundToInt().coerceIn(1, source.width - x)
        val h = (c.height * source.height).roundToInt().coerceIn(1, source.height - y)
        val scale = minOf(1f, maxDim.toFloat() / maxOf(w, h))
        return try {
            if (scale >= 1f) Bitmap.createBitmap(source, x, y, w, h)
            else Bitmap.createBitmap(source, x, y, w, h,
                android.graphics.Matrix().apply { postScale(scale, scale) }, true)
        } catch (_: Throwable) { null }
    }

    /**
     * [deg] is visual clockwise degrees (Android Matrix convention, what
     * EnhancePlanner produces). OpenCV getRotationMatrix2D uses the opposite
     * sign (positive = counter-clockwise), so the angle must be negated or
     * straightening doubles the horizon tilt instead of levelling it.
     */
    fun openCvRotationAngle(deg: Float): Double = -deg.toDouble()

    private fun rotate(source: Bitmap, deg: Float): Bitmap {
        if (OpenCvInit.ready) {
            try {
                val rgba = Mat(); val dst = Mat()
                try {
                    Utils.bitmapToMat(source, rgba)
                    val center = Point(source.width / 2.0, source.height / 2.0)
                    val m = Imgproc.getRotationMatrix2D(center, openCvRotationAngle(deg), 1.0)
                    Imgproc.warpAffine(rgba, dst, m, Size(source.width.toDouble(), source.height.toDouble()),
                        Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE, Scalar(0.0, 0.0, 0.0, 255.0))
                    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
                    Utils.matToBitmap(dst, out)
                    m.release()
                    return out
                } finally { rgba.release(); dst.release() }
            } catch (_: Throwable) { /* fall through */ }
        }
        return try {
            val matrix = android.graphics.Matrix().apply {
                postRotate(deg, source.width / 2f, source.height / 2f)
            }
            val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            out
        } catch (_: Throwable) { source }
    }

    fun enhance(source: Bitmap, p: EnhanceParams): Bitmap {
        if (OpenCvInit.ready) {
            try { return enhanceOpenCv(source, p) } catch (_: Throwable) { /* fallback */ }
        }
        return enhanceFallback(source, p)
    }

    private fun enhanceOpenCv(source: Bitmap, p: EnhanceParams): Bitmap {
        val rgba = Mat(); val bgr = Mat()
        val mats = mutableListOf<Mat>()
        fun track(m: Mat): Mat { mats += m; return m }
        try {
            Utils.bitmapToMat(source, rgba)
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
            var work = bgr

            // Denoise first (light, edge-preserving) so detail does not
            // amplify noise. v1.5.6 sigma diturunkan tajam
            // (18+30x -> 8+14x): bilateral lama menghaluskan tekstur
            // halus daun/kain/tulisan, kalah detail dari kamera bawaan.
            if (p.denoiseStrength > 0.03f) {
                val dst = track(Mat())
                val sigma = 8.0 + 14.0 * p.denoiseStrength
                Imgproc.bilateralFilter(work, dst, 5, sigma, sigma)
                work = dst
            }
            // White balance + exposure gains per channel (BGR order).
            val gains = doubleArrayOf(
                (p.blueGain * p.exposureGain).toDouble(),
                (p.greenGain * p.exposureGain).toDouble(),
                (p.redGain * p.exposureGain).toDouble(),
            )
            if (gains.any { abs(it - 1.0) > 0.01 }) {
                val channels = ArrayList<Mat>(); Core.split(work, channels)
                val scaled = channels.mapIndexed { i, ch ->
                    val dst = track(Mat())
                    ch.convertTo(dst, -1, gains[i], 0.0)
                    ch.release(); dst
                }
                val merged = track(Mat()); Core.merge(scaled, merged); work = merged
            }
            // Local contrast: CLAHE on L channel of LAB.
            if (p.claheClip > 0.1f) {
                val lab = track(Mat()); Imgproc.cvtColor(work, lab, Imgproc.COLOR_BGR2Lab)
                val channels = ArrayList<Mat>(); Core.split(lab, channels)
                val clahe = Imgproc.createCLAHE(p.claheClip.toDouble(), Size(8.0, 8.0))
                clahe.apply(channels[0], channels[0])
                val merged = track(Mat()); Core.merge(channels, merged)
                channels.forEach { it.release() }
                val back = track(Mat()); Imgproc.cvtColor(merged, back, Imgproc.COLOR_Lab2BGR)
                work = back
            }
            // Gentle linear contrast helper (the S-curve below does the
            // real work; v1.3.2 lowered this cap to avoid hard clipping).
            if (abs(p.contrastGain - 1f) > 0.01f) {
                val dst = track(Mat())
                work.convertTo(dst, -1, p.contrastGain.toDouble(),
                    127.5 * (1.0 - p.contrastGain))
                work = dst
            }
            // S-curve with measured black/white points (v1.3.2): luma
            // percentiles p1/p99 of THIS photo decide the bounded
            // stretch; endpoints stay fixed so highlights roll off
            // instead of clipping harder.
            if (p.curveAmount > 0.01f) {
                val gray = track(Mat())
                Imgproc.cvtColor(work, gray, Imgproc.COLOR_BGR2GRAY)
                val (p1, p99) = lumaPercentiles(gray)
                val (bp, wp) = ColorGrade.measuredPoints(p1, p99, p.curveAmount / 0.4f)
                val lut = track(lutMat(ColorGrade.curveLut(p.curveAmount, bp, wp)))
                val dst = track(Mat())
                Core.LUT(work, lut, dst)
                work = dst
            }
            // Saturation + selective vibrance via HSV S channel (v1.3.2).
            // Vibrance boosts weak colors most and protects saturated
            // ones; skin hues (mask below) receive only a fraction of
            // the vibrance so faces do not turn orange.
            if (abs(p.saturationGain - 1f) > 0.01f || p.vibranceAmount > 0.01f) {
                val hsv = track(Mat()); Imgproc.cvtColor(work, hsv, Imgproc.COLOR_BGR2HSV)
                val channels = ArrayList<Mat>(); Core.split(hsv, channels)
                if (abs(p.saturationGain - 1f) > 0.01f)
                    channels[1].convertTo(channels[1], -1, p.saturationGain.toDouble(), 0.0)
                if (p.vibranceAmount > 0.01f) {
                    val fullLut = track(lutMat(ColorGrade.vibranceLut(p.vibranceAmount)))
                    val sFull = track(Mat()); Core.LUT(channels[1], fullLut, sFull)
                    val skinLut = track(lutMat(ColorGrade.vibranceLut(
                        p.vibranceAmount * ColorGrade.SKIN_VIBRANCE_FRACTION)))
                    val sSkin = track(Mat()); Core.LUT(channels[1], skinLut, sSkin)
                    // Skin mask in HSV (OpenCV hue 0..179; skin ~8..24),
                    // feathered so the blend has no visible edge.
                    val mask = track(Mat())
                    Core.inRange(hsv, Scalar(6.0, 28.0, 55.0), Scalar(26.0, 200.0, 255.0), mask)
                    val feather = track(Mat())
                    Imgproc.GaussianBlur(mask, feather, Size(0.0, 0.0), 3.0)
                    val wSkin = track(Mat())
                    feather.convertTo(wSkin, CvType.CV_32FC1, 1.0 / 255.0)
                    val wFull = track(Mat())
                    Core.subtract(Mat(feather.rows(), feather.cols(), CvType.CV_32FC1,
                        Scalar(1.0)).also { track(it) }, wSkin, wFull)
                    val fFull = track(Mat()); sFull.convertTo(fFull, CvType.CV_32FC1)
                    val fSkin = track(Mat()); sSkin.convertTo(fSkin, CvType.CV_32FC1)
                    val partFull = track(Mat()); Core.multiply(fFull, wFull, partFull)
                    val partSkin = track(Mat()); Core.multiply(fSkin, wSkin, partSkin)
                    val blended = track(Mat()); Core.add(partFull, partSkin, blended)
                    blended.convertTo(channels[1], CvType.CV_8UC1)
                }
                val merged = track(Mat()); Core.merge(channels, merged)
                channels.forEach { it.release() }
                val back = track(Mat()); Imgproc.cvtColor(merged, back, Imgproc.COLOR_HSV2BGR)
                work = back
            }
            // Teal/orange split tone (Cinematic preset, v1.3.2):
            // per-channel LUTs in BGR order (ColorGrade returns RGB).
            if (p.splitToneAmount > 0.01f) {
                val luts = ColorGrade.splitToneLuts(p.splitToneAmount)
                val channels = ArrayList<Mat>(); Core.split(work, channels)
                val order = intArrayOf(2, 1, 0) // BGR channel i uses RGB lut[order[i]]
                val toned = channels.mapIndexed { i, ch ->
                    val lut = track(lutMat(luts[order[i]]))
                    val dst = track(Mat()); Core.LUT(ch, lut, dst)
                    ch.release(); dst
                }
                val merged = track(Mat()); Core.merge(toned, merged)
                work = merged
            }
            // v1.5.6 detail adaptif menggantikan unsharp lebar
            // (sigma 2,2 berhalo, lemah di tekstur halus): detail
            // radius ~1px diangkat bergerbang noise + pelindung
            // bayangan/highlight + batas kontribusi (DetailMath,
            // mask sama semua kanal agar warna tidak bergeser).
            val detailAmount = maxOf(p.detailAmount, p.sharpenAmount * 0.7f)
                .coerceIn(0f, 1f)
            if (detailAmount > 0.03f) {
                val blur = track(Mat())
                Imgproc.GaussianBlur(work, blur, Size(0.0, 0.0), 1.0)
                val detail = track(Mat())
                Core.subtract(work, blur, detail) // CV_8UC3 jenuh di 0..
                // Detail bertanda butuh float: hitung dari float.
                val workF = track(Mat()); work.convertTo(workF, CvType.CV_32FC3)
                val blurF = track(Mat()); blur.convertTo(blurF, CvType.CV_32FC3)
                val detailF = track(Mat()); Core.subtract(workF, blurF, detailF)
                val gray = track(Mat())
                Imgproc.cvtColor(work, gray, Imgproc.COLOR_BGR2GRAY)
                val grayF = track(Mat()); gray.convertTo(grayF, CvType.CV_32FC1)
                val absDetail = track(Mat())
                Imgproc.cvtColor(detail, absDetail, Imgproc.COLOR_BGR2GRAY)
                // |detail| luminansi dari float agar tanda tidak hilang:
                val detailGrayF = track(Mat())
                run {
                    val chans = ArrayList<Mat>(); Core.split(detailF, chans)
                    // BGR -> luminansi 0,114/0,587/0,299.
                    val acc = track(Mat(chans[0].rows(), chans[0].cols(),
                        CvType.CV_32FC1, Scalar(0.0)))
                    val wts = doubleArrayOf(0.114, 0.587, 0.299)
                    chans.forEachIndexed { i, ch ->
                        val part = track(Mat())
                        Core.multiply(ch, Scalar(wts[i]), part)
                        Core.add(acc, part, acc)
                        ch.release()
                    }
                    Core.absdiff(acc, Scalar(0.0), detailGrayF)
                }
                // Mask gerbang: noiseGate * shadow * highlight (DetailMath).
                fun ramp(src: Mat, lo: Double, hi: Double): Mat {
                    val m = track(Mat())
                    Core.subtract(src, Scalar(lo), m)
                    Core.multiply(m, Scalar(1.0 / (hi - lo)), m)
                    Core.min(m, Scalar(1.0), m)
                    Core.max(m, Scalar(0.0), m)
                    return m
                }
                val noiseGate = ramp(detailGrayF,
                    DetailMath.NOISE_FLOOR.toDouble(),
                    DetailMath.DETAIL_FULL.toDouble())
                val shadow = ramp(grayF, 18.0, 60.0)
                val highlightInv = track(Mat())
                grayF.convertTo(highlightInv, CvType.CV_32FC1, -1.0, 252.0)
                val highlight = ramp(highlightInv, 0.0, 28.0)
                val mask = track(Mat())
                Core.multiply(noiseGate, shadow, mask)
                Core.multiply(mask, highlight, mask)
                Core.multiply(mask, Scalar(1.6 * detailAmount), mask)
                // Terapkan mask yang sama ke tiap kanal + batas halo.
                val maskChans = listOf(mask, mask, mask)
                val mask3 = track(Mat()); Core.merge(maskChans, mask3)
                val contrib = track(Mat())
                Core.multiply(detailF, mask3, contrib)
                Core.min(contrib, Scalar.all(DetailMath.MAX_CONTRIBUTION.toDouble()), contrib)
                Core.max(contrib, Scalar.all(-DetailMath.MAX_CONTRIBUTION.toDouble()), contrib)
                val dstF = track(Mat()); Core.add(workF, contrib, dstF)
                val dst = track(Mat()); dstF.convertTo(dst, CvType.CV_8UC3)
                work = dst
            }
            if (p.vignetteAmount > 0.02f) {
                // Radial darkening mask (Cinematic/Mono presets).
                val rows = work.rows(); val cols = work.cols()
                val mask = track(Mat(rows, cols, CvType.CV_32FC1))
                val cx = cols / 2.0; val cy = rows / 2.0
                val maxD = kotlin.math.sqrt(cx * cx + cy * cy)
                val buf = FloatArray(cols)
                for (y in 0 until rows) {
                    for (x in 0 until cols) {
                        val d = kotlin.math.sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / maxD
                        buf[x] = (1.0 - p.vignetteAmount * d * d).toFloat().coerceIn(0.35f, 1f)
                    }
                    mask.put(y, 0, buf)
                }
                val f = track(Mat()); work.convertTo(f, CvType.CV_32FC3)
                val chans = ArrayList<Mat>(); Core.split(f, chans)
                val scaled = chans.map { ch -> val d = track(Mat()); Core.multiply(ch, mask, d); ch.release(); d }
                val mergedF = track(Mat()); Core.merge(scaled, mergedF)
                val dst = track(Mat()); mergedF.convertTo(dst, CvType.CV_8UC3)
                work = dst
            }
            val outRgba = track(Mat())
            Imgproc.cvtColor(work, outRgba, Imgproc.COLOR_BGR2RGBA)
            val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(outRgba, out)
            return out
        } finally {
            rgba.release(); bgr.release(); mats.forEach { try { it.release() } catch (_: Throwable) {} }
        }
    }

    /** 256-entry LUT as a 1x256 CV_8UC1 Mat for Core.LUT. */
    private fun lutMat(lut: IntArray): Mat {
        val m = Mat(1, 256, CvType.CV_8UC1)
        m.put(0, 0, ByteArray(256) { lut[it].coerceIn(0, 255).toByte() })
        return m
    }

    /** Measured luma percentiles p1/p99 (0..1) from the histogram. */
    private fun lumaPercentiles(gray: Mat): Pair<Float, Float> {
        val hist = Mat()
        try {
            Imgproc.calcHist(listOf(gray), org.opencv.core.MatOfInt(0), Mat(),
                hist, org.opencv.core.MatOfInt(256), org.opencv.core.MatOfFloat(0f, 256f))
            val total = gray.total().toDouble().coerceAtLeast(1.0)
            var cum = 0.0; var p1 = 0f; var p99 = 1f; var foundP1 = false
            for (i in 0 until 256) {
                cum += hist.get(i, 0)[0]
                if (!foundP1 && cum >= total * 0.01) { p1 = i / 255f; foundP1 = true }
                if (cum >= total * 0.99) { p99 = i / 255f; break }
            }
            return p1 to p99
        } catch (_: Throwable) {
            return 0f to 1f // no stretch when measurement fails
        } finally { hist.release() }
    }

    private fun enhanceFallback(source: Bitmap, p: EnhanceParams): Bitmap {
        return try {
            // No OpenCV: approximate the grade — vibrance folds into a
            // saturation boost, the S-curve into extra contrast. The UI
            // summary stays honest that this is the fallback path.
            val sat = ColorMatrix().apply {
                setSaturation(p.saturationGain * (1f + p.vibranceAmount * 0.5f))
            }
            val contrast = p.contrastGain * (1f + p.curveAmount * 0.35f)
            val gain = ColorMatrix(floatArrayOf(
                p.redGain * p.exposureGain * contrast, 0f, 0f, 0f, 127.5f * (1f - contrast),
                0f, p.greenGain * p.exposureGain * contrast, 0f, 0f, 127.5f * (1f - contrast),
                0f, 0f, p.blueGain * p.exposureGain * contrast, 0f, 127.5f * (1f - contrast),
                0f, 0f, 0f, 1f, 0f,
            ))
            gain.postConcat(sat)
            val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(gain) }
            Canvas(out).drawBitmap(source, 0f, 0f, paint)
            out
        } catch (_: Throwable) { source }
    }
}

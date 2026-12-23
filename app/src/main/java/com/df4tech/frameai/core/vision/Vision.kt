package com.df4tech.frameai.core.vision

import android.graphics.Bitmap
import android.graphics.Rect
import com.df4tech.frameai.domain.DetectedSubject
import com.df4tech.frameai.domain.NormRect
import com.df4tech.frameai.domain.SceneFeatures
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.imgproc.Imgproc
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

object OpenCvInit {
    @Volatile var ready: Boolean = false; private set
    @Synchronized fun init(): Boolean {
        if (ready) return true
        ready = try { OpenCVLoader.initLocal() } catch (t: Throwable) { false }
        return ready
    }
}

/** Bundled ML Kit object detection (on-device, offline). */
class ObjectDetectionEngine {
    // Native/model load failure must degrade to "no subjects", not crash the
    // ViewModel constructor before the crash reporter can even be read.
    private val detector = try {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build()
        )
    } catch (_: Throwable) { null }
    val available: Boolean get() = detector != null

    suspend fun detect(image: InputImage, uprightWidth: Int, uprightHeight: Int): List<DetectedSubject> {
        val det = detector ?: return emptyList()
        // A hung ML Kit task must not freeze live analysis (busy flag) or
        // the editor loading state forever; degrade to "no subjects".
        return withTimeoutOrNull(10_000) { suspendCancellableCoroutine { cont ->
            det.process(image)
                .addOnSuccessListener { objects ->
                    val out = objects.mapNotNull { o ->
                        val b: Rect = o.boundingBox
                        if (uprightWidth <= 0 || uprightHeight <= 0) return@mapNotNull null
                        val label = o.labels.maxByOrNull { it.confidence }
                        DetectedSubject(
                            box = NormRect(
                                b.left.toFloat() / uprightWidth, b.top.toFloat() / uprightHeight,
                                b.right.toFloat() / uprightWidth, b.bottom.toFloat() / uprightHeight,
                            ).clamped(),
                            label = label?.text,
                            confidence = label?.confidence ?: 0.55f,
                            trackingId = o.trackingId,
                        )
                    }.filter { it.box.area > 0.002f }
                    if (cont.isActive) cont.resume(out)
                }
                .addOnFailureListener { if (cont.isActive) cont.resume(emptyList()) }
        } } ?: emptyList()
    }

    // Fase 1 audit: client single-image dipakai ulang, bukan dibuat
    // dan ditutup pada setiap pembukaan editor.
    private val stillDetector by lazy {
        try {
            ObjectDetection.getClient(
                ObjectDetectorOptions.Builder()
                    .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                    .enableMultipleObjects()
                    .enableClassification()
                    .build()
            )
        } catch (_: Throwable) { null }
    }

    /** Still-photo detection for the editor (single-image mode, bundled model). */
    suspend fun detectBitmap(bitmap: Bitmap): List<DetectedSubject> {
        val det = stillDetector ?: return emptyList()
        return try {
            withTimeoutOrNull(15_000) { suspendCancellableCoroutine { cont ->
                det.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { objects ->
                        val out = objects.mapNotNull { o ->
                            val b: Rect = o.boundingBox
                            if (bitmap.width <= 0 || bitmap.height <= 0) return@mapNotNull null
                            val label = o.labels.maxByOrNull { it.confidence }
                            DetectedSubject(
                                box = NormRect(
                                    b.left.toFloat() / bitmap.width, b.top.toFloat() / bitmap.height,
                                    b.right.toFloat() / bitmap.width, b.bottom.toFloat() / bitmap.height,
                                ).clamped(),
                                label = label?.text,
                                confidence = label?.confidence ?: 0.55f,
                                trackingId = o.trackingId,
                            )
                        }.filter { it.box.area > 0.002f }
                        if (cont.isActive) cont.resume(out)
                    }
                    .addOnFailureListener { if (cont.isActive) cont.resume(emptyList()) }
            } } ?: emptyList()
        } catch (_: Throwable) { emptyList() }
    }

    fun close() {
        try { detector?.close() } catch (_: Throwable) {}
        try { stillDetector?.close() } catch (_: Throwable) {}
    }
}

/** Temporal stabilization: exponential smoothing matched by tracking id / proximity. */
class SubjectTracker {
    private var prev: List<DetectedSubject> = emptyList()
    fun stabilize(current: List<DetectedSubject>): List<DetectedSubject> {
        val out = current.map { c ->
            val p = prev.minByOrNull { abs(it.box.centerX - c.box.centerX) + abs(it.box.centerY - c.box.centerY) }
            if (p != null && abs(p.box.centerX - c.box.centerX) < 0.15f && abs(p.box.centerY - c.box.centerY) < 0.15f) {
                val a = 0.55f
                fun mix(x: Float, y: Float) = x + a * (y - x)
                c.copy(box = NormRect(mix(p.box.left, c.box.left), mix(p.box.top, c.box.top),
                    mix(p.box.right, c.box.right), mix(p.box.bottom, c.box.bottom)))
            } else c
        }
        prev = out
        return out
    }
}

object ImageFeatureExtractor {
    /** OpenCV pipeline; falls back to luma statistics if native lib unavailable. */
    fun extract(bitmap: Bitmap): SceneFeatures {
        if (OpenCvInit.ready) {
            try { return extractOpenCv(bitmap) } catch (_: Throwable) { /* fall through */ }
        }
        return extractFallback(bitmap)
    }

    private fun extractOpenCv(bitmap: Bitmap): SceneFeatures {
        val rgba = Mat(); val gray = Mat(); val edges = Mat()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            val mean = MatOfDouble(); val std = MatOfDouble()
            Core.meanStdDev(gray, mean, std)
            val brightness = (mean.get(0, 0)[0] / 255.0).toFloat()
            val contrast = (std.get(0, 0)[0] / 90.0).toFloat().coerceIn(0f, 1f)
            Imgproc.Canny(gray, edges, 60.0, 160.0)
            val edgeDensity = (Core.countNonZero(edges).toDouble() / edges.total()).toFloat()
            // Laplacian variance -> sharpness
            val lap = Mat(); Imgproc.Laplacian(gray, lap, CvType.CV_64F)
            val lapStd = MatOfDouble(); Core.meanStdDev(lap, MatOfDouble(), lapStd)
            val sharpness = (lapStd.get(0, 0)[0] / 45.0).toFloat().coerceIn(0f, 1f); lap.release()
            // Mass distribution from edge map halves
            val w = edges.cols(); val h = edges.rows()
            val left = edges.submat(0, h, 0, w / 2); val top = edges.submat(0, h / 2, 0, w)
            val totalEdge = maxOf(1, Core.countNonZero(edges))
            val leftMass = Core.countNonZero(left).toFloat() / totalEdge
            val topMass = Core.countNonZero(top).toFloat() / totalEdge
            val bottom = edges.submat(h * 2 / 3, h, 0, w)
            val foreground = (Core.countNonZero(bottom).toFloat() / maxOf(1, bottom.total().toInt()) * 6f).coerceIn(0f, 1f)
            left.release(); top.release(); bottom.release()
            // Colorfulness: std of RG / YB opponent channels (Hasler & Suesstrunk, simplified)
            val channels = ArrayList<Mat>(); Core.split(rgba, channels)
            fun stdOf(m: Mat): Double { val s = MatOfDouble(); Core.meanStdDev(m, MatOfDouble(), s); return s.get(0, 0)[0] }
            val colorfulness = ((stdOf(channels[0]) + stdOf(channels[1]) + stdOf(channels[2])) / 3.0 / 70.0)
                .toFloat().coerceIn(0f, 1f)
            fun meanOf(m: Mat): Float = (Core.mean(m).`val`[0] / 255.0).toFloat().coerceIn(0f, 1f)
            // RGBA channel order.
            val redMean = meanOf(channels[0]); val greenMean = meanOf(channels[1]); val blueMean = meanOf(channels[2])
            channels.forEach { it.release() }
            val (horizonY, tilt) = HorizonDetector.detect(edges)
            return SceneFeatures(brightness, contrast, (edgeDensity * 5f).coerceIn(0f, 1f), sharpness,
                colorfulness, horizonY, tilt, leftMass, topMass, foreground, "opencv", redMean, greenMean, blueMean)
        } finally { rgba.release(); gray.release(); edges.release() }
    }

    private fun extractFallback(bitmap: Bitmap): SceneFeatures {
        val small = Bitmap.createScaledBitmap(bitmap, 64, 64, true)
        var sum = 0.0; var sumSq = 0.0; var left = 0.0; var top = 0.0; var grad = 0.0
        var rSum = 0.0; var gSum = 0.0; var bSum = 0.0
        val px = IntArray(64 * 64); small.getPixels(px, 0, 64, 0, 0, 64, 64)
        fun luma(c: Int) = (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)) / 255.0
        for (y in 0 until 64) for (x in 0 until 64) {
            val c = px[y * 64 + x]
            rSum += ((c shr 16) and 0xFF) / 255.0; gSum += ((c shr 8) and 0xFF) / 255.0; bSum += (c and 0xFF) / 255.0
            val l = luma(c); sum += l; sumSq += l * l
            if (x < 32) left += l; if (y < 32) top += l
            if (x > 0) grad += abs(l - luma(px[y * 64 + x - 1]))
        }
        val n = 4096.0; val mean = sum / n
        val sd = sqrt(maxOf(0.0, sumSq / n - mean * mean))
        return SceneFeatures(mean.toFloat(), (sd * 2.6).toFloat().coerceIn(0f, 1f),
            (grad / n * 6).toFloat().coerceIn(0f, 1f), 0.5f, 0.4f, null, null,
            (left / maxOf(0.001, sum)).toFloat(), (top / maxOf(0.001, sum)).toFloat(), 0.3f, "luma-fallback",
            (rSum / n).toFloat(), (gSum / n).toFloat(), (bSum / n).toFloat())
    }
}

object HorizonDetector {
    /** Hough lines -> near-horizontal cluster. Returns (y, tiltDeg) or (null,null) if unreliable. */
    fun detect(edges: Mat): Pair<Float?, Float?> {
        val lines = Mat()
        try {
            Imgproc.HoughLinesP(edges, lines, 1.0, Math.PI / 180, 60, edges.cols() * 0.25, 12.0)
            if (lines.rows() == 0) return null to null
            val candidates = ArrayList<Triple<Float, Float, Float>>() // y, tilt, length
            for (i in 0 until lines.rows()) {
                val v = lines.get(i, 0) ?: continue
                val x1 = v[0]; val y1 = v[1]; val x2 = v[2]; val y2 = v[3]
                val len = sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1))
                if (len < edges.cols() * 0.22) continue
                val tilt = Math.toDegrees(atan2(y2 - y1, x2 - x1)).toFloat()
                val normTilt = when { tilt > 90 -> tilt - 180; tilt < -90 -> tilt + 180; else -> tilt }
                if (abs(normTilt) <= 14f) candidates.add(Triple(((y1 + y2) / 2 / edges.rows()).toFloat(), normTilt, len.toFloat()))
            }
            if (candidates.size < 2) return null to null
            val totalLen = candidates.sumOf { it.third.toDouble() }
            val y = candidates.sumOf { (it.first * it.third).toDouble() } / totalLen
            val tilt = candidates.sumOf { (it.second * it.third).toDouble() } / totalLen
            val spread = candidates.maxOf { abs(it.first - y) }
            if (spread > 0.22) return null to null // inconsistent cluster -> unreliable
            return y.toFloat().coerceIn(0f, 1f) to tilt.toFloat()
        } catch (_: Throwable) { return null to null } finally { lines.release() }
    }
}

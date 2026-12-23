package com.df4tech.frameai.core.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.df4tech.frameai.core.perf.PerformanceLogic
import com.df4tech.frameai.core.perf.PerformanceProfile
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * v1.5.6 kualitas jepret: mode kualitas maksimum + JPEG 97 +
 * resolusi 4:3 tertinggi yang masuk akal. Rantai lama
 * MINIMIZE_LATENCY + JPEG 92 melewatkan pemrosesan kualitas HAL
 * dan memakan detail halus dibanding kamera bawaan.
 */
object CaptureQuality {
    const val JPEG_QUALITY = 97
    const val BOUND_WIDTH = 4000
    const val BOUND_HEIGHT = 3000
}

class CameraController(private val context: Context) {
    /** ISO + waktu eksposur nyata dari CaptureResult (bila HAL memberi). */
    @Volatile var onExposureSample: ((iso: Int?, exposureMs: Float?) -> Unit)? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var imageCapture: ImageCapture? = null
    private var analysisExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var closed = false
    var lensFacing: Int = CameraSelector.LENS_FACING_BACK; private set
    var flashOn: Boolean = false; private set
    @Volatile private var targetRotation: Int = Surface.ROTATION_0

    fun bind(owner: LifecycleOwner, previewView: PreviewView, analyzer: ImageAnalysis.Analyzer,
             onError: (String) -> Unit,
             profile: PerformanceProfile = PerformanceProfile.TINGGI) {
        if (closed || analysisExecutor.isShutdown) {
            analysisExecutor = Executors.newSingleThreadExecutor(); closed = false
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                // Never unbind the running camera for a lens that does not exist
                // (e.g. no front camera): check first, fall back to the other lens.
                var selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                if (!provider.hasCamera(selector)) {
                    val other = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                        CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                    val otherSelector = CameraSelector.Builder().requireLensFacing(other).build()
                    if (provider.hasCamera(otherSelector)) {
                        lensFacing = other
                        selector = otherSelector
                    } else {
                        onError("Kamera yang dipilih tidak tersedia di perangkat ini")
                        return@addListener
                    }
                }
                // v1.5.8 viewfinder mulus: pratinjau dibatasi
                // 1920x1080 16:9 (cukup tajam di layar HP, beban
                // GPU/ISP jauh di bawah pratinjau resolusi penuh)
                // dan target FPS tertinggi yang HAL nyatakan aman
                // (60 bila tersedia, selain itu 30). Kualitas
                // jepretan tidak disentuh: ImageCapture tetap
                // jalur v1.5.6. Analisis subjek tetap 640x480
                // KEEP_ONLY_LATEST di thread tunggal ter-throttle.
                val previewBuilder = Preview.Builder()
                    .setTargetRotation(targetRotation)
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(
                                AspectRatioStrategy
                                    .RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(ResolutionStrategy(
                                Size(profile.previewWidth, profile.previewHeight),
                                ResolutionStrategy
                                    .FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                            .build())
                // Sinyal cahaya nyata untuk mode Adaptif: ISO +
                // eksposur per frame preview, bila HAL menyediakannya.
                try {
                    Camera2Interop.Extender(previewBuilder)
                        .setSessionCaptureCallback(
                            object : CameraCaptureSession.CaptureCallback() {
                                override fun onCaptureCompleted(
                                    session: CameraCaptureSession,
                                    request: CaptureRequest,
                                    result: TotalCaptureResult,
                                ) {
                                    try {
                                        val iso = result.get(
                                            CaptureResult.SENSOR_SENSITIVITY)
                                        val expNs = result.get(
                                            CaptureResult.SENSOR_EXPOSURE_TIME)
                                        onExposureSample?.invoke(iso,
                                            expNs?.let { it / 1_000_000f })
                                    } catch (_: Throwable) {}
                                }
                            })
                    // Target FPS pratinjau dari rentang yang HAL
                    // nyatakan: pilih rentang berujung 60 dengan
                    // lantai <=30 agar AE tetap bebas di cahaya
                    // rendah; tidak ada -> 30; tidak didukung ->
                    // biarkan bawaan HAL.
                    try {
                        val info = provider.availableCameraInfos.firstOrNull {
                            try {
                                Camera2CameraInfo.from(it)
                                    .getCameraCharacteristic(
                                        CameraCharacteristics.LENS_FACING) ==
                                    if (lensFacing ==
                                        CameraSelector.LENS_FACING_BACK)
                                        CameraCharacteristics.LENS_FACING_BACK
                                    else CameraCharacteristics.LENS_FACING_FRONT
                            } catch (_: Throwable) { false }
                        }
                        val ranges = info?.let {
                            Camera2CameraInfo.from(it).getCameraCharacteristic(
                                CameraCharacteristics
                                    .CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                        }
                        val fps = PreviewSmoothness.pickFpsRange(
                                    ranges?.map { it.lower to it.upper },
                                    profile.previewFpsCap)
                                    ?.let { Range(it.first, it.second) }
                        if (fps != null) {
                            Camera2Interop.Extender(previewBuilder)
                                .setCaptureRequestOption(
                                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                    fps)
                        }
                    } catch (_: Throwable) { /* bonus kelancaran saja */ }
                } catch (_: Throwable) { /* universal: tanpa sinyal ini tetap jalan */ }
                preview = previewBuilder.build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }
                analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(profile.analysisWidth, profile.analysisHeight))
                    .setTargetRotation(targetRotation)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build().also { it.setAnalyzer(analysisExecutor, analyzer) }
                val captureBuilder = ImageCapture.Builder()
                    .setTargetRotation(targetRotation)
                    // v1.5.6: kualitas maksimum (bukan minimize
                    // latency) + JPEG 97 + resolusi 4:3 setinggi
                    // yang tersedia mendekati 4000x3000.
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setJpegQuality(CaptureQuality.JPEG_QUALITY)
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(
                                AspectRatioStrategy
                                    .RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(ResolutionStrategy(
                                Size(CaptureQuality.BOUND_WIDTH,
                                    CaptureQuality.BOUND_HEIGHT),
                                ResolutionStrategy
                                    .FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                            .build())
                    .setFlashMode(if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                // Edge/NR kualitas tinggi HANYA bila HAL menyatakan
                // mendukungnya (deteksi dari kamera searah lensa);
                // tidak didukung = tidak dipaksa, universal tetap.
                try {
                    val info = provider.availableCameraInfos.firstOrNull {
                        try {
                            Camera2CameraInfo.from(it).getCameraCharacteristic(
                                CameraCharacteristics.LENS_FACING) ==
                                if (lensFacing ==
                                    CameraSelector.LENS_FACING_BACK)
                                    CameraCharacteristics.LENS_FACING_BACK
                                else CameraCharacteristics.LENS_FACING_FRONT
                        } catch (_: Throwable) { false }
                    }
                    if (info != null) {
                        val c2 = Camera2CameraInfo.from(info)
                        val extender = Camera2Interop.Extender(captureBuilder)
                        val edgeModes = c2.getCameraCharacteristic(
                            CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
                        if (edgeModes?.contains(
                                CaptureRequest.EDGE_MODE_HIGH_QUALITY) == true) {
                            extender.setCaptureRequestOption(
                                CaptureRequest.EDGE_MODE,
                                CaptureRequest.EDGE_MODE_HIGH_QUALITY)
                        }
                        val nrModes = c2.getCameraCharacteristic(
                            CameraCharacteristics
                                .NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
                        if (nrModes?.contains(CaptureRequest
                                .NOISE_REDUCTION_MODE_HIGH_QUALITY) == true) {
                            extender.setCaptureRequestOption(
                                CaptureRequest.NOISE_REDUCTION_MODE,
                                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                        }
                    }
                } catch (_: Throwable) { /* bonus saja, bukan syarat */ }
                imageCapture = captureBuilder.build()
                provider.unbindAll()
                camera = provider.bindToLifecycle(owner, selector, preview, analysis, imageCapture)
                // Flash preference may come from the other lens; if this lens has
                // no flash unit, capture must not request FLASH_MODE_ON.
                if (flashOn && !hasFlashUnit()) {
                    imageCapture?.flashMode = ImageCapture.FLASH_MODE_OFF
                }
            } catch (t: Throwable) { onError("Kamera tidak tersedia: ${t.message}") }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Fase 1 audit: thread analisis tidak boleh hidup melewati layar
     *  kamera. bind() berikutnya membuat executor baru bila perlu. */
    fun close() {
        closed = true
        try { analysis?.clearAnalyzer() } catch (_: Throwable) {}
        try { analysisExecutor.shutdownNow() } catch (_: Throwable) {}
        onExposureSample = null
    }

    fun toggleLens(owner: LifecycleOwner, previewView: PreviewView, analyzer: ImageAnalysis.Analyzer,
                   onError: (String) -> Unit,
                   profile: PerformanceProfile = PerformanceProfile.TINGGI) {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        bind(owner, previewView, analyzer, onError, profile)
    }

    /** Rotation changes are handled by the activity (configChanges), so the
     *  use cases must be told explicitly or preview/analysis/capture rotate wrong. */
    fun setTargetRotation(rotation: Int) {
        targetRotation = rotation
        try {
            preview?.targetRotation = rotation
            analysis?.targetRotation = rotation
            imageCapture?.targetRotation = rotation
        } catch (_: Throwable) {}
    }

    fun hasFlashUnit(): Boolean = try {
        camera?.cameraInfo?.hasFlashUnit() ?: false
    } catch (_: Throwable) { false }

    /** Returns true when the requested flash state is actually in effect. */
    fun setFlash(on: Boolean): Boolean {
        flashOn = on
        val effective = !on || hasFlashUnit()
        imageCapture?.flashMode =
            if (on && effective) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        try { camera?.cameraControl?.enableTorch(false) } catch (_: Throwable) {}
        return effective
    }

    fun tapFocus(previewView: PreviewView, x: Float, y: Float) {
        try {
            val factory = previewView.meteringPointFactory
            val point = factory.createPoint(x, y)
            val action = androidx.camera.core.FocusMeteringAction.Builder(point).build()
            camera?.cameraControl?.startFocusAndMetering(action)
        } catch (_: Throwable) {}
    }

    suspend fun capture(): Uri? = withTimeoutOrNull(20_000) {
        suspendCancellableCoroutine { cont ->
            val capture = imageCapture ?: run { cont.resume(null); return@suspendCancellableCoroutine }
            val name = "LARAS_${System.currentTimeMillis()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/LARAS")
            }
            val options = ImageCapture.OutputFileOptions.Builder(
                context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build()
            capture.takePicture(options, ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        if (cont.isActive) cont.resume(output.savedUri)
                    }
                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resume(null)
                    }
                })
        }
    }

    /**
     * Burst pendek untuk mode Adaptif: jepret [count] frame berurutan
     * (masing-masing tersimpan MediaStore), berhenti bila [cancelled].
     * Kembalikan URI yang berhasil; penumpukan/fallback di pemanggil.
     */
    suspend fun captureBurst(count: Int, cancelled: () -> Boolean,
                             onProgress: (Int, Int) -> Unit): List<Uri> {
        val uris = mutableListOf<Uri>()
        for (i in 0 until count) {
            if (cancelled()) break
            val uri = capture() ?: break
            uris += uri
            onProgress(uris.size, count)
        }
        return uris
    }
}

object FrameConverter {
    /**
     * Pack YUV_420_888 planes into NV21 respecting row/pixel strides.
     * NV21 = Y plane followed by interleaved V,U pairs. Ignoring strides or
     * concatenating whole U/V buffers produces garbled chroma (and skewed
     * luma when rows are padded), which is what most devices would feed us.
     * Pure function so it is unit-testable on the JVM.
     */
    fun packNv21(
        y: ByteArray, u: ByteArray, v: ByteArray,
        width: Int, height: Int,
        yRowStride: Int, yPixelStride: Int,
        uRowStride: Int, uPixelStride: Int,
        vRowStride: Int, vPixelStride: Int,
    ): ByteArray {
        val chromaW = (width + 1) / 2
        val chromaH = (height + 1) / 2
        val out = ByteArray(width * height + 2 * chromaW * chromaH)
        var o = 0
        for (row in 0 until height) {
            val base = row * yRowStride
            if (yPixelStride == 1) {
                System.arraycopy(y, base, out, o, width); o += width
            } else {
                for (col in 0 until width) out[o++] = y[base + col * yPixelStride]
            }
        }
        for (row in 0 until chromaH) {
            val uBase = row * uRowStride
            val vBase = row * vRowStride
            for (col in 0 until chromaW) {
                out[o++] = v[vBase + col * vPixelStride]
                out[o++] = u[uBase + col * uPixelStride]
            }
        }
        return out
    }

    /** YUV ImageProxy -> upright Bitmap (small, for features + candidate previews). */
    fun toUprightBitmap(proxy: ImageProxy, maxDim: Int = 320): Bitmap? {
        return try {
            fun planeBytes(index: Int): ByteArray {
                val buffer = proxy.planes[index].buffer.duplicate()
                buffer.rewind()
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                return bytes
            }
            val yPlane = proxy.planes[0]; val uPlane = proxy.planes[1]; val vPlane = proxy.planes[2]
            val nv21 = packNv21(
                planeBytes(0), planeBytes(1), planeBytes(2),
                proxy.width, proxy.height,
                yPlane.rowStride, yPlane.pixelStride,
                uPlane.rowStride, uPlane.pixelStride,
                vPlane.rowStride, vPlane.pixelStride,
            )
            val yuv = android.graphics.YuvImage(nv21, android.graphics.ImageFormat.NV21, proxy.width, proxy.height, null)
            val out = java.io.ByteArrayOutputStream()
            yuv.compressToJpeg(android.graphics.Rect(0, 0, proxy.width, proxy.height), 80, out)
            val bmp = android.graphics.BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size()) ?: return null
            val rot = proxy.imageInfo.rotationDegrees
            val rotated = if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            } else bmp
            val scale = maxDim.toFloat() / maxOf(rotated.width, rotated.height)
            if (scale < 1f) Bitmap.createScaledBitmap(rotated,
                (rotated.width * scale).toInt().coerceAtLeast(1),
                (rotated.height * scale).toInt().coerceAtLeast(1), true) else rotated
        } catch (_: Throwable) { null }
    }
}

/**
 * v1.5.8 pilihan rentang FPS pratinjau murni (teruji JVM):
 * utamakan rentang berakhir 60 berlantai <=30 (mulus, AE bebas
 * turun di cahaya rendah), lalu berakhir >=30 berlantai terendah.
 */
object PreviewSmoothness {
    fun pickFpsRange(ranges: List<Pair<Int, Int>>?,
                     cap: Int = 0): Pair<Int, Int>? =
        PerformanceLogic.pickFpsRange(ranges, cap)
}

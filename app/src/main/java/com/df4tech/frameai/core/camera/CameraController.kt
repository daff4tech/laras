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
    /** v1.5.12 rentang zoom nyata perangkat (min, maks) sesudah bind. */
    @Volatile var onZoomRange: ((min: Float, max: Float) -> Unit)? = null
    /** v1.5.12 rentang kompensasi EV (minIndex, maxIndex, langkah). */
    @Volatile var onExposureRange: ((min: Int, max: Int, step: Float) -> Unit)? = null
    /** v1.5.13 keadaan kunci AF/AE berubah dari sisi controller
     *  (lepas/terapkan ulang sesudah rebind) agar label UI jujur. */
    @Volatile var onAfAeLockChanged: ((AfAeLock) -> Unit)? = null
    @Volatile private var lastFocusPoint: androidx.camera.core.MeteringPoint? = null
    // v1.5.13 target pilihan pengguna disimpan di controller dan
    // diterapkan ulang di akhir bind(): rebind (ganti lensa/profil)
    // tidak lagi mengembalikan kamera ke zoom 1x / EV 0 sementara
    // UI tetap menampilkan pilihan lama, dan pilihan yang dibuat
    // selama bind async belum selesai tidak hilang.
    @Volatile private var targetZoomRatio: Float = 1f
    @Volatile private var targetEvIndex: Int = 0
    @Volatile private var lastSentZoom: Float? = null
    @Volatile private var lockState: AfAeLock = AfAeLock.OFF
    @Volatile private var lockPoint: androidx.camera.core.MeteringPoint? = null
    /** Lensa hasil bind terakhir yang berhasil; null = belum pernah. */
    @Volatile private var boundLensFacing: Int? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var imageCapture: ImageCapture? = null
    private var analysisExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var closed = false
    var lensFacing: Int = CameraSelector.LENS_FACING_BACK; private set
    var flashOn: Boolean = false; private set
    @Volatile private var targetRotation: Int = Surface.ROTATION_0

    /** Tingkat bind terakhir yang dicoba (StartupLogic). */
    @Volatile var currentBindLevel: Int = StartupLogic.LEVEL_FULL
        private set

    fun bind(owner: LifecycleOwner, previewView: PreviewView, analyzer: ImageAnalysis.Analyzer,
             onError: (String) -> Unit,
             profile: PerformanceProfile = PerformanceProfile.TINGGI,
             startLevel: Int = StartupLogic.LEVEL_FULL) {
        val level = startLevel.coerceIn(
            StartupLogic.LEVEL_FULL, StartupLogic.MAX_LEVEL)
        currentBindLevel = level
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
                                if (level == StartupLogic.LEVEL_FULL)
                                    Size(profile.previewWidth, profile.previewHeight)
                                else Size(1280, 720),
                                ResolutionStrategy
                                    .FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                            .build())
                // Sinyal cahaya nyata untuk mode Adaptif: ISO +
                // eksposur per frame preview, bila HAL menyediakannya.
                try {
                    if (StartupLogic.useHalExtras(level))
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
                    // v1.5.18: hanya tingkat FULL; tingkat kompatibel
                    // melepas semua opsi HAL tambahan ini.
                    try {
                        if (!StartupLogic.useHalExtras(level))
                            throw IllegalStateException("mode kompatibel")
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
                        // v1.5.14 stabilisasi HAL untuk preview:
                        // EIS (CONTROL_VIDEO_STABILIZATION) + OIS
                        // hanya bila karakteristik kamera
                        // menyatakan mendukungnya — tidak dipaksa
                        // ke HAL yang tidak punya modenya. Ini
                        // stabilisasi sungguhan di ISP/lensa,
                        // menggantikan peran kompensasi display
                        // yang kini sangat diredam.
                        if (info != null) {
                            val c2 = Camera2CameraInfo.from(info)
                            val modes = HalStabilizationLogic.pick(
                                c2.getCameraCharacteristic(
                                    CameraCharacteristics
                                        .CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                                    ?.toList(),
                                c2.getCameraCharacteristic(
                                    CameraCharacteristics
                                        .LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                                    ?.toList())
                            val ext = Camera2Interop.Extender(previewBuilder)
                            if (modes.videoStabilization) {
                                ext.setCaptureRequestOption(
                                    CaptureRequest
                                        .CONTROL_VIDEO_STABILIZATION_MODE,
                                    CaptureRequest
                                        .CONTROL_VIDEO_STABILIZATION_MODE_ON)
                            }
                            if (modes.opticalStabilization) {
                                ext.setCaptureRequestOption(
                                    CaptureRequest
                                        .LENS_OPTICAL_STABILIZATION_MODE,
                                    CaptureRequest
                                        .LENS_OPTICAL_STABILIZATION_MODE_ON)
                            }
                        }
                    } catch (_: Throwable) { /* bonus kelancaran saja */ }
                } catch (_: Throwable) { /* universal: tanpa sinyal ini tetap jalan */ }
                preview = previewBuilder.build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }
                // v1.5.18 tingkat SAFE: tanpa analisis subjek —
                // kamera tetap bisa preview + jepret.
                analysis = if (!StartupLogic.useAnalysis(level)) null
                else ImageAnalysis.Builder()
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
                    .setCaptureMode(
                        if (level == StartupLogic.LEVEL_FULL)
                            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                        else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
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
                    if (!StartupLogic.useHalExtras(level))
                        throw IllegalStateException("mode kompatibel")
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
                        // v1.5.14 OIS jepretan bila lensa
                        // mendukungnya (EIS video tidak berlaku
                        // untuk foto diam).
                        val oisModes = c2.getCameraCharacteristic(
                            CameraCharacteristics
                                .LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                        if (HalStabilizationLogic.pick(null,
                                oisModes?.toList()).opticalStabilization) {
                            extender.setCaptureRequestOption(
                                CaptureRequest
                                    .LENS_OPTICAL_STABILIZATION_MODE,
                                CaptureRequest
                                    .LENS_OPTICAL_STABILIZATION_MODE_ON)
                        }
                    }
                } catch (_: Throwable) { /* bonus saja, bukan syarat */ }
                imageCapture = captureBuilder.build()
                provider.unbindAll()
                camera = if (analysis != null)
                    provider.bindToLifecycle(owner, selector, preview, analysis, imageCapture)
                else
                    provider.bindToLifecycle(owner, selector, preview, imageCapture)
                // Flash preference may come from the other lens; if this lens has
                // no flash unit, capture must not request FLASH_MODE_ON.
                if (flashOn && !hasFlashUnit()) {
                    imageCapture?.flashMode = ImageCapture.FLASH_MODE_OFF
                }
                // v1.5.13 terapkan ulang target zoom/EV pilihan
                // pengguna ke kamera hasil bind (dijepit rentang
                // nyata lensa ini; nilai terjepit diadopsi sebagai
                // target baru agar selaras penjepitan UI), lalu
                // kunci AF/AE: hanya untuk kamera yang sama,
                // kamera berbeda = lepas + titik lama dibersihkan.
                val sameCamera = boundLensFacing == lensFacing
                boundLensFacing = lensFacing
                if (!sameCamera) {
                    lastFocusPoint = null
                    lockPoint = null
                }
                var zoomMin = 1f; var zoomMax = 1f
                try {
                    val zs = camera?.cameraInfo?.zoomState?.value
                    if (zs != null) { zoomMin = zs.minZoomRatio; zoomMax = zs.maxZoomRatio }
                } catch (_: Throwable) {}
                try {
                    val applyZoom = RebindLogic.zoomToApply(
                        targetZoomRatio, zoomMax)
                    targetZoomRatio = applyZoom
                    camera?.cameraControl?.setZoomRatio(applyZoom)
                    lastSentZoom = applyZoom
                } catch (_: Throwable) {}
                var evMin = 0; var evMax = 0; var evStep = 0f
                var evSupported = false
                try {
                    val es = camera?.cameraInfo?.exposureState
                    if (es != null && es.isExposureCompensationSupported) {
                        evSupported = true
                        evMin = es.exposureCompensationRange.lower
                        evMax = es.exposureCompensationRange.upper
                        evStep = es.exposureCompensationStep.toFloat()
                    }
                } catch (_: Throwable) {}
                try {
                    val applyEv = RebindLogic.evIndexToApply(
                        targetEvIndex, evMin, evMax, evSupported)
                    targetEvIndex = applyEv
                    if (evSupported) camera?.cameraControl
                        ?.setExposureCompensationIndex(applyEv)
                } catch (_: Throwable) {}
                val previousLock = lockState
                val reapplyResult = if (RebindLogic.shouldReapplyLock(
                        sameCamera, previousLock)) {
                    val point = lockPoint
                    val cam = camera
                    if (point != null && cam != null)
                        applyLockMetering(cam, point)
                    else AfAeLock.UNSUPPORTED
                } else null
                val finalLock = RebindLogic.lockAfterRebind(
                    sameCamera, previousLock, reapplyResult)
                if (finalLock != previousLock) {
                    lockState = finalLock
                    if (!AfAeLogic.isLocked(finalLock)) lockPoint = null
                    try { onAfAeLockChanged?.invoke(finalLock) }
                    catch (_: Throwable) {}
                }
                // v1.5.12 laporkan kemampuan zoom + EV nyata agar UI
                // jujur (slider maks 10x atau maks perangkat).
                onZoomRange?.invoke(zoomMin, zoomMax)
                onExposureRange?.invoke(evMin, evMax, evStep)
            } catch (t: Throwable) {
                // v1.5.18: bind gagal tidak langsung menyerah —
                // naik tingkat kompatibilitas dan coba lagi.
                val next = StartupLogic.nextLevel(level)
                if (next != null) bind(owner, previewView, analyzer,
                    onError, profile, next)
                else onError("Kamera tidak tersedia: ${t.message}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Fase 1 audit: thread analisis tidak boleh hidup melewati layar
     *  kamera. bind() berikutnya membuat executor baru bila perlu. */
    fun close() {
        closed = true
        try { analysis?.clearAnalyzer() } catch (_: Throwable) {}
        try { analysisExecutor.shutdownNow() } catch (_: Throwable) {}
        onExposureSample = null
        onZoomRange = null
        onExposureRange = null
        onAfAeLockChanged = null
    }

    fun toggleLens(owner: LifecycleOwner, previewView: PreviewView, analyzer: ImageAnalysis.Analyzer,
                   onError: (String) -> Unit,
                   profile: PerformanceProfile = PerformanceProfile.TINGGI) {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        // v1.5.13 ganti lensa (semantik v1.5.12 dipertahankan):
        // zoom kembali 1x, kunci AF/AE lepas, titik fokus/kunci
        // kamera lama dibersihkan. EV dipertahankan dan
        // diterapkan ulang (terjepit) sesudah bind lensa baru.
        targetZoomRatio = 1f
        lastFocusPoint = null
        lockPoint = null
        if (lockState != AfAeLock.OFF) {
            lockState = AfAeLock.OFF
            try { onAfAeLockChanged?.invoke(AfAeLock.OFF) }
            catch (_: Throwable) {}
        }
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
            lastFocusPoint = point
            val action = androidx.camera.core.FocusMeteringAction.Builder(point).build()
            camera?.cameraControl?.startFocusAndMetering(action)
        } catch (_: Throwable) {}
    }

    /** v1.5.12 zoom kamera (rasio); CameraX menerapkan ke preview
     *  dan jepretan sekaligus, framing hasil sesuai yang terlihat.
     *  v1.5.13: target selalu disimpan (diterapkan ulang sesudah
     *  rebind, termasuk pilihan selama bind async), panggilan ke
     *  HAL dilewati bila perubahan di bawah epsilon tak terlihat. */
    fun setZoomRatio(ratio: Float) {
        if (ratio <= 0f) return
        targetZoomRatio = ratio
        if (!ZoomLogic.shouldSendZoom(lastSentZoom, ratio)) return
        try {
            val cam = camera ?: return
            cam.cameraControl.setZoomRatio(ratio)
            lastSentZoom = ratio
        } catch (_: Throwable) {}
    }

    /** v1.5.12 kompensasi EV per indeks langkah perangkat.
     *  v1.5.13: target selalu disimpan agar pilihan selama bind
     *  async / sesudah ganti lensa diterapkan ulang terjepit. */
    fun setExposureIndex(index: Int) {
        targetEvIndex = index
        try {
            val es = camera?.cameraInfo?.exposureState ?: return
            if (!es.isExposureCompensationSupported) return
            val clamped = index.coerceIn(
                es.exposureCompensationRange.lower,
                es.exposureCompensationRange.upper)
            camera?.cameraControl?.setExposureCompensationIndex(clamped)
        } catch (_: Throwable) {}
    }

    /**
     * v1.5.12 kunci AF/AE tanpa auto-cancel; mengembalikan kunci
     * yang benar-benar bisa diterapkan HAL, tidak mengklaim
     * keduanya bila hanya satu yang didukung.
     * v1.5.14 titik kunci = titik tekan lama persis yang
     * diteruskan pemanggil, bukan titik tap-focus terakhir —
     * kotak kunci yang tampil harus sama dengan titik metering
     * yang benar-benar dikunci.
     */
    fun lockAfAe(previewView: PreviewView,
                 centerX: Float, centerY: Float): AfAeLock {
        return try {
            val cam = camera ?: return AfAeLock.UNSUPPORTED
            val point = previewView.meteringPointFactory
                .createPoint(centerX, centerY)
            lastFocusPoint = point
            val lock = applyLockMetering(cam, point)
            if (AfAeLogic.isLocked(lock)) {
                // v1.5.13 simpan titik + keadaan kunci agar rebind
                // kamera yang sama (ganti profil) bisa menerapkan
                // ulang metering terkunci yang sama.
                lockPoint = point
                lockState = lock
            }
            lock
        } catch (_: Throwable) { AfAeLock.UNSUPPORTED }
    }

    /** Pasang metering terkunci (tanpa auto-cancel) pada [point];
     *  kembalikan kunci yang benar-benar didukung HAL. */
    private fun applyLockMetering(
        cam: Camera, point: androidx.camera.core.MeteringPoint): AfAeLock {
        return try {
            fun supported(flag: Int): Boolean = try {
                cam.cameraInfo.isFocusMeteringSupported(
                    androidx.camera.core.FocusMeteringAction.Builder(point, flag)
                        .disableAutoCancel().build())
            } catch (_: Throwable) { false }
            val af = supported(androidx.camera.core.FocusMeteringAction.FLAG_AF)
            val ae = supported(androidx.camera.core.FocusMeteringAction.FLAG_AE)
            val lock = AfAeLogic.resolve(af, ae)
            if (!AfAeLogic.isLocked(lock)) return lock
            val flags = (if (af) androidx.camera.core.FocusMeteringAction.FLAG_AF else 0) or
                (if (ae) androidx.camera.core.FocusMeteringAction.FLAG_AE else 0)
            val action = androidx.camera.core.FocusMeteringAction
                .Builder(point, flags).disableAutoCancel().build()
            cam.cameraControl.startFocusAndMetering(action)
            lock
        } catch (_: Throwable) { AfAeLock.UNSUPPORTED }
    }

    /** Lepas kunci AF/AE; metering otomatis berjalan lagi. */
    fun unlockAfAe() {
        lockState = AfAeLock.OFF
        lockPoint = null
        try { camera?.cameraControl?.cancelFocusAndMetering() } catch (_: Throwable) {}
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

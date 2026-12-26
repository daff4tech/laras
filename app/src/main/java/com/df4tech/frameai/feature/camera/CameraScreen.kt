package com.df4tech.frameai.feature.camera

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.df4tech.frameai.core.camera.CameraController
import com.df4tech.frameai.core.camera.StartupLogic
import com.df4tech.frameai.core.camera.LevelLogic
import com.df4tech.frameai.core.camera.PreviewStabilizer
import com.df4tech.frameai.core.camera.ZoomLogic
import com.df4tech.frameai.core.camera.AfAeLock
import com.df4tech.frameai.core.camera.AfAeLogic
import com.df4tech.frameai.core.camera.AfAeGestureLogic
import com.df4tech.frameai.core.camera.LockOverlayGeometry
import com.df4tech.frameai.core.camera.ZoomPillGeometry
import com.df4tech.frameai.core.camera.ExposureLogic
import com.df4tech.frameai.ui.LarasGlyph
import com.df4tech.frameai.ui.LarasIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.semantics
import com.df4tech.frameai.core.perf.PerformanceProfile
import androidx.compose.ui.graphics.graphicsLayer
import com.df4tech.frameai.ui.FrameRadius
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.LarasType
import com.df4tech.frameai.ui.TextAction
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import com.df4tech.frameai.ui.rememberReduceMotion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.df4tech.frameai.core.storage.PhotoStore
import androidx.compose.ui.draw.scale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


/**
 * v1.2 UX: no camera-movement guidance. Point roughly, shoot (or pick a
 * gallery photo); the AI crops + enhances afterwards in the editor.
 * The viewfinder shows only the single subject point.
 */
@Composable
fun CameraScreen(
    vm: CameraViewModel,
    onOpenGallery: () -> Unit = {},
    // v1.5.3: flash/grid dikendalikan Dynamic Island (MainActivity);
    // layar ini hanya menerapkannya ke controller kamera.
    flash: Boolean = false,
    grid: Boolean = false,
    lensRequest: Int = 0,
    onFlashUnavailable: () -> Unit = {},
    onToggleLens: () -> Unit = {},
    // v1.5.8 horizon assist + water level dan stabilisasi
    // goyangan pratinjau (Pengaturan > Kamera, default aktif).
    horizonAssist: Boolean = true,
    previewStabilize: Boolean = true,
    profile: PerformanceProfile = PerformanceProfile.TINGGI,
) {
    // Profil Ringan: stabilisasi pratinjau dimatikan efektif
    // (transform per frame + spring), horizon tetap tampil.
    val stabilizeEffective = previewStabilize &&
        profile.previewStabilizeAllowed
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val state by vm.state.collectAsStateWithLifecycle()
    val editor by vm.editor.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // All remember/launcher state is declared BEFORE the editor early
    // return below: previously it sat underneath, so every editor visit
    // disposed it — lens facing and flash reset to back/off after each
    // capture, and each return leaked a CameraController analysis thread.
    var hasPermission by remember {
        mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    var permissionDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) {
        hasPermission = it
        if (!it) permissionDenied = true
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = androidx.core.content.ContextCompat.checkSelfPermission(
                    context, Manifest.permission.CAMERA) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val controller = remember { CameraController(context) }
    DisposableEffect(controller) { onDispose { controller.close() } }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    // v1.5.18 watchdog startup: preview harus mengalir; bila tidak,
    // tingkat kompatibilitas bind naik otomatis (keluhan stuck di
    // awal / layar hitam di sebagian perangkat, mis. Redmi Note 14).
    var previewStreaming by remember { mutableStateOf(false) }
    var bindAttempt by remember { mutableStateOf(0) }
    var startupFailed by remember { mutableStateOf(false) }
    var startupDismissed by remember { mutableStateOf(false) }
    var hasStreamedOnce by remember { mutableStateOf(false) }
    DisposableEffect(previewView, owner) {
        val pv = previewView
        if (pv == null) { onDispose { } } else {
            val observer = androidx.lifecycle.Observer<PreviewView.StreamState> { st ->
                previewStreaming =
                    st == PreviewView.StreamState.STREAMING
                if (previewStreaming) {
                    startupFailed = false; hasStreamedOnce = true
                }
            }
            pv.previewStreamState.observe(owner, observer)
            onDispose { pv.previewStreamState.removeObserver(observer) }
        }
    }
    LaunchedEffect(hasPermission, bindAttempt) {
        if (!hasPermission || previewStreaming) return@LaunchedEffect
        delay(StartupLogic.WATCHDOG_MS)
        if (previewStreaming) return@LaunchedEffect
        val next = StartupLogic.watchdogAction(
            previewStreaming, controller.currentBindLevel)
        val pv = previewView
        if (next != null && pv != null) {
            controller.bind(owner, pv, vm.analyzer,
                { vm.setError(it) }, profile, next)
            bindAttempt++
        } else if (next == null) {
            startupFailed = true
        }
    }
    var capturing by remember { mutableStateOf(false) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    // v1.5.12 zoom pil/slider, kunci AF/AE, kompensasi EV.
    // v1.5.13 maks zoom mulai belum-diketahui (null): UI tidak
    // mengklaim 2x/"maks 10x" sebelum bind melaporkan rentang
    // nyata perangkat/lensa yang aktif.
    var deviceMaxZoom by remember { mutableStateOf<Float?>(null) }
    var targetZoom by remember { mutableStateOf(1f) }
    var zoomExpanded by remember { mutableStateOf(false) }
    var afAeLock by remember { mutableStateOf(AfAeLock.OFF) }
    // v1.5.14 titik tekan lama yang dikunci (fraksi viewfinder);
    // null = tidak terkunci, tidak ada kotak/slider kecerahan.
    var lockPoint by remember { mutableStateOf<Offset?>(null) }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    var evRange by remember { mutableStateOf(Triple(0, 0, 0f)) }
    var evIndex by remember { mutableStateOf(0) }
    val reduceMotion = rememberReduceMotion(profile.reduceAnimations)
    val displayedLogZoom by animateFloatAsState(
        kotlin.math.ln(targetZoom.coerceAtLeast(1f)),
        // v1.5.13 profil Ringan/reduce-motion: zoom snap tanpa
        // spring per frame.
        if (reduceMotion) tween(durationMillis = 0)
        else spring(dampingRatio = 0.92f, stiffness = 260f), label = "zoom")
    val displayedZoom = kotlin.math.exp(displayedLogZoom)
    LaunchedEffect(displayedZoom) { controller.setZoomRatio(displayedZoom) }
    LaunchedEffect(controller) {
        controller.onZoomRange = { _, max ->
            deviceMaxZoom = max
            targetZoom = ZoomLogic.clampZoom(targetZoom, max)
        }
        controller.onExposureRange = { min, max, step ->
            evRange = Triple(min, max, step)
            evIndex = evIndex.coerceIn(min, max)
        }
        // v1.5.13 label kunci mengikuti keadaan nyata sesudah
        // rebind (lepas/terapkan ulang dari controller).
        controller.onAfAeLockChanged = {
            afAeLock = it
            if (!AfAeLogic.isLocked(it)) lockPoint = null
        }
    }
    // Ganti kamera/sesi: kunci AF/AE lepas, zoom kembali 1x.
    // Rentang zoom/EV lensa lama tidak diklaim untuk lensa baru
    // sampai bind melaporkannya; indeks EV dipertahankan dan
    // dijepit callback rentang baru.
    LaunchedEffect(lensRequest) {
        if (lensRequest > 0) {
            afAeLock = AfAeLock.OFF; lockPoint = null
            targetZoom = 1f; zoomExpanded = false
            deviceMaxZoom = null; evRange = Triple(0, 0, 0f)
        }
    }
    // Back: tutup slider zoom dulu, lalu lepas kunci AF/AE.
    BackHandler(enabled = zoomExpanded ||
        AfAeLogic.isLocked(afAeLock)) {
        when (AfAeGestureLogic.decide(
            AfAeLogic.isLocked(afAeLock), zoomExpanded,
            AfAeGestureLogic.Gesture.BACK)) {
            AfAeGestureLogic.Action.CLOSE_ZOOM -> zoomExpanded = false
            AfAeGestureLogic.Action.UNLOCK -> {
                controller.unlockAfAe()
                afAeLock = AfAeLock.OFF; lockPoint = null
            }
            else -> {}
        }
    }

    // v1.5.6 sinyal Adaptif: ISO/eksposur CaptureResult + sensor
    // cahaya bila ada (semua opsional, universal).
    LaunchedEffect(controller) {
        controller.onExposureSample = { iso, exp -> vm.onExposureSample(iso, exp) }
    }
    DisposableEffect(context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE)
            as? android.hardware.SensorManager
        val light = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT)
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent?) {
                vm.setAmbientLux(e?.values?.firstOrNull())
            }
            override fun onAccuracyChanged(
                sensor: android.hardware.Sensor?, accuracy: Int) {}
        }
        if (light != null) sm.registerListener(listener, light,
            android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
        onDispose {
            try { sm?.unregisterListener(listener) } catch (_: Throwable) {}
            vm.setAmbientLux(null)
        }
    }

    // v1.5.8 sensor level: rotation vector (fusi) diutamakan,
    // lalu gravity, lalu accelerometer low-pass. Tidak ada sensor
    // = overlay dan stabilisasi nonaktif jujur, tanpa crash.
    var level by remember { mutableStateOf<LevelLogic.Level?>(null) }
    var compensation by remember {
        mutableStateOf(PreviewStabilizer.Compensation()) }
    val stabilizer = remember { PreviewStabilizer() }
    DisposableEffect(context, horizonAssist, stabilizeEffective,
        profile.sensorIntervalMs) {
        if (!horizonAssist && !stabilizeEffective) {
            level = null; stabilizer.reset()
            compensation = PreviewStabilizer.Compensation()
            onDispose { }
        } else {
            val sm = context.getSystemService(Context.SENSOR_SERVICE)
                as? android.hardware.SensorManager
            val sensor = sm?.getDefaultSensor(
                android.hardware.Sensor.TYPE_ROTATION_VECTOR)
                ?: sm?.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY)
                ?: sm?.getDefaultSensor(
                    android.hardware.Sensor.TYPE_ACCELEROMETER)
            var lastMs = 0L
            var smoothUp: FloatArray? = null
            var smoothLevel: LevelLogic.Level? = null
            val listener = object : android.hardware.SensorEventListener {
                override fun onSensorChanged(e: android.hardware.SensorEvent?) {
                    if (e == null || e.values.size < 3) return
                    try {
                        val up: FloatArray = if (e.sensor.type ==
                            android.hardware.Sensor.TYPE_ROTATION_VECTOR) {
                            val r = FloatArray(9)
                            android.hardware.SensorManager
                                .getRotationMatrixFromVector(r, e.values)
                            // Baris ketiga R = arah atas dunia dalam
                            // koordinat perangkat.
                            floatArrayOf(r[6], r[7], r[8])
                        } else {
                            // Gravity/accelerometer saat diam menunjuk
                            // ke atas; low-pass membuang getaran jalan.
                            val raw = floatArrayOf(
                                e.values[0], e.values[1], e.values[2])
                            val prev = smoothUp
                            val out = if (prev == null) raw else
                                FloatArray(3) { i ->
                                    prev[i] + (raw[i] - prev[i]) * 0.18f }
                            smoothUp = out; out
                        }
                        val rawLevel = LevelLogic.fromUpVector(
                            up[0], up[1], up[2])
                        val now = System.currentTimeMillis()
                        val dt = if (lastMs == 0L)
                            profile.sensorIntervalMs / 1000f
                        else ((now - lastMs) / 1000f)
                            .coerceIn(0.001f, 0.25f)
                        // v1.5.14 smoothing tampilan horizon
                        // berbasis WAKTU (tau 0,15 dtk), bukan
                        // alpha tetap per-event: laju sensor yang
                        // berubah tidak lagi mengubah kekuatan
                        // saringan dan menggetarkan garis horizon.
                        val prevLevel = smoothLevel
                        val displayAlpha = 1f -
                            kotlin.math.exp(-dt / 0.15f)
                        val lv = if (prevLevel == null) rawLevel else
                            LevelLogic.Level(
                                prevLevel.rollDeg +
                                    (rawLevel.rollDeg - prevLevel.rollDeg) *
                                        displayAlpha,
                                prevLevel.pitchDeg +
                                    (rawLevel.pitchDeg - prevLevel.pitchDeg) *
                                        displayAlpha)
                        smoothLevel = lv
                        if (now - lastMs >= profile.sensorIntervalMs ||
                            lastMs == 0L) {
                            lastMs = now
                            // Tulis state hanya bila berubah nyata:
                            // transform preview tidak di-relayout
                            // per frame untuk perubahan tak terlihat.
                            val curLevel = level
                            if (curLevel == null ||
                                kotlin.math.abs(lv.rollDeg -
                                    curLevel.rollDeg) > 0.03f ||
                                kotlin.math.abs(lv.pitchDeg -
                                    curLevel.pitchDeg) > 0.03f) {
                                level = lv
                            }
                            if (stabilizeEffective) {
                                // Stabilizer menerima level mentah
                                // dan menyaringnya sendiri (low-pass
                                // + deadband + gain adaptif).
                                val next = stabilizer.update(rawLevel, dt)
                                val cur = compensation
                                if (kotlin.math.abs(next.rotationDeg -
                                        cur.rotationDeg) > 0.01f ||
                                    kotlin.math.abs(next.shiftX -
                                        cur.shiftX) > 0.0002f ||
                                    kotlin.math.abs(next.shiftY -
                                        cur.shiftY) > 0.0002f) {
                                    compensation = next
                                }
                            } else if (compensation !=
                                PreviewStabilizer.Compensation()) {
                                compensation =
                                    PreviewStabilizer.Compensation()
                            }
                        }
                    } catch (_: Throwable) { /* sensor opsional */ }
                }
                override fun onAccuracyChanged(
                    sensor: android.hardware.Sensor?, accuracy: Int) {}
            }
            if (sensor != null) {
                try {
                    sm?.registerListener(listener, sensor,
                        (profile.sensorIntervalMs * 1000).toInt())
                } catch (_: Throwable) {}
            }
            onDispose {
                try { sm?.unregisterListener(listener) } catch (_: Throwable) {}
                level = null; stabilizer.reset()
                compensation = PreviewStabilizer.Compensation()
            }
        }
    }

    var captureJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun doCapture() {
        if (capturing) {
            // Ketuk lagi saat Adaptif menumpuk = Batal.
            vm.cancelAdaptive()
            return
        }
        capturing = true
        captureJob = scope.launch {
            try {
                if (state.adaptiveActive) {
                    // Adaptif: burst pendek -> tumpuk -> editor.
                    val count = vm.beginAdaptive()
                    vm.setAdaptiveProgress("Adaptif · mengambil $count frame")
                    val uris = controller.captureBurst(count,
                        cancelled = { vm.adaptiveCancelled() }) { done, total ->
                        vm.setAdaptiveProgress(
                            "Adaptif · frame $done/$total")
                    }
                    val (uri, note) = vm.stackBurst(uris)
                    vm.setAdaptiveProgress(null)
                    if (uri != null) {
                        vm.setLastPhoto(uri)
                        vm.openEditor(uri)
                    } else vm.setError(note)
                } else {
                    // Cahaya cukup: jepret tunggal persis seperti
                    // sebelumnya, tanpa regresi kecepatan/detail.
                    val uri = controller.capture()
                    if (uri != null) {
                        vm.setLastPhoto(uri)
                        vm.openEditor(uri)
                    } else vm.setError("Gagal mengambil foto")
                }
            } finally {
                capturing = false
                vm.setAdaptiveProgress(null)
            }
        }
    }
    val storageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) doCapture()
        else vm.setError("Izin penyimpanan ditolak")
    }

    val configuration = LocalConfiguration.current
    LaunchedEffect(configuration.orientation) {
        controller.setTargetRotation(displayRotation(context))
    }

    LaunchedEffect(flash) {
        if (!controller.setFlash(flash) && flash) {
            vm.setError("Flash tidak tersedia")
            onFlashUnavailable()
        }
    }
    var boundProfile by remember { mutableStateOf(profile) }
    LaunchedEffect(profile) {
        if (profile != boundProfile) {
            boundProfile = profile
            previewView?.let {
                controller.bind(owner, it, vm.analyzer,
                    { e -> vm.setError(e) }, profile)
            }
        }
    }
    LaunchedEffect(lensRequest) {
        if (lensRequest > 0) previewView?.let {
            controller.toggleLens(owner, it, vm.analyzer,
                    { e -> vm.setError(e) }, profile)
        }
    }

    if (!hasPermission) {
        Column(Modifier.fillMaxSize().background(Glass.Ink)
            .navigationBarsPadding()
            .padding(start = Glass.SpaceXl, end = Glass.SpaceXl, top = Glass.SpaceXl,
                bottom = Glass.SpaceXl + Glass.NavContentClearance),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("LARAS", color = Glass.TextPrimary, fontSize = LarasType.Display, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(Glass.Space12))
            Text("Crop & perbagus otomatis.",
                color = Glass.TextSecondary, fontSize = LarasType.Title)
            Spacer(Modifier.height(Glass.SpaceLg))
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.heightIn(min = Glass.ButtonHeight),
                shape = RoundedCornerShape(FrameRadius.Medium),
                colors = ButtonDefaults.buttonColors(containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                Text("Izinkan kamera", fontWeight = FontWeight.Bold)
            }
            if (permissionDenied) {
                Spacer(Modifier.height(Glass.SpaceMd))
                Text("Izin kamera ditolak.",
                    color = Glass.TextSecondary, fontSize = LarasType.Body)
                Spacer(Modifier.height(Glass.Space12))
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)))
                    } catch (_: Throwable) {}
                }, modifier = Modifier.heightIn(min = Glass.TouchTarget),
                    shape = RoundedCornerShape(FrameRadius.Medium),
                    border = androidx.compose.foundation.BorderStroke(
                        Glass.BorderHairline, Glass.Hairline)) {
                    Text("Pengaturan aplikasi", color = Glass.TextPrimary) }
            }
        }
        return
    }

    // Viewfinder bersih (pola Halide/Moment/Pixel): preview penuh,
    // kontrol hanya di tepi atas dan zona jempol bawah, tanpa panel
    // kartu melayang dan tanpa dua baris chip bertumpuk di atas foto.
    val isLandscape = configuration.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    Box(Modifier.fillMaxSize().background(Glass.Ink)) {
        AndroidView(factory = { ctx ->
            PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
                // v1.5.8: SurfaceView langsung (jalur tercepat),
                // bukan TextureView yang menyalin tiap frame.
                implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                previewView = this
                controller.bind(owner, this, vm.analyzer,
                    { vm.setError(it) }, profile)
            }
        }, modifier = Modifier.fillMaxSize()
            .graphicsLayer {
                // v1.5.8 stabilisasi pratinjau: kompensasi terbatas
                // di dalam margin crop; framing hasil tidak berubah.
                if (stabilizeEffective && level != null) {
                    scaleX = compensation.scale
                    scaleY = compensation.scale
                    translationX = compensation.shiftX * viewSize.width
                    translationY = compensation.shiftY * viewSize.height
                    rotationZ = compensation.rotationDeg
                }
            }
            .onSizeChanged { viewSize = it }.pointerInput(Unit) {
            // v1.5.14 konsep AF/AE baru: ketuk singkat =
            // tap-to-focus (atau melepas kunci / menutup slider
            // zoom); tekan lama = kunci AF/AE di titik itu dan
            // slide bar kecerahan muncul di samping kotak kunci.
            // Default tidak ada pil gembok dan tidak ada slider.
            detectTapGestures(
                onTap = { offset ->
                    when (AfAeGestureLogic.decide(
                        AfAeLogic.isLocked(afAeLock), zoomExpanded,
                        AfAeGestureLogic.Gesture.TAP)) {
                        AfAeGestureLogic.Action.CLOSE_ZOOM ->
                            zoomExpanded = false
                        AfAeGestureLogic.Action.UNLOCK -> {
                            controller.unlockAfAe()
                            afAeLock = AfAeLock.OFF; lockPoint = null
                        }
                        AfAeGestureLogic.Action.FOCUS -> {
                            previewView?.let {
                                controller.tapFocus(it, offset.x, offset.y) }
                            if (viewSize.width > 0 && viewSize.height > 0)
                                vm.setUserPoint(
                                    offset.x / viewSize.width,
                                    offset.y / viewSize.height)
                        }
                        else -> {}
                    }
                },
                onLongPress = { offset ->
                    when (AfAeGestureLogic.decide(
                        AfAeLogic.isLocked(afAeLock), zoomExpanded,
                        AfAeGestureLogic.Gesture.LONG_PRESS)) {
                        AfAeGestureLogic.Action.UNLOCK -> {
                            controller.unlockAfAe()
                            afAeLock = AfAeLock.OFF; lockPoint = null
                        }
                        AfAeGestureLogic.Action.LOCK -> {
                            val pv = previewView
                            if (pv != null && viewSize.width > 0 &&
                                viewSize.height > 0) {
                                val result = controller.lockAfAe(
                                    pv, offset.x, offset.y)
                                if (AfAeLogic.isLocked(result)) {
                                    afAeLock = result
                                    lockPoint = Offset(
                                        offset.x / viewSize.width,
                                        offset.y / viewSize.height)
                                    zoomExpanded = false
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.LongPress)
                                    vm.setUserPoint(
                                        offset.x / viewSize.width,
                                        offset.y / viewSize.height)
                                } else {
                                    afAeLock = AfAeLock.OFF
                                    lockPoint = null
                                    vm.setError(
                                        "Kunci AF/AE tidak didukung " +
                                            "perangkat ini")
                                }
                            }
                        }
                        else -> {}
                    }
                })
        })

        // Grid sepertiga tipis (opsional) + titik subjek: reticle halus.
        // Ikut transform stabilisasi agar titik subjek menempel
        // pada pratinjau yang bergeser.
        Canvas(Modifier.fillMaxSize().graphicsLayer {
            if (stabilizeEffective && level != null) {
                scaleX = compensation.scale
                scaleY = compensation.scale
                translationX = compensation.shiftX * viewSize.width
                translationY = compensation.shiftY * viewSize.height
                rotationZ = compensation.rotationDeg
            }
        }) {
            if (grid) {
                val line = Glass.TextPrimary.copy(alpha = 0.28f)
                for (i in 1..2) {
                    drawLine(line, Offset(size.width * i / 3f, 0f),
                        Offset(size.width * i / 3f, size.height), 1.5f)
                    drawLine(line, Offset(0f, size.height * i / 3f),
                        Offset(size.width, size.height * i / 3f), 1.5f)
                }
            }
            state.primary?.let { p ->
                val cx = size.width * p.box.centerX; val cy = size.height * p.box.centerY
                drawCircle(Glass.Accent, 16f, Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.5f))
                drawCircle(Glass.Accent, 3.5f, Offset(cx, cy))
            }
        }

        if (horizonAssist) HorizonOverlay { level }

        // Scrim tepi atas: keterbacaan teks polos di preview terang.
        Box(Modifier.fillMaxWidth().height(104.dp).align(Alignment.TopCenter)
            .background(Brush.verticalGradient(
                listOf(Glass.Ink.copy(alpha = 0.55f), Color.Transparent))))
        // v1.5.3: bar atas lama diserap Dynamic Island (MainActivity):
        // merek + Grid/Flash/Putar hidup di pill melayang, bukan bar
        // penuh. Scrim tipis tetap untuk keterbacaan island.

        // Zona jempol bawah: status tipis + baris jepret.
        // Tanpa kartu: hanya scrim gradien menyatu ke tepi layar.
        // v1.4.0 tidak ada strip mode — semua di perangkat.
        Box(Modifier.fillMaxWidth().height(if (isLandscape) 230.dp else 300.dp)
            .align(Alignment.BottomCenter)
            .background(Brush.verticalGradient(
                listOf(Color.Transparent, Glass.Ink.copy(alpha = 0.72f)))))
        // v1.5.1: baris bawah lama v1.4.0 (kotak Galeri kiri + Atur
        // kanan) DIHAPUS — navigasi bawah v1.5.0 sudah menyediakan
        // Galeri/Atur; yang tersisa hanya status + jepret, berhenti
        // NavContentClearance di atas inset agar utuh di atas toolbar.
        // v1.5.12 susunan bawah pola kamera bawaan, ciri LARAS
        // dipertahankan: pil zoom di atas shutter, putar kamera
        // kiri, shutter tengah besar, thumbnail hasil terakhir
        // kanan; pil Kamera|Galeri tetap di bawah zona ini.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = Glass.EdgePadding, end = Glass.EdgePadding,
                top = Glass.SpaceMd, bottom = Glass.NavContentClearance),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (state.status.isNotBlank()) {
                Text(state.status, color = Glass.TextSecondary, fontSize = LarasType.Caption,
                    letterSpacing = LarasType.TrackingWide, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Spacer(Modifier.height(Glass.SpaceXs))
            }
            ZoomPillSlider(
                zoom = displayedZoom, targetZoom = targetZoom,
                deviceMax = deviceMaxZoom, expanded = zoomExpanded,
                reduceMotion = reduceMotion,
                onToggle = { zoomExpanded = !zoomExpanded },
                onSelect = { z ->
                    targetZoom = ZoomLogic.clampZoom(z,
                        deviceMaxZoom ?: ZoomLogic.PRODUCT_MAX_ZOOM) },
                onDragFraction = { f ->
                    targetZoom = ZoomLogic.fractionToZoom(f,
                        deviceMaxZoom ?: ZoomLogic.PRODUCT_MAX_ZOOM) })
            Spacer(Modifier.height(Glass.SpaceMd))
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                // Putar kamera (kiri).
                Box(Modifier.size(Glass.RowHeight).clip(CircleShape)
                    .background(Glass.Ink.copy(alpha = Glass.AlphaScrim))
                    .border(Glass.BorderHairline, Glass.Hairline, CircleShape)
                    .semantics {
                        contentDescription = "Putar kamera"
                        role = Role.Button
                    }
                    .clickable { onToggleLens() },
                    contentAlignment = Alignment.Center) {
                    // v1.5.14 ikon vektor simetris terhadap pusat
                    // lingkaran (glif teks lama tidak tepat tengah).
                    LarasGlyph(LarasIcon.FLIP_CAMERA,
                        Glass.TextPrimary, Modifier.size(Glass.IconLarge))
                }
                // v1.5.15 umpan balik tekan: menyusut saat ditekan,
                // lebih dalam saat menjepret (ketuk lagi = batal
                // Adaptif, label aksesibilitas mengikuti state).
                val shutterInteraction = remember {
                    androidx.compose.foundation.interaction
                        .MutableInteractionSource() }
                val shutterPressed by shutterInteraction
                    .collectIsPressedAsState()
                val shutterScale by animateFloatAsState(
                    when {
                        capturing -> 0.88f
                        shutterPressed -> 0.94f
                        else -> 1f
                    }, spring(dampingRatio = 0.9f, stiffness = 420f), label = "shutter")
                // Jepret: cincin putih + inti brass (pola shutter pro).
                Box(Modifier.size(76.dp).scale(shutterScale).clip(CircleShape)
                    .border(3.dp, Glass.TextPrimary, CircleShape)
                    .semantics {
                        contentDescription = if (capturing)
                            "Batalkan jepretan" else "Jepret foto"
                        role = Role.Button
                    }
                    .clickable(interactionSource = shutterInteraction,
                        indication = null) {
                        if (Build.VERSION.SDK_INT < 29 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else doCapture()
                    }.padding(7.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(Glass.Accent),
                        contentAlignment = Alignment.Center) {
                        if (capturing) Text("…", color = Glass.OnAccent, fontSize = LarasType.GlyphLarge)
                    }
                }
                // Thumbnail hasil terakhir (kanan) -> galeri.
                LastPhotoThumb(uri = state.lastPhoto, onClick = onOpenGallery)
            }
        }

        // v1.5.14 overlay kunci AF/AE: hanya ada selama terkunci
        // (tekan lama). Kotak fokus brass di titik kunci + label
        // jujur per dukungan HAL + slide bar kecerahan vertikal
        // di samping kotak (muncul beranimasi, hilang saat kunci
        // lepas). Default: tidak ada apa-apa di sini.
        val lockedNow = AfAeLogic.isLocked(afAeLock)
        val lp = lockPoint
        if (lockedNow && lp != null && viewSize.width > 0) {
            val viewWidthDp = with(density) { viewSize.width.toDp().value }
            val viewHeightDp = with(density) { viewSize.height.toDp().value }
            val centerX = LockOverlayGeometry
                .clampedCenterXDp(lp.x, viewWidthDp)
            val centerY = LockOverlayGeometry
                .clampedCenterYDp(lp.y, viewHeightDp)
            val boxDp = LockOverlayGeometry.BOX_SIZE_DP
            val appear by animateFloatAsState(1f,
                if (reduceMotion) tween(0)
                else spring(dampingRatio = 0.85f, stiffness = 380f),
                label = "lockAppear")
            Box(Modifier.offset(
                    x = (centerX - boxDp / 2f).dp,
                    y = (centerY - boxDp / 2f).dp)
                .size(boxDp.dp)
                .graphicsLayer {
                    alpha = appear
                    scaleX = 0.85f + 0.15f * appear
                    scaleY = 0.85f + 0.15f * appear
                }
                .border(Glass.BorderEmphasis, Glass.Accent, RoundedCornerShape(FrameRadius.Small))) {
                // Label kunci di atas kotak.
                Box(Modifier.align(Alignment.TopCenter)
                    .offset(y = (-34).dp)
                    .clip(RoundedCornerShape(FrameRadius.PillPercent))
                    .background(Glass.Accent)
                    .padding(horizontal = Glass.SpaceSm, vertical = Glass.SpaceXs)) {
                    Text(AfAeLogic.label(afAeLock),
                        color = Glass.OnAccent, fontSize = LarasType.Caption,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                // Slide bar kecerahan di samping kotak; sisi
                // dipilih agar tidak keluar layar / menabrak
                // water level tepi.
                if (AfAeGestureLogic.showsBrightnessSlider(
                        lockedNow, evRange.second > evRange.first)) {
                    val onLeft = LockOverlayGeometry.sliderOnLeft(lp.x)
                    ExposureSlider(
                        modifier = Modifier
                            .align(if (onLeft) Alignment.CenterStart
                                else Alignment.CenterEnd)
                            .offset(x = if (onLeft)
                                (-(LockOverlayGeometry.SLIDER_WIDTH_DP +
                                    LockOverlayGeometry.SLIDER_GAP_DP)).dp
                            else (LockOverlayGeometry.SLIDER_WIDTH_DP +
                                LockOverlayGeometry.SLIDER_GAP_DP).dp),
                        index = evIndex, minIndex = evRange.first,
                        maxIndex = evRange.second, step = evRange.third,
                        onIndex = { idx ->
                            evIndex = idx
                            controller.setExposureIndex(idx) },
                        onReset = {
                            evIndex = 0
                            controller.setExposureIndex(0) })
                }
            }
        }

        // v1.5.18: layar awal tidak lagi hitam diam — status
        // menyiapkan kamera, lalu jalan keluar bila tetap gagal.
        if (!previewStreaming && !startupDismissed &&
            (!hasStreamedOnce || startupFailed)) {
            Column(
                Modifier.fillMaxSize().background(Glass.Ink)
                    .padding(Glass.SpaceXl),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("LARAS", color = Glass.TextPrimary,
                    fontSize = LarasType.Display,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(Glass.SpaceLg))
                if (!startupFailed) {
                    CircularProgressIndicator(color = Glass.Accent)
                    Spacer(Modifier.height(Glass.SpaceMd))
                    Text(
                        if (controller.currentBindLevel ==
                            StartupLogic.LEVEL_FULL)
                            "Menyiapkan kamera…"
                        else "Mencoba mode kamera " +
                            StartupLogic.levelLabel(
                                controller.currentBindLevel) + "…",
                        color = Glass.TextSecondary,
                        fontSize = LarasType.Body)
                } else {
                    Text("Kamera belum bisa dibuka di perangkat ini.",
                        color = Glass.TextSecondary,
                        fontSize = LarasType.Body)
                    Spacer(Modifier.height(Glass.SpaceMd))
                    Button(onClick = {
                        startupFailed = false
                        previewView?.let {
                            controller.bind(owner, it, vm.analyzer,
                                { e -> vm.setError(e) }, profile,
                                StartupLogic.LEVEL_FULL)
                        }
                        bindAttempt++
                    }, modifier = Modifier.heightIn(min = Glass.ButtonHeight),
                        shape = RoundedCornerShape(FrameRadius.Medium),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Glass.Accent,
                            contentColor = Glass.OnAccent)) {
                        Text("Coba lagi", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(Glass.Space12))
                    OutlinedButton(onClick = onOpenGallery,
                        modifier = Modifier.heightIn(min = Glass.TouchTarget),
                        shape = RoundedCornerShape(FrameRadius.Medium),
                        border = androidx.compose.foundation.BorderStroke(
                            Glass.BorderHairline, Glass.Hairline)) {
                        Text("Buka Galeri", color = Glass.TextPrimary)
                    }
                    Spacer(Modifier.height(Glass.Space12))
                    TextButton(onClick = { startupDismissed = true },
                        modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                        Text("Tetap lanjut", color = Glass.TextSecondary)
                    }
                }
            }
        }

        state.error?.let { err ->
            AlertDialog(onDismissRequest = { vm.setError(null) },
                containerColor = Glass.DialogContainer,
                shape = RoundedCornerShape(FrameRadius.Large),
                title = { Text("LARAS", color = Glass.TextPrimary,
                    fontSize = LarasType.Title,
                    fontWeight = FontWeight.SemiBold) },
                text = { Text(err, color = Glass.TextSecondary,
                    fontSize = LarasType.Body,
                    lineHeight = LarasType.LineBody) },
                confirmButton = { TextButton(onClick = { vm.setError(null) },
                    modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                    Text("OK", color = Glass.AccentSoft,
                        fontWeight = FontWeight.SemiBold) } })
        }
    }
}


/** Overlay horizon/water level terisolasi: pembacaan state sensor
 *  hanya merecompose overlay ini, bukan seluruh layar kamera.
 *  Di profil Ringan sensor dibatasi 80 ms (~12,5 fps redraw). */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.HorizonOverlay(levelProvider: () -> LevelLogic.Level?) {
// v1.5.8 horizon assist + water level vertikal kiri-kanan.
// Di tengah vertikal viewfinder: jauh dari island di atas
// dan shutter di bawah, tidak menutupi subjek tengah
// (garis horizon bercelah di tengah).
val lv = levelProvider()
if (lv != null) {
    val horizonColor = if (lv.isLevel) Glass.Ready else Glass.Accent
    Canvas(Modifier.fillMaxSize()) {
        val cy = size.height * 0.46f
        val cx = size.width / 2f
        val half = size.width * 0.23f
        val gap = size.width * 0.045f
        val ang = Math.toRadians(
            LevelLogic.horizonLineAngleDeg(lv.rollDeg).toDouble())
        val dx = kotlin.math.cos(ang).toFloat()
        val dy = kotlin.math.sin(ang).toFloat()
        // Bayangan halus agar terbaca di preview terang.
        for (pass in 0..1) {
            val col = if (pass == 0)
                Glass.Ink.copy(alpha = 0.45f)
            else horizonColor.copy(alpha = 0.92f)
            val w = if (pass == 0) 4.5f else 2.5f
            val oy = if (pass == 0) 1.5f else 0f
            drawLine(col,
                Offset(cx - half * dx, cy - half * dy + oy),
                Offset(cx - gap * dx, cy - gap * dy + oy), w)
            drawLine(col,
                Offset(cx + gap * dx, cy + gap * dy + oy),
                Offset(cx + half * dx, cy + half * dy + oy), w)
            // Takik ujung tegak lurus garis.
            val tx = -dy * 9f; val ty = dx * 9f
            drawLine(col,
                Offset(cx - half * dx - tx, cy - half * dy - ty + oy),
                Offset(cx - half * dx + tx, cy - half * dy + ty + oy), w)
            drawLine(col,
                Offset(cx + half * dx - tx, cy + half * dy - ty + oy),
                Offset(cx + half * dx + tx, cy + half * dy + ty + oy), w)
        }
        drawCircle(horizonColor, 3.5f, Offset(cx, cy))
    }
    // Angka derajat kecil di bawah garis horizon.
    Box(Modifier.align(Alignment.Center)
        .offset(y = (-8).dp)
        .clip(RoundedCornerShape(FrameRadius.PillPercent))
        .background(Glass.Ink.copy(alpha = 0.45f))
        .padding(horizontal = Glass.SpaceSm, vertical = 2.dp)) {
        Text("%+.1f°".format(lv.rollDeg),
            color = if (lv.isLevel) Glass.Ready else Glass.AccentSoft,
            fontSize = LarasType.Caption, fontWeight = FontWeight.SemiBold)
    }
    // Water level vertikal simetris kiri-kanan: tabung kaca
    // tipis, isi brass, gelembung mengikuti pitch.
    val bubble = LevelLogic.bubbleOffset(lv.pitchDeg)
    val fill = LevelLogic.tubeFill(lv.pitchDeg)
    val bubbleColor = if (kotlin.math.abs(lv.pitchDeg) <=
        LevelLogic.LEVEL_TOLERANCE_DEG) Glass.Ready else Glass.Accent
    for (side in 0..1) {
        Box(Modifier.align(
                if (side == 0) Alignment.CenterStart
                else Alignment.CenterEnd)
            .padding(horizontal = Glass.Space12)
            .width(10.dp).height(180.dp)
            .clip(RoundedCornerShape(FrameRadius.PillPercent))
            .background(Glass.Ink.copy(alpha = 0.38f))
            .border(Glass.BorderHairline, Glass.Hairline, RoundedCornerShape(FrameRadius.PillPercent))) {
            // Isi cairan dari dasar tabung.
            Box(Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(fill.coerceIn(0.04f, 0.96f))
                .background(Glass.Accent.copy(alpha = 0.55f)))
            // Garis tengah penanda level.
            Box(Modifier.align(Alignment.Center)
                .fillMaxWidth().height(1.dp)
                .background(Glass.TextPrimary.copy(alpha = 0.5f)))
            // Gelembung.
            Box(Modifier.align(Alignment.Center)
                .offset(y = (-bubble * 78f).dp)
                .size(7.dp).clip(CircleShape)
                .background(bubbleColor))
        }
    }
}

}

/** v1.5.12 pil zoom 1x|2x yang morph melebar jadi slider
 *  horizontal sampai 10x (atau maks perangkat). Jendela melebar
 *  dulu, isi slider menyusul (alpha tertunda). */
@Composable
private fun ZoomPillSlider(
    zoom: Float, targetZoom: Float, deviceMax: Float?,
    expanded: Boolean, reduceMotion: Boolean,
    onToggle: () -> Unit, onSelect: (Float) -> Unit,
    onDragFraction: (Float) -> Unit,
) {
    val progress by animateFloatAsState(
        if (expanded) 1f else 0f,
        // v1.5.13 reduceMotion benar-benar dihormati: morph snap
        // (profil Ringan tidak membayar spring per frame).
        if (reduceMotion) tween(durationMillis = 0)
        else spring(dampingRatio = 0.92f, stiffness = 300f),
        label = "zoomMorph")
    // v1.5.14 pil tertutup ringkas pas isi (66dp untuk 1x|2x,
    // bukan 132dp memanjang); slider terbuka tetap 308dp.
    val marks = ZoomLogic.pillMarks(deviceMax)
    val showsLabel = ZoomLogic.showsCurrentLabel(targetZoom, deviceMax)
    val width = ZoomPillGeometry.widthDp(
        progress, marks.size, showsLabel).dp
    val height = ZoomPillGeometry.heightDp(progress).dp
    val pillAlpha = (1f - progress * 2f).coerceIn(0f, 1f)
    val sliderAlpha = ((progress - 0.45f) * 2f).coerceIn(0f, 1f)
    // Pemetaan slider memakai batas produk selama rentang nyata
    // belum dilaporkan; klaim tampilannya tetap jujur (pil 2x dan
    // label maks hanya sesudah bind melaporkan kemampuan).
    val mappingMax = deviceMax ?: ZoomLogic.PRODUCT_MAX_ZOOM
    Box(Modifier.width(width).height(height)
        .clip(RoundedCornerShape(FrameRadius.PillPercent))
        .background(Glass.Ink.copy(alpha = Glass.AlphaMuted))
        .border(Glass.BorderHairline, Glass.Hairline, RoundedCornerShape(FrameRadius.PillPercent)),
        contentAlignment = Alignment.Center) {
        if (pillAlpha > 0.01f) {
            Row(Modifier.graphicsLayer { alpha = pillAlpha },
                verticalAlignment = Alignment.CenterVertically) {
                for (mark in marks) {
                    val active = kotlin.math.abs(targetZoom - mark) < 0.08f
                    Box(Modifier.size(
                        ZoomPillGeometry.MARK_DIAMETER_DP.dp)
                        .clip(CircleShape)
                        .background(if (active) Glass.Accent
                            else Color.Transparent)
                        // Pil ringkas 66x36dp atas instruksi user
                        // v1.5.14 dipertahankan; label aksesibilitas
                        // dan state terpilih kini eksplisit.
                        .semantics {
                            contentDescription =
                                "Zoom ${ZoomLogic.label(mark)}"
                            role = Role.Button
                            selected = active
                        }
                        .clickable {
                            if (active) onToggle() else onSelect(mark)
                        },
                        contentAlignment = Alignment.Center) {
                        Text(ZoomLogic.label(mark),
                            color = if (active) Glass.OnAccent
                                else Glass.TextPrimary,
                            fontSize = LarasType.Body,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
                if (showsLabel) {
                    Text(ZoomLogic.label(zoom), color = Glass.AccentSoft,
                        fontSize = LarasType.Body, fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .width(ZoomPillGeometry
                                .CURRENT_LABEL_WIDTH_DP.dp)
                            .clickable { onToggle() },
                        textAlign = androidx.compose.ui.text.style
                            .TextAlign.Center)
                }
            }
        }
        if (sliderAlpha > 0.01f) {
            var trackWidth by remember { mutableStateOf(1f) }
            Column(Modifier.fillMaxWidth()
                .padding(horizontal = Glass.EdgePadding)
                .graphicsLayer { alpha = sliderAlpha },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(ZoomLogic.label(zoom), color = Glass.AccentSoft,
                        fontSize = LarasType.Body, fontWeight = FontWeight.Bold)
                    Text(ZoomLogic.maxLabel(deviceMax)
                            ?.let { "maks $it" } ?: "",
                        color = Glass.TextSecondary, fontSize = LarasType.Caption)
                }
                Box(Modifier.fillMaxWidth().height(32.dp) // area seret lebih lega
                    .onSizeChanged { trackWidth = it.width.toFloat() }
                    .pointerInput(mappingMax) {
                        detectDragGestures(
                            onDragStart = { off ->
                                onDragFraction(off.x / trackWidth) },
                            onDrag = { change, _ ->
                                change.consume()
                                onDragFraction(
                                    change.position.x / trackWidth) })
                    }
                    .pointerInput(mappingMax) {
                        detectTapGestures { off ->
                            onDragFraction(off.x / trackWidth) }
                    },
                    contentAlignment = Alignment.CenterStart) {
                    val fraction = ZoomLogic.zoomToFraction(
                        targetZoom, mappingMax)
                    Box(Modifier.fillMaxWidth().height(4.dp)
                        .clip(RoundedCornerShape(FrameRadius.PillPercent))
                        .background(Glass.TextPrimary.copy(alpha = 0.25f)))
                    Box(Modifier.fillMaxWidth(fraction).height(4.dp)
                        .clip(RoundedCornerShape(FrameRadius.PillPercent))
                        .background(Glass.Accent))
                    for (mark in ZoomLogic.marks(mappingMax)) {
                        val mf = ZoomLogic.zoomToFraction(mark, mappingMax)
                        Box(Modifier.fillMaxWidth()
                            .wrapContentWidth(Alignment.Start)
                            .offset(x = (mf * 272f).dp)
                            .size(3.dp).clip(CircleShape)
                            .background(Glass.TextPrimary.copy(alpha = 0.7f)))
                    }
                    Box(Modifier.fillMaxWidth()
                        .wrapContentWidth(Alignment.Start)
                        .offset(x = (fraction * 272f - 9f).dp)
                        .size(18.dp).clip(CircleShape)
                        .background(Glass.Accent)
                        .border(Glass.BorderEmphasis, Glass.TextPrimary, CircleShape))
                }
            }
        }
    }
}

/** Thumbnail hasil terakhir; kosong = lingkaran kaca bergaris. */
@Composable
private fun LastPhotoThumb(uri: android.net.Uri?, onClick: () -> Unit) {
    val context = LocalContext.current
    var bmp by remember(uri) {
        mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(uri) {
        // v1.5.13 jalur teruji PhotoStore.loadBitmap: menghormati
        // EXIF (foto portrait tidak tampil miring di thumbnail).
        bmp = if (uri == null) null else
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try { PhotoStore.loadBitmap(context, uri, 256) }
                catch (_: Throwable) { null }
            }
    }
    Box(Modifier.size(Glass.RowHeight).clip(CircleShape)
        .background(Glass.Ink.copy(alpha = Glass.AlphaScrim))
        .border(1.5.dp, Glass.TextPrimary.copy(alpha = 0.85f), CircleShape)
        .semantics {
            contentDescription = "Buka galeri, hasil terakhir"
            role = Role.Button
        }
        .clickable { onClick() },
        contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = "Hasil terakhir",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        } else {
            LarasGlyph(LarasIcon.GALLERY, Glass.TextSecondary,
                Modifier.size(Glass.IconMedium))
        }
    }
}

/** v1.5.14 slide bar kecerahan vertikal di samping kotak kunci
 *  AF/AE (hanya tampil selama terkunci): geser = EV, ketuk
 *  ganda = netral. */
@Composable
private fun ExposureSlider(
    modifier: Modifier, index: Int, minIndex: Int, maxIndex: Int,
    step: Float, onIndex: (Int) -> Unit, onReset: () -> Unit,
) {
    var trackHeight by remember { mutableStateOf(1f) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        LarasGlyph(LarasIcon.SUN, Glass.AccentSoft,
            Modifier.size(Glass.IconSize))
        Spacer(Modifier.height(Glass.SpaceXs))
        // Lebar visual = konstanta geometri yang dicadangkan
        // LockOverlayGeometry (sebelumnya 34dp vs cadangan 38dp).
        Box(Modifier.width(LockOverlayGeometry.SLIDER_WIDTH_DP.dp)
            .height(180.dp)
            .clip(RoundedCornerShape(FrameRadius.PillPercent))
            .background(Glass.Ink.copy(alpha = 0.4f))
            .border(Glass.BorderHairline, Glass.Hairline, RoundedCornerShape(FrameRadius.PillPercent))
            .onSizeChanged { trackHeight = it.height.toFloat() }
            .pointerInput(minIndex, maxIndex) {
                detectVerticalDragGestures(
                    onDragStart = { off ->
                        onIndex(ExposureLogic.fractionToIndex(
                            1f - off.y / trackHeight, minIndex, maxIndex)) },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        onIndex(ExposureLogic.fractionToIndex(
                            1f - change.position.y / trackHeight,
                            minIndex, maxIndex)) })
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onReset() })
            },
            contentAlignment = Alignment.BottomCenter) {
            val fraction = ExposureLogic.indexToFraction(
                index, minIndex, maxIndex)
            Box(Modifier.fillMaxWidth()
                .fillMaxHeight(fraction.coerceIn(0.03f, 1f))
                .background(Glass.Accent.copy(alpha = 0.55f)))
            Box(Modifier.align(Alignment.Center)
                .fillMaxWidth().height(1.dp)
                .background(Glass.TextPrimary.copy(alpha = 0.5f)))
        }
        Spacer(Modifier.height(Glass.SpaceXs))
        Text(ExposureLogic.label(index, step),
            color = Glass.TextPrimary, fontSize = LarasType.Caption,
            fontWeight = FontWeight.SemiBold)
    }
}


private fun displayRotation(context: Context): Int =
    if (Build.VERSION.SDK_INT >= 30) {
        context.display?.rotation ?: Surface.ROTATION_0
    } else {
        @Suppress("DEPRECATION")
        (context as? Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }

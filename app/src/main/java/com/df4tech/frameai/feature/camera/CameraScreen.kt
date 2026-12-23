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
import com.df4tech.frameai.core.camera.LevelLogic
import com.df4tech.frameai.core.camera.PreviewStabilizer
import com.df4tech.frameai.core.perf.PerformanceProfile
import androidx.compose.ui.graphics.graphicsLayer
import com.df4tech.frameai.ui.Glass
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
import androidx.compose.ui.draw.scale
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
    var capturing by remember { mutableStateOf(false) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }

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
                        val prevLevel = smoothLevel
                        val lv = if (prevLevel == null) rawLevel else
                            LevelLogic.Level(
                                prevLevel.rollDeg +
                                    (rawLevel.rollDeg - prevLevel.rollDeg) * 0.35f,
                                prevLevel.pitchDeg +
                                    (rawLevel.pitchDeg - prevLevel.pitchDeg) * 0.35f)
                        smoothLevel = lv
                        val now = System.currentTimeMillis()
                        val dt = if (lastMs == 0L) 0.02f
                            else (now - lastMs) / 1000f
                        // Batasi recomposition ~30 fps; sensor boleh
                        // lebih cepat untuk spring stabilisasi.
                        if (now - lastMs >= profile.sensorIntervalMs ||
                            lastMs == 0L) {
                            lastMs = now
                            level = lv
                            compensation = if (stabilizeEffective)
                                stabilizer.update(lv,
                                    dt.coerceAtLeast(
                                        profile.sensorIntervalMs / 1000f))
                            else PreviewStabilizer.Compensation()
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

    val reduceMotion = rememberReduceMotion(profile.reduceAnimations)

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
            .padding(start = 32.dp, end = 32.dp, top = 32.dp,
                bottom = 32.dp + Glass.NavContentClearance),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("LARAS", color = Glass.TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("Crop & perbagus otomatis.",
                color = Glass.TextSecondary, fontSize = 15.sp)
            Spacer(Modifier.height(24.dp))
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                Text("Izinkan kamera", fontWeight = FontWeight.Bold)
            }
            if (permissionDenied) {
                Spacer(Modifier.height(16.dp))
                Text("Izin kamera ditolak.",
                    color = Glass.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)))
                    } catch (_: Throwable) {}
                }) { Text("Pengaturan aplikasi", color = Glass.TextPrimary) }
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
            detectTapGestures { offset ->
                previewView?.let { controller.tapFocus(it, offset.x, offset.y) }
                if (viewSize.width > 0 && viewSize.height > 0)
                    vm.setUserPoint(offset.x / viewSize.width, offset.y / viewSize.height)
            }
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
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = Glass.EdgePadding, end = Glass.EdgePadding,
                top = Glass.SpaceMd, bottom = Glass.NavContentClearance),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (state.status.isNotBlank()) {
                Text(state.status, color = Glass.TextSecondary, fontSize = 11.sp,
                    letterSpacing = 1.5.sp)
                Spacer(Modifier.height(Glass.SpaceXs))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                val shutterScale by animateFloatAsState(
                    if (capturing) 0.88f else 1f, spring(dampingRatio = 0.9f, stiffness = 420f), label = "shutter")
                // Jepret: cincin putih + inti brass (pola shutter pro).
                Box(Modifier.size(76.dp).scale(shutterScale).clip(CircleShape)
                    .border(3.dp, Glass.TextPrimary, CircleShape)
                    .clickable {
                        if (Build.VERSION.SDK_INT < 29 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else doCapture()
                    }.padding(7.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(Glass.Accent),
                        contentAlignment = Alignment.Center) {
                        if (capturing) Text("…", color = Glass.OnAccent, fontSize = 24.sp)
                    }
                }
            }
        }

        state.error?.let { err ->
            AlertDialog(onDismissRequest = { vm.setError(null) },
                containerColor = Glass.DialogContainer,
                title = { Text("LARAS", color = Glass.TextPrimary) },
                text = { Text(err, color = Glass.TextSecondary) },
                confirmButton = { TextButton(onClick = { vm.setError(null) }) {
                    Text("OK", color = Glass.AccentSoft, fontWeight = FontWeight.Bold) } })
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
        .clip(RoundedCornerShape(50))
        .background(Glass.Ink.copy(alpha = 0.45f))
        .padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text("%+.1f°".format(lv.rollDeg),
            color = if (lv.isLevel) Glass.Ready else Glass.AccentSoft,
            fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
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
            .padding(horizontal = 14.dp)
            .width(10.dp).height(180.dp)
            .clip(RoundedCornerShape(50))
            .background(Glass.Ink.copy(alpha = 0.38f))
            .border(1.dp, Glass.Hairline, RoundedCornerShape(50))) {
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

private fun displayRotation(context: Context): Int =
    if (Build.VERSION.SDK_INT >= 30) {
        context.display?.rotation ?: Surface.ROTATION_0
    } else {
        @Suppress("DEPRECATION")
        (context as? Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }

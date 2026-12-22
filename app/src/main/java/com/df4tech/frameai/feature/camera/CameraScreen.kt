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
import com.df4tech.frameai.core.advanced.AppMode
import com.df4tech.frameai.feature.editor.EditorScreen
import com.df4tech.frameai.feature.settings.SettingsDialog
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
fun CameraScreen(vm: CameraViewModel) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val state by vm.state.collectAsStateWithLifecycle()
    val editor by vm.editor.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }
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

    // Gallery pick needs no permission (system picker grants the URI).
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) vm.openEditor(uri)
    }

    val controller = remember { CameraController(context) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var flash by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var showGrid by remember { mutableStateOf(false) }

    fun doCapture() {
        if (capturing) return
        capturing = true
        scope.launch {
            val uri = controller.capture()
            capturing = false
            if (uri != null) {
                vm.setLastPhoto(uri)
                vm.openEditor(uri) // original saved; AI crops a separate result
            } else vm.setError("Gagal mengambil foto")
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

    if (showSettings) {
        val models by vm.models.collectAsStateWithLifecycle()
        val modelDownload by vm.modelDownload.collectAsStateWithLifecycle()
        SettingsDialog(settings, models, modelDownload,
            onDismiss = { showSettings = false },
            onMode = { vm.setMode(it) },
            onSaveProvider = { cfg, key, pack -> vm.saveProvider(cfg, key, pack) },
            onSaveCloudflare = { id, token -> vm.saveCloudflare(id, token) },
            onSetAdvanced = { vm.setAdvancedProvider(it) },
            onFetchPack = { vm.fetchPresetPack() },
            onResetLearning = { vm.resetLearning() },
            onDownloadModel = { m -> vm.downloadModel(m) },
            onDownloadAllModels = { vm.downloadAllModels() },
            onCancelDownload = { vm.cancelModelDownload() },
            onDeleteModel = { vm.deleteModel(it) })
    }
    val reduceMotion = rememberReduceMotion()
    AnimatedVisibility(visible = editor.open,
        enter = if (reduceMotion) fadeIn() else
            slideInVertically(spring(stiffness = 260f)) { it / 6 } + fadeIn(),
        exit = if (reduceMotion) fadeOut() else
            slideOutVertically(spring(stiffness = 300f)) { it / 6 } + fadeOut()) {
        EditorScreen(vm, editor)
    }
    if (editor.open) return

    if (!hasPermission) {
        Column(Modifier.fillMaxSize().background(Glass.Ink).padding(32.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("FRAME AI", color = Glass.TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("Crop & perbagus otomatis.",
                color = Glass.TextSecondary, fontSize = 15.sp)
            Spacer(Modifier.height(24.dp))
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                Text("Izinkan kamera", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { galleryLauncher.launch("image/*") },
                modifier = Modifier.heightIn(min = 52.dp)) {
                Text("Galeri", color = Glass.TextPrimary)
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
                previewView = this
                controller.bind(owner, this, vm.analyzer) { vm.setError(it) }
            }
        }, modifier = Modifier.fillMaxSize().onSizeChanged { viewSize = it }.pointerInput(Unit) {
            detectTapGestures { offset ->
                previewView?.let { controller.tapFocus(it, offset.x, offset.y) }
                if (viewSize.width > 0 && viewSize.height > 0)
                    vm.setUserPoint(offset.x / viewSize.width, offset.y / viewSize.height)
            }
        })

        // Grid sepertiga tipis (opsional) + titik subjek: reticle halus.
        Canvas(Modifier.fillMaxSize()) {
            if (showGrid) {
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

        // Scrim tepi atas: keterbacaan teks polos di preview terang.
        Box(Modifier.fillMaxWidth().height(120.dp).align(Alignment.TopCenter)
            .background(Brush.verticalGradient(
                listOf(Glass.Ink.copy(alpha = 0.55f), Color.Transparent))))
        // Bar atas satu lapis: merek kiri, kontrol tepi kanan (maks 3).
        Row(Modifier.fillMaxWidth().statusBarsPadding()
            .padding(horizontal = Glass.EdgePadding, vertical = Glass.SpaceSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("FRAME AI", color = Glass.TextPrimary, fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp, letterSpacing = 3.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(Glass.SpaceXs)) {
                TextAction("Grid", selected = showGrid) { showGrid = !showGrid }
                TextAction("Flash", selected = flash) {
                    val want = !flash
                    if (controller.setFlash(want)) flash = want
                    else vm.setError("Flash tidak tersedia")
                }
                TextAction("Putar") {
                    previewView?.let { controller.toggleLens(owner, it, vm.analyzer) { e -> vm.setError(e) } }
                }
            }
        }

        // Zona jempol bawah: status tipis, strip mode, baris jepret.
        // Tanpa kartu: hanya scrim gradien menyatu ke tepi layar.
        Box(Modifier.fillMaxWidth().height(if (isLandscape) 150.dp else 220.dp)
            .align(Alignment.BottomCenter)
            .background(Brush.verticalGradient(
                listOf(Color.Transparent, Glass.Ink.copy(alpha = 0.72f)))))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = Glass.EdgePadding, vertical = Glass.SpaceMd),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (state.status.isNotBlank()) {
                Text(state.status, color = Glass.TextSecondary, fontSize = 11.sp,
                    letterSpacing = 1.5.sp)
                Spacer(Modifier.height(Glass.SpaceXs))
            }
            // Strip mode teks (pola iPhone/Pixel), bukan chip pill.
            Row(horizontalArrangement = Arrangement.spacedBy(Glass.SpaceLg)) {
                TextAction("OFFLINE", selected = settings.mode == AppMode.OFFLINE) {
                    vm.setMode(AppMode.OFFLINE)
                }
                TextAction("ONLINE", selected = settings.mode == AppMode.ONLINE) {
                    vm.setMode(AppMode.ONLINE)
                }
            }
            Spacer(Modifier.height(Glass.SpaceSm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                // Kiri: galeri / edit foto terakhir (satu target).
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                        .background(Glass.SurfaceRaised.copy(alpha = 0.65f))
                        .border(1.dp, Glass.Hairline, RoundedCornerShape(10.dp))
                        .clickable {
                            val uri = state.lastPhoto
                            if (uri != null) vm.openEditor(uri)
                            else galleryLauncher.launch("image/*")
                        }, contentAlignment = Alignment.Center) {
                        Text(if (state.lastPhoto != null) "Edit" else "Galeri",
                            color = Glass.TextPrimary, fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
                val shutterScale by animateFloatAsState(
                    if (capturing) 0.88f else 1f, spring(dampingRatio = 0.9f, stiffness = 420f), label = "shutter")
                // Jepret: cincin putih + inti brass (pola shutter pro).
                Box(Modifier.size(76.dp).scale(shutterScale).clip(CircleShape)
                    .border(3.dp, Glass.TextPrimary, CircleShape)
                    .clickable(enabled = !capturing) {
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
                Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) {
                    TextAction("Atur") { showSettings = true }
                }
            }
        }

        state.error?.let { err ->
            AlertDialog(onDismissRequest = { vm.setError(null) },
                containerColor = Glass.DialogContainer,
                title = { Text("FRAME AI", color = Glass.TextPrimary) },
                text = { Text(err, color = Glass.TextSecondary) },
                confirmButton = { TextButton(onClick = { vm.setError(null) }) {
                    Text("OK", color = Glass.AccentSoft, fontWeight = FontWeight.Bold) } })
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

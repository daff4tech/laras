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
import com.df4tech.frameai.ui.GlassPanel
import com.df4tech.frameai.ui.glassChip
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

        // Only the single subject point — no frame, no arrows, no grid.
        Canvas(Modifier.fillMaxSize()) {
            state.primary?.let { p ->
                val cx = size.width * p.box.centerX; val cy = size.height * p.box.centerY
                drawCircle(Glass.Ink.copy(alpha = 0.5f), 17f, Offset(cx, cy))
                drawCircle(Glass.Accent, 11f, Offset(cx, cy))
                drawCircle(Glass.TextPrimary, 4.5f, Offset(cx, cy))
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 40.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("FRAME AI", color = Glass.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                letterSpacing = 3.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallChip("Galeri") { galleryLauncher.launch("image/*") }
                SmallChip(if (flash) "Flash •" else "Flash") {
                    val want = !flash
                    if (controller.setFlash(want)) flash = want
                    else vm.setError("Flash tidak tersedia")
                }
                SmallChip("Putar") {
                    previewView?.let { controller.toggleLens(owner, it, vm.analyzer) { e -> vm.setError(e) } }
                }
            }
        }

        Row(Modifier.align(Alignment.TopCenter).padding(top = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallChip("Offline", selected = settings.mode == AppMode.OFFLINE) {
                vm.setMode(AppMode.OFFLINE)
            }
            SmallChip("Online", selected = settings.mode == AppMode.ONLINE) {
                vm.setMode(AppMode.ONLINE)
            }
            SmallChip("Pengaturan") { showSettings = true }
        }

        GlassPanel(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(state.status, color = Glass.TextPrimary, fontSize = 13.sp,
                letterSpacing = 1.sp)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                state.lastPhoto?.let { uri ->
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                        .background(Glass.SurfaceRaised)
                        .border(1.dp, Glass.Hairline, RoundedCornerShape(10.dp))
                        .clickable { vm.openEditor(uri) }, contentAlignment = Alignment.Center) {
                        Text("Edit", color = Glass.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                } ?: Spacer(Modifier.size(52.dp))
                val shutterScale by animateFloatAsState(
                    if (capturing) 0.88f else 1f, spring(dampingRatio = 0.9f, stiffness = 420f), label = "shutter")
                Box(Modifier.size(78.dp).scale(shutterScale).clip(CircleShape)
                    .background(Glass.Accent)
                    .border(3.dp, Glass.TextPrimary, CircleShape)
                    .clickable(enabled = !capturing) {
                        if (Build.VERSION.SDK_INT < 29 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else doCapture()
                    }, contentAlignment = Alignment.Center) {
                    if (capturing) Text("…", color = Glass.OnAccent, fontSize = 26.sp)
                }
                Spacer(Modifier.size(52.dp))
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

@Composable
private fun SmallChip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).glassChip(selected)
        .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = Glass.onChip(selected),
            fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

private fun displayRotation(context: Context): Int =
    if (Build.VERSION.SDK_INT >= 30) {
        context.display?.rotation ?: Surface.ROTATION_0
    } else {
        @Suppress("DEPRECATION")
        (context as? Activity)?.windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }

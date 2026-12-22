package com.df4tech.frameai.feature.editor

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.df4tech.frameai.core.advanced.AppMode
import com.df4tech.frameai.core.advanced.EnhancePreset
import com.df4tech.frameai.core.advanced.LearningLogic
import com.df4tech.frameai.core.advanced.PlatformPreset
import com.df4tech.frameai.core.advanced.PlatformSafeArea
import com.df4tech.frameai.core.online.Cloudflare
import com.df4tech.frameai.core.online.OnlineFeature
import com.df4tech.frameai.core.online.QuotaState
import com.df4tech.frameai.domain.AspectChoice
import com.df4tech.frameai.domain.CandidateStyle
import com.df4tech.frameai.feature.camera.CameraViewModel
import com.df4tech.frameai.feature.camera.EditorUiState
import com.df4tech.frameai.feature.settings.SettingsDialog
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.glassCard
import com.df4tech.frameai.ui.glassChip
import com.df4tech.frameai.ui.glassTextFieldColors
import com.df4tech.frameai.ui.rememberReduceMotion

/** Dashboard tabs: satu layar pemrosesan, dikelompokkan per niat. */
private enum class DashTab(val label: String) {
    CROP("Crop"), WARNA("Warna"), AI("AI"), ONLINE("Online"),
}

/**
 * Editor dashboard utuh (v1.3.2): foto tetap di tengah (frame crop atau
 * hasil + hold-to-compare), semua fitur pemrosesan ada di panel bawah
 * bertingkat (ciut / setengah / penuh, seret handle-nya) dengan tab
 * Crop | Warna | AI | Online. Simpan/bagikan selalu terlihat di dasar
 * panel. Status yang belum siap (model belum terunduh, token kosong)
 * tampil di tempat dengan aksi langsung — tidak disembunyikan dan
 * tidak perlu jauh-jauh membuka pengaturan; pengaturan mendalam
 * (token, provider lanjutan, hapus model) tetap di dialog pengaturan.
 * Semua aksi memakai ViewModel/state yang sama seperti sebelumnya.
 */
@Composable
fun EditorScreen(vm: CameraViewModel, e: EditorUiState) {
    val context = LocalContext.current
    var comparing by remember { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()
    var showSettings by remember { mutableStateOf(false) }
    var onlinePrompt by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(DashTab.CROP) }
    var panelLevel by remember { mutableIntStateOf(1) } // 0 ciut, 1 setengah, 2 penuh
    var showResult by remember { mutableStateOf(false) }
    var armedDownload by remember { mutableStateOf<String?>(null) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val modelDownload by vm.modelDownload.collectAsStateWithLifecycle()
    if (showSettings) {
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
    var imageBox by remember { mutableStateOf(IntSize.Zero) }
    // API 26-28: MediaStore insert needs WRITE_EXTERNAL_STORAGE. The shutter
    // path asks before capture, but the gallery path never did, so saving
    // from the editor failed forever with "coba lagi" on those versions.
    val storageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.saveResult()
        else vm.setEditorMessage(
            "Izin penyimpanan ditolak")
    }
    fun saveWithPermission() {
        if (Build.VERSION.SDK_INT < 29 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else vm.saveResult()
    }
    fun selectTab(t: DashTab) {
        tab = t
        // Crop shows the frame; other tabs show the result live.
        showResult = t != DashTab.CROP
        if (panelLevel == 0) panelLevel = 1
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Glass.Ink)) {
        val maxH = maxHeight
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("FRAME AI", color = Glass.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp, letterSpacing = 3.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(if (settings.mode == AppMode.ONLINE) "Online" else "Offline",
                        selected = true) { selectTab(DashTab.ONLINE) }
                    Chip("Pengaturan") { showSettings = true }
                    Chip("Tutup") { vm.closeEditor() }
                }
            }

            if (e.loading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Glass.Accent)
                        Spacer(Modifier.height(12.dp))
                        Text("Menganalisis…", color = Glass.TextSecondary, fontSize = 13.sp)
                    }
                }
                return@Column
            }
            val source = e.sourceBitmap
            if (source == null) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center) {
                    Text(e.message ?: "Foto tidak bisa dibuka",
                        color = Glass.TextPrimary, fontSize = 15.sp)
                }
                return@Column
            }

            // ---- Foto di tengah: frame crop ATAU hasil (hold-to-compare) ----
            Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp)
                .onSizeChanged { imageBox = it },
                contentAlignment = Alignment.Center) {
                if (showResult) {
                    val shown = if (comparing) e.originalCropBitmap
                        else (e.onlineResult ?: e.previewBitmap)
                    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                        .background(Glass.SurfaceDeep)
                        .border(1.dp, Glass.edgeBrush(), RoundedCornerShape(14.dp))
                        .pointerInput(Unit) {
                            detectTapGestures(onPress = {
                                comparing = true
                                tryAwaitRelease()
                                comparing = false
                            })
                        }, contentAlignment = Alignment.Center) {
                        if (shown != null) {
                            Crossfade(targetState = shown, animationSpec = tween(220),
                                label = "preview") { bmp ->
                                Image(bmp.asImageBitmap(),
                                    contentDescription = if (comparing) "Sebelum"
                                        else "Sesudah diperbagus",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit)
                            }
                        } else CircularProgressIndicator(color = Glass.Accent)
                        Text(if (comparing) "SEBELUM" else "SESUDAH",
                            color = Glass.TextPrimary, fontSize = 10.sp, letterSpacing = 2.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Glass.Ink.copy(alpha = 0.6f))
                                .padding(horizontal = 12.dp, vertical = 5.dp))
                    }
                } else {
                    val imgAspect = source.width.toFloat() / source.height
                    val boxAspect = if (imageBox.height > 0)
                        imageBox.width.toFloat() / imageBox.height else imgAspect
                    val dispW: Float; val dispH: Float
                    if (imgAspect > boxAspect) {
                        dispW = imageBox.width.toFloat(); dispH = dispW / imgAspect
                    } else {
                        dispH = imageBox.height.toFloat(); dispW = dispH * imgAspect
                    }
                    val offX = (imageBox.width - dispW) / 2f
                    val offY = (imageBox.height - dispH) / 2f
                    Image(source.asImageBitmap(), contentDescription = "Foto asli",
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    val animSpec = if (reduceMotion) tween<Float>(0)
                        else spring<Float>(dampingRatio = 0.85f, stiffness = 420f)
                    val aLeft by animateFloatAsState(e.activeCrop?.left ?: 0f, animSpec, label = "cropL")
                    val aTop by animateFloatAsState(e.activeCrop?.top ?: 0f, animSpec, label = "cropT")
                    val aRight by animateFloatAsState(e.activeCrop?.right ?: 1f, animSpec, label = "cropR")
                    val aBottom by animateFloatAsState(e.activeCrop?.bottom ?: 1f, animSpec, label = "cropB")
                    Canvas(Modifier.fillMaxSize()) {
                        val crop = e.activeCrop?.copy(left = aLeft, top = aTop,
                            right = aRight, bottom = aBottom) ?: return@Canvas
                        val l = offX + crop.left * dispW; val t = offY + crop.top * dispH
                        val r = offX + crop.right * dispW; val b = offY + crop.bottom * dispH
                        val dim = Glass.Ink.copy(alpha = 0.55f)
                        drawRect(dim, Offset(offX, offY),
                            androidx.compose.ui.geometry.Size(dispW, t - offY))
                        drawRect(dim, Offset(offX, b),
                            androidx.compose.ui.geometry.Size(dispW, offY + dispH - b))
                        drawRect(dim, Offset(offX, t),
                            androidx.compose.ui.geometry.Size(l - offX, b - t))
                        drawRect(dim, Offset(r, t),
                            androidx.compose.ui.geometry.Size(offX + dispW - r, b - t))
                        val arm = minOf(r - l, b - t) * 0.16f; val sw = 6f
                        listOf(
                            Offset(l, t) to Offset(l + arm, t), Offset(l, t) to Offset(l, t + arm),
                            Offset(r, t) to Offset(r - arm, t), Offset(r, t) to Offset(r, t + arm),
                            Offset(l, b) to Offset(l + arm, b), Offset(l, b) to Offset(l, b - arm),
                            Offset(r, b) to Offset(r - arm, b), Offset(r, b) to Offset(r, b - arm),
                        ).forEach { (a, bb) ->
                            drawLine(Glass.Accent, a, bb, sw, StrokeCap.Round)
                        }
                        if (e.platform != PlatformPreset.NONE) {
                            val danger = Glass.Danger.copy(alpha = 0.22f)
                            val cw = r - l; val ch = b - t
                            drawRect(danger, Offset(l, t),
                                androidx.compose.ui.geometry.Size(cw, ch * e.platform.safeTop))
                            drawRect(danger, Offset(l, b - ch * e.platform.safeBottom),
                                androidx.compose.ui.geometry.Size(cw, ch * e.platform.safeBottom))
                            if (e.platform.safeRight > 0f) drawRect(danger,
                                Offset(r - cw * e.platform.safeRight, t),
                                androidx.compose.ui.geometry.Size(cw * e.platform.safeRight, ch))
                        }
                        e.primary?.let { p ->
                            val cx = offX + p.box.centerX * dispW
                            val cy = offY + p.box.centerY * dispH
                            drawCircle(Glass.Ink.copy(alpha = 0.5f), 15f, Offset(cx, cy))
                            drawCircle(Glass.Accent, 10f, Offset(cx, cy))
                            drawCircle(Glass.TextPrimary, 4f, Offset(cx, cy))
                        }
                    }
                    Box(Modifier.fillMaxSize().pointerInput(e.pickSubjectMode, dispW, dispH) {
                        if (e.pickSubjectMode) {
                            detectTapGestures { offset ->
                                if (dispW > 0 && dispH > 0) {
                                    val nx = ((offset.x - offX) / dispW).coerceIn(0f, 1f)
                                    val ny = ((offset.y - offY) / dispH).coerceIn(0f, 1f)
                                    vm.pickSubjectAt(nx, ny)
                                }
                            }
                        } else {
                            detectTransformGestures { _, pan, zoom, _ ->
                                if (dispW > 0 && dispH > 0) {
                                    if (zoom != 1f) vm.pinchCrop(zoom)
                                    if (pan.x != 0f || pan.y != 0f)
                                        vm.dragCrop(pan.x / dispW, pan.y / dispH)
                                }
                            }
                        }
                    })
                    if (e.pickSubjectMode) {
                        Text("Ketuk subjeknya", color = Glass.OnAccent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                                .clip(RoundedCornerShape(50)).background(Glass.Accent)
                                .padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
                // Saklar Frame/Hasil selalu di pojok foto.
                Row(Modifier.align(Alignment.TopEnd).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("Frame", selected = !showResult) {
                        showResult = false
                    }
                    Chip("Hasil", selected = showResult) {
                        showResult = true
                    }
                }
            }

            // ---- Panel dashboard bawah bertingkat ----
            val panelTarget = when (panelLevel) {
                0 -> 168.dp
                2 -> maxH * 0.74f
                else -> maxH * 0.46f
            }.coerceAtMost(maxH * 0.82f)
            val panelHeight by animateDpAsState(panelTarget,
                if (reduceMotion) tween(0)
                else spring(dampingRatio = 0.9f, stiffness = 380f), label = "panel")
            val missingModels = models.count { !it.installed }
            val tokenMissing = Cloudflare.guard(settings.cfAccountId, settings.hasCfToken) != null &&
                !(settings.advancedProviderEnabled && settings.provider.configured)
            Column(Modifier.fillMaxWidth().height(panelHeight)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Glass.panelBrush(0.72f))
                .border(1.dp, Glass.edgeBrush(),
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .padding(horizontal = 16.dp)) {
                // Handle: seret naik/turun atau ketuk untuk ganti tingkat.
                var dragAccum by remember { mutableFloatStateOf(0f) }
                Box(Modifier.fillMaxWidth().heightIn(min = 36.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { dragAccum = 0f },
                            onDragEnd = {
                                panelLevel = when {
                                    dragAccum < -60f -> (panelLevel + 1).coerceAtMost(2)
                                    dragAccum > 60f -> (panelLevel - 1).coerceAtLeast(0)
                                    else -> panelLevel
                                }
                            }) { _, dragAmount -> dragAccum += dragAmount }
                    }
                    .clickable { panelLevel = if (panelLevel == 2) 1 else panelLevel + 1 },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.width(40.dp).height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Glass.TextMuted.copy(alpha = 0.55f)))
                }
                // Tab segmen: Crop | Warna | AI | Online (+ titik perhatian).
                Row(Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(Glass.RadiusPill))
                    .background(Glass.SurfaceDeep.copy(alpha = 0.72f))
                    .border(1.dp, Glass.Hairline, RoundedCornerShape(Glass.RadiusPill))
                    .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DashTab.entries.forEach { t ->
                        val sel = tab == t
                        val bg by animateColorAsState(
                            if (sel) Glass.SurfaceRaised else Color.Transparent,
                            tween(if (reduceMotion) 0 else 220), label = "tab")
                        Box(Modifier.weight(1f).heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(Glass.RadiusPill))
                            .background(bg)
                            .clickable { selectTab(t) }
                            .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (sel) Box(Modifier.size(5.dp).clip(CircleShape)
                                    .background(Glass.Accent))
                                Text(t.label,
                                    color = if (sel) Glass.TextPrimary else Glass.TextMuted,
                                    fontSize = 13.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold
                                        else FontWeight.Normal)
                                if ((t == DashTab.AI && missingModels > 0) ||
                                    (t == DashTab.ONLINE && tokenMissing))
                                    Box(Modifier.size(5.dp).clip(CircleShape)
                                        .background(Glass.Warning))
                            }
                        }
                    }
                }
                // Isi tab (scroll sendiri; panel ciut menyembunyikannya).
                if (panelLevel > 0) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Crossfade(targetState = tab,
                            animationSpec = tween(if (reduceMotion) 0 else 200),
                            label = "tabContent") { current ->
                            Column(Modifier.fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 10.dp)) {
                                when (current) {
                                    DashTab.CROP -> CropTab(vm, e, settings.learningCounts)
                                    DashTab.WARNA -> WarnaTab(vm, e, settings.customPresets)
                                    DashTab.AI -> AiTab(vm, e, models, modelDownload,
                                        armedDownload, { armedDownload = it }, reduceMotion)
                                    DashTab.ONLINE -> OnlineTab(vm, e, settings,
                                        onlinePrompt, { onlinePrompt = it },
                                        { showSettings = true }, reduceMotion)
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                // Pesan status + simpan/bagikan: selalu terlihat.
                e.message?.let {
                    Text(it, color = if (e.saved != null) Glass.Ready else Glass.Warning,
                        fontSize = 12.sp, maxLines = 2,
                        modifier = Modifier.padding(vertical = 4.dp))
                }
                if (e.saved == null) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 54.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Glass.Accent)
                        .clickable(enabled = !e.saving) { saveWithPermission() }
                        .padding(horizontal = 20.dp, vertical = 13.dp),
                        contentAlignment = Alignment.Center) {
                        Text(if (e.saving) "Menyimpan…" else "Simpan",
                            color = Glass.OnAccent, fontWeight = FontWeight.Bold,
                            fontSize = 16.sp)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(e.saved.uri, "image/jpeg")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                })
                            } catch (_: Throwable) {}
                        }, modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                            Text("Buka", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(onClick = {
                            try {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/jpeg"
                                    putExtra(Intent.EXTRA_STREAM, e.saved.uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(send, "Bagikan foto"))
                            } catch (_: Throwable) {}
                        }, modifier = Modifier.weight(1f).heightIn(min = 54.dp)) {
                            Text("Bagikan", color = Glass.TextPrimary, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = { vm.closeEditor() },
                            modifier = Modifier.weight(1f).heightIn(min = 54.dp)) {
                            Text("Selesai", color = Glass.TextPrimary)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

// ---------------- Tab Crop ----------------
@Composable
private fun CropTab(vm: CameraViewModel, e: EditorUiState,
                    learningCounts: Map<String, Int>) {
    val source = e.sourceBitmap
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LearningLogic.prioritize(CandidateStyle.entries.toList(), learningCounts) {
            "style:" + it.name
        }.forEach { style ->
            val cand = e.candidates.firstOrNull { it.style == style }
            val isSel = e.selectedStyle == style
            val thumb = remember(cand?.crop, source) {
                if (source == null) null else cand?.let {
                    com.df4tech.frameai.core.enhance.EnhanceEngine.cropThumbnail(source, it.crop)
                }
            }
            val cardScale by animateFloatAsState(if (isSel) 1.03f else 1f,
                spring(stiffness = 500f), label = "cand")
            Column(Modifier.weight(1f).scale(cardScale)
                .glassCard(isSel)
                .clickable { vm.selectStyle(style) }.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (thumb != null) {
                    Image(thumb.asImageBitmap(), contentDescription = style.labelId,
                        modifier = Modifier.fillMaxWidth().height(64.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop)
                } else {
                    Box(Modifier.fillMaxWidth().height(64.dp)
                        .clip(RoundedCornerShape(8.dp)).background(Glass.SurfaceRaised))
                }
                Spacer(Modifier.height(4.dp))
                Text("${style.labelId}${cand?.let { " ${it.score.toInt()}" } ?: ""}" +
                    if (LearningLogic.recommendedStyle(learningCounts) == style) " ★" else "",
                    color = if (isSel) Glass.AccentSoft else Glass.TextPrimary,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    e.selected?.let { cand ->
        Spacer(Modifier.height(8.dp))
        Text("Skor ${cand.score.toInt()} • ${(cand.confidence * 100).toInt()}%",
            color = Glass.TextMuted, fontSize = 11.sp, letterSpacing = 1.sp)
    }
    Spacer(Modifier.height(10.dp))
    SectionLabel("RASIO")
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AspectChoice.entries.forEach { a ->
            Chip(a.label, selected = e.aspect == a) {
                vm.selectAspect(a)
            }
        }
        Chip("Subjek", selected = e.pickSubjectMode) {
            vm.setPickSubjectMode(!e.pickSubjectMode)
        }
        if (e.manualCrop != null) Chip("Reset") { vm.resetManualCrop() }
    }
    if (PlatformSafeArea.subjectInUnsafeZone(e.platform,
            e.activeCrop ?: com.df4tech.frameai.domain.NormRect(0f, 0f, 1f, 1f),
            e.primary?.box)) {
        Text(PlatformSafeArea.warning(e.platform), color = Glass.Warning, fontSize = 12.sp,
            modifier = Modifier.padding(top = 6.dp))
    }
    Spacer(Modifier.height(10.dp))
    SectionLabel("PLATFORM")
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PlatformPreset.entries.forEach { platform ->
            Chip(platform.label, selected = e.platform == platform) {
                vm.selectPlatform(platform)
            }
        }
    }
}

// ---------------- Tab Warna ----------------
@Composable
private fun WarnaTab(vm: CameraViewModel, e: EditorUiState,
                     customPresets: List<com.df4tech.frameai.core.advanced.CustomPreset>) {
    SectionLabel("PRESET")
    Spacer(Modifier.height(6.dp))
    for (rowStart in EnhancePreset.entries.indices step 2) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnhancePreset.entries.subList(rowStart,
                minOf(rowStart + 2, EnhancePreset.entries.size)).forEach { preset ->
                val sel = e.customPresetName == null && e.preset == preset
                Box(Modifier.weight(1f).heightIn(min = 56.dp)
                    .glassCard(sel)
                    .clickable { vm.selectPreset(preset) }.padding(12.dp),
                    contentAlignment = Alignment.CenterStart) {
                    Text(preset.label,
                        color = if (sel) Glass.AccentSoft else Glass.TextPrimary,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    if (customPresets.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            customPresets.forEach { custom ->
                Chip(custom.name, selected = e.customPresetName == custom.name) {
                    vm.selectCustomPreset(custom.name)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        SectionLabel("INTENSITAS")
        Text("${(e.intensity * 100).toInt()}%", color = Glass.AccentSoft,
            fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
    Slider(value = e.intensity, onValueChange = { vm.setIntensity(it) },
        colors = SliderDefaults.colors(thumbColor = Glass.Accent,
            activeTrackColor = Glass.Accent, inactiveTrackColor = Glass.SurfaceRaised))

}

// ---------------- Tab AI (offline) ----------------
@Composable
private fun AiTab(vm: CameraViewModel, e: EditorUiState,
                  models: List<com.df4tech.frameai.data.ModelStatus>,
                  modelDownload: String?,
                  armedDownload: String?, onArm: (String?) -> Unit,
                  reduceMotion: Boolean) {
    fun installed(id: String) = models.firstOrNull { it.model.id == id }?.installed == true
    SectionLabel("DI PERANGKAT")
    Spacer(Modifier.height(6.dp))
    // Aksi yang bisa dijalankan sekarang, dengan status jujur di tempat.
    val actions = listOf(
        Triple("upscale", "Upscale",
            if (installed("realesrgan-x4v3")) "AI" else "2x"),
        Triple("inpaint", "Hapus pengganggu", "OpenCV"),
        Triple("denoise", "Denoise", "OpenCV"),
    )
    actions.forEach { (kind, label, status) ->
        val busy = e.onlineBusy == kind
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .glassCard(busy)
            .clickable(enabled = e.onlineBusy == null) { vm.runOfflineFeature(kind) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (busy) "Memproses…" else label, color = Glass.TextPrimary,
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Text(status, color = Glass.TextMuted, fontSize = 11.sp, letterSpacing = 1.sp)
            Text("Jalankan", color = Glass.AccentSoft, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
    }
    if (e.onlineResult != null) {
        Chip("Buang hasil") { vm.clearOnlineResult() }
        Spacer(Modifier.height(8.dp))
    }
    Spacer(Modifier.height(4.dp))
    SectionLabel("MODEL")
    Spacer(Modifier.height(6.dp))
    models.forEach { status ->
        val m = status.model
        val downloading = modelDownload?.startsWith(m.id + "|") == true
        val progress = modelDownload?.substringAfter("|")?.toFloatOrNull() ?: 0f
        Column(Modifier.fillMaxWidth().glassCard(status.installed).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(m.label, color = Glass.TextPrimary,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(when {
                        downloading -> "${(progress * 100).toInt()}%"
                        status.installed -> "Terpasang"
                        m.id == "nafnet" || m.id == "ddcolor-tiny" ->
                            "${m.sizeLabel()} • menyusul"
                        else -> m.sizeLabel()
                    }, color = if (status.installed) Glass.Ready else Glass.TextMuted,
                        fontSize = 11.sp)
                }
                when {
                    downloading -> TextButton(onClick = { vm.cancelModelDownload() },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Batal", color = Glass.Danger, fontWeight = FontWeight.Bold)
                    }
                    status.installed -> Text("Siap", color = Glass.Ready,
                        fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    armedDownload == m.id -> TextButton(onClick = {
                        onArm(null); vm.downloadModel(m)
                    }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Unduh ${m.sizeLabel()}?", color = Glass.Warning,
                            fontWeight = FontWeight.Bold)
                    }
                    else -> TextButton(onClick = { onArm(m.id) },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Unduh", color = Glass.AccentSoft,
                            fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (downloading) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = Glass.Accent, trackColor = Glass.SurfaceRaised)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    val missing = models.filter { !it.installed }
    if (missing.isNotEmpty()) {
        val totalMb = missing.sumOf { it.model.sizeBytes } / 1_000_000
        Chip(if (armedDownload == "all") "Unduh $totalMb MB?" else "Unduh semua • $totalMb MB") {
            if (armedDownload == "all") { onArm(null); vm.downloadAllModels() }
            else onArm("all")
        }
    }
}

// ---------------- Tab Online ----------------
@Composable
private fun OnlineTab(vm: CameraViewModel, e: EditorUiState,
                      settings: com.df4tech.frameai.data.AppSettingsState,
                      prompt: String, onPrompt: (String) -> Unit,
                      onOpenSettings: () -> Unit, reduceMotion: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Offline", selected = settings.mode == AppMode.OFFLINE) {
            vm.setMode(AppMode.OFFLINE)
        }
        Chip("Online", selected = settings.mode == AppMode.ONLINE) {
            vm.setMode(AppMode.ONLINE)
        }
    }
    Spacer(Modifier.height(8.dp))
    if (settings.mode != AppMode.ONLINE) {
        Chip("Aktifkan Online") { vm.setMode(AppMode.ONLINE) }
        return
    }
    val remaining = settings.quota.remaining(QuotaState.todayUtc())
    val used = Cloudflare.FREE_NEURONS_PER_DAY - remaining
    Column(Modifier.fillMaxWidth().glassCard().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("KUOTA", color = Glass.TextMuted, fontSize = 11.sp, letterSpacing = 2.sp)
            Text("${(remaining / Cloudflare.FREE_NEURONS_PER_DAY * 100).toInt()}%",
                color = Glass.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { (used / Cloudflare.FREE_NEURONS_PER_DAY).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = if (remaining < 1000) Glass.Warning else Glass.Accent,
            trackColor = Glass.SurfaceRaised)
        Text("±${(remaining / 110).toInt()} edit • reset 00:00 UTC",
            color = Glass.TextMuted, fontSize = 11.sp,
            modifier = Modifier.padding(top = 6.dp))
    }
    Spacer(Modifier.height(8.dp))
    if (Cloudflare.guard(settings.cfAccountId, settings.hasCfToken) != null &&
        !(settings.advancedProviderEnabled && settings.provider.configured)) {
        Text("Token belum diisi.", color = Glass.Warning, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Chip("Pengaturan") { onOpenSettings() }
        return
    }
    OutlinedTextField(prompt, onPrompt,
        label = { Text("Instruksi") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
        colors = glassTextFieldColors())
    Spacer(Modifier.height(8.dp))
    val features = OnlineFeature.entries
    for (rowStart in features.indices step 2) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            features.subList(rowStart, minOf(rowStart + 2, features.size)).forEach { feature ->
                Box(Modifier.weight(1f).heightIn(min = 52.dp)
                    .glassCard(e.onlineBusy == feature.label)
                    .clickable(enabled = e.onlineBusy == null) {
                        vm.runOnlineFeature(feature, prompt)
                    }.padding(horizontal = 10.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center) {
                    val pulse = if (e.onlineBusy == feature.label && !reduceMotion) {
                        val tr = rememberInfiniteTransition(label = "busy")
                        tr.animateFloat(0.45f, 1f, infiniteRepeatable(
                            tween(650), RepeatMode.Reverse), label = "pulse").value
                    } else 1f
                    Text(if (e.onlineBusy == feature.label) "Memproses…"
                        else feature.label,
                        modifier = Modifier.alpha(pulse),
                        color = Glass.TextPrimary, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold)
                }
            }
            if (features.size - rowStart == 1) Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Generate") { vm.runGenerate(prompt) }
        if (e.onlineResult != null)
            Chip("Buang hasil") { vm.clearOnlineResult() }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).glassChip(selected)
        .clickable { onClick() }.padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = Glass.onChip(selected),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Label seksi kecil: huruf kapital berjarak, tanpa teks penjelas. */
@Composable
private fun SectionLabel(text: String) {
    Text(text, color = Glass.TextMuted, fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
}

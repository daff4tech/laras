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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.df4tech.frameai.core.advanced.AiMath
import com.df4tech.frameai.core.advanced.EnhancePreset
import com.df4tech.frameai.core.advanced.LearningLogic
import com.df4tech.frameai.core.advanced.PlatformPreset
import com.df4tech.frameai.core.advanced.PlatformSafeArea
import com.df4tech.frameai.domain.AspectChoice
import com.df4tech.frameai.domain.CandidateStyle
import com.df4tech.frameai.feature.camera.CameraViewModel
import com.df4tech.frameai.feature.camera.EditorUiState
import com.df4tech.frameai.ui.FrameRadius
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.LarasType
import com.df4tech.frameai.ui.HairlineDivider
import com.df4tech.frameai.ui.SectionLabel
import com.df4tech.frameai.ui.LarasGlyph
import com.df4tech.frameai.ui.LarasIcon
import com.df4tech.frameai.ui.LiquidGlassPillTrack
import com.df4tech.frameai.ui.larasSliderColors
import com.df4tech.frameai.ui.TextAction
import com.df4tech.frameai.ui.rememberReduceMotion

/** Dashboard tabs: satu layar pemrosesan, dikelompokkan per niat. */
private enum class DashTab(val label: String) {
    CROP("Crop"), WARNA("Warna"), AI("AI"),
}

/**
 * Geometri panel dashboard Editor (fungsi murni, dikunci unit test).
 *
 * REGRESI v1.5.15 (laporan HP user): panel memakai
 * `heightIn(min = panelHeight)` tanpa batas atas. Di dalam panel ada
 * anak `weight(1f)` (isi tab / spacer) yang mengembang mengisi
 * seluruh ruang yang ditawarkan Column induk, sehingga dashboard
 * menjadi setinggi layar dan preview foto (`weight(1f)` di Column
 * yang sama) terukur 0 — preview hilang tertutup dashboard.
 *
 * Aturan tetap: tinggi panel SELALU pasti dan terbatas (modifier
 * `height(...)`, bukan `heightIn(min = ...)`), dan perhitungan di
 * sini menjamin preview menyisakan tinggi minimum di semua tingkat
 * panel dan ukuran layar. Kebutuhan tumbuh saat ada pesan status
 * dipenuhi dengan menambah target ciut secara eksplisit, bukan
 * membiarkan panel mengembang bebas.
 */
internal object EditorPanelGeometry {
    /** Tinggi preview minimum yang dijamin tersisa (dp). */
    const val PREVIEW_MIN_DP = 120f

    /** Cadangan bar atas + inset status bar (dp). */
    const val TOP_BAR_RESERVE_DP = 72f

    /** Panel ciut: handle 48 + pil tool 56 + zona simpan. */
    const val COLLAPSED_DP = 192f

    /** Tambahan panel ciut saat pesan status tampil (2 baris). */
    const val STATUS_EXTRA_DP = 44f

    fun panelHeightDp(level: Int, screenHeightDp: Float,
                      hasStatusMessage: Boolean): Float {
        val base = when (level) {
            0 -> COLLAPSED_DP +
                if (hasStatusMessage) STATUS_EXTRA_DP else 0f
            2 -> screenHeightDp * 0.74f
            else -> screenHeightDp * 0.46f
        }
        // Batas atas ganda: fraksi layar lama (0,82) DAN jaminan
        // preview minimum. Yang lebih ketat yang menang.
        val cap = minOf(
            screenHeightDp * 0.82f,
            screenHeightDp - PREVIEW_MIN_DP - TOP_BAR_RESERVE_DP,
        ).coerceAtLeast(120f)
        return minOf(base, cap)
    }

    /** Tinggi preview yang tersisa untuk panel setinggi [panelDp]. */
    fun previewHeightDp(screenHeightDp: Float, panelDp: Float): Float =
        screenHeightDp - TOP_BAR_RESERVE_DP - panelDp
}

/**
 * Editor dashboard utuh: foto tetap di tengah (frame crop atau hasil +
 * hold-to-compare), semua fitur pemrosesan ada di panel bawah bertingkat
 * (ciut / setengah / penuh, seret handle-nya) dengan tab Crop | Warna |
 * AI. Simpan/bagikan selalu terlihat di dasar panel. Status model yang
 * belum terunduh tampil di tempat dengan aksi unduh langsung.
 * v1.4.0: 100% di perangkat — tidak ada tab cloud, jaringan hanya
 * untuk unduh model.
 */
@Composable
fun EditorScreen(vm: CameraViewModel, e: EditorUiState) {
    val context = LocalContext.current
    var comparing by remember { mutableStateOf(false) }
    val profile by vm.profile.collectAsStateWithLifecycle()
    val reduceMotion = rememberReduceMotion(profile.reduceAnimations)
    var tab by remember { mutableStateOf(DashTab.CROP) }
    var panelLevel by remember { mutableIntStateOf(1) } // 0 ciut, 1 setengah, 2 penuh
    var showResult by remember { mutableStateOf(false) }
    var armedDownload by remember { mutableStateOf<String?>(null) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val modelDownload by vm.modelDownload.collectAsStateWithLifecycle()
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
        if (e.aiBusy != null) {
            vm.setEditorMessage("Tunggu proses AI selesai atau batalkan dulu")
            return
        }
        if (Build.VERSION.SDK_INT < 29 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else vm.saveResult()
    }
    LaunchedEffect(e.eraseMode) {
        if (e.eraseMode) { panelLevel = 0; showResult = true }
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
            // Bar atas ramping satu lapis (pola Lightroom/VSCO):
            // kembali kiri, merek tengah, pengaturan kanan.
            // v1.5.15 bar atas menghormati inset status bar (sebelumnya
            // padding vertikal 24dp menebak inset) dan merek tepat di
            // tengah layar; chevron vektor, bukan glif teks.
            Box(Modifier.fillMaxWidth().statusBarsPadding()
                .heightIn(min = Glass.TouchTarget)
                .padding(horizontal = Glass.SpaceSm)) {
                Row(Modifier.align(Alignment.CenterStart)
                    .heightIn(min = Glass.TouchTarget)
                    .clip(RoundedCornerShape(FrameRadius.Medium))
                    .semantics {
                        contentDescription = "Kembali"
                        role = Role.Button
                    }
                    .clickable { vm.closeEditor() }
                    .padding(horizontal = Glass.SpaceSm),
                    verticalAlignment = Alignment.CenterVertically) {
                    LarasGlyph(LarasIcon.CHEVRON_LEFT, Glass.TextPrimary)
                    Spacer(Modifier.width(Glass.SpaceXs))
                    Text("Kembali", color = Glass.TextPrimary,
                        fontSize = LarasType.Body)
                }
                Text("LARAS", color = Glass.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = LarasType.Body,
                    letterSpacing = LarasType.TrackingBrand,
                    modifier = Modifier.align(Alignment.Center))
            }

            if (e.loading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Glass.Accent,
                            modifier = Modifier.size(Glass.ProgressSize))
                        Spacer(Modifier.height(Glass.Space12))
                        Text("Menganalisis…", color = Glass.TextSecondary, fontSize = LarasType.Body)
                    }
                }
                return@Column
            }
            val source = e.sourceBitmap
            if (source == null) {
                Box(Modifier.weight(1f).fillMaxWidth()
                    .padding(horizontal = Glass.SpaceXl),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LarasGlyph(LarasIcon.MARK, Glass.Accent,
                            Modifier.size(Glass.IconLarge))
                        Spacer(Modifier.height(Glass.SpaceMd))
                        Text(e.message ?: "Foto tidak bisa dibuka",
                            color = Glass.TextPrimary,
                            fontSize = LarasType.Title,
                            textAlign = TextAlign.Center)
                    }
                }
                return@Column
            }

            // ---- Foto di tengah: frame crop ATAU hasil (hold-to-compare) ----
            Box(Modifier.fillMaxWidth().weight(1f)
                .onSizeChanged { imageBox = it },
                contentAlignment = Alignment.Center) {
                if (e.eraseMode) {
                    EraseOverlay(vm, e)
                } else if (showResult) {
                    val shown = if (comparing) e.originalCropBitmap
                        else (e.aiResult ?: e.previewBitmap)
                    Box(Modifier.fillMaxSize()
                        .background(Glass.Ink)
                        .pointerInput(Unit) {
                            detectTapGestures(onPress = {
                                comparing = true
                                tryAwaitRelease()
                                comparing = false
                            })
                        }, contentAlignment = Alignment.Center) {
                        if (shown != null) {
                            Crossfade(targetState = shown, animationSpec = tween(if (reduceMotion) 0 else 220),
                                label = "preview") { bmp ->
                                Image(bmp.asImageBitmap(),
                                    contentDescription = if (comparing) "Sebelum"
                                        else "Sesudah diperbagus",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit)
                            }
                        } else CircularProgressIndicator(color = Glass.Accent)
                        if (comparing) Text("SEBELUM",
                            color = Glass.TextPrimary, fontSize = LarasType.Micro, letterSpacing = LarasType.TrackingSection,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.TopStart)
                                .padding(Glass.EdgePadding))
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
                        Text("KETUK SUBJEK", color = Glass.AccentSoft,
                            fontWeight = FontWeight.SemiBold, fontSize = LarasType.Caption,
                            letterSpacing = LarasType.TrackingSection,
                            modifier = Modifier.align(Alignment.TopCenter)
                                .padding(top = Glass.SpaceMd))
                    }
                }
                // Frame/Hasil: teks polos di tepi bawah foto, bukan
                // chip melayang di atas subjek. Sembunyi saat coret.
                if (!e.eraseMode) LiquidGlassPillTrack(
                    labels = listOf("FRAME", "HASIL"),
                    selectedIndex = if (showResult) 1 else 0,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .padding(horizontal = Glass.SpaceSm, vertical = Glass.SpaceSm)
                        .width(184.dp),
                    reduceMotion = reduceMotion,
                ) { showResult = it == 1 }
            }

            // ---- Panel dashboard bawah bertingkat ----
            // v1.5.16: tinggi panel dihitung EditorPanelGeometry
            // (terbatas + preview minimum dijamin) dan dipasang
            // sebagai tinggi PASTI. JANGAN ganti ke
            // heightIn(min = ...): anak weight(1f) di dalam panel
            // akan mengembang setinggi layar dan menutupi preview
            // (regresi v1.5.15 di HP user).
            val panelTarget = EditorPanelGeometry.panelHeightDp(
                level = panelLevel,
                screenHeightDp = maxH.value,
                hasStatusMessage = e.message != null,
            ).dp
            val panelHeight by animateDpAsState(panelTarget,
                if (reduceMotion) tween(0)
                else spring(dampingRatio = 0.9f, stiffness = 380f), label = "panel")
            val missingModels = models.count { !it.installed }
            Column(Modifier.fillMaxWidth().height(panelHeight)
                .background(Glass.SurfaceDeep)) {
                HairlineDivider()
                // Handle: seret naik/turun atau ketuk untuk ganti tingkat.
                var dragAccum by remember { mutableFloatStateOf(0f) }
                Box(Modifier.fillMaxWidth().padding(horizontal = Glass.EdgePadding)
                    .heightIn(min = Glass.TouchTarget)
                    .semantics {
                        contentDescription = "Ubah tinggi panel"
                        role = Role.Button
                    }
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
                        .clip(RoundedCornerShape(FrameRadius.PillPercent))
                        .background(Glass.TextMuted.copy(alpha = 0.55f)))
                }
                // v1.5.7: pil liquid glass per tool, indikator
                // meluncur spring saat berganti tool.
                LiquidGlassPillTrack(
                    labels = DashTab.entries.map { it.label.uppercase() },
                    selectedIndex = tab.ordinal,
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = Glass.EdgePadding),
                    badgeIndex = if (missingModels > 0)
                        DashTab.AI.ordinal else -1,
                    reduceMotion = reduceMotion,
                ) { selectTab(DashTab.entries[it]) }
                Spacer(Modifier.height(Glass.SpaceSm))
                // Isi tab (scroll sendiri; panel ciut menyembunyikannya).
                if (panelLevel > 0) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Glass.EdgePadding)) {
                        Crossfade(targetState = tab,
                            animationSpec = tween(if (reduceMotion) 0 else 200),
                            label = "tabContent") { current ->
                            Column(Modifier.fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = Glass.SpaceSm)) {
                                when (current) {
                                    DashTab.CROP -> CropTab(vm, e, settings.learningCounts)
                                    DashTab.WARNA -> WarnaTab(vm, e)
                                    DashTab.AI -> AiTab(vm, e, models, modelDownload,
                                        armedDownload, { armedDownload = it })
                                }
                                Spacer(Modifier.height(Glass.SpaceSm))
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                // v1.5.7 zona bawah terpisah: permukaan arang hangat
                // berbeda tingkat dari dashboard + pemisah halus,
                // hierarki aksi simpan jelas di bawah tool.
                Column(Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(
                        Glass.BottomZoneTop, Glass.BottomZone)))
                    .navigationBarsPadding()
                    .padding(horizontal = Glass.EdgePadding)) {
                HairlineDivider(Modifier.padding(bottom = Glass.SpaceSm))
                // Pesan status + simpan/bagikan: selalu terlihat.
                e.message?.let {
                    Text(it, color = if (e.saved != null) Glass.Ready else Glass.Warning,
                        fontSize = LarasType.Label, maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = Glass.SpaceXs))
                }
                if (e.saved == null) {
                    // v1.5.2: Simpan mati selama AI berjalan — jangan
                    // menyimpan versi non-AI diam-diam. Aktif lagi
                    // begitu AI selesai/dibatalkan/gagal.
                    val saveEnabled = !e.saving && e.aiBusy == null
                    Box(Modifier.fillMaxWidth()
                        .heightIn(min = Glass.PrimaryActionHeight)
                        .clip(RoundedCornerShape(FrameRadius.Medium))
                        .background(if (saveEnabled) Glass.Accent
                            else Glass.SurfaceRaised)
                        .clickable(enabled = saveEnabled) { saveWithPermission() }
                        .padding(horizontal = Glass.EdgePadding, vertical = Glass.Space12),
                        contentAlignment = Alignment.Center) {
                        Text(if (e.saving) "Menyimpan…" else "Simpan",
                            color = if (saveEnabled) Glass.OnAccent
                                else Glass.TextMuted,
                            fontWeight = FontWeight.Bold,
                            fontSize = LarasType.Button)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Glass.Space12)) {
                        Button(onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(e.saved.uri, "image/jpeg")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                })
                            } catch (_: Throwable) {}
                        }, modifier = Modifier.weight(1f)
                                .heightIn(min = Glass.PrimaryActionHeight),
                            shape = RoundedCornerShape(FrameRadius.Medium),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                            Text("Buka", fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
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
                        }, modifier = Modifier.weight(1f)
                                .heightIn(min = Glass.PrimaryActionHeight),
                            shape = RoundedCornerShape(FrameRadius.Medium),
                            border = androidx.compose.foundation.BorderStroke(
                                Glass.BorderHairline, Glass.Hairline)) {
                            Text("Bagikan", color = Glass.TextPrimary,
                                fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(onClick = { vm.closeEditor() },
                            modifier = Modifier.weight(1f)
                                .heightIn(min = Glass.PrimaryActionHeight),
                            shape = RoundedCornerShape(FrameRadius.Medium),
                            border = androidx.compose.foundation.BorderStroke(
                                Glass.BorderHairline, Glass.Hairline)) {
                            Text("Selesai", color = Glass.TextPrimary, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(Glass.Space12))
                }
            }
        }
    }
}

// ---------------- Tab Crop ----------------
@Composable
private fun CropTab(vm: CameraViewModel, e: EditorUiState,
                    learningCounts: Map<String, Int>) {
    val source = e.sourceBitmap
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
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
                .clip(RoundedCornerShape(FrameRadius.Medium))
                .semantics {
                    contentDescription = "Gaya ${style.labelId}"
                    role = Role.Button
                    selected = isSel
                }
                .clickable { vm.selectStyle(style) }
                .padding(Glass.SpaceXs),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (thumb != null) {
                    Image(thumb.asImageBitmap(), contentDescription = style.labelId,
                        modifier = Modifier.fillMaxWidth().height(64.dp)
                            .clip(RoundedCornerShape(FrameRadius.Small))
                            .border(if (isSel) Glass.BorderEmphasis
                                else Glass.BorderHairline,
                                if (isSel) Glass.Accent else Glass.Hairline,
                                RoundedCornerShape(FrameRadius.Small)),
                        contentScale = ContentScale.Crop)
                } else {
                    Box(Modifier.fillMaxWidth().height(64.dp)
                        .clip(RoundedCornerShape(FrameRadius.Small)).background(Glass.SurfaceRaised))
                }
                Spacer(Modifier.height(Glass.SpaceXs))
                Text("${style.labelId}${cand?.let { " ${it.score.toInt()}" } ?: ""}" +
                    if (LearningLogic.recommendedStyle(learningCounts) == style) " ★" else "",
                    color = if (isSel) Glass.AccentSoft else Glass.TextPrimary,
                    fontSize = LarasType.Body, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    e.selected?.let { cand ->
        Spacer(Modifier.height(Glass.SpaceSm))
        Text("Skor ${cand.score.toInt()} • ${(cand.confidence * 100).toInt()}%",
            color = Glass.TextMuted, fontSize = LarasType.Caption, letterSpacing = LarasType.TrackingNormal)
    }
    Spacer(Modifier.height(Glass.Space12))
    SectionLabel("RASIO")
    Spacer(Modifier.height(Glass.SpaceSm))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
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
        Text(PlatformSafeArea.warning(e.platform), color = Glass.Warning, fontSize = LarasType.Label,
            modifier = Modifier.padding(top = Glass.SpaceSm))
    }
    Spacer(Modifier.height(Glass.Space12))
    SectionLabel("PLATFORM")
    Spacer(Modifier.height(Glass.SpaceSm))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
        PlatformPreset.entries.forEach { platform ->
            Chip(platform.label, selected = e.platform == platform) {
                vm.selectPlatform(platform)
            }
        }
    }
}

// ---------------- Tab Warna ----------------
@Composable
private fun WarnaTab(vm: CameraViewModel, e: EditorUiState) {
    // Manual | AI (v1.5.0): AI merekomendasikan, manual tetap utuh.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
            TextAction("Manual", selected = !e.colorModeAi) { vm.setColorModeAi(false) }
            TextAction("AI", selected = e.colorModeAi) { vm.setColorModeAi(true) }
        }
        if (e.colorModeAi) TextAction("Reset") { vm.resetColorAdjustments() }
    }
    HairlineDivider()
    Spacer(Modifier.height(Glass.SpaceSm))
    if (e.colorModeAi) {
        val rec = e.colorRecommendation
        if (rec == null) {
            Text("Analisis warna tidak tersedia.", color = Glass.TextMuted, fontSize = LarasType.Body)
        } else {
            Text(rec.strategy.labelId, color = Glass.TextPrimary, fontSize = LarasType.Title,
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(Glass.SpaceXs))
            Text(rec.explanationId, color = Glass.TextSecondary, fontSize = LarasType.Body,
                lineHeight = LarasType.LineBody)
            Spacer(Modifier.height(Glass.SpaceXs))
            Text("Keyakinan ${(rec.confidence * 100).toInt()}% • saran ${rec.suggestedPreset.label} ${(rec.suggestedIntensity * 100).toInt()}%",
                color = Glass.TextMuted, fontSize = LarasType.Caption)
            Spacer(Modifier.height(Glass.SpaceSm))
            Row(horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
                TextAction("Terapkan saran", selected = true) { vm.acceptColorRecommendation() }
                TextAction("Manual") { vm.setColorModeAi(false) }
            }
            Spacer(Modifier.height(Glass.SpaceSm))
            AiOffsetSlider("Eksposur", e.aiExposureOffset) { vm.setAiOffsets(exposure = it) }
            AiOffsetSlider("Warna", e.aiColorOffset) { vm.setAiOffsets(color = it) }
            AiOffsetSlider("Kontras", e.aiContrastOffset) { vm.setAiOffsets(contrast = it) }
        }
        Spacer(Modifier.height(Glass.SpaceSm))
        HairlineDivider()
        Spacer(Modifier.height(Glass.SpaceSm))
    }
    SectionLabel("PRESET")
    Spacer(Modifier.height(Glass.SpaceXs))
    EnhancePreset.entries.forEach { preset ->
        val sel = e.preset == preset
        Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight)
            .semantics {
                contentDescription = "Preset ${preset.label}"
                role = Role.Button
                selected = sel
            }
            .clickable { vm.selectPreset(preset) }
            .padding(vertical = Glass.SpaceSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(preset.label,
                color = if (sel) Glass.TextPrimary else Glass.TextSecondary,
                fontSize = LarasType.Title,
                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
            if (sel) Box(Modifier.size(6.dp).clip(CircleShape)
                .background(Glass.Accent))
        }
        HairlineDivider()
    }
    Spacer(Modifier.height(Glass.SpaceSm))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        SectionLabel("INTENSITAS")
        Text("${(e.intensity * 100).toInt()}%", color = Glass.AccentSoft,
            fontSize = LarasType.BodyLarge, fontWeight = FontWeight.Bold)
    }
    Slider(value = e.intensity, onValueChange = { vm.setIntensity(it) },
        colors = larasSliderColors())
    // v1.5.6 slider Detail: tekstur halus adaptif bergerbang noise.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        SectionLabel("DETAIL")
        Text("${(e.detailAmount * 100).toInt()}%", color = Glass.AccentSoft,
            fontSize = LarasType.BodyLarge, fontWeight = FontWeight.Bold)
    }
    Slider(value = e.detailAmount, onValueChange = { vm.setDetailAmount(it) },
        colors = larasSliderColors())

}

@Composable
private fun AiOffsetSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Glass.TextSecondary, fontSize = LarasType.Body)
        Text("${if (value > 0) "+" else ""}${(value * 100).toInt()}",
            color = Glass.AccentSoft, fontSize = LarasType.Label, fontWeight = FontWeight.Bold)
    }
    Slider(value = value, onValueChange = onChange, valueRange = -0.5f..0.5f,
        colors = larasSliderColors())
}

// ---------------- Tab AI (di perangkat) ----------------

/** Satu baris fitur AI: nama, model, dan fallback jujur bila ada. */
private data class AiFeatureRow(
    val kind: String, val label: String, val modelId: String,
    val fallback: String?,
)

private val AI_FEATURES = listOf(
    AiFeatureRow("upscale", "Upscale", "realesrgan-x4v3", "2x OpenCV"),
    AiFeatureRow("erase", "Hapus objek", "lama", null),
    AiFeatureRow("denoise", "Denoise", "scunet", "OpenCV"),
    AiFeatureRow("deblur", "Deblur", "nafnet", "OpenCV"),
    AiFeatureRow("colorize", "Colorize", "ddcolor-tiny", null),
)

@Composable
private fun AiTab(vm: CameraViewModel, e: EditorUiState,
                  models: List<com.df4tech.frameai.data.ModelStatus>,
                  modelDownload: String?,
                  armedDownload: String?, onArm: (String?) -> Unit) {
    SectionLabel("DI PERANGKAT")
    Spacer(Modifier.height(Glass.SpaceSm))
    AI_FEATURES.forEach { feature ->
        val status = models.firstOrNull { it.model.id == feature.modelId }
        val installed = status?.installed == true
        val model = status?.model
        val downloading = modelDownload?.startsWith(feature.modelId + "|") == true
        val dlProgress = modelDownload?.substringAfter("|")?.toFloatOrNull() ?: 0f
        val busy = e.aiBusy == feature.kind
        val canRun = e.aiBusy == null && (installed || feature.fallback != null)
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight)
                .clickable(enabled = canRun) {
                    if (feature.kind == "erase") vm.setEraseMode(true)
                    else vm.runAiFeature(feature.kind)
                }
                .padding(vertical = Glass.SpaceSm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Glass.Space12)) {
                Column(Modifier.weight(1f)) {
                    Text(when {
                        busy && e.aiCancelling -> "Membatalkan…"
                        busy -> "Memproses…"
                        else -> feature.label
                    },
                        color = if (canRun || busy) Glass.TextPrimary
                            else Glass.TextMuted,
                        fontSize = LarasType.Title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(when {
                        busy -> "${((e.aiProgress ?: 0f) * 100).toInt()}%"
                        downloading -> "Mengunduh ${(dlProgress * 100).toInt()}%"
                        installed -> "${model?.label} • Terpasang"
                        model != null && feature.fallback != null ->
                            "${model.label} ${model.sizeLabel()} • sekarang ${feature.fallback}"
                        model != null -> "${model.label} ${model.sizeLabel()}"
                        else -> ""
                    }, color = when {
                        installed && !busy -> Glass.Ready
                        !canRun && !busy -> Glass.TextMuted
                        else -> Glass.TextMuted
                    },
                        fontSize = LarasType.Caption)
                }
                when {
                    busy -> TextButton(onClick = { vm.cancelAi() },
                        enabled = !e.aiCancelling,
                        modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                        Text("Batal",
                            color = if (e.aiCancelling) Glass.TextMuted
                                else Glass.Danger,
                            fontWeight = FontWeight.Bold)
                    }
                    downloading -> TextButton(onClick = { vm.cancelModelDownload() },
                        modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                        Text("Batal", color = Glass.Danger, fontWeight = FontWeight.Bold)
                    }
                    installed -> Row(verticalAlignment =
                        Alignment.CenterVertically) {
                        if (feature.kind == "erase") Text("Coret",
                            color = Glass.TextMuted,
                            fontSize = LarasType.Body)
                        LarasGlyph(LarasIcon.CHEVRON_RIGHT, Glass.TextMuted)
                    }
                    model != null && armedDownload == model.id ->
                        TextButton(onClick = {
                            onArm(null); vm.downloadModel(model)
                        }, modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                            Text("Unduh ${model.sizeLabel()}?", color = Glass.Warning,
                                fontWeight = FontWeight.Bold)
                        }
                    model != null -> TextButton(onClick = { onArm(model.id) },
                        modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                        Text("Unduh", color = Glass.AccentSoft,
                            fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (busy || downloading) {
                LinearProgressIndicator(
                    progress = { if (busy) (e.aiProgress ?: 0f) else dlProgress },
                    modifier = Modifier.fillMaxWidth()
                        .height(Glass.ProgressThickness),
                    color = Glass.Accent, trackColor = Glass.SurfaceRaised)
                Spacer(Modifier.height(Glass.SpaceSm))
            }
        }
        HairlineDivider()
    }
    // Pengganggu tepi otomatis: jalur OpenCV lama, label jujur.
    Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight)
        .clickable(enabled = e.aiBusy == null) { vm.runAiFeature("inpaint") }
        .padding(vertical = Glass.SpaceSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Glass.Space12)) {
        Column(Modifier.weight(1f)) {
            Text(when {
                e.aiBusy == "inpaint" && e.aiCancelling -> "Membatalkan…"
                e.aiBusy == "inpaint" -> "Memproses…"
                else -> "Pengganggu tepi"
            }, color = Glass.TextPrimary, fontSize = LarasType.Title)
            Text(if (e.aiBusy == "inpaint")
                    "${((e.aiProgress ?: 0f) * 100).toInt()}%"
                else "Otomatis • OpenCV",
                color = Glass.TextMuted, fontSize = LarasType.Caption)
        }
        if (e.aiBusy == "inpaint") {
            TextButton(onClick = { vm.cancelAi() },
                enabled = !e.aiCancelling,
                modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                Text("Batal",
                    color = if (e.aiCancelling) Glass.TextMuted else Glass.Danger,
                    fontWeight = FontWeight.Bold)
            }
        } else {
            LarasGlyph(LarasIcon.CHEVRON_RIGHT, Glass.TextMuted)
        }
    }
    if (e.aiBusy == "inpaint") {
        LinearProgressIndicator(
            progress = { e.aiProgress ?: 0f },
            modifier = Modifier.fillMaxWidth()
                        .height(Glass.ProgressThickness),
            color = Glass.Accent, trackColor = Glass.SurfaceRaised)
        Spacer(Modifier.height(Glass.SpaceSm))
    }
    HairlineDivider()
    Spacer(Modifier.height(Glass.SpaceSm))
    Row(horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
        if (e.aiResult != null) Chip("Buang hasil") { vm.clearAiResult() }
        val missing = models.filter { !it.installed }
        if (missing.isNotEmpty()) {
            val totalMb = missing.sumOf { it.model.sizeBytes } / 1_000_000
            Chip(if (armedDownload == "all") "Unduh $totalMb MB?"
                else "Unduh semua • $totalMb MB") {
                if (armedDownload == "all") { onArm(null); vm.downloadAllModels() }
                else onArm("all")
            }
        }
    }
}

// ---------------- Mode coret (LaMa) ----------------

/**
 * Overlay coret di atas foto hasil crop. Koordinat sentuh dipetakan ke
 * ruang foto ternormalisasi lewat geometri letterbox yang sama dengan
 * ContentScale.Fit (AiMath.letterboxFit), jadi coretan menempel persis
 * di piksel yang disentuh walau ada bar hitam di tepi.
 */
@Composable
private fun EraseOverlay(vm: CameraViewModel, e: EditorUiState) {
    val bmp = e.previewBitmap ?: e.sourceBitmap
    var box by remember { mutableStateOf(IntSize.Zero) }
    var current by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    Box(Modifier.fillMaxSize().background(Glass.Ink)
        .onSizeChanged { box = it }, contentAlignment = Alignment.Center) {
        if (bmp == null) {
            CircularProgressIndicator(color = Glass.Accent)
            return@Box
        }
        val fit = AiMath.letterboxFit(
            box.width.toFloat(), box.height.toFloat(), bmp.width, bmp.height)
        Image(bmp.asImageBitmap(), contentDescription = "Coret objek yang dihapus",
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Canvas(Modifier.fillMaxSize()) {
            val brushColor = Glass.Accent.copy(alpha = 0.55f)
            fun drawStroke(points: List<Pair<Float, Float>>, radius: Float) {
                if (points.isEmpty() || fit.dispW <= 0f) return
                val rPx = radius * fit.dispW
                var prev: Offset? = null
                for ((nx, ny) in points) {
                    val o = Offset(fit.offX + nx * fit.dispW, fit.offY + ny * fit.dispH)
                    drawCircle(brushColor, rPx, o)
                    prev?.let { drawLine(brushColor, it, o, rPx * 2f, StrokeCap.Round) }
                    prev = o
                }
            }
            e.eraseStrokes.forEach { drawStroke(it.points, it.radius) }
            drawStroke(current, e.brushRadius)
        }
        Box(Modifier.fillMaxSize().pointerInput(fit.dispW, fit.dispH, e.brushRadius) {
            detectDragGestures(
                onDragStart = { offset ->
                    current = listOf(AiMath.screenToNorm(offset.x, offset.y, fit))
                },
                onDrag = { change, _ ->
                    change.consume()
                    current = current + AiMath.screenToNorm(
                        change.position.x, change.position.y, fit)
                },
                onDragEnd = {
                    if (current.isNotEmpty())
                        vm.addEraseStroke(AiMath.Stroke(current, e.brushRadius))
                    current = emptyList()
                },
                onDragCancel = { current = emptyList() },
            )
        })
        // Kontrol coret di tepi bawah foto: ukuran kuas + aksi.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Glass.Ink.copy(alpha = Glass.AlphaScrimStrong))
            .navigationBarsPadding()
            .padding(horizontal = Glass.EdgePadding, vertical = Glass.SpaceXs)) {
            Row(Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(Glass.SpaceXs)) {
                    TextAction("Kecil", selected = e.brushRadius < 0.035f) {
                        vm.setBrushRadius(0.025f)
                    }
                    TextAction("Sedang", selected = e.brushRadius in 0.035f..0.06f) {
                        vm.setBrushRadius(0.045f)
                    }
                    TextAction("Besar", selected = e.brushRadius > 0.06f) {
                        vm.setBrushRadius(0.08f)
                    }
                }
                TextAction("Bersihkan") { vm.clearEraseStrokes() }
            }
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextAction("Batal") { vm.setEraseMode(false) }
                if (e.aiBusy == "erase") {
                    Text(if (e.aiCancelling) "Membatalkan…"
                        else "Memproses ${((e.aiProgress ?: 0f) * 100).toInt()}%",
                        color = Glass.TextSecondary, fontSize = LarasType.Body)
                    TextAction("Batalkan", enabled = !e.aiCancelling) {
                        vm.cancelAi()
                    }
                } else {
                    TextAction("Terapkan", selected = e.eraseStrokes.isNotEmpty(),
                        enabled = e.eraseStrokes.isNotEmpty()) { vm.applyErase() }
                }
            }
        }
        Text("CORET OBJEK", color = Glass.AccentSoft,
            fontWeight = FontWeight.SemiBold, fontSize = LarasType.Caption, letterSpacing = LarasType.TrackingSection,
            modifier = Modifier.align(Alignment.TopCenter)
                .padding(top = Glass.SpaceMd))
    }
}

/** Aksi teks polos (pengganti chip pill v1.3.3). */
@Composable
private fun Chip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    TextAction(label, selected = selected, onClick = onClick)
}

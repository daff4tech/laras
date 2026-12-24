package com.df4tech.frameai

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.df4tech.frameai.data.CrashReporter
import com.df4tech.frameai.feature.camera.CameraScreen
import com.df4tech.frameai.feature.camera.CameraViewModel
import com.df4tech.frameai.feature.editor.EditorScreen
import com.df4tech.frameai.feature.gallery.GalleryScreen
import com.df4tech.frameai.feature.settings.AboutScreen
import com.df4tech.frameai.feature.settings.SettingsMenuPanel
import com.df4tech.frameai.feature.settings.SettingsScreen
import com.df4tech.frameai.ui.FrameRadius
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.LarasType
import com.df4tech.frameai.ui.GlassToolbar
import com.df4tech.frameai.ui.IconAction
import com.df4tech.frameai.ui.BottomNavGeometry
import com.df4tech.frameai.ui.IslandGeometry
import com.df4tech.frameai.ui.IslandKind
import com.df4tech.frameai.ui.IslandLogic
import com.df4tech.frameai.ui.LarasGlyph
import com.df4tech.frameai.ui.LarasIcon
import com.df4tech.frameai.ui.MorphMath
import com.df4tech.frameai.ui.MotionTuning
import com.df4tech.frameai.ui.MorphRect
import com.df4tech.frameai.ui.SettingsCategory
import com.df4tech.frameai.ui.SettingsPanelGeometry
import com.df4tech.frameai.ui.SettingsPanelStage
import com.df4tech.frameai.ui.SettingsPanelState
import com.df4tech.frameai.ui.TextAction
import com.df4tech.frameai.ui.centeredTextStyle
import com.df4tech.frameai.ui.rememberReduceMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Destinasi utama v1.5.3: Kamera | Galeri. Pengaturan bukan destinasi:
 *  ia morph dari Dynamic Island di atas layar asal. */
private enum class Destination { CAMERA, GALLERY }

private val MorphEnterEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val MorphExitEasing = CubicBezierEasing(0.3f, 0f, 0f, 1f)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashReporter.install(applicationContext)
        val crash = CrashReporter.lastCrash(applicationContext)
        setContent {
            // v1.5.15 design system masuk MaterialTheme: komponen
            // Material (tombol, dialog, menu, snackbar) mewarisi
            // skala tipografi/radius LARAS, bukan default Material
            // (judul dialog 24sp, menu radius 4dp, tombol pill).
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Glass.Accent, onPrimary = Glass.OnAccent,
                    secondary = Glass.AccentSoft, onSecondary = Glass.OnAccent,
                    tertiary = Glass.AccentSoft, onTertiary = Glass.OnAccent,
                    background = Glass.Ink, onBackground = Glass.TextPrimary,
                    surface = Glass.DialogContainer, onSurface = Glass.TextPrimary,
                    surfaceVariant = Glass.SurfaceRaised,
                    onSurfaceVariant = Glass.TextSecondary,
                    surfaceContainer = Glass.DialogContainer,
                    surfaceContainerHigh = Glass.SurfaceRaised,
                    outline = Glass.Hairline, outlineVariant = Glass.Hairline,
                    error = Glass.Danger, onError = Glass.OnAccent,
                    scrim = Glass.Ink,
                ),
                typography = Typography(
                    displayLarge = TextStyle(fontSize = LarasType.Display,
                        fontWeight = FontWeight.Bold),
                    headlineMedium = TextStyle(fontSize = LarasType.Brand,
                        fontWeight = FontWeight.Bold),
                    headlineSmall = TextStyle(fontSize = LarasType.Headline,
                        fontWeight = FontWeight.SemiBold),
                    titleLarge = TextStyle(fontSize = LarasType.TitleLarge,
                        fontWeight = FontWeight.SemiBold),
                    titleMedium = TextStyle(fontSize = LarasType.Title,
                        fontWeight = FontWeight.SemiBold),
                    titleSmall = TextStyle(fontSize = LarasType.BodyLarge,
                        fontWeight = FontWeight.SemiBold),
                    bodyLarge = TextStyle(fontSize = LarasType.BodyLarge,
                        lineHeight = LarasType.LineBodyLarge),
                    bodyMedium = TextStyle(fontSize = LarasType.Body,
                        lineHeight = LarasType.LineBody),
                    bodySmall = TextStyle(fontSize = LarasType.Label,
                        lineHeight = LarasType.LineLabel),
                    labelLarge = TextStyle(fontSize = LarasType.Body,
                        fontWeight = FontWeight.SemiBold),
                    labelMedium = TextStyle(fontSize = LarasType.Label,
                        fontWeight = FontWeight.SemiBold),
                    labelSmall = TextStyle(fontSize = LarasType.Caption,
                        fontWeight = FontWeight.SemiBold),
                ),
                shapes = Shapes(
                    extraSmall = RoundedCornerShape(FrameRadius.Small),
                    small = RoundedCornerShape(FrameRadius.Medium),
                    medium = RoundedCornerShape(FrameRadius.Medium),
                    large = RoundedCornerShape(FrameRadius.Large),
                    extraLarge = RoundedCornerShape(FrameRadius.Large),
                ),
            ) {
                var showCrash by remember { mutableStateOf(crash != null) }
                val vm: CameraViewModel = viewModel()
                val editor by vm.editor.collectAsStateWithLifecycle()
                val models by vm.models.collectAsStateWithLifecycle()
                val modelDownload by vm.modelDownload.collectAsStateWithLifecycle()
                var destination by remember { mutableStateOf(Destination.CAMERA) }
                val profile by vm.profile.collectAsStateWithLifecycle()
                val reduceMotion =
                    rememberReduceMotion(profile.reduceAnimations)
                val scope = rememberCoroutineScope()
                val density = LocalDensity.current

                // ---- Dynamic Island + panel Pengaturan dua tahap ----
                // v1.5.6: ⋮ -> panel ±1/4 layar (subkategori) ->
                // ±1/2 layar (isi). Tidak pernah fullscreen.
                var panelState by remember { mutableStateOf(SettingsPanelState()) }
                val overlayMounted =
                    panelState.stage != SettingsPanelStage.CLOSED
                var islandBounds by remember { mutableStateOf<MorphRect?>(null) }
                var rootSize by remember { mutableStateOf(IntSize.Zero) }

                var flash by remember { mutableStateOf(false) }
                var grid by remember { mutableStateOf(false) }
                var lensRequest by remember { mutableStateOf(0) }
                var islandExpanded by remember { mutableStateOf(false) }
                var galleryLabel by remember { mutableStateOf("Galeri") }
                var viewerOpen by remember { mutableStateOf(false) }

                // Pesan transien island: selesai AI / simpan (bukan spam —
                // hanya transisi busy->selesai, tampil 2,8 detik).
                var transient by remember { mutableStateOf<String?>(null) }
                var transientKey by remember { mutableStateOf(0) }
                var prevAiBusy by remember { mutableStateOf<String?>(null) }
                var prevSaving by remember { mutableStateOf(false) }
                LaunchedEffect(editor.aiBusy, editor.saving) {
                    val finished = (prevAiBusy != null && editor.aiBusy == null) ||
                        (prevSaving && !editor.saving)
                    if (finished && !editor.message.isNullOrBlank()) {
                        transient = editor.message
                        transientKey++
                    }
                    prevAiBusy = editor.aiBusy
                    prevSaving = editor.saving
                }
                LaunchedEffect(transientKey) {
                    if (transientKey > 0) {
                        delay(2800)
                        transient = null
                    }
                }

                fun openSettings() {
                    islandExpanded = false
                    panelState = panelState.onDots()
                }
                fun closeSettings() { panelState = panelState.onClose() }
                fun panelBack() { panelState = panelState.onBack() }

                val aiLabel = when (editor.aiBusy) {
                    "upscale" -> "Upscale"; "denoise" -> "Denoise"
                    "deblur" -> "Deblur"; "colorize" -> "Colorize"
                    "erase" -> "Hapus objek"; "inpaint" -> "Pengganggu tepi"
                    null -> null; else -> editor.aiBusy
                }
                val downloadProgress = modelDownload
                    ?.substringAfter("|")?.toFloatOrNull()
                val cameraState by vm.state.collectAsStateWithLifecycle()
                val appSettings by vm.settings.collectAsStateWithLifecycle()
                val idleLabel = when {
                    destination != Destination.CAMERA -> galleryLabel
                    // v1.5.6 indikator Adaptif jujur di island.
                    cameraState.adaptiveProgress != null ->
                        cameraState.adaptiveProgress!!
                    cameraState.adaptiveActive ->
                        "Adaptif · cahaya rendah"
                    else -> IslandLogic.cameraIdleLabel(flash, grid)
                }
                val island = IslandLogic.resolve(
                    viewerOpen = viewerOpen,
                    editorOpen = editor.open,
                    aiBusyLabel = aiLabel,
                    aiProgress = editor.aiProgress,
                    aiCancelling = editor.aiCancelling,
                    saving = editor.saving,
                    downloadProgress = downloadProgress,
                    transient = transient,
                    idleLabel = idleLabel,
                )
                LaunchedEffect(island.kind, destination) {
                    if (island.kind != IslandKind.IDLE ||
                        destination != Destination.CAMERA) islandExpanded = false
                }

                Box(Modifier.fillMaxSize()
                    .onSizeChanged { rootSize = it }) {
                    Crossfade(targetState = destination,
                        animationSpec = tween(if (reduceMotion) 0 else MotionTuning.DESTINATION_MS),
                        label = "destination") { dest ->
                        when (dest) {
                            Destination.CAMERA -> CameraScreen(vm,
                                onOpenGallery = { destination = Destination.GALLERY },
                                flash = flash, grid = grid,
                                lensRequest = lensRequest,
                                horizonAssist = appSettings.horizonAssist,
                                previewStabilize =
                                    appSettings.previewStabilize,
                                profile = profile,
                                onFlashUnavailable = { flash = false },
                                onToggleLens = { lensRequest++ })
                            Destination.GALLERY -> GalleryScreen(
                                onEditPhoto = { uri -> vm.openEditor(uri) },
                                onOpenAppSettings = {
                                    try {
                                        startActivity(Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", packageName, null)))
                                    } catch (_: Throwable) {}
                                },
                                onBack = { destination = Destination.CAMERA },
                                onViewerChanged = { viewerOpen = it },
                                onIslandContext = { galleryLabel = it },
                                profile = profile)
                        }
                    }
                    // Editor bersama di atas destinasi.
                    AnimatedVisibility(visible = editor.open,
                        enter = if (reduceMotion) fadeIn() else
                            slideInVertically(spring(stiffness = 260f)) { it / 6 } + fadeIn(),
                        exit = if (reduceMotion) fadeOut() else
                            slideOutVertically(spring(stiffness = 300f)) { it / 6 } + fadeOut()) {
                        // v1.5.9: komposisi editor lahir ulang per sesi
                        // agar tab/showResult sesi lama tidak terbawa.
                        key(editor.sessionId) { EditorScreen(vm, editor) }
                    }

                    // Back editor didaftarkan setelah konten galeri agar
                    // menang atas BackHandler internal galeri (LIFO).
                    BackHandler(enabled = editor.open) { vm.closeEditor() }

                    // Navigasi bawah: Kamera | Galeri saja (Atur dihapus,
                    // Pengaturan pindah ke titik tiga island).
                    AnimatedVisibility(
                        visible = !editor.open && !viewerOpen && !overlayMounted,
                        enter = fadeIn(tween(if (reduceMotion) 0 else 200)),
                        exit = fadeOut(tween(if (reduceMotion) 0 else 150)),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        // v1.5.4: dua segmen SAMA LEBAR (weight 1f/1f),
                        // teks tepat di tengah segmen, indikator pill
                        // brass bergeser di belakang segmen aktif.
                        // Lebar 232→256dp: segmen dalam 120dp tiap sisi,
                        // target sentuh sama besar, tinggi tetap 56dp
                        // sehingga clearance shutter/grid tidak berubah.
                        GlassToolbar(
                            Modifier.navigationBarsPadding()
                                .padding(bottom = Glass.NavBottomMargin)
                                .width(BottomNavGeometry.BAR_WIDTH_DP.dp)
                        ) {
                            Box(Modifier.weight(1f).height(Glass.TouchTarget)) {
                                // v1.5.6: SATU fraksi perjalanan
                                // menggerakkan pill DAN interpolasi
                                // warna teks. Sebelumnya warna/bobot
                                // teks berganti seketika saat ketuk
                                // sementara pill masih menyeberang:
                                // label tujuan gelap di atas kaca
                                // gelap dan label asal terang di atas
                                // brass, tepi pill terlihat memotong
                                // teks di tengah (laporan user).
                                // Damping kritis + jepit geometri:
                                // pill utuh, tidak keluar bar.
                                val navFraction by animateFloatAsState(
                                    targetValue = destination.ordinal.toFloat(),
                                    animationSpec = if (reduceMotion) tween(0)
                                        else spring(
                                            dampingRatio =
                                                MotionTuning.NAV_INDICATOR_DAMPING,
                                            stiffness =
                                                MotionTuning.NAV_INDICATOR_STIFFNESS),
                                    label = "navFraction")
                                val indicatorX = (BottomNavGeometry
                                    .indicatorXForFraction(navFraction)
                                    - BottomNavGeometry.BAR_PADDING_DP).dp
                                Box(
                                    Modifier.offset(x = indicatorX)
                                        .align(Alignment.CenterStart)
                                        .width(BottomNavGeometry
                                            .indicatorWidthDp().dp)
                                        .height(40.dp) // visual pill di dalam target 48dp
                                        .clip(RoundedCornerShape(FrameRadius.PillPercent))
                                        .background(Glass.Accent))
                                Row(Modifier.fillMaxSize()) {
                                    listOf(
                                        Destination.CAMERA to "Kamera",
                                        Destination.GALLERY to "Galeri",
                                    ).forEach { (dest, label) ->
                                        val active = destination == dest
                                        Box(
                                            Modifier.weight(1f).fillMaxHeight()
                                                .clip(RoundedCornerShape(
                                                    FrameRadius.PillPercent))
                                                .semantics {
                                                    contentDescription = label
                                                    role = Role.Tab
                                                    selected = active
                                                }
                                                .clickable { destination = dest },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            // Warna mengikuti fraksi yang
                                            // sama dengan pill; bobot tetap
                                            // SemiBold dua sisi agar lebar
                                            // teks tidak melompat di tengah
                                            // perjalanan.
                                            Text(label,
                                                color = lerp(
                                                    Glass.TextSecondary,
                                                    Glass.OnAccent,
                                                    BottomNavGeometry
                                                        .labelActiveFraction(
                                                            dest.ordinal,
                                                            navFraction)),
                                                style = centeredTextStyle(LarasType.Body),
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = LarasType.TrackingTight,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui
                                                    .text.style.TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ---- Dynamic Island ----
                    // Tetap ter-compose saat morph (alpha 0) agar bounds
                    // hidup untuk morph balik; tidak menghalangi sentuhan
                    // di luar pill-nya sendiri.
                    if (island.visible || overlayMounted) {
                        val islandAlpha = if (overlayMounted) 0f else 1f
                        Box(
                            Modifier.align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(top = Glass.SpaceSm, start = Glass.SpaceMd, end = Glass.SpaceMd)
                                .graphicsLayer { alpha = islandAlpha }
                                .onGloballyPositioned { coords ->
                                    val pos = coords.positionInRoot()
                                    islandBounds = MorphRect(
                                        pos.x, pos.y,
                                        pos.x + coords.size.width,
                                        pos.y + coords.size.height)
                                }
                                .clip(RoundedCornerShape(FrameRadius.PillPercent))
                                .background(Glass.panelBrush(0.88f))
                                .border(Glass.BorderHairline, Glass.Hairline, RoundedCornerShape(FrameRadius.PillPercent))
                                .animateContentSize(
                                    if (reduceMotion) tween(1)
                                    else spring(
                                        dampingRatio =
                                            MotionTuning.ISLAND_SPRING_DAMPING,
                                        stiffness =
                                            MotionTuning.ISLAND_SPRING_STIFFNESS),
                                    // Pill tumbuh/menyusut simetris dari
                                    // tengah layar, label tidak melompat
                                    // menyamping antar-state.
                                    alignment = Alignment.Center),
                        ) {
                            // v1.5.5: zona kiri selebar zona aksi kanan
                            // (48dp) DAN terisi penyeimbang visual —
                            // mark reticle brass (idle/transien) atau
                            // titik status (AI/simpan/unduh) tepat di
                            // pusatnya, mencerminkan pusat ⋮/× kanan.
                            // Divider v1.5.4 dihapus: itu yang membuat
                            // kanan terasa berat/ramai.
                            val rightZone = IslandGeometry.rightZoneDp(
                                island.showDots, island.canCancel)
                            Row(
                                Modifier.height(Glass.TouchTarget),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.width(rightZone.dp)
                                        .height(48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Crossfade(
                                        targetState = island.kind,
                                        animationSpec = tween(
                                            if (reduceMotion) 0
                                            else MotionTuning
                                                .ISLAND_CONTENT_IN_MS),
                                        label = "islandMark",
                                    ) { kind ->
                                        if (kind == IslandKind.AI_BUSY ||
                                            kind == IslandKind.SAVING ||
                                            kind == IslandKind.DOWNLOADING) {
                                            Box(Modifier.size(9.dp)
                                                .clip(androidx.compose.foundation
                                                    .shape.CircleShape)
                                                .background(Glass.Accent))
                                        } else {
                                            LarasGlyph(LarasIcon.MARK,
                                                Glass.Accent)
                                        }
                                    }
                                }
                                // Area konten tengah minimum 72dp:
                                // label pendek tidak menempel mark/⋮,
                                // pill idle minimum 168dp, napas
                                // simetris kiri-kanan.
                                Box(
                                    Modifier.widthIn(
                                        min = IslandGeometry
                                            .CONTENT_MIN_WIDTH_DP.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                AnimatedContent(
                                    targetState = island.kind to
                                        if (island.kind == IslandKind.IDLE) destination
                                        else null,
                                    transitionSpec = {
                                        fadeIn(tween(if (reduceMotion) 0
                                            else MotionTuning.ISLAND_CONTENT_IN_MS)) togetherWith
                                            fadeOut(tween(if (reduceMotion) 0
                                                else MotionTuning.ISLAND_CONTENT_OUT_MS))
                                    },
                                    label = "islandContent",
                                ) { (kind, _) ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        // Titik status kini di zona kiri
                                        // (penyeimbang), bukan di dalam
                                        // konten yang menggeser pusat teks.
                                        if (islandExpanded && kind == IslandKind.IDLE &&
                                            destination == Destination.CAMERA) {
                                            // v1.5.15 font scaling besar:
                                            // wordmark LARAS disembunyikan
                                            // agar Grid/Flash/Putar tidak
                                            // terpotong di layar kecil
                                            // (mark reticle kiri tetap ada).
                                            if (density.fontScale <= 1.15f) Box(
                                                Modifier.height(Glass.TouchTarget)
                                                    .clickable {
                                                        islandExpanded = false
                                                    },
                                                contentAlignment =
                                                    Alignment.Center,
                                            ) {
                                                Text("LARAS",
                                                    color = Glass.TextMuted,
                                                    style = centeredTextStyle(LarasType.Caption),
                                                    fontWeight = FontWeight.SemiBold,
                                                    letterSpacing = LarasType.TrackingSection,
                                                    // v1.5.14 baseline
                                                    // bersama: 11sp
                                                    // digeser turun agar
                                                    // duduk segaris
                                                    // dengan Grid/Flash/
                                                    // Putar 13sp.
                                                    modifier = Modifier.offset(
                                                        x = IslandGeometry
                                                            .opticalShiftDp(2f).dp,
                                                        y = IslandGeometry
                                                            .textBaselineOffsetDp(11f).dp))
                                            }
                                            // v1.5.14 offset baseline
                                            // bersama: cadangan garis
                                            // bawah TextAction
                                            // dikompensasi agar
                                            // baseline Grid/Flash/
                                            // Putar segaris LARAS.
                                            val islandTextModifier =
                                                Modifier.offset(y =
                                                    IslandGeometry
                                                        .textBaselineOffsetDp(
                                                            13f,
                                                            IslandGeometry
                                                                .TEXT_ACTION_UNDERLINE_RESERVE_DP)
                                                        .dp)
                                            TextAction("Grid", selected = grid,
                                                modifier = islandTextModifier) {
                                                grid = !grid
                                            }
                                            TextAction("Flash", selected = flash,
                                                modifier = islandTextModifier) {
                                                flash = !flash
                                            }
                                            TextAction("Putar",
                                                modifier = islandTextModifier) {
                                                lensRequest++
                                            }
                                        } else {
                                            // v1.5.6: target sentuh 48dp
                                            // dari Box, teks di pusat
                                            // optik (tanpa padding
                                            // vertikal/fontPadding yang
                                            // mendorong glif ke bawah).
                                            Box(
                                                Modifier.height(Glass.TouchTarget)
                                                    .clip(RoundedCornerShape(
                                                        FrameRadius.PillPercent))
                                                    .clickable(
                                                        enabled = kind == IslandKind.IDLE &&
                                                            destination == Destination.CAMERA &&
                                                            !overlayMounted,
                                                    ) { islandExpanded = true },
                                                contentAlignment =
                                                    Alignment.Center,
                                            ) {
                                                Text(
                                                    island.label,
                                                    color = Glass.TextPrimary,
                                                    style = centeredTextStyle(LarasType.Body),
                                                    fontWeight = FontWeight.SemiBold,
                                                    letterSpacing = LarasType.TrackingTight,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text
                                                        .style.TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .offset(
                                                            x = IslandGeometry
                                                                .opticalShiftDp(0.5f).dp,
                                                            y = IslandGeometry
                                                                .TEXT_OPTICAL_OFFSET_DP.dp)
                                                        .widthIn(max = 220.dp),
                                                )
                                            }
                                            IslandLogic.percentText(island.progress)
                                                ?.let { pct ->
                                                    Spacer(Modifier.width(Glass.SpaceSm))
                                                    Text(pct, color = Glass.AccentSoft,
                                                        style = centeredTextStyle(LarasType.Body),
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.offset(
                                                            y = IslandGeometry
                                                                .TEXT_OPTICAL_OFFSET_DP.dp))
                                                }
                                        }
                                    }
                                }
                                }
                                if (island.canCancel && !overlayMounted) {
                                    IconAction(LarasIcon.CLOSE,
                                        if (island.kind == IslandKind.AI_BUSY)
                                            "Batalkan proses" else "Batalkan unduhan",
                                        color = Glass.Danger) {
                                        if (island.kind == IslandKind.AI_BUSY)
                                            vm.cancelAi()
                                        else vm.cancelModelDownload()
                                    }
                                } else if (island.canCancel) {
                                    // Placeholder selebar × agar bounds pill
                                    // stabil selama morph Pengaturan.
                                    Spacer(Modifier.width(
                                        IslandGeometry.CANCEL_ZONE_DP.dp))
                                } else if (!island.showDots) {
                                    Spacer(Modifier.width(
                                        IslandGeometry.PLAIN_ZONE_DP.dp))
                                }
                                if (island.showDots) {
                                    // Tanpa divider (v1.5.5): mark kiri
                                    // adalah padanan visual ⋮, divider
                                    // hanya menambah bobot kanan.
                                    Box(
                                        Modifier.size(Glass.TouchTarget)
                                            .clip(androidx.compose.foundation
                                                .shape.CircleShape)
                                            .semantics {
                                                contentDescription = "Pengaturan"
                                                role = Role.Button
                                            }
                                            .clickable(enabled = !overlayMounted) {
                                                openSettings()
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        LarasGlyph(LarasIcon.DOTS, Glass.TextPrimary)
                                    }
                                }
                            }
                        }
                    }

                    // ---- Panel Pengaturan dua tahap (v1.5.6) ----
                    if (overlayMounted) {
                        BackHandler(enabled = overlayMounted) { panelBack() }
                        val screenW = with(density) { rootSize.width.toDp() }
                        val screenH = with(density) { rootSize.height.toDp() }
                        val targetW = SettingsPanelGeometry
                            .panelWidthDp(screenW.value).dp
                        val targetH = SettingsPanelGeometry.panelHeightDp(
                            panelState.stage, screenH.value).dp
                        // Jendela dulu: ukuran spring selaras tempo
                        // island; isi menyusul alpha tertunda.
                        val panelW by androidx.compose.animation.core
                            .animateDpAsState(targetW,
                                animationSpec = if (reduceMotion) tween(0)
                                    else spring(dampingRatio = 0.92f,
                                        stiffness = 220f),
                                label = "panelW")
                        val panelH by androidx.compose.animation.core
                            .animateDpAsState(targetH,
                                animationSpec = if (reduceMotion) tween(0)
                                    else spring(dampingRatio = 0.92f,
                                        stiffness = 220f),
                                label = "panelH")
                        val contentAlpha by androidx.compose.animation.core
                            .animateFloatAsState(
                                targetValue = 1f,
                                animationSpec = if (reduceMotion) tween(0)
                                    else tween(240, delayMillis = 160),
                                label = "panelContent")
                        // Scrim sangat ringan; ketuk luar = balik
                        // berjenjang. Layar belakang tetap terlihat.
                        Box(Modifier.fillMaxSize()
                            .background(Glass.Ink.copy(alpha = Glass.AlphaScrimLight))
                            .clickable { panelBack() })
                        Box(
                            Modifier.align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(top = SettingsPanelGeometry
                                    .TOP_MARGIN_DP.dp)
                                .width(panelW).height(panelH)
                                .clip(RoundedCornerShape(
                                    SettingsPanelGeometry.CORNER_RADIUS_DP.dp))
                                .background(Glass.panelBrush(0.94f))
                                .border(Glass.BorderHairline, Glass.Hairline,
                                    RoundedCornerShape(
                                        SettingsPanelGeometry.CORNER_RADIUS_DP.dp))
                                // v1.5.14 ketuk area kosong panel
                                // tertelan di sini (tidak tembus ke
                                // scrim), tanpa indication; gestur
                                // drag tetap milik scroll isi panel
                                // karena scrollable anak menang
                                // sesudah touch slop.
                                .clickable(
                                    interactionSource = remember {
                                        MutableInteractionSource() },
                                    indication = null) {},
                        ) {
                            Column(Modifier.fillMaxSize()
                                .graphicsLayer { alpha = contentAlpha }) {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .heightIn(min = Glass.TouchTarget)
                                        .padding(horizontal = Glass.SpaceSm),
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                ) {
                                    if (panelState.stage ==
                                        SettingsPanelStage.CONTENT) {
                                        IconAction(LarasIcon.CHEVRON_LEFT,
                                            "Kembali ke subkategori") {
                                            panelBack()
                                        }
                                    } else {
                                        Spacer(Modifier.width(Glass.TouchTarget))
                                    }
                                    Text(
                                        if (panelState.stage ==
                                            SettingsPanelStage.CONTENT)
                                            panelState.category?.labelId
                                                ?: "Pengaturan"
                                        else "Pengaturan",
                                        color = Glass.TextPrimary,
                                        style = centeredTextStyle(LarasType.Title),
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text
                                            .style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                            .offset(y = IslandGeometry
                                                .TEXT_OPTICAL_OFFSET_DP.dp),
                                    )
                                    IconAction(LarasIcon.CLOSE,
                                        "Tutup pengaturan") {
                                        closeSettings()
                                    }
                                }
                                // v1.5.14 SATU verticalScroll
                                // memiliki seluruh isi panel kedua
                                // tahap (menu ikon + isi subkategori)
                                // di dalam jendela morph 1/4 -> 1/2;
                                // layar isi tidak membawa scroll
                                // sendiri (bersarang searah menelan
                                // gestur — laporan user: panel
                                // tidak bisa di-scroll). State scroll
                                // lahir ulang per tahap/kategori.
                                key(panelState.stage, panelState.category) {
                                val panelScroll = rememberScrollState()
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                  Column(Modifier.fillMaxSize()
                                      .verticalScroll(panelScroll)) {
                                    when (panelState.stage) {
                                        SettingsPanelStage.MENU ->
                                            SettingsMenuPanel { cat ->
                                                panelState =
                                                    panelState.onCategory(cat)
                                            }
                                        SettingsPanelStage.CONTENT -> {
                                            val cat = panelState.category
                                            if (cat ==
                                                SettingsCategory.TENTANG) {
                                                AboutScreen(
                                                    onBack = { panelBack() },
                                                    embedded = true)
                                            } else if (cat != null) {
                                                SettingsScreen(
                                                    models = models,
                                                    modelDownload =
                                                        modelDownload,
                                                    onResetLearning = {
                                                        vm.resetLearning() },
                                                    onDownloadModel = {
                                                        vm.downloadModel(it) },
                                                    onDownloadAllModels = {
                                                        vm.downloadAllModels() },
                                                    onCancelDownload = {
                                                        vm.cancelModelDownload() },
                                                    onDeleteModel = {
                                                        vm.deleteModel(it) },
                                                    onOpenAbout = {
                                                        panelState = panelState
                                                            .onCategory(
                                                                SettingsCategory
                                                                    .TENTANG)
                                                    },
                                                    onClose = {
                                                        closeSettings() },
                                                    adaptiveLowLight =
                                                        appSettings
                                                            .adaptiveLowLight,
                                                    onAdaptiveLowLight = {
                                                        vm.setAdaptiveLowLight(it)
                                                    },
                                                    horizonAssist =
                                                        appSettings
                                                            .horizonAssist,
                                                    onHorizonAssist = {
                                                        vm.setHorizonAssist(it)
                                                    },
                                                    previewStabilize =
                                                        appSettings
                                                            .previewStabilize,
                                                    onPreviewStabilize = {
                                                        vm.setPreviewStabilize(it)
                                                    },
                                                    perfMode =
                                                        appSettings.perfMode,
                                                    onPerfMode = {
                                                        vm.setPerfMode(it)
                                                    },
                                                    detectedTier =
                                                        vm.detectedTier,
                                                    effectiveTier =
                                                        profile.tier,
                                                    category = cat,
                                                    embedded = true)
                                            }
                                        }
                                        SettingsPanelStage.CLOSED -> {}
                                    }
                                    Spacer(Modifier.height(Glass.SpaceMd))
                                  }
                                  // Indikator scroll tipis: hanya
                                  // tampil bila isi memang lebih
                                  // tinggi dari jendela panel.
                                  if (panelScroll.maxValue > 0) {
                                      val frac = panelScroll.value.toFloat() /
                                          panelScroll.maxValue.toFloat()
                                      Box(Modifier.align(Alignment.TopEnd)
                                          .padding(end = Glass.SpaceSm, top = Glass.SpaceSm)
                                          .offset(y = (frac * 120f).dp)
                                          .width(3.dp).height(36.dp)
                                          .clip(RoundedCornerShape(FrameRadius.PillPercent))
                                          .background(Glass.Accent
                                              .copy(alpha = Glass.AlphaMuted)))
                                  }
                                }
                                }
                            }
                        }
                    }
                }
                if (showCrash && crash != null) {
                    val clipboard = LocalClipboardManager.current
                    AlertDialog(
                        onDismissRequest = { showCrash = false; CrashReporter.clear(applicationContext) },
                        containerColor = Glass.DialogContainer,
                        shape = RoundedCornerShape(FrameRadius.Large),
                        title = { Text("Crash", color = Glass.TextPrimary,
                            fontSize = LarasType.Title,
                            fontWeight = FontWeight.SemiBold) },
                        text = { Text(crash.take(1200), color = Glass.TextSecondary,
                            fontSize = LarasType.Body,
                            lineHeight = LarasType.LineBody,
                            modifier = Modifier.heightIn(max = 300.dp)
                                .verticalScroll(rememberScrollState())) },
                        confirmButton = {
                            TextButton(onClick = { clipboard.setText(AnnotatedString(crash)) },
                                modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                                Text("Salin", color = Glass.AccentSoft,
                                    fontWeight = FontWeight.SemiBold) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCrash = false; CrashReporter.clear(applicationContext) },
                                modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                                Text("Tutup", color = Glass.TextPrimary) }
                        })
                }
            }
        }
    }
}

/** Clip permukaan morph: outline persegi membulat yang mengembang. */
private class MorphClipShape(
    private val bounds: MorphRect,
    private val progress: Float,
    private val reduceMotion: Boolean,
) : Shape {
    override fun createOutline(
        size: Size, layoutDirection: LayoutDirection, density: Density,
    ): Outline {
        if (reduceMotion || progress >= 1f) {
            return Outline.Rectangle(
                androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        }
        val rect = MorphMath.surfaceRect(bounds, size.width, size.height, progress)
        val radius = MorphMath.cornerRadius(bounds, progress)
        return Outline.Rounded(RoundRect(
            left = rect.left, top = rect.top,
            right = rect.right, bottom = rect.bottom,
            cornerRadius = CornerRadius(radius, radius)))
    }
}

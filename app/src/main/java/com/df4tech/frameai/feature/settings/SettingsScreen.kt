package com.df4tech.frameai.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.df4tech.frameai.data.AiModel
import com.df4tech.frameai.data.CrashReporter
import com.df4tech.frameai.data.DevicePerformance
import com.df4tech.frameai.data.ModelStatus
import com.df4tech.frameai.core.perf.PerfMode
import com.df4tech.frameai.core.perf.PerfTier
import com.df4tech.frameai.ui.FrameRadius
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.LarasType
import com.df4tech.frameai.ui.HairlineDivider
import com.df4tech.frameai.ui.SectionLabel
import com.df4tech.frameai.ui.IconAction
import com.df4tech.frameai.ui.LarasGlyph
import com.df4tech.frameai.ui.LarasIcon
import com.df4tech.frameai.ui.SettingsCategory
import com.df4tech.frameai.ui.TextAction
import com.df4tech.frameai.ui.larasSwitchColors
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow

/**
 * Pengaturan v1.5.0 sebagai destinasi navigasi (bukan hanya dialog):
 * model AI + ukuran/unduh/hapus, reset gaya, privasi, versi, lisensi,
 * crash report. Tanpa akun/cloud/langganan.
 */
@Composable
fun SettingsScreen(
    models: List<ModelStatus>,
    modelDownload: String?,
    onResetLearning: () -> Unit,
    onDownloadModel: (AiModel) -> Unit,
    onDownloadAllModels: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: (String) -> Unit,
    onOpenAbout: () -> Unit = {},
    onClose: () -> Unit = {},
    adaptiveLowLight: Boolean = true,
    onAdaptiveLowLight: (Boolean) -> Unit = {},
    horizonAssist: Boolean = true,
    onHorizonAssist: (Boolean) -> Unit = {},
    previewStabilize: Boolean = true,
    onPreviewStabilize: (Boolean) -> Unit = {},
    perfMode: PerfMode = PerfMode.OTOMATIS,
    onPerfMode: (PerfMode) -> Unit = {},
    detectedTier: PerfTier = PerfTier.TINGGI,
    effectiveTier: PerfTier = PerfTier.TINGGI,
    /** v1.5.6: null = semua (lama); non-null = isi subkategori panel. */
    category: SettingsCategory? = null,
    /**
     * v1.5.14 tertanam di panel Dynamic Island: panel yang
     * memiliki SATU verticalScroll untuk seluruh isi tahap 2.
     * Layar ini tidak lagi membawa scroll/fillMaxSize/
     * statusBarsPadding sendiri — scroll bersarang searah di
     * dalam jendela morph membuat gestur tertelan dan isi panel
     * terasa tidak bisa di-scroll (laporan user).
     */
    embedded: Boolean = false,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var armed by remember { mutableStateOf<String?>(null) }
    val version = remember {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Throwable) { "?" }
    }
    var crash by remember { mutableStateOf(CrashReporter.lastCrash(context)) }
    Column(
        if (embedded) Modifier.fillMaxWidth()
            .padding(horizontal = Glass.EdgePadding)
        else Modifier.fillMaxSize().background(Glass.Ink)
            .statusBarsPadding()
            .padding(horizontal = Glass.EdgePadding)
            .verticalScroll(rememberScrollState())
    ) {
        if (category == null) {
            Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pengaturan", color = Glass.TextPrimary, fontSize = LarasType.Headline,
                        fontWeight = FontWeight.SemiBold)
                    Text("LARAS $version", color = Glass.TextMuted, fontSize = LarasType.Label)
                }
                IconAction(LarasIcon.CLOSE, "Tutup pengaturan") { onClose() }
            }
            Spacer(Modifier.height(Glass.SpaceMd))
        }

        if (category == null || category == SettingsCategory.PRIVASI) {
        SectionLabel("PRIVASI")
        Spacer(Modifier.height(Glass.SpaceSm))
        Text("100% di perangkat. Jaringan hanya untuk unduh model.",
            color = Glass.TextSecondary, fontSize = LarasType.Body)
        Spacer(Modifier.height(Glass.SpaceLg))
        }

        if (category == null || category == SettingsCategory.MODEL) {
        SectionLabel("MODEL AI")
        Spacer(Modifier.height(Glass.SpaceSm))
        // v1.5.17: model AI berat opsional — hanya terpasang bila
        // pengguna memilih mengunduhnya. Tanpa model pun kamera,
        // galeri, dan editor dasar tetap berjalan (termasuk arm32).
        Text("Opsional: hanya terpasang bila kamu mengunduhnya. " +
            "Tanpa model, kamera dan editor dasar tetap jalan.",
            color = Glass.TextMuted, fontSize = LarasType.Label,
            lineHeight = LarasType.LineLabel)
        Spacer(Modifier.height(Glass.SpaceSm))
        val missing = models.filter { !it.installed }
        if (missing.isNotEmpty()) {
            val mb = missing.sumOf { it.model.sizeBytes } / 1_000_000.0
            TextAction(
                if (armed == "all") "Unduh %.1f MB?".format(mb)
                else "Unduh semua • %.1f MB".format(mb),
                enabled = modelDownload == null) {
                if (armed == "all") { armed = null; onDownloadAllModels() }
                else armed = "all"
            }
        } else if (models.isNotEmpty()) {
            Text("Semua terpasang", color = Glass.Ready, fontSize = LarasType.Label)
            Spacer(Modifier.height(Glass.SpaceSm))
        }
        models.forEach { status ->
            val m = status.model
            val downloading = modelDownload?.startsWith(m.id + "|") == true
            val progress = modelDownload?.substringAfter("|")?.toFloatOrNull() ?: 0f
            Column(Modifier.fillMaxWidth().padding(vertical = Glass.SpaceSm)) {
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${m.feature} • ${m.label}", color = Glass.TextPrimary,
                            fontSize = LarasType.Title,
                            fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(when {
                            downloading -> "Mengunduh ${(progress * 100).toInt()}%"
                            status.installed -> "Terpasang • ${m.sizeLabel()} • ${m.license}"
                            else -> "${m.sizeLabel()} • ${m.license}"
                        }, color = if (status.installed) Glass.Ready else Glass.TextMuted,
                            fontSize = LarasType.Caption, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                    when {
                        downloading -> TextButton(onClick = onCancelDownload,
                            modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                            Text("Batal", color = Glass.Danger) }
                        status.installed -> TextButton(onClick = { onDeleteModel(m.id) },
                            modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                            Text("Hapus", color = Glass.Danger) }
                        armed == m.id -> TextButton(onClick = {
                            armed = null; onDownloadModel(m)
                        }, modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                            Text("Unduh ${m.sizeLabel()}?", color = Glass.Warning,
                                fontWeight = FontWeight.SemiBold) }
                        else -> TextButton(onClick = { armed = m.id },
                            modifier = Modifier.heightIn(min = Glass.TouchTarget)) {
                            Text("Unduh", color = Glass.AccentSoft,
                                fontWeight = FontWeight.SemiBold) }
                    }
                }
                if (downloading) {
                    Spacer(Modifier.height(Glass.SpaceSm))
                    LinearProgressIndicator(progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(Glass.ProgressThickness),
                        color = Glass.Accent, trackColor = Glass.SurfaceRaised)
                }
            }
            HairlineDivider()
        }

        Spacer(Modifier.height(Glass.SpaceLg))
        }
        if (category == null || category == SettingsCategory.KAMERA) {
        SectionLabel("KAMERA")
        Spacer(Modifier.height(Glass.SpaceSm))
        Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Adaptif cahaya rendah", color = Glass.TextPrimary,
                    fontSize = LarasType.Title, fontWeight = FontWeight.SemiBold)
                Text("Otomatis menumpuk frame saat minim cahaya",
                    color = Glass.TextMuted, fontSize = LarasType.Label,
                    lineHeight = LarasType.LineLabel)
            }
            Switch(checked = adaptiveLowLight,
                onCheckedChange = onAdaptiveLowLight,
                colors = larasSwitchColors())
        }
        // v1.5.8 horizon assist + water level dan stabilisasi
        // goyangan pratinjau; keduanya default aktif, diingat.
        Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Horizon assist", color = Glass.TextPrimary,
                    fontSize = LarasType.Title, fontWeight = FontWeight.SemiBold)
                Text("Garis horizon dan water level di viewfinder",
                    color = Glass.TextMuted, fontSize = LarasType.Label)
            }
            Switch(checked = horizonAssist,
                onCheckedChange = onHorizonAssist,
                colors = larasSwitchColors())
        }
        Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Stabilkan viewfinder", color = Glass.TextPrimary,
                    fontSize = LarasType.Title, fontWeight = FontWeight.SemiBold)
                Text("Meredam goyangan pratinjau, hasil foto tetap asli",
                    color = Glass.TextMuted, fontSize = LarasType.Label)
            }
            Switch(checked = previewStabilize,
                onCheckedChange = onPreviewStabilize,
                colors = larasSwitchColors())
        }

        // v1.5.10 profil performa adaptif.
        Column(Modifier.fillMaxWidth().padding(vertical = Glass.SpaceSm)) {
            Text("Profil performa", color = Glass.TextPrimary,
                fontSize = LarasType.Title, fontWeight = FontWeight.SemiBold)
            Text("Terdeteksi: " + when (detectedTier) {
                    PerfTier.RINGAN -> "Ringan"
                    PerfTier.STANDAR -> "Standar"
                    PerfTier.TINGGI -> "Tinggi" } +
                " · aktif: " + when (effectiveTier) {
                    PerfTier.RINGAN -> "Ringan"
                    PerfTier.STANDAR -> "Standar"
                    PerfTier.TINGGI -> "Tinggi" },
                color = Glass.TextMuted, fontSize = LarasType.Label)
            // v1.5.17: arsitektur proses (arm32/arm64) untuk laporan
            // tester. Diagnostik saja — profil di atas tetap adaptif
            // dari RAM/SoC, tidak dipaksa oleh ABI.
            Text("Arsitektur: " + remember { DevicePerformance.abiLabel() },
                color = Glass.TextMuted, fontSize = LarasType.Label)
            Spacer(Modifier.height(Glass.SpaceSm))
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
                listOf(PerfMode.OTOMATIS to "Otomatis",
                    PerfMode.RINGAN to "Ringan",
                    PerfMode.STANDAR to "Standar").forEach { (mode, label) ->
                    val active = perfMode == mode
                    Box(Modifier.weight(1f)
                        .heightIn(min = Glass.TouchTarget)
                        .clip(androidx.compose.foundation.shape
                            .RoundedCornerShape(FrameRadius.PillPercent))
                        .background(if (active) Glass.Accent
                            else Glass.SurfaceRaised)
                        .semantics {
                            contentDescription = "Profil $label"
                            role = Role.Button
                            selected = active
                        }
                        .clickable { onPerfMode(mode) },
                        contentAlignment = Alignment.Center) {
                        Text(label, fontSize = LarasType.Body,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (active) Glass.OnAccent
                                else Glass.TextSecondary)
                    }
                }
            }
            Text("Ringan: pratinjau, editor, galeri, dan AI lebih hemat " +
                "untuk RAM kecil. Fitur tidak dikunci.",
                color = Glass.TextMuted, fontSize = LarasType.Label)
        }
        Spacer(Modifier.height(Glass.SpaceLg))
        }
        if (category == null || category == SettingsCategory.GAYA) {
        SectionLabel("GAYA")
        Spacer(Modifier.height(Glass.SpaceSm))
        TextAction("Reset gaya") { onResetLearning() }
        Spacer(Modifier.height(Glass.SpaceLg))
        }
        if (category == null || category == SettingsCategory.TENTANG) {
        SectionLabel("TENTANG")
        Spacer(Modifier.height(Glass.SpaceSm))
        Text("MIT © DF4TECH • Infinix NOTE 50X 5G",
            color = Glass.TextMuted, fontSize = LarasType.Label)
        val crashText = crash
        if (crashText != null) {
            Spacer(Modifier.height(Glass.SpaceSm))
            Row {
                TextAction("Salin crash") { clipboard.setText(AnnotatedString(crashText)) }
                TextAction("Hapus crash") {
                    CrashReporter.clear(context); crash = null }
            }
        }
        Spacer(Modifier.height(Glass.SpaceLg))
        HairlineDivider()
        Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight)
            .clickable { onOpenAbout() }
            .padding(vertical = Glass.SpaceSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("Tentang", color = Glass.TextPrimary, fontSize = LarasType.Title,
                fontWeight = FontWeight.SemiBold)
            LarasGlyph(LarasIcon.CHEVRON_RIGHT, Glass.TextMuted)
        }
        HairlineDivider()
        }
        Spacer(Modifier.height(Glass.SpaceLg))
        Spacer(Modifier.navigationBarsPadding())
    }
}

/**
 * v1.5.6 tahap 1 panel Pengaturan (±1/4 layar): daftar subkategori.
 * Semua isi Pengaturan lama terpetakan di sini, tidak ada yang hilang.
 *
 * v1.5.14 atas instruksi user ("ubah semua tulisan menjadi logo
 * saja"): subkategori tampil sebagai ikon/logo saja tanpa label
 * teks — satu baris lima ubin ikon vektor gaya LARAS (arang-
 * brass), nama subkategori tetap ada sebagai contentDescription
 * untuk aksesibilitas, dan judul tahap 2 menyebut kategorinya
 * agar konteks tidak hilang sesudah diketuk.
 */
@Composable
fun SettingsMenuPanel(onCategory: (SettingsCategory) -> Unit) {
    val cats = SettingsCategory.entries
    Row(Modifier.fillMaxWidth()
        .padding(horizontal = Glass.SpaceMd, vertical = Glass.SpaceSm),
        horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
        cats.forEach { cat ->
            val icon = when (cat) {
                SettingsCategory.MODEL -> LarasIcon.MODEL_AI
                SettingsCategory.KAMERA -> LarasIcon.CAMERA
                SettingsCategory.GAYA -> LarasIcon.STYLE
                SettingsCategory.PRIVASI -> LarasIcon.PRIVACY
                SettingsCategory.TENTANG -> LarasIcon.ABOUT
            }
            Box(Modifier.weight(1f).heightIn(min = 64.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(FrameRadius.Medium))
                .background(Glass.SurfaceRaised.copy(alpha = 0.55f))
                .semantics {
                    contentDescription = cat.labelId
                    role = Role.Button
                }
                .clickable { onCategory(cat) },
                contentAlignment = Alignment.Center) {
                LarasGlyph(icon, Glass.AccentSoft,
                    Modifier.size(Glass.IconLarge))
            }
        }
    }
}

package com.df4tech.frameai.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.df4tech.frameai.data.AiModel
import com.df4tech.frameai.data.CrashReporter
import com.df4tech.frameai.data.ModelStatus
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.HairlineDivider
import com.df4tech.frameai.ui.SectionLabel
import com.df4tech.frameai.ui.TextAction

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
    val crash = remember { CrashReporter.lastCrash(context) }
    Column(
        Modifier.fillMaxSize().background(Glass.Ink)
            .statusBarsPadding()
            .padding(horizontal = Glass.EdgePadding)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(Glass.SpaceMd))
        Text("Pengaturan", color = Glass.TextPrimary, fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(Glass.SpaceXs))
        Text("FRAME AI $version • DF4TECH", color = Glass.TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(Glass.SpaceLg))

        SectionLabel("PRIVASI")
        Spacer(Modifier.height(Glass.SpaceSm))
        Text("Foto diproses 100% di perangkat. Jaringan hanya untuk unduh model.",
            color = Glass.TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(Glass.SpaceLg))

        SectionLabel("MODEL AI")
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
            Text("Semua terpasang", color = Glass.Ready, fontSize = 12.sp)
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
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(when {
                            downloading -> "Mengunduh ${(progress * 100).toInt()}%"
                            status.installed -> "Terpasang • ${m.sizeLabel()} • ${m.license}"
                            else -> "${m.sizeLabel()} • ${m.license}"
                        }, color = if (status.installed) Glass.Ready else Glass.TextMuted,
                            fontSize = 11.sp)
                    }
                    when {
                        downloading -> TextButton(onClick = onCancelDownload,
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Batal", color = Glass.Danger) }
                        status.installed -> TextButton(onClick = { onDeleteModel(m.id) },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Hapus", color = Glass.Danger) }
                        armed == m.id -> TextButton(onClick = {
                            armed = null; onDownloadModel(m)
                        }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Unduh ${m.sizeLabel()}?", color = Glass.Warning,
                                fontWeight = FontWeight.SemiBold) }
                        else -> TextButton(onClick = { armed = m.id },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Unduh", color = Glass.AccentSoft,
                                fontWeight = FontWeight.SemiBold) }
                    }
                }
                if (downloading) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = Glass.Accent, trackColor = Glass.SurfaceRaised)
                }
            }
            HairlineDivider()
        }

        Spacer(Modifier.height(Glass.SpaceLg))
        SectionLabel("GAYA")
        Spacer(Modifier.height(Glass.SpaceSm))
        Text("Urutan gaya mengikuti pilihanmu di perangkat ini.",
            color = Glass.TextMuted, fontSize = 12.sp)
        TextAction("Reset gaya") { onResetLearning() }

        Spacer(Modifier.height(Glass.SpaceLg))
        SectionLabel("TENTANG")
        Spacer(Modifier.height(Glass.SpaceSm))
        Text("Lisensi MIT © DF4TECH. Model AI mengikuti lisensi masing-masing.",
            color = Glass.TextSecondary, fontSize = 12.sp)
        Text("Berjalan sempurna di Infinix NOTE 50X 5G. Belum diuji di perangkat lain.",
            color = Glass.TextMuted, fontSize = 12.sp)
        if (crash != null) {
            Spacer(Modifier.height(Glass.SpaceSm))
            Row {
                TextAction("Salin crash") { clipboard.setText(AnnotatedString(crash)) }
                TextAction("Hapus crash") { CrashReporter.clear(context) }
            }
        }
        Spacer(Modifier.height(Glass.SpaceLg))
        HairlineDivider()
        Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight)
            .padding(vertical = Glass.SpaceSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("Tentang", color = Glass.TextPrimary, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold)
            TextAction("›") { onOpenAbout() }
        }
        HairlineDivider()
        Spacer(Modifier.height(Glass.NavContentClearance + Glass.SpaceLg)) // ruang nav bawah
    }
}

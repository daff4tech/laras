package com.df4tech.frameai.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.df4tech.frameai.data.AiModel
import com.df4tech.frameai.data.ModelStatus
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.HairlineDivider
import com.df4tech.frameai.ui.TextAction

/**
 * Pengaturan v1.4.0: hanya model AI di perangkat + reset gaya.
 * Tidak ada akun, token, atau endpoint — jaringan hanya untuk unduh
 * model, foto diproses 100% di perangkat.
 */
@Composable
fun SettingsDialog(
    models: List<ModelStatus> = emptyList(),
    modelDownload: String? = null,
    onDismiss: () -> Unit,
    onResetLearning: () -> Unit,
    onDownloadModel: (AiModel) -> Unit = {},
    onDownloadAllModels: () -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onDeleteModel: (String) -> Unit = {},
) {
    var armedDownload by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Glass.DialogContainer,
        shape = RoundedCornerShape(Glass.RadiusLarge),
        title = { Text("Pengaturan", color = Glass.TextPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Text("Jaringan hanya untuk unduh model. " +
                    "Foto diproses 100% di perangkat.",
                    color = Glass.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(20.dp))
                Text("MODEL", color = Glass.TextMuted, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Spacer(Modifier.height(8.dp))
                val missing = models.filter { !it.installed }
                val anyDownloading = modelDownload != null
                if (missing.isNotEmpty()) {
                    val missingBytes = missing.sumOf { it.model.sizeBytes }
                    TextAction(
                        if (armedDownload == "all")
                            "Unduh " + String.format(java.util.Locale("id", "ID"),
                                "%.1f MB", missingBytes / 1_000_000.0) + "?"
                        else "Unduh semua • " +
                            String.format(java.util.Locale("id", "ID"),
                                "%.1f MB", missingBytes / 1_000_000.0),
                        enabled = !anyDownloading) {
                        if (armedDownload == "all") {
                            armedDownload = null; onDownloadAllModels()
                        } else armedDownload = "all"
                    }
                    Spacer(Modifier.height(8.dp))
                } else if (models.isNotEmpty()) {
                    Text("Semua terpasang", color = Glass.Ready, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                }
                models.forEach { status ->
                    val m = status.model
                    val downloading = modelDownload?.startsWith(m.id + "|") == true
                    val progress = modelDownload?.substringAfter("|")?.toFloatOrNull() ?: 0f
                    Column(Modifier.fillMaxWidth().padding(vertical = Glass.SpaceXs)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${m.feature} • ${m.label}",
                                    color = Glass.TextPrimary,
                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(when {
                                    downloading -> "${(progress * 100).toInt()}%"
                                    status.installed -> "Terpasang • ${m.license}"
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
                                armedDownload == m.id -> TextButton(onClick = {
                                    armedDownload = null; onDownloadModel(m)
                                }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("Unduh ${m.sizeLabel()}?",
                                        color = Glass.Warning,
                                        fontWeight = FontWeight.SemiBold) }
                                else -> TextButton(onClick = { armedDownload = m.id },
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

                Spacer(Modifier.height(16.dp))
                Text("GAYA", color = Glass.TextMuted, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Spacer(Modifier.height(4.dp))
                Text("Urutan gaya mengikuti pilihanmu di perangkat ini.",
                    color = Glass.TextMuted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onResetLearning,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Reset gaya", color = Glass.TextPrimary)
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                Text("Tutup", fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

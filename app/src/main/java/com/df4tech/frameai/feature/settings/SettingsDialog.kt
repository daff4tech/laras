package com.df4tech.frameai.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.df4tech.frameai.core.advanced.AppMode
import com.df4tech.frameai.core.online.Cloudflare
import com.df4tech.frameai.core.online.ProviderConfig
import com.df4tech.frameai.core.online.ProviderPresets
import com.df4tech.frameai.core.online.QuotaState
import com.df4tech.frameai.data.AiModel
import com.df4tech.frameai.data.AppSettingsState
import com.df4tech.frameai.data.ModelStatus
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.glassCard
import com.df4tech.frameai.ui.glassChip
import com.df4tech.frameai.ui.glassTextFieldColors


/**
 * Mode + zero-cost online settings (Liquid Glass).
 * Primary: Cloudflare Workers AI free tier with the user's own free
 * Account ID + token (encrypted locally). Generic paid-capable provider
 * lives under "Pengaturan lanjutan", default OFF.
 */
@Composable
fun SettingsDialog(
    settings: AppSettingsState,
    models: List<ModelStatus> = emptyList(),
    modelDownload: String? = null,
    onDismiss: () -> Unit,
    onMode: (AppMode) -> Unit,
    onSaveProvider: (ProviderConfig, String?, String) -> Unit,
    onSaveCloudflare: (String, String?) -> Unit = { _, _ -> },
    onSetAdvanced: (Boolean) -> Unit = {},
    onFetchPack: () -> Unit,
    onResetLearning: () -> Unit,
    onDownloadModel: (AiModel) -> Unit = {},
    onDownloadAllModels: () -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onDeleteModel: (String) -> Unit = {},
) {
    var cfAccount by remember { mutableStateOf(settings.cfAccountId) }
    var cfToken by remember { mutableStateOf("") }
    var clearCf by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var presetId by remember { mutableStateOf(settings.provider.presetId) }
    var endpoint by remember { mutableStateOf(settings.provider.endpoint) }
    var model by remember { mutableStateOf(settings.provider.model) }
    var apiKey by remember { mutableStateOf("") }
    var clearKey by remember { mutableStateOf(false) }
    var packUrl by remember { mutableStateOf(settings.presetPackUrl) }
    var downloadTarget by remember { mutableStateOf<AiModel?>(null) }
    var downloadAllConfirm by remember { mutableStateOf(false) }

    val remaining = settings.quota.remaining(QuotaState.todayUtc())
    val used = Cloudflare.FREE_NEURONS_PER_DAY - remaining

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Glass.DialogContainer,
        shape = RoundedCornerShape(Glass.RadiusLarge),
        title = { Text("Pengaturan", color = Glass.TextPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                // ---- Mode ----
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeChip("Offline", settings.mode == AppMode.OFFLINE) { onMode(AppMode.OFFLINE) }
                    ModeChip("Online", settings.mode == AppMode.ONLINE) { onMode(AppMode.ONLINE) }
                }

                Spacer(Modifier.height(20.dp))
                // ---- Cloudflare free ----
                Text("CLOUDFLARE", color = Glass.TextMuted, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.fillMaxWidth().glassCard().padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Kuota hari ini", color = Glass.TextPrimary, fontSize = 13.sp)
                        Text("${(remaining / Cloudflare.FREE_NEURONS_PER_DAY * 100).toInt()}%",
                            color = Glass.TextPrimary, fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (used / Cloudflare.FREE_NEURONS_PER_DAY).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = if (remaining < 1000) Glass.Warning else Glass.Accent,
                        trackColor = Glass.SurfaceRaised)
                }
                if (settings.cfAccountId.isBlank() || !settings.hasCfToken) {
                    Spacer(Modifier.height(8.dp))
                    Text("cloudflare.com → Workers AI → API Token",
                        color = Glass.TextMuted, fontSize = 11.sp)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(cfAccount, { cfAccount = it },
                    label = { Text("Account ID") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), colors = glassTextFieldColors())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(cfToken, { cfToken = it; clearCf = false },
                    label = { Text(if (settings.hasCfToken && !clearCf)
                        "API token • tersimpan" else "API token") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(), colors = glassTextFieldColors())
                if (settings.hasCfToken) {
                    TextButton(onClick = { clearCf = true; cfToken = "" },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (clearCf) "Token dihapus saat simpan" else "Hapus token",
                            color = Glass.Danger, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(16.dp))
                // ---- On-device models ----
                Text("MODEL", color = Glass.TextMuted, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Spacer(Modifier.height(8.dp))
                val missing = models.filter { !it.installed }
                val anyDownloading = modelDownload != null
                if (missing.isNotEmpty()) {
                    val missingBytes = missing.sumOf { it.model.sizeBytes }
                    OutlinedButton(onClick = { downloadAllConfirm = true },
                        enabled = !anyDownloading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Unduh semua • " +
                            String.format(java.util.Locale("id", "ID"), "%.1f MB", missingBytes / 1_000_000.0),
                            color = Glass.TextPrimary, fontWeight = FontWeight.SemiBold)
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
                    Column(Modifier.fillMaxWidth().glassCard(status.installed).padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(m.label, color = Glass.TextPrimary,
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
                                else -> TextButton(onClick = { downloadTarget = m },
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("Unduh", color = Glass.AccentSoft, fontWeight = FontWeight.SemiBold) }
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

                // ---- Advanced (generic provider, default off) ----
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable { showAdvanced = !showAdvanced },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Lanjutan", color = Glass.TextPrimary, fontSize = 14.sp)
                    Text(if (showAdvanced) "Tutup" else "Buka", color = Glass.AccentSoft, fontSize = 13.sp)
                }
                if (showAdvanced) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Provider generik",
                            color = Glass.TextSecondary, fontSize = 13.sp,
                            modifier = Modifier.weight(1f))
                        Switch(checked = settings.advancedProviderEnabled,
                            onCheckedChange = onSetAdvanced,
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = Glass.Accent,
                                checkedThumbColor = Glass.OnAccent,
                                uncheckedTrackColor = Glass.SurfaceRaised,
                                uncheckedThumbColor = Glass.TextMuted,
                                uncheckedBorderColor = Glass.Hairline))
                    }
                    Spacer(Modifier.height(8.dp))
                    ProviderPresets.all.forEach { preset ->
                        val sel = presetId == preset.id
                        Column(Modifier.fillMaxWidth().glassCard(sel)
                            .clickable {
                                presetId = preset.id
                                if (endpoint.isBlank() || ProviderPresets.all.any { it.endpointExample == endpoint })
                                    endpoint = preset.endpointExample
                                if (model.isBlank()) model = preset.modelExample
                            }.padding(10.dp)) {
                            Text(preset.label, color = if (sel) Glass.AccentSoft else Glass.TextPrimary,
                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    OutlinedTextField(endpoint, { endpoint = it }, label = { Text("Endpoint") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), colors = glassTextFieldColors())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(model, { model = it }, label = { Text("Model") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), colors = glassTextFieldColors())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(apiKey, { apiKey = it; clearKey = false },
                        label = { Text(if (settings.hasApiKey && !clearKey)
                            "API key • tersimpan" else "API key") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(), colors = glassTextFieldColors())
                    if (settings.hasApiKey) {
                        TextButton(onClick = { clearKey = true; apiKey = "" },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (clearKey) "Key dihapus saat simpan" else "Hapus API key",
                                color = Glass.Danger, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("PRESET", color = Glass.TextMuted, fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                    Text("v${settings.presetPackVersion} • ${settings.customPresets.size}",
                        color = Glass.TextMuted, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(packUrl, { packUrl = it },
                        label = { Text("URL preset") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), colors = glassTextFieldColors())
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        onSaveProvider(ProviderConfig(endpoint, model, presetId),
                            when { clearKey -> ""; apiKey.isNotBlank() -> apiKey; else -> null }, packUrl)
                        onFetchPack()
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Unduh preset", color = Glass.TextPrimary)
                    }
                }

                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onResetLearning,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Reset gaya", color = Glass.TextPrimary)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSaveCloudflare(cfAccount,
                    when { clearCf -> ""; cfToken.isNotBlank() -> cfToken; else -> null })
                onSaveProvider(ProviderConfig(endpoint, model, presetId),
                    when { clearKey -> ""; apiKey.isNotBlank() -> apiKey; else -> null }, packUrl)
                onDismiss()
            }, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                Text("Simpan", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tutup", color = Glass.TextPrimary)
            }
        },
    )

    downloadTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { downloadTarget = null },
            containerColor = Glass.DialogContainer,
            shape = RoundedCornerShape(Glass.RadiusLarge),
            title = { Text(m.label, color = Glass.TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Text("${m.feature} • ${m.sizeLabel()}\n${m.license} • ${m.sourceRepo}",
                    color = Glass.TextSecondary, fontSize = 12.sp)
            },
            confirmButton = {
                Button(onClick = {
                    onDownloadModel(m)
                    downloadTarget = null
                }, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                    Text("Unduh ${m.sizeLabel()}", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { downloadTarget = null },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal", color = Glass.TextPrimary)
                }
            },
        )
    }

    if (downloadAllConfirm) {
        val missing = models.filter { !it.installed }
        val missingBytes = missing.sumOf { it.model.sizeBytes }
        AlertDialog(
            onDismissRequest = { downloadAllConfirm = false },
            containerColor = Glass.DialogContainer,
            shape = RoundedCornerShape(Glass.RadiusLarge),
            title = { Text("Unduh semua", color = Glass.TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(missing.joinToString("\n") { "${it.model.label} • ${it.model.sizeLabel()}" } +
                    "\nTotal " + String.format(java.util.Locale("id", "ID"), "%.1f MB", missingBytes / 1_000_000.0),
                    color = Glass.TextSecondary, fontSize = 12.sp)
            },
            confirmButton = {
                Button(onClick = {
                    onDownloadAllModels()
                    downloadAllConfirm = false
                }, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Glass.Accent, contentColor = Glass.OnAccent)) {
                    Text("Unduh", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { downloadAllConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal", color = Glass.TextPrimary)
                }
            },
        )
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).glassChip(selected)
        .clickable { onClick() }.padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = Glass.onChip(selected),
            fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

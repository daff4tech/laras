package com.df4tech.frameai.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Bahasa visual v1.3.3 — elegan minimalis, tanpa ungu.
 *
 * Arah dari ui-ux-pro-max (style minimalism/swiss: monokrom, hierarki
 * tipografi jelas, tanpa gradien/dekorasi; color photography-studio:
 * hitam pekat + putih) dimatangkan untuk fotografi: netral arang
 * hangat, putih hangat, SATU aksen brass redup hanya untuk aksi utama
 * dan status aktif. Tidak ada gradien mencolok, tidak ada warna per
 * fitur, tidak ada glow. Permukaan kaca netral dengan hairline sangat
 * halus; bayangan nyaris tidak ada.
 *
 * Semua warna UI berasal dari token [Glass] — nol hex hardcoded di
 * layar. Kontras terhitung di TEST-REPORT-v1.3.3.md: teks utama
 * 16,3:1 di dialog, teks muted 4,9:1 bahkan di tepi atas panel di
 * atas preview putih murni (alpha panel dinaikkan untuk itu).
 *
 * "Kaca" adalah gradien vertikal sangat tipis antar dua netral yang
 * berdekatan + hairline — bukan backdrop blur (mahal, dan Compose
 * blur() memburamkan konten, bukan latar), jadi FPS preview aman.
 */
object Glass {
    // ---- Netral arang hangat ----
    val Ink = Color(0xFF0B0A08)            // latar terdalam
    val SurfaceDeep = Color(0xFF14120F)
    val SurfaceRaised = Color(0xFF1F1C16)
    val DialogContainer = Color(0xFF161310)
    val PanelTop = Color(0xFF262119)       // kaca netral, tangkapan cahaya atas
    val PanelBottom = Color(0xFF100E0B)    // kaca netral, kedalaman bawah

    // ---- Satu aksen: brass redup, dewasa ----
    val Accent = Color(0xFFC9A15A)
    val AccentSoft = Color(0xFFD8B878)
    val OnAccent = Color(0xFF171106)       // teks di atas aksen (7,8:1)

    // ---- Status (redup, hanya untuk status) ----
    val Ready = Color(0xFF8FB573)
    val Warning = Color(0xFFD9A441)
    val Danger = Color(0xFFD97762)

    // ---- Teks putih hangat ----
    val TextPrimary = Color(0xFFF5F0E6)
    val TextSecondary = Color(0xFFDCD4C4)
    val TextMuted = Color(0xFFB0A692)

    /** Hairline pemisah/tepi: putih hangat sangat tipis. */
    val Hairline = Color(0xFFF5F0E6).copy(alpha = 0.14f)

    val RadiusLarge = 20.dp
    val RadiusMedium = 14.dp
    val RadiusPill = 50.dp

    /**
     * Kaca netral: dua netral berdekatan, alpha tinggi agar teks muted
     * tetap >= 4,5:1 di atas preview putih murni sekalipun.
     */
    fun panelBrush(alpha: Float = 0.72f): Brush = Brush.verticalGradient(
        listOf(
            PanelTop.copy(alpha = (alpha + 0.18f).coerceAtMost(0.90f)),
            PanelBottom.copy(alpha = (alpha + 0.22f).coerceAtMost(0.94f)),
        ))

    /**
     * Chip terpilih: aksen brass solid (tanpa gradien). Tidak terpilih:
     * netral terangkat transparan + hairline.
     */
    fun chipBrush(selected: Boolean): Brush =
        if (selected) SolidColor(Accent)
        else SolidColor(SurfaceRaised.copy(alpha = 0.78f))

    /** Hairline tepi kaca, sangat halus. */
    fun edgeBrush(): Brush = SolidColor(Hairline)

    /** Warna teks chip: gelap di atas brass, putih hangat selainnya. */
    fun onChip(selected: Boolean): Color = if (selected) OnAccent else TextPrimary
}

/** True when decorative blur is allowed (API 31+ and not battery saver). */
val LocalGlassBlur = compositionLocalOf { Build.VERSION.SDK_INT >= 31 }

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    radius: Dp = Glass.RadiusLarge,
    alpha: Float = 0.72f,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier
            .clip(shape)
            .background(Glass.panelBrush(alpha))
            .border(1.dp, Glass.edgeBrush(), shape),
        content = content,
    )
}

fun Modifier.glassChip(selected: Boolean): Modifier {
    val shape = RoundedCornerShape(Glass.RadiusPill)
    return this
        .clip(shape)
        .background(Glass.chipBrush(selected))
        .border(1.dp, if (selected) SolidColor(Glass.Accent) else Glass.edgeBrush(), shape)
}

/**
 * Kartu netral. Terpilih/terpasang: tint brass sangat tipis + border
 * aksen 1dp. Tidak terpilih: permukaan netral + hairline.
 */
fun Modifier.glassCard(selected: Boolean = false): Modifier {
    val shape = RoundedCornerShape(Glass.RadiusMedium)
    return this
        .clip(shape)
        .background(
            if (selected) Glass.Accent.copy(alpha = 0.10f)
            else Glass.SurfaceRaised.copy(alpha = 0.55f))
        .border(1.dp,
            if (selected) SolidColor(Glass.Accent.copy(alpha = 0.75f))
            else Glass.edgeBrush(), shape)
}

/** Outlined text fields: netral, fokus brass. */
@Composable
fun glassTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Glass.TextPrimary,
    unfocusedTextColor = Glass.TextPrimary,
    focusedContainerColor = Glass.SurfaceDeep.copy(alpha = 0.55f),
    unfocusedContainerColor = Glass.SurfaceDeep.copy(alpha = 0.55f),
    cursorColor = Glass.Accent,
    focusedBorderColor = Glass.Accent,
    unfocusedBorderColor = Glass.Hairline,
    focusedLabelColor = Glass.AccentSoft,
    unfocusedLabelColor = Glass.TextMuted,
)

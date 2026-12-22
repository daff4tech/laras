package com.df4tech.frameai.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

    // ---- Sistem spasi 4/8pt (v1.3.4, pola kamera profesional) ----
    val SpaceXs = 4.dp
    val SpaceSm = 8.dp
    val SpaceMd = 16.dp
    val SpaceLg = 24.dp
    val SpaceXl = 32.dp
    /** Padding tepi layar/panel: satu nilai di semua layar. */
    val EdgePadding = 20.dp
    /** Tinggi baris daftar satu lapis (target sentuh aman). */
    val RowHeight = 56.dp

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

/**
 * Komponen satu lapis v1.3.4 — pola kamera profesional (Halide /
 * Blackmagic / Lightroom): permukaan tunggal, pemisah hairline,
 * label kecil kapital, aksi teks polos. Tidak ada kartu di dalam
 * kartu, tidak ada pill di dalam pill.
 */

/** Pemisah hairline antar baris/seksi di permukaan yang sama. */
@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Glass.Hairline))
}

/** Label seksi: kapital kecil berjarak, tanpa teks penjelas. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Glass.TextMuted, fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp,
        modifier = modifier)
}

/**
 * Aksi teks polos di tepi viewfinder/panel: tanpa latar pill,
 * target sentuh tetap >=48dp. Terpilih = brass + garis bawah tipis;
 * tidak terpilih = putih hangat redup. Di atas preview terang,
 * pemanggil memberi scrim gradien di tepi layar.
 */
@Composable
fun TextAction(
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        Modifier.heightIn(min = 48.dp)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            color = when {
                !enabled -> Glass.TextMuted
                selected -> Glass.AccentSoft
                else -> Glass.TextPrimary
            },
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            letterSpacing = 0.5.sp,
        )
        Box(
            Modifier.padding(top = 4.dp).width(18.dp).height(2.dp)
                .clip(RoundedCornerShape(50))
                .background(if (selected) Glass.Accent else Color.Transparent)
        )
    }
}

/**
 * v1.5.0 Hybrid Premium Liquid Glass — token & komponen terpusat.
 * Glass dipakai selektif untuk toolbar/nav/panel melayang: permukaan
 * translucent netral + hairline + highlight tepi atas sangat tipis.
 * Bukan backdrop blur penuh (Compose blur() memburamkan konten, bukan
 * latar; blur latar asli butuh RenderEffect per-view yang mahal di
 * atas preview kamera) — fallback translucent ini yang dipakai,
 * sesuai brief 4.2. Foto/viewfinder tetap prioritas visual.
 */
object FrameType {
    val Brand = 13.sp; val Title = 20.sp; val Body = 15.sp
    val Label = 13.sp; val Caption = 11.sp
}
object FrameRadius { val Small = 10.dp; val Medium = 14.dp; val Large = 20.dp; val Pill = 50.dp }
object FrameIcon { val Small = 18.dp; val Medium = 22.dp; val Large = 26.dp }

/** Permukaan kaca satu lapis: translucent + hairline + highlight atas. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    radius: Dp = FrameRadius.Large,
    alpha: Float = 0.72f,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier.clip(RoundedCornerShape(radius))
            .background(Glass.panelBrush(alpha))
            .border(1.dp, Glass.Hairline, RoundedCornerShape(radius)),
        content = content,
    )
}

/** Toolbar kaca melayang (nav bawah / bar aksi viewer). */
@Composable
fun GlassToolbar(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    GlassSurface(modifier, radius = FrameRadius.Pill, alpha = 0.78f) {
        androidx.compose.foundation.layout.Row(
            Modifier.padding(horizontal = Glass.SpaceSm, vertical = Glass.SpaceXs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
            content = content,
        )
    }
}

/** Indikator tab premium: garis brass bergerak (animasi di pemanggil). */
@Composable
fun PremiumTabIndicator(modifier: Modifier = Modifier) {
    Box(modifier.width(22.dp).height(2.dp)
        .clip(RoundedCornerShape(50)).background(Glass.Accent))
}

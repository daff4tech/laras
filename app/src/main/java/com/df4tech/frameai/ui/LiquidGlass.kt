package com.df4tech.frameai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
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
    /** v1.5.7 zona aksi bawah editor: arang hangat lebih terang dari dashboard. */
    val BottomZone = Color(0xFF261E13)
    val BottomZoneTop = Color(0xFF2E2517)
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

    // Radius satu sumber di FrameRadius (v1.5.15: duplikasi token
    // Glass.Radius* vs FrameRadius.* dihapus, nama lama tetap ada
    // sebagai alias agar pemanggil tidak berubah perilaku).
    val RadiusLarge get() = FrameRadius.Large
    val RadiusMedium get() = FrameRadius.Medium
    val RadiusPill get() = FrameRadius.Pill

    // ---- Alpha permukaan/scrim (v1.5.15) ----
    // Nilai yang sama sebelumnya ditulis ulang sebagai
    // copy(alpha = ...) belasan kali dengan makna yang sama.
    const val AlphaScrimLight = 0.18f   // scrim panel di atas layar asal
    const val AlphaScrim = 0.45f        // lingkaran kontrol di atas preview
    const val AlphaMuted = 0.55f        // isian/indikator sekunder
    const val AlphaScrimStrong = 0.72f  // bar di atas foto/viewer
    const val AlphaOverlayStrong = 0.94f // panel info viewer

    // ---- Ketebalan garis ----
    val BorderHairline = 1.dp
    val BorderEmphasis = 2.dp

    // ---- Sistem spasi 4/8pt (v1.3.4, pola kamera profesional) ----
    val SpaceXs = 4.dp
    val SpaceSm = 8.dp
    /** v1.5.15 anak tangga 12dp: sebelumnya nilai 10/13/14dp acak. */
    val Space12 = 12.dp
    val SpaceMd = 16.dp
    val SpaceLg = 24.dp
    val SpaceXl = 32.dp
    /** Padding tepi layar/panel: satu nilai di semua layar. */
    val EdgePadding = 20.dp
    /** Tinggi baris daftar satu lapis (target sentuh aman). */
    val RowHeight = 56.dp
    /** Target sentuh minimum Material: tidak ada aksi di bawah ini
     *  kecuali pil zoom ringkas atas instruksi user v1.5.14. */
    val TouchTarget = 48.dp
    /** Tinggi tombol primer/sekunder mandiri (izin, galeri kosong). */
    val ButtonHeight = 52.dp
    /** Tinggi aksi primer editor (Simpan/Buka/Bagikan/Selesai). */
    val PrimaryActionHeight = 54.dp
    /** Ukuran ikon: glyph standar / sedang / besar (ubin, flip). */
    val IconSize = 20.dp
    val IconMedium = 24.dp
    val IconLarge = 28.dp
    /** Diameter indikator loading di semua layar. */
    val ProgressSize = 28.dp
    /** Ketebalan rel progres linear (sengaja ramping). */
    val ProgressThickness = 3.dp

    // ---- Zona bawah v1.5.1: satu sumber kebenaran toolbar nav ----
    // Toolbar melayang di MainActivity: tinggi isi 56dp (TextAction
    // min 48dp + padding vertikal toolbar 4+4dp), margin bawah 14dp
    // di atas inset navigation bar. Tepi atas toolbar berada
    // 14+56 = 70dp di atas inset; konten bawah tiap layar wajib
    // berhenti minimal NavContentClearance (70 + celah 14dp) di atas
    // inset yang sama agar tidak tertimpa (bug screenshot v1.5.0).
    val NavToolbarHeight = 56.dp
    val NavBottomMargin = 14.dp
    val NavContentClearance = 84.dp

    /**
     * Kaca netral: dua netral berdekatan, alpha tinggi agar teks muted
     * tetap >= 4,5:1 di atas preview putih murni sekalipun.
     */
    fun panelBrush(alpha: Float = 0.72f): Brush = Brush.verticalGradient(
        listOf(
            PanelTop.copy(alpha = (alpha + 0.18f).coerceAtMost(0.90f)),
            PanelBottom.copy(alpha = (alpha + 0.22f).coerceAtMost(0.94f)),
        ))

}

/**
 * Komponen satu lapis v1.3.4 — pola kamera profesional (Halide /
 * Blackmagic / Lightroom): permukaan tunggal, pemisah hairline,
 * label kecil kapital, aksi teks polos. Tidak ada kartu di dalam
 * kartu, tidak ada pill di dalam pill.
 */

/** Pemisah hairline antar baris/seksi di permukaan yang sama. */
@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(Glass.BorderHairline).background(Glass.Hairline))
}

/** Label seksi: kapital kecil berjarak, tanpa teks penjelas. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Glass.TextMuted, fontSize = LarasType.Caption,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = LarasType.TrackingSection,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier)
}

/**
 * v1.5.6: gaya teks terpusat optik untuk island/nav. lineHeight =
 * fontSize, fontPadding dimatikan, dan trim Both + alignment Center
 * membuat kotak baris persis setinggi glif — tidak ada ruang ascent
 * bawaan yang mendorong teks ke bawah pusat pill. Pemanggil
 * menambahkan offset optik IslandGeometry.TEXT_OPTICAL_OFFSET_DP.
 */
fun centeredTextStyle(fontSize: TextUnit): TextStyle = TextStyle(
    fontSize = fontSize,
    lineHeight = fontSize,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both,
    ),
)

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
    // v1.5.14 pemanggil island meneruskan offset baseline
    // bersama (IslandGeometry.textBaselineOffsetDp).
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier.heightIn(min = Glass.TouchTarget)
            // v1.5.15 ripple terpotong radius medium, tidak lagi
            // persegi meluber keluar dari aksi teks.
            .clip(RoundedCornerShape(FrameRadius.Medium))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = Glass.SpaceSm, vertical = Glass.SpaceSm),
        horizontalAlignment = Alignment.CenterHorizontally,
        // v1.5.6: isi di tengah vertikal target 48dp, bukan menempel
        // atas (di island expanded teks terlihat turun dari pusat).
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Text(
            label,
            style = centeredTextStyle(LarasType.Body),
            color = when {
                !enabled -> Glass.TextMuted
                selected -> Glass.AccentSoft
                else -> Glass.TextPrimary
            },
            fontSize = LarasType.Body,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            letterSpacing = LarasType.TrackingTight,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Box(
            Modifier.padding(top = Glass.SpaceXs).width(18.dp)
                .height(Glass.BorderEmphasis)
                .clip(RoundedCornerShape(FrameRadius.PillPercent))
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
/**
 * Skala radius v1.5.15: 8 / 14 / 20 / 28 / pill. Sebelumnya ada
 * 6, 8, 10, 14, 16, 20, 24, 28dp dan RoundedCornerShape(50) persen
 * tercampur tanpa aturan. Panel Pengaturan 28dp =
 * SettingsPanelGeometry.CORNER_RADIUS_DP (geometri float teruji).
 * Shutter dan thumbnail lingkaran memakai CircleShape, bukan radius.
 */
object FrameRadius {
    val Small = 8.dp
    val Medium = 14.dp
    val Large = 20.dp
    val XLarge = 28.dp
    val Pill = 50.dp
    /** Radius persen untuk pill yang tingginya berubah (morph). */
    const val PillPercent = 50
}

/**
 * Skala tipografi v1.5.15 — satu-satunya sumber ukuran teks UI.
 * Sebelumnya 110 literal .sp tersebar di 8 file (10-34sp, termasuk
 * chevron teks 14/18/20sp yang kini ikon vektor). Hierarki:
 * Display merek layar izin, Brand logo Tentang, Headline judul
 * layar, Title judul baris/panel, BodyLarge isi menonjol, Body isi
 * dan aksi, Label teks pendukung, Caption label seksi/status,
 * Micro penanda di atas foto. Bobot: Bold hanya merek/aksi primer,
 * SemiBold judul dan terpilih, Normal isi.
 */
object LarasType {
    val Display = 34.sp
    val Brand = 26.sp
    val Headline = 22.sp
    val TitleLarge = 17.sp
    val Title = 15.sp
    val BodyLarge = 14.sp
    val Body = 13.sp
    val Label = 12.sp
    val Caption = 11.sp
    val Micro = 10.sp
    /** Teks aksi primer editor (Simpan). */
    val Button = 16.sp
    /** Glif tunggu di inti shutter. */
    val GlyphLarge = 24.sp
    // Jarak huruf: hanya untuk label kapital/aksi, bukan isi.
    val TrackingTight = 0.5.sp
    val TrackingNormal = 1.sp
    val TrackingWide = 1.5.sp
    val TrackingSection = 2.sp
    val TrackingBrand = 3.sp
    val TrackingDisplay = 4.sp
    // Tinggi baris teks multi-baris (rasio ~1,46 dari ukuran).
    val LineBody = 19.sp
    val LineBodyLarge = 21.sp
    val LineLabel = 18.sp
}

/** Warna Switch satu sumber (sebelumnya disalin 3x di Pengaturan). */
@Composable
fun larasSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Glass.OnAccent,
    checkedTrackColor = Glass.Accent,
    uncheckedThumbColor = Glass.TextSecondary,
    uncheckedTrackColor = Glass.SurfaceRaised,
    uncheckedBorderColor = Glass.Hairline,
)

/** Warna Slider satu sumber (sebelumnya disalin 4x di Editor). */
@Composable
fun larasSliderColors() = SliderDefaults.colors(
    thumbColor = Glass.Accent,
    activeTrackColor = Glass.Accent,
    inactiveTrackColor = Glass.SurfaceRaised,
)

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
            .border(Glass.BorderHairline, Glass.Hairline, RoundedCornerShape(radius)),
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


/** Geometri pil liquid glass v1.5.7: fraksi perjalanan indikator. */
object PillTrackGeometry {
    const val TRACK_PADDING_DP = 4f
    fun segmentWidthDp(trackWidthDp: Float, count: Int): Float =
        if (count <= 0) 0f else
            ((trackWidthDp - 2f * TRACK_PADDING_DP) / count).coerceAtLeast(0f)
    fun indicatorXDp(trackWidthDp: Float, count: Int, fraction: Float): Float {
        if (count <= 1) return TRACK_PADDING_DP
        val seg = segmentWidthDp(trackWidthDp, count)
        val f = fraction.coerceIn(0f, (count - 1).toFloat())
        return TRACK_PADDING_DP + seg * f
    }
    /** 0..1 keaktifan label i pada fraksi perjalanan (sinkron pil). */
    fun labelActiveFraction(index: Int, fraction: Float): Float =
        (1f - kotlin.math.abs(fraction - index)).coerceIn(0f, 1f)
}

/**
 * Pil liquid glass v1.5.7: satu track kaca translucent (gradien
 * berlapis + highlight tepi atas + hairline + bayangan lembut;
 * backdrop blur asli tidak dipakai — Compose blur memburamkan
 * konten, fallback translucent aman di semua API), indikator pil
 * aktif meluncur spring antar segmen, warna label berinterpolasi
 * mengikuti fraksi perjalanan yang sama (tidak melompat).
 */
@androidx.compose.runtime.Composable
fun LiquidGlassPillTrack(
    labels: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    badgeIndex: Int = -1,
    reduceMotion: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val fraction by androidx.compose.animation.core.animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (reduceMotion)
            androidx.compose.animation.core.tween(0)
        else androidx.compose.animation.core.spring(
            dampingRatio = 0.9f, stiffness = 380f),
        label = "pillFraction")
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier
            .clip(RoundedCornerShape(FrameRadius.Pill))
            .background(Brush.verticalGradient(listOf(
                Color.White.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.04f),
                Color.Black.copy(alpha = 0.18f))))
            .border(Glass.BorderHairline, Brush.verticalGradient(listOf(
                Color.White.copy(alpha = 0.35f),
                Glass.Hairline,
                Color.White.copy(alpha = 0.08f))),
                RoundedCornerShape(FrameRadius.Pill))
            .padding(PillTrackGeometry.TRACK_PADDING_DP.dp),
    ) {
        val segW = PillTrackGeometry.segmentWidthDp(maxWidth.value, labels.size)
        val indX = PillTrackGeometry.indicatorXDp(
            maxWidth.value, labels.size, fraction) -
            PillTrackGeometry.TRACK_PADDING_DP
        // Indikator pil aktif: kaca brass berlapis + highlight atas.
        // v1.5.15 visual tetap 40dp, target sentuh segmen 48dp
        // (indikator digeser 4dp agar tepat di tengah target).
        Box(
            Modifier
                .offset(x = indX.dp, y = Glass.SpaceXs)
                .width(segW.dp)
                .height(40.dp)
                .clip(RoundedCornerShape(FrameRadius.Pill))
                .background(Brush.verticalGradient(listOf(
                    Glass.AccentSoft.copy(alpha = 0.95f),
                    Glass.Accent.copy(alpha = 0.88f),
                    Glass.Accent.copy(alpha = 0.72f))))
                .border(Glass.BorderHairline, Color.White.copy(alpha = 0.45f),
                    RoundedCornerShape(FrameRadius.Pill)))
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, label ->
                val active = PillTrackGeometry.labelActiveFraction(i, fraction)
                Box(
                    Modifier.weight(1f).height(Glass.TouchTarget)
                        .clip(RoundedCornerShape(FrameRadius.Pill))
                        .semantics {
                            role = Role.Tab
                            selected = i == selectedIndex
                        }
                        .clickable { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.foundation.layout.Row(
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(label,
                            style = centeredTextStyle(LarasType.Label),
                            color = androidx.compose.ui.graphics.lerp(
                                Glass.TextSecondary, Glass.OnAccent, active),
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = LarasType.TrackingNormal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (i == badgeIndex) {
                            Box(Modifier.padding(start = Glass.SpaceXs).size(5.dp)
                                .clip(CircleShape)
                                .background(Glass.Warning))
                        }
                    }
                }
            }
        }
    }
}

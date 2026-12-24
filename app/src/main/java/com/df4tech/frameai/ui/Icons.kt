package com.df4tech.frameai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Satu bahasa ikon v1.5.3: glyph garis digambar Canvas (bukan emoji,
 * bukan font ikon), stroke konsisten 1,8dp ujung membulat, ukuran
 * visual 20dp di dalam target sentuh 48dp. Warna selalu dari token
 * Glass yang diteruskan pemanggil.
 */
enum class LarasIcon {
    DOTS, CLOSE, SEARCH, PLUS, SORT, CHECK, CHECK_ALL, SHARE, TRASH,
    STAR, STAR_FILLED, CHEVRON_LEFT, CHEVRON_RIGHT, PENCIL, SELECT,
    /** Mark LARAS: reticle sudut + titik tengah (penyeimbang island). */
    MARK,
    // v1.5.14 ikon subkategori Pengaturan (tulisan diganti logo
    // atas instruksi user) + ikon tombol kamera bawah.
    MODEL_AI, CAMERA, STYLE, PRIVACY, ABOUT, FLIP_CAMERA, GALLERY, SUN,
}

@Composable
fun LarasGlyph(icon: LarasIcon, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(Glass.IconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round,
            join = StrokeJoin.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(w * x1, h * y1), Offset(w * x2, h * y2),
                strokeWidth = stroke.width, cap = StrokeCap.Round)
        when (icon) {
            LarasIcon.DOTS -> listOf(0.24f, 0.5f, 0.76f).forEach { y ->
                drawCircle(color, radius = w * 0.085f, center = Offset(w / 2, h * y))
            }
            LarasIcon.CLOSE -> {
                line(0.28f, 0.28f, 0.72f, 0.72f); line(0.72f, 0.28f, 0.28f, 0.72f)
            }
            LarasIcon.SEARCH -> {
                drawCircle(color, radius = w * 0.30f,
                    center = Offset(w * 0.44f, h * 0.44f), style = stroke)
                line(0.66f, 0.66f, 0.86f, 0.86f)
            }
            LarasIcon.PLUS -> {
                line(0.5f, 0.22f, 0.5f, 0.78f); line(0.22f, 0.5f, 0.78f, 0.5f)
            }
            LarasIcon.SORT -> {
                line(0.30f, 0.24f, 0.30f, 0.68f)
                line(0.18f, 0.56f, 0.30f, 0.76f); line(0.42f, 0.56f, 0.30f, 0.76f)
                line(0.70f, 0.76f, 0.70f, 0.32f)
                line(0.58f, 0.44f, 0.70f, 0.24f); line(0.82f, 0.44f, 0.70f, 0.24f)
            }
            LarasIcon.CHECK -> {
                line(0.20f, 0.54f, 0.42f, 0.76f); line(0.42f, 0.76f, 0.82f, 0.26f)
            }
            LarasIcon.CHECK_ALL -> {
                line(0.08f, 0.54f, 0.28f, 0.76f); line(0.28f, 0.76f, 0.66f, 0.26f)
                line(0.42f, 0.76f, 0.82f, 0.26f)
            }
            LarasIcon.SHARE -> {
                line(0.5f, 0.66f, 0.5f, 0.18f)
                line(0.32f, 0.36f, 0.5f, 0.16f); line(0.68f, 0.36f, 0.5f, 0.16f)
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.52f); lineTo(w * 0.22f, h * 0.84f)
                    lineTo(w * 0.78f, h * 0.84f); lineTo(w * 0.78f, h * 0.52f)
                }
                drawPath(p, color, style = stroke)
            }
            LarasIcon.TRASH -> {
                line(0.20f, 0.28f, 0.80f, 0.28f)
                line(0.42f, 0.28f, 0.42f, 0.18f); line(0.58f, 0.28f, 0.58f, 0.18f)
                line(0.42f, 0.18f, 0.58f, 0.18f)
                val p = Path().apply {
                    moveTo(w * 0.28f, h * 0.28f); lineTo(w * 0.34f, h * 0.84f)
                    lineTo(w * 0.66f, h * 0.84f); lineTo(w * 0.72f, h * 0.28f)
                }
                drawPath(p, color, style = stroke)
                line(0.5f, 0.42f, 0.5f, 0.70f)
            }
            LarasIcon.STAR, LarasIcon.STAR_FILLED -> {
                val p = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 0.42f else 0.18f
                    val a = -Math.PI / 2 + i * Math.PI / 5
                    val x = 0.5f + (r * kotlin.math.cos(a)).toFloat()
                    val y = 0.52f + (r * kotlin.math.sin(a)).toFloat()
                    if (i == 0) p.moveTo(w * x, h * y) else p.lineTo(w * x, h * y)
                }
                p.close()
                if (icon == LarasIcon.STAR_FILLED) drawPath(p, color)
                else drawPath(p, color, style = stroke)
            }
            LarasIcon.CHEVRON_LEFT -> {
                line(0.62f, 0.22f, 0.38f, 0.5f); line(0.38f, 0.5f, 0.62f, 0.78f)
            }
            LarasIcon.CHEVRON_RIGHT -> {
                line(0.38f, 0.22f, 0.62f, 0.5f); line(0.62f, 0.5f, 0.38f, 0.78f)
            }
            LarasIcon.PENCIL -> {
                val p = Path().apply {
                    moveTo(w * 0.24f, h * 0.76f); lineTo(w * 0.28f, h * 0.58f)
                    lineTo(w * 0.64f, h * 0.22f); lineTo(w * 0.78f, h * 0.36f)
                    lineTo(w * 0.42f, h * 0.72f); close()
                }
                drawPath(p, color, style = stroke)
                line(0.20f, 0.86f, 0.82f, 0.86f)
            }
            LarasIcon.MARK -> {
                // Empat siku reticle mengelilingi titik tengah: bobot
                // visual menandingi tiga titik ⋮ di sisi seberang pill.
                line(0.14f, 0.34f, 0.14f, 0.14f); line(0.14f, 0.14f, 0.34f, 0.14f)
                line(0.66f, 0.14f, 0.86f, 0.14f); line(0.86f, 0.14f, 0.86f, 0.34f)
                line(0.86f, 0.66f, 0.86f, 0.86f); line(0.86f, 0.86f, 0.66f, 0.86f)
                line(0.34f, 0.86f, 0.14f, 0.86f); line(0.14f, 0.86f, 0.14f, 0.66f)
                drawCircle(color, radius = w * 0.09f,
                    center = Offset(w / 2, h / 2))
            }
            LarasIcon.MODEL_AI -> {
                // Chip AI: kotak membulat + pin empat sisi + titik inti.
                drawRoundRect(color, topLeft = Offset(w * 0.28f, h * 0.28f),
                    size = Size(w * 0.44f, h * 0.44f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                        w * 0.10f, h * 0.10f), style = stroke)
                drawCircle(color, radius = w * 0.07f,
                    center = Offset(w / 2, h / 2))
                line(0.5f, 0.12f, 0.5f, 0.28f); line(0.5f, 0.72f, 0.5f, 0.88f)
                line(0.12f, 0.5f, 0.28f, 0.5f); line(0.72f, 0.5f, 0.88f, 0.5f)
            }
            LarasIcon.CAMERA -> {
                // Badan kamera + lensa tengah + tonjolan atas.
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.34f); lineTo(w * 0.34f, h * 0.34f)
                    lineTo(w * 0.42f, h * 0.22f); lineTo(w * 0.58f, h * 0.22f)
                    lineTo(w * 0.66f, h * 0.34f); lineTo(w * 0.86f, h * 0.34f)
                    lineTo(w * 0.86f, h * 0.80f); lineTo(w * 0.14f, h * 0.80f)
                    close()
                }
                drawPath(p, color, style = stroke)
                drawCircle(color, radius = w * 0.16f,
                    center = Offset(w / 2, h * 0.57f), style = stroke)
                drawCircle(color, radius = w * 0.045f,
                    center = Offset(w / 2, h * 0.57f))
            }
            LarasIcon.STYLE -> {
                // Slider gaya: tiga rel + knob (pembelajaran gaya).
                line(0.16f, 0.30f, 0.84f, 0.30f)
                line(0.16f, 0.50f, 0.84f, 0.50f)
                line(0.16f, 0.70f, 0.84f, 0.70f)
                drawCircle(color, radius = w * 0.085f,
                    center = Offset(w * 0.64f, h * 0.30f), style = stroke)
                drawCircle(color, radius = w * 0.085f,
                    center = Offset(w * 0.36f, h * 0.50f), style = stroke)
                drawCircle(color, radius = w * 0.085f,
                    center = Offset(w * 0.56f, h * 0.70f), style = stroke)
            }
            LarasIcon.PRIVACY -> {
                // Perisai privasi + titik kunci tengah.
                val p = Path().apply {
                    moveTo(w * 0.5f, h * 0.14f)
                    lineTo(w * 0.80f, h * 0.26f)
                    lineTo(w * 0.80f, h * 0.52f)
                    cubicTo(w * 0.80f, h * 0.72f, w * 0.66f, h * 0.82f,
                        w * 0.5f, h * 0.88f)
                    cubicTo(w * 0.34f, h * 0.82f, w * 0.20f, h * 0.72f,
                        w * 0.20f, h * 0.52f)
                    lineTo(w * 0.20f, h * 0.26f)
                    close()
                }
                drawPath(p, color, style = stroke)
                drawCircle(color, radius = w * 0.06f,
                    center = Offset(w / 2, h * 0.46f))
                line(0.5f, 0.52f, 0.5f, 0.64f)
            }
            LarasIcon.ABOUT -> {
                // Lingkaran info: titik + batang i tepat di tengah.
                drawCircle(color, radius = w * 0.36f,
                    center = Offset(w / 2, h / 2), style = stroke)
                drawCircle(color, radius = w * 0.055f,
                    center = Offset(w * 0.5f, h * 0.34f))
                line(0.5f, 0.46f, 0.5f, 0.68f)
            }
            LarasIcon.FLIP_CAMERA -> {
                // v1.5.14 putar kamera digambar vektor simetris
                // terhadap pusat kanvas: dua busur berlawanan +
                // kepala panah. Menggantikan glif teks "⟲" yang
                // bearing font-nya membuat logo terlihat tidak
                // tepat di tengah lingkaran tombol (laporan user).
                drawArc(color, startAngle = -35f, sweepAngle = 145f,
                    useCenter = false,
                    topLeft = Offset(w * 0.20f, h * 0.20f),
                    size = Size(w * 0.60f, h * 0.60f), style = stroke)
                drawArc(color, startAngle = 145f, sweepAngle = 145f,
                    useCenter = false,
                    topLeft = Offset(w * 0.20f, h * 0.20f),
                    size = Size(w * 0.60f, h * 0.60f), style = stroke)
                // Kepala panah di ujung busur atas-kanan & bawah-kiri,
                // cermin titik terhadap pusat (0.5, 0.5).
                line(0.80f, 0.34f, 0.80f, 0.18f)
                line(0.80f, 0.34f, 0.65f, 0.30f)
                line(0.20f, 0.66f, 0.20f, 0.82f)
                line(0.20f, 0.66f, 0.35f, 0.70f)
            }
            LarasIcon.GALLERY -> {
                // Bingkai foto + gunung + matahari kecil.
                drawRoundRect(color, topLeft = Offset(w * 0.16f, h * 0.20f),
                    size = Size(w * 0.68f, h * 0.60f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                        w * 0.10f, h * 0.10f), style = stroke)
                val p = Path().apply {
                    moveTo(w * 0.16f, h * 0.72f); lineTo(w * 0.42f, h * 0.46f)
                    lineTo(w * 0.58f, h * 0.62f); lineTo(w * 0.68f, h * 0.52f)
                    lineTo(w * 0.84f, h * 0.72f)
                }
                drawPath(p, color, style = stroke)
                drawCircle(color, radius = w * 0.055f,
                    center = Offset(w * 0.68f, h * 0.36f))
            }
            LarasIcon.SUN -> {
                // Matahari kecerahan: lingkaran + 8 sinar simetris.
                drawCircle(color, radius = w * 0.20f,
                    center = Offset(w / 2, h / 2), style = stroke)
                for (i in 0 until 8) {
                    val a = i * Math.PI / 4
                    val c = kotlin.math.cos(a).toFloat()
                    val sn = kotlin.math.sin(a).toFloat()
                    line(0.5f + 0.30f * c, 0.5f + 0.30f * sn,
                        0.5f + 0.42f * c, 0.5f + 0.42f * sn)
                }
            }
            LarasIcon.SELECT -> {
                drawRoundRect(color, topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                        w * 0.14f, h * 0.14f), style = stroke)
                line(0.36f, 0.52f, 0.47f, 0.64f); line(0.47f, 0.64f, 0.68f, 0.36f)
            }
        }
    }
}

/** Tombol ikon 48dp dengan label aksesibilitas wajib. */
@Composable
fun IconAction(
    icon: LarasIcon,
    label: String,
    color: Color = Glass.TextPrimary,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(Glass.TouchTarget)
            // v1.5.15 ripple lingkaran mengikuti glyph, bukan persegi.
            .clip(CircleShape)
            .semantics { contentDescription = label; role = Role.Button }
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        LarasGlyph(icon, if (enabled) color else Glass.TextMuted)
    }
}

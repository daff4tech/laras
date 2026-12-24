package com.df4tech.frameai.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.df4tech.frameai.R
import com.df4tech.frameai.ui.FrameRadius
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.LarasType
import com.df4tech.frameai.ui.HairlineDivider
import com.df4tech.frameai.ui.SectionLabel
import com.df4tech.frameai.ui.IconAction
import com.df4tech.frameai.ui.LarasIcon
import com.df4tech.frameai.ui.TextAction

/**
 * Halaman Tentang v1.5.0: pengenalan aplikasi + developer DF4TECH,
 * dengan banner dan logo D4TECH dari user sebagai resource aplikasi.
 */
@Composable
fun AboutScreen(onBack: () -> Unit = {}, embedded: Boolean = false) {
    val context = LocalContext.current
    val version = remember {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Throwable) { "?" }
    }
    Column(
        // v1.5.14 tertanam di panel: scroll dimiliki panel
        // (satu verticalScroll tahap 2), bukan layar ini —
        // scroll bersarang searah menelan gestur di jendela morph.
        if (embedded) Modifier.fillMaxWidth()
        else Modifier.fillMaxSize().background(Glass.Ink)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        if (!embedded) {
            Row(Modifier.fillMaxWidth().heightIn(min = Glass.RowHeight)
                .padding(horizontal = Glass.SpaceSm),
                verticalAlignment = Alignment.CenterVertically) {
                IconAction(LarasIcon.CHEVRON_LEFT, "Kembali ke pengaturan") { onBack() }
                Text("Tentang", color = Glass.TextPrimary, fontSize = LarasType.TitleLarge,
                    fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(Glass.SpaceSm))
        // Banner lebar user, rasio dipertahankan, tepi membulat halus.
        Image(
            painterResource(R.drawable.d4tech_banner),
            contentDescription = "Banner DF4TECH",
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = Glass.EdgePadding)
                .aspectRatio(if (embedded) 3.2f else 2f)
                .clip(RoundedCornerShape(Glass.RadiusLarge))
                .border(Glass.BorderHairline, Glass.Hairline, RoundedCornerShape(Glass.RadiusLarge)),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.height(Glass.SpaceLg))
        Column(Modifier.fillMaxWidth().padding(horizontal = Glass.EdgePadding),
            horizontalAlignment = Alignment.CenterHorizontally) {
            // v1.5.7: logo LARAS L-reticle menggantikan ikon D4TECH.
            Image(
                painterResource(R.drawable.laras_logo),
                contentDescription = "Logo LARAS",
                modifier = Modifier.size(if (embedded) 72.dp else 96.dp)
                    .clip(RoundedCornerShape(FrameRadius.Large))
                    .border(Glass.BorderHairline, Glass.Hairline, RoundedCornerShape(FrameRadius.Large)),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.height(Glass.SpaceMd))
            Text("LARAS", color = Glass.TextPrimary, fontSize = LarasType.Brand,
                fontWeight = FontWeight.Bold, letterSpacing = LarasType.TrackingDisplay)
            Spacer(Modifier.height(Glass.SpaceXs))
            Text("Versi $version • DF4TECH", color = Glass.AccentSoft, fontSize = LarasType.Body)
            Spacer(Modifier.height(Glass.SpaceMd))
            Text(
                "LARAS (sebelumnya FRAME AI) — dari selaras. " +
                    "Crop, warna, dan AI lokal: upscale, hapus objek, " +
                    "denoise, deblur, colorize. Tanpa cloud.",
                color = Glass.TextSecondary, fontSize = LarasType.BodyLarge,
                textAlign = TextAlign.Center, lineHeight = LarasType.LineBodyLarge)
        }
        Spacer(Modifier.height(Glass.SpaceLg))
        Column(Modifier.padding(horizontal = Glass.EdgePadding)) {
            HairlineDivider()
            Spacer(Modifier.height(Glass.SpaceMd))
            SectionLabel("PRIVASI")
            Spacer(Modifier.height(Glass.SpaceSm))
            Text("Foto tidak pernah diunggah. Asli tidak ditimpa.",
                color = Glass.TextSecondary, fontSize = LarasType.Body, lineHeight = LarasType.LineBody)
            Spacer(Modifier.height(Glass.SpaceLg))
            SectionLabel("DEVELOPER")
            Spacer(Modifier.height(Glass.SpaceSm))
            Text("DF4TECH — Daffa. Hasil nyata, terverifikasi, " +
                "tanpa klaim palsu.",
                color = Glass.TextSecondary, fontSize = LarasType.Body, lineHeight = LarasType.LineBody)
            Spacer(Modifier.height(Glass.SpaceSm))
            Row(horizontalArrangement = Arrangement.spacedBy(Glass.SpaceSm)) {
                TextAction("GitHub daff4tech") {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/daff4tech")))
                    } catch (_: Throwable) {}
                }
                TextAction("Repositori") {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/daff4tech/laras")))
                    } catch (_: Throwable) {}
                }
            }
            Spacer(Modifier.height(Glass.SpaceLg))
            SectionLabel("CATATAN")
            Spacer(Modifier.height(Glass.SpaceSm))
            Text("Berjalan sempurna di Infinix NOTE 50X 5G " +
                "(Dimensity 7300, RAM 8 GB, Android 16). Belum diuji di perangkat lain.",
                color = Glass.TextSecondary, fontSize = LarasType.Body, lineHeight = LarasType.LineBody)
            Spacer(Modifier.height(Glass.SpaceSm))
            Text("Lisensi MIT © DF4TECH. Model AI: Real-ESRGAN (BSD-3-Clause), " +
                "LaMa, DDColor, SCUNet (Apache-2.0), NAFNet (MIT).",
                color = Glass.TextMuted, fontSize = LarasType.Label, lineHeight = LarasType.LineLabel)
            Spacer(Modifier.height(Glass.SpaceLg))
            // v1.5.7: ruang bawah agar label terakhir tidak terpotong tepi panel.
            Spacer(Modifier.height(Glass.SpaceXl))
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

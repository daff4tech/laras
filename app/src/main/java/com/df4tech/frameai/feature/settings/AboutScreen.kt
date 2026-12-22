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
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.HairlineDivider
import com.df4tech.frameai.ui.SectionLabel
import com.df4tech.frameai.ui.TextAction

/**
 * Halaman Tentang v1.5.0: pengenalan aplikasi + developer DF4TECH,
 * dengan banner dan logo D4TECH dari user sebagai resource aplikasi.
 */
@Composable
fun AboutScreen() {
    val context = LocalContext.current
    val version = remember {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Throwable) { "?" }
    }
    Column(
        Modifier.fillMaxSize().background(Glass.Ink)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        // v1.5.1: Kembali lama dihapus — nav Atur kembali ke Pengaturan.
        Spacer(Modifier.height(Glass.SpaceMd))
        // Banner lebar user, rasio dipertahankan, tepi membulat halus.
        Image(
            painterResource(R.drawable.d4tech_banner),
            contentDescription = "Banner DF4TECH",
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = Glass.EdgePadding)
                .aspectRatio(2f)
                .clip(RoundedCornerShape(Glass.RadiusLarge))
                .border(1.dp, Glass.Hairline, RoundedCornerShape(Glass.RadiusLarge)),
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.height(Glass.SpaceLg))
        Column(Modifier.fillMaxWidth().padding(horizontal = Glass.EdgePadding),
            horizontalAlignment = Alignment.CenterHorizontally) {
            // Logo latar putih dalam bingkai membulat terang agar menyatu.
            Image(
                painterResource(R.drawable.d4tech_logo),
                contentDescription = "Logo D4TECH",
                modifier = Modifier.size(96.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, Glass.Hairline, RoundedCornerShape(24.dp)),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.height(Glass.SpaceMd))
            Text("LARAS", color = Glass.TextPrimary, fontSize = 26.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
            Spacer(Modifier.height(Glass.SpaceXs))
            Text("Versi $version • DF4TECH", color = Glass.AccentSoft, fontSize = 13.sp)
            Spacer(Modifier.height(Glass.SpaceMd))
            Text(
                "Asisten fotografi AI yang bekerja sepenuhnya di perangkatmu. " +
                    "LARAS (sebelumnya FRAME AI) - dari selaras: komposisi dan warna " +
                "diseimbangkan AI. Jepret atau pilih foto, LARAS menyarankan crop terbaik, " +
                    "menghidupkan warna, dan menjalankan AI lokal — upscale, " +
                    "hapus objek, denoise, deblur, colorize — tanpa cloud.",
                color = Glass.TextSecondary, fontSize = 14.sp,
                textAlign = TextAlign.Center, lineHeight = 21.sp)
        }
        Spacer(Modifier.height(Glass.SpaceLg))
        Column(Modifier.padding(horizontal = Glass.EdgePadding)) {
            HairlineDivider()
            Spacer(Modifier.height(Glass.SpaceMd))
            SectionLabel("PRIVASI")
            Spacer(Modifier.height(Glass.SpaceSm))
            Text("Foto tidak pernah diunggah. Jaringan hanya untuk unduh model AI. " +
                "Foto asli tidak ditimpa; hasil disimpan terpisah.",
                color = Glass.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(Glass.SpaceLg))
            SectionLabel("DEVELOPER")
            Spacer(Modifier.height(Glass.SpaceSm))
            Text("DF4TECH — Daffa. \"Daffa, tech is my last name?\" " +
                "Membangun aplikasi, animasi, dan perangkat elektronik " +
                "dengan prinsip: hasil nyata, terverifikasi, tanpa klaim palsu.",
                color = Glass.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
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
                            Uri.parse("https://github.com/daff4tech/frame-ai")))
                    } catch (_: Throwable) {}
                }
            }
            Spacer(Modifier.height(Glass.SpaceLg))
            SectionLabel("CATATAN")
            Spacer(Modifier.height(Glass.SpaceSm))
            Text("Berjalan sempurna di Infinix NOTE 50X 5G " +
                "(Dimensity 7300, RAM 8 GB, Android 16). Belum diuji di perangkat lain.",
                color = Glass.TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(Glass.SpaceSm))
            Text("Lisensi MIT © DF4TECH. Model AI: Real-ESRGAN (BSD-3-Clause), " +
                "LaMa, DDColor, SCUNet (Apache-2.0), NAFNet (MIT).",
                color = Glass.TextMuted, fontSize = 12.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(Glass.NavContentClearance + Glass.SpaceLg))
        }
    }
}

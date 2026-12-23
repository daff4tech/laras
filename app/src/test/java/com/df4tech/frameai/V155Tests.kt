package com.df4tech.frameai

import com.df4tech.frameai.ui.IslandGeometry
import com.df4tech.frameai.ui.MorphMath
import com.df4tech.frameai.ui.MotionTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regresi v1.5.5 (uji HP user atas v1.5.4): teks island masih tidak
 * seimbang secara visual, dan isi Pengaturan tampil lebih cepat
 * daripada jendela morph yang terbuka. Tempo 650/520 dipertahankan.
 */
class V155Tests {

    @Test fun tempoUnchangedFromV154() {
        assertEquals(650, MotionTuning.MORPH_OPEN_MS)
        assertEquals(520, MotionTuning.MORPH_CLOSE_MS)
    }

    @Test fun openingWindowFirstContentFollows() {
        // Isi benar-benar diam sampai jendela cukup besar.
        assertEquals(0f, MorphMath.contentAlphaOpening(0f), 0.001f)
        assertEquals(0f, MorphMath.contentAlphaOpening(0.5f), 0.001f)
        assertEquals(0f, MorphMath.contentAlphaOpening(0.62f), 0.001f)
        // Baru penuh di ujung morph, bukan di 0,82 seperti v1.5.4.
        assertTrue(MorphMath.contentAlphaOpening(0.82f) < 0.75f)
        assertEquals(1f, MorphMath.contentAlphaOpening(0.98f), 0.001f)
        assertEquals(1f, MorphMath.contentAlphaOpening(1f), 0.001f)
        // Monoton naik sepanjang progress.
        var prev = 0f
        for (i in 0..100) {
            val a = MorphMath.contentAlphaOpening(i / 100f)
            assertTrue(a >= prev)
            prev = a
        }
    }

    @Test fun closingContentLeavesBeforeWindowShrinks() {
        // Arah tutup: alpha habis saat p turun ke 0,75, jendela
        // sesudahnya menyusut kosong; titik tiga muncul di fase akhir.
        assertEquals(1f, MorphMath.contentAlphaClosing(1f), 0.001f)
        assertTrue(MorphMath.contentAlphaClosing(0.9f) in 0.1f..0.9f)
        assertEquals(0f, MorphMath.contentAlphaClosing(0.75f), 0.001f)
        assertEquals(0f, MorphMath.contentAlphaClosing(0.5f), 0.001f)
        assertEquals(0f, MorphMath.contentAlphaClosing(0f), 0.001f)
        // Titik tiga: hilang selama isi terlihat, kembali p<0,30.
        assertEquals(0f, MorphMath.dots(0.75f).alpha, 0.001f)
        assertTrue(MorphMath.dots(0.15f).alpha > 0.4f)
        assertEquals(1f, MorphMath.dots(0f).alpha, 0.001f)
    }

    @Test fun interruptAlphaIsContinuousBothWays() {
        // Buka sampai p=0,8 lalu tutup: alpha di titik balik persis
        // sama, lalu melebur ke kurva tutup dan habis sebelum p=0,62.
        val aOpen = MorphMath.contentAlpha(0.8f, opening = true)
        val anchorClose = MorphMath.AlphaAnchor(0.8f, aOpen)
        assertEquals(aOpen,
            MorphMath.contentAlpha(0.8f, opening = false, anchorClose),
            0.001f)
        assertEquals(0f,
            MorphMath.contentAlpha(0.62f, opening = false, anchorClose),
            0.001f)
        assertEquals(0f,
            MorphMath.contentAlpha(0f, opening = false, anchorClose),
            0.001f)
        // Tutup sampai p=0,85 lalu buka lagi: kontinu dan tetap
        // tepat penuh di p=1 (tidak berhenti di 0,97).
        val aClose = MorphMath.contentAlpha(0.85f, opening = false)
        val anchorOpen = MorphMath.AlphaAnchor(0.85f, aClose)
        assertEquals(aClose,
            MorphMath.contentAlpha(0.85f, opening = true, anchorOpen),
            0.001f)
        assertEquals(1f,
            MorphMath.contentAlpha(1f, opening = true, anchorOpen),
            0.001f)
        // Tanpa interupsi (jangkar di ujung) kurva murni yang berlaku.
        val fromStart = MorphMath.AlphaAnchor(0f, 0f)
        assertEquals(0f,
            MorphMath.contentAlpha(0.5f, opening = true, fromStart), 0.001f)
        assertEquals(1f,
            MorphMath.contentAlpha(1f, opening = true, fromStart), 0.001f)
        val fromFull = MorphMath.AlphaAnchor(1f, 1f)
        assertEquals(0f,
            MorphMath.contentAlpha(0.75f, opening = false, fromFull), 0.001f)
        // Geser + skala mengikuti alpha efektif: kontinu juga.
        assertEquals(12f, MorphMath.contentShiftPx(0f, 12f), 0.01f)
        assertEquals(0f, MorphMath.contentShiftPx(1f, 12f), 0.01f)
        assertEquals(0.985f, MorphMath.contentScale(0f), 0.0001f)
        assertEquals(1f, MorphMath.contentScale(1f), 0.0001f)
    }

    @Test fun islandVisualBalanceMarkMirrorsDots() {
        // Divider dihapus: semua zona 48dp, kiri terisi mark.
        assertEquals(48f, IslandGeometry.DOTS_ZONE_DP, 0.01f)
        assertEquals(48f, IslandGeometry.CANCEL_ZONE_DP, 0.01f)
        assertEquals(48f, IslandGeometry.PLAIN_ZONE_DP, 0.01f)
        // Pill idle minimum: konten 72 + dua zona 48 = 168dp.
        assertEquals(72f, IslandGeometry.CONTENT_MIN_WIDTH_DP, 0.01f)
        assertEquals(168f, IslandGeometry.pillWidthDp(
            IslandGeometry.CONTENT_MIN_WIDTH_DP, 48f), 0.01f)
        for (content in listOf(72f, 120f, 220f, 300f)) {
            val pill = IslandGeometry.pillWidthDp(content, 48f)
            // Pusat label = pusat pill.
            assertEquals(pill / 2f,
                IslandGeometry.contentCenterDp(content, 48f), 0.001f)
            // Pusat mark kiri mencerminkan pusat ⋮/× kanan.
            val mark = IslandGeometry.markCenterDp(48f)
            val action = IslandGeometry.actionCenterDp(content, 48f)
            assertEquals(24f, mark, 0.001f)
            assertEquals(pill - 24f, action, 0.001f)
            assertEquals(pill / 2f, (mark + action) / 2f, 0.001f)
            // Jarak label-ke-mark = label-ke-aksi.
            val center = IslandGeometry.contentCenterDp(content, 48f)
            assertEquals(center - mark, action - center, 0.001f)
        }
        // Kompensasi optik letterSpacing: setengah spasi trailing.
        assertEquals(0.25f, IslandGeometry.opticalShiftDp(0.5f), 0.001f)
        assertEquals(1f, IslandGeometry.opticalShiftDp(2f), 0.001f)
        assertEquals(0f, IslandGeometry.opticalShiftDp(0f), 0.001f)
    }
}

package com.df4tech.frameai

import com.df4tech.frameai.ui.BottomNavGeometry
import com.df4tech.frameai.ui.IslandGeometry
import com.df4tech.frameai.ui.MotionTuning
import com.df4tech.frameai.core.camera.CaptureQuality
import com.df4tech.frameai.core.camera.LowLightLogic
import com.df4tech.frameai.core.camera.StackMath
import com.df4tech.frameai.core.enhance.DetailMath
import com.df4tech.frameai.core.storage.PhotoStore
import com.df4tech.frameai.ui.SettingsCategory
import com.df4tech.frameai.ui.SettingsPanelGeometry
import com.df4tech.frameai.ui.SettingsPanelStage
import com.df4tech.frameai.ui.SettingsPanelState
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regresi v1.5.6 (revisi user 2026-12-22 23:26 WITA): pil bawah
 * terlihat terpotong di tengah saat pindah Kamera↔Galeri, dan teks
 * LARAS di island tidak pas di tengah vertikal (kurang ke atas).
 *
 * Akar pil: warna+bobot teks segmen berganti seketika saat ketuk
 * sementara pill brass masih menyeberang — label tujuan gelap di
 * atas kaca gelap (hanya terbaca di dalam pill), label asal terang
 * di atas brass; tepi pill tampak memotong teks. Bukan clip:
 * overshoot spring lama (damping 0,92) hanya ~0,08dp.
 */
class V156Tests {

    @Test fun indicatorWholeAndInsideBarAcrossJourney() {
        val w = BottomNavGeometry.indicatorWidthDp()
        // t=0, tengah, akhir + overshoot spring di kedua ujung.
        for (f in listOf(-0.25f, -0.05f, 0f, 0.25f, 0.5f, 0.75f, 1f, 1.05f, 1.25f)) {
            val x = BottomNavGeometry.indicatorXForFraction(f)
            assertTrue("f=$f x=$x", x >= BottomNavGeometry.BAR_PADDING_DP)
            assertTrue("f=$f right=${x + w}",
                x + w <= BottomNavGeometry.BAR_WIDTH_DP -
                    BottomNavGeometry.BAR_PADDING_DP + 0.001f)
        }
        // Ujung perjalanan persis di segmen masing-masing.
        assertEquals(BottomNavGeometry.indicatorXDp(0),
            BottomNavGeometry.indicatorXForFraction(0f), 0.001f)
        assertEquals(BottomNavGeometry.indicatorXDp(1),
            BottomNavGeometry.indicatorXForFraction(1f), 0.001f)
        // Tengah perjalanan: pill menyeberang garis tengah bar utuh.
        val mid = BottomNavGeometry.indicatorXForFraction(0.5f)
        assertTrue(mid < BottomNavGeometry.BAR_WIDTH_DP / 2f)
        assertTrue(mid + w > BottomNavGeometry.BAR_WIDTH_DP / 2f)
    }

    @Test fun labelColorFractionSyncsWithPill() {
        // Awal: Kamera penuh aktif, Galeri tidak; akhir kebalikannya;
        // tengah: keduanya setengah — tidak ada lompatan seketika.
        assertEquals(1f, BottomNavGeometry.labelActiveFraction(0, 0f), 0.001f)
        assertEquals(0f, BottomNavGeometry.labelActiveFraction(1, 0f), 0.001f)
        assertEquals(0.5f, BottomNavGeometry.labelActiveFraction(0, 0.5f), 0.001f)
        assertEquals(0.5f, BottomNavGeometry.labelActiveFraction(1, 0.5f), 0.001f)
        assertEquals(0f, BottomNavGeometry.labelActiveFraction(0, 1f), 0.001f)
        assertEquals(1f, BottomNavGeometry.labelActiveFraction(1, 1f), 0.001f)
        // Monoton mengikuti fraksi pill, jumlah kedua label selalu 1.
        var prevCam = 1f; var prevGal = 0f
        for (i in 0..100) {
            val f = i / 100f
            val cam = BottomNavGeometry.labelActiveFraction(0, f)
            val gal = BottomNavGeometry.labelActiveFraction(1, f)
            assertTrue(cam <= prevCam + 0.0001f)
            assertTrue(gal >= prevGal - 0.0001f)
            assertEquals(1f, cam + gal, 0.001f)
            prevCam = cam; prevGal = gal
        }
        // Overshoot fraksi dijepit, warna tidak keluar rentang.
        assertEquals(1f, BottomNavGeometry.labelActiveFraction(1, 1.3f), 0.001f)
        assertEquals(1f, BottomNavGeometry.labelActiveFraction(0, -0.3f), 0.001f)
    }

    @Test fun navSpringCriticallyDamped() {
        // Tanpa overshoot: pill tidak pernah keluar segmen tujuan.
        assertEquals(1.0f, MotionTuning.NAV_INDICATOR_DAMPING, 0.001f)
    }

    // ---- Detail vs kamera bawaan ----
    @Test fun captureAndSaveQualityRaised() {
        assertEquals(97, CaptureQuality.JPEG_QUALITY)
        assertEquals(97, PhotoStore.JPEG_QUALITY)
        assertTrue(CaptureQuality.BOUND_WIDTH >= 4000)
        assertTrue(CaptureQuality.BOUND_HEIGHT >= 3000)
    }

    @Test fun detailRaisesTextureEnergyWithoutHaloOrNoise() {
        val w = 128; val h = 128
        // Pola tekstur halus (sinus 3px) di atas abu tengah.
        val tex = FloatArray(w * h) { i ->
            val x = i % w
            128f + 26f * sin(x * 2.0 * Math.PI / 3.0).toFloat()
        }
        val out = DetailMath.enhancePlane(tex, w, h, 0.55f)
        val e0 = DetailMath.highFrequencyEnergy(tex, w, h)
        val e1 = DetailMath.highFrequencyEnergy(out, w, h)
        assertTrue("energi HF $e0 -> $e1", e1 > e0 * 1.25)
        // Halo terbatas: tidak ada lonjakan melewati rentang asal +batas.
        assertTrue(out.max() <= tex.max() + DetailMath.MAX_CONTRIBUTION)
        assertTrue(out.min() >= tex.min() - DetailMath.MAX_CONTRIBUTION)
        // Noise datar kecil tidak diangkat melewati batas.
        val rnd = Random(42)
        val flat = FloatArray(w * h) { 90f + rnd.nextFloat() * 4f - 2f }
        val flatOut = DetailMath.enhancePlane(flat, w, h, 0.8f)
        val v0 = StackMath.variance(flat); val v1 = StackMath.variance(flatOut)
        assertTrue("variansi noise datar $v0 -> $v1", v1 < v0 * 1.6)
        // Bayangan dalam diredam gerbang.
        assertTrue(DetailMath.gate(20f, 10f) < DetailMath.gate(20f, 128f))
        assertEquals(0f, DetailMath.contribution(2f, 128f, 0.8f), 0.001f)
    }

    // ---- Adaptif cahaya-rendah ----
    private fun darkSample(at: Long) =
        LowLightLogic.Sample(at, luma = 0.06f, iso = 3200, exposureMs = 50f)
    private fun brightSample(at: Long) =
        LowLightLogic.Sample(at, luma = 0.5f, iso = 100, exposureMs = 8f)

    @Test fun lowLightHysteresisNoFlapping() {
        val sm = LowLightLogic.StateMachine()
        assertTrue(!sm.onSample(darkSample(0)))
        assertTrue(!sm.onSample(darkSample(300)))   // belum cukup lama
        assertTrue(sm.onSample(darkSample(650)))     // masuk
        // Zona tengah: tetap aktif (hysteresis).
        val mid = LowLightLogic.Sample(900, luma = 0.18f, iso = 800,
            exposureMs = 20f)
        assertTrue(sm.onSample(mid))
        assertTrue(sm.onSample(brightSample(1200))) // kandidat keluar mulai, masih aktif
        // bright pertama di 1200 memulai kandidat; 1200+800=2000 keluar.
        assertTrue(sm.onSample(brightSample(1500)))
        assertTrue(!sm.onSample(brightSample(2100)))
        // Kedip cepat di perbatasan tidak mengaktifkan.
        val sm2 = LowLightLogic.StateMachine()
        var t = 0L
        repeat(10) {
            sm2.onSample(darkSample(t)); t += 150
            sm2.onSample(brightSample(t)); t += 150
        }
        assertTrue(!sm2.active)
    }

    @Test fun lowLightSignalsOptionalAndFrameCount() {
        // Luminansi saja cukup; tanpa sinyal skor 0.
        assertTrue(LowLightLogic.darknessScore(
            LowLightLogic.Sample(0, luma = 0.05f)) > 0.8f)
        assertEquals(0f, LowLightLogic.darknessScore(
            LowLightLogic.Sample(0)), 0.001f)
        assertEquals(1, LowLightLogic.frameCount(0.3f))
        assertEquals(3, LowLightLogic.frameCount(0.6f))
        assertEquals(5, LowLightLogic.frameCount(0.75f))
        assertEquals(7, LowLightLogic.frameCount(0.95f))
    }

    @Test fun stackingCutsNoiseKeepsDetail() {
        val w = 96; val h = 96
        val base = FloatArray(w * h) { i ->
            val x = i % w; val y = i / w
            110f + 30f * sin(x * 2.0 * Math.PI / 4.0).toFloat() +
                if ((x / 12 + y / 12) % 2 == 0) 14f else -14f
        }
        val rnd = Random(7)
        val frames = List(5) {
            FloatArray(w * h) { i -> base[i] + (rnd.nextFloat() * 36f - 18f) }
        }
        val stacked = StackMath.weightedAverage(frames, List(5) { 1f })
        fun err(p: FloatArray): Double {
            var s = 0.0
            for (i in p.indices) { val d = p[i] - base[i]; s += d * d }
            return s / p.size
        }
        // Variansi error turun mendekati 1/5.
        assertTrue("err ${err(frames[0])} -> ${err(stacked)}",
            err(stacked) < err(frames[0]) * 0.4)
        // Detail pola tetap: energi HF tumpukan dekat pola bersih.
        val eBase = DetailMath.highFrequencyEnergy(base, w, h)
        val eStack = DetailMath.highFrequencyEnergy(stacked, w, h)
        assertTrue("HF $eStack vs bersih $eBase", eStack > eBase * 0.7)
    }

    @Test fun shiftEstimationAndShakeFallback() {
        val w = 96; val h = 96
        // Pola deterministik tak-periodik agar geser unik.
        val ref = FloatArray(w * h) { i ->
            val x = i % w; val y = i / w
            40f + ((x * 73 + y * 149 + x * y * 31) % 251).toFloat() * 0.7f
        }
        fun shifted(dx: Int, dy: Int): FloatArray {
            val out = FloatArray(w * h) { 100f }
            for (y in 0 until h) for (x in 0 until w) {
                val sx = x - dx; val sy = y - dy
                if (sx in 0 until w && sy in 0 until h)
                    out[y * w + x] = ref[sy * w + sx]
            }
            return out
        }
        assertEquals(3 to -2, StackMath.estimateShift(ref, shifted(3, -2), w, h))
        // Goyang melebihi rentang: null -> fallback tunggal.
        assertEquals(null, StackMath.estimateShift(ref, shifted(20, 0), w, h))
    }

    // ---- Panel Pengaturan dua tahap ----
    @Test fun settingsPanelGeometryNeverFullscreen() {
        assertEquals(0.25f, SettingsPanelGeometry.heightFraction(
            SettingsPanelStage.MENU), 0.001f)
        assertEquals(0.50f, SettingsPanelGeometry.heightFraction(
            SettingsPanelStage.CONTENT), 0.001f)
        for (stage in SettingsPanelStage.entries) {
            assertTrue(SettingsPanelGeometry.heightFraction(stage) < 0.9f)
        }
        assertEquals(200f, SettingsPanelGeometry.panelHeightDp(
            SettingsPanelStage.MENU, 800f), 0.01f)
        assertEquals(400f, SettingsPanelGeometry.panelHeightDp(
            SettingsPanelStage.CONTENT, 800f), 0.01f)
        assertEquals(360f - 32f, SettingsPanelGeometry.panelWidthDp(360f), 0.01f)
    }

    @Test fun settingsPanelStateMachineBackAndOutside() {
        var st = SettingsPanelState()
        st = st.onDots()
        assertEquals(SettingsPanelStage.MENU, st.stage)
        st = st.onCategory(SettingsCategory.MODEL)
        assertEquals(SettingsPanelStage.CONTENT, st.stage)
        assertEquals(SettingsCategory.MODEL, st.category)
        st = st.onBack()
        assertEquals(SettingsPanelStage.MENU, st.stage)
        st = st.onOutside()
        assertEquals(SettingsPanelStage.CLOSED, st.stage)
        // Ketuk luar dari isi juga berjenjang, bukan langsung tutup.
        st = SettingsPanelState().onDots()
            .onCategory(SettingsCategory.TENTANG).onOutside()
        assertEquals(SettingsPanelStage.MENU, st.stage)
        st = st.onCategory(SettingsCategory.KAMERA).onClose()
        assertEquals(SettingsPanelStage.CLOSED, st.stage)
    }

    @Test fun allLegacySettingsMappedToCategories() {
        val items = SettingsPanelGeometry.legacyItems
        assertEquals(SettingsCategory.entries.toSet(), items.keys)
        val all = items.values.flatten()
        for (expected in listOf("unduh model", "hapus model",
            "adaptif cahaya rendah", "reset gaya", "privasi di perangkat",
            "versi", "lisensi", "salin crash")) {
            assertTrue(expected, all.contains(expected))
        }
    }

    @Test fun islandTextOpticalCenteringConstants() {
        // Baris/target sentuh tetap 48dp; lineHeight = fontSize;
        // kompensasi optik kecil ke atas (negatif), kelas 1dp.
        assertEquals(48f, IslandGeometry.ROW_HEIGHT_DP, 0.001f)
        assertEquals(1.0f, IslandGeometry.TEXT_LINE_HEIGHT_RATIO, 0.001f)
        assertTrue(IslandGeometry.TEXT_OPTICAL_OFFSET_DP < 0f)
        assertTrue(IslandGeometry.TEXT_OPTICAL_OFFSET_DP >= -2f)
    }
}

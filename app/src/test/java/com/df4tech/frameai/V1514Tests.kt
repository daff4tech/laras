package com.df4tech.frameai

import com.df4tech.frameai.core.camera.AfAeGestureLogic
import com.df4tech.frameai.core.camera.AfAeGestureLogic.Action as LockAction
import com.df4tech.frameai.core.camera.AfAeGestureLogic.Gesture as LockGesture
import com.df4tech.frameai.core.camera.LockOverlayGeometry
import com.df4tech.frameai.core.camera.HalStabilizationLogic
import com.df4tech.frameai.core.camera.LevelLogic
import com.df4tech.frameai.core.camera.PreviewStabilizer
import com.df4tech.frameai.core.camera.ZoomPillGeometry
import com.df4tech.frameai.ui.IslandGeometry
import com.df4tech.frameai.ui.SettingsCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.14 empat perbaikan dari uji HP user: panel Pengaturan
 * bisa di-scroll + subkategori ikon saja, pil zoom ringkas,
 * kunci AF/AE tekan lama + slide bar kecerahan muncul, baseline
 * teks island sejajar + ikon putar terpusat.
 */
class V1514Tests {

    @Test fun zoomPillCollapsedIsCompact() {
        // 1x|2x: 66dp, jauh lebih ringkas dari 132dp v1.5.13.
        assertEquals(66f, ZoomPillGeometry.collapsedWidthDp(2, false), 0.01f)
        // Hanya 1x (maks perangkat < 2x / belum dilaporkan): 36dp.
        assertEquals(36f, ZoomPillGeometry.collapsedWidthDp(1, false), 0.01f)
        // Label nilai saat ini menambah ruang pas, tidak memanjang.
        assertEquals(106f, ZoomPillGeometry.collapsedWidthDp(2, true), 0.01f)
        assertEquals(36f, ZoomPillGeometry.COLLAPSED_HEIGHT_DP, 0.01f)
    }

    @Test fun zoomPillMorphEndsAtComfortableSlider() {
        assertEquals(66f, ZoomPillGeometry.widthDp(0f, 2, false), 0.01f)
        assertEquals(308f, ZoomPillGeometry.widthDp(1f, 2, false), 0.01f)
        assertEquals(58f, ZoomPillGeometry.heightDp(1f), 0.01f)
        // Overshoot spring dijepit, pil tidak keluar rentang.
        assertEquals(308f, ZoomPillGeometry.widthDp(1.4f, 2, false), 0.01f)
        assertEquals(66f, ZoomPillGeometry.widthDp(-0.2f, 2, false), 0.01f)
    }

    @Test fun longPressLocksTapFocusesTapElsewhereUnlocks() {
        // Default tidak terkunci: ketuk = fokus biasa, tanpa kunci.
        assertEquals(LockAction.FOCUS, AfAeGestureLogic.decide(false, false, LockGesture.TAP))
        // Tekan lama memicu kunci.
        assertEquals(LockAction.LOCK, AfAeGestureLogic.decide(false, false, LockGesture.LONG_PRESS))
        // Terkunci: ketuk di tempat lain / tekan lama lagi melepas.
        assertEquals(LockAction.UNLOCK, AfAeGestureLogic.decide(true, false, LockGesture.TAP))
        assertEquals(LockAction.UNLOCK, AfAeGestureLogic.decide(true, false, LockGesture.LONG_PRESS))
        // Ganti kamera melepas kunci; tanpa kunci tidak ada aksi.
        assertEquals(LockAction.UNLOCK, AfAeGestureLogic.decide(true, false, LockGesture.LENS_CHANGE))
        assertEquals(LockAction.NONE, AfAeGestureLogic.decide(false, false, LockGesture.LENS_CHANGE))
    }

    @Test fun tapClosesZoomSliderBeforeTouchingLock() {
        assertEquals(LockAction.CLOSE_ZOOM, AfAeGestureLogic.decide(false, true, LockGesture.TAP))
        assertEquals(LockAction.CLOSE_ZOOM, AfAeGestureLogic.decide(true, true, LockGesture.BACK))
        assertEquals(LockAction.UNLOCK, AfAeGestureLogic.decide(true, false, LockGesture.BACK))
        assertEquals(LockAction.NONE, AfAeGestureLogic.decide(false, false, LockGesture.BACK))
    }

    @Test fun brightnessSliderOnlyWhileLocked() {
        // Default: tidak ada slide bar kecerahan sama sekali.
        assertFalse(AfAeGestureLogic.showsBrightnessSlider(
            locked = false, evSupported = true))
        // Terkunci + EV didukung: slider muncul di samping kotak.
        assertTrue(AfAeGestureLogic.showsBrightnessSlider(
            locked = true, evSupported = true))
        // Terkunci tapi EV tidak didukung HAL: jujur, tanpa slider.
        assertFalse(AfAeGestureLogic.showsBrightnessSlider(
            locked = true, evSupported = false))
    }

    @Test fun lockOverlayStaysInsideViewfinder() {
        // Titik di tengah: kotak di titik itu, slider di kanan.
        assertFalse(LockOverlayGeometry.sliderOnLeft(0.5f))
        assertEquals(180f, LockOverlayGeometry.clampedCenterXDp(0.5f, 360f), 0.01f)
        // Titik kanan jauh: slider pindah kiri, kotak dijepit masuk.
        assertTrue(LockOverlayGeometry.sliderOnLeft(0.95f))
        val right = LockOverlayGeometry.clampedCenterXDp(0.95f, 360f)
        assertTrue(right + LockOverlayGeometry.BOX_SIZE_DP / 2f <=
            360f - LockOverlayGeometry.EDGE_CLEARANCE_DP + 0.01f)
        assertTrue(right - LockOverlayGeometry.BOX_SIZE_DP / 2f -
            LockOverlayGeometry.SLIDER_WIDTH_DP -
            LockOverlayGeometry.SLIDER_GAP_DP >=
            LockOverlayGeometry.EDGE_CLEARANCE_DP - 0.01f)
        // Titik kiri jauh: kotak + slider kanan tetap di dalam.
        val left = LockOverlayGeometry.clampedCenterXDp(0.02f, 360f)
        assertTrue(left - LockOverlayGeometry.BOX_SIZE_DP / 2f >=
            LockOverlayGeometry.EDGE_CLEARANCE_DP - 0.01f)
        // Vertikal: tidak menabrak island atas / zona shutter.
        assertEquals(120f, LockOverlayGeometry.clampedCenterYDp(0f, 800f), 0.01f)
        assertEquals(590f, LockOverlayGeometry.clampedCenterYDp(1f, 800f), 0.01f)
    }

    @Test fun islandExpandedTextsShareOneBaseline() {
        // LARAS 11sp polos, Grid/Flash/Putar 13sp dengan cadangan
        // garis bawah TextAction: baseline akhir harus persis sama
        // (duduk di atas garis merah yang sama di screenshot user).
        val brand = IslandGeometry.alignedBaselineDp(11f, 0f)
        val action = IslandGeometry.alignedBaselineDp(
            13f, IslandGeometry.TEXT_ACTION_UNDERLINE_RESERVE_DP)
        val plain13 = IslandGeometry.alignedBaselineDp(13f, 0f)
        assertEquals(brand, action, 0.001f)
        assertEquals(brand, plain13, 0.001f)
        // Offset konkret: LARAS turun relatif offset optik lama,
        // TextAction turun mengompensasi cadangan garis bawahnya.
        assertTrue(IslandGeometry.textBaselineOffsetDp(11f) >
            IslandGeometry.TEXT_OPTICAL_OFFSET_DP)
        assertEquals(2f, IslandGeometry.textBaselineOffsetDp(
            13f, IslandGeometry.TEXT_ACTION_UNDERLINE_RESERVE_DP), 0.001f)
    }

    @Test fun stabilizerNoiseDoesNotOscillateOutput() {
        // Noise sensor bolak-balik +-0,4 derajat tiap 33 ms (getaran
        // yang dulu diterjemahkan jadi gerakan layar): output harus
        // nyaris diam, bukan ikut berosilasi.
        val st = PreviewStabilizer()
        st.update(LevelLogic.Level(0f, 0f), 0.033f)
        var maxRot = 0f
        var signFlips = 0
        var prevSign = 0
        repeat(300) { i ->
            val roll = if (i % 2 == 0) 0.4f else -0.4f
            val c = st.update(LevelLogic.Level(roll, -roll), 0.033f)
            maxRot = maxOf(maxRot, kotlin.math.abs(c.rotationDeg))
            val sign = when {
                c.rotationDeg > 0.01f -> 1
                c.rotationDeg < -0.01f -> -1
                else -> 0
            }
            if (sign != 0 && prevSign != 0 && sign != prevSign) signFlips++
            if (sign != 0) prevSign = sign
        }
        assertTrue("rotasi noise $maxRot harus < 0,05 derajat", maxRot < 0.05f)
        assertEquals(0, signFlips)
    }

    @Test fun stabilizerStepResponseMonotonicNoOvershoot() {
        // Langkah miring 3 derajat ditahan: kompensasi mendekati
        // target secara monoton, tidak pernah melewati batas
        // rotasi baru 0,55 derajat dan tidak berosilasi.
        val st = PreviewStabilizer()
        st.update(LevelLogic.Level(0f, 0f), 0.033f)
        var prev = 0f
        var peak = 0f
        repeat(90) {
            val c = st.update(LevelLogic.Level(3f, 0f), 0.033f)
            assertTrue(kotlin.math.abs(c.rotationDeg) <=
                PreviewStabilizer.MAX_ROTATION_DEG + 0.001f)
            // Monoton menjauhi nol selama fase naik awal; sesudah
            // itu baseline menyusul dan kompensasi kembali ke nol
            // secara halus (itu perilaku yang diinginkan, bukan
            // overshoot). Overshoot = melewati nol ke sisi lain.
            if (it < 15) {
                assertTrue(c.rotationDeg <= prev + 0.001f)
            }
            assertTrue(c.rotationDeg <= 0.001f)
            prev = c.rotationDeg
            peak = maxOf(peak, kotlin.math.abs(c.rotationDeg))
        }
        assertTrue(peak > 0.05f) // kompensasi tetap bekerja
    }

    @Test fun stabilizerDeadbandIgnoresMicroShake() {
        assertEquals(0f, PreviewStabilizer.deadband(0.1f), 0.001f)
        assertEquals(0f, PreviewStabilizer.deadband(-0.18f), 0.001f)
        assertEquals(0.32f, PreviewStabilizer.deadband(0.5f), 0.001f)
        assertEquals(-0.32f, PreviewStabilizer.deadband(-0.5f), 0.001f)
        // Goyangan mikro berkelanjutan: kompensasi tetap nol.
        val st = PreviewStabilizer()
        st.update(LevelLogic.Level(0f, 0f), 0.033f)
        var c = PreviewStabilizer.Compensation()
        repeat(120) { i ->
            c = st.update(LevelLogic.Level(
                if (i % 2 == 0) 0.12f else -0.12f, 0f), 0.033f)
        }
        assertEquals(0f, c.rotationDeg, 0.01f)
    }

    @Test fun stabilizerGainFadesUnderSustainedJitter() {
        // Getaran keras berkelanjutan +-2 derajat: gain adaptif
        // memudar, kompensasi display dimatikan lembut.
        val st = PreviewStabilizer()
        st.update(LevelLogic.Level(0f, 0f), 0.033f)
        repeat(300) { i ->
            st.update(LevelLogic.Level(
                if (i % 2 == 0) 2f else -2f, 0f), 0.033f)
        }
        assertTrue("gain ${st.currentGain} harus memudar",
            st.currentGain < 0.35f)
        // Input tenang: gain penuh.
        val calm = PreviewStabilizer()
        calm.update(LevelLogic.Level(0f, 0f), 0.033f)
        repeat(120) { calm.update(LevelLogic.Level(0.05f, 0f), 0.033f) }
        assertTrue(calm.currentGain > 0.95f)
        assertEquals(1f, PreviewStabilizer.adaptiveGain(0.1f), 0.001f)
        assertEquals(PreviewStabilizer.MIN_ADAPTIVE_GAIN,
            PreviewStabilizer.adaptiveGain(2f), 0.001f)
    }

    @Test fun halStabilizationOnlyWhenDeclared() {
        assertEquals(HalStabilizationLogic.Modes(true, true),
            HalStabilizationLogic.pick(listOf(0, 1), listOf(0, 1)))
        assertEquals(HalStabilizationLogic.Modes(false, false),
            HalStabilizationLogic.pick(listOf(0), listOf(0)))
        assertEquals(HalStabilizationLogic.Modes(false, false),
            HalStabilizationLogic.pick(null, null))
        assertEquals(HalStabilizationLogic.Modes(true, false),
            HalStabilizationLogic.pick(listOf(1), null))
    }

    @Test fun settingsCategoriesKeepAccessibleNamesForIconOnlyMenu() {
        // Menu tahap 1 ikon saja: nama tiap subkategori tetap ada
        // sebagai contentDescription (labelId) dan judul tahap 2.
        assertEquals(5, SettingsCategory.entries.size)
        SettingsCategory.entries.forEach {
            assertTrue(it.labelId.isNotBlank())
        }
        assertEquals("Kamera", SettingsCategory.KAMERA.labelId)
        assertEquals("Tentang", SettingsCategory.TENTANG.labelId)
    }
}

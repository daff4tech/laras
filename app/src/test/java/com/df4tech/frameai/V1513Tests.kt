package com.df4tech.frameai

import com.df4tech.frameai.core.camera.AfAeLock
import com.df4tech.frameai.core.camera.RebindLogic
import com.df4tech.frameai.core.camera.ZoomLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.13 perbaikan audit: state UI = keadaan kamera sesudah
 * rebind, pil 2x/label maks jujur, epsilon kirim zoom.
 */
class V1513Tests {
    @Test fun rebindReappliesZoomTargetClampedToLens() {
        // Ganti profil, kamera sama: zoom 5x tetap 5x.
        assertEquals(5f, RebindLogic.zoomToApply(5f, 10f), 0.001f)
        // Lensa dengan maks lebih kecil: terjepit maks lensa itu.
        assertEquals(4f, RebindLogic.zoomToApply(5f, 4f), 0.001f)
        // Ganti lensa mereset target ke 1x sebelum bind.
        assertEquals(1f, RebindLogic.zoomToApply(1f, 4f), 0.001f)
        // Batas produk 10x tetap berlaku.
        assertEquals(10f, RebindLogic.zoomToApply(30f, 30f), 0.001f)
    }

    @Test fun rebindReappliesEvTargetClampedToLens() {
        // EV +6 lalu putar kamera, rentang sama: tetap +6.
        assertEquals(6, RebindLogic.evIndexToApply(6, -12, 12, true))
        // Rentang lensa baru lebih sempit: terjepit.
        assertEquals(4, RebindLogic.evIndexToApply(6, -4, 4, true))
        assertEquals(-4, RebindLogic.evIndexToApply(-9, -4, 4, true))
        // Tidak didukung lensa baru: netral, selaras UI.
        assertEquals(0, RebindLogic.evIndexToApply(6, 0, 0, false))
    }

    @Test fun lockOnlyReappliedForSameCamera() {
        assertTrue(RebindLogic.shouldReapplyLock(true, AfAeLock.AF_AE))
        assertTrue(RebindLogic.shouldReapplyLock(true, AfAeLock.AF_ONLY))
        assertFalse(RebindLogic.shouldReapplyLock(false, AfAeLock.AF_AE))
        assertFalse(RebindLogic.shouldReapplyLock(true, AfAeLock.OFF))
        assertFalse(RebindLogic.shouldReapplyLock(true, AfAeLock.UNSUPPORTED))
    }

    @Test fun lockStateAfterRebindIsHonest() {
        // Kamera berbeda: kunci lepas apa pun sebelumnya.
        assertEquals(AfAeLock.OFF, RebindLogic.lockAfterRebind(
            false, AfAeLock.AF_AE, AfAeLock.AF_AE))
        // Kamera sama, penerapan ulang berhasil: kunci bertahan,
        // termasuk bila dukungan menyusut jadi satu sisi.
        assertEquals(AfAeLock.AF_AE, RebindLogic.lockAfterRebind(
            true, AfAeLock.AF_AE, AfAeLock.AF_AE))
        assertEquals(AfAeLock.AF_ONLY, RebindLogic.lockAfterRebind(
            true, AfAeLock.AF_AE, AfAeLock.AF_ONLY))
        // Kamera sama, penerapan ulang gagal: lepas, bukan label basi.
        assertEquals(AfAeLock.OFF, RebindLogic.lockAfterRebind(
            true, AfAeLock.AF_AE, AfAeLock.UNSUPPORTED))
        assertEquals(AfAeLock.OFF, RebindLogic.lockAfterRebind(
            true, AfAeLock.AF_AE, null))
        // Sebelumnya tidak terkunci: tetap apa adanya.
        assertEquals(AfAeLock.OFF, RebindLogic.lockAfterRebind(
            true, AfAeLock.OFF, null))
        assertEquals(AfAeLock.UNSUPPORTED, RebindLogic.lockAfterRebind(
            true, AfAeLock.UNSUPPORTED, null))
    }

    @Test fun pill2xOnlyWhenDeviceReachesIt() {
        assertEquals(listOf(1f, 2f), ZoomLogic.pillMarks(10f))
        assertEquals(listOf(1f, 2f), ZoomLogic.pillMarks(2f))
        // Toleransi pembulatan HAL.
        assertEquals(listOf(1f, 2f), ZoomLogic.pillMarks(1.97f))
        // Maks di bawah 2x: pil 2x tidak tampil.
        assertEquals(listOf(1f), ZoomLogic.pillMarks(1.8f))
        assertEquals(listOf(1f), ZoomLogic.pillMarks(1f))
        // Belum diketahui (bind belum melaporkan): hanya 1x.
        assertEquals(listOf(1f), ZoomLogic.pillMarks(null))
    }

    @Test fun maxLabelUnknownUntilBindReports() {
        assertNull(ZoomLogic.maxLabel(null))
        assertEquals("10x", ZoomLogic.maxLabel(30f))
        assertEquals("4x", ZoomLogic.maxLabel(4f))
        assertEquals("1x", ZoomLogic.maxLabel(1f))
    }

    @Test fun currentLabelShownWhenOffPillMarks() {
        assertFalse(ZoomLogic.showsCurrentLabel(1f, 10f))
        assertFalse(ZoomLogic.showsCurrentLabel(2f, 10f))
        assertTrue(ZoomLogic.showsCurrentLabel(3.5f, 10f))
        // Maks <2x: zoom 1,5x dari slider tetap berlabel.
        assertTrue(ZoomLogic.showsCurrentLabel(1.5f, 1.8f))
        assertFalse(ZoomLogic.showsCurrentLabel(1f, 1.8f))
        // Belum diketahui: selain 1x berlabel.
        assertTrue(ZoomLogic.showsCurrentLabel(2f, null))
    }

    @Test fun zoomSendEpsilonSkipsInvisibleChanges() {
        // Belum pernah kirim: kirim.
        assertTrue(ZoomLogic.shouldSendZoom(null, 1f))
        // Perubahan tak terlihat (<0,2% relatif): lewati.
        assertFalse(ZoomLogic.shouldSendZoom(5f, 5.005f))
        assertFalse(ZoomLogic.shouldSendZoom(1f, 1.001f))
        // Perubahan terlihat: kirim.
        assertTrue(ZoomLogic.shouldSendZoom(5f, 5.05f))
        assertTrue(ZoomLogic.shouldSendZoom(5f, 4.9f))
        // Kumulatif geseran lambat akhirnya terkirim.
        var lastSent = 1f
        var sent = false
        var z = 1f
        repeat(20) {
            z *= 1.001f
            if (ZoomLogic.shouldSendZoom(lastSent, z)) {
                lastSent = z; sent = true
            }
        }
        assertTrue(sent)
        // Nilai tidak valid tidak pernah dikirim.
        assertFalse(ZoomLogic.shouldSendZoom(1f, 0f))
        assertFalse(ZoomLogic.shouldSendZoom(1f, -2f))
    }
}

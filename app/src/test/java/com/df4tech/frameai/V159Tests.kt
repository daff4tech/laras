package com.df4tech.frameai

import com.df4tech.frameai.core.enhance.PreviewCacheKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v1.5.9 regresi bug tool Warna: gambar sesi sebelumnya tampil di sesi
 * baru karena kunci cache pratinjau tidak memuat sesi/URI foto.
 */
class V159Tests {

    private fun key(session: Int, uri: String?) = PreviewCacheKey.build(
        sessionId = session, sourceUri = uri,
        cropLeft = 0.1f, cropTop = 0.05f, cropWidth = 0.8f, cropHeight = 0.9f,
        presetName = "NATURAL", colorModeAi = false,
        intensityBucket = 14,
        aiExposureBucket = 0, aiColorBucket = 0, aiContrastBucket = 0,
        detailBucket = 11, previewWidth = 1200)

    @Test fun sameSessionSameParamsStableKey() {
        // Pindah tool dalam sesi sama: cache tetap kena, tanpa hitung ulang.
        assertEquals(key(7, "content://foto/A"), key(7, "content://foto/A"))
    }

    @Test fun newSessionDifferentKeyEvenSameCropAndPreset() {
        // Persis skenario bug: crop/preset/parameter identik, foto baru.
        assertNotEquals(key(7, "content://foto/A"), key(8, "content://foto/B"))
    }

    @Test fun sameUriReopenedStillNewSessionKey() {
        // Foto yang sama dibuka lagi sebagai sesi baru tidak mewarisi
        // bitmap hasil edit sesi sebelumnya.
        assertNotEquals(key(7, "content://foto/A"), key(8, "content://foto/A"))
    }

    @Test fun warnaCacheDoesNotLeakAcrossSessions() {
        // Simulasi cache pratinjau Warna: sesi A menyimpan hasil foto A,
        // sesi B (foto B, parameter sama) tidak boleh mengambilnya.
        val cache = mutableMapOf<String, String>()
        cache[key(1, "content://foto/A")] = "bitmap-foto-A"
        assertNull(cache[key(2, "content://foto/B")])
        // Dalam sesi B sendiri hasil barunya tersimpan dan terbaca.
        cache[key(2, "content://foto/B")] = "bitmap-foto-B"
        assertEquals("bitmap-foto-B", cache[key(2, "content://foto/B")])
        assertEquals("bitmap-foto-A", cache[key(1, "content://foto/A")])
    }
}

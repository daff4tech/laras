package com.df4tech.frameai

import com.df4tech.frameai.core.advanced.AiMath
import com.df4tech.frameai.core.perf.AbiLogic
import com.df4tech.frameai.core.perf.PerfTier
import com.df4tech.frameai.core.perf.PerformanceLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.17 APK universal armeabi-v7a + arm64-v8a.
 *
 * Keputusan user 2026-12-26: klasifikasi Ringan/Standar/Tinggi
 * tetap adaptif (RAM/core/SoC), tidak dipaksa oleh ABI arm32;
 * model AI berat opsional, hanya terpasang bila pengguna memilih
 * mengunduhnya (katalog ModelManager, tanpa unduhan otomatis).
 */
class V1517Tests {
    private fun gb(v: Double) = (v * 1_073_741_824.0).toLong()

    @Test fun arm32OnlyDeviceIsRecognised() {
        // Contoh perangkat ARM 32-bit (mis. kelas Redmi A1).
        val abis = listOf("armeabi-v7a", "armeabi")
        assertTrue(AbiLogic.isArm32Only(abis))
        assertEquals("armeabi-v7a", AbiLogic.primaryAbi(abis))
        assertEquals("armeabi-v7a · 32-bit", AbiLogic.label(abis, false))
    }

    @Test fun arm64DeviceIsNotArm32Only() {
        val abis = listOf("arm64-v8a", "armeabi-v7a", "armeabi")
        assertFalse(AbiLogic.isArm32Only(abis))
        assertEquals("arm64-v8a · 64-bit", AbiLogic.label(abis, true))
    }

    @Test fun unknownAbiStaysHonest() {
        assertEquals("tidak diketahui", AbiLogic.primaryAbi(emptyList()))
        assertFalse(AbiLogic.isArm32Only(emptyList()))
    }

    @Test fun classificationStaysAdaptiveNotAbiForced() {
        // Perangkat lemah khas arm32 (Helio A22, RAM 2 GB) -> Ringan
        // karena RAM/SoC-nya, bukan karena arsitekturnya.
        assertEquals(PerfTier.RINGAN, PerformanceLogic.detect(
            gb(2.0), 4, true, "MediaTek MT6761 Helio A22").tier)
        // RAM menengah tanpa SoC lemah -> Standar: tidak ada aturan
        // "arm32 pasti Ringan" di klasifikasi.
        assertEquals(PerfTier.STANDAR, PerformanceLogic.detect(
            gb(6.0), 8, false, "unknown").tier)
        // HP utama user tetap Tinggi, angka tidak berubah.
        assertEquals(PerfTier.TINGGI, PerformanceLogic.detect(
            gb(8.0), 8, false, "MediaTek Dimensity 7300 MT6878").tier)
    }

    // ---- Progress AI tidak diam di 0% ----
    @Test fun engineProgressNeverShowsZeroOrHundredEarly() {
        assertEquals(0.05f, AiMath.engineProgress(0f), 0.0001f)
        assertEquals(0.98f, AiMath.engineProgress(1f), 0.0001f)
        assertTrue(AiMath.AI_PREP_LOAD > 0f)
        assertTrue(AiMath.AI_PREP_LOAD < AiMath.AI_PREP_CROP)
        assertTrue(AiMath.AI_PREP_CROP < AiMath.AI_ENGINE_START)
    }

    @Test fun firstTileReportsProgressAtStart() {
        // Tile pertama dari 20: tampil >0 sejak mulai, bukan sesudah selesai.
        assertEquals(0.025f, AiMath.tileStartProgress(0, 20), 0.0001f)
        assertTrue(AiMath.tileStartProgress(0, 1) > 0f)
        assertTrue(AiMath.tileStartProgress(19, 20) < 1f)
        assertEquals(1f, AiMath.tileStartProgress(0, 0), 0.0001f)
    }

    @Test fun displayedProgressIsMonotonic() {
        // Fallback yang mulai di 30% tidak menarik tampilan mundur dari 80%.
        assertEquals(0.8f, AiMath.monotonicProgress(0.8f, 0.3f), 0.0001f)
        assertEquals(0.9f, AiMath.monotonicProgress(0.8f, 0.9f), 0.0001f)
        assertEquals(0.01f, AiMath.monotonicProgress(null, 0.01f), 0.0001f)
    }
}

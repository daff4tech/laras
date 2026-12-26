package com.df4tech.frameai.core.camera

/**
 * v1.5.18 pengerasan startup (keluhan Redmi Note 14 5G: stuck di
 * awal, aplikasi tidak dapat terbuka).
 *
 * Binding kamera bertingkat: FULL memakai semua opsi HAL tambahan
 * (target FPS, EIS/OIS, edge/NR kualitas tinggi) + analisis subjek;
 * SIMPLE melepas opsi HAL tambahan; SAFE hanya preview + jepret
 * tanpa analisis. Kegagalan bind ATAU preview yang tidak mengalir
 * dalam batas watchdog menaikkan tingkat secara otomatis, supaya
 * perangkat dengan HAL bermasalah tetap bisa membuka kamera —
 * bukan layar hitam diam tanpa jalan keluar.
 */
object StartupLogic {
    const val LEVEL_FULL = 0
    const val LEVEL_SIMPLE = 1
    const val LEVEL_SAFE = 2
    const val MAX_LEVEL = LEVEL_SAFE
    /** Preview harus mengalir dalam batas ini atau tingkat naik. */
    const val WATCHDOG_MS = 7_000L

    fun nextLevel(current: Int): Int? =
        if (current < MAX_LEVEL) current + 1 else null

    fun useHalExtras(level: Int): Boolean = level == LEVEL_FULL
    fun useAnalysis(level: Int): Boolean = level < LEVEL_SAFE

    fun levelLabel(level: Int): String = when (level) {
        LEVEL_FULL -> "penuh"
        LEVEL_SIMPLE -> "kompatibel"
        else -> "aman"
    }

    /** Keputusan watchdog: null = tidak ada aksi (sudah mengalir). */
    fun watchdogAction(streaming: Boolean, currentLevel: Int): Int? =
        if (streaming) null else nextLevel(currentLevel)

    /** Android 7.0 = API 24 adalah lantai v1.5.18. */
    const val MIN_SDK = 24
    fun supportsSdk(sdkInt: Int): Boolean = sdkInt >= MIN_SDK
}

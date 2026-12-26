package com.df4tech.frameai.core.perf

/**
 * v1.5.17 APK universal (armeabi-v7a + arm64-v8a).
 *
 * ABI hanya dipakai untuk label diagnostik di Pengaturan, supaya
 * tester arm32 bisa melaporkan arsitektur + profil terdeteksinya.
 * ABI TIDAK ikut menentukan profil performa: klasifikasi
 * Ringan/Standar/Tinggi tetap adaptif dari RAM/core/SoC lewat
 * [PerformanceLogic.detect], dan model AI berat tetap opsional —
 * hanya terpasang bila pengguna memilih mengunduhnya.
 */
object AbiLogic {
    /** ABI utama perangkat, mis. "armeabi-v7a" atau "arm64-v8a". */
    fun primaryAbi(supportedAbis: List<String>): String =
        supportedAbis.firstOrNull { it.isNotBlank() } ?: "tidak diketahui"

    /** True bila perangkat hanya mendukung ARM 32-bit. */
    fun isArm32Only(supportedAbis: List<String>): Boolean =
        supportedAbis.any { it == "armeabi-v7a" || it == "armeabi" } &&
            supportedAbis.none { it == "arm64-v8a" }

    /** Label siap tampil, mis. "armeabi-v7a · 32-bit". */
    fun label(supportedAbis: List<String>, is64BitProcess: Boolean): String =
        "${primaryAbi(supportedAbis)} · ${if (is64BitProcess) "64-bit" else "32-bit"}"
}

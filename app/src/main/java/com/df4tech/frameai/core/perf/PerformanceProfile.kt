package com.df4tech.frameai.core.perf

/** v1.5.10 profil performa adaptif. Semua angka di sini adalah
 *  batas kerja nyata yang dipakai jalur kamera/editor/AI/galeri,
 *  bukan label kosmetik. Profil TINGGI mempertahankan angka
 *  v1.5.9 persis agar perangkat kuat tidak regresi. */
enum class PerfTier { RINGAN, STANDAR, TINGGI }
enum class PerfMode { OTOMATIS, RINGAN, STANDAR }

data class PerformanceProfile(
    val tier: PerfTier,
    val previewWidth: Int, val previewHeight: Int,
    /** 0 = tanpa batas tambahan (perilaku v1.5.9). */
    val previewFpsCap: Int,
    val analysisWidth: Int, val analysisHeight: Int,
    val analysisIntervalMs: Long,
    val sensorIntervalMs: Long,
    /** Throttle evaluasi Adaptif dari CaptureResult/sensor cahaya. */
    val exposureSampleIntervalMs: Long,
    /** Langkah sampel luminansi bidang Y analisis. */
    val lumaSampleStep: Int,
    val previewStabilizeAllowed: Boolean,
    val editorSourceMaxDim: Int,
    val editorPreviewMaxDim: Int,
    val editorPreviewCacheEntries: Int,
    val fullResMaxDim: Int,
    val adaptiveMaxFrames: Int,
    val thumbPx: Int,
    val galleryPreviewMaxDim: Int,
    val galleryCacheMaxKb: Int,
    val reduceAnimations: Boolean,
    val aiThreads: Int,
    val aiTile: Int, val aiTileOverlap: Int,
    val aiWorkMaxLong: Int,
    val upscaleTile: Int, val upscaleOverlap: Int,
    val upscaleMaxInput: Int,
) {
    val label: String get() = when (tier) {
        PerfTier.RINGAN -> "Ringan"; PerfTier.STANDAR -> "Standar"; PerfTier.TINGGI -> "Tinggi"
    }
    companion object {
        val RINGAN = PerformanceProfile(
            PerfTier.RINGAN, 960, 540, 30, 480, 360, 700, 80, 500, 32, false,
            1200, 800, 6, 4000, 3, 256, 1280, 24 * 1024, true,
            2, 384, 48, 1280, 128, 12, 640)
        val STANDAR = PerformanceProfile(
            PerfTier.STANDAR, 1600, 900, 45, 640, 480, 300, 50, 250, 16, true,
            1400, 1000, 8, 5000, 5, 320, 1536, 40 * 1024, false,
            3, 448, 56, 1600, 160, 14, 768)
        // Angka v1.5.9 persis.
        val TINGGI = PerformanceProfile(
            PerfTier.TINGGI, 1920, 1080, 0, 640, 480, 200, 33, 100, 16, true,
            1600, 1200, 12, 6000, 7, 384, 2048, 64 * 1024, false,
            4, 512, 64, 2048, 192, 16, 896)
        fun of(tier: PerfTier) = when (tier) {
            PerfTier.RINGAN -> RINGAN; PerfTier.STANDAR -> STANDAR; PerfTier.TINGGI -> TINGGI
        }
    }
}

object PerformanceLogic {
    /** Kelas perangkat dari RAM total + core + petunjuk SoC.
     *  Helio G35 (mt6765, RAM 4 GB) -> RINGAN; Dimensity 7300
     *  RAM 8 GB -> TINGGI. RAM adalah sinyal utama karena tekanan
     *  bitmap/model; SoC lemah yang dikenal menurunkan satu kelas. */
    fun detect(totalRamBytes: Long, cores: Int, lowRamDevice: Boolean,
               socHint: String): PerformanceProfile {
        val hint = socHint.lowercase()
        val weakSoc = listOf("mt6765", "mt6762", "mt6761", "helio g35",
            "helio g25", "helio a22", "helio p22", "sm4250", "snapdragon 460",
            "unisoc sc9863", "sc9863").any { hint.contains(it) }
        val ramGb = totalRamBytes.toDouble() / 1_073_741_824.0
        val tier = when {
            lowRamDevice || ramGb <= 4.6 || weakSoc && ramGb <= 6.6 -> PerfTier.RINGAN
            ramGb >= 7.0 && cores >= 6 && !weakSoc -> PerfTier.TINGGI
            ramGb >= 7.0 && !weakSoc -> PerfTier.TINGGI
            else -> PerfTier.STANDAR
        }
        return PerformanceProfile.of(tier)
    }

    fun resolve(mode: PerfMode, detected: PerformanceProfile): PerformanceProfile =
        when (mode) {
            PerfMode.OTOMATIS -> detected
            PerfMode.RINGAN -> PerformanceProfile.RINGAN
            // Manual Standar tidak pernah menaikkan perangkat lemah
            // di atas hasil deteksi bila deteksi Ringan? Pilihan user
            // dihormati: Standar berarti Standar.
            PerfMode.STANDAR -> PerformanceProfile.STANDAR
        }

    fun parseMode(raw: String?): PerfMode =
        PerfMode.entries.firstOrNull { it.name == raw } ?: PerfMode.OTOMATIS

    /** Rentang FPS HAL yang dibatasi cap profil; lantai tetap <=30
     *  bila tersedia agar AE bebas turun di cahaya rendah. */
    fun pickFpsRange(ranges: List<Pair<Int, Int>>?, cap: Int): Pair<Int, Int>? {
        if (ranges.isNullOrEmpty()) return null
        if (cap <= 0) {
            ranges.filter { it.second >= 60 && it.first <= 30 }
                .minByOrNull { it.first }?.let { return it }
            ranges.filter { it.second >= 30 }
                .minWithOrNull(compareBy({ -it.second }, { it.first }))
                ?.let { return it }
            return ranges.maxByOrNull { it.second }
        }
        val within = ranges.filter { it.first <= cap }
        if (within.isEmpty()) return ranges.minByOrNull { it.first }
        // Utamakan upper tepat di cap, lalu upper tertinggi <= cap,
        // lantai terendah. Rentang yang melampaui cap dijepit ke cap
        // hanya bila lantainya <= cap (AE tetap bisa turun).
        val exact = within.filter { it.second == cap }.minByOrNull { it.first }
        if (exact != null) return exact
        val below = within.filter { it.second < cap }
            .minWithOrNull(compareBy({ -it.second }, { it.first }))
        if (below != null && below.second >= 24) return below
        val above = within.filter { it.second > cap }.minByOrNull { it.first }
        if (above != null) return above.first.coerceAtMost(30) to cap
        return below ?: within.minByOrNull { it.first }
    }
}

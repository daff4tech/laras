package com.df4tech.frameai.core.camera

import kotlin.math.log2

/**
 * v1.5.6 mode Adaptif cahaya-rendah (murni, teruji JVM).
 *
 * Bukan mode Malam manual: deteksi otomatis dari sinyal nyata yang
 * tersedia — luminansi frame analisis (selalu ada), ISO + waktu
 * eksposur CaptureResult (bila HAL memberi), sensor cahaya (bila
 * ada). Semua opsional selain luminansi; tidak bergantung satu
 * sinyal rapuh. Hysteresis + jeda stabil mencegah kedip perbatasan.
 */
object LowLightLogic {
    const val ENTER_SCORE = 0.55f
    const val EXIT_SCORE = 0.38f
    const val ENTER_HOLD_MS = 600L
    const val EXIT_HOLD_MS = 800L

    data class Sample(
        val atMs: Long,
        val luma: Float? = null,          // 0..1 rerata frame analisis
        val iso: Int? = null,
        val exposureMs: Float? = null,
        val lux: Float? = null,
    )

    /**
     * Skor gelap 0..1 dari sinyal yang tersedia (rerata berbobot).
     * Luminansi bobot terbesar karena selalu ada; ISO/eksposur/lux
     * menguatkan/menolak. Tanpa sinyal sama sekali -> 0.
     */
    fun darknessScore(s: Sample): Float {
        var sum = 0f; var weight = 0f
        s.luma?.let {
            // luma 0,28+ terang; 0,05 sangat gelap.
            sum += ((0.28f - it) / 0.23f).coerceIn(0f, 1f) * 3f; weight += 3f
        }
        s.iso?.takeIf { it > 0 }?.let {
            // ISO 128 -> 0, 4096 -> 1 (skala log).
            sum += ((log2(it.toFloat()) - 7f) / 5f).coerceIn(0f, 1f) * 2f
            weight += 2f
        }
        s.exposureMs?.takeIf { it > 0f }?.let {
            // 8ms (1/125) -> 0, 66ms (1/15) -> 1.
            sum += ((log2(it) - 3f) / 3.05f).coerceIn(0f, 1f) * 2f
            weight += 2f
        }
        s.lux?.let {
            // 50 lux remang kantor -> 0, gelap -> 1.
            sum += ((50f - it) / 50f).coerceIn(0f, 1f) * 1.5f; weight += 1.5f
        }
        return if (weight <= 0f) 0f else (sum / weight).coerceIn(0f, 1f)
    }

    /** Jumlah frame tumpuk dari skor gelap: makin gelap makin banyak. */
    fun frameCount(score: Float): Int = when {
        score < ENTER_SCORE -> 1
        score < 0.68f -> 3
        score < 0.82f -> 5
        else -> 7
    }

    /**
     * Mesin state hysteresis: masuk hanya bila skor >= ENTER selama
     * ENTER_HOLD_MS terus-menerus, keluar hanya bila skor <= EXIT
     * selama EXIT_HOLD_MS. Di zona tengah state dipertahankan.
     */
    class StateMachine {
        var active: Boolean = false; private set
        var score: Float = 0f; private set
        private var candidateSinceMs: Long? = null

        fun reset() { active = false; score = 0f; candidateSinceMs = null }

        /** Kembalikan state aktif sesudah sampel ini. */
        fun onSample(s: Sample): Boolean {
            score = darknessScore(s)
            val wantChange = if (!active) score >= ENTER_SCORE
                else score <= EXIT_SCORE
            if (!wantChange) {
                candidateSinceMs = null
                return active
            }
            val since = candidateSinceMs
            if (since == null) {
                candidateSinceMs = s.atMs
                return active
            }
            val hold = if (!active) ENTER_HOLD_MS else EXIT_HOLD_MS
            if (s.atMs - since >= hold) {
                active = !active
                candidateSinceMs = null
            }
            return active
        }
    }
}

/**
 * Penumpukan frame murni (bidang float): rata-rata berbobot menekan
 * noise acak ~1/N variansi tanpa mengaburkan pola yang selaras.
 * Penyelarasan geser integer dicari di bidang kecil; geser terlalu
 * besar = goyang, frame ditolak (fallback jepret tunggal).
 */
object StackMath {
    const val MAX_SHIFT_PX = 12

    /** Rata-rata berbobot bidang-bidang sama ukuran. */
    fun weightedAverage(planes: List<FloatArray>, weights: List<Float>): FloatArray {
        require(planes.isNotEmpty() && planes.size == weights.size)
        val n = planes[0].size
        val out = FloatArray(n)
        var totalW = 0f
        for (k in planes.indices) {
            require(planes[k].size == n)
            val wgt = weights[k].coerceAtLeast(0f)
            totalW += wgt
            for (i in 0 until n) out[i] += planes[k][i] * wgt
        }
        if (totalW > 0f) for (i in 0 until n) out[i] /= totalW
        return out
    }

    fun variance(plane: FloatArray): Double {
        if (plane.isEmpty()) return 0.0
        val mean = plane.average()
        var s = 0.0
        for (v in plane) { val d = v - mean; s += d * d }
        return s / plane.size
    }

    /**
     * Cari geser integer (dx,dy) yang meminimalkan beda mutlak
     * terhadap referensi, dalam ±[maxShift]. Kembalikan null bila
     * geser terbaik di tepi rentang (goyang melebihi kemampuan).
     */
    fun estimateShift(ref: FloatArray, img: FloatArray, w: Int, h: Int,
                      maxShift: Int = MAX_SHIFT_PX): Pair<Int, Int>? {
        require(ref.size == w * h && img.size == w * h)
        var best: Pair<Int, Int>? = null
        var bestCost = Double.MAX_VALUE
        var zeroCost = Double.MAX_VALUE
        val margin = maxShift + 1
        if (w <= 2 * margin || h <= 2 * margin) return null
        for (dy in -maxShift..maxShift) {
            for (dx in -maxShift..maxShift) {
                var cost = 0.0; var count = 0
                var y = margin
                while (y < h - margin) {
                    var x = margin
                    while (x < w - margin) {
                        cost += kotlin.math.abs(
                            ref[y * w + x] - img[(y + dy) * w + (x + dx)])
                        count++; x += 2
                    }
                    y += 2
                }
                val mean = cost / count.coerceAtLeast(1)
                if (dx == 0 && dy == 0) zeroCost = mean
                if (mean < bestCost) { bestCost = mean; best = dx to dy }
            }
        }
        val b = best ?: return null
        if (kotlin.math.abs(b.first) >= maxShift ||
            kotlin.math.abs(b.second) >= maxShift) return null
        // Keyakinan: beda rerata terbaik harus jauh di bawah sebaran
        // bidang; goyang besar menghasilkan cocok semu berbiaya
        // tinggi dan harus ditolak (fallback jepret tunggal).
        val std = kotlin.math.sqrt(variance(ref))
        if (bestCost > maxOf(14.0, 0.35 * std)) return null
        // Geser bukan nol harus jauh lebih baik dari tanpa geser;
        // cocok semu goyang besar hanya sedikit lebih baik.
        if (b.first != 0 || b.second != 0) {
            if (bestCost > 0.55 * zeroCost) return null
        }
        return b
    }
}

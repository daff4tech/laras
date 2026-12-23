package com.df4tech.frameai.core.enhance

import kotlin.math.abs

/**
 * v1.5.6 penajaman detail adaptif (murni, teruji JVM).
 *
 * Unsharp lama (sigma 2,2, amount sampai 0,85) mengangkat halo lebar
 * tapi lemah di tekstur halus, sementara bilateral denoise kuat
 * menghaluskan tekstur — hasil kalah detail dari kamera bawaan.
 * Di sini detail frekuensi tinggi (radius ~1px) diangkat dengan:
 * - gerbang noise: detail sangat kecil (noise datar) tidak diangkat,
 * - pelindung bayangan/highlight: area nyaris hitam/putih diredam,
 * - batas kontribusi: tepi kontras tinggi tidak berhalo berlebih.
 * Warna tidak diubah: yang diskala hanya komponen detail luminansi
 * (di mesin OpenCV mask yang sama diterapkan ke semua kanal).
 */
object DetailMath {
    /** Di bawah ini detail dianggap noise datar (skala 0..255). */
    const val NOISE_FLOOR = 3.5f
    /** Detail penuh diangkat mulai magnitudo ini. */
    const val DETAIL_FULL = 22f
    /** Batas kontribusi detail per piksel (anti-halo). */
    const val MAX_CONTRIBUTION = 30f

    /** Faktor gerbang 0..1 untuk satu piksel. */
    fun gate(detailMagnitude: Float, luma: Float): Float {
        val mag = abs(detailMagnitude)
        val noiseGate = ((mag - NOISE_FLOOR) /
            (DETAIL_FULL - NOISE_FLOOR)).coerceIn(0f, 1f)
        // Bayangan dalam: noise dominan, jangan diangkat.
        val shadow = ((luma - 18f) / 42f).coerceIn(0f, 1f)
        // Highlight nyaris jebol: cegah halo putih.
        val highlight = ((252f - luma) / 28f).coerceIn(0f, 1f)
        return noiseGate * shadow * highlight
    }

    /** Kontribusi detail akhir untuk satu piksel. */
    fun contribution(detail: Float, luma: Float, amount: Float): Float {
        val a = amount.coerceIn(0f, 1f)
        if (a <= 0f) return 0f
        val raw = detail * (1.6f * a) * gate(detail, luma)
        return raw.coerceIn(-MAX_CONTRIBUTION, MAX_CONTRIBUTION)
    }

    /**
     * Terapkan ke bidang luminansi 0..255 (baris-mayor). Blur kotak
     * 3x3 terpisah sebagai pendekatan Gaussian radius ~1px.
     */
    fun enhancePlane(src: FloatArray, w: Int, h: Int, amount: Float): FloatArray {
        require(src.size == w * h)
        if (amount <= 0f) return src.copyOf()
        val blur = boxBlur3(src, w, h)
        val out = FloatArray(src.size)
        for (i in src.indices) {
            val detail = src[i] - blur[i]
            out[i] = (src[i] + contribution(detail, src[i], amount))
                .coerceIn(0f, 255f)
        }
        return out
    }

    fun boxBlur3(src: FloatArray, w: Int, h: Int): FloatArray {
        val tmp = FloatArray(src.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val xm = if (x > 0) x - 1 else x
                val xp = if (x < w - 1) x + 1 else x
                tmp[y * w + x] = (src[y * w + xm] + 2f * src[y * w + x] +
                    src[y * w + xp]) / 4f
            }
        }
        val out = FloatArray(src.size)
        for (y in 0 until h) {
            val ym = if (y > 0) y - 1 else y
            val yp = if (y < h - 1) y + 1 else y
            for (x in 0 until w) {
                out[y * w + x] = (tmp[ym * w + x] + 2f * tmp[y * w + x] +
                    tmp[yp * w + x]) / 4f
            }
        }
        return out
    }

    /** Energi frekuensi tinggi rata-rata (bukti ketajaman sintetis). */
    fun highFrequencyEnergy(plane: FloatArray, w: Int, h: Int): Double {
        val blur = boxBlur3(plane, w, h)
        var sum = 0.0
        for (i in plane.indices) {
            val d = (plane[i] - blur[i]).toDouble()
            sum += d * d
        }
        return sum / plane.size.coerceAtLeast(1)
    }
}

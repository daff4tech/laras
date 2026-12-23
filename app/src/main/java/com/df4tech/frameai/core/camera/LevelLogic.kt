package com.df4tech.frameai.core.camera

import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/**
 * v1.5.8 horizon assist + water level + stabilisasi pratinjau.
 *
 * Semua matematika murni (tanpa Android) agar teruji JVM.
 *
 * Konvensi vektor "atas" (arah berlawanan gravitasi) dalam koordinat
 * perangkat potret: x ke kanan layar, y ke atas layar, z keluar layar.
 * Perangkat tegak sempurna -> (0, 1, 0).
 * - roll  = kemiringan kiri-kanan terhadap horizon (derajat).
 *   Positif = tepi kanan layar lebih rendah (perangkat miring searah
 *   jarum jam dilihat dari belakang kamera).
 * - pitch = kemiringan depan-belakang dari posisi tegak (derajat).
 *   Positif = bagian atas perangkat condong menjauhi pengguna
 *   (kamera menunduk ke bawah).
 */
object LevelLogic {
    /** Toleransi "level" horizon assist (derajat). */
    const val LEVEL_TOLERANCE_DEG = 1.0f

    /** Rentang pitch penuh gelembung water level (derajat). */
    const val BUBBLE_RANGE_DEG = 15.0f

    data class Level(val rollDeg: Float, val pitchDeg: Float) {
        val isLevel: Boolean get() = kotlin.math.abs(rollDeg) <= LEVEL_TOLERANCE_DEG
    }

    /**
     * Roll/pitch dari vektor atas perangkat. Vektor tidak harus
     * ternormalisasi. Vektor nol/degenerat -> level netral (0,0),
     * tidak pernah NaN: sensor aneh tidak boleh mengacaukan UI.
     */
    fun fromUpVector(ux: Float, uy: Float, uz: Float): Level {
        val len = hypot(hypot(ux, uy), uz)
        if (len < 1e-6f || !len.isFinite()) return Level(0f, 0f)
        val x = ux / len; val y = uy / len; val z = uz / len
        // Miring searah jarum jam: atas dunia bergeser ke kiri layar
        // (x negatif) -> roll positif.
        val roll = Math.toDegrees(atan2(-x.toDouble(), y.toDouble())).toFloat()
        // Atas perangkat condong menjauh: atas dunia bergeser keluar
        // layar (z positif) -> pitch positif (kamera menunduk).
        val pitch = Math.toDegrees(
            atan2(z.toDouble(), hypot(x.toDouble(), y.toDouble()))).toFloat()
        return Level(sanitize(roll), sanitize(pitch))
    }

    private fun sanitize(v: Float): Float =
        if (v.isFinite()) v.coerceIn(-180f, 180f) else 0f

    /** Sudut garis horizon di layar: berlawanan arah miring perangkat. */
    fun horizonLineAngleDeg(rollDeg: Float): Float = -sanitize(rollDeg)

    /**
     * Posisi gelembung water level vertikal: -1 (dasar tabung) .. +1
     * (puncak tabung). Gelembung naik ke sisi yang lebih tinggi:
     * kamera menunduk (pitch positif) -> gelembung bergerak turun
     * relatif tabung, sama seperti level fisik.
     */
    fun bubbleOffset(pitchDeg: Float): Float =
        (-sanitize(pitchDeg) / BUBBLE_RANGE_DEG).coerceIn(-1f, 1f)

    /** Isi cairan tabung dari posisi gelembung: 0..1. */
    fun tubeFill(pitchDeg: Float): Float = (bubbleOffset(pitchDeg) + 1f) / 2f
}

/**
 * Stabilisasi elektronik PRATINJAU saja: meredam getaran kecil
 * viewfinder dengan kompensasi translasi/rotasi terbatas di dalam
 * margin crop [SCALE]. Ini BUKAN stabilisasi hasil foto — jepretan
 * tetap jalur Adaptif/detail v1.5.6, dan kompensasi hanya mengikuti
 * selisih terhadap baseline lambat (niat pengguna menggeser framing
 * tetap diikuti baseline, jadi komposisi yang terlihat tetap
 * mewakili hasil).
 */
class PreviewStabilizer {
    companion object {
        /** Margin crop pratinjau: ruang gerak kompensasi. */
        const val SCALE = 1.06f
        /** Batas translasi kompensasi (fraksi lebar/tinggi layar). */
        const val MAX_SHIFT = 0.02f
        /** Batas rotasi kompensasi (derajat). */
        const val MAX_ROTATION_DEG = 1.2f
        /** Redaman: hanya sebagian getaran yang dikompensasi. */
        const val DAMPING = 0.65f
        /** Konstanta waktu baseline lambat (detik). */
        const val BASELINE_TAU_S = 1.2f
        /** Konstanta waktu spring kompensasi (detik). */
        const val SPRING_TAU_S = 0.09f
    }

    data class Compensation(
        val shiftX: Float = 0f,   // fraksi lebar layar
        val shiftY: Float = 0f,   // fraksi tinggi layar
        val rotationDeg: Float = 0f,
        val scale: Float = SCALE,
    )

    private var baseRoll: Float? = null
    private var basePitch: Float? = null
    private var current = Compensation()

    fun reset() {
        baseRoll = null; basePitch = null; current = Compensation()
    }

    /**
     * Satu langkah stabilisasi. [dtSeconds] dijepit agar jeda sensor
     * panjang tidak melompatkan kompensasi.
     */
    fun update(level: LevelLogic.Level, dtSeconds: Float): Compensation {
        val dt = dtSeconds.coerceIn(0.001f, 0.25f)
        val br = baseRoll; val bp = basePitch
        if (br == null || bp == null) {
            baseRoll = level.rollDeg; basePitch = level.pitchDeg
            return current
        }
        // Baseline mengikuti niat pengguna secara lambat.
        val baseAlpha = 1f - exp(-dt / BASELINE_TAU_S)
        val newBaseRoll = br + (level.rollDeg - br) * baseAlpha
        val newBasePitch = bp + (level.pitchDeg - bp) * baseAlpha
        baseRoll = newBaseRoll; basePitch = newBasePitch

        val dRoll = level.rollDeg - newBaseRoll
        val dPitch = level.pitchDeg - newBasePitch
        // Target kompensasi berlawanan getaran, teredam dan terbatas.
        val target = Compensation(
            shiftX = (-dRoll * 0.004f * DAMPING).coerceIn(-MAX_SHIFT, MAX_SHIFT),
            shiftY = (dPitch * 0.004f * DAMPING).coerceIn(-MAX_SHIFT, MAX_SHIFT),
            rotationDeg = (-dRoll * DAMPING).coerceIn(-MAX_ROTATION_DEG, MAX_ROTATION_DEG),
        )
        // Spring eksponensial: mulus, tidak pernah overshoot liar.
        val springAlpha = 1f - exp(-dt / SPRING_TAU_S)
        current = Compensation(
            shiftX = current.shiftX + (target.shiftX - current.shiftX) * springAlpha,
            shiftY = current.shiftY + (target.shiftY - current.shiftY) * springAlpha,
            rotationDeg = current.rotationDeg +
                (target.rotationDeg - current.rotationDeg) * springAlpha,
        )
        return current
    }
}

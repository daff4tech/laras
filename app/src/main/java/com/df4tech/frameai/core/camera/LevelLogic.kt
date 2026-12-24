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
 *
 * v1.5.14 ditulis ulang atas laporan user "kamera terasa bergetar
 * sekali dan tidak stabil". Akar penyebab dari kode v1.5.8:
 * kompensasi menggerakkan SurfaceView preview mengikuti noise
 * sensor mentah — gain 0,65, rotasi sampai 1,2 derajat, spring
 * tau 0,09 detik, smoothing per-event (bukan per-waktu), tanpa
 * deadband, state transform ditulis tiap ~33 ms. Getaran tangan
 * frekuensi tinggi + noise rotation-vector diterjemahkan jadi
 * gerakan layar tambahan yang fasenya terlambat dari gerakan
 * preview asli, sehingga terasa bergetar, bukan stabil.
 *
 * Perbaikan berlapis, prinsipnya kompensasi hanya boleh
 * MENGURANGI gerakan, tidak pernah menambah:
 * 1. Low-pass input berbasis waktu (tau 0,22 dtk): noise dan
 *    tremor >~1 Hz tidak pernah mencapai target kompensasi.
 * 2. Deadband 0,18 derajat: goyangan mikro diabaikan total.
 * 3. Gain kecil 0,38, batas rotasi 0,55 derajat, translasi
 *    0,9% layar.
 * 4. Spring eksponensial tau 0,20 dtk (teredam kritis, tanpa
 *    overshoot/osilasi) + batas kecepatan kompensasi.
 * 5. Adaptif anti-getaran: energi frekuensi tinggi input diukur;
 *    bila input sendiri bergetar keras, gain memudar mendekati
 *    nol — kompensasi display dimatikan lembut daripada ikut
 *    bergetar. Preview kembali alami seperti kamera bawaan.
 */
class PreviewStabilizer {
    companion object {
        /** Margin crop pratinjau: ruang gerak kompensasi. */
        const val SCALE = 1.06f
        /** Batas translasi kompensasi (fraksi lebar/tinggi layar). */
        const val MAX_SHIFT = 0.009f
        /** Batas rotasi kompensasi (derajat). */
        const val MAX_ROTATION_DEG = 0.55f
        /** Redaman: hanya sebagian kecil getaran dikompensasi. */
        const val DAMPING = 0.38f
        /** Konstanta waktu low-pass input sensor (detik). */
        const val INPUT_TAU_S = 0.22f
        /** Konstanta waktu baseline lambat (detik). */
        const val BASELINE_TAU_S = 1.6f
        /** Konstanta waktu spring kompensasi (detik), teredam
         *  kritis: respons langkah monoton, tanpa overshoot. */
        const val SPRING_TAU_S = 0.20f
        /** Goyangan di bawah ini (derajat) diabaikan total. */
        const val DEADBAND_DEG = 0.18f
        /** Batas kecepatan rotasi kompensasi (derajat/detik). */
        const val MAX_ROTATION_SPEED = 1.2f
        /** Batas kecepatan translasi kompensasi (fraksi/detik). */
        const val MAX_SHIFT_SPEED = 0.012f
        /** Energi getaran input (derajat/sampel) mulai memudarkan
         *  gain; di atas [JITTER_FULL_DEG] gain tinggal minimum. */
        const val JITTER_START_DEG = 0.25f
        const val JITTER_FULL_DEG = 1.0f
        const val MIN_ADAPTIVE_GAIN = 0.1f

        /** Deadband simetris: kelebihan di atas ambang saja. */
        fun deadband(valueDeg: Float, bandDeg: Float = DEADBAND_DEG): Float =
            when {
                valueDeg > bandDeg -> valueDeg - bandDeg
                valueDeg < -bandDeg -> valueDeg + bandDeg
                else -> 0f
            }

        /** Gain adaptif dari energi getaran frekuensi tinggi. */
        fun adaptiveGain(jitterEnergyDeg: Float): Float {
            if (jitterEnergyDeg <= JITTER_START_DEG) return 1f
            val f = (jitterEnergyDeg - JITTER_START_DEG) /
                (JITTER_FULL_DEG - JITTER_START_DEG)
            return (1f - f.coerceIn(0f, 1f) * (1f - MIN_ADAPTIVE_GAIN))
                .coerceIn(MIN_ADAPTIVE_GAIN, 1f)
        }
    }

    data class Compensation(
        val shiftX: Float = 0f,   // fraksi lebar layar
        val shiftY: Float = 0f,   // fraksi tinggi layar
        val rotationDeg: Float = 0f,
        val scale: Float = SCALE,
    )

    private var filteredRoll: Float? = null
    private var filteredPitch: Float? = null
    private var baseRoll: Float? = null
    private var basePitch: Float? = null
    private var prevRawRoll: Float? = null
    private var prevRawPitch: Float? = null
    private var jitterEnergy = 0f
    private var gain = 1f
    private var current = Compensation()

    /** Gain adaptif saat ini (1 = penuh, mendekati 0 = kompensasi
     *  dimatikan lembut karena input bergetar). Untuk tes/UI jujur. */
    val currentGain: Float get() = gain

    fun reset() {
        filteredRoll = null; filteredPitch = null
        baseRoll = null; basePitch = null
        prevRawRoll = null; prevRawPitch = null
        jitterEnergy = 0f; gain = 1f
        current = Compensation()
    }

    /**
     * Satu langkah stabilisasi. [dtSeconds] dijepit agar jeda sensor
     * panjang tidak melompatkan kompensasi.
     */
    fun update(level: LevelLogic.Level, dtSeconds: Float): Compensation {
        val dt = dtSeconds.coerceIn(0.001f, 0.25f)
        val fr = filteredRoll; val fp = filteredPitch
        if (fr == null || fp == null) {
            filteredRoll = level.rollDeg; filteredPitch = level.pitchDeg
            baseRoll = level.rollDeg; basePitch = level.pitchDeg
            prevRawRoll = level.rollDeg; prevRawPitch = level.pitchDeg
            return current
        }
        // Energi getaran frekuensi tinggi dari delta mentah antar
        // sampel; EMA lambat agar satu lonjakan tidak mematikan
        // kompensasi, getaran berkelanjutan yang memudarkannya.
        val rawDelta = kotlin.math.abs(level.rollDeg - (prevRawRoll ?: level.rollDeg)) +
            kotlin.math.abs(level.pitchDeg - (prevRawPitch ?: level.pitchDeg))
        prevRawRoll = level.rollDeg; prevRawPitch = level.pitchDeg
        val jitterAlpha = 1f - exp(-dt / 0.8f)
        jitterEnergy += (rawDelta - jitterEnergy) * jitterAlpha
        val gainTarget = adaptiveGain(jitterEnergy)
        val gainAlpha = 1f - exp(-dt / 0.5f)
        gain += (gainTarget - gain) * gainAlpha

        // Low-pass input berbasis waktu: noise/tremor tidak lolos.
        val inputAlpha = 1f - exp(-dt / INPUT_TAU_S)
        val newFilteredRoll = fr + (level.rollDeg - fr) * inputAlpha
        val newFilteredPitch = fp + (level.pitchDeg - fp) * inputAlpha
        filteredRoll = newFilteredRoll; filteredPitch = newFilteredPitch

        // Baseline mengikuti niat pengguna secara lambat.
        val br = baseRoll ?: newFilteredRoll
        val bp = basePitch ?: newFilteredPitch
        val baseAlpha = 1f - exp(-dt / BASELINE_TAU_S)
        val newBaseRoll = br + (newFilteredRoll - br) * baseAlpha
        val newBasePitch = bp + (newFilteredPitch - bp) * baseAlpha
        baseRoll = newBaseRoll; basePitch = newBasePitch

        val dRoll = deadband(newFilteredRoll - newBaseRoll)
        val dPitch = deadband(newFilteredPitch - newBasePitch)
        val g = DAMPING * gain
        val target = Compensation(
            shiftX = (-dRoll * 0.0022f * g).coerceIn(-MAX_SHIFT, MAX_SHIFT),
            shiftY = (dPitch * 0.0022f * g).coerceIn(-MAX_SHIFT, MAX_SHIFT),
            rotationDeg = (-dRoll * g).coerceIn(-MAX_ROTATION_DEG, MAX_ROTATION_DEG),
        )
        // Spring eksponensial teredam kritis + batas kecepatan:
        // kompensasi tidak pernah melompat atau berosilasi.
        val springAlpha = 1f - exp(-dt / SPRING_TAU_S)
        fun approach(cur: Float, tgt: Float, maxSpeed: Float): Float {
            val step = (tgt - cur) * springAlpha
            val limit = maxSpeed * dt
            return cur + step.coerceIn(-limit, limit)
        }
        current = Compensation(
            shiftX = approach(current.shiftX, target.shiftX, MAX_SHIFT_SPEED),
            shiftY = approach(current.shiftY, target.shiftY, MAX_SHIFT_SPEED),
            rotationDeg = approach(current.rotationDeg, target.rotationDeg,
                MAX_ROTATION_SPEED),
        )
        return current
    }
}

/**
 * v1.5.14 pilihan mode stabilisasi HAL (OIS/EIS) yang jujur:
 * hanya mode yang dinyatakan karakteristik kamera yang
 * diaktifkan. Nilai konstanta Camera2: *_MODE_ON = 1,
 * *_MODE_OFF = 0 untuk CONTROL_VIDEO_STABILIZATION_MODE dan
 * LENS_OPTICAL_STABILIZATION_MODE.
 */
object HalStabilizationLogic {
    const val MODE_ON = 1

    data class Modes(val videoStabilization: Boolean,
                     val opticalStabilization: Boolean)

    fun pick(videoModes: List<Int>?, opticalModes: List<Int>?): Modes =
        Modes(
            videoStabilization = videoModes?.contains(MODE_ON) == true,
            opticalStabilization = opticalModes?.contains(MODE_ON) == true,
        )
}

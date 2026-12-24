package com.df4tech.frameai.core.camera

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * v1.5.12 logika murni zoom + kunci AF/AE + kompensasi EV
 * (teruji JVM, tanpa Android).
 *
 * Zoom dipetakan logaritmik: jarak geser yang sama = rasio zoom
 * yang sama, jadi 1x->2x terasa sama jauhnya dengan 5x->10x dan
 * slider tidak melompat di ujung atas.
 */
object ZoomLogic {
    /** Batas atas produk; perangkat boleh lebih kecil (jujur). */
    const val PRODUCT_MAX_ZOOM = 10f
    const val MIN_ZOOM = 1f

    /** Maks zoom efektif: min(10x, maks perangkat), minimal 1x. */
    fun effectiveMax(deviceMax: Float): Float =
        deviceMax.coerceIn(MIN_ZOOM, PRODUCT_MAX_ZOOM)

    fun clampZoom(zoom: Float, deviceMax: Float): Float =
        zoom.coerceIn(MIN_ZOOM, effectiveMax(deviceMax))

    /** Fraksi slider 0..1 -> zoom (logaritmik). */
    fun fractionToZoom(fraction: Float, deviceMax: Float): Float {
        val max = effectiveMax(deviceMax)
        if (max <= MIN_ZOOM) return MIN_ZOOM
        val f = fraction.coerceIn(0f, 1f)
        return exp(ln(MIN_ZOOM) + f * (ln(max) - ln(MIN_ZOOM)))
            .coerceIn(MIN_ZOOM, max)
    }

    /** Zoom -> fraksi slider 0..1 (kebalikan persis di atas). */
    fun zoomToFraction(zoom: Float, deviceMax: Float): Float {
        val max = effectiveMax(deviceMax)
        if (max <= MIN_ZOOM) return 0f
        val z = clampZoom(zoom, deviceMax)
        return ((ln(z) - ln(MIN_ZOOM)) / (ln(max) - ln(MIN_ZOOM)))
            .coerceIn(0f, 1f)
    }

    /** Tanda slider yang masuk akal untuk maks perangkat ini. */
    fun marks(deviceMax: Float): List<Float> {
        val max = effectiveMax(deviceMax)
        return listOf(1f, 2f, 5f, 10f).filter { it <= max + 0.001f }
            .ifEmpty { listOf(1f) }
    }

    /**
     * Satu langkah penghalusan zoom menuju target (ruang log):
     * gerak cepat di awal, melunak mendekati target, tidak pernah
     * melewati target (tanpa overshoot yang mengagetkan framing).
     */
    fun smoothStep(current: Float, target: Float, deviceMax: Float,
                   alpha: Float = 0.35f): Float {
        val cur = clampZoom(current, deviceMax)
        val tgt = clampZoom(target, deviceMax)
        val a = alpha.coerceIn(0.01f, 1f)
        val next = exp(ln(cur) + (ln(tgt) - ln(cur)) * a)
        return clampZoom(next, deviceMax)
    }

    /**
     * v1.5.13 pil zoom yang jujur: 2x hanya tampil bila maks
     * perangkat benar-benar mencapai 2x (toleransi 0,05 untuk
     * pembulatan HAL). Maks belum diketahui (bind belum
     * melaporkan) = hanya 1x, tanpa klaim kemampuan.
     */
    fun pillMarks(deviceMax: Float?): List<Float> =
        if (deviceMax != null && effectiveMax(deviceMax) >= 2f - 0.05f)
            listOf(1f, 2f) else listOf(1f)

    /**
     * Label maks zoom untuk slider; null selama rentang nyata
     * belum dilaporkan bind, agar UI tidak mengklaim "maks 10x"
     * sebelum tahu kemampuan perangkat.
     */
    fun maxLabel(deviceMax: Float?): String? =
        deviceMax?.let { label(effectiveMax(it)) }

    /** Label zoom saat ini perlu tampil di samping pil? Ya bila
     *  target tidak menempel pada salah satu pil yang tampil. */
    fun showsCurrentLabel(targetZoom: Float, deviceMax: Float?): Boolean =
        pillMarks(deviceMax).none {
            kotlin.math.abs(targetZoom - it) < 0.08f }

    /**
     * v1.5.13 epsilon kirim zoom ke HAL: perubahan relatif di
     * bawah 0,2% tidak terlihat, jadi frame ekor spring tidak
     * perlu memanggil setZoomRatio. Kumulatif terhadap nilai
     * terakhir terkirim, jadi geseran lambat tetap terkirim
     * begitu totalnya melewati epsilon.
     */
    fun shouldSendZoom(lastSent: Float?, next: Float): Boolean {
        if (next <= 0f) return false
        if (lastSent == null || lastSent <= 0f) return true
        return kotlin.math.abs(ln(next) - ln(lastSent)) >= 0.002f
    }

    /** Label zoom ringkas: 1x, 2x, 3,5x, 10x. */
    fun label(zoom: Float): String {
        val z = zoom.coerceAtLeast(MIN_ZOOM)
        return if (z >= 9.95f) "10x"
        else if (kotlin.math.abs(z - z.roundToInt()) < 0.05f)
            "${z.roundToInt()}x"
        else "%.1fx".format(z).replace('.', ',')
    }
}

/** Keadaan kunci AF/AE yang jujur terhadap dukungan HAL. */
enum class AfAeLock { OFF, AF_AE, AF_ONLY, AE_ONLY, UNSUPPORTED }

object AfAeLogic {
    /**
     * Hasil permintaan kunci dari dukungan metering perangkat:
     * kunci yang bisa saja, tidak mengklaim keduanya bila HAL
     * hanya mendukung satu.
     */
    fun resolve(afSupported: Boolean, aeSupported: Boolean): AfAeLock =
        when {
            afSupported && aeSupported -> AfAeLock.AF_AE
            afSupported -> AfAeLock.AF_ONLY
            aeSupported -> AfAeLock.AE_ONLY
            else -> AfAeLock.UNSUPPORTED
        }

    fun label(lock: AfAeLock): String = when (lock) {
        AfAeLock.AF_AE -> "AF/AE terkunci"
        AfAeLock.AF_ONLY -> "AF terkunci"
        AfAeLock.AE_ONLY -> "AE terkunci"
        AfAeLock.OFF -> "AF/AE"
        AfAeLock.UNSUPPORTED -> "AF/AE tidak didukung"
    }

    fun isLocked(lock: AfAeLock): Boolean =
        lock == AfAeLock.AF_AE || lock == AfAeLock.AF_ONLY ||
            lock == AfAeLock.AE_ONLY
}

/**
 * v1.5.13 keputusan state sesudah rebind kamera (ganti lensa /
 * ganti profil performa): target zoom/EV yang dipilih pengguna
 * diterapkan ulang ke kamera baru (dijepit rentang nyata lensa
 * itu), kunci AF/AE hanya dipertahankan untuk kamera yang sama.
 * Murni agar teruji JVM.
 */
object RebindLogic {
    /** Zoom yang diterapkan sesudah bind: target dijepit maks
     *  perangkat (dan batas produk 10x). Ganti lensa mereset
     *  target ke 1x sebelum bind, jadi hasilnya 1x. */
    fun zoomToApply(targetZoom: Float, deviceMax: Float): Float =
        ZoomLogic.clampZoom(targetZoom, deviceMax)

    /** Indeks EV yang diterapkan sesudah bind: target dijepit
     *  rentang lensa baru; tidak didukung = netral 0 (selaras
     *  UI yang menjepit indeksnya ke rentang yang dilaporkan). */
    fun evIndexToApply(targetIndex: Int, minIndex: Int,
                       maxIndex: Int, supported: Boolean): Int =
        if (!supported) 0 else targetIndex.coerceIn(minIndex, maxIndex)

    /** Kunci AF/AE boleh diterapkan ulang hanya bila kamera
     *  hasil bind sama dengan kamera saat kunci dipasang;
     *  titik metering kamera/orientasi lama tidak dipakai lagi. */
    fun shouldReapplyLock(sameCamera: Boolean, lock: AfAeLock): Boolean =
        sameCamera && AfAeLogic.isLocked(lock)

    /**
     * Keadaan kunci final sesudah rebind. Kamera berbeda =
     * lepas. Kamera sama + sebelumnya terkunci = hasil
     * penerapan ulang ([reapplyResult]); gagal/tidak didukung
     * lagi = lepas, label UI mengikuti lewat callback.
     * Sebelumnya tidak terkunci = tetap apa adanya.
     */
    fun lockAfterRebind(sameCamera: Boolean, previous: AfAeLock,
                        reapplyResult: AfAeLock?): AfAeLock = when {
        !sameCamera -> AfAeLock.OFF
        !AfAeLogic.isLocked(previous) -> previous
        reapplyResult != null && AfAeLogic.isLocked(reapplyResult) ->
            reapplyResult
        else -> AfAeLock.OFF
    }
}

/** Kompensasi eksposur (EV) murni: indeks langkah perangkat. */
object ExposureLogic {
    /** Fraksi slider vertikal 0..1 (0 bawah, 1 atas) -> indeks EV. */
    fun fractionToIndex(fraction: Float, minIndex: Int, maxIndex: Int): Int {
        if (maxIndex <= minIndex) return 0
        val f = fraction.coerceIn(0f, 1f)
        return (minIndex + f * (maxIndex - minIndex)).roundToInt()
            .coerceIn(minIndex, maxIndex)
    }

    fun indexToFraction(index: Int, minIndex: Int, maxIndex: Int): Float {
        if (maxIndex <= minIndex) return 0.5f
        return ((index - minIndex).toFloat() / (maxIndex - minIndex))
            .coerceIn(0f, 1f)
    }

    /** Nilai EV nyata dari indeks x langkah perangkat. */
    fun evValue(index: Int, step: Float): Float = index * step

    fun label(index: Int, step: Float): String {
        val ev = evValue(index, step)
        return if (kotlin.math.abs(ev) < 0.05f) "EV 0"
        else "EV %+.1f".format(ev).replace('.', ',')
    }
}

/**
 * v1.5.14 geometri pil zoom ringkas (laporan user: pil 1x|2x
 * v1.5.13 terlalu memanjang, 132dp untuk dua angka). Lebar pil
 * tertutup kini pas isi: lingkaran tanda 30dp rapat + padding
 * tepi ramping, proporsi seperti pil zoom kamera bawaan.
 * Slider terbuka tetap lebar nyaman untuk digeser.
 */
object ZoomPillGeometry {
    const val MARK_DIAMETER_DP = 30f
    const val EDGE_PADDING_DP = 3f
    const val CURRENT_LABEL_WIDTH_DP = 40f
    const val COLLAPSED_HEIGHT_DP = 36f
    const val EXPANDED_WIDTH_DP = 308f
    const val EXPANDED_HEIGHT_DP = 58f

    /** Lebar pil tertutup untuk [markCount] tanda (+ label nilai
     *  saat ini bila target tidak menempel pada tanda). */
    fun collapsedWidthDp(markCount: Int, showsCurrentLabel: Boolean): Float =
        markCount.coerceAtLeast(1) * MARK_DIAMETER_DP +
            2f * EDGE_PADDING_DP +
            if (showsCurrentLabel) CURRENT_LABEL_WIDTH_DP else 0f

    /** Lebar selama morph pil -> slider (fraksi 0..1). */
    fun widthDp(progress: Float, markCount: Int,
                showsCurrentLabel: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        val from = collapsedWidthDp(markCount, showsCurrentLabel)
        return from + (EXPANDED_WIDTH_DP - from) * p
    }

    fun heightDp(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return COLLAPSED_HEIGHT_DP +
            (EXPANDED_HEIGHT_DP - COLLAPSED_HEIGHT_DP) * p
    }
}

/**
 * v1.5.14 konsep kunci AF/AE baru (instruksi user): default tidak
 * ada pil gembok dan tidak ada slider kecerahan. Tekan lama di
 * viewfinder memicu kunci + slide bar kecerahan muncul; ketuk di
 * tempat lain / tekan lama lagi / ganti kamera melepas kunci dan
 * slider hilang. Ketuk singkat tetap tap-to-focus biasa.
 * State machine murni agar teruji JVM.
 */
object AfAeGestureLogic {
    enum class Gesture { TAP, LONG_PRESS, LENS_CHANGE, BACK }
    enum class Action { FOCUS, LOCK, UNLOCK, CLOSE_ZOOM, NONE }

    fun decide(locked: Boolean, zoomExpanded: Boolean,
               gesture: Gesture): Action = when (gesture) {
        Gesture.TAP -> when {
            zoomExpanded -> Action.CLOSE_ZOOM
            locked -> Action.UNLOCK
            else -> Action.FOCUS
        }
        Gesture.LONG_PRESS ->
            if (locked) Action.UNLOCK else Action.LOCK
        Gesture.LENS_CHANGE ->
            if (locked) Action.UNLOCK else Action.NONE
        Gesture.BACK -> when {
            zoomExpanded -> Action.CLOSE_ZOOM
            locked -> Action.UNLOCK
            else -> Action.NONE
        }
    }

    /** Slide bar kecerahan hanya ada selama terkunci dan EV
     *  didukung perangkat; default (tidak terkunci) tidak ada. */
    fun showsBrightnessSlider(locked: Boolean,
                              evSupported: Boolean): Boolean =
        locked && evSupported
}

/**
 * v1.5.14 geometri overlay kunci: kotak fokus di titik tekan
 * lama, slide bar kecerahan vertikal di sampingnya. Kotak dijepit
 * agar kotak + slider tidak keluar layar / menabrak water level
 * di tepi; slider pindah ke kiri bila titik kunci di kanan.
 */
object LockOverlayGeometry {
    const val BOX_SIZE_DP = 76f
    const val SLIDER_WIDTH_DP = 38f
    const val SLIDER_GAP_DP = 10f
    /** Ruang tepi minimum (water level 14dp + lebar tabung). */
    const val EDGE_CLEARANCE_DP = 30f

    /** Slider di kiri kotak bila titik kunci melewati 62% lebar. */
    fun sliderOnLeft(fractionX: Float): Boolean = fractionX > 0.62f

    /** Pusat kotak tampilan (dp dari kiri) dijepit agar kotak dan
     *  slider di sisinya muat di dalam lebar viewfinder. */
    fun clampedCenterXDp(fractionX: Float, viewWidthDp: Float): Float {
        if (viewWidthDp <= 0f) return 0f
        val sliderSpace = SLIDER_WIDTH_DP + SLIDER_GAP_DP
        val leftNeed = EDGE_CLEARANCE_DP + BOX_SIZE_DP / 2f +
            if (sliderOnLeft(fractionX)) sliderSpace else 0f
        val rightNeed = EDGE_CLEARANCE_DP + BOX_SIZE_DP / 2f +
            if (sliderOnLeft(fractionX)) 0f else sliderSpace
        val lo = leftNeed
        val hi = (viewWidthDp - rightNeed).coerceAtLeast(lo)
        return (fractionX.coerceIn(0f, 1f) * viewWidthDp)
            .coerceIn(lo, hi)
    }

    /** Pusat kotak vertikal dijepit dari island atas dan zona
     *  shutter bawah. */
    fun clampedCenterYDp(fractionY: Float, viewHeightDp: Float): Float {
        if (viewHeightDp <= 0f) return 0f
        val lo = 120f
        val hi = (viewHeightDp - 210f).coerceAtLeast(lo)
        return (fractionY.coerceIn(0f, 1f) * viewHeightDp)
            .coerceIn(lo, hi)
    }
}

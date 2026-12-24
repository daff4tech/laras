package com.df4tech.frameai.ui

/**
 * Logika murni navigasi & morph v1.5.3 — tanpa dependensi Compose agar
 * bisa diuji di JVM. UI (MainActivity/GalleryScreen) hanya membaca
 * hasil fungsi-fungsi ini; keputusan state tidak hidup di composable.
 */

/** Persegi dalam piksel layar (bounds tombol ⋮ / permukaan morph). */
data class MorphRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

object MorphMath {
    /**
     * Permukaan Pengaturan pada [progress]: 0 = persis bounds tombol
     * titik tiga, 1 = fullscreen. Interpolasi linear per tepi; easing
     * diterapkan pemanggil pada progress sebelum masuk sini, jadi
     * fungsi ini monoton untuk progress monoton.
     */
    fun surfaceRect(from: MorphRect, screenWidth: Float, screenHeight: Float,
                    progress: Float): MorphRect {
        val p = progress.coerceIn(0f, 1f)
        return MorphRect(
            left = lerp(from.left, 0f, p),
            top = lerp(from.top, 0f, p),
            right = lerp(from.right, screenWidth, p),
            bottom = lerp(from.bottom, screenHeight, p),
        )
    }

    /** Radius sudut: lingkaran tombol (setengah sisi pendek) → 0 fullscreen. */
    fun cornerRadius(from: MorphRect, progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        val start = minOf(from.width, from.height) / 2f
        return start * (1f - p)
    }

    /**
     * Koreografi isi morph v1.5.5 — jendela dulu, isi menyusul.
     * Uji HP user atas v1.5.4: isi tampil lebih cepat daripada jendela
     * yang terbuka, teks terpotong/bertabrakan dengan tepi clip yang
     * masih mengembang (alpha lama 0,28→0,82 dipakai dua arah).
     *
     * BUKA: permukaan mengembang kosong sampai p=0,62, isi fade masuk
     * sesudahnya dan baru penuh di p=0,98 — saat isi mulai terlihat
     * jendela sudah hampir sebesar layar, tidak ada teks terjepit.
     * TUTUP asimetris: isi memudar keluar lebih dulu, alpha habis saat
     * p turun ke 0,75, lalu jendela menyusut kosong jadi island dan
     * titik tiga muncul lagi di fase akhir (lihat [dots]).
     * Kurva smoothstep agar masuk/keluar isi tidak patah di ujung.
     */
    const val CONTENT_OPEN_START = 0.62f
    const val CONTENT_OPEN_END = 0.98f
    const val CONTENT_CLOSE_END = 0.75f

    fun contentAlphaOpening(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return smoothstep((p - CONTENT_OPEN_START) /
            (CONTENT_OPEN_END - CONTENT_OPEN_START))
    }

    fun contentAlphaClosing(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return smoothstep((p - CONTENT_CLOSE_END) / (1f - CONTENT_CLOSE_END))
    }

    /**
     * Jangkar kontinuitas alpha saat arah morph berbalik di tengah:
     * progress + alpha efektif tepat saat interupsi. Tanpa ini alpha
     * melompat dari kurva buka ke kurva tutup pada p yang sama
     * (mis. p=0,8: buka 0,50 vs tutup 0,10).
     */
    data class AlphaAnchor(val progress: Float, val alpha: Float)

    /**
     * Alpha isi efektif sadar-arah. Tanpa [anchor] mengikuti kurva
     * arah aktif murni. Dengan anchor (baru berbalik arah), alpha
     * berangkat dari nilai saat interupsi lalu melebur ke kurva arah
     * baru dalam jarak progress [ALPHA_BLEND_SPAN] — atau lebih
     * pendek bila ujung morph lebih dekat, agar alpha tetap tepat
     * 1 di p=1 (buka) dan 0 di p=0 (tutup). Di p = anchor.progress
     * hasilnya persis anchor.alpha: tidak ada lompatan terlihat.
     */
    const val ALPHA_BLEND_SPAN = 0.18f

    fun contentAlpha(progress: Float, opening: Boolean,
                     anchor: AlphaAnchor? = null): Float {
        val p = progress.coerceIn(0f, 1f)
        val target = if (opening) contentAlphaOpening(p)
            else contentAlphaClosing(p)
        if (anchor == null) return target
        val endpoint = if (opening) 1f else 0f
        val span = minOf(ALPHA_BLEND_SPAN,
            kotlin.math.abs(endpoint - anchor.progress))
        if (span <= 0f) return target
        val blend = smoothstep(
            kotlin.math.abs(p - anchor.progress) / span)
        return lerp(anchor.alpha, target, blend).coerceIn(0f, 1f)
    }

    /** Geser vertikal isi (px) dari alpha efektif: kontinu saat interupsi. */
    fun contentShiftPx(alpha: Float, maxShiftPx: Float): Float =
        (1f - alpha.coerceIn(0f, 1f)) * maxShiftPx

    /** Skala isi 0,985→1 mengikuti alpha efektif (graphicsLayer saja). */
    fun contentScale(alpha: Float): Float =
        0.985f + 0.015f * alpha.coerceIn(0f, 1f)

    private fun smoothstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /**
     * Tiga titik tombol: merenggang + membesar di awal morph lalu
     * memudar sebelum konten masuk. [spread] pengali jarak antar titik,
     * [alpha] 1→0, [radiusScale] pengali jari-jari titik.
     */
    data class Dots(val spread: Float, val alpha: Float, val radiusScale: Float)

    fun dots(progress: Float): Dots {
        val p = progress.coerceIn(0f, 1f)
        // v1.5.4: titik selesai memudar di p=0,30 (±195ms dari 650ms,
        // sebelum konten masuk) dan merenggang lebih jauh per progress
        // agar jarak akhir sebelum hilang sama seperti v1.5.3.
        val fade = (1f - p / 0.30f).coerceIn(0f, 1f)
        return Dots(
            spread = 1f + 2.8f * p,
            alpha = fade,
            radiusScale = 1f + 2.0f * p,
        )
    }

    private fun lerp(a: Float, b: Float, p: Float): Float = a + (b - a) * p
}

/**
 * State overlay Pengaturan. Layar asal (Kamera/Galeri) tidak pernah
 * diganti destinasi — overlay hidup di atasnya, jadi state layar asal
 * (preview kamera, scroll galeri) terjaga saat buka/tutup.
 */
data class SettingsNavState(
    val open: Boolean = false,
    val aboutOpen: Boolean = false,
) {
    fun openSettings(): SettingsNavState = copy(open = true, aboutOpen = false)
    fun openAbout(): SettingsNavState =
        if (open) copy(aboutOpen = true) else this
    fun closeAbout(): SettingsNavState = copy(aboutOpen = false)
    fun closeSettings(): SettingsNavState = SettingsNavState()

    /** Back sistem: Tentang → Pengaturan → layar asal. Null = bukan urusan overlay. */
    fun onBack(): SettingsNavState? = when {
        aboutOpen -> closeAbout()
        open -> closeSettings()
        else -> null
    }
}

/** Mode top bar galeri: satu baris yang bertransformasi, bukan baris bertumpuk. */
enum class GalleryHeaderMode { NORMAL, SEARCH, SELECTION }

object GalleryHeaderLogic {
    /** Seleksi menang atas cari; cari hanya bila field sedang dibuka. */
    fun mode(selectionMode: Boolean, searchOpen: Boolean): GalleryHeaderMode = when {
        selectionMode -> GalleryHeaderMode.SELECTION
        searchOpen -> GalleryHeaderMode.SEARCH
        else -> GalleryHeaderMode.NORMAL
    }

    /**
     * Back di galeri (urutan prioritas): viewer → seleksi → cari →
     * album → keluar. Mengembalikan aksi yang harus dijalankan UI.
     */
    enum class BackAction { CLOSE_VIEWER, EXIT_SELECTION, CLOSE_SEARCH, CLOSE_ALBUM, EXIT }

    fun backAction(viewerOpen: Boolean, selectionMode: Boolean,
                   searchOpen: Boolean, albumOpen: Boolean): BackAction = when {
        viewerOpen -> BackAction.CLOSE_VIEWER
        selectionMode -> BackAction.EXIT_SELECTION
        searchOpen -> BackAction.CLOSE_SEARCH
        albumOpen -> BackAction.CLOSE_ALBUM
        else -> BackAction.EXIT
    }
}

/** Jenis konten Dynamic Island, urutan prioritas di [IslandLogic]. */
enum class IslandKind { HIDDEN, AI_BUSY, SAVING, DOWNLOADING, TRANSIENT, IDLE }

data class IslandState(
    val kind: IslandKind,
    val label: String = "",
    /** 0..1 bila ada progress nyata; null = tanpa persen. */
    val progress: Float? = null,
    /** Titik tiga pengaturan hanya di idle/transien layar utama. */
    val showDots: Boolean = false,
    /** Aksi batal tersedia dari island (AI / unduh model). */
    val canCancel: Boolean = false,
) {
    val visible: Boolean get() = kind != IslandKind.HIDDEN
}

object IslandLogic {
    /**
     * Prioritas: viewer/editor-idle menyembunyikan island; proses AI >
     * simpan > unduh model > pesan transien > idle konteks. Di editor
     * island hanya muncul untuk proses/simpan (foto prioritas, tanpa
     * titik tiga); di viewer tidak pernah.
     */
    fun resolve(
        viewerOpen: Boolean,
        editorOpen: Boolean,
        aiBusyLabel: String?,
        aiProgress: Float?,
        aiCancelling: Boolean,
        saving: Boolean,
        downloadProgress: Float?,
        transient: String?,
        idleLabel: String,
    ): IslandState {
        if (viewerOpen) return IslandState(IslandKind.HIDDEN)
        if (aiBusyLabel != null) return IslandState(
            IslandKind.AI_BUSY,
            label = if (aiCancelling) "Membatalkan…" else aiBusyLabel,
            progress = aiProgress?.coerceIn(0f, 1f),
            canCancel = !aiCancelling,
        )
        if (saving) return IslandState(IslandKind.SAVING, label = "Menyimpan…")
        if (downloadProgress != null) return IslandState(
            IslandKind.DOWNLOADING, label = "Model",
            progress = downloadProgress.coerceIn(0f, 1f), canCancel = true,
        )
        if (editorOpen) return IslandState(IslandKind.HIDDEN)
        if (!transient.isNullOrBlank()) return IslandState(
            IslandKind.TRANSIENT, label = transient, showDots = true,
        )
        return IslandState(IslandKind.IDLE, label = idleLabel, showDots = true)
    }

    /** Label idle kamera dari state nyata saja (flash/grid yang aktif). */
    fun cameraIdleLabel(flash: Boolean, grid: Boolean): String {
        val active = listOfNotNull(
            if (flash) "Flash" else null,
            if (grid) "Grid" else null,
        )
        return if (active.isEmpty()) "LARAS" else "LARAS · " + active.joinToString(" · ")
    }

    /** Persen bulat untuk island; null bila progress belum diketahui. */
    fun percentText(progress: Float?): String? =
        progress?.let { "${(it.coerceIn(0f, 1f) * 100).toInt()}%" }
}

/**
 * Tempo motion v1.5.4 — satu sumber kebenaran angka durasi/spring.
 * Uji HP user: morph island terasa terlalu cepat, jadi tempo premium
 * diperlambat (buka 420→650ms, tutup 340→520ms; masuk lebih lama
 * dari keluar) tanpa jeda mati: easing emphasized mulai bergerak
 * seketika dan melambat elegan di akhir. Reduce-motion tidak berubah.
 */
object MotionTuning {
    const val MORPH_OPEN_MS = 650
    const val MORPH_CLOSE_MS = 520
    const val MORPH_REDUCE_MS = 140
    /** Spring ukuran island antar-state: 380→220, damping 0,90→0,92. */
    const val ISLAND_SPRING_STIFFNESS = 220f
    const val ISLAND_SPRING_DAMPING = 0.92f
    const val ISLAND_CONTENT_IN_MS = 240
    const val ISLAND_CONTENT_OUT_MS = 160
    /** Crossfade destinasi Kamera↔Galeri: 220→300ms. */
    const val DESTINATION_MS = 300
    /** Indikator segmen nav bawah + tab galeri, selaras tempo island.
     *  v1.5.6: damping kritis 1,0 — tanpa overshoot, pill tidak pernah
     *  keluar segmen/bar selama menyeberang. */
    const val NAV_INDICATOR_STIFFNESS = 240f
    const val NAV_INDICATOR_DAMPING = 1.0f
    const val GALLERY_TAB_STIFFNESS = 260f
    const val GALLERY_HEADER_MS = 240
    const val SETTINGS_ABOUT_MS = 260

    /**
     * Durasi morph dari progress saat ini: interupsi di tengah jalan
     * membalik dengan kecepatan yang sama (durasi sebanding jarak
     * tersisa), bukan mengulang durasi penuh dari posisi tengah.
     * Minimum 90ms agar ketukan balik tidak terasa patah; progress
     * dijepit 0..1. Reduce-motion selalu fade singkat tetap.
     */
    fun morphDurationMs(opening: Boolean, progress: Float,
                        reduceMotion: Boolean): Int {
        if (reduceMotion) return MORPH_REDUCE_MS
        val p = progress.coerceIn(0f, 1f)
        val distance = if (opening) 1f - p else p
        val full = if (opening) MORPH_OPEN_MS else MORPH_CLOSE_MS
        return (full * distance).toInt().coerceAtLeast(90)
    }
}

/**
 * Geometri penengahan island v1.5.4, keseimbangan visual v1.5.5.
 * v1.5.4 membuat label berpusat geometris (zona penyeimbang kiri
 * selebar zona aksi kanan), tapi uji HP user: teks tetap terasa
 * tidak seimbang karena zona kiri KOSONG sedangkan kanan berisi
 * divider + titik tiga — bobot visual berat kanan. v1.5.5: divider
 * dihapus (itu yang membuat kanan ramai), zona kiri diisi mark
 * LARAS/titik status tepat di pusatnya mencerminkan pusat ⋮/× di
 * kanan, dan pusat optik teks dikompensasi letterSpacing.
 * Semua nilai dp murni agar bisa diuji di JVM.
 */
object IslandGeometry {
    /** Lebar zona ⋮: target sentuh 48dp (divider v1.5.4 dihapus). */
    const val DOTS_ZONE_DP = 48f
    /** Lebar zona tombol batal × (target sentuh 48dp). */
    const val CANCEL_ZONE_DP = 48f
    /**
     * Zona simetris state tanpa aksi kanan (Menyimpan…): tetap 48dp
     * agar mark/titik status kiri punya ruang dan pill tidak
     * menyempit mendadak antar-state.
     */
    const val PLAIN_ZONE_DP = 48f
    /**
     * Lebar minimum area konten tengah: label pendek "LARAS" tidak
     * menempel mark/⋮; pill idle minimum = 72 + 2×48 = 168dp.
     */
    const val CONTENT_MIN_WIDTH_DP = 72f

    /** Zona aksi kanan untuk state island; kiri selalu selebar ini. */
    fun rightZoneDp(showDots: Boolean, canCancel: Boolean): Float = when {
        showDots -> DOTS_ZONE_DP
        canCancel -> CANCEL_ZONE_DP
        else -> PLAIN_ZONE_DP
    }

    /** Lebar pill = zona kiri penyeimbang + konten + zona kanan. */
    fun pillWidthDp(contentWidthDp: Float, rightZoneDp: Float): Float =
        contentWidthDp + 2f * rightZoneDp

    /** Pusat konten dihitung dari tepi kiri pill. */
    fun contentCenterDp(contentWidthDp: Float, rightZoneDp: Float): Float =
        rightZoneDp + contentWidthDp / 2f

    /** Pusat mark kiri dari tepi kiri pill: tengah zona penyeimbang. */
    fun markCenterDp(rightZoneDp: Float): Float = rightZoneDp / 2f

    /** Pusat aksi kanan (⋮/×) dari tepi kiri pill. */
    fun actionCenterDp(contentWidthDp: Float, rightZoneDp: Float): Float =
        rightZoneDp + contentWidthDp + rightZoneDp / 2f

    /**
     * Kompensasi optik letterSpacing: Compose menambah spasi sesudah
     * tiap karakter termasuk terakhir, jadi glif terlihat bergeser
     * kiri sebesar setengah letterSpacing dari pusat kotaknya.
     * Geser teks ke kanan sebesar ini agar pusat optik = pusat pill.
     * (sp≈dp pada fontScale 1; selisih fontScale besar <1dp.)
     */
    fun opticalShiftDp(letterSpacingSp: Float): Float =
        letterSpacingSp / 2f

    /** Tinggi baris island = target sentuh minimum. */
    const val ROW_HEIGHT_DP = 48f
    /**
     * v1.5.6 pemusatan vertikal optik teks island. Sebelumnya Text
     * 13sp di Row 48dp memakai lineHeight+fontPadding bawaan plus
     * padding vertikal 14dp: kotak baris lebih tinggi dari glif dan
     * fontPadding menambah ruang di atas ascent, sehingga glif duduk
     * di bawah pusat optik pill (laporan user: "kurang ke atas").
     * Sekarang lineHeight = fontSize, includeFontPadding=false,
     * LineHeightStyle trim Both + alignment Center, tanpa padding
     * vertikal; sisa selisih optik kapital tanpa descender terhadap
     * mark/⋮ dikompensasi geser -1dp (ke atas). Area sentuh tetap
     * 48dp dari wadah Row/Box, bukan dari padding teks.
     */
    const val TEXT_LINE_HEIGHT_RATIO = 1.0f
    const val TEXT_OPTICAL_OFFSET_DP = -1f

    /**
     * v1.5.14 baseline bersama teks island expanded (laporan user
     * + screenshot bergaris merah: "LARAS Grid Flash Putar" tidak
     * sejajar, harusnya duduk tepat di atas satu garis dasar).
     * Akar masalah: tiap teks dipusatkan sendiri-sendiri — LARAS
     * 11sp baseline-nya lebih tinggi dari Grid/Flash/Putar 13sp,
     * dan TextAction mencadangkan ruang garis bawah (4dp jarak +
     * 2dp garis) di bawah teks sehingga baseline-nya bergeser
     * lagi. Sekarang offset tiap teks dihitung agar baseline
     * semuanya jatuh pada garis yang sama: pusat baris +
     * baseline teks acuan 13sp + offset optik.
     */
    const val BASELINE_REFERENCE_SP = 13f
    /** Baseline dari pusat kotak teks ter-trim (ascent/descent
     *  Roboto): ~0,346 x ukuran font. */
    const val BASELINE_FROM_CENTER_RATIO = 0.346f
    /** Ruang yang dicadangkan TextAction di bawah teks untuk
     *  garis bawah terpilih: padding atas 4dp + garis 2dp. */
    const val TEXT_ACTION_UNDERLINE_RESERVE_DP = 6f

    fun baselineFromCenterDp(fontSizeSp: Float): Float =
        fontSizeSp * BASELINE_FROM_CENTER_RATIO

    /**
     * Offset vertikal (dp, + = turun) untuk teks [fontSizeSp]
     * yang dipusatkan di baris island, agar baseline-nya sama
     * dengan teks acuan 13sp. [underlineReserveDp] = ruang di
     * bawah teks di dalam wadahnya (TextAction: 6dp; teks polos
     * dalam Box terpusat: 0) — cadangan itu mengangkat teks
     * setengahnya dari pusat wadah, jadi dikompensasi balik.
     */
    fun textBaselineOffsetDp(fontSizeSp: Float,
                             underlineReserveDp: Float = 0f): Float =
        baselineFromCenterDp(BASELINE_REFERENCE_SP) -
            baselineFromCenterDp(fontSizeSp) +
            underlineReserveDp / 2f + TEXT_OPTICAL_OFFSET_DP

    /** Posisi baseline akhir relatif pusat baris; harus sama
     *  untuk semua teks island expanded apa pun ukuran/cadangan
     *  garis bawahnya (invarian yang diuji unit test). */
    fun alignedBaselineDp(fontSizeSp: Float,
                          underlineReserveDp: Float = 0f): Float =
        textBaselineOffsetDp(fontSizeSp, underlineReserveDp) -
            underlineReserveDp / 2f + baselineFromCenterDp(fontSizeSp)
}

/**
 * Geometri bar bawah v1.5.4: dua segmen sama lebar, indikator pill
 * bergeser di belakang segmen aktif. v1.5.3 memakai lebar intrinsik
 * teks ("Kamera" lebih lebar dari "Galeri") + SpaceEvenly sehingga
 * sisi tidak seimbang. Nilai dp murni untuk unit test.
 */
object BottomNavGeometry {
    /** Lebar total bar: 232→256dp, segmen dalam 120dp tiap sisi. */
    const val BAR_WIDTH_DP = 256f
    /** Padding horizontal toolbar kaca (Glass.SpaceSm). */
    const val BAR_PADDING_DP = 8f
    const val SEGMENT_COUNT = 2
    /** Inset indikator pill dari tepi segmennya. */
    const val INDICATOR_INSET_DP = 4f

    /** Lebar satu segmen: sisa lebar dalam dibagi rata. */
    fun segmentWidthDp(barWidthDp: Float = BAR_WIDTH_DP,
                       paddingDp: Float = BAR_PADDING_DP,
                       count: Int = SEGMENT_COUNT): Float =
        (barWidthDp - 2f * paddingDp) / count

    /** Pusat segmen ke-[index] dari tepi kiri bar. */
    fun segmentCenterDp(index: Int, barWidthDp: Float = BAR_WIDTH_DP,
                        paddingDp: Float = BAR_PADDING_DP,
                        count: Int = SEGMENT_COUNT): Float =
        paddingDp + segmentWidthDp(barWidthDp, paddingDp, count) * (index + 0.5f)

    /** Offset kiri indikator pill untuk segmen ke-[index]. */
    fun indicatorXDp(index: Int, barWidthDp: Float = BAR_WIDTH_DP,
                     paddingDp: Float = BAR_PADDING_DP,
                     count: Int = SEGMENT_COUNT): Float =
        paddingDp + segmentWidthDp(barWidthDp, paddingDp, count) * index +
            INDICATOR_INSET_DP

    /** Lebar indikator pill di dalam segmennya. */
    fun indicatorWidthDp(barWidthDp: Float = BAR_WIDTH_DP,
                         paddingDp: Float = BAR_PADDING_DP,
                         count: Int = SEGMENT_COUNT): Float =
        segmentWidthDp(barWidthDp, paddingDp, count) - 2f * INDICATOR_INSET_DP

    /**
     * v1.5.6: posisi indikator dari SATU fraksi perjalanan 0..1
     * (0=Kamera, 1=Galeri). Fraksi dijepit 0..1 di sini sehingga
     * overshoot spring berapa pun tidak pernah mendorong pill keluar
     * bar atau ter-clip di tepi/tengah; pill selalu utuh 112dp.
     */
    fun indicatorXForFraction(fraction: Float,
                              barWidthDp: Float = BAR_WIDTH_DP,
                              paddingDp: Float = BAR_PADDING_DP): Float {
        val f = fraction.coerceIn(0f, 1f)
        val x0 = indicatorXDp(0, barWidthDp, paddingDp)
        val x1 = indicatorXDp(1, barWidthDp, paddingDp)
        return x0 + (x1 - x0) * f
    }

    /**
     * Seberapa "aktif" label segmen [index] pada fraksi perjalanan
     * yang sama: warna teks diinterpolasi mengikuti angka ini,
     * tersinkron persis dengan posisi pill. Akar bug v1.5.5: warna
     * + bobot teks berganti seketika saat ketuk sementara pill
     * masih menyeberang — label tujuan gelap di atas kaca gelap
     * (hanya terbaca di dalam pill) dan label asal terang di atas
     * brass, sehingga tepi pill terlihat memotong teks di tengah.
     */
    fun labelActiveFraction(index: Int, fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        return if (index == 0) 1f - f else f
    }
}

/**
 * v1.5.6 panel Pengaturan dua tahap menggantikan morph fullscreen:
 * ketuk ⋮ -> island melebar jadi panel ±1/4 layar berisi subkategori;
 * ketuk subkategori -> panel ±1/2 layar berisi isinya. Tidak pernah
 * menutupi seluruh layar. Murni untuk unit test.
 */
enum class SettingsCategory(val labelId: String, val subtitleId: String) {
    MODEL("Model unduhan AI", "Unduh, hapus, status model"),
    KAMERA("Kamera", "Adaptif cahaya rendah"),
    GAYA("Gaya", "Pembelajaran gaya lokal"),
    PRIVASI("Privasi", "100% di perangkat"),
    TENTANG("Tentang", "Versi, lisensi, crash"),
}

enum class SettingsPanelStage { CLOSED, MENU, CONTENT }

data class SettingsPanelState(
    val stage: SettingsPanelStage = SettingsPanelStage.CLOSED,
    val category: SettingsCategory? = null,
) {
    fun onDots(): SettingsPanelState =
        if (stage == SettingsPanelStage.CLOSED)
            SettingsPanelState(SettingsPanelStage.MENU) else this
    fun onCategory(c: SettingsCategory): SettingsPanelState =
        SettingsPanelState(SettingsPanelStage.CONTENT, c)
    /** Back / ketuk luar: isi -> menu -> island. */
    fun onBack(): SettingsPanelState = when (stage) {
        SettingsPanelStage.CONTENT ->
            SettingsPanelState(SettingsPanelStage.MENU)
        SettingsPanelStage.MENU -> SettingsPanelState()
        SettingsPanelStage.CLOSED -> this
    }
    fun onOutside(): SettingsPanelState = onBack()
    fun onClose(): SettingsPanelState = SettingsPanelState()
}

object SettingsPanelGeometry {
    const val MENU_HEIGHT_FRACTION = 0.25f
    const val CONTENT_HEIGHT_FRACTION = 0.50f
    const val SIDE_MARGIN_DP = 16f
    const val TOP_MARGIN_DP = 8f
    const val CORNER_RADIUS_DP = 28f

    fun heightFraction(stage: SettingsPanelStage): Float = when (stage) {
        SettingsPanelStage.CLOSED -> 0f
        SettingsPanelStage.MENU -> MENU_HEIGHT_FRACTION
        SettingsPanelStage.CONTENT -> CONTENT_HEIGHT_FRACTION
    }

    fun panelWidthDp(screenWidthDp: Float): Float =
        (screenWidthDp - 2f * SIDE_MARGIN_DP).coerceAtLeast(0f)

    fun panelHeightDp(stage: SettingsPanelStage, screenHeightDp: Float): Float =
        heightFraction(stage) * screenHeightDp

    /**
     * Audit pemetaan: semua isi Pengaturan lama terpetakan ke
     * subkategori, tidak ada yang hilang.
     */
    val legacyItems: Map<SettingsCategory, List<String>> = mapOf(
        SettingsCategory.MODEL to listOf(
            "unduh semua model", "unduh model", "hapus model",
            "status terpasang", "batal unduhan"),
        SettingsCategory.KAMERA to listOf("adaptif cahaya rendah"),
        SettingsCategory.GAYA to listOf("reset gaya"),
        SettingsCategory.PRIVASI to listOf("privasi di perangkat"),
        SettingsCategory.TENTANG to listOf(
            "versi", "lisensi", "salin crash", "tentang DF4TECH"),
    )
}

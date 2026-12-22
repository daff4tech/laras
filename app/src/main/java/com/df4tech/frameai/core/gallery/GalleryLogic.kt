package com.df4tech.frameai.core.gallery

/**
 * Model + logika murni galeri perangkat (v1.5.0).
 *
 * File ini sengaja TANPA import Android: [GalleryPhoto] menyimpan URI
 * sebagai String ([GalleryPhoto.uriString]) supaya sort/filter/search/
 * group bisa diuji unit di JVM biasa. Konversi ke android.net.Uri ada
 * di GalleryRepository (`GalleryPhoto.contentUri()`).
 *
 * Waktu dinormalkan ke milidetik di lapisan repository:
 * DATE_TAKEN MediaStore sudah ms, DATE_MODIFIED detik -> dikali 1000.
 */

/** Satu foto dari MediaStore (Images.Media volume eksternal). */
data class GalleryPhoto(
    val id: Long,
    val displayName: String,
    /** DATE_TAKEN, ms epoch; 0 bila provider tidak tahu. */
    val dateTakenMs: Long,
    /** DATE_MODIFIED yang sudah dinormalkan ke ms epoch; 0 bila tidak tahu. */
    val dateModifiedMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    /** BUCKET_ID; 0 bila tidak diketahui. */
    val bucketId: Long,
    /** BUCKET_DISPLAY_NAME; kosong bila tidak diketahui. */
    val bucketName: String,
    /** RELATIVE_PATH (API 29+), mis. "DCIM/Camera/"; null di API < 29. */
    val relativePath: String?,
    /** IS_FAVORITE (API 30+); selalu false di API < 30 (kolom belum ada). */
    val isFavorite: Boolean,
    /** content:// URI foto ini, sebagai String agar model tetap murni. */
    val uriString: String,
) {
    /** Tanggal efektif untuk urutan/tampilan: taken bila ada, selain itu modified. */
    val effectiveDateMs: Long get() = if (dateTakenMs > 0L) dateTakenMs else dateModifiedMs

    /** Nama album yang layak tampil (bucket -> segmen terakhir path -> fallback). */
    val albumName: String get() = GalleryLogic.albumNameFor(bucketName, relativePath)

    val aspectRatio: Float
        get() = if (width > 0 && height > 0) width.toFloat() / height.toFloat() else 1f
}

/** Satu album (bucket) hasil pengelompokan foto. */
data class GalleryAlbum(
    val bucketId: Long,
    val name: String,
    val count: Int,
    /** Foto sampul = foto terbaru di album ini. */
    val coverPhotoId: Long,
    val coverUriString: String,
    /** Tanggal efektif foto terbaru; untuk urutan album. */
    val latestDateMs: Long,
    val relativePath: String?,
)

/** Urutan grid galeri. [labelId] = label pendek Bahasa Indonesia. */
enum class GallerySort(val labelId: String) {
    NEWEST("Terbaru"),
    OLDEST("Terlama"),
    NAME_ASC("Nama A–Z"),
    NAME_DESC("Nama Z–A"),
    SIZE_DESC("Terbesar"),
    SIZE_ASC("Terkecil"),
}

/** Tingkat akses izin foto yang sedang berlaku. */
enum class GalleryAccessLevel { FULL, PARTIAL, NONE }

/**
 * Aturan izin/akses per level API — murni agar teruji unit.
 * String izin ditulis literal (sama persis dengan Manifest.permission.*)
 * supaya file ini tidak bergantung pada Android SDK.
 */
object GalleryAccess {
    const val PERMISSION_READ_MEDIA_IMAGES = "android.permission.READ_MEDIA_IMAGES"
    const val PERMISSION_READ_MEDIA_VISUAL_USER_SELECTED =
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
    const val PERMISSION_READ_EXTERNAL_STORAGE = "android.permission.READ_EXTERNAL_STORAGE"

    /**
     * Izin yang harus diminta di layar galeri untuk [sdkInt]:
     * - API 34+: READ_MEDIA_IMAGES + READ_MEDIA_VISUAL_USER_SELECTED
     *   (keduanya sekaligus = sistem menawarkan "semua" / "sebagian").
     * - API 33: READ_MEDIA_IMAGES.
     * - API <= 32: READ_EXTERNAL_STORAGE.
     */
    fun permissionsToRequest(sdkInt: Int): List<String> = when {
        sdkInt >= 34 -> listOf(
            PERMISSION_READ_MEDIA_IMAGES, PERMISSION_READ_MEDIA_VISUAL_USER_SELECTED)
        sdkInt >= 33 -> listOf(PERMISSION_READ_MEDIA_IMAGES)
        else -> listOf(PERMISSION_READ_EXTERNAL_STORAGE)
    }

    /**
     * Tingkat akses dari himpunan izin yang benar-benar diberikan.
     * PARTIAL hanya mungkin di API 34+ (akses sebagian / selected photos).
     */
    fun levelFor(sdkInt: Int, granted: Set<String>): GalleryAccessLevel = when {
        sdkInt >= 34 && PERMISSION_READ_MEDIA_IMAGES in granted -> GalleryAccessLevel.FULL
        sdkInt >= 34 && PERMISSION_READ_MEDIA_VISUAL_USER_SELECTED in granted ->
            GalleryAccessLevel.PARTIAL
        sdkInt == 33 && PERMISSION_READ_MEDIA_IMAGES in granted -> GalleryAccessLevel.FULL
        sdkInt <= 32 && PERMISSION_READ_EXTERNAL_STORAGE in granted -> GalleryAccessLevel.FULL
        else -> GalleryAccessLevel.NONE
    }

    /** createDeleteRequest / createFavoriteRequest butuh API 30+ (Android 11). */
    fun deleteSupported(sdkInt: Int): Boolean = sdkInt >= 30
    fun favoriteSupported(sdkInt: Int): Boolean = sdkInt >= 30

    /** Kolom IS_FAVORITE hanya ada API 30+; RELATIVE_PATH API 29+. */
    fun favoriteColumnAvailable(sdkInt: Int): Boolean = sdkInt >= 30
    fun relativePathAvailable(sdkInt: Int): Boolean = sdkInt >= 29
}

/** Fungsi murni galeri: sort, filter, search, group, paging, format. */
object GalleryLogic {

    const val FALLBACK_ALBUM_NAME = "Tanpa album"

    // ---------------------------------------------------------------- sort

    /**
     * Urutkan salinan [photos] menurut [sort]. Stabil dan deterministik:
     * seri diputus oleh tanggal efektif desc lalu id desc, supaya urutan
     * tidak berubah-ubah antar muatan (penting untuk paging grid).
     */
    fun sortPhotos(photos: List<GalleryPhoto>, sort: GallerySort): List<GalleryPhoto> {
        val tieBreak = compareByDescending<GalleryPhoto> { it.effectiveDateMs }
            .thenByDescending { it.id }
        val comparator = when (sort) {
            GallerySort.NEWEST -> tieBreak
            GallerySort.OLDEST -> compareBy<GalleryPhoto> { it.effectiveDateMs }
                .thenBy { it.id }
            GallerySort.NAME_ASC -> compareBy<GalleryPhoto> { it.displayName.lowercase() }
                .then(tieBreak)
            GallerySort.NAME_DESC -> compareByDescending<GalleryPhoto> {
                it.displayName.lowercase()
            }.then(tieBreak)
            GallerySort.SIZE_DESC -> compareByDescending<GalleryPhoto> { it.sizeBytes }
                .then(tieBreak)
            GallerySort.SIZE_ASC -> compareBy<GalleryPhoto> { it.sizeBytes }
                .then(tieBreak)
        }
        return photos.sortedWith(comparator)
    }

    // -------------------------------------------------------------- filter

    /**
     * Filter gabungan: album tertentu ([bucketId] null = semua album),
     * hanya favorit, dan/atau kata pencarian. Urutan masukan dipertahankan;
     * panggil [sortPhotos] terpisah bila perlu.
     */
    fun filterPhotos(
        photos: List<GalleryPhoto>,
        bucketId: Long? = null,
        favoritesOnly: Boolean = false,
        query: String = "",
    ): List<GalleryPhoto> {
        var result = photos
        if (bucketId != null) result = result.filter { it.bucketId == bucketId }
        if (favoritesOnly) result = result.filter { it.isFavorite }
        if (query.isNotBlank()) result = searchPhotos(result, query)
        return result
    }

    fun favorites(photos: List<GalleryPhoto>): List<GalleryPhoto> =
        photos.filter { it.isFavorite }

    // -------------------------------------------------------------- search

    /**
     * Cari di nama file, nama album, dan relative path.
     * - Tidak peka huruf besar/kecil.
     * - Query dipecah per kata; SEMUA kata harus cocok (AND).
     * - Pemisah "_", "-", "." diperlakukan sebagai spasi, jadi
     *   "img 2024" cocok dengan "IMG_2024.jpg".
     * Query kosong/blank mengembalikan semua foto apa adanya.
     */
    fun searchPhotos(photos: List<GalleryPhoto>, query: String): List<GalleryPhoto> {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return photos
        return photos.filter { photo ->
            val haystack = tokenize(
                photo.displayName + " " + photo.albumName + " " +
                    (photo.relativePath ?: ""))
                .joinToString(" ")
            tokens.all { it in haystack }
        }
    }

    /** Pecah teks jadi token huruf kecil; pemisah non-alfanumerik = batas kata. */
    fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() }

    // --------------------------------------------------------------- album

    /**
     * Kelompokkan foto per bucket menjadi album.
     * - Nama album: bucketName, else segmen terakhir relativePath,
     *   else [FALLBACK_ALBUM_NAME].
     * - Sampul = foto terbaru (tanggal efektif, seri -> id terbesar).
     * - Album diurutkan: aktivitas terbaru dulu, seri -> nama A–Z.
     */
    fun groupAlbums(photos: List<GalleryPhoto>): List<GalleryAlbum> {
        if (photos.isEmpty()) return emptyList()
        return photos.groupBy { it.bucketId }.values.mapNotNull { bucketPhotos ->
            val cover = bucketPhotos.maxWithOrNull(
                compareBy<GalleryPhoto> { it.effectiveDateMs }.thenBy { it.id }) ?: return@mapNotNull null
            GalleryAlbum(
                bucketId = cover.bucketId,
                name = cover.albumName,
                count = bucketPhotos.size,
                coverPhotoId = cover.id,
                coverUriString = cover.uriString,
                latestDateMs = cover.effectiveDateMs,
                relativePath = cover.relativePath,
            )
        }.sortedWith(
            compareByDescending<GalleryAlbum> { it.latestDateMs }
                .thenBy { it.name.lowercase() }
                .thenBy { it.bucketId })
    }

    /** Saring daftar album dengan kata pencarian (nama album saja). */
    fun searchAlbums(albums: List<GalleryAlbum>, query: String): List<GalleryAlbum> {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return albums
        return albums.filter { album ->
            val haystack = tokenize(album.name + " " + (album.relativePath ?: ""))
                .joinToString(" ")
            tokens.all { it in haystack }
        }
    }

    // ---------------------------------------------------------------- path

    /**
     * Normalkan RELATIVE_PATH MediaStore: buang slash di awal/akhir,
     * satukan slash ganda, rapikan spasi. Null/blank -> "".
     * Contoh: "/DCIM//Camera/" -> "DCIM/Camera".
     */
    fun normalizeRelativePath(path: String?): String {
        if (path.isNullOrBlank()) return ""
        return path.trim()
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." }
            .joinToString("/")
    }

    /**
     * Nama album layak tampil: [bucketName] bila ada; selain itu segmen
     * terakhir [relativePath] ("DCIM/Camera" -> "Camera",
     * "Pictures/FRAME AI" -> "FRAME AI"); selain itu fallback.
     */
    fun albumNameFor(bucketName: String?, relativePath: String?): String {
        val bucket = bucketName?.trim().orEmpty()
        if (bucket.isNotEmpty()) return bucket
        val normalized = normalizeRelativePath(relativePath)
        if (normalized.isNotEmpty()) return normalized.substringAfterLast('/')
        return FALLBACK_ALBUM_NAME
    }

    // -------------------------------------------------------------- paging

    /**
     * Ambil satu halaman dari daftar yang sudah terurut.
     * [limit] <= 0 atau [offset] di luar jangkauan -> daftar kosong;
     * nilai negatif diamankan (tidak pernah melempar).
     */
    fun page(photos: List<GalleryPhoto>, limit: Int, offset: Int): List<GalleryPhoto> {
        if (limit <= 0 || photos.isEmpty()) return emptyList()
        val start = offset.coerceAtLeast(0)
        if (start >= photos.size) return emptyList()
        val end = minOf(photos.size, start + limit)
        return photos.subList(start, end)
    }

    /** Buang duplikat id, pertahankan kemunculan pertama (anti dobel saat paging). */
    fun dedupeById(photos: List<GalleryPhoto>): List<GalleryPhoto> {
        val seen = HashSet<Long>(photos.size)
        return photos.filter { seen.add(it.id) }
    }

    // ----------------------------------------------------------- selection

    /** Balik status pilih satu id; kembalikan himpunan baru. */
    fun toggleSelection(selected: Set<Long>, id: Long): Set<Long> =
        if (id in selected) selected - id else selected + id

    /** Semua id dari daftar yang sedang tampil (untuk "Pilih semua"). */
    fun selectAllIds(photos: List<GalleryPhoto>): Set<Long> =
        photos.mapTo(LinkedHashSet()) { it.id }

    // -------------------------------------------------------------- format

    /**
     * Ukuran file ringkas gaya Indonesia (koma desimal):
     * 0 -> "0 B", 1536 -> "1,5 KB", 2_500_000 -> "2,4 MB".
     * Negatif diperlakukan sebagai 0.
     */
    fun formatSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = safe.toDouble()
        var unit = -1
        while (value >= 1024.0 && unit < units.lastIndex) {
            value /= 1024.0
            unit++
        }
        val rounded = kotlin.math.round(value * 10.0) / 10.0
        val text = if (rounded == rounded.toLong().toDouble()) {
            rounded.toLong().toString()
        } else {
            rounded.toString().replace('.', ',')
        }
        return "$text ${units[unit]}"
    }

    /** "4032 × 3024" atau "—" bila dimensi tidak diketahui. */
    fun formatDimensions(width: Int, height: Int): String =
        if (width > 0 && height > 0) "$width × $height" else "—"
}

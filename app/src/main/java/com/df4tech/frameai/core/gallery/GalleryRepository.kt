package com.df4tech.frameai.core.gallery

import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Akses MediaStore untuk galeri perangkat (v1.5.0).
 *
 * - Sumber: [MediaStore.Images.Media.EXTERNAL_CONTENT_URI] (volume eksternal).
 * - Semua query di [Dispatchers.IO], dibungkus try/catch per query:
 *   kegagalan (izin dicabut di tengah jalan, provider error, kolom tak
 *   dikenal OEM) kembali sebagai [Result.failure] — tidak pernah crash.
 *   [CancellationException] selalu diteruskan.
 * - Paging manual: API 30+ lewat Bundle QUERY_ARG_LIMIT/OFFSET;
 *   API < 30 lewat klausa LIMIT/OFFSET di sortOrder dengan nilai Int
 *   yang sudah di-coerce (tidak ada string dari luar yang disisipkan).
 * - Kolom bersyarat API: RELATIVE_PATH (29+), IS_FAVORITE (30+).
 *   BUCKET_ID / BUCKET_DISPLAY_NAME ditulis sebagai literal kolom:
 *   kolomnya ada di provider sejak lama, tetapi konstanta
 *   MediaColumns-nya baru API 29 — literal membuat API 26–28 tetap jalan.
 *
 * Kelas ini TIDAK meminta izin; layar galeri yang mengurus izin.
 * Tanpa izin baca, query mengembalikan daftar kosong / failure
 * tergantung OEM — pemanggil menampilkan state izin, bukan error mentah.
 */
class GalleryRepository(context: Context) {

    private val appContext: Context = context.applicationContext
    private val resolver: ContentResolver get() = appContext.contentResolver

    // ------------------------------------------------------------- queries

    /**
     * Muat satu halaman foto.
     *
     * @param limit ukuran halaman (di-coerce 1..[MAX_PAGE_SIZE]).
     * @param offset posisi mulai (>= 0).
     * @param bucketId batasi ke satu album; null = semua album.
     * @param favoritesOnly hanya favorit. Di API < 30 kolom favorit
     *   belum ada, hasilnya selalu daftar kosong (jujur, bukan error).
     * @param query cari di nama file / nama album (LIKE, % dan _ di-escape).
     * @param sort urutan; default terbaru dulu (tanggal efektif desc).
     */
    suspend fun loadPhotos(
        limit: Int = DEFAULT_PAGE_SIZE,
        offset: Int = 0,
        bucketId: Long? = null,
        favoritesOnly: Boolean = false,
        query: String = "",
        sort: GallerySort = GallerySort.NEWEST,
    ): Result<List<GalleryPhoto>> = ioResult {
        if (favoritesOnly && !GalleryAccess.favoriteColumnAvailable(Build.VERSION.SDK_INT)) {
            return@ioResult emptyList()
        }
        val (selection, args) = buildSelection(bucketId, favoritesOnly, query)
        queryPhotos(
            projection = photoProjection(),
            selection = selection,
            selectionArgs = args,
            sortOrder = sqlSortOrder(sort),
            limit = limit.coerceIn(1, MAX_PAGE_SIZE),
            offset = offset.coerceAtLeast(0),
        )
    }

    /** Foto dalam satu album (halaman pertama / berikutnya). */
    suspend fun loadAlbumPhotos(
        bucketId: Long,
        limit: Int = DEFAULT_PAGE_SIZE,
        offset: Int = 0,
        sort: GallerySort = GallerySort.NEWEST,
    ): Result<List<GalleryPhoto>> =
        loadPhotos(limit = limit, offset = offset, bucketId = bucketId, sort = sort)

    /** Foto favorit saja. API < 30: daftar kosong (kolom belum ada). */
    suspend fun loadFavorites(
        limit: Int = DEFAULT_PAGE_SIZE,
        offset: Int = 0,
        sort: GallerySort = GallerySort.NEWEST,
    ): Result<List<GalleryPhoto>> =
        loadPhotos(limit = limit, offset = offset, favoritesOnly = true, sort = sort)

    /** Cari foto berdasarkan nama file / album. */
    suspend fun searchPhotos(
        query: String,
        limit: Int = DEFAULT_PAGE_SIZE,
        offset: Int = 0,
        sort: GallerySort = GallerySort.NEWEST,
    ): Result<List<GalleryPhoto>> =
        loadPhotos(limit = limit, offset = offset, query = query, sort = sort)

    /**
     * Daftar album: query ringan (id, bucket, path, tanggal) lalu
     * dikelompokkan di memori oleh [GalleryLogic.groupAlbums] agar
     * aturan nama/sampul/urutan sama persis dengan yang teruji unit.
     * Dibatasi [MAX_ALBUM_SCAN] baris agar perangkat dengan puluhan ribu
     * foto tidak menahan memori; album di luar batas itu tidak tampil.
     */
    suspend fun loadAlbums(): Result<List<GalleryAlbum>> = ioResult {
        val light = queryPhotos(
            projection = albumProjection(),
            selection = null,
            selectionArgs = null,
            sortOrder = sqlSortOrder(GallerySort.NEWEST),
            limit = MAX_ALBUM_SCAN,
            offset = 0,
        )
        GalleryLogic.groupAlbums(light)
    }

    /**
     * Total foto yang cocok dengan filter yang sama seperti [loadPhotos]
     * (untuk label "N foto" dan keputusan masih ada halaman berikutnya).
     */
    suspend fun countPhotos(
        bucketId: Long? = null,
        favoritesOnly: Boolean = false,
        query: String = "",
    ): Result<Int> = ioResult {
        if (favoritesOnly && !GalleryAccess.favoriteColumnAvailable(Build.VERSION.SDK_INT)) {
            return@ioResult 0
        }
        val (selection, args) = buildSelection(bucketId, favoritesOnly, query)
        val cursor = if (Build.VERSION.SDK_INT >= 30) {
            val bundle = Bundle().apply {
                if (selection != null) {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                }
            }
            resolver.query(COLLECTION, arrayOf(MediaStore.MediaColumns._ID), bundle, null)
        } else {
            resolver.query(
                COLLECTION, arrayOf(MediaStore.MediaColumns._ID), selection, args, null)
        }
        cursor?.use { it.count } ?: 0
    }

    // ------------------------------------------------- delete / favorite

    /**
     * PendingIntent konfirmasi hapus sistem (API 30+). Null di API < 30:
     * pemanggil WAJIB menampilkan label jujur "tidak didukung" dan tidak
     * menghapus diam-diam lewat jalur lain.
     */
    fun createDeleteRequest(uris: List<Uri>): PendingIntent? {
        if (!GalleryAccess.deleteSupported(Build.VERSION.SDK_INT) || uris.isEmpty()) return null
        return try {
            MediaStore.createDeleteRequest(resolver, uris)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * PendingIntent konfirmasi ubah favorit sistem (API 30+).
     * Null di API < 30 atau bila provider menolak.
     */
    fun createFavoriteRequest(uris: List<Uri>, favorite: Boolean): PendingIntent? {
        if (!GalleryAccess.favoriteSupported(Build.VERSION.SDK_INT) || uris.isEmpty()) return null
        return try {
            MediaStore.createFavoriteRequest(resolver, uris, favorite)
        } catch (_: Throwable) {
            null
        }
    }

    // ---------------------------------------------------------------- uri

    /** content:// URI untuk id MediaStore. */
    fun photoUri(id: Long): Uri = ContentUris.withAppendedId(COLLECTION, id)

    // ------------------------------------------------------------ internal

    private suspend fun <T> ioResult(block: () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }

    private fun photoProjection(): Array<String> {
        val columns = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            COLUMN_BUCKET_ID,
            COLUMN_BUCKET_DISPLAY_NAME,
        )
        if (GalleryAccess.relativePathAvailable(Build.VERSION.SDK_INT)) {
            columns += MediaStore.MediaColumns.RELATIVE_PATH
        }
        if (GalleryAccess.favoriteColumnAvailable(Build.VERSION.SDK_INT)) {
            columns += MediaStore.MediaColumns.IS_FAVORITE
        }
        return columns.toTypedArray()
    }

    /** Proyeksi ringan untuk pengelompokan album (tanpa ukuran/dimensi). */
    private fun albumProjection(): Array<String> {
        val columns = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            COLUMN_BUCKET_ID,
            COLUMN_BUCKET_DISPLAY_NAME,
        )
        if (GalleryAccess.relativePathAvailable(Build.VERSION.SDK_INT)) {
            columns += MediaStore.MediaColumns.RELATIVE_PATH
        }
        return columns.toTypedArray()
    }

    private fun buildSelection(
        bucketId: Long?,
        favoritesOnly: Boolean,
        query: String,
    ): Pair<String?, Array<String>?> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (bucketId != null) {
            clauses += "$COLUMN_BUCKET_ID = ?"
            args += bucketId.toString()
        }
        if (favoritesOnly) {
            // Hanya dipanggil setelah cek API 30+ di pemanggil.
            clauses += "${MediaStore.MediaColumns.IS_FAVORITE} = 1"
        }
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val like = "%" + escapeLike(trimmed) + "%"
            clauses += "(${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\' OR " +
                "$COLUMN_BUCKET_DISPLAY_NAME LIKE ? ESCAPE '\\')"
            args += like
            args += like
        }
        return if (clauses.isEmpty()) null to null
        else clauses.joinToString(" AND ") to args.toTypedArray()
    }

    /** Escape wildcard LIKE agar "%" / "_" dari pengguna dicari apa adanya. */
    private fun escapeLike(text: String): String = buildString(text.length) {
        for (ch in text) {
            if (ch == '\\' || ch == '%' || ch == '_') append('\\')
            append(ch)
        }
    }

    /**
     * Urutan SQL yang setara dengan [GalleryLogic.sortPhotos].
     * Tanggal efektif = DATE_TAKEN (ms) bila > 0, selain itu
     * DATE_MODIFIED (detik) * 1000 — sama seperti effectiveDateMs.
     */
    private fun sqlSortOrder(sort: GallerySort): String {
        val effectiveDate =
            "(CASE WHEN ${MediaStore.Images.Media.DATE_TAKEN} > 0 " +
                "THEN ${MediaStore.Images.Media.DATE_TAKEN} " +
                "ELSE ${MediaStore.MediaColumns.DATE_MODIFIED} * 1000 END)"
        val idDesc = "${MediaStore.MediaColumns._ID} DESC"
        return when (sort) {
            GallerySort.NEWEST -> "$effectiveDate DESC, $idDesc"
            GallerySort.OLDEST -> "$effectiveDate ASC, ${MediaStore.MediaColumns._ID} ASC"
            GallerySort.NAME_ASC ->
                "${MediaStore.MediaColumns.DISPLAY_NAME} COLLATE NOCASE ASC, " +
                    "$effectiveDate DESC, $idDesc"
            GallerySort.NAME_DESC ->
                "${MediaStore.MediaColumns.DISPLAY_NAME} COLLATE NOCASE DESC, " +
                    "$effectiveDate DESC, $idDesc"
            GallerySort.SIZE_DESC ->
                "${MediaStore.MediaColumns.SIZE} DESC, $effectiveDate DESC, $idDesc"
            GallerySort.SIZE_ASC ->
                "${MediaStore.MediaColumns.SIZE} ASC, $effectiveDate DESC, $idDesc"
        }
    }

    /**
     * Jalankan query + baca cursor menjadi [GalleryPhoto].
     * Kolom yang tidak ada di proyeksi (mis. ukuran pada query album)
     * dibaca sebagai nilai default 0 / kosong / false.
     */
    private fun queryPhotos(
        projection: Array<String>,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String,
        limit: Int,
        offset: Int,
    ): List<GalleryPhoto> {
        val cursor = if (Build.VERSION.SDK_INT >= 30) {
            val bundle = Bundle().apply {
                if (selection != null) {
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                    putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
                }
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sortOrder)
                putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
            }
            resolver.query(COLLECTION, projection, bundle, null)
        } else {
            // API 26–29: LIMIT/OFFSET menempel di sortOrder. limit/offset
            // adalah Int yang sudah di-coerce pemanggil — bukan teks luar.
            val legacySort = "$sortOrder LIMIT $limit OFFSET $offset"
            resolver.query(COLLECTION, projection, selection, selectionArgs, legacySort)
        }
        return cursor?.use { c ->
            val idxId = c.getColumnIndex(MediaStore.MediaColumns._ID)
            val idxName = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val idxTaken = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
            val idxModified = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            val idxSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val idxWidth = c.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val idxHeight = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val idxBucketId = c.getColumnIndex(COLUMN_BUCKET_ID)
            val idxBucketName = c.getColumnIndex(COLUMN_BUCKET_DISPLAY_NAME)
            val idxRelativePath = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            val idxFavorite = c.getColumnIndex(MediaStore.MediaColumns.IS_FAVORITE)

            fun longAt(index: Int): Long =
                if (index >= 0 && !c.isNull(index)) c.getLong(index) else 0L
            fun intAt(index: Int): Int =
                if (index >= 0 && !c.isNull(index)) c.getInt(index) else 0
            fun stringAt(index: Int): String? =
                if (index >= 0 && !c.isNull(index)) c.getString(index) else null

            val photos = ArrayList<GalleryPhoto>(c.count.coerceAtLeast(0))
            while (c.moveToNext()) {
                val id = longAt(idxId)
                if (id <= 0L) continue
                photos += GalleryPhoto(
                    id = id,
                    displayName = stringAt(idxName)?.takeIf { it.isNotBlank() }
                        ?: "Foto $id",
                    dateTakenMs = longAt(idxTaken),
                    dateModifiedMs = longAt(idxModified) * 1000L,
                    sizeBytes = longAt(idxSize),
                    width = intAt(idxWidth),
                    height = intAt(idxHeight),
                    bucketId = longAt(idxBucketId),
                    bucketName = stringAt(idxBucketName).orEmpty(),
                    relativePath = stringAt(idxRelativePath),
                    isFavorite = intAt(idxFavorite) != 0,
                    uriString = photoUri(id).toString(),
                )
            }
            photos
        } ?: emptyList()
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 240
        const val MAX_PAGE_SIZE = 1000
        const val MAX_ALBUM_SCAN = 20_000

        private val COLLECTION: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

        // Literal kolom bucket: ada di provider lama, konstanta MediaColumns
        // baru tersedia API 29. Nilai sama persis dengan konstanta tersebut.
        private const val COLUMN_BUCKET_ID = "bucket_id"
        private const val COLUMN_BUCKET_DISPLAY_NAME = "bucket_display_name"
    }
}

/** content:// URI foto ini (konversi dari [GalleryPhoto.uriString]). */
fun GalleryPhoto.contentUri(): Uri = Uri.parse(uriString)

/** content:// URI sampul album ini. */
fun GalleryAlbum.coverUri(): Uri = Uri.parse(coverUriString)

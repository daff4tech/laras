package com.df4tech.frameai.core.gallery

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.util.LruCache
import android.util.Size
import com.df4tech.frameai.core.storage.PhotoStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/**
 * Pemuatan thumbnail galeri dengan cache memori (v1.5.0).
 *
 * - Cache [LruCache] per instance, kunci "uri|lebar×tinggi"
 *   (preview viewer memakai kunci "preview|uri|maxDim").
 *   Ukuran cache = 1/8 max heap, dibatasi [MIN_CACHE_KB]..[MAX_CACHE_KB].
 * - API 29+: [android.content.ContentResolver.loadThumbnail] dengan
 *   [CancellationSignal] yang terhubung ke pembatalan coroutine,
 *   jadi thumbnail sel yang sudah ter-scroll jauh berhenti dimuat.
 * - API < 29 atau loadThumbnail gagal (file rusak / provider menolak):
 *   fallback decode bounds + inSampleSize + EXIF lewat
 *   [PhotoStore.loadBitmap] yang sudah teruji di editor.
 * - Semua decode di [Dispatchers.IO]; hasil null bila gagal
 *   (pemanggil menampilkan placeholder), tidak pernah melempar
 *   kecuali [CancellationException].
 *
 * Bitmap yang keluar dari cache TIDAK PERNAH di-recycle di sini:
 * bitmap yang sama bisa sedang digambar Compose di beberapa sel,
 * recycle akan membuat crash "trying to use a recycled bitmap".
 * Evict hanya melepas referensi; GC yang membereskan.
 *
 * Batasan jujur: tidak ada deduplikasi in-flight — dua sel dengan URI
 * dan ukuran sama yang muncul bersamaan bisa decode dua kali sebelum
 * salah satunya masuk cache. Di grid normal ini jarang (id unik per
 * sel) dan hasil kedua menimpa cache dengan bitmap setara.
 */
class ThumbnailLoader(context: Context,
                      private val cacheMaxKb: Int = MAX_CACHE_KB) {

    private val appContext: Context = context.applicationContext

    private val cache: LruCache<String, Bitmap> =
        object : LruCache<String, Bitmap>(cacheSizeKb(cacheMaxKb)) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.byteCount / 1024).coerceAtLeast(1)
        }

    /**
     * Thumbnail untuk sel grid / sampul album.
     * [widthPx]/[heightPx] adalah ukuran target piksel (di-coerce
     * 1..[MAX_THUMB_PX]); aspek foto dipertahankan provider/decoder,
     * pemotongan kotak dilakukan ContentScale.Crop di UI.
     */
    suspend fun load(uri: Uri, widthPx: Int, heightPx: Int): Bitmap? {
        val w = widthPx.coerceIn(1, MAX_THUMB_PX)
        val h = heightPx.coerceIn(1, MAX_THUMB_PX)
        val key = "$uri|${w}x$h"
        cache.get(key)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            loadThumbnailOrFallback(uri, w, h)
        } ?: return null
        cache.put(key, bitmap)
        return bitmap
    }

    /**
     * Preview lebih besar untuk viewer fullscreen: decode tegak
     * (EXIF dihormati), sisi terpanjang dibatasi [maxDimPx].
     * Memakai jalur [PhotoStore.loadBitmap] di semua API karena
     * loadThumbnail boleh memotong ke ukuran persis, sedangkan viewer
     * butuh foto utuh untuk zoom.
     */
    suspend fun loadPreview(uri: Uri, maxDimPx: Int = DEFAULT_PREVIEW_PX): Bitmap? {
        val maxDim = maxDimPx.coerceIn(1, MAX_PREVIEW_PX)
        val key = "preview|$uri|$maxDim"
        cache.get(key)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            try {
                coroutineContext.ensureActive()
                PhotoStore.loadBitmap(appContext, uri, maxDim)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        } ?: return null
        cache.put(key, bitmap)
        return bitmap
    }

    /** Bitmap dari cache saja (tanpa decode); null bila belum ada. */
    fun cached(uri: Uri, widthPx: Int, heightPx: Int): Bitmap? {
        val w = widthPx.coerceIn(1, MAX_THUMB_PX)
        val h = heightPx.coerceIn(1, MAX_THUMB_PX)
        return cache.get("$uri|${w}x$h")
    }

    /** Kosongkan cache (referensi dilepas, bitmap tidak di-recycle). */
    fun clearCache() {
        cache.evictAll()
    }

    /** Perkiraan pemakaian cache saat ini, KB. */
    fun cacheSizeKbNow(): Int = cache.size()

    // ------------------------------------------------------------ internal

    private suspend fun loadThumbnailOrFallback(uri: Uri, w: Int, h: Int): Bitmap? {
        coroutineContext.ensureActive()
        if (Build.VERSION.SDK_INT >= 29) {
            val signal = CancellationSignal()
            // Hubungkan pembatalan coroutine -> sinyal provider, supaya
            // loadThumbnail yang sedang blocking ikut berhenti.
            val bitmap = suspendCancellableCoroutine<Bitmap?> { cont ->
                cont.invokeOnCancellation { signal.cancel() }
                val loaded = try {
                    appContext.contentResolver.loadThumbnail(uri, Size(w, h), signal)
                } catch (_: Throwable) {
                    // Provider menolak / file rusak / dibatalkan:
                    // null -> fallback decode manual, atau CancellationException
                    // dari titik suspensi bila coroutine memang dibatalkan.
                    null
                }
                if (cont.isActive) cont.resume(loaded)
            }
            if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) return bitmap
            coroutineContext.ensureActive()
        }
        // API < 29 atau fallback: bounds + inSampleSize + EXIF (PhotoStore).
        return try {
            coroutineContext.ensureActive()
            PhotoStore.loadBitmap(appContext, uri, maxOf(w, h))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val MAX_THUMB_PX = 1024
        const val DEFAULT_PREVIEW_PX = 2048
        const val MAX_PREVIEW_PX = 4096

        private const val MIN_CACHE_KB = 8 * 1024        // 8 MB
        private const val MAX_CACHE_KB = 64 * 1024       // 64 MB

        /** 1/8 max heap dalam KB, dibatasi agar aman di RAM kecil. */
        private fun cacheSizeKb(capKb: Int = MAX_CACHE_KB): Int {
            val eighthKb = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
            return eighthKb.coerceIn(MIN_CACHE_KB, capKb.coerceAtLeast(MIN_CACHE_KB))
        }
    }
}

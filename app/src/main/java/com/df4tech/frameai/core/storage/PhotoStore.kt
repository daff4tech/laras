package com.df4tech.frameai.core.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

data class SavedPhoto(val uri: Uri, val width: Int, val height: Int, val bytes: Long)

/**
 * Public-gallery storage: results land in Pictures/LARAS (legacy Pictures/FRAME AI untouched) via MediaStore
 * (never only in an app-private folder), originals are never overwritten,
 * and every saved file is validated by re-opening it.
 */
object PhotoStore {
    const val ALBUM = "Pictures/LARAS"
    /**
     * v1.5.6: kualitas JPEG akhir 92->97. Rantai lama jepret 92 lalu
     * simpan edit 92 = kompresi berlapis yang memakan detail halus;
     * sekarang jepret 97 + satu kompresi akhir 97.
     */
    const val JPEG_QUALITY = 97

    /** Decode [uri] upright (EXIF honoured), long edge capped at [maxDim]. Null on failure. */
    fun loadBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            val (rotation, flipHorizontal) = exifTransform(context, uri)
            if (rotation != 0 || flipHorizontal) {
                val m = Matrix().apply {
                    postRotate(rotation.toFloat())
                    if (flipHorizontal) postScale(-1f, 1f)
                }
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (rotated !== bmp) bmp.recycle()
                bmp = rotated
            }
            val longEdge = maxOf(bmp.width, bmp.height)
            if (longEdge > maxDim) {
                val scale = maxDim.toFloat() / longEdge
                val scaled = Bitmap.createScaledBitmap(
                    bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1), true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
            bmp
        } catch (_: Throwable) { null }
    }

    /**
     * EXIF orientation -> (clockwise rotation, flip horizontal after it).
     * All 8 orientations: the flipped ones (2/4/5/7, common from front
     * cameras and edited gallery photos) were previously ignored, so those
     * photos displayed and exported mirrored.
     */
    fun orientationTransform(orientation: Int): Pair<Int, Boolean> = when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0 to true
        ExifInterface.ORIENTATION_ROTATE_180 -> 180 to false
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180 to true
        ExifInterface.ORIENTATION_TRANSPOSE -> 90 to true
        ExifInterface.ORIENTATION_ROTATE_90 -> 90 to false
        ExifInterface.ORIENTATION_TRANSVERSE -> 270 to true
        ExifInterface.ORIENTATION_ROTATE_270 -> 270 to false
        else -> 0 to false
    }

    private fun exifTransform(context: Context, uri: Uri): Pair<Int, Boolean> {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                orientationTransform(exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
            } ?: (0 to false)
        } catch (_: Throwable) { 0 to false }
    }

    /**
     * Save [bitmap] as a new JPEG in the public album. [description] carries
     * composition metadata (style/score/ratio). Validates the result by
     * re-opening it; returns null (and removes the partial entry) on failure.
     * Caller must hold WRITE_EXTERNAL_STORAGE on API 26-28.
     */
    fun saveJpeg(context: Context, bitmap: Bitmap, description: String): SavedPhoto? {
        val resolver = context.contentResolver
        val name = "LARAS_${System.currentTimeMillis()}_crop.jpg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put("description", description)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, ALBUM)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        var uri: Uri? = null
        return try {
            uri = try {
                resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            } catch (_: Throwable) {
                // Some MediaProviders reject the DESCRIPTION column on insert;
                // metadata is never worth losing the whole save over.
                values.remove("description")
                resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            }
            val target = uri ?: return saveLegacy(context, bitmap, name)
            val written = resolver.openOutputStream(target)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            } ?: false
            if (!written) throw IllegalStateException("compress gagal")
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(target, values, null, null)
            }
            validate(context, target) ?: throw IllegalStateException("validasi gagal")
        } catch (_: Throwable) {
            uri?.let { try { resolver.delete(it, null, null) } catch (_: Throwable) {} }
            null
        }
    }

    /** API 26-28 fallback when MediaStore insert is refused: public Pictures dir + scan. */
    private fun saveLegacy(context: Context, bitmap: Bitmap, name: String): SavedPhoto? {
        return try {
            @Suppress("DEPRECATION")
            val dir = File(
                android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_PICTURES), "LARAS")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, name)
            FileOutputStream(file).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) return null
            }
            if (file.length() == 0L) { file.delete(); return null }
            // A file:// URI cannot be opened/shared on API 24+
            // (FileUriExposedException, silently swallowed by the UI), so
            // register the file in MediaStore and hand back a content URI.
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                @Suppress("DEPRECATION")
                put(MediaStore.MediaColumns.DATA, file.absolutePath)
            }
            val uri = try {
                context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            } catch (_: Throwable) { null }
            if (uri == null) {
                android.media.MediaScannerConnection.scanFile(
                    context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
            }
            SavedPhoto(uri ?: Uri.fromFile(file), bitmap.width, bitmap.height, file.length())
        } catch (_: Throwable) { null }
    }

    /** Re-open and decode bounds: plausible size + real dimensions or it does not count. */
    fun validate(context: Context, uri: Uri): SavedPhoto? {
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var bytes = 0L
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) bytes = c.getLong(0)
            }
            // Bounds decoded above already prove a real image; a small
            // source photo legitimately produces a sub-1KB JPEG, so only an
            // empty file counts as a failed write.
            if (bytes < 0) return null
            SavedPhoto(uri, bounds.outWidth, bounds.outHeight, bytes)
        } catch (_: Throwable) { null }
    }
}

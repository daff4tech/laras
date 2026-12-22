package com.df4tech.frameai.data

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * On-device AI model catalog + one-tap download manager (v1.3.1).
 *
 * Setup is pre-configured: every model carries a verified direct download
 * URL, exact byte size, and SHA-256 pinned in the catalog below. The user
 * only taps "Unduh" -> "Unduh sekarang"; there is no URL or checksum field
 * to fill in. Each URL/size/SHA-256 was verified against the source repo
 * metadata (Hugging Face API + X-Linked-Size/X-Linked-ETag headers) on
 * 2026-12-22, and Real-ESRGAN was additionally downloaded and hash-checked
 * byte-for-byte. Downloads verify exact size AND SHA-256; any mismatch
 * deletes the file. Models live in app storage and can be deleted from
 * settings to reclaim space.
 *
 * Runtime: ONNX Runtime Android 1.20.0 (official Maven Central AAR,
 * SHA-1 verified) is bundled since v1.3.1. Since v1.4.0 every catalog
 * model has an on-device inference path (see OnnxModels/OnnxUpscale);
 * when a model is missing or inference fails, the UI falls back to a
 * labeled classical-CV op or asks for the download — never a fake label.
 * This download is the app's only network use; photos never leave the
 * device.
 */
data class AiModel(
    val id: String, val label: String, val feature: String,
    val approxSizeMb: Int, val license: String, val officialPage: String,
    val downloadUrl: String, val sizeBytes: Long, val sha256: String,
    val sourceRepo: String, val bundled: Boolean = false,
) {
    /** Exact size for UI, e.g. "208,0 MB" (decimal MB, id-ID comma). */
    fun sizeLabel(): String =
        String.format(java.util.Locale("id", "ID"), "%.1f MB", sizeBytes / 1_000_000.0)
}

object ModelCatalog {
    val all = listOf(
        AiModel("realesrgan-x4v3", "Real-ESRGAN general-x4v3", "Upscale AI",
            5, "BSD-3-Clause (Real-ESRGAN)", "https://github.com/xinntao/Real-ESRGAN",
            "https://huggingface.co/skillsafe-ai/realesr-general-x4v3/resolve/main/model.onnx",
            4_866_428L,
            "a946f7a9397021b9b6b7e71df3d2821b04cc09ff244423b7ca79cb191ce4a00e",
            "Hugging Face: skillsafe-ai/realesr-general-x4v3"),
        AiModel("lama", "LaMa", "Hapus objek (inpaint)",
            208, "Apache-2.0 (LaMa)", "https://github.com/advimman/lama",
            "https://huggingface.co/Carve/LaMa-ONNX/resolve/main/lama_fp32.onnx",
            208_044_816L,
            "1faef5301d78db7dda502fe59966957ec4b79dd64e16f03ed96913c7a4eb68d6",
            "Hugging Face: Carve/LaMa-ONNX"),
        AiModel("ddcolor-tiny", "DDColor-tiny", "Colorize",
            123, "Apache-2.0 (DDColor)", "https://github.com/piddnad/DDColor",
            "https://huggingface.co/asdfljku/ddcolor-tiny-onnx/resolve/main/ddcolor_tiny.fp16.onnx",
            122_815_737L,
            "d68bb1c5ff3d637ce262861273d4e8b51e0d445e513011fa0550c5a14c322859",
            "Hugging Face: asdfljku/ddcolor-tiny-onnx"),
        AiModel("scunet", "SCUNet", "Denoise AI",
            73, "Apache-2.0 (SCUNet)", "https://github.com/cszn/SCUNet",
            "https://huggingface.co/Rennart/RennartDenoise-onnx/resolve/main/denoise/scunet_color_real_psnr.onnx",
            73_274_032L,
            "491954851e54f935009918d5ccd4dde2d22e930da3c251877ebdafa2c204bcf9",
            "Hugging Face: Rennart/RennartDenoise-onnx"),
        AiModel("nafnet", "NAFNet", "Deblur AI",
            92, "MIT (NAFNet)", "https://github.com/megvii-research/NAFNet",
            "https://huggingface.co/opencv/deblurring_nafnet/resolve/main/deblurring_nafnet_2025may.onnx",
            91_736_251L,
            "07263f416febecce10193dd648e950b22e397cf521eedab1a114ef77b2bc9587",
            "Hugging Face: opencv/deblurring_nafnet (OpenCV Model Zoo)"),
    )
    fun byId(id: String): AiModel? = all.firstOrNull { it.id == id }
    val totalBytes: Long get() = all.sumOf { it.sizeBytes }
    fun totalLabel(): String =
        String.format(java.util.Locale("id", "ID"), "%.1f MB", totalBytes / 1_000_000.0)
}

data class ModelStatus(
    val model: AiModel, val installed: Boolean, val bytes: Long,
    val sha256: String?,
)

class ModelManager(context: Context) {
    private val dir = File(context.filesDir, "models").apply { mkdirs() }
    private fun fileFor(id: String) = File(dir, "$id.onnx")
    private fun metaFor(id: String) = File(dir, "$id.sha256")

    /** Downloaded model file when present at the exact catalog size. */
    fun installedFile(model: AiModel): File? {
        val f = fileFor(model.id)
        return if (f.exists() && f.length() == model.sizeBytes) f else null
    }

    fun status(model: AiModel): ModelStatus {
        val f = fileFor(model.id)
        val installed = f.exists() && f.length() == model.sizeBytes
        return ModelStatus(model, installed, if (installed) f.length() else 0L,
            if (installed && metaFor(model.id).exists())
                try { metaFor(model.id).readText().trim() } catch (_: Throwable) { null }
            else null)
    }
    fun statuses(): List<ModelStatus> = ModelCatalog.all.map { status(it) }

    fun delete(id: String): Boolean {
        val a = try { fileFor(id).delete() } catch (_: Throwable) { false }
        try { metaFor(id).delete() } catch (_: Throwable) {}
        return a
    }

    /**
     * One-tap download from the pinned catalog URL. Verifies exact byte
     * size and SHA-256; mismatch deletes the file. Blocking; call off-main.
     */
    fun download(
        model: AiModel,
        isCancelled: () -> Boolean, onProgress: (Float) -> Unit,
    ): Pair<Boolean, String> {
        val tmp = File(dir, model.id + ".part")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(model.downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000; readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "FRAME-AI/1.4.0 (Android)")
            }
            if (conn.responseCode !in 200..299) {
                return false to "${model.label}: unduh gagal, server menjawab HTTP ${conn.responseCode}. Coba lagi nanti."
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            tmp.delete()
                            return false to "${model.label}: unduhan dibatalkan"
                        }
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); digest.update(buf, 0, n); done += n
                        onProgress((done.toFloat() / model.sizeBytes).coerceIn(0f, 1f))
                    }
                }
            }
            if (done != model.sizeBytes) {
                tmp.delete()
                return false to "${model.label}: ukuran file tidak cocok ($done dari ${model.sizeBytes} byte) — file dibuang, coba unduh lagi."
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!sha.equals(model.sha256, ignoreCase = true)) {
                tmp.delete()
                return false to "${model.label}: checksum SHA-256 tidak cocok — file dibuang demi keamanan."
            }
            val target = fileFor(model.id)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true); tmp.delete()
            }
            try { metaFor(model.id).writeText(sha) } catch (_: Throwable) {}
            onProgress(1f)
            true to "${model.label} terpasang (${model.sizeLabel()}, SHA-256 terverifikasi)."
        } catch (t: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            false to "${model.label}: unduh gagal (${t.message ?: t.javaClass.simpleName}). Periksa koneksi lalu coba lagi."
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }
}

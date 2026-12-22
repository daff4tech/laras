package com.df4tech.frameai.core.online

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Network client for the user-configured online provider.
 * Called ONLY from an explicit user press on an online feature (or the
 * preset-pack download button). Offline mode never touches this class.
 * No embedded key/endpoint; without configuration it refuses honestly.
 */
object OnlineClient {

    sealed class Result {
        data class Success(val bitmap: Bitmap, val note: String) : Result()
        data class Failure(val message: String) : Result()
    }

    fun guard(config: ProviderConfig): String? = when {
        config.endpoint.isBlank() ->
            "Provider online belum diatur. Buka Pengaturan Online, isi endpoint + API key milikmu."
        !config.endpoint.trim().startsWith("https://") ->
            "Endpoint harus https:// demi keamanan API key dan foto."
        else -> null
    }

    /** Upload [image] to the provider for [feature]. Blocking; call off-main. */
    fun runFeature(
        config: ProviderConfig, apiKey: String,
        feature: OnlineFeature, prompt: String, image: Bitmap,
    ): Result {
        guard(config)?.let { return Result.Failure(it) }
        return try {
            val jpeg = ByteArrayOutputStream().also {
                image.compress(Bitmap.CompressFormat.JPEG, 92, it)
            }.toByteArray()
            if (jpeg.isEmpty()) return Result.Failure("Foto tidak bisa dikodekan untuk upload")
            val boundary = "FRAMEAI" + System.currentTimeMillis()
            val conn = (URL(config.endpoint.trim()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000; readTimeout = 120_000
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setRequestProperty("Accept", "application/json")
                if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
            }
            conn.outputStream.use { out ->
                fun field(name: String, value: String) {
                    out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
                    out.write(value.toByteArray(Charsets.UTF_8)); out.write("\r\n".toByteArray())
                }
                field("feature", feature.id)
                field("prompt", prompt)
                field("model", config.model)
                field("metadata", OnlineProtocol.requestMetadataJson(feature, prompt, config.model))
                out.write(("--$boundary\r\nContent-Disposition: form-data; name=\"image\"; " +
                    "filename=\"frameai.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n").toByteArray())
                out.write(jpeg); out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }?.take(24_000_000) ?: ""
            conn.disconnect()
            when (val parsed = OnlineProtocol.parseResponse(code, body)) {
                is OnlineProtocol.ParsedResponse.Base64Image -> {
                    val bytes = try { Base64.decode(parsed.base64, Base64.DEFAULT) }
                        catch (_: Throwable) { null }
                    val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    if (bmp != null) Result.Success(bmp, "Hasil ${feature.label} dari provider online kamu")
                    else Result.Failure("Provider membalas gambar yang tidak bisa dibuka")
                }
                is OnlineProtocol.ParsedResponse.ImageUrl -> {
                    val bmp = downloadBitmap(parsed.url)
                    if (bmp != null) Result.Success(bmp, "Hasil ${feature.label} dari provider online kamu")
                    else Result.Failure("Gagal mengunduh hasil dari provider")
                }
                is OnlineProtocol.ParsedResponse.Error ->
                    Result.Failure("Provider: ${parsed.message}")
            }
        } catch (t: Throwable) {
            Result.Failure("Koneksi ke provider gagal: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    /**
     * Cloudflare Workers AI edit (FLUX.2 klein 4B, free tier). Input is
     * downscaled below 512x512 as the model requires; caller blends the
     * result back to original resolution and records estimated neurons.
     */
    fun runCloudflareEdit(
        accountId: String, token: String, feature: OnlineFeature,
        prompt: String, image: Bitmap,
    ): Result {
        Cloudflare.guard(accountId, token.isNotBlank())?.let { return Result.Failure(it) }
        return try {
            val (iw, ih) = Cloudflare.inputSize(image.width, image.height)
            val input = if (iw == image.width && ih == image.height) image
                else Bitmap.createScaledBitmap(image, iw, ih, true)
            val jpeg = ByteArrayOutputStream().also {
                input.compress(Bitmap.CompressFormat.JPEG, 92, it)
            }.toByteArray()
            val (ow, oh) = Cloudflare.outputSize(image.width, image.height)
            val boundary = "FRAMEAI" + System.currentTimeMillis()
            val conn = (URL(Cloudflare.endpoint(accountId, Cloudflare.EDIT_MODEL))
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000; readTimeout = 120_000; doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setRequestProperty("Authorization", "Bearer $token")
            }
            conn.outputStream.use { out ->
                fun field(name: String, value: String) {
                    out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
                    out.write(value.toByteArray(Charsets.UTF_8)); out.write("\r\n".toByteArray())
                }
                field("prompt", Cloudflare.featurePrompt(feature, prompt))
                field("width", ow.toString()); field("height", oh.toString())
                out.write(("--$boundary\r\nContent-Disposition: form-data; name=\"input_image_0\"; " +
                    "filename=\"input.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n").toByteArray())
                out.write(jpeg); out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }?.take(24_000_000) ?: ""
            conn.disconnect()
            when (val parsed = Cloudflare.parseResponse(code, body)) {
                is OnlineProtocol.ParsedResponse.Base64Image -> {
                    val bytes = try { Base64.decode(parsed.base64, Base64.DEFAULT) }
                        catch (_: Throwable) { null }
                    val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    if (bmp != null) Result.Success(bmp,
                        "Hasil ${feature.label} via Cloudflare FLUX.2 klein (gratis). " +
                            "Input dibatasi <512px oleh model; hasil diblend ke resolusi crop asli, detail halus asli tidak bisa kembali penuh.")
                    else Result.Failure("Cloudflare membalas gambar yang tidak bisa dibuka")
                }
                is OnlineProtocol.ParsedResponse.ImageUrl -> Result.Failure("Format respons Cloudflare tidak dikenali")
                is OnlineProtocol.ParsedResponse.Error -> Result.Failure(parsed.message)
            }
        } catch (t: Throwable) {
            Result.Failure("Koneksi ke Cloudflare gagal: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    /** FLUX.1 schnell text-to-image (free tier), JSON {prompt, steps}. */
    fun runCloudflareGenerate(accountId: String, token: String, prompt: String): Result {
        Cloudflare.guard(accountId, token.isNotBlank())?.let { return Result.Failure(it) }
        if (prompt.isBlank()) return Result.Failure("Isi instruksi/prompt dulu untuk generate")
        return try {
            val conn = (URL(Cloudflare.endpoint(accountId, Cloudflare.GENERATE_MODEL))
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000; readTimeout = 120_000; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
            }
            val json = "{\"prompt\":\"" + OnlineProtocol.jsonEscape(prompt) + "\",\"steps\":4}"
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }?.take(24_000_000) ?: ""
            conn.disconnect()
            when (val parsed = Cloudflare.parseResponse(code, body)) {
                is OnlineProtocol.ParsedResponse.Base64Image -> {
                    val bytes = try { Base64.decode(parsed.base64, Base64.DEFAULT) }
                        catch (_: Throwable) { null }
                    val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    if (bmp != null) Result.Success(bmp, "Hasil generate FLUX.1 schnell via Cloudflare (gratis)")
                    else Result.Failure("Cloudflare membalas gambar yang tidak bisa dibuka")
                }
                is OnlineProtocol.ParsedResponse.ImageUrl -> Result.Failure("Format respons Cloudflare tidak dikenali")
                is OnlineProtocol.ParsedResponse.Error -> Result.Failure(parsed.message)
            }
        } catch (t: Throwable) {
            Result.Failure("Koneksi ke Cloudflare gagal: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun downloadBitmap(url: String): Bitmap? {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000; readTimeout = 60_000
            }
            if (conn.responseCode !in 200..299) { conn.disconnect(); return null }
            val bytes = conn.inputStream.use { it.readBytes() }
            conn.disconnect()
            if (bytes.size > 40_000_000) null
            else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Throwable) { null }
    }

    /** Download a preset pack JSON from a URL the USER specified. No own server. */
    fun fetchPresetPack(url: String): Pair<OnlineProtocol.PresetPack?, String> {
        if (!url.trim().startsWith("https://"))
            return null to "URL paket preset harus https:// (isi di Pengaturan Online)"
        return try {
            val conn = (URL(url.trim()).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }?.take(1_000_000) ?: ""
            conn.disconnect()
            val pack = OnlineProtocol.parsePresetPack(body)
            if (pack != null) pack to "Paket preset v${pack.version} (${pack.presets.size} preset) terunduh"
            else null to "URL membalas HTTP $code tapi bukan paket preset FRAME AI yang valid"
        } catch (t: Throwable) {
            null to "Unduh paket preset gagal: ${t.message ?: t.javaClass.simpleName}"
        }
    }
}

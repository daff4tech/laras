package com.df4tech.frameai.core.online

/**
 * FRAME AI Online adapter — generic, user-configured cloud AI provider.
 *
 * There is NO embedded API key and NO built-in endpoint claimed to work.
 * The user enters their own provider endpoint + API key in app settings;
 * the key is stored AES-GCM encrypted locally (see SecretStore) and a photo
 * is uploaded ONLY when the user explicitly presses an online feature.
 *
 * Documented generic contract (what a compatible endpoint must accept):
 *   POST {endpoint}   multipart/form-data
 *     image:   JPEG file part (the cropped photo)
 *     feature: one of enhance|upscale|inpaint|sky|relight|denoise|colorize|outpaint
 *     prompt:  optional text instruction (may be empty)
 *     model:   optional model name from settings (may be empty)
 *   Header: Authorization: Bearer {apiKey}   (omitted when key is blank)
 *   Response JSON, one of:
 *     {"image_base64": "<base64 jpeg/png>"}
 *     {"image_url": "https://.../result.jpg"}
 *     {"error": "message"}            (or non-2xx with such a body)
 *
 * Provider presets below only pre-fill the *shape* of well-known public APIs
 * (base URL pattern + where the key goes). They are NOT verified against a
 * live account — that needs the user's own key. If a provider's real format
 * differs, use the generic contract via a compatible gateway/proxy the user
 * controls. The app never fabricates a result when no provider is set.
 */

enum class OnlineFeature(val id: String, val label: String, val promptHint: String) {
    ENHANCE("enhance", "Enhance AI", "Perbaiki kualitas foto secara natural"),
    UPSCALE("upscale", "Upscale AI", "Perbesar resolusi 2x, detail tajam"),
    INPAINT("inpaint", "Hapus Objek", "Hapus objek pengganggu, isi latar natural"),
    SKY("sky", "Perbaiki Langit", "Langit lebih dramatis dan bersih"),
    RELIGHT("relight", "Relight", "Pencahayaan ulang lembut pada subjek"),
    DENOISE("denoise", "Denoise/Deblur", "Kurangi noise dan blur"),
    COLORIZE("colorize", "Colorize", "Warnai foto hitam-putih secara realistis"),
    OUTPAINT("outpaint", "Perluas Frame", "Perluas kanvas ke segala arah secara natural"),
}

data class ProviderConfig(
    val endpoint: String = "",
    val model: String = "",
    val presetId: String = "generic",
) {
    val configured: Boolean get() = endpoint.trim().startsWith("https://")
}

/** Example configuration shapes for popular providers. Unverified without user key. */
data class ProviderPreset(
    val id: String, val label: String, val endpointExample: String,
    val modelExample: String, val note: String,
)

object ProviderPresets {
    val all = listOf(
        ProviderPreset("generic", "Generik (kontrak FRAME AI)", "https://provider-kamu.example/v1/edit", "",
            "Endpoint yang menerima multipart image+feature dan membalas image_base64/image_url."),
        ProviderPreset("openai-compatible", "OpenAI-compatible gateway", "https://api.openai.com/v1/images/edits", "gpt-image-1",
            "Bentuk publik OpenAI Images edit; format respons asli berbeda (data[].b64_json) — parser FRAME AI juga membaca b64_json. Belum teruji tanpa key kamu."),
        ProviderPreset("replicate-like", "Replicate-like gateway", "https://api.replicate.com/v1/predictions", "",
            "API Replicate asli async (polling) dan formatnya beda; gunakan gateway/proxy milikmu yang menerjemahkan ke kontrak generik. Belum teruji."),
        ProviderPreset("stability-like", "Stability-like gateway", "https://api.stability.ai/v2beta/stable-image/edit", "",
            "Format Stability asli multipart dengan field sendiri; gunakan gateway/proxy milikmu. Belum teruji tanpa key kamu."),
        ProviderPreset("self-hosted", "Server sendiri (ComfyUI/proxy)", "https://server-kamu.example/frameai/edit", "",
            "Proxy kecil di server/PC kamu (mis. membungkus ComfyUI) yang mengikuti kontrak generik di atas."),
    )
    fun byId(id: String): ProviderPreset = all.firstOrNull { it.id == id } ?: all[0]
}

/** Pure request/response (de)serialization so it is JVM unit-testable. */
object OnlineProtocol {
    fun jsonEscape(s: String): String = buildString {
        for (c in s) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\")
            '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
        }
    }

    /** Metadata JSON part sent alongside the multipart image. */
    fun requestMetadataJson(feature: OnlineFeature, prompt: String, model: String): String =
        "{\"feature\":\"${feature.id}\",\"prompt\":\"${jsonEscape(prompt)}\"," +
            "\"model\":\"${jsonEscape(model)}\",\"app\":\"FRAME AI\",\"version\":\"1.3.4\"}"

    sealed class ParsedResponse {
        data class Base64Image(val base64: String) : ParsedResponse()
        data class ImageUrl(val url: String) : ParsedResponse()
        data class Error(val message: String) : ParsedResponse()
    }

    /** Extract a JSON string field value (handles \" escapes). Null if absent. */
    fun extractStringField(json: String, field: String): String? {
        val key = "\"$field\""
        var idx = json.indexOf(key)
        while (idx >= 0) {
            var i = idx + key.length
            while (i < json.length && (json[i] == ' ' || json[i] == ':')) i++
            if (i < json.length && json[i] == '"') {
                val sb = StringBuilder(); i++
                while (i < json.length) {
                    val c = json[i]
                    if (c == '\\' && i + 1 < json.length) {
                        when (json[i + 1]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t')
                            'r' -> sb.append('\r'); '/' -> sb.append('/')
                            'u' -> {
                                val hex = json.substring(i + 2, minOf(i + 6, json.length))
                                sb.append(hex.toIntOrNull(16)?.toChar() ?: '?'); i += 4
                            }
                            else -> sb.append(json[i + 1])
                        }
                        i += 2
                    } else if (c == '"') return sb.toString()
                    else { sb.append(c); i++ }
                }
                return sb.toString()
            }
            idx = json.indexOf(key, idx + key.length)
        }
        return null
    }

    fun parseResponse(httpCode: Int, body: String): ParsedResponse {
        extractStringField(body, "image_base64")?.takeIf { it.length > 100 }
            ?.let { return ParsedResponse.Base64Image(it) }
        // OpenAI-style data[].b64_json
        extractStringField(body, "b64_json")?.takeIf { it.length > 100 }
            ?.let { return ParsedResponse.Base64Image(it) }
        extractStringField(body, "image_url")?.takeIf { it.startsWith("https://") }
            ?.let { return ParsedResponse.ImageUrl(it) }
        extractStringField(body, "url")?.takeIf { it.startsWith("https://") }
            ?.let { return ParsedResponse.ImageUrl(it) }
        val err = extractStringField(body, "error")
            ?: extractStringField(body, "message")
        return ParsedResponse.Error(
            err ?: "Provider membalas HTTP $httpCode tanpa gambar (format tidak dikenali)")
    }

    /** Preset-pack JSON: {"version":2,"presets":[{"name":"..","saturation":1.2,"contrast":1.05,"exposure":1.0}]} */
    data class PresetPack(val version: Int, val presets: List<com.df4tech.frameai.core.advanced.CustomPreset>)

    fun parsePresetPack(json: String): PresetPack? {
        val version = Regex("\"version\"\\s*:\\s*(\\d+)").find(json)
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val presets = mutableListOf<com.df4tech.frameai.core.advanced.CustomPreset>()
        val objRegex = Regex("\\{[^{}]*\"name\"[^{}]*\\}")
        for (m in objRegex.findAll(json)) {
            val obj = m.value
            val name = extractStringField(obj, "name") ?: continue
            fun num(field: String, def: Float): Float =
                Regex("\"$field\"\\s*:\\s*([0-9]*\\.?[0-9]+)").find(obj)
                    ?.groupValues?.get(1)?.toFloatOrNull() ?: def
            presets += com.df4tech.frameai.core.advanced.CustomPreset(
                name.take(40), num("saturation", 1f).coerceIn(0f, 2f),
                num("contrast", 1f).coerceIn(0.5f, 1.6f),
                num("exposure", 1f).coerceIn(0.4f, 2f))
            if (presets.size >= 24) break
        }
        return if (presets.isEmpty()) null else PresetPack(version, presets)
    }

    fun presetPackToJson(pack: PresetPack): String = buildString {
        append("{\"version\":").append(pack.version).append(",\"presets\":[")
        pack.presets.forEachIndexed { i, p ->
            if (i > 0) append(',')
            append("{\"name\":\"").append(jsonEscape(p.name))
                .append("\",\"saturation\":").append(p.saturation)
                .append(",\"contrast\":").append(p.contrast)
                .append(",\"exposure\":").append(p.exposure).append('}')
        }
        append("]}")
    }
}

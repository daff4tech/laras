package com.df4tech.frameai.core.online

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Cloudflare Workers AI — the zero-cost online path (user decision).
 *
 * Free tier (verified from Cloudflare public docs, 2026-12-22):
 * 10,000 neurons/day at no charge on Workers Free, resets 00:00 UTC,
 * hard-stop when exhausted (requests fail; no pay-as-you-go bill on Free).
 * Edit model @cf/black-forest-labs/flux-2-klein-4b: multipart form data,
 * prompt + input_image_0..3 (each input MUST be smaller than 512x512),
 * width/height 256..1920. Pricing: 5.37 neurons per input 512 tile,
 * 26.05 per output 512 tile -> 1024x1024 edit with 1 input ~= 109.6
 * neurons ~= 91 edits/day. Generate model @cf/black-forest-labs/flux-1-schnell:
 * JSON {prompt, steps}. Response: JSON with result.image (base64).
 * REST: POST https://api.cloudflare.com/client/v4/accounts/{id}/ai/run/{model}
 * Header: Authorization: Bearer {token}. User supplies their own free
 * Account ID + API token; nothing is embedded. Unverified live until the
 * user enters their token.
 */
object Cloudflare {
    const val EDIT_MODEL = "@cf/black-forest-labs/flux-2-klein-4b"
    const val GENERATE_MODEL = "@cf/black-forest-labs/flux-1-schnell"
    const val FREE_NEURONS_PER_DAY = 10_000
    const val INPUT_TILE_NEURONS = 5.37
    const val OUTPUT_TILE_NEURONS = 26.05
    const val MAX_INPUT_DIM = 511 // must be smaller than 512x512

    fun endpoint(accountId: String, model: String): String =
        "https://api.cloudflare.com/client/v4/accounts/${accountId.trim()}/ai/run/$model"

    fun guard(accountId: String, hasToken: Boolean): String? = when {
        accountId.isBlank() || !hasToken ->
            "Cloudflare gratis belum diatur. Buat akun Cloudflare (gratis, tanpa kartu), " +
                "buka Workers AI → Use REST API → Create a Workers AI API Token, " +
                "lalu isi Account ID + token di Pengaturan Online."
        accountId.trim().length < 8 -> "Account ID Cloudflare terlihat tidak valid"
        else -> null
    }

    /** Tiles of 512x512 needed to cover w x h (Cloudflare pricing unit). */
    fun tiles(w: Int, h: Int): Int =
        max(1, ceil(w / 512.0).toInt()) * max(1, ceil(h / 512.0).toInt())

    fun estimateNeurons(inputW: Int, inputH: Int, outputW: Int, outputH: Int): Double =
        tiles(inputW, inputH) * INPUT_TILE_NEURONS + tiles(outputW, outputH) * OUTPUT_TILE_NEURONS

    fun estimateGenerateNeurons(): Double = 4 * OUTPUT_TILE_NEURONS // ~1024 output

    /** Output size: keep aspect, long edge <=1024, both sides 256..1920, even. */
    fun outputSize(srcW: Int, srcH: Int, maxDim: Int = 1024): Pair<Int, Int> {
        val scale = min(1.0, maxDim.toDouble() / max(srcW, srcH))
        var w = (srcW * scale).toInt(); var h = (srcH * scale).toInt()
        // Enforce model minimum 256 by scaling up the short side proportionally.
        if (min(w, h) < 256) {
            val up = 256.0 / max(1, min(w, h)); w = (w * up).toInt(); h = (h * up).toInt()
        }
        w = w.coerceIn(256, 1920); h = h.coerceIn(256, 1920)
        return (w / 2 * 2) to (h / 2 * 2)
    }

    /** Input size strictly below 512 on both sides, aspect kept. */
    fun inputSize(srcW: Int, srcH: Int): Pair<Int, Int> {
        val scale = min(1.0, MAX_INPUT_DIM.toDouble() / max(srcW, srcH))
        return max(1, (srcW * scale).toInt()) to max(1, (srcH * scale).toInt())
    }

    fun featurePrompt(feature: OnlineFeature, userPrompt: String): String {
        val base = when (feature) {
            OnlineFeature.ENHANCE -> "Enhance this photo naturally: cleaner detail, balanced light and color, keep the same scene and composition."
            OnlineFeature.UPSCALE -> "Recreate this image with sharper, cleaner detail at higher quality, same scene and composition."
            OnlineFeature.INPAINT -> "Remove distracting objects and people at the edges, fill with natural background, keep the main subject unchanged."
            OnlineFeature.SKY -> "Replace and improve the sky with a clean dramatic sky that matches the scene lighting, keep everything else unchanged."
            OnlineFeature.RELIGHT -> "Relight the subject with soft flattering light, keep identity, pose and background unchanged."
            OnlineFeature.DENOISE -> "Remove noise and blur, restore clean sharp detail, keep the same scene."
            OnlineFeature.COLORIZE -> "Colorize this photo with realistic natural colors, keep composition unchanged."
            OnlineFeature.OUTPAINT -> "Extend the scene naturally beyond the current frame edges, same style and lighting."
        }
        return if (userPrompt.isBlank()) base else "$base $userPrompt"
    }

    /** Parse Cloudflare response: {"result":{"image":"<b64>"},"success":true,...} */
    fun parseResponse(httpCode: Int, body: String): OnlineProtocol.ParsedResponse {
        OnlineProtocol.extractStringField(body, "image")
            ?.takeIf { it.length > 100 }
            ?.let { return OnlineProtocol.ParsedResponse.Base64Image(it) }
        val msg = OnlineProtocol.extractStringField(body, "message")
        return OnlineProtocol.ParsedResponse.Error(when {
            httpCode == 429 || (msg?.contains("free allocation", true) == true) ->
                "Kuota gratis Cloudflare hari ini habis (10.000 neurons). Reset 00:00 UTC — tidak ada tagihan di plan Free."
            httpCode == 401 || httpCode == 403 ->
                "Token/Account ID Cloudflare ditolak (HTTP $httpCode). Cek lagi di Pengaturan Online."
            else -> msg ?: "Cloudflare membalas HTTP $httpCode tanpa gambar"
        })
    }
}

/** Local estimate of today's neuron use (UTC day), for the quota display. */
data class QuotaState(val utcDate: String = "", val neuronsUsed: Double = 0.0) {
    fun remaining(todayUtc: String): Double =
        if (utcDate != todayUtc) Cloudflare.FREE_NEURONS_PER_DAY.toDouble()
        else (Cloudflare.FREE_NEURONS_PER_DAY - neuronsUsed).coerceAtLeast(0.0)
    fun record(todayUtc: String, neurons: Double): QuotaState =
        if (utcDate != todayUtc) QuotaState(todayUtc, neurons)
        else copy(neuronsUsed = neuronsUsed + neurons)
    fun serialize(): String = "$utcDate|$neuronsUsed"
    companion object {
        fun parse(s: String?): QuotaState {
            val parts = s?.split("|") ?: return QuotaState()
            if (parts.size != 2) return QuotaState()
            return QuotaState(parts[0], parts[1].toDoubleOrNull() ?: 0.0)
        }
        fun todayUtc(nowMs: Long = System.currentTimeMillis()): String {
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            cal.timeInMillis = nowMs
            return "%04d-%02d-%02d".format(
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH))
        }
    }
}

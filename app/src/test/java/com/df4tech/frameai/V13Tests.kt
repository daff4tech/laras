package com.df4tech.frameai

import com.df4tech.frameai.core.advanced.*
import com.df4tech.frameai.core.composition.CropEngine
import com.df4tech.frameai.core.enhance.EnhancePlanner
import com.df4tech.frameai.core.online.OnlineClient
import com.df4tech.frameai.core.online.OnlineFeature
import com.df4tech.frameai.core.online.OnlineProtocol
import com.df4tech.frameai.core.online.ProviderConfig
import com.df4tech.frameai.data.SecretCrypto
import com.df4tech.frameai.domain.*
import org.junit.Assert.*
import org.junit.Test

class V13Tests {
    private fun features(brightness: Float = 0.45f, colorfulness: Float = 0.5f) = SceneFeatures(
        brightness = brightness, contrast = 0.35f, edgeDensity = 0.3f, sharpness = 0.6f,
        colorfulness = colorfulness, horizonY = 0.4f, horizonTiltDeg = 1.5f,
        leftMass = 0.5f, topMass = 0.45f, foregroundRatio = 0.3f, source = "test")

    @Test fun presetsReshapeMeasuredParams() {
        val f = features()
        val base = EnhancePlanner.plan(f, 1f)
        val mono = PresetPlanner.apply(base, EnhancePreset.MONO, f, 1f)
        assertEquals(0f, mono.saturationGain, 0.001f)
        assertTrue(mono.vignetteAmount > 0f)
        val vivid = PresetPlanner.apply(base, EnhancePreset.VIVID, f, 1f)
        assertTrue(vivid.saturationGain > base.saturationGain)
        val cine = PresetPlanner.apply(base, EnhancePreset.CINEMATIC, f, 1f)
        assertTrue(cine.saturationGain < base.saturationGain)
        assertTrue(cine.contrastGain > base.contrastGain)
        assertTrue(cine.vignetteAmount > mono.vignetteAmount)
        // Intensity 0 = neutral for every preset.
        for (preset in EnhancePreset.entries) {
            val zero = PresetPlanner.apply(EnhancePlanner.plan(f, 0f), preset, f, 0f)
            assertEquals(1f, zero.saturationGain, 0.001f)
            assertEquals(0f, zero.vignetteAmount, 0.001f)
        }
        val custom = CustomPreset("Tes", 1.4f, 1.1f, 1.05f).applyTo(base, 1f)
        assertTrue(custom.saturationGain > base.saturationGain)
    }

    @Test fun platformSafeAreaGeometry() {
        val crop = NormRect(0.2f, 0f, 0.8f, 1f) // 9:16-ish inside portrait
        val centerSubject = NormRect(0.4f, 0.4f, 0.6f, 0.6f)
        assertFalse(PlatformSafeArea.subjectInUnsafeZone(PlatformPreset.TIKTOK, crop, centerSubject))
        val bottomSubject = NormRect(0.4f, 0.85f, 0.6f, 0.98f)
        assertTrue(PlatformSafeArea.subjectInUnsafeZone(PlatformPreset.TIKTOK, crop, bottomSubject))
        val rightSubject = NormRect(0.68f, 0.4f, 0.79f, 0.6f)
        assertTrue(PlatformSafeArea.subjectInUnsafeZone(PlatformPreset.REELS, crop, rightSubject))
        assertFalse(PlatformSafeArea.subjectInUnsafeZone(PlatformPreset.NONE, crop, bottomSubject))
        assertEquals(AspectChoice.RATIO_9_16, PlatformPreset.TIKTOK.aspect)
        assertEquals(AspectChoice.RATIO_4_5, PlatformPreset.FEED_IG.aspect)
        // 9:16 crop generation keeps exact aspect.
        val subj = DetectedSubject(NormRect(0.4f, 0.35f, 0.6f, 0.65f), "person", 0.9f)
        CropEngine.generate(subj, features(), 0.75f, AspectChoice.RATIO_9_16).forEach {
            assertTrue(CropEngine.aspectError(it.crop, 3000, 4000, AspectChoice.RATIO_9_16) < 0.02f)
        }
    }

    @Test fun learningPrioritizesAndResets() {
        var counts = emptyMap<String, Int>()
        repeat(3) { counts = LearningLogic.record(counts, "style:CINEMATIC") }
        counts = LearningLogic.record(counts, "style:BALANCED")
        assertEquals(CandidateStyle.CINEMATIC, LearningLogic.recommendedStyle(counts))
        val ordered = LearningLogic.prioritize(CandidateStyle.entries.toList(), counts) { "style:" + it.name }
        assertEquals(CandidateStyle.CINEMATIC, ordered.first())
        assertEquals(counts, LearningLogic.parse(LearningLogic.serialize(counts)))
        assertNull(LearningLogic.recommendedStyle(emptyMap()))
        assertTrue(LearningLogic.parse("").isEmpty())
        assertTrue(LearningLogic.parse("rusak;;x=abc").isEmpty())
    }

    @Test fun thermalPolicyAdapts() {
        assertEquals(1200, ThermalLogic.policy(0, false).previewMaxDim)
        assertEquals(900, ThermalLogic.policy(2, false).previewMaxDim)
        assertEquals(640, ThermalLogic.policy(3, false).previewMaxDim)
        assertFalse(ThermalLogic.policy(4, false).heavyAllowed)
        assertEquals(640, ThermalLogic.policy(0, true).previewMaxDim) // battery saver
        assertTrue(ThermalLogic.policy(-1, false).analysisIntervalMs <= 200)
    }

    @Test fun mergeMathNightAndHdr() {
        val dark = intArrayOf(0xFF0A0A0A.toInt(), 0xFF646464.toInt())
        val bright = intArrayOf(0xFFC8C8C8.toInt(), 0xFFFAFAFA.toInt()) // 2nd clipped
        val night = MergeMath.mergeArgb(listOf(dark, bright), hdr = false)
        assertNotNull(night)
        val px0 = night?.get(0) ?: 0
        assertTrue(((px0 shr 16) and 0xFF) in 100..115) // average of 10 and 200
        val px1 = night?.get(1) ?: 0
        // Clipped frame down-weighted: result closer to 100 than to 250.
        assertTrue(((px1 shr 16) and 0xFF) < 160)
        val hdr = MergeMath.mergeArgb(listOf(dark, bright), hdr = true)
        assertNotNull(hdr)
        assertNull(MergeMath.mergeArgb(emptyList(), hdr = false))
        assertNull(MergeMath.mergeArgb(listOf(intArrayOf(1), intArrayOf(1, 2)), hdr = true))
        assertTrue(MergeMath.exposureWeight(0.5f) > MergeMath.exposureWeight(0.95f))
        val union = MergeMath.unionRects(listOf(
            NormRect(0.1f, 0.2f, 0.3f, 0.4f), NormRect(0.5f, 0.1f, 0.9f, 0.8f)))
        assertEquals(NormRect(0.1f, 0.1f, 0.9f, 0.8f), union)
    }

    @Test fun onlineRequestSerialization() {
        val json = OnlineProtocol.requestMetadataJson(
            OnlineFeature.INPAINT, "hapus \"orang\" di kiri\nsekarang", "model-x")
        assertTrue(json.contains("\"feature\":\"inpaint\""))
        assertTrue(json.contains("\\\"orang\\\""))
        assertTrue(json.contains("\\n"))
        assertEquals("inpaint", OnlineProtocol.extractStringField(json, "feature"))
        assertEquals("hapus \"orang\" di kiri\nsekarang",
            OnlineProtocol.extractStringField(json, "prompt"))
    }

    @Test fun onlineResponseParsing() {
        val b64 = "A".repeat(200)
        val r1 = OnlineProtocol.parseResponse(200, "{\"image_base64\":\"$b64\"}")
        assertTrue(r1 is OnlineProtocol.ParsedResponse.Base64Image)
        val r2 = OnlineProtocol.parseResponse(200,
            "{\"data\":[{\"b64_json\":\"$b64\"}]}")
        assertTrue(r2 is OnlineProtocol.ParsedResponse.Base64Image)
        val r3 = OnlineProtocol.parseResponse(200,
            "{\"image_url\":\"https://cdn.example/hasil.jpg\"}")
        assertTrue(r3 is OnlineProtocol.ParsedResponse.ImageUrl)
        val r4 = OnlineProtocol.parseResponse(401, "{\"error\":\"key tidak valid\"}")
        assertTrue(r4 is OnlineProtocol.ParsedResponse.Error)
        assertEquals("key tidak valid", (r4 as OnlineProtocol.ParsedResponse.Error).message)
        val r5 = OnlineProtocol.parseResponse(500, "<html>oops</html>")
        assertTrue(r5 is OnlineProtocol.ParsedResponse.Error)
        // http (non-https) result URL is refused.
        val r6 = OnlineProtocol.parseResponse(200, "{\"image_url\":\"http://x.example/a.jpg\"}")
        assertTrue(r6 is OnlineProtocol.ParsedResponse.Error)
    }

    @Test fun onlineGuardWithoutProvider() {
        assertNotNull(OnlineClient.guard(ProviderConfig()))
        assertNotNull(OnlineClient.guard(ProviderConfig("http://tidak-aman.example/edit")))
        assertNull(OnlineClient.guard(ProviderConfig("https://provider.example/edit")))
        assertFalse(ProviderConfig().configured)
        assertTrue(ProviderConfig("https://provider.example/edit").configured)
    }

    @Test fun secretEncryptionRoundTripAndTamper() {
        val key = SecretCrypto.testKey()
        val enc = SecretCrypto.encryptWithKey(key, "sk-rahasia-123")
        assertFalse(enc.contains("sk-rahasia"))
        assertEquals("sk-rahasia-123", SecretCrypto.decryptWithKey(key, enc))
        // Tampered ciphertext must fail GCM authentication, not return garbage.
        val tampered = enc.dropLast(4) + "AAAA"
        assertNull(SecretCrypto.decryptWithKey(key, tampered))
        assertNull(SecretCrypto.decryptWithKey(key, "bukan-format"))
        // Different IV each time.
        assertNotEquals(enc, SecretCrypto.encryptWithKey(key, "sk-rahasia-123"))
    }

    @Test fun presetPackParsing() {
        val json = """{"version":3,"presets":[
            {"name":"Senja","saturation":1.3,"contrast":1.08,"exposure":1.02},
            {"name":"Bersih","saturation":0.9,"contrast":1.0,"exposure":1.1}]}"""
        val pack = OnlineProtocol.parsePresetPack(json)
        assertNotNull(pack)
        assertEquals(3, pack?.version)
        assertEquals(2, pack?.presets?.size)
        assertEquals("Senja", pack?.presets?.first()?.name)
        // Round-trip through storage JSON.
        val again = pack?.let { OnlineProtocol.parsePresetPack(OnlineProtocol.presetPackToJson(it)) }
        assertEquals(3, again?.version)
        assertEquals(2, again?.presets?.size)
        assertNull(OnlineProtocol.parsePresetPack("{\"halo\":1}"))
        assertNull(OnlineProtocol.parsePresetPack("bukan json"))
    }

    @Test fun benchmarkCoreMath() {
        val f = features()
        val subj = DetectedSubject(NormRect(0.4f, 0.35f, 0.6f, 0.65f), "person", 0.9f)
        val t0 = System.nanoTime()
        repeat(1000) { CropEngine.generate(subj, f, 0.75f, AspectChoice.RATIO_9_16) }
        val cropMs = (System.nanoTime() - t0) / 1_000_000
        val frames = List(6) { IntArray(320 * 240) { 0xFF808080.toInt() } }
        val t1 = System.nanoTime()
        repeat(20) { MergeMath.mergeArgb(frames, hdr = true) }
        val mergeMs = (System.nanoTime() - t1) / 1_000_000
        println("BENCH cropGenerate x1000 = ${cropMs}ms; mergeArgb 6x320x240 x20 = ${mergeMs}ms")
        assertTrue(cropMs < 5000)
        assertTrue(mergeMs < 5000)
    }
}

class V13CloudflareTests {
    @Test fun cloudflareQuotaMath() {
        // 1024x1024 output, 1 input tile: 4*26.05 + 5.37 = 109.57 neurons.
        assertEquals(109.57, com.df4tech.frameai.core.online.Cloudflare
            .estimateNeurons(511, 511, 1024, 1024), 0.01)
        assertEquals(91, (10000 / 109.57).toInt())
        assertEquals(1, com.df4tech.frameai.core.online.Cloudflare.tiles(511, 511))
        assertEquals(4, com.df4tech.frameai.core.online.Cloudflare.tiles(1024, 1024))
        val q = com.df4tech.frameai.core.online.QuotaState("2026-12-22", 1000.0)
        assertEquals(9000.0, q.remaining("2026-12-22"), 0.01)
        assertEquals(10000.0, q.remaining("2026-12-23"), 0.01) // UTC reset
        assertEquals(1200.0, q.record("2026-12-22", 200.0).neuronsUsed, 0.01)
        assertEquals(q, com.df4tech.frameai.core.online.QuotaState.parse(q.serialize()))
    }

    @Test fun cloudflareSizesAndGuard() {
        val cf = com.df4tech.frameai.core.online.Cloudflare
        val (iw, ih) = cf.inputSize(3000, 4000)
        assertTrue(iw < 512 && ih < 512)
        val (ow, oh) = cf.outputSize(3000, 4000)
        assertTrue(ow in 256..1920 && oh in 256..1920)
        assertEquals(1024, maxOf(ow, oh))
        assertTrue(cf.endpoint("abc12345", cf.EDIT_MODEL)
            .endsWith("/accounts/abc12345/ai/run/@cf/black-forest-labs/flux-2-klein-4b"))
        assertNotNull(cf.guard("", false))
        assertNotNull(cf.guard("abc12345", false))
        assertNull(cf.guard("abc12345", true))
    }

    @Test fun cloudflareResponseParsing() {
        val cf = com.df4tech.frameai.core.online.Cloudflare
        val b64 = "B".repeat(200)
        val ok = cf.parseResponse(200, "{\"result\":{\"image\":\"$b64\"},\"success\":true}")
        assertTrue(ok is com.df4tech.frameai.core.online.OnlineProtocol.ParsedResponse.Base64Image)
        val quota = cf.parseResponse(429,
            "{\"errors\":[{\"message\":\"You have used up your daily free allocation of 10,000 neurons.\"}]}")
        assertTrue(quota is com.df4tech.frameai.core.online.OnlineProtocol.ParsedResponse.Error)
        assertTrue((quota as com.df4tech.frameai.core.online.OnlineProtocol.ParsedResponse.Error)
            .message.contains("Reset 00:00 UTC"))
        val auth = cf.parseResponse(401, "{\"errors\":[{\"message\":\"Invalid API Token\"}]}")
        assertTrue((auth as com.df4tech.frameai.core.online.OnlineProtocol.ParsedResponse.Error)
            .message.contains("ditolak"))
    }

    @Test fun modelCatalogLicensesAndSizes() {
        val all = com.df4tech.frameai.data.ModelCatalog.all
        assertEquals(5, all.size)
        assertTrue(all.all { it.license.isNotBlank() && it.officialPage.startsWith("https://github.com/") })
        assertEquals(5, all.first { it.id == "realesrgan-x4v3" }.approxSizeMb)
        assertEquals(208, all.first { it.id == "lama" }.approxSizeMb)
        assertEquals(123, all.first { it.id == "ddcolor-tiny" }.approxSizeMb)
        assertTrue(all.none { it.bundled }) // models download one-tap; runtime is bundled
    }

    @Test fun modelCatalogOneTapDownloadPins() {
        // v1.3.1: setup pre-configured — every model must carry a pinned
        // https direct URL, 64-hex SHA-256, and exact positive byte size
        // so the user only taps Unduh (verified vs HF metadata 2026-12-22).
        val all = com.df4tech.frameai.data.ModelCatalog.all
        val shaRe = Regex("^[0-9a-f]{64}$")
        for (m in all) {
            assertTrue(m.id, m.downloadUrl.startsWith("https://huggingface.co/"))
            assertTrue(m.id, m.downloadUrl.endsWith(".onnx"))
            assertTrue(m.id, shaRe.matches(m.sha256))
            assertTrue(m.id, m.sizeBytes > 0)
            assertTrue(m.id, m.sourceRepo.isNotBlank())
            assertEquals(m.id, m.approxSizeMb,
                Math.round(m.sizeBytes / 1_000_000.0).toInt())
        }
        assertEquals(4_866_428L, all.first { it.id == "realesrgan-x4v3" }.sizeBytes)
        assertEquals(208_044_816L, all.first { it.id == "lama" }.sizeBytes)
        assertEquals(500_737_264L, com.df4tech.frameai.data.ModelCatalog.totalBytes)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.downloadUrl }.toSet().size)
    }
}

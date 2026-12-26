package com.df4tech.frameai.feature.camera

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.df4tech.frameai.core.camera.LowLightLogic
import com.df4tech.frameai.core.camera.StackMath
import com.df4tech.frameai.core.composition.CropEngine
import com.df4tech.frameai.core.enhance.EnhanceEngine
import com.df4tech.frameai.core.enhance.EnhancePlanner
import com.df4tech.frameai.core.enhance.PreviewCacheKey
import com.df4tech.frameai.core.enhance.ColorIntelligenceEngine
import com.df4tech.frameai.core.enhance.ColorRecommendation
import com.df4tech.frameai.core.storage.PhotoStore
import com.df4tech.frameai.core.storage.SavedPhoto
import com.df4tech.frameai.core.vision.ImageFeatureExtractor
import com.df4tech.frameai.core.vision.ObjectDetectionEngine
import com.df4tech.frameai.core.vision.OpenCvInit
import com.df4tech.frameai.core.vision.SubjectTracker
import com.df4tech.frameai.core.advanced.*
import com.df4tech.frameai.data.AppSettings
import com.df4tech.frameai.data.AiModel
import com.df4tech.frameai.data.AppSettingsState
import com.df4tech.frameai.data.ModelManager
import com.df4tech.frameai.data.DevicePerformance
import com.df4tech.frameai.data.ModelStatus
import com.df4tech.frameai.core.perf.PerfMode
import com.df4tech.frameai.core.perf.PerfTier
import com.df4tech.frameai.core.perf.PerformanceLogic
import com.df4tech.frameai.core.perf.PerformanceProfile
import com.df4tech.frameai.domain.*
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CameraUiState(
    val primary: DetectedSubject? = null,
    val status: String = "Siap",
    val lastPhoto: Uri? = null,
    val error: String? = null,
    val openCvReady: Boolean = false,
    /** v1.5.6 Adaptif cahaya-rendah aktif otomatis (bukan mode manual). */
    val adaptiveActive: Boolean = false,
    val adaptiveScore: Float = 0f,
    /** Label progress penumpukan adaptif untuk island, null bila idle. */
    val adaptiveProgress: String? = null,
)

data class EditorUiState(
    /** v1.5.9 id sesi editor; naik tiap foto baru dibuka. */
    val sessionId: Int = 0,
    val open: Boolean = false,
    val loading: Boolean = false,
    val sourceUri: Uri? = null,
    val sourceBitmap: Bitmap? = null,       // preview-resolution upright bitmap
    val subjects: List<DetectedSubject> = emptyList(),
    val primary: DetectedSubject? = null,
    val features: SceneFeatures? = null,
    val candidates: List<CompositionCandidate> = emptyList(),
    val selectedStyle: CandidateStyle = CandidateStyle.BALANCED,
    val aspect: AspectChoice = AspectChoice.RATIO_4_5,
    val manualCrop: NormRect? = null,       // user drag/pinch override
    val intensity: Float = 0.7f,
    val params: EnhanceParams? = null,
    val previewBitmap: Bitmap? = null,      // cropped + enhanced preview
    val originalCropBitmap: Bitmap? = null, // cropped, unenhanced (hold-to-compare)
    val pickSubjectMode: Boolean = false,
    val preset: EnhancePreset = EnhancePreset.NATURAL,
    val platform: PlatformPreset = PlatformPreset.NONE,
    /** Result of an AI feature (on-device model or labeled fallback). */
    val aiResult: Bitmap? = null,
    /** Label of the AI feature currently running, null when idle. */
    val aiBusy: String? = null,
    /** 0..1 progress of the running AI feature, null when idle. */
    val aiProgress: Float? = null,
    /** Batal tapped, waiting for the current tile/call to stop. */
    val aiCancelling: Boolean = false,
    /** LaMa brush mode: coret di atas foto hasil crop. */
    val eraseMode: Boolean = false,
    val eraseStrokes: List<AiMath.Stroke> = emptyList(),
    /** Brush radius, normalized to photo width. */
    val brushRadius: Float = 0.045f,
    val previewMs: Long = 0,
    /** v1.5.0 AI Color Intelligence: Manual | AI, rekomendasi tidak memaksa. */
    val colorModeAi: Boolean = false,
    val colorRecommendation: ColorRecommendation? = null,
    val aiExposureOffset: Float = 0f,
    val aiColorOffset: Float = 0f,
    val aiContrastOffset: Float = 0f,
    /** v1.5.6 slider Detail 0..1 di Warna (default terukur 0,55). */
    val detailAmount: Float = 0.55f,
    val saving: Boolean = false,
    val saved: SavedPhoto? = null,
    val message: String? = null,
) {
    val selected: CompositionCandidate?
        get() = candidates.firstOrNull { it.style == selectedStyle }
    val activeCrop: NormRect? get() = manualCrop ?: selected?.crop
}

/**
 * v1.2 flow: point roughly, shoot (or pick from gallery), then the AI crops
 * the captured frame and enhances it. No camera-movement guidance anywhere.
 */
class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state
    private val _editor = MutableStateFlow(EditorUiState())
    val editor: StateFlow<EditorUiState> = _editor

    // Lazy: ML Kit client is only created on first analysis, not at startup.
    private val detector by lazy { ObjectDetectionEngine() }
    val settingsStore = AppSettings(app)
    private val _settings = MutableStateFlow(AppSettingsState())
    val settings: StateFlow<AppSettingsState> = _settings
    /** v1.5.10 profil terdeteksi sekali + profil efektif pilihan user. */
    private val detectedProfile: PerformanceProfile =
        DevicePerformance.detect(app)
    private val _profile = MutableStateFlow(detectedProfile)
    val profile: StateFlow<PerformanceProfile> = _profile
    val detectedTier: PerfTier get() = detectedProfile.tier
    @Volatile private var thermalPolicy = ThermalPolicy(1200, 200, true)
    // Preview/result cache: key = sesi+uri+crop+preset+bucket parameter.
    // Tanpa sesi/uri, foto baru mengambil bitmap hasil foto sebelumnya.
    // Fase 1 audit: cache dibatasi byte, bukan jumlah entri — 12 bitmap
    // pratinjau 1200px bisa ~68 MB. Batas = entri profil x 3 MB.
    private val previewCache = object :
        android.util.LruCache<String, Bitmap>(12 * 3072) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            maxOf(1, value.byteCount / 1024)
    }
    val modelManager = ModelManager(app)
    private val _models = MutableStateFlow<List<ModelStatus>>(emptyList())
    val models: StateFlow<List<ModelStatus>> = _models
    private val _modelDownload = MutableStateFlow<String?>(null) // "id|progress"
    val modelDownload: StateFlow<String?> = _modelDownload
    @Volatile private var modelCancel = false
    private var modelJob: Job? = null
    fun refreshModels() {
        viewModelScope.launch(Dispatchers.Default) {
            try { _models.value = modelManager.statuses() } catch (_: Throwable) {}
        }
    }
    /** One-tap download: URL + SHA-256 are pinned in ModelCatalog. */
    fun downloadModel(model: AiModel) {
        if (modelJob?.isActive == true) return
        modelCancel = false
        _modelDownload.value = model.id + "|0"
        modelJob = viewModelScope.launch(Dispatchers.Default) {
            var msg = "Unduhan gagal"
            try {
                msg = modelManager.download(model,
                    isCancelled = { modelCancel }) { prog ->
                    _modelDownload.value = model.id + "|" + prog
                }.second
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) { /* msg stays honest */ }
            finally {
                _modelDownload.value = null
                _editor.update { it.copy(message = msg) }
                refreshModels()
            }
        }
    }

    /**
     * Download every not-yet-installed model sequentially. One failure
     * does not stop the rest; the final message reports per model.
     * Cancel stops the current download and the queue.
     */
    fun downloadAllModels() {
        if (modelJob?.isActive == true) return
        modelCancel = false
        modelJob = viewModelScope.launch(Dispatchers.Default) {
          try {
            val missing = modelManager.statuses().filter { !it.installed }.map { it.model }
            if (missing.isEmpty()) {
                _editor.update { it.copy(message = "Semua model terpasang") }
                return@launch
            }
            val results = mutableListOf<String>()
            for (model in missing) {
                if (modelCancel) {
                    results.add("${model.label}: batal")
                    continue
                }
                _modelDownload.value = model.id + "|0"
                val (ok, msg) = modelManager.download(model,
                    isCancelled = { modelCancel }) { prog ->
                    _modelDownload.value = model.id + "|" + prog
                }
                results.add(if (ok) "${model.label}: terpasang" else msg)
                refreshModels()
            }
            _editor.update { it.copy(message = "Selesai — " +
                results.joinToString("; ")) }
          } catch (ce: CancellationException) {
            throw ce
          } catch (_: Throwable) {
            _editor.update { it.copy(message = "Unduhan gagal") }
          } finally {
            _modelDownload.value = null
            refreshModels()
          }
        }
    }
    fun cancelModelDownload() { modelCancel = true }
    fun deleteModel(id: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val ok = try { modelManager.delete(id) } catch (_: Throwable) { false }
            _editor.update { it.copy(message = if (ok) "Model dihapus" else "Model tidak ditemukan") }
            refreshModels()
        }
    }
    private val tracker = SubjectTracker()
    @Volatile private var busy = false
    @Volatile private var lastAnalysisMs = 0L
    @Volatile private var userPoint: Pair<Float, Float>? = null
    private var previewJob: Job? = null
    private var editorJob: Job? = null
    // Generation tokens: closing/reopening the editor (or a newer preview
    // request) invalidates in-flight work, whose late completion must never
    // overwrite the current photo's state.
    private val editorGeneration = java.util.concurrent.atomic.AtomicInteger(0)
    private val previewGeneration = java.util.concurrent.atomic.AtomicInteger(0)

    init {
        // Fase 1 audit: OpenCV TIDAK dimuat saat startup. Dimuat lazy
        // saat editor/capture pertama membutuhkannya (openEditor dan
        // jalur stack sudah memanggil OpenCvInit.init()).
        viewModelScope.launch(Dispatchers.Default) {
            // v1.4.0: wipe settings/keys left by the removed cloud features.
            try { settingsStore.migrateLegacy() } catch (_: Throwable) {}
        }
        viewModelScope.launch {
            settingsStore.state.collect {
                _settings.value = it
                _profile.value = PerformanceLogic.resolve(
                    it.perfMode, detectedProfile)
                previewCache.trimToSize(
                    _profile.value.editorPreviewCacheEntries * 3072)
            }
        }
        refreshThermal()
        refreshModels()
    }

    fun refreshThermal() {
        try {
            val app = getApplication<Application>()
            val pm = app.getSystemService(android.content.Context.POWER_SERVICE)
                as? android.os.PowerManager
            val status = if (android.os.Build.VERSION.SDK_INT >= 29)
                pm?.currentThermalStatus ?: -1 else -1
            thermalPolicy = ThermalLogic.policy(status, pm?.isPowerSaveMode == true)
        } catch (_: Throwable) { /* keep default policy */ }
    }

    fun resetLearning() {
        viewModelScope.launch { try { settingsStore.resetLearning() } catch (_: Throwable) {} }
        _editor.update { it.copy(message = "Gaya direset") }
    }

    private fun recordLearning(key: String) {
        viewModelScope.launch(Dispatchers.Default) {
            try { settingsStore.recordLearning(key) } catch (_: Throwable) {}
        }
    }

    fun setUserPoint(x: Float, y: Float) { userPoint = x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f) }
    fun setError(msg: String?) = _state.update { it.copy(error = msg) }
    fun setLastPhoto(uri: Uri?) = _state.update { it.copy(lastPhoto = uri) }

    // ---- v1.5.6 Adaptif cahaya-rendah otomatis ----
    private val lowLight = LowLightLogic.StateMachine()
    @Volatile private var lastLuma: Float? = null
    @Volatile private var lastIso: Int? = null
    @Volatile private var lastExposureMs: Float? = null
    @Volatile private var lastLux: Float? = null
    @Volatile private var adaptiveCancel = false

    fun setHorizonAssist(on: Boolean) {
        viewModelScope.launch {
            try { settingsStore.setHorizonAssist(on) } catch (_: Throwable) {}
        }
    }

    fun setPreviewStabilize(on: Boolean) {
        viewModelScope.launch {
            try { settingsStore.setPreviewStabilize(on) } catch (_: Throwable) {}
        }
    }

    fun setPerfMode(mode: PerfMode) {
        // Terapkan seketika; DataStore mengingatnya untuk sesi berikut.
        _profile.value = PerformanceLogic.resolve(mode, detectedProfile)
        previewCache.trimToSize(_profile.value.editorPreviewCacheEntries * 3072)
        viewModelScope.launch {
            try { settingsStore.setPerfMode(mode) } catch (_: Throwable) {}
        }
    }

    fun setAdaptiveLowLight(on: Boolean) {
        viewModelScope.launch {
            try { settingsStore.setAdaptiveLowLight(on) } catch (_: Throwable) {}
        }
        if (!on) {
            lowLight.reset()
            _state.update { it.copy(adaptiveActive = false, adaptiveScore = 0f) }
        }
    }

    fun onExposureSample(iso: Int?, exposureMs: Float?) {
        if (iso != null) lastIso = iso
        if (exposureMs != null) lastExposureMs = exposureMs
        evaluateLowLight()
    }

    fun setAmbientLux(lux: Float?) {
        lastLux = lux
        evaluateLowLight()
    }

    @Volatile private var lastLowLightEvalMs = 0L
    private fun evaluateLowLight() {
        // v1.5.10: CaptureResult datang per frame preview; di profil
        // Ringan evaluasi Adaptif + update state cukup 2x/detik.
        val gate = _profile.value.exposureSampleIntervalMs
        val nowMs = System.currentTimeMillis()
        if (gate > 0 && nowMs - lastLowLightEvalMs < gate) return
        lastLowLightEvalMs = nowMs
        if (!_settings.value.adaptiveLowLight || _editor.value.open) {
            if (_state.value.adaptiveActive)
                _state.update { it.copy(adaptiveActive = false) }
            return
        }
        val active = lowLight.onSample(LowLightLogic.Sample(
            atMs = System.currentTimeMillis(), luma = lastLuma,
            iso = lastIso, exposureMs = lastExposureMs, lux = lastLux))
        val cur = _state.value
        if (cur.adaptiveActive != active ||
            kotlin.math.abs(cur.adaptiveScore - lowLight.score) > 0.02f) {
            _state.update {
                it.copy(adaptiveActive = active,
                    adaptiveScore = lowLight.score)
            }
        }
    }

    fun cancelAdaptive() { adaptiveCancel = true }
    fun beginAdaptive(): Int {
        adaptiveCancel = false
        return minOf(LowLightLogic.frameCount(_state.value.adaptiveScore),
            _profile.value.adaptiveMaxFrames)
    }
    fun adaptiveCancelled(): Boolean = adaptiveCancel
    fun setAdaptiveProgress(label: String?) =
        _state.update { it.copy(adaptiveProgress = label) }

    /** Light live analysis: only the single subject point, nothing to follow. */
    val analyzer = ImageAnalysis.Analyzer { proxy: ImageProxy ->
        val now = System.currentTimeMillis()
        if (busy || now - lastAnalysisMs < maxOf(thermalPolicy.analysisIntervalMs,
                _profile.value.analysisIntervalMs) || _editor.value.open) {
            proxy.close(); return@Analyzer
        }
        if (!viewModelScope.isActive) { proxy.close(); return@Analyzer }
        busy = true; lastAnalysisMs = now
        viewModelScope.launch(Dispatchers.Default) {
            try { analyzeLive(proxy) } catch (_: Throwable) { /* keep preview alive */ }
            finally { try { proxy.close() } catch (_: Throwable) {}; busy = false }
        }
    }

    private suspend fun analyzeLive(proxy: ImageProxy) {
        // Luminansi bidang Y hanya bila Adaptif aktif (Fase 1 audit:
        // jangan bayar sampel per frame untuk fitur yang mati).
        if (_settings.value.adaptiveLowLight) try {
            val plane = proxy.planes[0]
            val buf = plane.buffer.duplicate()
            var sum = 0L; var count = 0
            var y = 0
            while (y < proxy.height) {
                var x = 0
                val rowBase = y * plane.rowStride
                while (x < proxy.width) {
                    val idx = rowBase + x * plane.pixelStride
                    if (idx < buf.limit()) {
                        sum += buf.get(idx).toInt() and 0xFF; count++
                    }
                    x += _profile.value.lumaSampleStep
                }
                y += _profile.value.lumaSampleStep
            }
            if (count > 0) {
                lastLuma = (sum.toFloat() / count) / 255f
                evaluateLowLight()
            }
        } catch (_: Throwable) { /* sinyal opsional */ }
        val mediaImage = proxy.image ?: return
        val rotation = proxy.imageInfo.rotationDegrees
        val input = InputImage.fromMediaImage(mediaImage, rotation)
        val uprightW = if (rotation % 180 == 0) proxy.width else proxy.height
        val uprightH = if (rotation % 180 == 0) proxy.height else proxy.width
        val detected = tracker.stabilize(detector.detect(input, uprightW, uprightH))
        val up = userPoint
        val primary = if (up != null) {
            detected.minByOrNull { kotlin.math.hypot(it.box.centerX - up.first, it.box.centerY - up.second) }
                ?.takeIf { kotlin.math.hypot(it.box.centerX - up.first, it.box.centerY - up.second) < 0.4f }
                ?: detected.maxByOrNull { it.prominence() }
        } else detected.maxByOrNull { it.prominence() }
        _state.update {
            it.copy(primary = primary, status = when {
                !detector.available -> "Siap"
                primary == null -> "Siap"
                else -> "Subjek terdeteksi"
            })
        }
    }

    // ---------- Editor ----------

    fun openEditor(uri: Uri) {
        val gen = editorGeneration.incrementAndGet()
        editorJob?.cancel()
        previewJob?.cancel()
        previewGeneration.incrementAndGet()
        // Sesi baru: cache pratinjau sesi lama tidak boleh bocor.
        previewCache.evictAll()
        _editor.update { EditorUiState(sessionId = gen, open = true,
            loading = true, sourceUri = uri) }
        editorJob = viewModelScope.launch(Dispatchers.Default) {
            val app = getApplication<Application>()
            // The editor may open before the init launched in init{} lands;
            // without this the first photo silently uses luma fallback
            // features (no horizon) while the summary still claims CLAHE.
            OpenCvInit.init()
            val bmp = PhotoStore.loadBitmap(app, uri,
                maxDim = _profile.value.editorSourceMaxDim)
            if (gen != editorGeneration.get()) { bmp?.recycle(); return@launch }
            if (bmp == null) {
                _editor.update {
                    if (gen == editorGeneration.get())
                        it.copy(loading = false, message = "Foto tidak bisa dibuka")
                    else it
                }
                return@launch
            }
            val subjects = detector.detectBitmap(bmp)
            if (gen != editorGeneration.get()) { bmp.recycle(); return@launch }
            val features = ImageFeatureExtractor.extract(bmp)
            val colorRec = try { ColorIntelligenceEngine.recommend(bmp) } catch (_: Throwable) { null }
            val primary = subjects.maxByOrNull { it.prominence() }
            val aspect = _editor.value.aspect
            val candidates = CropEngine.generate(
                primary, features, bmp.width.toFloat() / bmp.height, aspect)
            var applied = false
            _editor.update {
                applied = false
                if (gen == editorGeneration.get() && it.sourceUri == uri) {
                    applied = true
                    it.copy(loading = false, sourceBitmap = bmp, subjects = subjects,
                        primary = primary, features = features, candidates = candidates, colorRecommendation = colorRec,
                        message = if (primary == null)
                            "Subjek belum jelas — pilih manual"
                        else null)
                } else it
            }
            if (!applied) { bmp.recycle(); return@launch }
            refreshPreview()
        }
        // v1.5.2: a detector/extract failure must not leave the editor
        // on a loading spinner forever (same stuck-state class).
        editorJob?.invokeOnCompletion { cause ->
            if (cause != null && cause !is CancellationException &&
                gen == editorGeneration.get()) {
                _editor.update {
                    if (it.loading) it.copy(loading = false,
                        message = "Foto tidak bisa dibuka") else it
                }
            }
        }
    }

    fun closeEditor() {
        editorGeneration.incrementAndGet()
        aiCancel = true
        aiJob?.cancel()
        editorJob?.cancel()
        previewJob?.cancel()
        previewGeneration.incrementAndGet()
        previewCache.evictAll()
        val old = _editor.value
        _editor.value = EditorUiState()
        old.previewBitmap?.recycle()
        old.originalCropBitmap?.recycle()
        old.sourceBitmap?.recycle()
    }

    fun setEditorMessage(msg: String?) = _editor.update { it.copy(message = msg) }

    fun selectStyle(style: CandidateStyle) {
        recordLearning("style:" + style.name)
        _editor.update { it.copy(selectedStyle = style, manualCrop = null, saved = null, aiResult = null) }
        refreshPreview()
    }

    fun selectPreset(preset: EnhancePreset) {
        recordLearning("preset:" + preset.name)
        _editor.update { it.copy(preset = preset, saved = null, aiResult = null) }
        refreshPreview()
    }

    fun selectPlatform(platform: PlatformPreset) {
        val e = _editor.value
        _editor.update { it.copy(platform = platform, saved = null, aiResult = null) }
        if (platform != PlatformPreset.NONE && e.aspect != platform.aspect) {
            selectAspect(platform.aspect)
        } else refreshPreview()
    }

    // ---------- Fitur AI di perangkat (v1.4.0) ----------

    @Volatile private var aiCancel = false
    private var aiJob: Job? = null

    /**
     * Batal: flag the engine (checked between tiles / before fallback)
     * and say so immediately, so the button visibly works even while
     * the tile in flight finishes. State is cleared in the run's
     * finally block, whatever happens.
     */
    fun cancelAi() {
        if (_editor.value.aiBusy == null) return
        aiCancel = true
        _editor.update {
            if (it.aiBusy != null) it.copy(aiCancelling = true, message = "Membatalkan…")
            else it
        }
    }

    fun clearAiResult() {
        _editor.update { it.copy(aiResult = null, saved = null,
            message = "Hasil dibuang") }
    }

    private fun modelFile(id: String): java.io.File? =
        com.df4tech.frameai.data.ModelCatalog.byId(id)
            ?.let { modelManager.installedFile(it) }

    /**
     * Run one AI feature on the cropped+enhanced photo. Kinds:
     * upscale (Real-ESRGAN / OpenCV 2x), denoise (SCUNet / OpenCV),
     * deblur (NAFNet / OpenCV sharpen), colorize (DDColor, no fake
     * fallback), inpaint (edge-distractor removal, OpenCV Telea).
     * The result message always names the model or fallback used.
     * Busy label + progress + cancel live in EditorUiState.
     */
    fun runAiFeature(kind: String) {
        val e = _editor.value
        val bmp = e.sourceBitmap ?: return
        val crop = e.activeCrop ?: return
        val f = e.features ?: return
        if (e.aiBusy != null) return
        val label = when (kind) {
            "upscale" -> "Upscale"; "denoise" -> "Denoise"
            "deblur" -> "Deblur"; "colorize" -> "Colorize"
            "inpaint" -> "Hapus pengganggu"; else -> kind
        }
        aiCancel = false
        // v1.5.17: mulai dari tahap persiapan (1%), bukan 0% diam.
        _editor.update { it.copy(aiBusy = kind,
            aiProgress = AiMath.AI_PREP_LOAD,
            aiCancelling = false, message = if (
                _profile.value.tier == PerfTier.RINGAN)
                "$label… · profil Ringan, model besar bisa lambat"
            else "$label…") }
        val gen = editorGeneration.get()
        aiJob = viewModelScope.launch(Dispatchers.Default) {
            var cropped: Bitmap? = null
            var work: Bitmap? = null
            var out: Bitmap? = null
            var note = ""
            // v1.5.2: try/catch/finally around everything. Before, an
            // exception/OOM outside the engines' own catches left
            // aiBusy set forever: progress stuck at 0%, Batal and
            // Simpan dead until the editor was closed.
            var fullSrc: Bitmap? = null
            // Progress tampil bertahap + monoton (AiMath): persiapan
            // 1-5%, engine 0..1 dipetakan ke 5-98%. Didefinisikan di
            // sini supaya fase muat/crop pun melapor, bukan diam 0%.
            val stage: (Float) -> Unit = { p ->
                _editor.update { cur ->
                    if (cur.aiBusy == kind) cur.copy(
                        aiProgress = AiMath.monotonicProgress(cur.aiProgress, p))
                    else cur
                }
            }
            val progress: (Float) -> Unit = { p ->
                stage(AiMath.engineProgress(p))
            }
            try {
                // v1.5.6: AI bekerja dari crop resolusi penuh (cap
                // 6000), bukan bitmap editor 1600px yang membuang
                // detail sebelum model/fallback berjalan.
                stage(AiMath.AI_PREP_LOAD)
                val srcBmp = e.sourceUri?.let { uri ->
                    PhotoStore.loadBitmap(getApplication(), uri, maxDim = _profile.value.fullResMaxDim)
                }?.also { fullSrc = it } ?: bmp
                stage(AiMath.AI_PREP_CROP)
                cropped = EnhanceEngine.cropAndEnhance(srcBmp, crop, currentParams(f, e))
                stage(AiMath.AI_ENGINE_START)
                if (cropped == null) {
                    note = "Crop tidak bisa disiapkan"
                } else if (aiCancel) {
                    note = "$label dibatalkan"
                } else {
                    // Working copy capped for RAM; upscale keeps its own cap.
                    val w = if (kind == "upscale" || kind == "inpaint") cropped
                        else capWork(cropped)
                    work = w
                    val cappedNote = if (w !== cropped)
                        " (dibatasi ${_profile.value.aiWorkMaxLong}px)" else ""
                    when (kind) {
                        "upscale" -> {
                            val file = modelFile("realesrgan-x4v3")
                            val r = file?.let {
                                OnnxUpscale.upscale(it, cropped, { aiCancel }, progress,
                                    threads = _profile.value.aiThreads,
                                    tile = _profile.value.upscaleTile,
                                    overlap = _profile.value.upscaleOverlap,
                                    maxInput = _profile.value.upscaleMaxInput)
                            }
                            when (AiMath.upscaleAction(
                                cancelled = aiCancel || r?.cancelled == true,
                                aiOk = r?.bitmap != null)) {
                                AiMath.UpscaleAction.USE_AI -> {
                                    out = r?.bitmap
                                    note = "Upscale AI selesai (Real-ESRGAN) • " +
                                        "${r?.outputW}×${r?.outputH}" +
                                        if (r?.capped == true)
                                            " (dibatasi ${_profile.value.upscaleMaxInput * 4}px)"
                                        else ""
                                }
                                AiMath.UpscaleAction.CANCELLED -> {
                                    r?.bitmap?.recycle()
                                    note = "Upscale dibatalkan"
                                }
                                AiMath.UpscaleAction.FALLBACK -> {
                                    note = if (file == null)
                                        "Upscale 2x (OpenCV) — unduh Real-ESRGAN untuk AI"
                                    else "Upscale 2x (OpenCV) — ${r?.note}"
                                    // Fallback OpenCV satu panggilan:
                                    // laporkan tahapnya, jangan diam.
                                    progress(0.3f)
                                    out = OfflineEngine.upscale2x(cropped)
                                    progress(0.95f)
                                    if (out == null) note = "Upscale gagal"
                                }
                            }
                        }
                        "denoise" -> {
                            val file = modelFile("scunet")
                            val r = file?.let {
                                OnnxModels.denoise(it, w, { aiCancel }, progress,
                                    threads = _profile.value.aiThreads,
                                    tileSize = _profile.value.aiTile,
                                    overlap = _profile.value.aiTileOverlap)
                            }
                            if (r?.bitmap != null) {
                                note = "Denoise AI selesai (SCUNet)$cappedNote"
                                out = r.bitmap
                            } else if (r?.note == "Dibatalkan" || aiCancel) {
                                note = "Denoise dibatalkan"
                            } else {
                                note = if (file == null)
                                    "Denoise selesai (OpenCV) — unduh SCUNet untuk AI"
                                else "Denoise selesai (OpenCV) — ${r?.note}"
                                progress(0.3f)
                                out = OfflineEngine.denoiseStrong(w)
                                progress(0.95f)
                                if (out == null) note = "Denoise gagal"
                            }
                        }
                        "deblur" -> {
                            val file = modelFile("nafnet")
                            val r = file?.let {
                                OnnxModels.deblur(it, w, { aiCancel }, progress,
                                    threads = _profile.value.aiThreads)
                            }
                            if (r?.bitmap != null) {
                                note = "Deblur AI selesai (NAFNet)$cappedNote"
                                out = r.bitmap
                            } else if (r?.note == "Dibatalkan" || aiCancel) {
                                note = "Deblur dibatalkan"
                            } else {
                                note = if (file == null)
                                    "Deblur OpenCV selesai — unduh NAFNet untuk AI"
                                else "Deblur OpenCV selesai — ${r?.note}"
                                progress(0.3f)
                                out = OfflineEngine.sharpenLight(w)
                                progress(0.95f)
                                if (out == null) note = "Deblur gagal"
                            }
                        }
                        "colorize" -> {
                            val file = modelFile("ddcolor-tiny")
                            if (file == null) {
                                note = "Unduh DDColor dulu untuk colorize"
                            } else {
                                val r = OnnxModels.colorize(
                                    file, w, { aiCancel }, progress,
                                    threads = _profile.value.aiThreads)
                                if (r.bitmap != null) {
                                    note = "Colorize AI selesai (DDColor)$cappedNote"
                                    out = r.bitmap
                                } else note = if (r.note == "Dibatalkan" || aiCancel)
                                    "Colorize dibatalkan"
                                else "Colorize gagal — ${r.note}"
                            }
                        }
                        "inpaint" -> {
                            // Single OpenCV call, no tiles: staged progress,
                            // cancel honored before it starts and its result
                            // discarded if Batal lands while it runs.
                            progress(0.2f)
                            val d = OfflineEngine.edgeDistractors(e.subjects, e.primary)
                                .firstOrNull()
                            if (d == null) note = "Tidak ada pengganggu di tepi"
                            else if (aiCancel) note = "Hapus pengganggu dibatalkan"
                            else {
                                progress(0.5f)
                                val local = NormRect(
                                    ((d.box.left - crop.left) / crop.width).coerceIn(0f, 1f),
                                    ((d.box.top - crop.top) / crop.height).coerceIn(0f, 1f),
                                    ((d.box.right - crop.left) / crop.width).coerceIn(0f, 1f),
                                    ((d.box.bottom - crop.top) / crop.height).coerceIn(0f, 1f))
                                val res = OfflineEngine.inpaintBox(cropped, local)
                                progress(0.95f)
                                if (aiCancel) {
                                    res?.recycle()
                                    note = "Hapus pengganggu dibatalkan"
                                } else {
                                    note = if (res != null)
                                        "Pengganggu dihapus (OpenCV)"
                                    else "Hapus pengganggu gagal"
                                    out = res
                                }
                            }
                        }
                        else -> note = "Fitur tidak dikenal"
                    }
                }
            } catch (ce: CancellationException) {
                out?.recycle(); out = null
                note = "$label dibatalkan"
                throw ce
            } catch (t: Throwable) {
                out?.recycle(); out = null
                note = "$label gagal — " +
                    (t.message?.take(80) ?: t.javaClass.simpleName)
            } finally {
                if (fullSrc != null && fullSrc !== bmp && fullSrc !== cropped &&
                    fullSrc !== out) fullSrc?.recycle()
                if (work != null && work !== cropped && work !== out) work.recycle()
                if (cropped != null && cropped !== bmp && cropped !== out)
                    cropped.recycle()
                var applied = false
                _editor.update { cur ->
                    // Frame/params changed while AI ran: the result
                    // belongs to the old frame — discarding it beats
                    // saving the wrong photo (same guard as saveResult).
                    val stale = cur.activeCrop != crop ||
                        cur.detailAmount != e.detailAmount ||
                        cur.intensity != e.intensity || cur.preset != e.preset ||
                        cur.aspect != e.aspect ||
                        cur.selectedStyle != e.selectedStyle
                    if (gen == editorGeneration.get() && cur.open && !stale) {
                        applied = true
                        if (out != null) cur.copy(aiBusy = null, aiProgress = null,
                            aiCancelling = false, aiResult = out, saved = null,
                            message = note)
                        else cur.copy(aiBusy = null, aiProgress = null,
                            aiCancelling = false,
                            message = note.ifBlank { "Gagal diproses" })
                    } else if (gen == editorGeneration.get() && cur.open) {
                        cur.copy(aiBusy = null, aiProgress = null,
                            aiCancelling = false,
                            message = if (out != null)
                                "Frame berubah — hasil AI dibuang" else note)
                    } else cur
                }
                if (!applied) out?.recycle()
            }
        }
    }


    /**
     * v1.5.6 penumpukan Adaptif: selaraskan burst (geser integer dari
     * bidang kecil), rata-rata berbobot float menekan noise tanpa
     * mengaburkan tekstur selaras. Frame goyang ditolak; <2 frame
     * selaras = fallback frame tunggal tertajam, pesan jujur.
     * Frame antara dihapus; hasil tersimpan Pictures/LARAS.
     * Kembalikan (uri hasil, catatan) atau (null, alasan).
     */
    suspend fun stackBurst(uris: List<Uri>): Pair<Uri?, String> =
        withContext(Dispatchers.Default) {
            val app = getApplication<Application>()
            if (uris.isEmpty()) return@withContext null to "Tidak ada frame"
            if (uris.size == 1) return@withContext uris[0] to "Satu frame"
            setAdaptiveProgress("Adaptif · menumpuk ${uris.size} frame")
            val bitmaps = mutableListOf<Bitmap>()
            try {
                for (uri in uris) {
                    if (adaptiveCancel) break
                    PhotoStore.loadBitmap(app, uri, maxDim = _profile.value.fullResMaxDim)
                        ?.let { bitmaps += it }
                }
                if (bitmaps.size < 2) {
                    return@withContext uris[0] to
                        "Adaptif gagal membaca frame — memakai jepret tunggal"
                }
                OpenCvInit.init()
                val ref = bitmaps[0]
                // Bidang luminansi kecil untuk estimasi geser.
                fun smallPlane(b: Bitmap): Triple<FloatArray, Int, Int> {
                    val scale = 320f / maxOf(b.width, b.height)
                    val w = (b.width * scale).toInt().coerceAtLeast(8)
                    val h = (b.height * scale).toInt().coerceAtLeast(8)
                    val small = Bitmap.createScaledBitmap(b, w, h, true)
                    val px = IntArray(w * h)
                    small.getPixels(px, 0, w, 0, 0, w, h)
                    if (small !== b) small.recycle()
                    val plane = FloatArray(w * h) { i ->
                        val c = px[i]
                        0.299f * ((c shr 16) and 0xFF) +
                            0.587f * ((c shr 8) and 0xFF) +
                            0.114f * (c and 0xFF)
                    }
                    return Triple(plane, w, h)
                }
                val (refPlane, sw, sh) = smallPlane(ref)
                val scaleToFull = ref.width.toFloat() / sw
                val accepted = mutableListOf<Pair<Bitmap, Pair<Int, Int>>>()
                accepted += ref to (0 to 0)
                for (b in bitmaps.drop(1)) {
                    if (adaptiveCancel) break
                    if (b.width != ref.width || b.height != ref.height) continue
                    val (plane, pw, ph) = smallPlane(b)
                    if (pw != sw || ph != sh) continue
                    val shift = StackMath.estimateShift(refPlane, plane, sw, sh)
                        ?: continue // goyang: tolak frame ini
                    accepted += b to ((shift.first * scaleToFull).toInt() to
                        (shift.second * scaleToFull).toInt())
                }
                if (accepted.size < 2 || adaptiveCancel) {
                    // Fallback: frame tertajam tunggal, sisanya dihapus.
                    var bestIdx = 0; var bestSharp = -1f
                    bitmaps.forEachIndexed { i, b ->
                        val sharp = try {
                            ImageFeatureExtractor.extract(b).sharpness
                        } catch (_: Throwable) { 0f }
                        if (sharp > bestSharp) { bestSharp = sharp; bestIdx = i }
                    }
                    uris.forEachIndexed { i, uri ->
                        if (i != bestIdx) try {
                            app.contentResolver.delete(uri, null, null)
                        } catch (_: Throwable) {}
                    }
                    return@withContext uris[bestIdx] to
                        if (adaptiveCancel) "Adaptif dibatalkan — memakai satu frame"
                        else "Terlalu goyang untuk ditumpuk — memakai frame tertajam"
                }
                // Rata-rata berbobot float via OpenCV.
                val stacked: Bitmap? = if (OpenCvInit.ready) {
                    try {
                        val acc = org.opencv.core.Mat(
                            ref.height, ref.width, org.opencv.core.CvType.CV_32FC3,
                            org.opencv.core.Scalar(0.0, 0.0, 0.0))
                        var totalW = 0.0
                        for ((b, shift) in accepted) {
                            val rgba = org.opencv.core.Mat()
                            val bgr = org.opencv.core.Mat()
                            val shifted = org.opencv.core.Mat()
                            val f = org.opencv.core.Mat()
                            try {
                                org.opencv.android.Utils.bitmapToMat(b, rgba)
                                org.opencv.imgproc.Imgproc.cvtColor(rgba, bgr,
                                    org.opencv.imgproc.Imgproc.COLOR_RGBA2BGR)
                                val m = org.opencv.core.Mat(2, 3,
                                    org.opencv.core.CvType.CV_64FC1)
                                // Geser balik: konten img bergeser
                                // (dx,dy) terhadap ref, warp -dx,-dy.
                                m.put(0, 0, 1.0, 0.0, -shift.first.toDouble(),
                                    0.0, 1.0, -shift.second.toDouble())
                                org.opencv.imgproc.Imgproc.warpAffine(bgr, shifted, m,
                                    org.opencv.core.Size(ref.width.toDouble(),
                                        ref.height.toDouble()),
                                    org.opencv.imgproc.Imgproc.INTER_LINEAR,
                                    org.opencv.core.Core.BORDER_REPLICATE,
                                    org.opencv.core.Scalar(0.0, 0.0, 0.0))
                                m.release()
                                shifted.convertTo(f, org.opencv.core.CvType.CV_32FC3)
                                val wgt = if (b === ref) 1.0 else 0.9
                                org.opencv.core.Core.addWeighted(
                                    acc, 1.0, f, wgt, 0.0, acc)
                                totalW += wgt
                            } finally {
                                rgba.release(); bgr.release()
                                shifted.release(); f.release()
                            }
                        }
                        org.opencv.core.Core.multiply(acc,
                            org.opencv.core.Scalar.all(1.0 / totalW), acc)
                        val out8 = org.opencv.core.Mat()
                        acc.convertTo(out8, org.opencv.core.CvType.CV_8UC3)
                        val outRgba = org.opencv.core.Mat()
                        org.opencv.imgproc.Imgproc.cvtColor(out8, outRgba,
                            org.opencv.imgproc.Imgproc.COLOR_BGR2RGBA)
                        val out = Bitmap.createBitmap(ref.width, ref.height,
                            Bitmap.Config.ARGB_8888)
                        org.opencv.android.Utils.matToBitmap(outRgba, out)
                        acc.release(); out8.release(); outRgba.release()
                        out
                    } catch (_: Throwable) { null }
                } else null
                if (stacked == null) {
                    return@withContext uris[0] to
                        "Penumpukan gagal — memakai jepret tunggal"
                }
                val saved = PhotoStore.saveJpeg(app, stacked,
                    "LARAS Adaptif cahaya rendah ${accepted.size} frame")
                stacked.recycle()
                if (saved == null) {
                    return@withContext uris[0] to
                        "Hasil tumpuk gagal disimpan — memakai jepret tunggal"
                }
                // Frame antara tidak lagi dibutuhkan.
                uris.forEach { uri ->
                    try { app.contentResolver.delete(uri, null, null) }
                    catch (_: Throwable) {}
                }
                saved.uri to "Adaptif · ${accepted.size} frame ditumpuk"
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                uris[0] to "Adaptif gagal — memakai jepret tunggal"
            } finally {
                bitmaps.forEach { try { it.recycle() } catch (_: Throwable) {} }
                setAdaptiveProgress(null)
            }
        }

    /** Downscale a working copy so the long side fits the AI cap. */
    private fun capWork(bmp: Bitmap): Bitmap {
        val (w, h) = AiMath.capLongSide(bmp.width, bmp.height,
            _profile.value.aiWorkMaxLong)
        if (w == bmp.width && h == bmp.height) return bmp
        return try { Bitmap.createScaledBitmap(bmp, w, h, true) }
            catch (_: Throwable) { bmp }
    }

    // ---------- Hapus objek (LaMa, coret manual) ----------

    fun setEraseMode(on: Boolean) {
        _editor.update { it.copy(eraseMode = on,
            eraseStrokes = if (on) it.eraseStrokes else emptyList(),
            message = if (on) "Coret objek yang mau dihapus" else it.message) }
    }

    fun addEraseStroke(stroke: AiMath.Stroke) {
        if (stroke.points.isEmpty()) return
        _editor.update { it.copy(eraseStrokes = it.eraseStrokes + stroke) }
    }

    fun clearEraseStrokes() = _editor.update { it.copy(eraseStrokes = emptyList()) }

    fun setBrushRadius(r: Float) =
        _editor.update { it.copy(brushRadius = r.coerceIn(0.012f, 0.12f)) }

    /** Apply the brush mask through LaMa on the cropped+enhanced photo. */
    fun applyErase() {
        val e = _editor.value
        val bmp = e.sourceBitmap ?: return
        val crop = e.activeCrop ?: return
        val f = e.features ?: return
        if (e.aiBusy != null) return
        if (e.eraseStrokes.isEmpty()) {
            _editor.update { it.copy(message = "Coret dulu objeknya") }
            return
        }
        val file = modelFile("lama")
        if (file == null) {
            _editor.update { it.copy(message = "Unduh LaMa dulu untuk hapus objek") }
            return
        }
        aiCancel = false
        _editor.update { it.copy(aiBusy = "erase",
            aiProgress = AiMath.AI_PREP_LOAD,
            aiCancelling = false, message = "Hapus objek…") }
        val gen = editorGeneration.get()
        val strokes = e.eraseStrokes
        aiJob = viewModelScope.launch(Dispatchers.Default) {
            var cropped: Bitmap? = null
            var work: Bitmap? = null
            var out: Bitmap? = null
            var note = ""
            // Same v1.5.2 guarantee as runAiFeature: aiBusy/aiProgress
            // always reset, even on exception/OOM.
            var fullSrc: Bitmap? = null
            val stage: (Float) -> Unit = { p ->
                _editor.update { cur ->
                    if (cur.aiBusy == "erase") cur.copy(
                        aiProgress = AiMath.monotonicProgress(cur.aiProgress, p))
                    else cur
                }
            }
            try {
                // v1.5.6: AI bekerja dari crop resolusi penuh (cap
                // 6000), bukan bitmap editor 1600px yang membuang
                // detail sebelum model/fallback berjalan.
                stage(AiMath.AI_PREP_LOAD)
                val srcBmp = e.sourceUri?.let { uri ->
                    PhotoStore.loadBitmap(getApplication(), uri, maxDim = _profile.value.fullResMaxDim)
                }?.also { fullSrc = it } ?: bmp
                stage(AiMath.AI_PREP_CROP)
                cropped = EnhanceEngine.cropAndEnhance(srcBmp, crop, currentParams(f, e))
                stage(AiMath.AI_ENGINE_START)
                if (cropped == null) {
                    note = "Crop tidak bisa disiapkan"
                } else if (aiCancel) {
                    note = "Hapus objek dibatalkan"
                } else {
                    val w = capWork(cropped)
                    work = w
                    val mask = AiMath.rasterizeStrokes(strokes, w.width, w.height)
                    val r = OnnxModels.erase(file, w, mask, { aiCancel },
                        threads = _profile.value.aiThreads) { p ->
                        stage(AiMath.engineProgress(p))
                    }
                    if (r.bitmap != null) {
                        note = "Objek dihapus (LaMa)" +
                            if (w !== cropped)
                                " (dibatasi ${_profile.value.aiWorkMaxLong}px)" else ""
                        out = r.bitmap
                    } else note = if (r.note == "Dibatalkan" || aiCancel)
                        "Hapus objek dibatalkan" else "Hapus objek gagal — ${r.note}"
                }
            } catch (ce: CancellationException) {
                out?.recycle(); out = null
                note = "Hapus objek dibatalkan"
                throw ce
            } catch (t: Throwable) {
                out?.recycle(); out = null
                note = "Hapus objek gagal — " +
                    (t.message?.take(80) ?: t.javaClass.simpleName)
            } finally {
                if (fullSrc != null && fullSrc !== bmp && fullSrc !== cropped &&
                    fullSrc !== out) fullSrc?.recycle()
                if (work != null && work !== cropped && work !== out) work.recycle()
                if (cropped != null && cropped !== bmp && cropped !== out)
                    cropped.recycle()
                var applied = false
                _editor.update { cur ->
                    val stale = cur.activeCrop != crop ||
                        cur.detailAmount != e.detailAmount ||
                        cur.intensity != e.intensity || cur.preset != e.preset ||
                        cur.aspect != e.aspect ||
                        cur.selectedStyle != e.selectedStyle
                    if (gen == editorGeneration.get() && cur.open && !stale) {
                        applied = true
                        if (out != null) cur.copy(aiBusy = null, aiProgress = null,
                            aiCancelling = false, aiResult = out, saved = null,
                            eraseMode = false, eraseStrokes = emptyList(),
                            message = note)
                        else cur.copy(aiBusy = null, aiProgress = null,
                            aiCancelling = false, message = note)
                    } else if (gen == editorGeneration.get() && cur.open) {
                        cur.copy(aiBusy = null, aiProgress = null,
                            aiCancelling = false,
                            message = if (out != null)
                                "Frame berubah — hasil AI dibuang" else note)
                    } else cur
                }
                if (!applied) out?.recycle()
            }
        }
    }

    private fun currentParams(f: SceneFeatures, e: EditorUiState): EnhanceParams {
        val manual = PresetPlanner.apply(
            EnhancePlanner.plan(f, e.intensity), e.preset, f, e.intensity)
        val rec = e.colorRecommendation
        // Slider Detail user menang di kedua mode warna.
        if (!e.colorModeAi || rec == null)
            return manual.copy(detailAmount = e.detailAmount)
        // Jalur parameter AI di atas basis netral (bukan ditumpuk di atas
        // koreksi planner agar tidak dobel); sharpen/denoise/straighten
        // tetap dari planner karena statistik warna tidak mengukurnya.
        val neutral = EnhanceParams(
            exposureGain = 1f, contrastGain = 1f,
            claheClip = manual.claheClip * 0.5f,
            saturationGain = 1f, redGain = 1f, greenGain = 1f, blueGain = 1f,
            sharpenAmount = manual.sharpenAmount,
            denoiseStrength = manual.denoiseStrength,
            straightenDeg = manual.straightenDeg,
            summary = rec.explanationId,
            vibranceAmount = 0.22f * e.intensity,
            curveAmount = 0.28f * e.intensity)
        val ai = rec.params.applyTo(neutral, rec.stats, scale = e.intensity)
        return ai.copy(
            exposureGain = (ai.exposureGain * (1f + e.aiExposureOffset)).coerceIn(0.5f, 1.9f),
            saturationGain = if (e.preset == EnhancePreset.MONO) 0f
                else (ai.saturationGain * (1f + e.aiColorOffset)).coerceIn(0f, 1.8f),
            contrastGain = (ai.contrastGain * (1f + e.aiContrastOffset)).coerceIn(0.8f, 1.3f),
            detailAmount = e.detailAmount)
    }

    fun selectAspect(aspect: AspectChoice) {
        val e = _editor.value
        val bmp = e.sourceBitmap ?: return
        val f = e.features ?: return
        val candidates = CropEngine.generate(
            e.primary, f, bmp.width.toFloat() / bmp.height, aspect)
        _editor.update { it.copy(aspect = aspect, candidates = candidates, manualCrop = null, saved = null, aiResult = null) }
        refreshPreview()
    }

    fun setDetailAmount(v: Float) {
        _editor.update { it.copy(detailAmount = v.coerceIn(0f, 1f),
            saved = null, aiResult = null) }
        refreshPreview(debounceMs = 120)
    }

    fun setIntensity(v: Float) {
        _editor.update { it.copy(intensity = v.coerceIn(0f, 1f), saved = null, aiResult = null) }
        refreshPreview(debounceMs = 120)
    }

    /** Mode warna Manual|AI: switching reversibel, preferensi manual utuh. */
    fun setColorModeAi(ai: Boolean) {
        _editor.update { it.copy(colorModeAi = ai, saved = null, aiResult = null) }
        refreshPreview()
    }
    /** Terima rekomendasi AI: preset + intensitas saran, tetap bisa diubah. */
    fun acceptColorRecommendation() {
        val rec = _editor.value.colorRecommendation ?: return
        _editor.update { it.copy(colorModeAi = true, preset = rec.suggestedPreset,
            intensity = rec.suggestedIntensity, aiExposureOffset = 0f,
            aiColorOffset = 0f, aiContrastOffset = 0f, saved = null, aiResult = null,
            message = "Rekomendasi AI diterapkan") }
        refreshPreview()
    }
    fun resetColorAdjustments() {
        _editor.update { it.copy(aiExposureOffset = 0f, aiColorOffset = 0f,
            aiContrastOffset = 0f, saved = null, aiResult = null) }
        refreshPreview()
    }
    fun setAiOffsets(exposure: Float? = null, color: Float? = null, contrast: Float? = null) {
        _editor.update { it.copy(
            aiExposureOffset = (exposure ?: it.aiExposureOffset).coerceIn(-0.5f, 0.5f),
            aiColorOffset = (color ?: it.aiColorOffset).coerceIn(-0.5f, 0.5f),
            aiContrastOffset = (contrast ?: it.aiContrastOffset).coerceIn(-0.5f, 0.5f),
            saved = null, aiResult = null) }
        refreshPreview(debounceMs = 120)
    }

    fun setPickSubjectMode(on: Boolean) = _editor.update { it.copy(pickSubjectMode = on) }

    /** Tap-to-choose subject in the editor: nearest detection, or a point subject. */
    fun pickSubjectAt(x: Float, y: Float) {
        val e = _editor.value
        val bmp = e.sourceBitmap ?: return
        val f = e.features ?: return
        val nearest = e.subjects.minByOrNull {
            kotlin.math.hypot(it.box.centerX - x, it.box.centerY - y)
        }?.takeIf { kotlin.math.hypot(it.box.centerX - x, it.box.centerY - y) < 0.35f }
        val primary = nearest ?: DetectedSubject(
            NormRect((x - 0.12f).coerceIn(0f, 0.76f), (y - 0.16f).coerceIn(0f, 0.68f),
                (x + 0.12f).coerceIn(0.24f, 1f), (y + 0.16f).coerceIn(0.32f, 1f)),
            "pilihan manual", 0.6f)
        val candidates = CropEngine.generate(
            primary, f, bmp.width.toFloat() / bmp.height, e.aspect)
        _editor.update {
            it.copy(primary = primary, candidates = candidates, manualCrop = null,
                pickSubjectMode = false, saved = null,
                message = if (nearest == null) "Subjek dipilih" else null)
        }
        refreshPreview()
    }

    fun dragCrop(dx: Float, dy: Float) {
        val e = _editor.value
        val crop = e.activeCrop ?: return
        _editor.update { it.copy(manualCrop = CropEngine.moveCrop(crop, dx, dy), saved = null, aiResult = null) }
        refreshPreview(debounceMs = 80)
    }

    fun pinchCrop(factor: Float) {
        val e = _editor.value
        val bmp = e.sourceBitmap ?: return
        val crop = e.activeCrop ?: return
        val scaled = CropEngine.scaleCrop(
            crop, factor, bmp.width.toFloat() / bmp.height, e.aspect)
        _editor.update { it.copy(manualCrop = scaled, saved = null, aiResult = null) }
        refreshPreview(debounceMs = 80)
    }

    fun resetManualCrop() {
        _editor.update { it.copy(manualCrop = null, saved = null) }
        refreshPreview()
    }

    private fun refreshPreview(debounceMs: Long = 0) {
        val gen = previewGeneration.incrementAndGet()
        previewJob?.cancel()
        previewJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                if (debounceMs > 0) delay(debounceMs)
                val e = _editor.value
                val bmp = e.sourceBitmap ?: return@launch
                val crop = e.activeCrop ?: return@launch
                val f = e.features ?: return@launch
                val params = currentParams(f, e)
                val t0 = System.nanoTime()
                // Preview on a downscaled copy (thermal-adaptive); export stays full-res.
                val previewSrc = downscaleForPreview(bmp)
                val cacheKey = PreviewCacheKey.build(
                    sessionId = e.sessionId,
                    sourceUri = e.sourceUri?.toString(),
                    cropLeft = crop.left, cropTop = crop.top,
                    cropWidth = crop.width, cropHeight = crop.height,
                    presetName = e.preset.name,
                    colorModeAi = e.colorModeAi,
                    intensityBucket = (e.intensity * 20).toInt(),
                    aiExposureBucket = (e.aiExposureOffset * 20).toInt(),
                    aiColorBucket = (e.aiColorOffset * 20).toInt(),
                    aiContrastBucket = (e.aiContrastOffset * 20).toInt(),
                    detailBucket = (e.detailAmount * 20).toInt(),
                    previewWidth = previewSrc.width)
                val cached = previewCache.get(cacheKey)
                val enhanced = cached ?: EnhanceEngine.cropAndEnhance(previewSrc, crop, params)
                    ?.also {
                        previewCache.put(cacheKey, it)
                        previewCache.trimToSize(
                            _profile.value.editorPreviewCacheEntries * 3072)
                    }
                val original = EnhanceEngine.cropBitmap(previewSrc, crop)
                val ms = (System.nanoTime() - t0) / 1_000_000
                if (previewSrc !== bmp) previewSrc.recycle()
                // Cancellation cannot stop the OpenCV work above, so a stale
                // job can finish after a newer one; only the latest generation
                // may publish. Replaced bitmaps are NOT recycled here: the UI
                // may still be drawing them on the main thread, and recycling
                // from this background thread crashes with "trying to use a
                // recycled bitmap". GC reclaims them.
                var applied = false
                _editor.update {
                    applied = false
                    if (gen == previewGeneration.get() && it.sourceBitmap === bmp &&
                        it.sessionId == e.sessionId && it.sourceUri == e.sourceUri) {
                        applied = true
                        it.copy(params = params, previewBitmap = enhanced,
                            originalCropBitmap = original, previewMs = ms)
                    } else it
                }
                if (!applied) { original?.recycle() } // enhanced may live in cache
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Preview failure keeps the previous frame; the
                // editor must never crash on a slider drag.
            }
        }
    }

    private fun downscaleForPreview(bmp: Bitmap): Bitmap {
        val maxDim = minOf(thermalPolicy.previewMaxDim,
            _profile.value.editorPreviewMaxDim)
        val longEdge = maxOf(bmp.width, bmp.height)
        if (longEdge <= maxDim) return bmp
        val scale = maxDim.toFloat() / longEdge
        return try {
            Bitmap.createScaledBitmap(bmp,
                (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1), true)
        } catch (_: Throwable) { bmp }
    }

    /** Full-resolution export: original stays untouched, result is a new file. */
    fun saveResult() {
        val e = _editor.value
        // v1.5.2: never save silently while AI is running — the file
        // would be the non-AI version (or compete for CPU/RAM with
        // inference) while the user believes it is the AI result.
        if (e.aiBusy != null) {
            _editor.update {
                it.copy(message = "Tunggu proses AI selesai atau batalkan dulu")
            }
            return
        }
        val uri = e.sourceUri ?: return
        val crop = e.activeCrop ?: return
        val f = e.features ?: return
        if (e.saving) return
        val gen = editorGeneration.get()
        _editor.update { it.copy(saving = true, message = null) }
        viewModelScope.launch(Dispatchers.Default) {
            var saved: SavedPhoto? = null
            var failNote: String? = null
            // v1.5.2: saving always resets in finally. Before, an
            // exception/OOM in load/enhance/save left saving=true
            // forever and Simpan never worked again.
            try {
                val app = getApplication<Application>()
                val ai = e.aiResult
                val result = if (ai != null) {
                    // AI result is already the cropped, processed image.
                    try { ai.copy(Bitmap.Config.ARGB_8888, false) }
                    catch (_: Throwable) { null }
                } else {
                    val full = PhotoStore.loadBitmap(app, uri, maxDim = _profile.value.fullResMaxDim)
                    if (full == null) null else {
                        val params = currentParams(f, e)
                        val outBmp = EnhanceEngine.cropAndEnhance(full, crop, params)
                        if (outBmp !== full) full.recycle()
                        outBmp
                    }
                }
                val cand = e.selected
                val description = "LARAS " + (if (e.aiResult != null) "AI " else "") +
                    "crop ${e.aspect.label} gaya ${e.selectedStyle.labelId} preset " +
                    e.preset.label +
                    (cand?.let { " skor ${it.score.toInt()}/100" } ?: "") +
                    " intensitas ${(e.intensity * 100).toInt()}%"
                saved = try {
                    result?.let { PhotoStore.saveJpeg(app, it, description) }
                } finally {
                    result?.recycle()
                }
                if (saved != null) {
                    val s2 = saved
                    withContext(Dispatchers.Main) { setLastPhoto(s2.uri) }
                }
            } catch (ce: CancellationException) {
                failNote = "Simpan dibatalkan"
                throw ce
            } catch (t: Throwable) {
                failNote = "Gagal menyimpan — " +
                    (t.message?.take(80) ?: t.javaClass.simpleName)
            } finally {
                _editor.update { cur ->
                    when {
                        // Editor closed (or a different photo opened) while
                        // saving: the file is saved, but do not resurrect
                        // state into it (its own saving flag is separate).
                        !cur.open || cur.sourceUri != uri ||
                            gen != editorGeneration.get() -> cur
                        // Frame/intensity changed while saving: the saved
                        // file is the old crop. Keep Simpan available for
                        // the new frame instead of switching to
                        // Buka/Bagikan for the stale one.
                        saved != null && (cur.activeCrop != crop ||
                            cur.intensity != e.intensity || cur.aspect != e.aspect ||
                            cur.selectedStyle != e.selectedStyle) ->
                            cur.copy(saving = false, saved = null,
                                message = "Frame berubah — simpan lagi")
                        else -> cur.copy(saving = false, saved = saved,
                            message = saved?.let {
                                "Tersimpan • ${it.width}×${it.height}"
                            } ?: failNote ?: "Gagal menyimpan")
                    }
                }
            }
        }
    }

    override fun onCleared() { detector.close() }
}

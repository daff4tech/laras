package com.df4tech.frameai.feature.camera

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.df4tech.frameai.core.composition.CropEngine
import com.df4tech.frameai.core.enhance.EnhanceEngine
import com.df4tech.frameai.core.enhance.EnhancePlanner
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
import com.df4tech.frameai.data.ModelStatus
import com.df4tech.frameai.domain.*
import com.google.mlkit.vision.common.InputImage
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
)

data class EditorUiState(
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
    @Volatile private var thermalPolicy = ThermalPolicy(1200, 200, true)
    // Preview/result cache: key = crop+preset+intensity bucket+platform.
    private val previewCache = android.util.LruCache<String, Bitmap>(12)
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
            val (_, msg) = modelManager.download(model,
                isCancelled = { modelCancel }) { prog ->
                _modelDownload.value = model.id + "|" + prog
            }
            _modelDownload.value = null
            _editor.update { it.copy(message = msg) }
            refreshModels()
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
            _modelDownload.value = null
            _editor.update { it.copy(message = "Selesai — " +
                results.joinToString("; ")) }
            refreshModels()
        }
    }
    fun cancelModelDownload() { modelCancel = true }
    fun deleteModel(id: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val ok = modelManager.delete(id)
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
        // OpenCV init + settings load in parallel; neither blocks first frame.
        viewModelScope.launch(Dispatchers.Default) {
            val ok = OpenCvInit.init()
            _state.update { it.copy(openCvReady = ok) }
        }
        viewModelScope.launch(Dispatchers.Default) {
            // v1.4.0: wipe settings/keys left by the removed cloud features.
            try { settingsStore.migrateLegacy() } catch (_: Throwable) {}
        }
        viewModelScope.launch {
            settingsStore.state.collect { _settings.value = it }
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

    /** Light live analysis: only the single subject point, nothing to follow. */
    val analyzer = ImageAnalysis.Analyzer { proxy: ImageProxy ->
        val now = System.currentTimeMillis()
        if (busy || now - lastAnalysisMs < thermalPolicy.analysisIntervalMs || _editor.value.open) {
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
        _editor.update { EditorUiState(open = true, loading = true, sourceUri = uri) }
        editorJob = viewModelScope.launch(Dispatchers.Default) {
            val app = getApplication<Application>()
            // The editor may open before the init launched in init{} lands;
            // without this the first photo silently uses luma fallback
            // features (no horizon) while the summary still claims CLAHE.
            OpenCvInit.init()
            val bmp = PhotoStore.loadBitmap(app, uri, maxDim = 1600)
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
    }

    fun closeEditor() {
        editorGeneration.incrementAndGet()
        aiCancel = true
        aiJob?.cancel()
        editorJob?.cancel()
        previewJob?.cancel()
        previewGeneration.incrementAndGet()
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

    fun cancelAi() { aiCancel = true }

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
        _editor.update { it.copy(aiBusy = kind, aiProgress = 0f,
            message = "$label…") }
        val gen = editorGeneration.get()
        aiJob = viewModelScope.launch(Dispatchers.Default) {
            val cropped = EnhanceEngine.cropAndEnhance(bmp, crop, currentParams(f, e))
            var note = ""
            var out: Bitmap? = null
            if (cropped == null) {
                note = "Crop tidak bisa disiapkan"
            } else {
                // Working copy capped for RAM; upscale keeps its own cap.
                val work = if (kind == "upscale" || kind == "inpaint") cropped
                    else capWork(cropped)
                val cappedNote = if (work !== cropped)
                    " (dibatasi ${OnnxModels.MAX_WORK_LONG}px)" else ""
                val progress: (Float) -> Unit = { p ->
                    _editor.update { cur ->
                        if (cur.aiBusy == kind) cur.copy(aiProgress = p) else cur
                    }
                }
                when (kind) {
                    "upscale" -> {
                        val file = modelFile("realesrgan-x4v3")
                        val ai = file?.let { OnnxUpscale.upscale(it, cropped) }
                        if (ai != null) { note = "Upscale AI selesai (Real-ESRGAN)"; out = ai }
                        else {
                            note = if (file == null)
                                "Upscale 2x (OpenCV) — unduh Real-ESRGAN untuk AI"
                            else "Upscale 2x (OpenCV) — model gagal jalan"
                            out = OfflineEngine.upscale2x(cropped)
                        }
                    }
                    "denoise" -> {
                        val file = modelFile("scunet")
                        val r = file?.let {
                            OnnxModels.denoise(it, work, { aiCancel }, progress)
                        }
                        if (r?.bitmap != null) {
                            note = "Denoise AI selesai (SCUNet)$cappedNote"; out = r.bitmap
                        } else if (r?.note == "Dibatalkan") {
                            note = "Denoise dibatalkan"
                        } else {
                            note = if (file == null)
                                "Denoise selesai (OpenCV) — unduh SCUNet untuk AI"
                            else "Denoise selesai (OpenCV) — ${r?.note}"
                            out = OfflineEngine.denoiseStrong(work)
                        }
                    }
                    "deblur" -> {
                        val file = modelFile("nafnet")
                        val r = file?.let {
                            OnnxModels.deblur(it, work, { aiCancel }, progress)
                        }
                        if (r?.bitmap != null) {
                            note = "Deblur AI selesai (NAFNet)$cappedNote"; out = r.bitmap
                        } else if (r?.note == "Dibatalkan") {
                            note = "Deblur dibatalkan"
                        } else {
                            note = if (file == null)
                                "Deblur OpenCV selesai — unduh NAFNet untuk AI"
                            else "Deblur OpenCV selesai — ${r?.note}"
                            out = OfflineEngine.sharpenLight(work)
                        }
                    }
                    "colorize" -> {
                        val file = modelFile("ddcolor-tiny")
                        if (file == null) {
                            note = "Unduh DDColor dulu untuk colorize"
                        } else {
                            val r = OnnxModels.colorize(file, work, { aiCancel }, progress)
                            if (r.bitmap != null) {
                                note = "Colorize AI selesai (DDColor)$cappedNote"
                                out = r.bitmap
                            } else note = if (r.note == "Dibatalkan")
                                "Colorize dibatalkan" else "Colorize gagal — ${r.note}"
                        }
                    }
                    "inpaint" -> {
                        val d = OfflineEngine.edgeDistractors(e.subjects, e.primary)
                            .firstOrNull()
                        if (d == null) note = "Tidak ada pengganggu di tepi"
                        else {
                            val local = NormRect(
                                ((d.box.left - crop.left) / crop.width).coerceIn(0f, 1f),
                                ((d.box.top - crop.top) / crop.height).coerceIn(0f, 1f),
                                ((d.box.right - crop.left) / crop.width).coerceIn(0f, 1f),
                                ((d.box.bottom - crop.top) / crop.height).coerceIn(0f, 1f))
                            note = "Pengganggu dihapus (OpenCV)"
                            out = OfflineEngine.inpaintBox(cropped, local)
                        }
                    }
                    else -> note = "Fitur tidak dikenal"
                }
                if (work !== cropped && work !== out) work.recycle()
            }
            if (cropped != null && cropped !== bmp && cropped !== out) cropped.recycle()
            _editor.update { cur ->
                when {
                    gen != editorGeneration.get() || !cur.open -> cur
                    out != null -> cur.copy(aiBusy = null, aiProgress = null,
                        aiResult = out, saved = null, message = note)
                    else -> cur.copy(aiBusy = null, aiProgress = null,
                        message = note.ifBlank { "Gagal diproses" })
                }
            }
        }
    }

    /** Downscale a working copy so the long side fits the AI cap. */
    private fun capWork(bmp: Bitmap): Bitmap {
        val (w, h) = AiMath.capLongSide(bmp.width, bmp.height, OnnxModels.MAX_WORK_LONG)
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
        _editor.update { it.copy(aiBusy = "erase", aiProgress = 0f,
            message = "Hapus objek…") }
        val gen = editorGeneration.get()
        val strokes = e.eraseStrokes
        aiJob = viewModelScope.launch(Dispatchers.Default) {
            val cropped = EnhanceEngine.cropAndEnhance(bmp, crop, currentParams(f, e))
            var note = ""
            var out: Bitmap? = null
            if (cropped == null) {
                note = "Crop tidak bisa disiapkan"
            } else {
                val work = capWork(cropped)
                val mask = AiMath.rasterizeStrokes(strokes, work.width, work.height)
                val r = OnnxModels.erase(file, work, mask, { aiCancel }) { p ->
                    _editor.update { cur ->
                        if (cur.aiBusy == "erase") cur.copy(aiProgress = p) else cur
                    }
                }
                if (r.bitmap != null) {
                    note = "Objek dihapus (LaMa)" +
                        if (work !== cropped) " (dibatasi ${OnnxModels.MAX_WORK_LONG}px)" else ""
                    out = r.bitmap
                } else note = if (r.note == "Dibatalkan")
                    "Hapus objek dibatalkan" else "Hapus objek gagal — ${r.note}"
                if (work !== cropped && work !== out) work.recycle()
            }
            if (cropped != null && cropped !== bmp && cropped !== out) cropped.recycle()
            _editor.update { cur ->
                when {
                    gen != editorGeneration.get() || !cur.open -> cur
                    out != null -> cur.copy(aiBusy = null, aiProgress = null,
                        aiResult = out, saved = null, eraseMode = false,
                        eraseStrokes = emptyList(), message = note)
                    else -> cur.copy(aiBusy = null, aiProgress = null, message = note)
                }
            }
        }
    }

    private fun currentParams(f: SceneFeatures, e: EditorUiState): EnhanceParams {
        val manual = PresetPlanner.apply(
            EnhancePlanner.plan(f, e.intensity), e.preset, f, e.intensity)
        val rec = e.colorRecommendation
        if (!e.colorModeAi || rec == null) return manual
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
            contrastGain = (ai.contrastGain * (1f + e.aiContrastOffset)).coerceIn(0.8f, 1.3f))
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
            if (debounceMs > 0) delay(debounceMs)
            val e = _editor.value
            val bmp = e.sourceBitmap ?: return@launch
            val crop = e.activeCrop ?: return@launch
            val f = e.features ?: return@launch
            val params = currentParams(f, e)
            val t0 = System.nanoTime()
            // Preview on a downscaled copy (thermal-adaptive); export stays full-res.
            val previewSrc = downscaleForPreview(bmp)
            val cacheKey = listOf(crop.left, crop.top, crop.width, crop.height,
                e.preset.name, e.colorModeAi,
                (e.intensity * 20).toInt(),
                (e.aiExposureOffset * 20).toInt(), (e.aiColorOffset * 20).toInt(),
                (e.aiContrastOffset * 20).toInt(),
                previewSrc.width).joinToString("|")
            val cached = previewCache.get(cacheKey)
            val enhanced = cached ?: EnhanceEngine.cropAndEnhance(previewSrc, crop, params)
                ?.also { previewCache.put(cacheKey, it) }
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
                if (gen == previewGeneration.get() && it.sourceBitmap === bmp) {
                    applied = true
                    it.copy(params = params, previewBitmap = enhanced,
                        originalCropBitmap = original, previewMs = ms)
                } else it
            }
            if (!applied) { original?.recycle() } // enhanced may live in cache
        }
    }

    private fun downscaleForPreview(bmp: Bitmap): Bitmap {
        val maxDim = thermalPolicy.previewMaxDim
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
        val uri = e.sourceUri ?: return
        val crop = e.activeCrop ?: return
        val f = e.features ?: return
        if (e.saving) return
        val gen = editorGeneration.get()
        _editor.update { it.copy(saving = true, message = null) }
        viewModelScope.launch(Dispatchers.Default) {
            val app = getApplication<Application>()
            val ai = e.aiResult
            val result = if (ai != null) {
                // AI result is already the cropped, processed image.
                try { ai.copy(Bitmap.Config.ARGB_8888, false) } catch (_: Throwable) { null }
            } else {
                val full = PhotoStore.loadBitmap(app, uri, maxDim = 4096)
                if (full == null) null else {
                    val params = currentParams(f, e)
                    val out = EnhanceEngine.cropAndEnhance(full, crop, params)
                    if (out !== full) full.recycle()
                    out
                }
            }
            val cand = e.selected
            val description = "FRAME AI " + (if (e.aiResult != null) "AI " else "") +
                "crop ${e.aspect.label} gaya ${e.selectedStyle.labelId} preset " +
                e.preset.label +
                (cand?.let { " skor ${it.score.toInt()}/100" } ?: "") +
                " intensitas ${(e.intensity * 100).toInt()}%"
            val saved = result?.let { PhotoStore.saveJpeg(app, it, description) }
            result?.recycle()
            withContext(Dispatchers.Main) {
                if (saved != null) setLastPhoto(saved.uri)
            }
            _editor.update { cur ->
                when {
                    // Editor closed (or a different photo opened) while saving:
                    // the file is saved, but do not resurrect state into it.
                    !cur.open || cur.sourceUri != uri ||
                        gen != editorGeneration.get() -> cur
                    // Frame/intensity changed while saving: the saved file is
                    // the old crop. Keep Simpan available for the new frame
                    // instead of switching to Buka/Bagikan for the stale one.
                    saved != null && (cur.activeCrop != crop ||
                        cur.intensity != e.intensity || cur.aspect != e.aspect ||
                        cur.selectedStyle != e.selectedStyle) ->
                        cur.copy(saving = false, saved = null,
                            message = "Frame berubah — simpan lagi")
                    else -> cur.copy(saving = false, saved = saved,
                        message = if (saved != null)
                            "Tersimpan • ${saved.width}×${saved.height}"
                        else "Gagal menyimpan")
                }
            }
        }
    }

    override fun onCleared() { detector.close() }
}

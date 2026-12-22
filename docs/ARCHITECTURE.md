# Architecture
Single Gradle module, package-modular (deviation from multi-module spec for build reliability under VM memory pressure; package boundaries mirror spec modules):
- domain: NormRect, DetectedSubject, SceneFeatures, CompositionCandidate, GuidanceResult
- core/composition: AestheticScoringEngine (locked weights, missing-metric redistribution), CompositionAnalyzer, CandidateGenerator
- core/vision: ObjectDetectionEngine (ML Kit bundled), SubjectTracker, ImageFeatureExtractor (OpenCV Canny/Laplacian/mass/colorfulness + luma fallback), HorizonDetector (Hough cluster, unreliable=null)
- core/guidance: GuidanceEngine (sign inversion, dead zone, hysteresis, ready streak)
- core/camera: CameraController (Preview/Analysis KEEP_ONLY_LATEST/ImageCapture, flash, lens switch, tap focus, MediaStore), FrameConverter
- core/sensors: OrientationSensor (rotation-vector fusion)
- feature/camera: Compose UI, overlay canvas, candidate crop previews from actual frame, ViewModel pipeline throttled ~7fps
- data: CrashReporter (in-app, copy on next launch)
DI: manual construction (Hilt omitted, documented deviation). DataStore dependency present; settings UI minimal (grid/flash toggles in-session).

## v1.2.0
- core/composition/CropEngine: crop AI murni geometri (rasio eksak, subjek utuh, manual drag/pinch)
- core/enhance: EnhancePlanner (statistik->parameter) + EnhanceEngine (OpenCV/ColorMatrix fallback)
- core/storage/PhotoStore: MediaStore publik + validasi + EXIF load
- feature/editor: satu frame, kandidat asli, slider, banding, simpan/buka/bagikan
- guidance/sensors/auto-zoom: DIHAPUS (arah produk baru)

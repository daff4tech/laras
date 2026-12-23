# LARAS — Performance Audit (Fase 0)

Audit kode nyata terhadap source v1.5.10 (2026-12-23), mengikuti
Laras Refactoring & Performance Optimization Specification.
Prinsip: measure first, optimize selectively, preserve working
behavior. Video out of scope (d-parkir). Angka di dokumen ini adalah
batas kerja terukur dari kode (resolusi/frekuensi/alokasi), BUKAN
benchmark perangkat — benchmark perangkat fisik belum ada dan tidak
dikarang.

## Arsitektur saat ini

- Entry: `MainActivity` (Compose, satu activity), navigasi
  Kamera | Galeri + Dynamic Island; editor bersama dari kamera/galeri.
- UI: Jetpack Compose Material3, state di `CameraViewModel`
  (StateFlow), `CameraScreen`, `EditorScreen`, `GalleryScreen`.
- Kamera: CameraX 1.3.4 (Preview + ImageAnalysis + ImageCapture)
  dengan interop Camera2 untuk FPS range, ISO/eksposur CaptureResult,
  edge/NR high-quality bila HAL mendukung. Lifecycle: bindToLifecycle.
- Preview: dibatasi profil (Ringan 960×540/30fps, Standar
  1600×900/45, Tinggi 1920×1080 hingga 60). Analisis YUV_420_888
  (Ringan 480×360 tiap 700 ms, Standar/Tinggi 640×480 tiap
  300/200 ms), STRATEGY_KEEP_ONLY_LATEST, executor thread tunggal,
  ImageProxy selalu ditutup (termasuk jalur error/busy/editor).
- Capture: CAPTURE_MODE_MAXIMIZE_QUALITY, JPEG 97, target 4:3
  mendekati 4000×3000 — tidak diturunkan global.
- AI: ML Kit object detection (stream lazy + single-image editor),
  ONNX Runtime 1.20.0 (5 model unduhan satu klik, sesi dibuat saat
  fitur dipakai dan ditutup sesudahnya, thread/tile per profil),
  OpenCV 4.10.0 untuk enhance/stack/fitur.
- Galeri: MediaStore query Dispatchers.IO, ThumbnailLoader LruCache
  byte-bounded (1/8 heap, dibatasi profil 24–64 MB).
- Threading: viewModelScope + Dispatchers.Default/IO, generation
  token untuk kerja basi editor/pratinjau, job AI/editor dibatalkan
  saat sesi berganti.
- Native: OpenCV + ONNX Runtime (arm64-v8a saja). Tidak ada
  Rust/C++ milik proyek.
- SDK: minSdk 26, targetSdk 34, compileSdk 34.
- Profil adaptif v1.5.10: Ringan/Standar/Tinggi dari RAM/core/SoC,
  saklar manual; Helio G35 RAM 4 GB → Ringan (laporan tester:
  mode kamera berat), Dimensity 7300 RAM 8 GB → Tinggi.

## Bottleneck terurut (dampak terukur dari kode)

1. **Cache pratinjau editor dibatasi jumlah, bukan byte.**
   LruCache 12 entri; bitmap pratinjau hingga 1200px ≈ 5,7 MB per
   entri → potensi ±68 MB tertahan. Di RAM 4 GB ini tekanan nyata.
   → Fase 1: byte-bounded, entri profil × 3 MB (maks 36 MB).
2. **Thread analisis kamera tidak pernah dimatikan.**
   `analysisExecutor` dibuat per CameraController (remember per
   komposisi layar kamera) tanpa shutdown → thread bocor tiap
   masuk-keluar layar kamera. → Fase 1: `close()` di DisposableEffect,
   executor dibuat ulang saat bind berikutnya.
3. **Evaluasi Adaptif per frame preview di profil Tinggi.**
   CaptureResult datang hingga 60×/detik; gate 0 ms berarti evaluasi
   + potensi update state 60×/detik, padahal histeresis Adaptif
   600/800 ms. → Fase 1: gate minimum 100 ms semua profil
   (60→maks 10 evaluasi/detik; Ringan tetap 500 ms).
4. **Sampel luminansi bidang Y walau Adaptif mati.**
   Dihitung pada setiap frame analisis yang diterima. → Fase 1:
   hanya bila Adaptif aktif.
5. **Client ML Kit single-image dibuat+ditutup per pembukaan editor.**
   → Fase 1: dipakai ulang (lazy), ditutup di onCleared.
6. **OpenCV dimuat saat startup ViewModel** walau pengguna hanya
   membuka galeri. → Fase 1: lazy saat editor/capture pertama.
7. Sudah baik, tidak diubah: KEEP_ONLY_LATEST + busy-flag (antrean
   analisis terbatas 1), ImageProxy selalu ditutup, model ONNX
   demand-driven per fitur, thumbnail byte-bounded, overlay sensor
   terisolasi dengan throttle per profil, generation token anti-basi.

## Reproduksi

- Tester Helio G35 RAM 4 GB: mode kamera terasa berat (v1.5.9,
  sebelum profil Ringan v1.5.10). Verifikasi v1.5.10/v1.5.11 di
  perangkat itu masih menunggu tester.
- Bocor thread: masuk-keluar layar kamera berulang, hitung thread
  analisis yang hidup (sebelum Fase 1 bertambah; sesudahnya tetap).
- Cache: edit foto berulang dengan parameter berbeda, amati heap
  (sebelum: hingga ±68 MB cache; sesudah: ≤36 MB).

## Baseline yang bisa vs tidak bisa diukur di VM

Bisa: unit test logika (165 tes), batas kerja kode (resolusi,
frekuensi, ukuran cache), build + badging, ukuran APK.
Tidak bisa: FPS preview, latensi analisis/inferensi, heap perangkat,
termal/baterai, shutter-to-result — semua butuh perangkat fisik
(Helio G35 tester + Dimensity 7300 pengguna) dengan Profiler/
Perfetto/Macrobenchmark. Tidak ada angka perangkat yang diklaim.

## Risiko & kompatibilitas

- Perubahan Fase 1 tidak menyentuh resolusi/kualitas jepretan,
  format output, atau fitur baseline terkunci.
- Gate Adaptif 100 ms tidak mengubah histeresis 600/800 ms.
- Executor dibuat ulang saat bind: jalur lens-toggle/profile-rebind
  yang sama seperti sebelumnya.

## Rekomendasi berikut (Fase 2–3, belum dikerjakan)

- Profiling perangkat fisik (tester Helio G35 + pengguna) sebelum
  optimasi lanjutan: Perfetto preview 60 detik, heap editor/AI.
- Sinyal termal/memori dinamis untuk profil (sebagian sudah ada:
  ThermalPolicy), transisi profil tanpa mengganggu capture.
- Evaluasi kuantisasi/delegate ONNX hanya dengan benchmark perangkat.
- Rust: lihat RUST_DECISION.md — ditunda, gate spec belum terpenuhi.

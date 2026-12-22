# FRAME AI

![Version](https://img.shields.io/badge/version-1.3.3-C9A15A)
![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-14120F)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-14120F)
![Architecture](https://img.shields.io/badge/arch-arm64--v8a-14120F)

Asisten foto AI untuk Android: jepret saja, AI yang memilih crop terbaik
dan memperbagus gambarnya. Dua mode — **Offline** yang berjalan penuh di
perangkat dan **Online** gratis lewat Cloudflare Workers AI. Tanpa biaya
API, tanpa iklan, tanpa akun FRAME AI.

Antarmuka elegan minimalis (arang hangat + satu aksen brass), satu
dashboard pemrosesan bertab **Crop | Warna | AI | Online**, teks
seperlunya. Pratinjau UI: [`docs/assets/pratinjau-ui-v1.3.3.html`](docs/assets/pratinjau-ui-v1.3.3.html).

## Fitur

### Offline (tanpa jaringan)
- **Crop AI** — deteksi subjek on-device (ML Kit + OpenCV), 3 kandidat
  gaya (Seimbang / Sinematik / Minimalis) dengan skor komposisi,
  rasio 4:5 · 1:1 · 3:4 · 16:9 · 9:16, preset platform
  TikTok/Reels/Shorts/Feed dengan safe-area, frame bisa digeser,
  dicubit, dan subjek dipilih dengan ketukan.
- **Warna** — enhance terukur dari statistik foto: vibrance selektif
  (kulit dilindungi), kurva kontras S, white balance parsial, preset
  Natural / Cinematic / Vivid / Mono, slider intensitas,
  tekan-tahan untuk banding sebelum/sesudah.
- **Model AI lokal satu klik** — katalog model open-source dengan
  alamat unduhan, ukuran persis, dan SHA-256 tertanam. Tinggal klik
  **Unduh**, tidak perlu mengisi URL. Terverifikasi otomatis, tersimpan
  di aplikasi, bisa dihapus per model. Runtime ONNX terbundel;
  Real-ESRGAN menjalankan upscale AI sungguhan di perangkat.
- Hasil disimpan sebagai JPEG terpisah ke `Pictures/FRAME AI`;
  foto asli tidak pernah diubah.

### Online (gratis, Cloudflare Workers AI)
- Edit foto FLUX.2 klein 4B dan generate FLUX.1 schnell memakai
  free tier 10.000 neurons/hari (hard-stop, tanpa tagihan).
- Account ID + API token gratis milik pengguna, tersimpan terenkripsi
  (AES-GCM AndroidKeyStore). Foto hanya terupload saat fitur online
  ditekan. Perkiraan sisa kuota tampil di dashboard.
- Panduan setup: [`docs/PANDUAN-ONLINE-GRATIS.md`](docs/PANDUAN-ONLINE-GRATIS.md).

## Model lokal

| Model | Fitur | Ukuran | Lisensi | Status |
|---|---|---:|---|---|
| Real-ESRGAN general-x4v3 | Upscale AI | 4,9 MB | BSD-3-Clause | Berjalan (ONNX) |
| LaMa | Hapus objek | 208,0 MB | Apache-2.0 | Unduh siap, inferensi menyusul |
| DDColor-tiny | Colorize | 122,8 MB | Apache-2.0 | Unduh siap, inferensi menyusul |
| SCUNet color real PSNR | Denoise AI | 73,3 MB | Apache-2.0 | Unduh siap, inferensi menyusul |
| NAFNet (OpenCV Zoo) | Deblur AI | 91,7 MB | MIT | Unduh siap, inferensi menyusul |

Total kelimanya 500,7 MB; unduh per fitur sesuai kebutuhan.
Sumber dan checksum tiap model ada di
`app/src/main/java/com/df4tech/frameai/data/ModelManager.kt` dan
[`docs/MODEL-LICENSES.md`](docs/MODEL-LICENSES.md). Selama inferensi
model belum masuk, fitur terkait memakai fallback OpenCV yang dilabeli
jujur di UI — tidak ada hasil AI palsu.

## Spesifikasi minimum

| | Offline dasar | AI lokal | Online |
|---|---|---|---|
| Android | 8.0+ (API 26) | 10+ disarankan | 8.0+ |
| RAM | 3 GB | 6 GB+ (8 GB ideal) | 3 GB |
| Storage bebas | ±300 MB | 1–2 GB (model) | ±300 MB |
| Arsitektur | arm64-v8a | arm64-v8a | arm64-v8a |

## Install

Unduh APK dari halaman **Releases**, lalu install seperti biasa
(izinkan "install dari sumber tidak dikenal" bila diminta).
Versi baru install menimpa versi lama.

## Build dari source

Butuh JDK 17, Android SDK 34, Gradle 8.7.

```bash
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```

APK hasil build ada di `app/build/outputs/apk/debug/`.
Konfigurasi penandatanganan rilis tidak disertakan di repo ini;
build debug memakai debug keystore bawaan Android Studio/Gradle.

## Privasi

- Mode Offline tidak menyentuh jaringan sama sekali.
- Mode Online hanya mengupload foto saat pengguna menekan fitur online,
  ke akun Cloudflare milik pengguna sendiri.
- Token tersimpan terenkripsi di perangkat, tidak pernah masuk repo ini.
- Tidak ada analytics, iklan, atau pelacakan.

## Status jujur

- v1.3.3 lulus 41/41 unit test dan build terverifikasi, tetapi
  **belum teruji di HP fisik** oleh pengembang; penilaian akhir di
  perangkat pengguna. Lihat [`docs/TEST-REPORT-v1.3.3.md`](docs/TEST-REPORT-v1.3.3.md).
- Inferensi LaMa/DDColor/SCUNet/NAFNet menyusul per fitur.
- Cloudflare live menunggu token gratis pengguna.

## Struktur project

```
app/src/main/java/com/df4tech/frameai/
  core/       kamera, visi, crop, enhance, online, advanced, storage
  data/       pengaturan, katalog+unduhan model, crash reporter
  domain/     model domain
  feature/    camera, editor (dashboard), settings
  ui/         token visual Liquid Glass + motion
docs/         panduan, arsitektur, lisensi model, test report, aset
```

## Kontribusi

Issue dan pull request diterima. Sertakan versi aplikasi, perangkat,
mode (Offline/Online), dan langkah reproduksi. Jalankan unit test
sebelum membuka PR.

## Kredit & lisensi

FRAME AI © DF4TECH. Seluruh hak cipta dilindungi; repo ini diterbitkan
untuk transparansi dan pembelajaran — belum ada lisensi open-source
yang diberikan untuk kode FRAME AI.

Model dan library pihak ketiga tetap milik pemiliknya masing-masing:
Real-ESRGAN (BSD-3-Clause), LaMa (Apache-2.0), DDColor (Apache-2.0),
SCUNet (Apache-2.0), NAFNet (MIT), ONNX Runtime (MIT),
OpenCV (Apache-2.0), ML Kit, CameraX, Jetpack Compose (Apache-2.0).
Detail: [`docs/MODEL-LICENSES.md`](docs/MODEL-LICENSES.md).

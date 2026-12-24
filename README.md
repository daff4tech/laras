# LARAS

> Sebelumnya FRAME AI — nama kini LARAS, dari "selaras": komposisi dan warna diseimbangkan AI. Repositori ini dipertahankan dari masa Frame; riwayat, release, dan CI tidak dibuat ulang.

![Version](https://img.shields.io/badge/version-1.5.16-C9A15A)
![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-14120F)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-14120F)
![Architecture](https://img.shields.io/badge/arch-arm64--v8a-14120F)

Asisten foto AI untuk Android: jepret saja, AI yang memilih crop terbaik
dan memperbagus gambarnya. **100% offline di perangkat** — tanpa biaya
API, tanpa iklan, tanpa akun, tanpa upload foto. Jaringan hanya dipakai
untuk mengunduh model AI satu klik.

Antarmuka Hybrid Premium Liquid Glass (arang hangat + satu aksen
brass), navigasi **Kamera | Galeri** dengan Dynamic Island di atas (Pengaturan dari titik tiga, panel dua tahap seperempat lalu setengah layar — tidak pernah fullscreen), satu dashboard
pemrosesan bertab **Crop | Warna | AI** dengan pil liquid glass yang
meluncur beranimasi saat berganti tool, teks seperlunya.

## Fitur
- **Crop AI** — deteksi subjek on-device (ML Kit + OpenCV), 3 kandidat
  gaya (Seimbang / Sinematik / Minimalis) dengan skor komposisi,
  rasio 4:5 · 1:1 · 3:4 · 16:9 · 9:16, preset platform
  TikTok/Reels/Shorts/Feed dengan safe-area, frame bisa digeser,
  dicubit, dan subjek dipilih dengan ketukan.
- **Galeri perangkat** — jelajahi foto lokal via MediaStore: Terbaru,
  Album, Favorit, viewer fullscreen, cari/urut/multi-select, hapus &
  favorit lewat dialog sistem, edit di editor bersama.
- **Warna + AI Color Intelligence** — mode Manual | AI; AI menganalisis
  eksposur, white balance, kontras, clipping, saturasi, dan kulit di
  perangkat lalu merekomendasikan penyesuaian (tidak memaksa, manual
  tetap utuh). Enhance terukur dari statistik foto: vibrance selektif
  (kulit dilindungi), kurva kontras S, white balance parsial, preset
  Natural / Cinematic / Vivid / Mono, slider intensitas,
  tekan-tahan untuk banding sebelum/sesudah.
- **Model AI lokal satu klik** — katalog model open-source dengan
  alamat unduhan, ukuran persis, dan SHA-256 tertanam. Tinggal klik
  **Unduh**, tidak perlu mengisi URL. Terverifikasi otomatis, tersimpan
  di aplikasi, bisa dihapus per model. Runtime ONNX terbundel;
  Kelima model menjalankan inferensi AI sungguhan di perangkat:
  Real-ESRGAN upscale, LaMa hapus objek (coret manual), SCUNet denoise,
  NAFNet deblur, DDColor colorize.
- **Adaptif cahaya-rendah** — minim cahaya terdeteksi otomatis (tanpa
  mode Malam manual); jepret menumpuk 3/5/7 frame selaras untuk
  menekan noise sambil menjaga tekstur, dengan fallback jujur ke
  frame tertajam bila goyang/gagal.
- **Detail setara kamera bawaan** — jepret kualitas maksimum,
  JPEG 97, slider Detail di tab Warna, AI bekerja dari crop
  resolusi penuh; karakter warna LARAS dipertahankan.
- **Profil performa adaptif Ringan/Standar/Tinggi untuk perangkat lemah (mode kamera diringankan otomatis). Horizon assist + water level** — garis horizon mengikuti kemiringan
  perangkat dan berubah warna saat benar-benar level, tabung water
  level vertikal simetris di tepi kiri-kanan viewfinder, pratinjau
  yang lebih mulus, dan stabilisasi goyangan tampilan; semuanya bisa
  dimatikan di Pengaturan > Kamera.
- **Kontrol kamera pola kamera bawaan** — putar kamera kiri, shutter
  tengah, thumbnail hasil terakhir kanan; pil zoom ringkas 1x|2x yang
  morph jadi slider logaritmik sampai maks perangkat; tekan lama di
  viewfinder mengunci AF/AE dan memunculkan slide bar kecerahan
  (default bersih tanpa slider); stabilisasi viewfinder ditulis ulang
  (low-pass + deadband + spring teredam kritis + EIS/OIS bila HAL
  mendukung) agar tidak bergetar; panel Pengaturan bisa di-scroll
  dengan subkategori ikon saja.
- **Tentang** — pengenalan aplikasi & developer DF4TECH dengan logo
  dan banner resmi, dari Pengaturan.
- Hasil disimpan sebagai JPEG terpisah ke `Pictures/LARAS`;
  foto asli tidak pernah diubah.

## Model lokal

| Model | Fitur | Ukuran | Lisensi | Status |
|---|---|---:|---|---|
| Real-ESRGAN general-x4v3 | Upscale AI | 4,9 MB | BSD-3-Clause | Berjalan (ONNX) |
| LaMa | Hapus objek | 208,0 MB | Apache-2.0 | Berjalan (ONNX) |
| DDColor-tiny | Colorize | 122,8 MB | Apache-2.0 | Berjalan (ONNX) |
| SCUNet color real PSNR | Denoise AI | 73,3 MB | Apache-2.0 | Berjalan (ONNX) |
| NAFNet (OpenCV Zoo) | Deblur AI | 91,7 MB | MIT | Berjalan (ONNX) |

Total kelimanya 500,7 MB; unduh per fitur sesuai kebutuhan.
Sumber dan checksum tiap model ada di
`app/src/main/java/com/df4tech/frameai/data/ModelManager.kt` dan
[`docs/MODEL-LICENSES.md`](docs/MODEL-LICENSES.md). Bila model belum terunduh atau inferensi gagal, fitur memakai fallback
OpenCV yang dilabeli jujur di UI — tidak ada hasil AI palsu.

## Spesifikasi minimum

| | Dasar | AI lokal |
|---|---|---|
| Android | 8.0+ (API 26) | 10+ disarankan |
| RAM | 3 GB | 6 GB+ (8 GB ideal) |
| Storage bebas | ±300 MB | 1–2 GB (model) |
| Arsitektur | arm64-v8a | arm64-v8a |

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

- Pemrosesan foto 100% di perangkat; foto tidak pernah diupload.
- Jaringan hanya untuk mengunduh model AI satu klik dari sumber resmi.
- Tidak ada analytics, iklan, atau pelacakan.

## Status jujur

- **Berjalan sempurna di Infinix NOTE 50X 5G (Dimensity 7300, RAM 8 GB, Android 16).**
  Tester pertama di Helio G35 RAM 4 GB melaporkan mode kamera terasa
  lebih ringan dengan profil Ringan; perangkat lain belum diuji.
- v1.5.16 lulus 203/203 unit test dan build terverifikasi. v1.5.15
  adalah refinement UI menyeluruh (design system terpusat, target
  sentuh 48dp, label aksesibilitas; audit di
  `docs/UI-AUDIT-v1.5.15.md`) dan v1.5.16 memperbaiki regresinya:
  panel dashboard Editor kembali bertinggi pasti sehingga preview
  foto tidak lagi tertutup dashboard. v1.5.16 belum teruji di HP
  fisik; vonis akhir di perangkat pengguna.
- Spesifikasi minimum di atas adalah estimasi; perangkat selain
  Infinix NOTE 50X 5G belum diuji, jadi kecepatan inferensi dan
  pengalaman di perangkat lain bisa berbeda.

## Struktur project

```
app/src/main/java/com/df4tech/frameai/
  core/       kamera, visi, crop, enhance, advanced (ONNX), storage
  data/       pengaturan, katalog+unduhan model, crash reporter
  domain/     model domain
  feature/    camera, editor (dashboard), settings
  ui/         token visual Liquid Glass + motion
docs/         panduan, arsitektur, lisensi model, test report, aset
```

## Kontribusi

Issue dan pull request diterima. Sertakan versi aplikasi, perangkat,
fitur yang dipakai, dan langkah reproduksi. Jalankan unit test
sebelum membuka PR.

## Kredit & lisensi

LARAS berlisensi [MIT](LICENSE) — Copyright (c) 2026 DF4TECH.
Silakan gunakan, ubah, dan distribusikan sesuai ketentuan lisensi tersebut.

Model dan library pihak ketiga tetap milik pemiliknya masing-masing:
Real-ESRGAN (BSD-3-Clause), LaMa (Apache-2.0), DDColor (Apache-2.0),
SCUNet (Apache-2.0), NAFNet (MIT), ONNX Runtime (MIT),
OpenCV (Apache-2.0), ML Kit, CameraX, Jetpack Compose (Apache-2.0).
Detail: [`docs/MODEL-LICENSES.md`](docs/MODEL-LICENSES.md).

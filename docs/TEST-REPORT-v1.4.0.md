# TEST-REPORT v1.4.0 (code11) — FRAME AI 100% di perangkat

Tanggal: 2026-12-22. Build offline `./.offline/frame-gradle.sh
testDebugUnitTest assembleDebug` — **BUILD SUCCESSFUL**, unit test
**50/50 lulus** (EngineTests 15, V13Tests 6, ModelCatalogTests 2,
V132Tests 10, V134Tests 2, V140Tests 15 baru).
APK `frame-ai-v1.4.0-code11.apk`: 67.439.587 byte, versionCode 11,
versionName 1.4.0, package `com.df4tech.frameai`, minSdk 26,
targetSdk 34, label "FRAME AI", ikon `ic_launcher`, activity launcher
exported (aapt2 badging). Sertifikat SHA-256
`6a4ac45baf589d66e698a642c43eef018ced6d84f70c6a00382adf2a851449cb` —
**sama persis dengan v1.3.4**, install menimpa tanpa uninstall.
0 force-unwrap (`grep "!!" app/src/main` kosong).
**Belum teruji di HP fisik/emulator** — semua bukti di bawah adalah
unit test JVM + validasi graph/inferensi sintetis di desktop.

## A. Penghapusan online — bukti grep

Dihapus: `core/online/{Cloudflare,OnlineAdapter,OnlineClient}.kt`,
`AppMode`, `CustomPreset` + UI preset kustom, tab Online + `OnlineTab`,
strip mode viewfinder, pengaturan Cloudflare/provider/kuota di
SettingsDialog, `SecretCrypto`/`SecretStore`, fungsi/state online di
ViewModel (`saveCloudflare`, `setAdvancedProvider`, `setMode`,
`saveProvider`, `fetchPresetPack`, `runOnlineFeature`, `runGenerate`,
`clearOnlineResult`, `onlineResult`/`onlineBusy` → `aiResult`/`aiBusy`),
`OfflineEngine.blendBackToOriginal`, test online/cloudflare/secret/pack
di V13Tests, `PANDUAN-ONLINE-GRATIS.md`, `glassTextFieldColors` yang
jadi tak terpakai. Test katalog model dipertahankan
(`ModelCatalogTests`).

Migrasi sekali jalan (`AppSettings.migrateLegacy`, dipanggil saat
ViewModel init, dijaga flag `legacy_cleaned_v140`, semua try/catch):
menghapus kunci DataStore `mode`, `endpoint`, `model`, `preset_id`,
`api_key_enc`, `pack_url`, `pack_json`, `pack_version`,
`cf_account_id`, `cf_token_enc`, `cf_quota`, `advanced_provider` dan
alias AndroidKeyStore `frameai_api_key`. Kunci `learning` tidak disentuh.

Hasil persis `grep -riE "cloudflare|online|provider|quota|presetPack|AppMode" app/src/main`:

```
app/src/main/java/com/df4tech/frameai/core/camera/CameraController.kt:import android.provider.MediaStore
app/src/main/java/com/df4tech/frameai/core/camera/CameraController.kt:import androidx.camera.lifecycle.ProcessCameraProvider
app/src/main/java/com/df4tech/frameai/core/camera/CameraController.kt:        val future = ProcessCameraProvider.getInstance(context)
app/src/main/java/com/df4tech/frameai/core/camera/CameraController.kt:                val provider = future.get()
app/src/main/java/com/df4tech/frameai/core/camera/CameraController.kt:                if (!provider.hasCamera(selector)) {
app/src/main/java/com/df4tech/frameai/core/camera/CameraController.kt:                    if (provider.hasCamera(otherSelector)) {
app/src/main/java/com/df4tech/frameai/core/camera/CameraController.kt:                provider.unbindAll()
app/src/main/java/com/df4tech/frameai/core/camera/CameraController.kt:                camera = provider.bindToLifecycle(owner, selector, preview, analysis, imageCapture)
app/src/main/java/com/df4tech/frameai/core/storage/PhotoStore.kt:import android.provider.MediaStore
app/src/main/java/com/df4tech/frameai/core/storage/PhotoStore.kt:                // Some MediaProviders reject the DESCRIPTION column on insert;
app/src/main/java/com/df4tech/frameai/feature/camera/CameraScreen.kt:import android.provider.Settings
app/src/main/java/com/df4tech/frameai/data/AppSettings.kt:                "cf_token_enc", "cf_quota", "advanced_provider",
app/src/main/java/com/df4tech/frameai/ui/Motion.kt:import android.provider.Settings
```

Sisa hanya: `ProcessCameraProvider`/`android.provider`/`MediaProviders`
(bukan fitur online) dan dua nama kunci lama di daftar migrasi yang
memang harus disebut agar bisa dihapus. Nol "cloudflare", nol "online",
nol "AppMode", nol "presetPack" sebagai fitur.

## B. Inferensi offline per model — status + level bukti

Validasi VM 2026-12-22: keempat file model diunduh dari URL terpin
katalog, ukuran + SHA-256 cocok persis dengan katalog, lalu graph
dibaca dan inferensi sintetis dijalankan di ONNX Runtime desktop
1.32.0 (CPU, 4 thread). Ini membuktikan kontrak graph file yang sama
persis dengan yang akan diunduh HP; **bukan** bukti kecepatan/RAM di
Dimensity 7300 dan bukan bukti kualitas visual pada foto asli.

| Model | Kontrak terukur dari graph | Inferensi sintetis | Level bukti |
|---|---|---|---|
| Real-ESRGAN x4v3 | input `input` [1,3,H,W] float dinamis → output 4x (divalidasi v1.3.1) | sudah jalan sejak v1.3.1, dipertahankan apa adanya | graph tervalidasi + unit test |
| LaMa | `image` [batch,3,512,512] float + `mask` [batch,1,512,512] float → `output` [batch,3,512,512] float **0..255** (mean output 114,7 untuk input mean 0,45) | 512² gradien+mask kotak: 13,3 dtk desktop, rentang 40,8..204,0 | graph tervalidasi + sintetis + unit test pre/post |
| SCUNet | `input` [1,3,H,W] float dinamis → `output` [1,3,H,W] float | 128×192 noise: ukuran sama, rentang 0,004..0,997, mean terjaga, 1,2 dtk | graph tervalidasi + sintetis + unit test |
| NAFNet | `lq` [batch,3,H,W] float → `output` float; graph mengaku dinamis tapi **terukur hanya jalan 512×512**: 256×256/256×384/128×160 gagal di node Pad (dimensi runtuh ke 0) | 512² gradien halus: rentang 0,127..0,823, mean 0,436 vs input 0,450, 15,5 dtk; input noise acak menghasilkan rentang liar (di luar distribusi) → output di-clamp 0..1 di engine | graph tervalidasi + sintetis + unit test |
| DDColor-tiny fp16 | `input` [1,3,512,512] **float32** (bobot fp16, IO float) → `output` [1,2,512,512] float32 Lab a/b | abu-abu gradien 512²: a 4,2..53,2, b 11,8..75,0 (satuan CIE Lab), 13,6 dtk | graph tervalidasi + sintetis + unit test |

Keputusan engine mengikuti bukti terukur, bukan asumsi:
- NAFNet tile **tepat 512×512** (refleksi-pad di tepi), overlap 64.
- SCUNet tile 512 overlap 64, pad refleksi kelipatan 64.
- LaMa peran input dipilih dari jumlah channel di session
  (3=image, 1=mask), rentang output 0..1 vs 0..255 dideteksi per run.
- DDColor IO float32; engine tetap menangani IO fp16 bila graph lain.
- Semua model: nama/shape/tipe dibaca dari session, output via
  FloatBuffer/ShortBuffer, progress + cek batal antar tile, cap sisi
  panjang kerja 2048 (upscale 4096), try/catch total → pesan + fallback.
- Komposit LaMa memakai `max(mask, feather)` agar coretan tipis tidak
  ghosting; area di luar mask bit-identik dengan foto asal (unit test).

Catatan jujur: preprocessing DDColor memakai luma Rec.601 sebagai
input abu-abu sesuai kontrak tugas; bila hasil warna di HP terasa
melenceng, kandidat penyesuaian pertama adalah memakai L*/100.
Waktu inferensi desktop 13–16 dtk untuk model 512²; di HP bisa jauh
lebih lama — progress + tombol Batal disediakan, cap 2048 membatasi
jumlah tile (foto 2048×1536 ≈ 12 tile denoise/deblur).

## C. Skrip uji HP (per fitur, berurutan)

Prasyarat: install `frame-ai-v1.4.0-code11.apk` menimpa v1.3.4
(sertifikat sama). Buka aplikasi: ikon FRAME AI ada di launcher,
viewfinder **tanpa** strip OFFLINE/ONLINE, jepret/galeri jalan,
editor punya tiga tab Crop | Warna | AI (tidak ada tab Online).
Atur → Pengaturan hanya berisi MODEL + GAYA + info jaringan;
tidak ada kolom token/endpoint. Bila sebelumnya pernah mengisi token,
pastikan tidak ada sisa UI-nya (migrasi menghapus datanya).

1. **Upscale**: tab AI → Upscale. Tanpa model: hasil "Upscale 2x
   (OpenCV) — unduh Real-ESRGAN untuk AI". Unduh Real-ESRGAN (4,9 MB)
   → jalankan lagi → pesan "Upscale AI selesai (Real-ESRGAN)",
   tekan-tahan foto = sebelum, Simpan → Buka/Bagikan jalan.
2. **Hapus objek**: tanpa LaMa baris menampilkan "LaMa 208,0 MB" +
   Unduh (ketuk dua kali untuk konfirmasi ukuran). Setelah terpasang
   ketuk baris → mode coret: foto hasil crop, panel ciut. Coret
   menutupi satu objek (coba Kecil/Sedang/Besar), pastikan coretan
   menempel persis di jari termasuk saat ada bar hitam. Bersihkan
   menghapus coretan; coret lagi → Terapkan → progress + Batal
   muncul → hasil: objek terisi latar, area di luar coretan tidak
   berubah. Batal keluar tanpa mengubah foto.
3. **Denoise**: foto gelap/noisy. Tanpa SCUNet: "Denoise selesai
   (OpenCV) — unduh SCUNet untuk AI". Unduh SCUNet (73,3 MB) →
   "Denoise AI selesai (SCUNet)"; selama jalan ada persen + Batal;
   Batal menghentikan dan menampilkan pesan batal/fallback jujur.
4. **Deblur**: foto agak blur. Tanpa NAFNet: "Deblur OpenCV selesai —
   unduh NAFNet untuk AI". Unduh NAFNet (91,7 MB) → "Deblur AI selesai
   (NAFNet)". Perhatikan tepi tile (seam) dan waktu proses.
5. **Colorize**: foto hitam-putih. Tanpa DDColor hanya ada Unduh
   (tidak ada hasil palsu). Unduh DDColor (122,8 MB) → "Colorize AI
   selesai (DDColor)", warna muncul, terang-gelap foto asli terjaga.
6. **Pengganggu tepi**: foto dengan objek kecil menyentuh tepi →
   baris "Pengganggu tepi" menghapusnya (OpenCV) atau pesan
   "Tidak ada pengganggu di tepi".
7. **Unduh semua + hapus model**: Atur → Unduh semua menampilkan total
   MB dan konfirmasi; Hapus per model mengembalikan status Unduh.
   Matikan jaringan saat unduh: pesan gagal jujur, aplikasi tidak crash.
8. **Regresi**: crop geser/cubit, preset Warna + intensitas, simpan
   JPEG ke Pictures/FRAME AI, foto asli utuh, putar HP di editor dan
   viewfinder, rapid tap antar tab saat AI berjalan (tidak crash,
   hasil lama tidak menimpa foto baru).
9. Bila crash: buka lagi aplikasi, salin laporan crash dari dialog,
   kirim beserta langkah nomor berapa.

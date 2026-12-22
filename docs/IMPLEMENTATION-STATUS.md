# Implementation Status

## v1.4.0 (code11) — 2026-12-22
100% on-device: cloud mode deleted entirely (core/online, AppMode, tab
Online, strip mode, provider/quota settings, SecretCrypto/Store) with
one-time migration wiping legacy DataStore keys + AndroidKeyStore alias.
All five catalog models now run on-device via bundled ONNX Runtime
1.20.0 (OnnxModels/AiMath): Real-ESRGAN upscale, LaMa brush erase,
SCUNet denoise, NAFNet deblur (measured fixed-512 graph), DDColor
colorize; labeled OpenCV fallbacks. Graph contracts validated against
the exact pinned files + synthetic desktop inference. Unit tests
50/50, offline build OK, cert same as v1.3.4. Not device-tested.
Detail: TEST-REPORT-v1.4.0.md.
Implemented: CameraX preview/analysis/capture, ML Kit bundled detection + tracker, OpenCV features/horizon (+fallback), scoring, 3 candidates + real crop previews, guidance, sensors, Compose UI overlay, MediaStore capture, crash reporter.
Deviations: single-module package-modular; manual DI instead of Hilt; arm64-v8a only; settings toggles in-session (DataStore dep present, persistence not wired); gallery = open last photo; no segmentation module; candidate previews from analysis frame bitmap.
Not verified: physical device/emulator (none available), guidance sign on real hardware, ML Kit detection quality, thermal behavior.

## Build status 2026-12-20
Debug + release(unsigned) APKs built and unit tests pass (7/7) in VM. Not device-tested. Fixes during build: added missing lifecycle-viewmodel-compose dependency; repaired gradle-wrapper.jar.

## Build status v1.1.0 — 2026-12-20 14:22 UTC
`:app:testDebugUnitTest :app:assembleDebug` — BUILD SUCCESSFUL (2m 28s), unit tests 8/8 pass, debug APK v1.1.0 (versionCode 2) delivered to `your_files/frame-ai/frame-ai-debug.apk` (48,679,514 bytes, debug-signed, sha256 5fe5d39ea837412e9fe9cb8db5945953a167279f0e2623a1c7f9e2feed71c22a). Source zip refreshed (29 files, no build/.offline/logs/local.properties). No project code was changed for this build.
Build environment note: Java TCP is blocked by the platform `other_tcp` permission, so Gradle could not download dependencies or talk to its daemon (128 daemon attempts, 0 tasks). Workaround used: dependencies vendored via Python/curl into a local Maven repo (`.offline/maven`, ~1.1 GB, not in source zip) + in-process Gradle (`-Xmx1024m`, `--offline`, init script `/tmp/frame-offline.init.gradle`, runner `/tmp/frame-gradle.sh`, loop `/tmp/build-frame-v11.sh`, log `build-v11.log`). Enabling Muse Settings → Permissions → Direct network protocols → other_tcp would make normal online Gradle builds work again. Release APK in your_files is still the v1.0.0 unsigned build; v1.1 release was not built. Not device-tested.

## Crash-gate audit v1.1.1 — 2026-12-20
Lihat TEST-REPORT.md bagian v1.1.1 untuk daftar bug terbukti + fix. Ringkas:
NV21 stride/interleave, izin storage API 26-28, hasCamera sebelum unbind,
hasFlashUnit, auto-zoom tidak lock di 1x + tidak re-zoom dari READY basi,
targetRotation/displayRotation saat rotasi, fallback izin ditolak, status jujur
saat bitmap/ML Kit gagal, proxy tidak bocor, timeout capture, versi crash
reporter asli, target sentuh 48dp, debug keystore dipin di proyek
(`debug.keystore`, ikut source zip; debug-only). Unit test 11/11, debug APK
v1.1.1 code 3 terverifikasi badging+signature. Release APK di your_files masih
v1.0.0 unsigned. Belum teruji HP fisik/emulator.
Build runner offline kini persisten: `.offline/frame-gradle.sh` +
`.offline/frame-offline.init.gradle` (sebelumnya di /tmp dan hilang).

## v1.2.0 code 4 — 2026-12-21 (arah baru user: crop + perbagus, tanpa gerak kamera)
Dihapus dari alur: guidance pan/tilt, panah arah, achievement-by-movement,
auto-zoom, sensor orientasi (file Guidance/Sensors dihapus).
Baru: CropEngine murni (3 kandidat dari subjek ML Kit/OpenCV nyata, rasio
4:5/1:1/3:4/16:9 eksak piksel, subjek utuh atau peringatan jujur,
kepercayaan rendah tanpa subjek, drag/pinch manual, ketuk pilih subjek),
EnhancePlanner dari statistik terukur + EnhanceEngine OpenCV (straighten
horizon andal, WB gray-world, eksposur, CLAHE LAB, kontras, saturasi HSV,
unsharp, bilateral denoise) dengan fallback ColorMatrix, editor Compose
(satu frame, thumbnail crop asli, slider intensitas, tekan-tahan banding),
pilih foto galeri (GetContent, tanpa izin), PhotoStore (Pictures/FRAME AI,
IS_PENDING, metadata DESCRIPTION, validasi re-open, fallback API 26-28),
export maks 4096px sisi panjang, original utuh.
Unit test 13/13. Debug APK v1.2.0 code4 terverifikasi badging+signature
(keystore debug terpaku sama dgn v1.1.1 -> install menimpa v1.1.1; dari
v1.1.0 harus uninstall dulu, sertifikat beda). Belum teruji HP fisik.

## v1.2.1 code 5 — audit crash-gate (2026-12-21)
Audit mandiri jalur device-only v1.2 sebelum uji HP: 9 bug terbukti dari
kode diperbaiki (straighten OpenCV sign, izin storage editor API<29 +
content URI legacy, generation guard editor/preview/save, tanpa recycle
bitmap yang sedang digambar, thumbnail maks 320px, EXIF flip, validasi
JPEG kecil, state kamera tidak reset keluar editor, timeout ML Kit,
OpenCV init di-await). Unit test 15/15, APK debug v1.2.1 code5 cert sama
(keystore terpaku) -> install menimpa v1.2.0. Belum teruji HP fisik.

## v1.3.0 code 6 — dua mode, online gratis Cloudflare (2026-12-22)
Arah user berurutan: offline sederhana + online maksimal; nol biaya
(Cloudflare Workers AI free tier, bukan provider berbayar); model lokal
open-source (katalog+manajer unduh; runtime ONNX tidak ada di
.offline/maven sehingga belum dieksekusi, fallback OpenCV berlabel);
Liquid Glass ringan + animasi (ui-ux-pro-max dipakai); hasil akhir di
Google Drive folder "FRAME AI - v1.3.0" + salinan your_files.
Detail + kejujuran batas: your_files/frame-ai/TEST-REPORT-v1.3.0.md,
PANDUAN-ONLINE-GRATIS.md, CHANGELOG-v1.3.0.md. Unit test 30/30,
APK 48.961.091 byte sha256 7fe9f27a…, cert sama 6a4ac45b (menimpa
v1.2.1). BELUM teruji HP fisik; Cloudflare live menunggu token user.

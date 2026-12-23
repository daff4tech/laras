# LARAS v1.5.4 (code16) — Test Report, 2026-12-22

Tuning presisi dari uji HP user atas v1.5.3: morph island terlalu
cepat, tulisan LARAS tidak di tengah, bar bawah kurang seimbang.
Baseline v1.5.3 utuh (galeri, island, morph) dan perbaikan v1.5.2
(progress/Batal/Simpan upscale) tidak disentuh. Drive saja, GitHub
tidak disentuh.

## Yang berubah (audit file)
- `ui/NavLogic.kt` — fase morph dikalibrasi ulang (konten
  0,35→0,85 menjadi 0,28→0,82; titik memudar 0,38→0,30, renggang
  lebih jauh); baru `MotionTuning` (satu sumber angka tempo +
  durasi interupsi sebanding jarak), `IslandGeometry` (zona
  penyeimbang penengahan label), `BottomNavGeometry` (segmen sama
  lebar + indikator). Semua murni, teruji JVM.
- `MainActivity.kt` — morph 650/520ms dengan interupsi mulus dari
  progress saat ini; Back selama morph tutup dikonsumsi overlay;
  island zona penyeimbang kiri selebar zona kanan, spring
  220/0,92, crossfade konten 240/160ms; nav bawah dua segmen
  weight sama + indikator pill brass bergeser spring 240/0,92,
  lebar 256dp; crossfade destinasi 300ms; Pengaturan↔Tentang
  260ms; pusat titik morph tepat di pusat kotak ⋮.
- `feature/gallery/GalleryScreen.kt` — hanya tempo: header
  crossfade 180→240ms, indikator tab spring 420→260.
- `ui/Motion.kt` — token FrameMotion diselaraskan (nav 240,
  tab 260, panel 220/0,92).
- `app/build.gradle.kts` — versionCode 16, versionName 1.5.4.
- Tes: `V154Tests.kt` baru (5 tes), fase di `V153Tests` disesuaikan.

## Angka persis sebelum → sesudah
| Animasi | v1.5.3 | v1.5.4 |
|---|---|---|
| Morph buka Pengaturan | 420ms | 650ms |
| Morph tutup | 340ms | 520ms |
| Konten morph masuk | p 0,35→0,85 | p 0,28→0,82 (±180→530ms) |
| Titik memudar habis | p 0,38 | p 0,30 (±195ms) |
| Spring ukuran island | 380 / 0,90 | 220 / 0,92 |
| Crossfade konten island | 180/120ms | 240/160ms |
| Crossfade Kamera↔Galeri | 220ms | 300ms |
| Indikator tab galeri | spring 420 | spring 260 |
| Header galeri | 180ms | 240ms |
| Pengaturan↔Tentang | 200ms | 260ms |
| Reduce-motion | fade 140ms | tetap 140ms |

Penengahan: padding kiri 16dp + label + ⋮ 49dp (label bergeser
kiri) → zona kiri penyeimbang = zona kanan (49/48/16dp), pusat
label = pusat pill untuk lebar konten 40–300dp (unit test).
Bar bawah: 232dp lebar intrinsik teks + SpaceEvenly → 256dp dua
segmen sama lebar 120dp (dalam), pusat segmen 68/188dp simetris
terhadap tengah bar 128dp, indikator pill 112dp inset 4dp,
pusat indikator = pusat segmen (unit test). Tinggi bar tetap
56dp, margin bawah sama: clearance shutter/grid tidak berubah.

Interupsi morph: durasi = durasi penuh × jarak tersisa
(minimum 90ms). Contoh teruji: tutup di p=0,5 → 260ms, buka lagi
di p=0,5 → 325ms, tutup di p=0,25 → 130ms. Animatable yang sama
dilanjutkan dari nilai saat ini, tidak ada lompatan posisi.

## Tes & build
- Unit test **120/120 lulus** (115 lama + 5 regresi v1.5.4:
  tempo morph, interupsi kecepatan sama, fase terkalibrasi,
  geometri tengah island, segmen nav sama lebar), 0
  failure/error/skipped, 12 kelas tes.
- Build offline `:app:testDebugUnitTest :app:assembleDebug`
  **BUILD SUCCESSFUL** 3m23s (jalur debug-signed keystore ter-pin
  sama seperti rilis sebelumnya).
- Badging: `com.df4tech.frameai`, versionCode 16, versionName
  1.5.4, label LARAS, ikon launcher, MainActivity launchable,
  minSdk 26 / target 34.
- Sertifikat identik v1.5.3: SHA-256 `6a4ac45b…a851449cb`
  (apksigner, kedua APK) → install menimpa, model tetap.
- APK 67.769.743 byte, SHA-256
  `300adb0a7771053ba0e84c098a879ba59067db304e1aa940d592d0578ebadf0a`.

## Belum teruji (jujur)
HP fisik: rasa tempo 650/520ms (cukup lambat atau kebablasan),
ketengahan label secara visual, keseimbangan bar bawah, dan
interupsi morph dengan sentuhan nyata hanya bisa dinilai user.
Klaim di sini hanya angka dan geometri yang teruji di JVM.

## Skrip uji user
1. Install menimpa v1.5.3 (tanpa uninstall, model tetap).
2. Kamera: "LARAS" tepat di tengah pill; ketuk ⋮ → morph membuka
   terasa lebih lambat/halus; ×/Back → menyusut balik.
3. Di tengah morph membuka, tekan Back → membalik mulus dari
   posisi itu, tidak lompat, tidak tembus ke layar asal.
4. Galeri: label island di tengah; bar bawah Kamera|Galeri dua
   segmen sama besar, indikator brass bergeser saat pindah;
   shutter kamera dan grid galeri tidak tertimpa bar.
5. Warisan: upscale progress naik di island + × membatalkan;
   Simpan → Pictures/LARAS.

# TEST REPORT — LARAS v1.5.2 (code14)

Tanggal: 2026-12-22. Pemicu: laporan perangkat user 16:23 WITA —
"upscale tidak dapat berjalan, sudah lama ditunggu tetap tidak
selesai, bar kemajuan 0%, tombol dibatalkan tidak berfungsi bahkan
menyimpan foto tidak bisa".

## Akar masalah (terkonfirmasi dari kode v1.5.1)
1. `OnnxUpscale.upscale(modelFile, source)` satu-satunya fitur AI
   tanpa parameter progress/cancel (denoise/deblur/colorize/erase
   semuanya punya). aiProgress tetap 0f selama upscale; cancelAi()
   menyetel flag yang tidak pernah dibaca jalur upscale. Tombol
   Batal di EditorScreen sudah benar memanggil vm.cancelAi().
2. Beban senyap besar: input cap 1024px, tile 256 overlap 16,
   akumulator FloatArray output 3 float/piksel + bobot 1 float/
   piksel + tensor dibaca sebagai nested arrays. Worst-case
   4096×4096: acc 201MB + wgt 67MB + outPixels 67MB + bitmap 67MB
   + nested arrays ±67MB ≈ 469MB Java, sebelum workspace native ORT.
3. runAiFeature/applyErase/saveResult tanpa try/catch/finally
   menyeluruh: exception/OOM di luar jalur yang sudah ditangkap
   (cropAndEnhance, fallback OpenCV, enhance saat simpan) membuat
   aiBusy/saving macet true selamanya → Simpan mati permanen.
4. saveResult tanpa guard aiBusy dan tombol Simpan tetap enabled
   saat AI berjalan: simpan bisa jalan diam-diam menyimpan versi
   non-AI, bersaing CPU/RAM dengan inferensi.

## Keputusan tile/cap (dengan alasan)
- Tile 256 → **192px**, overlap tetap 16px (step 176): kerja per
  tile turun 44% (36.864 vs 65.536 piksel), progress/Batal bereaksi
  ±2× lebih cepat; biaya overlap ulang naik hanya ~5%
  ((192/176)²=1,19 vs (256/240)²=1,14).
- Cap input 1024 → **896px** sisi panjang, output maks **3584px**
  (dari 4096): inferensi ±30% lebih sedikit, RAM akumulator hilang
  total. Bila input dikecilkan ke cap, pesan hasil menyebut ukuran
  + "(dibatasi 3584px)" — tidak diklaim 4x dari foto asli.
- Contoh crop portrait khas 1280×1600 (4:5 dari bitmap 1600px):
  input 717×896, output 2868×3584, 20 tile (4×5). Tile pertama
  selesai → progress 5%, bukan 0% abadi.
- Blend langsung ke outPixels dengan bobot kumulatif terkuantisasi
  1 byte/piksel (skala 64, menampung tumpang-tindih 4 tile termasuk
  overlap lebar tile terakhir yang ter-clamp); matematika sama
  dengan akumulator float lama, piksel satu-tile tetap eksak.
- Tensor output dibaca via FloatBuffer/ShortBuffer seperti
  OnnxModels.readTensor; bentuk output divalidasi persis
  (ow=tw×4, oh=th×4) sebelum blend.

## Perhitungan RAM puncak (Java, di luar workspace native ORT)
Rumus di AiMath.upscalePeakBytes, dipin unit test:
- Worst-case persegi di cap 896×896 → output 3584×3584, 25 tile:
  outPixels 51,4MB + bobot 12,8MB + bitmap 51,4MB + input 3,2MB +
  plane tile 7,5MB = **126.337.024 byte (±120,5 MiB)**, < ⅓ dari
  ±402MB jalur lama (sebelum nested arrays).
- Crop portrait khas 717×896 → 2868×3584:
  **102.600.192 byte (±97,8 MiB)**.

## Perbaikan state (audit pola sekelas)
- runAiFeature/applyErase/saveResult: try/catch/finally,
  CancellationException diteruskan (tidak ditelan), Throwable lain
  (termasuk OOM) jadi pesan jujur; aiBusy/aiProgress/aiCancelling/
  saving selalu reset. Hasil basi dibuang bila frame/preset/
  intensitas berubah saat AI berjalan.
- cancelAi(): umpan balik seketika "Membatalkan…" + tombol Batal
  nonaktif selama pembatalan; setelah batal state bersih, fitur
  bisa dijalankan lagi. Fallback OpenCV semua fitur dicek Batal
  sebelum mulai; Batal tidak pernah memicu fallback.
- Simpan: nonaktif visual saat aiBusy + guard saveResult dengan
  pesan "Tunggu proses AI selesai atau batalkan dulu".
- Pengganggu tepi (inpaint): progress bertahap 0→50→selesai +
  tombol Batal (sebelumnya tanpa keduanya); hasil dibuang bila
  Batal mendarat saat OpenCV berjalan.
- Pola sama: unduh model/unduh-semua selalu membersihkan state
  progress, hapus model ter-guard, buka editor tidak meninggalkan
  loading abadi, preview tidak meng-crash aplikasi saat OpenCV gagal.

## Verifikasi (persis)
- Unit test **107/107 lulus** (99 lama + 8 regresi v1.5.2:
  cap portrait/persegi/besar, cakupan tile persis, progress monoton
  0→1 dan tile pertama >0%, tabel keputusan batal vs fallback,
  RAM puncak eksak, granularitas tile), 0 failure/error/skipped.
- Build offline `:app:testDebugUnitTest :app:assembleDebug`
  **BUILD SUCCESSFUL** (2m18s pada build final). Jalur rilis sama
  seperti versi sebelumnya: debug-signed dengan keystore ter-pin di
  proyek (buildType release tidak punya signing config → unsigned,
  tidak bisa install menimpa).
- Badging: package `com.df4tech.frameai`, versionCode **14**,
  versionName **1.5.2**, label **LARAS**, ikon
  `res/drawable/ic_launcher.xml`, launchable
  `com.df4tech.frameai.MainActivity` (kategori LAUNCHER terverifikasi
  di manifest APK).
- Sertifikat **identik v1.5.1**: SHA-256
  `6a4ac45baf589d66e698a642c43eef018ced6d84f70c6a00382adf2a851449cb`
  (apksigner verify --print-certs, kedua APK) → install menimpa,
  model terunduh tetap ada.
- APK `laras-v1.5.2-code14.apk` **67.870.909 byte**, SHA-256
  `ced38ab6b5592ba9d9bfaf1458e5ec96771e4e38efd7e82010e2393913f766de`.
- 0 force-unwrap (`!!`) di app/src/main.
- Source zip diaudit: tanpa keystore/secret/local.properties/
  build artifact/log (lihat daftar isi saat rilis).

## Belum teruji (jujur)
Belum teruji di HP fisik oleh Remy. Unit test membuktikan rencana
tile/progress/keputusan/RAM; yang hanya bisa dibuktikan perangkat:
upscale Real-ESRGAN benar-benar selesai di Dimensity 7300, waktu
per tile sebenarnya, Batal mendarat di tengah inferensi nyata, dan
Simpan hasil upscale ke Pictures/LARAS. Upscale CPU bisa makan
waktu menit — sekarang dengan progress per tile nyata.

## Skrip uji untuk user (urutan tap persis)
1. Install `laras-v1.5.2-code14.apk` menimpa v1.5.1 (tanpa
   uninstall; model terunduh harus tetap "Terpasang").
2. Buka foto → tab AI → Upscale. Bar harus bergerak per tile
   (persen naik, bukan 0% diam). Tombol Simpan tampak redup/mati
   selama proses.
3. Di tengah jalan tap **Batal**: label berubah "Membatalkan…",
   lalu berhenti dengan pesan "Upscale dibatalkan" (bukan lanjut
   ke OpenCV). Simpan aktif lagi.
4. Jalankan Upscale lagi sampai selesai: pesan menyebut ukuran
   hasil (dan batas 3584px bila foto besar). Perkiraan jujur:
   bisa menit di CPU, progress per tile menunjukkan jalan.
5. Tap **Simpan** → "Tersimpan • W×H" → cek hasil di
   Pictures/LARAS (tombol Buka/Bagikan).
6. Ulangi cepat: Denoise → Batal di tengah → Simpan harus aktif
   lagi; Pengganggu tepi → Batal tersedia.

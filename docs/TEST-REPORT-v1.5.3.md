# LARAS v1.5.3 (code15) — Test Report, 2026-12-22

Baseline v1.5.2 (perbaikan upscale/progress/Batal/Simpan dipertahankan;
tidak ada perubahan di engine AI/editor pipeline). Drive saja,
GitHub tidak disentuh.

## Yang berubah (audit file)
- `MainActivity.kt` — destinasi tinggal Kamera|Galeri; Dynamic
  Island overlay (state/prioritas, ekspansi kontrol kamera, titik
  tiga menyatu); morph Pengaturan dari bounds island; Back editor
  didaftarkan setelah galeri (menang LIFO).
- `ui/NavLogic.kt` (baru) — logika murni: interpolasi morph
  (rect/radius/alpha konten/titik), state Pengaturan/Tentang,
  mode header galeri + prioritas Back, prioritas state island.
- `ui/Icons.kt` (baru) — glyph Canvas satu bahasa + IconAction 48dp.
- `feature/gallery/GalleryScreen.kt` — header 6 baris bertumpuk →
  island + 1 baris transformasi (normal/cari/seleksi/album),
  grid edge-to-edge, viewer ikon/swipe/fade-scale, callback
  konteks island + status viewer.
- `feature/camera/CameraScreen.kt` — bar atas dihapus (diserap
  island; flash/grid/lens dari Main), tombol Galeri duplikat di
  layar izin dihapus.
- `SettingsScreen.kt` / `AboutScreen.kt` — header ×/‹, teks
  dipangkas, baris Tentang utuh bisa diketuk, crash clear reaktif,
  URL repo diperbarui ke github.com/daff4tech/laras.
- `app/build.gradle.kts` — versionCode 15, versionName 1.5.3.

## Desain morph (persis)
Bounds pill island ditangkap `onGloballyPositioned` (snapshot saat
buka; snapshot ulang bounds terkini saat tutup). Permukaan digambar
di `drawBehind` (rect + radius dari MorphMath, warna
SurfaceRaised→Ink), konten full-size di-layout sekali, di-clip
shape morph + alpha/geser via `graphicsLayer` — pembacaan progress
hanya di fase draw/layer, tanpa relayout per frame. Buka 420ms
cubic-bezier(0.05,0.7,0.1,1); tutup 340ms cubic-bezier(0.3,0,0,1)
(exit lebih cepat dari enter, pola motion-design Premium).
Konten alpha 0 sampai p=0,35, penuh p=0,85, geser 24dp→0. Tiga
titik: spread ×(1+2,2p), radius ×(1+1,6p), alpha habis p=0,38.
Reduce-motion/battery saver: fade 140ms, tanpa morph.

## Island (persis)
Prioritas: AI busy > simpan > unduh model > pesan transien
(2,8 dtk, hanya transisi selesai) > idle konteks. Viewer: selalu
sembunyi. Editor: hanya AI/simpan/unduh, tanpa titik tiga.
Ukuran pill `animateContentSize` spring (damping 0,90,
stiffness 380) + crossfade konten 180/120ms; persen diperbarui
tanpa transisi per angka. Ketuk label di Kamera mengembang
Grid|Flash|Putar; ketuk "LARAS" menyusut. Target sentuh titik
tiga/batal 48dp di pill 48dp.

## Galeri sebelum → sesudah
Sebelum: header+subtitle, banner sebagian, segmen, judul album,
baris cari+urut, bar seleksi (maks 6 baris ±344dp), grid padding
tepi 2dp sudut 4dp, viewer dengan clearance nav paksa.
Sesudah: island (judul/jumlah) + 1 baris 48dp transformasi +
banner sebagian 48dp kontekstual (maks 96dp konten header di
bawah ruang island 64dp), grid edge-to-edge gap 2dp sudut tegas,
viewer tanpa nav/island. Panggilan Text() galeri 25→20,
pengaturan 15→14.
Audit fitur tetap ada: Terbaru/Album/Favorit (indikator spring),
cari nama/album (debounce 300ms sama), urut 6 opsi (menu ikon),
album drill-in+back, multi-select (ikon + long-press, Semua/
Bagikan/Hapus/Batal), hapus & favorit dialog sistem Android 11+,
Photo Picker (+), izin penuh/sebagian/ditolak + pengaturan sistem,
edit ke editor bersama, thumbnail 384px cache (tidak decode
full-size di grid), paging sama.

## Tes & build (persis)
- Unit test **115/115 lulus** (107 lama + 8 baru V153Tests:
  morph 0=bounds island/1=fullscreen/monoton/radius→0, konten
  berjenjang + titik memudar, back Tentang→Pengaturan→asal,
  prioritas island, aturan tampil editor/viewer/titik tiga, label
  idle kamera dari state nyata, mode header + prioritas Back
  galeri), 0 failure/error/skipped. Tes noPurple lama lulus.
- Build offline `:app:testDebugUnitTest :app:assembleDebug`
  **BUILD SUCCESSFUL** (2m19s final). Jalur debug-signed keystore
  ter-pin sama seperti rilis sebelumnya.
- Badging: `com.df4tech.frameai`, versionCode 15, versionName
  1.5.3, label LARAS, ikon launcher, MainActivity launchable,
  minSdk 26/target 34.
- Sertifikat identik v1.5.2: SHA-256 `6a4ac45b…a851449cb`
  (apksigner, kedua APK) → install menimpa, model tetap ada.
- APK 67.901.877 byte, SHA-256
  `e654efd8e59910ad79f5b235991cea9dacf6368d3f7a61a1f9a329d1d5ea27d9`.

## Belum teruji (jujur)
Belum teruji di HP fisik/emulator: kelancaran morph + island
60fps di Dimensity 7300, rasa geser viewer vs pinch, autofokus
field cari, island di atas preview terang, landscape. Build +
unit test hijau bukan bukti rasa di perangkat.

## Skrip uji user
1. Install menimpa v1.5.2 (tanpa uninstall, model tetap ada).
2. Kamera: island "LARAS" di tengah atas, nav bawah tinggal
   Kamera|Galeri. Ketuk label island → Grid/Flash/Putar muncul;
   nyalakan Flash → label idle jadi "LARAS · Flash".
3. Ketuk ⋮ di island → pill bertransformasi jadi Pengaturan
   fullscreen; × → menyusut balik jadi island. Ulangi dari
   Galeri; buka Tentang → Back → Pengaturan → Back → galeri
   (posisi scroll sama).
4. Galeri: island "Terbaru · N"; tab geser mulus; ikon cari →
   field mengembang, ketik, ×, ‹; ikon urut ganti urutan; album
   masuk/keluar; ikon pilih banyak + long-press → Semua/Bagikan/
   Hapus/Batal; viewer: geser kiri/kanan, pinch, Edit/Bagikan/
   Favorit/Hapus, island+nav sembunyi.
5. Warisan v1.5.2: editor → Upscale → island menampilkan
   "Upscale NN%" naik, × di island membatalkan; selesai → pesan
   transien di island; Simpan → "Menyimpan…" → tersimpan di
   Pictures/LARAS.

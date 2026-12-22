# TEST REPORT — LARAS v1.5.1 (code13)

Tanggal: 2026-12-22. Pemicu: screenshot perangkat user
(Infinix NOTE 50X, v1.5.0) — toolbar navigasi bawah menimpa baris
kontrol kamera; label Galeri/Atur terpotong, jepret tertutup separuh.
Konfirmasi user: UI lama masih terbawa menumpuk versi baru.

## Nama baru: LARAS (sebelumnya FRAME AI)
Aplikasi berganti nama menjadi LARAS — dari "selaras": komposisi dan
warna diseimbangkan AI. Package tetap com.df4tech.frameai dan
keystore sama, jadi install menimpa versi lama dan model terunduh
serta preferensi tidak hilang. Hasil baru disimpan ke Pictures/LARAS;
folder lama Pictures/FRAME AI tidak dihapus/dipindah dan albumnya
tetap terbaca di galeri. Ikon launcher baru: huruf L + reticle
selaras arang-brass. Repositori lama dipertahankan (riwayat, release,
CI utuh) dan namanya diubah menjadi Laras dengan catatan dulunya Frame.

## Akar masalah
1. Toolbar navigasi kaca v1.5.0 dirender melayang (overlay) di
   MainActivity di atas semua destinasi.
2. Baris bawah lama v1.4.0 (kotak Galeri kiri, jepret tengah, Atur
   kanan) masih dirender CameraScreen pada posisi yang sama —
   duplikasi Galeri/Atur dengan navigasi baru.
3. Layar lain hanya menghormati inset navigation bar sistem, tanpa
   ruang cadangan untuk toolbar itu sendiri (grid galeri, viewer,
   snackbar, pesan galeri tertutup di tepi bawah).

## Komponen lama ditemukan & dihapus (bukan digeser)
- Kotak "Galeri" + tombol "Atur" baris bawah kamera; parameter
  onOpenSettings CameraScreen ikut dihapus. Tersisa status
  ("Subjek terdeteksi") + jepret tengah.
- SettingsDialog v1.4.0 (file dihapus) + tombol Atur header editor:
  duplikat layar Pengaturan v1.5.0; model tetap dikelola di tab AI
  editor dan Pengaturan navigasi, reset gaya di Pengaturan.
- Tombol "‹ Kembali" header Galeri dan Tentang: duplikat navigasi
  bawah; Back sistem tetap menangani album/viewer/seleksi.
- Komponen tak terpakai: PremiumTabIndicator, LocalGlassBlur,
  chipBrush/edgeBrush/onChip, FrameType, FrameIcon.
Bukti: grep SettingsDialog|PremiumTabIndicator|LocalGlassBlur|
chipBrush|edgeBrush|FrameType|FrameIcon di app/src/main + app/src/test
= nol hasil. Label "Galeri" yang tersisa di CameraScreen hanya tombol
layar izin kamera (bukan baris bawah).

## Perhitungan ruang bawah (portrait & landscape sama)
- Toolbar: isi 56dp (TextAction min 48dp + padding vertikal 4+4dp),
  margin bawah 14dp di atas inset navigation bar.
- Tepi atas toolbar = 14 + 56 = 70dp di atas inset.
- Token NavContentClearance = 84dp: konten bawah berhenti 84dp di
  atas inset yang sama → celah bersih 14dp di atas toolbar.
- Diterapkan: kolom status+jepret kamera, layar izin kamera,
  contentPadding grid + daftar album galeri, indikator muat,
  snackbar, bar aksi viewer, pesan galeri, spacer akhir
  Pengaturan & Tentang (84+24dp).
- Editor: navigasi sembunyi saat editor terbuka; panel dashboard
  dan overlay coret kini navigationBarsPadding agar tombol
  Simpan/aksi tidak masuk area gestur.

## Verifikasi
- Unit test 99/99 lulus (97 lama + 2 regresi layout v1.5.1),
  build offline sukses (2m45s).
- Badging: com.df4tech.frameai versionCode 13 versionName 1.5.1,
  label + ikon FRAME AI, launchable MainActivity.
- Sertifikat identik v1.5.0 (SHA-256 6a4ac45b…): install menimpa.
- 0 force-unwrap di app/src/main.
- APK 67.704.103 byte, SHA-256
  ead20dcb34ac10d6f8b656073147380459182eea9b568d613e2afb8b7c66ac7b.

## Belum teruji
Perbaikan visual belum dilihat di HP fisik oleh Remy; bukti saat ini
perhitungan inset/padding + pratinjau sebelum/sesudah. Skrip uji:
1. Install menimpa v1.5.0, buka Kamera: jepret utuh di atas toolbar,
   tidak ada label Galeri/Atur ganda, status terbaca.
2. Galeri: scroll grid sampai bawah, foto terakhir utuh di atas
   toolbar; buka viewer, bar Edit/Bagikan/Favorit/Hapus utuh.
3. Editor: tombol Simpan di atas area gestur; overlay coret sama.
4. Pengaturan & Tentang: scroll sampai akhir, item terakhir utuh.
5. Ulangi landscape.

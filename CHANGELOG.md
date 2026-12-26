# LARAS v1.5.18 (code32) — 2026-12-26

Android 7 + pengerasan startup kamera. Package dan keystore sama:
install menimpa v1.5.17, model terunduh tetap ada.

- Minimal **Android 7.0 (API 24)**, turun dari 8.0. Fitur API
  29/30/31 sudah dijaga cek versi; tidak ada dependensi yang
  memaksa minSdk di atas 24.
- Startup kamera bertingkat otomatis (keluhan tester Redmi
  Note 14 5G stuck di awal): bind FULL (semua opsi HAL + analisis)
  -> SIMPLE (tanpa opsi HAL tambahan) -> SAFE (preview + jepret
  saja), watchdog preview 7 detik menaikkan tingkat bila frame
  tidak mengalir, dan layar awal menampilkan status + tombol
  Coba lagi / Buka Galeri alih-alih hitam diam.
- Unit test 214/214. Belum teruji di HP fisik (Redmi Note 14 5G,
  perangkat Android 7, regresi HP utama menunggu vonis).

# LARAS v1.5.17 (code31) — 2026-12-26

APK universal arm32 + arm64, dan perbaikan fitur AI yang tampil
stuck 0%. Package dan keystore sama dengan v1.5.16: install
menimpa, model terunduh tetap ada. Dirilis ke GitHub atas perintah pengguna.

## 1. APK universal armeabi-v7a + arm64-v8a

- `abiFilters` kini `armeabi-v7a` + `arm64-v8a`. Semua dependensi
  native (CameraX, DataStore, graphics-path, OpenCV, ML Kit, ONNX
  Runtime) terbukti menyediakan kedua ABI; APK berisi 8 library
  `.so` untuk masing-masing ABI, dan library arm32 terverifikasi
  ELF 32-bit ARM.
- Perangkat Android 32-bit (mis. Redmi A1, Android 12 Go) kini bisa
  memasang LARAS; sebelumnya ditolak "tidak kompatibel" karena APK
  hanya berisi library arm64.
- **Klasifikasi performa tidak dipaksa Ringan oleh ABI** (keputusan
  user 2026-12-26): Ringan/Standar/Tinggi tetap adaptif dari
  RAM/core/SoC. Redmi A1 masuk Ringan karena RAM 2–3 GB + Helio
  A22, bukan karena arm32-nya.
- **Model AI berat tetap opsional**: tidak dibundel, hanya terpasang
  bila pengguna memilih mengunduhnya di Pengaturan > Model AI.
  Tanpa model, kamera/galeri/editor dasar tetap jalan dan fitur AI
  memakai fallback OpenCV berlabel jujur (kecuali colorize/hapus
  objek yang meminta unduh dulu).
- Pengaturan menampilkan label arsitektur proses, mis.
  "armeabi-v7a · 32-bit", untuk laporan tester.
- Ukuran APK naik 65 MB → 99 MB karena library arm32 ikut dibundel.

## 2. Fitur AI tidak lagi diam di 0%

Akar masalahnya berbeda per fitur:

- **Colorize**: progress pertama baru dikirim setelah inferensi
  selesai (langsung 90%) — selama model jalan tampilannya 0%.
- **Denoise/Deblur/Upscale**: progress baru bergerak setelah tile
  pertama selesai; tile pertama bisa lama. Fallback OpenCV tidak
  mengirim progress sama sekali.
- **Hapus objek (LaMa)**: diam di 0% selama persiapan.
- **Semua fitur**: fase muat foto resolusi penuh + crop sebelum
  mesin AI mulai tidak melaporkan apa-apa.

Perbaikan — progress bertahap dan monoton:

- Persiapan (muat foto → crop) tampil 1% → 3% → 5%.
- Progress mesin AI dipetakan ke 5–98%; 100% tidak pernah tampil
  sebelum hasil benar-benar diterapkan.
- Tile dilaporkan saat **mulai** dikerjakan (titik tengah tile),
  bukan hanya saat selesai; pembuatan sesi model ikut dilaporkan.
- Colorize/LaMa melaporkan tahap persiapan → inferensi → gabung
  hasil; fallback OpenCV melaporkan tahap mulai/selesainya.
- Progress tidak pernah mundur, mis. saat fallback OpenCV mulai
  setelah mesin AI gagal di tengah jalan.
- Persen di dalam satu tile/inferensi tunggal adalah estimasi
  tahap, bukan klaim presisi — yang dijamin: tidak diam di 0% dan
  selalu bergerak maju antar-tahap.

## Verifikasi

- Unit test **210/210 lolos** (7 tes baru v1.5.17: pengenalan
  arm32, klasifikasi tetap adaptif, progress tidak 0%/100% dini,
  tile pertama melapor saat mulai, progress monoton).
- APK: `com.df4tech.frameai` versionCode 31 versionName 1.5.17,
  minSdk 26, 8 `.so` armeabi-v7a (ELF 32-bit ARM) + 8 `.so`
  arm64-v8a, sertifikat identik v1.5.16.
- SHA-256 APK:
  `37991f000e87af035ae126fe29844658b80650976feffb72249443bcd4ceb073`
- **Belum teruji di HP fisik**, terutama: install + jalan di Redmi
  A1 (arm32), kecepatan AI di arm32 bila model diunduh, dan rasa
  progress barunya di Dimensity 7300. Lihat skrip uji HP.

---

# LARAS v1.5.16 (code30) — 2026-12-24

Perbaikan regresi v1.5.15 dari laporan uji HP pengguna: preview
foto di Editor hilang tertutup dashboard.

- Akar masalah: panel Editor memakai `heightIn(min = ...)` tanpa
  batas atas berisi anak `weight(1f)`, sehingga panel mengembang
  setinggi layar dan preview terukur 0dp.
- Tinggi panel kembali pasti (ciut 192dp, setengah 46%, penuh 74%);
  pesan status menambah panel ciut +44dp secara eksplisit.
- Fungsi murni `EditorPanelGeometry` membatasi panel maks 82%
  layar dan menjamin preview minimal 120dp.
- 4 unit test regresi geometri panel baru; total 203/203 lulus.
- Refinement v1.5.15 yang benar dipertahankan; nol perubahan
  core/data/ViewModel. Belum teruji HP fisik.

# LARAS v1.5.15 (code29) — 2026-12-24

Professional UI refinement, tanpa mengubah fitur, business logic,
atau navigasi (audit lengkap: `docs/UI-AUDIT-v1.5.15.md`).

- Design system terpusat di `ui/LiquidGlass.kt`: token `LarasType`,
  spacing 4pt, radius, target sentuh 48dp; masuk MaterialTheme
  (Typography + Shapes + colorScheme).
- Hardcode layar: literal `.sp` 103 → 0, radius literal 26 → 0,
  literal `.dp` 185 → 46 (geometri khusus terdokumentasi).
- Target sentuh di bawah 48dp diperbaiki, label aksesibilitas dan
  role/selected di kontrol utama, ripple terpotong bentuk komponen,
  inset status bar asli di Editor, font scaling besar dijaga.
- Warna tidak berubah: arang hangat + brass, tanpa ungu.
- 199/199 unit test lulus.

# LARAS v1.5.14 (code28) — 2026-12-24

Lima perbaikan dari uji HP pengguna:

- Stabilisasi viewfinder ditulis ulang: kompensasi lama mengikuti
  noise sensor mentah sehingga preview bergetar. Kini low-pass
  berbasis waktu, deadband, gain lebih kecil, spring teredam kritis
  tanpa osilasi, gain memudar saat sensor bergetar keras, dan
  EIS/OIS HAL diaktifkan bila perangkat mendukungnya.
- Panel Pengaturan bisa di-scroll (scroll bersarang dihilangkan),
  subkategori tahap 1 menjadi ikon saja tanpa tulisan.
- Pil zoom 1x|2x ringkas pas isi, tidak memanjang.
- Kunci AF/AE diganti konsep: tekan lama di viewfinder memicu kunci
  dan slide bar kecerahan baru muncul di samping titik kunci;
  default tidak ada slider.
- Tulisan Dynamic Island satu baseline sejajar; ikon putar kamera
  tepat di tengah lingkarannya.
- Tes 192/192 lulus. Tester Helio G35 RAM 4 GB melaporkan mode
  kamera terasa lebih ringan (profil Ringan).

# LARAS v1.5.13 (code27) — 2026-12-24

Perbaikan audit atas v1.5.12 (v1.5.12 sebaiknya dilewati):

- State UI dan kamera tidak lagi berbeda sesudah rebind: zoom/EV
  pilihan diterapkan ulang, kunci AF/AE jujur sesudah ganti profil.
- Thumbnail hasil terakhir menghormati EXIF.
- Profil Ringan/reduce-motion dihormati pil zoom; pil 2x hanya
  tampil bila maks zoom lensa benar-benar mencapai 2x.

# LARAS v1.5.12 (code26) — 2026-12-24

- UI bawah kamera pola kamera bawaan, ciri LARAS dipertahankan:
  putar kamera kiri, shutter tengah, thumbnail hasil terakhir kanan.
- Pil zoom 1x|2x morph menjadi slider horizontal logaritmik sampai
  10x atau maks perangkat (ditampilkan jujur), zoom halus spring.
- Kunci AF/AE dan slider eksposur (konsepnya diganti di v1.5.14).

# LARAS v1.5.11 (code25) — 2026-12-23

- Fase 0 audit performa (`docs/PERFORMANCE_AUDIT.md`) + Fase 1
  optimasi risiko rendah: cache pratinjau editor byte-bounded
  (maks 36 MB), thread analisis kamera dimatikan saat layar
  ditutup, evaluasi Adaptif dibatasi minimum 100 ms, client
  ML Kit dipakai ulang, OpenCV lazy-load.
- Keputusan Rust ditunda (`docs/RUST_DECISION.md`): gate
  profiling perangkat belum terpenuhi.
- Tes 165/165 lulus. Kualitas jepretan tidak berubah.

# LARAS v1.5.10 (code24) — 2026-12-23

- Profil performa adaptif Ringan/Standar/Tinggi otomatis dari
  RAM/core/SoC, saklar manual di Pengaturan > Kamera.
- Profil Ringan (perangkat lemah, mis. Helio G35 RAM 4 GB):
  preview kamera 960x540 maks 30 fps, analisis subjek lebih
  jarang, redraw sensor diperlambat dan diisolasi, stabilisasi
  pratinjau mati; editor/galeri/AI diringankan, fitur tidak
  dikunci. Perangkat kuat tetap profil Tinggi tanpa regresi.

# LARAS v1.5.9 (code23) — 2026-12-23

- Perbaikan bug tool Warna menampilkan gambar sesi sebelumnya: kunci
  cache pratinjau editor kini memuat id sesi + URI sumber, cache
  dikosongkan saat editor dibuka/ditutup, state editor lahir ulang
  per sesi. Tes regresi ditambahkan; total 156/156 tes lulus.

# LARAS v1.5.8 (code22) — 2026-12-23

- Horizon assist + water level vertikal kiri-kanan di viewfinder
  (saklar di Pengaturan > Kamera).
- Viewfinder lebih mulus (pratinjau 1920x1080, target FPS tertinggi
  dari HAL, SurfaceView) dan stabilisasi goyangan tampilan berbasis
  sensor dalam margin crop aman.

# LARAS v1.5.7 (code21) — 2026-12-23

- Pil liquid glass per tool (Crop | Warna | AI dan Frame | Hasil)
  dengan indikator aktif meluncur beranimasi.
- Zona bawah editor (status + Simpan) berbeda warna dari dashboard
  tool; panel Pengaturan grid dua kolom; logo LARAS di Tentang.

# LARAS v1.5.6 (code20) — 2026-12-22

- Pil bawah Kamera|Galeri tidak lagi terpotong saat berpindah;
  teks Dynamic Island tepat di tengah.
- Detail foto diperbaiki mendekati kamera bawaan tanpa mengubah
  warna LARAS (capture kualitas maksimum, JPEG 97, slider Detail).
- Adaptif cahaya rendah otomatis (burst stack), tanpa mode malam
  manual. Pengaturan dua tahap dari Dynamic Island (1/4 lalu 1/2
  layar, tidak pernah fullscreen).

# LARAS v1.5.5 (code17) — 2026-12-22

Tuning dari uji HP user atas v1.5.4: "teks Laras bagian dynamic
masih tidak seimbang, lalu animasi dynamic sudah lebih bagus tapi
bertabrakan dengan konten isi nya, isi tampil lebih cepat
dibandingkan jendela yang terbuka". Tempo morph 650/520ms v1.5.4
dipertahankan persis (user: animasi sudah lebih bagus); yang diubah
keseimbangan visual island dan koreografi isinya. Semua fitur,
galeri, editor, AI/upscale, bar bawah, dan isi Pengaturan tidak
berubah. Package dan keystore sama: install menimpa v1.5.4, model
terunduh tetap. Drive saja; GitHub tidak disentuh.

## 1. Island seimbang secara visual, bukan hanya geometris

Di v1.5.4 label memang sudah di pusat geometris pill, tapi zona
penyeimbang kiri kosong sedangkan kanan berisi divider + titik
tiga — bobot visual berat kanan, teks terasa tidak seimbang.

- Zona kiri pill kini terisi **mark LARAS**: reticle sudut brass
  dengan titik tengah, tepat di pusat zona kiri, mencerminkan
  pusat ⋮ di kanan. Simetri bobot kiri-kanan.
- **Divider vertikal sebelum ⋮ dihapus** — itu yang membuat kanan
  terasa ramai/berat; mark kiri adalah padanan visualnya.
- State AI/simpan/unduh: titik status brass kini di zona kiri
  sebagai penyeimbang (sebelumnya di dalam konten, ikut menggeser
  pusat teks); × batal di kanan mencerminkannya. Tidak dobel.
- **Kompensasi optik letterSpacing**: spasi trailing sesudah
  karakter terakhir menggeser glif ke kiri dari pusat kotaknya;
  teks digeser balik setengah letterSpacing (0,25dp untuk label
  0,5sp, 1dp untuk "LARAS" expanded 2sp) agar pusat optik = pusat
  pill.
- Area konten tengah minimum **72dp**: pill idle minimum
  72 + 48 + 48 = **168dp**, label pendek tidak menempel mark/⋮,
  jarak label-ke-mark = label-ke-⋮. Semua zona kini 48dp
  simetris (termasuk state Menyimpan…, pill tidak menyempit
  mendadak antar-state).
- Pill tumbuh/menyusut simetris dari tengah layar
  (`animateContentSize` alignment Center); label galeri panjang
  dan state expanded Grid|Flash|Putar tetap seimbang kiri-kanan.
  Target sentuh ⋮ tetap 48dp, ketuk label tetap jalan.

## 2. Koreografi isi morph: jendela dulu, isi menyusul

Sebelumnya satu kurva alpha untuk dua arah (0 di p≤0,28, penuh di
p=0,82): isi Pengaturan tampil saat jendela clip masih mengembang
sehingga teks terpotong/bertabrakan dengan tepi jendela, dan saat
menutup isi masih terlihat ketika jendela sudah menyusut.

- **Buka**: permukaan island mengembang kosong (tiga titik
  merenggang/memudar seperti sebelumnya) sampai progress **0,62**;
  isi baru fade masuk sesudahnya dan penuh di **p=0,98**. Saat isi
  mulai terlihat jendela sudah hampir sebesar layar — tidak ada
  teks terjepit tepi clip di fase mana pun.
- **Tutup asimetris**: isi memudar keluar lebih dulu, alpha habis
  saat progress turun ke **0,75**; sesudahnya jendela menyusut
  kosong jadi island dan titik tiga muncul kembali di fase akhir
  (p<0,30). Tidak ada isi terjepit jendela menyusut.
- Kurva smoothstep; geseran isi diperkecil 24dp → **12dp** dan
  ditambah skala halus **0,985 → 1** dari atas-tengah, semuanya di
  graphicsLayer (tanpa relayout per frame).
- **Interupsi kontinu**: membalik arah di tengah morph tidak
  membuat alpha melompat dari kurva buka ke kurva tutup. Alpha
  berangkat dari nilai saat interupsi lalu melebur ke kurva arah
  baru dalam jarak progress 0,18 (atau sampai ujung morph bila
  lebih dekat, agar alpha tetap tepat 1 di p=1 dan 0 di p=0).
- Reduce-motion tetap fade singkat 140ms; perilaku Back dan
  interupsi v1.5.4 dipertahankan.

Belum teruji di HP fisik: keseimbangan visual island dan rasa
koreografi jendela-isi hanya bisa dinilai di perangkat.

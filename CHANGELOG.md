# LARAS v1.5.1 (code13) — 2026-12-22

Perbaikan UI tertimpa dari screenshot perangkat (Infinix NOTE 50X).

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
Toolbar navigasi kaca v1.5.0 melayang di atas semua layar, tetapi
baris kontrol bawah lama v1.4.0 (kotak Galeri, jepret, Atur) masih
dirender di posisi yang sama; layar lain hanya menghormati inset
sistem tanpa ruang cadangan untuk toolbar itu sendiri.

## Dihapus (bukan digeser)
- Baris bawah lama kamera: kotak "Galeri" kiri + "Atur" kanan
  (duplikat navigasi). Tersisa status + jepret tengah.
- Dialog pengaturan lama v1.4.0 beserta tombol Atur di header
  editor; model dikelola di tab AI + layar Pengaturan.
- Tombol Kembali header lama di Galeri dan Tentang (duplikat
  navigasi bawah; Back sistem tetap bekerja).
- Komponen tak terpakai: indikator tab premium, blur lokal,
  brush chip lama, token tipe/ikon tak terpakai.

## Ruang cadangan toolbar
Token tunggal: toolbar 56dp + margin 14dp = tepi atas 70dp di atas
inset navigation bar; konten bawah semua layar berhenti 84dp di
atas inset (celah 14dp): kamera, grid/album galeri, viewer,
snackbar, pesan galeri, Pengaturan, Tentang. Editor (navigasi
sembunyi) kini menghormati inset navigation bar pada panel dan
overlay coret.

Berjalan sempurna di Infinix NOTE 50X 5G (Dimensity 7300, RAM 8 GB,
Android 16). Belum diuji di perangkat lain.

---

# FRAME AI v1.5.0 (code12) — 2026-12-22

Premium Photography Experience. Offline tetap mutlak: tidak ada cloud,
akun, iklan, atau langganan. Jaringan hanya untuk unduh model.

## Navigasi & desain
- Destinasi utama Kamera | Galeri | Pengaturan dengan toolbar kaca
  melayang di zona jempol; editor bersama dari kamera/galeri.
- Hybrid Premium Liquid Glass: token warna/tipografi/spasi/radius/
  ikon/motion terpusat, permukaan kaca translucent selektif + hairline,
  arang hangat + brass, nol ungu/neon, tanpa kartu-dalam-kartu.
- Animasi spring navigasi/tab/panel, reveal sebelum-sesudah, shutter,
  hormati reduce-motion & battery saver.

## Galeri perangkat (baru)
- Foto lokal via MediaStore (bukan hanya Pictures/FRAME AI): Terbaru,
  grid paging, Album, Favorit, viewer fullscreen pinch-zoom, info foto.
- Cari, urut 6 opsi, multi-select + bagikan, hapus & favorit lewat
  dialog sistem resmi (Android 11+; di bawahnya label jujur).
- Izin ditolak/akses parsial/kosong/rusak ditangani; Photo Picker
  sebagai alternatif akses terbatas. Edit membuka editor bersama,
  hasil tersimpan terpisah, original tidak ditimpa.

## AI Color Intelligence (baru)
- Tab Warna: mode Manual | AI. Manual utuh (Natural/Cinematic/Vivid/
  Mono + intensitas). AI menganalisis eksposur, white balance, kontras,
  highlight/shadow, saturasi, clipping, dan kulit (statistik OpenCV/
  klasik di perangkat, bukan model generatif) lalu merekomendasikan
  strategi + parameter adaptif + penjelasan + keyakinan.
- Rekomendasi tidak memaksa: terapkan saran, atur intensitas, geser
  eksposur/warna/kontras, reset, kembali manual — reversibel.

## Halaman Tentang (baru)
- Dari Pengaturan: banner + logo D4TECH, pengenalan aplikasi dan
  developer DF4TECH/Daffa, privasi, klaim perangkat, lisensi, tautan.

## Dipertahankan
- CameraX, crop AI 3 gaya, pipeline enhance, kelima model ONNX +
  unduh satu klik SHA-256 + fallback berlabel, simpan JPEG 92 ke
  Pictures/FRAME AI, crash reporter, keystore sama (install menimpa
  v1.4.0).

Berjalan sempurna di Infinix NOTE 50X 5G (Dimensity 7300, RAM 8 GB,
Android 16). Belum diuji di perangkat lain.

# Changelog

# FRAME AI v1.4.0 (code11) — 100% di perangkat

## Dihapus total: mode cloud
- Folder `core/online/` (Cloudflare, OnlineAdapter, OnlineClient) dihapus.
- `AppMode`, `CustomPreset` + preset unduhan, tab Online, strip
  OFFLINE/ONLINE di viewfinder, pengaturan Cloudflare/provider/kuota,
  dan `SecretCrypto`/`SecretStore` dihapus.
- Dashboard sekarang tiga tab: **Crop | Warna | AI**.
- Pengaturan hanya berisi model + reset gaya, dengan info:
  "Jaringan hanya untuk unduh model. Foto diproses 100% di perangkat."
- Izin INTERNET dipertahankan hanya untuk unduh model (komentar jujur
  di AndroidManifest).
- **Migrasi sekali jalan** saat pertama dibuka: kunci lama
  (`mode`, `endpoint`, `model`, `preset_id`, `api_key_enc`, `pack_url`,
  `pack_json`, `pack_version`, `cf_account_id`, `cf_token_enc`,
  `cf_quota`, `advanced_provider`) dihapus dari DataStore dan alias
  AndroidKeyStore `frameai_api_key` dihapus. Pembelajaran gaya tetap.

## Baru: inferensi offline semua model (ONNX Runtime 1.20.0 terbundel)
Engine generik `core/advanced/OnnxModels.kt` + matematika murni
`core/advanced/AiMath.kt`: nama/shape/tipe input-output dibaca dari
session saat runtime, output dibaca via FloatBuffer/ShortBuffer,
tiling overlap-blend, progress + batal antar tile, 4 thread,
cap sisi panjang 2048 (upscale tetap 4096), semua kegagalan kembali
sebagai pesan jujur + fallback berlabel.

Tab AI lima fitur, tiap baris: nama, status model
(Terpasang/ukuran/Unduh), aksi jalan. Label "menyusul" dihapus.
- **Upscale** — Real-ESRGAN (seperti sebelumnya), fallback 2x OpenCV.
- **Hapus objek** — LaMa dengan mode coret manual di atas foto
  (kuas Kecil/Sedang/Besar, Bersihkan, Batal, Terapkan). Coretan
  dipetakan lewat geometri letterbox persis; inferensi pada crop
  persegi konteks 512, hasil dikomposit hanya di area mask
  ber-feather. Tanpa model: tawaran unduh di tempat.
- **Denoise** — SCUNet (tile 512, pad kelipatan 64), fallback OpenCV.
- **Deblur** — NAFNet tile tepat 512 (graph terukur hanya jalan di
  512×512), fallback "Deblur OpenCV" (unsharp).
- **Colorize** — DDColor-tiny: abu-abu 512 masuk, Lab a/b keluar,
  L dari foto asli. Tanpa model tidak ada fallback palsu.
- **Pengganggu tepi** otomatis (OpenCV Telea) tetap ada, label jujur.

Hasil AI masuk jalur yang sama: preview hasil, tekan-tahan banding
sebelum/sesudah, simpan/bagikan. Pesan hasil menyebut model atau
fallback yang dipakai. Busy state + tombol Batal saat inferensi jalan.

## Verifikasi
- Unit test 50/50 lulus (15 baru di V140Tests: pad/refleksi, tile plan,
  konversi Lab, feather+komposit mask, bbox+konteks persegi,
  rasterisasi coretan, pemetaan letterbox, fp16, deteksi rentang).
- Graph keempat model baru divalidasi terhadap file terpin persis
  (SHA-256 cocok) + inferensi sintetis di ONNX Runtime desktop.
  Detail + level bukti per model: TEST-REPORT-v1.4.0.md.
- Build offline sukses; APK 67.439.587 byte, sertifikat sama dengan
  v1.3.4 (install menimpa), ikon/launcher terverifikasi badging,
  0 force-unwrap.
- **Belum teruji di HP fisik** — skrip uji per fitur ada di
  TEST-REPORT-v1.4.0.md.

Semua perubahan penting FRAME AI, terbaru di atas.

## FRAME AI v1.3.4 (code10) — 2026-12-22

UI kamera profesional, tumpukan dihilangkan. Logika fitur, warna foto,
model, unduhan satu klik, dan online gratis tidak berubah dari v1.3.3.

## Referensi
Halide, Blackmagic Camera, Leica FOTOS, Moment, Lightroom Mobile,
VSCO, Pixel Camera, kamera iPhone (sumber di pratinjau + test report).

## Viewfinder
- Dua baris chip pill bertumpuk (Galeri/Flash/Putar +
  Offline/Online/Pengaturan) → satu bar atas teks polos
  (merek · Grid/Flash/Putar) + strip mode OFFLINE/ONLINE teks di
  zona jempol, pola iPhone/Pixel.
- Panel kartu kaca melayang → scrim gradien menyatu tepi layar.
- Grid sepertiga opsional (toggle Grid), reticle subjek cincin halus.
- Jepret cincin putih + inti brass; kiri Galeri/Edit, kanan Atur.
- Scrim tepi atas/bawah untuk keterbacaan di preview terang;
  status bar + navigation bar insets dihormati.

## Editor
- Header 3 chip → bar ramping ‹ Kembali / FRAME AI / Atur.
- Foto full-bleed tanpa kartu membulat; FRAME/HASIL teks tepi bawah;
  label SEBELUM hanya saat menahan; pill SESUDAH dihapus.
- Panel satu permukaan datar + hairline atas; tab teks garis bawah
  brass (pill di dalam pill dihapus).
- Crop: thumbnail gaya tanpa kartu, rasio/platform deretan teks.
- Warna: preset daftar baris hairline (grid kartu dihapus).
- AI: aksi + model baris hairline; Online: kuota polos, fitur baris.
- Tombol Simpan radius 14, tetap selalu terlihat.

## Pengaturan
- Kartu kuota/model/provider → baris hairline.
- Dialog unduh di atas dialog dihapus: konfirmasi sebaris dua ketuk
  ("Unduh" → "Unduh 208,0 MB?"), sama seperti tab AI.

## Sistem
- Token spasi 4/8/16/24/32dp, padding tepi 20dp, baris 56dp.
- Komponen glassCard/glassChip/GlassPanel dihapus dari kode agar
  kartu-dalam-kartu tidak bisa kembali diam-diam.
- Nol ungu tetap (test), aksen brass hemat, teks tetap pendek.
- Keystore sama, install menimpa v1.3.3. Unit test 43/43.
- Belum teruji di HP fisik.

## FRAME AI v1.3.3 (code9) — 2026-12-22

UI elegan minimalis, tanpa ungu, teks penjelas dipangkas. Logika fitur,
warna foto, model, dan unduhan satu klik tidak berubah dari v1.3.2.

## Warna
- Palet "Golden Hour" (violet pekat + gradien senja + warna per fitur)
  diganti total: netral arang hangat + satu aksen brass redup.
  - Ink `#0B0A08`, Surface `#14120F`, Raised `#1F1C16`, Dialog `#161310`
  - Kaca `#262119` → `#100E0B`, hairline putih hangat 14%
  - Aksen brass `#C9A15A`, aksen lembut `#D8B878`, teks di atas aksen `#171106`
  - Teks `#F5F0E6` / `#DCD4C4` / `#B0A692`
  - Status redup: Ready `#8FB573`, Warning `#D9A441`, Danger `#D97762`
- Nol ungu/violet di seluruh token dan layar (test otomatis).
- Dihapus: gradien signature, warna identitas per fitur/model, warna
  mode Online/Offline yang berbeda, titik warna, glow/bayangan chip.
- Tombol jepret: lingkaran brass berbingkai putih hangat. Tab dashboard:
  segmented control monokrom, titik brass kecil pada tab aktif.
- Mode Online/Offline dibedakan label saja, aksen yang sama.

## Teks
- Paragraf penjelas di viewfinder, dashboard, tab AI/Online, pengaturan,
  dan dialog unduh dihapus; diganti label 1–3 kata + status singkat
  (mis. "Terpasang", "208,0 MB", kuota "82%").
- Terukur pada 4 file UI: 255 string / 1.064 kata → 189 string / 300 kata
  (−72% kata). Pesan status ViewModel juga dipendekkan.
- Informasi wajib tetap tampil ringkas: ukuran unduhan, lisensi, sumber,
  status model, token kosong, fitur menyusul, error.

## Lainnya
- Tipografi: label seksi kapital berjarak (RASIO, PRESET, MODEL, KUOTA),
  hierarki lebih lega, radius konsisten 20/14/pill.
- Animasi tetap smooth, damping dinaikkan (tidak bouncy).
- Versi metadata online 1.3.3. Keystore sama, install menimpa v1.3.2.

## FRAME AI v1.3.2 (code8) — Changelog

Tema: warna berkarakter (UI + foto) dan satu dashboard pemrosesan utuh.
Logika fitur/model/unduhan/online tidak berubah; ini penataan UI +
penguatan grade warna foto.

## 1. Palet UI "Golden Hour" (token terpusat di `ui/LiquidGlass.kt`)

Arah dari skill ui-ux-pro-max (search color "photography camera vibrant
dark" + style "glassmorphism dark vibrant"): palet fotografi murni
hitam-putih ditolak karena justru pucat/netral; yang dipakai
glassmorphism di atas latar vibrant dengan kontras teks ≥4,5:1.

Diagnosis lama: satu aksen amber pastel #FFC24B untuk semua hal,
permukaan abu netral #2A2A33→#101014, teks abu #D8D8DE/#B9B9C4 di atas
abu, hardcoded #CCC/#AAA/#999/#888/#777 di layar, latar editor #141414,
dialog #141419, tanpa warna identitas fitur/mode.

Token baru (satu sumber kebenaran, semua layar memakainya):

| Token | Hex | Token | Hex |
|---|---|---|---|
| Ink | #0D0618 | SignatureStart | #FF7A18 |
| SurfaceDeep | #1B0F2E | SignatureEnd | #FF2E7E |
| SurfaceRaised | #2A1747 | Accent | #FF4D5E |
| DialogContainer | #170B28 | AccentSoft | #FFB25E |
| PanelTop | #3B1D63 | Violet | #8B5CF6 |
| PanelBottom | #12081F | ModeOnline / Offline | #22D3EE / #A78BFA |
| Ready / Warning / Danger | #34D399 / #FBBF24 / #FB4D6D | TextPrimary/Secondary/Muted | #FFF7ED / #E9DFF5 / #C9B8E3 |

Warna identitas fitur: Upscale #22D3EE, Hapus objek/LaMa #A78BFA,
Colorize #FF5C8A, Denoise #2DD4BF, Deblur #60A5FA, Crop #FFB020,
Enhance #FF7A18 — sebagai titik/strip/border/label di kartu model,
tombol fitur editor, dan tab dashboard.

Perubahan per layar:
- Viewfinder: panel kaca violet, chip mode aktif berwarna mode-nya
  (Online cyan, Offline violet) dengan transisi `animateColorAsState`
  (instan bila reduce-motion), tombol jepret gradien signature,
  titik subjek aksen, thumb Edit berborder amber crop.
- Editor/dashboard: latar Ink, bracket frame amber crop, slider aksen,
  tombol Simpan gradien signature, status Ready/Warning/Danger pekat.
- Pengaturan + dialog unduh: container #170B28, kartu model berborder
  warna identitas, progress unduh sewarna model, progress kuota aksen
  (Warning bila sisa <1.000), field violet/amber, switch aksen.
- Chip tidak terpilih: kaca violet (bukan putih abu yang hilang di
  preview terang). Chip terpilih: gradien signature / warna mode,
  teks Ink (putih di atas aksen hanya 3,2:1; Ink 6,1:1).
- Alpha panel kaca dinaikkan tipis (0,62→0,78 atas) demi kontras di
  atas preview putih murni. Tanpa blur backdrop mahal; target sentuh
  ≥48dp tidak berubah.

## 2. Warna foto diperkuat (`core/enhance/ColorGrade.kt` baru)

Diagnosis pucat (dari kode v1.3.1): gain saturasi foto normal hanya
±1,00–1,03 (cap 1,28, basis colorfulness terlalu konservatif), kontras
linear pivot abu tengah (clipping simetris, midtone datar), white
balance gray-world penuh menetralkan cast hangat yang disengaja,
eksposur menarik foto terang turun ke 0,45, Cinematic memotong
saturasi ×0,82. Terbukti di pengukuran: Natural lama mengubah
saturasi rata-rata 0,259→0,264 dan kontras RMS malah turun.

Parameter baru (semua diskala slider intensitas, default 70%):
- Saturasi HSV: foto normal ±1,20 (cap 1,40 foto kusam, dilindungi
  ke 1,04 bila sudah warna-warni).
- Vibrance selektif: warna lemah naik paling banyak (+28% di S=64),
  warna jenuh dilindungi (+4% di S=230), hue kulit hanya 35% vibrance
  (mask HSV feathered) agar wajah tidak oranye.
- Kurva kontras S (smoothstep, monoton, ujung tetap → highlight
  roll-off) + black/white point terukur dari persentil luma p1/p99
  foto itu sendiri, terbatas (hanya foto berkabut yang di-stretch).
- White balance parsial 55% — cast senja/lampu hangat dipertahankan.
- Eksposur target 0,47, cap bawah dilunakkan; kontras linear kini
  pembantu ringan (cap 1,10); CLAHE lokal tetap.
- Preset dibedakan jelas: Natural hidup tapi jujur; Cinematic kurva
  lebih dalam + split tone teal/orange halus + roll-off (saturasi
  hanya ×0,92); Vivid saturasi ×1,22 + vibrance ekstra; Mono tetap
  mono (saturasi/vibrance 0 di intensitas penuh).
- Fallback tanpa OpenCV mengaproksimasi grade (vibrance→saturasi,
  kurva→kontras) dan tetap dilabeli jujur.

## 3. Satu dashboard pemrosesan utuh (editor dirancang ulang)

Pilihan: panel bawah bertingkat + tab segmen, bukan grid semua aksi.
Alasan: 20+ aksi dalam satu grid justru ribet dan labelnya panjang;
tab mengelompokkan niat (Crop | Warna | AI | Online), foto tetap
terlihat di tengah, simpan selalu terjangkau ibu jari.

- Foto di tengah: saklar Frame/Hasil di pojok foto; mode Hasil =
  hold-to-compare (tekan-tahan melihat sebelum). Pindah tab otomatis
  mengganti tampilan (Crop=frame, tab lain=hasil live).
- Panel Liquid Glass bawah 3 tingkat: ciut (tab + simpan saja) →
  setengah → penuh; seret handle atau ketuk; animasi spring,
  reduce-motion instan; subjek foto tidak tertutup permanen.
- Tab Crop: kandidat gaya + skor, rasio, pilih subjek, reset frame,
  platform/area aman.
- Tab Warna: 4 preset berkarakter + preset unduhan, slider intensitas,
  ringkasan grade.
- Tab AI: aksi offline (Upscale, Hapus Pengganggu, Denoise) dengan
  status jujur di tempat + daftar 5 model dengan status terpasang/
  belum dan unduh satu klik langsung dari dashboard (ketuk dua kali
  sebagai konfirmasi ukuran; progress + Batal di tempat). Deblur/
  Colorize tampil dengan label "fitur menyusul", tidak disembunyikan.
- Tab Online: saklar Offline/Online berwarna, bar kuota + sisa
  neurons, status token (bila kosong: tombol langsung ke Pengaturan),
  prompt, grid 8 fitur beridentitas warna, Generate, buang hasil.
- Pesan status + Simpan/Bagikan/Buka/Selesai selalu terlihat di dasar
  panel. Titik kuning di tab AI/Online bila ada yang perlu perhatian.
- Pengaturan mendalam (token, provider lanjutan, hapus model, reset
  pembelajaran) tetap di dialog Pengaturan. Semua aksi memakai
  ViewModel/state yang sama — tidak ada logika baru yang diduplikasi.

## Rilis
- versionCode 8, versionName 1.3.2, keystore sama (install menimpa
  v1.3.1), unit test 41/41 lulus (10 baru: token palet/kontras,
  LUT kurva/vibrance/split-tone, planner/preset).
- Belum teruji di HP fisik; penilaian warna akhir di layar pengguna.

## FRAME AI v1.3.1 (code7) — Changelog

## Setup offline satu klik unduh model
- URL unduhan langsung, ukuran byte persis, dan SHA-256 kelima model
  AI lokal kini tertanam di katalog aplikasi (terverifikasi ke metadata
  Hugging Face 2026-12-22). Field URL dan SHA-256 manual di dialog
  unduh dihapus — tinggal klik **Unduh → Unduh sekarang**.
- Dialog konfirmasi menampilkan nama, fitur, ukuran persis, lisensi,
  dan sumber repo; model tersimpan di aplikasi dan bisa dihapus.
- Tombol **Unduh semua model** dengan total ukuran (kelimanya
  500,7 MB), mengunduh berurutan yang belum terpasang, bisa dibatalkan,
  kegagalan satu model tidak menghentikan sisanya dan dilaporkan
  per model.
- Verifikasi unduhan diperketat: ukuran byte harus persis dan SHA-256
  wajib cocok, kalau tidak file dibuang dengan pesan alasan jujur.
- Ukuran katalog dikoreksi ke ukuran asli: LaMa 208 MB (sebelumnya
  tertulis ±100), DDColor-tiny fp16 123 MB, SCUNet 73 MB, NAFNet 92 MB,
  Real-ESRGAN 5 MB.

## Runtime ONNX terbundel + upscale AI sungguhan
- ONNX Runtime Android 1.20.0 (AAR resmi Maven Central, SHA-1
  terverifikasi) dibundel; APK membesar dari 49,0 MB ke 67,5 MB
  karena library native arm64.
- Setelah Real-ESRGAN terunduh (4,9 MB), tombol Upscale di editor
  menjalankan inferensi Real-ESRGAN general-x4v3 di perangkat
  (tiling 256px + overlap, output maks 4096px). Bila model belum
  terunduh atau inferensi gagal, fallback OpenCV Lanczos+sharpen
  dipakai dan dilabeli jujur di pesan hasil.
- Model lain (LaMa/DDColor/SCUNet/NAFNet) siap unduh satu klik;
  jalur inferensinya menyusul per fitur.

## Lainnya
- versionCode 7, keystore sama: install menimpa v1.3.0.
- Unit test 31/31 lulus, termasuk test katalog baru (URL https,
  SHA-256 64 hex, ukuran persis, total 500.737.264 byte).
- Belum teruji di HP fisik; unduhan model nyata dari HP dan inferensi
  Real-ESRGAN di Dimensity 7300 menunggu uji pengguna.

## FRAME AI v1.3.0 (code 6) — Log Perubahan
- Dua mode eksplisit persisten: Offline sederhana / Online gratis.
- Online utama: Cloudflare Workers AI free tier (FLUX.2 klein 4B edit
  <512px input + blend ke resolusi crop, FLUX.1 schnell generate,
  kuota perkiraan 10.000 neurons/hari reset 00:00 UTC, panduan setup
  gratis, token terenkripsi AES-GCM AndroidKeyStore).
- Adapter generik provider: pengaturan lanjutan, default mati.
- Offline: preset Natural/Cinematic/Vivid/Mono + preset unduhan dari
  URL user, platform TikTok/Reels/Shorts/Feed IG safe-area, rasio 9:16,
  pembelajaran gaya DataStore (prioritas/★/reset), fitur OpenCV
  upscale/inpaint pengganggu tepi/denoise berlabel jujur.
- Model lokal: katalog Real-ESRGAN/LaMa/DDColor/SCUNet/NAFNet +
  manajer unduh (ukuran/progress/batal/SHA-256/hapus). Runtime ONNX
  belum tersedia offline — model belum dieksekusi, tidak dibundel palsu.
- Performa: preview downscale adaptif termal/baterai + cache, ML Kit
  lazy, OpenCV init paralel, capture minimize-latency, arm64 saja.
- UI Liquid Glass ringan + animasi spring/tween + reduce-motion.
- Privasi: upload hanya saat fitur online ditekan; offline tanpa jaringan.

## v1.2.1 / v1.2.0

- Arah baru: tanpa arahan gerak kamera; AI crop sesuai frame dan
  memperbagus gambar di editor.
- v1.2.1 memperbaiki bug audit mandiri v1.2.0 (tanda straighten,
  simpan galeri API 26–28, race editor, EXIF mirror).

# FRAME AI v1.3.4 — Test Report

## Audit tumpukan UI (dari kode v1.3.3)
| Layar | Tumpukan ditemukan | Penyebab |
|---|---|---|
| Viewfinder | Dua baris chip pill di atas preview (Galeri/Flash/Putar, lalu Offline/Online/Pengaturan di top 96dp) | Kontrol tepi dan mode sama-sama jadi chip melayang |
| Viewfinder | Panel kartu kaca inset 12dp berisi status + baris jepret | Dashboard mini di atas foto |
| Editor | Header judul + 3 chip, mode diduplikasi dari kamera/tab Online | Navigasi dan status dicampur |
| Foto | Kartu membulat berborder + chip Frame/Hasil melayang pojok + pill SESUDAH | Overlay di atas subjek |
| Panel | Wadah pill tab berisi pill tab terpilih | Segmented control dua lapis |
| Tab Crop | Kartu kandidat (thumb+label+skor) di dalam sheet | glassCard per item |
| Tab Warna | Grid kartu preset 2 kolom di dalam sheet | glassCard per preset |
| Tab AI | Kartu aksi + kartu model bertumpuk di dalam sheet | glassCard per baris |
| Tab Online | Kartu kuota + grid kartu fitur di dalam sheet | glassCard per blok |
| Pengaturan | Kartu kuota/model/provider dalam dialog + dialog unduh di atas dialog | Konfirmasi modal berlapis |

## Referensi yang dibaca
- Halide https://halide.cam/ dan analisis https://blakecrosley.com/guides/design/halide
- Blackmagic Camera https://www.blackmagicdesign.com/products/blackmagiccamera
- Leica FOTOS https://www.core77.com/posts/80782/Leicas-FOTOS-App-When-Iconic-Industrial-Design-Heritage-Meets-The-Mobile-Age
- Moment https://www.shopmoment.com/blogs/journal/moment-pro-camera-ii-walkthrough
- Lightroom Mobile https://pixelbubble.com/posts/lightroom-mobile-got-a-makeover-heres-what-actually-changed-and-how-to-use-it/
- VSCO https://www.vsco.co/learn/getting-started-vsco
- Pixel Camera https://support.google.com/pixelcamera/answer/2838995?hl=en
- Kamera iPhone https://support.apple.com/guide/iphone/set-up-your-shot-iph3dc593597/26/ios/26

Pola diadopsi: viewfinder bersih kontrol tepi + zona jempol, strip
mode teks, grid tipis opsional, satu permukaan panel, tab garis
bawah, daftar baris hairline, label kapital kecil, aksen hemat,
spacing 4/8pt. Skill benar-benar dipakai: ui-ux-pro-max (search ux +
stack jetpack-compose; hasil kamera generik ditolak sebagai di luar
topik), mobile-principles (zona jempol, target 48dp, safe area),
design-audit (checklist), android_apk_crash_gate.

## Perubahan per layar
Lihat CHANGELOG-v1.3.4.md dan pratinjau-ui-v1.3.4.html.
Semua fitur tetap terjangkau: crop/rasio/platform/subjek, preset +
intensitas, AI offline + unduh model, online + kuota + generate,
simpan/buka/bagikan, pengaturan token/provider/model/reset gaya.

## Verifikasi
- Unit test 43/43 lulus (41 lama + 2 token spasi v1.3.4), termasuk
  nol ungu dan kontras palet ≥4,5:1.
- Build offline sukses (.offline/frame-gradle.sh).
- Badging: com.df4tech.frameai versionCode 10 versionName 1.3.4,
  label FRAME AI, ikon launcher ada, MainActivity launchable.
- Sertifikat sama dengan v1.3.3 (SHA-256 cert identik): install
  menimpa. 0 force-unwrap (!!) di source. 0 hex warna hardcoded
  di layar fitur.
- glassCard/glassChip/GlassPanel: 0 pemakaian, definisi dihapus.
- Target sentuh: TextAction/baris/tab ≥48dp, jepret 76dp.

## Jujur belum terbukti
- Belum teruji di HP fisik: tumpukan yang hanya terlihat di
  perangkat nyata (notch, gesture bar, landscape, font besar)
  menunggu uji pengguna.
- Landscape memakai zona jempol bawah yang sama (lebih ringkas),
  belum rail samping khusus.

## Skrip uji HP
1. Install menimpa v1.3.3, buka dari launcher.
2. Viewfinder: hanya bar atas + strip mode + jepret; toggle Grid,
   Flash, Putar; ketuk preview untuk titik subjek.
3. Jepret → editor: foto full-bleed, tab CROP/WARNA/AI/ONLINE.
4. Crop: ganti gaya/rasio/platform, seret + cubit frame, Subjek.
5. Warna: ganti preset baris, geser intensitas, tahan foto (SEBELUM).
6. AI: jalankan Upscale; model belum terpasang → Unduh → ketuk lagi
   konfirmasi ukuran; batal unduhan.
7. Online: aktifkan, cek kuota, token kosong → Atur.
8. Pengaturan: mode, token, unduh model sebaris, hapus model,
   lanjutan, reset gaya, Simpan/Tutup.
9. Simpan → Buka/Bagikan/Selesai. Putar landscape, ulangi jepret.
10. Laporkan langkah mana yang masih terasa tertumpuk.

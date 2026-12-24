# LARAS v1.5.15 — Laporan Audit & Refinement UI

Master prompt Professional UI Refinement, dikerjakan 2026-12-24 dari
tree v1.5.14 (code28) ke v1.5.15 (code29). Baseline lock berlaku:
semua fitur dipertahankan, business logic/data/API tidak diubah,
video tetap diparkir, offline-only, tanpa ungu, Dynamic Island +
nav Kamera|Galeri + panel Pengaturan ¼→½ layar + bottom UI pola
referensi user + pil tool liquid-glass dipertahankan sebagai
identitas. GitHub tidak dipush.

## Phase 1 — Audit (temuan konkret, terpenting dulu)

Inventaris: Kamera (izin, viewfinder, island expanded, pil zoom,
kunci AF/AE + slider EV, horizon/water level, dialog error),
Galeri (tab, cari, seleksi, album, grid, viewer, snackbar, menu
urut, empty/loading/error), Editor (bar atas, loading, error,
crop/warna/AI, coret, panel bertingkat, zona simpan), Pengaturan
(menu ikon, model, kamera, gaya, privasi, tentang), Tentang,
dialog crash, island semua state.

1. **MaterialTheme setengah jadi** (`MainActivity.kt`): hanya
   colorScheme. Komponen Material mewarisi default asing: judul
   AlertDialog 24sp, DropdownMenu radius 4dp, Snackbar radius
   kecil, teks tombol 14sp — tidak satu bahasa dengan layar custom.
2. **Tipografi tersebar**: 103 literal `.sp` di 6 file layar
   (10–34sp), termasuk chevron teks `›` pada 14/18/20sp di tiga
   layar dan `‹ Kembali` di Editor — glif font, bukan ikon vektor,
   alignment-nya bergantung font.
3. **Spacing acak**: 185 literal `.dp` di layar; nilai 6/10/13/14dp
   muncul di samping skala 4/8/16/24 yang sudah ada. Contoh: spacer
   10dp dan 6dp bergantian di Editor, padding vertikal 13dp tombol
   Simpan, padding 10dp TextAction.
4. **Radius tidak berskala**: 26 literal radius di layar
   (6/8/10/16/24dp + `RoundedCornerShape(50)` persen) dan token
   ganda `Glass.Radius*` vs `FrameRadius.*` dengan nilai sama.
5. **Target sentuh di bawah 48dp**: segmen pil liquid-glass 40dp,
   handle panel Editor 36dp, chip profil performa 44dp, tombol
   OutlinedButton izin ±40dp (default Material), tombol dialog
   ±40dp. Pil zoom 30×36dp adalah pengecualian atas instruksi
   eksplisit user v1.5.14 (ringkas 66dp) — dipertahankan.
6. **Aksi tanpa label aksesibilitas**: shutter (aksi utama!) dan
   thumbnail hasil terakhir tidak punya contentDescription; tanda
   zoom, tab Galeri, segmen pil tool, kartu crop, preset, chip
   profil, sel foto tidak mengekspos role/selected.
7. **Ripple tidak terpotong**: TextAction, IconAction, segmen nav,
   titik tiga island, kartu crop, aksi viewer — ripple persegi
   meluber keluar bentuk komponennya.
8. **Editor bar atas menebak inset**: padding vertikal 24dp sebagai
   pengganti statusBarsPadding; merek tidak tepat tengah
   (Spacer 64dp tidak sama lebar dengan "‹ Kembali").
9. **Panel Editor ciut pas-pasan**: 168dp = handle 36 + pil 48 +
   spacer 10 + zona simpan 74; pesan status 2 baris bisa menekan
   tombol Simpan keluar panel (tinggi tetap, tanpa ruang tumbuh).
10. **Bentuk tombol tidak konsisten**: Simpan radius 14, tetapi
    Buka/Bagikan/Selesai pill penuh (default Material); tombol
    izin dan galeri kosong juga pill.
11. **Warna komponen disalin**: SwitchDefaults.colors 3× identik di
    Pengaturan, SliderDefaults.colors 4× identik di Editor.
12. **Geometri tidak sinkron**: slider kecerahan digambar 34dp
    padahal `LockOverlayGeometry.SLIDER_WIDTH_DP` mencadangkan
    38dp; tab Galeri berganti bobot font saat aktif sehingga lebar
    teks melompat (nav bawah sudah diperbaiki v1.5.6, Galeri belum);
    placeholder cari dan teks isian tidak berbagi baseline yang
    sama (padding vertikal 14dp tebakan).
13. **Font scaling / layar kecil**: island expanded
    (LARAS+Grid+Flash+Putar+zona 96dp) terpotong pada fontScale
    besar di layar sempit; banyak teks satu baris tanpa
    maxLines/ellipsis (status kamera, label pil, judul baris model,
    nama preset/AI, tombol Buka/Bagikan/Selesai, snackbar).
14. **State kosong/error polos**: galeri kosong dan editor gagal
    buka hanya teks tanpa penanda visual; indikator loading
    24/28/default bergantian; baris AI yang tidak bisa dijalankan
    tetap seterang baris aktif (state disabled tidak terbaca).
15. Kontras **bukan** masalah: terhitung TextPrimary/Ink 17,4:1,
    TextSecondary/Ink 13,4:1, TextMuted/Ink 8,2:1,
    TextMuted/SurfaceRaised 7,1:1, Accent/Ink 8,2:1,
    OnAccent/Accent 7,8:1, Danger/Ink 6,4:1 — semua di atas 4,5:1.
    Warna hex memang sudah nol di layar (token Glass sejak v1.3.3).

## Phase 2 — Design system (token terpusat)

Satu file token: `ui/LiquidGlass.kt` (Glass + FrameRadius +
LarasType), masuk juga ke MaterialTheme (colorScheme lengkap,
Typography, Shapes) agar komponen Material satu bahasa.

- Warna: tidak berubah (arang hangat + satu aksen brass, tanpa
  ungu, tidak pucat). Ditambah token alpha semantik
  (ScrimLight 0,18 / Scrim 0,45 / Muted 0,55 / ScrimStrong 0,72 /
  OverlayStrong 0,94) dan ketebalan garis (Hairline 1 / Emphasis 2).
- Tipografi `LarasType`: Micro 10, Caption 11, Label 12, Body 13,
  BodyLarge 14, Title 15, TitleLarge 17, Headline 22, Brand 26,
  Display 34, Button 16; tracking Tight 0,5 / Normal 1 / Wide 1,5 /
  Section 2 / Brand 3 / Display 4; line height Label 18 / Body 19 /
  BodyLarge 21 (rasio ≥1,4).
- Spacing 4pt: 4/8/**12 (baru)**/16/20 (EdgePadding)/24/32.
- Radius: Small 8 / Medium 14 / Large 20 / XLarge 28 (= panel
  Pengaturan) / Pill. `Glass.Radius*` kini alias FrameRadius.
- Komponen: TouchTarget 48, ButtonHeight 52, PrimaryActionHeight
  54, RowHeight 56, ikon 20/24/28, ProgressSize 28,
  ProgressThickness 3.
- Warna Switch/Slider: `larasSwitchColors()` /
  `larasSliderColors()` satu sumber.
- Token dikunci 7 unit test baru (`V1515Tests`) agar tidak drift.

Nilai khusus yang sengaja dipertahankan (terdokumentasi di kode):
shutter 76dp + border 3 + padding 7 (geometri inti brass), pil
zoom ringkas 66×36dp (instruksi user), scrim viewfinder 104/300dp,
tabung water level 10×180dp, slider EV 180dp, grid foto celah 2dp,
thumbnail crop 64dp, ubin subkategori 64dp, logo Tentang 72/96dp,
stroke ikon 1,8dp, indikator scroll panel 3×36dp.

## Phase 3 — Refinement per layar

- **MainActivity/island/nav**: Typography+Shapes+colorScheme
  lengkap; ripple segmen nav dan titik tiga terpotong bentuknya;
  wordmark LARAS di island expanded disembunyikan pada
  fontScale > 1,15 agar Grid/Flash/Putar tidak terpotong; judul
  panel ellipsis; dialog crash radius Large + tipografi token +
  tombol 48dp.
- **Kamera**: shutter berlabel aksesibilitas dinamis
  (Jepret foto/Batalkan jepretan) + press feedback menyusut 0,94;
  thumbnail berlabel; tanda zoom role/selected; tombol izin
  radius Medium + target 48/52dp; dialog error konsisten; status
  ellipsis; slider EV selebar konstanta geometrinya (38dp); area
  seret slider zoom 26→32dp.
- **Editor**: bar atas statusBarsPadding asli, merek tepat tengah,
  chevron vektor; handle panel 48dp + label; pil tool target
  segmen 48dp (visual indikator tetap 40dp); panel ciut
  168→192dp dan tinggi minimum (pesan status tidak lagi menekan
  Simpan); Simpan/Buka/Bagikan/Selesai satu bentuk radius Medium;
  kartu crop/preset role+selected+ellipsis; chevron AI vektor;
  baris AI nonaktif diredupkan; state error berpenanda reticle +
  teks tengah; kontrol coret bisa scroll horizontal di font besar.
- **Galeri**: tab bobot tetap (tidak melompat) + role Tab/selected;
  placeholder cari sejajar teks; menu urut + snackbar radius
  Medium; sel foto role/selected; chevron album vektor; aksi
  viewer ripple terpotong + label; empty state berpenanda reticle
  + tombol radius Medium; loading satu ukuran.
- **Pengaturan/Tentang**: chip profil 44→48dp + selected; judul
  baris model Title 15 (sama dengan baris lain) + ellipsis; switch
  satu sumber warna; chevron vektor; ikon ubin token.
- **Komponen bersama**: TextAction padding skala + ripple
  terpotong + ellipsis 2 baris; IconAction ripple lingkaran;
  SectionLabel ellipsis; pil liquid-glass segmen 48dp + Tab
  semantics (identitas liquid-glass dipertahankan, hanya
  konsistensinya dirapikan).

## Phase 4 — Consistency check (sebelum → sesudah, file layar)

| Ukuran | v1.5.14 | v1.5.15 |
| --- | ---: | ---: |
| Literal `.sp` di 6 file layar | 103 | **0** |
| Literal radius di layar | 26 | **0** |
| Hex warna di layar | 0 | 0 |
| Literal `.dp` di 6 file layar | 185 | **46** |

Sisa 46 `.dp` seluruhnya geometri khusus terdokumentasi di atas
(shutter, scrim, tabung, grid, logo, dsb.), bukan spacing/
tipografi. Literal `.sp`/hex yang tersisa hanya di file token
itu sendiri (definisi skala).

## Phase 5 — Functional validation

- Diff terhadap v1.5.14 hanya menyentuh: `MainActivity.kt`,
  `feature/camera/CameraScreen.kt`, `feature/editor/EditorScreen.kt`,
  `feature/gallery/GalleryScreen.kt`,
  `feature/settings/SettingsScreen.kt`,
  `feature/settings/AboutScreen.kt`, `ui/Icons.kt`,
  `ui/LiquidGlass.kt`, `app/build.gradle.kts` (versi saja), dan
  test baru `V1515Tests.kt`. Nol file core/data/domain/ViewModel
  berubah — navigasi dan business logic utuh.
- Unit test **199/199 lulus** (192 baseline + 7 token baru),
  0 failure/error/skipped.
- Build `assembleDebug` sukses (pola rilis sebelumnya: keystore
  debug terpin di proyek agar install menimpa; release unsigned
  tidak bisa diinstall). APK 67.945.416 byte.
- Badging: `com.df4tech.frameai` versionCode 29, versionName
  1.5.15, minSdk 26, targetSdk 34; launcher activity
  `com.df4tech.frameai.MainActivity` ada.
- Sertifikat SHA-256 identik dengan v1.5.14 (install menimpa,
  model unduhan tetap). SHA-256 APK v1.5.15:
  `15446c04dd2dd92c685afc78445e7958f6afdcb4e0bf77eaff63d249f1a7b39d`.
- Performa: tanpa dependensi baru, tanpa animasi baru selain press
  scale shutter (interaction state lokal), token statis; profil
  Ringan/Standar/Tinggi tidak disentuh.

## Phase 6 — Final audit & sisa masalah

- Alignment/spacing/tipografi/clipping diperiksa dari kode +
  preview sheet 4 panel (render desain, bukan screenshot HP).
- Responsivitas: inset status/nav dihormati di semua layar
  (Editor kini termasuk), teks kritis maxLines+ellipsis, island
  expanded adaptif fontScale, panel Editor tumbuh bila pesan
  status panjang, kontrol coret scroll horizontal.
- **Belum teruji HP fisik.** Yang paling perlu dibuktikan di
  perangkat: panel Editor ciut 192dp (foto sedikit lebih kecil
  saat panel ciut), pil tool 56dp, bar atas Editor dengan inset
  asli, dan rasa press shutter. Skrip uji ada di changelog.
- Pil zoom tetap di bawah 48dp atas instruksi ringkas user;
  label aksesibilitasnya kini eksplisit. Bila user ingin target
  48dp penuh, pil harus melebar lagi — keputusan user.
- Layout Inspector/Macrobenchmark tidak dijalankan (butuh
  perangkat); recomposition tidak ditambah secara struktural.

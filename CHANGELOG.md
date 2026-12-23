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

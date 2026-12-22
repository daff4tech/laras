# Panduan FRAME AI v1.3.1 — Online Gratis + Model Lokal

## Dua mode
- **Offline**: crop AI 3 gaya + enhance terukur + preset + fitur OpenCV,
  semua di perangkat, tidak menyentuh jaringan sama sekali.
- **Online**: cloud AI **gratis** Cloudflare Workers AI. Foto hanya
  diupload saat kamu menekan fitur online pada foto itu.

## Setup Cloudflare gratis (sekali, ±3 menit, tanpa kartu)
1. Buat akun gratis di cloudflare.com.
2. Dashboard → **Workers AI** → **Use REST API** →
   **Create a Workers AI API Token** → Create API Token.
3. Salin **Account ID** dan **API token**.
4. Di FRAME AI: chip **Pengaturan** → isi Account ID + token → Simpan.
   Token disimpan terenkripsi (AES-256-GCM, kunci di AndroidKeyStore).

## Kuota gratis
- 10.000 neurons/hari, reset 00:00 UTC, **hard-stop tanpa tagihan** di
  plan Free (permintaan gagal saat habis, bukan ditagih).
- Edit FLUX.2 klein 4B output 1024: ±109,6 neurons → ±91 edit/hari.
- Batas model: input harus <512×512. FRAME AI mengecilkan input,
  lalu memblend hasil kembali ke resolusi crop asli (detail halus asli
  tidak bisa kembali penuh — itu batas jujurnya).
- Generate FLUX.1 schnell dari prompt juga memakai kuota yang sama.
- Sisa kuota perkiraan tampil di Pengaturan + editor (angka resmi di
  dashboard Cloudflare).

## Model AI lokal (offline) — satu klik, setup sudah disiapkan
Sejak v1.3.1 kamu **tidak perlu mengisi URL model atau checksum apa
pun**. Alamat unduhan resmi, ukuran persis, dan SHA-256 kelima model
sudah tertanam di aplikasi dan terverifikasi ke sumbernya. Tinggal:
Pengaturan → **Unduh** pada model → **Unduh sekarang**. Atau
**Unduh semua model** untuk mengunduh berurutan yang belum terpasang
(total kelimanya 500,7 MB; bisa dibatalkan, kegagalan satu model
tidak menghentikan sisanya dan dilaporkan per model).

| Model | Fitur | Ukuran persis | Lisensi | Sumber unduhan |
|---|---|---|---|---|
| Real-ESRGAN general-x4v3 | Upscale AI | 4,9 MB | BSD-3-Clause | Hugging Face skillsafe-ai/realesr-general-x4v3 |
| LaMa | Hapus objek | 208,0 MB | Apache-2.0 | Hugging Face Carve/LaMa-ONNX |
| DDColor-tiny (fp16) | Colorize | 122,8 MB | Apache-2.0 | Hugging Face asdfljku/ddcolor-tiny-onnx |
| SCUNet color real PSNR | Denoise AI | 73,3 MB | Apache-2.0 | Hugging Face Rennart/RennartDenoise-onnx |
| NAFNet deblur | Deblur AI | 91,7 MB | MIT | Hugging Face opencv/deblurring_nafnet (OpenCV Model Zoo) |

- Unduhan diverifikasi otomatis: ukuran byte persis + SHA-256 wajib
  cocok, kalau tidak file dibuang dan kamu diberi tahu alasannya.
- Model tersimpan di penyimpanan aplikasi, bekerja offline setelah
  terunduh, bisa dihapus per model dari Pengaturan untuk hemat storage.
- **Runtime ONNX sudah terbundel** (ONNX Runtime Android 1.20.0 resmi):
  setelah Real-ESRGAN terunduh (4,9 MB saja), tombol Upscale di editor
  menjalankan upscale AI sungguhan di perangkat. Model lain siap
  pakai; jalur inferensinya menyusul per fitur dan sementara fiturnya
  memakai fallback OpenCV yang dilabeli jujur.

## Provider generik (lanjutan, default mati)
Di Pengaturan → Pengaturan lanjutan: endpoint + API key provider
pilihanmu (kontrak multipart image+feature → image_base64/image_url).
Bisa berbayar — tanggung jawabmu. Jalur utama tetap Cloudflare gratis.

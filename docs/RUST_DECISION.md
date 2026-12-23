# Rust Decision — Ditunda (gate belum terpenuhi)

Keputusan 2026-12-23: Rust TIDAK diadopsi pada fase ini.

Alasan mengikuti gate §10.4 spesifikasi refactoring:
1. Profiling belum mengidentifikasi bottleneck CPU spesifik —
   belum ada pengukuran perangkat fisik (Profetto/Profiler) yang
   menunjuk satu operasi Kotlin sebagai penyebab dominan.
2. Kandidat panas saat ini (ML Kit, ONNX Runtime, OpenCV) sudah
   native; memindahkan logika Kotlin di sekitarnya ke Rust tidak
   terbukti mengurangi kerja dominan.
3. Manfaat terukur belum bisa ditunjukkan; biaya interop
   (JNI/UniFFI, salinan buffer, build multi-ABI, pemeliharaan)
   nyata dan belum terjustifikasi.
4. Kesetaraan output belum bisa diuji terhadap benchmark perangkat.

Rust ditinjau ulang hanya bila profiling perangkat fisik menunjuk
satu operasi CPU-bound yang terisolasi dan terukur, lalu dibuktikan
lewat proof-of-concept kecil melawan implementasi Kotlin saat ini
(Fase 4 spec). Tidak ada rewrite Rust, tidak ada lapisan native
tambahan demi kebaruan.

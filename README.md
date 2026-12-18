# VMC ENGINE 0.2.0

Aplikasi Android ARM64 (Android 10+) untuk latihan, bermain melawan bot, dan analisis pertandingan.

- **Papan** — ketuk bidak dan petak tujuan, atau tempel urutan UCI dari posisi awal. Langkah legal ditentukan oleh Stockfish 19.
- **Analisis** — Stockfish 19 NNUE, empat durasi, MultiPV 1–3, penilaian dan skakmat, panah, penjelasan langkah dasar, serta respons terkuat pada variasi utama. **Uji langkah** membandingkan evaluasi dua pencarian dan menandai potensi blunder.
- **Pembukaan** — koleksi pembukaan dan gambit berdasarkan prefiks langkah UCI. **Replay** menyimpan 40 urutan lokal dan dapat melangkah maju/mundur. Sesi visual disimpan saat dihentikan.
- **Syzygy** — impor file .rtbw/.rtbz sendiri. Stockfish memeriksa tablebase secara lokal jika material yang cocok tersedia.
- **Layar** — pilih Seluruh layar pada izin Android dan buka papan dalam posisi awal. Geser panel ke luar papan. Tekan **Kalibrasi** dan ketuk keempat sudut luar sesuai petunjuk. Tunggu rekomendasi pertama sebelum memainkan langkah.
- **Kamera** — mulai dari posisi awal, tentukan orientasi, ketuk empat sudut dan tahan kamera. Model visual dikalibrasi ulang untuk setiap tema atau orientasi. Perubahan dikonfirmasi lewat dua frame yang cocok dengan langkah legal. Jika satu langkah terlewat atau tampilan berubah, mulai ulang dari posisi awal. Overlay dan kamera hanya memproses gambar di perangkat. Gunakan analisis langsung pada sesi yang mengizinkan bantuan engine.

## Build

Workflow **Build VMC APK** mengompilasi Stockfish 19 untuk Android ARM64, membangun APK debug, lalu memverifikasi tanda tangan dan isi paket. Hasil ada di GitHub Actions. Engine Stockfish menggunakan GPLv3. Sumber yang sesuai tersedia di https://github.com/official-stockfish/Stockfish/tree/sf_19 .

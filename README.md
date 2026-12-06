# Asisten (panel melayang)

Bubble kecil yang bisa digeser dan tampil di atas semua aplikasi. Ketuk untuk membuka panel:
- **Tanya**: tulis pertanyaan, jawaban muncul di panel (bisa disalin).
- **Scan layar**: membaca teks soal di layar; jika teks sedikit, layar dipotret dan soal gambar dibaca (Android 11+).
- **Balas**: membaca percakapan di layar dan menyusun satu balasan. Teks di kolom dipakai sebagai maksud balasan.

Memakai backend Vercel apk-ai (`/api/chat`, `/api/solve`, `/api/verify-key`). Panel tampil lewat layanan Aksesibilitas,
jadi tidak perlu izin "tampil di atas aplikasi lain". Layar hanya dibaca saat Scan/Balas ditekan.

## Build
Actions > **Build Keyboard AI APK** > unduh artifact `yasam-keyboard-ai-apk`.

## Pasang
1. Buka aplikasi **Asisten**, isi alamat server (tanpa `/api`) dan key, tekan **Simpan & cek key**.
2. Pengaturan > Aksesibilitas > **Asisten - Panel Layar** > aktifkan. Bubble langsung muncul.
3. Android 13+: bila tombol aktifkan abu-abu, buka Info aplikasi > titik tiga > **Izinkan setelan terbatas**.

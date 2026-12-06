# Yasam AI (melayang untuk seluruh HP)

Tombol Y melayang di atas semua aplikasi. Panelnya adalah panel Yasam AI dari server apk-ai (tampilan dan fitur sama:
Scan soal, Jalankan otomatis, Soal berikutnya, Jawab dari gambar, Salin teks layar, tanya AI). Layar dibaca, jawaban
dipilih, dan tombol lanjut ditekan lewat layanan Aksesibilitas.

## Server dan key
Tidak ada input di aplikasi. Server ditanam saat build (default `https://apk-ai-e9w41.vercel.app`, bisa diubah lewat
variable `YASAM_SERVER`) dan key VIP diambil dari **secret `YASAM_KEY`**. Key tidak pernah disimpan di kode.

1. Repo > Settings > Secrets and variables > Actions > New repository secret: `YASAM_KEY` = key VIP.
2. Actions > **Build Yasam AI APK** > Run workflow (atau push ke main) > unduh artifact `yasam-ai-apk`.

Disarankan repo ini **private**, karena APK berisi key.

## Pasang
Buka aplikasi, pilih Pengaturan Aksesibilitas > **Yasam AI** > aktifkan. Tombol Y langsung muncul.
Android 13+: bila tombol abu-abu, Info aplikasi > titik tiga > **Izinkan setelan terbatas**.

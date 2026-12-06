# Yasam Keyboard AI

Keyboard Android asli (IME) dengan tombol AI, memakai backend Vercel yang sama dengan apk-ai
(`/api/chat`, `/api/solve`, `/api/verify-key`). Key VIP / user dan jeda antrean tetap diatur di server.

## Fitur
- **Tanya AI**: ketik pertanyaan di kolom teks, tekan Tanya AI, lalu Sisipkan jawaban (menggantikan pertanyaan).
- **Balas**: membaca teks di layar (pembaca layar) atau isi clipboard, lalu menyusun satu balasan chat. Teks yang sudah Anda ketik dipakai sebagai maksud balasan.
- **Scan Soal**: membaca teks soal di layar dan menampilkan jawaban. VIP: bila teks sedikit, layar dipotret dan soal gambar dibaca (Android 11+). User biasa: hanya dari teks, ada jeda antrean dari server.

## Build
Push ke GitHub, lalu jalankan workflow **Build Keyboard AI APK** (Actions). APK ada di Artifacts (`yasam-keyboard-ai-apk`).

## Pasang
1. Pasang APK, buka **Yasam Keyboard AI**, isi alamat server (domain production Vercel, tanpa `/api`) dan key, tekan **Simpan & cek key**.
2. **Buka pengaturan keyboard**, aktifkan Yasam Keyboard AI, lalu **Pilih keyboard aktif**.
3. Untuk Balas dan Scan: Aksesibilitas, aktifkan **Yasam Keyboard AI - Pembaca Layar**.

Pembaca layar hanya membaca saat Balas/Scan ditekan dan hanya mengirim ke server Anda. Key tidak ada di kode.
Matikan Deployment Protection untuk `/api/*` di Vercel agar keyboard bisa menghubungi server.

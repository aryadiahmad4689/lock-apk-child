# KidTouchLock (Android)

Aplikasi Android ringan untuk **mengunci layar sentuh saat anak menonton YouTube** (atau aplikasi video lainnya) sehingga anak tidak bisa menekan pause, skip, iklan, atau keluar video.

## Fitur Utama

- **Pemblokir Sentuhan Layar Penuh**: Overlay transparan di atas YouTube yang menahan semua tap dan swipe.
- **Buka Kunci Anti-Anak**: Sentuh layar agar ikon gembok kecil di pojok kanan atas muncul, lalu **tahan 2 / 3 / 5 detik** (ada animasi lingkaran progress + getar saat terbuka). Multi-touch (misalnya anak menepuk layar dengan telapak tangan) otomatis membatalkan hitungan.
- **3 Cara Cepat Mengunci Layar**:
  1. **Tombol Mengambang** (ikon gembok kecil yang bisa digeser di atas YouTube).
  2. **Panel Notifikasi** (tombol *Kunci Layar* / *Buka Kunci*).
  3. **Quick Settings Tile** (*Kid Lock* di panel cepat Android).
- **Tombol 1-Klik "Buka YouTube & Siapkan Kunci"** (mendukung YouTube dan YouTube Kids).
- **Layar Tetap Menyala** (`Keep Screen On`) saat mode kunci aktif.

## Cara Build APK

### Opsi 1 — Android Studio (Lokal)
1. Buka folder proyek ini di **Android Studio**.
2. Tunggu Gradle Sync selesai.
3. Hubungkan HP Android (aktifkan *USB Debugging*) lalu klik **Run ▶**, atau pilih menu **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. File APK siap install ada di `app/build/outputs/apk/debug/app-debug.apk`.

### Opsi 2 — Tanpa Install Android Studio (GitHub Actions)
1. Upload / push folder proyek ini ke repository GitHub Anda.
2. Buka tab **Actions** → workflow **Build Android APK** akan otomatis berjalan (atau klik **Run workflow**).
3. Setelah selesai (~2 menit), download artifact **KidTouchLock-debug-apk**, kirim ke HP Android, lalu install.

## Cara Pakai di HP Android

1. Buka **KidTouchLock** dan izinkan **Tampilkan di atas aplikasi lain** (serta **Izin Notifikasi** di Android 13+).
2. Tekan **Buka YouTube & Siapkan Kunci**.
3. Putar video untuk anak, lalu ketuk ikon gembok mengambang (atau tombol *Kunci Layar* di notifikasi / Quick Settings).
4. Untuk membuka kunci: sentuh layar agar ikon gembok di pojok kanan atas muncul, lalu **tahan terus** selama durasi yang dipilih (default 3 detik).

> **Tips Tambahan:** Untuk mencegah anak menekan tombol navigasi sistem (Home/Back), aktifkan fitur bawaan Android **Sematkan Aplikasi / App Pinning** di Pengaturan HP sebelum menyerahkan HP ke anak.

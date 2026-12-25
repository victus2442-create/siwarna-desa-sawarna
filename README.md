<p align="center">
  <img src="assets/logo-siwarna.svg" width="112" height="112" alt="Logo SIWARNA">
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="assets/kkn-41-logo.png" width="112" height="112" alt="Logo KKN Kelompok 41 UBHARA JAYA Sawarna">
</p>

<h1 align="center">SIWARNA — Siaga Warga Desa Sawarna</h1>

<p align="center">
  <strong>Program Kerja (Proker) KKN Kelompok 41 Universitas Bhayangkara Jakarta Raya (UBHARA JAYA)</strong><br>
  Desa Sawarna, Kecamatan Bayah, Kabupaten Lebak, Banten
</p>

<p align="center">
  <a href="https://siwarna-desa-sawarna.vercel.app">
    <img src="https://img.shields.io/badge/Portal%20Web%20%26%20Simulasi-Vercel-dc2626?style=for-the-badge&logo=vercel&logoColor=white" alt="Portal Web & Simulasi">
  </a>
  <a href="https://github.com/victus2442-create/siwarna-desa-sawarna/releases/latest">
    <img src="https://img.shields.io/badge/Unduh%20APK-v1.9.14%20(Code%2055)-047857?style=for-the-badge&logo=android&logoColor=white" alt="Unduh APK SIWARNA">
  </a>
  <img src="https://img.shields.io/badge/Proker-KKN%20Kelompok%2041%20UBHARA%20JAYA-1d4ed8?style=for-the-badge" alt="Proker KKN Kelompok 41 UBHARA JAYA">
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/Lisensi-GPL--3.0-334155?style=for-the-badge" alt="Lisensi GPL-3.0">
  </a>
</p>

---

## Navigasi Cepat File Proyek

| Bagian Proyek | Lokasi Folder / File | Keterangan |
| :--- | :--- | :--- |
| **Kode Aplikasi Android** | [`app/`](app/) | Kode sumber Java (`MainActivity`, `FirebaseHelper`, Widget, GPS, Sirene) & layout XML Material 3 |
| **Portal Web & Admin** | [`website/`](website/) | Portal unduhan, simulasi interaktif 1:1, & [Panel Admin (`/admin`)](https://siwarna-desa-sawarna.vercel.app/admin) |
| **Rilis & File APK Resmi** | [`Releases v1.9.14`](https://github.com/victus2442-create/siwarna-desa-sawarna/releases/tag/v1.9.14) | Unduh langsung [`SIWARNA-v1.9.14-Resmi.apk`](https://github.com/victus2442-create/siwarna-desa-sawarna/releases/download/v1.9.14/SIWARNA-v1.9.14-Resmi.apk) |
| **Aturan Database Firebase** | [`database.rules.json`](database.rules.json) | Skema & indeks Firebase Realtime Database (`emergencies` per RT/RW & `users`) |
| **Logo & Foto Tim KKN 41** | [`assets/`](assets/) | Logo SIWARNA, Logo KKN Kelompok 41 UBHARA JAYA, & foto tim di Sawarna |
| **Konfigurasi Gradle** | [`build.gradle`](build.gradle) / [`settings.gradle`](settings.gradle) | Siap dibuka & di-build langsung di Android Studio |

---

## Pembuat & Penyelenggara Program Kerja (Proker)

Proyek aplikasi dan portal **SIWARNA (Siaga Warga Desa Sawarna)** ini dibuat dan dikembangkan oleh **KKN Kelompok 41 Universitas Bhayangkara Jakarta Raya (UBHARA JAYA)** sebagai salah satu **Program Kerja (Proker) Pengabdian Masyarakat** untuk meningkatkan kesiapsiagaan tanggap darurat warga di **Desa Sawarna, Kecamatan Bayah, Kabupaten Lebak, Banten**.

<p align="center">
  <img src="assets/kkn-41-team.jpg" width="680" alt="Tim KKN Kelompok 41 UBHARA JAYA di Pantai Sawarna, Lebak, Banten"><br>
  <sub><b>KKN Kelompok 41 UBHARA JAYA • Desa Sawarna, Lebak, Banten</b></sub>
</p>

---

## Fitur Utama Aplikasi Android

### 5 Kategori Kejadian Darurat Berjenjang
- **Darurat Umum** *(Merah)* — Dikirim ke warga dalam 1 RW yang sama.
- **Keamanan & Kriminal** *(Biru)* — Dikirim ke warga dalam 1 RW yang sama.
- **Darurat Medis / Sakit** *(Hijau)* — Dikirim ke warga dalam 1 RW yang sama.
- **Kebakaran** *(Oranye)* — Disiarkan ke **seluruh warga se-Desa Sawarna**.
- **Gempa Bumi & Tsunami** *(Biru Laut)* — Disiarkan ke **seluruh warga se-Desa Sawarna**.

### Mekanisme Peringatan & Keandalan
- **Tahan Tombol SOS 1,2 Detik** — Mencegah alarm terpencet tidak sengaja di saku; mendukung opsi pemicu tombol Power 3x, tombol Volume, guncangan ponsel, serta Widget Panel Kategori `4x2` & Widget Bulat `2x2` yang mengikuti tema terang/gelap.
- **Akurasi Lokasi GPS & Peta Rute** — Mengunci koordinat GPS akurasi tinggi dan menampilkan jarak, estimasi waktu tempuh, serta rute jalan desa beserta opsi bagikan titik lokasi.
- **Sinkronisasi RT/RW Real-Time & Offline Queue** — Data darurat dipisahkan menurut `RW`/`RT` dan kode desa. Saat tombol **Saya Sudah Aman** ditekan di kondisi sinyal lemah, sirine langsung berhenti di perangkat dan status selesai dikirim otomatis begitu internet kembali.
- **Kenyamanan Audio & Kunci Layar** — Sintesis audio sirene tanpa bentrok nada dering telepon, serta verifikasi opsional mengikuti kunci layar perangkat.

---

## Privasi & Minimalisasi Izin

SIWARNA dirancang untuk warga desa dengan prinsip privasi ketat dan lolos verifikasi Google Play Protect:
- **Tanpa** izin Kamera, Mikrofon, Kontak Telepon, Log Panggilan, maupun pengiriman SMS latar belakang otomatis.
- Koordinat GPS **hanya** dibagikan saat warga menekan dan memicu tombol **SOS**.
- Pilihan SMS keluarga bersifat opsional lewat aplikasi SMS bawaan HP (secara bawaan menggunakan koneksi internet).

---

## Struktur Repositori

```text
siwarna-desa-sawarna/
├── app/                     # Kode sumber Java, layout XML Material 3, drawable, & widget Android
│   └── src/main/
│       ├── java/org/sosalerter/app/
│       ├── res/
│       └── AndroidManifest.xml
├── assets/                  # Logo SIWARNA, Logo KKN Kelompok 41, & dokumentasi tim
├── gradle/                  # Gradle wrapper
├── website/                 # Portal web statis Vercel & simulasi interaktif aplikasi SIWARNA
│   ├── index.html           # Halaman unduhan, cara instal, privasi, FAQ, & simulator layar penuh
│   ├── styles.css           # Tema terang/gelap selaras aplikasi Android SIWARNA
│   ├── app.js               # Logika simulasi 1:1, Web Audio sirene, & linimasa
│   ├── SIWARNA.apk          # Paket rilis resmi SIWARNA v1.9.7 (Build 48)
│   └── vercel.json          # Header keamanan produksi (Strict CSP, Trusted Types, HSTS)
├── build.gradle
├── database.rules.json      # Aturan keamanan & indeks Firebase Realtime Database
├── gradle.properties
├── gradlew
├── gradlew.bat
├── LICENSE                  # GNU General Public License v3.0
├── README.md
└── settings.gradle
```

---

## Cara Build Aplikasi Android dari Kode Sumber

### Prasyarat
- **Android Studio** (disarankan versi terbaru dengan Android SDK API 34)
- **JDK 17** atau lebih baru
- File konfigurasi Firebase lokal Anda (`app/google-services.json`, tidak disertakan di repositori demi keamanan)

### Langkah Build
```bash
git clone https://github.com/victus2442-create/siwarna-desa-sawarna.git
cd siwarna-desa-sawarna
./gradlew assembleDebug
```

---

## Kredit & Lisensi

- **Pembuat & Penyelenggara Proker:** **KKN Kelompok 41 Universitas Bhayangkara Jakarta Raya (UBHARA JAYA)** — Desa Sawarna, Kec. Bayah, Kab. Lebak, Banten.
- **Kontributor Repositori:** [@Kevin12up](https://github.com/Kevin12up) / [@victus2442-create](https://github.com/victus2442-create) *(Pengembang Sistem)*, [@Ajimukti-Laksono](https://github.com/Ajimukti-Laksono) / Aji Mukti Laksono *(Desain UI/UX)* & Tim KKN Kelompok 41 UBHARA JAYA.
- **Lisensi:** Dirilis di bawah lisensi sumber terbuka **GNU General Public License v3.0** ([LICENSE](LICENSE)).

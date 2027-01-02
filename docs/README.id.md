# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · Bahasa Indonesia · [Türkçe](README.tr.md) · [Español](README.es.md)

**Persyaratan:** perangkat ARM64 ber-root dengan Android 16 (API 36) atau lebih baru serta framework yang mendukung `Xposed API 102`, seperti Vector.

Legacy Game Tools adalah modul kompatibilitas yang memperbaiki crash saat startup pada demo D4DJ D4U dan SEKAI di perangkat Android modern. Perbaikan dapat diaktifkan terpisah untuk tiap game, dan SEKAI juga menyediakan opsi nyawa serta pengurangan waktu tunggu.

## Game yang didukung

| Game | Versi didukung | Nama paket |
| --- | --- | --- |
| Demo D4DJ D4U | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| Demo SEKAI | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

Perbaikan startup hanya berlaku untuk build mesin Unity `arm64-v8a` tertentu pada demo tersebut, bukan untuk aplikasi lain dengan nama sama, versi penuh, atau versi dengan build mesin berbeda.

Pengaturan dapat disimpan di Legacy Game Tools bahkan sebelum game dipasang; bila game sudah dipilih di framework, pengaturan langsung berlaku sejak peluncuran pertama.

## Fitur utama

### Perbaikan kompatibilitas startup (kedua game)

Versi lama Unity dapat kehabisan slot pada tabel pelacakan memorinya dan crash ketika Android menyebar alokasi di rentang alamat luas. Modul hanya mencatat alamat tambahan yang tidak muat di tabel asli, sedangkan alokasi dan pembebasan memori tetap dilakukan oleh game.

### Opsi demo SEKAI

Fitur berikut membutuhkan **1.0.0 / code 200005** dengan **Aktifkan perbaikan kompatibilitas** menyala dan mulai berlaku saat proses game berikutnya berjalan:

- **[ID BPM alfanumerik dua karakter](sekai-bpm.md)** aktif otomatis bersama perbaikan startup agar game dapat membaca ID seperti `0A` dan `ZZ` tanpa mengubah nilai BPM, timing not, atau audio.
- **Cegah pengurangan nyawa saat live** (aktif secara bawaan) hanya menahan pengurangan nyawa sementara penilaian miss, skor, kombo, dan pemulihan tetap utuh. Penyelesaian lagu hingga layar hasil belum terverifikasi di perangkat fisik. [Detail pencegahan pengurangan nyawa](sekai-life.md)

**[Pengurangan waktu tunggu layar judul dan awal live](sekai-flow.md)** memiliki dua sakelar independen (keduanya aktif secara bawaan) tanpa mengganggu pemuatan data, autentikasi, serta sinkronisasi musik dan not:

- **Ketuk untuk melewati title call** memungkinkan lanjut tanpa menunggu klip suara selesai saat sedang antre atau diputar.
- **Persingkat transisi putih awal live** menghapus jeda sebelum fade putih sambil mempertahankan durasi fade dan efek partikel; pada mode solo setelah audio siap, modul memastikan fade dan transisi bawaan game selesai lalu mengakhiri tunggu tetap 6 detik pada frame berikutnya (jika gagal memastikan, tetap menunggu ~6 detik seperti biasa).

### Kontrol aplikasi, tampilan, dan lisensi

- Setiap kartu game memungkinkan pra-konfigurasi, pengecekan status perbaikan pada peluncuran terakhir, dan membuka game terpasang melalui **Buka game**.
- Aktifkan **Material You (Dynamic Color)** pada antarmuka Material 3 untuk menyesuaikan warna dengan wallpaper (tema biru standar dipakai jika nonaktif atau tidak didukung).
- Tampilan layar penuh **Lisensi sumber terbuka** mencantumkan lisensi serta pemberitahuan aplikasi dan komponen dengan pencarian nama/lisensi/ID dan penyalinan teks.

## Bahasa yang didukung

Aplikasi ini mendukung semua 10 bahasa dan terintegrasi dengan pengaturan bahasa per aplikasi Android 13+ (`android:localeConfig`):

- 日本語 (`ja`)
- English (`en`)
- 한국어 (`ko`)
- 简体中文 (`zh-CN`)
- 繁體中文 (`zh-TW`)
- Русский (`ru`)
- Português (Brasil) (`pt-BR`)
- Bahasa Indonesia (`id`)
- Türkçe (`tr`)
- Español (`es`)

## Keamanan dan kinerja

### Perlindungan crash (CrashGuard)

Crash saat perbaikan nonaktif tidak dihitung. Jika game gagal menyelesaikan startup tiga kali berturut-turut saat perbaikan aktif, CrashGuard otomatis menjeda hook kompatibilitas untuk game tersebut pada peluncuran berikutnya. Modul memeriksa `ApplicationExitInfo` agar penghentian proses normal tidak salah dihitung sebagai crash, dan mengabaikan percobaan sebelumnya bila jaraknya lebih dari 10 menit.

Jika tampil **Dijeda oleh perlindungan crash**, pilih **Reset perlindungan crash** pada game tersebut lalu konfirmasi agar hook aktif lagi pada peluncuran berikutnya. Perlindungan juga otomatis direset saat modul, game, atau build OS berubah.

### Penemuan hook dinamis dan cache

Pemindaian latar belakang untuk handler fokus jendela Unity hanya berjalan bila **Ketuk untuk melewati title call** aktif di SEKAI, dengan hasil di-cache berdasarkan APK game, versi modul, dan build OS.

### Buka kunci pertama setelah boot

Hook yang memerlukan pengaturan atau cache menunggu [buka kunci pertama setelah boot](first-unlock.md) melalui event Android tanpa polling atau layanan menetap; penguncian ulang tidak mengulangi inisialisasi.

### Optimasi ukuran dan hot reload

Build rilis memakai R8 untuk menekan pemakaian memori DEX di proses game, hanya menyertakan pustaka native `arm64-v8a`, dan mempertahankan 10 lokal yang didukung (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`).

Setelah game memuat pustaka kompatibilitas native, modul menolak hot reload; tutup game sepenuhnya lalu buka lagi untuk menerapkan pembaruan.

## Pemasangan dan penggunaan

1. Pasang APK rilis bertanda tangan dari [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) atau [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager).
2. Aktifkan Legacy Game Tools di Vector atau framework lain pendukung `Xposed API 102`, lalu pilih hanya dua demo di atas (SystemUI dan framework sistem tidak diperlukan).
3. Di Legacy Game Tools, pastikan **Aktifkan perbaikan kompatibilitas** aktif untuk game yang diinginkan dan sesuaikan opsi SEKAI bila perlu.
4. Jika game sedang berjalan, tutup sepenuhnya lalu buka kembali. Tidak perlu memodifikasi APK, data simpanan, atau memulai ulang perangkat.

**Untuk menonaktifkan**, matikan **Aktifkan perbaikan kompatibilitas** untuk game tersebut atau matikan modul di framework, lalu mulai ulang game; data game tidak perlu dihapus.

## Verifikasi dan keterbatasan

Layanan daring kedua demo telah berakhir. Modul tidak memulihkan koneksi server maupun mendistribusikan data game; kelanjutan setelah layar tunggu jaringan dan fungsi penuh game tidak dijamin.

Perilaku yang diverifikasi pada **Galaxy S26 Ultra dengan Android 17**:

| Game | Perilaku terverifikasi |
| --- | --- |
| D4DJ D4U | Game mencapai layar tunggu jaringan (Connecting…). |
| SEKAI | Menampilkan pemberitahuan awal; mengetuk saat title call membuka menu live, dan sesi live dimulai setelah transisi putih. [Catatan uji perangkat](sekai-flow-validation.md) |

Versi OS dan perangkat lain belum diverifikasi. Legacy Game Tools adalah modul tidak resmi dan tidak berafiliasi dengan pemegang hak game.

## Lisensi dan dokumentasi terkait

Legacy Game Tools didistribusikan di bawah [MIT License](../LICENSE) dan tidak menyertakan biner game, gambar/audio, atau pustaka Unity.

### Dokumentasi pengembang

- [Analisis crash startup dan implementasi](development.md)
- [Lingkungan build](build-environment.md)
- [Proses penandatanganan dan rilis](releasing.md)
- [Optimasi CPU/memori dan cakupan pengujian](efficiency.md)

## Dukung pengembangan

Jika proyek ini bermanfaat bagi Anda, Anda bisa mendukung pengembangannya melalui [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Dukung pengembangan](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)

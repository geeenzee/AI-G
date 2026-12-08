# AI G v1.7.12 — Workspace lama dihapus, Proxy + Unduhan pindah ke Saya, avatar custom, batas akun 3 → 10

**Tanggal:** 2026-12-09 · versionCode 33, versionName 1.7.12 · debug-signed (install timpa v1.7.11 langsung bisa)

## Yang dilaporkan user
"Tempat unduhan ga ada" — Unduhan cuma ada di dalam drawer workspace lama, dan drawer itu ternyata sudah tidak bisa dibuka sejak v1.7.10 (tombol hamburger-nya hilang). Lalu user minta: "workspace lama hapus aja, tambah in proxy sama unduhan di saya", tambah avatar custom, dan "ga usah kasi batas" untuk jumlah akun.

## Yang berubah
- **Workspace lama dihapus.** Tidak ada lagi tombol "Buka workspace lama" di Saya, dan drawer-nya sudah tidak ada. Semua isinya pindah ke tab **Saya**, tersusun per seksi: **PROFIL** (profil + Keluar + sinkronisasi), **DRIVE** ("Izinkan Drive" + "Sinkronkan sekarang"), **PROXY** (toggle + Host/Port/Username/Password + "Simpan & terapkan proxy"), **JARINGAN** (status + "Bersihkan cache WebView"), **UNDUHAN** (tombol "Unduhan" → daftar file yang sama seperti dulu, bisa dibuka / install APK), **ZEE** (switch Zee 3D), **PENGATURAN** ("Layar nyala", "Upload tetap jalan"), **LAINNYA** (Log debug, Buat grup chat, Aksi akun).
- **Avatar custom per akun.** Kontak → ketuk ✎ di kartu akun → **"Ganti Avatar"** (pilih gambar dari galeri) atau **"Hapus Avatar"** (kembali ke lingkaran huruf). Avatar yang diganti di Kontak langsung keganti juga di kartu yang sama di Pesan — satu sumber. Gambar disimpan kecil (256×256) di dalam aplikasi, bukan di Download/galeri. Kalau belum diganti, tetap lingkaran huruf seperti sekarang.
- **Batas akun per site: 3 → 10.** Tombol + selalu bisa menambah sampai 10 akun per site. Jujur dicatat: bukan "tanpa batas" — tiap slot butuh proses sendiri di sistem, jadi batas teknisnya 10. Akun ke-4 dan seterusnya punya sesi terpisah seperti akun 2/3, bisa login, dihapus, ikut group chat, dan pakai avatar custom.

## Yang sengaja tidak dipindah
Tombol Back/Refresh/Home dan "Muat ulang paksa" — itu beraksi pada halaman chat yang sedang terbuka, dan di chat sudah ada "← Accounts" + "Refresh". SITE SAYA / + SITE sudah terwakili tab provider + pill "+ Site" di Home. SESI AKTIF sudah terwakili kartu akun + "Aksi akun".

## APK (terverifikasi)
- Combined: `output/MuseWeb-v1.7.12-combined-arm64-v8a-debug.apk`, 9.802.542 byte (9,35 MB), SHA-256 `f33019c07d44cd1c7defd8a92bb8b7b44a35963cb280d14dbd8c9c3be128ae18`, `com.muse.web`, apksigner OK.
- Separated: `output/MuseWeb-v1.7.12-separated-arm64-v8a-debug.apk`, 9.807.582 byte (9,36 MB), SHA-256 `44f923e028f1d420331a6d7ea8780897868b88d64c945ec5a68add19e4e7e3fa`, `com.muse.web.sep`, apksigner OK.

## Cara tes di HP
1. Install timpa v1.7.11.
2. Saya: tidak ada lagi "Buka workspace lama"; seksi PROFIL, DRIVE, PROXY, JARINGAN, UNDUHAN, ZEE, PENGATURAN, LAINNYA tampil rapi.
3. Saya → PROXY: ubah & simpan → toast konfirmasi. Saya → UNDUHAN: daftar muncul → ketuk satu file → terbuka/install.
4. Saya → ZEE / JARINGAN / DRIVE: switch, bersihkan cache, dan sinkronisasi masih jalan. Tutup-buka aplikasi → tetap masuk Home.
5. Avatar: Kontak → ✎ Muse AI 1 → "Ganti Avatar" → cek kartu yang sama di Pesan ikut keganti → tutup-buka aplikasi → avatar tetap → "Hapus Avatar" → kembali ke lingkaran huruf.
6. Slot: tambah akun Muse ke-4 dan ke-5 → login → buka masing-masing → sesi tidak kecampur → hapus salah satu → tambah lagi.
7. Chat tetap seperti biasa: top bar "← Accounts | … | Refresh", Refresh di Muse tetap refresh kuota + muat ulang halaman.

Belum dites di HP. Detail lengkap (termasuk insiden pemulihan 4 file activity chat saat penghapusan drawer): `BUILD-LOG.md` §v1.7.12.

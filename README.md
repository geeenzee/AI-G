# AI G

Aplikasi Android ringan (WebView wrapper) untuk membuka Muse, Google Flow, Gemini, dan Google dalam satu aplikasi — tanpa harus buka Chrome. Login tersimpan, jadi tidak perlu login ulang setiap buka aplikasi.

> Dibangun dari nol, tanpa library berat. APK sekitar 9 MB.

## Download

Download APK terbaru di halaman **[Releases](../../releases)**.

- **v1.7.8 (terbaru, BELUM dirilis — masih dites lokal):** `MuseWeb-v1.7.8-combined-arm64-v8a-release.apk` — Android 7+ (minSdk 24). Release-signed (bukan debug) supaya lebih ramah Google Play Protect. Ketuk attachment video di chat Muse langsung membuka video di pemutar HP (sebelumnya "Video not found" di WebView), plus patch jaringan (retry download, watchdog, drawer JARINGAN).
- Varian **combined**: Muse, Flow, dan Gemini dalam satu proses. Flow + Gemini berbagi satu login Google, Muse login terpisah (Meta).
- Varian **separated** (ada di source, build terpisah): tiap tab Google jalan di proses sendiri, jadi Flow dan Gemini bisa pakai akun Google yang berbeda.

Install langsung dari APK (timpa versi lama, tidak perlu uninstall) — **KECUALI v1.7.8: harus uninstall v1.7.6/v1.7.7 debug dulu, karena signature release baru berbeda (lihat RELEASE-v1.7.8.md).**

## Fitur

- **Workspace** — Muse, Google Flow, Gemini, Google sebagai tab, bisa tambah site lain (Grok, Dola) dari katalog.
- **Multi-akun** — sampai 10 akun per site, tiap akun jalan di proses sendiri (sesi terpisah).
- **Kuota Muse** — kartu akun menampilkan Terpakai %, +Extra, dan tanggal reset mingguan.
- **Grup chat paralel** — satu pesan diteruskan ke semua akun sekaligus.
- **Avatar custom per akun** — ganti dari Kontak, tampil di Pesan dan Kontak.
- **Login tersimpan** — buka aplikasi langsung masuk workspace, ada layar pilih akun.
- **Avatar Zee 3D** — avatar chibi Zee yang jalan-jalan bebas di dalam aplikasi (ke atas, ke bawah, muter, bisa digeser). Bisa dimatikan dari Saya.
- **Proxy per-aplikasi** — pengaturan proxy di Saya (default OFF).
- **Download di dalam aplikasi** — file yang diketik/dibuka di AI G (PDF, video, dokumen, APK, ZIP, gambar) ter-download ke folder `Download / AI G` dengan nama asli, ada notifikasi. Daftar unduhan di Saya bisa langsung install APK.
- **Voice call** — izin mikrofon untuk voice call Muse.

## Cara build

```bash
# Android SDK + JDK 17 + Gradle 8.5
gradle :app:assembleCombinedDebug
# hasil: app/build/outputs/apk/combined/debug/
```

APK debug ditandatangani dengan debug keystore lokal. Keystore **tidak** ikut di repo ini — kalau build dari source, APK hasil build sendiri tidak akan bisa install timpa APK dari Releases (harus uninstall dulu, atau pakai keystore sendiri).

## Catatan

- AI G hanya membungkus situs web (muse.ai, flow.google.com, gemini.google.com, google.com) di WebView. Akun dan data tetap milik masing-masing layanan.
- Tampilan kuota Muse hanya bisa dilihat manual di Settings Muse, tidak bisa dibaca otomatis dari aplikasi.

## Lisensi

MIT — lihat [LICENSE](LICENSE).

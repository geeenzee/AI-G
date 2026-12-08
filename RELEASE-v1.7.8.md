# AI G v1.7.8 — BELUM DIRILIS (build lokal, dites dulu)

**File:** `MuseWeb-v1.7.8-combined-arm64-v8a-release.apk` — Android 7+ (minSdk 24), targetSdk 36
**Package:** `com.muse.web` — versionCode 29, versionName 1.7.8
**Signature: RELEASE (baru)** — keystore `keystore/ai-g-release.keystore`, alias `aig-release`, RSA 2048, berlaku s/d 2051.
**SHA-1:** `33:8F:41:F8:D0:5B:FF:52:E7:F3:14:3C:8B:1D:2B:EA:D4:6B:4E:FB`
**SHA-256:** `57:C5:F2:A5:D7:2D:84:50:C7:AE:5F:0D:01:0D:23:32:AF:29:33:8B:EA:50:E6:D4:AB:13:2B:81:D0:C8:8E:4B`
**APK SHA-256:** `b01fd4ee4bf36678c4c4ae823accc21edde3d426573e28b8dbc8f0f2d65b67b6`
**JANGAN release ke GitHub sebelum user coba dan ACC.** v1.7.7 TIDAK jadi di-release (user putuskan nunggu next sekalian, 2026-12-07 21:49 WIB).

## Yang baru di v1.7.8 — ramah Play Protect

v1.7.7 (debug-signed) kena blok Google Play Protect: "Harmful app blocked — This app can install potentially harmful apps without your permission" (screenshot user 2026-12-07 21:46 WIB).

- **APK sekarang release-signed** dengan keystore release baru (bukan debug key `android` yang password-nya publik dan dikenal Play Protect). Ini perubahan terbesar untuk lolos Play Protect.
- **Semua patch v1.7.7 dipertahankan:** tap video Muse → pemutar eksternal; patch jaringan (toast "Menyiapkan file…", watchdog 45 detik + 30 detik stall, retry 1x, pesan gagal berbahasa Indonesia); drawer bagian JARINGAN (status koneksi, "Bersihkan cache & muat ulang", "Muat ulang paksa"). Proxy tetap OFF default.
- **`REQUEST_INSTALL_PACKAGES` SENGAJA DIPERTAHANKAN** (bukan dihapus): Android 8+ WAJIB punya permission ini supaya app bisa memakai system installer (Google Play docs: "Apps targeting API level 26 or newer must hold this permission in order to use Intent.ACTION_INSTALL_PACKAGE or the PackageInstaller API") dan supaya AI G muncul di Settings > Install unknown apps. Tanpa permission ini `canRequestPackageInstalls()` selalu false dan installer sistem memblokir total — tidak ada toggle untuk di-allow. Jadi menghapusnya = fitur install APK dari UNDUHAN MATI, bukan "tinggal allow sekali". Flow install tetap seperti v1.6.6: system installer + allow sekali di awal. Penjelasan lengkap ada di komentar manifest (`AndroidManifest.xml`).
- Tidak ada perubahan pada login, Zee 3D, top bar, atau fitur lain.

## ⚠️ DUA hal penting sebelum install (baca dulu)

1. **HARUS uninstall v1.7.6 / v1.7.7 dulu.** Signature release BARU berbeda dari debug key lama, jadi v1.7.8 TIDAK bisa install timpa debug build — installer akan menolak ("App not installed"). Uninstall dulu, baru install v1.7.8. Data lokal app ikut terhapus saat uninstall (login akun Google/Muse harus login ulang; cloud sync ke Drive bisa memulihkan sebagian).
2. **Google Sign-In bisa error 10 sampai SHA-1 baru didaftarkan.** SHA-1 debug lama (`7F:72:39:0A:57:5D:53:44:76:74:5D:D5:87:B6:D2:07:AB:20:D3:3F`) yang terdaftar di Google Cloud sebagai Android OAuth client. SHA-1 baru di atas (`33:8F:41:F8:...`) BELUM terdaftar — jadi login Google (tab Flow/Gemini/Google) kemungkinan gagal dengan error 10 sampai SHA-1 baru ditambahkan di Google Cloud Console sebagai Android OAuth client untuk `com.muse.web` (dan `com.muse.web.sep` untuk varian separated). Muse (login Meta) tidak terpengaruh.
3. **Tidak ada jaminan 100% lolos Play Protect.** Sideload + permission install APK akan selalu berisiko di mata Play Protect; release signing adalah perbaikan sah yang paling besar pengaruhnya, tapi Play Protect tetap bisa mem-flag berdasarkan perilaku. Kalau masih kena blok, cara darurat: Play Store → Play Protect → Settings → matikan sementara "Scan apps with Play Protect" saat install.

## Keystore release (JANGAN hilang, JANGAN commit)

- Lokasi: `keystore/ai-g-release.keystore` (di repo, tapi `*.keystore` sudah di `.gitignore` — tidak akan ter-commit).
- Alias: `aig-release`. Password HANYA di `local.properties` (git-ignored, kunci `release.storePassword` / `release.keyPassword`) — JANGAN tulis password di laporan/chat/GitHub.
- Build memakai signing config `release` di `app/build.gradle` yang membaca `local.properties`. Build berikutnya: perintah yang sama seperti v1.7.7 (lihat catatan build di RELEASE-v1.7.7.md — `GRADLE_OPTS` IPv4 wajib).
- JANGAN pernah ganti key ini lagi: keystore hilang = tidak bisa update timpa lagi (pelajaran v1.4.2/v1.5 — debug key lama hilang saat VM reset).

## Cara tes

1. **Uninstall AI G lama dulu** (v1.7.6/v1.7.7 debug) — wajib, karena signature beda.
2. Install `MuseWeb-v1.7.8-combined-arm64-v8a-release.apk`. Kalau Play Protect muncul lagi, catat pesan persisnya dan laporkan (jangan langsung matikan scan-nya kecuali mau lanjut tes).
3. Login ulang (Google + Muse). Kalau login Google error 10 → itu SHA-1 baru yang belum didaftarkan (lihat poin 2 di atas), bukan bug app.
4. Buka drawer (☰) → JARINGAN: status harus menunjukkan koneksi + "Proxy nonaktif". Ketuk "Bersihkan cache & muat ulang" — login tidak boleh hilang.
5. Ketuk video di chat Muse — harus buka di pemutar HP (patch v1.7.7).
6. Download file ~11 MB — harus muncul toast "Menyiapkan file…" lalu "Mengunduh …", selesai dengan toast "Selesai mengunduh …".
7. Buka UNDUHAN → ketuk file APK → pertama kali muncul dialog "Izin install belum diberikan" → "Buka Pengaturan" → izinkan "Install aplikasi yang tidak dikenal" untuk AI G → kembali, ketuk lagi APK-nya → installer sistem terbuka dan install jalan.

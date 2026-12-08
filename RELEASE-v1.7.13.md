# AI G v1.7.13 — Perbaiki install gagal "problem parsing the package" (v1.7.12)

**Tanggal:** 2026-12-09 · versionCode 34, versionName 1.7.13 · debug-signed (install timpa v1.7.11/v1.7.10 langsung bisa)

## Yang dilaporkan user

Install v1.7.12 gabung (9,8 MB, file lengkap) ditolak package installer Android: "There was a problem parsing the package."

## Akar masalah

Manifest v1.7.12 punya 49 `<activity-alias>` (slot akun 4–10: Muse4..10, Flow4..10, dst.) yang semuanya menarget `.SlotActivity` — tapi deklarasi `<activity android:name=".SlotActivity">`-nya ketinggalan, tidak ada di manifest. Kelasnya ada di source dan di APK, yang hilang cuma deklarasinya. Package parser Android menolak APK karena target alias tidak resolve. `aapt2 dump badging` dan `apksigner verify` tidak menangkap ini — itu sebabnya v1.7.12 lolos verifikasi kemarin.

## Yang berubah

- **Satu baris manifest:** tambah deklarasi `<activity android:name=".SlotActivity" ... />` (tanpa `android:process` — proses per slot sudah diatur masing-masing alias).
- **Versi naik:** v1.7.13, versionCode 34.
- **Tidak ada perubahan fitur:** slot 10/site, avatar custom, Saya (PROXY/UNDUHAN/dll.), top bar, video-temp semua tetap seperti v1.7.12.

## APK (terverifikasi — dengan cek manifest yang benar kali ini)

- Combined: `output/MuseWeb-v1.7.13-combined-arm64-v8a-debug.apk`, 9.802.562 byte (9,35 MB), SHA-256 `c2d50e258e7dd3552e235bbc97aa905fcabf217d0192e94ae511adf1a4da94a9`, `com.muse.web`, apksigner OK.
- Separated: `output/MuseWeb-v1.7.13-separated-arm64-v8a-debug.apk`, 9.807.598 byte (9,36 MB), SHA-256 `cf43a12795ddf07569e592aff5cd98f5adb816d1d47da0c1a024c18005ab0323`, `com.muse.web.sep`, apksigner OK.
- Verifikasi manifest (skrip baru `verify-manifest.py`, pakai `aapt2 dump xmltree` pada APK hasil build): **SEMUA CEK LOLOS di kedua APK** — `.SlotActivity` dideklarasikan sebagai `<activity>`; semua 49 alias targetActivity-nya resolve ke activity yang dideklarasikan; tidak ada nama ganda; `unzip -t` OK; `apksigner verify` OK. Sebagai kontrol, skrip yang sama dijalankan ke v1.7.12 dan **GAGAL seperti yang diharapkan** (49 alias tidak resolve) — jadi skrip ini benar-benar menangkap bugnya, bukan lolos kosong.

## Cara tes di HP

1. Install timpa v1.7.11/v1.7.10 (sama-sama debug — tidak perlu uninstall).
2. Instalasi harus langsung masuk TANPA dialog "There was a problem parsing the package".
3. Buka aplikasi → masuk Home (Pesan). Tab Saya lengkap: PROFIL, DRIVE, PROXY, JARINGAN, UNDUHAN, ZEE, PENGATURAN, LAINNYA.
4. Slot akun tetap 10/site (tambah akun Muse ke-4 → login → sesi terpisah).

Belum dites di HP. Detail lengkap: `BUILD-LOG.md` §v1.7.13. Skrip verifikasi manifest (pakai ulang tiap build): `verify-manifest.py`.

# AI G v1.7.9 — BELUM DIRILIS (build lokal, dites dulu)

**File:** `MuseWeb-v1.7.9-combined-arm64-v8a-debug.apk` — Android 7+ (minSdk 24), targetSdk 36
**File (varian pisah):** `MuseWeb-v1.7.9-separated-arm64-v8a-debug.apk`
**Package:** `com.muse.web` (gabung) / `com.muse.web.sep` (pisah) — versionCode 30, versionName 1.7.9
**Signature: DEBUG** (bukan release — lihat peringatan di bawah)
**Ukuran:** 9,35 MB (gabung) / 9,36 MB (pisah)
**APK SHA-256 (gabung):** `0d0bc2c5d9ae945d40d38541aa939ba8c425108611c0d24494562deed2708518`
**APK SHA-256 (pisah):** `2fbca893b2251e78ec54314329a0e5bd8164e6a86692aa2e03cf852dcb26e38d`
**JANGAN release ke GitHub sebelum user coba dan ACC.**

## Yang baru di v1.7.9 — "versi kita" (kuota + group chat + layout baru + Log debug)

- **Kuota Muse** (port QuotaFetcher Multi Agen v1.0.4 — yang sudah diperbaiki
  dari anomali 100%-vs-40%, lihat BUILD-LOG.md): bar kuota + "Terpakai X%" +
  teks reset server + "Terakhir dicek …" di kartu akun Muse; tombol refresh
  ⟳ di kartu akun dan tombol "⟳ Kuota" di TopBar dalam chat Muse.
- **Group chat (parallel):** buat grup dari akun-akun (bisa beda provider),
  1 pesan diteruskan ke semua member, balasan dikumpulkan. Akun 2/3 dikirim
  otomatis saat chatnya dibuka. Ekspor chat ke Markdown.
- **Home baru (Pesan | Kontak | Saya)** seperti aplikasi Multi-Agent:
  search, pill filter Semua | Muse | Flow | Gemini | GPT | + Site, kartu
  akun + grup, Kontak per provider (⚡/✎/🗑 + chip Extra), Saya (profil,
  versi, Log debug, jalan ke workspace lama).
- **Log debug** (Saya → Log debug): log persisten waktu + tag
  ([Kuota]/[Grup]/[Login]/...), tombol HAPUS LOG dan TUTUP. Isi cookie
  TIDAK PERNAH di-log.
- **Site GPT (ChatGPT)** sebagai tab tetap ke-4, login + chat saja
  (belum ada kuota GPT).
- Fitur lama tetap ada (workspace lama via Saya → Buka workspace lama):
  proxy per akun, UNDUHAN + install APK, Zee 3D, drawer, top bar tipis.

## ⚠️ TIGA hal penting sebelum install (baca dulu)

1. **HARUS uninstall v1.7.8 dulu.** v1.7.8 release-signed, v1.7.9 ini
   debug-signed — signature beda, TIDAK bisa install timpa. Uninstall
   dulu, baru install v1.7.9. Data lokal ikut terhapus (login ulang;
   cloud sync ke Drive bisa memulihkan sebagian workspace).
2. **Play Protect bisa muncul lagi** seperti v1.7.7 (debug signing +
   permission install APK). Kalau muncul: Play Store → Play Protect →
   Settings → matikan sementara "Scan apps with Play Protect" saat install.
3. **Tes kuota yang paling penting:** buka kartu akun Muse (Gen) → ketuk
   ⟳ → bandingkan "Terpakai X%" + teks reset dengan aplikasi asli
   (pagi ini: Used 39–40%, reset Dec 14). Kalau masih 100%/Dec 8, buka
   Saya → Log debug dan kirim semua baris `[Kuota]`.

## Cara tes

1. Uninstall AI G lama, install `MuseWeb-v1.7.9-combined-arm64-v8a-debug.apk`
   (pilih SATU varian — gabung atau pisah, jangan dua-duanya).
2. Login → harus masuk home baru (Pesan | Kontak | Saya).
3. Kartu Muse → ⟳ → bandingkan kuota dengan aplikasi asli (lihat poin 3).
4. Buka chat Muse → tombol "⟳ Kuota" di TopBar → ketuk.
5. Kontak → Buat grup chat → pilih 2 akun → kirim 1 pesan → cek balasan.
6. Saya → Log debug → pastikan log terisi → HAPUS LOG → pastikan kosong.
7. Saya → Buka workspace lama → drawer (proxy, Zee 3D, UNDUHAN) masih jalan.

Detail lengkap (anomali, perbaikan, file yang diubah, yang tertunda):
lihat `BUILD-LOG.md`.

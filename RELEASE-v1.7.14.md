# AI G v1.7.14 — Hapus akun beneran + teks dialog yang tidak kelihatan

**Tanggal:** 2026-12-09 · versionCode 35, versionName 1.7.14 · debug-signed (install timpa v1.7.13 langsung bisa)

## Yang dilaporkan user

1. **Hapus akun tidak menghilangkan kartu (2026-12-09 02:55 WIB).** Akun ke-3 yang tidak sengaja terbuat dihapus lewat 🗑, tapi kartunya "tetep masih ada" di Kontak.
2. **Teks ketikan tidak kelihatan di dialog "Ganti nama akun" (2026-12-09 03:04 WIB).** Kolom ketik nama putih dan tulisannya putih — nama yang diketik tidak kelihatan.

## Akar masalah

1. Tombol 🗑 di Kontak memanggil dialog "Hapus sesi" yang hanya menghapus SESI (logout) — jumlah slot di `WorkspaceStore` tidak berkurang, jadi kartunya tetap tampil. Hapus sesi ≠ hapus akun.
2. `input.setTextColor(Color.WHITE)` di dialog rename dan dialog "Buat grup chat" — keduanya dialog terang, jadi teks putih di atas putih tidak terbaca.

## Yang berubah

- **🗑 di Kontak sekarang "Hapus akun":** dialog baru `Hapus akun "<nama>"?` — akun hilang dari Pesan + Kontak, login/nama/avatar/kuota ikut terhapus, slot di atasnya geser turun supaya tidak ada lubang dan tidak ada akun yang tertukar, member grup ikut diperbaiki. Saya → "Aksi akun" TETAP "Hapus sesi" (logout saja, kartu tetap ada).
- **Teks dialog jadi gelap (`#111827`):** kolom ketik di dialog "Ganti nama akun" dan "Buat grup chat" sekarang terbaca. Hint tetap abu-abu.
- **Koreksi:** instruksi pertama sempat menyuruh tombol "Ganti Avatar" diganti hijau — itu salah tafsir dan DIBATALKAN. Tombolnya tetap teal `#0F766E` seperti semula; "Hapus Avatar" tetap abu-abu.
- **Tidak ada perubahan fitur lain:** slot 10/site, avatar custom, Saya, top bar, video-temp semua tetap.

## APK (terverifikasi 2x)

- Combined: `output/MuseWeb-v1.7.14-combined-arm64-v8a-debug.apk`, 9.804.934 byte (9,35 MB), SHA-256 `1b18188f976f5a1b0220755843093ecb2787847f26d6d208972be6a652a5ddbc`, `com.muse.web`, apksigner OK.
- Separated: `output/MuseWeb-v1.7.14-separated-arm64-v8a-debug.apk`, 9.809.770 byte (9,36 MB), SHA-256 `905435e5098ef2925d9d075e5a7984f9eff8535f19eb114a91b2175fdc81e98f`, `com.muse.web.sep`, apksigner OK.
- Verifikasi lapis 1 (builder): `unzip -t` OK; `aapt2 dump badging` (versionCode 35, 1.7.14, minSdk 24); `verify-manifest.py` **SEMUA CEK LOLOS** di kedua APK (49/49 alias resolve); kode baru terkonfirmasi ada di dalam APK (`deleteAccount`, `fixMembersForDeletedAccount`, `moveAccountName`, `"Hapus akun"`, `"#111827"` di `classes3.dex`).
- Verifikasi lapis 2 (parent): cek ulang dari data di atas — path + ukuran + SHA-256 + hasil manifest sudah tercantum lengkap di `BUILD-LOG.md` §v1.7.14.
- Alur hapus akun diuji lewat penalaran kode (hapus akun ke-3, hapus akun tengah dengan pergeseran, hapus akun-1, hapus satu-satunya akun) — BELUM dites di HP.

## Cara tes di HP

1. Install timpa v1.7.13 (sama-sama debug — tidak perlu uninstall).
2. **Hapus akun ke-3:** Kontak → tambah akun ke-3 → ketuk 🗑 di kartunya → dialog "Hapus akun ..." → "Hapus akun" → kartu harus HILANG dari Kontak DAN Pesan.
3. **Pergeseran:** tambah 3 akun Muse → hapus yang tengah → akun #3 tampil sebagai #2 dengan nama/avatar yang benar.
4. **Hapus sesi tetap ada:** Saya → "Aksi akun" → pilih akun → dialog "Hapus sesi" (kartu akun TETAP ada).
5. **Teks terbaca:** Kontak → ✎ → ketik nama (tulisan gelap, terbaca); buat grup chat → ketik nama grup (terbaca). Tombol "Ganti Avatar" tetap teal.

Belum dites di HP. Detail lengkap: `BUILD-LOG.md` §v1.7.14.

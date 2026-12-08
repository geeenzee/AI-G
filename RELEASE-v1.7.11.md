# AI G v1.7.11 — Perbaiki BUG routing akun + akun hantu

**Tanggal:** 2026-12-09 · versionCode 32, versionName 1.7.11 · debug-signed (install timpa v1.7.10 langsung bisa)

## Bug yang dilaporkan user (video 2026-12-09 00:06 WIB)
Ketuk "Flow AI 1" di Home Pesan malah membuka chat "Muse · Muse AI 1". User belum pernah menambah agent selain Muse, tapi Home menampilkan 6 kartu (Muse AI 1, Muse AI 2, Flow AI 1, Gemini AI 1, GPT AI 1, Google AI 1).

## Akar masalah
- **Routing:** `MainActivity.onCreate` (combined) mengabaikan `EXTRA_SITE_ID` dari intent dan selalu membuka site terakhir (= Muse). `onNewIntent` sudah benar, tapi hanya jalan kalau instance sudah ada — sejak v1.7.10 tombol back men-`finish()` activity, jadi ketuk kartu dari Home hampir selalu membuat instance baru → Muse terus. Varian pisah punya bug sekelas untuk Flow/Gemini. Diperbaiki di sumbernya (onCreate kedua MainActivity), bukan tambalan if-else di UI.
- **Akun hantu:** jumlah slot site defaultnya 1, semua site default-added — jadi tiap site menampilkan kartu "AI 1" palsu. Sekarang default 0; migrasi satu kali menghapus Flow AI 1, Gemini AI 1, GPT AI 1, Google AI 1 dari daftar (Muse AI 1 + AI 2 dipertahankan; sesi tidak dihapus, jadi login lama kembali kalau site ditambah lagi lewat +).

## Yang berubah
- Ketuk kartu akun membuka chat situs provider-nya sendiri: Flow → flow.google.com, Gemini → gemini.google.com, GPT → chatgpt.com, Google → google.com, Muse → muse.ai.
- Provider kosong menampilkan "Belum ada akun. Ketuk + untuk menambah." + tombol **+** (Pesan, Kontak, dan drawer).
- Kuota: TIDAK diubah. Temuan: tombol Refresh benar-benar menjalankan ulang scan (hasil OK segar 9 Des 00:04 mengembalikan 100%/Dec 8 — bukan tampilan basi), dan scan node-aware v1.0.4 memang terpakai. Yang masih mencurigakan: Muse AI 1 dan AI 2 nilainya identik, dan "resets Dec 8" sudah lewat — butuh baris `[Kuota]` "Scan HTML: … kandidat …" dari Log debug untuk memutuskan.

## APK (terverifikasi)
- Combined: `output/MuseWeb-v1.7.11-combined-arm64-v8a-debug.apk`, 9.809.678 byte (9,35 MB), SHA-256 `9a416b64cf23fe8e0d3c7e746b8a4bac26abcb447b603f41e92ab8faa5fb3a08`, `com.muse.web`, apksigner OK.
- Separated: `output/MuseWeb-v1.7.11-separated-arm64-v8a-debug.apk`, 9.815.758 byte (9,36 MB), SHA-256 `ace6ec4a6b9cfbe6f9501f932308db8e24c19d9d2033e5b8c3132f3be3eb953b`, `com.muse.web.sep`, apksigner OK.

## Cara tes di HP
1. Install timpa v1.7.10.
2. Pesan: hanya Muse AI 1 + Muse AI 2 berkartu; Flow/Gemini/GPT/Google kartu kosong + tombol +.
3. Ketuk **+** di kartu kosong Flow → login Flow → kembali → kartu Flow AI 1 jadi akun sungguhan. Ulangi Gemini/GPT/Google.
4. Ketuk Muse AI 1 → Muse; kembali; ketuk Flow AI 1 → **harus tetap Flow, bukan Muse** (tes berulang, termasuk setelah aplikasi baru dibuka).
5. Kalau kuota masih 100% / Dec 8 setelah Refresh: Saya → Log debug → kirim semua baris `[Kuota]` (terutama "Scan HTML: … kandidat … skor …").

Belum dites di HP. Detail lengkap: `BUILD-LOG.md` §v1.7.11.

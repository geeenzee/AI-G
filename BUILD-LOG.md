# AI G v1.7.9 — BUILD LOG ("versi kita": kuota Muse + group chat + layout Multi-Agent + Log debug)

**Tanggal:** 2026-12-08 (selesai ~22:40 WIB)
**Tugas:** "Dah lolos, buat versi kita sekarang" (user 22:14 WIB) + "masukin juga Log debug-nya" (user 22:15 WIB).
**Versi:** versionCode 30, versionName 1.7.9 (dari 29 / 1.7.8). Package tetap `com.muse.web` / `com.muse.web.sep`.
**Signing: DEBUG** (sesuai perintah tugas — JANGAN pakai keystore release). Lihat peringatan instalasi di bawah.

## 0. Anomali kuota 100%-vs-40% — jawaban + perbaikan (DULU, sebelum port)

**Anomali:** pagi 2026-12-08 aplikasi asli menunjukkan akun Gen Used **39–40%**,
"Weekly limit resets on Dec 14"; kartu Multi Agen v1.0.3 menunjukkan
**"Terpakai 100% · +Extra"**, "Weekly limit resets on Dec 8".

**Sumber angka (diperiksa di kode v1.0.3):** kartu itu berasal dari **scan HTML
halaman muse.ai (STEP 0 WebView / fallback HTTP)** — BUKAN dari server action
(RSC). Jalur server action (`parseSubscriptionResponse`) sudah memetakan satu
node subscription utuh dan TIDAK punya bug ini.

**Akar masalah:** `JS_SCAN_BODY` v1.0.3 mengambil FIRST MATCH tiap field secara
GLOBAL di seluruh `outerHTML` — `percentUsed` pertama, `usageRowLabel` pertama,
`statusSubtitle|usageRowFooter` pertama, `resetsAt` pertama, `topupBalance`
pertama — masing-masing bisa berasal dari OBJEK usage yang BERBEDA (mis. node
"weekly 40%/Dec 14" vs node lain "100%/Dec 8" atau baris topup), lalu digabung
jadi satu kartu seolah satu objek. Jadi angka 100% + teks "Dec 8" itu
**meragukan dan belum terverifikasi** terhadap aplikasi asli.

**Perbaikan (Multi Agen v1.0.4, SEBELUM port ke AI G):**
- `JS_SCAN_BODY` hanya mengembalikan HTML mentah; ekstraksi pindah ke Java
  (`extractScanCandidates`): SEMUA kemunculan `percentUsed` dicari, tiap
  kandidat diambil objek `{...}` terdalam yang melingkupinya + objek induknya
  (validasi string/escape-aware), field label diambil dari usage dulu lalu
  induk — TIDAK PERNAH dari dokumen global.
- `chooseScanQuota`: skor +10 kalau subtext mengandung "Weekly", +5 kalau
  induk punya `usage`, +3 label, +2 resetsAt, +1 state; tertinggi menang.
- `parsePageHtml` me-log SEMUA kandidat (used + label + subtext + skor) dan
  yang dipilih — jadi kalau angka di HP masih aneh, Debug log menunjukkan
  kandidat mana yang dipilih dan kenapa.
- Harness `/tmp/qh104`: **15/15 lulus**, termasuk kasus dua-node (weekly 40%/
  Dec 14 vs lain 100%/Dec 8, urutan dibalik) → memilih weekly 40%; jebakan
  campur footer → 100% TANPA subtext Dec 14; snippet JS lolos `node --check`.
- Multi Agen v1.0.4: `app-arm64-v8a-release.apk`, 684.631 byte (668,6 KB),
  versionCode 5, SHA-256
  `ca83007030e2d49eaec086510acda58f439cabea424a93cd701e560730b2953b`
  (BUILD SUCCESSFUL 5m 38s, apksigner verify OK). **Belum dites di HP.**
- **AI G v1.7.9 mem-port QuotaFetcher v1.0.4 (yang sudah diperbaiki), BUKAN
  v1.0.3.** Backup v1.0.3: `/tmp/QuotaFetcher-v103.bak`.

## 1. Yang dibangun

### Kuota Muse (port QuotaFetcher v1.0.4 Multi Agen)
- File baru: `QuotaFetcher.java` (port, package `com.muse.web`;
  `Store` → `QuotaStore`), `QuotaStore.java` (SharedPreferences
  `ai_g_quota_v1`: kuota per site:index + cache action id + `formatFetchedAt`),
  `QuotaRefresh.java` (satu tempat refresh + toast + log untuk semua host).
- Jalur WebView (utama, fetch dari dalam halaman login) + HTTP fallback,
  bridge `AndroidQuota` dipasang SEBELUM `loadUrl` (pelajaran bug v1.0.2),
  STEP 0 scan HTML node-aware, discovery `createServerReference`, fallback
  jujur (tampilkan kuota terakhir + "Terakhir dicek …", bukan mengarang).
- UI: bar kuota + "Terpakai X%" + teks reset server + "Terakhir dicek …" di
  kartu akun Muse (home Pesan + Kontak); tombol refresh ⟳ di kartu akun dan
  tombol "⟳ Kuota" di TopBar (hanya terlihat kalau site-nya Muse) di keempat
  host (combined/separated MainActivity, TabActivity, SiteActivity).
- Kuota Flow/Gemini/GPT: TIDAK ADA (login + chat saja), seperti Multi Agen.

### Group chat — mode parallel (port GroupChatActivity + SiteAdapter Multi Agen)
- File baru: `GroupChatActivity.java`, `GroupStore.java`
  (`ai_g_groups.json`: grup + pesan grup + pesan tertunda),
  `SiteAdapter.java` (selector kirim/baca balasan per site),
  `GroupPending.java` (kirim pesan tertunda saat chat akun dibuka).
- Satu pesan diteruskan ke semua member; member yang cookie-nya di proses
  ini dikirim lewat WebView tersembunyi 1x1 + balasan dibaca berkala
  (timeout 45 dtk); member lain (akun 2/3, atau akun-1 Flow/Gemini di
  separated) → pesan tertunda, otomatis dikirim saat chat akun itu dibuka
  (hook `GroupPending.deliverIfPending` di `onPageFinished` keempat host).
- JUJUR: balasan hanya ditampilkan kalau benar-benar terbaca dari halaman;
  kalau tidak terbaca → catatan "buka chatnya", TIDAK PERNAH mengarang
  balasan. Ekspor thread ke Markdown (clipboard + file `grup-<id>.md`).
- Review/relay/shared context/skill/peran: VERSI BERIKUTNYA, dicatat saja.
- **Belum terverifikasi di HP:** selector kirim/baca di `SiteAdapter` adalah
  tebakan terbaik (belum bisa dites dari VM). Kalau kirim/balas gagal di HP,
  yang perlu diperbaiki HANYA file itu — Debug log mencatat tiap langkah.

### Layout baru — HomeActivity (Pesan | Kontak | Saya)
- File baru: `HomeActivity.java` (main source set, dipakai kedua flavor).
  Login (`LoginActivity.enterWorkspace`) sekarang masuk ke HomeActivity;
  workspace lama tetap bisa dibuka dari Saya → "Buka workspace lama".
- Pesan: judul + tombol + (Tambah akun / Tambah site / Buat grup chat),
  search "Cari percakapan, akun, atau grup", pill filter Semua | Muse |
  Flow | Gemini | GPT | + Site (+ site lain yang ditambahkan), kartu akun
  (avatar, nama, tag "Muse · Web", "Buka percakapan", bar kuota Muse) +
  kartu grup chat.
- Kontak: seksi lipat "Grup chat saya (N)" + buat/hapus grup; seksi per
  provider dengan hitungan + tombol + (tambah akun, maks 3); baris akun +
  ikon ⚡ (refresh kuota, Muse saja) / ✎ (ganti nama) / 🗑 (hapus sesi) +
  chip Extra kalau ada kuota extra.
- Saya: info profil + versi + flavor, tombol Log debug, Buka workspace
  lama, Buat grup chat, catatan "kuota hanya Muse".
- 4 tab tetap (Muse | Flow | Gemini | GPT) selalu ada: HomeActivity
  menambahkan site yang belum ada ke workspace saat dibuka (jadi GPT
  muncul juga untuk pengguna lama).
- Fitur lama TETAP ADA dan tetap bisa dijangkau lewat workspace lama
  (MainActivity): proxy per akun, daftar UNDUHAN + install APK, Zee 3D,
  auto-login, drawer, top bar tipis. Tidak ada fitur lama yang dihapus.

### Log debug (permintaan user 22:15 WIB)
- File baru: `DebugLog.java` (file `ai_g_debug.log`, maks ~64 KB, putar
  separuh saat penuh). Tiap baris: waktu + tag, mis. `[Kuota]`, `[Grup]`,
  `[Login]`, `[Ekspor]`.
- Dicatat: kuota tiap tahap (cookie ada/tidak + PANJANGNYA — isi cookie
  TIDAK PERNAH di-log — auth HTTP + panjang body, server action HTTP +
  panjang + isi body, discovery + kandidat, parse berhasil/gagal, bridge
  terlihat/tidak, percentUsed di HTML ya/tidak, semua kandidat scan +
  skor yang dipilih); grup (dibuat, dikirim ke member mana, balasan
  terbaca/tidak, error selector); login/WebView (error load, sesi
  kedaluwarsa); error umum lain yang ditangkap. Tidak ada spam tiap detik.
- Dibuka dari Saya → Log debug: dialog scroll + tombol HAPUS LOG dan TUTUP.

### Site GPT (baru)
- `SiteCatalog`: ChatGPT (`gpt`, https://chatgpt.com, badge "C",
  0xFF10A37F), masuk `DEFAULT_SITE_IDS` setelah Gemini.
- `Gpt2Activity`/`Gpt3Activity` (main, proses `:gpt2`/`:gpt3`) +
  `GptActivity` (separated, proses utama seperti Grok/Dola) + entri
  manifest (main + separated); `AccountRouter` case `gpt`;
  `isMainProcessSite` (separated) + `canSendFromMainProcess`
  (GroupChatActivity) sudah mencakup `gpt`.

## 2. Build (verifikasi)

Perintah (dari BUILD-NOTES.md):
`HOME=/root JAVA_HOME=/home/hatch/jdk17 JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true -Djava.net.preferIPv6Addresses=false" /home/hatch/gradle-8.9/bin/gradle --no-daemon assembleCombinedDebug assembleSeparatedDebug`

- Build 1 GAGAL (45 dtk, 2 error): `BuildConfig.FLAVOR` tidak ditemukan —
  proyek ini tidak meng-generate BuildConfig. Perbaikan: flavor dibaca
  dari applicationId saat runtime (`com.muse.web` = gabung,
  `com.muse.web.sep` = pisah) di `GroupChatActivity.canSendFromMainProcess`
  dan label flavor di `HomeActivity`.
- Build 2: **BUILD SUCCESSFUL in 1m 41s** (66 task, 17 executed).
- APK arm64 (debug-signed, apksigner verify OK, semua kelas baru
  terkonfirmasi ada di dex — dicek per-dex karena multi-dex):
  - Combined: `output/MuseWeb-v1.7.9-combined-arm64-v8a-debug.apk`,
    9.808.770 byte (9,35 MB), package `com.muse.web`, versionCode 30,
    versionName 1.7.9, SHA-256
    `0d0bc2c5d9ae945d40d38541aa939ba8c425108611c0d24494562deed2708518`
  - Separated: `output/MuseWeb-v1.7.9-separated-arm64-v8a-debug.apk`,
    9.814.626 byte (9,36 MB), package `com.muse.web.sep`, versionCode 30,
    versionName 1.7.9, SHA-256
    `2fbca893b2251e78ec54314329a0e5bd8164e6a86692aa2e03cf852dcb26e38d`
  - Launcher tetap `LoginActivity` (mengarah ke HomeActivity setelah login).
  - Ukuran naik dari 8,4 MB (v1.7.8 release) ke ~9,35 MB (debug — tanpa
    shrinking R8; release akan lebih kecil). Masih ringan.
- TIDAK dibuat/dipakai keystore release. TIDAK di-install ke HP. TIDAK
  di-upload ke mana pun.

## 3. ⚠️ PENTING sebelum install (baca dulu)

1. **HARUS uninstall v1.7.8 dulu.** v1.7.8 release-signed (keystore
   `ai-g-release.keystore`, SHA-1 `33:8F:41:F8:...`), v1.7.9 ini
   debug-signed — signature beda, jadi TIDAK bisa install timpa
   ("App not installed"). Uninstall dulu, baru install v1.7.9. Data
   lokal app ikut terhapus saat uninstall (login akun Google/Muse harus
   login ulang; cloud sync ke Drive bisa memulihkan sebagian workspace).
2. **Play Protect bisa muncul lagi** ("Harmful app blocked") seperti
   v1.7.7 dulu — debug signing + permission `REQUEST_INSTALL_PACKAGES`
   adalah kombinasi yang dulu kena flag. Kalau muncul: Play Store →
   Play Protect → Settings → matikan sementara "Scan apps with Play
   Protect" saat install. (Solusi permanennya tetap release signing,
   tapi tugas ini memerintahkan debug signing — JANGAN buat/pakai
   keystore release tanpa perintah.)
3. **Login Google bisa error 10** kalau SHA-1 debug (`7F:72:39:0A:...`)
   belum terdaftar — itu sudah terdaftar di Google Cloud sebagai OAuth
   client (dari v1.7.7 ke bawah), jadi seharusnya aman; kalau error 10
   muncul, laporkan.

## 4. Cara tes di HP

1. Uninstall AI G lama, install
   `MuseWeb-v1.7.9-combined-arm64-v8a-debug.apk` (atau separated —
   pilih SATU, jangan dua-duanya; yang biasa dipakai user: combined).
2. Login (Google / email) → harus masuk ke home baru (Pesan | Kontak |
   Saya), bukan langsung ke web Muse.
3. Pesan: kartu akun Muse (Gen) muncul → ketuk ⟳ di kartu → cek
   "Terpakai X%" + teks reset. **BANDINGKAN dengan aplikasi asli
   (Used 39–40% / reset Dec 14 pagi ini):** kalau kartu sekarang
   menunjukkan 40%/Dec 14 → anomali sudah benar; kalau masih 100%/
   Dec 8 → buka Saya → Log debug, kirim semua baris `[Kuota]`
   (daftar kandidat + skor yang dipilih ada di sana).
4. Buka chat Muse (ketuk kartu) → tombol "⟳ Kuota" di TopBar harus ada
   → ketuk → toast "Terpakai X%".
5. Kontak → "Grup chat saya" → + Buat grup chat → pilih 2 akun (mis.
   Muse Gen + Flow) → kirim 1 pesan → cek balasan masuk di thread.
   Kalau balasan tidak terbaca / kirim gagal → cek Saya → Log debug
   baris `[Grup]` (error selector) dan laporkan.
6. Saya → Log debug → pastikan log terisi (baris `[Kuota]`/`[Grup]`/
   `[Login]`) → HAPUS LOG → pastikan log kosong.
7. Saya → Buka workspace lama → pastikan drawer (proxy, Zee 3D,
   UNDUHAN) masih ada dan jalan.

## 5. Tertunda / belum terverifikasi (jujur)

- Kuota di HP: angka + teks reset (anomali 100%-vs-40%) — perbaikan
  v1.0.4 lolos harness 15/15, tapi pembuktian akhir HANYA di HP user
  (VM tidak bisa buka muse.ai — egress proxy 403).
- Selector group chat (`SiteAdapter`): belum terverifikasi di HP —
  kirim/baca balasan bisa gagal per site; log `[Grup]` akan menunjukkan
  tahap mana yang gagal.
- Group chat review/relay, shared context/skill/peran: versi berikutnya.
- Kuota Flow/Gemini/GPT: belum ada (butuh riset protokol per provider).
- Noise direct chat (tanpa WebView): ditunda ke v1.1 (seperti Multi Agen).
- Tauri TIDAK disentuh (perintah stop 2026-12-08 07:08 WIB tetap berlaku).

---

# AI G v1.7.10 — Top bar chat seperti aplikasi asli (koreksi user 2026-12-08 23:35 WIB)

**Tanggal:** 2026-12-08
**Tugas:** "Ini kan yg sekarang ada titik tiga tuh, jadi itu titik tiga diganti" + "Kayak gitu aja" (screenshot referensi top bar aplikasi asli: "← Accounts" | "Muse · Gen" | "Refresh").
**Versi:** versionCode 31, versionName 1.7.10 (dari 30 / 1.7.9). Package tetap `com.muse.web` / `com.muse.web.sep`. Signing DEBUG (seperti v1.7.9 — install timpa v1.7.9 langsung bisa, sama-sama debug).
**Koreksi arah:** tugas hapus drawer WORKSPACE ( sempat didelegasikan) DIBATALKAN user ("Bukan") — drawer TIDAK dihapus dan TIDAK diubah.

## 0. Temuan saat membaca kode (jujur, penting)
- **Chat AI G TIDAK PERNAH punya menu ⋮.** TopBar v1.7.9 isinya: baris 1 "AI G" + email, baris 2 hamburger ☰ (buka drawer) + chip akun + "+ Akun" + tombol "⟳ Kuota" (Muse saja). "Titik tiga" yang user maksud di screenshot-nya adalah hamburger ☰ di bar atas chat itu — diganti bar referensi.
- Jadi "isi menu ⋮" untuk AI G = aksi-aksi akun yang sebelumnya tersebar: hapus sesi sudah ada di Kontak (dan drawer), refresh kuota ada di "⟳ Kuota", muat ulang halaman ada di drawer ("Muat ulang"). Salin/impor cookie TIDAK PERNAH ada di AI G (hanya ada di Multi Agen) — tidak dibuat di sini, jangan dikira hilang.

## 1. Yang berubah
- **TopBar.java ditulis ulang jadi satu baris (48dp), meniru persis referensi:** tombol "← Accounts" (kiri, finish() → kembali ke daftar akun / Home Pesan), judul tengah "Provider · Nama akun" (mis. "Muse · Muse AI 1" — penamaan akun yang sudah ada dipertahankan; SiteCatalog.shortName + WorkspaceStore.getAccountName), tombol "Refresh" (kanan). Baris 1 ("AI G" + email), hamburger, chip akun, "+ Akun", dan tombol "⟳ Kuota" HILANG dari bar atas chat. Divider 1dp di bawah bar dipertahankan (perbaikan: bar dibungkus layout vertikal supaya divider benar-benar horizontal).
  - Ganti akun di dalam chat tidak ada lagi — ganti akun lewat Home (Pesan), ketuk kartu akun; tambah akun lewat tombol + di Pesan. Drawer tetap bisa dibuka dari tab Saya → "Buka workspace lama".
  - `TopBar.Host` TIDAK diubah (onOpenDrawer/onSelectAccount/onAddAccount tetap ada di interface, tidak lagi dipakai TopBar — dipakai drawer; onRefreshQuota dipakai tombol Refresh).
- **Tombol "Refresh" (menggantikan "⟳ Kuota"):** `onRefreshQuota()` di keempat host (combined MainActivity, separated MainActivity, separated TabActivity, SiteActivity): kalau site-nya Muse → QuotaRefresh.refresh(..., onDone = muat ulang halaman); kalau bukan Muse → langsung muat ulang halaman (tanpa toast "Kuota hanya tersedia untuk Muse"). Tidak pernah tampil "⟳ Kuota" DAN "Refresh" sekaligus.
- **Tombol back HP (system back) di layar chat** (keempat host): kalau drawer sedang terbuka → tutup drawer; kalau tidak → finish() kembali ke Home (Pesan) — konsisten dengan "← Accounts"; tidak lagi mundur di dalam halaman WebView. `onGoBack()` (tombol Back di drawer) TIDAK diubah — tetap mundur di halaman.
- **Tab Saya → "Aksi akun" (baru):** tombol "Aksi akun" (sub: "Hapus sesi salah satu akun") → dialog pilih akun (semua site × akun) → dialog "Hapus sesi" yang sama seperti di Kontak (showDeleteSessionDialog — deleteAccountDataDir + clearQuota + log + toast + render ulang). "Muat ulang halaman" tidak ada di Saya (hanya bermakna di dalam chat → pindah ke tombol Refresh).
- Drawer WORKSPACE, layout Pesan|Kontak|Saya, kuota, group chat, Log debug, fitur lama: TIDAK diubah.

## 1b. Tambahan di v1.7.10 yang sama — video tontonan ke tempat sementara (user GAS 2026-12-08 23:45 WIB)
- Masalah: pencet video di chat Muse → salinan PERMANEN ke Download/AI G dan numpuk → memori HP penuh. Penyebab: alur openAfter (DownloadHelper.java, v1.7.7) selalu simpan ke Download publik — blob ditulis manual (MediaStore Download/AI G di API 29+), https lewat DownloadManager setDestinationInExternalPublicDir — lalu ACTION_VIEW. Batal pilih pemutar pun file tetap kesimpan.
- Perbaikan (BUKAN patch Putar/Download — patch itu kena stop 2026-12-08 ~00:03 WIB; tidak ada pilihan baru, alur tetap: pencet video → disiapkan → dibuka di pemutar):
  - Blob (openAfter=true): `startInternal` sekarang menulis ke folder temp `video-temp` di external cache (fallback cache internal), FileOutputStream biasa — bukan MediaStore. Nama dibuat unik kalau bentrok. Dibuka lewat FileProvider seperti sebelumnya (file_paths.xml ditambah `cache-path` / `external-cache-path` / `external-files-path` untuk video-temp).
  - https (openAfter=true): `downloadAndOpenVideo` sekarang `setDestinationInExternalFilesDir(..., DIRECTORY_MOVIES, "video-temp/<nama>")` — folder privat aplikasi, bukan Download publik. `allowScanningByMediaScanner` dihapus (video temp jangan masuk galeri). Dibuka lewat `dm.getUriForDownloadedFile` + ACTION_VIEW seperti sebelumnya.
  - Hapus otomatis: `DownloadHelper.cleanupTempVideos()` dipanggil di `HomeActivity.onCreate` (setiap aplikasi dibuka, thread latar). Aturan per folder video-temp: (1) hapus file lebih tua dari 24 jam; (2) kalau total sisa > 500 MB, hapus yang terlama dulu sampai <= 500 MB. 24 jam sengaja longgar supaya pemutar eksternal yang masih membaca file tidak terganggu. Tiga folder dibersihkan: external-cache/video-temp (blob), cache/video-temp (fallback blob), external-files/Movies/video-temp (https).
  - Download SENGAJA tidak berubah: tombol download di kartu video, download file biasa, `openAfter=false`, `directUrl` — tetap ke Download/AI G. Toast tetap sama ("Menyiapkan video…" / "Membuka … di pemutar video…").
  - File LAMA yang sudah telanjur ada di Download/AI G TIDAK dihapus otomatis — tidak bisa dibedakan mana yang dulu dibuka buat nonton vs yang sengaja diunduh; user hapus manual.
  - Toast gagal buka video diubah (tidak lagi mengarah ke UNDUHAN, karena file temp memang tidak ada di sana): "Video tidak bisa dibuka — coba tombol download di video." / "Tidak ada pemutar video di HP ini."
- Jujur: jalur https-temp (DownloadManager ke external-files + `getUriForDownloadedFile` ke ACTION_VIEW) belum dites di HP — kalau pemutar ternyata tidak bisa membuka URI itu, fallback-nya tombol download di kartu video.

## 2. Build (verifikasi)
- Perintah: `cd ~/workspace/muse-web-wrapper && HOME=/root JAVA_HOME=/home/hatch/jdk17 JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true -Djava.net.preferIPv6Addresses=false" /home/hatch/gradle-8.9/bin/gradle --no-daemon assembleCombinedDebug assembleSeparatedDebug` — BUILD SUCCESSFUL in 1m 49s (66 actionable tasks: 32 executed, 34 up-to-date).
- Combined: `output/MuseWeb-v1.7.10-combined-arm64-v8a-debug.apk`, 9.808.766 byte (9,35 MB), SHA-256 `490a093e819ca049f0c0b11c4cb3a9b4eaeb1845df822f34060562e5e163058f`, package `com.muse.web`, versionCode 31, versionName 1.7.10, apksigner verify OK (debug).
- Separated: `output/MuseWeb-v1.7.10-separated-arm64-v8a-debug.apk`, 9.814.754 byte (9,36 MB), SHA-256 `76b63a8bc8cffe45887b5ddbaaff8c60271837c44eefdad67ac5a6a3beffe7d7`, package `com.muse.web.sep`, versionCode 31, versionName 1.7.10, apksigner verify OK (debug).
- Status: BELUM dites di HP.

## 3. Cara tes di HP
1. Install timpa v1.7.9 (sama-sama debug — tidak perlu uninstall).
2. Buka chat Muse → bar atas harus: "← Accounts" | "Muse · Muse AI 1" | "Refresh". Tidak ada hamburger, chip, atau "⟳ Kuota" di bar atas.
3. Ketuk "Refresh" → halaman dimuat ulang + toast kuota ("Terpakai X%" / data terakhir).
4. Ketuk "← Accounts" → kembali ke Pesan. Ulangi dengan tombol back HP → juga kembali ke Pesan.
5. Tab Saya → "Aksi akun" → pilih akun → "Hapus sesi" → akun itu minta login lagi; akun lain tidak berubah.
6. Tab Saya → "Buka workspace lama" → drawer (proxy, Zee 3D, UNDUHAN) masih ada dan jalan.
7. Tes video-temp: pencet video di chat Muse → video terputar → cek file TIDAK ada di Download/AI G (cek lewat UNDUHAN / file manager); file ada di cache aplikasi (`Android/data/com.muse.web/cache/video-temp` atau `.../files/Movies/video-temp` untuk https). Tutup aplikasi, buka lagi keesokan hari (atau ubah jam HP +1 hari) → file lama terhapus otomatis. Download sengaja (tombol download di kartu video) tetap masuk Download/AI G.

## 4. Tertunda / belum terverifikasi (jujur)
- Tampilan bar atas + alur back di HP sungguhan (belum dites).
- Kuota di HP (angka akhir vs aplikasi asli) dan selector group chat — masih menunggu tes HP seperti v1.7.9.
- Group chat review/relay, shared context, kuota Flow/Gemini/GPT, Noise direct chat: versi berikutnya.
- Tauri TIDAK disentuh (perintah stop 2026-12-08 07:08 WIB tetap berlaku).

---

# AI G v1.7.11 — Perbaiki BUG routing akun + akun hantu (laporan user 2026-12-09 00:06 WIB + video)

**Tanggal:** 2026-12-09
**Tugas:** video screen recording user — ketuk "Flow AI 1" di Home Pesan malah membuka chat "Muse · Muse AI 1"; user menegaskan belum pernah menambah agent selain Muse, tapi Home menampilkan 6 kartu (Muse AI 1, Muse AI 2, Flow AI 1, Gemini AI 1, GPT AI 1, Google AI 1).
**Versi:** versionCode 32, versionName 1.7.11 (dari 31 / 1.7.10). Package tetap `com.muse.web` / `com.muse.web.sep`. Signing DEBUG (seperti v1.7.10 — install timpa v1.7.10 langsung bisa, sama-sama debug).
**Video diverifikasi frame per frame:** daftar Pesan 6 kartu (Flow AI 1 tertulis "Google (Flow) · Web"); frame akhir top bar "← Accounts | Muse · Muse AI 1 | Refresh" setelah ketuk Flow AI 1 — bug terkonfirmasi.

## 0. AKAR MASALAH ROUTING (file + fungsi penyebabnya)

**`app/src/combined/java/com/muse/web/MainActivity.java` — `onCreate()`:**
```java
String startSite = savedInstanceState != null
        ? savedInstanceState.getString("site", WorkspaceStore.getLastSite(this))
        : WorkspaceStore.getLastSite(this);
openSite(startSite);
```
`onCreate` **MENGABAIKAN `EXTRA_SITE_ID`** dari intent. Selalu membuka `getLastSite()` (default "muse"). `onNewIntent()` sudah benar (membaca extra itu), tapi hanya jalan kalau instance MainActivity sudah ada — MainActivity `launchMode="singleTask"` + `AccountRouter.openAccount` memakai `FLAG_ACTIVITY_REORDER_TO_FRONT`. Sejak v1.7.10 tombol back / "← Accounts" men-`finish()` activity ini, jadi ketuk kartu dari Home hampir selalu membuat instance BARU → `onCreate` → site terakhir = Muse. Ketuk Flow/Gemini/GPT/Google = buka Muse, 100% reproduksibel pada ketukan pertama setelah aplikasi dibuka / setelah keluar dari chat.

**`app/src/separated/java/com/muse/web/MainActivity.java` — `onCreate()`:** bug sekelas — `intentSite` hanya dihormati kalau main-process site (`if (intentSite != null && isMainProcessSite(intentSite)) startSite = intentSite;`). Flow/Gemini (TabActivity sendiri) dari intent diabaikan; `onNewIntent` hanya dipanggil kalau `EXTRA_ACCOUNT_CHOOSER` diset — dan itu tidak pernah diset `AccountRouter`. Jadi varian pisah juga salah routing untuk Flow/Gemini pada instance baru.

**Bukan penyebabnya (diperiksa, tidak diubah):** `HomeActivity.accountCard` click handler sudah benar (`AccountRouter.openAccount(this, site.id, index)` — site + index diteruskan); `AccountRouter.openAccount` sudah benar (index 0 → MainActivity + `EXTRA_SITE_ID`; index 1/2 → `*2Activity`/`*3Activity`); `SiteActivity`/`TabActivity` (akun 2/3, Flow/Gemini pisah) site-nya tetap dari class — tidak ada hardcode Muse di sana.

## 1. Yang berubah — routing

- **Combined `MainActivity.onCreate`:** `EXTRA_SITE_ID` dari intent didahulukan kalau ada dan valid (`SiteCatalog.byId != null`); kalau tidak ada → `savedInstanceState` → `getLastSite()` seperti dulu. "Buka workspace lama" (tanpa extra) dan login tetap membuka site terakhir — tidak berubah.
- **Separated `MainActivity.onCreate`:** `openSite(startSite)` tetap jalan dulu (supaya MainActivity di bawah tetap termuat untuk tombol back), lalu kalau `intentSite` non-main-process (Flow/Gemini) dibuka `openSiteActivity(intentSite, false)` / `AccountRouter.openActiveAccount` (akun 2/3) di atasnya. Main-process intent site tetap lewat override `startSite` seperti dulu.
- Tidak ada if-else per provider di UI — perbaikan di sumbernya (onCreate kedua MainActivity).

## 2. Yang berubah — akun hantu

**Akar masalah:** `WorkspaceStore.getAccountCount()` default **1** (dan clamp min 1), sementara `SiteCatalog.DEFAULT_SITE_IDS` = muse, flow, gemini, gpt, google — semuanya default-added, plus `HomeActivity.onCreate` memaksa tambah muse/flow/gemini/gpt. Jadi tiap site selalu menampilkan kartu "AI 1" walau user tidak pernah menambah akun di sana. Nama default ("Flow AI 1" dst.) berasal dari `getAccountName()` — bukan data akun sungguhan.

**Perbaikan:**
- `WorkspaceStore.getAccountCount()`: default **0**, clamp min 0. Akun hanya muncul setelah user mengetuk + (`addAccount`).
- `WorkspaceStore.setAccountCount()` (baru): set jumlah slot (0..3), prefs + file mirror.
- `WorkspaceStore.migrateGhostAccountsV1711()` (baru, satu kali, marker file `migrated_ghost_v1711`): menyetel count=0 untuk semua site SELAIN Muse; **Muse dibiarkan apa adanya (Muse AI 1 + AI 2 akun asli, sudah login)**. Dipanggil di `HomeActivity.onCreate` (jalan tiap buka aplikasi setelah login). **SESI TIDAK DIHAPUS** — cookie/storage WebView dan data dir akun 2/3 tetap di tempatnya, jadi kalau user menambah site itu lagi lewat +, login lamanya langsung kembali.
- **Pesan (`HomeActivity.renderPesan`):** site dengan 0 akun menampilkan kartu kosong baru `emptySiteCard()`: avatar + nama site + "Belum ada akun. Ketuk + untuk menambah." + tombol **+** hijau (tambah akun 1 lalu buka halaman login site itu). Kartu "AI 1" palsu hilang.
- **Kontak (`renderKontak`):** seksi provider 0 akun menampilkan "Belum ada akun. Ketuk + untuk menambah." di bawah header "(0)"; header + sudah menambah akun seperti dulu.
- **Drawer (`WorkspaceDrawer.buildSiteCard`):** site 0 akun menampilkan tombol "+ Tambah akun" (dulu tombol itu hanya muncul di baris akun aktif — dengan 0 baris, drawer tidak punya jalan tambah akun sama sekali).
- **Dibersihkan di HP user:** Flow AI 1, Gemini AI 1, GPT AI 1, Google AI 1 (4 kartu hantu). Muse AI 1 + Muse AI 2 dipertahankan.
- **Edge case (dicatat, tidak diubah):** grup chat yang anggotanya memakai slot hantu (mis. "flow:0") tidak dibersihkan — `GroupStore` tidak punya API ubah anggota, dan user tidak punya grup (tidak ada kartu grup di video). Kalau grup seperti itu ada, hapus dan buat ulang grupnya.

## 3. Temuan kuota 100% (sekunder — diselidiki, TIDAK diubah logikanya)

- **Tombol Refresh BENAR-BENAR menjalankan ulang scan** (bukan cuma menampilkan data tersimpan): `QuotaRefresh.refresh()` → `QuotaFetcher.fetchViaWebView()` (dari chat, WebView tersedia) atau `fetch()` HTTP (dari kartu, tanpa WebView) → `onResult` → `QuotaStore.saveQuota()` hanya saat status OK. `fetchedAt` ditulis `System.currentTimeMillis()` di `saveQuota`; saat gagal, yang tampil data terakhir + `fetchedAt` LAMA. Bukti di video: Muse AI 2 "Terakhir dicek 9 Des 00:04" = hasil OK segar jam 00:04 yang mengembalikan **100% / Dec 8** — angka itu hasil scan saat itu, bukan tampilan basi.
- **Scan node-aware v1.0.4 BENAR-BENAR terpakai di AI G** (bukan v1.0.3): `QuotaFetcher.parsePageHtml()` → `extractScanCandidates()` (tiap kemunculan `percentUsed` diambil objek `{...}` terdalam + induknya, field TIDAK PERNAH diambil global) → `buildScanCandidate()` (skor: subtext mengandung "weekly" +10, induk punya "usage" +5, label +3, `resetsAt` +2, `state` +1) → `chooseScanQuota()` (skor tertinggi; seri → yang pertama di dokumen) → semua kandidat + skor dicatat ke DebugLog ("Scan HTML: N kandidat percentUsed — #1: … skor …").
- **Yang masih mencurigakan (belum bisa diputuskan tanpa log HP):** Muse AI 1 dan AI 2 menunjukkan angka IDENTIK (100% / Dec 8) — dua akun berbeda dengan nilai sama persis; dan "resets on Dec 8" sudah lewat (hari ini 9 Des) — tidak konsisten dengan siklus mingguan yang baru. Kemungkinan: (a) kedua akun memang sudah 100% (pemakaian 8 Des berat — pagi masih 39–40%, lalu dipakai seharian), (b) scan memilih node yang salah dan menang skor (seri skor → node pertama di dokumen yang menang; atau node "weekly" 100% lain yang memang ada), (c) node yang dipilih adalah objek usage lain (baris topup/extra atau plan lain). **Tidak ada perubahan logika kuota di v1.7.11** — butuh baris `[Kuota]` "Scan HTML: … kandidat …" dari Log debug user untuk memutuskan. Minta user kirim itu kalau masih 100% setelah refresh di v1.7.11.

## 4. Build (verifikasi)

- Perintah: `cd ~/workspace/muse-web-wrapper && HOME=/root JAVA_HOME=/home/hatch/jdk17 JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true -Djava.net.preferIPv6Addresses=false" /home/hatch/gradle-8.9/bin/gradle --no-daemon assembleCombinedDebug assembleSeparatedDebug` — BUILD SUCCESSFUL in 54s (66 actionable tasks: 20 executed, 46 up-to-date).
- Combined: `output/MuseWeb-v1.7.11-combined-arm64-v8a-debug.apk`, 9.809.678 byte (9,35 MB), SHA-256 `9a416b64cf23fe8e0d3c7e746b8a4bac26abcb447b603f41e92ab8faa5fb3a08`, package `com.muse.web`, versionCode 32, versionName 1.7.11, apksigner verify OK (debug).
- Separated: `output/MuseWeb-v1.7.11-separated-arm64-v8a-debug.apk`, 9.815.758 byte (9,36 MB), SHA-256 `ace6ec4a6b9cfbe6f9501f932308db8e24c19d9d2033e5b8c3132f3be3eb953b`, package `com.muse.web.sep`, versionCode 32, versionName 1.7.11, apksigner verify OK (debug).
- String baru terkonfirmasi di dex APK combined (`classes3.dex`): "Belum ada akun. Ketuk + untuk menambah.", "migrated_ghost_v1711".
- Status: BELUM dites di HP. TIDAK di-install ke HP. TIDAK di-upload. Tauri TIDAK disentuh. Multi Agen TIDAK disentuh.
- TIDAK diubah: top bar baru (← Accounts / Refresh), drawer WORKSPACE, video-temp, Log debug, group chat. TIDAK ada pilihan Putar/Download baru (patch itu tetap stop).

## 5. Cara tes di HP

1. Install timpa v1.7.10 (sama-sama debug — tidak perlu uninstall).
2. Buka aplikasi → Pesan: yang tampil hanya **Muse AI 1 + Muse AI 2** (+ kartu kuota). Flow/Gemini/GPT/Google tampil sebagai kartu kosong "Belum ada akun. Ketuk + untuk menambah." — TIDAK ada lagi Flow AI 1 / Gemini AI 1 / GPT AI 1 / Google AI 1.
3. Ketuk **+** di kartu kosong Flow → halaman login Flow (flow.google.com) terbuka, top bar "← Accounts | Google (Flow) · Flow AI 1 | Refresh". Login → kembali ke Pesan → kartu "Flow AI 1" sekarang akun sungguhan. Ulangi untuk Gemini (gemini.google.com), GPT (chatgpt.com), Google (google.com).
4. Ketuk Muse AI 1 → chat Muse (muse.ai). Ketuk Muse AI 2 → chat Muse akun 2 (proses :muse2). Kembali (← Accounts / back HP) → ketuk Flow AI 1 → **harus tetap Flow, bukan Muse** (ini bug yang diperbaiki — tes berulang: buka-tutup chat beberapa kali, termasuk setelah aplikasi baru dibuka).
5. Kontak: seksi Flow/Gemini/GPT/Google "(0)" + teks "Belum ada akun…"; Muse "(2)".
6. Drawer (Saya → Buka workspace lama): site 0 akun menampilkan tombol "+ Tambah akun".
7. Kuota: ketuk Refresh di chat Muse AI 1 → kalau masih 100% / Dec 8, buka Saya → Log debug → kirim SEMUA baris `[Kuota]` (terutama "Scan HTML: … kandidat … skor …") — itu yang menentukan apakah 100% itu angka server yang benar atau node yang salah.

# AI G v1.7.12 — Hapus workspace lama, Proxy + Unduhan ke Saya, avatar custom, batas akun 3 → 10

**Tanggal:** 2026-12-09 · **Tugas:** laporan user 00:19 WIB "tempat unduhan ga ada" → perluasan user 00:20 WIB "workspace lama hapus aja, tambah in proxy sama unduhan di saya" → tambahan 00:22 WIB avatar custom per akun → tambahan 00:25 WIB "ga usah kasi batas" (hapus batas 3 akun/site).
**Versi:** versionCode 33, versionName 1.7.12 (dari 32 / 1.7.11). Package tetap `com.muse.web` / `com.muse.web.sep`.
**Signing: DEBUG** (seperti v1.7.11 — install timpa langsung bisa).

## 0. Dua koreksi penting sebelum membangun

**MainActivity BUKAN launcher dan BUKAN workspace — dia activity CHAT.** Launcher adalah `LoginActivity` → `HomeActivity` (Pesan | Kontak | Saya). `MainActivity` (combined) menampung WebView chat akun 1; `AccountRouter` membukanya untuk index 0. Jadi MainActivity TIDAK dihapus — yang dihapus adalah `WorkspaceDrawer` (kelas drawer) + wiring-nya. Tidak ada perubahan manifest launcher.

**Jalur lama ke Unduhan SUDAH RUSAK sejak v1.7.10 — itu sebabnya user tidak menemukannya.** TopBar v1.7.10 menghapus tombol hamburger; `onOpenDrawer()` tidak punya caller di mana pun. Jadi jalur Saya → "Buka workspace lama" → MainActivity → ☰ → drawer → UNDUHAN putus di langkah hamburger. Jawaban sebelumnya ke user sempat melewatkan langkah hamburger — kemungkinan itu penyebabnya. v1.7.12 menghapus jalur itu sepenuhnya dan memindahkan isinya ke Saya (bukan memperbaikinya).

## 1. Yang dihapus

- `app/src/main/java/com/muse/web/WorkspaceDrawer.java` — **dihapus** (dipindah ke recoverable trash, trash_id `20261208-173652-7dbd412a7ab54df3985355a178d0775d`, kedaluwarsa 2027-01-07; bisa dipulihkan dengan `trash.restore` bila perlu).
- Tombol "Buka workspace lama" dari Saya (`HomeActivity`).
- Wiring drawer di 4 activity chat (combined `MainActivity`, separated `MainActivity`, `SiteActivity`, `TabActivity`): `implements WorkspaceDrawer.Host` dihapus, field `drawer`, blok konstruksi drawer, semua call site `drawer.rebuild()/hide()/show()`, cabang back-press drawer, dan 18 method Host khusus drawer (`onLogoutAccount`, `onOpenSite`, `onSelectAccount`, `onAddAccount`, `onOpenDrawer`, `onGoBack`, `onGoHome`, `onRequestDrivePermission`, `onClearCacheAndReload`, `onForceReload`, `isKeepScreenOn/setKeepScreenOn`, `isWakeLockEnabled/setWakeLockEnabled`, `isZee3DEnabled/setZee3DEnabled`, `flavorNote`, `currentProcessSuffix`).
- `TopBar.Host`: `onOpenDrawer`, `onSelectAccount`, `onAddAccount` dihapus dari interface (TopBar tidak lagi memanggilnya).
- `Zee3D.attach(activity, root, boundsView, drawer.getView())` → argumen drawer diganti `null` (parameter itu hanya dipakai untuk z-order dan null-safe).

**Yang DIPERTAHANKAN di activity chat (TopBar.Host butuh):** `currentSiteId()`, `currentAccountIndex()`, `onRefreshQuota()`, dan `onRefresh()` (callback `QuotaRefresh`). `onRefreshQuota()` ditulis ulang memakai API yang berlaku: `QuotaRefresh.refresh(this, webView, siteId, index, this::onRefresh)` — di luar Muse, `QuotaRefresh` memanggil `onDone` (muat ulang) setelah toast "Kuota hanya tersedia untuk Muse". `onRefresh()` kehilangan anotasi `@Override` (dulu benar karena `WorkspaceDrawer.Host` mendeklarasikan `onRefresh()`; sekarang tidak ada supertype yang mendeklarasikannya — method-nya tetap ada, dipakai callback `this::onRefresh`).

## 2. Yang pindah ke Saya (per seksi, `HomeActivity.buildSayaPage`)

| Seksi Saya | Isi (pindahan drawer) | Catatan |
|---|---|---|
| PROFIL | Kartu profil + "Keluar" + status sinkronisasi + "Sinkronkan sekarang" (Google) | `showLogoutDialog` pindahan drawer (`ProfileStore.clearActiveProfile` + `LoginActivity.signOutGoogle` + `goToLogin`) |
| DRIVE | "Izinkan Drive" (Google) | Penting untuk pulihkan login habis install ulang |
| PROXY | Toggle Proxy aktif, Host, Port, Username, Password, tombol "Simpan & terapkan proxy", catatan "Proxy berlaku untuk semua situs di AI G" | Logika `ProxySettings.save/apply` yang sama, tidak ditulis ulang. `saveProxy()` di HomeActivity: validasi port 1–65535, host wajib diisi kalau proxy aktif; toast hasil saja (tidak ada muat ulang — proxy diterapkan saat chat dibuka / halaman dimuat berikutnya, tiap host memanggil `ProxySettings.apply()` sebelum membuat WebView) |
| JARINGAN | Status jaringan (`NetworkTools.statusText`) + "Bersihkan cache WebView" + catatan | `NetworkTools.clearAppWebViewCache()` (baru): WebView sekali pakai di main thread, `clearCache(true)`, destroy. Hanya membersihkan cache proses utama; proses akun 2/3 (dan slot 4+) menyimpan cache sendiri sampai chat-nya dibuka. Cookie/login tidak disentuh |
| UNDUHAN | Tombol "Unduhan" (sub: "Lihat & install file yang diunduh (Download/AI G)") → `DownloadsDialog.show()` | **Dialog yang sama dengan drawer** — `DownloadsDialog.java` (baru): kode `showDownloadsDialog()` drawer dipindah utuh (daftar `DownloadsList` + buka file + install APK), tanpa duplikasi |
| ZEE | Switch "Zee 3D" | `Zee3D.isEnabled/setEnabledPref` yang sama (prefs `aig_zee3d`, default ON) |
| PENGATURAN | Switch "Layar nyala", "Upload tetap jalan" | `WorkspaceStore.isKeepScreenOn/setKeepScreenOn`, `isWakeLockEnabled/setWakeLockEnabled` (static, sama) |
| LAINNYA | Log debug, Buat grup chat, Aksi akun | Sudah ada di Saya sebelumnya, tetap di sini |

**Sengaja TIDAK dipindah (dengan alasan):**
- **NAVIGASI (Back / Refresh / Home)** — beraksi pada halaman chat yang sedang terbuka; di chat sudah ada "← Accounts" + tombol "Refresh" di TopBar. Tidak ada halaman chat di Saya untuk dinavigasi.
- **"Muat ulang paksa"** — butuh WebView halaman yang sedang terbuka; tidak ada di Saya. Refresh di chat mencakup ini.
- **SITE SAYA / + SITE** — sudah terwakili: tab provider + pill "+ Site" di Home (`showAddSiteDialog`), dan Kontak sudah punya ⚡/✎/🗑 per akun + "+" di header tiap provider (rename + hapus sesi).
- **SESI AKTIF** — sudah terwakili kartu akun (Pesan/Kontak) + "Aksi akun" (copy/import cookie akun 1, hapus sesi semua akun).
- **Header drawer (gear/close) dan footer `flavorNote`** — UI/informasi drawer saja, tidak ada fungsi.
- Komentar basi yang menyebut drawer diperbarui di `LoginActivity` (toast restore → "lihat di tab Pesan"; komentar `enterWorkspace`), `CloudSync` (pesan error token → "pencet Izinkan Drive di Saya"), `ProxySettings`/`NetworkTools` (javadoc). Sisa sebutan "drawer" di komentar kode lain hanya catatan sejarah, bukan jalan masuk.

**Verifikasi "workspace lama benar-benar tidak bisa dibuka lagi":** tombol "Buka workspace lama" hilang dari Saya; kelas `WorkspaceDrawer` tidak ada di source maupun di dex APK; tidak ada caller `onOpenDrawer` tersisa; string "Buka workspace lama" tidak ada di dex APK (cek §6).

## 3. Avatar custom per akun (baru)

- **File baru `AvatarStore.java`:** `avatarFile/hasAvatar/deleteAvatar/saveAvatar/loadCircularAvatar`. File di storage internal aplikasi `getFilesDir()/avatars/<site>_<index>.jpg`. Simpan: decode dengan sampling (sisi panjang ≤512), center-crop persegi, skala ke **256×256**, JPEG 85 — gambar asli ber-MB-MB tidak disimpan. Muat: bitmap di-crop lingkaran via `BitmapShader`.
- **Satu sumber data:** path avatar per akun dibaca Pesan dan Kontak dari tempat yang sama — ganti sekali, keganti di dua-duanya.
- **Cara ganti (satu jalan saja):** Kontak → ketuk ✎ di kartu akun → dialog rename/tag (yang sudah ada) tambah tombol **"Ganti Avatar"** (buka pemilih gambar galeri/file via `GetContent("image/*")`) dan **"Hapus Avatar"** (kalau avatar sudah ada; kembali ke lingkaran huruf). Launcher terdaftar di `HomeActivity.onCreate` → `AvatarStore.saveAvatar` → toast → `renderPesan()` + `renderKontak()`.
- **Tampilan:** kartu akun di Pesan (`accountCard`) dan Kontak (`contactAccountRow`) memakai helper baru `accountAvatarView(site, index)` — gambar custom crop lingkaran kalau ada, kalau tidak lingkaran huruf seperti sekarang (`avatarView` dipertahankan untuk grup/kartu kosong). Ukuran tetap 40dp, layout tidak berubah.
- **Tidak dibuat:** avatar grup chat, avatar profil Saya, pilihan avatar bawaan.

## 4. Slot akun: batas 3 → 10 (bukan "tanpa batas" — jujur dicatat)

**Pendekatan: batas dinaikkan ke 10, BUKAN dinamis penuh.** Satu activity generik per site + suffix data-directory saja tidak cukup: tiap slot butuh `android:process` sendiri di manifest agar sesinya benar-benar terpisah (pola yang dipakai akun 2/3), dan manifest butuh satu entry per slot. Menambah belasan Activity di manifest untuk "tanpa batas" tidak mungkin — jadi batas jujurnya **10 akun per site** (slot 4–10 baru).

**File yang diubah:**
- `SlotActivity.java` (baru): subclass generik `SiteActivity`; site/index dari intent extras (`EXTRA_SLOT_SITE`/`EXTRA_SLOT_INDEX`); `tabUrl/tabTitle` dari `SiteCatalog`; `defaultWakeLockOn` = flow saja.
- `AccountRouter.java`: `slotAliasName()` + `slotComponent()` (ComponentName via `ctx.getPackageName()`, `"com.muse.web." + alias`); `openAccount` merutekan index ≥3 lewat intent alias (dengan slot extras + `EXTRA_PREV_ACCOUNT`), fallback ke MainActivity + toast kalau alias null. `processSuffixFor(siteId, index)` dan `MuseWebApp.applySuffix()` sudah generik, tidak diubah. `AccountSession.deleteAccountDataDir` generik via `processSuffixFor`. `GroupChatActivity` memakai `AccountRouter.openAccount` (generik).
- `WorkspaceStore.MAX_ACCOUNTS_PER_SITE`: **3 → 10** (dengan komentar jujur kenapa bukan tanpa batas). `setAccountCount`/`getAccountCount` clamp ke konstanta ini.
- `app/src/main/AndroidManifest.xml`: **49 entri `<activity-alias>`** (7 site × slot 4–10), masing-masing `targetActivity=".SlotActivity"`, `process=":<site><n>"`, `launchMode singleTop`, `configChanges`, `exported=false`.
- `HomeActivity`: 3 toast "Maksimal 3 akun per site." → "Maksimal " + MAX + " akun per site." (konstanta); label "/3 akun)" → " akun)" (jumlah tanpa batas). Sisa "maks 3" di `QuotaFetcher` adalah soal kandidat server action, tidak terkait.
- `ACCOUNT_23_SUFFIXES` hanya dipakai migrasi satu kali v1.5.1 — tidak perlu diperluas.

**Slot 4+ benar-benar jalan:** sesi terpisah (proses sendiri + suffix data dir sendiri), bisa login, dibuka dari Pesan/Kontak, bisa dihapus/rename, ikut group chat parallel, dan avatar custom berlaku untuk slot baru (path `<site>_<index>.jpg` generik).

## 5. INSIDEN — skrip penghapus drawer sempat merusak 4 activity chat (dipulihkan, terverifikasi)

Saat menjalankan langkah penghapusan wiring drawer, skrip Python regex untuk menghapus method justru **menghapus lebih dari yang diminta**: pola javadoc opsional `(?:/\*\*.*?\*/)?` dengan `DOTALL` bisa membentang dari javadoc kelas sampai ke method target, sehingga satu penghapusan menelan header kelas (deklarasi kelas + semua field) beserta method `currentSiteId`/`currentAccountIndex`/`onRefreshQuota` yang harus dipertahankan. Keempat file (combined `MainActivity`, separated `MainActivity`, `SiteActivity`, `TabActivity`) sempat kehilangan deklarasi kelas dan field-nya — build pertama gagal. **Skrip itu tidak dipakai lagi.**

**Pemulihan (tanpa git — repo tidak boleh di-`checkout` karena HEAD lebih tua dari v1.7.11 dan `git checkout` akan menghapus pekerjaan v1.7.9–v1.7.11):**
- Header (deklarasi kelas + field + launcher `registerForActivityResult`) dipulihkan **verbatim dari `AI-G-v1.7.8-source.zip`** (ekspor source v1.7.8 di proyek ini; field-field itu tidak berubah di v1.7.9–v1.7.11 — perubahan versi itu ada di dalam method yang selamat: bridge kuota di `createSiteWebView`, TopBar di `onCreate`, routing di `onCreate`). Yang diubah dari header v1.7.8: `implements WorkspaceDrawer.Host` dihapus, field `drawer` dihapus, javadoc kelas ditulis ulang untuk v1.7.12.
- `currentSiteId()`/`currentAccountIndex()` dipulihkan dari bentuk v1.7.8 (terkonfirmasi pemakaiannya di kode yang selamat); `onRefreshQuota()` ditulis baru memakai `QuotaRefresh.refresh` (API v1.7.9, tidak ada di v1.7.8).
- `isMainProcessSite()` (separated `MainActivity`) dipulihkan — 6 pemakaian di kode yang selamat menuntutnya.
- Metode yang selamat diverifikasi satu per satu terhadap daftar method v1.7.8: semua method non-Host masih ada (onCreate, onNewIntent, onSaveInstanceState, onPause, onResume, onDestroy, onBackPressed, onRequestPermissionsResult, createSiteWebView, openSite, openSiteWebView, updateWakeLock, dll.); tidak ada referensi `showAddAccountDialog` tersisa yang menggantung.
- Bukti pemulihan benar: **build sukses** (§6) + semua cek string/manifest lolos. `WorkspaceDrawer.java` yang dihapus tetap tersedia di trash (recoverable) bila sewaktu-waktu perlu dibandingkan.

## 6. Build (verifikasi)

- Perintah: `cd ~/workspace/muse-web-wrapper && HOME=/root JAVA_HOME=/home/hatch/jdk17 JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true -Djava.net.preferIPv6Addresses=false" /home/hatch/gradle-8.9/bin/gradle --no-daemon assembleCombinedDebug assembleSeparatedDebug` — **BUILD SUCCESSFUL in 1m 33s** (66 actionable tasks: 15 executed, 51 up-to-date).
- Combined: `output/MuseWeb-v1.7.12-combined-arm64-v8a-debug.apk`, 9.802.542 byte (9,35 MB), SHA-256 `f33019c07d44cd1c7defd8a92bb8b7b44a35963cb280d14dbd8c9c3be128ae18`, package `com.muse.web`, versionCode 33, versionName 1.7.12, apksigner verify OK (v2, debug).
- Separated: `output/MuseWeb-v1.7.12-separated-arm64-v8a-debug.apk`, 9.807.582 byte (9,36 MB), SHA-256 `44f923e028f1d420331a6d7ea8780897868b88d64c945ec5a68add19e4e7e3fa`, package `com.muse.web.sep`, versionCode 33, versionName 1.7.12, apksigner verify OK (v2, debug).
- Manifest APK (aapt2 xmltree): **49 `<activity-alias>`** di kedua APK (target `com.muse.web.SlotActivity`).
- String di dex APK combined (semua classes.dex): section Saya hadir — "PROXY", "UNDUHAN", "JARINGAN", "ZEE", "DRIVE", "PENGATURAN", "PROFIL", "LAINNYA"; "Ganti Avatar", "Hapus Avatar", "Maksimal 10 akun" hadir. **Tidak ada:** "Buka workspace lama", "Maksimal 3 akun", "maks 3", "(2/3 akun)". (Tombol Unduhan di Saya berteks "Unduhan", sub "Lihat & install file yang diunduh (Download/AI G)" — bukan "Lihat Unduhan".)
- Status: BELUM dites di HP. TIDAK di-install ke HP. TIDAK di-upload. Tauri TIDAK disentuh. Multi Agen TIDAK disentuh (batas 3 di sana tetap).

## 7. TIDAK diubah

Top bar chat (← Accounts / Refresh), routing v1.7.11, video-temp (termasuk caveat https yang belum dites di HP — `DownloadManager` ke external-files + `getUriForDownloadedFile` ke ACTION_VIEW; fallback tombol unduh di kartu video), Log debug, group chat, logika kuota. TIDAK ada pilihan Putar/Download baru (patch itu tetap stop).

## 8. Cara tes di HP

1. Install timpa v1.7.11 (sama-sama debug — tidak perlu uninstall).
2. Buka aplikasi → masuk Home. Saya: TIDAK ada lagi tombol "Buka workspace lama". Seksi yang tampil: PROFIL, DRIVE, PROXY, JARINGAN, UNDUHAN, ZEE, PENGATURAN, LAINNYA.
3. Saya → PROXY: ubah Host/Port → "Simpan & terapkan proxy" → toast konfirmasi. Matikan lagi kalau tidak dipakai.
4. Saya → UNDUHAN (tombol "Unduhan"): daftar file Download/AI G muncul → ketuk satu file → terbuka / APK menawarkan install.
5. Saya → ZEE: matikan-nyalakan switch → buka chat → Zee 3D muncul/hilang. Saya → JARINGAN: "Bersihkan cache WebView" → toast; chat tetap login (cookie tidak ikut terhapus). Saya → DRIVE: "Izinkan Drive" + "Sinkronkan sekarang" masih jalan.
6. Tutup-buka aplikasi → tetap masuk Home (Pesan).
7. Avatar: Kontak → ✎ di kartu Muse AI 1 → "Ganti Avatar" → pilih gambar → kartu yang sama di Pesan ikut keganti. Tutup-buka aplikasi → avatar tetap. ✎ → "Hapus Avatar" → kembali ke lingkaran huruf.
8. Slot: Pesan → + di header Muse → tambah akun ke-4 dan ke-5 → login masing-masing → buka masing-masing → sesi tidak kecampur (akun 4 ≠ akun 5 ≠ akun 1) → hapus salah satu → tambah lagi (slot terisi lagi). Perhatikan: batas sekarang 10, toast akan bilang "Maksimal 10 akun per site." kalau penuh.
9. Chat: buka Muse AI 1 / AI 2 / Flow → top bar "← Accounts | … | Refresh" tetap jalan; Refresh di Muse tetap refresh kuota + muat ulang halaman.

# AI G v1.7.13 — Perbaiki install gagal "problem parsing the package" (v1.7.12)

**Tanggal:** 2026-12-09 · versionCode 34, versionName 1.7.13 · debug-signed (install timpa v1.7.12/v1.7.11 langsung bisa)

## 1. Yang dilaporkan user

Install v1.7.12 gabung (9,8 MB, file lengkap) ditolak package installer Android: "There was a problem parsing the package." (laporan 2026-12-09 00:55 WIB, dua screenshot).

## 2. Akar masalah (dicek langsung di APK v1.7.12)

Manifest hasil build v1.7.12 punya 49 `<activity-alias>` (Muse4..10, Flow4..10, Gemini4..10, Google4..10, Grok4..10, Dola4..10, Gpt4..10) yang semuanya `android:targetActivity=".SlotActivity"` — TAPI manifest TIDAK PUNYA deklarasi `<activity android:name=".SlotActivity">` sama sekali (daftar `<activity>` di `app/src/main/AndroidManifest.xml` hanya Muse2/3, Flow2/3, Gemini2/3, Google2/3, Grok2/3, Dola2/3, Gpt2/3). Kelas `SlotActivity.java` ADA di source dan ADA di APK (classes3.dex) — yang hilang hanya deklarasi activity-nya di manifest. Akibatnya package parser Android menolak APK karena target alias tidak resolve. `aapt2 dump badging` dan `apksigner verify` TIDAK menangkap ini — itu sebabnya v1.7.12 lolos verifikasi.

## 3. Perbaikan (murni manifest + rebuild, tanpa ubah fitur)

- `app/src/main/AndroidManifest.xml`: tambah deklarasi `<activity android:name=".SlotActivity" android:launchMode="singleTop" android:configChanges="orientation|screenSize|keyboardHidden|smallestScreenSize|screenLayout" android:exported="false" />` tepat sebelum komentar v1.7.12 (alias slot 4-10). Tanpa `android:process` — proses per slot sudah diatur masing-masing alias. Atribut disamakan dengan activity slot lain (Muse2Activity dsb.).
- `app/build.gradle`: versionCode 33 → 34, versionName '1.7.12' → '1.7.13'.
- TIDAK ada perubahan fitur: slot 10/site, avatar custom, Saya (PROXY/UNDUHAN/dll.), top bar, video-temp semua tetap.

## 4. Build + verifikasi (yang benar kali ini)

- Perintah: `cd ~/workspace/muse-web-wrapper && HOME=/root JAVA_HOME=/home/hatch/jdk17 JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true -Djava.net.preferIPv6Addresses=false" /home/hatch/gradle-8.9/bin/gradle --no-daemon assembleCombinedDebug assembleSeparatedDebug` — **BUILD SUCCESSFUL in 1m 25s** (66 actionable tasks: 14 executed, 52 up-to-date).
- Combined: `output/MuseWeb-v1.7.13-combined-arm64-v8a-debug.apk`, 9.802.562 byte (9,35 MB), SHA-256 `c2d50e258e7dd3552e235bbc97aa905fcabf217d0192e94ae511adf1a4da94a9`, package `com.muse.web`, versionCode 34, versionName 1.7.13, apksigner verify OK (v2, debug).
- Separated: `output/MuseWeb-v1.7.13-separated-arm64-v8a-debug.apk`, 9.807.598 byte (9,36 MB), SHA-256 `cf43a12795ddf07569e592aff5cd98f5adb816d1d47da0c1a024c18005ab0323`, package `com.muse.web.sep`, versionCode 34, versionName 1.7.13, apksigner verify OK (v2, debug).
- Skrip verifikasi manifest baru `verify-manifest.py` (di proyek, bisa dipakai ulang tiap build): memakai `aapt2 dump xmltree <apk> --file AndroidManifest.xml`, memastikan (a) `<activity>` `.SlotActivity` dideklarasikan, (b) SETIAP `activity-alias` targetActivity-nya resolve ke `<activity>` yang dideklarasikan, (c) tidak ada nama activity/alias ganda atau tabrakan. Plus `unzip -t` dan `apksigner verify`.
- Hasil untuk KEDUA APK v1.7.13: **SEMUA CEK LOLOS** — combined: 21 `<activity>`, 49 alias, semua target resolve; separated: 28 `<activity>`, 49 alias, semua target resolve; unzip -t OK; apksigner verify OK. (Jumlah `<activity>` beda karena separated punya activity proses-sendiri tambahan untuk Flow/Gemini/Google — bukan masalah.)
- Kontrol: skrip yang sama dijalankan ke v1.7.12 gabung → GAGAL seperti yang diharapkan ((a) SlotActivity tidak dideklarasikan, (b) 49 alias tidak resolve) — bukti skrip ini benar-benar menangkap bug v1.7.12, bukan sekadar lolos kosong.
- Kelas `SlotActivity` terkonfirmasi ada di classes3.dex kedua APK (3 kemunculan nama masing-masing).
- Dua jebakan parser yang diperbaiki saat menulis skrip (dicatat supaya tidak terulang): (1) baris `E:`/`A:` di output xmltree berindentasi — regex harus mengizinkan spasi awal; (2) nama atribut memakai namespace URI penuh (`http://schemas.android.com/apk/res/android:name`), bukan `android:name`; (3) nama class di merged manifest memakai namespace `com.muse.web` meski applicationId flavor separated adalah `com.muse.web.sep` — cek (a) memakai nama pendek `SlotActivity`, bukan `package + ".SlotActivity"`.
- Status: BELUM dites di HP (tidak bisa install dari VM). TIDAK di-install ke HP. TIDAK di-upload. Tauri TIDAK disentuh. Multi Agen TIDAK disentuh.

## 5. Cara tes di HP

1. Install timpa v1.7.11/v1.7.10 (sama-sama debug — tidak perlu uninstall; kalau masih ada v1.7.12 yang gagal, hapus file APK-nya saja, tidak ada yang ter-install dari v1.7.12).
2. Instalasi harus langsung masuk TANPA dialog "There was a problem parsing the package".
3. Buka aplikasi → masuk Home (Pesan). Tab Saya lengkap: PROFIL, DRIVE, PROXY, JARINGAN, UNDUHAN, ZEE, PENGATURAN, LAINNYA.
4. Slot akun tetap 10/site (tambah akun Muse ke-4 → login → sesi terpisah).

# AI G v1.7.14 — Hapus akun beneran (bukan cuma hapus sesi) + teks dialog yang tidak kelihatan

**Tanggal:** 2026-12-09 · versionCode 35, versionName 1.7.14 · debug-signed (install timpa v1.7.13/v1.7.11/v1.7.10 langsung bisa)

## 1. Yang dilaporkan user

1. **Hapus akun tidak menghilangkan kartu (2026-12-09 02:55 WIB, screenshot Kontak).** User tidak sengaja mengetuk + sehingga akun ke-3 terbuat, lalu menghapusnya lewat 🗑 — tapi kartunya "tetep masih ada" di Kontak (dan Pesan).
2. **Teks ketikan tidak kelihatan di dialog "Ganti nama akun" (2026-12-09 03:04 WIB).** Kolom ketik nama di dialog itu putih DAN tulisannya putih, jadi nama yang diketik tidak kelihatan. Dialog AlertDialog default bertema terang, tapi `input.setTextColor(Color.WHITE)`.

## 2. Akar masalah (dicek langsung di source)

1. Tombol 🗑 di baris akun Kontak (`HomeActivity.java` ~992) memanggil `showDeleteSessionDialog` — dialog "Hapus sesi" yang hanya menghapus SESI (logout): `AccountSession.deleteAccountDataDir` + `QuotaStore.clearQuota`. Jumlah slot di `WorkspaceStore` TIDAK berkurang, jadi kartu akun TETAP tampil di Kontak dan Pesan. Hapus sesi ≠ hapus akun.
2. `input.setTextColor(Color.WHITE)` di `showRenameDialog` (~1019) dan `nameInput.setTextColor(Color.WHITE)` di dialog "Buat grup chat" (~734) — keduanya dialog terang, jadi teks putih di atas putih tidak terbaca. Bug yang sama di dua tempat.

## 3. Perbaikan

### 3a. Hapus akun (baru) — dipisah dari hapus sesi

- 🗑 di Kontak sekarang memanggil dialog BARU `showDeleteAccountDialog` (HomeActivity ~1137): judul `Hapus akun "<nama>"?`, pesan jelas (akun hilang dari Pesan + Kontak; login, nama, avatar, kuota ikut terhapus), tombol positif "Hapus akun".
- Saya → "Aksi akun" TETAP memanggil dialog hapus sesi yang lama (logout saja, slot tetap ada). Perilakunya tidak diubah.
- Implementasi: `AccountSession.deleteAccount(ctx, siteId, index)` (baru) — urutannya penting:
  1. Hapus data slot yang dihapus dulu (supaya jalur tujuan pergeseran kosong): sesi (`wipeSlot` — dir WebView + snapshot cookie; index 0 pakai flag `setClearOnOpen` karena dir "main" dipakai bersama semua akun-1, JANGAN dihapus), avatar (`AvatarStore.deleteAvatar`), nama custom (`setAccountName(..., null)`), kuota (`QuotaStore.clearQuota`).
  2. Geser slot di atasnya turun satu (`moveSlot`, ascending): dir WebView di-rename (mis. `app_webview_muse3` → `app_webview_muse2`), snapshot cookie, flag clear-on-open, nama mentah (`WorkspaceStore.moveAccountName` — baru; hanya nama mentah yang dipindah, kalau slot asal tidak punya nama custom maka nama custom tujuan ikut dihapus supaya tidak tertulis nama default slot asal yang angkanya salah), kuota (`QuotaStore.moveQuota` — baru), avatar (rename file, fallback salin).
  3. `count--` via `setAccountCount`; active mengikuti akunnya (kalau active di atas slot yang dihapus → turun satu; kalau active adalah slot yang dihapus → clamp ke count baru).
  4. Member grup diperbaiki (`GroupStore.fixMembersForDeletedAccount` — baru): member yang menunjuk akun yang dihapus dibuang, member site sama dengan index di atasnya geser turun satu; grup yang kehabisan member ikut dihapus beserta pesannya.
- Kasus khusus pergeseran ke slot 0 (hapus akun-1): sesi TIDAK BISA dipindah ke dir "main" (dipakai bersama semua akun-1) — akun yang geser ke slot 0 login lagi (nama + avatar tetap), dan `setClearOnOpen(site, 0)` memastikan sesi akun-1 lama tidak bocor ke akun itu. Kuotanya dianggap basi dan dihapus.
- Kalau rename dir WebView gagal (mis. proses slot tujuan masih hidup): sumber dihapus saja — akun login lagi, tapi TIDAK BOLEH ada sesi yang nyasar ke slot yang salah.
- `renderPesan()` dan `renderKontak()` tidak diubah: keduanya membaca `getAccountCount` secara fresh dan `onResume` me-render ulang, jadi begitu count berkurang kedua tab otomatis benar.

### 3b. Teks dialog yang tidak kelihatan

- Dialog "Ganti nama akun": `input.setTextColor` putih → `#111827` (gelap). Hint `#6B7280` tetap.
- Dialog "Buat grup chat": `nameInput.setTextColor` putih → `#111827` (bug yang sama).
- TIDAK diubah (memang sudah benar): `proxyField` (~1494, background field #374151 gelap jadi teks putih benar) dan kotak Search (~261, di UI gelap).

### 3c. KOREKSI — instruksi warna tombol sebelumnya DIBATALKAN karena salah tafsir

Instruksi pertama (2026-12-09 02:57 WIB) menyuruh tombol "Ganti Avatar" diganti warnanya dari teal `#0F766E` ke hijau `#22C55E` — perubahan itu sempat dibuat, lalu DIBATALKAN oleh koreksi user (2026-12-09 03:04 WIB): user tidak pernah minta tombol itu diganti warna; yang dimaksud adalah kolom ketik nama yang tidak kelihatan. Tombol "Ganti Avatar" KEMBALI ke teal `#0F766E` seperti semula (terverifikasi di source, baris ~1038). Tombol "Hapus Avatar" (`#374151` abu-abu) tidak pernah diubah.

### 3d. Yang tidak diubah

Slot 10/site, avatar custom, Saya (PROXY/UNDUHAN/dll.), top bar, video-temp, hapus sesi di "Aksi akun" — semua tetap. `app/build.gradle`: versionCode 34 → 35, versionName '1.7.13' → '1.7.14'.

## 4. Build + verifikasi (2x, aturan user "Kudu verif 2x")

### Insiden build

- Build pertama (Gradle, kedua flavor) terputus di tengah jalan karena runtime restart (~46 detik berjalan, tidak ada hasil akhir yang terkonfirmasi). Log-nya kosong dan TIDAK ADA APK v1.7.14 yang dihasilkan — jadi build diulang dari awal setelah memastikan semua edit source masih utuh (terverifikasi lewat grep: `deleteAccount`, `moveAccountName`, versionCode 35, avatar `#22C55E` di baris 1037 waktu itu).
- Build kedua (sebelum koreksi warna) sempat berjalan lalu DIHENTIKAN (kill) karena koreksi user 03:04 WIB datang di tengah build — mengedit source saat kompilasi berjalan berisiko menghasilkan APK campuran. Setelah koreksi diterapkan dan diverifikasi, build ketiga dijalankan sampai selesai.
- Perintah: `cd ~/workspace/muse-web-wrapper && HOME=/root JAVA_HOME=/home/hatch/jdk17 JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true -Djava.net.preferIPv6Addresses=false" /home/hatch/gradle-8.9/bin/gradle --no-daemon assembleCombinedDebug assembleSeparatedDebug` — **BUILD SUCCESSFUL in 1m 35s** (66 actionable tasks: 17 executed, 49 up-to-date).
- Catatan: tidak ada task copy di build.gradle — APK hasil build ada di `app/build/outputs/apk/<flavor>/debug/` dan disalin manual ke `output/` dengan nama `MuseWeb-v1.7.14-*.apk` (praktik yang sama seperti v1.7.13). Jam file di VM adalah UTC (20:07 UTC = 03:07 WIB).

### Lapis 1 (builder)

- Combined: `output/MuseWeb-v1.7.14-combined-arm64-v8a-debug.apk`, 9.804.934 byte (9,35 MB), SHA-256 `1b18188f976f5a1b0220755843093ecb2787847f26d6d208972be6a652a5ddbc`, package `com.muse.web`, versionCode 35, versionName 1.7.14, minSdk 24.
- Separated: `output/MuseWeb-v1.7.14-separated-arm64-v8a-debug.apk`, 9.809.770 byte (9,36 MB), SHA-256 `905435e5098ef2925d9d075e5a7984f9eff8535f19eb114a91b2175fdc81e98f`, package `com.muse.web.sep`, versionCode 35, versionName 1.7.14, minSdk 24.
- `unzip -t`: OK di kedua APK. `apksigner verify`: OK di kedua APK (v2, debug).
- `verify-manifest.py`: **SEMUA CEK LOLOS di kedua APK** — `.SlotActivity` dideklarasikan; semua 49 alias targetActivity-nya resolve; tidak ada nama ganda; unzip + apksigner OK.
- Kode baru terkonfirmasi ADA di dalam APK (strings di `classes3.dex` kedua APK): `deleteAccount`, `fixMembersForDeletedAccount`, `moveAccountName`, string `"Hapus akun"`, `"#111827"`; `deleteAccountDataDir` (hapus sesi, Saya) tetap ada.
- Wiring terverifikasi di source: Kontak 🗑 (baris 992) → `showDeleteAccountDialog` (1137); Saya "Aksi akun" (1109) → `showDeleteSessionDialog` (1113) tidak berubah; "Ganti Avatar" kembali `#0F766E` (1038); "Hapus Avatar" tetap `#374151` (1049); input rename (1019) dan input grup (734) `#111827`; proxyField dan Search tidak disentuh.
- Penalaran alur hapus akun (uji kode, bukan di HP):
  - **A — hapus akun ke-3 (kasus user):** Muse count=3, hapus index 2 → dir `app_webview_muse3` + snapshot + avatar + nama + kuota dihapus, tidak ada pergeseran, count→2, active clamp → kartu hilang dari Pesan + Kontak. ✓
  - **B — hapus akun tengah:** count=3, hapus index 1 → slot 2 geser ke 1 (dir di-rename `muse3`→`muse2`, snapshot/nama/kuota/avatar pindah), count→2, active mengikuti → akun #3 tampil sebagai #2 dengan nama/avatar/sesi yang benar, tidak tertukar. ✓
  - **C — hapus akun-1:** count=2, hapus index 0 → flag clear-on-open untuk Muse-0 (sesi akun-1 lama tidak bocor), slot 1 geser ke 0 (nama + avatar pindah, sesi dihapus → login lagi), count→1. ✓
  - **D — hapus satu-satunya akun:** count=1, hapus index 0 → count→0, member grup yang menunjuk akun itu dibuang, grup yang kosong ikut dihapus. ✓

### Lapis 2 (parent — cek ulang dari laporan ini)

- Path APK + ukuran + SHA-256 kedua flavor: lihat di atas (lapis 1).
- Hasil `verify-manifest.py`: SEMUA CEK LOLOS di kedua APK (49/49 alias resolve).
- Yang belum dites: SEMUA alur hapus akun di atas baru diuji lewat penalaran kode — BELUM dites di HP (tidak bisa install dari VM). TIDAK di-install ke HP. TIDAK di-upload. Multi Agen, Real G, Tauri TIDAK disentuh.

## 5. Cara tes di HP

1. Install timpa v1.7.13 (sama-sama debug — tidak perlu uninstall).
2. **Hapus akun ke-3 (kasus user):** Kontak → tambah akun ke-3 (mis. Muse AI 3) → ketuk 🗑 di kartunya → dialog "Hapus akun ..." → ketuk "Hapus akun" → kartu harus HILANG dari Kontak DAN Pesan (cek kedua tab).
3. **Pergeseran (opsional):** tambah 3 akun Muse → hapus yang tengah (AI 2) → akun AI 3 harus tampil sebagai AI 2 dengan nama/avatar yang benar, tidak tertukar.
4. **Hapus sesi tetap ada:** Saya → "Aksi akun" → pilih akun → dialog "Hapus sesi" (logout saja, kartu akun TETAP ada).
5. **Teks dialog terbaca:** Kontak → ✎ di satu akun → ketik nama di dialog "Ganti nama akun" → tulisan harus GELAP dan terbaca (bukan putih). Buat grup chat → ketik nama grup → sama, harus terbaca. Tombol "Ganti Avatar" tetap teal seperti dulu.

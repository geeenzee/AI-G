# AI G v1.7.7 — BELUM DIRILIS (build lokal, dites dulu)

**File:** `MuseWeb-v1.7.7-combined-arm64-v8a-debug.apk` — Android 7+ (minSdk 24), targetSdk 36
**Package:** `com.muse.web` — versionCode 28, versionName 1.7.7
**Install:** timpa v1.7.6, tanpa uninstall, tanpa login ulang.
**JANGAN release ke GitHub sebelum user coba dan ACC.**

> **Catatan build (penting, 2026-12-07):** build di VM ini sempat gagal total dengan "The first result from the daemon was empty" — penyebabnya: JVM client Gradle tidak punya `-Djava.net.preferIPv4Stack=true` (flag itu cuma sampai ke daemon lewat `org.gradle.jvmargs`), jadi client menyambung ke daemon lewat alamat IPv6-mapped `::ffff:127.0.0.1` yang tidak pernah sampai ke listener IPv4 daemon di sandbox ini. Build dengan `GRADLE_OPTS="-Djava.net.preferIPv4Stack=true -Djava.net.preferIPv6Addresses=false"` (dan `JAVA_HOME=/home/hatch/jdk17`, `~/gradle-8.9/bin/gradle`). Tanpa itu, build akan gagal berulang kali meski daemon-nya jalan normal. Jangan ubah versi Gradle / JDK untuk ini.

## Yang baru di v1.7.7 — video attachment Muse bisa dibuka

- Ketuk attachment video (MP4) di chat Muse langsung membuka video di pemutar video HP, bukan lagi di player WebView yang menampilkan "Video not found".
- Video tetap tersimpan juga di Download / AI G, jadi bisa dibuka lagi dari daftar UNDUHAN.
- Tombol share / download / "..." di kartu video tidak berubah — download tetap lewat jalur lama.
- Tidak ada perubahan pada proxy, Zee 3D, top bar, login, atau fitur lain.

## Tambahan di v1.7.7 (patch jaringan, 2026-12-07 21:01 WIB — tetap v1.7.7, tanpa naik versi)

- **Download tidak lagi diam lalu gagal telat:** saat download blob dimulai langsung muncul toast "Menyiapkan file…", ada watchdog 45 detik (gagal cepat dengan pesan jujur kalau macet) + watchdog 30 detik kalau data berhenti mengalir di tengah jalan, dan 1x coba ulang otomatis kalau koneksi putus. Pesan gagal sekarang menyebut penyebabnya ("kehabisan waktu", "berhenti di tengah jalan — koneksi putus", "ruang penyimpanan penuh", dst.), bukan cuma "Download gagal".
- **Download https biasa juga ada notif hasilnya:** selesai/gagal langsung di-toast (sebelumnya gagal cuma muncul di notifikasi sistem, bisa telat atau kelewat).
- **Drawer bagian JARINGAN (baru, di bawah PROXY):** status koneksi ("WiFi • internet OK • Proxy nonaktif"), tombol "Bersihkan cache & muat ulang" dan "Muat ulang paksa". Membersihkan cache TIDAK mengeluarkan akun (login tetap); proxy tidak diubah di sini (tetap OFF seperti yang user atur).
- Tidak ada perubahan pada login, Zee 3D, top bar, patch video di atas, atau fitur lain.

## Root cause patch jaringan (yang ditemukan dari kode)

- Download blob tidak punya timeout, progress, atau retry: `evaluateJavascript` itu async tanpa callback, dan toast "Mengunduh…" baru muncul di `FileReader.onload` — alias SETELAH seluruh file dibaca jadi base64. Dari ketuk sampai situ user tidak melihat apa-apa; kalau bacaannya macet (renderer sibuk, FileReader lambat, blob sudah di-revoke setelah jendela 5 menit shim), yang ada cuma diam lalu toast gagal yang telat. Itu persis gejala user ("notif failednya juga delay"). Toast Inggris "Failed to download file" di screenshot adalah toast halaman Muse sendiri, bukan app — app tidak bisa mengubahnya; yang diperbaiki di sisi app adalah gagal cepat + coba ulang + feedback langsung.
- Cache WebView tidak pernah dibersihkan di mana pun (`LOAD_DEFAULT` di semua host, Refresh = reload biasa yang pakai cache), jadi cache basi bisa bikin halaman lambat selamanya tanpa jalan keluar selain hapus data app (yang akan mengeluarkan akun).

## Cara tes tambahan (jaringan)

1. Buka drawer (☰) → JARINGAN: status harus menunjukkan "WiFi • internet OK • Proxy nonaktif" (atau "Data seluler • internet OK • Proxy nonaktif").
2. Ketuk "Bersihkan cache & muat ulang" — halaman harus muat ulang, dan login TIDAK boleh hilang.
3. Ketuk "Muat ulang paksa" — halaman harus muat ulang tanpa cache.
4. Download file besar (video ~11 MB): harus langsung muncul toast "Menyiapkan file…" lalu "Mengunduh …", dan selesai dengan toast "Selesai mengunduh …".
5. Kalau download gagal, toast gagalnya harus muncul cepat dengan alasan yang jelas, dan download dicoba ulang 1x otomatis ("Koneksi lambat — mencoba lagi…").

## Root cause (yang ditemukan)

- Muse menyajikan attachment chat sebagai `blob:` URL di dalam halaman. Player `<video>` di WebView tidak bisa me-resolve blob tersebut (balapan async antara load media dan `revokeObjectURL` di halaman — balapan yang sama sudah terbukti nyata di perbaikan download v1.6.4), sehingga player menampilkan "Video not found". Di Chrome desktop video yang sama bisa diputar.
- Perbaikan tidak menebak-nebak media stack WebView: tap pada video dibypass dari player halaman, blob yang sama dibaca lewat pipeline JS → bridge yang sudah terbukti untuk download, lalu file dibuka dengan `ACTION_VIEW` di pemutar sistem.

## Cara tes di HP

1. Install APK ini menimpa v1.7.6 (jangan uninstall).
2. Buka chat Muse, ketuk video `final-part2-vo-v2.mp4` (atau video lain yang sebelumnya "Video not found").
3. Harusnya muncul toast "Membuka ... di pemutar video..." lalu pemutar HP terbuka dan video jalan dengan suara.
4. Cek juga: tombol download di kartu video masih menyimpan file ke Download / AI G, dan video dari daftar UNDUHAN masih bisa dibuka.

## Keterbatasan yang diketahui

- Kalau yang diketuk adalah tombol play berupa `<button>` (bukan area video itu sendiri), tap mungkin tidak tertangkap — kalau masih "Video not found", pakai tombol download di kartu video, lalu buka dari UNDUHAN, dan laporkan.
- Kalau sumber video adalah URL mentah `sandbox://` yang tidak pernah di-resolve halaman, video tidak bisa dibuka langsung — pakai tombol download.
- Video dari site lain (Flow / Gemini / Google) tidak disentuh — patch ini hanya aktif di halaman muse.ai.

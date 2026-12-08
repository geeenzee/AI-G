package com.muse.web;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ActivityNotFoundException;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * AI G v1.3 — in-app download support, shared by both flavors
 * (src/main, so it is compiled into combined AND separated).
 *
 * Any download link tapped inside a WebView (file from a Muse chat,
 * PDF, video, APK, document, image, ...) is handed to the system
 * DownloadManager. The file is saved to the phone's public Downloads
 * folder, subfolder "AI G", keeping its original filename.
 *
 * Storage: no extra storage permission is needed. DownloadManager is
 * a system service that writes to public Downloads itself, on every
 * API level from minSdk 24 (Android 7) up — the app never writes the
 * file directly, so scoped-storage / WRITE_EXTERNAL_STORAGE rules do
 * not apply here.
 *
 * The site's own session cookies are forwarded (Cookie header) so a
 * download link that needs the user to be logged in (e.g. a file
 * sent in a Muse chat) still works. Honest limit: if the site itself
 * refuses the download (link expired, needs a fresh login, blocks
 * WebView downloads, or serves the file as an inline page instead of
 * an attachment), DownloadManager cannot fix that — the download
 * simply fails / never starts, and the user should long-press /
 * open the link in the Google tab instead.
 *
 * v1.6.1 — blob: downloads. Muse serves chat attachments as
 * blob: URLs, and DownloadManager cannot handle a blob: URI at all
 * ("Can not handle uri:: blob:..."). So a blob: URL is handled
 * inside the WebView instead: the DownloadListener fires
 * JavaScript in that same WebView (synchronously, before the page
 * can revoke the blob URL) which fetches the blob, reads it as a
 * data URL, and streams the base64 payload back in 512 KiB chunks
 * to a @JavascriptInterface bridge that writes the bytes to
 * Downloads / "AI G" (MediaStore on API 29+, direct file below
 * that). The http/https path below is unchanged.
 * Honest limits: the whole blob is held in the page as a base64
 * string while it is read, so very large files (tens/hundreds of
 * MB) can run out of WebView memory — APK-sized files (~4 MB)
 * work reliably; a huge video may fail with "Download gagal".
 * Blob downloads show toasts, not a DownloadManager notification
 * (the file is written by the app, not by DownloadManager).
 *
 * v1.6.4 — why v1.6.1's blob fix failed on the real phone (user
 * test 2026-12-04 20:07 WIB, AI G v1.6.2: tapping Download on the
 * v1.6.3 APK attachment gave "Download gagal: Failed to fetch").
 * Root cause, found by reading this code + the hosts: the v1.6.1
 * comment "synchronously, before the page can revoke the blob
 * URL" is WRONG. WebView.evaluateJavascript() is ASYNCHRONOUS —
 * it only queues a task on the renderer. The standard blob-download
 * snippet a page uses is createObjectURL → a.click() →
 * URL.revokeObjectURL(url) synchronously in the SAME JS task, so
 * the blob is already revoked by the time our queued fetch() runs —
 * and fetch() of a revoked blob URL throws TypeError "Failed to
 * fetch". (Real browsers are unaffected because the browser reads
 * the blob at navigation time, before the revoke.) There is no
 * onCreateWindow in any host, so Muse's attachment preview is an
 * in-page overlay in the SAME WebView/document — the blob is in
 * the right document, it is just already gone when we fetch it.
 * Fix, layered: (1) a tiny JS shim installed on every page load
 * (onPageFinished — see onPageFinished() below, called from all
 * four hosts) wraps URL.createObjectURL to keep the Blob object
 * in window.__aigBlobs[url] and DEFERS URL.revokeObjectURL by 5
 * minutes, so the blob survives until the DownloadListener's read;
 * (2) the blob reader now reads the kept Blob directly via
 * FileReader (no fetch at all) when the registry has it, falling
 * back to fetch(blobUrl); (3) if both fail, it looks for a direct
 * https <a download> link with the same filename and hands it to
 * DownloadManager with the session cookies instead; (4) the final
 * failure toast is Indonesian and points the user to Chrome.
 * The shim only delays revokes (5 min, then the real revoke runs
 * and the registry entry is dropped), so the page cannot leak
 * blobs through it.
 *
 * v1.6.8 — why APKs were saved as UUID.bin (user test 2026-12-04
 * 22:03 WIB, AI G v1.6.7: the Unduhan list showed six .bin files
 * of ~3,9 MB — the AI G APKs the user had downloaded — and
 * tapping one opened the generic "Open with" chooser, not the
 * installer). Root cause, found by reading this code: for a blob:
 * URL the DownloadListener gets no content-disposition and the
 * MIME type is application/octet-stream, so
 * URLUtil.guessFileName() falls back to a random UUID stem and
 * MimeTypeMap maps octet-stream to ".bin". The page-side JS that
 * was supposed to replace it with the anchor's download attribute
 * never matched Muse's download button (the attachment preview's
 * button is evidently not an <a download href="blob:...">).
 * Fix, layered: (1) the JS now tries harder for the real name —
 * the owning anchor, the visible filename text of the attachment
 * card/preview dialog (e.g. "MuseWeb-v1.6.7-combined-arm64-v8a-
 * debug.apk"), and any <a download> with a known-extension name;
 * (2) readBlob passes the Blob's own type (blob.type) instead of
 * the listener's octet-stream, so a correctly-typed blob gets the
 * right extension from sanitizeFileName; (3) sanitizeFileName no
 * longer appends ".bin" for octet-stream — an unknown file stays
 * extension-less until the sniff; (4) when a blob download
 * finishes, the written file is content-sniffed (FileSniffer) and
 * renamed to its real extension (UUID stem kept, e.g.
 * "20d437c1-....apk"). The "Mengunduh ..." toast moved from
 * startBlobDownload (where the name is still the guessed UUID.bin)
 * into the bridge start(), which toasts the resolved name.
 */
public final class DownloadHelper {

    private DownloadHelper() {}

    /** Attach a DownloadListener to a WebView. Call once per WebView. */
    public static void attach(final Context context, final WebView webView) {
        webView.addJavascriptInterface(new BlobBridge(context, webView), "AiGBlobDownload");
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            if (url != null && url.startsWith("blob:")) {
                startBlobDownload(context, webView, url, contentDisposition, mimeType);
                return;
            }
            try {
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
                if (fileName == null || fileName.isEmpty()) {
                    fileName = "download";
                }
                // Keep the filename safe for the filesystem.
                fileName = fileName.replaceAll("[\\\\/:*?\"<>|]", "_");

                DownloadManager.Request request =
                        new DownloadManager.Request(Uri.parse(url));
                request.setTitle(fileName);
                request.setDescription("AI G — mengunduh...");
                request.setMimeType(mimeType);
                request.setAllowedNetworkTypes(
                        DownloadManager.Request.NETWORK_WIFI
                                | DownloadManager.Request.NETWORK_MOBILE);
                request.setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.allowScanningByMediaScanner();
                // Forward the WebView session so logged-in downloads work.
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null && !cookie.isEmpty()) {
                    request.addRequestHeader("Cookie", cookie);
                }
                if (userAgent != null && !userAgent.isEmpty()) {
                    request.addRequestHeader("User-Agent", userAgent);
                }
                // Public Downloads folder, subfolder "AI G".
                request.setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS, "AI G/" + fileName);

                DownloadManager dm = (DownloadManager)
                        context.getSystemService(Context.DOWNLOAD_SERVICE);
                if (dm == null) {
                    Toast.makeText(context, "Download tidak tersedia di HP ini.",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                final long downloadId = dm.enqueue(request);
                Toast.makeText(context,
                        "Mengunduh " + fileName + " ke Download/AI G",
                        Toast.LENGTH_LONG).show();
                // v1.7.7 (network patch): DownloadManager gives no
                // callback of its own — without this, a failed https
                // download only surfaces in the system notification,
                // which can arrive late or be missed entirely.
                watchDownloadCompletion(context, dm, downloadId, fileName);
            } catch (Exception e) {
                Toast.makeText(context,
                        "Download gagal dimulai: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    // ------------------------------------------------------------------
    // v1.7.10 — video sementara (tontonan, bukan download).
    //
    // Masalah (user 2026-12-08 23:45 WIB): pencet video di chat Muse
    // selalu menyimpan salinan PERMANEN ke Download/AI G — baik blob
    // (ditulis manual lewat MediaStore) maupun https (DownloadManager
    // setDestinationInExternalPublicDir) — dan numpuk sampai memori
    // HP penuh. Batal pilih pemutar pun filenya tetap kesimpan.
    // Perbaikan: video yang dibuka buat ditonton (openAfter=true)
    // ditulis ke folder sementara privat aplikasi, bukan Download
    // publik; dibersihkan otomatis (24 jam / 500 MB). Download yang
    // disengaja (tombol download di kartu video, download file biasa,
    // openAfter=false) TETAP ke Download/AI G — tidak diubah.
    // File lama yang sudah telanjur ada di Download/AI G TIDAK
    // dihapus otomatis (tidak bisa dibedakan mana yang dulu dibuka
    // buat nonton vs yang sengaja diunduh) — user hapus manual.
    // Bukan patch Putar/Download (patch itu kena stop 2026-12-08
    // ~00:03 WIB): tidak ada pilihan baru, alur tetap sama —
    // pencet video → disiapkan → dibuka di pemutar.
    // ------------------------------------------------------------------
    /** Subfolder video sementara, dipakai di cache maupun external files. */
    private static final String TEMP_VIDEO_DIR = "video-temp";
    /** Video temp lebih tua dari ini dihapus saat aplikasi dibuka. */
    private static final long TEMP_MAX_AGE_MS = 24L * 60 * 60 * 1000;
    /** Total ukuran video temp di satu folder; kalau lewat, yang terlama dihapus. */
    private static final long TEMP_MAX_TOTAL_BYTES = 500L * 1024 * 1024;

    /** Folder video-temp di external cache (fallback: cache internal). */
    private static File getTempVideoDir(Context context) {
        File base = context.getExternalCacheDir();
        if (base == null) {
            base = context.getCacheDir();
        }
        if (base == null) {
            return null;
        }
        File dir = new File(base, TEMP_VIDEO_DIR);
        if (!dir.mkdirs() && !dir.isDirectory()) {
            return null;
        }
        return dir;
    }

    /** Nama unik di folder temp supaya dua video bernama sama tidak saling timpa. */
    private static File uniqueTempFile(File dir, String fileName) {
        File f = new File(dir, fileName);
        if (!f.exists()) {
            return f;
        }
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        for (int i = 1; i < 100; i++) {
            f = new File(dir, stem + "-" + i + ext);
            if (!f.exists()) {
                return f;
            }
        }
        return new File(dir, stem + "-" + System.currentTimeMillis() + ext);
    }

    /**
     * Hapus video sementara yang sudah tua / kelebihan kuota.
     * Dipanggil setiap kali aplikasi dibuka (HomeActivity.onCreate),
     * jalan di thread latar supaya tidak menahan UI. Hanya menyentuh
     * ketiga folder video-temp — TIDAK PERNAH Download/AI G.
     * Aturan: (1) hapus file yang lebih tua dari 24 jam; (2) kalau
     * total sisa di satu folder masih > 500 MB, hapus yang terlama
     * dulu sampai <= 500 MB. 24 jam itu sengaja longgar: pemutar
     * eksternal masih bisa membaca file yang sedang diputar.
     */
    public static void cleanupTempVideos(final Context context) {
        new Thread(() -> {
            try {
                Context appCtx = context.getApplicationContext();
                java.util.List<File> dirs = new java.util.ArrayList<>();
                File extCache = appCtx.getExternalCacheDir();
                if (extCache != null) {
                    dirs.add(new File(extCache, TEMP_VIDEO_DIR));
                }
                File intCache = appCtx.getCacheDir();
                if (intCache != null) {
                    dirs.add(new File(intCache, TEMP_VIDEO_DIR));
                }
                File extFiles = appCtx.getExternalFilesDir(
                        Environment.DIRECTORY_MOVIES);
                if (extFiles != null) {
                    dirs.add(new File(extFiles, TEMP_VIDEO_DIR));
                }
                long now = System.currentTimeMillis();
                for (File dir : dirs) {
                    cleanupOneTempDir(dir, now);
                }
            } catch (Exception ignored) {
            }
        }).start();
    }

    private static void cleanupOneTempDir(File dir, long now) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        long total = 0;
        java.util.List<File> keep = new java.util.ArrayList<>();
        for (File f : files) {
            if (!f.isFile()) {
                continue;
            }
            if (now - f.lastModified() > TEMP_MAX_AGE_MS) {
                f.delete();
            } else {
                keep.add(f);
                total += f.length();
            }
        }
        if (total > TEMP_MAX_TOTAL_BYTES) {
            keep.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (File f : keep) {
                if (total <= TEMP_MAX_TOTAL_BYTES) {
                    break;
                }
                long len = f.length();
                if (f.delete()) {
                    total -= len;
                }
            }
        }
    }

    /**
     * v1.7.7 (network patch) — one-shot completion watcher for a
     * DownloadManager download: toasts the result promptly, with the
     * failure reason in Indonesian, instead of leaving the user to
     * discover a failure from the system notification (late or
     * never). Success toasts too, so a completed download is never
     * silent either.
     */
    private static void watchDownloadCompletion(final Context context,
                                                final DownloadManager dm,
                                                final long downloadId,
                                                final String fileName) {
        final Context appCtx = context.getApplicationContext();
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                long id = intent.getLongExtra(
                        DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id != downloadId) {
                    return;
                }
                try {
                    appCtx.unregisterReceiver(this);
                } catch (Exception ignored) {
                }
                String msg = null;
                Cursor c = null;
                try {
                    c = dm.query(new DownloadManager.Query()
                            .setFilterById(downloadId));
                    if (c != null && c.moveToFirst()) {
                        int status = c.getInt(c.getColumnIndexOrThrow(
                                DownloadManager.COLUMN_STATUS));
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            msg = "Selesai mengunduh " + fileName
                                    + " — tersimpan di Download/AI G";
                        } else if (status == DownloadManager.STATUS_FAILED) {
                            int reason = c.getInt(c.getColumnIndexOrThrow(
                                    DownloadManager.COLUMN_REASON));
                            msg = "Download gagal (" + fileName + "): "
                                    + dmFailReason(reason);
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (c != null) {
                        c.close();
                    }
                }
                if (msg != null) {
                    Toast.makeText(appCtx, msg, Toast.LENGTH_LONG).show();
                }
            }
        };
        IntentFilter filter = new IntentFilter(
                DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver, filter,
                        Context.RECEIVER_NOT_EXPORTED);
            } else {
                appCtx.registerReceiver(receiver, filter);
            }
        } catch (Exception ignored) {
            // No watcher — the system notification is the fallback.
        }
    }

    /** Indonesian text for a DownloadManager failure reason. */
    private static String dmFailReason(int reason) {
        switch (reason) {
            case DownloadManager.ERROR_INSUFFICIENT_SPACE:
                return "ruang penyimpanan HP penuh";
            case DownloadManager.ERROR_HTTP_DATA_ERROR:
            case DownloadManager.ERROR_UNHANDLED_HTTP_CODE:
                return "server menolak / tautan kedaluwarsa — coba lagi atau buka lewat Chrome";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS:
                return "terlalu banyak pengalihan";
            case DownloadManager.ERROR_FILE_ERROR:
                return "gagal menyimpan file";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND:
                return "penyimpanan tidak ditemukan";
            case DownloadManager.ERROR_CANNOT_RESUME:
                return "unduhan terputus dan tidak bisa dilanjutkan";
            default:
                return "koneksi putus atau tidak diketahui — coba lagi";
        }
    }

    // ------------------------------------------------------------------
    // blob: downloads (v1.6.1, reworked v1.6.4)
    // ------------------------------------------------------------------

    /**
     * v1.6.4 — blob-keeper shim. Installed on EVERY page load (hosts
     * call onPageFinished() from their WebViewClient.onPageFinished;
     * SPAs like Muse create blobs only after user interaction, so a
     * page-load install is always early enough). It is idempotent
     * (window.__aigBlobHook guard) and only wraps two URL functions:
     * createObjectURL keeps the Blob object in window.__aigBlobs so
     * the download reader can use the object itself instead of
     * re-fetching a URL that may already be revoked; revokeObjectURL
     * is DEFERRED 5 minutes (the real revoke still runs, and the
     * registry entry is dropped then) because the DownloadListener's
     * evaluateJavascript is queued async and a synchronous revoke in
     * the page's click handler would otherwise delete the blob
     * first — that race is exactly the "Failed to fetch" of v1.6.2.
     * Media playback etc. is unaffected: blobs only live longer.
     */
    private static final String BLOB_HOOK_JS =
            "(function(){"
            + "if(window.__aigBlobHook)return;window.__aigBlobHook=true;"
            + "window.__aigBlobs={};"
            + "try{"
            + "var _create=URL.createObjectURL.bind(URL);"
            + "URL.createObjectURL=function(blob){"
            + "var url=_create(blob);"
            + "try{window.__aigBlobs[url]=blob;}catch(e){}"
            + "return url;};"
            + "var _revoke=URL.revokeObjectURL.bind(URL);"
            + "URL.revokeObjectURL=function(url){"
            + "setTimeout(function(){"
            + "try{_revoke(url);}catch(e){}"
            + "try{delete window.__aigBlobs[url];}catch(e){}"
            + "},300000);};"
            + "}catch(e){}"
            + "})();";

    /** Install the blob-keeper shim in a page. Call from WebViewClient.onPageFinished. */
    public static void onPageFinished(WebView webView) {
        if (webView == null) {
            return;
        }
        try {
            webView.evaluateJavascript(BLOB_HOOK_JS, null);
        } catch (Exception ignored) {
        }
        try {
            webView.evaluateJavascript(VIDEO_TAP_JS, null);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------
    // v1.7.7 — video attachments: tap to open in the phone's player
    // ------------------------------------------------------------------
    //
    // Why this exists (user test 2026-12-07 20:43 WIB, AI G v1.7.6):
    // tapping a video attachment in a Muse chat shows the page's own
    // player with "Video not found" and a grey play button — the same
    // video plays fine in desktop Chrome. Muse serves chat attachments
    // as blob: URLs (see the v1.6.1/1.6.4 notes above), and the
    // WebView's media pipeline cannot resolve that blob: video source
    // — the page creates the object URL and the <video> element's
    // async load loses the race against the page's revoke, exactly
    // the race the blob-keeper shim already proved real for downloads.
    // The exact URL scheme is page-internal and not observable from
    // native code, so instead of guessing at the media stack this
    // bypasses the broken in-page player entirely: a tap on a video
    // on a Muse page reads the SAME blob through the proven
    // JS -> bridge pipeline (the blob-keeper registry keeps the Blob
    // object alive) and opens the finished file in the phone's own
    // video player. The chat page itself is untouched — no DOM is
    // rewritten, no video element is replaced.
    //
    // Scope, deliberately narrow:
    //  - only on muse.ai pages (other sites' videos are untouched);
    //  - only taps whose target IS a <video> element or a plain
    //    (non-button, non-link) element inside a container holding a
    //    <video> — the card's share / download / "..." buttons keep
    //    working exactly as before (the download button still goes
    //    through the normal DownloadListener path);
    //  - if no playable source can be found for the tapped video,
    //    nothing is intercepted and the page handles the tap as before.
    private static final String VIDEO_TAP_JS =
            "(function(){"
            + "if(window.__aigVideoTap)return;window.__aigVideoTap=true;"
            + "if(location.hostname.indexOf('muse.ai')<0)return;"
            // Remember a failed video's source: the error event fires
            // in the capture phase, before the player shows
            // "Video not found", and currentSrc may be cleared later.
            + "document.addEventListener('error',function(e){"
            + "var t=e.target;"
            + "if(t&&t.tagName==='VIDEO'){try{"
            + "if(t.currentSrc)t.setAttribute('data-aig-src',t.currentSrc);"
            + "}catch(err){}}"
            + "},true);"
            + "function fileNameOf(card){"
            + "try{var as=(card||document).querySelectorAll('a[download]');"
            + "for(var i=0;i<as.length;i++){var d=as[i].getAttribute('download')||'';"
            + "if(/\\.mp4$/i.test(d))return d;}}catch(e){}"
            + "try{var re=/[\\w\\-.]+\\.mp4\\b/gi;"
            + "var txt=((card||document.body).innerText||'');"
            + "var m=txt.match(re);"
            + "if(m&&m.length)return m[m.length-1].trim();}catch(e){}"
            + "return 'video.mp4';}"
            + "function srcOf(video,card){"
            + "try{var s=video.getAttribute('data-aig-src');if(s)return s;}catch(e){}"
            + "try{if(video.currentSrc)return video.currentSrc;}catch(e){}"
            + "try{var so=video.querySelector('source');if(so&&so.src)return so.src;}catch(e){}"
            + "try{var a=(card||document).querySelector('a[download]');"
            + "if(a&&a.href)return a.href;}catch(e){}"
            + "return '';}"
            + "document.addEventListener('click',function(e){"
            + "var t=e.target;if(!t||!t.closest)return;"
            // Buttons and links keep their own behaviour (share,
            // download, "..." menu on the attachment card).
            + "if(t.closest('button,a,input,select,textarea'))return;"
            + "var v=t.closest('video');"
            + "if(!v){var p=t;"
            + "for(var i=0;i<3&&p;i++){p=p.parentElement;"
            + "if(p&&p.querySelector){var f=p.querySelector('video');"
            + "if(f){v=f;break;}}}}"
            + "if(!v)return;"
            + "var card=v.parentElement;"
            + "var src=srcOf(v,card);if(!src)return;"
            + "e.preventDefault();e.stopPropagation();"
            + "try{window.AiGBlobDownload.openVideo(src,fileNameOf(card));}catch(err){}"
            + "},true);"
            + "})();";

    /** Base64 chars per bridge call. Must stay a multiple of 4. */
    private static final int BLOB_CHUNK_CHARS = 512 * 1024;

    private static void startBlobDownload(Context context, WebView webView,
                                          String blobUrl, String contentDisposition,
                                          String mimeType) {
        String fileName = URLUtil.guessFileName(blobUrl, contentDisposition, mimeType);
        if (fileName == null || fileName.isEmpty()) {
            fileName = "download";
        }
        fileName = sanitizeFileName(fileName, mimeType);
        runBlobReader(context, webView, blobUrl, fileName, mimeType, false);
    }

    /**
     * v1.7.7 — open a tapped video attachment in the phone's player.
     * Same blob-reader pipeline as a download, but the finished file
     * is opened with ACTION_VIEW instead of only being saved.
     * Called from the BlobBridge (openVideo) with the blob: URL the
     * page's own <video> element points at.
     */
    private static void startBlobOpenVideo(Context context, WebView webView,
                                           String blobUrl, String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            fileName = "video.mp4";
        }
        fileName = sanitizeFileName(fileName, "video/mp4");
        if (fileName.indexOf('.') < 0) {
            fileName = fileName + ".mp4";
        }
        runBlobReader(context, webView, blobUrl, fileName, "video/mp4", true);
    }

    /** Shared blob reader: download (openAfter=false) or download-and-open (true). */
    private static void runBlobReader(Context context, WebView webView,
                                      String blobUrl, String fileName,
                                      String mimeType, boolean openAfter) {
        try {
            final String id = UUID.randomUUID().toString();
            final String startFn = openAfter ? "startOpen" : "start";
            // JSONObject.quote() gives a safely-escaped JS string literal.
            // v1.6.4 reader order — registry first, fetch second, direct
            // https link third (see class javadoc for why fetch alone
            // loses the race against a synchronous revokeObjectURL):
            //  1. window.__aigBlobs[blobUrl] (kept by the page-load shim)
            //     -> read that Blob object directly, no fetch at all.
            //  2. fetch(blobUrl) -> blob -> read (old v1.6.1 path).
            //  3. a direct https <a download> with the same filename ->
            //     bridge directUrl() -> DownloadManager with cookies.
            //  4. otherwise error() with an Indonesian message that
            //     points the user to Chrome.
            String js = "(function(){"
                    + "var id=" + JSONObject.quote(id) + ";"
                    + "var blobUrl=" + JSONObject.quote(blobUrl) + ";"
                    + "var fileName=" + JSONObject.quote(fileName) + ";"
                    + "var mime=" + JSONObject.quote(mimeType == null ? "" : mimeType) + ";"
                    // v1.6.8 — find the attachment's REAL filename. The
                    // page's own <a download="real-name"> for this blob
                    // URL is the first try (the DownloadListener never
                    // sees it for blob: URLs), but Muse's preview button
                    // evidently is not such an anchor, so also scan the
                    // visible filename text of the attachment card /
                    // preview dialog (e.g. "MuseWeb-v1.6.7-combined-
                    // arm64-v8a-debug.apk"), and finally any <a download>
                    // with a known-extension name (last in the document
                    // = the most recently opened preview). Returns null
                    // when nothing is found — the bridge then keeps the
                    // UUID stem and the finish-time sniff fixes the
                    // extension (see BlobBridge.finish()).
                    + "function findRealName(){"
                    + "try{var as=document.querySelectorAll('a[download]');"
                    + "for(var i=0;i<as.length;i++){"
                    + "if(as[i].href===blobUrl&&as[i].getAttribute('download'))"
                    + "return as[i].getAttribute('download');}}catch(e){}"
                    + "try{var re=/[\\w\\-.]+\\.(apk|pdf|jpe?g|png|webp|gif|mp4|mov|zip|docx?|xlsx?|pptx?|txt|mp3|glb)\\b/gi;"
                    + "var dlg=document.querySelector('[role=\"dialog\"]');"
                    + "var txt=((dlg||document.body).innerText||'');"
                    + "var m=txt.match(re);"
                    + "if(m&&m.length)return m[m.length-1].trim();}catch(e){}"
                    + "try{var as2=document.querySelectorAll('a[download]');"
                    + "for(var j=as2.length-1;j>=0;j--){"
                    + "var d=as2[j].getAttribute('download')||'';"
                    + "if(/\\.(apk|pdf|jpe?g|png|webp|gif|mp4|mov|zip|docx?|xlsx?|pptx?|txt|mp3|glb)$/i.test(d))return d;}}catch(e){}"
                    + "return null;}"
                    + "try{var rn=findRealName();if(rn)fileName=rn;}catch(e){}"
                    // v1.7.7 (network patch): tell the bridge the read
                    // has STARTED, right now — before FileReader does
                    // its (slow, silent) work. Without this the user
                    // sees nothing from tap until the whole file has
                    // been read as base64, and a stalled read looks
                    // exactly like a dead tap until the late failure
                    // toast. started() toasts immediately and arms
                    // the watchdog (see BlobBridge).
                    + "try{window.AiGBlobDownload.started(id,blobUrl,fileName,mime," + openAfter + ");}catch(e){}"
                    + "function readBlob(blob){"
                    + "var reader=new FileReader();"
                    // v1.7.7 (network patch): FileReader progress
                    // proves the read is alive — each tick resets the
                    // watchdog, so a slow-but-working read is never
                    // killed. Throttled to ~1 call/second.
                    + "var lastProg=0;"
                    + "reader.onprogress=function(ev){"
                    + "try{var now=Date.now();if(now-lastProg>1000){lastProg=now;"
                    + "window.AiGBlobDownload.progress(id);}}catch(e){}};"
                    + "reader.onload=function(){"
                    + "var b64=String(reader.result).split(',')[1]||'';"
                    + "var CH=" + BLOB_CHUNK_CHARS + ";"
                    + "var total=Math.ceil(b64.length/CH);"
                    // v1.6.8: the Blob's own type beats the listener's
                    // octet-stream — a correctly typed blob (e.g. an APK
                    // served as application/vnd.android.package-archive)
                    // gets the right extension from sanitizeFileName.
                    + "var mt=(blob&&blob.type)?blob.type:mime;"
                    + "window.AiGBlobDownload." + startFn + "(id,fileName,mt,total);"
                    + "for(var i=0;i<total;i++){"
                    + "window.AiGBlobDownload.chunk(id,i,b64.substring(i*CH,(i+1)*CH));}"
                    + "window.AiGBlobDownload.finish(id);};"
                    + "reader.onerror=function(){"
                    + "window.AiGBlobDownload.error(id,'FileReader gagal membaca file');};"
                    + "reader.readAsDataURL(blob);}"
                    + "function tryDirect(){"
                    + "try{var as=document.querySelectorAll('a[download]');"
                    + "for(var i=0;i<as.length;i++){"
                    + "var h=as[i].href||'';var d=as[i].getAttribute('download')||'';"
                    + "if(h.indexOf('http')===0&&(d===fileName||h.indexOf(fileName)>=0)){"
                    + "window.AiGBlobDownload.directUrl(id,h,fileName);return true;}}}"
                    + "catch(e){}return false;}"
                    + "function fail(){"
                    + "if(!tryDirect()){"
                    + "window.AiGBlobDownload.error(id,"
                    + "'File tidak bisa diambil dari halaman — mungkin sudah kedaluwarsa. Coba ketuk lagi, atau download lewat Chrome');}}"
                    + "try{var kept=(window.__aigBlobs&&window.__aigBlobs[blobUrl])||null;"
                    + "if(kept){readBlob(kept);return;}}catch(e){}"
                    + "fetch(blobUrl).then(function(r){"
                    + "if(!r.ok)throw new Error('HTTP '+r.status);return r.blob();})"
                    + ".then(function(blob){readBlob(blob);})"
                    + ".catch(function(e){fail();});"
                    + "})();";
            webView.evaluateJavascript(js, null);
            // No toast here on purpose (v1.6.8): the Java-side fileName
            // above is usually the guessed "UUID.bin" name. The bridge
            // toasts "Mengunduh <real name>" from start() once the page
            // has resolved the real filename; errors toast from
            // error()/directUrl().
        } catch (Exception e) {
            Toast.makeText(context,
                    "Download gagal dimulai: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private static String sanitizeFileName(String fileName, String mimeType) {
        fileName = fileName.replaceAll("[\\\\/:*?\"<>|]", "_");
        // A blob: URL has no filename, so guessFileName often returns
        // bare "download" — give it the right extension from the MIME
        // type (e.g. APK -> .apk) instead of saving it extension-less.
        // v1.6.8: but NOT for application/octet-stream — its mapped
        // extension is ".bin", which is exactly the misnaming that hid
        // APKs from the installer. An unknown file stays extension-less
        // here; the finish-time content sniff adds the real one.
        if (fileName.indexOf('.') < 0 && mimeType != null && !mimeType.isEmpty()
                && !"application/octet-stream".equalsIgnoreCase(mimeType)) {
            String ext = MimeTypeMap.getSingleton()
                    .getExtensionFromMimeType(mimeType);
            if (ext != null && !ext.isEmpty()) {
                fileName = fileName + "." + ext;
            }
        }
        return fileName;
    }

    /** One in-progress blob download. Written incrementally, chunk by chunk. */
    private static final class BlobSession {
        String fileName; // v1.6.8: may be corrected by the finish-time sniff
        final Uri mediaStoreUri; // API 29+ only, null below API 29
        File file; // below API 29 only, null on API 29+
        String mimeType;
        final OutputStream out;
        int receivedChunks;
        final boolean openAfter; // v1.7.7: open in the system player when done

        BlobSession(String fileName, String mimeType, Uri mediaStoreUri, File file,
                    OutputStream out, boolean openAfter) {
            this.fileName = fileName;
            this.mimeType = mimeType;
            this.mediaStoreUri = mediaStoreUri;
            this.file = file;
            this.out = out;
            this.openAfter = openAfter;
        }
    }

    private static final class BlobBridge {
        private final Context appContext;
        private final Handler mainHandler = new Handler(Looper.getMainLooper());
        private final Map<String, BlobSession> sessions = new HashMap<>();
        // v1.7.7: the WebView this bridge belongs to, for re-running
        // the blob reader when a video is tapped. Weak so the bridge
        // can never keep a destroyed WebView alive.
        private final java.lang.ref.WeakReference<WebView> webViewRef;

        BlobBridge(Context context, WebView webView) {
            this.appContext = context.getApplicationContext();
            this.webViewRef = new java.lang.ref.WeakReference<>(webView);
        }

        // --------------------------------------------------------------
        // v1.7.7 (network patch) — watchdog + retry for blob downloads.
        //
        // Why (user test 2026-12-07 21:01 WIB): downloads sometimes
        // fail and the failure toast arrives LATE. Root cause, read
        // from this file: the blob reader has no timeout and no
        // progress at all. evaluateJavascript() is async with no
        // callback, and start() only fires inside FileReader.onload —
        // i.e. AFTER the whole blob has been read into memory as a
        // base64 string. From tap until then the user sees nothing;
        // if the read stalls (busy renderer, slow FileReader, blob
        // already revoked after the 5-minute shim window) there is
        // only silence, then a late failure toast. There is also no
        // retry anywhere: one failure is a dead end.
        // Fix: (1) JS calls started() the moment the read begins, so
        // the user gets an instant "Menyiapkan file…" toast;
        // (2) a 45 s watchdog from started() fails fast with an
        // honest message instead of silence; (3) a 30 s stall
        // watchdog while chunks are flowing; (4) FileReader
        // onprogress resets the watchdog, so a slow-but-alive read
        // is never killed; (5) one automatic retry for blob
        // failures; (6) failure messages say what happened, in
        // Indonesian.
        // Honest limit: the English "Failed to download file" toast
        // in the user's screenshot is Muse's own page toast, not
        // this app's — the app cannot change the page's toast. The
        // fix on our side is failing fast, retrying once, and giving
        // feedback immediately.
        // --------------------------------------------------------------
        private static final long BLOB_START_TIMEOUT_MS = 45_000;
        private static final long BLOB_STALL_TIMEOUT_MS = 30_000;
        /** Max attempts per file: 1 try + 1 retry. */
        private static final int BLOB_MAX_ATTEMPTS = 2;

        private final Object watchdogLock = new Object();
        private final Map<String, Runnable> watchdogs = new HashMap<>();
        private final Map<String, PendingRetry> pending = new HashMap<>();
        private final Map<String, Integer> blobAttempts = new HashMap<>();
        private final Set<String> deadIds = new HashSet<>();

        /** Everything a retry needs to re-run one blob read. */
        private static final class PendingRetry {
            final String blobUrl;
            final String fileName;
            final String mimeType;
            final boolean openAfter;

            PendingRetry(String blobUrl, String fileName, String mimeType,
                         boolean openAfter) {
                this.blobUrl = blobUrl;
                this.fileName = fileName;
                this.mimeType = mimeType;
                this.openAfter = openAfter;
            }

            String key() {
                return blobUrl + "\n" + fileName;
            }
        }

        private void armWatchdog(final String id, long delayMs, final Runnable action) {
            synchronized (watchdogLock) {
                Runnable old = watchdogs.remove(id);
                if (old != null) {
                    mainHandler.removeCallbacks(old);
                }
                final Runnable wrapped = () -> {
                    synchronized (watchdogLock) {
                        watchdogs.remove(id);
                    }
                    action.run();
                };
                watchdogs.put(id, wrapped);
                mainHandler.postDelayed(wrapped, delayMs);
            }
        }

        private void cancelWatchdog(String id) {
            synchronized (watchdogLock) {
                Runnable r = watchdogs.remove(id);
                if (r != null) {
                    mainHandler.removeCallbacks(r);
                }
            }
        }

        private void armStallWatchdog(final String id) {
            armWatchdog(id, BLOB_STALL_TIMEOUT_MS, () -> onStallTimeout(id));
        }

        /**
         * v1.7.7 — JS calls this the moment a blob read begins.
         * Immediate feedback (the tap registered) + arms the start
         * watchdog so a stalled read fails fast instead of staying
         * silent until a late failure toast.
         */
        @JavascriptInterface
        public void started(final String id, final String blobUrl,
                            final String fileName, final String mimeType,
                            final boolean openAfter) {
            synchronized (watchdogLock) {
                pending.put(id, new PendingRetry(blobUrl, fileName, mimeType, openAfter));
            }
            toast(openAfter ? "Menyiapkan video…" : "Menyiapkan file…");
            armWatchdog(id, BLOB_START_TIMEOUT_MS, () -> onStartTimeout(id));
        }

        /**
         * v1.7.7 — FileReader progress tick (throttled to ~1/s in
         * JS). Proves the read is alive: resets the watchdog so a
         * slow-but-working read is never killed for being slow.
         */
        @JavascriptInterface
        public void progress(String id) {
            synchronized (sessions) {
                if (sessions.containsKey(id)) {
                    return; // chunks flowing — the stall watchdog owns it now
                }
            }
            synchronized (watchdogLock) {
                if (!pending.containsKey(id) || deadIds.contains(id)) {
                    return;
                }
            }
            armWatchdog(id, BLOB_START_TIMEOUT_MS, () -> onStartTimeout(id));
        }

        /** Start watchdog fired: the read never produced start(). */
        private void onStartTimeout(final String id) {
            synchronized (sessions) {
                if (sessions.containsKey(id)) {
                    return; // started after all — the stall watchdog owns it
                }
            }
            PendingRetry ctx;
            synchronized (watchdogLock) {
                ctx = pending.remove(id);
                if (ctx != null) {
                    deadIds.add(id);
                    boundDeadIds();
                }
            }
            if (ctx == null) {
                return;
            }
            if (tryRetry(ctx)) {
                return;
            }
            toast("Download kehabisan waktu — koneksi lambat atau file sudah tidak tersedia. Coba lagi.");
        }

        /** Stall watchdog fired: chunks stopped flowing mid-download. */
        private void onStallTimeout(final String id) {
            BlobSession s;
            synchronized (sessions) {
                s = sessions.remove(id);
            }
            PendingRetry ctx;
            synchronized (watchdogLock) {
                ctx = pending.remove(id);
                if (ctx != null) {
                    deadIds.add(id);
                    boundDeadIds();
                }
            }
            if (s == null && ctx == null) {
                return;
            }
            if (s != null) {
                closeAndDeleteQuietly(s);
            }
            if (ctx != null && tryRetry(ctx)) {
                return;
            }
            toast("Download berhenti di tengah jalan — koneksi putus. Coba lagi dari tombol download.");
        }

        private void boundDeadIds() {
            if (deadIds.size() > 100) {
                deadIds.clear();
            }
        }

        /**
         * One automatic retry for a failed blob download/video.
         * Returns true if a retry was scheduled. Bounded: at most
         * one retry per file (2 attempts total), so a permanently
         * gone blob fails fast instead of looping.
         */
        private boolean tryRetry(final PendingRetry ctx) {
            final String key = ctx.key();
            synchronized (watchdogLock) {
                int n = blobAttempts.getOrDefault(key, 0);
                if (n >= BLOB_MAX_ATTEMPTS - 1) {
                    blobAttempts.remove(key);
                    return false;
                }
                blobAttempts.put(key, n + 1);
            }
            toast("Koneksi lambat — mencoba lagi…");
            mainHandler.postDelayed(() -> {
                WebView wv = webViewRef.get();
                if (wv != null) {
                    runBlobReader(appContext, wv, ctx.blobUrl, ctx.fileName,
                            ctx.mimeType, ctx.openAfter);
                }
            }, 1500);
            return true;
        }

        /** Close the stream and delete the partial file, no toast. */
        private void closeAndDeleteQuietly(BlobSession s) {
            try {
                s.out.close();
            } catch (Exception ignored) {
            }
            try {
                if (s.mediaStoreUri != null) {
                    appContext.getContentResolver().delete(s.mediaStoreUri, null, null);
                } else if (s.file != null) {
                    s.file.delete();
                }
            } catch (Exception ignored) {
            }
        }

        private void toast(final String msg) {
            mainHandler.post(() ->
                    Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show());
        }

        @JavascriptInterface
        public void start(String id, String fileName, String mimeType, int totalChunks) {
            startInternal(id, fileName, mimeType, totalChunks, false);
        }

        /** v1.7.7: same as start(), but the finished file is opened in the system player. */
        @JavascriptInterface
        public void startOpen(String id, String fileName, String mimeType, int totalChunks) {
            startInternal(id, fileName, mimeType, totalChunks, true);
        }

        private void startInternal(String id, String fileName, String mimeType,
                                   int totalChunks, final boolean openAfter) {
            synchronized (watchdogLock) {
                if (deadIds.contains(id)) {
                    return; // watchdog already timed this id out — ignore the late start
                }
            }
            synchronized (sessions) {
                try {
                    fileName = sanitizeFileName(
                            fileName == null || fileName.isEmpty() ? "download" : fileName,
                            mimeType);
                    if (mimeType == null || mimeType.isEmpty()) {
                        mimeType = "application/octet-stream";
                    }
                    Uri uri = null;
                    File file = null;
                    OutputStream out;
                    if (openAfter) {
                        // v1.7.10: video yang dibuka buat DITONTON tidak
                        // masuk Download publik — tulis ke video-temp di
                        // cache, dihapus otomatis (cleanupTempVideos).
                        // Download yang disengaja (openAfter=false)
                        // tetap ke Download/AI G seperti biasa.
                        File dir = getTempVideoDir(appContext);
                        if (dir == null) {
                            throw new Exception(
                                    "Gagal membuat folder video sementara");
                        }
                        file = uniqueTempFile(dir, fileName);
                        out = new FileOutputStream(file);
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ContentValues values = new ContentValues();
                        values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                        values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
                        values.put(MediaStore.Downloads.RELATIVE_PATH,
                                Environment.DIRECTORY_DOWNLOADS + "/AI G");
                        ContentResolver resolver = appContext.getContentResolver();
                        uri = resolver.insert(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                        if (uri == null) {
                            throw new Exception("MediaStore gagal membuat file");
                        }
                        out = resolver.openOutputStream(uri);
                        if (out == null) {
                            throw new Exception("MediaStore gagal membuka file");
                        }
                    } else {
                        File dir = new File(
                                Environment.getExternalStoragePublicDirectory(
                                        Environment.DIRECTORY_DOWNLOADS), "AI G");
                        if (!dir.mkdirs() && !dir.isDirectory()) {
                            throw new Exception("Gagal membuat folder Download/AI G");
                        }
                        file = new File(dir, fileName);
                        out = new FileOutputStream(file);
                    }
                    sessions.put(id, new BlobSession(fileName, mimeType, uri, file, out, openAfter));
                    // Toast here (v1.6.8), not in startBlobDownload: by
                    // now the page-side JS has resolved the real
                    // attachment filename when it could, so the user
                    // sees the real name instead of the guessed UUID.bin.
                    // v1.7.7: for a tapped video the file opens right
                    // after it finishes, so say that instead.
                    toast(openAfter
                            ? "Membuka " + fileName + " di pemutar video..."
                            : "Mengunduh " + fileName + " ke Download/AI G");
                } catch (Exception e) {
                    toast("Download gagal: " + e.getMessage());
                }
            }
            // v1.7.7 (network patch): the read produced data — the
            // start watchdog is done; the stall watchdog takes over
            // while chunks flow. On failure the pending retry context
            // is dropped (startInternal already told the user).
            cancelWatchdog(id);
            boolean started;
            synchronized (sessions) {
                started = sessions.containsKey(id);
            }
            if (started) {
                armStallWatchdog(id);
            } else {
                synchronized (watchdogLock) {
                    pending.remove(id);
                }
            }
        }

        @JavascriptInterface
        public void chunk(String id, int index, String base64Chunk) {
            synchronized (sessions) {
                BlobSession s = sessions.get(id);
                if (s == null || base64Chunk == null) {
                    return;
                }
                try {
                    byte[] bytes = Base64.decode(base64Chunk, Base64.DEFAULT);
                    s.out.write(bytes);
                    s.receivedChunks++;
                } catch (Exception e) {
                    sessions.remove(id);
                    failLocked(id, s, "Gagal menulis file: " + e.getMessage());
                    return;
                }
            }
            // v1.7.7 (network patch): data is flowing — reset the
            // stall watchdog so a long download is never killed.
            armStallWatchdog(id);
        }

        @JavascriptInterface
        public void finish(String id) {
            BlobSession s;
            synchronized (sessions) {
                s = sessions.remove(id);
            }
            // v1.7.7 (network patch): done — no watchdog, no retry
            // state left behind for this file.
            cancelWatchdog(id);
            synchronized (watchdogLock) {
                PendingRetry ctx = pending.remove(id);
                if (ctx != null) {
                    blobAttempts.remove(ctx.key());
                }
            }
            if (s == null) {
                return;
            }
            try {
                s.out.flush();
                s.out.close();
            } catch (Exception ignored) {
            }
            // v1.6.8: fix a misnamed download from its content before
            // telling the user it is done (see maybeFixExtension).
            maybeFixExtension(s);
            if (s.openAfter) {
                // v1.7.7: tapped video — open the finished file in the
                // phone's video player instead of only saving it.
                openVideoFile(s);
                return;
            }
            toast("Selesai mengunduh " + s.fileName + " — tersimpan di Download/AI G");
        }

        /**
         * v1.7.7 — entry point from the video-tap shim (VIDEO_TAP_JS).
         * src is the <video> element's source: usually a blob: URL
         * (read through the same pipeline as a download, then opened),
         * sometimes a direct https URL (DownloadManager, then opened
         * when the download completes). Any other scheme (e.g. a raw
         * sandbox:// URL the page never resolved) cannot be opened —
         * the user is told to use the card's download button instead.
         * Runs on a bridge thread; all UI / WebView work is posted.
         */
        @JavascriptInterface
        public void openVideo(final String src, final String fileName) {
            if (src == null || src.isEmpty()) {
                toast("Video tidak bisa dibuka — coba tombol download di video.");
                return;
            }
            if (src.startsWith("blob:")) {
                mainHandler.post(() -> {
                    WebView wv = webViewRef.get();
                    if (wv == null) {
                        toast("Video tidak bisa dibuka — coba lagi.");
                        return;
                    }
                    startBlobOpenVideo(appContext, wv, src, fileName);
                });
                return;
            }
            if (src.startsWith("http://") || src.startsWith("https://")) {
                mainHandler.post(() -> downloadAndOpenVideo(src, fileName));
                return;
            }
            toast("Video tidak bisa dibuka langsung — coba tombol download di video.");
        }

        /** v1.7.7 — https video source: DownloadManager, auto-open on completion. */
        private void downloadAndOpenVideo(final String url, final String fileName) {
            try {
                String safeName = sanitizeFileName(
                        fileName == null || fileName.isEmpty() ? "video.mp4" : fileName,
                        "video/mp4");
                if (safeName.indexOf('.') < 0) {
                    safeName = safeName + ".mp4";
                }
                DownloadManager.Request request =
                        new DownloadManager.Request(Uri.parse(url));
                request.setTitle(safeName);
                request.setDescription("AI G — mengunduh video...");
                request.setMimeType("video/mp4");
                request.setAllowedNetworkTypes(
                        DownloadManager.Request.NETWORK_WIFI
                                | DownloadManager.Request.NETWORK_MOBILE);
                request.setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                // v1.7.10: video tontonan JANGAN masuk galeri
                // (allowScanningByMediaScanner dihapus) dan JANGAN ke
                // Download publik — tujuannya folder sementara privat
                // aplikasi, dihapus otomatis oleh cleanupTempVideos.
                // Download yang disengaja tetap ke Download/AI G
                // (lihat attach() / directUrl()).
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null && !cookie.isEmpty()) {
                    request.addRequestHeader("Cookie", cookie);
                }
                request.setDestinationInExternalFilesDir(
                        appContext, Environment.DIRECTORY_MOVIES,
                        TEMP_VIDEO_DIR + "/" + safeName);
                DownloadManager dm = (DownloadManager)
                        appContext.getSystemService(Context.DOWNLOAD_SERVICE);
                if (dm == null) {
                    toast("Download tidak tersedia di HP ini.");
                    return;
                }
                final long downloadId = dm.enqueue(request);
                toast("Mengunduh " + safeName + " — video dibuka setelah selesai");
                final BroadcastReceiver receiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context ctx, Intent intent) {
                        long id = intent.getLongExtra(
                                DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                        if (id != downloadId) {
                            return;
                        }
                        try {
                            appContext.unregisterReceiver(this);
                        } catch (Exception ignored) {
                        }
                        Uri uri = dm.getUriForDownloadedFile(downloadId);
                        if (uri == null) {
                            toast("Video tidak bisa dibuka — coba tombol download di video.");
                            return;
                        }
                        openVideoUri(uri, "video/mp4");
                    }
                };
                IntentFilter filter = new IntentFilter(
                        DownloadManager.ACTION_DOWNLOAD_COMPLETE);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appContext.registerReceiver(receiver, filter,
                            Context.RECEIVER_NOT_EXPORTED);
                } else {
                    appContext.registerReceiver(receiver, filter);
                }
            } catch (Exception e) {
                toast("Video gagal diunduh: " + e.getMessage());
            }
        }

        /** v1.7.7 — open a finished video file in the system player. */
        private void openVideoFile(final BlobSession s) {
            mainHandler.post(() -> {
                try {
                    Uri uri = s.mediaStoreUri;
                    if (uri == null && s.file != null) {
                        uri = FileProvider.getUriForFile(appContext,
                                appContext.getPackageName() + ".fileprovider", s.file);
                    }
                    if (uri == null) {
                        // v1.7.10: file temp — tidak ada di Download/AI G,
                        // jadi jangan arahkan ke UNDUHAN.
                        toast("Video tidak bisa dibuka — coba tombol download di video.");
                        return;
                    }
                    String mime = s.mimeType;
                    if (mime == null || mime.isEmpty()
                            || "application/octet-stream".equalsIgnoreCase(mime)) {
                        mime = "video/mp4";
                    }
                    openVideoUri(uri, mime);
                } catch (Exception e) {
                    toast("Video tidak bisa dibuka — coba tombol download di video.");
                }
            });
        }

        private void openVideoUri(final Uri uri, final String mime) {
            try {
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(uri, mime);
                view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_ACTIVITY_NEW_TASK);
                appContext.startActivity(view);
            } catch (ActivityNotFoundException e) {
                toast("Tidak ada pemutar video di HP ini.");
            } catch (Exception e) {
                toast("Video tidak bisa dibuka — coba tombol download di video.");
            }
        }

        /**
         * v1.6.8 — content-sniff the finished file and rename it to
         * its real extension when the name is wrong (e.g. a UUID.bin
         * that is really an APK becomes "UUID.apk", keeping the stem).
         * Only the extension changes; the file content is untouched.
         * Renaming happens through MediaStore (DISPLAY_NAME + MIME_TYPE
         * update) on API 29+, or File.renameTo below it. Any failure
         * here is swallowed — the download itself already succeeded,
         * and the Unduhan list's own sniff (DownloadsList) is the
         * second line of defence.
         */
        private void maybeFixExtension(BlobSession s) {
            try {
                FileSniffer.Sniff sniff = null;
                if (s.mediaStoreUri != null) {
                    sniff = FileSniffer.sniff(appContext, s.mediaStoreUri);
                } else if (s.file != null) {
                    sniff = FileSniffer.sniffFile(s.file);
                }
                if (sniff == null || sniff.ext == null || sniff.ext.isEmpty()) {
                    return;
                }
                String curExt = extensionOf(s.fileName);
                if (sniff.ext.equalsIgnoreCase(curExt)) {
                    return;
                }
                String newName = stemOf(s.fileName) + "." + sniff.ext;
                if (s.mediaStoreUri != null) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, newName);
                    values.put(MediaStore.Downloads.MIME_TYPE, sniff.mime);
                    appContext.getContentResolver().update(
                            s.mediaStoreUri, values, null, null);
                } else if (s.file != null) {
                    File dest = new File(s.file.getParentFile(), newName);
                    if (!s.file.renameTo(dest)) {
                        return;
                    }
                    s.file = dest;
                }
                s.fileName = newName;
                s.mimeType = sniff.mime;
            } catch (Exception ignored) {
            }
        }

        private static String extensionOf(String name) {
            if (name == null) {
                return "";
            }
            int dot = name.lastIndexOf('.');
            if (dot < 0 || dot == name.length() - 1) {
                return "";
            }
            return name.substring(dot + 1);
        }

        private static String stemOf(String name) {
            if (name == null) {
                return "download";
            }
            int dot = name.lastIndexOf('.');
            if (dot <= 0) {
                return name;
            }
            return name.substring(0, dot);
        }

        /**
         * v1.6.4 — third blob fallback: the page offered a direct https
         * link for the same file (an <a download> whose href is http,
         * not blob:). Download it with the system DownloadManager
         * exactly like the normal http/https path, forwarding the
         * WebView session cookies so a logged-in attachment works.
         * Runs on a bridge thread, so the whole body is posted to
         * the main thread (CookieManager + Toast).
         */
        @JavascriptInterface
        public void directUrl(final String id, final String url, final String fileName) {
            // v1.7.7 (network patch): the blob path is abandoned for
            // a direct https download — DownloadManager owns it now,
            // so cancel this id's watchdog (no spurious timeout toast)
            // and drop its retry context.
            cancelWatchdog(id);
            synchronized (watchdogLock) {
                pending.remove(id);
            }
            mainHandler.post(() -> {
                try {
                    String safeName = sanitizeFileName(
                            fileName == null || fileName.isEmpty() ? "download" : fileName,
                            null);
                    DownloadManager.Request request =
                            new DownloadManager.Request(Uri.parse(url));
                    request.setTitle(safeName);
                    request.setDescription("AI G — mengunduh...");
                    request.setAllowedNetworkTypes(
                            DownloadManager.Request.NETWORK_WIFI
                                    | DownloadManager.Request.NETWORK_MOBILE);
                    request.setNotificationVisibility(
                            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    request.allowScanningByMediaScanner();
                    String cookie = CookieManager.getInstance().getCookie(url);
                    if (cookie != null && !cookie.isEmpty()) {
                        request.addRequestHeader("Cookie", cookie);
                    }
                    request.setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS, "AI G/" + safeName);
                    DownloadManager dm = (DownloadManager)
                            appContext.getSystemService(Context.DOWNLOAD_SERVICE);
                    if (dm == null) {
                        toast("Download tidak tersedia di HP ini.");
                        return;
                    }
                    dm.enqueue(request);
                    toast("Mengunduh " + safeName + " ke Download/AI G");
                } catch (Exception e) {
                    toast("Download gagal: " + e.getMessage());
                }
            });
        }

        @JavascriptInterface
        public void error(String id, String message) {
            cancelWatchdog(id);
            BlobSession s;
            synchronized (sessions) {
                s = sessions.remove(id);
            }
            PendingRetry ctx;
            synchronized (watchdogLock) {
                ctx = pending.remove(id);
                if (ctx != null) {
                    deadIds.add(id);
                    boundDeadIds();
                }
            }
            if (s != null) {
                closeAndDeleteQuietly(s);
            }
            // v1.7.7 (network patch): one automatic retry for a blob
            // failure; only when the retry is exhausted does the user
            // get the final failure toast.
            if (ctx != null && tryRetry(ctx)) {
                return;
            }
            toast("Download gagal: " + message);
        }

        /** Close the stream and delete the partial file. Caller must already hold the lock or own the session. */
        private void failLocked(String id, BlobSession s, String message) {
            cancelWatchdog(id);
            // A write failure (e.g. disk full) is not a connection
            // problem — drop the retry context so the stall watchdog
            // cannot later retry it as if the connection had dropped.
            synchronized (watchdogLock) {
                pending.remove(id);
            }
            closeAndDeleteQuietly(s);
            toast("Download gagal: " + message);
        }
    }
}

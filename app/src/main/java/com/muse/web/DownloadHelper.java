package com.muse.web;

import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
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

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;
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
        webView.addJavascriptInterface(new BlobBridge(context), "AiGBlobDownload");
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
                dm.enqueue(request);
                Toast.makeText(context,
                        "Mengunduh " + fileName + " ke Download/AI G",
                        Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(context,
                        "Download gagal dimulai: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        });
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
    }

    /** Base64 chars per bridge call. Must stay a multiple of 4. */
    private static final int BLOB_CHUNK_CHARS = 512 * 1024;

    private static void startBlobDownload(Context context, WebView webView,
                                          String blobUrl, String contentDisposition,
                                          String mimeType) {
        try {
            String fileName = URLUtil.guessFileName(blobUrl, contentDisposition, mimeType);
            if (fileName == null || fileName.isEmpty()) {
                fileName = "download";
            }
            fileName = sanitizeFileName(fileName, mimeType);
            final String id = UUID.randomUUID().toString();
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
                    + "function readBlob(blob){"
                    + "var reader=new FileReader();"
                    + "reader.onload=function(){"
                    + "var b64=String(reader.result).split(',')[1]||'';"
                    + "var CH=" + BLOB_CHUNK_CHARS + ";"
                    + "var total=Math.ceil(b64.length/CH);"
                    // v1.6.8: the Blob's own type beats the listener's
                    // octet-stream — a correctly typed blob (e.g. an APK
                    // served as application/vnd.android.package-archive)
                    // gets the right extension from sanitizeFileName.
                    + "var mt=(blob&&blob.type)?blob.type:mime;"
                    + "window.AiGBlobDownload.start(id,fileName,mt,total);"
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
                    + "'tidak bisa mengambil file — coba download lewat Chrome');}}"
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

        BlobSession(String fileName, String mimeType, Uri mediaStoreUri, File file,
                    OutputStream out) {
            this.fileName = fileName;
            this.mimeType = mimeType;
            this.mediaStoreUri = mediaStoreUri;
            this.file = file;
            this.out = out;
        }
    }

    private static final class BlobBridge {
        private final Context appContext;
        private final Handler mainHandler = new Handler(Looper.getMainLooper());
        private final Map<String, BlobSession> sessions = new HashMap<>();

        BlobBridge(Context context) {
            this.appContext = context.getApplicationContext();
        }

        private void toast(final String msg) {
            mainHandler.post(() ->
                    Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show());
        }

        @JavascriptInterface
        public void start(String id, String fileName, String mimeType, int totalChunks) {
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
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
                    sessions.put(id, new BlobSession(fileName, mimeType, uri, file, out));
                    // Toast here (v1.6.8), not in startBlobDownload: by
                    // now the page-side JS has resolved the real
                    // attachment filename when it could, so the user
                    // sees the real name instead of the guessed UUID.bin.
                    toast("Mengunduh " + fileName + " ke Download/AI G");
                } catch (Exception e) {
                    toast("Download gagal: " + e.getMessage());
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
                }
            }
        }

        @JavascriptInterface
        public void finish(String id) {
            BlobSession s;
            synchronized (sessions) {
                s = sessions.remove(id);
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
            toast("Selesai mengunduh " + s.fileName + " — tersimpan di Download/AI G");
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
            BlobSession s;
            synchronized (sessions) {
                s = sessions.remove(id);
            }
            if (s == null) {
                toast("Download gagal: " + message);
                return;
            }
            failLocked(id, s, message);
        }

        /** Close the stream and delete the partial file. Caller must already hold the lock or own the session. */
        private void failLocked(String id, BlobSession s, String message) {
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
            toast("Download gagal: " + message);
        }
    }
}

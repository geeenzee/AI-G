package com.muse.web;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * AI G v1.6.6 — in-app downloads list ("UNDUHAN" in the workspace
 * drawer). The user downloads APKs inside AI G but then has to leave
 * the app and open the file manager to install them. This class only
 * READS the folder the app itself already writes to
 * (DownloadHelper → Downloads / "AI G"); it changes nothing about
 * how downloads are made.
 *
 * Listing:
 *  - API 29+: query MediaStore.Downloads for RELATIVE_PATH
 *    "Download/AI G/" (both DownloadManager downloads and the
 *    blob-bridge's MediaStore writes land there), newest first.
 *  - Below API 29: list the files in the public Downloads/"AI G"
 *    directory directly, newest first.
 *  - Only this folder is listed — never the whole Downloads folder.
 *
 * Opening a file:
 *  - APK (.apk): system package installer via ACTION_VIEW with the
 *    FileProvider/MediaStore content URI (+
 *    FLAG_GRANT_READ_URI_PERMISSION). If the system has not granted
 *    this app the "install unknown apps" permission, the user is
 *    shown a short Indonesian dialog and taken to the system setting
 *    for AI G (Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES) — the
 *    install is never silently swallowed.
 *  - Anything else: system viewer for the file's MIME type, same
 *    content-URI approach; if no app can open it, a toast says so.
 *
 * v1.6.8 — rescue misnamed downloads. APKs downloaded before the
 * v1.6.8 DownloadHelper fix were saved as UUID-named .bin files,
 * which Android will not offer to the installer. list() now
 * content-sniffs (FileSniffer) any row whose name carries no
 * trustworthy extension (.bin / none / octet-stream) and records
 * the sniffed type on the Item, so isApk() — and the drawer's
 * "ketuk untuk memasang" hint — are right without re-downloading;
 * openFile() sniffs once more as a safety net in case list-time
 * sniffing was skipped or failed. Nothing is renamed here; the
 * file keeps its name, only the way it is OPENED changes.
 *
 * No new library: FileProvider comes from androidx.core (already a
 * transitive dependency of appcompat). No new permission is used at
 * runtime beyond REQUEST_INSTALL_PACKAGES (declared in the manifest
 * so the install flow can be requested).
 */
public final class DownloadsList {

    private DownloadsList() {}

    /** One downloaded file, as shown in the list. */
    public static final class Item {
        public final String name;
        public final long sizeBytes;
        public final long dateMillis;
        public final String mimeType;
        /** Content URI the system installer/viewer can open (MediaStore URI on API 29+, FileProvider URI below). */
        public final Uri uri;

        Item(String name, long sizeBytes, long dateMillis, String mimeType, Uri uri) {
            this.name = name;
            this.sizeBytes = sizeBytes;
            this.dateMillis = dateMillis;
            this.mimeType = mimeType;
            this.uri = uri;
        }

        public boolean isApk() {
            if (name != null && name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                return true;
            }
            return "apk".equals(detectedExt);
        }

        /** Content-sniffed extension (v1.6.8), set by list()/openFile() when the name is generic (.bin / none). Null when not sniffed. */
        public String detectedExt;
        /** MIME type matching detectedExt, when sniffed. */
        public String detectedMime;

        /** MIME type to use for the viewer intent: the sniffed type wins over the name-derived one. */
        public String effectiveMime() {
            return detectedMime != null && !detectedMime.isEmpty() ? detectedMime : mimeType;
        }
    }

    /** Newest-first list of the app's own downloads. Never null. */
    public static List<Item> list(Context context) {
        List<Item> out = new ArrayList<>();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                listViaMediaStore(context, out);
            } else {
                listViaDirectory(context, out);
            }
        } catch (Exception ignored) {
        }
        // Newest first (MediaStore query already sorts, but the
        // directory path sorts by name — sort both the same way).
        Collections.sort(out, (a, b) -> Long.compare(b.dateMillis, a.dateMillis));
        // v1.6.8: rescue misnamed downloads (UUID.bin). A row whose
        // name carries no usable extension gets content-sniffed so
        // isApk()/effectiveMime() — and the drawer's "ketuk untuk
        // memasang" hint — are right without re-downloading.
        for (Item item : out) {
            if (needsSniff(item)) {
                try {
                    FileSniffer.Sniff s = FileSniffer.sniff(context, item.uri);
                    if (s != null) {
                        item.detectedExt = s.ext;
                        item.detectedMime = s.mime;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    /** True when the filename carries no trustworthy extension: .bin, no dot, or an octet-stream MIME. */
    static boolean needsSniff(Item item) {
        if (item == null || "apk".equals(item.detectedExt)) {
            return false;
        }
        String ext = extensionOf(item.name);
        if (ext.isEmpty() || "bin".equalsIgnoreCase(ext)) {
            return true;
        }
        return "application/octet-stream".equalsIgnoreCase(item.mimeType);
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

    private static void listViaMediaStore(Context context, List<Item> out) {
        String[] projection = {
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.SIZE,
                MediaStore.Downloads.DATE_MODIFIED,
                MediaStore.Downloads.MIME_TYPE,
        };
        // Both DownloadManager (setDestinationInExternalPublicDir
        // Downloads, "AI G/...") and the blob bridge (RELATIVE_PATH
        // "Download/AI G") store under this relative path.
        String selection = MediaStore.Downloads.RELATIVE_PATH + " = ?";
        String[] args = {Environment.DIRECTORY_DOWNLOADS + "/AI G/"};
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection, selection, args,
                    MediaStore.Downloads.DATE_MODIFIED + " DESC");
            if (cursor == null) {
                return;
            }
            int idCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID);
            int nameCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME);
            int sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE);
            int dateCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DATE_MODIFIED);
            int mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Downloads.MIME_TYPE);
            while (cursor.moveToNext()) {
                long id = cursor.getLong(idCol);
                String name = cursor.getString(nameCol);
                if (name == null || name.isEmpty()) {
                    continue;
                }
                long size = cursor.getLong(sizeCol);
                long dateSec = cursor.getLong(dateCol);
                String mime = cursor.getString(mimeCol);
                if (mime == null || mime.isEmpty()) {
                    mime = mimeFromName(name);
                }
                Uri uri = ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
                out.add(new Item(name, size, dateSec * 1000L, mime, uri));
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private static void listViaDirectory(Context context, List<Item> out) {
        File dir = new File(
                Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "AI G");
        if (!dir.isDirectory()) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (!file.isFile()) {
                continue;
            }
            Uri uri = FileProvider.getUriForFile(context,
                    context.getPackageName() + ".fileprovider", file);
            out.add(new Item(file.getName(), file.length(),
                    file.lastModified(), mimeFromName(file.getName()), uri));
        }
    }

    private static String mimeFromName(String name) {
        try {
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot + 1 < name.length()) {
                String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
                String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if (mime != null && !mime.isEmpty()) {
                    return mime;
                }
            }
        } catch (Exception ignored) {
        }
        return "application/octet-stream";
    }

    /** "4,0 MB" / "512 KB" / "128 B", Indonesian number format. */
    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.forLanguageTag("id-ID"), "%.0f KB", bytes / 1024.0);
        }
        return String.format(Locale.forLanguageTag("id-ID"), "%.1f MB",
                bytes / (1024.0 * 1024.0));
    }

    /** "4 Des 2026, 20:15". */
    public static String formatDate(long millis) {
        try {
            return new SimpleDateFormat("d MMM yyyy, HH:mm",
                    new Locale("id")).format(new Date(millis));
        } catch (Exception ignored) {
            return "";
        }
    }

    /**
     * Open one downloaded file. APKs go to the system installer
     * (with the unknown-apps permission flow when needed); anything
     * else goes to the system viewer for its MIME type.
     */
    public static void openFile(final Activity activity, final Item item) {
        if (activity == null || item == null || item.uri == null) {
            return;
        }
        if (item.isApk()) {
            openApk(activity, item);
            return;
        }
        // Safety net (v1.6.8): if list-time sniffing was skipped or
        // failed, sniff once now — a .bin that is really an APK must
        // still reach the installer, not a generic "Open with".
        if (needsSniff(item)) {
            try {
                FileSniffer.Sniff s = FileSniffer.sniff(activity, item.uri);
                if (s != null) {
                    item.detectedExt = s.ext;
                    item.detectedMime = s.mime;
                    if (item.isApk()) {
                        openApk(activity, item);
                        return;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(item.uri, item.effectiveMime());
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(view);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity,
                    "Tidak ada aplikasi untuk membuka file ini.",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(activity,
                    "Tidak bisa membuka file: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private static void openApk(final Activity activity, final Item item) {
        // Android 8+ (API 26): installing from an app needs the
        // "install unknown apps" permission for THIS app.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            boolean allowed = false;
            try {
                allowed = activity.getPackageManager().canRequestPackageInstalls();
            } catch (Exception ignored) {
            }
            if (!allowed) {
                new AlertDialog.Builder(activity)
                        .setTitle("Izin install belum diberikan")
                        .setMessage("Untuk memasang APK dari AI G, izinkan "
                                + "\"Install aplikasi yang tidak dikenal\" "
                                + "untuk AI G di Pengaturan. Setelah diizinkan, "
                                + "kembali dan ketuk lagi file APK-nya.")
                        .setPositiveButton("Buka Pengaturan", (d, which) -> {
                            try {
                                Intent settings = new Intent(
                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + activity.getPackageName()));
                                activity.startActivity(settings);
                            } catch (Exception e) {
                                Toast.makeText(activity,
                                        "Tidak bisa membuka Pengaturan: " + e.getMessage(),
                                        Toast.LENGTH_LONG).show();
                            }
                        })
                        .setNegativeButton("Batal", null)
                        .show();
                return;
            }
        }
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(item.uri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(install);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity,
                    "Installer sistem tidak ditemukan.",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(activity,
                    "Tidak bisa membuka installer: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }
}

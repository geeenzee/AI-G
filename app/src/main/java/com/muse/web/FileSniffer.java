package com.muse.web;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;

/**
 * AI G v1.6.8 — content sniffing for downloaded files.
 *
 * Phone-test evidence (user, 2026-12-04 22:03-22:04 WIB, on v1.6.7):
 * APKs downloaded inside AI G were saved as UUID-named .bin files
 * (e.g. 20d437c1-c7fd-4343-9c8a-2137bb7fc034.bin, 3,9 MB) because
 * DownloadHelper's blob path fell back to URLUtil.guessFileName()
 * with MIME type application/octet-stream. Tapping one opened the
 * generic Android "Open with" chooser instead of the installer.
 *
 * This class identifies a file from its BYTES, not its name:
 *  - APK: a ZIP (PK\x03\x04) whose central directory (the tail of
 *    the file) contains the entry name "AndroidManifest.xml" — true
 *    of every APK. A renamed non-APK ZIP is still detected as
 *    "zip", never as "apk".
 *  - JPEG / PNG / GIF / PDF / WEBP / MP4: magic bytes at the start.
 * Only the first 16 bytes and the last 128 KiB are read, so
 * sniffing is cheap even for multi-MB files. Returns null when
 * nothing is recognised. Never throws.
 *
 * Used in two places: DownloadHelper.finish() renames a freshly
 * downloaded file to its sniffed extension, and DownloadsList
 * (list time + open time) treats a misnamed .bin as the APK (or
 * image/PDF) it really is, so files already on the phone are
 * rescued without re-downloading.
 */
public final class FileSniffer {

    private FileSniffer() {}

    /** A recognised file type. */
    public static final class Sniff {
        public final String ext;  // "apk", "jpg", "png", "pdf", "gif", "webp", "mp4", "zip"
        public final String mime;

        Sniff(String ext, String mime) {
            this.ext = ext;
            this.mime = mime;
        }
    }

    /** How much of the file tail to read (the ZIP central directory lives there). */
    private static final int TAIL_BYTES = 128 * 1024;
    private static final byte[] APK_MARKER =
            "AndroidManifest.xml".getBytes(StandardCharsets.UTF_8);

    /** Sniff a file addressed by a content URI (MediaStore / FileProvider). */
    public static Sniff sniff(Context context, Uri uri) {
        if (context == null || uri == null) {
            return null;
        }
        ParcelFileDescriptor pfd = null;
        try {
            pfd = context.getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) {
                return null;
            }
            FileInputStream in = new FileInputStream(pfd.getFileDescriptor());
            try {
                return sniffChannel(in, in.getChannel());
            } finally {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            try {
                if (pfd != null) {
                    pfd.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    /** Sniff a plain file (below API 29 download path). */
    public static Sniff sniffFile(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            return sniffChannel(in, in.getChannel());
        } catch (Exception ignored) {
            return null;
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static Sniff sniffChannel(FileInputStream in, FileChannel ch) throws Exception {
        long size = ch.size();
        if (size <= 0) {
            return null;
        }
        byte[] head = new byte[16];
        int headLen = 0;
        ch.position(0);
        headLen = readFully(in, head, 0, (int) Math.min(head.length, size));
        byte[] tail = new byte[0];
        if (size > headLen) {
            long tailLen = Math.min(TAIL_BYTES, size - headLen);
            byte[] buf = new byte[(int) tailLen];
            ch.position(size - tailLen);
            readFully(in, buf, 0, (int) tailLen);
            tail = buf;
        }
        return sniffBytes(head, headLen, tail);
    }

    private static int readFully(FileInputStream in, byte[] buf, int off, int len)
            throws Exception {
        int total = 0;
        while (total < len) {
            int n = in.read(buf, off + total, len - total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }

    /** Pure byte detection, unit-testable without Android. */
    public static Sniff sniffBytes(byte[] head, int headLen, byte[] tail) {
        if (head == null || headLen < 4) {
            return null;
        }
        // JPEG: FF D8 FF
        if (head[0] == (byte) 0xFF && head[1] == (byte) 0xD8 && head[2] == (byte) 0xFF) {
            return new Sniff("jpg", "image/jpeg");
        }
        // PNG: 89 50 4E 47
        if (headLen >= 8 && head[0] == (byte) 0x89 && head[1] == 0x50
                && head[2] == 0x4E && head[3] == 0x47) {
            return new Sniff("png", "image/png");
        }
        // GIF: "GIF8"
        if (head[0] == 'G' && head[1] == 'I' && head[2] == 'F' && head[3] == '8') {
            return new Sniff("gif", "image/gif");
        }
        // PDF: "%PDF"
        if (head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F') {
            return new Sniff("pdf", "application/pdf");
        }
        // WEBP: "RIFF" .... "WEBP"
        if (headLen >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F'
                && head[3] == 'F' && head[8] == 'W' && head[9] == 'E'
                && head[10] == 'B' && head[11] == 'P') {
            return new Sniff("webp", "image/webp");
        }
        // MP4: bytes 4-7 are "ftyp"
        if (headLen >= 8 && head[4] == 'f' && head[5] == 't'
                && head[6] == 'y' && head[7] == 'p') {
            return new Sniff("mp4", "video/mp4");
        }
        // ZIP: "PK\x03\x04". An APK is a ZIP whose central directory
        // (in the tail) lists AndroidManifest.xml; any other ZIP stays "zip".
        if (head[0] == 'P' && head[1] == 'K' && head[2] == 0x03 && head[3] == 0x04) {
            if (tail != null && contains(tail, APK_MARKER)) {
                return new Sniff("apk", "application/vnd.android.package-archive");
            }
            return new Sniff("zip", "application/zip");
        }
        return null;
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        if (haystack == null || needle == null || needle.length == 0
                || haystack.length < needle.length) {
            return false;
        }
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    /** MIME type for a sniffed extension. */
    public static String mimeForExtension(String ext) {
        if (ext == null) {
            return "application/octet-stream";
        }
        switch (ext) {
            case "apk":
                return "application/vnd.android.package-archive";
            case "jpg":
                return "image/jpeg";
            case "png":
                return "image/png";
            case "gif":
                return "image/gif";
            case "pdf":
                return "application/pdf";
            case "webp":
                return "image/webp";
            case "mp4":
                return "video/mp4";
            case "zip":
                return "application/zip";
            default:
                return "application/octet-stream";
        }
    }
}

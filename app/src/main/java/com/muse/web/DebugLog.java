package com.muse.web;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * AI G v1.7.9 — log debug persisten (file, maks ~64 KB), seperti
 * Log debug di Multi Agen (tab Saya → Log debug). Tiap baris:
 * waktu + tag, mis. "12-08 22:13:01 [Kuota] ...".
 *
 * JANGAN pernah log isi cookie, token, atau password — hanya
 * panjangnya / statusnya. Dibaca di tab Saya → Log debug
 * (HomeActivity), dengan tombol HAPUS LOG dan TUTUP.
 *
 * Jangan spam: cukup peristiwa + error (kuota tiap tahap, grup
 * dibuat/dikirim, login gagal, error load halaman).
 */
public final class DebugLog {

    private static final String FILE = "ai_g_debug.log";
    private static final long MAX_BYTES = 64 * 1024;

    private DebugLog() {}

    public static synchronized void log(Context ctx, String tag, String msg) {
        if (ctx == null) return;
        try {
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date());
            String line = ts + " [" + tag + "] " + msg + "\n";
            File f = new File(ctx.getFilesDir(), FILE);
            if (f.exists() && f.length() > MAX_BYTES) {
                // putar log: simpan separuh terakhir saja
                String old = read(ctx);
                int cut = old.length() / 2;
                try (OutputStreamWriter w = new OutputStreamWriter(
                        new FileOutputStream(f, false), StandardCharsets.UTF_8)) {
                    w.write(old.substring(cut));
                }
            }
            try (OutputStreamWriter w = new OutputStreamWriter(
                    new FileOutputStream(f, true), StandardCharsets.UTF_8)) {
                w.write(line);
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized String read(Context ctx) {
        try {
            File f = new File(ctx.getFilesDir(), FILE);
            if (!f.exists()) return "(belum ada log)";
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            }
            return sb.length() == 0 ? "(belum ada log)" : sb.toString();
        } catch (Exception e) {
            return "(gagal baca log: " + e.getMessage() + ")";
        }
    }

    public static synchronized void clear(Context ctx) {
        try {
            //noinspection ResultOfMethodCallIgnored
            new File(ctx.getFilesDir(), FILE).delete();
        } catch (Exception ignored) {
        }
    }
}

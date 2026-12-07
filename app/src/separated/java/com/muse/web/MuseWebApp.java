package com.muse.web;

import android.app.Application;
import android.os.Build;
import android.webkit.WebView;

import java.io.BufferedReader;
import java.io.FileReader;

/**
 * Separated flavor only (src/separated).
 *
 * Sets a distinct WebView data directory suffix per process BEFORE any
 * WebView (or CookieManager) is touched in that process. Generic rule
 * (v1.4.2): suffix = the part after ":" in the process name, or
 * "main" for the main process:
 *   main process  -> "main"   (launcher + Muse/Google/Grok/Dola account 1)
 *   :flow process -> "flow"   (Google Flow account 1)
 *   :gemini proc. -> "gemini" (Gemini account 1)
 *   :muse2 proc.  -> "muse2"  (Muse account 2) — and so on for
 *   :muse3, :flow2, :flow3, :gemini2, :gemini3, :google2, :google3,
 *   :grok2, :grok3, :dola2, :dola3.
 *
 * That is what isolates each account's cookies/storage, so Muse AI 2
 * is a genuinely separate Muse login from Muse AI 1. Without a
 * distinct suffix per process, Android WebView shares one cookie jar
 * per app and the extra accounts would all open the same login (the
 * v1.4.1 bug the user reported).
 *
 * setDataDirectorySuffix exists only since API 28 (Android 9). On
 * Android 7/8 it is skipped, so on those old devices the extra
 * accounts fall back to the shared session — see BUILD-NOTES.md.
 * Nothing is faked: no manual cookie copying.
 */
public class MuseWebApp extends Application {

    /** Set once per process: setDataDirectorySuffix() is a no-op (or throws) once a WebView exists. */
    private static boolean sSuffixApplied = false;

    /**
     * v1.5.1: apply the suffix in attachBaseContext() — the earliest
     * app code in the process, BEFORE any ContentProvider (providers
     * run between attachBaseContext and onCreate) or library code can
     * initialise WebView and silently pin the shared data directory.
     * onCreate() keeps the call as a backup for the same reason.
     */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        applySuffix();
    }

    @Override
    public void onCreate() {
        applySuffix();
        // v1.6.9: the quota feature was removed — delete its stale
        // cache dir (filesDir/ai_g_quota, only ever held quota JSON +
        // pending-open flags, nothing else). Best-effort, never fatal.
        try {
            deleteRecursively(new java.io.File(getFilesDir(), "ai_g_quota"));
        } catch (Exception ignored) {
        }
        // v1.7.3: apply the saved proxy at startup, before any
        // WebView loads. Best-effort (never throws); each host
        // re-applies it before creating its WebView anyway.
        ProxySettings.apply(this);
        super.onCreate();
    }

    private static void deleteRecursively(java.io.File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            java.io.File[] kids = f.listFiles();
            if (kids != null) for (java.io.File k : kids) deleteRecursively(k);
        }
        f.delete();
    }

    private static synchronized void applySuffix() {
        // Suffix FIRST, before any WebView / CookieManager use.
        if (sSuffixApplied) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            String proc = getProcessNameCompat();
            if (proc != null) {
                // v1.4.2: suffix = process name after ":", else "main".
                // Works for :flow, :gemini and every account process
                // (:muse2, :flow3, :google2, ...).
                int colon = proc.lastIndexOf(':');
                String suffix = colon >= 0 ? proc.substring(colon + 1) : "main";
                if (suffix.isEmpty()) suffix = "main";
                try {
                    WebView.setDataDirectorySuffix(suffix);
                    sSuffixApplied = true;
                } catch (Exception ignored) {
                    // WebView already initialised in this process: the
                    // suffix cannot be applied any more. AccountSession
                    // detects this (suffixEffective) and the app falls
                    // back to the per-slot cookie swap instead.
                }
            }
        }
    }

    private static String getProcessNameCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Application.getProcessName();
        }
        // Pre-API-28 fallback: read /proc/self/cmdline.
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/cmdline"))) {
            String line = r.readLine();
            return line != null ? line.trim() : null;
        } catch (Exception ignored) {
            return null;
        }
    }
}

package com.muse.web;

import android.app.Application;
import android.os.Build;
import android.webkit.WebView;

import java.io.BufferedReader;
import java.io.FileReader;

/**
 * Combined flavor only (src/combined) — added in v1.4.2.
 *
 * The combined flavor previously used Android's default Application,
 * so it never set a WebView data directory suffix: every process
 * shared one cookie jar, which is why Muse AI 2/3 opened the same
 * login as Muse AI 1 (the v1.4.1 bug). Now, like the separated
 * flavor, it sets a distinct suffix per process BEFORE any WebView
 * (or CookieManager) is touched in that process. Generic rule:
 * suffix = the part after ":" in the process name, or "main":
 *   main process -> "main"  (all account-1 sites, shared Google
 *                    login for Flow/Gemini/Google — unchanged)
 *   :muse2 proc. -> "muse2" (Muse account 2) — and so on for
 *   :muse3, :flow2, :flow3, :gemini2, :gemini3, :google2, :google3,
 *   :grok2, :grok3, :dola2, :dola3.
 *
 * setDataDirectorySuffix exists only since API 28 (Android 9). On
 * Android 7/8 it is skipped, so on those old devices the extra
 * accounts fall back to the shared session — see BUILD-NOTES.md.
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

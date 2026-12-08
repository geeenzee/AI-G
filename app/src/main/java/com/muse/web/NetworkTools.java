package com.muse.web;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebSettings;
import android.webkit.WebView;

/**
 * AI G v1.7.7 (network patch) — small network helpers, shared by
 * both flavors (src/main).
 *
 * Why this exists (user test 2026-12-07 21:01 WIB): everything in
 * AI G loads slowly and downloads fail, on WiFi AND on mobile data
 * (desktop Chrome is fine), proxy OFF. Two root causes, both read
 * from the code, not guessed:
 *  1. Blob downloads have no timeout, no progress and no retry
 *     (see DownloadHelper) — a stalled read stays silent until a
 *     late failure toast.
 *  2. The WebView cache is never cleared anywhere (LOAD_DEFAULT in
 *     every host, Refresh is a plain cached reload, and MainActivity
 *     even notes "Deliberately NO session cleanup: no removeAll-
 *     Cookies, no clearCache"), so a stale/corrupt cache can make
 *     pages load slowly forever, with no remedy short of clearing
 *     app data — which would log the user out.
 * This class is the remedy for (2): cache tools that never touch
 * cookies or login, plus a one-line connection status for the
 * drawer's JARINGAN section. Proxy settings are NOT touched here
 * (ProxySettings stays exactly as the user set it — OFF by default).
 */
public final class NetworkTools {

    private NetworkTools() {}

    /**
     * One-line connection status for the Saya JARINGAN section, e.g.
     * "WiFi • internet OK • Proxy nonaktif" or
     * "Tidak ada koneksi • Proxy nonaktif".
     * "internet OK" means the network is validated (real internet),
     * not just connected to a router/hotspot.
     */
    public static String statusText(Context ctx) {
        String proxy = ProxySettings.isEnabled(ctx) ? "Proxy aktif" : "Proxy nonaktif";
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return "Status jaringan tidak diketahui • " + proxy;
            }
            Network n = cm.getActiveNetwork();
            if (n == null) {
                return "Tidak ada koneksi • " + proxy;
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null) {
                return "Terhubung • " + proxy;
            }
            String transport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    ? "WiFi"
                    : caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    ? "Data seluler"
                    : caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    ? "Kabel" : "Jaringan";
            boolean ok = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            return transport + " • "
                    + (ok ? "internet OK" : "terhubung, internet belum terverifikasi")
                    + " • " + proxy;
        } catch (Exception e) {
            return "Status jaringan tidak diketahui • " + proxy;
        }
    }

    /**
     * Clear the WebView cache (RAM + disk) and reload the page.
     * Cookies, DOM storage and login sessions are NOT touched —
     * clearing the cache cannot log the user out.
     */
    public static void clearCacheAndReload(WebView wv) {
        if (wv == null) {
            return;
        }
        try {
            wv.clearCache(true);
        } catch (Exception ignored) {
        }
        try {
            wv.reload();
        } catch (Exception ignored) {
        }
    }

    /**
     * v1.7.12 — bersihkan cache WebView dari tempat yang TIDAK
     * punya WebView (tab Saya): WebView sekali pakai di thread
     * utama membersihkan cache RAM + disk proses INI (proses utama
     * / akun 1). Cookie, DOM storage, dan login TIDAK disentuh.
     * Proses akun 2/3 punya cache sendiri — cache mereka dibersihkan
     * saat chat akun itu dibuka (tombol Refresh di chat memuat ulang
     * halaman). Tidak pernah throw.
     */
    public static void clearAppWebViewCache(final Context ctx) {
        try {
            new Handler(Looper.getMainLooper()).post(() -> {
                WebView wv = null;
                try {
                    wv = new WebView(ctx.getApplicationContext());
                    wv.clearCache(true);
                } catch (Exception ignored) {
                } finally {
                    if (wv != null) {
                        try {
                            wv.destroy();
                        } catch (Exception ignored) {
                        }
                    }
                }
            });
        } catch (Exception ignored) {
        }
    }

    /**
     * Reload bypassing the cache once. Cache mode returns to
     * LOAD_DEFAULT after 5 seconds, so later navigation inside the
     * page stays fast (cached) as before.
     */
    public static void forceReload(WebView wv) {
        if (wv == null) {
            return;
        }
        try {
            final WebSettings s = wv.getSettings();
            s.setCacheMode(WebSettings.LOAD_NO_CACHE);
            wv.reload();
            wv.postDelayed(() -> {
                try {
                    s.setCacheMode(WebSettings.LOAD_DEFAULT);
                } catch (Exception ignored) {
                }
            }, 5000);
        } catch (Exception ignored) {
        }
    }
}

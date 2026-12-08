package com.muse.web;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.HttpAuthHandler;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

/**
 * AI G v1.7.3 — PROXY settings (shared by both flavors, src/main).
 *
 * The user asked for a proxy input in AI G (like the "Ngewed Clone"
 * app in the Facebook Reel example: paste a proxy host/port/username/
 * password — e.g. a Ghost Proxies Japan residential endpoint — into
 * the app's Proxy Settings so the app's traffic goes through it).
 *
 * How it works:
 * - Settings live in a device-level SharedPreferences file
 *   ("aig_proxy") — NOT synced to Drive (proxy credentials must
 *   never leave the device, same as the Zee 3D toggle prefs).
 *   Default: proxy OFF, so an upgrade changes nothing until the
 *   user fills the form and taps "Simpan & terapkan proxy".
 * - Applying uses the official AndroidX WebKit API:
 *   ProxyController.setProxyOverride() with a ProxyConfig built
 *   from host:port. The override is APP-WIDE per process (every
 *   WebView in the process uses it — Muse, Flow, Gemini, Google
 *   and every account slot in that process). There is no per-site
 *   or per-account proxy: Android's ProxyController has no such
 *   granularity, and the drawer says so plainly.
 * - setProxyOverride is ASYNCHRONOUS: apply() takes a callback
 *   that runs on the main thread once the override has taken
 *   effect (or reports failure / unsupported). Callers that reload
 *   the page (the drawer) do it from that callback, so the reload
 *   really goes through the proxy.
 * - apply() is cheap to call repeatedly: it remembers the last
 *   config applied in THIS process (static key) and skips the
 *   call when nothing changed — so hosts can call it in onCreate
 *   AND onResume without reconfiguring the network stack every
 *   time. A settings change produces a new key, so the next
 *   apply() picks it up (including in other processes, which read
 *   the prefs file fresh — SharedPreferences re-reads the file
 *   when it changed on disk).
 * - Proxy authentication: WebView asks the app via
 *   WebViewClient.onReceivedHttpAuthRequest. answerAuth() supplies
 *   the saved username/password ONLY when the challenge host is
 *   the configured proxy host; every other host (site logins)
 *   falls through to the default handling (cancel) — the app
 *   never answers a site login with proxy credentials.
 * - Everything here is best-effort and never throws: an old
 *   WebView without PROXY_OVERRIDE support, or a
 *   ProxyController that is not ready yet, just logs and reports
 *   failure. The drawer then toasts (in Indonesian) that the
 *   proxy is not supported on this phone, instead of crashing.
 *
 * Honest limits (also stated in the drawer, in Indonesian):
 * - The proxy applies to ALL sites in AI G, not per site/account.
 * - A proxy does NOT guarantee bypassing any region block: the
 *   block may be tied to the account, not the IP. Nothing in this
 *   feature promises that.
 * - The first requests of a freshly created WebView can race the
 *   async override; the drawer reloads AFTER the applied callback,
 *   which is the exact path. Startup apply() runs before any
 *   WebView is created in the process, so the race is minimal
 *   there, but it is still best-effort by Android's API design.
 */
public final class ProxySettings {

    private static final String TAG = "AI G Proxy";
    private static final String PREFS = "aig_proxy";
    private static final String KEY_ENABLED = "proxy_enabled";
    private static final String KEY_HOST = "proxy_host";
    private static final String KEY_PORT = "proxy_port";
    private static final String KEY_USER = "proxy_user";
    private static final String KEY_PASS = "proxy_pass";

    /** Default port when the user leaves the Port field empty (Ghost Proxies uses 8080). */
    public static final int DEFAULT_PORT = 8080;

    /** Result of apply(): ok = the override was applied (or cleared); supported = this WebView supports proxy override at all. */
    public interface ApplyCallback {
        void onApplied(boolean ok, boolean supported);
    }

    /** Config key last applied in THIS process — setProxyOverride is async, so only re-apply on change. */
    private static String sLastAppliedKey = null;

    private ProxySettings() {
    }

    public static boolean isEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false);
    }

    public static String getHost(Context ctx) {
        String h = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HOST, "");
        return h == null ? "" : h;
    }

    public static int getPort(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_PORT, DEFAULT_PORT);
    }

    public static String getUsername(Context ctx) {
        String u = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_USER, "");
        return u == null ? "" : u;
    }

    public static String getPassword(Context ctx) {
        String p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PASS, "");
        return p == null ? "" : p;
    }

    /** Persist the whole proxy form at once (called by the Saya PROXY "Simpan" button). */
    public static void save(Context ctx, boolean enabled, String host, int port,
                            String user, String pass) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        e.putBoolean(KEY_ENABLED, enabled);
        e.putString(KEY_HOST, host == null ? "" : host.trim());
        e.putInt(KEY_PORT, port);
        e.putString(KEY_USER, user == null ? "" : user);
        e.putString(KEY_PASS, pass == null ? "" : pass);
        e.apply();
    }

    /** Does this device's WebView support the ProxyController override? */
    public static boolean isSupported() {
        try {
            return WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE);
        } catch (Exception ex) {
            Log.d(TAG, "isFeatureSupported gagal: " + ex);
            return false;
        }
    }

    /** Current saved config as a key ("off" or "on|host|port") — used to skip redundant applies. */
    private static String configKey(Context ctx) {
        if (!isEnabled(ctx)) return "off";
        String host = getHost(ctx);
        if (host == null || host.trim().isEmpty()) return "off";
        return "on|" + host.trim().toLowerCase() + "|" + getPort(ctx);
    }

    /** Apply the saved settings in this process (no-op if unchanged since the last apply here). */
    public static void apply(Context ctx) {
        apply(ctx, null);
    }

    /**
     * Apply the saved settings in this process, then run cb on the
     * main thread once the override has taken effect (or report
     * failure / unsupported). Never throws.
     */
    public static void apply(Context ctx, final ApplyCallback cb) {
        final Context appCtx = ctx.getApplicationContext();
        final boolean supported = isSupported();
        if (!supported) {
            Log.d(TAG, "Proxy override tidak didukung WebView ini.");
            if (cb != null) cb.onApplied(false, false);
            return;
        }
        final String key = configKey(appCtx);
        if (key.equals(sLastAppliedKey)) {
            if (cb != null) cb.onApplied(true, true);
            return;
        }
        final Handler main = new Handler(Looper.getMainLooper());
        final java.util.concurrent.Executor exec = r -> main.post(r);
        try {
            ProxyController controller = ProxyController.getInstance();
            if ("off".equals(key)) {
                controller.clearProxyOverride(exec, () -> {
                    sLastAppliedKey = "off";
                    Log.d(TAG, "Proxy dimatikan (clearProxyOverride).");
                    if (cb != null) cb.onApplied(true, true);
                });
            } else {
                String host = getHost(appCtx).trim();
                int port = getPort(appCtx);
                ProxyConfig config = new ProxyConfig.Builder()
                        .addProxyRule(host + ":" + port)
                        .build();
                controller.setProxyOverride(config, exec, () -> {
                    sLastAppliedKey = key;
                    Log.d(TAG, "Proxy aktif: " + host + ":" + port);
                    if (cb != null) cb.onApplied(true, true);
                });
            }
        } catch (Exception ex) {
            Log.d(TAG, "setProxyOverride gagal: " + ex);
            if (cb != null) cb.onApplied(false, true);
        }
    }

    /** True if this host is the configured proxy host (case-insensitive, ":port" stripped if present). */
    public static boolean isProxyHost(Context ctx, String host) {
        if (host == null) return false;
        String proxyHost = getHost(ctx);
        if (proxyHost == null || proxyHost.trim().isEmpty()) return false;
        String h = host.trim();
        int colon = h.lastIndexOf(':');
        if (colon > 0) h = h.substring(0, colon);
        return h.equalsIgnoreCase(proxyHost.trim());
    }

    /**
     * Answer a WebView HTTP-auth challenge. Returns true only when
     * the challenge came from the configured proxy host AND saved
     * credentials were supplied. Returns false for everything else
     * (proxy off, other host, no username saved) — the caller must
     * then fall back to the default handling, so a site login is
     * never answered with proxy credentials.
     */
    public static boolean answerAuth(Context ctx, HttpAuthHandler handler, String host) {
        if (!isEnabled(ctx)) return false;
        if (!isProxyHost(ctx, host)) return false;
        String user = getUsername(ctx);
        String pass = getPassword(ctx);
        if (user == null || user.isEmpty()) return false;
        try {
            handler.proceed(user, pass == null ? "" : pass);
            Log.d(TAG, "Proxy auth dijawab untuk " + host);
            return true;
        } catch (Exception ex) {
            Log.d(TAG, "handler.proceed gagal: " + ex);
            return false;
        }
    }
}

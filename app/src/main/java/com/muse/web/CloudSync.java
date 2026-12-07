package com.muse.web;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.format.DateFormat;
import android.util.Log;

import com.google.android.gms.auth.GoogleAuthUtil;
import com.google.android.gms.auth.UserRecoverableAuthException;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.common.api.Scope;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * AI G v1.5 — cloud sync of the workspace profile data.
 *
 * REAL implementation, not a stub: the workspace (site list, + SITE
 * additions, per-site account counts / active account / renamed
 * account names, last opened site, the two toggles) is stored as ONE
 * JSON file in the Google Drive **AppData folder** of the signed-in
 * Google account, via the Drive REST API v3 over plain HTTPS
 * (HttpURLConnection — no extra libraries). The AppData folder is
 * private to this app, tied to the Google account, survives
 * clear-data / uninstall / a new phone, and is only visible to AI G.
 *
 * What syncs: ONLY the workspace data above. What NEVER syncs:
 * site sessions / cookies / logins (Muse, Flow, Gemini, Google
 * sessions live in each device's WebView storage and cannot be
 * moved — on a new device the site list and names restore, but each
 * site must be logged into once again), and no password of any kind
 * (AI G never asks for or stores one).
 *
 * Activation — honest limit: this needs the user's Google Cloud
 * setup (see BUILD-NOTES.md §v1.5): an OAuth client ID for
 * com.muse.web / com.muse.web.sep with this build's SHA-1, the Drive
 * API enabled, and the drive.appdata scope granted at sign-in. Until
 * that exists, Google Sign-In fails with error 10 and every sync
 * call fails gracefully: the workspace simply stays local-only and
 * the drawer says so. Nothing is faked — a failed sync never
 * pretends it worked.
 *
 * Conflict rule (last-write-wins, by updated_at): pull applies the
 * cloud copy ONLY if its updated_at is newer than this device's last
 * push/pull; otherwise the local workspace is kept and the cloud
 * copy is left alone. Push always uploads the current local copy.
 * A local edit marks the workspace dirty (WorkspaceStore); pushes
 * are debounced to at most one per minute.
 */
public final class CloudSync {

    private static final String TAG = "AI_G_Sync";

    /** OAuth scope for the Drive AppData folder (also used for GoogleSignIn.requestPermissions). */
    public static final String DRIVE_APPDATA_SCOPE_URL =
            "https://www.googleapis.com/auth/drive.appdata";
    private static final String OAUTH_SCOPE = "oauth2:" + DRIVE_APPDATA_SCOPE_URL;

    /** v1.5.2: tokeninfo endpoint — asks Google which scopes a token actually carries. */
    private static final String TOKENINFO_URL = "https://oauth2.googleapis.com/tokeninfo";

    private static final String FILE_NAME = "ai_g_workspace.json";
    private static final int ENVELOPE_VERSION = 1;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final long PUSH_DEBOUNCE_MS = 60_000;

    private static final String SYNC_PREFS = "ai_g_sync_v15";

    private CloudSync() {}

    public interface Callback {
        /** Called on a background thread. ok=false means local-only, message explains why. */
        void onResult(boolean ok, String message);
    }

    // ---- sync metadata (per Google profile, in its own prefs file) ----

    private static SharedPreferences syncPrefs(Context ctx) {
        return ctx.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE);
    }

    private static String metaKey(Context ctx, String kind) {
        ProfileStore.Profile p = ProfileStore.getActiveProfile(ctx);
        String tag = p == null ? "none" : ProfileStore.profileTag(p.email);
        return "sync_" + tag + "_" + kind;
    }

    private static long getMetaLong(Context ctx, String kind, long def) {
        return syncPrefs(ctx).getLong(metaKey(ctx, kind), def);
    }

    private static void setMetaLong(Context ctx, String kind, long value) {
        syncPrefs(ctx).edit().putLong(metaKey(ctx, kind), value).apply();
    }

    private static void setMetaString(Context ctx, String kind, String value) {
        if (value == null) {
            syncPrefs(ctx).edit().remove(metaKey(ctx, kind)).apply();
        } else {
            syncPrefs(ctx).edit().putString(metaKey(ctx, kind), value).apply();
        }
    }

    private static String fmtTime(long epochMs) {
        if (epochMs <= 0) return "-";
        try {
            return DateFormat.format("dd/MM HH:mm", epochMs).toString();
        } catch (Exception e) {
            return "-";
        }
    }

    /**
     * v1.5.1 — set when Drive answers 401/403: the cached token was
     * issued before the Drive scope existed/was granted, and
     * GoogleAuthUtil keeps returning it. The login screen then
     * re-asks for the Drive scope on the next Google sign-in
     * (LoginActivity), instead of the app showing the same 403
     * forever. App-wide (not per site): one flag per Google profile.
     */
    public static boolean needsDriveReconsent(Context ctx) {
        return syncPrefs(ctx).getBoolean(metaKey(ctx, "needs_drive_reconsent"), false);
    }

    public static void setNeedsDriveReconsent(Context ctx, boolean value) {
        syncPrefs(ctx).edit().putBoolean(metaKey(ctx, "needs_drive_reconsent"), value).apply();
    }

    /**
     * v1.5.2 — LIVE Drive-consent check: read the granted scopes off
     * the currently signed-in Google account instead of trusting a
     * stored flag. The v1.5.1 flag lives in SharedPreferences, which
     * is wiped by clear-data, and hasPermissions() can say true
     * while the GoogleAuthUtil token still lacks the Drive scope —
     * that is exactly the loop the user was stuck in (popup tapped,
     * still 403). The drawer status line uses this live answer.
     */
    public static boolean hasDriveScopeLive(Context ctx) {
        try {
            com.google.android.gms.auth.api.signin.GoogleSignInAccount acct =
                    GoogleSignIn.getLastSignedInAccount(ctx);
            if (acct == null) return false;
            return GoogleSignIn.hasPermissions(acct, new Scope(DRIVE_APPDATA_SCOPE_URL));
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * v1.5.2 — ask Google which scopes a token actually carries
     * (tokeninfo endpoint). Called only when Drive answers 401/403,
     * so the drawer can show the REAL reason instead of a blind
     * "403, coba lagi". Best effort: never throws. The short scope
     * names are stored in sync prefs ("token_scopes") and shown by
     * statusText(); the full list is returned to the caller.
     */
    private static String diagnoseTokenScopes(Context ctx, String token) {
        try {
            String urlStr = TOKENINFO_URL + "?access_token="
                    + URLEncoder.encode(token, "UTF-8");
            HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(10_000);
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (in != null) {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                }
            }
            if (code < 200 || code >= 300) return null;
            JSONObject o = new JSONObject(sb.toString());
            String scope = o.optString("scope", null);
            if (scope == null || scope.isEmpty()) return null;
            String[] parts = scope.split("\\s+");
            StringBuilder shortScopes = new StringBuilder();
            for (String part : parts) {
                int slash = part.lastIndexOf('/');
                String name = slash >= 0 ? part.substring(slash + 1) : part;
                if (shortScopes.length() > 0) shortScopes.append(' ');
                shortScopes.append(name);
            }
            String result = shortScopes.toString();
            setMetaString(ctx, "token_scopes", result);
            return result;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** One-line sync status for the workspace drawer. Never claims cloud when it is not. */
    public static String statusText(Context ctx) {
        ProfileStore.Profile p = ProfileStore.getActiveProfile(ctx);
        if (p == null) return "Sinkronisasi: belum login.";
        if (!p.isGoogle()) {
            return "Sinkronisasi: profil email — hanya tersimpan lokal di perangkat ini.";
        }
        String err = syncPrefs(ctx).getString(metaKey(ctx, "last_error"), null);
        long lastOk = getMetaLong(ctx, "last_ok", 0);
        if (lastOk > 0) {
            String s = "Sinkronisasi cloud: aktif — terakhir " + fmtTime(lastOk);
            if (err != null) s += " (terakhir gagal: " + err + ")";
            return s;
        }
        if (err != null) {
            // v1.5.2: show the diagnosed token scopes (stored by
            // diagnoseTokenScopes on the last 401/403) and the live
            // consent state, so a failure says WHY instead of
            // repeating the same generic 403 line.
            String s = "Sinkronisasi cloud: belum aktif — " + err
                    + ". Data tetap tersimpan lokal.";
            String scopes = syncPrefs(ctx).getString(metaKey(ctx, "token_scopes"), null);
            if (scopes != null && !scopes.isEmpty()) {
                s += " Token scope: " + scopes + ".";
            }
            if (!hasDriveScopeLive(ctx)) {
                s += " Drive belum diizinkan di akun ini — pencet \"Izinkan Drive\".";
            }
            return s;
        }
        return "Sinkronisasi cloud: belum pernah tersinkron.";
    }

    // ---- public entry points (all run on a background thread) ----

    /** Push the local workspace to the cloud if it changed (debounced to 1/min). */
    public static void pushIfDirty(Context ctx) {
        if (!WorkspaceStore.isDirty(ctx)) return;
        long lastPush = getMetaLong(ctx, "last_push", 0);
        if (System.currentTimeMillis() - lastPush < PUSH_DEBOUNCE_MS) return;
        pushAsync(ctx, (ok, msg) -> Log.i(TAG, "pushIfDirty: " + ok + " " + msg));
    }

    /** Upload the current local workspace now. */
    public static void pushAsync(final Context ctx, final Callback cb) {
        new Thread(() -> {
            try {
                String result = pushNow(ctx.getApplicationContext());
                if (cb != null) cb.onResult(true, result);
            } catch (Exception e) {
                String msg = shortError(e);
                setMetaString(ctx, "last_error", msg);
                if (cb != null) cb.onResult(false, msg);
            }
        }).start();
    }

    /** Download the cloud copy and apply it if it is newer than local. */
    public static void pullAsync(final Context ctx, final Callback cb) {
        new Thread(() -> {
            try {
                String result = pullNow(ctx.getApplicationContext());
                if (cb != null) cb.onResult(true, result);
            } catch (Exception e) {
                String msg = shortError(e);
                setMetaString(ctx, "last_error", msg);
                if (cb != null) cb.onResult(false, msg);
            }
        }).start();
    }

    /** Pull (apply if newer) then push — the "Sinkronkan sekarang" button. */
    public static void syncNow(final Context ctx, final Callback cb) {
        new Thread(() -> {
            Context app = ctx.getApplicationContext();
            try {
                String pulled = pullNow(app);
                String pushed = pushNow(app);
                if (cb != null) cb.onResult(true, pulled + " " + pushed);
            } catch (Exception e) {
                String msg = shortError(e);
                setMetaString(ctx, "last_error", msg);
                if (cb != null) cb.onResult(false, msg);
            }
        }).start();
    }

    // ---- core (background thread only) ----

    private static String pushNow(Context ctx) throws Exception {
        ProfileStore.Profile p = requireGoogleProfile(ctx);
        String token = getToken(ctx, p.email);
        String envelope = buildEnvelope(ctx, p.email);
        String fileId = findFileId(ctx, token);
        if (fileId == null) {
            uploadNew(ctx, token, envelope);
        } else {
            uploadUpdate(ctx, token, fileId, envelope);
        }
        long now = System.currentTimeMillis();
        setMetaLong(ctx, "last_push", now);
        setMetaLong(ctx, "last_ok", now);
        setMetaString(ctx, "last_error", null);
        setNeedsDriveReconsent(ctx, false); // v1.5.1: sync works again, consent is fine now
        WorkspaceStore.clearDirty(ctx);
        return "Workspace tersimpan ke cloud.";
    }

    private static String pullNow(Context ctx) throws Exception {
        ProfileStore.Profile p = requireGoogleProfile(ctx);
        String token = getToken(ctx, p.email);
        String fileId = findFileId(ctx, token);
        if (fileId == null) return "Belum ada data cloud — memakai workspace lokal.";
        String body = downloadFile(ctx, token, fileId);
        JSONObject env = new JSONObject(body);
        if (env.optInt("version", 0) != ENVELOPE_VERSION) {
            throw new Exception("format cloud tidak dikenal (v" + env.optInt("version", 0) + ")");
        }
        long remoteUpdated = env.optLong("updated_at", 0);
        long localStamp = Math.max(
                getMetaLong(ctx, "last_push", 0),
                getMetaLong(ctx, "last_pull", 0));
        if (remoteUpdated <= localStamp && localStamp > 0) {
            setMetaLong(ctx, "last_pull", System.currentTimeMillis());
            return "Workspace lokal sudah yang terbaru.";
        }
        JSONObject workspace = env.optJSONObject("workspace");
        if (workspace == null) throw new Exception("data cloud rusak (tanpa workspace)");
        if (!WorkspaceStore.applyWorkspaceJson(ctx, workspace.toString())) {
            throw new Exception("gagal menerapkan data cloud");
        }
        long now = System.currentTimeMillis();
        setMetaLong(ctx, "last_pull", now);
        setMetaLong(ctx, "last_ok", now);
        setMetaString(ctx, "last_error", null);
        setNeedsDriveReconsent(ctx, false); // v1.5.1: sync works again
        return "Workspace dipulihkan dari cloud.";
    }

    private static ProfileStore.Profile requireGoogleProfile(Context ctx) throws Exception {
        ProfileStore.Profile p = ProfileStore.getActiveProfile(ctx);
        if (p == null) throw new Exception("belum login");
        if (!p.isGoogle()) {
            throw new Exception("profil email tidak tersinkron ke cloud — login dengan Google untuk sinkronisasi");
        }
        return p;
    }

    /** OAuth2 access token for the drive.appdata scope. Throws UserRecoverableAuthException if consent is needed. */
    private static String getToken(Context ctx, String email) throws Exception {
        try {
            String token = GoogleAuthUtil.getToken(ctx, email, OAUTH_SCOPE);
            if (token == null || token.isEmpty()) throw new Exception("token Google kosong");
            return token;
        } catch (UserRecoverableAuthException e) {
            // Consent screen for the Drive scope — the user must grant it
            // once (LoginActivity requests it at sign-in; if it still
            // comes up here, sync stays local and the drawer says so).
            throw new Exception("butuh izin Google Drive — keluar lalu masuk lagi dengan Google");
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("BadAuthentication")) {
                throw new Exception("akun Google belum terdaftar untuk aplikasi ini (butuh setup OAuth — lihat BUILD-NOTES)");
            }
            throw e;
        }
    }

    private static String buildEnvelope(Context ctx, String email) throws Exception {
        JSONObject env = new JSONObject();
        env.put("version", ENVELOPE_VERSION);
        env.put("email", email);
        env.put("updated_at", System.currentTimeMillis());
        env.put("workspace", new JSONObject(WorkspaceStore.dumpWorkspaceJson(ctx)));
        return env.toString();
    }

    // ---- Drive REST v3 (AppData folder) ----

    private static String findFileId(Context ctx, String token) throws Exception {
        String q = "name='" + FILE_NAME + "'";
        String url = "https://www.googleapis.com/drive/v3/files"
                + "?q=" + URLEncoder.encode(q, "UTF-8")
                + "&spaces=" + URLEncoder.encode("appDataFolder", "UTF-8")
                + "&fields=" + URLEncoder.encode("files(id,modifiedTime)", "UTF-8");
        String body = http(ctx, token, "GET", url, null, null);
        JSONObject o = new JSONObject(body);
        JSONArray files = o.optJSONArray("files");
        if (files == null || files.length() == 0) return null;
        return files.optJSONObject(0).optString("id", null);
    }

    private static String downloadFile(Context ctx, String token, String fileId) throws Exception {
        String url = "https://www.googleapis.com/drive/v3/files/"
                + URLEncoder.encode(fileId, "UTF-8") + "?alt=media";
        return http(ctx, token, "GET", url, null, null);
    }

    /** First upload: multipart/related (metadata + media). */
    private static void uploadNew(Context ctx, String token, String json) throws Exception {
        String boundary = "ai_g_boundary";
        StringBuilder sb = new StringBuilder();
        sb.append("--").append(boundary).append("\r\n");
        sb.append("Content-Type: application/json; charset=UTF-8\r\n\r\n");
        JSONObject meta = new JSONObject();
        meta.put("name", FILE_NAME);
        JSONArray parents = new JSONArray();
        parents.put("appDataFolder");
        meta.put("parents", parents);
        sb.append(meta.toString()).append("\r\n");
        sb.append("--").append(boundary).append("\r\n");
        sb.append("Content-Type: application/json\r\n\r\n");
        sb.append(json).append("\r\n");
        sb.append("--").append(boundary).append("--");
        byte[] body = sb.toString().getBytes(StandardCharsets.UTF_8);
        http(ctx, token, "POST",
                "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",
                "multipart/related; boundary=" + boundary, body);
    }

    /** Update an existing file: POST + X-HTTP-Method-Override (PATCH is unreliable on old HttpURLConnection). */
    private static void uploadUpdate(Context ctx, String token, String fileId, String json) throws Exception {
        String url = "https://www.googleapis.com/upload/drive/v3/files/"
                + URLEncoder.encode(fileId, "UTF-8") + "?uploadType=media";
        HttpURLConnection c = open(token, "POST", url);
        c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
        c.setRequestProperty("Content-Type", "application/json");
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(body.length);
        c.setDoOutput(true);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body);
        }
        readResponse(ctx, c, token);
    }

    private static HttpURLConnection open(String token, String method, String urlStr) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(CONNECT_TIMEOUT_MS);
        c.setReadTimeout(READ_TIMEOUT_MS);
        c.setRequestProperty("Authorization", "Bearer " + token);
        return c;
    }

    private static String http(Context ctx, String token, String method, String urlStr,
                               String contentType, byte[] body) throws Exception {
        HttpURLConnection c = open(token, method, urlStr);
        if (contentType != null) c.setRequestProperty("Content-Type", contentType);
        if (body != null) {
            c.setFixedLengthStreamingMode(body.length);
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body);
            }
        }
        return readResponse(ctx, c, token);
    }

    private static String readResponse(Context ctx, HttpURLConnection c, String token) throws Exception {
        int code = c.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
        }
        if (code < 200 || code >= 300) {
            String detail = sb.toString();
            if (code == 401 || code == 403) {
                // v1.5.1: the cached token was issued before the Drive
                // scope was granted (scopes were only added in Cloud
                // later), and GoogleAuthUtil keeps handing out the
                // same token. Invalidate it so the next sign-in gets
                // a fresh one, and flag re-consent so the login
                // screen re-asks for the Drive scope instead of the
                // app showing the same 403 forever.
                // v1.5.2: find out WHY first — the Drive error body
                // was swallowed here before, and the token's scopes
                // were never checked, so every failure looked the
                // same. Now the detail + the token's real scopes go
                // into the message (and the scopes are stored for
                // the drawer status line).
                String scopes = null;
                if (ctx != null && token != null) {
                    scopes = diagnoseTokenScopes(ctx, token);
                    try { GoogleAuthUtil.invalidateToken(ctx, token); } catch (Exception ignored) {}
                    try { setNeedsDriveReconsent(ctx, true); } catch (Exception ignored) {}
                }
                String why = detail;
                if (why.length() > 160) why = why.substring(0, 160);
                String msg = "Google menolak akses Drive (" + code + ")"
                        + (why.isEmpty() ? "" : ": " + why)
                        + (scopes != null ? " Token scope: " + scopes + "." : "")
                        + " Token lama sudah dihapus — pencet \"Izinkan Drive\" di drawer, "
                        + "izinkan, lalu Sinkronkan.";
                throw new Exception(msg);
            }
            if (detail.length() > 160) detail = detail.substring(0, 160);
            throw new Exception("Drive HTTP " + code + (detail.isEmpty() ? "" : ": " + detail));
        }
        return sb.toString();
    }

    private static String shortError(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        if (m.length() > 200) m = m.substring(0, 200);
        Log.w(TAG, "sync failed: " + m);
        return m;
    }
}

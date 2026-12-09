package com.muse.web;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * AI G v1.4 — workspace persistence (SharedPreferences, no server).
 * v1.5: the file is PER PROFILE (see ProfileStore.workspacePrefsName)
 * — switching Google account switches the whole workspace. First
 * login migrates the v1.4.2 file ("ai_g_workspace_v14") into the new
 * profile, so upgrading loses nothing.
 *
 * Stores: which sites are in the workspace, how many account slots
 * each site has and which one is active, the last opened site, and
 * the two workspace toggles ("Layar nyala" / "Upload tetap jalan").
 * Sessions themselves are NOT stored here — they live in the WebView
 * cookies/storage exactly as in v1.1–v1.3 (nothing is cleared on exit).
 * dumpWorkspaceJson / applyWorkspaceJson expose the same data for
 * CloudSync (Drive AppData) — again, sessions are never included.
 */
public final class WorkspaceStore {

    private static final String PREFS = "ai_g_workspace_v14";
    private static final String KEY_ADDED = "added_sites";
    private static final String KEY_LAST_SITE = "last_site";
    private static final String KEY_KEEP_SCREEN = "keep_screen_on";
    private static final String KEY_WAKE_LOCK = "wake_lock_enabled";
    /** Set in a profile file once the v1.4.2 data has been copied into it. */
    private static final String KEY_MIGRATED_V15 = "_migrated_v15";
    /** Set whenever workspace data changes, cleared after a cloud push. */
    private static final String KEY_DIRTY = "_dirty";

    /**
     * v1.7.12 — max account slots per site: 10 (dulu 3). User minta
     * tidak ada batas; "tanpa batas" sungguhan tidak mungkin karena
     * tiap slot butuh proses Android sendiri (satu activity-alias
     * per (site, slot) di manifest — slot 4–10 lewat SlotActivity
     * generik). 10 adalah batas praktis yang jujur: tidak ada yang
     * akan menambah 10 akun per site, dan semua teks UI memakai
     * konstanta ini (tidak ada lagi "maks 3" yang hardcode).
     */
    public static final int MAX_ACCOUNTS_PER_SITE = 10;

    // ---- v1.5.1: cross-process account state -------------------------
    // Android SharedPreferences are cached per process and NEVER
    // refresh, so an active-account change written in the main process
    // was invisible in the :muse2 process (and vice versa): the drawer
    // kept showing the old "Aktif" chip and MainActivity.onNewIntent
    // re-opened the wrong account. Account count / active slot / names
    // are therefore ALSO mirrored into tiny files under filesDir and
    // always read fresh from disk; prefs remain the store of record
    // for cloud sync (dumpWorkspaceJson). File reads are a few bytes
    // and safe to call on the UI thread.
    private static File acctFile(Context ctx, String name) {
        File dir = new File(ctx.getFilesDir(), "ai_g_acct");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, name);
    }

    private static String readAcctFile(Context ctx, String name) {
        try {
            File f = acctFile(ctx, name);
            if (!f.exists()) return null;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), StandardCharsets.UTF_8))) {
                return r.readLine();
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void writeAcctFile(Context ctx, String name, String value) {
        try {
            File dir = new File(ctx.getFilesDir(), "ai_g_acct");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File tmp = new File(dir, name + ".tmp");
            try (OutputStreamWriter w = new OutputStreamWriter(
                    new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                w.write(value == null ? "" : value);
            }
            // Atomic replace so a reader in another process never sees a half-written file.
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(acctFile(ctx, name));
        } catch (Exception ignored) {
        }
    }

    private static void deleteAcctFile(Context ctx, String name) {
        try {
            //noinspection ResultOfMethodCallIgnored
            acctFile(ctx, name).delete();
        } catch (Exception ignored) {
        }
    }

    private static int readAcctInt(Context ctx, String name, int def) {
        String s = readAcctFile(ctx, name);
        if (s == null) return def;
        try { return Integer.parseInt(s.trim()); } catch (Exception ignored) { return def; }
    }

    /** Intent extra: which site to open (separated flavor navigation). */
    public static final String EXTRA_SITE_ID = "com.muse.web.EXTRA_SITE_ID";
    /** Intent extra: open the site's account-chooser page instead of its home. */
    public static final String EXTRA_ACCOUNT_CHOOSER = "com.muse.web.EXTRA_ACCOUNT_CHOOSER";

    private WorkspaceStore() {}

    /**
     * v1.5 — the workspace file follows the ACTIVE profile, so each
     * Google account has its own workspace. No active profile →
     * the legacy v1.4.2 file. On first use of a profile file, the
     * legacy v1.4.2 data is copied in once (upgrade migration).
     */
    private static SharedPreferences prefs(Context ctx) {
        String name = ProfileStore.workspacePrefsName(ctx);
        SharedPreferences p = ctx.getSharedPreferences(name, Context.MODE_PRIVATE);
        if (!PREFS.equals(name) && !p.getBoolean(KEY_MIGRATED_V15, false)) {
            migrateFromLegacy(ctx, p);
        }
        return p;
    }

    private static void migrateFromLegacy(Context ctx, SharedPreferences target) {
        SharedPreferences legacy = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = target.edit();
        for (java.util.Map.Entry<String, ?> entry : legacy.getAll().entrySet()) {
            putValue(e, entry.getKey(), entry.getValue());
        }
        e.putBoolean(KEY_MIGRATED_V15, true);
        e.apply();
    }

    private static void putValue(SharedPreferences.Editor e, String key, Object value) {
        if (value instanceof String) e.putString(key, (String) value);
        else if (value instanceof java.util.Set) {
            //noinspection unchecked
            e.putStringSet(key, new LinkedHashSet<>((java.util.Set<String>) value));
        }
        else if (value instanceof Integer) e.putInt(key, (Integer) value);
        else if (value instanceof Boolean) e.putBoolean(key, (Boolean) value);
        else if (value instanceof Long) e.putLong(key, (Long) value);
        else if (value instanceof Float) e.putFloat(key, (Float) value);
    }

    /** True if the workspace changed since the last cloud push. */
    public static boolean isDirty(Context ctx) {
        return prefs(ctx).getBoolean(KEY_DIRTY, false);
    }

    public static void markDirty(Context ctx) {
        prefs(ctx).edit().putBoolean(KEY_DIRTY, true).apply();
    }

    public static void clearDirty(Context ctx) {
        prefs(ctx).edit().putBoolean(KEY_DIRTY, false).apply();
    }

    /**
     * Whole workspace as JSON (for CloudSync). Internal keys
     * (_migrated_v15, _dirty) are excluded. No sessions / cookies.
     */
    public static String dumpWorkspaceJson(Context ctx) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            for (java.util.Map.Entry<String, ?> entry : prefs(ctx).getAll().entrySet()) {
                String key = entry.getKey();
                if (KEY_MIGRATED_V15.equals(key) || KEY_DIRTY.equals(key)) continue;
                Object v = entry.getValue();
                if (v instanceof java.util.Set) {
                    org.json.JSONArray arr = new org.json.JSONArray();
                    for (String s : (java.util.Set<String>) v) arr.put(s);
                    o.put(key, arr);
                } else {
                    o.put(key, v);
                }
            }
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    /**
     * Replace the workspace with a JSON dump (from CloudSync pull).
     * Returns false if the JSON is unusable — the local workspace is
     * then left untouched.
     */
    public static boolean applyWorkspaceJson(Context ctx, String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            SharedPreferences p = prefs(ctx);
            SharedPreferences.Editor e = p.edit();
            e.clear();
            java.util.Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Object v = o.get(key);
                if (v instanceof org.json.JSONArray) {
                    LinkedHashSet<String> set = new LinkedHashSet<>();
                    org.json.JSONArray arr = (org.json.JSONArray) v;
                    for (int i = 0; i < arr.length(); i++) set.add(arr.optString(i));
                    e.putStringSet(key, set);
                } else if (v instanceof Integer) {
                    e.putInt(key, (Integer) v);
                } else if (v instanceof Boolean) {
                    e.putBoolean(key, (Boolean) v);
                } else if (v instanceof Long) {
                    e.putLong(key, (Long) v);
                } else if (v instanceof Double) {
                    e.putFloat(key, ((Double) v).floatValue());
                } else if (v instanceof String) {
                    e.putString(key, (String) v);
                }
            }
            e.putBoolean(KEY_MIGRATED_V15, true);
            e.putBoolean(KEY_DIRTY, false);
            e.apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String accountCountKey(String siteId) {
        return "accounts_" + siteId;
    }

    private static String activeAccountKey(String siteId) {
        return "active_account_" + siteId;
    }

    /** Added sites, in catalog order (defaults: Muse, Flow, Gemini, Google). */
    public static List<SiteCatalog.Site> getAddedSites(Context ctx) {
        Set<String> stored = prefs(ctx).getStringSet(KEY_ADDED, null);
        List<SiteCatalog.Site> out = new ArrayList<>();
        if (stored == null) {
            for (String id : SiteCatalog.DEFAULT_SITE_IDS) {
                SiteCatalog.Site s = SiteCatalog.byId(id);
                if (s != null) out.add(s);
            }
            return out;
        }
        for (SiteCatalog.Site s : SiteCatalog.ALL) {
            if (stored.contains(s.id)) out.add(s);
        }
        if (out.isEmpty()) {
            // Never leave the workspace empty.
            SiteCatalog.Site muse = SiteCatalog.byId("muse");
            if (muse != null) out.add(muse);
        }
        return out;
    }

    public static boolean isAdded(Context ctx, String siteId) {
        for (SiteCatalog.Site s : getAddedSites(ctx)) {
            if (s.id.equals(siteId)) return true;
        }
        return false;
    }

    /** Sites from the catalog that are NOT in the workspace yet. */
    public static List<SiteCatalog.Site> getNotAddedSites(Context ctx) {
        List<SiteCatalog.Site> out = new ArrayList<>();
        for (SiteCatalog.Site s : SiteCatalog.ALL) {
            if (!isAdded(ctx, s.id)) out.add(s);
        }
        return out;
    }

    public static void addSite(Context ctx, String siteId) {
        Set<String> stored = new LinkedHashSet<>(
                prefs(ctx).getStringSet(KEY_ADDED, new LinkedHashSet<String>()));
        if (stored.isEmpty()) {
            for (String id : SiteCatalog.DEFAULT_SITE_IDS) stored.add(id);
        }
        stored.add(siteId);
        prefs(ctx).edit().putStringSet(KEY_ADDED, stored).apply();
        markDirty(ctx);
    }

    /**
     * v1.7.11 — AKUN HANTU: jumlah slot sebuah site defaultnya 0, bukan 1.
     * Dulu default 1 (dan min clamp 1): semua site yang ada di workspace
     * (Muse, Flow, Gemini, GPT, Google — semuanya default-added) selalu
     * menampilkan kartu "AI 1" walau user TIDAK PERNAH menambah akun di
     * sana. Sekarang provider yang belum ditambah user menampilkan
     * keadaan kosong ("Belum ada akun…") dan akun baru hanya muncul
     * setelah user mengetuk + (addAccount). Fresh read (lihat catatan
     * v1.5.1 di atas).
     */
    public static int getAccountCount(Context ctx, String siteId) {
        int fromFile = readAcctInt(ctx, "count_" + siteId, -1);
        int n = fromFile >= 0 ? fromFile : prefs(ctx).getInt(accountCountKey(siteId), 0);
        return Math.max(0, Math.min(MAX_ACCOUNTS_PER_SITE, n));
    }

    /** v1.7.11 — set jumlah slot sebuah site (0..3), prefs + file mirror. */
    public static void setAccountCount(Context ctx, String siteId, int n) {
        int v = Math.max(0, Math.min(MAX_ACCOUNTS_PER_SITE, n));
        prefs(ctx).edit().putInt(accountCountKey(siteId), v).apply();
        writeAcctFile(ctx, "count_" + siteId, String.valueOf(v));
        markDirty(ctx);
    }

    /**
     * v1.7.11 — migrasi satu kali: hapus kartu akun HANTU dari daftar.
     * User 2026-12-09 melaporkan tidak pernah menambah agent selain
     * Muse, tapi Flow/Gemini/GPT/Google menampilkan "AI 1" (efek
     * default count=1 di versi lama). Migrasi ini menyetel count=0
     * untuk semua site SELAIN Muse; Muse dibiarkan apa adanya (akun
     * asli user: Muse AI 1 + AI 2). SESI TIDAK DIHAPUS — cookie/storage
     * WebView (dan data dir akun 2/3) tetap di tempatnya, jadi kalau
     * user menambah site itu lagi lewat +, login lamanya langsung
     * kembali. Dijalankan sekali (marker file), idempotent.
     */
    public static void migrateGhostAccountsV1711(Context ctx) {
        if (readAcctFile(ctx, "migrated_ghost_v1711") != null) return;
        writeAcctFile(ctx, "migrated_ghost_v1711", "1");
        for (SiteCatalog.Site s : SiteCatalog.ALL) {
            if ("muse".equals(s.id)) continue;
            setAccountCount(ctx, s.id, 0);
        }
    }

    /** Adds one account slot; returns the new slot index, or -1 at the cap. */
    public static int addAccount(Context ctx, String siteId) {
        int n = getAccountCount(ctx, siteId);
        if (n >= MAX_ACCOUNTS_PER_SITE) return -1;
        prefs(ctx).edit().putInt(accountCountKey(siteId), n + 1).apply();
        writeAcctFile(ctx, "count_" + siteId, String.valueOf(n + 1));
        markDirty(ctx);
        return n; // 0-based index of the new slot
    }

    private static String accountNameKey(String siteId, int index) {
        return "account_name_" + siteId + "_" + index;
    }

    /**
     * v1.4.2 — user-renamable account names (ALL sites, not just Muse).
     * Default is "<Short> AI <n>" (e.g. "Muse AI 1", "Flow AI 2").
     * A renamed name is persisted; an empty name reverts to the default.
     */
    public static String getAccountName(Context ctx, String siteId, int index) {
        SiteCatalog.Site site = SiteCatalog.byId(siteId);
        String def = site != null
                ? site.shortName + " AI " + (index + 1)
                : "Akun " + (index + 1);
        String saved = readAcctFile(ctx, "name_" + siteId + "_" + index);
        if (saved == null) saved = prefs(ctx).getString(accountNameKey(siteId, index), null);
        return (saved == null || saved.trim().isEmpty()) ? def : saved.trim();
    }

    /** Save a renamed account name (max 30 chars); empty/null reverts to default. */
    public static void setAccountName(Context ctx, String siteId, int index, String name) {
        String key = accountNameKey(siteId, index);
        if (name == null || name.trim().isEmpty()) {
            prefs(ctx).edit().remove(key).apply();
            deleteAcctFile(ctx, "name_" + siteId + "_" + index);
            markDirty(ctx);
            return;
        }
        String v = name.trim();
        if (v.length() > 30) v = v.substring(0, 30);
        prefs(ctx).edit().putString(key, v).apply();
        writeAcctFile(ctx, "name_" + siteId + "_" + index, v);
        markDirty(ctx);
    }

    /**
     * v1.7.14 — pindahkan nama custom akun dari slot `from` ke slot
     * `to` (saat hapus akun lalu slot di atasnya geser turun).
     * Hanya nama MENTAH yang dipindah: kalau slot asal tidak punya
     * nama custom, nama custom slot tujuan ikut dihapus (kembali ke
     * default "&lt;Short&gt; AI &lt;n&gt;" — JANGAN menulis nama default
     * slot asal ke slot tujuan, angkanya jadi salah).
     */
    public static void moveAccountName(Context ctx, String siteId, int from, int to) {
        if (from == to) return;
        String raw = readAcctFile(ctx, "name_" + siteId + "_" + from);
        if (raw == null) raw = prefs(ctx).getString(accountNameKey(siteId, from), null);
        setAccountName(ctx, siteId, to, raw);
        setAccountName(ctx, siteId, from, null);
    }

    /** Active account slot index for a site (default 0 = account 1). Fresh read (see v1.5.1 note above). */
    public static int getActiveAccount(Context ctx, String siteId) {
        int fromFile = readAcctInt(ctx, "active_" + siteId, -1);
        int n = fromFile >= 0 ? fromFile : prefs(ctx).getInt(activeAccountKey(siteId), 0);
        return Math.max(0, Math.min(getAccountCount(ctx, siteId) - 1, n));
    }

    public static void setActiveAccount(Context ctx, String siteId, int index) {
        int v = Math.max(0, Math.min(getAccountCount(ctx, siteId) - 1, index));
        prefs(ctx).edit().putInt(activeAccountKey(siteId), v).apply();
        writeAcctFile(ctx, "active_" + siteId, String.valueOf(v));
        markDirty(ctx);
    }

    public static String getLastSite(Context ctx) {
        String id = prefs(ctx).getString(KEY_LAST_SITE, "muse");
        return SiteCatalog.byId(id) != null ? id : "muse";
    }

    public static void setLastSite(Context ctx, String siteId) {
        if (SiteCatalog.byId(siteId) != null) {
            prefs(ctx).edit().putString(KEY_LAST_SITE, siteId).apply();
            markDirty(ctx);
        }
    }

    /** "Layar nyala" — OFF by default (no battery drain). */
    public static boolean isKeepScreenOn(Context ctx) {
        return prefs(ctx).getBoolean(KEY_KEEP_SCREEN, false);
    }

    public static void setKeepScreenOn(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_KEEP_SCREEN, on).apply();
        markDirty(ctx);
    }

    /** "Upload tetap jalan" (WAKE_LOCK) — ON by default, Flow only. */
    public static boolean isWakeLockEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_WAKE_LOCK, true);
    }

    public static void setWakeLockEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_WAKE_LOCK, on).apply();
        markDirty(ctx);
    }
}

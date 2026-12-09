package com.muse.web;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/**
 * AI G v1.7.9 — penyimpanan kuota Muse + cache action id server
 * action (port dari Store Multi Agen — di sana datanya di file JSON,
 * di sini di SharedPreferences mengikuti gaya WorkspaceStore).
 *
 * Kuota disimpan per (site, index): "muse:0", "muse:1", ...
 * fetchedAt = waktu terakhir kuota BERHASIL dicek (dipakai label
 * "Terakhir dicek …" di kartu akun).
 */
public final class QuotaStore {

    private static final String PREFS = "ai_g_quota_v1";
    private static final String KEY_ACTION_ID = "muse_action_id";

    private QuotaStore() {}

    public static final class Quota {
        public int used = -1;              // percentUsed, -1 = belum ada data
        public String label = "";          // mis. "Free plan"
        public String value = "";          // mis. "Terpakai 40%"
        public String subtext = "";        // mis. "Weekly limit resets on Dec 14"
        public int extraUsed = -1;
        public String extraValue = "";     // mis. "31B token tersisa"
        public long fetchedAt = 0;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String quotaKey(String siteId, int index) {
        return "q_" + siteId + ":" + index;
    }

    public static Quota getQuota(Context ctx, String siteId, int index) {
        Quota q = new Quota();
        try {
            String raw = prefs(ctx).getString(quotaKey(siteId, index), null);
            if (raw == null) return q;
            JSONObject o = new JSONObject(raw);
            q.used = o.optInt("used", -1);
            q.label = o.optString("label", "");
            q.value = o.optString("value", "");
            q.subtext = o.optString("subtext", "");
            q.extraUsed = o.optInt("extraUsed", -1);
            q.extraValue = o.optString("extraValue", "");
            q.fetchedAt = o.optLong("fetchedAt", 0);
        } catch (Exception ignored) {
        }
        return q;
    }

    public static void saveQuota(Context ctx, String siteId, int index, Quota q) {
        if (q == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("used", q.used);
            o.put("label", q.label);
            o.put("value", q.value);
            o.put("subtext", q.subtext);
            o.put("extraUsed", q.extraUsed);
            o.put("extraValue", q.extraValue);
            o.put("fetchedAt", System.currentTimeMillis());
            prefs(ctx).edit().putString(quotaKey(siteId, index), o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static void clearQuota(Context ctx, String siteId, int index) {
        prefs(ctx).edit().remove(quotaKey(siteId, index)).apply();
    }

    /**
     * v1.7.14 — pindahkan kuota tersimpan dari slot `from` ke slot
     * `to` (saat hapus akun lalu slot di atasnya geser turun).
     * Kalau slot asal tidak punya kuota, kuota slot tujuan ikut dihapus.
     */
    public static void moveQuota(Context ctx, String siteId, int from, int to) {
        if (from == to) return;
        String raw = prefs(ctx).getString(quotaKey(siteId, from), null);
        SharedPreferences.Editor e = prefs(ctx).edit();
        if (raw == null) e.remove(quotaKey(siteId, to));
        else e.putString(quotaKey(siteId, to), raw);
        e.remove(quotaKey(siteId, from));
        e.apply();
    }

    /** "8 Des 22:13" — label kapan kuota terakhir berhasil dicek (0 = belum pernah). */
    public static String formatFetchedAt(long ms) {
        if (ms <= 0) return "";
        try {
            return new java.text.SimpleDateFormat("d MMM HH:mm", new java.util.Locale("id", "ID"))
                    .format(new java.util.Date(ms));
        } catch (Exception e) {
            return "";
        }
    }

    /** Cache action id Muse hasil discovery (biar tidak dicari ulang tiap kali). */
    public static String getMuseActionId(Context ctx) {
        return prefs(ctx).getString(KEY_ACTION_ID, "");
    }

    public static void saveMuseActionId(Context ctx, String id) {
        if (id == null || id.isEmpty()) return;
        prefs(ctx).edit().putString(KEY_ACTION_ID, id).apply();
    }
}

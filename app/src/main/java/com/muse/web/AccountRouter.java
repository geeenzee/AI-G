package com.muse.web;

import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/**
 * AI G v1.4.2 — routes a (site, account) pair to the activity that
 * owns that account's isolated session. Shared by both flavors
 * (src/main, compiled into combined AND separated).
 *
 * Real isolation, no fake slots: account 1 (index 0) of every site
 * lives in the app's main process and is hosted by MainActivity;
 * account 2 (index 1) and account 3 (index 2) each run in their own
 * Android process (e.g. ":muse2", ":flow3") via the tiny
 * *2Activity / *3Activity subclasses of SiteActivity. Each process
 * gets its own WebView data directory suffix (see MuseWebApp in each
 * flavor), so logging into Muse AI 2 never touches Muse AI 1's
 * cookies/storage — and the same holds for Flow, Gemini, Google,
 * Grok and Dola.
 *
 * Limit (honest, as before): setDataDirectorySuffix exists only
 * since API 28 (Android 9). On Android 7/8 the suffix call is
 * skipped, so on those old devices the extra accounts fall back to
 * the shared session, like the combined flavor's Google sharing.
 *
 * v1.7.12 — slot 4–10 (index 3–9): satu class generik SlotActivity
 * + satu activity-alias per (site, slot) di manifest (mis. alias
 * "Muse4Activity", proses ":muse4"). Maks 10 akun per site — manifest
 * butuh satu alias per slot, jadi "tanpa batas" tidak mungkin tanpa
 * refactor sesi yang jauh lebih besar. Lihat WorkspaceStore.
 * MAX_ACCOUNTS_PER_SITE dan BUILD-LOG §v1.7.12.
 */
public final class AccountRouter {

    private AccountRouter() {}

    /** Intent extra: which account slot was active before this switch (for the cookie-swap fallback). */
    public static final String EXTRA_PREV_ACCOUNT = "com.muse.web.EXTRA_PREV_ACCOUNT";

    /** Process suffix for a (site, account): "main" for account 1, else "<site><n>". */
    public static String processSuffixFor(String siteId, int index) {
        if (index <= 0) return "main";
        return siteId + (index + 1);
    }

    /** Activity class that hosts (siteId, index) for index 1/2; null for index 0. */
    public static Class<?> accountActivityClass(String siteId, int index) {
        if (index <= 0) return null;
        String suffix = index == 1 ? "2" : "3";
        String cls;
        switch (siteId) {
            case "muse":   cls = "Muse" + suffix + "Activity"; break;
            case "flow":   cls = "Flow" + suffix + "Activity"; break;
            case "gemini": cls = "Gemini" + suffix + "Activity"; break;
            case "google": cls = "Google" + suffix + "Activity"; break;
            case "grok":   cls = "Grok" + suffix + "Activity"; break;
            case "dola":   cls = "Dola" + suffix + "Activity"; break;
            case "gpt":    cls = "Gpt" + suffix + "Activity"; break; // v1.7.9
            default: return null;
        }
        try {
            return Class.forName("com.muse.web." + cls);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    /**
     * v1.7.12 — alias name for a slot-4+ account (index 3–9), e.g.
     * ("muse", 3) → "Muse4Activity". The alias targets SlotActivity
     * and runs in its own process (":muse4"). Null for unknown sites.
     */
    public static String slotAliasName(String siteId, int index) {
        if (index < 3) return null;
        String n = String.valueOf(index + 1);
        switch (siteId) {
            case "muse":   return "Muse" + n + "Activity";
            case "flow":   return "Flow" + n + "Activity";
            case "gemini": return "Gemini" + n + "Activity";
            case "google": return "Google" + n + "Activity";
            case "grok":   return "Grok" + n + "Activity";
            case "dola":   return "Dola" + n + "Activity";
            case "gpt":    return "Gpt" + n + "Activity";
            default: return null;
        }
    }

    /** Component (alias) that hosts a slot-4+ account; null for index < 3 or unknown site. */
    public static android.content.ComponentName slotComponent(Context ctx, String siteId, int index) {
        String alias = slotAliasName(siteId, index);
        if (alias == null) return null;
        return new android.content.ComponentName(ctx.getPackageName(), "com.muse.web." + alias);
    }

    /**
     * Open a site's account and remember it as that site's active
     * account. Index 0 goes to MainActivity (main process); index
     * 1/2 go to their dedicated-process activity, where the user logs
     * in fresh — the other accounts' sessions are untouched.
     */
    public static void openAccount(Context ctx, String siteId, int index) {
        // v1.5.1: capture the outgoing slot BEFORE overwriting it —
        // the target activity needs it for the cookie-swap fallback
        // (snapshot the outgoing slot before clearing the shared jar).
        // getActiveAccount now reads fresh from disk (WorkspaceStore),
        // so this is correct even when called from another process.
        int prev = WorkspaceStore.getActiveAccount(ctx, siteId);
        WorkspaceStore.setActiveAccount(ctx, siteId, index);
        if (index <= 0) {
            Intent i = new Intent(ctx, MainActivity.class);
            i.putExtra(WorkspaceStore.EXTRA_SITE_ID, siteId);
            i.putExtra(EXTRA_PREV_ACCOUNT, prev);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            ctx.startActivity(i);
            return;
        }
        // v1.7.12 — index 3–9 (akun ke-4 s.d. ke-10): SlotActivity
        // generik lewat activity-alias (proses sendiri per slot).
        if (index >= 3) {
            android.content.ComponentName alias = slotComponent(ctx, siteId, index);
            if (alias != null) {
                Intent i = new Intent();
                i.setComponent(alias);
                i.putExtra(SlotActivity.EXTRA_SLOT_SITE, siteId);
                i.putExtra(SlotActivity.EXTRA_SLOT_INDEX, index);
                i.putExtra(EXTRA_PREV_ACCOUNT, prev);
                i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                ctx.startActivity(i);
                return;
            }
            // Alias tidak ada (site custom tanpa alias): jangan tampilkan
            // slot palsu — kembali ke MainActivity dan beri tahu.
            Intent i = new Intent(ctx, MainActivity.class);
            i.putExtra(WorkspaceStore.EXTRA_SITE_ID, siteId);
            i.putExtra(WorkspaceStore.EXTRA_ACCOUNT_CHOOSER, true);
            i.putExtra(EXTRA_PREV_ACCOUNT, prev);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            ctx.startActivity(i);
            Toast.makeText(ctx, "Akun ini tidak bisa dipisah prosesnya — "
                            + "ganti akun lewat menu akun di halaman situsnya.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Class<?> cls = accountActivityClass(siteId, index);
        if (cls == null) {
            // Should not happen (all catalog sites have *2/*3 classes),
            // but never show a fake slot: fall back to the site's own
            // account switcher inside MainActivity and say so.
            Intent i = new Intent(ctx, MainActivity.class);
            i.putExtra(WorkspaceStore.EXTRA_SITE_ID, siteId);
            i.putExtra(WorkspaceStore.EXTRA_ACCOUNT_CHOOSER, true);
            i.putExtra(EXTRA_PREV_ACCOUNT, prev);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            ctx.startActivity(i);
            Toast.makeText(ctx, "Akun ini tidak bisa dipisah prosesnya — "
                            + "ganti akun lewat menu akun di halaman situsnya.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = new Intent(ctx, cls);
        i.putExtra(EXTRA_PREV_ACCOUNT, prev);
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        ctx.startActivity(i);
    }

    /** Open whichever account is currently active for a site. */
    public static void openActiveAccount(Context ctx, String siteId) {
        openAccount(ctx, siteId, WorkspaceStore.getActiveAccount(ctx, siteId));
    }
}

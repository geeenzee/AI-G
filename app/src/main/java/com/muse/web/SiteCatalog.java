package com.muse.web;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * AI G v1.4 — fixed LOCAL site catalog for the workspace.
 *
 * No server / backend catalog: this list lives in the app. The user
 * picks from it in the "TAMBAH SITE" dialog and the site is added to
 * the workspace (persisted in WorkspaceStore).
 *
 * Labels: Flow is ALWAYS "Google (Flow)" / "Flow" — never "GOOGLE",
 * so Google never appears twice.
 */
public final class SiteCatalog {

    public static final class Site {
        public final String id;
        /** Full display name, e.g. "Google (Flow)". */
        public final String name;
        /** Short name used in account chips, e.g. "Flow". */
        public final String shortName;
        public final String url;
        /** Badge letter shown on the site card. */
        public final String badgeLetter;
        /** Badge background colour (ARGB). */
        public final int badgeColor;
        /** True if the site logs in with a Google account. */
        public final boolean isGoogle;
        /** True if the site is in the workspace by default. */
        public final boolean defaultAdded;

        public Site(String id, String name, String shortName, String url,
                    String badgeLetter, int badgeColor,
                    boolean isGoogle, boolean defaultAdded) {
            this.id = id;
            this.name = name;
            this.shortName = shortName;
            this.url = url;
            this.badgeLetter = badgeLetter;
            this.badgeColor = badgeColor;
            this.isGoogle = isGoogle;
            this.defaultAdded = defaultAdded;
        }
    }

    public static final Site[] ALL = {
            new Site("muse", "Muse", "Muse", "https://muse.ai",
                    "M", 0xFF0F766E, false, true),
            new Site("flow", "Google (Flow)", "Flow", "https://flow.google.com",
                    "F", 0xFF7C3AED, true, true),
            new Site("gemini", "Gemini", "Gemini", "https://gemini.google.com",
                    "G", 0xFF2563EB, true, true),
            new Site("google", "Google", "Google", "https://www.google.com",
                    "G", 0xFF4285F4, true, true),
            new Site("grok", "Grok", "Grok", "https://grok.com",
                    "X", 0xFF0F172A, false, false),
            new Site("dola", "Dola", "Dola", "https://dola.com",
                    "D", 0xFFDB2777, false, false),
            // v1.7.9: ChatGPT — tab tetap ke-4 di home baru (Muse | Flow |
            // Gemini | GPT). Login + chat saja; kuota belum ada di v1.7.9.
            new Site("gpt", "ChatGPT", "GPT", "https://chatgpt.com",
                    "C", 0xFF10A37F, false, true),
    };

    /** Default workspace: the 4 original sites + GPT, in this order. */
    public static final String[] DEFAULT_SITE_IDS = {"muse", "flow", "gemini", "gpt", "google"};

    private SiteCatalog() {}

    public static Site byId(String id) {
        if (id == null) return null;
        for (Site s : ALL) {
            if (s.id.equals(id)) return s;
        }
        return null;
    }

    /**
     * URL that opens the site's own account-chooser / add-account flow.
     * Google sites use Google's real AddSession page (Google itself
     * supports several signed-in accounts); other sites have no such
     * page, so this returns null and the caller just opens the site
     * and lets the user switch accounts inside the site. No cookie
     * hacks, nothing faked.
     */
    public static String accountChooserUrl(Site site) {
        if (site == null || !site.isGoogle) return null;
        try {
            return "https://accounts.google.com/AddSession?continue="
                    + URLEncoder.encode(site.url, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "https://accounts.google.com/AddSession";
        }
    }
}

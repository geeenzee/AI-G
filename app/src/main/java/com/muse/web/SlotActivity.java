package com.muse.web;

/**
 * AI G v1.7.12 — host generik untuk slot akun 4–10 (index 3–9).
 *
 * Slot 2/3 punya Activity sendiri (*2Activity / *3Activity) — tapi
 * menambah satu class + satu entry manifest per slot tidak berskala,
 * jadi slot 4+ memakai SATU class ini + satu activity-alias per
 * (site, slot) di manifest (mis. alias "Muse4Activity" → target
 * SlotActivity, proses ":muse4"). Alias itulah yang memberi tiap
 * slot prosesnya sendiri; MuseWebApp menerapkan suffix direktori
 * data WebView dari nama proses (aturan generik — ":muse4" → suffix
 * "muse4"), jadi cookie/storage slot 4+ terpisah persis seperti
 * slot 2/3. Tanpa alias, semua slot akan berbagi satu proses dan
 * satu cookie jar (bug v1.4.1).
 *
 * Site + index dibaca dari intent extras (AccountRouter yang mengisi)
 * — getIntent() sudah tersedia saat SiteActivity memanggil siteId()
 * / accountIndex() di onCreate, dan tidak ada field initializer yang
 * memakainya lebih awal. tabUrl/tabTitle/defaultWakeLockOn diambil
 * dari SiteCatalog, sama nilainya dengan *2Activity/*3Activity.
 *
 * Batas jujur: slot 4–10 (maks 10 akun per site) — manifest butuh
 * satu alias per (site, slot), jadi "tanpa batas" tidak mungkin
 * tanpa refactor sesi yang jauh lebih besar. Lihat WorkspaceStore.
 * MAX_ACCOUNTS_PER_SITE dan BUILD-LOG §v1.7.12.
 */
public class SlotActivity extends SiteActivity {

    /** Intent extra: site id slot ini (mis. "muse"). */
    public static final String EXTRA_SLOT_SITE = "com.muse.web.EXTRA_SLOT_SITE";

    /** Intent extra: index akun slot ini (3 = akun ke-4, …, 9 = akun ke-10). */
    public static final String EXTRA_SLOT_INDEX = "com.muse.web.EXTRA_SLOT_INDEX";

    @Override
    protected String siteId() {
        String s = getIntent() != null ? getIntent().getStringExtra(EXTRA_SLOT_SITE) : null;
        return s != null ? s : "muse";
    }

    @Override
    protected int accountIndex() {
        return getIntent() != null ? getIntent().getIntExtra(EXTRA_SLOT_INDEX, 3) : 3;
    }

    @Override
    protected String tabUrl() {
        SiteCatalog.Site s = SiteCatalog.byId(siteId());
        return s != null ? s.url : "https://muse.ai";
    }

    @Override
    protected String tabTitle() {
        SiteCatalog.Site s = SiteCatalog.byId(siteId());
        return s != null ? s.name : "Muse";
    }

    /** Flow defaults the wake-lock toggle ON (long uploads); others OFF. */
    @Override
    protected boolean defaultWakeLockOn() {
        return "flow".equals(siteId());
    }
}

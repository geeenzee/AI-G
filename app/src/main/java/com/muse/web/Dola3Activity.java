package com.muse.web;

/** Dola account 3 — own process ":dola3", suffix "dola3". */
public class Dola3Activity extends SiteActivity {
    @Override protected String siteId() { return "dola"; }
    @Override protected int accountIndex() { return 2; }
    @Override protected String tabUrl() { return "https://dola.com"; }
    @Override protected String tabTitle() { return "Dola"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

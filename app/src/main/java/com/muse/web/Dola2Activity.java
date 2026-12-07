package com.muse.web;

/** Dola account 2 — own process ":dola2", suffix "dola2". */
public class Dola2Activity extends SiteActivity {
    @Override protected String siteId() { return "dola"; }
    @Override protected int accountIndex() { return 1; }
    @Override protected String tabUrl() { return "https://dola.com"; }
    @Override protected String tabTitle() { return "Dola"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

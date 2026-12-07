package com.muse.web;

/** Muse account 3 — own process ":muse3", own WebView data dir suffix "muse3". */
public class Muse3Activity extends SiteActivity {
    @Override protected String siteId() { return "muse"; }
    @Override protected int accountIndex() { return 2; }
    @Override protected String tabUrl() { return "https://muse.ai"; }
    @Override protected String tabTitle() { return "Muse"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

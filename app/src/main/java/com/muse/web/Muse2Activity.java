package com.muse.web;

/** Muse account 2 — own process ":muse2", own WebView data dir suffix "muse2". */
public class Muse2Activity extends SiteActivity {
    @Override protected String siteId() { return "muse"; }
    @Override protected int accountIndex() { return 1; }
    @Override protected String tabUrl() { return "https://muse.ai"; }
    @Override protected String tabTitle() { return "Muse"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

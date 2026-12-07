package com.muse.web;

/** Google account 2 — own process ":google2", suffix "google2". */
public class Google2Activity extends SiteActivity {
    @Override protected String siteId() { return "google"; }
    @Override protected int accountIndex() { return 1; }
    @Override protected String tabUrl() { return "https://www.google.com"; }
    @Override protected String tabTitle() { return "Google"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

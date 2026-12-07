package com.muse.web;

/** Google account 3 — own process ":google3", suffix "google3". */
public class Google3Activity extends SiteActivity {
    @Override protected String siteId() { return "google"; }
    @Override protected int accountIndex() { return 2; }
    @Override protected String tabUrl() { return "https://www.google.com"; }
    @Override protected String tabTitle() { return "Google"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

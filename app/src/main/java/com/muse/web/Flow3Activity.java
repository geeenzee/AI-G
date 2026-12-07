package com.muse.web;

/** Flow account 3 — own process ":flow3", suffix "flow3". */
public class Flow3Activity extends SiteActivity {
    @Override protected String siteId() { return "flow"; }
    @Override protected int accountIndex() { return 2; }
    @Override protected String tabUrl() { return "https://flow.google.com"; }
    @Override protected String tabTitle() { return "Google Flow"; }
    @Override protected boolean defaultWakeLockOn() { return true; }
}

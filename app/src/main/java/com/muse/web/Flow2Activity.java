package com.muse.web;

/** Flow account 2 — own process ":flow2", suffix "flow2". */
public class Flow2Activity extends SiteActivity {
    @Override protected String siteId() { return "flow"; }
    @Override protected int accountIndex() { return 1; }
    @Override protected String tabUrl() { return "https://flow.google.com"; }
    @Override protected String tabTitle() { return "Google Flow"; }
    @Override protected boolean defaultWakeLockOn() { return true; }
}

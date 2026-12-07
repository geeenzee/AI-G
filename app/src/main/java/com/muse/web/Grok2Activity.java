package com.muse.web;

/** Grok account 2 — own process ":grok2", suffix "grok2". */
public class Grok2Activity extends SiteActivity {
    @Override protected String siteId() { return "grok"; }
    @Override protected int accountIndex() { return 1; }
    @Override protected String tabUrl() { return "https://grok.com"; }
    @Override protected String tabTitle() { return "Grok"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

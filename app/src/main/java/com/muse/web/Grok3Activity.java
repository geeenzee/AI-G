package com.muse.web;

/** Grok account 3 — own process ":grok3", suffix "grok3". */
public class Grok3Activity extends SiteActivity {
    @Override protected String siteId() { return "grok"; }
    @Override protected int accountIndex() { return 2; }
    @Override protected String tabUrl() { return "https://grok.com"; }
    @Override protected String tabTitle() { return "Grok"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

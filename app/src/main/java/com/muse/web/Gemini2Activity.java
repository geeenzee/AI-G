package com.muse.web;

/** Gemini account 2 — own process ":gemini2", suffix "gemini2". */
public class Gemini2Activity extends SiteActivity {
    @Override protected String siteId() { return "gemini"; }
    @Override protected int accountIndex() { return 1; }
    @Override protected String tabUrl() { return "https://gemini.google.com"; }
    @Override protected String tabTitle() { return "Gemini"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

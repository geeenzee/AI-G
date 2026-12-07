package com.muse.web;

/** Gemini account 3 — own process ":gemini3", suffix "gemini3". */
public class Gemini3Activity extends SiteActivity {
    @Override protected String siteId() { return "gemini"; }
    @Override protected int accountIndex() { return 2; }
    @Override protected String tabUrl() { return "https://gemini.google.com"; }
    @Override protected String tabTitle() { return "Gemini"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

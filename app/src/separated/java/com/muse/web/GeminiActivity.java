package com.muse.web;

/** Gemini tab, ":gemini" process ("gemini" data directory suffix). */
public class GeminiActivity extends TabActivity {
    @Override protected String siteId() { return "gemini"; }
    @Override protected String tabUrl() { return "https://gemini.google.com"; }
    @Override protected String tabTitle() { return "Gemini"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

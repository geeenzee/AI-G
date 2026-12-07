package com.muse.web;

/** Google tab, main process ("main" data directory suffix, shared with Muse).
 *  Left as-is in the separated variant: no own process/suffix, so its
 *  Google login is the main-process one. Muse is Meta login, different
 *  domain, so the two never collide. */
public class GoogleActivity extends TabActivity {
    @Override protected String siteId() { return "google"; }
    @Override protected String tabUrl() { return "https://www.google.com"; }
    @Override protected String tabTitle() { return "Google"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

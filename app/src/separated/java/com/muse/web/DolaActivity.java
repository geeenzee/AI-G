package com.muse.web;

/** Dola tab, main process ("main" data directory suffix, shared with Muse/Google).
 *  Added in v1.4 via the workspace "+ SITE" catalog; no own process/suffix,
 *  so its login is the main-process one. Dola is not a Google account, so
 *  no isolation from Google is needed. */
public class DolaActivity extends TabActivity {
    @Override protected String siteId() { return "dola"; }
    @Override protected String tabUrl() { return "https://dola.com"; }
    @Override protected String tabTitle() { return "Dola"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

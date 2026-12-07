package com.muse.web;

/** Grok tab, main process ("main" data directory suffix, shared with Muse/Google).
 *  Added in v1.4 via the workspace "+ SITE" catalog; no own process/suffix,
 *  so its login is the main-process one. Grok is not a Google account, so
 *  no isolation from Google is needed. */
public class GrokActivity extends TabActivity {
    @Override protected String siteId() { return "grok"; }
    @Override protected String tabUrl() { return "https://grok.com"; }
    @Override protected String tabTitle() { return "Grok"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

package com.muse.web;

/** Google Flow tab, ":flow" process ("flow" data directory suffix). */
public class FlowActivity extends TabActivity {
    @Override protected String siteId() { return "flow"; }
    @Override protected String tabUrl() { return "https://flow.google.com"; }
    @Override protected String tabTitle() { return "Google Flow"; }
    @Override protected boolean defaultWakeLockOn() { return true; }
}

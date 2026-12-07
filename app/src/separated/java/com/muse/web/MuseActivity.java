package com.muse.web;

/** Muse tab, main process ("main" data directory suffix). */
public class MuseActivity extends TabActivity {
    @Override protected String siteId() { return "muse"; }
    @Override protected String tabUrl() { return "https://muse.ai"; }
    @Override protected String tabTitle() { return "Muse"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

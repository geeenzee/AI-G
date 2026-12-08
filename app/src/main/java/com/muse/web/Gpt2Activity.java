package com.muse.web;

/** v1.7.9: ChatGPT account 2 — own process ":gpt2", own WebView data dir suffix "gpt2". */
public class Gpt2Activity extends SiteActivity {
    @Override protected String siteId() { return "gpt"; }
    @Override protected int accountIndex() { return 1; }
    @Override protected String tabUrl() { return "https://chatgpt.com"; }
    @Override protected String tabTitle() { return "ChatGPT"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

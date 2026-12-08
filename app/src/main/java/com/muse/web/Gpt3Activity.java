package com.muse.web;

/** v1.7.9: ChatGPT account 3 — own process ":gpt3", own WebView data dir suffix "gpt3". */
public class Gpt3Activity extends SiteActivity {
    @Override protected String siteId() { return "gpt"; }
    @Override protected int accountIndex() { return 2; }
    @Override protected String tabUrl() { return "https://chatgpt.com"; }
    @Override protected String tabTitle() { return "ChatGPT"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

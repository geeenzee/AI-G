package com.muse.web;

/** v1.7.9: ChatGPT tab, main process ("main" data directory suffix, shared
 *  with Muse/Google). ChatGPT is not a Google account, so no isolation
 *  from Google is needed — same pattern as Grok/Dola. */
public class GptActivity extends TabActivity {
    @Override protected String siteId() { return "gpt"; }
    @Override protected String tabUrl() { return "https://chatgpt.com"; }
    @Override protected String tabTitle() { return "ChatGPT"; }
    @Override protected boolean defaultWakeLockOn() { return false; }
}

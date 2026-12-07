package com.muse.web;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.HttpAuthHandler;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

/**
 * AI G v1.4 — separated flavor only (src/separated).
 *
 * One WebView per activity, one activity per process:
 *   MuseActivity   (main process)   -> https://muse.ai
 *   FlowActivity   (:flow process)  -> https://flow.google.com
 *   GeminiActivity (:gemini process)-> https://gemini.google.com
 *   GoogleActivity (main process)   -> https://www.google.com
 *   GrokActivity   (main process)   -> https://grok.com
 *   DolaActivity   (main process)   -> https://dola.com
 *
 * Each process has its own WebView data directory suffix (set in
 * MuseWebApp), so Flow and Gemini keep separate Google sessions and
 * can use different Google accounts. Muse is separate anyway (Meta
 * login, not Google). Grok/Dola run in the main process, like
 * Google — they share the main-process session, documented in
 * BUILD-NOTES.md (they are separate sites, not separate Google
 * accounts, so no isolation is needed for them).
 *
 * v1.4 UI: the page fills the whole screen; a hamburger button
 * (top-left) opens the WORKSPACE drawer (WorkspaceDrawer) with
 * large site cards, "+ SITE", per-site accounts, the two toggles
 * as switch rows, and Back / Refresh / Home as full-width buttons.
 * No always-visible tab bar or bottom bar. Flow is labelled
 * "Google (Flow)", never "GOOGLE".
 *
 * Same behaviour as the combined flavor otherwise: session
 * persistence ("remember this device" / Google "stay signed in" —
 * no clearing on exit), offline banner with no auto-reload, file
 * upload chooser, microphone for voice calls, WAKE_LOCK toggle
 * (held only in Flow, only while the toggle is on).
 */
public abstract class TabActivity extends AppCompatActivity implements WorkspaceDrawer.Host, TopBar.Host {

    /** Site id in SiteCatalog, e.g. "flow". */
    protected abstract String siteId();

    protected abstract String tabUrl();

    protected abstract String tabTitle();

    /** Flow defaults the wake-lock toggle ON (long uploads); others OFF. */
    protected abstract boolean defaultWakeLockOn();

    private static final int REQ_AUDIO = 1001;

    private WebView webView;
    private boolean pageLoaded = false;
    private boolean pageFailed = false;
    private boolean networkAvailable = true;
    private TextView offlineBanner;
    private WorkspaceDrawer drawer;
    private TopBar topBar;
    private Zee3D zee3D; // v1.7.0: floating chibi Zee avatar inside the app
    private FrameLayout webContainer;
    private PowerManager.WakeLock wakeLock;
    private ConnectivityManager.NetworkCallback networkCallback;
    private ValueCallback<Uri[]> fileChooserCallback;
    private PermissionRequest pendingPermissionRequest;

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (fileChooserCallback == null) return;
                        Uri[] uris = null;
                        if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                            Intent data = result.getData();
                            if (data.getClipData() != null) {
                                int n = data.getClipData().getItemCount();
                                uris = new Uri[n];
                                for (int i = 0; i < n; i++) {
                                    uris[i] = data.getClipData().getItemAt(i).getUri();
                                }
                            } else if (data.getData() != null) {
                                uris = new Uri[]{data.getData()};
                            }
                        }
                        fileChooserCallback.onReceiveValue(uris);
                        fileChooserCallback = null;
                    });

    private final ActivityResultLauncher<String> audioPermissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        if (granted && pendingPermissionRequest != null) {
                            pendingPermissionRequest.grant(pendingPermissionRequest.getResources());
                        } else if (pendingPermissionRequest != null) {
                            pendingPermissionRequest.deny();
                            Toast.makeText(this,
                                    "Izin mikrofon ditolak — voice call tidak bisa pakai mic.",
                                    Toast.LENGTH_SHORT).show();
                        }
                        pendingPermissionRequest = null;
                    });

    // ---- WorkspaceDrawer.Host ----

    @Override
    public String currentSiteId() {
        return siteId();
    }

    @Override
    public int currentAccountIndex() {
        return 0; // a TabActivity IS account 1 of its site
    }

    @Override
    public String currentProcessSuffix() {
        return AccountRouter.processSuffixFor(siteId(), 0);
    }

    /**
     * v1.5.1 — per-account logout (all sites: this activity is
     * account 1 of its site; slots 2/3 live in their own process).
     * Wiping this slot live is scoped to this process; other slots
     * are wiped via flag + data dir and re-login on next open.
     */
    @Override
    public void onLogoutAccount(final String siteId, final int index) {
        final String name = WorkspaceStore.getAccountName(this, siteId, index);
        if (siteId.equals(siteId()) && index == 0) {
            AccountSession.clearLiveSession(() -> runOnUiThread(() -> {
                Toast.makeText(TabActivity.this,
                        "Sesi " + name + " dihapus — silakan login lagi di sini.",
                        Toast.LENGTH_LONG).show();
                if (webView != null) webView.loadUrl(tabUrl());
            }));
            return;
        }
        AccountSession.setClearOnOpen(this, siteId, index);
        AccountSession.deleteAccountDataDir(this, siteId, index);
        Toast.makeText(this,
                "Sesi " + name + " dihapus — buka akun itu lagi untuk login baru. Akun lain tidak berubah.",
                Toast.LENGTH_LONG).show();
        if (drawer != null) drawer.rebuild();
    }

    @Override
    public String flavorNote() {
        return "Varian PISAH: Flow dan Gemini login terpisah, bisa beda akun Google. Muse tetap terpisah (login Meta). Akun 2/3 tiap site berjalan di proses sendiri (:muse2, :flow2, ...), jadi loginnya benar-benar terpisah.";
    }

    @Override
    public void onOpenSite(String siteId) {
        if (siteId.equals(siteId())
                && WorkspaceStore.getActiveAccount(this, siteId) == 0) {
            if (drawer != null) drawer.hide();
            return;
        }
        AccountRouter.openActiveAccount(this, siteId);
    }

    @Override
    public void onSelectAccount(String siteId, int accountIndex) {
        // v1.4.2: real isolation — account 2/3 open in their own
        // process activity; this activity IS account 1 of its site.
        if (siteId.equals(siteId()) && accountIndex == 0) {
            if (drawer != null) {
                drawer.rebuild();
                drawer.hide();
            }
            return;
        }
        if (accountIndex > 0) {
            Toast.makeText(this, WorkspaceStore.getAccountName(this, siteId, accountIndex)
                            + " dibuka di sesi terpisah (:" + AccountRouter.processSuffixFor(siteId, accountIndex)
                            + ") — login dengan akun berbeda di sini.",
                    Toast.LENGTH_LONG).show();
        }
        AccountRouter.openAccount(this, siteId, accountIndex);
    }

    @Override
    public void onAddAccount(String siteId) {
        int index = WorkspaceStore.addAccount(this, siteId);
        if (index < 0) {
            Toast.makeText(this, "Maksimal " + WorkspaceStore.MAX_ACCOUNTS_PER_SITE
                            + " akun per site.", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, WorkspaceStore.getAccountName(this, siteId, index)
                        + " ditambahkan untuk " + siteId
                        + " — login dengan akun berbeda di sini, akun lain tidak berubah.",
                Toast.LENGTH_LONG).show();
        onSelectAccount(siteId, index);
    }

    @Override
    public void onOpenDrawer() {
        if (drawer != null) drawer.show();
    }

    /** v1.5.2 — drawer "Izinkan Drive": open the login screen, which asks for the Drive scope. */
    @Override
    public void onRequestDrivePermission() {
        LoginActivity.requestDrivePermission(this);
    }

    @Override
    public void onGoBack() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else Toast.makeText(this, "Sudah di halaman pertama.", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onRefresh() {
        if (webView != null) webView.reload();
    }

    @Override
    public void onGoHome() {
        openSiteActivity("muse", false);
    }

    @Override
    public boolean isKeepScreenOn() {
        return WorkspaceStore.isKeepScreenOn(this);
    }

    @Override
    public void setKeepScreenOn(boolean on) {
        WorkspaceStore.setKeepScreenOn(this, on);
        applyKeepScreenOn();
        Toast.makeText(this, on
                        ? "Layar tetap nyala selama aplikasi dibuka."
                        : "Layar nyala dimatikan.",
                Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean isWakeLockEnabled() {
        return WorkspaceStore.isWakeLockEnabled(this);
    }

    @Override
    public void setWakeLockEnabled(boolean on) {
        WorkspaceStore.setWakeLockEnabled(this, on);
        updateWakeLock();
        Toast.makeText(this, on
                        ? "WAKE_LOCK nyala di Google (Flow) — upload tetap jalan walau layar mati."
                        : "WAKE_LOCK mati — hemat baterai, upload bisa berhenti kalau HP tidur.",
                Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean isZee3DEnabled() {
        return Zee3D.isEnabled(this);
    }

    @Override
    public void setZee3DEnabled(boolean on) {
        Zee3D.setEnabledPref(this, on);
        if (zee3D != null) zee3D.setEnabled(on);
        Toast.makeText(this, on
                        ? "Zee 3D nyala — dia akan melayang di layar."
                        : "Zee 3D dimatikan.",
                Toast.LENGTH_SHORT).show();
    }

    private void openSiteActivity(String siteId, boolean accountChooser) {
        Intent i;
        if ("flow".equals(siteId)) {
            i = new Intent(this, FlowActivity.class);
        } else if ("gemini".equals(siteId)) {
            i = new Intent(this, GeminiActivity.class);
        } else {
            i = new Intent(this, MainActivity.class);
            i.putExtra(WorkspaceStore.EXTRA_SITE_ID, siteId);
        }
        if (accountChooser) i.putExtra(WorkspaceStore.EXTRA_ACCOUNT_CHOOSER, true);
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(i);
        if (drawer != null) drawer.hide();
    }

    private void updateWakeLock() {
        // Only Flow holds the wake lock, and only while the toggle is on.
        boolean want = WorkspaceStore.isWakeLockEnabled(this) && defaultWakeLockOn();
        if (want) {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                            "MuseWeb:flow-upload");
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire();
        } else {
            releaseWakeLock();
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try { wakeLock.release(); } catch (Exception ignored) {}
        }
    }

    private void applyKeepScreenOn() {
        if (WorkspaceStore.isKeepScreenOn(this)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void showOfflineBanner(final String text) {
        runOnUiThread(() -> {
            offlineBanner.setText(text);
            offlineBanner.setVisibility(View.VISIBLE);
        });
    }

    private void hideOfflineBanner() {
        runOnUiThread(() -> offlineBanner.setVisibility(View.GONE));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** If launched with EXTRA_ACCOUNT_CHOOSER, open this site's chooser page. */
    private void maybeOpenAccountChooser(Intent intent) {
        if (intent != null && intent.getBooleanExtra(WorkspaceStore.EXTRA_ACCOUNT_CHOOSER, false)
                && webView != null) {
            SiteCatalog.Site site = SiteCatalog.byId(siteId());
            String chooser = SiteCatalog.accountChooserUrl(site);
            if (chooser != null) {
                webView.loadUrl(chooser);
                Toast.makeText(this, "Pilih / tambah akun Google untuk "
                                + (site != null ? site.name : siteId()) + ".",
                        Toast.LENGTH_LONG).show();
            } else if (site != null) {
                Toast.makeText(this, "Ganti akun lewat menu akun di halaman " + site.name + ".",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        maybeOpenAccountChooser(intent);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // v1.5.1: one-time repair — wipe polluted account-2/3 WebView
        // data dirs (never the "main" dir) BEFORE any WebView exists.
        AccountSession.migrateV151(this);

        // v1.5: no profile yet (fresh install / logged out) -> login screen.
        if (ProfileStore.getActiveProfile(this) == null) {
            LoginActivity.goToLogin(this);
            return;
        }

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);

        // --- Fullscreen root: WebView fills everything. ---
        FrameLayout root = new FrameLayout(this);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setBackgroundColor(Color.parseColor("#111827"));

        // v1.6: slim persistent top bar (~68dp) above the page —
        // "AI G" + profile email, hamburger + account chips for the
        // open site. The old floating hamburger is gone; the page
        // starts below the bar.
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        topBar = new TopBar(this, this);
        content.addView(topBar.getView());

        webContainer = new FrameLayout(this);
        content.addView(webContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // v1.7.3: apply the saved proxy BEFORE creating the WebView,
        // so the first page load already goes through it (no-op if
        // the proxy is off or unchanged in this process).
        ProxySettings.apply(this);
        webView = new WebView(this);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setLoadsImagesAutomatically(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.setSafeBrowsingEnabled(true);
        }
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(@NonNull WebView view,
                                                    @NonNull WebResourceRequest request) {
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                DownloadHelper.onPageFinished(view); // v1.6.4: blob-keeper shim
                pageLoaded = true;
                pageFailed = false;
                if (networkAvailable) hideOfflineBanner();
            }

            @Override
            public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler,
                                                  String host, String realm) {
                // v1.7.3: proxy auth — answer automatically ONLY when
                // the challenge comes from the configured proxy host.
                // Site logins are never answered here (default handling).
                if (ProxySettings.answerAuth(TabActivity.this, handler, host)) return;
                super.onReceivedHttpAuthRequest(view, handler, host, realm);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    pageFailed = true;
                    showOfflineBanner("Jaringan putus / halaman gagal dimuat — halaman tetap terbuka, akan dicoba lagi saat jaringan kembali.");
                }
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView view, int errorCode,
                                        String description, String failingUrl) {
                pageFailed = true;
                showOfflineBanner("Jaringan putus / halaman gagal dimuat — halaman tetap terbuka, akan dicoba lagi saat jaringan kembali.");
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                String[] resources = request.getResources();
                boolean wantsAudio = false;
                boolean wantsVideo = false;
                for (String r : resources) {
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wantsAudio = true;
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantsVideo = true;
                }
                if (!wantsAudio && !wantsVideo) {
                    request.deny();
                    return;
                }
                if (wantsAudio && ContextCompat.checkSelfPermission(
                        TabActivity.this, Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    pendingPermissionRequest = request;
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
                    return;
                }
                request.grant(resources);
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingPermissionRequest == request) pendingPermissionRequest = null;
            }

            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                if (fileChooserCallback != null) fileChooserCallback.onReceiveValue(null);
                fileChooserCallback = filePathCallback;
                Intent intent = fileChooserParams.createIntent();
                try {
                    fileChooserLauncher.launch(intent);
                } catch (Exception e) {
                    fileChooserCallback = null;
                    return false;
                }
                return true;
            }
        });
        // v1.3: downloads go to DownloadManager -> public Downloads / "AI G".
        DownloadHelper.attach(this, webView);
        webContainer.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Offline banner (hidden until network is lost / a page fails).
        offlineBanner = new TextView(this);
        offlineBanner.setText("Jaringan putus, menunggu...");
        offlineBanner.setTextColor(Color.WHITE);
        offlineBanner.setBackgroundColor(Color.parseColor("#7A1F1F"));
        offlineBanner.setPadding(dp(16), dp(10), dp(16), dp(10));
        offlineBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams bannerParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bannerParams.gravity = Gravity.TOP;
        webContainer.addView(offlineBanner, bannerParams);

        // Workspace drawer (hidden until the hamburger is tapped).
        drawer = new WorkspaceDrawer(this, this);
        drawer.setOnHideListener(() -> {
            // v1.6: no floating hamburger to restore — just refresh
            // the top bar (names may have changed in the drawer).
            if (topBar != null) topBar.refresh();
        });
        root.addView(drawer.getView());

        // v1.7.0: Zee 3D floating avatar (inside the app only).
        zee3D = Zee3D.attach(this, root, webContainer, drawer.getView());

        setContentView(root);
        applyKeepScreenOn();

        loadInitialPage(savedInstanceState);
        maybeOpenAccountChooser(getIntent());

        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                networkAvailable = true;
                runOnUiThread(() -> {
                    hideOfflineBanner();
                    // v1.6.1: no toast on reconnect (see SiteActivity).
                    Log.d("AI G", "Jaringan kembali.");
                    if (pageFailed || !pageLoaded) {
                        pageFailed = false;
                        webView.reload();
                    }
                });
            }

            @Override
            public void onLost(@NonNull Network network) {
                networkAvailable = false;
                showOfflineBanner("Jaringan putus, menunggu... Halaman tetap terbuka, tidak dimuat ulang.");
            }
        };
        if (cm != null) cm.registerNetworkCallback(request, networkCallback);

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            Bundle b = new Bundle();
            webView.saveState(b);
            outState.putBundle("web", b);
        }
    }

    /**
     * v1.5.1 — first page load for this (account-1) slot. Fresh
     * creation only; a recreation restores the WebView state instead.
     * Consumes a logout flag if this slot was logged out elsewhere,
     * else swaps the shared cookie jar to this slot in fallback mode
     * (suffix ineffective) so it never opens another slot's session.
     */
    private void loadInitialPage(final Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            Bundle b = savedInstanceState.getBundle("web");
            if (b != null) webView.restoreState(b);
            else webView.loadUrl(tabUrl());
            return;
        }
        final String startUrl = tabUrl();
        final Runnable load = () -> webView.loadUrl(startUrl);
        if (AccountSession.consumeClearOnOpen(this, siteId(), 0)) {
            AccountSession.clearLiveSession(() -> runOnUiThread(() -> {
                Toast.makeText(TabActivity.this,
                        "Sesi " + WorkspaceStore.getAccountName(TabActivity.this, siteId(), 0)
                                + " sudah dihapus — silakan login lagi.",
                        Toast.LENGTH_LONG).show();
                load.run();
            }));
            return;
        }
        if (AccountSession.isFallbackMode(this)) {
            int prev = getIntent() != null
                    ? getIntent().getIntExtra(AccountRouter.EXTRA_PREV_ACCOUNT, -1) : -1;
            AccountSession.switchSlotFallback(this, siteId(), prev, 0,
                    () -> runOnUiThread(load));
            return;
        }
        load.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (zee3D != null) zee3D.onPause();
        if (webView != null) webView.onPause();
        // v1.5.1: in fallback mode snapshot this slot's cookies now.
        if (AccountSession.isFallbackMode(this)) {
            AccountSession.snapshotCookies(this, siteId(), 0);
        }
        CookieManager.getInstance().flush();
        releaseWakeLock();
        // v1.5: push workspace changes to the cloud (debounced, Google profiles only).
        CloudSync.pushIfDirty(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // v1.7.3: re-apply the saved proxy (no-op if unchanged) — the
        // drawer may have changed it in another activity/process.
        ProxySettings.apply(this);
        if (zee3D != null) zee3D.onResume();
        if (webView != null) webView.onResume();
        applyKeepScreenOn();
        updateWakeLock();
        if (topBar != null) topBar.refresh();
    }

    @Override
    protected void onDestroy() {
        // Deliberately NO session cleanup: no removeAllCookies, no clearCache,
        // no clearHistory, no WebStorage.deleteAllData. Sessions survive exit.
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null && networkCallback != null) {
            try { cm.unregisterNetworkCallback(networkCallback); } catch (Exception ignored) {}
        }
        if (webView != null) webView.destroy();
        if (zee3D != null) zee3D.onDestroy();
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (drawer != null && drawer.isShowing()) {
            drawer.hide();
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO && grantResults.length > 0
                && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this,
                    "Izin mikrofon ditolak — voice call tidak bisa pakai mic.",
                    Toast.LENGTH_SHORT).show();
        }
    }
}

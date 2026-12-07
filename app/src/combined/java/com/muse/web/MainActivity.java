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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI G v1.4 (combined flavor, com.muse.web) — WORKSPACE model.
 *
 * Redesign fixing v1.3.1: the web page fills the whole screen, no
 * always-visible tab bar, no always-visible bottom bar, no cramped
 * top toggle buttons. A hamburger button (top-left, over the page)
 * opens the WORKSPACE drawer (see WorkspaceDrawer): large site
 * cards, "+ SITE" dialog, per-site accounts, the two toggles as
 * spacious switch rows, and Back / Refresh / Home as full-width
 * buttons with full readable text.
 *
 * Sites are created lazily from SiteCatalog: one WebView per site,
 * kept alive, only one visible. Default workspace: Muse, Google
 * (Flow), Gemini, Google — Flow is NEVER labelled "GOOGLE".
 *
 * Sessions (combined, unchanged from v1.1–v1.3): one process, one
 * app-wide CookieManager, so Flow + Gemini + Google share ONE Google
 * login (login once) and Muse is separate (Meta login). Additional
 * accounts per site use the site's own account switcher: Google
 * sites open accounts.google.com/AddSession (Google's real
 * multi-account flow); Muse / Grok / Dola open the site itself and
 * the user switches accounts inside the site. No cookie hacks.
 * Nothing is cleared on exit: "remember this device" / Google
 * "stay signed in" survive app exit.
 *
 * Network resilience (unchanged): never auto-reloads on network
 * loss; page state is kept, a small offline banner is shown, and
 * only a tab that actually failed to load is retried, and only
 * after connectivity returns. File upload chooser keeps working.
 * WAKE_LOCK: a PARTIAL_WAKE_LOCK is held only while the Flow site
 * is open and the "Upload tetap jalan" toggle is on (default ON).
 * It is released on pause / destroy — never held in background.
 * "Layar nyala" (FLAG_KEEP_SCREEN_ON) is OFF by default.
 */
public class MainActivity extends AppCompatActivity implements WorkspaceDrawer.Host, TopBar.Host {

    private static final int REQ_AUDIO = 1001;

    private final Map<String, WebView> webViews = new LinkedHashMap<>();
    private final Map<String, Boolean> pageLoaded = new HashMap<>();
    private final Map<String, Boolean> pageFailed = new HashMap<>();
    private String currentSiteId = "muse";

    private FrameLayout container;
    private TextView offlineBanner;
    private WorkspaceDrawer drawer;
    private TopBar topBar;
    private Zee3D zee3D; // v1.7.0: floating chibi Zee avatar inside the app
    private PowerManager.WakeLock wakeLock;
    private boolean networkAvailable = true;

    private ValueCallback<Uri[]> fileChooserCallback;
    private PermissionRequest pendingPermissionRequest;
    private ConnectivityManager.NetworkCallback networkCallback;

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
        return currentSiteId;
    }

    @Override
    public int currentAccountIndex() {
        return WorkspaceStore.getActiveAccount(this, currentSiteId);
    }

    @Override
    public String currentProcessSuffix() {
        return "main";
    }

    /**
     * v1.5.1 — per-account logout. Account 2/3 live in their own
     * process: mark for wipe on next open + delete their stored
     * session (snapshot + data dir). Account 1 shares this process
     * with the other account-1 sites, so wiping it live also clears
     * their cookies — the dialog says so plainly.
     */
    @Override
    public void onLogoutAccount(final String siteId, final int index) {
        final String name = WorkspaceStore.getAccountName(this, siteId, index);
        if (index > 0) {
            AccountSession.setClearOnOpen(this, siteId, index);
            AccountSession.deleteAccountDataDir(this, siteId, index);
            Toast.makeText(this,
                    "Sesi " + name + " dihapus — buka akun itu lagi untuk login baru. Akun lain tidak berubah.",
                    Toast.LENGTH_LONG).show();
            if (drawer != null) drawer.rebuild();
            return;
        }
        // Account 1: wipe this process's live session now.
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Keluar dari " + name + "?")
                .setMessage("Sesi login " + name + " akan dihapus. Karena akun 1 berbagi proses utama, "
                        + "sesi login site lain (Flow, Gemini, Google) di akun 1 juga ikut keluar "
                        + "dan harus login lagi nanti. Akun 2/3 tidak berubah.")
                .setPositiveButton("Keluar", (d, which) -> AccountSession.clearLiveSession(() -> runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this,
                            "Sesi " + name + " dihapus — silakan login lagi.",
                            Toast.LENGTH_LONG).show();
                    WebView current = webViews.get(siteId);
                    if (current != null) current.loadUrl(SiteCatalog.byId(siteId).url);
                })))
                .setNegativeButton("Batal", null)
                .show();
    }

    @Override
    public void onSelectAccount(String siteId, int accountIndex) {
        // v1.4.2: real isolation — account 2/3 live in their own
        // process activity; account 1 is this activity's WebView.
        // Selecting an account only switches; it never logs anyone out.
        if (accountIndex > 0) {
            Toast.makeText(this, WorkspaceStore.getAccountName(this, siteId, accountIndex)
                            + " dibuka di sesi terpisah (:" + AccountRouter.processSuffixFor(siteId, accountIndex)
                            + ") — login dengan akun berbeda di sini.",
                    Toast.LENGTH_LONG).show();
            AccountRouter.openAccount(this, siteId, accountIndex);
            return;
        }
        // v1.5.1: account 1. In fallback mode (shared cookie jar) the
        // jar may currently hold another slot's cookies — swap it to
        // this slot first, then show/reload this site's WebView.
        final int prev = WorkspaceStore.getActiveAccount(this, siteId);
        WorkspaceStore.setActiveAccount(this, siteId, 0);
        if (AccountSession.isFallbackMode(this)) {
            final String id = siteId;
            AccountSession.switchSlotFallback(this, siteId, prev, 0, () -> runOnUiThread(() -> {
                openSiteWebView(id);
                WebView wv = webViews.get(id);
                if (wv != null) wv.reload();
            }));
            return;
        }
        openSiteWebView(siteId);
        if (drawer != null) drawer.rebuild();
    }

    @Override
    public String flavorNote() {
        return "Varian GABUNG: akun 1 Flow, Gemini, dan Google berbagi satu akun Google — login sekali, ketiganya ikut. Muse terpisah (login Meta). Akun 2/3 tiap site berjalan di proses sendiri (:muse2, :flow2, ...), jadi loginnya benar-benar terpisah.";
    }

    @Override
    public void onOpenSite(String siteId) {
        openSite(siteId);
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
        WebView current = webViews.get(currentSiteId);
        if (current != null && current.canGoBack()) current.goBack();
        else Toast.makeText(this, "Sudah di halaman pertama.", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onRefresh() {
        WebView current = webViews.get(currentSiteId);
        if (current != null) current.reload();
    }

    @Override
    public void onGoHome() {
        openSite("muse");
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

    // ---- WebView setup (same settings as v1.1–v1.3) ----

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createSiteWebView(final SiteCatalog.Site site) {
        // v1.7.3: apply the saved proxy BEFORE creating the WebView,
        // so the first page load already goes through it (no-op if
        // the proxy is off or unchanged in this process).
        ProxySettings.apply(this);
        final WebView wv = new WebView(this);
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
        WebSettings settings = wv.getSettings();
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
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(@NonNull WebView view,
                                                    @NonNull WebResourceRequest request) {
                return false; // keep navigation inside the app
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                DownloadHelper.onPageFinished(view); // v1.6.4: blob-keeper shim
                pageLoaded.put(site.id, true);
                pageFailed.put(site.id, false);
                if (networkAvailable) hideOfflineBanner();
            }

            @Override
            public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler,
                                                  String host, String realm) {
                // v1.7.3: proxy auth — answer automatically ONLY when
                // the challenge comes from the configured proxy host.
                // Site logins are never answered here (default handling).
                if (ProxySettings.answerAuth(MainActivity.this, handler, host)) return;
                super.onReceivedHttpAuthRequest(view, handler, host, realm);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    pageFailed.put(site.id, true);
                    showOfflineBanner("Jaringan putus / halaman gagal dimuat — halaman tetap terbuka, akan dicoba lagi saat jaringan kembali.");
                }
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView view, int errorCode,
                                        String description, String failingUrl) {
                pageFailed.put(site.id, true);
                showOfflineBanner("Jaringan putus / halaman gagal dimuat — halaman tetap terbuka, akan dicoba lagi saat jaringan kembali.");
            }
        });
        wv.setWebChromeClient(new WebChromeClient() {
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
                        MainActivity.this, Manifest.permission.RECORD_AUDIO)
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
        DownloadHelper.attach(this, wv);
        return wv;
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

    // WAKE_LOCK: hold a PARTIAL_WAKE_LOCK only while the Flow site is
    // open and the toggle is on. Released on site switch away, onPause,
    // and onDestroy — never held while the app is in background.
    private void updateWakeLock() {
        boolean want = WorkspaceStore.isWakeLockEnabled(this) && "flow".equals(currentSiteId);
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

    /** Open a site's ACTIVE account fullscreen (creating its WebView on first use). */
    private void openSite(String siteId) {
        // v1.4.2: account 2/3 are NOT WebViews here — they live in
        // their own process activity. Route to it instead.
        if (WorkspaceStore.getActiveAccount(this, siteId) > 0) {
            AccountRouter.openActiveAccount(this, siteId);
            return;
        }
        openSiteWebView(siteId);
    }

    private void openSiteWebView(String siteId) {
        SiteCatalog.Site site = SiteCatalog.byId(siteId);
        if (site == null) site = SiteCatalog.byId("muse");
        currentSiteId = site.id;
        WorkspaceStore.setLastSite(this, site.id);
        WebView wv = webViews.get(site.id);
        if (wv == null) {
            wv = createSiteWebView(site);
            webViews.put(site.id, wv);
            container.addView(wv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            wv.loadUrl(site.url);
        }
        // v1.5.1: this slot was logged out from another activity —
        // wipe the live session and reload to a fresh login page.
        if (AccountSession.consumeClearOnOpen(this, site.id, 0)) {
            final WebView target = wv;
            final String url = site.url;
            final String siteIdFinal = site.id;
            AccountSession.clearLiveSession(() -> runOnUiThread(() -> {
                Toast.makeText(MainActivity.this,
                        "Sesi " + WorkspaceStore.getAccountName(MainActivity.this, siteIdFinal, 0)
                                + " sudah dihapus — silakan login lagi.",
                        Toast.LENGTH_LONG).show();
                target.loadUrl(url);
            }));
        }
        for (Map.Entry<String, WebView> e : webViews.entrySet()) {
            e.getValue().setVisibility(e.getKey().equals(site.id) ? View.VISIBLE : View.GONE);
        }
        if (drawer != null) {
            drawer.rebuild();
            drawer.hide();
        }
        if (topBar != null) topBar.refresh();
        updateWakeLock();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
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

        // v1.6: slim persistent top bar (~68dp) above the page —
        // "AI G" + profile email, hamburger + account chips for the
        // open site. The old floating hamburger is gone; the page
        // starts below the bar. Root stays a FrameLayout so the
        // workspace drawer can still overlay the whole screen.
        FrameLayout root = new FrameLayout(this);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setBackgroundColor(Color.parseColor("#111827"));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        topBar = new TopBar(this, this);
        content.addView(topBar.getView());

        container = new FrameLayout(this);
        content.addView(container, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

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
        container.addView(offlineBanner, bannerParams);

        // Workspace drawer (hidden until the hamburger is tapped).
        drawer = new WorkspaceDrawer(this, this);
        drawer.setOnHideListener(() -> {
            // v1.6: no floating hamburger to restore — just refresh
            // the top bar (names may have changed in the drawer).
            if (topBar != null) topBar.refresh();
        });
        root.addView(drawer.getView());

        // v1.7.0: Zee 3D floating avatar (inside the app only).
        zee3D = Zee3D.attach(this, root, container, drawer.getView());

        setContentView(root);
        applyKeepScreenOn();

        // Open the last site (default Muse); restore WebView state if any.
        String startSite = savedInstanceState != null
                ? savedInstanceState.getString("site", WorkspaceStore.getLastSite(this))
                : WorkspaceStore.getLastSite(this);
        if (savedInstanceState != null) {
            for (SiteCatalog.Site site : WorkspaceStore.getAddedSites(this)) {
                Bundle b = savedInstanceState.getBundle("web_" + site.id);
                if (b != null) {
                    WebView wv = createSiteWebView(site);
                    webViews.put(site.id, wv);
                    container.addView(wv, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                    wv.restoreState(b);
                }
            }
        }
        openSite(startSite);

        // --- Network monitoring: never auto-reload, only retry a failed site ---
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
                    // Reload ONLY the current site, and only if it had failed.
                    boolean failed = Boolean.TRUE.equals(pageFailed.get(currentSiteId));
                    boolean loaded = Boolean.TRUE.equals(pageLoaded.get(currentSiteId));
                    if (failed || !loaded) {
                        pageFailed.put(currentSiteId, false);
                        WebView current = webViews.get(currentSiteId);
                        if (current != null) current.reload();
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
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // v1.4.2: coming back from an account 2/3 activity (or from
        // SiteActivity) — open the requested site's active account.
        if (intent != null) {
            String siteId = intent.getStringExtra(WorkspaceStore.EXTRA_SITE_ID);
            if (siteId != null) openSite(siteId);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("site", currentSiteId);
        for (Map.Entry<String, WebView> e : webViews.entrySet()) {
            if (e.getValue() != null) {
                Bundle b = new Bundle();
                e.getValue().saveState(b);
                outState.putBundle("web_" + e.getKey(), b);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (zee3D != null) zee3D.onPause();
        for (WebView wv : webViews.values()) if (wv != null) wv.onPause();
        // v1.5.1: in fallback mode (shared cookie jar) snapshot every
        // account-1 site's cookies now, so the next slot can restore
        // its own set when switching back.
        if (AccountSession.isFallbackMode(this)) {
            for (String id : webViews.keySet()) {
                AccountSession.snapshotCookies(this, id, 0);
            }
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
        for (WebView wv : webViews.values()) if (wv != null) wv.onResume();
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
        for (WebView wv : webViews.values()) if (wv != null) wv.destroy();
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
        WebView current = webViews.get(currentSiteId);
        if (current != null && current.canGoBack()) {
            current.goBack();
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

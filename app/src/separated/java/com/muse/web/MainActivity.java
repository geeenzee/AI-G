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
 * AI G v1.7.12 — separated flavor only (src/separated), launcher chat activity.
 *
 * Hosts the MAIN-process sites fullscreen (Muse, Google, Grok, Dola —
 * one WebView each, created lazily, kept alive). Flow and Gemini run
 * in their own processes (:flow / :gemini) with their own Google
 * sessions, so opening one of those from Home starts its activity
 * instead (FlowActivity / GeminiActivity, account 2/3 in
 * SiteActivity subclasses, slot 4–10 in SlotActivity).
 *
 * v1.7.12: the WORKSPACE drawer is gone — Proxy, Unduhan, Zee 3D,
 * Drive sync, Jaringan and Pengaturan moved to HomeActivity tab
 * Saya. This activity is only the chat screen now; the top bar is
 * TopBar ("← Accounts" | title | "Refresh").
 *
 * Session persistence, offline banner (no auto-reload), file upload
 * chooser, mic, downloads to Download/AI G: same as v1.1–v1.3.
 * No WAKE_LOCK is held here (Flow is not hosted in this activity);
 * the toggle still applies in FlowActivity. "Layar nyala"
 * (FLAG_KEEP_SCREEN_ON) is OFF by default.
 */
public class MainActivity extends AppCompatActivity implements TopBar.Host {

    private static final int REQ_AUDIO = 1001;

    /** Main-process site ids hosted here (Flow/Gemini are separate activities). */
    private static boolean isMainProcessSite(String siteId) {
        return "muse".equals(siteId) || "google".equals(siteId)
                || "grok".equals(siteId) || "dola".equals(siteId);
    }

    private final Map<String, WebView> webViews = new LinkedHashMap<>();
    private final Map<String, Boolean> pageLoaded = new HashMap<>();
    private final Map<String, Boolean> pageFailed = new HashMap<>();
    private String currentSiteId = "muse";

    private FrameLayout container;
    private TextView offlineBanner;
    private TopBar topBar;
    private Zee3D zee3D; // v1.7.0: floating chibi Zee avatar inside the app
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

    // ---- TopBar.Host ----

    @Override
    public String currentSiteId() {
        return currentSiteId;
    }

    @Override
    public int currentAccountIndex() {
        return WorkspaceStore.getActiveAccount(this, currentSiteId);
    }

    @Override
    public void onRefreshQuota() {
        // v1.7.10: "Refresh" = refresh kuota Muse + muat ulang halaman.
        // Di luar Muse, QuotaRefresh.refresh memanggil onDone (muat ulang)
        // setelah menampilkan toast "Kuota hanya tersedia untuk Muse".
        QuotaRefresh.refresh(this, webViews.get(currentSiteId),
                currentSiteId, currentAccountIndex(), this::onRefresh);
    }

    public void onRefresh() {
        WebView current = webViews.get(currentSiteId);
        if (current != null) current.reload();
    }

    private void openSiteActivity(String siteId, boolean accountChooser) {
        Intent i;
        if ("flow".equals(siteId)) {
            i = new Intent(this, FlowActivity.class);
        } else if ("gemini".equals(siteId)) {
            i = new Intent(this, GeminiActivity.class);
        } else {
            return;
        }
        if (accountChooser) i.putExtra(WorkspaceStore.EXTRA_ACCOUNT_CHOOSER, true);
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(i);
    }

    private void applyKeepScreenOn() {
        if (WorkspaceStore.isKeepScreenOn(this)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    // ---- WebView setup (same settings as v1.1–v1.3) ----

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createSiteWebView(final SiteCatalog.Site site) {
        // v1.7.3: apply the saved proxy BEFORE creating the WebView,
        // so the first page load already goes through it (no-op if
        // the proxy is off or unchanged in this process).
        ProxySettings.apply(this);
        final WebView wv = new WebView(this);
        // v1.7.9: pasang bridge kuota SEBELUM loadUrl (lihat MainActivity combined).
        if ("muse".equals(site.id)) QuotaFetcher.installBridge(wv, this);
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
                // v1.7.9: kirim pesan grup tertunda untuk akun ini (kalau ada).
                GroupPending.deliverIfPending(MainActivity.this, view, site.id,
                        WorkspaceStore.getActiveAccount(MainActivity.this, site.id));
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

    /** Open a main-process site fullscreen (creating its WebView on first use). */
    private void openSite(String siteId) {
        // v1.4.2: account 2/3 are NOT WebViews here — own process activity.
        if (WorkspaceStore.getActiveAccount(this, siteId) > 0) {
            AccountRouter.openActiveAccount(this, siteId);
            return;
        }
        if (!isMainProcessSite(siteId)) {
            openSiteActivity(siteId, false);
            return;
        }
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
        if (topBar != null) topBar.refresh();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent == null) return;
        String siteId = intent.getStringExtra(WorkspaceStore.EXTRA_SITE_ID);
        if (siteId == null) return;
        // v1.4.2: route through the active account (account 2/3 go to
        // their own process activity); Flow/Gemini account 1 go to
        // their own TabActivity. The old EXTRA_ACCOUNT_CHOOSER path
        // (Google AddSession) is no longer used — accounts are now
        // isolated by process, so there is nothing fake to switch to.
        if (WorkspaceStore.getActiveAccount(this, siteId) > 0) {
            AccountRouter.openActiveAccount(this, siteId);
        } else if (isMainProcessSite(siteId)) {
            openSite(siteId);
        } else {
            openSiteActivity(siteId, false);
        }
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
        // overlays (offline banner, Zee 3D) can float above the page.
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

        // v1.7.0: Zee 3D floating avatar (inside the app only).
        zee3D = Zee3D.attach(this, root, container, null);

        setContentView(root);
        applyKeepScreenOn();

        // Open the last site (default Muse); if it is Flow/Gemini, fall
        // back to Muse here — those live in their own activities.
        // v1.7.11 — AKAR BUG ROUTING (seperti combined): onCreate dulu
        // hanya menghormati intentSite kalau main-process; Flow/Gemini
        // dari intent DIABAIKAN, jadi ketuk kartu itu dari Home
        // (instance baru) selalu membuka site terakhir (= Muse).
        // onNewIntent sudah benar, tapi hanya jalan kalau instance
        // sudah ada / EXTRA_ACCOUNT_CHOOSER diset (tidak pernah diset
        // AccountRouter). Perbaikan: openSite(startSite) tetap jalan
        // dulu (supaya MainActivity di bawah tetap termuat untuk tombol
        // back), lalu site non-main-process dari intent dibuka di
        // atasnya — bukan malah membuka Muse.
        String intentSite = getIntent() != null
                ? getIntent().getStringExtra(WorkspaceStore.EXTRA_SITE_ID) : null;
        String startSite = savedInstanceState != null
                ? savedInstanceState.getString("site", WorkspaceStore.getLastSite(this))
                : WorkspaceStore.getLastSite(this);
        if (!isMainProcessSite(startSite)) startSite = "muse";
        if (intentSite != null && isMainProcessSite(intentSite)) startSite = intentSite;
        if (savedInstanceState != null) {
            for (SiteCatalog.Site site : WorkspaceStore.getAddedSites(this)) {
                if (!isMainProcessSite(site.id)) continue;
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
        if (intentSite != null && SiteCatalog.byId(intentSite) != null
                && !isMainProcessSite(intentSite)) {
            if (WorkspaceStore.getActiveAccount(this, intentSite) > 0) {
                AccountRouter.openActiveAccount(this, intentSite);
            } else {
                openSiteActivity(intentSite, false);
            }
        }
        if (getIntent() != null
                && getIntent().getBooleanExtra(WorkspaceStore.EXTRA_ACCOUNT_CHOOSER, false)) {
            onNewIntent(getIntent());
        }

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
        // v1.5: push workspace changes to the cloud (debounced, Google profiles only).
        CloudSync.pushIfDirty(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // v1.7.3: re-apply the saved proxy (no-op if unchanged) — the
        // proxy may have changed in Saya (or another activity/process).
        ProxySettings.apply(this);
        if (zee3D != null) zee3D.onResume();
        for (WebView wv : webViews.values()) if (wv != null) wv.onResume();
        applyKeepScreenOn();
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
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // v1.7.10: tombol back HP di layar chat kembali ke Home (Pesan),
        // sama seperti tombol "← Accounts" — tidak lagi mundur di halaman WebView.
        finish();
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

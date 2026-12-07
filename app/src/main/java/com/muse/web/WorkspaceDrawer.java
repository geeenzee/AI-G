package com.muse.web;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.List;

/**
 * AI G v1.4.2 — the WORKSPACE drawer (shared by both flavors, src/main).
 *
 * Built fresh in code, no copied resources. Fixes the v1.4.1
 * complaints, confirmed by the user's screenshots:
 *  1. Drawer was STILL too big and its "WORKSPACE" header overlapped
 *     the hamburger (the ≡ sat on top of the W/O letters). v1.4.2:
 *     the panel is NARROWER — min(320dp, 85% of screen width) —
 *     the header is a clean row (title + gear + close, no hamburger
 *     inside it), and the hamburger button HIDES while the drawer is
 *     open and comes back when it closes, so the two can never
 *     overlap. Cards/chips are smaller still (see sizes below).
 *  2. Account slots were fake (Muse AI 1/2/3 all opened the same
 *     login). v1.4.2: slots are real — see AccountRouter / SiteActivity:
 *     each account runs in its own process with its own WebView data
 *     directory suffix. This drawer only routes; it holds no session.
 *  3. Rename (v1.4.2, ALL sites): every account chip can be renamed
 *     — long-press the chip, or tap the small ✎ button next to it —
 *     which opens a name dialog (Simpan/Batal). The name is persisted
 *     in WorkspaceStore and shown in the workspace instead of the
 *     default "<Short> AI <n>". Works for Muse, Flow, Gemini, Google,
 *     Grok, Dola and any site added via + SITE.
 *
 * Contents, top to bottom:
 *   header  "WORKSPACE" + gear (scrolls to settings) + close (X)
 *   "PROFIL" — active Google/email profile + sync status + logout
 *   "SITE SAYA" — one compact card per added site: badge + name +
 *             URL, then its account rows (chip + ✎, active row also
 *             carries "+ Akun")
 *   "+ SITE"  — opens the "TAMBAH SITE" dialog (fixed local catalog)
 *   "PENGATURAN" — "Layar nyala" (default OFF),
 *             "Upload tetap jalan" (default ON) and "Zee 3D"
 *             (default ON, v1.7.0) switch rows
 *   "NAVIGASI" — Back, Refresh, Home buttons, full words
 *   footer note describing the flavour's login behaviour
 */
public final class WorkspaceDrawer {

    /** Implemented by the hosting activity (MainActivity / TabActivity / SiteActivity). */
    public interface Host {
        void onOpenSite(String siteId);
        void onSelectAccount(String siteId, int accountIndex);
        void onAddAccount(String siteId);
        void onGoBack();
        void onRefresh();
        void onGoHome();
        boolean isKeepScreenOn();
        void setKeepScreenOn(boolean on);
        boolean isWakeLockEnabled();
        void setWakeLockEnabled(boolean on);
        /** v1.7.0: "Zee 3D" floating avatar toggle. */
        boolean isZee3DEnabled();
        void setZee3DEnabled(boolean on);
        String flavorNote();
        String currentSiteId();
        /** v1.5.1: which account slot this activity is showing (0 = account 1). */
        int currentAccountIndex();
        /** v1.5.1: WebView process suffix of the shown slot ("main", "muse2", "flow", ...). */
        String currentProcessSuffix();
        /** v1.5.1: wipe one account slot's session (other slots untouched). */
        void onLogoutAccount(String siteId, int accountIndex);
        /** v1.5.2: ask Google for the Drive AppData scope on demand (drawer "Izinkan Drive"). */
        void onRequestDrivePermission();
    }

    private final Activity activity;
    private final Host host;
    private final FrameLayout root;
    private final LinearLayout sitesContainer;
    /** v1.5: active profile + sync status, rebuilt with the sites. */
    private final LinearLayout profileContainer;
    private final ScrollView scrollView;
    private LinearLayout settingsSection;
    /** v1.7.3: PROXY form fields (values refreshed from saved prefs in rebuild()). */
    private Switch proxySwitch;
    private EditText proxyHostInput;
    private EditText proxyPortInput;
    private EditText proxyUserInput;
    private EditText proxyPassInput;
    /** Called whenever the drawer hides (close / dim tap / navigation), so the host can show its hamburger again. */
    private Runnable onHideListener;

    public void setOnHideListener(Runnable listener) {
        onHideListener = listener;
    }

    public WorkspaceDrawer(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        Context ctx = activity;

        root = new FrameLayout(ctx);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setVisibility(View.GONE);

        // Dimmed area — tapping it closes the drawer.
        View dim = new View(ctx);
        dim.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dim.setBackgroundColor(Color.parseColor("#B3000000"));
        dim.setOnClickListener(v -> hide());
        root.addView(dim);

        // Left panel: NARROW — min(320dp, 85% of screen width), full height.
        // v1.4.1 used 88% with no cap and oversized content; the panel
        // filled the whole screen on a phone.
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int panelWidth = Math.min(dp(320), (int) (dm.widthPixels * 0.85));
        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.parseColor("#111827"));
        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                panelWidth, ViewGroup.LayoutParams.MATCH_PARENT);
        panelParams.gravity = Gravity.START;
        root.addView(panel, panelParams);

        scrollView = new ScrollView(ctx);
        scrollView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        panel.addView(scrollView);

        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(20));
        scrollView.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // --- Header: WORKSPACE + gear + close (NO hamburger here) ---
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(ctx);
        title.setText("WORKSPACE");
        title.setTextColor(Color.WHITE);
        title.setTextSize(15);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMargins(0, 0, dp(8), 0);
        header.addView(title, titleParams);
        Button gear = new Button(ctx);
        gear.setText("\u2699"); // gear glyph, text (not emoji)
        gear.setTextSize(16);
        gear.setTextColor(Color.WHITE);
        gear.setBackgroundColor(Color.TRANSPARENT);
        gear.setMinWidth(dp(36));
        gear.setMinimumWidth(dp(36));
        gear.setMinimumHeight(dp(36));
        gear.setPadding(0, 0, 0, 0);
        gear.setOnClickListener(v -> {
            if (settingsSection != null) {
                scrollView.post(() -> scrollView.smoothScrollTo(0, settingsSection.getTop()));
            }
            Toast.makeText(ctx, "Pengaturan ada di bawah.",
                    Toast.LENGTH_SHORT).show();
        });
        header.addView(gear);
        Button close = new Button(ctx);
        close.setText("\u2715"); // X glyph, text (not emoji)
        close.setTextSize(16);
        close.setTextColor(Color.WHITE);
        close.setBackgroundColor(Color.TRANSPARENT);
        close.setMinWidth(dp(36));
        close.setMinimumWidth(dp(36));
        close.setMinimumHeight(dp(36));
        close.setPadding(0, 0, 0, 0);
        close.setOnClickListener(v -> hide());
        header.addView(close);
        content.addView(header);
        addSpacer(content, 10);

        // --- v1.5: active profile (name/email + logout + sync) ---
        content.addView(sectionLabel(ctx, "PROFIL"));
        addSpacer(content, 8);
        profileContainer = new LinearLayout(ctx);
        profileContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(profileContainer);
        addSpacer(content, 14);

        // --- v1.7.3: PROXY — host/port/username/password + Aktif/Nonaktif.
        // Di bawah PROFIL, di atas SITE SAYA. Nilai tersimpan persisten
        // (ProxySettings, SharedPreferences "aig_proxy") dan bertahan
        // setelah update; "Simpan & terapkan proxy" menerapkan lalu
        // memuat ulang halaman yang sedang terbuka.
        content.addView(sectionLabel(ctx, "PROXY"));
        addSpacer(content, 8);
        LinearLayout proxyBox = new LinearLayout(ctx);
        proxyBox.setOrientation(LinearLayout.VERTICAL);
        proxyBox.setBackgroundColor(Color.parseColor("#1F2937"));
        proxyBox.setPadding(dp(12), dp(10), dp(12), dp(10));
        proxySwitch = new Switch(ctx);
        proxySwitch.setText("Proxy aktif");
        proxySwitch.setTextColor(Color.WHITE);
        proxySwitch.setTextSize(14);
        proxySwitch.setChecked(ProxySettings.isEnabled(ctx));
        proxyBox.addView(proxySwitch);
        addSpacer(proxyBox, 6);
        proxyHostInput = proxyField(ctx, proxyBox, "Host", "contoh: gate.ghostproxies.net",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                ProxySettings.getHost(ctx));
        proxyPortInput = proxyField(ctx, proxyBox, "Port", "8080",
                InputType.TYPE_CLASS_NUMBER,
                String.valueOf(ProxySettings.getPort(ctx)));
        proxyUserInput = proxyField(ctx, proxyBox, "Username", "username proxy",
                InputType.TYPE_CLASS_TEXT, ProxySettings.getUsername(ctx));
        proxyPassInput = proxyField(ctx, proxyBox, "Password", "password proxy",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                ProxySettings.getPassword(ctx));
        Button proxySave = new Button(ctx);
        proxySave.setText("Simpan & terapkan proxy");
        proxySave.setTextSize(13);
        proxySave.setTextColor(Color.WHITE);
        proxySave.setBackgroundColor(Color.parseColor("#0F766E"));
        proxySave.setMinimumHeight(dp(44));
        proxySave.setPadding(dp(14), dp(8), dp(14), dp(8));
        proxySave.setOnClickListener(v -> saveProxy());
        LinearLayout.LayoutParams proxySaveParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        proxySaveParams.setMargins(0, dp(8), 0, 0);
        proxyBox.addView(proxySave, proxySaveParams);
        addSpacer(proxyBox, 8);
        TextView proxyNote = new TextView(ctx);
        proxyNote.setText("Proxy berlaku untuk semua situs di AI G.");
        proxyNote.setTextColor(Color.parseColor("#9CA3AF"));
        proxyNote.setTextSize(11);
        proxyBox.addView(proxyNote);
        content.addView(proxyBox);
        addSpacer(content, 14);

        // --- v1.6.6: UNDUHAN — in-app list of the app's own downloads
        // (Downloads / "AI G"), so the user can install an APK from
        // here instead of leaving the app for the file manager.
        content.addView(sectionLabel(ctx, "UNDUHAN"));
        addSpacer(content, 8);
        Button downloadsBtn = new Button(ctx);
        downloadsBtn.setText("Lihat Unduhan");
        downloadsBtn.setTextSize(14);
        downloadsBtn.setTextColor(Color.WHITE);
        downloadsBtn.setBackgroundColor(Color.parseColor("#0F766E"));
        downloadsBtn.setMinimumHeight(dp(44));
        downloadsBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        downloadsBtn.setOnClickListener(v -> showDownloadsDialog());
        content.addView(downloadsBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addSpacer(content, 14);

        // --- Site list ---
        content.addView(sectionLabel(ctx, "SITE SAYA"));
        addSpacer(content, 8);
        sitesContainer = new LinearLayout(ctx);
        sitesContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(sitesContainer);

        // --- + SITE button ---
        Button addSite = new Button(ctx);
        addSite.setText("+  SITE");
        addSite.setTextSize(14);
        addSite.setTextColor(Color.WHITE);
        addSite.setBackgroundColor(Color.parseColor("#0F766E"));
        addSite.setMinimumHeight(dp(44));
        addSite.setPadding(dp(14), dp(8), dp(14), dp(8));
        addSite.setOnClickListener(v -> showAddSiteDialog());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addParams.setMargins(0, dp(8), 0, 0);
        content.addView(addSite, addParams);
        addSpacer(content, 14);

        // --- Settings: two switch rows ---
        settingsSection = new LinearLayout(ctx);
        settingsSection.setOrientation(LinearLayout.VERTICAL);
        settingsSection.addView(sectionLabel(ctx, "PENGATURAN"));
        addSpacer(settingsSection, 8);
        settingsSection.addView(switchRow(ctx,
                "Layar nyala",
                "Layar HP tetap menyala selama aplikasi dibuka.",
                host.isKeepScreenOn(),
                on -> host.setKeepScreenOn(on)));
        addSpacer(settingsSection, 8);
        settingsSection.addView(switchRow(ctx,
                "Upload tetap jalan",
                "Tahan CPU (WAKE_LOCK) saat Google (Flow) dibuka, supaya upload tetap jalan walau layar mati.",
                host.isWakeLockEnabled(),
                on -> host.setWakeLockEnabled(on)));
        addSpacer(settingsSection, 8);
        settingsSection.addView(switchRow(ctx,
                "Zee 3D",
                "Avatar Zee 3D jalan-jalan bebas di dalam aplikasi — ke atas, ke bawah, muter, bisa digeser dan diketuk.",
                host.isZee3DEnabled(),
                on -> host.setZee3DEnabled(on)));
        content.addView(settingsSection);
        addSpacer(content, 14);

        // --- Navigation: Back / Refresh / Home, full words ---
        content.addView(sectionLabel(ctx, "NAVIGASI"));
        addSpacer(content, 8);
        content.addView(navButton(ctx, "Back", () -> {
            hide();
            host.onGoBack();
        }));
        addSpacer(content, 8);
        content.addView(navButton(ctx, "Refresh", () -> {
            hide();
            host.onRefresh();
        }));
        addSpacer(content, 8);
        content.addView(navButton(ctx, "Home", () -> {
            hide();
            host.onGoHome();
        }));
        addSpacer(content, 14);

        // --- Footer: flavour note ---
        TextView note = new TextView(ctx);
        note.setText(host.flavorNote());
        note.setTextColor(Color.parseColor("#9CA3AF"));
        note.setTextSize(11);
        content.addView(note);

        rebuild();
    }

    public View getView() {
        return root;
    }

    public void show() {
        rebuild();
        root.setVisibility(View.VISIBLE);
    }

    public void hide() {
        if (root.getVisibility() == View.VISIBLE) {
            root.setVisibility(View.GONE);
            if (onHideListener != null) onHideListener.run();
        }
    }

    public boolean isShowing() {
        return root.getVisibility() == View.VISIBLE;
    }

    /** Rebuild the profile section + the site cards (after add-site / add-account / switch / rename). */
    public void rebuild() {
        rebuildProfile();
        refreshProxyFields();
        Context ctx = activity;
        sitesContainer.removeAllViews();
        String current = host.currentSiteId();
        for (SiteCatalog.Site site : WorkspaceStore.getAddedSites(ctx)) {
            sitesContainer.addView(buildSiteCard(ctx, site, site.id.equals(current)));
            addSpacer(sitesContainer, 8);
        }
    }

    /** v1.5: active profile row + sync status + "Sinkronkan sekarang" + logout. */
    private void rebuildProfile() {
        final Context ctx = activity;
        profileContainer.removeAllViews();
        final ProfileStore.Profile p = ProfileStore.getActiveProfile(ctx);
        if (p == null) {
            TextView none = new TextView(ctx);
            none.setText("Belum login.");
            none.setTextColor(Color.parseColor("#9CA3AF"));
            none.setTextSize(12);
            profileContainer.addView(none);
            return;
        }

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView initial = new TextView(ctx);
        initial.setText(p.name.isEmpty() ? "?" : p.name.substring(0, 1).toUpperCase());
        initial.setTextColor(Color.WHITE);
        initial.setTextSize(14);
        initial.setGravity(Gravity.CENTER);
        initial.setBackgroundColor(Color.parseColor("#0F766E"));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(36), dp(36));
        ip.setMargins(0, 0, dp(10), 0);
        row.addView(initial, ip);
        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(ctx);
        name.setText(p.name);
        name.setTextColor(Color.WHITE);
        name.setTextSize(14);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView email = new TextView(ctx);
        email.setText(p.email + (p.isGoogle() ? "" : "  (profil email — lokal saja)"));
        email.setTextColor(Color.parseColor("#9CA3AF"));
        email.setTextSize(11);
        email.setSingleLine(true);
        email.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(email);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button logout = new Button(ctx);
        logout.setText("Keluar");
        logout.setTextSize(12);
        logout.setSingleLine(true);
        logout.setTextColor(Color.WHITE);
        logout.setBackgroundColor(Color.parseColor("#374151"));
        logout.setMinimumHeight(dp(36));
        logout.setMinWidth(dp(64));
        logout.setMinimumWidth(dp(64));
        logout.setPadding(dp(10), dp(6), dp(10), dp(6));
        logout.setOnClickListener(v -> showLogoutDialog(p));
        row.addView(logout);
        profileContainer.addView(row);
        addSpacer(profileContainer, 6);

        // Sync status (honest: never claims cloud when it is not).
        TextView status = new TextView(ctx);
        status.setText(CloudSync.statusText(ctx));
        status.setTextColor(Color.parseColor("#9CA3AF"));
        status.setTextSize(11);
        profileContainer.addView(status);

        if (p.isGoogle()) {
            addSpacer(profileContainer, 6);
            Button sync = new Button(ctx);
            sync.setText("Sinkronkan sekarang");
            sync.setTextSize(12);
            sync.setTextColor(Color.WHITE);
            sync.setBackgroundColor(Color.parseColor("#374151"));
            sync.setMinimumHeight(dp(36));
            sync.setPadding(dp(10), dp(6), dp(10), dp(6));
            sync.setOnClickListener(v -> {
                sync.setEnabled(false);
                sync.setText("Menyinkronkan…");
                CloudSync.syncNow(ctx, (ok, msg) -> activity.runOnUiThread(() -> {
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
                    rebuild();
                }));
            });
            profileContainer.addView(sync, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // v1.5.2 — "Izinkan Drive": ask Google for the Drive
            // AppData scope on demand, without logging out and back
            // in. The v1.5.1 logout/login loop never produced a
            // usable Drive token; this button triggers the consent
            // screen directly and reports the result in a toast.
            addSpacer(profileContainer, 6);
            Button driveBtn = new Button(ctx);
            driveBtn.setText("Izinkan Drive");
            driveBtn.setTextSize(12);
            driveBtn.setTextColor(Color.WHITE);
            driveBtn.setBackgroundColor(Color.parseColor("#0F766E"));
            driveBtn.setMinimumHeight(dp(36));
            driveBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
            driveBtn.setOnClickListener(v -> host.onRequestDrivePermission());
            profileContainer.addView(driveBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // v1.5.1 — SESI AKTIF: which account + process is open right
        // now, on every site. This is how the user can SEE that Gen
        // (:muse2) really is a different session from Zee (main).
        addSpacer(profileContainer, 10);
        TextView sessionLabel = new TextView(ctx);
        sessionLabel.setText("SESI AKTIF");
        sessionLabel.setTextColor(Color.parseColor("#9CA3AF"));
        sessionLabel.setTextSize(11);
        profileContainer.addView(sessionLabel);
        TextView session = new TextView(ctx);
        session.setText(sessionLine(ctx));
        session.setTextColor(Color.parseColor("#5EEAD4"));
        session.setTextSize(12);
        session.setSingleLine(true);
        session.setEllipsize(android.text.TextUtils.TruncateAt.END);
        profileContainer.addView(session);
    }

    /** v1.7.3: one labelled EditText row for the PROXY form. Returns the EditText. */
    private EditText proxyField(Context ctx, LinearLayout parent, String label,
                                String hint, int inputType, String value) {
        TextView l = new TextView(ctx);
        l.setText(label);
        l.setTextColor(Color.parseColor("#9CA3AF"));
        l.setTextSize(11);
        parent.addView(l);
        EditText e = new EditText(ctx);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setSingleLine(true);
        e.setInputType(inputType);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.parseColor("#6B7280"));
        e.setTextSize(13);
        e.setBackgroundColor(Color.parseColor("#374151"));
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(2), 0, dp(6));
        parent.addView(e, p);
        return e;
    }

    /** v1.7.3: refresh the PROXY form from the saved values (called from rebuild()). */
    private void refreshProxyFields() {
        if (proxySwitch != null) proxySwitch.setChecked(ProxySettings.isEnabled(activity));
        if (proxyHostInput != null) proxyHostInput.setText(ProxySettings.getHost(activity));
        if (proxyPortInput != null) proxyPortInput.setText(String.valueOf(ProxySettings.getPort(activity)));
        if (proxyUserInput != null) proxyUserInput.setText(ProxySettings.getUsername(activity));
        if (proxyPassInput != null) proxyPassInput.setText(ProxySettings.getPassword(activity));
    }

    /**
     * v1.7.3: validate + persist the PROXY form, apply it, then reload
     * the open page — the reload happens in the apply callback, so the
     * traffic really goes through the proxy. The drawer closes first
     * so the user sees the page reload.
     */
    private void saveProxy() {
        final Context ctx = activity;
        boolean enabled = proxySwitch != null && proxySwitch.isChecked();
        String proxyHost = proxyHostInput != null ? proxyHostInput.getText().toString().trim() : "";
        String portText = proxyPortInput != null ? proxyPortInput.getText().toString().trim() : "";
        String user = proxyUserInput != null ? proxyUserInput.getText().toString().trim() : "";
        String pass = proxyPassInput != null ? proxyPassInput.getText().toString() : "";
        int port = ProxySettings.DEFAULT_PORT;
        if (!portText.isEmpty()) {
            try {
                port = Integer.parseInt(portText);
            } catch (NumberFormatException e) {
                Toast.makeText(ctx, "Port harus angka.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (port < 1 || port > 65535) {
                Toast.makeText(ctx, "Port harus angka 1–65535.", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        if (enabled && proxyHost.isEmpty()) {
            Toast.makeText(ctx, "Isi host proxy dulu.", Toast.LENGTH_SHORT).show();
            return;
        }
        final String savedHost = proxyHost;
        final int savedPort = port;
        final boolean savedEnabled = enabled;
        ProxySettings.save(ctx, enabled, proxyHost, port, user, pass);
        ProxySettings.apply(ctx, (ok, supported) -> activity.runOnUiThread(() -> {
            if (!supported) {
                Toast.makeText(ctx, "Proxy tidak didukung di WebView HP ini.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (!ok) {
                Toast.makeText(ctx, "Proxy gagal diterapkan — coba lagi.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(ctx, savedEnabled
                            ? "Proxy aktif: " + savedHost + ":" + savedPort + " — halaman dimuat ulang."
                            : "Proxy dimatikan — halaman dimuat ulang.",
                    Toast.LENGTH_LONG).show();
            hide();
            host.onRefresh();
        }));
    }

    /** v1.5.1: "Muse — Gen (:muse2) • sesi terpisah" (or the fallback note on old Android). */
    private String sessionLine(Context ctx) {
        try {
            String siteId = host.currentSiteId();
            SiteCatalog.Site site = SiteCatalog.byId(siteId);
            String siteName = site != null ? site.shortName : siteId;
            int index = host.currentAccountIndex();
            String account = WorkspaceStore.getAccountName(ctx, siteId, index);
            String suffix = host.currentProcessSuffix();
            String proc = "main".equals(suffix) ? "proses utama" : (":" + suffix);
            String mode = "main".equals(suffix) ? "sesi utama" : "sesi terpisah";
            if (AccountSession.isFallbackMode(ctx)) {
                mode += " • ganti sesi (Android lama)";
            }
            return siteName + " — " + account + " (" + proc + ") • " + mode;
        } catch (Exception ignored) {
            return "";
        }
    }

    /** Logout: clears only the ACTIVE profile; workspace data stays on-device for next login. */
    private void showLogoutDialog(final ProfileStore.Profile p) {
        new AlertDialog.Builder(activity)
                .setTitle("Keluar dari " + p.email + "?")
                .setMessage("Workspace profil ini tetap tersimpan di perangkat dan "
                        + "bisa dipakai lagi setelah login. Sesi login di situs "
                        + "(Muse, Flow, Gemini) tidak ikut keluar.")
                .setPositiveButton("Keluar", (d, which) -> {
                    ProfileStore.clearActiveProfile(activity);
                    LoginActivity.signOutGoogle(activity);
                    LoginActivity.goToLogin(activity);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private View buildSiteCard(Context ctx, final SiteCatalog.Site site, boolean isCurrent) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(isCurrent
                ? Color.parseColor("#134E4A") : Color.parseColor("#1F2937"));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));

        // Row 1: badge + name + URL. Tapping opens the site fullscreen.
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setMinimumHeight(dp(56));
        top.setOnClickListener(v -> host.onOpenSite(site.id));

        TextView badge = new TextView(ctx);
        badge.setText(site.badgeLetter);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(16);
        badge.setGravity(Gravity.CENTER);
        badge.setBackgroundColor(site.badgeColor);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        badgeParams.setMargins(0, 0, dp(10), 0);
        top.addView(badge, badgeParams);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(ctx);
        name.setText(site.name);
        name.setTextColor(Color.WHITE);
        name.setTextSize(15);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView url = new TextView(ctx);
        url.setText(site.url.replace("https://", ""));
        url.setTextColor(Color.parseColor("#9CA3AF"));
        url.setTextSize(11);
        url.setSingleLine(true);
        url.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(url);
        if (isCurrent) {
            TextView open = new TextView(ctx);
            open.setText("Sedang dibuka");
            open.setTextColor(Color.parseColor("#5EEAD4"));
            open.setTextSize(11);
            texts.addView(open);
        }
        top.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top);

        // Row 2+: account rows — chip + edit (✎), active row also + "+ Akun".
        // Chip text uses the RENAMED name when set (all sites, not just Muse).
        addSpacer(card, 8);
        int count = WorkspaceStore.getAccountCount(ctx, site.id);
        int active = WorkspaceStore.getActiveAccount(ctx, site.id);
        for (int i = 0; i < count; i++) {
            final int index = i;
            String label = WorkspaceStore.getAccountName(ctx, site.id, i)
                    + (i == active ? "  \u2014  Aktif" : "");
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            Button chip = new Button(ctx);
            chip.setText(label);
            chip.setTextSize(12);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setTextColor(Color.WHITE);
            chip.setBackgroundColor(i == active
                    ? Color.parseColor("#0F766E") : Color.parseColor("#374151"));
            chip.setMinimumHeight(dp(36));
            chip.setMinWidth(0);
            chip.setMinimumWidth(0);
            chip.setPadding(dp(10), dp(6), dp(10), dp(6));
            chip.setOnClickListener(v -> host.onSelectAccount(site.id, index));
            // Long-press the chip to rename the account.
            chip.setOnLongClickListener(v -> {
                showRenameDialog(site, index);
                return true;
            });
            row.addView(chip, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // Small edit (✎) button next to every chip.
            Button edit = new Button(ctx);
            edit.setText("\u270E"); // pencil glyph, text (not emoji)
            edit.setTextSize(13);
            edit.setTextColor(Color.WHITE);
            edit.setBackgroundColor(Color.TRANSPARENT);
            edit.setMinWidth(dp(36));
            edit.setMinimumWidth(dp(36));
            edit.setMinimumHeight(dp(36));
            edit.setPadding(0, 0, 0, 0);
            edit.setOnClickListener(v -> showRenameDialog(site, index));
            LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            editParams.setMargins(dp(6), 0, 0, 0);
            row.addView(edit, editParams);

            // v1.5.1 — "Keluar" for THIS account slot only (every site,
            // every slot): wipes that slot's session so it opens a
            // fresh login page; other slots are never touched.
            Button logoutAccount = new Button(ctx);
            logoutAccount.setText("\u2715"); // X glyph, text (not emoji)
            logoutAccount.setTextSize(13);
            logoutAccount.setTextColor(Color.WHITE);
            logoutAccount.setBackgroundColor(Color.TRANSPARENT);
            logoutAccount.setMinWidth(dp(36));
            logoutAccount.setMinimumWidth(dp(36));
            logoutAccount.setMinimumHeight(dp(36));
            logoutAccount.setPadding(0, 0, 0, 0);
            logoutAccount.setOnClickListener(v -> showLogoutAccountDialog(site, index));
            LinearLayout.LayoutParams logoutParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            logoutParams.setMargins(dp(2), 0, 0, 0);
            row.addView(logoutAccount, logoutParams);

            if (i == active) {
                Button addAccount = new Button(ctx);
                addAccount.setText("+ Akun");
                addAccount.setTextSize(12);
                addAccount.setSingleLine(true);
                addAccount.setTextColor(Color.WHITE);
                addAccount.setBackgroundColor(Color.parseColor("#374151"));
                addAccount.setMinimumHeight(dp(36));
                addAccount.setMinWidth(dp(64));
                addAccount.setMinimumWidth(dp(64));
                addAccount.setPadding(dp(10), dp(6), dp(10), dp(6));
                addAccount.setOnClickListener(v -> host.onAddAccount(site.id));
                LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                addParams.setMargins(dp(6), 0, 0, 0);
                row.addView(addAccount, addParams);
            }
            card.addView(row);
            if (i < count - 1) addSpacer(card, 6);
        }
        return card;
    }

    /** v1.6.6 — downloads list dialog: newest first, tap a row to
     * install (APK) or open it; "Perbarui" refreshes the list. */
    private void showDownloadsDialog() {
        final Context ctx = activity;
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        body.setPadding(pad, dp(8), pad, dp(8));

        final LinearLayout listContainer = new LinearLayout(ctx);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable rebuildList = new Runnable() {
            @Override
            public void run() {
                listContainer.removeAllViews();
                java.util.List<DownloadsList.Item> items = DownloadsList.list(ctx);
                if (items.isEmpty()) {
                    TextView empty = new TextView(ctx);
                    empty.setText("Belum ada unduhan.\n\nFile yang diunduh dari AI G "
                            + "akan muncul di sini (folder Download / \"AI G\").");
                    empty.setTextColor(Color.parseColor("#9CA3AF"));
                    empty.setTextSize(13);
                    empty.setPadding(0, dp(12), 0, dp(12));
                    listContainer.addView(empty);
                    return;
                }
                for (final DownloadsList.Item item : items) {
                    LinearLayout row = new LinearLayout(ctx);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(dp(4), dp(10), dp(4), dp(10));
                    row.setBackgroundColor(Color.parseColor("#1F2937"));
                    TextView name = new TextView(ctx);
                    name.setText(item.name);
                    name.setTextColor(Color.WHITE);
                    name.setTextSize(13);
                    name.setSingleLine(true);
                    name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    row.addView(name);
                    TextView meta = new TextView(ctx);
                    meta.setText(DownloadsList.formatSize(item.sizeBytes)
                            + "  •  " + DownloadsList.formatDate(item.dateMillis)
                            + (item.isApk() ? "  •  ketuk untuk memasang" : ""));
                    meta.setTextColor(Color.parseColor("#9CA3AF"));
                    meta.setTextSize(11);
                    meta.setSingleLine(true);
                    meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    row.addView(meta);
                    row.setOnClickListener(v -> {
                        // Dismiss handled by the caller dialog below
                        // via the stored reference; open after close
                        // so the system installer/viewer is on top.
                        if (downloadsDialog != null) downloadsDialog.dismiss();
                        DownloadsList.openFile(activity, item);
                    });
                    listContainer.addView(row);
                    View gap = new View(ctx);
                    gap.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(6)));
                    listContainer.addView(gap);
                }
            }
        };
        rebuildList.run();

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Unduhan")
                .setView(scroll)
                .setPositiveButton("Perbarui", (d, which) -> {
                    // Rebuild happens in the dismiss listener below;
                    // reopening the dialog shows the fresh list.
                })
                .setNegativeButton("Tutup", null)
                .create();
        downloadsDialog = dialog;
        dialog.setOnDismissListener(d -> downloadsDialog = null);
        // "Perbarui" should refresh IN PLACE, not just close: hook
        // the button after show() and rebuild the list instead of
        // dismissing.
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> rebuildList.run());
    }

    /** The currently open downloads dialog, if any (so a row tap can dismiss it before opening a file). */
    private AlertDialog downloadsDialog;

    /** v1.5.1 — confirm wiping ONE account slot's session. */
    private void showLogoutAccountDialog(final SiteCatalog.Site site, final int index) {
        final Context ctx = activity;
        final String name = WorkspaceStore.getAccountName(ctx, site.id, index);
        new AlertDialog.Builder(activity)
                .setTitle("Keluar dari " + name + "?")
                .setMessage("Sesi login " + name + " (" + site.shortName + ") akan dihapus — "
                        + "akun ini akan membuka halaman login baru. Akun lain di site ini "
                        + "dan di site lain tidak berubah.")
                .setPositiveButton("Keluar", (d, which) -> host.onLogoutAccount(site.id, index))
                .setNegativeButton("Batal", null)
                .show();
    }

    /** Rename dialog (all sites): input + Simpan / Batal, name persisted. */
    private void showRenameDialog(final SiteCatalog.Site site, final int index) {
        final Context ctx = activity;
        final EditText input = new EditText(ctx);
        input.setText(WorkspaceStore.getAccountName(ctx, site.id, index));
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setSelection(input.getText().length());
        int pad = dp(16);
        input.setPadding(pad, dp(10), pad, dp(10));
        new AlertDialog.Builder(activity)
                .setTitle("Ganti nama akun")
                .setMessage("Nama baru untuk akun ini di " + site.name + ":")
                .setView(input)
                .setPositiveButton("Simpan", (d, which) -> {
                    String name = input.getText().toString().trim();
                    WorkspaceStore.setAccountName(ctx, site.id, index, name);
                    rebuild();
                    Toast.makeText(ctx, "Nama akun diganti jadi \""
                                    + WorkspaceStore.getAccountName(ctx, site.id, index) + "\".",
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void showAddSiteDialog() {
        final List<SiteCatalog.Site> candidates = WorkspaceStore.getNotAddedSites(activity);
        if (candidates.isEmpty()) {
            Toast.makeText(activity, "Semua site di katalog sudah ada di workspace.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            names[i] = candidates.get(i).name + "  —  " + candidates.get(i).url;
        }
        final int[] selected = {-1};
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("TAMBAH SITE")
                .setSingleChoiceItems(names, -1, (d, which) -> selected[0] = which)
                .setPositiveButton("TAMBAH SITE", null)
                .setNegativeButton("BATAL", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (selected[0] < 0) {
                Toast.makeText(activity, "Pilih satu site dulu.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            SiteCatalog.Site site = candidates.get(selected[0]);
            WorkspaceStore.addSite(activity, site.id);
            rebuild();
            dialog.dismiss();
            Toast.makeText(activity, site.name + " ditambahkan ke workspace.",
                    Toast.LENGTH_SHORT).show();
        });
    }

    private TextView sectionLabel(Context ctx, String text) {
        TextView label = new TextView(ctx);
        label.setText(text);
        label.setTextColor(Color.parseColor("#9CA3AF"));
        label.setTextSize(11);
        return label;
    }

    private void addSpacer(LinearLayout parent, int dpHeight) {
        View spacer = new View(activity);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(dpHeight)));
        parent.addView(spacer);
    }

    private interface SwitchListener {
        void onChanged(boolean on);
    }

    private View switchRow(Context ctx, String titleText, String subtitleText,
                           boolean checked, final SwitchListener listener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(Color.parseColor("#1F2937"));
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.setMinimumHeight(dp(56));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(ctx);
        title.setText(titleText);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        texts.addView(title);
        TextView subtitle = new TextView(ctx);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(Color.parseColor("#9CA3AF"));
        subtitle.setTextSize(11);
        texts.addView(subtitle);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(ctx);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> listener.onChanged(isChecked));
        row.addView(sw);
        return row;
    }

    private Button navButton(Context ctx, String text, final Runnable action) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setTextSize(14);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor("#374151"));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private int dp(int value) {
        float density = activity.getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }
}

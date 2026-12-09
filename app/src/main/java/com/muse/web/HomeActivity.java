package com.muse.web;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * AI G v1.7.9 — home baru (ganti tampilan utama), layout seperti
 * aplikasi Multi-Agent: bottom nav Pesan | Kontak | Saya.
 *
 * - Pesan: judul + tombol +, search "Cari percakapan, akun, atau
 *   grup", pill filter Semua | Muse | Flow | Gemini | GPT | + Site,
 *   kartu akun (avatar, nama, tag "Muse · Web", "Buka percakapan",
 *   bar kuota Muse) + kartu grup chat.
 * - Kontak: seksi lipat "Grup chat saya" + per provider dengan
 *   hitungan + tombol +, kartu akun + ikon ⚡/✎/🗑 + chip Extra.
 * - Saya: profil + Keluar + sinkronisasi Drive, PROXY, JARINGAN,
 *   UNDUHAN, ZEE, PENGATURAN, Log debug, Buat grup chat, Aksi akun
 *   (v1.7.12: isi drawer WORKSPACE lama pindah ke sini per seksi —
 *   drawer dihapus, tidak ada lagi "Buka workspace lama").
 *
 * FITUR LAMA TETAP ADA: ketuk akun → AccountRouter.openAccount
 * (sesi terpisah per akun, proses sendiri untuk akun 2/3 dan slot
 * 4–10 lewat SlotActivity + alias). Proxy, daftar UNDUHAN + install
 * APK, Zee 3D, auto-login semuanya tinggal di tab Saya. Home ini
 * TIDAK menggantikan MainActivity/TabActivity/SiteActivity, hanya
 * jadi pintu masuknya.
 *
 * Kuota hanya Muse (v1.7.9): bar di kartu + tombol ⟳ dari kartu
 * (jalur HTTP — tanpa WebView di home ini) dan dari dalam chat Muse
 * (tombol "⟳ Kuota" di TopBar, jalur WebView yang lebih andal).
 * Flow/Gemini/GPT: login + chat saja.
 */
public class HomeActivity extends AppCompatActivity {

    private static final String[] MAIN_SITE_IDS = {"muse", "flow", "gemini", "gpt"};

    private int currentPage = 0; // 0 Pesan, 1 Kontak, 2 Saya
    private String selectedFilter = null; // null = Semua
    private String searchQuery = "";
    private boolean groupsExpanded = true;

    private LinearLayout pesanPage;
    private LinearLayout kontakPage;
    private LinearLayout sayaPage;
    private LinearLayout pesanList;
    private LinearLayout kontakList;
    private LinearLayout pillsRow;
    private Button navPesan;
    private Button navKontak;
    private Button navSaya;

    // v1.7.12 — avatar custom: akun yang sedang dipilih gambarnya.
    private ActivityResultLauncher<String> avatarPickerLauncher;
    private String pendingAvatarSite;
    private int pendingAvatarIndex;

    // v1.7.12 — field form PROXY di Saya (disegarkan di renderSaya).
    private Switch proxySwitch;
    private EditText proxyHostInput;
    private EditText proxyPortInput;
    private EditText proxyUserInput;
    private EditText proxyPassInput;
    // v1.7.12 — teks status yang disegarkan di renderSaya().
    private TextView networkStatusText;
    private TextView syncStatusText;

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // v1.7.12 — pemilih gambar galeri untuk avatar custom per akun.
        // Satu sumber data (AvatarStore): ganti di Kontak langsung
        // keganti juga di Pesan karena keduanya membaca file yang sama.
        avatarPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(), uri -> {
                    if (uri == null || pendingAvatarSite == null) return;
                    String siteId = pendingAvatarSite;
                    int index = pendingAvatarIndex;
                    boolean ok = AvatarStore.saveAvatar(this, siteId, index, uri);
                    Toast.makeText(this, ok
                                    ? "Avatar diganti."
                                    : "Avatar gagal disimpan — coba gambar lain.",
                            Toast.LENGTH_SHORT).show();
                    if (ok) {
                        renderPesan();
                        renderKontak();
                    }
                });
        // v1.7.11: bersihkan kartu akun hantu satu kali (Flow/Gemini/
        // GPT/Google "AI 1" yang tidak pernah ditambah user — lihat
        // WorkspaceStore.migrateGhostAccountsV1711). Muse tidak disentuh.
        WorkspaceStore.migrateGhostAccountsV1711(this);
        // v1.7.10: bersihkan video sementara (> 24 jam / > 500 MB)
        // setiap kali aplikasi dibuka (hanya folder video-temp,
        // tidak pernah Download/AI G).
        DownloadHelper.cleanupTempVideos(this);
        // v1.7.9: 4 tab tetap selalu ada di workspace (Muse | Flow |
        // Gemini | GPT) — kalau pengguna lama belum punya GPT, tambahkan.
        for (String id : MAIN_SITE_IDS) {
            boolean found = false;
            for (SiteCatalog.Site s : WorkspaceStore.getAddedSites(this)) {
                if (id.equals(s.id)) { found = true; break; }
            }
            if (!found) WorkspaceStore.addSite(this, id);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- isi (3 halaman) ----
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(body);

        pesanPage = buildPesanPage();
        kontakPage = buildKontakPage();
        sayaPage = buildSayaPage();
        body.addView(pesanPage);
        body.addView(kontakPage);
        body.addView(sayaPage);

        // ---- bottom nav ----
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.parseColor("#111827"));
        nav.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        navPesan = navButton("Pesan");
        navKontak = navButton("Kontak");
        navSaya = navButton("Saya");
        navPesan.setOnClickListener(v -> showPage(0));
        navKontak.setOnClickListener(v -> showPage(1));
        navSaya.setOnClickListener(v -> showPage(2));
        nav.addView(navPesan, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        nav.addView(navKontak, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        nav.addView(navSaya, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(nav);

        setContentView(root);
        showPage(0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Kuota / akun bisa berubah setelah kembali dari chat.
        renderCurrentPage();
    }

    private Button navButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor("#9CA3AF"));
        b.setBackgroundColor(Color.TRANSPARENT);
        return b;
    }

    private void showPage(int page) {
        currentPage = page;
        pesanPage.setVisibility(page == 0 ? View.VISIBLE : View.GONE);
        kontakPage.setVisibility(page == 1 ? View.VISIBLE : View.GONE);
        sayaPage.setVisibility(page == 2 ? View.VISIBLE : View.GONE);
        int active = Color.parseColor("#22C55E");
        int idle = Color.parseColor("#9CA3AF");
        navPesan.setTextColor(page == 0 ? active : idle);
        navKontak.setTextColor(page == 1 ? active : idle);
        navSaya.setTextColor(page == 2 ? active : idle);
        navPesan.setTypeface(null, page == 0 ? Typeface.BOLD : Typeface.NORMAL);
        navKontak.setTypeface(null, page == 1 ? Typeface.BOLD : Typeface.NORMAL);
        navSaya.setTypeface(null, page == 2 ? Typeface.BOLD : Typeface.NORMAL);
        renderCurrentPage();
    }

    private void renderCurrentPage() {
        if (currentPage == 0) renderPesan();
        else if (currentPage == 1) renderKontak();
        else renderSaya();
    }

    // =====================================================================
    // Halaman Pesan
    // =====================================================================

    private LinearLayout buildPesanPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Judul + tombol +
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(12), dp(16), dp(4));
        TextView title = new TextView(this);
        title.setText("Pesan");
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button add = new Button(this);
        add.setText("+");
        add.setTextSize(20);
        add.setTextColor(Color.WHITE);
        add.setBackground(pillBg("#22C55E"));
        add.setMinWidth(dp(36));
        add.setMinimumWidth(dp(36));
        add.setMinimumHeight(dp(36));
        add.setPadding(0, 0, 0, 0);
        add.setOnClickListener(v -> showAddMenu());
        header.addView(add, new LinearLayout.LayoutParams(dp(36), dp(36)));
        page.addView(header);

        // Search
        EditText search = new EditText(this);
        search.setHint("Cari percakapan, akun, atau grup");
        search.setHintTextColor(Color.parseColor("#6B7280"));
        search.setTextColor(Color.WHITE);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setBackground(pillBg("#1F2937"));
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.setMargins(dp(16), dp(8), dp(16), dp(4));
        page.addView(search, sp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s.toString().trim().toLowerCase();
                renderPesan();
            }
        });

        // Pill filter
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollParams.setMargins(0, dp(6), 0, dp(4));
        page.addView(scroll, scrollParams);
        pillsRow = new LinearLayout(this);
        pillsRow.setOrientation(LinearLayout.HORIZONTAL);
        pillsRow.setPadding(dp(16), 0, dp(16), 0);
        scroll.addView(pillsRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Daftar akun + grup
        ScrollView listScroll = new ScrollView(this);
        listScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        pesanList = new LinearLayout(this);
        pesanList.setOrientation(LinearLayout.VERTICAL);
        pesanList.setPadding(dp(16), dp(4), dp(16), dp(16));
        listScroll.addView(pesanList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(listScroll);
        return page;
    }

    private void renderPills() {
        pillsRow.removeAllViews();
        addPill(null, "Semua");
        for (String id : MAIN_SITE_IDS) {
            SiteCatalog.Site s = SiteCatalog.byId(id);
            if (s != null) addPill(id, s.shortName);
        }
        for (SiteCatalog.Site s : WorkspaceStore.getAddedSites(this)) {
            boolean isMain = false;
            for (String id : MAIN_SITE_IDS) if (id.equals(s.id)) isMain = true;
            if (!isMain) addPill(s.id, s.shortName);
        }
        Button plus = new Button(this);
        plus.setText("+ Site");
        plus.setTextSize(12);
        plus.setAllCaps(false);
        plus.setTextColor(Color.parseColor("#5EEAD4"));
        plus.setBackground(pillBg("#1F2937"));
        plus.setMinHeight(dp(32));
        plus.setMinimumHeight(dp(32));
        plus.setPadding(dp(14), 0, dp(14), 0);
        plus.setOnClickListener(v -> showAddSiteDialog());
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        pp.setMargins(0, 0, dp(8), 0);
        pillsRow.addView(plus, pp);
    }

    private void addPill(final String siteId, String label) {
        Button pill = new Button(this);
        pill.setText(label);
        pill.setTextSize(12);
        pill.setAllCaps(false);
        boolean active = (siteId == null && selectedFilter == null)
                || (siteId != null && siteId.equals(selectedFilter));
        pill.setTextColor(active ? Color.WHITE : Color.parseColor("#D1D5DB"));
        pill.setBackground(pillBg(active ? "#22C55E" : "#1F2937"));
        pill.setMinHeight(dp(32));
        pill.setMinimumHeight(dp(32));
        pill.setPadding(dp(14), 0, dp(14), 0);
        pill.setOnClickListener(v -> {
            selectedFilter = siteId;
            renderPesan();
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        params.setMargins(0, 0, dp(8), 0);
        pillsRow.addView(pill, params);
    }

    private boolean matchesSearch(String... texts) {
        if (searchQuery.isEmpty()) return true;
        for (String t : texts) {
            if (t != null && t.toLowerCase().contains(searchQuery)) return true;
        }
        return false;
    }

    private void renderPesan() {
        renderPills();
        pesanList.removeAllViews();
        boolean any = false;

        // Kartu grup (hanya di filter Semua, atau kalau namanya cocok dengan search)
        if (selectedFilter == null) {
            for (GroupStore.Group g : GroupStore.getGroups(this)) {
                if (!matchesSearch(g.name)) continue;
                pesanList.addView(groupCard(g));
                any = true;
            }
        }

        // Kartu akun (v1.7.11: site dengan 0 akun menampilkan kartu
        // kosong + tombol +, bukan kartu "AI 1" palsu — seperti Multi Agen)
        for (SiteCatalog.Site site : WorkspaceStore.getAddedSites(this)) {
            if (selectedFilter != null && !selectedFilter.equals(site.id)) continue;
            int count = WorkspaceStore.getAccountCount(this, site.id);
            if (count == 0) {
                pesanList.addView(emptySiteCard(site));
                any = true;
                continue;
            }
            for (int i = 0; i < count; i++) {
                String name = WorkspaceStore.getAccountName(this, site.id, i);
                if (!matchesSearch(name, site.name, site.shortName)) continue;
                pesanList.addView(accountCard(site, i));
                any = true;
            }
        }

        if (!any) {
            TextView empty = new TextView(this);
            empty.setText(searchQuery.isEmpty()
                    ? "Belum ada akun di filter ini. Ketuk + Site untuk menambah."
                    : "Tidak ada yang cocok dengan \"" + searchQuery + "\".");
            empty.setTextColor(Color.parseColor("#6B7280"));
            empty.setTextSize(13);
            empty.setPadding(dp(4), dp(16), dp(4), dp(16));
            pesanList.addView(empty);
        }
    }

    /** v1.7.11 — kartu provider kosong: "Belum ada akun…" + tombol + untuk login/tambah akun. */
    private View emptySiteCard(final SiteCatalog.Site site) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(pillBg("#1F2937"));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.setMargins(0, 0, 0, dp(10));
        card.setLayoutParams(cp);
        card.addView(avatarView(site.badgeLetter, site.badgeColor));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMargins(dp(12), 0, dp(8), 0);
        TextView name = new TextView(this);
        name.setText(site.name);
        name.setTextSize(15);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView empty = new TextView(this);
        empty.setText("Belum ada akun. Ketuk + untuk menambah.");
        empty.setTextSize(12);
        empty.setTextColor(Color.parseColor("#6B7280"));
        empty.setPadding(0, dp(4), 0, 0);
        texts.addView(empty);
        card.addView(texts, tp);
        Button add = new Button(this);
        add.setText("+");
        add.setTextSize(20);
        add.setTextColor(Color.WHITE);
        add.setBackground(pillBg("#22C55E"));
        add.setMinWidth(dp(36));
        add.setMinimumWidth(dp(36));
        add.setMinimumHeight(dp(36));
        add.setPadding(0, 0, 0, 0);
        add.setOnClickListener(v -> {
            int index = WorkspaceStore.addAccount(this, site.id);
            if (index < 0) {
                Toast.makeText(this, "Maksimal " + WorkspaceStore.MAX_ACCOUNTS_PER_SITE + " akun per site.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, WorkspaceStore.getAccountName(this, site.id, index)
                    + " ditambahkan — login dengan akun berbeda di sini.",
                    Toast.LENGTH_LONG).show();
            AccountRouter.openAccount(this, site.id, index);
        });
        card.addView(add, new LinearLayout.LayoutParams(dp(36), dp(36)));
        return card;
    }

    /** Kartu akun: avatar, nama, tag "Muse · Web", "Buka percakapan", bar kuota (Muse). */
    private View accountCard(final SiteCatalog.Site site, final int index) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(pillBg("#1F2937"));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.setMargins(0, 0, 0, dp(10));
        card.setLayoutParams(cp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(accountAvatarView(site, index));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMargins(dp(12), 0, dp(8), 0);
        TextView name = new TextView(this);
        name.setText(WorkspaceStore.getAccountName(this, site.id, index));
        name.setTextSize(15);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView tag = new TextView(this);
        tag.setText(site.name + " · Web");
        tag.setTextSize(12);
        tag.setTextColor(Color.parseColor("#9CA3AF"));
        texts.addView(tag);
        TextView open = new TextView(this);
        open.setText("Buka percakapan");
        open.setTextSize(12);
        open.setTextColor(Color.parseColor("#5EEAD4"));
        open.setPadding(0, dp(4), 0, 0);
        texts.addView(open);
        row.addView(texts, tp);
        // Tombol refresh kuota (Muse saja)
        if ("muse".equals(site.id)) {
            Button refresh = new Button(this);
            refresh.setText("\u21BB");
            refresh.setTextSize(16);
            refresh.setTextColor(Color.parseColor("#5EEAD4"));
            refresh.setBackground(pillBg("#111827"));
            refresh.setMinWidth(dp(36));
            refresh.setMinimumWidth(dp(36));
            refresh.setMinimumHeight(dp(36));
            refresh.setPadding(0, 0, 0, 0);
            refresh.setOnClickListener(v -> {
                Toast.makeText(this, "Memeriksa kuota…", Toast.LENGTH_SHORT).show();
                QuotaRefresh.refresh(this, null, "muse", index, this::renderPesan);
            });
            row.addView(refresh, new LinearLayout.LayoutParams(dp(36), dp(36)));
        }
        card.addView(row);
        card.setOnClickListener(v -> AccountRouter.openAccount(this, site.id, index));

        // Bar kuota Muse
        if ("muse".equals(site.id)) {
            QuotaStore.Quota q = QuotaStore.getQuota(this, site.id, index);
            if (q.used >= 0) {
                ProgressBar bar = new ProgressBar(this, null,
                        android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                bar.setProgress(q.used);
                bar.setProgressTintList(ColorStateList.valueOf(
                        q.used >= 90 ? Color.parseColor("#EF4444") : Color.parseColor("#22C55E")));
                bar.setProgressBackgroundTintList(ColorStateList.valueOf(
                        Color.parseColor("#374151")));
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
                bp.setMargins(0, dp(10), 0, dp(4));
                card.addView(bar, bp);
                TextView quotaText = new TextView(this);
                StringBuilder sb = new StringBuilder();
                sb.append("Terpakai ").append(q.used).append("%");
                if (!q.extraValue.isEmpty()) sb.append(" · +Extra");
                if (!q.subtext.isEmpty()) sb.append("\n").append(q.subtext);
                String fetched = QuotaStore.formatFetchedAt(q.fetchedAt);
                if (!fetched.isEmpty()) sb.append("\nTerakhir dicek ").append(fetched);
                quotaText.setText(sb.toString());
                quotaText.setTextSize(12);
                quotaText.setTextColor(Color.parseColor("#D1D5DB"));
                card.addView(quotaText);
            } else {
                TextView quotaText = new TextView(this);
                quotaText.setText("Kuota belum dicek — ketuk \u21BB atau buka chat lalu ketuk \u21BB Kuota.");
                quotaText.setTextSize(12);
                quotaText.setTextColor(Color.parseColor("#6B7280"));
                quotaText.setPadding(0, dp(8), 0, 0);
                card.addView(quotaText);
            }
        }
        return card;
    }

    private View groupCard(final GroupStore.Group g) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(pillBg("#14532D"));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.setMargins(0, 0, 0, dp(10));
        card.setLayoutParams(cp);
        card.addView(avatarView("G", 0xFF22C55E));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMargins(dp(12), 0, dp(8), 0);
        TextView name = new TextView(this);
        name.setText(g.name);
        name.setTextSize(15);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView sub = new TextView(this);
        List<GroupStore.GroupMsg> msgs = GroupStore.getGroupMessages(this, g.id);
        String last = msgs.isEmpty() ? "Belum ada pesan"
                : msgs.get(msgs.size() - 1).sender + ": " + msgs.get(msgs.size() - 1).text;
        if (last.length() > 60) last = last.substring(0, 60) + "…";
        sub.setText("Grup chat · " + g.members.size() + " anggota\n" + last);
        sub.setTextSize(12);
        sub.setTextColor(Color.parseColor("#D1D5DB"));
        texts.addView(sub);
        card.addView(texts, tp);
        card.setOnClickListener(v -> openGroup(g.id));
        return card;
    }

    private TextView avatarView(String letter, int color) {
        TextView av = new TextView(this);
        av.setText(letter);
        av.setTextSize(16);
        av.setTypeface(null, Typeface.BOLD);
        av.setTextColor(Color.WHITE);
        av.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(20));
        av.setBackground(bg);
        av.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return av;
    }

    /**
     * v1.7.12 — avatar AKUN (Pesan + Kontak, sumber yang sama):
     * gambar custom (crop lingkaran) kalau akun ini punya avatar di
     * AvatarStore, kalau tidak lingkaran huruf seperti dulu. Ukuran
     * dan posisi sama persis (40dp) supaya layout tidak berubah.
     */
    private View accountAvatarView(final SiteCatalog.Site site, final int index) {
        Bitmap bmp = AvatarStore.loadCircularAvatar(this, site.id, index, dp(40));
        if (bmp != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
            return iv;
        }
        return avatarView(site.badgeLetter, site.badgeColor);
    }

    private void openGroup(String groupId) {
        Intent i = new Intent(this, GroupChatActivity.class);
        i.putExtra(GroupChatActivity.EXTRA_GROUP_ID, groupId);
        startActivity(i);
    }

    // =====================================================================
    // Dialog tambah (+, + Site, buat grup)
    // =====================================================================

    private void showAddMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Tambah")
                .setItems(new String[]{"Tambah akun", "Tambah site", "Buat grup chat"},
                        (d, which) -> {
                            if (which == 0) showAddAccountDialog();
                            else if (which == 1) showAddSiteDialog();
                            else showCreateGroupDialog();
                        })
                .show();
    }

    private void showAddAccountDialog() {
        final List<SiteCatalog.Site> sites = WorkspaceStore.getAddedSites(this);
        String[] names = new String[sites.size()];
        for (int i = 0; i < sites.size(); i++) {
            names[i] = sites.get(i).name + "  ("
                    + WorkspaceStore.getAccountCount(this, sites.get(i).id)
                    + " akun)";
        }
        new AlertDialog.Builder(this)
                .setTitle("Tambah akun ke site")
                .setItems(names, (d, which) -> {
                    SiteCatalog.Site site = sites.get(which);
                    int index = WorkspaceStore.addAccount(this, site.id);
                    if (index < 0) {
                        Toast.makeText(this, "Maksimal " + WorkspaceStore.MAX_ACCOUNTS_PER_SITE + " akun per site.",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Toast.makeText(this, WorkspaceStore.getAccountName(this, site.id, index)
                            + " ditambahkan — login dengan akun berbeda di sini.",
                            Toast.LENGTH_LONG).show();
                    AccountRouter.openAccount(this, site.id, index);
                })
                .show();
    }

    private void showAddSiteDialog() {
        final List<SiteCatalog.Site> candidates = WorkspaceStore.getNotAddedSites(this);
        if (candidates.isEmpty()) {
            Toast.makeText(this, "Semua site di katalog sudah ada di workspace.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            names[i] = candidates.get(i).name + "  —  " + candidates.get(i).url;
        }
        final int[] selected = {-1};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("TAMBAH SITE")
                .setSingleChoiceItems(names, -1, (d, which) -> selected[0] = which)
                .setPositiveButton("TAMBAH SITE", null)
                .setNegativeButton("BATAL", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (selected[0] < 0) {
                Toast.makeText(this, "Pilih satu site dulu.", Toast.LENGTH_SHORT).show();
                return;
            }
            SiteCatalog.Site site = candidates.get(selected[0]);
            WorkspaceStore.addSite(this, site.id);
            dialog.dismiss();
            Toast.makeText(this, site.name + " ditambahkan ke workspace.",
                    Toast.LENGTH_SHORT).show();
            renderPesan();
        });
    }

    private void showCreateGroupDialog() {
        // Kumpulkan semua akun sebagai calon member.
        final List<String> memberKeys = new ArrayList<>();
        final List<String> memberLabels = new ArrayList<>();
        for (SiteCatalog.Site site : WorkspaceStore.getAddedSites(this)) {
            int count = WorkspaceStore.getAccountCount(this, site.id);
            for (int i = 0; i < count; i++) {
                memberKeys.add(site.id + ":" + i);
                memberLabels.add(site.shortName + " — "
                        + WorkspaceStore.getAccountName(this, site.id, i));
            }
        }
        if (memberKeys.size() < 2) {
            Toast.makeText(this, "Butuh minimal 2 akun untuk membuat grup.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final EditText nameInput = new EditText(this);
        nameInput.setHint("Nama grup (mis. Group chat 1)");
        // v1.7.14 — dialog AlertDialog default bertema terang: teks ketikan harus gelap (#111827), bukan putih (putih di atas putih tidak kelihatan). Hint #6B7280 tetap.
        nameInput.setTextColor(Color.parseColor("#111827"));
        nameInput.setHintTextColor(Color.parseColor("#6B7280"));
        nameInput.setPadding(dp(16), dp(12), dp(16), dp(12));
        final boolean[] checked = new boolean[memberLabels.size()];
        final String[] labels = memberLabels.toArray(new String[0]);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Buat grup chat")
                .setView(nameInput)
                .setMultiChoiceItems(labels, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("BUAT GRUP", null)
                .setNegativeButton("BATAL", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<String> members = new ArrayList<>();
            for (int i = 0; i < checked.length; i++) {
                if (checked[i]) members.add(memberKeys.get(i));
            }
            if (members.size() < 2) {
                Toast.makeText(this, "Pilih minimal 2 anggota.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            String id = GroupStore.addGroup(this, nameInput.getText().toString(), members);
            dialog.dismiss();
            if (id == null) {
                Toast.makeText(this, "Gagal membuat grup.", Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, "Grup dibuat.", Toast.LENGTH_SHORT).show();
            openGroup(id);
        });
    }

    // =====================================================================
    // Halaman Kontak
    // =====================================================================

    private LinearLayout buildKontakPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView title = new TextView(this);
        title.setText("Kontak");
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        title.setPadding(dp(16), dp(12), dp(16), dp(8));
        page.addView(title);
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        kontakList = new LinearLayout(this);
        kontakList.setOrientation(LinearLayout.VERTICAL);
        kontakList.setPadding(dp(16), dp(4), dp(16), dp(16));
        scroll.addView(kontakList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll);
        return page;
    }

    private void renderKontak() {
        kontakList.removeAllViews();

        // ---- Seksi grup chat saya (bisa dilipat) ----
        List<GroupStore.Group> groups = GroupStore.getGroups(this);
        LinearLayout groupHeader = sectionHeader("Grup chat saya (" + groups.size() + ")",
                groupsExpanded ? "▾" : "▸");
        groupHeader.setOnClickListener(v -> {
            groupsExpanded = !groupsExpanded;
            renderKontak();
        });
        kontakList.addView(groupHeader);
        if (groupsExpanded) {
            for (GroupStore.Group g : groups) {
                kontakList.addView(groupRow(g));
            }
            Button addGroup = new Button(this);
            addGroup.setText("+ Buat grup chat");
            addGroup.setTextSize(12);
            addGroup.setAllCaps(false);
            addGroup.setTextColor(Color.parseColor("#5EEAD4"));
            addGroup.setBackground(pillBg("#1F2937"));
            addGroup.setMinHeight(dp(36));
            addGroup.setMinimumHeight(dp(36));
            addGroup.setOnClickListener(v -> showCreateGroupDialog());
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ap.setMargins(0, dp(4), 0, dp(12));
            kontakList.addView(addGroup, ap);
        }

        // ---- Seksi per provider ----
        for (final SiteCatalog.Site site : WorkspaceStore.getAddedSites(this)) {
            final int count = WorkspaceStore.getAccountCount(this, site.id);
            LinearLayout header = sectionHeader(site.name + " (" + count + ")", "+");
            header.setOnClickListener(v -> {
                int index = WorkspaceStore.addAccount(this, site.id);
                if (index < 0) {
                    Toast.makeText(this, "Maksimal " + WorkspaceStore.MAX_ACCOUNTS_PER_SITE + " akun per site.",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Toast.makeText(this, WorkspaceStore.getAccountName(this, site.id, index)
                        + " ditambahkan — login dengan akun berbeda di sini.",
                        Toast.LENGTH_LONG).show();
                AccountRouter.openAccount(this, site.id, index);
            });
            kontakList.addView(header);
            // v1.7.11: provider kosong menampilkan teks kosong (bukan kartu palsu).
            if (count == 0) {
                TextView empty = new TextView(this);
                empty.setText("Belum ada akun. Ketuk + untuk menambah.");
                empty.setTextColor(Color.parseColor("#6B7280"));
                empty.setTextSize(12);
                empty.setPadding(dp(4), dp(2), dp(4), dp(10));
                kontakList.addView(empty);
            }
            for (int i = 0; i < count; i++) {
                kontakList.addView(contactAccountRow(site, i));
            }
        }
    }

    private LinearLayout sectionHeader(String title, String action) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(4), dp(10), dp(4), dp(6));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(Color.WHITE);
        h.addView(t, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView a = new TextView(this);
        a.setText(action);
        a.setTextSize(16);
        a.setTextColor(Color.parseColor("#5EEAD4"));
        a.setPadding(dp(12), 0, dp(4), 0);
        h.addView(a);
        return h;
    }

    private View groupRow(final GroupStore.Group g) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pillBg("#1F2937"));
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.setMargins(0, 0, 0, dp(8));
        row.setLayoutParams(rp);
        row.addView(avatarView("G", 0xFF22C55E));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMargins(dp(12), 0, dp(8), 0);
        TextView name = new TextView(this);
        name.setText(g.name);
        name.setTextSize(14);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView sub = new TextView(this);
        List<String> names = new ArrayList<>();
        for (String m : g.members) {
            String[] parts = m.split(":");
            if (parts.length == 2) {
                try {
                    names.add(WorkspaceStore.getAccountName(this, parts[0],
                            Integer.parseInt(parts[1])));
                } catch (Exception ignored) { names.add(m); }
            }
        }
        sub.setText(TextUtils.join(", ", names));
        sub.setTextSize(12);
        sub.setTextColor(Color.parseColor("#9CA3AF"));
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(sub);
        row.addView(texts, tp);
        Button del = iconButton("\uD83D\uDDD1");
        del.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Hapus grup \"" + g.name + "\"?")
                .setMessage("Riwayat chat grup ini ikut dihapus.")
                .setPositiveButton("Hapus", (d, which) -> {
                    GroupStore.deleteGroup(this, g.id);
                    renderKontak();
                })
                .setNegativeButton("Batal", null)
                .show());
        row.addView(del);
        row.setOnClickListener(v -> openGroup(g.id));
        return row;
    }

    /** Baris akun di Kontak: avatar, nama, tag, chip Extra, ikon ⚡/✎/🗑. */
    private View contactAccountRow(final SiteCatalog.Site site, final int index) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pillBg("#1F2937"));
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.setMargins(0, 0, 0, dp(8));
        row.setLayoutParams(rp);
        row.addView(accountAvatarView(site, index));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMargins(dp(12), 0, dp(4), 0);
        TextView name = new TextView(this);
        name.setText(WorkspaceStore.getAccountName(this, site.id, index));
        name.setTextSize(14);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView tag = new TextView(this);
        tag.setText(site.name + " · Web");
        tag.setTextSize(12);
        tag.setTextColor(Color.parseColor("#9CA3AF"));
        texts.addView(tag);
        // Chip Extra (Muse, kalau ada kuota extra tersimpan)
        if ("muse".equals(site.id)) {
            QuotaStore.Quota q = QuotaStore.getQuota(this, site.id, index);
            if (q.extraUsed >= 0 || !q.extraValue.isEmpty()) {
                TextView extra = new TextView(this);
                extra.setText("+Extra" + (q.extraValue.isEmpty() ? "" : " · " + q.extraValue));
                extra.setTextSize(11);
                extra.setTextColor(Color.parseColor("#FBBF24"));
                extra.setPadding(0, dp(2), 0, 0);
                texts.addView(extra);
            }
        }
        row.addView(texts, tp);
        if ("muse".equals(site.id)) {
            Button bolt = iconButton("\u26A1");
            bolt.setOnClickListener(v -> {
                Toast.makeText(this, "Memeriksa kuota…", Toast.LENGTH_SHORT).show();
                QuotaRefresh.refresh(this, null, "muse", index, this::renderKontak);
            });
            row.addView(bolt);
        }
        Button rename = iconButton("\u270E");
        rename.setOnClickListener(v -> showRenameDialog(site, index));
        row.addView(rename);
        Button del = iconButton("\uD83D\uDDD1");
        del.setOnClickListener(v -> showDeleteAccountDialog(site, index));
        row.addView(del);
        row.setOnClickListener(v -> AccountRouter.openAccount(this, site.id, index));
        return row;
    }

    private Button iconButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setTextColor(Color.parseColor("#D1D5DB"));
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setMinWidth(dp(36));
        b.setMinimumWidth(dp(36));
        b.setMinimumHeight(dp(36));
        b.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(36), dp(36));
        p.setMargins(dp(2), 0, dp(2), 0);
        b.setLayoutParams(p);
        return b;
    }

    private void showRenameDialog(final SiteCatalog.Site site, final int index) {
        final EditText input = new EditText(this);
        input.setText(WorkspaceStore.getAccountName(this, site.id, index));
        // v1.7.14 — dialog AlertDialog default bertema terang: teks ketikan harus gelap (#111827), bukan putih (putih di atas putih tidak kelihatan). Hint #6B7280 tetap.
        input.setTextColor(Color.parseColor("#111827"));
        input.setHintTextColor(Color.parseColor("#6B7280"));
        input.setPadding(dp(16), dp(12), dp(16), dp(12));

        // v1.7.12 — avatar custom per akun (satu jalan: dari dialog
        // pensil ini). "Ganti Avatar" buka galeri; "Hapus Avatar"
        // kembali ke lingkaran huruf. Satu sumber data (AvatarStore):
        // ganti di sini langsung keganti juga di Pesan.
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.addView(input);
        LinearLayout avatarRow = new LinearLayout(this);
        avatarRow.setOrientation(LinearLayout.HORIZONTAL);
        avatarRow.setPadding(dp(16), dp(8), dp(16), 0);
        Button changeAvatar = new Button(this);
        changeAvatar.setText("Ganti Avatar");
        changeAvatar.setTextSize(12);
        changeAvatar.setAllCaps(false);
        changeAvatar.setTextColor(Color.WHITE);
        changeAvatar.setBackground(pillBg("#0F766E"));
        changeAvatar.setPadding(dp(14), dp(8), dp(14), dp(8));
        avatarRow.addView(changeAvatar, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final boolean hasAvatar = AvatarStore.hasAvatar(this, site.id, index);
        Button deleteAvatar = null;
        if (hasAvatar) {
            deleteAvatar = new Button(this);
            deleteAvatar.setText("Hapus Avatar");
            deleteAvatar.setTextSize(12);
            deleteAvatar.setAllCaps(false);
            deleteAvatar.setTextColor(Color.WHITE);
            deleteAvatar.setBackground(pillBg("#374151"));
            deleteAvatar.setPadding(dp(14), dp(8), dp(14), dp(8));
            LinearLayout.LayoutParams delParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            delParams.setMargins(dp(8), 0, 0, 0);
            avatarRow.addView(deleteAvatar, delParams);
        }
        view.addView(avatarRow);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Ganti nama akun")
                .setView(view)
                .setPositiveButton("Simpan", (d, which) -> {
                    WorkspaceStore.setAccountName(this, site.id, index,
                            input.getText().toString().trim());
                    renderKontak();
                    renderPesan();
                })
                .setNegativeButton("Batal", null)
                .create();
        changeAvatar.setOnClickListener(v -> {
            pendingAvatarSite = site.id;
            pendingAvatarIndex = index;
            dialog.dismiss();
            if (avatarPickerLauncher != null) avatarPickerLauncher.launch("image/*");
        });
        if (deleteAvatar != null) {
            deleteAvatar.setOnClickListener(v -> {
                AvatarStore.deleteAvatar(this, site.id, index);
                Toast.makeText(this, "Avatar dihapus — kembali ke lingkaran huruf.",
                        Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                renderKontak();
                renderPesan();
            });
        }
        dialog.show();
    }

    /** v1.7.10: "Aksi akun" di Saya — pilih akun, lalu hapus sesinya (pakai dialog yang sama seperti di Kontak). */
    private void showAccountActionsDialog() {
        final java.util.List<SiteCatalog.Site> sites = new java.util.ArrayList<>();
        final java.util.List<Integer> indices = new java.util.ArrayList<>();
        final java.util.List<String> labels = new java.util.ArrayList<>();
        for (SiteCatalog.Site s : SiteCatalog.ALL) {
            int n = WorkspaceStore.getAccountCount(this, s.id);
            for (int i = 0; i < n; i++) {
                sites.add(s);
                indices.add(i);
                labels.add(WorkspaceStore.getAccountName(this, s.id, i) + " · " + s.shortName);
            }
        }
        if (labels.isEmpty()) {
            Toast.makeText(this, "Belum ada akun — tambah dulu dari Pesan.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Pilih akun")
                .setItems(labels.toArray(new String[0]),
                        (d, which) -> showDeleteSessionDialog(sites.get(which), indices.get(which)))
                .show();
    }

    private void showDeleteSessionDialog(final SiteCatalog.Site site, final int index) {
        final String name = WorkspaceStore.getAccountName(this, site.id, index);
        new AlertDialog.Builder(this)
                .setTitle("Hapus sesi \"" + name + "\"?")
                .setMessage("Login di akun ini dihapus — akun lain tidak berubah. "
                        + "Buka akun itu lagi untuk login baru.")
                .setPositiveButton("Hapus sesi", (d, which) -> {
                    AccountSession.deleteAccountDataDir(this, site.id, index);
                    QuotaStore.clearQuota(this, site.id, index);
                    DebugLog.log(this, "Login", "sesi dihapus: " + name);
                    Toast.makeText(this, "Sesi " + name + " dihapus — silakan login lagi.",
                            Toast.LENGTH_LONG).show();
                    renderKontak();
                    renderPesan();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    /**
     * v1.7.14 — 🗑 di Kontak: HAPUS AKUN (slot hilang dari Pesan +
     * Kontak). Beda dengan "Hapus sesi" (Saya → "Aksi akun"): yang
     * itu logout saja, slot tetap ada.
     */
    private void showDeleteAccountDialog(final SiteCatalog.Site site, final int index) {
        final String name = WorkspaceStore.getAccountName(this, site.id, index);
        new AlertDialog.Builder(this)
                .setTitle("Hapus akun \"" + name + "\"?")
                .setMessage("Akun ini hilang dari Pesan dan Kontak. Login, nama, "
                        + "avatar, dan kuotanya ikut terhapus. Akun lain tidak berubah.")
                .setPositiveButton("Hapus akun", (d, which) -> {
                    AccountSession.deleteAccount(this, site.id, index);
                    DebugLog.log(this, "Login", "akun dihapus: " + name);
                    Toast.makeText(this, "Akun " + name + " dihapus.",
                            Toast.LENGTH_LONG).show();
                    renderKontak();
                    renderPesan();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    // =====================================================================
    // Halaman Saya
    // =====================================================================

    private LinearLayout buildSayaPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView title = new TextView(this);
        title.setText("Saya");
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        title.setPadding(dp(16), dp(12), dp(16), dp(8));
        page.addView(title);
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(4), dp(16), dp(16));
        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll);

        // v1.7.12 — workspace lama (drawer) DIHAPUS: semua isinya yang
        // masih dipakai pindah ke sini, per seksi berjudul, supaya
        // gampang dicari. Tidak ada lagi "Buka workspace lama".

        // ---- PROFIL ----
        body.addView(sectionLabel("PROFIL"));
        ProfileStore.Profile p = ProfileStore.getActiveProfile(this);
        LinearLayout profile = new LinearLayout(this);
        profile.setOrientation(LinearLayout.VERTICAL);
        profile.setBackground(pillBg("#1F2937"));
        profile.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView pname = new TextView(this);
        pname.setText(p != null && p.name != null && !p.name.isEmpty() ? p.name : "AI G");
        pname.setTextSize(16);
        pname.setTypeface(null, Typeface.BOLD);
        pname.setTextColor(Color.WHITE);
        profile.addView(pname);
        TextView pemail = new TextView(this);
        pemail.setText(p != null ? p.email : "");
        pemail.setTextSize(13);
        pemail.setTextColor(Color.parseColor("#9CA3AF"));
        profile.addView(pemail);
        TextView pver = new TextView(this);
        pver.setText("AI G " + appVersion() + "  •  "
                + ("com.muse.web.sep".equals(getPackageName()) ? "pisah" : "gabung"));
        pver.setTextSize(12);
        pver.setTextColor(Color.parseColor("#6B7280"));
        pver.setPadding(0, dp(6), 0, 0);
        profile.addView(pver);
        body.addView(profile);
        if (p != null) {
            Button logoutBtn = menuButton("Keluar",
                    "Keluar dari profil ini (sesi situs tidak ikut keluar)");
            final ProfileStore.Profile prof = p;
            logoutBtn.setOnClickListener(v -> showLogoutDialog(prof));
            body.addView(logoutBtn);
            syncStatusText = new TextView(this);
            syncStatusText.setText(CloudSync.statusText(this));
            syncStatusText.setTextSize(11);
            syncStatusText.setTextColor(Color.parseColor("#9CA3AF"));
            syncStatusText.setPadding(dp(4), dp(8), dp(4), 0);
            body.addView(syncStatusText);
            if (p.isGoogle()) {
                Button syncBtn = menuButton("Sinkronkan sekarang",
                        "Unggah workspace ke Drive (profil Google saja)");
                syncBtn.setOnClickListener(v -> {
                    syncBtn.setEnabled(false);
                    syncBtn.setText("Menyinkronkan…\nUnggah workspace ke Drive (profil Google saja)");
                    CloudSync.syncNow(this, (ok, msg) -> runOnUiThread(() -> {
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                        syncBtn.setEnabled(true);
                        syncBtn.setText("Sinkronkan sekarang\nUnggah workspace ke Drive (profil Google saja)");
                        if (syncStatusText != null) {
                            syncStatusText.setText(CloudSync.statusText(this));
                        }
                    }));
                });
                body.addView(syncBtn);
            }
        }

        // ---- DRIVE ----
        if (p != null && p.isGoogle()) {
            body.addView(sectionLabel("DRIVE"));
            Button driveBtn = menuButton("Izinkan Drive",
                    "Minta izin akses Drive (untuk sinkronisasi)");
            driveBtn.setOnClickListener(v -> LoginActivity.requestDrivePermission(this));
            body.addView(driveBtn);
        }

        // ---- PROXY (pindahan utuh dari drawer, logika ProxySettings sama) ----
        body.addView(sectionLabel("PROXY"));
        LinearLayout proxyBox = new LinearLayout(this);
        proxyBox.setOrientation(LinearLayout.VERTICAL);
        proxyBox.setBackground(pillBg("#1F2937"));
        proxyBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        proxySwitch = new Switch(this);
        proxySwitch.setText("Proxy aktif");
        proxySwitch.setTextColor(Color.WHITE);
        proxySwitch.setTextSize(14);
        proxySwitch.setChecked(ProxySettings.isEnabled(this));
        proxyBox.addView(proxySwitch);
        proxyHostInput = proxyField(proxyBox, "Host", "contoh: gate.ghostproxies.net",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                ProxySettings.getHost(this));
        proxyPortInput = proxyField(proxyBox, "Port", "8080",
                InputType.TYPE_CLASS_NUMBER,
                String.valueOf(ProxySettings.getPort(this)));
        proxyUserInput = proxyField(proxyBox, "Username", "username proxy",
                InputType.TYPE_CLASS_TEXT, ProxySettings.getUsername(this));
        proxyPassInput = proxyField(proxyBox, "Password", "password proxy",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                ProxySettings.getPassword(this));
        Button proxySave = new Button(this);
        proxySave.setText("Simpan & terapkan proxy");
        proxySave.setTextSize(13);
        proxySave.setTextColor(Color.WHITE);
        proxySave.setBackground(pillBg("#0F766E"));
        proxySave.setMinimumHeight(dp(44));
        proxySave.setPadding(dp(14), dp(8), dp(14), dp(8));
        proxySave.setOnClickListener(v -> saveProxy());
        LinearLayout.LayoutParams proxySaveParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        proxySaveParams.setMargins(0, dp(8), 0, 0);
        proxyBox.addView(proxySave, proxySaveParams);
        TextView proxyNote = new TextView(this);
        proxyNote.setText("Proxy berlaku untuk semua situs di AI G. "
                + "Diterapkan saat chat dibuka / halaman dimuat.");
        proxyNote.setTextColor(Color.parseColor("#9CA3AF"));
        proxyNote.setTextSize(11);
        proxyNote.setPadding(0, dp(8), 0, 0);
        proxyBox.addView(proxyNote);
        body.addView(proxyBox);

        // ---- JARINGAN (pindahan dari drawer; tanpa WebView di sini) ----
        body.addView(sectionLabel("JARINGAN"));
        networkStatusText = new TextView(this);
        networkStatusText.setText(NetworkTools.statusText(this));
        networkStatusText.setTextSize(12);
        networkStatusText.setTextColor(Color.parseColor("#9CA3AF"));
        networkStatusText.setPadding(dp(4), 0, dp(4), dp(8));
        body.addView(networkStatusText);
        Button clearCacheBtn = menuButton("Bersihkan cache WebView",
                "Cache dibersihkan, login tetap (proses utama)");
        clearCacheBtn.setOnClickListener(v -> {
            NetworkTools.clearAppWebViewCache(this);
            Toast.makeText(this, "Cache WebView dibersihkan — login tetap.",
                    Toast.LENGTH_LONG).show();
        });
        body.addView(clearCacheBtn);
        TextView netNote = new TextView(this);
        netNote.setText("Membersihkan cache tidak mengeluarkan akun — login tetap. "
                + "Muat ulang paksa tidak ada di sini: pakai tombol Refresh di dalam chat.");
        netNote.setTextSize(11);
        netNote.setTextColor(Color.parseColor("#6B7280"));
        netNote.setPadding(dp(4), dp(8), dp(4), 0);
        body.addView(netNote);

        // ---- UNDUHAN (pindahan dari drawer — dialog yang sama) ----
        body.addView(sectionLabel("UNDUHAN"));
        Button dlBtn = menuButton("Unduhan", "Lihat & install file yang diunduh (Download/AI G)");
        dlBtn.setOnClickListener(v -> DownloadsDialog.show(this));
        body.addView(dlBtn);

        // ---- ZEE ----
        body.addView(sectionLabel("ZEE"));
        body.addView(switchRow("Zee 3D",
                "Avatar Zee 3D jalan-jalan bebas di dalam aplikasi — ke atas, ke bawah, muter, bisa digeser dan diketuk.",
                Zee3D.isEnabled(this),
                on -> {
                    Zee3D.setEnabledPref(this, on);
                    Toast.makeText(this, on
                                    ? "Zee 3D nyala — dia muncul saat chat dibuka."
                                    : "Zee 3D dimatikan.",
                            Toast.LENGTH_SHORT).show();
                }));

        // ---- PENGATURAN ----
        body.addView(sectionLabel("PENGATURAN"));
        body.addView(switchRow("Layar nyala",
                "Layar HP tetap menyala selama aplikasi dibuka.",
                WorkspaceStore.isKeepScreenOn(this),
                on -> {
                    WorkspaceStore.setKeepScreenOn(this, on);
                    Toast.makeText(this, on
                                    ? "Layar tetap nyala selama aplikasi dibuka."
                                    : "Layar nyala dimatikan.",
                            Toast.LENGTH_SHORT).show();
                }));
        body.addView(switchRow("Upload tetap jalan",
                "Tahan CPU (WAKE_LOCK) saat Google (Flow) dibuka, supaya upload tetap jalan walau layar mati.",
                WorkspaceStore.isWakeLockEnabled(this),
                on -> {
                    WorkspaceStore.setWakeLockEnabled(this, on);
                    Toast.makeText(this, on
                                    ? "WAKE_LOCK nyala di Google (Flow) — upload tetap jalan walau layar mati."
                                    : "WAKE_LOCK mati — hemat baterai, upload bisa berhenti kalau HP tidur.",
                            Toast.LENGTH_SHORT).show();
                }));

        // ---- LAINNYA ----
        body.addView(sectionLabel("LAINNYA"));

        // Log debug
        Button logBtn = menuButton("Log debug", "Lihat log kuota, grup, login & error");
        logBtn.setOnClickListener(v -> showDebugLogDialog());
        body.addView(logBtn);

        // Buat grup
        Button grpBtn = menuButton("Buat grup chat", "Satu pesan ke semua anggota");
        grpBtn.setOnClickListener(v -> showCreateGroupDialog());
        body.addView(grpBtn);

        // v1.7.10: "Aksi akun" — pindahan aksi akun dari chat (hapus sesi).
        // Chat AI G tidak pernah punya menu ⋮; hapus sesi sebelumnya hanya
        // ada di Kontak. "Muat ulang halaman" + refresh kuota pindah ke
        // tombol "Refresh" di bar atas chat. Salin/impor cookie tidak
        // pernah ada di AI G, jadi tidak dibuat di sini.
        Button accBtn = menuButton("Aksi akun", "Hapus sesi salah satu akun");
        accBtn.setOnClickListener(v -> showAccountActionsDialog());
        body.addView(accBtn);

        TextView note = new TextView(this);
        note.setText("Kuota hanya untuk Muse di versi ini. Flow, Gemini dan GPT: "
                + "login + chat saja. Group chat masih mode parallel — "
                + "review/relay dan shared context menyusul di versi berikutnya.");
        note.setTextSize(12);
        note.setTextColor(Color.parseColor("#6B7280"));
        note.setPadding(dp(4), dp(12), dp(4), dp(4));
        body.addView(note);
        return page;
    }

    private void renderSaya() {
        // Segarkan status + form (dibangun sekali di onCreate).
        if (networkStatusText != null) {
            networkStatusText.setText(NetworkTools.statusText(this));
        }
        if (syncStatusText != null) {
            syncStatusText.setText(CloudSync.statusText(this));
        }
        if (proxySwitch != null) proxySwitch.setChecked(ProxySettings.isEnabled(this));
        if (proxyHostInput != null) proxyHostInput.setText(ProxySettings.getHost(this));
        if (proxyPortInput != null) {
            proxyPortInput.setText(String.valueOf(ProxySettings.getPort(this)));
        }
        if (proxyUserInput != null) proxyUserInput.setText(ProxySettings.getUsername(this));
        if (proxyPassInput != null) proxyPassInput.setText(ProxySettings.getPassword(this));
    }

    private Button menuButton(String title, String sub) {
        Button b = new Button(this);
        b.setText(title + "\n" + sub);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackground(pillBg("#1F2937"));
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(8), 0, 0);
        b.setLayoutParams(p);
        return b;
    }

    /** v1.7.12 — judul seksi di Saya (PROFIL, PROXY, …), gaya drawer. */
    private TextView sectionLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(Color.parseColor("#9CA3AF"));
        label.setTextSize(11);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(14), 0, dp(2));
        label.setLayoutParams(p);
        return label;
    }

    /** v1.7.12 — baris switch (judul + subjudul + Switch), gaya drawer. */
    private interface SwitchListener {
        void onChanged(boolean on);
    }

    private View switchRow(String titleText, String subtitleText,
                           boolean checked, final SwitchListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pillBg("#1F2937"));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        row.setMinimumHeight(dp(56));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.setMargins(0, dp(8), 0, 0);
        row.setLayoutParams(rp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        texts.addView(title);
        TextView subtitle = new TextView(this);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(Color.parseColor("#9CA3AF"));
        subtitle.setTextSize(11);
        texts.addView(subtitle);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> listener.onChanged(isChecked));
        row.addView(sw);
        return row;
    }

    /** v1.7.12 — satu baris field berlabel untuk form PROXY (gaya drawer). */
    private EditText proxyField(LinearLayout parent, String label,
                                String hint, int inputType, String value) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(Color.parseColor("#9CA3AF"));
        l.setTextSize(11);
        parent.addView(l);
        EditText e = new EditText(this);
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

    /**
     * v1.7.12 — validasi + simpan + terapkan form PROXY (logika sama
     * seperti saveProxy() drawer dulu). Bedanya: tidak ada halaman
     * chat yang terbuka di sini, jadi tidak ada muat ulang — proxy
     * diterapkan di proses ini dan berlaku saat chat dibuka / halaman
     * dimuat berikutnya (tiap host memanggil ProxySettings.apply()
     * sebelum membuat WebView).
     */
    private void saveProxy() {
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
                Toast.makeText(this, "Port harus angka.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (port < 1 || port > 65535) {
                Toast.makeText(this, "Port harus angka 1–65535.", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        if (enabled && proxyHost.isEmpty()) {
            Toast.makeText(this, "Isi host proxy dulu.", Toast.LENGTH_SHORT).show();
            return;
        }
        final String savedHost = proxyHost;
        final int savedPort = port;
        final boolean savedEnabled = enabled;
        ProxySettings.save(this, enabled, proxyHost, port, user, pass);
        ProxySettings.apply(this, (ok, supported) -> runOnUiThread(() -> {
            if (!supported) {
                Toast.makeText(this, "Proxy tidak didukung di WebView HP ini.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (!ok) {
                Toast.makeText(this, "Proxy gagal diterapkan — coba lagi.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(this, savedEnabled
                            ? "Proxy aktif: " + savedHost + ":" + savedPort
                            + " — berlaku saat chat dibuka."
                            : "Proxy dimatikan.",
                    Toast.LENGTH_LONG).show();
            renderSaya();
        }));
    }

    /** v1.7.12 — Keluar dari profil aktif (pindahan dari drawer). */
    private void showLogoutDialog(final ProfileStore.Profile p) {
        new AlertDialog.Builder(this)
                .setTitle("Keluar dari " + p.email + "?")
                .setMessage("Workspace profil ini tetap tersimpan di perangkat dan "
                        + "bisa dipakai lagi setelah login. Sesi login di situs "
                        + "(Muse, Flow, Gemini) tidak ikut keluar.")
                .setPositiveButton("Keluar", (d, which) -> {
                    ProfileStore.clearActiveProfile(this);
                    LoginActivity.signOutGoogle(this);
                    LoginActivity.goToLogin(this);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private String appVersion() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return "v" + info.versionName + " (" + info.versionCode + ")";
        } catch (Exception e) {
            return "";
        }
    }

    /** Log debug persisten: tiap baris waktu + tag, HAPUS LOG + TUTUP. */
    private void showDebugLogDialog() {
        final TextView logView = new TextView(this);
        logView.setText(DebugLog.read(this));
        logView.setTextSize(11);
        logView.setTextColor(Color.parseColor("#D1D5DB"));
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(logView);
        scroll.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Log debug")
                .setView(scroll)
                .setPositiveButton("HAPUS LOG", null)
                .setNegativeButton("TUTUP", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            DebugLog.clear(this);
            logView.setText(DebugLog.read(this));
            Toast.makeText(this, "Log dihapus.", Toast.LENGTH_SHORT).show();
        });
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> dialog.dismiss());
    }

    // =====================================================================
    // Util
    // =====================================================================

    private GradientDrawable pillBg(String colorHex) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(colorHex));
        d.setCornerRadius(dp(12));
        return d;
    }
}

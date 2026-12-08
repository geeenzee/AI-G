package com.muse.web;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * AI G v1.7.10 — bar atas chat, meniru aplikasi Multi-Agent asli
 * (screenshot referensi user 2026-12-08): satu baris saja —
 * "← Accounts" di kiri, judul "Provider · Nama akun" di tengah,
 * "Refresh" di kanan. Tidak ada lagi tombol titik tiga / hamburger
 * di bar ini (v1.7.12: drawer WORKSPACE dihapus — Proxy, Unduhan,
 * Zee 3D, Drive, Jaringan dan Pengaturan pindah ke tab Saya di
 * HomeActivity; TopBar lama dua baris dengan chip akun +
 * tombol "⟳ Kuota" diganti bar ini).
 *
 * - "← Accounts": kembali ke daftar akun (HomeActivity, tab Pesan).
 *   Chat activity di-finish; Home sudah ada di bawahnya di stack.
 * - Judul: nama provider pendek + nama akun yang aktif, mis.
 *   "Muse · Muse AI 1" (penamaan akun yang sudah ada dipertahankan).
 * - "Refresh": refresh kuota (Muse) + muat ulang halaman — menggantikan
 *   tombol "⟳ Kuota" (khusus Muse) dan "Muat ulang halaman".
 *   Dipakai di semua site: di luar Muse, Refresh hanya memuat ulang
 *   halaman (host yang memutuskan — lihat TopBar.Host.onRefreshQuota).
 *   Tidak pernah tampil "⟳ Kuota" DAN "Refresh" sekaligus.
 *
 * Dipakai 4 host chat: combined MainActivity, separated MainActivity,
 * separated TabActivity, SiteActivity (akun 2/3).
 */
public final class TopBar {

    /** Implemented by the hosting activity. */
    public interface Host {
        String currentSiteId();
        int currentAccountIndex();
        /** v1.7.10: tombol "Refresh" — host me-refresh kuota (Muse) + muat ulang halaman. */
        void onRefreshQuota();
    }

    private final Activity activity;
    private final Host host;
    private final LinearLayout root;
    private final TextView titleView;

    public TopBar(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;

        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#111827"));
        root.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(Color.parseColor("#111827"));
        row.setPadding(dp(8), 0, dp(8), 0);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        root.addView(row);

        // ---- Kiri: "← Accounts" (kembali ke daftar akun / Home Pesan) ----
        Button back = new Button(activity);
        back.setText("\u2190 Accounts");
        back.setTextSize(13);
        back.setTextColor(Color.WHITE);
        back.setBackgroundColor(Color.TRANSPARENT);
        back.setAllCaps(false);
        back.setMinWidth(0);
        back.setMinimumWidth(0);
        back.setPadding(dp(10), 0, dp(10), 0);
        back.setOnClickListener(v -> activity.finish());
        row.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- Tengah: "Provider · Nama akun" ----
        titleView = new TextView(activity);
        titleView.setTextSize(15);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        titleView.setTextColor(Color.WHITE);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.setMargins(dp(4), 0, dp(4), 0);
        row.addView(titleView, titleParams);

        // ---- Kanan: "Refresh" (kuota Muse + muat ulang halaman) ----
        Button refresh = new Button(activity);
        refresh.setText("Refresh");
        refresh.setTextSize(13);
        refresh.setTextColor(Color.parseColor("#5EEAD4"));
        refresh.setBackgroundColor(Color.TRANSPARENT);
        refresh.setAllCaps(false);
        refresh.setMinWidth(0);
        refresh.setMinimumWidth(0);
        refresh.setPadding(dp(10), 0, dp(10), 0);
        refresh.setOnClickListener(v -> host.onRefreshQuota());
        row.addView(refresh, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1dp divider between the bar and the page.
        View divider = new View(activity);
        divider.setBackgroundColor(Color.parseColor("#1F2937"));
        root.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        refresh();
    }

    public View getView() {
        return root;
    }

    /** Perbarui judul (panggil setelah ganti site/akun dan di onResume). */
    public void refresh() {
        titleView.setText(titleText());
    }

    private String titleText() {
        String siteId = host.currentSiteId();
        SiteCatalog.Site s = SiteCatalog.byId(siteId);
        String site = s != null ? s.shortName : siteId;
        String name = WorkspaceStore.getAccountName(activity, siteId, host.currentAccountIndex());
        return site + " · " + name;
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}

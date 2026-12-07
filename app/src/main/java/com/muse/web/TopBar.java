package com.muse.web;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

/**
 * AI G v1.6 — persistent SLIM top bar above the WebView (all four
 * hosts: combined MainActivity, separated MainActivity, TabActivity,
 * SiteActivity). Built from the user's AI Tools Manager screenshot
 * (v0.3.38) — layout idea only, no code or resources copied — and
 * deliberately MUCH smaller than that app's bar, which eats ~150dp+:
 * this bar is only ~56dp tall in total (26dp + 30dp + 1dp divider).
 *
 * Row 1 (~26dp): "AI G" 12sp bold left, active AI G profile email
 * 10sp right, single line, middle-ellipsized. Tapping the row opens
 * the workspace drawer (profile section); tapping the EMAIL opens
 * the small account-switch dialog (v1.6.2: "Ganti akun" / "Keluar").
 *
 * Row 2 (~30dp): small hamburger (28dp) left, then a horizontally
 * scrollable row of account chips for the SITE CURRENTLY OPEN —
 * NOT HOME / PROMT+ / KELAS / SHOP buttons (those are not copied).
 * Chips use the custom renamed names (e.g. "Zee", "Gen"), 24dp
 * tall, 10sp; the active chip is teal. Tapping a chip switches to
 * that account through the same AccountRouter path as the drawer's
 * chips; "+ Akun" adds a slot (max 3/site, hidden at the max).
 *
 * The old floating 34dp hamburger over the WebView is gone — the
 * WebView now starts below this bar, so the bar never covers page
 * content. Trade-off the user accepted: the page loses ~56dp of
 * height. The workspace drawer is unchanged (v1.5.1) and overlays
 * the whole screen including this bar.
 */
public final class TopBar {

    /** Implemented by the hosting activity (same methods the drawer Host already has). */
    public interface Host {
        void onOpenDrawer();
        String currentSiteId();
        int currentAccountIndex();
        void onSelectAccount(String siteId, int accountIndex);
        void onAddAccount(String siteId);
    }

    private final Activity activity;
    private final Host host;
    private final LinearLayout root;
    private final TextView emailView;
    private final LinearLayout chipsRow;

    public TopBar(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;

        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#111827"));
        root.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- Row 1: "AI G" + profile email (26dp) ----
        LinearLayout row1 = new LinearLayout(activity);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        row1.setPadding(dp(12), 0, dp(12), 0);
        row1.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(26)));
        row1.setOnClickListener(v -> host.onOpenDrawer());

        TextView appName = new TextView(activity);
        appName.setText("AI G");
        appName.setTextSize(12);
        appName.setTypeface(null, android.graphics.Typeface.BOLD);
        appName.setTextColor(Color.WHITE);
        appName.setSingleLine(true);
        row1.addView(appName, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        emailView = new TextView(activity);
        emailView.setTextSize(10);
        emailView.setTextColor(Color.parseColor("#9CA3AF"));
        emailView.setSingleLine(true);
        emailView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        emailView.setGravity(Gravity.END);
        emailView.setOnClickListener(v -> showAccountDialog());
        LinearLayout.LayoutParams emailParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        emailParams.setMargins(dp(12), 0, 0, 0);
        row1.addView(emailView, emailParams);
        root.addView(row1);

        // ---- Row 2: hamburger (28dp) + account chips (30dp) ----
        LinearLayout row2 = new LinearLayout(activity);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.setPadding(dp(8), 0, dp(8), 0);
        row2.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(30)));

        Button hamburger = new Button(activity);
        hamburger.setText("\u2630");
        hamburger.setTextSize(13);
        hamburger.setTextColor(Color.WHITE);
        hamburger.setBackground(pillBg("#1F2937"));
        hamburger.setMinWidth(dp(28));
        hamburger.setMinimumWidth(dp(28));
        hamburger.setMinimumHeight(dp(28));
        hamburger.setPadding(0, 0, 0, 0);
        hamburger.setOnClickListener(v -> host.onOpenDrawer());
        row2.addView(hamburger, new LinearLayout.LayoutParams(dp(28), dp(28)));

        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        scrollParams.setMargins(dp(8), 0, 0, 0);
        scrollParams.gravity = Gravity.CENTER_VERTICAL;
        row2.addView(scroll, scrollParams);

        chipsRow = new LinearLayout(activity);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(chipsRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(row2);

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

    /** Rebuild the email + chips (call after site/account/rename changes and in onResume). */
    public void refresh() {
        ProfileStore.Profile p = ProfileStore.getActiveProfile(activity);
        emailView.setText(p != null ? p.email : "");
        String siteId = host.currentSiteId();
        int active = host.currentAccountIndex();
        int count = WorkspaceStore.getAccountCount(activity, siteId);
        chipsRow.removeAllViews();
        for (int i = 0; i < count; i++) {
            final int index = i;
            String name = WorkspaceStore.getAccountName(activity, siteId, i);
            Button chip = new Button(activity);
            chip.setText(name);
            chip.setTextSize(10);
            chip.setSingleLine(true);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setMaxWidth(dp(120));
            chip.setMinWidth(dp(48));
            chip.setMinimumWidth(dp(48));
            chip.setMinimumHeight(dp(24));
            chip.setPadding(dp(10), 0, dp(10), 0);
            chip.setAllCaps(false);
            if (i == active) {
                chip.setTextColor(Color.WHITE);
                chip.setBackground(pillBg("#0F766E"));
            } else {
                chip.setTextColor(Color.parseColor("#D1D5DB"));
                chip.setBackground(pillBg("#374151"));
            }
            chip.setOnClickListener(v -> {
                if (index != host.currentAccountIndex()) {
                    host.onSelectAccount(siteId, index);
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(24));
            params.setMargins(0, 0, dp(6), 0);
            chipsRow.addView(chip, params);
        }
        if (count < WorkspaceStore.MAX_ACCOUNTS_PER_SITE) {
            Button add = new Button(activity);
            add.setText("+ Akun");
            add.setTextSize(10);
            add.setSingleLine(true);
            add.setTextColor(Color.parseColor("#5EEAD4"));
            add.setBackground(pillBg("#1F2937"));
            add.setMinWidth(dp(56));
            add.setMinimumWidth(dp(56));
            add.setMinimumHeight(dp(24));
            add.setPadding(dp(10), 0, dp(10), 0);
            add.setAllCaps(false);
            add.setOnClickListener(v -> host.onAddAccount(siteId));
            chipsRow.addView(add, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(24)));
        }
    }

    /**
     * v1.6.2 — in-app account switching: tapping the profile email
     * (Row 1, top-right) opens a small dialog instead of the drawer.
     * "Ganti akun" opens Google's account picker straight away
     * (LoginActivity.pickAccount) — picking another Google account
     * switches the whole workspace, because the workspace is stored
     * per profile (ProfileStore). "Keluar" logs out to the login
     * screen. The drawer's PROFIL section keeps its own Ganti
     * akun/Keluar behaviour unchanged.
     */
    private void showAccountDialog() {
        ProfileStore.Profile p = ProfileStore.getActiveProfile(activity);
        if (p == null) {
            host.onOpenDrawer();
            return;
        }
        String info = p.name + "\n" + p.email
                + (p.isGoogle() ? "" : "\n(profil email — lokal saja)");
        new AlertDialog.Builder(activity)
                .setTitle("Akun AI G")
                .setMessage(info + "\n\nGanti akun untuk memakai workspace akun lain. "
                        + "Keluar untuk kembali ke layar login.")
                .setPositiveButton("Ganti akun", (d, which) ->
                        LoginActivity.pickAccount(activity))
                .setNeutralButton("Keluar", (d, which) -> showLogoutConfirm(p))
                .setNegativeButton("Batal", null)
                .show();
    }

    /** Same logout confirm as the drawer's PROFIL section (v1.5). */
    private void showLogoutConfirm(final ProfileStore.Profile p) {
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

    private GradientDrawable pillBg(String colorHex) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(colorHex));
        d.setCornerRadius(dp(12));
        return d;
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}

package com.muse.web;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

/**
 * AI G v1.7.12 — dialog daftar unduhan, dipakai bersama.
 *
 * Dipindah utuh dari WorkspaceDrawer.showDownloadsDialog() (drawer
 * WORKSPACE dihapus di v1.7.12) — sekarang dibuka dari tab Saya →
 * "Unduhan". Satu implementasi, satu isi: daftar terbaru dulu dari
 * DownloadsList (folder Download / "AI G"), ketuk baris untuk
 * memasang (APK) atau membuka file, tombol "Perbarui" menyegarkan
 * daftar di tempat. Tidak ada daftar unduhan kedua.
 */
public final class DownloadsDialog {

    private DownloadsDialog() {
    }

    /** Tampilkan dialog "Unduhan" di atas activity yang diberikan. */
    public static void show(final Activity activity) {
        final Context ctx = activity;
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 16);
        body.setPadding(pad, dp(activity, 8), pad, dp(activity, 8));

        final LinearLayout listContainer = new LinearLayout(ctx);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final AlertDialog[] dialogRef = new AlertDialog[1];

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
                    empty.setPadding(0, dp(activity, 12), 0, dp(activity, 12));
                    listContainer.addView(empty);
                    return;
                }
                for (final DownloadsList.Item item : items) {
                    LinearLayout row = new LinearLayout(ctx);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(dp(activity, 4), dp(activity, 10),
                            dp(activity, 4), dp(activity, 10));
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
                        // Tutup dulu supaya installer/viewer sistem
                        // tampil di atas.
                        if (dialogRef[0] != null) dialogRef[0].dismiss();
                        DownloadsList.openFile(activity, item);
                    });
                    listContainer.addView(row);
                    View gap = new View(ctx);
                    gap.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 6)));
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
                    // Disegarkan di tempat lewat hook di bawah —
                    // tombol ini tidak menutup dialog.
                })
                .setNegativeButton("Tutup", null)
                .create();
        dialogRef[0] = dialog;
        dialog.setOnDismissListener(d -> dialogRef[0] = null);
        // "Perbarui" menyegarkan DI TEMPAT, bukan menutup: hook
        // tombolnya setelah show() lalu rebuild daftarnya.
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> rebuildList.run());
    }

    private static int dp(Activity activity, int value) {
        float density = activity.getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }
}

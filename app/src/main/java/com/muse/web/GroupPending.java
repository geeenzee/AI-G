package com.muse.web;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import android.widget.Toast;

/**
 * AI G v1.7.9 — kirim pesan grup tertunda saat chat akun dibuka.
 *
 * Dipanggil dari onPageFinished WebView chat (SiteActivity akun 2/3,
 * TabActivity akun-1 separated, MainActivity gabungan akun-1):
 * kalau ada pesan tertunda untuk (siteId, index), isi + kirim
 * otomatis lewat SiteAdapter setelah halaman siap (tunggu 2,5 dtk).
 *
 * Kalau kirim gagal (composer belum ada / tombol kirim tidak ketemu),
 * pesan DISIMPAN LAGI (tidak hilang) + dicatat ke DebugLog — user
 * bisa mengirim manual dari chatnya. Tidak pernah mengarang balasan.
 */
public final class GroupPending {

    private GroupPending() {}

    public static void deliverIfPending(final Activity activity, final WebView webView,
                                        final String siteId, final int index) {
        if (activity == null || webView == null) return;
        final String pending = GroupStore.takePendingMessage(activity, siteId, index);
        if (pending == null || pending.isEmpty()) return;
        DebugLog.log(activity, "Grup", "pesan tertunda untuk "
                + WorkspaceStore.getAccountName(activity, siteId, index)
                + " — kirim otomatis setelah halaman siap");
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                GroupStore.setPendingMessage(activity, siteId, index, pending);
                return;
            }
            try {
                webView.evaluateJavascript(
                        SiteAdapter.sendScript(siteId, GroupChatActivity.jsString(pending)),
                        sent -> {
                            if ("\"OK\"".equals(sent)) {
                                DebugLog.log(activity, "Grup", "pesan tertunda terkirim ke "
                                        + WorkspaceStore.getAccountName(activity, siteId, index));
                                Toast.makeText(activity,
                                        "Pesan grup terkirim otomatis.",
                                        Toast.LENGTH_SHORT).show();
                            } else {
                                // Simpan lagi — tidak hilang, coba lagi saat chat dibuka berikutnya.
                                GroupStore.setPendingMessage(activity, siteId, index, pending);
                                DebugLog.log(activity, "Grup", "pesan tertunda GAGAL terkirim ("
                                        + sent + ") — disimpan lagi");
                                Toast.makeText(activity,
                                        "Pesan grup belum terkirim otomatis (" + sent
                                                + ") — kirim manual dari chat ini.",
                                        Toast.LENGTH_LONG).show();
                            }
                        });
            } catch (Exception e) {
                GroupStore.setPendingMessage(activity, siteId, index, pending);
                DebugLog.log(activity, "Grup", "pesan tertunda error: " + e);
            }
        }, 2500);
    }
}

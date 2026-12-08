package com.muse.web;

import android.app.Activity;
import android.webkit.WebView;
import android.widget.Toast;

/**
 * AI G v1.7.9 — satu tempat untuk refresh kuota Muse dari semua host
 * (combined MainActivity, separated MainActivity, TabActivity,
 * SiteActivity). Dipanggil dari TopBar tombol "⟳ Kuota" lewat
 * `TopBar.Host.onRefreshQuota()`.
 *
 * Jalur WebView (utama) kalau host punya WebView Muse yang sedang
 * terbuka; kalau tidak, jalur HTTP. Hasilnya disimpan ke QuotaStore
 * dan ditampilkan sebagai toast — kalau fetch gagal tapi ada kuota
 * tersimpan, tampilkan data terakhir + kapan dicek (jujur, bukan
 * mengarang angka), seperti Multi Agen.
 *
 * Kuota hanya untuk Muse di v1.7.9 — Flow/Gemini/GPT: login + chat
 * saja (belum ada protokol kuotanya di sini).
 */
public final class QuotaRefresh {

    private QuotaRefresh() {}

    public static void refresh(final Activity activity, final WebView webView,
                               final String siteId, final int index) {
        refresh(activity, webView, siteId, index, null);
    }

    /** Seperti refresh(), tapi memanggil onDone (di UI thread) setelah selesai — dipakai kartu akun di HomeActivity untuk render ulang. */
    public static void refresh(final Activity activity, final WebView webView,
                               final String siteId, final int index,
                               final Runnable onDone) {
        if (activity == null) return;
        if (!"muse".equals(siteId)) {
            Toast.makeText(activity, "Kuota hanya tersedia untuk Muse di versi ini.",
                    Toast.LENGTH_SHORT).show();
            if (onDone != null) onDone.run();
            return;
        }
        DebugLog.log(activity, "Kuota", "refresh manual: Muse akun " + (index + 1));
        QuotaFetcher.Callback cb = r -> {
            onResult(activity, siteId, index, r);
            if (onDone != null) onDone.run();
        };
        if (webView != null) {
            QuotaFetcher.fetchViaWebView(webView, activity, cb);
        } else {
            QuotaFetcher.fetch(activity, cb);
        }
    }

    private static void onResult(Activity activity, String siteId, int index,
                                 QuotaFetcher.Result r) {
        if (activity == null || activity.isFinishing()) return;
        if (r.status == QuotaFetcher.Status.OK) {
            QuotaStore.saveQuota(activity, siteId, index, r.quota);
            String used = r.quota.used >= 0
                    ? "Terpakai " + r.quota.used + "%" : "Kuota diperbarui";
            Toast.makeText(activity, used, Toast.LENGTH_LONG).show();
            DebugLog.log(activity, "Kuota", "Muse akun " + (index + 1) + ": " + used);
        } else {
            QuotaStore.Quota last = QuotaStore.getQuota(activity, siteId, index);
            if (last.used >= 0) {
                Toast.makeText(activity, "Kuota gagal diperbarui — data terakhir (dicek "
                        + QuotaStore.formatFetchedAt(last.fetchedAt) + "): Terpakai "
                        + last.used + "%", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(activity, r.error, Toast.LENGTH_LONG).show();
            }
            DebugLog.log(activity, "Kuota", "gagal: " + r.error);
        }
    }
}

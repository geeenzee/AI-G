package com.muse.web;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.Patterns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Task;

import java.util.List;

/**
 * AI G v1.5 — LAUNCHER activity: the Google login screen.
 *
 * Mirrors the reference flow (AI Tools Manager v0.3.38, from the
 * user's screenshots — no code or resources copied, this screen is
 * built fresh in code): app logo + "AI G", "Masuk ke AI G",
 * "Login Google untuk menyimpan workspace dan akun Anda", a big
 * "LANJUTKAN DENGAN GOOGLE" button, and a note that credentials
 * stay on the device.
 *
 * Google Sign-In runs through Google Play Services
 * (GoogleSignInClient, email + profile only). If the Google account
 * is already on the phone, tapping the account in Google's picker
 * signs in with NO password / code — Google only asks for a code if
 * it thinks the login is suspicious. AI G NEVER asks for or stores
 * a Google / Muse password.
 *
 * Honest limit: Google Sign-In only works once the app is
 * registered in Google Cloud (OAuth client ID for com.muse.web /
 * com.muse.web.sep + this build's SHA-1 — see BUILD-NOTES.md §v1.5).
 * Until then sign-in fails with error 10 (DEVELOPER_ERROR) and the
 * screen says so plainly, offering the email fallback instead.
 *
 * Fallback: "Masuk dengan email" — type an email (no password),
 * saved as a local-only profile. Email profiles never sync to the
 * cloud; only Google profiles do (Drive AppData, see CloudSync).
 *
 * Returning users: if a profile is already saved, the screen shows
 * "Lanjutkan sebagai <nama> <email>" with [Lanjutkan] and
 * [Ganti akun] — no forced re-pick every launch. Known profiles
 * from earlier logins are offered the same way.
 *
 * v1.6.2 — auto-login: if a profile is already active, LoginActivity
 * goes straight into the workspace (Google profiles via silent
 * sign-in, email profiles directly) and the login screen is never
 * shown. Account switching moved in-app: tapping the profile email
 * in the top bar opens a small dialog (TopBar) with "Ganti akun"
 * (Google account picker, via EXTRA_PICK_ACCOUNT) and "Keluar".
 */
public class LoginActivity extends AppCompatActivity {

    private static final int RC_DRIVE_SCOPE = 2001;

    /** v1.5.2: launch LoginActivity only to ask for the Drive scope (drawer "Izinkan Drive"). */
    public static final String EXTRA_REQUEST_DRIVE = "com.muse.web.REQUEST_DRIVE";

    /** v1.6.2: open LoginActivity and immediately launch the Google account picker (TopBar "Ganti akun"). */
    public static final String EXTRA_PICK_ACCOUNT = "com.muse.web.PICK_ACCOUNT";

    /** Switch AI G account: go to LoginActivity, which immediately opens Google's account picker. */
    public static void pickAccount(Activity from) {
        Intent i = new Intent(from, LoginActivity.class);
        i.putExtra(EXTRA_PICK_ACCOUNT, true);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        from.startActivity(i);
        from.finish();
    }

    /** Open the login screen so it immediately asks for the Drive AppData scope. */
    public static void requestDrivePermission(Activity from) {
        Intent i = new Intent(from, LoginActivity.class);
        i.putExtra(EXTRA_REQUEST_DRIVE, true);
        from.startActivity(i);
    }

    /**
     * v1.5.2 — the Drive AppData scope is requested AT SIGN-IN, not
     * only afterwards via requestPermissions. v1.5/v1.5.1 built the
     * sign-in with email+profile only, so the sign-in consent never
     * included Drive and the GoogleAuthUtil token minted from it had
     * no Drive scope — even after the user tapped Continue on the
     * separate Drive popup, sync still got 403. With requestScopes
     * here, the consent screen at login already lists Drive and the
     * signed-in account carries the scope from the start.
     */
    private static GoogleSignInOptions buildGso() {
        return new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestProfile()
                .requestScopes(new Scope(CloudSync.DRIVE_APPDATA_SCOPE_URL))
                .build();
    }

    private GoogleSignInClient googleClient;
    private LinearLayout content;
    private TextView progressText;
    private boolean busy = false;

    /** v1.6.2: auto-login tried once per launch; login UI built lazily (see buildLoginUi). */
    private boolean autoLoginAttempted = false;
    private boolean uiBuilt = false;
    private boolean driveRequest = false;

    private final ActivityResultLauncher<Intent> googleSignInLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getData() == null) {
                            setBusy(false, null);
                            buildLoginUi();
                            return;
                        }
                        Task<GoogleSignInAccount> task =
                                GoogleSignIn.getSignedInAccountFromIntent(result.getData());
                        handleGoogleSignIn(task);
                    });

    // ---- navigation helpers (used by the workspace drawer + guards) ----

    /** Go to the login screen, clearing the whole task (used on logout / no profile). */
    public static void goToLogin(Activity from) {
        Intent i = new Intent(from, LoginActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        from.startActivity(i);
        from.finish();
    }

    /** Sign out of Google Play Services (best effort; local profile is cleared separately). */
    public static void signOutGoogle(Activity activity) {
        try {
            GoogleSignIn.getClient(activity, buildGso()).signOut();
        } catch (Exception ignored) {
        }
    }

    // ---- UI ----

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        googleClient = GoogleSignIn.getClient(this, buildGso());
        driveRequest = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_REQUEST_DRIVE, false);

        if (driveRequest) {
            // v1.5.2 — opened from the drawer's "Izinkan Drive" button:
            // no auto-login here; show the login screen, then ask for
            // the Drive scope for the signed-in account (see below).
            autoLoginAttempted = true;
            buildLoginUi();
            handleDriveRequest();
            return;
        }

        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_PICK_ACCOUNT, false)) {
            // v1.6.2 — opened from the TopBar "Ganti akun" button:
            // skip the login screen and open Google's account picker
            // straight away. Cancelling the picker shows the login
            // screen (with "Lanjutkan sebagai" rows to go back).
            autoLoginAttempted = true;
            showLoadingUi("Membuka pilihan akun Google…");
            startGoogleSignIn();
            return;
        }

        // v1.6.2 — auto-login: already logged in → straight into the
        // workspace, the login screen is never shown. Only when there
        // is no profile / no signed-in Google account / silent sign-in
        // fails do we build (and show) the login screen.
        if (tryAutoLogin()) return;
        buildLoginUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Second chance if onCreate did not decide (it normally does):
        // auto-login once, otherwise show the login screen.
        if (!autoLoginAttempted && !uiBuilt && !driveRequest) {
            if (!tryAutoLogin()) buildLoginUi();
        }
    }

    /**
     * v1.6.2 — try to enter the workspace without showing the login
     * screen. Returns true when an auto-entry path was taken (the
     * workspace is entered, or a silent sign-in is in flight — its
     * failure builds the login UI). Returns false when the login
     * screen must be shown: no active profile, no signed-in Google
     * account, or a different Google account than the active profile.
     */
    private boolean tryAutoLogin() {
        autoLoginAttempted = true;
        ProfileStore.Profile active = ProfileStore.getActiveProfile(this);
        if (active == null) return false;
        if (!active.isGoogle()) {
            // Email profile: there is no Google account to verify —
            // the profile itself is the login.
            enterWorkspace(active);
            return true;
        }
        GoogleSignInAccount last = GoogleSignIn.getLastSignedInAccount(this);
        if (last == null || last.getEmail() == null
                || !last.getEmail().equalsIgnoreCase(active.email)) {
            return false;
        }
        showLoadingUi("Memasuki workspace…");
        googleClient.silentSignIn().addOnCompleteListener(task -> {
            if (isFinishing() || isDestroyed()) return;
            try {
                GoogleSignInAccount account = task.getResult(ApiException.class);
                if (account != null && account.getEmail() != null
                        && account.getEmail().equalsIgnoreCase(active.email)) {
                    enterWorkspaceWithBackgroundPull(active);
                } else {
                    buildLoginUi();
                }
            } catch (ApiException e) {
                // Silent sign-in failed (access revoked, network, …):
                // fall back to the login screen instead of entering
                // with a stale profile.
                buildLoginUi();
            }
        });
        return true;
    }

    /** Build the login screen UI (lazy in v1.6.2 — skipped on auto-login). */
    private void buildLoginUi() {
        if (uiBuilt) {
            refreshUi();
            return;
        }
        uiBuilt = true;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        scroll.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(24), dp(48), dp(24), dp(32));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        refreshUi();
    }

    /**
     * v1.5.2 — opened from the drawer's "Izinkan Drive" button:
     * ask for the Drive scope right away for the signed-in
     * account, instead of making the user log out and back in.
     * Always re-ask (even if hasPermissions() says true): the
     * v1.5.1 loop proved a "granted" flag can be stale while the
     * token still lacks the scope, and re-asking an already
     * granted scope just returns OK without showing UI.
     */
    private void handleDriveRequest() {
        GoogleSignInAccount last = GoogleSignIn.getLastSignedInAccount(this);
        if (last == null) {
            Toast.makeText(this, "Login Google dulu, baru izinkan Drive.",
                    Toast.LENGTH_LONG).show();
        } else {
            if (ProfileStore.getActiveProfile(this) == null) {
                String em = last.getEmail();
                if (em != null && !em.isEmpty()) {
                    String nm = last.getDisplayName();
                    String ph = last.getPhotoUrl() != null ? last.getPhotoUrl().toString() : null;
                    ProfileStore.setActiveProfile(this, new ProfileStore.Profile(
                            ProfileStore.TYPE_GOOGLE, em,
                            (nm == null || nm.isEmpty()) ? em : nm, ph));
                }
            }
            setBusy(true, "Meminta izin sinkronisasi Drive…");
            GoogleSignIn.requestPermissions(
                    this, RC_DRIVE_SCOPE, last,
                    new Scope(CloudSync.DRIVE_APPDATA_SCOPE_URL));
        }
    }

    /** Minimal white loading screen while auto-login / the account picker is in flight. */
    private void showLoadingUi(String message) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(Color.WHITE);
        layout.setPadding(dp(24), dp(48), dp(24), dp(32));
        TextView appName = new TextView(this);
        appName.setText("AI G");
        appName.setTextSize(28);
        appName.setTextColor(Color.parseColor("#111827"));
        appName.setGravity(Gravity.CENTER);
        layout.addView(appName);
        TextView msg = new TextView(this);
        msg.setText(message);
        msg.setTextSize(14);
        msg.setTextColor(Color.parseColor("#6B7280"));
        msg.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(16);
        layout.addView(msg, mp);
        setContentView(layout);
    }

    private void refreshUi() {
        content.removeAllViews();

        // Logo: the Zee launcher icon.
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(dp(96), dp(96));
        logoParams.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(logo, logoParams);
        addSpacer(12);

        TextView appName = new TextView(this);
        appName.setText("AI G");
        appName.setTextSize(28);
        appName.setTextColor(Color.parseColor("#111827"));
        appName.setGravity(Gravity.CENTER);
        content.addView(appName);
        addSpacer(4);

        TextView title = new TextView(this);
        title.setText("Masuk ke AI G");
        title.setTextSize(18);
        title.setTextColor(Color.parseColor("#111827"));
        title.setGravity(Gravity.CENTER);
        content.addView(title);
        addSpacer(8);

        TextView subtitle = new TextView(this);
        subtitle.setText("Login Google untuk menyimpan workspace dan akun Anda");
        subtitle.setTextSize(14);
        subtitle.setTextColor(Color.parseColor("#6B7280"));
        subtitle.setGravity(Gravity.CENTER);
        content.addView(subtitle);
        addSpacer(24);

        // Returning profiles: "Lanjutkan sebagai ..." (active first).
        List<ProfileStore.Profile> known = ProfileStore.getKnownProfiles(this);
        ProfileStore.Profile active = ProfileStore.getActiveProfile(this);
        if (!known.isEmpty()) {
            for (ProfileStore.Profile p : known) {
                content.addView(continueAsRow(p, p == active || (active != null
                        && p.email.equalsIgnoreCase(active.email))));
                addSpacer(8);
            }
            addSpacer(8);
            TextView or = dividerText("atau masuk dengan akun lain");
            content.addView(or);
            addSpacer(16);
        }

        // Big Google button (white, grey border, blue G).
        Button googleBtn = new Button(this);
        SpannableString label = new SpannableString("G   LANJUTKAN DENGAN GOOGLE");
        label.setSpan(new ForegroundColorSpan(Color.parseColor("#4285F4")),
                0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        googleBtn.setText(label);
        googleBtn.setTextSize(15);
        googleBtn.setTextColor(Color.parseColor("#1F2937"));
        googleBtn.setBackground(borderedWhiteBg());
        googleBtn.setMinimumHeight(dp(56));
        googleBtn.setPadding(dp(16), dp(8), dp(16), dp(8));
        googleBtn.setAllCaps(false);
        googleBtn.setOnClickListener(v -> startGoogleSignIn());
        content.addView(googleBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addSpacer(12);

        // Email fallback (no password, local profile only).
        Button emailBtn = new Button(this);
        emailBtn.setText("Masuk dengan email");
        emailBtn.setTextSize(14);
        emailBtn.setTextColor(Color.parseColor("#0F766E"));
        emailBtn.setBackgroundColor(Color.TRANSPARENT);
        emailBtn.setMinimumHeight(dp(48));
        emailBtn.setAllCaps(false);
        emailBtn.setOnClickListener(v -> showEmailDialog());
        content.addView(emailBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addSpacer(8);

        // Progress / status line (hidden unless busy).
        progressText = new TextView(this);
        progressText.setTextSize(13);
        progressText.setTextColor(Color.parseColor("#6B7280"));
        progressText.setGravity(Gravity.CENTER);
        progressText.setVisibility(View.GONE);
        content.addView(progressText);
        addSpacer(24);

        // Note: no password is ever asked for or stored.
        TextView note = new TextView(this);
        note.setText("Login Google wajib untuk sinkronisasi cloud. Kredensial "
                + "dikelola Google Play Services dan hanya tersimpan di perangkat "
                + "ini — AI G tidak pernah meminta atau menyimpan password Google "
                + "atau Muse Anda.");
        note.setTextSize(12);
        note.setTextColor(Color.parseColor("#9CA3AF"));
        note.setGravity(Gravity.CENTER);
        content.addView(note);
    }

    /** One "Lanjutkan sebagai <nama> <email>" row: tap to continue, or "Ganti akun". */
    private View continueAsRow(final ProfileStore.Profile p, boolean isActive) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(Color.parseColor("#F3F4F6"));
        row.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView initial = new TextView(this);
        String letter = p.name.isEmpty() ? "?" : p.name.substring(0, 1).toUpperCase();
        initial.setText(letter);
        initial.setTextColor(Color.WHITE);
        initial.setTextSize(16);
        initial.setGravity(Gravity.CENTER);
        initial.setBackgroundColor(Color.parseColor("#0F766E"));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(40), dp(40));
        ip.setMargins(0, 0, dp(12), 0);
        row.addView(initial, ip);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView top = new TextView(this);
        top.setText("Lanjutkan sebagai");
        top.setTextSize(11);
        top.setTextColor(Color.parseColor("#6B7280"));
        texts.addView(top);
        TextView name = new TextView(this);
        name.setText(p.name);
        name.setTextSize(15);
        name.setTextColor(Color.parseColor("#111827"));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView email = new TextView(this);
        email.setText(p.email + (p.isGoogle() ? "" : "  (profil email — lokal saja)"));
        email.setTextSize(12);
        email.setTextColor(Color.parseColor("#6B7280"));
        email.setSingleLine(true);
        email.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(email);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(v -> {
            if (busy) return;
            ProfileStore.setActiveProfile(this, p);
            enterWorkspaceWithBackgroundPull(p);
        });
        row.setOnLongClickListener(v -> {
            // Long-press a known profile = switch away from it (clear active).
            if (isActive) {
                ProfileStore.clearActiveProfile(this);
                signOutGoogle(this);
                refreshUi();
                Toast.makeText(this, "Keluar dari " + p.email
                        + " — pilih akun lain di bawah.", Toast.LENGTH_LONG).show();
            }
            return true;
        });
        return row;
    }

    private TextView dividerText(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(Color.parseColor("#9CA3AF"));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private GradientDrawable borderedWhiteBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.WHITE);
        d.setStroke(dp(1), Color.parseColor("#D1D5DB"));
        d.setCornerRadius(dp(4));
        return d;
    }

    private void addSpacer(int heightDp) {
        View s = new View(this);
        s.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
        content.addView(s);
    }

    private void setBusy(boolean b, String message) {
        busy = b;
        if (progressText != null) {
            if (message == null) {
                progressText.setVisibility(View.GONE);
            } else {
                progressText.setText(message);
                progressText.setVisibility(View.VISIBLE);
            }
        }
    }

    // ---- Google Sign-In ----

    private void startGoogleSignIn() {
        if (busy) return;
        setBusy(true, "Membuka pilihan akun Google…");
        try {
            googleSignInLauncher.launch(googleClient.getSignInIntent());
        } catch (Exception e) {
            setBusy(false, null);
            Toast.makeText(this, "Google Play Services tidak tersedia di perangkat ini — "
                    + "pakai \"Masuk dengan email\" di bawah.", Toast.LENGTH_LONG).show();
        }
    }

    private void handleGoogleSignIn(Task<GoogleSignInAccount> task) {
        try {
            GoogleSignInAccount account = task.getResult(ApiException.class);
            String email = account.getEmail();
            if (email == null || email.isEmpty()) {
                setBusy(false, null);
                Toast.makeText(this, "Google tidak memberikan alamat email — coba lagi.",
                        Toast.LENGTH_LONG).show();
                buildLoginUi();
                return;
            }
            String name = account.getDisplayName();
            String photo = account.getPhotoUrl() != null
                    ? account.getPhotoUrl().toString() : null;
            ProfileStore.Profile profile = new ProfileStore.Profile(
                    ProfileStore.TYPE_GOOGLE, email,
                    (name == null || name.isEmpty()) ? email : name, photo);
            ProfileStore.setActiveProfile(this, profile);
            // Ask once for the Drive AppData scope (cloud sync). If the
            // user declines, login still works — sync just stays local.
            // v1.5.1: if a sync got 403, the stored grant is stale (the
            // token was issued before the scope existed) — re-ask even
            // when hasPermissions() still says true, so Google shows
            // the consent screen again and issues a fresh token.
            Scope driveScope = new Scope(CloudSync.DRIVE_APPDATA_SCOPE_URL);
            if (!GoogleSignIn.hasPermissions(account, driveScope)
                    || CloudSync.needsDriveReconsent(this)) {
                setBusy(true, "Meminta izin sinkronisasi Drive…");
                GoogleSignIn.requestPermissions(
                        this, RC_DRIVE_SCOPE, account, driveScope);
            } else {
                enterWorkspaceWithCloudRestore(profile);
            }
        } catch (ApiException e) {
            setBusy(false, null);
            int code = e.getStatusCode();
            if (code == 10) {
                // DEVELOPER_ERROR: app not registered in Google Cloud yet.
                new AlertDialog.Builder(this)
                        .setTitle("Login Google belum diaktifkan")
                        .setMessage("Aplikasi ini belum terdaftar di Google Cloud "
                                + "(OAuth client ID belum dibuat — lihat BUILD-NOTES.md "
                                + "bagian v1.5). Sampai setup itu selesai, login Google "
                                + "belum bisa dipakai.\n\nSementara, pakai "
                                + "\"Masuk dengan email\" — workspace tetap tersimpan "
                                + "lokal di perangkat ini.")
                        .setPositiveButton("Masuk dengan email",
                                (d, w) -> showEmailDialog())
                        .setNegativeButton("Tutup", null)
                        .show();
                buildLoginUi();
            } else if (code == 12501) {
                Toast.makeText(this, "Login Google dibatalkan.",
                        Toast.LENGTH_SHORT).show();
                buildLoginUi();
            } else {
                Toast.makeText(this, "Login Google gagal (kode " + code + ") — "
                        + "coba lagi atau pakai \"Masuk dengan email\".",
                        Toast.LENGTH_LONG).show();
                buildLoginUi();
            }
        } catch (Exception e) {
            setBusy(false, null);
            Toast.makeText(this, "Login Google gagal — coba lagi atau pakai "
                    + "\"Masuk dengan email\".", Toast.LENGTH_LONG).show();
            buildLoginUi();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == RC_DRIVE_SCOPE) {
            ProfileStore.Profile p = ProfileStore.getActiveProfile(this);
            if (p == null) {
                setBusy(false, null);
                return;
            }
            if (resultCode == RESULT_OK) {
                // v1.5.1: fresh Drive consent given — clear the 403 flag.
                CloudSync.setNeedsDriveReconsent(this, false);
                Toast.makeText(this, "Izin Drive diberikan — sinkronisasi cloud dicoba lagi.",
                        Toast.LENGTH_SHORT).show();
                enterWorkspaceWithCloudRestore(p);
            } else {
                Toast.makeText(this, "Izin Drive ditolak — sinkronisasi cloud tidak aktif, "
                        + "data tetap tersimpan lokal.", Toast.LENGTH_LONG).show();
                enterWorkspace(p);
            }
        }
    }

    /** Fresh Google login: restore the cloud workspace first (blocking, with progress), then enter. */
    private void enterWorkspaceWithCloudRestore(final ProfileStore.Profile profile) {
        setBusy(true, "Masuk… memulihkan workspace dari cloud (jika ada)…");
        CloudSync.pullAsync(this, (ok, msg) -> runOnUiThread(() -> {
            if (ok && msg != null && msg.startsWith("Workspace dipulihkan")) {
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            }
            enterWorkspace(profile);
        }));
    }

    /** Returning profile: enter immediately; cloud restore runs in the background. */
    private void enterWorkspaceWithBackgroundPull(final ProfileStore.Profile profile) {
        if (profile.isGoogle()) {
            CloudSync.pullAsync(this, (ok, msg) -> {
                if (ok && msg != null && msg.startsWith("Workspace dipulihkan")) {
                    runOnUiThread(() -> Toast.makeText(this,
                            msg + " — lihat di tab Pesan.",
                            Toast.LENGTH_LONG).show());
                }
            });
        }
        enterWorkspace(profile);
    }

    private void enterWorkspace(ProfileStore.Profile profile) {
        setBusy(false, null);
        // v1.7.9: masuk ke home baru (Pesan | Kontak | Saya).
        // v1.7.12: workspace lama (drawer) dihapus; semua pengaturan
        // ada di tab Saya.
        Intent i = new Intent(this, HomeActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }

    // ---- email fallback (local profile, no password) ----

    private void showEmailDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        layout.setPadding(pad, dp(8), pad, dp(8));

        final EditText emailInput = new EditText(this);
        emailInput.setHint("Email, contoh: nama@gmail.com");
        emailInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailInput.setSingleLine(true);
        layout.addView(emailInput);

        final EditText nameInput = new EditText(this);
        nameInput.setHint("Nama tampilan (opsional)");
        nameInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        nameInput.setSingleLine(true);
        layout.addView(nameInput);

        new AlertDialog.Builder(this)
                .setTitle("Masuk dengan email")
                .setMessage("Profil lokal — hanya tersimpan di perangkat ini dan "
                        + "tidak tersinkron ke cloud. Tidak perlu password.")
                .setView(layout)
                .setPositiveButton("Masuk", (d, which) -> {
                    String email = emailInput.getText().toString().trim();
                    if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                        Toast.makeText(this, "Alamat email tidak valid.",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String name = nameInput.getText().toString().trim();
                    ProfileStore.Profile p = new ProfileStore.Profile(
                            ProfileStore.TYPE_EMAIL, email,
                            name.isEmpty() ? email : name, null);
                    ProfileStore.setActiveProfile(this, p);
                    enterWorkspace(p);
                })
                .setNegativeButton("Batal", null)
                .show();
    }
}

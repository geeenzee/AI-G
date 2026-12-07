package com.muse.web;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * AI G v1.7.0 — "Zee 3D": the first chibi Zee GLB as a floating,
 * interactive avatar INSIDE AI G (every host activity: combined
 * MainActivity, separated MainActivity, TabActivity, SiteActivity).
 * NOT a system overlay — it only exists inside this app.
 *
 * How it works: a small (160x200dp) transparent WebView renders the
 * bundled GLB with Three.js r147 (UMD builds, both local in
 * assets/zee/ — no CDN, works offline). The GLB is loaded from the
 * local asset file (file:///android_asset/zee/zee.html); the two
 * setAllow*FromFileURLs flags are needed for GLTFLoader's fetch of
 * the local .glb, and are safe here because this WebView only ever
 * loads our own asset page, never remote content.
 *
 * Behaviour (what the user asked for):
 * - Fairly big: ~200dp tall, clearly bigger than an icon.
 * - Draggable anywhere inside the page area (never over the top
 *   bar — the allowed bounds are the WebView container below it,
 *   and never over the workspace drawer, which sits above it in
 *   the view hierarchy). Position persists across restarts as a
 *   fraction of the bounds, so rotation keeps it in place.
 * - Free roaming (v1.7.6): the box walks in 2D all over the page
 *   area — right, left, up, down, diagonally — on a state machine
 *   (walk to a random spot, stop, turn in place, stand briefly,
 *   walk again) at the step speed the page measures from the
 *   WalkTravel clip, facing the direction she travels. No jumps, no
 *   walking in place at edges, no shrinking. Dragging cancels the
 *   current walk and she roams on from the drop spot; the roam clock
 *   freezes together with the page when rendering is paused.
 * - Idle life (in the page's JS): gentle bobbing while she stands.
 * - Tap: a random playful reaction from the page (hop, full 360
 *   spin, or happy tilt) — see zee.html / window.zeeReact.
 * - Toggle: the drawer "Zee 3D" switch (WorkspaceDrawer) flips
 *   this on/off; the state is persisted (default ON). When OFF the
 *   box is GONE and rendering is fully paused.
 *
 * v1.7.1 — the v1.7.0 avatar was INVISIBLE on the user's Poco F7
 * (toggle ON, both quick fixes tried): the GLB never loaded in the
 * on-device WebView — GLTFLoader's fetch of zee-chibi.glb from a
 * file:// page is blocked there, and/or WebGL fails — and a
 * transparent overlay with a failed load is invisible. Two fixes:
 * (1) the GLB bytes are now handed to the page from JAVA via the
 * ZeeBridge @JavascriptInterface (base64 in 255 KiB chunks, parsed
 * with THREE.GLTFLoader.parse — the page never fetches the .glb by
 * URL any more); (2) a VISIBLE 2D fallback (assets/zee/zee-chibi-2d.png)
 * is shown by zee.html if 3D has not loaded within 10 s, errors, or
 * WebGL is unavailable — drag/wander (Java, on the box) and
 * bobbing/tap/auto-spin (CSS in the page) keep working in 2D mode.
 * The avatar must NEVER be invisible again.
 *
 * v1.7.2 — (a) BLACK SILHOUETTE: the bundled GLB's only material
 * omits metallicFactor, which glTF defaults to 1.0 (fully metallic);
 * a metallic surface with no env map reflects nothing in three.js
 * and renders black. zee.html now traverses the loaded model and
 * forces metalness=0 / roughness=0.9 on every mesh material, and
 * the lights are brighter (hemisphere 1.1 + AmbientLight 0.45).
 * (b) TAP-THROUGH + DRAG: the box used to swallow every touch in
 * its rectangle (chat text underneath untappable) while the inner
 * WebView ate the body touches first (drag never worked). The box
 * is now an AvatarBox (see below) that intercepts only touches
 * inside the body's central ellipse and lets transparent touches
 * fall through to the site WebView below.
 *
 * v1.7.4 — WALKING ZEE: the bundled GLB is now the rigged v1 model
 * (zee-rigged-walk.glb, 16-bone armature, "WalkCycle" animation,
 * ORIGINAL painted face, no expressive-face overlays — the user
 * picked v1 because its walk looks the most natural). zee.html
 * plays the WalkCycle on a THREE.AnimationMixer loop, so the legs
 * really move while she walks in place; the box still wanders
 * (Java glide) around the screen, so she walks around the app.
 * The old static zee-chibi.glb is gone from assets.
 *
 * v1.7.5 — SHE REALLY TRAVELS: the user rejected v1.7.4 ("walks in
 * place, box just glides/shifts every few seconds — NOT what I
 * want"). The GLB is now the v5 rig with the baked "WalkTravel"
 * clip (20 s loop: 8 s walk out, 2 s turn, 8 s walk back, 2 s turn).
 * The page plays WalkTravel and pins the Root bone in the box with
 * a camera-follow servo (see zee.html); THIS class moves the BOX
 * itself continuously on the same 20 s profile, at the speed the
 * page measures from the clip (ZeeBridge.onWalkTravel) — so her
 * screen position moves BECAUSE she walks, at her step speed, in
 * her direction. The old 3.5–6.5 s glide/teleport wander is GONE:
 * no jumps, no random targets. Java never moves the model and the
 * page never moves the box, so there is no double speed. The phase
 * clock starts when onWalkTravel arrives (the moment the page's
 * mixer starts at t=0) and freezes together with the page whenever
 * rendering is paused, so the two can never drift apart. While the
 * user drags, the phase keeps running (the page keeps animating)
 * and the box is re-based on release — never a jump.
 *
 * v1.7.6 — FREE ROAMING: the user rejected v1.7.5 ("kadang jalan
 * ditempat, dan dia cuman di situ2 aja kanan kirinya" — sometimes
 * walks in place, only stays left-right). The fixed 20 s WalkTravel
 * profile is GONE: the box now roams the whole page area in 2D on a
 * state machine (WALK -> SETTLE -> TURN -> PAUSE -> WALK) — right,
 * left, UP, DOWN and diagonally, turning around, wandering to random
 * spots 100–280 dp away, pausing 0.8–2.0 s, walking again. The page
 * plays the in-place WalkCycle (verified headlessly: the same gait
 * as WalkTravel's legs, max joint difference 0.05 rad) and the box
 * speed is still MEASURED from WalkTravel's Root track (33.95 dp/s),
 * so her steps still match her motion; the page eases her facing
 * toward the travel direction (down = front view, up = back view,
 * diagonals = three-quarter), so she always walks forward in the
 * direction she faces. While standing, the legs crossfade to the
 * standing pose (WalkCycle at t=0) instead of freezing mid-stride.
 * Destinations are always inside the bounds with a margin, so she
 * turns around BEFORE an edge instead of walking in place against
 * it. The 2D image is now also the "poster" shown while the model
 * (re)loads, and a dead renderer process reloads the page
 * automatically (onRenderProcessGone) — the v1.7.5 video's ~7 s
 * disappearance. The small "Zee / Idle" chip in that video is
 * Muse's own agent-status UI inside the Muse web page, NOT AI G —
 * there is no Idle state or label anywhere in this code; AI G
 * cannot remove it. Dragging cancels the current walk and she roams
 * on from the drop spot.
 *
 * HONEST LIMITS (v1.7.6): the rigged mesh is one fused piece, so
 * the walk is a little stiff / march-like, and the GLB is 14 MB.
 * She is framed smaller in the box than in v1.7.4 (~1.4 world units
 * tall, 67% of the box height) — kept from v1.7.5 so her gait stays
 * exact instead of foot-sliding. Walking up/down shows her front /
 * back view (the legs swing toward/away from the camera, like a
 * character walking toward you in a game) rather than a side view.
 * The 2D fallback picture has no legs, so in fallback mode the box
 * still roams but the picture itself just glides (nothing better is
 * possible with a static image).
 *
 * Performance: transparent WebView, pixel ratio capped at 2 in the
 * page, rendering paused (WebView.onPause + zeePause) whenever the
 * avatar is hidden or the activity is backgrounded.
 */
public final class Zee3D {

    private static final String TAG = "Zee3D";
    private static final String PREFS = "aig_zee3d";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_X_FRAC = "x_frac";
    private static final String KEY_Y_FRAC = "y_frac";

    /** Box size in dp — 200dp tall, as the user asked ("agak gede"). */
    public static final int WIDTH_DP = 160;
    public static final int HEIGHT_DP = 200;

    private static final long TAP_MAX_MS = 350;
    private static final int TAP_SLOP_DP = 10;

    /**
     * GLB chunk size in bytes. MUST stay a multiple of 3 so every
     * base64 chunk decodes standalone (no cross-chunk padding).
     * 261120 = 255 KiB.
     */
    private static final int GLB_CHUNK_BYTES = 261120;

    // ---- Asset bridge (v1.7.1) ----

    /**
     * Hands the avatar assets to zee.html without any URL fetch:
     * the GLB as base64 in 255 KiB chunks (the page reassembles them
     * into an ArrayBuffer and calls THREE.GLTFLoader.parse), and the
     * 2D fallback PNG as one base64 data-URL string. @JavascriptInterface
     * methods run on a WebView background thread, so reading assets
     * here is safe; bytes are cached after the first read.
     */
    private final class ZeeBridge {
        private byte[] glbBytes;
        private String pngBase64;

        private synchronized byte[] glb() {
            if (glbBytes == null) glbBytes = readAssetBytes("zee/zee-rigged-walk.glb");
            return glbBytes;
        }

        @JavascriptInterface
        public int getGlbTotalBytes() {
            byte[] b = glb();
            return b == null ? 0 : b.length;
        }

        @JavascriptInterface
        public int getGlbChunkCount() {
            byte[] b = glb();
            if (b == null || b.length == 0) return 0;
            return (b.length + GLB_CHUNK_BYTES - 1) / GLB_CHUNK_BYTES;
        }

        @JavascriptInterface
        public String getGlbChunk(int i) {
            byte[] b = glb();
            if (b == null) return "";
            int start = i * GLB_CHUNK_BYTES;
            if (start < 0 || start >= b.length) return "";
            int len = Math.min(GLB_CHUNK_BYTES, b.length - start);
            return Base64.encodeToString(b, start, len, Base64.NO_WRAP);
        }

        @JavascriptInterface
        public String getFallbackPngBase64() {
            if (pngBase64 == null) {
                byte[] p = readAssetBytes("zee/zee-chibi-2d.png");
                pngBase64 = (p == null) ? "" : Base64.encodeToString(p, Base64.NO_WRAP);
            }
            return pngBase64 == null ? "" : pngBase64;
        }

        /**
         * v1.7.6: the page reports the walk speed it measured from the
         * WalkTravel clip's Root track (dp/s) — the stride of the
         * WalkCycle gait it plays. That call starts the free-roam
         * state machine (see applyWalkSpeed): the box then walks at
         * her real step speed, in the direction she faces. Runs on a
         * WebView thread; the work is posted to the main thread.
         */
        @JavascriptInterface
        public void onWalkSpeed(final float speedDpPerSec) {
            handler.post(new Runnable() {
                @Override
                public void run() {
                    if (!destroyed) applyWalkSpeed(speedDpPerSec);
                }
            });
        }
    }

    private byte[] readAssetBytes(String path) {
        try (InputStream in = activity.getAssets().open(path);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } catch (Exception e) {
            Log.d(TAG, "ZEE_LOAD_ERROR read-asset " + path + " " + e);
            return null;
        }
    }

    private final Activity activity;
    private final FrameLayout root;
    private final View boundsView;
    private final View drawerView;
    private final FrameLayout box;
    private final WebView webView;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean enabled;
    private boolean dragging = false;
    private boolean destroyed = false;
    private boolean paused = false; // host backgrounded or toggle OFF

    private float downRawX, downRawY, downBoxX, downBoxY;
    private long downMs;

    // ---- Free roaming (v1.7.6) ----
    // Roam state machine: WALK -> SETTLE -> TURN -> PAUSE -> WALK ...
    // The box walks at her measured step speed toward a random
    // destination inside the bounds, stops, turns in place to face
    // the next destination, stands briefly, and walks again. The
    // page (zee.html) plays the WalkCycle while `walking` and
    // crossfades to the standing pose while paused, and eases her
    // facing toward the heading Java asks for — so she always walks
    // forward in the direction she faces, never slides sideways.
    // Position is continuous by construction: each 16 ms tick moves
    // the box at most speed * dt toward its destination, and the
    // destination is always inside the bounds with a margin, so she
    // can never reach an edge and walk in place against it, never
    // teleport, and never shrink (the box size never changes).
    private static final int ROAM_PAUSE = 0;
    private static final int ROAM_WALK = 1;
    private static final int ROAM_SETTLE = 2;
    private static final int ROAM_TURN = 3;

    /** Roam tick: 16 ms (~60 Hz) so the walk looks smooth. */
    private static final long ROAM_TICK_MS = 16;
    /** Fallback walk speed (dp/s) if the page never reports one
     * (2D fallback mode — no legs, but the box still roams). */
    private static final float DEFAULT_WALK_SPEED_DP = 34f;
    /** If 3D has not reported a walk speed by now, start roaming at
     * the default speed (the 10 s 2D watchdog has fired by then). */
    private static final long FALLBACK_TRAVEL_DELAY_MS = 12000;
    /** Random destinations are this far from where she stands (dp):
     * far enough to actually walk, close enough that a walk lasts
     * only a few seconds (100–280 dp at ~34 dp/s = 3–8 s). */
    private static final float ROAM_MIN_DIST_DP = 100f;
    private static final float ROAM_MAX_DIST_DP = 280f;
    /** Destinations stay this far inside the visible bounds (dp),
     * so the whole box is always on screen. */
    private static final float ROAM_EDGE_MARGIN_DP = 6f;
    /** Standing pause between walks (ms), before the turn time. */
    private static final long ROAM_PAUSE_MIN_MS = 800;
    private static final long ROAM_PAUSE_MAX_MS = 2000;
    /** In-place turn rate (deg/s) — matches the page's TURN_RATE
     * (3.6 rad/s), so Java's TURN state and the page's ease finish
     * together. */
    private static final float ROAM_TURN_RATE_DEG_S = 206f;
    /** SETTLE: time for the page's stand crossfade after arriving. */
    private static final long ROAM_SETTLE_MS = 350;
    /** Smallest turn worth a TURN state (deg) — smaller turns just
     * fold into the pause (the page eases the last few degrees). */
    private static final float ROAM_MIN_TURN_DEG = 8f;

    // Roam clock: wall time minus accumulated paused time, so the
    // state machine freezes together with the page whenever
    // rendering is paused (backgrounded / toggle OFF) and resumes
    // with the gap discarded — the two can never drift apart.
    // All roam state end-times are in this clock.
    private boolean roamClockFrozen = false;
    private long roamFreezeStartMs = 0;
    private long roamFrozenTotalMs = 0;
    private long lastRoamTickMs = 0;

    private int roamState = ROAM_PAUSE;
    private long roamStateEndMs = 0;
    private boolean roamReady = false; // speed known (page or fallback)
    private boolean modelReady = false; // page reported 3D model loaded
    private float roamSpeedPxPerSec = 0f;
    /** Current screen heading, degrees: 0 = right, 90 = down,
     * 180 = left, 270/-90 = up. Matches the page's zeeHeading. */
    private float roamHeadingDeg = 0f;
    private float roamTargetX = 0f; // box top-left destination (px)
    private float roamTargetY = 0f;
    private boolean roamHasTarget = false;

    private final java.util.Random roamRandom = new java.util.Random();

    private final Runnable roamRunnable = new Runnable() {
        @Override
        public void run() {
            roamTick();
        }
    };

    private final Runnable fallbackTravelRunnable = new Runnable() {
        @Override
        public void run() {
            // 3D never reported a walk speed (2D fallback mode): start
            // roaming at a default speed — but never while the host is
            // backgrounded (the page is paused then too, so the roam
            // clock must stay frozen).
            if (!destroyed && enabled && !paused && !roamReady) {
                applyWalkSpeed(DEFAULT_WALK_SPEED_DP);
            }
        }
    };

    // ---- Preferences (device-level, NOT synced to Drive) ----

    public static boolean isEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, true); // default ON
    }

    public static void setEnabledPref(Context ctx, boolean on) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, on).apply();
    }

    private void savePositionFraction() {
        int[] b = boundsInRoot();
        int rangeX = Math.max(1, b[2] - box.getWidth() - b[0]);
        int rangeY = Math.max(1, b[3] - box.getHeight() - b[1]);
        // v1.7.6: she roams freely, so there is no "base" any more —
        // save where she actually is right now; roaming resumes
        // from there after a restart.
        float fx = clamp((box.getX() - b[0]) / rangeX, 0f, 1f);
        float fy = clamp((box.getY() - b[1]) / rangeY, 0f, 1f);
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putFloat(KEY_X_FRAC, fx).putFloat(KEY_Y_FRAC, fy).apply();
    }

    // ---- Construction / attach ----

    /**
     * Adds the avatar box to {@code root}, inserted directly BELOW
     * the drawer view so the drawer always covers it. The box is
     * positioned inside {@code boundsView}'s rect (the page area
     * below the top bar). Call from the host's onCreate, after
     * {@code root.addView(drawer.getView())}.
     */
    public static Zee3D attach(Activity activity, FrameLayout root,
                               View boundsView, View drawerView) {
        return new Zee3D(activity, root, boundsView, drawerView);
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    private Zee3D(Activity activity, FrameLayout root, View boundsView, View drawerView) {
        this.activity = activity;
        this.root = root;
        this.boundsView = boundsView;
        this.drawerView = drawerView;
        this.enabled = isEnabled(activity);

        box = new AvatarBox(activity);
        int w = dp(WIDTH_DP);
        int h = dp(HEIGHT_DP);
        box.setLayoutParams(new FrameLayout.LayoutParams(w, h));

        webView = new WebView(activity);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        // Local-asset loading only: the page is ours (file://) and it
        // fetches our own .glb the same way. No remote content is
        // ever loaded in this WebView.
        s.setAllowFileAccess(true);
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setDomStorageEnabled(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        webView.setBackgroundColor(Color.TRANSPARENT);
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Log.d(TAG, m.message());
                // v1.7.6: the page reports the 3D model is ready (also
                // after a reload following a renderer crash) — re-sync
                // the heading and walk/stand state so the page never
                // walks in the wrong direction after coming back.
                String msg = m.message();
                if (msg != null && (msg.startsWith("ZEE_3D_OK")
                        || msg.startsWith("ZEE_WALK_OK"))) {
                    modelReady = true;
                    syncPageState();
                }
                return true;
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // never navigate away from the local page
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                // v1.7.6: the WebView renderer died (e.g. the system
                // killed it under memory pressure — the most likely
                // cause of the v1.7.5 video's ~7 s disappearance).
                // Reload the page at once instead of leaving a dead
                // blank box: the 2D poster shows while the model
                // re-parses, and the ZEE_3D_OK console message
                // re-syncs the roam state when it is ready again.
                // The box keeps roaming meanwhile (the roam clock is
                // NOT frozen — only backgrounding freezes it), so she
                // never gets stuck where the crash caught her.
                Log.d(TAG, "ZEE_RENDER_GONE crashed=" + detail.didCrash());
                modelReady = false;
                v.reload();
                return true; // handled — the WebView is left usable
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                // If the toggle was flipped OFF while the page was
                // still loading, the page started its own loop — stop
                // it now so a hidden avatar never renders.
                if (!enabled) {
                    v.evaluateJavascript("window.zeePause && zeePause(true)", null);
                    v.onPause();
                }
            }
        });
        box.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.setOnTouchListener(this::onBoxTouch);

        int idx = root.indexOfChild(drawerView);
        if (idx >= 0) root.addView(box, idx);
        else root.addView(box);

        if (!enabled) {
            box.setVisibility(View.GONE);
            webView.onPause();
        }
        // v1.7.1: register the asset bridge BEFORE the page loads, so
        // zee.html can pull the GLB bytes (and the 2D fallback PNG)
        // from Java instead of fetching them by URL.
        webView.addJavascriptInterface(new ZeeBridge(), "ZeeBridge");
        webView.loadUrl("file:///android_asset/zee/zee.html");

        // Position after the first layout pass (sizes are 0 before it).
        root.post(this::applySavedPosition);
        if (enabled) {
            startRoam();
            // If 3D never reports a walk speed (2D fallback), start
            // roaming at a default speed (see runnable).
            handler.postDelayed(fallbackTravelRunnable, FALLBACK_TRAVEL_DELAY_MS);
        }
    }

    // ---- Toggle ----

    /** Apply a drawer-toggle change immediately. */
    public void setEnabled(boolean on) {
        enabled = on;
        setEnabledPref(activity, on);
        if (destroyed) return;
        if (on) {
            paused = false;
            box.setVisibility(View.VISIBLE);
            webView.onResume();
            webView.evaluateJavascript("window.zeePause && zeePause(false)", null);
            startRoam();
        } else {
            paused = true;
            stopRoam();
            webView.evaluateJavascript("window.zeePause && zeePause(true)", null);
            webView.onPause();
            box.setVisibility(View.GONE);
        }
    }

    // ---- Lifecycle (called from the host activity) ----

    public void onPause() {
        if (destroyed) return;
        paused = true;
        stopRoam(); // freezes the roam clock together with the page
        webView.evaluateJavascript("window.zeePause && zeePause(true)", null);
        webView.onPause();
    }

    public void onResume() {
        if (destroyed) return;
        paused = false;
        if (enabled) {
            webView.onResume();
            webView.evaluateJavascript("window.zeePause && zeePause(false)", null);
            startRoam();
        }
    }

    public void onDestroy() {
        destroyed = true;
        stopRoam();
        handler.removeCallbacks(fallbackTravelRunnable);
        try {
            root.removeView(box);
        } catch (Exception ignored) {
        }
        try {
            webView.stopLoading();
            webView.destroy();
        } catch (Exception ignored) {
        }
    }

    // ---- Touch dispatch (v1.7.2: tap-through + drag fix) ----

    /**
     * The avatar's container. v1.7.0/v1.7.1 used a plain FrameLayout
     * with an OnTouchListener, which never worked properly:
     * (1) the inner WebView (MATCH_PARENT) consumed every touch
     * first, so onBoxTouch never ran and the avatar could NOT be
     * dragged at all; (2) the box swallowed every touch inside its
     * 160x200dp rectangle — including its transparent corners — so
     * chat text under the avatar (e.g. chat names in the Muse
     * sidebar) could not be tapped.
     *
     * This subclass fixes both at the ViewGroup level with one
     * hit-test: a touch is a BODY touch when it lands inside the
     * central ellipse of the box (~70% of the width, ~85% of the
     * height — the chibi's visible silhouette). Body touches are
     * INTERCEPTED (onInterceptTouchEvent returns true) so the inner
     * WebView never eats them and the box's own onTouchEvent — i.e.
     * onBoxTouch — runs the drag/tap logic. Touches outside the
     * ellipse are NOT dispatched at all (dispatchTouchEvent returns
     * false), so they fall through to the views beneath the box —
     * the site WebView below stays fully tappable, including the
     * chat list.
     */
    private static final class AvatarBox extends FrameLayout {
        /** True while the current gesture started on the body. */
        private boolean bodyTouch;

        AvatarBox(Context context) {
            super(context);
        }

        /** Ellipse hit-test in box-local coordinates. */
        private boolean isBodyTouch(MotionEvent ev) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return false;
            float cx = w / 2f;
            float cy = h / 2f;
            float rx = w * 0.35f;  // ~70% of the width
            float ry = h * 0.425f; // ~85% of the height
            float dx = (ev.getX() - cx) / rx;
            float dy = (ev.getY() - cy) / ry;
            return dx * dx + dy * dy <= 1f;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                bodyTouch = isBodyTouch(ev);
                if (!bodyTouch) {
                    // Transparent part: don't dispatch to the inner
                    // WebView at all — the event falls through to the
                    // views beneath this box (site WebView / chat list).
                    return false;
                }
            } else if (!bodyTouch) {
                return false;
            }
            boolean handled = super.dispatchTouchEvent(ev);
            if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                bodyTouch = false;
            }
            return handled;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            // Body gestures never reach the inner WebView: intercept
            // them here so the box's own onTouchEvent (onBoxTouch)
            // runs the drag/tap logic. Transparent touches never get
            // this far — dispatchTouchEvent already returned false.
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                bodyTouch = isBodyTouch(ev);
            }
            return bodyTouch;
        }
    }

    // ---- Drag + tap ----

    private boolean onBoxTouch(View v, MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                downBoxX = box.getX();
                downBoxY = box.getY();
                downMs = SystemClock.uptimeMillis();
                dragging = false;
                // The roam tick simply skips moving the box while
                // dragging; the roam clock keeps running so the page
                // stays in step (v1.7.6).
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (!dragging && Math.hypot(dx, dy) > dp(TAP_SLOP_DP)) dragging = true;
                if (dragging) {
                    int[] b = boundsInRoot();
                    float nx = clamp(downBoxX + dx, b[0],
                            Math.max(b[0], b[2] - box.getWidth()));
                    float ny = clamp(downBoxY + dy, b[1],
                            Math.max(b[1], b[3] - box.getHeight()));
                    box.setX(nx);
                    box.setY(ny);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!dragging && SystemClock.uptimeMillis() - downMs < TAP_MAX_MS) {
                    // Tap: playful reaction. Roaming does NOT pause
                    // after a tap (v1.7.5) — she hops/spins/tilts
                    // while she keeps walking.
                    webView.evaluateJavascript("window.zeeReact && zeeReact()", null);
                } else if (dragging) {
                    // Drag ended: stop where she was dropped, stand
                    // briefly, then roam on from the new spot — never
                    // a jump back to an old target. Remember the spot.
                    roamCancelWalk();
                    savePositionFraction();
                }
                return true;
            }
            default:
                return true;
        }
    }

    // ---- Free roaming (v1.7.6) ----
    // Replaces the v1.7.5 fixed 20 s back-and-forth profile (the user:
    // "cuman di situ2 aja kanan kirinya" — she only stays left-right).
    // The box now roams the whole page area in 2D on a state machine:
    //   WALK   — box walks at her measured step speed toward a random
    //            destination; the page plays WalkCycle, facing the
    //            travel direction, so her steps match her motion.
    //   SETTLE — arrived: box stops, page crossfades legs to standing
    //            (0.35 s) so a stop reads as standing, not walking
    //            in place.
    //   TURN   — she turns in place (page eases her facing, Java
    //            waits exactly the turn time) toward the next
    //            destination; small turns skip this state.
    //   PAUSE  — she stands 0.8–2.0 s, then walks again.
    // Destinations are always picked inside the bounds with a margin,
    // so she turns around BEFORE an edge instead of clamping against
    // it and walking in place (the v1.7.5 wall case). Position is
    // continuous: a tick moves the box at most speed * dt, so it can
    // never jump or teleport. The roam clock freezes with the page
    // when backgrounded / toggled OFF, and resumes with the gap
    // discarded.

    private void startRoam() {
        handler.removeCallbacks(roamRunnable);
        if (destroyed || !enabled || paused) return;
        unfreezeRoamClock();
        lastRoamTickMs = roamNow();
        handler.post(roamRunnable);
    }

    private void stopRoam() {
        handler.removeCallbacks(roamRunnable);
        freezeRoamClock();
    }

    private void freezeRoamClock() {
        if (!roamClockFrozen) {
            roamClockFrozen = true;
            roamFreezeStartMs = SystemClock.uptimeMillis();
        }
    }

    private void unfreezeRoamClock() {
        if (roamClockFrozen) {
            roamFrozenTotalMs += SystemClock.uptimeMillis() - roamFreezeStartMs;
            roamClockFrozen = false;
        }
    }

    /** Roam-clock time (ms): wall time minus accumulated paused time. */
    private long roamNow() {
        long now = SystemClock.uptimeMillis();
        long frozen = roamFrozenTotalMs
                + (roamClockFrozen ? now - roamFreezeStartMs : 0);
        return now - frozen;
    }

    /**
     * Adopt a walk speed (dp/s). From the bridge this is the page's
     * measured stride speed, arriving the moment its mixer starts;
     * from the fallback timer it is the default for the 2D picture.
     * A late re-report (e.g. after a renderer-crash reload) only
     * updates the speed — the roam state is NOT reset, so the box
     * never jumps.
     */
    private void applyWalkSpeed(float speedDpPerSec) {
        float density = activity.getResources().getDisplayMetrics().density;
        roamSpeedPxPerSec = speedDpPerSec * density;
        if (!roamReady) {
            roamReady = true;
            roamState = ROAM_PAUSE;
            roamStateEndMs = roamNow() + 600;
            roamHasTarget = false;
            tellPageWalk(false);
        }
        if (!destroyed && enabled) startRoam();
    }

    /** Tell the page whether the legs should cycle (walk) or stand. */
    private void tellPageWalk(boolean walking) {
        webView.evaluateJavascript(
                "window.zeeWalk && zeeWalk(" + walking + ")", null);
    }

    /** Tell the page which screen heading to face (deg: 0 = right,
     * 90 = down, 180 = left, 270 = up). The page eases there. */
    private void tellPageHeading(float headingDeg) {
        webView.evaluateJavascript(
                "window.zeeHeading && zeeHeading(" + headingDeg + ")", null);
    }

    /**
     * Re-sync the page after it (re)loaded — e.g. after a renderer
     * crash reload: snap the facing instantly and set the walk/stand
     * state to match the roam state machine, so she never walks in
     * the wrong direction after coming back.
     */
    private void syncPageState() {
        if (destroyed) return;
        boolean walking = (roamState == ROAM_WALK);
        webView.evaluateJavascript(
                "window.zeeSync && zeeSync(" + roamHeadingDeg + ", " + walking + ")",
                null);
    }

    /** Drag ended (or any other interruption): stop walking where she
     * is, stand briefly, then pick a fresh destination from the new
     * spot. Never resumes an old target across the screen. */
    private void roamCancelWalk() {
        if (!roamReady) return;
        if (roamState == ROAM_WALK) tellPageWalk(false);
        roamState = ROAM_PAUSE;
        roamStateEndMs = roamNow() + 700;
        roamHasTarget = false;
    }

    /** Shortest-path angular difference, degrees, in [-180, 180]. */
    private float angleDiffDeg(float deg) {
        float d = deg % 360f;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    private long roamPauseDurationMs() {
        return ROAM_PAUSE_MIN_MS + roamRandom.nextInt(
                (int) (ROAM_PAUSE_MAX_MS - ROAM_PAUSE_MIN_MS + 1));
    }

    /**
     * Pick the next destination and face it: a random direction and a
     * random distance 100–280 dp from where she stands, clamped into
     * the bounds (margin kept), so every walk lasts a few seconds
     * (100–280 dp at ~34 dp/s = 3–8 s) and she roams the whole area
     * instead of drifting toward the centre. Up to 12 tries to find
     * a direction that stays at least 60 dp long after clamping
     * (near a corner most outward directions clamp too short); if
     * none qualifies, the longest candidate is used, so she still
     * moves instead of standing still.
     */
    private void chooseNextDestination() {
        int[] b = boundsInRoot();
        float density = activity.getResources().getDisplayMetrics().density;
        float margin = ROAM_EDGE_MARGIN_DP * density;
        float minX = b[0] + margin;
        float maxX = Math.max(minX, b[2] - box.getWidth() - margin);
        float minY = b[1] + margin;
        float maxY = Math.max(minY, b[3] - box.getHeight() - margin);
        float minDist = ROAM_MIN_DIST_DP * density;
        float maxDist = ROAM_MAX_DIST_DP * density;
        float cx = box.getX();
        float cy = box.getY();
        float bestX = cx;
        float bestY = cy;
        float bestDist = -1f;
        float tx = cx;
        float ty = cy;
        for (int i = 0; i < 12; i++) {
            float angle = roamRandom.nextFloat() * 360f;
            float dist = minDist + roamRandom.nextFloat() * (maxDist - minDist);
            double rad = Math.toRadians(angle);
            float px = (float) (cx + Math.cos(rad) * dist);
            float py = (float) (cy + Math.sin(rad) * dist);
            px = clamp(px, minX, maxX);
            py = clamp(py, minY, maxY);
            float d = (float) Math.hypot(px - cx, py - cy);
            if (d > bestDist) {
                bestDist = d;
                bestX = px;
                bestY = py;
            }
            // A walk under 60 dp is a shuffle, not a walk — keep
            // looking, but past half the tries take the longest
            // candidate found so far rather than stalling.
            if (d >= 60f * density) {
                tx = px;
                ty = py;
                break;
            }
            if (i >= 6) {
                tx = bestX;
                ty = bestY;
                break;
            }
        }
        // The loop always breaks by i=6 with tx/ty set.
        roamTargetX = tx;
        roamTargetY = ty;
        roamHasTarget = true;
        // Screen heading to the destination: 0 = right, 90 = down
        // (screen Y grows downward), 180 = left, 270 = up.
        float phi = (float) Math.toDegrees(Math.atan2(
                roamTargetY - cy, roamTargetX - cx));
        float turn = angleDiffDeg(phi - roamHeadingDeg);
        roamHeadingDeg = phi;
        tellPageHeading(phi);
        if (Math.abs(turn) < ROAM_MIN_TURN_DEG) {
            // Already facing (almost) the right way: no turn state,
            // just stand a moment, then walk.
            roamState = ROAM_PAUSE;
            roamStateEndMs = roamNow() + roamPauseDurationMs();
        } else {
            // Turn in place: Java waits exactly the turn time (plus a
            // small margin), the page eases at the same rate.
            long turnMs = (long) (Math.abs(turn) / ROAM_TURN_RATE_DEG_S * 1000) + 150;
            roamState = ROAM_TURN;
            roamStateEndMs = roamNow() + turnMs;
        }
    }

    private void roamTick() {
        if (destroyed || !enabled || paused) return; // stopped; restarted on resume/enable
        long now = roamNow();
        float dtSec = Math.min(0.05f, Math.max(0f, (now - lastRoamTickMs) / 1000f));
        lastRoamTickMs = now;
        if (roamReady && !dragging) {
            switch (roamState) {
                case ROAM_WALK: {
                    // Step toward the destination at her step speed.
                    float dx = roamTargetX - box.getX();
                    float dy = roamTargetY - box.getY();
                    float dist = (float) Math.hypot(dx, dy);
                    float step = roamSpeedPxPerSec * dtSec;
                    if (dist <= Math.max(step, 2f)) {
                        // Arrived: stop exactly on the spot, stand.
                        box.setX(roamTargetX);
                        box.setY(roamTargetY);
                        tellPageWalk(false);
                        roamState = ROAM_SETTLE;
                        roamStateEndMs = now + ROAM_SETTLE_MS;
                        savePositionFraction();
                    } else if (dist > 0f) {
                        box.setX(box.getX() + dx / dist * step);
                        box.setY(box.getY() + dy / dist * step);
                    }
                    break;
                }
                case ROAM_SETTLE:
                    if (now >= roamStateEndMs) chooseNextDestination();
                    break;
                case ROAM_TURN:
                    if (now >= roamStateEndMs) {
                        roamState = ROAM_PAUSE;
                        roamStateEndMs = now + roamPauseDurationMs();
                    }
                    break;
                case ROAM_PAUSE:
                default:
                    if (now >= roamStateEndMs) {
                        if (!roamHasTarget) {
                            chooseNextDestination();
                        } else {
                            // Walk to the destination picked earlier.
                            tellPageWalk(true);
                            roamState = ROAM_WALK;
                        }
                    }
                    break;
            }
            // Safety net: if the bounds shrank under her (rotation),
            // clamp her inside and stop the walk instead of stranding
            // her outside the visible area.
            int[] b = boundsInRoot();
            float cx = clamp(box.getX(), b[0],
                    Math.max(b[0], b[2] - box.getWidth()));
            float cy = clamp(box.getY(), b[1],
                    Math.max(b[1], b[3] - box.getHeight()));
            if (cx != box.getX() || cy != box.getY()) {
                box.setX(cx);
                box.setY(cy);
                if (roamState == ROAM_WALK) roamCancelWalk();
            }
        }
        handler.postDelayed(roamRunnable, ROAM_TICK_MS);
    }

    // ---- Positioning helpers ----

    /** Bounds of the page area (below the top bar), in root coordinates. */
    private int[] boundsInRoot() {
        int[] rb = new int[2];
        int[] bb = new int[2];
        root.getLocationOnScreen(rb);
        boundsView.getLocationOnScreen(bb);
        int left = bb[0] - rb[0];
        int top = bb[1] - rb[1];
        return new int[]{left, top, left + boundsView.getWidth(), top + boundsView.getHeight()};
    }

    private void applySavedPosition() {
        if (destroyed) return;
        if (boundsView.getWidth() == 0 || box.getWidth() == 0) {
            // Layout not done yet — try again shortly.
            root.postDelayed(this::applySavedPosition, 100);
            return;
        }
        SharedPreferences p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        float fx = p.getFloat(KEY_X_FRAC, 0.72f);
        float fy = p.getFloat(KEY_Y_FRAC, 0.60f);
        int[] b = boundsInRoot();
        int maxX = Math.max(b[0], b[2] - box.getWidth());
        int maxY = Math.max(b[1], b[3] - box.getHeight());
        box.setX(b[0] + fx * Math.max(0, maxX - b[0]));
        box.setY(b[1] + fy * Math.max(0, maxY - b[1]));
        // v1.7.6: roaming resumes from this spot (the roam state
        // machine starts in PAUSE and picks a fresh destination).
    }

    private float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}

package com.sharx.invest;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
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
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * GOD'S EYE on the phone, without a PC. God's Eye View (Bilawal Sidhu, MIT; github.com/bilawalsidhu/gods-eye-view)
 * runs on this phone itself (app/godseye_phone.py starts its server with the Node.js the APK carries) and is shown
 * inside SHARX, in the GOD'S EYE tab: a WebView of its own placed over the tab's stage, as the desktop window does with
 * its browser view. It is a top-level page at http://127.0.0.1:4173, as in a browser, because God's Eye View refuses
 * to be framed by another page. ⛶ LAYAR PENUH shows it over the whole screen; CHROME ↗ opens the same address in
 * Chrome, for what Android's WebView does not offer (WebUSB, for an SDR receiver).
 *
 * <ul>
 * <li>{@code SharxGodsEye} bridge of the app page (godseye.js): show (over the stage, given as fractions of the page's
 * visible area), hide, reload, full, browser and state, for this phone's own server only (127.0.0.1 or localhost).
 * Touches outside the view reach the app page.</li>
 * <li>For the engine (Chaquopy): {@link #nativeLibraryDir()}, where the APK's programs are (libnode.so, libesbuild.so;
 * Android runs only programs that come inside the APK), and {@link #copyAsset}, npm and runtime.json from the app's
 * assets.</li>
 * <li>The page gets no bridge. Its microphone request (GEV MIC) is granted on this phone's own address once the app has
 * the microphone permission (asked for when missing, and granted as soon as the user allows it). JARVIS lends it the
 * microphone while it records (one recorder at a time) and records again afterwards. Location, camera and other device
 * requests are refused; links to other sites open in the browser; file inputs use the system picker; full-screen
 * elements (Street Level) fill the screen.</li>
 * <li>All of the app's WebViews share one renderer process. When it ends (God's Eye View's 3D globe can use up the
 * phone's memory), {@link #rendererGone} keeps the app open and loads its page again in a recreated activity; God's Eye
 * View then waits for ⟳ MUAT ULANG instead of ending the renderer again.</li>
 * </ul>
 * Every entry point catches its own failures: this view must never take the app down.
 */
public final class GodsEyeHooks {
    private static final String TAG = "SharxGodsEye";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final int FILE_REQUEST = 0x4745;  // "GE", next to the app's own file chooser (0x12)
    private static final int MIC_REQUEST = 0x4746;
    private static final long RETRY_MS = 2000, RETRY_FOR_MS = 120000;  // a server that is still starting
    private static final long MIC_UNUSED_MS = 10000;  // a microphone the page did not open after all goes back to JARVIS
    private static final Object RETRY = new Object(), MIC = new Object();  // tokens of posted callbacks
    private static final int NAVY = 0xFF001B33, BAR = 0xFF04223F, TEXT = 0xFFEDF3FB, ACCENT = 0xFF99FF00,
            DIM = 0xFF8FA6C3;

    private static WeakReference<Activity> activity = new WeakReference<>(null);
    private static WebView main;
    private static FrameLayout frame;  // over the app page and as large as it; not clickable, so touches pass outside
    private static LinearLayout box;   // the bar (full screen only), status line, progress and God's Eye View
    private static View bar;
    private static TextView statusView;
    private static ProgressBar progress;
    private static WebView view;
    private static View custom;  // a full-screen element of the page
    private static WebChromeClient.CustomViewCallback customDone;
    private static ValueCallback<Uri[]> files;
    private static PermissionRequest pendingMic;  // the page's microphone request while Android asks the user
    private static String origin;  // http://127.0.0.1:port of the server on screen
    private static long loadStarted;
    private static boolean full;
    private static double[] stage = {0, 0, 1, 1};  // the tab's stage: x, y, width, height of the page's visible area
    private static volatile String state = "";  // for the tab: "", loading, loaded, failed <why>, crashed
    private static boolean recreating;

    private GodsEyeHooks() {
    }

    // ------------------------------------------------------------------ entry points from MainActivity

    /** Called once the app WebView exists (MainActivity.openWeb), before its first page loads. */
    public static void install(Activity a, WebView web) {
        try {
            activity = new WeakReference<>(a);
            main = web;
            recreating = false;
            web.addJavascriptInterface(new Bridge(), "SharxGodsEye");
        } catch (Throwable t) {
            Log.w(TAG, "install", t);
        }
    }

    /** Back key: a full-screen element of the page, then full screen, end first. True when it did. */
    public static boolean back(Activity a) {
        try {
            if (!shown()) return false;
            if (custom != null && customDone != null) {
                customDone.onCustomViewHidden();
                return true;
            }
            if (full) {
                setFull(false);
                return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "back", t);
        }
        return false;
    }

    /** MainActivity.onResume: God's Eye View's page resumes with the app when it is on screen. */
    public static void resumed() {
        try {
            if (view != null && shown()) view.onResume();
        } catch (Throwable t) {
            Log.w(TAG, "resumed", t);
        }
    }

    /** MainActivity.onPause: God's Eye View's page pauses with the app (Chrome may show the same server meanwhile). */
    public static void paused() {
        try {
            if (view != null) view.onPause();
        } catch (Throwable t) {
            Log.w(TAG, "paused", t);
        }
    }

    /** MainActivity.onActivityResult: the system file picker answered a request of the page. True when it was ours. */
    public static boolean activityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != FILE_REQUEST) return false;
        try {
            ValueCallback<Uri[]> done = files;
            files = null;
            if (done != null) done.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
        } catch (Throwable t) {
            Log.w(TAG, "file result", t);
        }
        return true;
    }

    /** MainActivity.onRequestPermissionsResult: the user's answer to the microphone permission asked for GEV MIC. */
    public static void permissionResult(int requestCode, int[] results) {
        if (requestCode != MIC_REQUEST) return;
        try {
            PermissionRequest request = pendingMic;
            pendingMic = null;
            Activity a = activity.get();
            if (request == null) return;
            if (a != null && results != null && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                setStatus("");
                grantMic(a, request);
            } else {
                request.deny();
                setStatus("Tanpa izin mikrofon, GEV MIC tidak bisa dipakai. Izinkan di Pengaturan Android › Aplikasi › "
                        + "SHARX › Izin › Mikrofon, lalu tekan GEV MIC lagi.");
            }
        } catch (Throwable t) {
            Log.w(TAG, "microphone permission", t);
        }
    }

    public static void destroy() {
        try {
            UI.removeCallbacksAndMessages(null);
            destroyView();
            if (main != null) main.removeJavascriptInterface("SharxGodsEye");
        } catch (Throwable ignored) {
        }
        frame = null;
        box = null;
        bar = null;
        statusView = null;
        progress = null;
        full = false;
        main = null;
    }

    /**
     * A WebView of the app lost its renderer. MainActivity's, the reader's and God's Eye View's clients all call this:
     * they share one renderer process and lose it together, and Android ends the whole app unless each of them answers
     * true. God's Eye View's view goes and waits for ⟳ MUAT ULANG (its 3D globe has likely used up the memory and would
     * end the renderer again); the activity is recreated once, with fresh WebViews, so the app page loads again. The
     * engine and the servers keep running in the meantime.
     */
    public static boolean rendererGone(WebView v, RenderProcessGoneDetail detail) {
        try {
            boolean ours = v != null && v == view;
            Log.w(TAG, "WebView renderer " + (detail != null && detail.didCrash() ? "crashed" : "was ended by Android")
                    + (ours ? " (God's Eye View)" : v == main ? " (app page)" : ""));
            if (view != null) {
                destroyView();
                state = "crashed";
            }
            final Activity a = activity.get();
            if (!ours && !recreating && a != null && !a.isFinishing() && !a.isDestroyed()) {
                recreating = true;
                UI.post(new Runnable() {
                    public void run() {
                        if (!a.isFinishing() && !a.isDestroyed()) a.recreate();
                    }
                });
            }
        } catch (Throwable t) {
            Log.w(TAG, "renderer gone", t);
        }
        return true;
    }

    // ------------------------------------------------------------------ for the engine (Chaquopy)

    private static Context context() {
        Activity a = activity.get();
        if (a == null) a = ReaderHooks.currentActivity();
        return a == null ? null : a.getApplicationContext();
    }

    /** Where Android put the APK's native libraries, among them the programs libnode.so and libesbuild.so. */
    public static String nativeLibraryDir() {
        Context c = context();
        return c == null ? null : c.getApplicationInfo().nativeLibraryDir;
    }

    /** Copies an asset of the APK (godseye/npm.zip, godseye/runtime.json) to a file of the app. */
    public static boolean copyAsset(String name, String target) {
        Context c = context();
        if (c == null || name == null || !name.startsWith("godseye/") || name.contains("..")) return false;
        File out = new File(target);
        File part = new File(target + ".part");
        try {
            File dir = out.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
            InputStream in = c.getAssets().open(name);
            try {
                OutputStream os = new FileOutputStream(part);
                try {
                    byte[] buffer = new byte[65536];
                    int n;
                    while ((n = in.read(buffer)) > 0) os.write(buffer, 0, n);
                } finally {
                    os.close();
                }
            } finally {
                in.close();
            }
            return part.renameTo(out);
        } catch (Throwable t) {
            Log.w(TAG, "asset " + name, t);
            part.delete();
            return false;
        }
    }

    // ------------------------------------------------------------------ bridge of the app page

    public static final class Bridge {
        @JavascriptInterface
        public boolean available() {
            return true;
        }

        /** Shows God's Eye View of this phone's server over the tab's stage: x, y, width and height of the stage as
         *  fractions of the app page's visible area. */
        @JavascriptInterface
        public void show(final String url, final double x, final double y, final double w, final double h) {
            UI.post(new Runnable() {
                public void run() {
                    showView(url, x, y, w, h);
                }
            });
        }

        /** The tab is not on screen, or something of SHARX lies over the stage: hidden, not unloaded. */
        @JavascriptInterface
        public void hide() {
            UI.post(new Runnable() {
                public void run() {
                    hideView();
                }
            });
        }

        @JavascriptInterface
        public void reload() {
            UI.post(new Runnable() {
                public void run() {
                    reloadView();
                }
            });
        }

        @JavascriptInterface
        public void full(final boolean on) {
            UI.post(new Runnable() {
                public void run() {
                    setFull(on);
                }
            });
        }

        @JavascriptInterface
        public void browser(final String url) {
            UI.post(new Runnable() {
                public void run() {
                    String o = localOrigin(url);
                    if (o != null) outside(Uri.parse(o + "/"));
                }
            });
        }

        /** What the view does: "", loading, loaded, failed &lt;why&gt;, or crashed (waits for reload). */
        @JavascriptInterface
        public String state() {
            return state;
        }
    }

    // ------------------------------------------------------------------ the view

    /** "http://127.0.0.1:4173/" → its origin, for this phone's own server only; otherwise null. */
    static String localOrigin(String url) {
        try {
            if (url == null) return null;
            Uri u = Uri.parse(url.trim());
            if (!"http".equals(lower(u.getScheme()))) return null;
            String host = lower(u.getHost());
            int port = u.getPort();
            String path = u.getEncodedPath();
            if (!("127.0.0.1".equals(host) || "localhost".equals(host)) || port < 1 || port > 65535
                    || u.getEncodedQuery() != null || u.getEncodedFragment() != null || u.getUserInfo() != null
                    || !(path == null || path.isEmpty() || "/".equals(path))) {
                return null;
            }
            return "http://" + host + ":" + port;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean shown() {
        return box != null && box.getVisibility() == View.VISIBLE;
    }

    private static void showView(String url, double x, double y, double w, double h) {
        try {
            Activity a = activity.get();
            String o = localOrigin(url);
            if (a == null || a.isFinishing() || o == null || main == null || "crashed".equals(state)) return;
            // pinch zoom (up to 5×) makes the stage larger than the visible area; NaN and absurd values are refused
            if (!(w > 0 && w <= 20 && h > 0 && h <= 20 && x >= -20 && x <= 20 && y >= -20 && y <= 20)) return;
            ensureFrame(a);
            boolean fresh = view == null || !o.equals(origin);
            if (fresh) load(a, o);
            stage = new double[]{x, y, w, h};
            layout();
            if (!shown()) {
                box.setVisibility(View.VISIBLE);
                view.onResume();
                if (!fresh && state.startsWith("failed")) reloadView();  // the server may answer by now
            }
        } catch (Throwable t) {
            Log.w(TAG, "show", t);
        }
    }

    /** Hidden, not unloaded: shown again, it is the same page (tracked targets, layers, a voice conversation). */
    private static void hideView() {
        try {
            if (!shown()) return;
            if (custom != null && customDone != null) customDone.onCustomViewHidden();
            setFull(false);
            box.setVisibility(View.GONE);
            if (view != null) view.onPause();
        } catch (Throwable t) {
            Log.w(TAG, "hide", t);
        }
    }

    private static void reloadView() {
        try {
            if ("crashed".equals(state)) state = "";  // the tab shows it again, loaded afresh
            if (view == null) return;
            UI.removeCallbacksAndMessages(RETRY);
            loadStarted = SystemClock.uptimeMillis();
            state = "loading";
            view.reload();
        } catch (Throwable t) {
            Log.w(TAG, "reload", t);
        }
    }

    private static void setFull(boolean on) {
        try {
            if (box == null) return;
            on = on && shown();
            if (on == full) return;
            full = on;
            bar.setVisibility(on ? View.VISIBLE : View.GONE);
            if (on) frame.bringToFront();
            layout();
        } catch (Throwable t) {
            Log.w(TAG, "full", t);
        }
    }

    /** Places God's Eye View over the stage (the stage's fractions of the app page's visible area, in the app page's
     *  pixels), or over the whole screen. */
    private static void layout() {
        if (box == null || frame == null || main == null) return;
        FrameLayout.LayoutParams lp;
        if (full) {
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        } else {
            int mw = main.getWidth(), mh = main.getHeight();
            if (mw <= 0 || mh <= 0) return;
            int[] m = new int[2];
            int[] f = new int[2];
            main.getLocationInWindow(m);
            frame.getLocationInWindow(f);
            int left = (int) Math.round(stage[0] * mw), top = (int) Math.round(stage[1] * mh);
            int right = (int) Math.round((stage[0] + stage[2]) * mw), bottom = (int) Math.round((stage[1] + stage[3]) * mh);
            lp = new FrameLayout.LayoutParams(Math.max(1, right - left), Math.max(1, bottom - top), Gravity.TOP | Gravity.START);
            lp.leftMargin = m[0] - f[0] + left;
            lp.topMargin = m[1] - f[1] + top;
        }
        ViewGroup.LayoutParams now = box.getLayoutParams();
        if (now instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) now;
            if (p.width == lp.width && p.height == lp.height && p.leftMargin == lp.leftMargin && p.topMargin == lp.topMargin
                    && p.gravity == lp.gravity) {
                return;
            }
        }
        box.setLayoutParams(lp);
    }

    private static void ensureFrame(Activity a) {
        if (frame != null) return;
        float dp = a.getResources().getDisplayMetrics().density;
        int pad = (int) (6 * dp);
        frame = new FrameLayout(a);
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.BLACK);
        box.setClickable(true);  // touches on God's Eye View's area stay there

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(pad, pad / 3, pad, pad / 3);
        row.setBackgroundColor(BAR);
        Button back = button(a, "⤡ KEMBALI KE TAB", ACCENT);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                setFull(false);
            }
        });
        TextView title = new TextView(a);
        title.setTextColor(TEXT);
        title.setTextSize(13);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(pad * 2, 0, pad * 2, 0);
        title.setText("GOD'S EYE VIEW · DI HP INI");
        Button reload = button(a, "⟳ MUAT ULANG", ACCENT);
        reload.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                reloadView();
            }
        });
        Button browser = button(a, "CHROME ↗", DIM);
        browser.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (origin != null) outside(Uri.parse(origin + "/"));
            }
        });
        row.addView(back);
        row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(reload);
        row.addView(browser);
        row.setVisibility(View.GONE);
        bar = row;

        statusView = new TextView(a);
        statusView.setTextColor(ACCENT);
        statusView.setTextSize(11);
        statusView.setPadding(pad * 2, pad / 3, pad * 2, pad / 3);
        statusView.setBackgroundColor(NAVY);
        statusView.setVisibility(View.GONE);
        progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);

        box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(statusView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (2 * dp)));
        box.setVisibility(View.GONE);
        frame.addView(box, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.START));
        a.addContentView(frame, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // the app page changes size (the keyboard, a rotation) without the stage's fractions changing
        main.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol || b - t != ob - ot || l != ol || t != ot) {
                    UI.post(new Runnable() {
                        public void run() {
                            if (shown()) layout();
                        }
                    });
                }
            }
        });
    }

    private static void load(Activity a, String o) {
        destroyView();  // a server on another port: the old page goes
        view = new WebView(a);
        configure(view);
        box.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        origin = o;
        loadStarted = SystemClock.uptimeMillis();
        state = "loading";
        setStatus("Memuat God's Eye View dari server di HP ini …");
        view.loadUrl(o + "/");
    }

    /** God's Eye View's page goes (another server, the renderer ended, the app closes); its recording ends with it. */
    private static void destroyView() {
        UI.removeCallbacksAndMessages(RETRY);
        if (pendingMic != null) {
            try {
                pendingMic.deny();
            } catch (Throwable ignored) {
            }
            pendingMic = null;
        }
        if (files != null) {
            try {
                files.onReceiveValue(null);
            } catch (Throwable ignored) {
            }
            files = null;
        }
        if (custom != null) {
            if (frame != null) frame.removeView(custom);
            custom = null;
            customDone = null;
        }
        if (view != null) {
            WebView v = view;
            view = null;
            origin = null;
            try {
                if (box != null) box.removeView(v);
                v.destroy();
            } catch (Throwable t) {
                Log.w(TAG, "destroy view", t);
            }
        }
        if (full) {
            full = false;
            if (bar != null) bar.setVisibility(View.GONE);
        }
        if (box != null) box.setVisibility(View.GONE);
        setStatus("");
        if (!"crashed".equals(state)) state = "";
        giveBackMic();
    }

    private static Button button(Activity a, String label, int color) {
        Button b = new Button(a);
        b.setText(label);
        b.setTextColor(color);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(18, 4, 18, 4);
        return b;
    }

    private static void setStatus(String text) {
        if (statusView == null) return;
        statusView.setText(text == null ? "" : text);
        statusView.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
    }

    private static boolean sameOrigin(Uri u) {
        if (origin == null || u == null || !"http".equals(lower(u.getScheme()))) return false;
        int port = u.getPort() == -1 ? 80 : u.getPort();
        return ("http://" + lower(u.getHost()) + ":" + port).equals(origin);
    }

    private static void outside(Uri u) {
        Activity a = activity.get();
        if (a == null) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException ignored) {
        }
    }

    private static void configure(final WebView w) {
        WebSettings st = w.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setDatabaseEnabled(true);
        st.setUseWideViewPort(true);
        st.setLoadWithOverviewMode(true);
        st.setSupportZoom(false);  // the globe takes pinch and drag itself
        st.setSupportMultipleWindows(false);
        st.setJavaScriptCanOpenWindowsAutomatically(false);
        st.setMediaPlaybackRequiresUserGesture(false);  // as in Chrome: its muted live streams start by themselves
        st.setAllowFileAccess(false);
        st.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptCookie(true);
        w.setBackgroundColor(Color.BLACK);
        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (!request.isForMainFrame() || sameOrigin(u)) return false;  // frames of the page and its own pages stay
                String scheme = lower(u.getScheme());
                if ("http".equals(scheme) || "https".equals(scheme)) outside(u);  // sources, attributions, stories
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap favicon) {
                if (v != view) return;
                state = "loading";
                setStatus("Memuat God's Eye View dari server di HP ini …");
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (v != view) return;
                if ("loading".equals(state)) state = "loaded";
                if (statusView != null && statusView.getText().toString().startsWith("Memuat")) setStatus("");
            }

            @Override
            public void onReceivedError(final WebView v, WebResourceRequest request, WebResourceError error) {
                if (v != view || !request.isForMainFrame()) return;
                if (SystemClock.uptimeMillis() - loadStarted < RETRY_FOR_MS) {
                    setStatus("Server God's Eye View di HP ini belum siap (" + error.getDescription() + "); mencoba lagi …");
                    UI.postAtTime(new Runnable() {
                        public void run() {
                            if (v == view && shown()) v.reload();
                        }
                    }, RETRY, SystemClock.uptimeMillis() + RETRY_MS);
                    return;
                }
                state = "failed " + error.getDescription();
                setStatus("Server God's Eye View di HP ini tidak menjawab (" + error.getDescription() + "). Cek tab GOD'S "
                        + "EYE (JALANKAN), lalu tekan ⟳ MUAT ULANG.");
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                return rendererGone(v, detail);
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                if (progress == null || v != view) return;
                progress.setProgress(p);
                progress.setVisibility(p < 100 ? View.VISIBLE : View.INVISIBLE);
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                Activity a = activity.get();
                boolean mic = Arrays.asList(request.getResources()).contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE);
                if (!mic || !sameOrigin(request.getOrigin()) || a == null || w != view) {
                    request.deny();  // only the phone's own God's Eye View, and only its microphone
                    return;
                }
                if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    grantMic(a, request);
                    return;
                }
                if (pendingMic != null) pendingMic.deny();
                pendingMic = request;  // granted once the user allows it (permissionResult)
                setStatus("Izinkan mikrofon untuk SHARX agar GEV MIC bisa dipakai.");
                a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_REQUEST);
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (request == pendingMic) pendingMic = null;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String o, GeolocationPermissions.Callback callback) {
                callback.invoke(o, false, false);  // the app has no location permission; Chrome asks for its own
            }

            @Override
            public void onShowCustomView(View v, CustomViewCallback done) {
                if (frame == null) {
                    done.onCustomViewHidden();
                    return;
                }
                if (custom != null && customDone != null) customDone.onCustomViewHidden();
                custom = v;
                customDone = done;
                frame.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                frame.bringToFront();
            }

            @Override
            public void onHideCustomView() {
                if (frame != null && custom != null) frame.removeView(custom);
                custom = null;
                customDone = null;
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
                Activity a = activity.get();
                if (a == null) return false;
                if (files != null) files.onReceiveValue(null);
                files = callback;
                try {
                    a.startActivityForResult(params.createIntent(), FILE_REQUEST);
                    return true;
                } catch (ActivityNotFoundException e) {
                    files = null;
                    return false;
                }
            }
        });
        w.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long length) {
                Uri u = Uri.parse(url);
                String scheme = lower(u.getScheme());
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    outside(u);
                } else {
                    setStatus("File buatan God's Eye View (ekspor adegan) disimpan lewat CHROME ↗: WebView aplikasi tidak bisa "
                            + "menyimpan file blob.");
                }
            }
        });
    }

    // ------------------------------------------------------------------ the microphone: one recorder at a time

    private static boolean micLent;  // JARVIS's microphone is lent to the page
    private static final Set<Integer> others = new HashSet<>();  // recordings already running then (other apps)
    private static final Set<Integer> pageRecordings = new HashSet<>();  // the page's own, once seen
    private static AudioManager audio;
    private static AudioManager.AudioRecordingCallback watch;

    private static void grantMic(Activity a, PermissionRequest request) {
        lendMic(a);
        request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
    }

    /** Before the page opens the microphone, JARVIS stops recording. It gets the microphone back once the page's own
     *  recording has ended (GEV MIC off), or when the page did not open it after all. Recordings are told apart by
     *  their audio session: Android shows an app the sessions of every app's recordings, but not whose they are. */
    private static void lendMic(Activity a) {
        if (!micLent) {
            micLent = true;
            JarvisHooks.lend(true);
            notifyPage(true);
            others.clear();
            pageRecordings.clear();
            audio = (AudioManager) a.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (audio != null) {
                for (AudioRecordingConfiguration c : audio.getActiveRecordingConfigurations()) {
                    others.add(c.getClientAudioSessionId());
                }
                watch = new AudioManager.AudioRecordingCallback() {
                    @Override
                    public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                        recordingsChanged(configs);
                    }
                };
                audio.registerAudioRecordingCallback(watch, UI);
            }
        }
        UI.removeCallbacksAndMessages(MIC);
        UI.postAtTime(new Runnable() {
            public void run() {
                if (pageRecordings.isEmpty()) giveBackMic();
            }
        }, MIC, SystemClock.uptimeMillis() + MIC_UNUSED_MS);
    }

    private static void recordingsChanged(List<AudioRecordingConfiguration> configs) {
        try {
            if (!micLent) return;
            Set<Integer> now = new HashSet<>();
            for (AudioRecordingConfiguration c : configs) now.add(c.getClientAudioSessionId());
            int jarvis = JarvisHooks.recordingSession();
            for (Integer id : now) {
                if (!others.contains(id) && id != jarvis) pageRecordings.add(id);
            }
            if (pageRecordings.isEmpty()) return;  // not recording yet
            for (Integer id : pageRecordings) {
                if (now.contains(id)) return;  // still recording
            }
            giveBackMic();  // its recording ended: GEV MIC is off
        } catch (Throwable t) {
            Log.w(TAG, "recordings", t);
        }
    }

    private static void giveBackMic() {
        UI.removeCallbacksAndMessages(MIC);
        if (watch != null && audio != null) {
            try {
                audio.unregisterAudioRecordingCallback(watch);
            } catch (Throwable ignored) {
            }
        }
        watch = null;
        if (!micLent) return;
        micLent = false;
        others.clear();
        pageRecordings.clear();
        try {
            JarvisHooks.lend(false);
        } catch (Throwable t) {
            Log.w(TAG, "microphone back to JARVIS", t);
        }
        notifyPage(false);
    }

    /** Tells the app page (jarvis-phone.js) that JARVIS's microphone is lent to GEV MIC, or back. */
    private static void notifyPage(boolean lent) {
        try {
            if (main != null) {
                main.evaluateJavascript("window.dispatchEvent(new CustomEvent('sharx-mic-lent',{detail:" + lent + "}))", null);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}

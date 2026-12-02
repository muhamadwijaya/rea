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
import java.util.Locale;

/**
 * GOD'S EYE on the phone, without a PC. God's Eye View (Bilawal Sidhu, MIT; github.com/bilawalsidhu/gods-eye-view)
 * runs on this phone itself (app/godseye_phone.py starts its server with the Node.js the APK carries) and is shown here
 * full screen, in a WebView of its own: a top-level page at http://127.0.0.1:4173, as in a browser, because God's Eye
 * View refuses to be framed by another page. CHROME ↗ opens the same address in Chrome, for what Android's WebView
 * does not offer (WebUSB, for an SDR receiver).
 *
 * <ul>
 * <li>{@code SharxGodsEye} bridge of the app page (godseye.js): open, close and browser, for this phone's own server
 * only (127.0.0.1 or localhost).</li>
 * <li>For the engine (Chaquopy): {@link #nativeLibraryDir()}, where the APK's programs are (libnode.so, libesbuild.so;
 * Android runs only programs that come inside the APK), and {@link #copyAsset}, npm and runtime.json from the app's
 * assets.</li>
 * <li>The page gets no bridge. Its microphone request (GEV MIC) is granted on this phone's own address once the app has
 * the microphone permission (asked for when missing); location, camera and other device requests are refused; links to
 * other sites open in the browser; file inputs use the system picker; full-screen elements (Street Level) fill the
 * screen.</li>
 * <li>While God's Eye View is on screen the SHARX page is paused (hidden), so JARVIS's microphone pauses and God's Eye
 * View has the microphone to itself.</li>
 * </ul>
 * Every entry point catches its own failures: this view must never take the app down.
 */
public final class GodsEyeHooks {
    private static final String TAG = "SharxGodsEye";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final int FILE_REQUEST = 0x4745;  // "GE", next to the app's own file chooser (0x12)
    private static final int MIC_REQUEST = 0x4746;
    private static final long RETRY_MS = 2000, RETRY_FOR_MS = 120000;  // a server that is still starting
    private static final int NAVY = 0xFF001B33, BAR = 0xFF04223F, TEXT = 0xFFEDF3FB, ACCENT = 0xFF99FF00,
            RED = 0xFFFF4D6A, DIM = 0xFF8FA6C3;

    private static WeakReference<Activity> activity = new WeakReference<>(null);
    private static WebView main;
    private static FrameLayout overlay;
    private static LinearLayout column;
    private static TextView titleView;
    private static TextView statusView;
    private static ProgressBar progress;
    private static WebView view;
    private static View custom;  // a full-screen element of the page
    private static WebChromeClient.CustomViewCallback customDone;
    private static ValueCallback<Uri[]> files;
    private static String origin;  // http://127.0.0.1:port of the server on screen
    private static long openedAt;

    private GodsEyeHooks() {
    }

    // ------------------------------------------------------------------ entry points from MainActivity

    /** Called once the app WebView exists (MainActivity.openWeb), before its first page loads. */
    public static void install(Activity a, WebView web) {
        try {
            activity = new WeakReference<>(a);
            main = web;
            web.addJavascriptInterface(new Bridge(), "SharxGodsEye");
        } catch (Throwable t) {
            Log.w(TAG, "install", t);
        }
    }

    /** Back key: a full-screen element leaves full screen, otherwise God's Eye View closes. True when it was open. */
    public static boolean back(Activity a) {
        try {
            if (!visible()) return false;
            if (custom != null && customDone != null) {
                customDone.onCustomViewHidden();
                return true;
            }
            closeView();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "back", t);
            return false;
        }
    }

    /** MainActivity.onResume: the app page resumed itself; it stays paused while God's Eye View is on screen. */
    public static void resumed() {
        try {
            if (!visible()) return;
            if (main != null) main.onPause();
            if (view != null) view.onResume();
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

    public static void destroy() {
        try {
            UI.removeCallbacksAndMessages(null);
            if (files != null) files.onReceiveValue(null);
            if (view != null) view.destroy();
            if (main != null) main.removeJavascriptInterface("SharxGodsEye");
        } catch (Throwable ignored) {
        }
        files = null;
        view = null;
        custom = null;
        customDone = null;
        overlay = null;
        column = null;
        titleView = null;
        statusView = null;
        progress = null;
        origin = null;
        main = null;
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

        @JavascriptInterface
        public void open(final String url) {
            UI.post(new Runnable() {
                public void run() {
                    openView(url);
                }
            });
        }

        @JavascriptInterface
        public void close() {
            UI.post(new Runnable() {
                public void run() {
                    closeView();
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

    private static boolean visible() {
        return overlay != null && overlay.getVisibility() == View.VISIBLE;
    }

    private static void openView(String url) {
        try {
            Activity a = activity.get();
            String o = localOrigin(url);
            if (a == null || a.isFinishing() || o == null) return;
            ensureOverlay(a);
            openedAt = SystemClock.uptimeMillis();
            if (view == null || !o.equals(origin)) {
                if (view != null) {
                    column.removeView(view);
                    view.destroy();
                }
                view = new WebView(a);
                configure(view);
                column.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                origin = o;
                setStatus("Memuat God's Eye View dari server di HP ini …");
                view.loadUrl(o + "/");
            } else {
                view.onResume();
            }
            overlay.setVisibility(View.VISIBLE);
            overlay.bringToFront();
            if (main != null) main.onPause();  // the SHARX page is hidden: JARVIS's microphone pauses
        } catch (Throwable t) {
            Log.w(TAG, "open", t);
        }
    }

    /** Hidden, not destroyed: opening it again shows the same page (tracked targets, layers) without loading again. */
    private static void closeView() {
        if (overlay == null) return;
        if (custom != null && customDone != null) customDone.onCustomViewHidden();
        UI.removeCallbacksAndMessages(null);
        if (view != null) view.onPause();
        overlay.setVisibility(View.GONE);
        if (main != null) main.onResume();
    }

    private static void ensureOverlay(Activity a) {
        if (overlay != null) return;
        float dp = a.getResources().getDisplayMetrics().density;
        int pad = (int) (6 * dp);
        overlay = new FrameLayout(a);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setClickable(true);  // touches never reach the app below
        column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(pad, pad / 3, pad, pad / 3);
        bar.setBackgroundColor(BAR);
        Button close = button(a, "✕ TUTUP", RED);
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                closeView();
            }
        });
        titleView = new TextView(a);
        titleView.setTextColor(TEXT);
        titleView.setTextSize(13);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setPadding(pad * 2, 0, pad * 2, 0);
        titleView.setText("GOD'S EYE VIEW · DI HP INI");
        Button reload = button(a, "⟳ MUAT ULANG", ACCENT);
        reload.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (view != null) {
                    openedAt = SystemClock.uptimeMillis();
                    view.reload();
                }
            }
        });
        Button browser = button(a, "CHROME ↗", DIM);
        browser.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (origin != null) outside(Uri.parse(origin + "/"));
            }
        });
        bar.addView(close);
        bar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(reload);
        bar.addView(browser);

        statusView = new TextView(a);
        statusView.setTextColor(ACCENT);
        statusView.setTextSize(11);
        statusView.setPadding(pad * 2, pad / 3, pad * 2, pad / 3);
        statusView.setBackgroundColor(NAVY);
        progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);

        column.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(statusView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (2 * dp)));
        overlay.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setVisibility(View.GONE);
        a.addContentView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
                if (v == view) setStatus("Memuat God's Eye View dari server di HP ini …");
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (v == view && statusView != null && statusView.getText().toString().startsWith("Memuat")) setStatus("");
            }

            @Override
            public void onReceivedError(final WebView v, WebResourceRequest request, WebResourceError error) {
                if (v != view || !request.isForMainFrame()) return;
                if (SystemClock.uptimeMillis() - openedAt < RETRY_FOR_MS) {
                    setStatus("Server God's Eye View di HP ini belum siap (" + error.getDescription() + "); mencoba lagi …");
                    UI.postDelayed(new Runnable() {
                        public void run() {
                            if (v == view && visible()) v.reload();
                        }
                    }, RETRY_MS);
                    return;
                }
                setStatus("Server God's Eye View di HP ini tidak menjawab (" + error.getDescription() + "). Tutup, cek tab "
                        + "GOD'S EYE (JALANKAN), lalu tekan ⟳ MUAT ULANG.");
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
                if (!mic || !sameOrigin(request.getOrigin()) || a == null) {
                    request.deny();  // only the phone's own God's Eye View, and only its microphone
                    return;
                }
                if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                } else {
                    request.deny();
                    a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_REQUEST);
                    setStatus("Izinkan mikrofon untuk SHARX, lalu tekan GEV MIC lagi.");
                }
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String o, GeolocationPermissions.Callback callback) {
                callback.invoke(o, false, false);  // the app has no location permission; Chrome asks for its own
            }

            @Override
            public void onShowCustomView(View v, CustomViewCallback done) {
                if (overlay == null) {
                    done.onCustomViewHidden();
                    return;
                }
                if (custom != null && customDone != null) customDone.onCustomViewHidden();
                custom = v;
                customDone = done;
                overlay.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }

            @Override
            public void onHideCustomView() {
                if (overlay != null && custom != null) overlay.removeView(custom);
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

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}

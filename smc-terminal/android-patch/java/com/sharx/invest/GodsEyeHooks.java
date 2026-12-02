package com.sharx.invest;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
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

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * GOD'S EYE on the phone. God's Eye View (Bilawal Sidhu, MIT; github.com/bilawalsidhu/gods-eye-view) needs Node.js,
 * which this app does not have, so it runs on the PC (the GOD'S EYE tab of SHARX desktop, shared on the local
 * network) and the phone shows that PC's God's Eye View here, full screen, in a WebView of its own: a top-level page,
 * as in a browser, because God's Eye View refuses to be framed by another page.
 *
 * <ul>
 * <li>The app page opens it through the {@code SharxGodsEye} bridge (godseye.js), with an address of the local network
 * only (home network, a private VPN such as Tailscale, link-local).</li>
 * <li>The page gets no bridge of its own; links to other sites open in the browser; its file pickers (scene files,
 * chat attachments) use the system picker; its full-screen views (Street Level) fill the screen.</li>
 * <li>Over plain HTTP on the local network, WebView, like any browser, offers no microphone, location or USB to the
 * page: GEV MIC voice, "near me" and SDR are used on the PC; CHAT (typed) works here.</li>
 * </ul>
 * Every entry point catches its own failures: this view must never take the app down.
 */
public final class GodsEyeHooks {
    private static final String TAG = "SharxGodsEye";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final int FILE_REQUEST = 0x4745;  // "GE", next to the app's own file chooser (0x12)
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
    private static String origin;  // http://host:port of the PC's God's Eye View on screen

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
            if (overlay == null || overlay.getVisibility() != View.VISIBLE) return false;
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
    }

    // ------------------------------------------------------------------ the view

    /** "http://192.168.1.5:4173/" → its origin, for an address of the local network only; otherwise null. */
    static String localOrigin(String url) {
        try {
            if (url == null) return null;
            Uri u = Uri.parse(url.trim());
            if (!"http".equals(lower(u.getScheme()))) return null;
            String host = u.getHost();
            int port = u.getPort() == -1 ? 80 : u.getPort();
            String path = u.getEncodedPath();
            if (host == null || port < 1 || port > 65535 || u.getEncodedQuery() != null || u.getEncodedFragment() != null
                    || u.getUserInfo() != null || !(path == null || path.isEmpty() || "/".equals(path))) {
                return null;
            }
            String[] parts = host.split("\\.");
            if (parts.length != 4) return null;
            int[] b = new int[4];
            for (int i = 0; i < 4; i++) {
                if (parts[i].isEmpty() || parts[i].length() > 3) return null;
                for (int k = 0; k < parts[i].length(); k++) {
                    if (!Character.isDigit(parts[i].charAt(k))) return null;
                }
                b[i] = Integer.parseInt(parts[i]);
                if (b[i] > 255) return null;
            }
            boolean local = b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168)
                    || (b[0] == 100 && b[1] >= 64 && b[1] <= 127) || (b[0] == 169 && b[1] == 254);
            return local ? "http://" + b[0] + "." + b[1] + "." + b[2] + "." + b[3] + ":" + port : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void openView(String url) {
        try {
            Activity a = activity.get();
            String o = localOrigin(url);
            if (a == null || a.isFinishing() || o == null) return;
            ensureOverlay(a);
            if (view == null || !o.equals(origin)) {
                if (view != null) {
                    column.removeView(view);
                    view.destroy();
                }
                view = new WebView(a);
                configure(view);
                column.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                origin = o;
                titleView.setText("GOD'S EYE VIEW · PC " + o.substring("http://".length()));
                setStatus("Menghubungi God's Eye View di PC " + o.substring("http://".length()) + " …");
                view.loadUrl(o + "/");
            } else {
                view.onResume();
            }
            overlay.setVisibility(View.VISIBLE);
            overlay.bringToFront();
        } catch (Throwable t) {
            Log.w(TAG, "open", t);
        }
    }

    /** Hidden, not destroyed: opening it again shows the same page (tracked targets, layers) without loading again. */
    private static void closeView() {
        if (overlay == null) return;
        if (custom != null && customDone != null) customDone.onCustomViewHidden();
        if (view != null) view.onPause();
        overlay.setVisibility(View.GONE);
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
        Button reload = button(a, "⟳ MUAT ULANG", ACCENT);
        reload.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (view != null) view.reload();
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
        if (origin == null || u == null) return false;
        int port = u.getPort() == -1 ? ("https".equals(lower(u.getScheme())) ? 443 : 80) : u.getPort();
        return ("http://" + u.getHost() + ":" + port).equals(origin) && "http".equals(lower(u.getScheme()));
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
        st.setMediaPlaybackRequiresUserGesture(true);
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
                if (v == view) setStatus("Memuat God's Eye View dari PC …");
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (v == view && statusView != null && statusView.getText().toString().startsWith("Memuat")) setStatus("");
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest request, WebResourceError error) {
                if (v != view || !request.isForMainFrame()) return;
                setStatus("PC tidak menjawab (" + error.getDescription() + "). Pastikan God's Eye View berjalan di PC dengan BAGIKAN KE HP "
                        + "aktif dan HP di Wi-Fi yang sama, lalu tekan ⟳ MUAT ULANG.");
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
                request.deny();  // a page from the local network over plain HTTP gets no camera or microphone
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
                    setStatus("File buatan God's Eye View (ekspor adegan) disimpan dari PC: WebView HP tidak bisa menyimpan file blob.");
                }
            }
        });
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}

/*
 * ZDownloader PRO — Crafted by Basit
 * © Basit. All rights reserved.
 */
package com.basit.zdownloader;

import android.Manifest;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import android.content.ContentValues;
import android.provider.MediaStore;
import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import kotlin.Unit;
import kotlin.jvm.functions.Function3;
import okhttp3.OkHttpClient;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.VideoStream;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {

    private FrameLayout rootFrameLayout;
    private WebView webView;
    private WebView snifferWebView = null;
    private String pendingSharedUrl = null;
    private String lastAutoPastedUrl = "";
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService netExecutor = java.util.concurrent.Executors.newFixedThreadPool(4);
    private Runnable snifferTimeoutRunnable = null;

    // ── Native In-App Mini Browser Components ──
    private LinearLayout miniBrowserLayout;
    private WebView miniBrowserWebView;
    private EditText browserUrlInput;
    private ProgressBar browserProgressBar;
    private Button btnBrowserSniffer;
    private final List<String> detectedMediaUrls = new CopyOnWriteArrayList<>();
    private String lastMiniBrowserHost = "";
    private Runnable autoDownloadRunnable = null;

    // ── Native Embedded yt-dlp + FFmpeg Engine ──
    private final ExecutorService nativeEngineExecutor = Executors.newCachedThreadPool();
    private final Object initLock = new Object();
    private volatile boolean nativeYtDlpReady = false;
    private volatile boolean nativeUpdateAttempted = false;
    private volatile String nativeInitError = null;
    private volatile String activeNativeProcessId = null;
    private volatile boolean nativeCancelled = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        android.util.Log.i("ZDownloader", "ZDownloader PRO — Crafted by " + getString(R.string.app_author));

        rootFrameLayout = new FrameLayout(this);
        rootFrameLayout.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        webView = new WebView(this);
        webView.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootFrameLayout.addView(webView);

        setupWebView();
        setupMiniBrowser();
        rootFrameLayout.addView(miniBrowserLayout);

        setContentView(rootFrameLayout);

        checkRuntimePermissions();
        handleIntent(getIntent());
        registerDownloadCompleteReceiver();
        initNativeYtDlp();

        // Load local bundled web app from assets
        webView.loadUrl("file:///android_asset/index.html");
    }

    private void ensureNativeEngineInitialized() throws Exception {
        synchronized (initLock) {
            if (!nativeYtDlpReady) {
                YoutubeDL.getInstance().init(getApplicationContext());
                FFmpeg.getInstance().init(getApplicationContext());
                nativeYtDlpReady = true;
                nativeInitError = null;
            }
        }
    }

    private void initNativeYtDlp() {
        nativeEngineExecutor.execute(() -> {
            try {
                ensureNativeEngineInitialized();
                if (!nativeUpdateAttempted) {
                    nativeUpdateAttempted = true;
                    try {
                        YoutubeDL.getInstance().updateYoutubeDL(getApplicationContext(), YoutubeDL.UpdateChannel._STABLE);
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable t) {
                nativeYtDlpReady = false;
                nativeInitError = t.getMessage() != null ? t.getMessage() : "Init failed";
            }
        });
    }

    private void checkRuntimePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Build.VERSION_CODES.Q > Build.VERSION_CODES.M) {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, 102);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkAndAutoPasteClipboard();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        String type = intent.getType();

        if (Intent.ACTION_SEND.equals(action) && type != null && "text/plain".equals(type)) {
            String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (sharedText != null) {
                Matcher matcher = Pattern.compile("https?://[^\\s\"'>]+").matcher(sharedText);
                if (matcher.find()) {
                    pendingSharedUrl = matcher.group(0);
                    injectPendingUrl();
                }
            }
        }
    }

    private void checkAndAutoPasteClipboard() {
        try {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null && clipboard.hasPrimaryClip() && clipboard.getPrimaryClip().getItemCount() > 0) {
                ClipData.Item item = clipboard.getPrimaryClip().getItemAt(0);
                CharSequence text = item.getText();
                if (text != null) {
                    String str = text.toString().trim();
                    Matcher matcher = Pattern.compile("https?://[^\\s\"'>]+").matcher(str);
                    if (matcher.find()) {
                        String foundUrl = matcher.group(0);
                        if (isSupportedUrl(foundUrl) && !foundUrl.equals(lastAutoPastedUrl)) {
                            lastAutoPastedUrl = foundUrl;
                            final String autoUrl = foundUrl;
                            mainHandler.postDelayed(() -> {
                                String js = "javascript:(function() {" +
                                        "  if (typeof onNewLinkDetected === 'function') {" +
                                        "    onNewLinkDetected('" + autoUrl.replace("'", "\\'") + "', 'clipboard');" +
                                        "  } else {" +
                                        "    var inp = document.getElementById('mUrlInput');" +
                                        "    if (inp) { inp.value = '" + autoUrl.replace("'", "\\'") + "'; }" +
                                        "    if (typeof showToast === 'function') showToast('📋 Link clipboard se auto-paste ho gaya!');" +
                                        "  }" +
                                        "  setTimeout(function() {" +
                                        "    var btn = document.getElementById('mStartDlBtn');" +
                                        "    if (btn && !btn.disabled) btn.click();" +
                                        "  }, 900);" +
                                        "})();";
                                webView.evaluateJavascript(js, null);
                            }, 500);
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private boolean isSupportedUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        return u.contains("instagram.com") || u.contains("facebook.com") || u.contains("fb.watch") ||
                u.contains("tiktok.com") || u.contains("youtube.com") || u.contains("youtu.be") ||
                u.contains("pinterest.com") || u.contains("pin.it") || u.contains("twitter.com") || u.contains("x.com");
    }

    private void injectPendingUrl() {
        if (pendingSharedUrl == null || webView == null) return;
        final String cleanUrl = pendingSharedUrl;
        pendingSharedUrl = null;
        lastAutoPastedUrl = cleanUrl;

        mainHandler.postDelayed(() -> {
            String js = "javascript:(function() {" +
                    "  if (typeof onNewLinkDetected === 'function') {" +
                    "    onNewLinkDetected('" + cleanUrl.replace("'", "\\'") + "', 'share');" +
                    "  } else {" +
                    "    var inp = document.getElementById('mUrlInput');" +
                    "    if (inp) inp.value = '" + cleanUrl.replace("'", "\\'") + "';" +
                    "  }" +
                    "  setTimeout(function() {" +
                    "    var btn = document.getElementById('mStartDlBtn');" +
                    "    if (btn && !btn.disabled) btn.click();" +
                    "  }, 900);" +
                    "})();";
            webView.evaluateJavascript(js, null);
        }, 800);
    }

    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        }

        // Expose Native Android JS Bridge
        webView.addJavascriptInterface(new WebAppInterface(), "Android");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                WebView newWebView = new WebView(MainActivity.this);
                newWebView.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        String u = req.getUrl().toString();
                        if (isMediaUrl(u)) {
                            triggerDownload(u, "ZDownloader_" + System.currentTimeMillis() + ".mp4");
                        }
                        return true;
                    }

                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, String u) {
                        if (isMediaUrl(u)) {
                            triggerDownload(u, "ZDownloader_" + System.currentTimeMillis() + ".mp4");
                        }
                        return true;
                    }
                });
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(newWebView);
                resultMsg.sendToTarget();
                return true;
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                injectPendingUrl();
                mainHandler.postDelayed(() -> checkAndAutoPasteClipboard(), 600);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String targetUrl = request.getUrl().toString();
                return handleNavigation(targetUrl);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String targetUrl) {
                return handleNavigation(targetUrl);
            }

            private boolean handleNavigation(String targetUrl) {
                if (targetUrl == null) return false;
                if (targetUrl.startsWith("file:///android_asset/")) {
                    return false;
                }
                if (isMediaUrl(targetUrl)) {
                    triggerDownload(targetUrl, "ZDownloader_" + System.currentTimeMillis() + ".mp4");
                    return true;
                }
                // Do not hijack screen with mini browser on background link navigations
                return false;
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long contentLength) {
                String filename = URLUtil.guessFileName(url, contentDisposition, mimeType);
                if (!filename.toLowerCase().endsWith(".mp4") && !filename.toLowerCase().endsWith(".mp3")) {
                    filename = "ZDownloader_" + System.currentTimeMillis() + (mimeType != null && mimeType.contains("audio") ? ".mp3" : ".mp4");
                }
                triggerDownload(url, filename);
            }
        });
    }

    private boolean isMediaUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        if (u.contains(".js") || u.contains(".css") || u.contains(".html") || u.contains("login") || u.contains("auth")) return false;
        return u.endsWith(".mp4") || u.endsWith(".mp3") || u.endsWith(".mkv") || u.endsWith(".webm") ||
                u.contains(".mp4?") || u.contains(".mp3?") || u.contains(".webm?") ||
                u.contains("snapcdn") || u.contains("fbcdn.net") || u.contains("cdninstagram.com") ||
                u.contains("tiktokcdn") || u.contains("akamaized.net") || u.contains("tikwm.com") ||
                u.contains("googlevideo.com") || u.contains("mime=video") || u.contains("videoplayback") ||
                u.contains("twimg.com/video") || u.contains("v.redd.it");
    }

    public void triggerDownload(String url, String filename) {
        if (url == null || url.trim().isEmpty()) {
            Toast.makeText(MainActivity.this, "Invalid download URL", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String cleanUrl = url.trim().replace("&amp;", "&");

            // Unpack snapcdn.app JWT token to get raw fbcdn.net stream (bypasses Cloudflare 403 on mobile DownloadManager)
            if (cleanUrl.contains("snapcdn") && cleanUrl.contains("token=")) {
                try {
                    String token = "";
                    Uri parsedUri = Uri.parse(cleanUrl);
                    token = parsedUri.getQueryParameter("token");
                    if (token == null || token.isEmpty()) {
                        int idx = cleanUrl.indexOf("token=");
                        if (idx != -1) {
                            token = cleanUrl.substring(idx + 6);
                            int amp = token.indexOf("&");
                            if (amp != -1) token = token.substring(0, amp);
                        }
                    }
                    if (token != null && token.contains(".")) {
                        String[] parts = token.split("\\.");
                        if (parts.length >= 2) {
                            byte[] decoded = android.util.Base64.decode(parts[1], android.util.Base64.URL_SAFE | android.util.Base64.NO_PADDING | android.util.Base64.NO_WRAP);
                            String jsonStr = new String(decoded, java.nio.charset.StandardCharsets.UTF_8);
                            org.json.JSONObject obj = new org.json.JSONObject(jsonStr);
                            if (obj.has("url")) {
                                String directFbUrl = obj.getString("url");
                                if (directFbUrl.startsWith("http")) {
                                    cleanUrl = directFbUrl;
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }

            // Strip Snapchat SpotlightSharing watermark parameter if present
            if ((cleanUrl.contains("sc-cdn.net") || cleanUrl.contains("bolt-gcdn")) && cleanUrl.contains("mo=")) {
                cleanUrl = cleanUrl.replaceAll("[?&]mo=[^&]+", "");
                if (cleanUrl.endsWith("?") || cleanUrl.endsWith("&")) {
                    cleanUrl = cleanUrl.substring(0, cleanUrl.length() - 1);
                }
            }

            String safeFilename = (filename != null && !filename.trim().isEmpty())
                    ? filename.replaceAll("[\\\\/:*?\"<>|]", "_")
                    : ("ZDownloader_" + System.currentTimeMillis() + ".mp4");

            if (!safeFilename.toLowerCase().endsWith(".mp4") && !safeFilename.toLowerCase().endsWith(".mp3")) {
                safeFilename = safeFilename + ".mp4";
            }

            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(cleanUrl));
            String mimeType = safeFilename.endsWith(".mp3") ? "audio/mpeg" : "video/mp4";
            request.setMimeType(mimeType);
            request.addRequestHeader("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36");

            try {
                String cookies = CookieManager.getInstance().getCookie(cleanUrl);
                if (cookies != null && !cookies.isEmpty()) {
                    request.addRequestHeader("Cookie", cookies);
                }
            } catch (Exception ignored) {}

            if (cleanUrl.contains("cdninstagram.com") || cleanUrl.contains("instagram.com")) {
                request.addRequestHeader("Referer", "https://www.instagram.com/");
            } else if (cleanUrl.contains("fbcdn.net") || cleanUrl.contains("facebook.com")) {
                request.addRequestHeader("Referer", "https://www.facebook.com/");
            }

            request.setTitle(safeFilename);
            request.setDescription("Downloading video via ZDownloader PRO");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeFilename);

            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm != null) {
                dm.enqueue(request);
                Toast.makeText(MainActivity.this, "⬇️ Direct Download Started: " + safeFilename, Toast.LENGTH_LONG).show();
            }

            // Notify webView of success and reset buttons
            mainHandler.post(() -> {
                String js = "if (typeof showToast === 'function') showToast('✅ Video phone ke Download folder me save ho rahi hai!');" +
                        "var st = document.getElementById('mProgStatus'); if (st) st.textContent = '✅ Download Started in Android Bar!';" +
                        "var pct = document.getElementById('mProgPct'); if (pct) pct.textContent = '100%';" +
                        "var fill = document.getElementById('mProgFill'); if (fill) fill.style.width = '100%';" +
                        "var btn = document.getElementById('mStartDlBtn'); if (btn) { btn.disabled = false; btn.innerHTML = '<span>⚡ Start Download</span>'; }";
                webView.evaluateJavascript(js, null);
            });
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(MainActivity.this, "Download error: " + e.getMessage(), Toast.LENGTH_LONG).show();
            mainHandler.post(() -> {
                String js = "if (typeof showToast === 'function') showToast('⚠️ Download error: " + e.getMessage().replace("'", "\\'") + "');" +
                        "var btn = document.getElementById('mStartDlBtn'); if (btn) { btn.disabled = false; btn.innerHTML = '<span>⚡ Start Download</span>'; }";
                webView.evaluateJavascript(js, null);
            });
        }
    }

    private void registerDownloadCompleteReceiver() {
        try {
            BroadcastReceiver downloadCompleteReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) {
                        long downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                        if (downloadId != -1) {
                            scanCompletedDownload(downloadId);
                        }
                    }
                }
            };
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(downloadCompleteReceiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(downloadCompleteReceiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
            }
        } catch (Exception ignored) {}
    }

    private void scanCompletedDownload(long downloadId) {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) return;
            DownloadManager.Query q = new DownloadManager.Query();
            q.setFilterById(downloadId);
            try (android.database.Cursor c = dm.query(q)) {
                if (c != null && c.moveToFirst()) {
                    int statusIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS);
                    if (statusIdx != -1 && c.getInt(statusIdx) == DownloadManager.STATUS_SUCCESSFUL) {
                        int uriIdx = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
                        if (uriIdx != -1) {
                            String localUri = c.getString(uriIdx);
                            if (localUri != null) {
                                String path = Uri.parse(localUri).getPath();
                                if (path != null) {
                                    File f = new File(path);
                                    if (f.exists()) {
                                        MediaScannerConnection.scanFile(MainActivity.this, new String[]{f.getAbsolutePath()}, null, null);
                                    }
                                }
                            }
                        }
                        mainHandler.post(() -> Toast.makeText(MainActivity.this, "🎬 Video Gallery me save ho gayi!", Toast.LENGTH_SHORT).show());
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    // ── Headless Background Video Stream Sniffer (Zero UI, Zero Popups) ──
    private void startBackgroundSniffer(String targetUrl) {
        if (targetUrl == null || targetUrl.trim().isEmpty()) return;
        final String cleanUrl = targetUrl.trim();

        mainHandler.post(() -> {
            destroySniffer();

            snifferWebView = new WebView(MainActivity.this);
            WebSettings s = snifferWebView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
            s.setAllowFileAccess(true);
            s.setAllowContentAccess(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            s.setJavaScriptCanOpenWindowsAutomatically(true);
            s.setUserAgentString("Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36");

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
                CookieManager.getInstance().setAcceptThirdPartyCookies(snifferWebView, true);
            }

            s.setAllowFileAccessFromFileURLs(true);
            s.setAllowUniversalAccessFromFileURLs(true);

            // Full viewport placed BEHIND webView (at index 0) so WebKit compositor renders & autoplays fully
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            snifferWebView.setLayoutParams(lp);
            if (rootFrameLayout != null) {
                rootFrameLayout.addView(snifferWebView, 0);
            }

            snifferWebView.addJavascriptInterface(new Object() {
                @JavascriptInterface
                public void onStreamFound(String streamUrl) {
                    if (streamUrl != null && !streamUrl.isEmpty()) {
                        mainHandler.post(() -> {
                            String ext = streamUrl.contains(".mp3") ? ".mp3" : ".mp4";
                            triggerDownload(streamUrl, "Video_" + System.currentTimeMillis() + ext);
                            destroySniffer();
                        });
                    }
                }
            }, "NativeSniffer");

            snifferWebView.setWebViewClient(new WebViewClient() {
                private boolean streamCaptured = false;

                @Override
                public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    if (streamCaptured) return super.shouldInterceptRequest(view, request);
                    String reqUrl = request.getUrl().toString();

                    if (isSniffableVideoUrl(reqUrl)) {
                        streamCaptured = true;
                        mainHandler.post(() -> {
                            String ext = reqUrl.contains(".mp3") ? ".mp3" : ".mp4";
                            triggerDownload(reqUrl, "Video_" + System.currentTimeMillis() + ext);
                            destroySniffer();
                        });
                    }
                    return super.shouldInterceptRequest(view, request);
                }

                @Override
                public void onPageFinished(WebView view, String url) {
                    super.onPageFinished(view, url);
                    if (streamCaptured) return;

                    // Inject smart extractor to scrape video tags, meta tags, and trigger playback
                    String js = "(function() {" +
                            "  function check() {" +
                            "    var vids = document.querySelectorAll('video');" +
                            "    for (var i = 0; i < vids.length; i++) {" +
                            "      try { vids[i].muted = true; vids[i].play(); } catch(e) {}" +
                            "      var s = vids[i].currentSrc || vids[i].src;" +
                            "      if (!s) { var sc = vids[i].querySelector('source'); if (sc) s = sc.src; }" +
                            "      if (s && s.startsWith('http') && !s.startsWith('blob:')) {" +
                            "        if (window.NativeSniffer) window.NativeSniffer.onStreamFound(s);" +
                            "        return true;" +
                            "      }" +
                            "    }" +
                            "    var og = document.querySelector('meta[property=\"og:video\"]') || document.querySelector('meta[property=\"og:video:secure_url\"]');" +
                            "    if (og && og.content && og.content.startsWith('http')) {" +
                            "      if (window.NativeSniffer) window.NativeSniffer.onStreamFound(og.content);" +
                            "      return true;" +
                            "    }" +
                            "    var scripts = document.querySelectorAll('script');" +
                            "    for (var j = 0; j < scripts.length; j++) {" +
                            "      var t = scripts[j].textContent || '';" +
                            "      var m = t.match(/https:\\/\\/[^\\s\"'><\\\\]+(?:fbcdn\\.net|cdninstagram\\.com)[^\\s\"'><\\\\]*(?:\\.mp4|\\/t50\\.|bytestart)[^\\s\"'><\\\\]*/);" +
                            "      if (m && m[0]) {" +
                            "        var clean = m[0].replace(/\\\\u0026/g, '&').replace(/\\\\\\//g, '/');" +
                            "        if (window.NativeSniffer) window.NativeSniffer.onStreamFound(clean);" +
                            "        return true;" +
                            "      }" +
                            "    }" +
                            "    return false;" +
                            "  }" +
                            "  var play = document.querySelector('[aria-label=\"Play\"]') || document.querySelector('video') || document.querySelector('.EmbeddedMedia') || document.querySelector('div[role=\"button\"]');" +
                            "  if (play) { try { play.click(); } catch(e) {} }" +
                            "  if (!check()) {" +
                            "    var iv = setInterval(function() { if (check()) clearInterval(iv); }, 500);" +
                            "    setTimeout(function() { clearInterval(iv); }, 10000);" +
                            "  }" +
                            "})();";
                    view.evaluateJavascript(js, null);
                }
            });

            // 6 second timeout: If background sniffing hasn't intercepted the stream, seamlessly open mini-browser
            snifferTimeoutRunnable = () -> {
                if (snifferWebView != null) {
                    destroySniffer();
                    mainHandler.post(() -> {
                        Toast.makeText(MainActivity.this, "⚡ Video play karein download detect karne ke liye...", Toast.LENGTH_SHORT).show();
                        showMiniBrowser(cleanUrl);
                    });
                }
            };
            mainHandler.postDelayed(snifferTimeoutRunnable, 6000);

            // Load directly
            snifferWebView.loadUrl(cleanUrl);
        });
    }

    private String extractInstagramShortcode(String url) {
        if (url == null) return null;
        Matcher m = Pattern.compile("(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)").matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    private void destroySniffer() {
        if (snifferTimeoutRunnable != null) {
            mainHandler.removeCallbacks(snifferTimeoutRunnable);
            snifferTimeoutRunnable = null;
        }
        if (snifferWebView != null) {
            try {
                if (rootFrameLayout != null) {
                    rootFrameLayout.removeView(snifferWebView);
                }
                snifferWebView.stopLoading();
                snifferWebView.destroy();
            } catch (Exception ignored) {}
            snifferWebView = null;
        }
    }

    private void ensureNewPipeInitialized() {
        try {
            if (NewPipe.getDownloader() == null) {
                NewPipe.init(DownloaderImpl.getInstance());
            }
        } catch (Throwable ignored) {}
    }

    private String sanitizeJsString(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\"", "\\\"")
                .replace("\r", " ")
                .replace("\n", " ");
    }

    private void notifyWebProgress(final float pct, final long etaSeconds, final String statusMsg) {
        final String safeMsg = sanitizeJsString(statusMsg);
        mainHandler.post(() -> {
            if (webView != null) {
                String js = String.format(Locale.US,
                        "if(window.onNativeEngineProgress) window.onNativeEngineProgress(%.1f, %d, '%s');",
                        pct, etaSeconds, safeMsg);
                webView.evaluateJavascript(js, null);
            }
        });
    }

    private void notifyWebDone(final String filename) {
        final String safeName = sanitizeJsString(filename != null ? filename : "video.mp4");
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.onNativeEngineDone) window.onNativeEngineDone('" + safeName + "');", null);
            }
        });
    }

    private void notifyWebError(final String errMsg) {
        final String safeErr = sanitizeJsString(errMsg != null ? errMsg : "Download failed");
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript("if(window.onNativeEngineError) window.onNativeEngineError('" + safeErr + "');", null);
            }
        });
    }

    private boolean tryTikTokFastDownload(final String url, final boolean audioOnly, final File workDir) {
        try {
            notifyWebProgress(22f, -1, "Resolving TikTok HD stream...");
            java.net.URL apiUrl = new java.net.URL("https://www.tikwm.com/api/?url=" + URLEncoder.encode(url, "UTF-8"));
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) apiUrl.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/124.0.0.0 Mobile Safari/537.36");
            if (conn.getResponseCode() != 200) return false;

            StringBuilder sb = new StringBuilder();
            try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(conn.getInputStream()))) {
                String l;
                while ((l = br.readLine()) != null) sb.append(l);
            }
            JSONObject root = new JSONObject(sb.toString());
            if (root.optInt("code", -1) != 0) return false;
            JSONObject data = root.optJSONObject("data");
            if (data == null) return false;

            String streamUrl = audioOnly ? data.optString("music", "") : data.optString("play", "");
            if (streamUrl.isEmpty()) streamUrl = data.optString("wmplay", "");
            if (streamUrl.isEmpty() || !streamUrl.startsWith("http")) return false;

            String rawTitle = data.optString("title", "TikTok_Video").replaceAll("[^a-zA-Z0-9._-]", "_");
            if (rawTitle.length() > 50) rawTitle = rawTitle.substring(0, 50);
            if (rawTitle.isEmpty()) rawTitle = "TikTok_" + System.currentTimeMillis();
            String ext = audioOnly ? ".mp3" : ".mp4";
            File outFile = new File(workDir, rawTitle + ext);

            notifyWebProgress(30f, -1, "Downloading TikTok " + (audioOnly ? "Audio..." : "HD Video..."));
            java.net.HttpURLConnection dlConn = (java.net.HttpURLConnection) new java.net.URL(streamUrl).openConnection();
            dlConn.setConnectTimeout(10000);
            dlConn.setReadTimeout(15000);
            dlConn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36");
            if (dlConn.getResponseCode() != 200) return false;

            long total = dlConn.getContentLengthLong();
            long downloadedBytes = 0;
            long lastNotify = 0;
            try (InputStream in = dlConn.getInputStream();
                 OutputStream out = new FileOutputStream(outFile)) {
                byte[] buf = new byte[32768];
                int len;
                while ((len = in.read(buf)) > 0) {
                    if (nativeCancelled) return false;
                    out.write(buf, 0, len);
                    downloadedBytes += len;
                    long now = System.currentTimeMillis();
                    if (now - lastNotify > 250) {
                        lastNotify = now;
                        float pct = total > 0 ? Math.min(97f, 30f + (downloadedBytes * 67f / total)) : 65f;
                        notifyWebProgress(pct, -1, "Downloading TikTok...");
                    }
                }
            }
            return outFile.exists() && outFile.length() > 4096;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean downloadUrlToFile(String fileUrl, File outFile, float startPct, float endPct, String label) {
        try {
            OkHttpClient client = DownloaderImpl.getInstance().getClient();
            okhttp3.Request req = new okhttp3.Request.Builder()
                    .url(fileUrl)
                    .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36")
                    .build();
            try (okhttp3.Response resp = client.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return false;
                long total = resp.body().contentLength();
                long received = 0;
                long lastNotify = 0;
                try (InputStream in = resp.body().byteStream();
                     OutputStream out = new FileOutputStream(outFile)) {
                    byte[] buf = new byte[32768];
                    int len;
                    while ((len = in.read(buf)) > 0) {
                        if (nativeCancelled) return false;
                        out.write(buf, 0, len);
                        received += len;
                        long now = System.currentTimeMillis();
                        if (now - lastNotify > 220) {
                            lastNotify = now;
                            float pct = total > 0 ? Math.min(endPct, startPct + (received * (endPct - startPct) / total)) : (startPct + endPct) / 2f;
                            notifyWebProgress(pct, -1, label);
                        }
                    }
                }
                return outFile.exists() && outFile.length() > 4096;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean muxVideoAndAudioMp4(File videoFile, File audioFile, File outMp4) {
        android.media.MediaMuxer muxer = null;
        android.media.MediaExtractor videoExtractor = new android.media.MediaExtractor();
        android.media.MediaExtractor audioExtractor = new android.media.MediaExtractor();
        try {
            videoExtractor.setDataSource(videoFile.getAbsolutePath());
            audioExtractor.setDataSource(audioFile.getAbsolutePath());
            muxer = new android.media.MediaMuxer(outMp4.getAbsolutePath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            int videoTrackIdx = -1;
            for (int i = 0; i < videoExtractor.getTrackCount(); i++) {
                android.media.MediaFormat fmt = videoExtractor.getTrackFormat(i);
                String mime = fmt.getString(android.media.MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    videoExtractor.selectTrack(i);
                    videoTrackIdx = muxer.addTrack(fmt);
                    break;
                }
            }
            int audioTrackIdx = -1;
            for (int i = 0; i < audioExtractor.getTrackCount(); i++) {
                android.media.MediaFormat fmt = audioExtractor.getTrackFormat(i);
                String mime = fmt.getString(android.media.MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioExtractor.selectTrack(i);
                    audioTrackIdx = muxer.addTrack(fmt);
                    break;
                }
            }
            if (videoTrackIdx < 0 || audioTrackIdx < 0) return false;

            muxer.start();
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(1024 * 1024);
            android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();

            while (true) {
                int size = videoExtractor.readSampleData(buf, 0);
                if (size < 0) break;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = videoExtractor.getSampleTime();
                info.flags = videoExtractor.getSampleFlags();
                muxer.writeSampleData(videoTrackIdx, buf, info);
                videoExtractor.advance();
            }
            while (true) {
                int size = audioExtractor.readSampleData(buf, 0);
                if (size < 0) break;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = audioExtractor.getSampleTime();
                info.flags = audioExtractor.getSampleFlags();
                muxer.writeSampleData(audioTrackIdx, buf, info);
                audioExtractor.advance();
            }
            muxer.stop();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            try { videoExtractor.release(); } catch (Throwable ignored) {}
            try { audioExtractor.release(); } catch (Throwable ignored) {}
            try { if (muxer != null) muxer.release(); } catch (Throwable ignored) {}
        }
    }

    private boolean tryYouTubeNewPipeDownload(final String url, final String quality, final boolean audioOnly, final File workDir) {
        try {
            ensureNewPipeInitialized();
            notifyWebProgress(20f, -1, "Resolving YouTube streams...");
            StreamInfo info = StreamInfo.getInfo(url);
            if (nativeCancelled) return false;

            String rawTitle = info.getName() != null ? info.getName().replaceAll("[^a-zA-Z0-9._ -]", "_").trim() : "YouTube_Video";
            rawTitle = rawTitle.replaceAll("\\s+", "_");
            if (rawTitle.length() > 60) rawTitle = rawTitle.substring(0, 60);
            if (rawTitle.isEmpty()) rawTitle = "YouTube_" + System.currentTimeMillis();

            List<AudioStream> audioStreams = info.getAudioStreams();
            AudioStream bestAudio = null;
            if (audioStreams != null) {
                for (AudioStream a : audioStreams) {
                    if (a.getContent() == null || a.getContent().isEmpty()) continue;
                    if (bestAudio == null) bestAudio = a;
                    if (a.getFormat() == MediaFormat.M4A && (bestAudio.getFormat() != MediaFormat.M4A || a.getAverageBitrate() > bestAudio.getAverageBitrate())) {
                        bestAudio = a;
                    }
                }
            }

            if (audioOnly) {
                if (bestAudio == null) return false;
                String aExt = bestAudio.getFormat() == MediaFormat.M4A ? ".m4a" : ".webm";
                File rawAudio = new File(workDir, rawTitle + "_raw" + aExt);
                notifyWebProgress(28f, -1, "Downloading YouTube Audio...");
                if (!downloadUrlToFile(bestAudio.getContent(), rawAudio, 28f, 88f, "Downloading YouTube Audio...")) {
                    return false;
                }
                // Keep M4A (AAC audio plays natively on all Android players)
                File cleanAudio = new File(workDir, rawTitle + aExt);
                return rawAudio.renameTo(cleanAudio) && cleanAudio.exists();
            }

            // Video mode: check if 720p muxed MP4 is available when quality is 720, or use best videoOnly + audio
            VideoStream bestMuxed = null;
            List<VideoStream> muxedList = info.getVideoStreams();
            if (muxedList != null) {
                for (VideoStream v : muxedList) {
                    if (v.getContent() == null || v.getContent().isEmpty() || v.getFormat() != MediaFormat.MPEG_4) continue;
                    if (bestMuxed == null || v.getHeight() > bestMuxed.getHeight()) {
                        bestMuxed = v;
                    }
                }
            }

            if ("720".equals(quality) && bestMuxed != null && bestMuxed.getHeight() >= 720) {
                File outMp4 = new File(workDir, rawTitle + ".mp4");
                notifyWebProgress(28f, -1, "Downloading YouTube 720p HD...");
                return downloadUrlToFile(bestMuxed.getContent(), outMp4, 28f, 97f, "Downloading YouTube 720p HD...");
            }

            // Try 1080p / best VideoOnly + Audio merge via FFmpeg
            VideoStream bestVideoOnly = null;
            List<VideoStream> videoOnlyList = info.getVideoOnlyStreams();
            int targetH = "720".equals(quality) ? 720 : 1080;
            if (videoOnlyList != null) {
                for (VideoStream v : videoOnlyList) {
                    if (v.getContent() == null || v.getContent().isEmpty() || v.getFormat() != MediaFormat.MPEG_4) continue;
                    if (v.getHeight() <= targetH) {
                        if (bestVideoOnly == null || v.getHeight() > bestVideoOnly.getHeight()) {
                            bestVideoOnly = v;
                        }
                    }
                }
            }

            if (bestVideoOnly != null && bestAudio != null && (bestMuxed == null || bestVideoOnly.getHeight() > bestMuxed.getHeight())) {
                File vidPart = new File(workDir, rawTitle + "_v.mp4");
                File audPart = new File(workDir, rawTitle + "_a" + (bestAudio.getFormat() == MediaFormat.M4A ? ".m4a" : ".webm"));
                File merged = new File(workDir, rawTitle + ".mp4");

                notifyWebProgress(25f, -1, "Downloading YouTube " + bestVideoOnly.getHeight() + "p Video...");
                if (downloadUrlToFile(bestVideoOnly.getContent(), vidPart, 25f, 75f, "Downloading YouTube " + bestVideoOnly.getHeight() + "p...")) {
                    notifyWebProgress(76f, -1, "Downloading Audio track...");
                    if (downloadUrlToFile(bestAudio.getContent(), audPart, 76f, 90f, "Downloading Audio track...")) {
                        try {
                            notifyWebProgress(92f, -1, "Merging HD Video & Audio...");
                            if (muxVideoAndAudioMp4(vidPart, audPart, merged) && merged.exists() && merged.length() > 4096) {
                                vidPart.delete();
                                audPart.delete();
                                return true;
                            }
                        } catch (Throwable ignored) {}
                    }
                }
                vidPart.delete();
                audPart.delete();
            }

            // Fallback to muxed MP4 if available (instant 1-file download)
            if (bestMuxed != null) {
                File outMp4 = new File(workDir, rawTitle + ".mp4");
                notifyWebProgress(28f, -1, "Downloading YouTube " + bestMuxed.getHeight() + "p...");
                return downloadUrlToFile(bestMuxed.getContent(), outMp4, 28f, 97f, "Downloading YouTube " + bestMuxed.getHeight() + "p...");
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void runNativeYtDlpDownload(final String url, final String quality, final boolean audioOnly) {
        nativeCancelled = false;
        nativeEngineExecutor.execute(() -> {
            File workDir = null;
            try {
                workDir = new File(getCacheDir(), "ydl_" + System.currentTimeMillis());
                if (!workDir.exists()) workDir.mkdirs();

                String trimmedUrl = url.trim();
                String low = trimmedUrl.toLowerCase();
                boolean fastDone = false;
                if (low.contains("youtube.com") || low.contains("youtu.be")) {
                    fastDone = tryYouTubeNewPipeDownload(trimmedUrl, quality, audioOnly, workDir);
                } else if (low.contains("tiktok.com")) {
                    fastDone = tryTikTokFastDownload(trimmedUrl, audioOnly, workDir);
                }

                if (!fastDone && !nativeCancelled) {
                    if (!nativeYtDlpReady) {
                        notifyWebProgress(15f, -1, "Starting built-in engine...");
                        ensureNativeEngineInitialized();
                    }

                    notifyWebProgress(22f, -1, "Fetching video streams...");
                    String processId = "zd_" + System.currentTimeMillis();
                    activeNativeProcessId = processId;

                    YoutubeDLRequest request = new YoutubeDLRequest(trimmedUrl);
                    request.addOption("--no-playlist");
                    request.addOption("--no-mtime");
                    request.addOption("--restrict-filenames");
                    request.addOption("--no-check-certificates");
                    request.addOption("--socket-timeout", "15");
                    request.addOption("--retries", "3");
                    request.addOption("--fragment-retries", "3");
                    request.addOption("--concurrent-fragments", "4");
                    request.addOption("--extractor-args", "youtube:player_client=android_vr,android");
                    request.addOption("-o", workDir.getAbsolutePath() + "/%(title).80s.%(ext)s");

                    if (audioOnly) {
                        request.addOption("-f", "bestaudio[ext=m4a]/bestaudio/best");
                        request.addOption("-x");
                        request.addOption("--audio-format", "mp3");
                        request.addOption("--audio-quality", "0");
                    } else if ("720".equals(quality)) {
                        request.addOption("-f", "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/best[height<=720][ext=mp4]/best[height<=720]/best");
                        request.addOption("--merge-output-format", "mp4");
                    } else {
                        request.addOption("-f", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio/best[ext=mp4]/best");
                        request.addOption("--merge-output-format", "mp4");
                    }

                    final float[] lastPct = {22f};
                    YoutubeDL.getInstance().execute(request, processId, new Function3<Float, Long, String, Unit>() {
                        @Override
                        public Unit invoke(Float progress, Long etaInSeconds, String line) {
                            float pct;
                            if (progress != null && progress >= 0f) {
                                pct = Math.min(98f, Math.max(22f, progress));
                                lastPct[0] = pct;
                            } else {
                                if (lastPct[0] < 42f) lastPct[0] += 1.5f;
                                pct = lastPct[0];
                            }
                            String status = "Downloading...";
                            if (line != null) {
                                if (line.contains("[Merger]")) status = "Merging HD Video & Audio...";
                                else if (line.contains("[ExtractAudio]")) status = "Converting to MP3...";
                                else if (line.contains("Downloading webpage") || line.contains("API JSON")) status = "Extracting stream info...";
                                else if (line.contains("[download]")) status = "Downloading...";
                            }
                            notifyWebProgress(pct, etaInSeconds != null ? etaInSeconds : -1L, status);
                            return Unit.INSTANCE;
                        }
                    });
                }

                activeNativeProcessId = null;
                if (nativeCancelled) {
                    notifyWebError("Download cancelled.");
                    return;
                }

                File downloaded = null;
                File[] files = workDir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f.isFile() && f.length() > 1024 && !f.getName().endsWith(".part") && !f.getName().endsWith(".ytdl")) {
                            if (downloaded == null || f.length() > downloaded.length()) {
                                downloaded = f;
                            }
                        }
                    }
                }

                if (downloaded == null || !downloaded.exists()) {
                    throw new Exception("Video/Audio file download nahi ho saka.");
                }

                notifyWebProgress(99f, 0, "Saving to Phone Downloads...");
                String lname = downloaded.getName().toLowerCase();
                String mime = lname.endsWith(".mp3") ? "audio/mpeg"
                        : lname.endsWith(".m4a") ? "audio/mp4"
                        : lname.endsWith(".webm") ? "video/webm"
                        : "video/mp4";
                String savedName = saveTempFileToPublicDownloads(downloaded, mime);
                notifyWebDone(savedName);
            } catch (Throwable t) {
                activeNativeProcessId = null;
                if (nativeCancelled) {
                    notifyWebError("Download cancelled.");
                    return;
                }
                String msg = t.getMessage() != null ? t.getMessage() : "Native download failed";
                if (msg.length() > 220) msg = msg.substring(0, 220);
                notifyWebError(msg);
            } finally {
                if (workDir != null && workDir.exists()) {
                    File[] leftovers = workDir.listFiles();
                    if (leftovers != null) {
                        for (File f : leftovers) f.delete();
                    }
                    workDir.delete();
                }
            }
        });
    }

    private String saveTempFileToPublicDownloads(File srcFile, String mimeType) throws Exception {
        String filename = srcFile.getName();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
            values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.Downloads.IS_PENDING, 1);

            Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            Uri itemUri = getContentResolver().insert(collection, values);
            if (itemUri == null) {
                throw new Exception("MediaStore Downloads entry create nahi ho saki.");
            }
            try (InputStream in = new FileInputStream(srcFile);
                 OutputStream out = getContentResolver().openOutputStream(itemUri)) {
                if (out == null) throw new Exception("Output stream open nahi hui.");
                byte[] buf = new byte[16384];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
            }
            values.clear();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(itemUri, values, null, null);
            return filename;
        } else {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (dir != null && !dir.exists()) dir.mkdirs();
            File dest = new File(dir, filename);
            if (dest.exists()) {
                String base = filename;
                String ext = "";
                int dot = filename.lastIndexOf('.');
                if (dot > 0) {
                    base = filename.substring(0, dot);
                    ext = filename.substring(dot);
                }
                dest = new File(dir, base + "_" + System.currentTimeMillis() + ext);
            }
            try (InputStream in = new FileInputStream(srcFile);
                 OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[16384];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
            }
            MediaScannerConnection.scanFile(this, new String[]{dest.getAbsolutePath()}, new String[]{mimeType}, null);
            return dest.getName();
        }
    }

    // ── JavaScript Interface Bridge for HTML5 Web App ──
    public class WebAppInterface {

        @JavascriptInterface
        public boolean isNativeYtDlpReady() {
            return nativeYtDlpReady;
        }

        @JavascriptInterface
        public void downloadWithNativeEngine(String url, String quality, boolean audioOnly) {
            runNativeYtDlpDownload(url, quality, audioOnly);
        }

        @JavascriptInterface
        public void cancelNativeDownload() {
            nativeCancelled = true;
            final String pid = activeNativeProcessId;
            if (pid != null) {
                try {
                    YoutubeDL.getInstance().destroyProcessById(pid);
                } catch (Exception ignored) {}
                activeNativeProcessId = null;
            }
        }

        @JavascriptInterface
        public String getClipboardText() {
            try {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null && clipboard.hasPrimaryClip() && clipboard.getPrimaryClip().getItemCount() > 0) {
                    ClipData.Item item = clipboard.getPrimaryClip().getItemAt(0);
                    CharSequence text = item.getText();
                    if (text != null) {
                        return text.toString().trim();
                    }
                }
            } catch (Exception ignored) {}
            return "";
        }

        // Native HTTP bridge: WebView (file:// origin) ke fetch() CORS mein phans jaate the —
        // Cobalt (YouTube), twitsave (Twitter) aur FB/Snapchat page scraping CORS header nahi
        // bhejte, is liye phone app mein ye resolvers hamesha fail hote the. Ye request Java
        // se karta hai (koi CORS nahi) aur result window.__zdNativeFetchDone(id, {...}) ko deta hai.
        @JavascriptInterface
        public void nativeFetch(final String reqId, final String method, final String url,
                                final String headersJson, final String body, final int timeoutMs) {
            netExecutor.execute(() -> {
                org.json.JSONObject result = new org.json.JSONObject();
                java.net.HttpURLConnection conn = null;
                try {
                    String m = (method == null || method.isEmpty()) ? "GET" : method.toUpperCase(Locale.US);
                    int to = timeoutMs > 0 ? timeoutMs : 30000;
                    conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    conn.setRequestMethod(m);
                    conn.setInstanceFollowRedirects(true);
                    conn.setConnectTimeout(Math.min(to, 20000));
                    conn.setReadTimeout(to);
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36");
                    if (headersJson != null && !headersJson.isEmpty()) {
                        org.json.JSONObject h = new org.json.JSONObject(headersJson);
                        java.util.Iterator<String> keys = h.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            conn.setRequestProperty(k, h.optString(k));
                        }
                    }
                    if (body != null && !body.isEmpty() && !"GET".equals(m) && !"HEAD".equals(m)) {
                        conn.setDoOutput(true);
                        byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        conn.setFixedLengthStreamingMode(bytes.length);
                        try (java.io.OutputStream os = conn.getOutputStream()) { os.write(bytes); }
                    }
                    int status = conn.getResponseCode();
                    org.json.JSONObject hdrs = new org.json.JSONObject();
                    for (java.util.Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
                        if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                            hdrs.put(e.getKey().toLowerCase(Locale.US), e.getValue().get(0));
                        }
                    }
                    String text = "";
                    if (!"HEAD".equals(m)) {
                        java.io.InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                        if (is != null) {
                            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                            byte[] buf = new byte[16384];
                            int n, total = 0, cap = 6 * 1024 * 1024; // 6MB cap: sirf JSON/HTML ke liye
                            while ((n = is.read(buf)) != -1 && total < cap) { bos.write(buf, 0, n); total += n; }
                            is.close();
                            text = bos.toString("UTF-8");
                        }
                    }
                    result.put("status", status);
                    result.put("url", conn.getURL().toString());
                    result.put("headers", hdrs);
                    result.put("body", text);
                } catch (Exception e) {
                    try { result.put("error", String.valueOf(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName())); } catch (Exception ignored) {}
                } finally {
                    if (conn != null) conn.disconnect();
                }
                final String js = "window.__zdNativeFetchDone && window.__zdNativeFetchDone(" +
                        org.json.JSONObject.quote(reqId) + "," +
                        result.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029") + ");";
                mainHandler.post(() -> { if (webView != null) webView.evaluateJavascript(js, null); });
            });
        }

        @JavascriptInterface
        public void startNativeDownload(String url, String filename) {
            mainHandler.post(() -> triggerDownload(url, filename));
        }

        @JavascriptInterface
        public void startBackgroundSniffer(String url) {
            mainHandler.post(() -> MainActivity.this.startBackgroundSniffer(url));
        }

        @JavascriptInterface
        public void sniffAndDownloadInstagram(String igUrl) {
            mainHandler.post(() -> MainActivity.this.startBackgroundSniffer(igUrl));
        }

        @JavascriptInterface
        public void showAndroidToast(String msg) {
            mainHandler.post(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public String getDownloadedFilesJson() {
            JSONArray arr = new JSONArray();
            try {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (dir != null && dir.exists() && dir.isDirectory()) {
                    File[] files = dir.listFiles((d, name) -> {
                        String n = name.toLowerCase();
                        return n.endsWith(".mp4") || n.endsWith(".mp3") || n.endsWith(".mkv") || n.endsWith(".webm");
                    });
                    if (files != null) {
                        java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                        int limit = Math.min(files.length, 50);
                        for (int i = 0; i < limit; i++) {
                            File f = files[i];
                            JSONObject obj = new JSONObject();
                            obj.put("name", f.getName());
                            obj.put("path", f.getAbsolutePath());
                            obj.put("size", f.length());
                            obj.put("sizeFormatted", formatFileSize(f.length()));
                            obj.put("date", f.lastModified());
                            obj.put("dateFormatted", new SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(new Date(f.lastModified())));
                            obj.put("isAudio", f.getName().toLowerCase().endsWith(".mp3"));
                            arr.put(obj);
                        }
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
            return arr.toString();
        }

        @JavascriptInterface
        public void shareFile(String filename) {
            mainHandler.post(() -> {
                try {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    File file = new File(dir, filename);
                    if (!file.exists()) {
                        Toast.makeText(MainActivity.this, "File nahi mili!", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", file);
                    Intent shareIntent = new Intent(Intent.ACTION_SEND);
                    String mime = filename.endsWith(".mp3") ? "audio/*" : "video/*";
                    shareIntent.setType(mime);
                    shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
                    shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(shareIntent, "Share with:"));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Share error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public boolean deleteDownloadedFile(String filename) {
            try {
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                File file = new File(dir, filename);
                if (file.exists() && file.delete()) {
                    MediaScannerConnection.scanFile(MainActivity.this, new String[]{file.getAbsolutePath()}, null, null);
                    mainHandler.post(() -> Toast.makeText(MainActivity.this, "File deleted: " + filename, Toast.LENGTH_SHORT).show());
                    return true;
                }
            } catch (Exception ignored) {}
            return false;
        }

        @JavascriptInterface
        public void openFileInSystemPlayer(String filename) {
            mainHandler.post(() -> {
                try {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    File file = new File(dir, filename);
                    if (!file.exists()) return;
                    Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", file);
                    Intent intent = new Intent(Intent.ACTION_VIEW);
                    String mime = filename.endsWith(".mp3") ? "audio/*" : "video/*";
                    intent.setDataAndType(uri, mime);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(intent);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Player error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public String getWhatsAppStatusesJson() {
            JSONArray arr = new JSONArray();
            try {
                String[] potentialPaths = {
                        Environment.getExternalStorageDirectory() + "/Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
                        Environment.getExternalStorageDirectory() + "/WhatsApp/Media/.Statuses",
                        Environment.getExternalStorageDirectory() + "/Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
                        Environment.getExternalStorageDirectory() + "/WhatsApp Business/Media/.Statuses"
                };

                for (String p : potentialPaths) {
                    File dir = new File(p);
                    if (dir.exists() && dir.isDirectory()) {
                        File[] files = dir.listFiles((d, name) -> {
                            String n = name.toLowerCase();
                            return !name.startsWith(".nomedia") && (n.endsWith(".mp4") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png"));
                        });
                        if (files != null) {
                            java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                            for (File f : files) {
                                JSONObject obj = new JSONObject();
                                obj.put("name", f.getName());
                                obj.put("path", f.getAbsolutePath());
                                obj.put("size", f.length());
                                obj.put("sizeFormatted", formatFileSize(f.length()));
                                obj.put("isVideo", f.getName().toLowerCase().endsWith(".mp4"));
                                obj.put("date", f.lastModified());
                                arr.put(obj);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
            return arr.toString();
        }

        @JavascriptInterface
        public boolean saveWhatsAppStatus(String sourcePath) {
            try {
                File src = new File(sourcePath);
                if (!src.exists()) {
                    mainHandler.post(() -> Toast.makeText(MainActivity.this, "Status file nahi mili!", Toast.LENGTH_SHORT).show());
                    return false;
                }
                File destDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!destDir.exists()) destDir.mkdirs();

                String ext = src.getName().contains(".") ? src.getName().substring(src.getName().lastIndexOf(".")) : ".mp4";
                File dest = new File(destDir, "WhatsApp_Status_" + System.currentTimeMillis() + ext);

                try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[8192];
                    int len;
                    while ((len = in.read(buf)) > 0) {
                        out.write(buf, 0, len);
                    }
                }

                MediaScannerConnection.scanFile(MainActivity.this, new String[]{dest.getAbsolutePath()}, null, null);
                mainHandler.post(() -> Toast.makeText(MainActivity.this, "✅ Status Gallery & Downloads me save ho gaya!", Toast.LENGTH_SHORT).show());
                return true;
            } catch (Exception e) {
                mainHandler.post(() -> Toast.makeText(MainActivity.this, "Save error: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                return false;
            }
        }

        @JavascriptInterface
        public void openMiniBrowser(String url) {
            mainHandler.post(() -> showMiniBrowser(url));
        }

        @JavascriptInterface
        public void closeMiniBrowser() {
            mainHandler.post(() -> MainActivity.this.closeMiniBrowser());
        }

        @JavascriptInterface
        public void setStatusBarColor(String hexColor) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                mainHandler.post(() -> {
                    try {
                        int color = Color.parseColor(hexColor);
                        getWindow().setStatusBarColor(color);
                    } catch (Exception ignored) {}
                });
            }
        }

        private String formatFileSize(long bytes) {
            if (bytes <= 0) return "0 B";
            if (bytes < 1024) return bytes + " B";
            if (bytes < 1024 * 1024) return new DecimalFormat("#.0").format((double) bytes / 1024) + " KB";
            return new DecimalFormat("#.00").format((double) bytes / (1024 * 1024)) + " MB";
        }
    }

    // ── Native In-App Mini Browser & Smart Video Sniffer Engine ──
    private int dpToPx(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void setupMiniBrowser() {
        miniBrowserLayout = new LinearLayout(this);
        miniBrowserLayout.setOrientation(LinearLayout.VERTICAL);
        miniBrowserLayout.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        miniBrowserLayout.setBackgroundColor(Color.parseColor("#070a13"));
        miniBrowserLayout.setVisibility(View.GONE);

        // Top Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setBackgroundColor(Color.parseColor("#080c18"));
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6));
        topBar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(54)));

        // Close / Home Button (✕)
        TextView btnClose = new TextView(this);
        btnClose.setText("✕");
        btnClose.setTextColor(Color.parseColor("#f8fafc"));
        btnClose.setTextSize(18);
        btnClose.setTypeface(Typeface.DEFAULT_BOLD);
        btnClose.setPadding(dpToPx(10), dpToPx(6), dpToPx(10), dpToPx(6));
        btnClose.setOnClickListener(v -> closeMiniBrowser());
        topBar.addView(btnClose);

        // Back button (◀)
        TextView btnBack = new TextView(this);
        btnBack.setText("◀");
        btnBack.setTextColor(Color.parseColor("#94a3b8"));
        btnBack.setTextSize(14);
        btnBack.setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6));
        btnBack.setOnClickListener(v -> {
            if (miniBrowserWebView != null && miniBrowserWebView.canGoBack()) {
                miniBrowserWebView.goBack();
            }
        });
        topBar.addView(btnBack);

        // Forward button (▶)
        TextView btnFwd = new TextView(this);
        btnFwd.setText("▶");
        btnFwd.setTextColor(Color.parseColor("#94a3b8"));
        btnFwd.setTextSize(14);
        btnFwd.setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6));
        btnFwd.setOnClickListener(v -> {
            if (miniBrowserWebView != null && miniBrowserWebView.canGoForward()) {
                miniBrowserWebView.goForward();
            }
        });
        topBar.addView(btnFwd);

        // URL / Search Input
        browserUrlInput = new EditText(this);
        LinearLayout.LayoutParams urlParams = new LinearLayout.LayoutParams(0, dpToPx(38), 1.0f);
        urlParams.setMargins(dpToPx(4), 0, dpToPx(4), 0);
        browserUrlInput.setLayoutParams(urlParams);
        browserUrlInput.setTextColor(Color.WHITE);
        browserUrlInput.setHintTextColor(Color.parseColor("#64748b"));
        browserUrlInput.setHint("Search or enter web address...");
        browserUrlInput.setTextSize(12);
        browserUrlInput.setSingleLine(true);
        browserUrlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        browserUrlInput.setPadding(dpToPx(12), dpToPx(4), dpToPx(12), dpToPx(4));

        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#141c2e"));
        inputBg.setCornerRadius(dpToPx(19));
        inputBg.setStroke(dpToPx(1), Color.parseColor("#2a3b5c"));
        browserUrlInput.setBackground(inputBg);

        browserUrlInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard(browserUrlInput);
                String query = browserUrlInput.getText().toString().trim();
                navigateToMiniBrowserUrl(query);
                return true;
            }
            return false;
        });
        topBar.addView(browserUrlInput);

        // Refresh Button (🔄)
        TextView btnRefresh = new TextView(this);
        btnRefresh.setText("🔄");
        btnRefresh.setTextColor(Color.parseColor("#94a3b8"));
        btnRefresh.setTextSize(14);
        btnRefresh.setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6));
        btnRefresh.setOnClickListener(v -> {
            if (miniBrowserWebView != null) miniBrowserWebView.reload();
        });
        topBar.addView(btnRefresh);

        miniBrowserLayout.addView(topBar);

        // Progress Bar (horizontal)
        browserProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        browserProgressBar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(3)));
        browserProgressBar.setMax(100);
        browserProgressBar.setProgress(0);
        miniBrowserLayout.addView(browserProgressBar);

        // FrameLayout containing miniBrowserWebView and floating Sniffer Button
        FrameLayout browserContainer = new FrameLayout(this);
        browserContainer.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        miniBrowserWebView = new WebView(this);
        miniBrowserWebView.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setupMiniBrowserWebView();
        browserContainer.addView(miniBrowserWebView);

        // Floating Action Sniffer Button
        btnBrowserSniffer = new Button(this);
        FrameLayout.LayoutParams snifferParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpToPx(46));
        snifferParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        snifferParams.bottomMargin = dpToPx(20);
        btnBrowserSniffer.setLayoutParams(snifferParams);
        btnBrowserSniffer.setText("⚡ 1 Video Detected • Download");
        btnBrowserSniffer.setTextColor(Color.parseColor("#070a13"));
        btnBrowserSniffer.setTextSize(13);
        btnBrowserSniffer.setTypeface(Typeface.DEFAULT_BOLD);
        btnBrowserSniffer.setPadding(dpToPx(20), dpToPx(6), dpToPx(20), dpToPx(6));

        GradientDrawable btnBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#00f2fe"), Color.parseColor("#8b5cf6")}
        );
        btnBg.setCornerRadius(dpToPx(23));
        btnBrowserSniffer.setBackground(btnBg);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            btnBrowserSniffer.setElevation(dpToPx(8));
        }
        btnBrowserSniffer.setVisibility(View.GONE);
        btnBrowserSniffer.setOnClickListener(v -> {
            if (detectedMediaUrls.isEmpty()) {
                Toast.makeText(MainActivity.this, "No video stream detected yet. Play video on page!", Toast.LENGTH_SHORT).show();
                return;
            }
            if (detectedMediaUrls.size() == 1) {
                String chosen = detectedMediaUrls.get(0);
                String ext = chosen.contains(".mp3") ? ".mp3" : ".mp4";
                triggerDownload(chosen, "ZDownloader_" + System.currentTimeMillis() + ext);
            } else {
                showDetectedVideosDialog();
            }
        });
        browserContainer.addView(btnBrowserSniffer);

        miniBrowserLayout.addView(browserContainer);
    }

    private void setupMiniBrowserWebView() {
        WebSettings s = miniBrowserWebView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUserAgentString("Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36");

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            CookieManager.getInstance().setAcceptThirdPartyCookies(miniBrowserWebView, true);
        }

        // Bridge for Injected DOM Video Sniffer
        miniBrowserWebView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void onStreamFound(String streamUrl, String title) {
                if (streamUrl != null && !streamUrl.isEmpty()) {
                    addDetectedVideo(streamUrl);
                }
            }
        }, "NativeMiniSniffer");

        miniBrowserWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                super.onProgressChanged(view, newProgress);
                if (browserProgressBar != null) {
                    browserProgressBar.setProgress(newProgress);
                    browserProgressBar.setVisibility(newProgress == 100 ? View.GONE : View.VISIBLE);
                }
            }
        });

        miniBrowserWebView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                if (browserUrlInput != null && !browserUrlInput.hasFocus()) {
                    browserUrlInput.setText(url);
                }
                try {
                    String host = Uri.parse(url).getHost();
                    if (host != null && !host.equalsIgnoreCase(lastMiniBrowserHost)) {
                        lastMiniBrowserHost = host;
                        detectedMediaUrls.clear();
                        updateSnifferButton();
                    }
                } catch (Exception ignored) {}
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String reqUrl = request.getUrl().toString();
                if (isSniffableVideoUrl(reqUrl)) {
                    addDetectedVideo(reqUrl);
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (browserUrlInput != null && !browserUrlInput.hasFocus()) {
                    browserUrlInput.setText(url);
                }

                // Inject DOM video & stream observer
                String js = "(function() {" +
                        "  function checkDomStreams() {" +
                        "    try {" +
                        "      var vids = document.querySelectorAll('video');" +
                        "      for (var i = 0; i < vids.length; i++) {" +
                        "        var s = vids[i].currentSrc || vids[i].src;" +
                        "        if (!s) { var sc = vids[i].querySelector('source'); if (sc) s = sc.src; }" +
                        "        if (s && s.startsWith('http') && !s.startsWith('blob:')) {" +
                        "          if (window.NativeMiniSniffer) window.NativeMiniSniffer.onStreamFound(s, document.title || 'Video');" +
                        "        }" +
                        "      }" +
                        "      var og = document.querySelector('meta[property=\"og:video\"]') || document.querySelector('meta[property=\"og:video:secure_url\"]');" +
                        "      if (og && og.content && og.content.startsWith('http')) {" +
                        "        if (window.NativeMiniSniffer) window.NativeMiniSniffer.onStreamFound(og.content, document.title || 'Video');" +
                        "      }" +
                        "    } catch(e) {}" +
                        "  }" +
                        "  checkDomStreams();" +
                        "  if (!window.__miniSniffIv) window.__miniSniffIv = setInterval(checkDomStreams, 2000);" +
                        "})();";
                view.evaluateJavascript(js, null);
            }
        });
    }

    private void hideKeyboard(View view) {
        if (view != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void navigateToMiniBrowserUrl(String query) {
        if (query == null || query.isEmpty()) return;
        String target = query;
        if (!target.startsWith("http://") && !target.startsWith("https://")) {
            if (target.contains(".") && !target.contains(" ")) {
                target = "https://" + target;
            } else {
                try {
                    target = "https://www.google.com/search?q=" + URLEncoder.encode(target, "UTF-8");
                } catch (Exception e) {
                    target = "https://www.google.com/search?q=" + target;
                }
            }
        }
        if (miniBrowserWebView != null) {
            miniBrowserWebView.loadUrl(target);
        }
    }

    private boolean isSniffableVideoUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        // Skip partial DASH segments (would save a broken/truncated video)
        if (u.contains("bytestart=") || u.contains("byteend=") || u.contains("range=")) {
            return false;
        }
        if (u.contains(".js") || u.contains(".css") || u.contains(".png") || u.contains(".jpg") ||
                u.contains(".jpeg") || u.contains(".gif") || u.contains(".webp") || u.contains(".svg") ||
                u.contains(".ico") || u.contains(".woff") || u.contains(".woff2") || u.contains(".ttf") ||
                u.contains("google-analytics") || u.contains("doubleclick") || u.contains("facebook.com/tr") ||
                u.contains("/ad/") || u.contains("pagead") || u.contains("/logging/") || u.contains("analytics")) {
            return false;
        }
        if (u.contains(".mp4") || u.contains(".m3u8") || u.contains(".webm") || u.contains(".mpd") || u.contains(".m4v") || u.contains(".mkv")) {
            return true;
        }
        if (u.contains("mime=video") || u.contains("video_dashinit") || u.contains("/videoplayback")) {
            return true;
        }
        if (u.contains("cdninstagram.com")) {
            return true;
        }
        if (u.contains("fbcdn.net")) {
            if (u.contains("/v/") || u.contains("video") || u.contains(".mp4") || u.contains("bytestart") ||
                    u.contains("oe=") || u.contains("t16.") || u.contains("t50.") || u.contains("t51.") ||
                    u.contains("t66.") || u.contains("/o1/")) {
                return true;
            }
        }
        if (u.contains("v.redd.it") || u.contains("tiktokcdn.com") || u.contains("tikwm.com") ||
                u.contains("twimg.com/video") || u.contains("video.twimg.com") ||
                u.contains("dailymotion.com/cdn") || u.contains("vimeocdn.com")) {
            return true;
        }
        return false;
    }

    private void addDetectedVideo(String streamUrl) {
        if (streamUrl == null || streamUrl.isEmpty()) return;
        if (!detectedMediaUrls.contains(streamUrl)) {
            detectedMediaUrls.add(streamUrl);
            mainHandler.post(this::updateSnifferButton);

            // Auto-download: first video stream found → trigger download after short delay
            // Cancel any previous pending auto-download
            if (autoDownloadRunnable != null) {
                mainHandler.removeCallbacks(autoDownloadRunnable);
            }
            autoDownloadRunnable = () -> {
                if (!detectedMediaUrls.isEmpty()) {
                    // Pick best stream: prefer .mp4 over .m3u8
                    String best = detectedMediaUrls.get(0);
                    for (String u : detectedMediaUrls) {
                        if (u.contains(".mp4") && !best.contains(".mp4")) { best = u; break; }
                    }
                    final String chosen = best;
                    String ext = chosen.contains(".mp3") ? ".mp3" : ".mp4";
                    String filename = "ZDownloader_" + System.currentTimeMillis() + ext;
                    triggerDownload(chosen, filename);

                    // Notify JS UI & auto-close mini-browser
                    mainHandler.post(() -> {
                        String js = "if (typeof showToast === 'function') showToast('\u2705 Video detect ho gayi! Download shuru ho rahi hai...');" +
                                "var card = document.getElementById('mProgCard'); if (card) card.classList.remove('show');";
                        webView.evaluateJavascript(js, null);
                        if (miniBrowserLayout != null && miniBrowserLayout.getVisibility() == View.VISIBLE) {
                            mainHandler.postDelayed(() -> closeMiniBrowser(), 1500);
                        }
                    });
                }
                autoDownloadRunnable = null;
            };
            // Wait 1.2 seconds to collect best stream, then auto-download
            mainHandler.postDelayed(autoDownloadRunnable, 1200);
        }
    }

    private void updateSnifferButton() {
        if (btnBrowserSniffer == null) return;
        int count = detectedMediaUrls.size();
        if (count > 0) {
            btnBrowserSniffer.setText("⚡ " + count + " Video" + (count > 1 ? "s" : "") + " Found • Tap to Download");
            btnBrowserSniffer.setVisibility(View.VISIBLE);
        } else {
            btnBrowserSniffer.setVisibility(View.GONE);
        }
    }

    private void showDetectedVideosDialog() {
        if (detectedMediaUrls.isEmpty()) {
            Toast.makeText(MainActivity.this, "No video stream detected yet. Play a video on this page!", Toast.LENGTH_SHORT).show();
            return;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(MainActivity.this);
        builder.setTitle("⚡ Detected Streams (" + detectedMediaUrls.size() + ")");

        String[] items = new String[detectedMediaUrls.size()];
        for (int i = 0; i < detectedMediaUrls.size(); i++) {
            String u = detectedMediaUrls.get(i);
            String label = "Stream #" + (i + 1) + " • ";
            if (u.contains(".m3u8")) label += "HLS Stream (.m3u8)";
            else if (u.contains(".mp3")) label += "Audio (.mp3)";
            else label += "Direct Video (.mp4)";
            items[i] = label;
        }

        builder.setItems(items, (dialog, which) -> {
            String chosen = detectedMediaUrls.get(which);
            String ext = chosen.contains(".mp3") ? ".mp3" : ".mp4";
            triggerDownload(chosen, "Browser_Video_" + System.currentTimeMillis() + ext);
        });

        builder.setPositiveButton("⬇️ Download Latest", (dialog, which) -> {
            String last = detectedMediaUrls.get(detectedMediaUrls.size() - 1);
            String ext = last.contains(".mp3") ? ".mp3" : ".mp4";
            triggerDownload(last, "Browser_Video_" + System.currentTimeMillis() + ext);
        });

        builder.setNeutralButton("📋 Copy Link", (dialog, which) -> {
            String last = detectedMediaUrls.get(detectedMediaUrls.size() - 1);
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Stream URL", last));
                Toast.makeText(MainActivity.this, "📋 Stream link copied to clipboard!", Toast.LENGTH_SHORT).show();
            }
        });

        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    public void showMiniBrowser(String url) {
        if (miniBrowserLayout != null) {
            miniBrowserLayout.setVisibility(View.VISIBLE);
            if (url != null && !url.trim().isEmpty()) {
                navigateToMiniBrowserUrl(url.trim());
            } else {
                if (miniBrowserWebView != null && (miniBrowserWebView.getUrl() == null || miniBrowserWebView.getUrl().isEmpty())) {
                    miniBrowserWebView.loadUrl("https://www.google.com");
                }
            }
        }
    }

    public void closeMiniBrowser() {
        if (miniBrowserLayout != null) {
            miniBrowserLayout.setVisibility(View.GONE);
        }
        detectedMediaUrls.clear();
        lastMiniBrowserHost = "";
        // Cancel any pending auto-download
        if (autoDownloadRunnable != null) {
            mainHandler.removeCallbacks(autoDownloadRunnable);
            autoDownloadRunnable = null;
        }
        updateSnifferButton();
        if (webView != null) {
            webView.evaluateJavascript("if (typeof onMiniBrowserClosed === 'function') onMiniBrowserClosed();", null);
        }
    }

    @Override
    public void onBackPressed() {
        if (miniBrowserLayout != null && miniBrowserLayout.getVisibility() == View.VISIBLE) {
            if (miniBrowserWebView != null && miniBrowserWebView.canGoBack()) {
                miniBrowserWebView.goBack();
            } else {
                closeMiniBrowser();
            }
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        destroySniffer();
        if (miniBrowserWebView != null) {
            miniBrowserWebView.stopLoading();
            miniBrowserWebView.destroy();
            miniBrowserWebView = null;
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}

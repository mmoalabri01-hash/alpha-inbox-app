package com.alpha.inbox;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.util.Collections;

/**
 * alpha Inbox — standalone Android app.
 *
 * Loads the alpha inbox Worker inside the app's own WebView (no browser UI)
 * and bridges the Web Notification API used by inbox v7 to real Android
 * notifications, so the "تفعيل الإشعارات" bell works inside the app.
 *
 * Background polling runs in AlphaPollService, so new messages still trigger
 * notifications when the app is minimized or swiped away.
 */
public class MainActivity extends Activity {

    static final String START_URL = "https://alpha-form-to-discord.mmoalabri01.workers.dev/";
    static final String HOST = "alpha-form-to-discord.mmoalabri01.workers.dev";
    static final String CHANNEL_ID = Notify.CHANNEL_ID;
    static final int REQ_NOTIFICATIONS = Notify.REQ_NOTIFICATIONS;

    private static volatile boolean appVisible = false;

    private WebView webView;
    private SharedPreferences prefs;

    static boolean isAppVisible() {
        return appVisible;
    }

    // Injected at document start (before the page's own scripts run) so the
    // inbox page sees a standard Notification API backed by native Android
    // notifications through the AlphaNotify JavaScript bridge.
    private static final String SHIM_JS =
        "(function(){" +
        "  if (!window.AlphaNotify || window.__alphaNotifyShim) return;" +
        "  window.__alphaNotifyShim = true;" +
        "  function perm(){ try { return window.AlphaNotify.getPermission() || 'default'; } catch (e) { return 'default'; } }" +
        "  function ANotify(title, options){" +
        "    options = options || {};" +
        "    this.title = String(title == null ? '' : title);" +
        "    this.body = String(options.body == null ? '' : options.body);" +
        "    this.tag = String(options.tag == null ? '' : options.tag);" +
        "    this.onclick = null;" +
        "    try { window.AlphaNotify.show(this.title, this.body, this.tag); } catch (e) {}" +
        "  }" +
        "  ANotify.permission = perm();" +
        "  ANotify.requestPermission = function(){" +
        "    return new Promise(function(resolve){" +
        "      var p = perm();" +
        "      if (p === 'granted') { ANotify.permission = 'granted'; resolve('granted'); return; }" +
        "      if (p === 'denied') { ANotify.permission = 'denied'; resolve('denied'); return; }" +
        "      window.__alphaNotifyResolve = function(ok){" +
        "        ANotify.permission = ok ? 'granted' : 'denied';" +
        "        try { delete window.__alphaNotifyResolve; } catch (e) { window.__alphaNotifyResolve = undefined; }" +
        "        resolve(ANotify.permission);" +
        "      };" +
        "      try { window.AlphaNotify.requestPermission(); } catch (e) { window.__alphaNotifyResolve(false); }" +
        "    });" +
        "  };" +
        "  try {" +
        "    Object.defineProperty(window, 'Notification', { value: ANotify, writable: true, configurable: true });" +
        "  } catch (e) { window.Notification = ANotify; }" +
        "})();";

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("alpha_inbox", MODE_PRIVATE);

        getWindow().setStatusBarColor(Color.parseColor("#04070F"));
        getWindow().setNavigationBarColor(Color.parseColor("#04070F"));
        Notify.createChannels(this);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#04070F"));

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUserAgentString(s.getUserAgentString() + " alphaInboxApp/1.1");

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        // Native bridge for notifications + background service control.
        webView.addJavascriptInterface(new NotifyBridge(), "AlphaNotify");

        // Inject the Notification shim before any page script executes.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                WebViewCompat.addDocumentStartJavaScript(
                    webView, SHIM_JS, Collections.singleton("*")
                );
            } catch (Throwable ignored) { /* older WebView: bell stays hidden */ }
        }

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri == null) return false;
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
                String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
                // Keep inbox navigation inside the app.
                if (("https".equals(scheme) || "http".equals(scheme)) && HOST.equals(host)) {
                    return false;
                }
                // Everything else opens in the default handler (browser / mail / dialer).
                if ("http".equals(scheme) || "https".equals(scheme)
                        || "mailto".equals(scheme) || "tel".equals(scheme)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (Throwable ignored) { /* no handler */ }
                }
                return true;
            }
        });

        setContentView(webView);
        webView.loadUrl(START_URL);
    }

    @Override
    protected void onResume() {
        super.onResume();
        appVisible = true;
        syncPagePermission();
        startPollServiceIfAllowed();
    }

    @Override
    protected void onPause() {
        appVisible = false;
        try { CookieManager.getInstance().flush(); } catch (Throwable ignored) {}
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // Tapping a notification brings the app forward and refreshes the inbox.
        if (webView != null) webView.reload();
    }

    // ---------- notification plumbing ----------

    private String permissionState() {
        if (Notify.hasPermission(this)) return "granted";
        if (Build.VERSION.SDK_INT >= 33) {
            boolean runtime = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
            // Runtime allowed but notifications/channel disabled in system settings.
            if (runtime) return "denied";
            boolean asked = prefs.getBoolean("notif_asked", false);
            if (asked && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                return "denied";
            }
            return "default";
        }
        // Android < 13 with notifications turned off in system settings.
        return "denied";
    }

    private void syncPagePermission() {
        if (webView == null) return;
        String state = permissionState();
        webView.evaluateJavascript(
            "window.__alphaSetNotifyPermission && window.__alphaSetNotifyPermission('" + state + "')",
            null
        );
    }

    private void openNotificationSettings() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 26) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent.setData(Uri.parse("package:" + getPackageName()));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable ignored) { /* settings screen unavailable */ }
    }

    private void startPollServiceIfAllowed() {
        if (!prefs.getBoolean("bg_poll", true)) return;
        if (!Notify.hasPermission(this)) return;
        try {
            Intent svc = new Intent(this, AlphaPollService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        } catch (Throwable ignored) { /* background start blocked */ }
    }

    private void stopPollService() {
        try { stopService(new Intent(this, AlphaPollService.class)); } catch (Throwable ignored) {}
    }

    private void deliverPermissionResult(boolean ok) {
        if (webView == null) return;
        webView.evaluateJavascript(
            "window.__alphaNotifyResolve && window.__alphaNotifyResolve(" + (ok ? "true" : "false") + ")",
            null
        );
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS) {
            boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            deliverPermissionResult(ok);
            if (ok) startPollServiceIfAllowed();
            syncPagePermission();
        }
    }

    private void postNotification(String title, String body, String tag) {
        Notify.show(this, title, body, tag);
    }

    private class NotifyBridge {
        @JavascriptInterface
        public String getPermission() {
            return permissionState();
        }

        @JavascriptInterface
        public void requestPermission() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (Notify.hasPermission(MainActivity.this)) {
                        deliverPermissionResult(true);
                        startPollServiceIfAllowed();
                        return;
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        boolean runtime = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                            == PackageManager.PERMISSION_GRANTED;
                        boolean asked = prefs.getBoolean("notif_asked", false);
                        if (runtime || (asked && !shouldShowRequestPermissionRationale(
                                Manifest.permission.POST_NOTIFICATIONS))) {
                            Toast.makeText(MainActivity.this,
                                "الإشعارات محظورة — فعّلها من إعدادات التطبيق", Toast.LENGTH_LONG).show();
                            deliverPermissionResult(false);
                            syncPagePermission();
                            openNotificationSettings();
                            return;
                        }
                        prefs.edit().putBoolean("notif_asked", true).apply();
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
                    } else {
                        Toast.makeText(MainActivity.this,
                            "فعّل الإشعارات من إعدادات الجهاز", Toast.LENGTH_LONG).show();
                        deliverPermissionResult(false);
                        syncPagePermission();
                        openNotificationSettings();
                    }
                }
            });
        }

        @JavascriptInterface
        public void show(final String title, final String body, final String tag) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    postNotification(title, body, tag);
                }
            });
        }

        @JavascriptInterface
        public void setEnabled(final boolean on) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    boolean was = prefs.getBoolean("bg_poll", true);
                    prefs.edit().putBoolean("bg_poll", on).apply();
                    if (on) {
                        startPollServiceIfAllowed();
                    } else {
                        stopPollService();
                    }
                    // Re-enabling starts fresh so old messages don't notify retroactively.
                    if (on && !was) {
                        prefs.edit().putBoolean("bg_seen_init", false).remove("bg_seen").apply();
                    }
                }
            });
        }

        @JavascriptInterface
        public void openSettings() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    openNotificationSettings();
                }
            });
        }
    }
}

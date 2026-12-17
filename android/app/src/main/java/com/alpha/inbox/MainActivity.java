package com.alpha.inbox;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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
 */
public class MainActivity extends Activity {

    static final String START_URL = "https://alpha-form-to-discord.mmoalabri01.workers.dev/";
    static final String HOST = "alpha-form-to-discord.mmoalabri01.workers.dev";
    static final String CHANNEL_ID = "alpha_inbox";
    static final int REQ_NOTIFICATIONS = 1001;
    static final int NOTIFY_BASE_ID = 4100;

    private WebView webView;
    private SharedPreferences prefs;
    private int notifySeq = 0;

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
        createChannel();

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
        s.setUserAgentString(s.getUserAgentString() + " alphaInboxApp/1.0");

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        // Native bridge for notifications.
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

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "رسائل alpha", NotificationManager.IMPORTANCE_HIGH
            );
            ch.setDescription("إشعارات الرسائل الجديدة في صندوق alpha");
            ch.enableLights(true);
            ch.setLightColor(Color.parseColor("#22D3EE"));
            ch.enableVibration(true);
            ch.setShowBadge(true);
            nm.createNotificationChannel(ch);
        }
    }

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        }
        if (Build.VERSION.SDK_INT >= 24) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            return nm == null || nm.areNotificationsEnabled();
        }
        return true;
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
        }
    }

    private void postNotification(String title, String body, String tag) {
        if (!hasNotificationPermission()) return;
        createChannel();

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent, flags);

        String safeTitle = (title == null || title.trim().isEmpty()) ? "رسالة جديدة — alpha" : title;
        String safeBody = body == null ? "" : body;

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        b.setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(safeTitle)
            .setContentText(safeBody)
            .setStyle(new Notification.BigTextStyle().bigText(safeBody))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis());
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH);
            b.setDefaults(Notification.DEFAULT_ALL);
        }

        int id;
        if (tag == null || tag.isEmpty()) {
            id = NOTIFY_BASE_ID + (notifySeq++ % 1000);
        } else {
            id = tag.hashCode() & 0x7fffffff;
            if (id == 0) id = NOTIFY_BASE_ID;
        }
        try {
            nm.notify(id, b.build());
        } catch (Throwable ignored) { /* notification blocked */ }
    }

    private class NotifyBridge {
        @JavascriptInterface
        public String getPermission() {
            if (hasNotificationPermission()) return "granted";
            if (Build.VERSION.SDK_INT >= 33) {
                boolean asked = prefs.getBoolean("notif_asked", false);
                if (asked && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    return "denied";
                }
                return "default";
            }
            // Android < 13 with notifications turned off in system settings.
            return "denied";
        }

        @JavascriptInterface
        public void requestPermission() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (hasNotificationPermission()) {
                        deliverPermissionResult(true);
                        return;
                    }
                    if (Build.VERSION.SDK_INT >= 33) {
                        boolean asked = prefs.getBoolean("notif_asked", false);
                        if (asked && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                            Toast.makeText(MainActivity.this,
                                "الإشعارات محظورة — فعّلها من إعدادات التطبيق", Toast.LENGTH_LONG).show();
                            deliverPermissionResult(false);
                            return;
                        }
                        prefs.edit().putBoolean("notif_asked", true).apply();
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
                    } else {
                        Toast.makeText(MainActivity.this,
                            "فعّل الإشعارات من إعدادات الجهاز", Toast.LENGTH_LONG).show();
                        deliverPermissionResult(false);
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
    }
}

package com.alpha.inbox;

import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Foreground service that polls the inbox feed in the background and posts a
 * native Android notification when a new unreplied message arrives — even when
 * the app is minimized or swiped away.
 */
public class AlphaPollService extends Service {

    static final String HOST_URL = "https://alpha-form-to-discord.mmoalabri01.workers.dev/";
    static final String API_URL = "https://alpha-form-to-discord.mmoalabri01.workers.dev/inbox.json";
    static final long INTERVAL_MS = 30000L;

    private volatile boolean running = false;
    private Thread worker;
    private Handler mainHandler;

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        Notify.createChannels(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notify.createChannels(this);
        try {
            startForeground(Notify.SERVICE_NOTIFY_ID, Notify.buildServiceNotification(this));
        } catch (Throwable ignored) { /* if blocked, still try polling */ }
        if (!running) {
            running = true;
            worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    loop();
                }
            }, "alpha-poll");
            worker.start();
        }
        return START_STICKY;
    }

    private void loop() {
        while (running) {
            try {
                SharedPreferences sp = getSharedPreferences("alpha_inbox", MODE_PRIVATE);
                boolean enabled = sp.getBoolean("bg_poll", true);
                if (!enabled || !Notify.hasPermission(this)) {
                    stopSelf();
                    break;
                }
                pollOnce();
            } catch (Throwable ignored) { /* keep polling */ }
            try {
                Thread.sleep(INTERVAL_MS);
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    private String readCookie() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try { return CookieManager.getInstance().getCookie(HOST_URL); } catch (Throwable t) { return null; }
        }
        final String[] out = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    out[0] = CookieManager.getInstance().getCookie(HOST_URL);
                } catch (Throwable ignored) {
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(6, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return out[0];
    }

    private void pollOnce() {
        String cookie = readCookie();
        if (cookie == null || !cookie.contains("alpha_auth=")) return; // not logged in yet

        HttpURLConnection conn = null;
        try {
            URL url = new URL(API_URL);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Cookie", cookie);
            conn.setRequestProperty("Cache-Control", "no-cache");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "alphaInboxApp/1.1 (Android background)");
            int code = conn.getResponseCode();
            if (code != 200) return;

            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();

            JSONObject data = new JSONObject(bos.toString("UTF-8"));
            if (!data.optBoolean("ok", false)) return;
            JSONArray items = data.optJSONArray("items");
            if (items == null) return;

            SharedPreferences sp = getSharedPreferences("alpha_inbox", MODE_PRIVATE);
            Set<String> stored = sp.getStringSet("bg_seen", Collections.<String>emptySet());
            Set<String> seen = new HashSet<String>(stored);
            boolean initialized = sp.getBoolean("bg_seen_init", false);
            boolean changed = false;

            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) continue;
                String key = it.optString("key", "");
                if (key.isEmpty() || seen.contains(key)) continue;
                seen.add(key);
                changed = true;
                boolean replied = it.optBoolean("replied", false);
                if (initialized && !replied && !MainActivity.isAppVisible()) {
                    String name = it.optString("name", "ضيف alpha");
                    String notes = it.optString("notes", "").replaceAll("\\s+", " ").trim();
                    if (notes.length() > 120) notes = notes.substring(0, 120) + "…";
                    String body = notes.isEmpty() ? (name + " أرسل رسالة جديدة") : (name + ": " + notes);
                    Notify.show(this, "رسالة جديدة — alpha", body, key);
                }
            }

            if (!initialized) {
                sp.edit().putStringSet("bg_seen", seen).putBoolean("bg_seen_init", true).apply();
            } else if (changed) {
                // Keep the stored key set bounded to messages that still exist.
                Set<String> current = new HashSet<String>();
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.optJSONObject(i);
                    if (it != null) current.add(it.optString("key", ""));
                }
                seen.retainAll(current);
                sp.edit().putStringSet("bg_seen", seen).apply();
            }
        } catch (Throwable ignored) {
            /* offline / server hiccup: try again on the next cycle */
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        if (worker != null) worker.interrupt();
        try { stopForeground(true); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

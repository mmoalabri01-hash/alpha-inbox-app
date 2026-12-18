package com.alpha.inbox;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;

/**
 * Shared notification helpers used by both the UI (MainActivity) and the
 * background polling service (AlphaPollService).
 */
final class Notify {

    static final String CHANNEL_ID = "alpha_inbox";
    static final String SERVICE_CHANNEL_ID = "alpha_service";
    static final int REQ_NOTIFICATIONS = 1001;
    static final int NOTIFY_BASE_ID = 4100;
    static final int SERVICE_NOTIFY_ID = 4001;

    private Notify() {}

    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        NotificationChannel msg = new NotificationChannel(
            CHANNEL_ID, "رسائل alpha", NotificationManager.IMPORTANCE_HIGH
        );
        msg.setDescription("إشعارات الرسائل الجديدة في صندوق alpha");
        msg.enableLights(true);
        msg.setLightColor(Color.parseColor("#22D3EE"));
        msg.enableVibration(true);
        msg.setShowBadge(true);
        nm.createNotificationChannel(msg);

        NotificationChannel svc = new NotificationChannel(
            SERVICE_CHANNEL_ID, "خدمة الإشعارات في الخلفية", NotificationManager.IMPORTANCE_LOW
        );
        svc.setDescription("تبقى نشطة لفحص الرسائل الجديدة وإشعارك حتى عند إغلاق التطبيق");
        svc.setShowBadge(false);
        svc.enableLights(false);
        svc.enableVibration(false);
        svc.setSound(null, null);
        nm.createNotificationChannel(svc);
    }

    static boolean hasPermission(Context c) {
        if (Build.VERSION.SDK_INT >= 33
                && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = nm.getNotificationChannel(CHANNEL_ID);
            if (ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        }
        return true;
    }

    private static PendingIntent openAppIntent(Context c) {
        Intent intent = new Intent(c, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(c, 0, intent, flags);
    }

    static void show(Context c, String title, String body, String tag) {
        if (!hasPermission(c)) return;
        createChannels(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        String safeTitle = (title == null || title.trim().isEmpty()) ? "رسالة جديدة — alpha" : title;
        String safeBody = body == null ? "" : body;

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(c, CHANNEL_ID);
        } else {
            b = new Notification.Builder(c);
        }
        b.setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(safeTitle)
            .setContentText(safeBody)
            .setStyle(new Notification.BigTextStyle().bigText(safeBody))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(c))
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis());
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH);
            b.setDefaults(Notification.DEFAULT_ALL);
        }

        int id;
        if (tag == null || tag.isEmpty()) {
            id = NOTIFY_BASE_ID + (int) (System.currentTimeMillis() % 1000);
        } else {
            id = tag.hashCode() & 0x7fffffff;
            if (id == 0 || id == SERVICE_NOTIFY_ID) id = NOTIFY_BASE_ID;
        }
        try {
            nm.notify(id, b.build());
        } catch (Throwable ignored) { /* notification blocked */ }
    }

    static Notification buildServiceNotification(Context c) {
        createChannels(c);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(c, SERVICE_CHANNEL_ID);
        } else {
            b = new Notification.Builder(c);
        }
        b.setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle("رسائل alpha")
            .setContentText("الإشعارات تعمل في الخلفية لفحص الرسائل الجديدة")
            .setContentIntent(openAppIntent(c))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false);
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_LOW);
        }
        return b.build();
    }
}

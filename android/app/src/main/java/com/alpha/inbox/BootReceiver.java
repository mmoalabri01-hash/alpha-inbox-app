package com.alpha.inbox;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** Restarts the background polling service after the device reboots. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        SharedPreferences prefs = context.getSharedPreferences("alpha_inbox", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("bg_poll", true)) return;
        if (!Notify.hasPermission(context)) return;
        try {
            Notify.createChannels(context);
            Intent svc = new Intent(context, AlphaPollService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
        } catch (Throwable ignored) { /* system may block background start */ }
    }
}

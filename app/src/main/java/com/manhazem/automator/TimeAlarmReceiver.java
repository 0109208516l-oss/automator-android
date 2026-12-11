package com.manhazem.automator;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * The system's alarms land here: the exact one for a time rule, and the five-minute safety read. It only
 * wakes the service for that one thing; nothing polls.
 */
public class TimeAlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        try {
            Intent svc = new Intent(context, WatchService.class);
            svc.setAction(intent.getAction() == null ? WatchService.ACTION_TIME_RULE : intent.getAction());
            svc.putExtra(WatchService.EXTRA_RULE_ID, intent.getStringExtra(WatchService.EXTRA_RULE_ID));
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc);
            else context.startService(svc);
        } catch (Throwable ignored) {
        }
    }
}

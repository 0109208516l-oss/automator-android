package com.manhazem.automator;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * The system's alarm for a time rule lands here. It only wakes the service for that one rule; there is
 * no timer and nothing to poll.
 */
public class TimeAlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        try {
            Intent svc = new Intent(context, WatchService.class);
            svc.setAction(WatchService.ACTION_TIME_RULE);
            svc.putExtra(WatchService.EXTRA_RULE_ID, intent.getStringExtra(WatchService.EXTRA_RULE_ID));
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc);
            else context.startService(svc);
        } catch (Throwable ignored) {
        }
    }
}

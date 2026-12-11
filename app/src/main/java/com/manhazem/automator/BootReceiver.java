package com.manhazem.automator;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** After a reboot the rules keep working: the watcher is started again if it was on. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        RuleStore store = new RuleStore(context);
        if (!store.watchOn()) return;
        Intent svc = new Intent(context, WatchService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc);
            else context.startService(svc);
        } catch (Throwable ignored) {
        }
    }
}

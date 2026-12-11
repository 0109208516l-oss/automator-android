package com.manhazem.automator;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.database.Cursor;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.CallLog;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * The watcher. A foreground service so Android keeps it alive: it listens to the battery and the
 * charger, watches the call log for missed calls, and ticks once a minute for the time rules.
 */
public class WatchService extends Service {
    public static final String ACTION_RULES_CHANGED = "com.manhazem.automator.RULES_CHANGED";
    public static final String ACTION_USER_START = "com.manhazem.automator.USER_START";

    public static final String CHANNEL_ID = "watch";
    public static final int NOTIF_ID = 41;

    private RuleStore store;
    private HandlerThread worker;
    private Handler bg;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private int battery = -1;
    private boolean charging = false;
    private boolean chargingKnown = false;
    private String lastCallId = "";
    private ContentObserver callObserver;
    private boolean ticking = false;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            int level = intent.getIntExtra("level", -1);
            int scale = intent.getIntExtra("scale", 100);
            int plugged = intent.getIntExtra("plugged", 0);
            int pct = RuleEngine.percent(level, scale);
            if (pct >= 0) battery = pct;
            charging = plugged != 0;
            chargingKnown = true;
            evaluate();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        store = new RuleStore(this);
        worker = new HandlerThread("rules");
        worker.start();
        bg = new Handler(worker.getLooper());
        createChannel();
        startForeground(NOTIF_ID, buildNotification());
        IntentFilter batteryFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(batteryReceiver, batteryFilter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(batteryReceiver, batteryFilter);
        watchCallLog();
        refreshTicking();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_RULES_CHANGED.equals(action)) {
            refreshTicking();
        } else if (!ACTION_USER_START.equals(action) && store.watchOn()) {
            // no action means the system restarted us after killing the service: tell him once
            store.markSystemRestart();
        }
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public void onDestroy() {
        try { unregisterReceiver(batteryReceiver); } catch (Throwable ignored) { }
        if (callObserver != null) {
            try { getContentResolver().unregisterContentObserver(callObserver); } catch (Throwable ignored) { }
        }
        ticking = false;
        if (worker != null) worker.quitSafely();
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "المراقبة", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("بيقعد شغال عشان القواعد تشتغل لوحدها");
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        b.setContentTitle("مهام الموبايل شغالة")
                .setContentText("مستني القواعد اللي ظبطتها")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setOngoing(true)
                .setContentIntent(pi);
        return b.build();
    }

    /**
     * The clock sweep is the only polling left, and it exists only for time rules: battery, charger and
     * missed calls all arrive as events. With no time rule the service wakes for nothing, so it stops.
     */
    private void refreshTicking() {
        final boolean needed = hasTimeRule();
        ui.post(new Runnable() {
            @Override public void run() {
                if (needed && !ticking) startTicking();
                else if (!needed) ticking = false;
            }
        });
    }

    private boolean hasTimeRule() {
        for (Rule r : store.load()) if (Rule.TIME.equals(r.trigger) && r.enabled) return true;
        return false;
    }

    private void startTicking() {
        ticking = true;
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (!ticking) return;
                if (!hasTimeRule()) { ticking = false; return; }
                evaluateTime();
                ui.postDelayed(this, 30000);
            }
        }, 5000);
    }

    private void watchCallLog() {
        try {
            callObserver = new ContentObserver(ui) {
                @Override public void onChange(boolean selfChange) {
                    checkMissedCall();
                }
            };
            getContentResolver().registerContentObserver(CallLog.Calls.CONTENT_URI, true, callObserver);
            checkMissedCall();
        } catch (Throwable ignored) {
        }
    }

    private void checkMissedCall() {
        try {
            Cursor c = getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls._ID, CallLog.Calls.NUMBER},
                    CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE, null,
                    CallLog.Calls.DATE + " DESC");
            if (c == null) return;
            try {
                if (c.moveToFirst()) {
                    String id = c.getString(0);
                    String number = c.getString(1);
                    if (lastCallId.isEmpty()) {
                        lastCallId = id;   // first look after start: do not fire on old calls
                        return;
                    }
                    if (!id.equals(lastCallId)) {
                        lastCallId = id;
                        evaluateMissedCall(number, id);
                    }
                }
            } finally {
                c.close();
            }
        } catch (Throwable ignored) {
        }
    }

    // ---- rule evaluation ----

    private RuleEngine.Snapshot snapshot() {
        Calendar cal = Calendar.getInstance();
        String today = String.format("%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
        int minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        RuleEngine.Snapshot s = new RuleEngine.Snapshot().at(System.currentTimeMillis(), today, minute);
        if (battery >= 0) s.battery(battery, charging);
        s.activeSubs = Sims.ids(this);   // null when we cannot read them: then we do not block anything
        return s;
    }

    private void evaluate() {
        runWith(snapshot());
    }

    /** Only the time rules need the clock; the others arrive as events. */
    private void evaluateTime() {
        bg.post(new Runnable() {
            @Override public void run() {
                List<Rule> all = store.load();
                List<Rule> timeRules = new ArrayList<>();
                for (Rule r : all) if (Rule.TIME.equals(r.trigger)) timeRules.add(r);
                if (timeRules.isEmpty()) {
                    ticking = false;
                    return;
                }
                RuleEngine.runAll(timeRules, snapshot(), new RuleEngine.Executor() {
                    @Override public String run(Rule rule) {
                        String err = Actions.run(WatchService.this, rule);
                        notifyRule(rule, err);
                        return err;
                    }
                }, System.currentTimeMillis());
                store.save(all);
            }
        });
    }

    private void evaluateMissedCall(String number, String id) {
        RuleEngine.Snapshot s = snapshot().missedCall(number, id);
        runWith(s);
    }

    private void runWith(final RuleEngine.Snapshot s) {
        bg.post(new Runnable() {
            @Override public void run() {
                List<Rule> rules = store.load();
                RuleEngine.runAll(rules, s, new RuleEngine.Executor() {
                    @Override public String run(Rule rule) {
                        String err = Actions.run(WatchService.this, rule);
                        notifyRule(rule, err);
                        return err;
                    }
                }, System.currentTimeMillis());
                store.save(rules);   // the decisions moved state inside the rules
            }
        });
    }

    private void notifyRule(Rule r, String err) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        b.setContentTitle("قاعدة اشتغلت")
                .setContentText(err == null ? r.describe() : "مقدرتش: " + err)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setAutoCancel(true);
        try { nm.notify((int) (System.currentTimeMillis() % 100000), b.build()); } catch (Throwable ignored) { }
    }
}

package com.manhazem.automator;

import android.app.AlarmManager;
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
 * The watcher. It does nothing between events:
 * battery and charger come from the platform's own battery broadcast, missed calls from a call-log
 * observer that is only registered when a rule needs it, and a time rule is an exact alarm that the
 * system fires at the chosen minute. On top of that one inexact alarm wakes us every five minutes to read
 * the level once as a safety net, in case a broadcast was missed. There is no sweeping timer in here.
 */
public class WatchService extends Service {

    public static final String ACTION_RULES_CHANGED = "com.manhazem.automator.RULES_CHANGED";
    public static final String ACTION_USER_START = "com.manhazem.automator.USER_START";
    public static final String ACTION_TIME_RULE = "com.manhazem.automator.TIME_RULE";
    public static final String ACTION_CADENCE = "com.manhazem.automator.CADENCE";
    public static final String EXTRA_RULE_ID = "ruleId";

    public static final String CHANNEL_ID = "watch";
    static final String BATT_TAG = "AutomatorBatt";
    private static final int NOTIF_ID = 41;

    private RuleStore store;
    private HandlerThread worker;
    private Handler bg;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private int battery = -1;
    private boolean charging = false;
    private boolean chargingKnown = false;
    private boolean full = false;          // the phone says charging is finished
    private int lastLevel = -99;          // -99 = nothing seen yet
    private Boolean lastPlugged = null;
    private Boolean lastFull = null;
    private String lastCallId = "";
    private ContentObserver callObserver;
    private boolean watchingCalls = false;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            int pct = RuleEngine.percent(intent.getIntExtra("level", -1), intent.getIntExtra("scale", 100));
            if (pct < 0) return;
            boolean plugged = intent.getIntExtra("plugged", 0) != 0;
            int status = intent.getIntExtra("status", 1);
            applyBattery(pct, plugged, RuleEngine.chargingComplete(status, plugged, pct), true);
        }
    };

    /**
     * @param fromBroadcast true when the platform told us something changed; false for the five-minute
     *                      safety read, which must not fire a rule the broadcast already handled.
     */
    private void applyBattery(int pct, boolean plugged, boolean complete, boolean fromBroadcast) {
        battery = pct;
        charging = plugged;
        full = complete;
        chargingKnown = true;
        android.util.Log.i(BATT_TAG, "saw level " + pct + "% plugged=" + plugged + " chargingComplete=" + complete
                + " fromBroadcast=" + fromBroadcast);
        boolean first = lastLevel == -99 && lastPlugged == null;
        boolean changed = pct != lastLevel || lastPlugged == null || plugged != lastPlugged
                || lastFull == null || complete != lastFull;
        lastLevel = pct;
        lastPlugged = plugged;
        lastFull = complete;
        if (first) {                              // the sticky broadcast tells us where we start
            primeRules();
            return;
        }
        if (fromBroadcast && !changed) return;
        evaluate(new RuleFilter() {
            @Override public boolean keep(Rule r) {
                return Rule.BATTERY_BELOW.equals(r.trigger) || Rule.BATTERY_ABOVE.equals(r.trigger)
                        || Rule.CHARGER_ON.equals(r.trigger) || Rule.CHARGER_OFF.equals(r.trigger);
            }
        });
    }

    /** The safety read: one sticky battery read, no listener, no wake lock. */
    private void readBatteryOnce() {
        try {
            Intent i = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i == null) return;
            int pct = RuleEngine.percent(i.getIntExtra("level", -1), i.getIntExtra("scale", 100));
            if (pct < 0) return;
            boolean plugged = i.getIntExtra("plugged", 0) != 0;
            applyBattery(pct, plugged, RuleEngine.chargingComplete(i.getIntExtra("status", 1), plugged, pct), false);
        } catch (Throwable ignored) {
        }
    }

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
        refreshWiring();
        scheduleCadence();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_RULES_CHANGED.equals(action)) {
            refreshWiring();
        } else if (ACTION_TIME_RULE.equals(action)) {
            runTimeRule(intent.getStringExtra(EXTRA_RULE_ID));
        } else if (ACTION_CADENCE.equals(action)) {
            readBatteryOnce();
        } else if (!ACTION_USER_START.equals(action) && store.watchOn()) {
            // no action means the system restarted us after killing the service: tell him once
            store.markSystemRestart();
            refreshWiring();
        }
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public void onDestroy() {
        try { unregisterReceiver(batteryReceiver); } catch (Throwable ignored) { }
        stopWatchingCalls();
        try { cancelCadence(); } catch (Throwable ignored) { }
        if (worker != null) worker.quitSafely();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- wiring

    /** Registers exactly the listeners the current rules need, and nothing else. */
    private void refreshWiring() {
        primeRules();
        if (needsCalls()) startWatchingCalls();
        else stopWatchingCalls();
        scheduleTimeRules();
    }

    /** One inexact alarm every five minutes: a short safety read, not a sweep. */
    private void scheduleCadence() {
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = cadenceAlarm();
        am.cancel(pi);
        long every = 5L * 60L * 1000L;
        long first = System.currentTimeMillis() + every;
        try {
            am.setInexactRepeating(AlarmManager.RTC, first, every, pi);
        } catch (Throwable t) {
            try { am.set(AlarmManager.RTC, first, pi); } catch (Throwable ignored) { }
        }
    }

    private void cancelCadence() {
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am == null) return;
        am.cancel(cadenceAlarm());
    }

    private PendingIntent cadenceAlarm() {
        Intent i = new Intent(this, TimeAlarmReceiver.class);
        i.setAction(ACTION_CADENCE);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(this, 7001, i, flags);
    }

    /**
     * Gives every rule the reading it starts from, so the next real event (the charger going in, the level
     * dropping) counts as a change and not as the starting point.
     */
    private void primeRules() {
        try {
            List<Rule> all = store.load();
            RuleEngine.Snapshot s = snapshot();
            for (Rule r : all) RuleEngine.prime(r, s);
            store.save(all);
        } catch (Throwable ignored) {
        }
    }

    private boolean needsCalls() {
        for (Rule r : store.load()) if (r.enabled && Rule.MISSED_CALL.equals(r.trigger)) return true;
        return false;
    }

    private void startWatchingCalls() {
        if (watchingCalls) return;
        try {
            callObserver = new ContentObserver(ui) {
                @Override public void onChange(boolean selfChange) {
                    checkMissedCall();
                }
            };
            getContentResolver().registerContentObserver(CallLog.Calls.CONTENT_URI, true, callObserver);
            watchingCalls = true;
            checkMissedCall();          // learn the newest call without firing on it
        } catch (Throwable ignored) {
        }
    }

    private void stopWatchingCalls() {
        if (!watchingCalls || callObserver == null) return;
        try { getContentResolver().unregisterContentObserver(callObserver); } catch (Throwable ignored) { }
        watchingCalls = false;
        callObserver = null;
    }

    /** One exact alarm per time rule, at the minute he chose. Nothing polls the clock. */
    private void scheduleTimeRules() {
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am == null) return;
        for (Rule r : store.load()) {
            PendingIntent pi = timeAlarm(r.id);
            am.cancel(pi);
            if (!r.enabled || !Rule.TIME.equals(r.trigger)) continue;
            long at = nextTime(r.minuteOfDay);
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                }
            } catch (Throwable t) {
                try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); } catch (Throwable ignored) { }
            }
        }
    }

    private PendingIntent timeAlarm(String ruleId) {
        Intent i = new Intent(this, TimeAlarmReceiver.class);
        i.setAction(ACTION_TIME_RULE);
        i.putExtra(EXTRA_RULE_ID, ruleId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(this, ruleId.hashCode(), i, flags);
    }

    /** The next time that minute comes round, today or tomorrow. */
    static long nextTime(int minuteOfDay) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        c.set(Calendar.MINUTE, minuteOfDay % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1);
        return c.getTimeInMillis();
    }

    // ---------------------------------------------------------------- running rules

    private interface RuleFilter {
        boolean keep(Rule r);
    }

    private void evaluate(final RuleFilter filter) {
        bg.post(new Runnable() {
            @Override public void run() {
                List<Rule> all = store.load();
                List<Rule> wanted = new ArrayList<>();
                for (Rule r : all) if (filter.keep(r)) wanted.add(r);
                if (wanted.isEmpty()) return;
                for (Rule r : wanted) {
                    android.util.Log.i(BATT_TAG, "checking rule " + r.trigger + " " + r.pct + "% at " + battery
                            + "% armed=" + r.armed + " primed=" + r.primed);
                }
                RuleEngine.runAll(wanted, snapshot(), executor(), System.currentTimeMillis());
                store.save(all);
            }
        });
    }

    private RuleEngine.Executor executor() {
        return new RuleEngine.Executor() {
            @Override public String run(Rule rule) {
                Actions.Outcome out = Actions.runAll(WatchService.this, rule);
                logFire(rule, out);
                notifyRule(rule, out.error == null ? null : out.sentence());
                return out.error;
            }
        };
    }

    /** An alarm came due: run that one rule, then let the next alarm be set for tomorrow. */
    private void runTimeRule(final String ruleId) {
        if (ruleId == null) return;
        bg.post(new Runnable() {
            @Override public void run() {
                List<Rule> all = store.load();
                List<Rule> one = new ArrayList<>();
                for (Rule r : all) if (ruleId.equals(r.id) && Rule.TIME.equals(r.trigger)) one.add(r);
                if (!one.isEmpty()) RuleEngine.runAll(one, snapshot(), executor(), System.currentTimeMillis());
                store.save(all);
                ui.post(new Runnable() {
                    @Override public void run() { scheduleTimeRules(); }
                });
            }
        });
    }

    private void checkMissedCall() {
        try {
            Cursor c = getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls._ID, CallLog.Calls.NUMBER},
                    CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE, null,
                    CallLog.Calls.DATE + " DESC");
            if (c == null) return;
            try {
                if (!c.moveToFirst()) return;
                final String id = c.getString(0);
                final String number = c.getString(1);
                if (lastCallId.isEmpty()) {
                    lastCallId = id;         // first look: remember the newest call, do not fire on it
                    return;
                }
                if (id.equals(lastCallId)) return;
                lastCallId = id;
                bg.post(new Runnable() {
                    @Override public void run() {
                        List<Rule> all = store.load();
                        List<Rule> wanted = new ArrayList<>();
                        for (Rule r : all) if (Rule.MISSED_CALL.equals(r.trigger)) wanted.add(r);
                        RuleEngine.Snapshot s = snapshot().missedCall(number, id);
                        RuleEngine.runAll(wanted, s, executor(), System.currentTimeMillis());
                        store.save(all);
                    }
                });
            } finally {
                c.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private RuleEngine.Snapshot snapshot() {
        Calendar cal = Calendar.getInstance();
        String today = String.format("%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH));
        int minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        RuleEngine.Snapshot s = new RuleEngine.Snapshot().at(System.currentTimeMillis(), today, minute);
        if (battery >= 0) s.battery(battery, charging, full);
        s.activeSubs = Sims.ids(this);
        return s;
    }

    // ---------------------------------------------------------------- notification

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
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, piFlags);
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

    /** The line he sees in the app and in the notification: which rule, and to which number. */
    private String runLine(Rule r, String err) {
        String when = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date());
        String what = (r.title == null || r.title.trim().isEmpty()) ? Rule.describeTrigger(r) : r.title;
        String did = err == null ? Rule.describeAction(r) : "مقدرتش: " + err;
        return when + " · " + what + " → " + did;
    }

    /** The app's own record: the moment, the three battery facts, the rule, and what its actions did. */
    private void logFire(Rule r, Actions.Outcome out) {
        try {
            String when = new java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale.US)
                    .format(new java.util.Date());
            String what = (r.title == null || r.title.trim().isEmpty()) ? Rule.describeTrigger(r) : r.title;
            FireLog.add(this, when + " · " + FireLog.facts(battery, charging, full) + "\n    "
                    + what + " → " + out.sentence());
        } catch (Throwable ignored) {
        }
    }

    private void notifyRule(Rule r, String err) {
        try { store.addRun(runLine(r, err)); } catch (Throwable ignored) { }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        b.setContentTitle("قاعدة اشتغلت")
                .setContentText(runLine(r, err))
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setAutoCancel(true);
        try { nm.notify((int) (System.currentTimeMillis() % 100000), b.build()); } catch (Throwable ignored) { }
    }
}

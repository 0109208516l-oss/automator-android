package com.manhazem.automator;

import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.util.Log;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.telephony.SmsManager;

/** Runs one rule's action and reports back what went wrong, so the rule can show it. */
public class Actions {

    private static final String TAG = "AutomatorClip";

    /** What happened when a rule ran: how many of its actions there were, how many worked, what failed. */
    public static class Outcome {
        public int total;
        public int ran;
        public String error;      // null when every action worked

        public String sentence() {
            if (error == null) return "اشتغل " + ran + " من " + total;
            return "اشتغل " + ran + " من " + total + " — " + error;
        }
    }

    /**
     * Runs every action the rule holds, in the order he added them. One failing action does not stop the rest,
     * and the outcome says how many ran, so a half-done rule is never a mystery.
     */
    public static Outcome runAll(Context ctx, Rule rule) {
        Outcome out = new Outcome();
        if (rule == null || rule.actions == null || rule.actions.isEmpty()) {
            out.error = "مفيش فعل في القاعدة";
            return out;
        }
        out.total = rule.actions.size();
        String firstError = null;
        for (Action a : rule.actions) {
            String err = runOne(ctx, rule, a);
            if (err == null) {
                out.ran++;
            } else if (firstError == null) {
                firstError = err;
            }
        }
        out.error = firstError;
        return out;
    }

    /** The old shape: null when every action worked, otherwise the reason. */
    public static String run(Context ctx, Rule rule) {
        Outcome o = runAll(ctx, rule);
        if (o.error == null) return null;
        if (o.ran == 0) return o.error;
        return o.error + " (اشتغل " + o.ran + " من " + o.total + ")";
    }

    /** One action on its own. Null when it worked. */
    public static String runOne(Context ctx, Rule rule, Action action) {
        try {
            if (action == null) return "مفيش فعل";
            switch (action.type) {
                case Rule.CALL:
                    return call(ctx, rule, action);
                case Rule.SMS:
                    return sms(ctx, rule, action);
                case Rule.SOUND:
                case Rule.CLIP:
                    // two ways: the app's own loud sound, or the file he picked
                    if (action.hasClip()) return clip(ctx, action);
                    return sound(ctx);
                case Rule.VIBRATE:
                    return vibrate(ctx);
                default:
                    return "حركة مش معروفة";
            }
        } catch (SecurityException e) {
            return "الصلاحية مش ممنوحة";
        } catch (Throwable t) {
            return "مش عارف ينفذ: " + t.getClass().getSimpleName();
        }
    }

    /** Plays only the sound actions, so he can hear a rule without it calling anyone. */
    public static String testSounds(Context ctx, Rule rule) {
        String out = null;
        for (Action a : rule.actions) {
            if (!(Rule.SOUND.equals(a.type) || Rule.CLIP.equals(a.type))) continue;
            String err = runOne(ctx, rule, a);
            if (err != null && out == null) out = err;
        }
        return out;
    }

    /** The handle for one SIM, so the call goes out on the line he picked and not on another one. */
    private static PhoneAccountHandle handleFor(Context ctx, int subId) {
        if (Build.VERSION.SDK_INT < 26) return null;   // reading a handle's subscription needs Android 8
        try {
            TelecomManager tm = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            TelephonyManager tlm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null || tlm == null) return null;
            java.util.List<PhoneAccountHandle> handles = tm.getCallCapablePhoneAccounts();
            if (handles == null) return null;
            for (PhoneAccountHandle h : handles) {
                try {
                    if (tlm.getSubscriptionId(h) == subId) return h;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String missingSim(Rule rule) {
        return RuleEngine.simMissingMessage(rule);
    }

    /**
     * True when that SIM is really in the phone. Unknown (no permission to look) counts as present,
     * because a missing answer is not a reason to block a rule he set up. A SIM we can see is gone is
     * always a refusal: the emulator showed that SmsManager for a subscription that is not there does
     * not complain, so the check has to happen here, not in the platform.
     */
    private static boolean subPresent(Context ctx, int subId) {
        int[] ids = Sims.ids(ctx);
        if (ids == null) return true;
        for (int id : ids) if (id == subId) return true;
        return false;
    }

    private static String call(Context ctx, Rule rule, Action action) {
        String digits = RuleEngine.digits(action.target);
        if (digits.isEmpty()) return "مفيش رقم متحدد";
        if (rule.subId >= 0) {
            // he picked a SIM: place the call through that line, and never let the system pick another
            if (!subPresent(ctx, rule.subId)) return missingSim(rule);
            PhoneAccountHandle h = handleFor(ctx, rule.subId);
            if (h == null) return missingSim(rule);
            TelecomManager tm = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
            if (tm == null) return "الشريحة دي مش بتعمل مكالمات";
            Bundle extras = new Bundle();
            extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h);
            Uri uri = Uri.fromParts("tel", digits, null);
            try {
                tm.placeCall(uri, extras);
                return null;
            } catch (SecurityException e) {
                return "الصلاحية مش ممنوحة";
            } catch (Throwable t) {
                return "الشريحة دي مش بتعمل مكالمات";
            }
        }
        Intent i = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + digits));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
        return null;
    }

    private static String sms(Context ctx, Rule rule, Action action) {
        String digits = RuleEngine.digits(action.target);
        if (digits.isEmpty()) return "مفيش رقم متحدد";
        String text = action.text == null ? "" : action.text;
        SmsManager sm;
        if (rule.subId >= 0) {
            // the manager for that subscription, so the message leaves on the line he picked
            if (!subPresent(ctx, rule.subId)) return missingSim(rule);
            try {
                sm = SmsManager.getSmsManagerForSubscriptionId(rule.subId);
            } catch (Throwable t) {
                sm = null;
            }
            if (sm == null) return missingSim(rule);
        } else {
            sm = SmsManager.getDefault();
        }
        sm.sendTextMessage(digits, null, text, null, null);
        return null;
    }

    // one clip at a time: starting another one stops the first
    private static MediaPlayer currentClip;
    private static final Clip.VolumeSteps volume = new Clip.VolumeSteps();

    private static String clip(Context ctx, Action rule) {
        if (!Clip.hasClip(rule)) {
            PickLog.step(ctx, "play: this rule has no clip at all");
            return "مفيش مقطع متختار";
        }
        stopClip();

        // the app's own copy first: it cannot go missing because he moved, renamed or deleted the original
        Uri source = null;
        if (rule.clipPath != null && !rule.clipPath.isEmpty() && new java.io.File(rule.clipPath).isFile()) {
            source = Uri.fromFile(new java.io.File(rule.clipPath));
            PickLog.step(ctx, "play: from the app's own copy " + rule.clipPath
                    + " (" + new java.io.File(rule.clipPath).length() + " bytes)");
        } else if (rule.clipUri != null && !rule.clipUri.isEmpty()) {
            source = Uri.parse(rule.clipUri);
            PickLog.step(ctx, "play: the app has no copy, so it is trying the old file " + rule.clipUri
                    + (rule.clipPath == null || rule.clipPath.isEmpty() ? "" : " (the copy it expects is gone: " + rule.clipPath + ")"));
        } else {
            PickLog.step(ctx, "play: the rule has neither a copy nor a file to open");
        }
        AssetFileDescriptor afd;
        Throwable why = null;
        try {
            afd = source == null ? null : ctx.getContentResolver().openAssetFileDescriptor(source, "r");
        } catch (Throwable t) {
            afd = null;                       // deleted, moved, or the permission was taken away
            why = t;
        }
        if (afd == null) {
            Log.w(TAG, "clip cannot be opened: " + rule.clipName + " (" + source + ")");
            PickLog.step(ctx, "play: could not open " + source + (why == null ? "" : " — " + why));
            return Clip.unreadableMessage(rule);
        }
        PickLog.step(ctx, "play: opened " + source);

        final AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        try {
            final MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            try { afd.close(); } catch (Throwable ignored) { }
            mp.prepare();

            if (am != null) {
                // full volume on the media stream, even when the phone is on silent or vibrate
                volume.raise(am.getStreamVolume(AudioManager.STREAM_MUSIC),
                        am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                am.setStreamVolume(AudioManager.STREAM_MUSIC, volume.applied, 0);
            }

            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) { finishClip(m, am); }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int what, int extra) {
                    finishClip(m, am);
                    return true;
                }
            });
            mp.start();
            currentClip = mp;
            PickLog.step(ctx, "play: started «" + rule.clipName + "» (" + mp.getDuration() + " ms, capped at "
                    + Clip.playMs(mp.getDuration()) + " ms), media volume "
                    + (am == null ? "unknown" : volume.applied));

            final MediaPlayer capped = mp;
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    if (currentClip == capped) finishClip(capped, am);
                }
            }, Clip.playMs(mp.getDuration()));
            return null;
        } catch (Throwable t) {
            if (am != null) restoreVolume(am);
            PickLog.step(ctx, "play: the player refused it — " + t);
            return "مش عارف يشغّل المقطع";
        }
    }

    private static void finishClip(MediaPlayer mp, AudioManager am) {
        Log.i(TAG, "clip finished, media volume going back to " + volume.saved);
        try { mp.stop(); } catch (Throwable ignored) { }
        try { mp.release(); } catch (Throwable ignored) { }
        if (currentClip == mp) {
            currentClip = null;
            if (am != null) restoreVolume(am);
        }
    }

    private static void stopClip() {
        MediaPlayer mp = currentClip;
        currentClip = null;
        if (mp != null) {
            try { mp.stop(); } catch (Throwable ignored) { }
            try { mp.release(); } catch (Throwable ignored) { }
        }
    }

    private static void restoreVolume(AudioManager am) {
        if (!volume.touched()) return;
        volume.restore();
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, volume.applied, 0); } catch (Throwable ignored) { }
    }

    private static String sound(Context ctx) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0);
        }
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        final Ringtone ringtone = RingtoneManager.getRingtone(ctx, uri);
        if (ringtone == null) return "مفيش نغمة على التليفون";
        ringtone.play();
        Log.i(TAG, "built-in sound started on the alarm stream at full volume: " + uri);
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                try { ringtone.stop(); Log.i(TAG, "built-in sound stopped"); } catch (Throwable ignored) { }
            }
        }, 20000);
        return null;
    }

    private static String vibrate(Context ctx) {
        Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) return "التليفون مش بيهتز";
        long[] pattern = {0, 600, 300, 600, 300, 600};
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1));
        } else {
            v.vibrate(pattern, -1);
        }
        return null;
    }
}

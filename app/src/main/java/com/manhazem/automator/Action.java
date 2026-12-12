package com.manhazem.automator;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * One thing a rule does. A rule can hold one, two or three of these, added by him, and every one of them runs
 * when the rule's condition fires. Kept free of Android calls so it can be tested on a plain JVM.
 */
public class Action {

    public String type = Rule.CALL;      // call, sms, sound, vibrate
    public String target = "";           // the number to call or text
    public String text = "";             // the message body
    public String clipUri = "";          // where his own file came from
    public String clipPath = "";         // the app's own copy of it, which is what plays
    public String clipName = "";         // its name, so the card and the error can say which file

    public static Action of(String type) {
        Action a = new Action();
        a.type = type;
        return a;
    }

    public Action copy() {
        Action a = new Action();
        a.type = type;
        a.target = target;
        a.text = text;
        a.clipUri = clipUri;
        a.clipPath = clipPath;
        a.clipName = clipName;
        return a;
    }

    /** True when this action plays his own file rather than the app's sound. */
    public boolean hasClip() {
        return (clipPath != null && !clipPath.isEmpty()) || (clipUri != null && !clipUri.isEmpty());
    }

    public boolean playsHisClip() {
        return (Rule.SOUND.equals(type) || Rule.CLIP.equals(type)) && hasClip();
    }

    public boolean needsNumber() {
        return Rule.CALL.equals(type) || Rule.SMS.equals(type);
    }

    /** «يتصل بـ 0100…» and the like, with the SIM named when he picked one. */
    public String describe(String simSuffix) {
        switch (type) {
            case Rule.CALL: return "يتصل بـ " + target + simSuffix;
            case Rule.SMS: return "يبعت رسالة لـ " + target + simSuffix;
            case Rule.SOUND:
            case Rule.CLIP:
                if (hasClip()) {
                    return "يشغّل مقطع" + (clipName == null || clipName.isEmpty() ? "" : " («" + clipName + "»)");
                }
                return "يعمل صوت عالي";
            case Rule.VIBRATE: return "يهتز";
            default: return type;
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("type", type);
        o.put("target", target);
        o.put("text", text);
        o.put("clipUri", clipUri);
        o.put("clipPath", clipPath);
        o.put("clipName", clipName);
        return o;
    }

    public static Action fromJson(JSONObject o) {
        Action a = new Action();
        a.type = o.optString("type", Rule.CALL);
        if (Rule.CLIP.equals(a.type)) a.type = Rule.SOUND;   // the old clip action is «يعمل صوت» with a file
        a.target = o.optString("target", "");
        a.text = o.optString("text", "");
        a.clipUri = o.optString("clipUri", "");
        a.clipPath = o.optString("clipPath", "");
        a.clipName = o.optString("clipName", "");
        return a;
    }
}

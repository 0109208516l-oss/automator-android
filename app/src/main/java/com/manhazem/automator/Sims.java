package com.manhazem.automator;

import android.content.Context;
import android.os.Build;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** The phone's active SIMs in a plain shape, so the form can show «الشريحة ١ / ٢» and nothing technical. */
public class Sims {

    public static class Info {
        public int subId;
        public String carrier = "";
        public boolean isDefault;
    }

    /** The active SIMs, or null when we could not read them (no permission, no telephony service). */
    public static List<Info> active(Context ctx) {
        try {
            SubscriptionManager sm = (SubscriptionManager) ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            if (sm == null) return null;
            List<SubscriptionInfo> list = sm.getActiveSubscriptionInfoList();
            if (list == null) return null;
            List<SubscriptionInfo> sorted = new ArrayList<>(list);
            Collections.sort(sorted, new Comparator<SubscriptionInfo>() {
                @Override public int compare(SubscriptionInfo a, SubscriptionInfo b) {
                    return a.getSimSlotIndex() - b.getSimSlotIndex();
                }
            });
            int def = -1;
            try {
                if (Build.VERSION.SDK_INT >= 24) def = SubscriptionManager.getDefaultVoiceSubscriptionId();
            } catch (Throwable ignored) {
            }
            List<Info> out = new ArrayList<>();
            for (SubscriptionInfo si : sorted) {
                Info i = new Info();
                i.subId = si.getSubscriptionId();
                CharSequence c = si.getCarrierName();
                i.carrier = c == null ? "" : c.toString().trim();
                i.isDefault = si.getSubscriptionId() == def;
                out.add(i);
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Subscription ids of the active SIMs, or null when unknown. */
    public static int[] ids(Context ctx) {
        List<Info> list = active(ctx);
        if (list == null) return null;
        int[] out = new int[list.size()];
        for (int i = 0; i < list.size(); i++) out[i] = list.get(i).subId;
        return out;
    }
}

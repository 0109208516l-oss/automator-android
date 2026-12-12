package com.manhazem.automator;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** One screen: his rules, a switch on each, and a form to add another. Arabic, right to left. */
public class MainActivity extends Activity {

    private static final int INK = 0xFF14201C;
    private static final int MUTED = 0xFF5C6B66;
    private static final int CARD = 0xFFF4F6F5;
    private static final int ACCENT = 0xFF1B3A31;

    private static final String[] TRIGGER_LABELS = {
            "البطارية توصل نسبة", "الشاحن يتوصل", "الشاحن يتفصل", "مكالمة فايتة من رقم", "وقت معين"
    };
    private static final String[] TRIGGERS = {
            Rule.BATTERY_BELOW, Rule.CHARGER_ON, Rule.CHARGER_OFF, Rule.MISSED_CALL, Rule.TIME
    };
    private static final String[] ACTION_LABELS = {"يتصل برقم", "يبعت رسالة", "يعمل صوت", "يهتز"};
    private static final String[] ACTIONS = {Rule.CALL, Rule.SMS, Rule.SOUND, Rule.VIBRATE};

    private static final int PICK_CLIP = 4242;
    private static final int MAX_ACTIONS = 3;      // one, two or three things per rule, his words
    private static final String PICK_TAG = "AutomatorPick";
    private AlertDialog formDialog;        // kept so the form is still there when the picker comes back
    private String pickingForRule = "";     // set when he is fixing an existing rule from its card
    private int pickingForAction = -1;      // which of the rule's actions the pick is for, -1 = the form
    private final java.util.List<Action> draft = new java.util.ArrayList<>();   // the actions in the open form
    private LinearLayout actionsBox;
    private Runnable updatePreview = null;

    private RuleStore store;
    private LinearLayout rulesBox;
    private Button watchBtn;
    private LinearLayout permsBox;
    private TextView batteryLine;
    private android.content.BroadcastReceiver batteryWatch;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new RuleStore(this);
        setContentView(buildScreen());
        // if monitoring is on, opening the app makes sure the watcher is really running again, even if the
        // system stopped it behind his back
        if (store.watchOn() && !store.load().isEmpty()) {
            try {
                Intent svc = new Intent(this, WatchService.class);
                svc.setAction(WatchService.ACTION_USER_START);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
                else startService(svc);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        showBattery(registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        try {
            batteryWatch = new android.content.BroadcastReceiver() {
                @Override public void onReceive(android.content.Context c, Intent i) { showBattery(i); }
            };
            IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(batteryWatch, f, android.content.Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(batteryWatch, f);
        } catch (Throwable ignored) {
        }
    }

    @Override protected void onPause() {
        if (batteryWatch != null) {
            try { unregisterReceiver(batteryWatch); } catch (Throwable ignored) { }
            batteryWatch = null;
        }
        super.onPause();
    }

    /** The percentage at the top of the screen, read from the platform, never guessed. */
    private void showBattery(Intent i) {
        if (batteryLine == null) return;
        int pct = i == null ? -1 : RuleEngine.percent(i.getIntExtra("level", -1), i.getIntExtra("scale", 100));
        if (pct < 0) {
            batteryLine.setText("البطارية: مقدرتش أقراها");
            return;
        }
        boolean plugged = i.getIntExtra("plugged", 0) != 0;
        boolean done = RuleEngine.chargingComplete(i.getIntExtra("status", 1), plugged, pct);
        // the three facts a screenshot alone has to show: the level, the charger, and whether it finished
        batteryLine.setText(FireLog.facts(pct, plugged, done));
    }

    // ---------- screen ----------

    private View buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        LinearLayout root = column();
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(16), dp(18), dp(16), dp(26));
        scroll.addView(root);

        root.addView(text("مهام الموبايل", 20, INK, Typeface.BOLD));

        batteryLine = text("البطارية …", 13, MUTED, Typeface.NORMAL);
        batteryLine.setPadding(0, dp(6), 0, 0);
        root.addView(batteryLine);

        // top line: the add button, big, with the tiny monitor switch beside it
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, dp(12), 0, dp(2));

        Button add = new Button(this);
        add.setText("إضافة قاعدة");
        add.setAllCaps(false);
        add.setTextSize(19);
        add.setBackgroundColor(ACCENT);
        add.setTextColor(Color.WHITE);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { editRule(null); }
        });
        top.addView(add, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        watchBtn = new Button(this);
        watchBtn.setAllCaps(false);
        watchBtn.setTextSize(11);
        watchBtn.setMinHeight(0);
        watchBtn.setMinimumHeight(0);
        watchBtn.setMinWidth(0);
        watchBtn.setMinimumWidth(0);
        watchBtn.setPadding(dp(8), 0, dp(8), 0);
        watchBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleWatch(); }
        });
        LinearLayout.LayoutParams watchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        watchLp.setMarginStart(dp(8));
        top.addView(watchBtn, watchLp);

        root.addView(top);

        // one button per permission, named by what it lets a rule do
        permsBox = column();
        permsBox.setPadding(0, dp(10), 0, 0);
        root.addView(permsBox);

        // his rules
        rulesBox = column();
        rulesBox.setPadding(0, dp(14), 0, 0);
        root.addView(rulesBox);

        return scroll;
    }

    /** The service only needs its clock tick when a time rule exists, so it is told when rules change. */
    private void tellService() {
        if (!store.watchOn()) return;
        try {
            Intent i = new Intent(this, WatchService.class);
            i.setAction(WatchService.ACTION_RULES_CHANGED);
            startService(i);
        } catch (Throwable ignored) {
        }
    }

    private void refresh() {
        boolean on = store.watchOn();
        watchBtn.setText(on ? "المراقبة: شغالة" : "المراقبة: واقفة");
        rulesBox.removeAllViews();
        if (store.takeSystemRestartNotice()) {
            TextView notice = text("النظام قفل التطبيق ورجّعه لوحده. الإعدادات اللي تحت بتخليه ما يقفلوش.",
                    13, 0xFFB3261E, Typeface.NORMAL);
            notice.setPadding(0, dp(6), 0, dp(6));
            rulesBox.addView(notice);
        }
        if (store.takeRepairNotice()) {
            // said plainly, because a rule's number changed and he has to know why
            TextView fixed = text("قاعدة البطارية كانت واقفة على 99%. ظبطتها على 100% مع اكتمال الشحن، "
                    + "لأن ده اللي انت عايزه: تشتغل لما البطارية تخلص شحن، مش وهي بتتشحن.",
                    13, 0xFF1B6E4A, Typeface.NORMAL);
            fixed.setPadding(0, dp(6), 0, dp(6));
            rulesBox.addView(fixed);
        }
        List<String> ran = store.recentRuns();
        if (!ran.isEmpty()) {
            LinearLayout did = card();
            did.addView(text("آخر اللي القواعد عملته", 14, INK, Typeface.BOLD));
            for (String line : ran) did.addView(text(line, 13, MUTED, Typeface.NORMAL));
            Button clear = compactButton("مسح");
            clear.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { store.clearRuns(); refresh(); }
            });
            did.addView(clear);
            rulesBox.addView(did);
        }
        List<Rule> rules = store.load();
        if (rules.isEmpty()) {
            TextView empty = text("لسه مفيش قواعد. دوس «إضافة قاعدة» فوق.", 14, MUTED, Typeface.NORMAL);
            empty.setPadding(0, dp(4), 0, dp(4));
            rulesBox.addView(empty);
        }
        for (final Rule r : rules) rulesBox.addView(ruleRow(r));
        buildPermissions();
    }

    private View ruleRow(final Rule r) {
        LinearLayout row = card();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        if (r.title != null && !r.title.isEmpty()) {
            row.addView(text(r.title, 15, INK, Typeface.BOLD));
        }
        // the condition on top, then each thing it does under it
        row.addView(text(Rule.describeTrigger(r), 15, INK, Typeface.NORMAL));
        java.util.List<String> lines = Rule.describeActionLines(r);
        for (int i = 0; i < lines.size(); i++) {
            TextView line = text("• " + lines.get(i), 15, INK, Typeface.NORMAL);
            line.setPadding(dp(6), dp(2), 0, 0);
            row.addView(line);
            final int index = i;
            if (r.actions != null && i < r.actions.size() && Clip.needsRepick(r.actions.get(i), clipOpenable(r.actions.get(i)))) {
                TextView fixLine = text(Clip.repickLine(), 13, 0xFFB3261E, Typeface.NORMAL);
                fixLine.setPadding(dp(6), dp(6), 0, dp(6));
                row.addView(fixLine);
                Button fix = new Button(this);
                fix.setText(Clip.REPICK_BUTTON);
                fix.setAllCaps(false);
                fix.setTextSize(15);
                fix.setTextColor(0xFFFFFFFF);
                fix.setBackgroundColor(ACCENT);
                fix.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        pickingForRule = r.id;
                        pickingForAction = index;
                        PickLog.step(MainActivity.this, "he tapped «" + Clip.REPICK_BUTTON + "» on the card of rule " + r.id
                                + " for its action " + index);
                        pickClip();
                    }
                });
                row.addView(fix);
            }
        }
        boolean hasSound = false;
        if (r.actions != null) for (Action a : r.actions) {
            if (Rule.SOUND.equals(a.type) || Rule.CLIP.equals(a.type)) hasSound = true;
        }
        if (hasSound) {
            Button tryIt = compactButton("جرّب الصوت دلوقتي");
            tryIt.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { testClip(r); }
            });
            row.addView(tryIt);
        }
        if (r.lastFiredAt > 0) {
            java.text.DateFormat f = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT);
            row.addView(text("اشتغلت " + f.format(new java.util.Date(r.lastFiredAt)), 12, 0xFF1B6E4A, Typeface.NORMAL));
        }
        // a stored clip failure is never printed as-is: the card's own line above says it truthfully
        if (r.lastError != null && !r.lastError.isEmpty() && !Clip.isClipComplaint(r.lastError)) {
            TextView err = text("آخر مرة: " + r.lastError, 12, 0xFFB3261E, Typeface.NORMAL);
            row.addView(err);
        }
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        Switch sw = new Switch(this);
        sw.setChecked(r.enabled);
        sw.setText(r.enabled ? "شغالة" : "واقفة");
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                r.enabled = checked;
                if (checked) {
                    r.armed = true;
                    r.primed = false;          // same rule as saving: the first reading only records
                }
                store.put(r);
                refresh();
                tellService();
            }
        });
        controls.addView(sw);
        Button edit = new Button(this);
        edit.setText("تعديل");
        edit.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { editRule(r); }
        });
        controls.addView(edit);
        Button del = new Button(this);
        del.setText("حذف");
        del.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmDelete(r); }
        });
        controls.addView(del);
        row.addView(controls);
        return row;
    }

    private void confirmDelete(final Rule r) {
        new AlertDialog.Builder(this)
                .setTitle("تمسح القاعدة؟")
                .setMessage(r.describe())
                .setPositiveButton("امسح", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        store.delete(r.id);
                        refresh();
                        tellService();
                    }
                })
                .setNegativeButton("لا", null)
                .show();
    }

    // ---------- the rule form ----------

    private void editRule(final Rule existing) {
        final Rule r = existing == null ? new Rule() : existing;
        draft.clear();
        if (r.actions != null) for (Action a : r.actions) draft.add(a.copy());
        pickingForRule = "";
        pickingForAction = -1;

        LinearLayout box = column();
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));

        final EditText name = field(box, "اسم القاعدة (اختياري)", r.title, InputType.TYPE_CLASS_TEXT);

        box.addView(label("لما يحصل إيه؟"));
        final Spinner trigger = new Spinner(this);
        trigger.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, TRIGGER_LABELS));
        trigger.setSelection(indexOf(TRIGGERS, r.trigger));
        box.addView(trigger);

        final LinearLayout pctRow = column();
        pctRow.addView(label("نسبة البطارية"));
        final EditText pct = field(pctRow, "", String.valueOf(r.pct), InputType.TYPE_CLASS_NUMBER);
        box.addView(pctRow);

        final LinearLayout numberRow = column();
        numberRow.addView(label("الرقم (للمكالمة الفايتة)"));
        final EditText number = field(numberRow, "سيبها فاضية لو تقصد أي مكالمة فايتة", r.number, InputType.TYPE_CLASS_PHONE);
        box.addView(numberRow);

        final LinearLayout timeRow = column();
        final Button timeBtn = new Button(this);
        timeBtn.setText("الساعة " + String.format("%02d:%02d", r.minuteOfDay / 60, r.minuteOfDay % 60));
        final int[] picked = {r.minuteOfDay};
        timeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new TimePickerDialog(MainActivity.this, new TimePickerDialog.OnTimeSetListener() {
                    @Override public void onTimeSet(TimePicker view, int hour, int minute) {
                        picked[0] = hour * 60 + minute;
                        timeBtn.setText("الساعة " + String.format("%02d:%02d", hour, minute));
                    }
                }, picked[0] / 60, picked[0] % 60, true).show();
            }
        });
        timeRow.addView(label("الوقت"));
        timeRow.addView(timeBtn);
        final CheckBox daily = new CheckBox(this);
        daily.setText("كل يوم");
        daily.setChecked(r.daily);
        timeRow.addView(daily);
        box.addView(timeRow);

        // ---- the actions: he adds them himself, up to three, and any of them can go ----
        box.addView(label("اعمل إيه؟"));
        actionsBox = column();
        box.addView(actionsBox);
        Button addAction = compactButton("إضافة فعل");
        addAction.setTextColor(INK);
        addAction.setBackgroundColor(CARD);
        addAction.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (draft.size() >= MAX_ACTIONS) {
                    Toast.makeText(MainActivity.this, "تلات أفعال كفاية للقاعدة الواحدة", Toast.LENGTH_SHORT).show();
                    return;
                }
                draft.add(new Action());
                renderActions();
            }
        });
        box.addView(addAction);

        final TextView preview = text("", 15, INK, Typeface.BOLD);
        preview.setPadding(0, dp(6), 0, dp(8));
        box.addView(preview, 0);

        final String[] simShown = {r.simName == null ? "" : r.simName};

        updatePreview = new Runnable() {
            @Override public void run() {
                Rule shown = new Rule();
                shown.trigger = TRIGGERS[trigger.getSelectedItemPosition()];
                int value = 10;
                try { value = Integer.parseInt(RuleEngine.digits(pct.getText().toString().trim())); } catch (Throwable ignored) { }
                shown.pct = value;
                shown.number = number.getText().toString().trim();
                shown.minuteOfDay = picked[0];
                shown.daily = daily.isChecked();
                shown.simName = simShown[0];
                shown.actions = draft;
                preview.setText(Rule.describeTrigger(shown) + " → " + Rule.describeAction(shown));
            }
        };

        final Runnable sync = new Runnable() {
            @Override public void run() {
                String t = TRIGGERS[trigger.getSelectedItemPosition()];
                pctRow.setVisibility(Rule.BATTERY_BELOW.equals(t) || Rule.BATTERY_ABOVE.equals(t) ? View.VISIBLE : View.GONE);
                numberRow.setVisibility(Rule.MISSED_CALL.equals(t) ? View.VISIBLE : View.GONE);
                timeRow.setVisibility(Rule.TIME.equals(t) ? View.VISIBLE : View.GONE);
                updatePreview.run();
            }
        };

        // the SIM choice belongs to the whole rule: every call and message in it goes out on that line
        final java.util.List<Sims.Info> sims = Sims.active(this);
        final int simCount = sims == null ? 0 : sims.size();
        final LinearLayout simBox = column();
        final android.widget.RadioGroup simGroup = new android.widget.RadioGroup(this);
        simGroup.setOrientation(LinearLayout.VERTICAL);
        if (RuleEngine.showSimChoice(simCount)) {
            simBox.addView(label("الشريحة"));
            int checkedId = 2000;
            for (int i = 0; i < simCount; i++) {
                Sims.Info info = sims.get(i);
                String simLabel = RuleEngine.simLabel(i);
                android.widget.RadioButton rb = new android.widget.RadioButton(this);
                rb.setId(2000 + i);
                rb.setText(info.isDefault ? simLabel + " — الافتراضية" : simLabel);
                rb.setTextSize(15);
                boolean isPicked = r.subId >= 0 ? info.subId == r.subId : info.isDefault;
                if (isPicked) checkedId = rb.getId();
                simGroup.addView(rb);
                if (info.carrier != null && !info.carrier.isEmpty()) {
                    TextView c = text(info.carrier, 12, MUTED, Typeface.NORMAL);
                    c.setPadding(dp(34), 0, 0, dp(4));
                    simGroup.addView(c);
                }
            }
            simGroup.check(checkedId);
            simGroup.setOnCheckedChangeListener(new android.widget.RadioGroup.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(android.widget.RadioGroup g, int id) {
                    int i = id - 2000;
                    if (i >= 0 && i < simCount) {
                        simShown[0] = RuleEngine.simLabel(i);
                        updatePreview.run();
                    }
                }
            });
            simBox.addView(simGroup);
        } else if (!granted(Manifest.permission.READ_PHONE_STATE)) {
            // no permission to look: say why there is no SIM choice instead of hiding it silently
            simBox.addView(label("الشريحة"));
            simBox.addView(text("لو عندك شريحتين، ادّي إذن «اختيار الشريحة» من الشاشة الرئيسية عشان تختار الشريحة لكل قاعدة.",
                    12, MUTED, Typeface.NORMAL));
        }
        box.addView(simBox);

        android.widget.AdapterView.OnItemSelectedListener sel = new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) { sync.run(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        };
        trigger.setOnItemSelectedListener(sel);
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s2, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s2, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable e) { if (updatePreview != null) updatePreview.run(); }
        };
        pct.addTextChangedListener(watcher);
        number.addTextChangedListener(watcher);

        renderActions();
        sync.run();

        ScrollView sc = new ScrollView(this);
        sc.addView(box);

        formDialog = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "قاعدة جديدة" : "تعديل القاعدة")
                .setView(sc)
                .setPositiveButton("احفظ", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String t = TRIGGERS[trigger.getSelectedItemPosition()];
                        int value = 10;
                        try { value = Integer.parseInt(RuleEngine.digits(pct.getText().toString().trim())); } catch (Throwable ignored) { }
                        if (Rule.BATTERY_BELOW.equals(t) && value < 1) {
                            Toast.makeText(MainActivity.this, "النسبة لازم تكون أكبر من صفر", Toast.LENGTH_LONG).show();
                            return;
                        }
                        if ((Rule.BATTERY_BELOW.equals(t) || Rule.BATTERY_ABOVE.equals(t)) && value > 100) {
                            Toast.makeText(MainActivity.this, "اكتب نسبة من 1 لـ 100", Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (draft.isEmpty()) {
                            Toast.makeText(MainActivity.this, "ضيف فعل الأول: دوس «إضافة فعل»", Toast.LENGTH_LONG).show();
                            return;
                        }
                        for (Action a : draft) {
                            if (a.needsNumber() && RuleEngine.digits(a.target).isEmpty()) {
                                Toast.makeText(MainActivity.this, "اكتب الرقم في كل فعل محتاج رقم", Toast.LENGTH_LONG).show();
                                return;
                            }
                            if ((Rule.SOUND.equals(a.type) || Rule.CLIP.equals(a.type)) && a.hasClip()
                                    && !ClipStore.exists(a.clipPath)) {
                                Toast.makeText(MainActivity.this, "المقطع ده التطبيق مش قادر يفتحه. اختاره تاني.", Toast.LENGTH_LONG).show();
                                return;
                            }
                        }
                        r.title = name.getText().toString().trim();
                        r.trigger = t;
                        r.pct = value;
                        r.number = number.getText().toString().trim();
                        r.minuteOfDay = picked[0];
                        r.daily = daily.isChecked();
                        // a clip that belonged to an action he removed goes with it
                        java.util.List<String> kept = new ArrayList<>();
                        for (Action a : draft) if (!a.clipPath.isEmpty()) kept.add(a.clipPath);
                        if (r.actions != null) for (Action old : r.actions) {
                            if (!old.clipPath.isEmpty() && !kept.contains(old.clipPath)) ClipStore.delete(old.clipPath);
                        }
                        r.actions = new ArrayList<>();
                        for (Action a : draft) r.actions.add(a.copy());
                        if (RuleEngine.showSimChoice(simCount) && RuleEngine.usesSim(r)) {
                            int pickedSim = simGroup.getCheckedRadioButtonId() - 2000;
                            if (pickedSim < 0 || pickedSim >= simCount) pickedSim = 0;
                            Sims.Info info = sims.get(pickedSim);
                            r.subId = info.subId;
                            r.simName = RuleEngine.simLabel(pickedSim);
                            r.simCarrier = info.carrier == null ? "" : info.carrier;
                        } else {
                            r.subId = -1;          // one SIM or none: the phone's own default
                            r.simName = "";
                            r.simCarrier = "";
                        }
                        r.armed = true;
                        r.primed = false;      // the first reading after saving only records the state
                        r.lastError = "";
                        store.put(r);
                        refresh();
                        tellService();
                        Toast.makeText(MainActivity.this, "اتحفظت", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** Draws the actions he has added so far, in order, each with its own fields. */
    private void renderActions() {
        if (actionsBox == null) return;
        actionsBox.removeAllViews();
        for (int i = 0; i < draft.size(); i++) actionsBox.addView(actionRow(draft.get(i), i));
        if (updatePreview != null) updatePreview.run();
    }

    private View actionRow(final Action a, final int index) {
        LinearLayout box = column();
        box.setBackgroundColor(0xFFEDF1EF);
        box.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        box.setLayoutParams(lp);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView which = text("فعل " + (char) ('\u0660' + (index + 1)), 14, INK, Typeface.BOLD);
        head.addView(which);
        Button del = compactButton("امسح");
        del.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (index < draft.size()) draft.remove(index);
                renderActions();
            }
        });
        head.addView(del);
        box.addView(head);

        final Spinner type = new Spinner(this);
        type.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ACTION_LABELS));
        type.setSelection(indexOf(ACTIONS, a.type));
        box.addView(type);

        final LinearLayout targetRow = column();
        targetRow.addView(label("رقم يتصل بيه أو يبعتله"));
        final EditText target = field(targetRow, "", a.target, InputType.TYPE_CLASS_PHONE);
        target.setTag("action-target-" + index);
        box.addView(targetRow);

        final LinearLayout msgRow = column();
        msgRow.addView(label("نص الرسالة"));
        final EditText msg = field(msgRow, "", a.text, InputType.TYPE_CLASS_TEXT);
        msg.setTag("action-text-" + index);
        box.addView(msgRow);

        final LinearLayout clipRow = column();
        clipRow.addView(label("المقطع"));
        final Button clipBtn = new Button(this);
        clipBtn.setAllCaps(false);
        clipBtn.setText(a.hasClip() ? "المقطع: " + a.clipName : "اختار مقطع من التليفون");
        clipBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pickingForAction = index;
                pickClip();
            }
        });
        clipRow.addView(clipBtn);
        box.addView(clipRow);

        final Runnable syncRow = new Runnable() {
            @Override public void run() {
                a.type = ACTIONS[type.getSelectedItemPosition()];
                targetRow.setVisibility(a.needsNumber() ? View.VISIBLE : View.GONE);
                msgRow.setVisibility(Rule.SMS.equals(a.type) ? View.VISIBLE : View.GONE);
                clipRow.setVisibility(Rule.SOUND.equals(a.type) ? View.VISIBLE : View.GONE);
                if (updatePreview != null) updatePreview.run();
            }
        };
        type.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) { syncRow.run(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        android.text.TextWatcher w = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s2, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s2, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable e) {
                a.target = target.getText().toString().trim();
                a.text = msg.getText().toString();
                if (updatePreview != null) updatePreview.run();
            }
        };
        target.addTextChangedListener(w);
        msg.addTextChangedListener(w);
        syncRow.run();
        return box;
    }

    /**
     * Opens the file picker from the activity. Tries the document picker first because it is the one that
     * gives access that survives a reboot, then the plain content picker, then a chooser. If this phone has
     * no picker at all, the form says so instead of the tap doing nothing.
     */
    private void pickClip() {
        // the phone can kill this app while the picker is in front of it, so what this pick is for is written
        // down before the picker opens, and read back from disk when the file comes in
        PickState.save(this, pickingForRule, pickingForAction,
                formDialog != null && formDialog.isShowing());
        PickLog.step(this, "opening the picker for "
                + (pickingForRule.isEmpty() ? ("the form, action " + pickingForAction) : "rule " + pickingForRule));
        Intent open = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        open.addCategory(Intent.CATEGORY_OPENABLE);
        open.setType("audio/*");
        open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        Intent get = new Intent(Intent.ACTION_GET_CONTENT);
        get.addCategory(Intent.CATEGORY_OPENABLE);
        get.setType("audio/*");
        Intent chooser = Intent.createChooser(get, "اختار مقطع");
        Intent[] routes = new Intent[]{open, get, chooser};
        String[] names = new String[]{"OPEN_DOCUMENT", "GET_CONTENT", "chooser"};
        for (int i = 0; i < routes.length; i++) {
            try {
                if (routes[i].resolveActivity(getPackageManager()) == null) {
                    PickLog.step(this, "picker route " + names[i] + ": nothing on this phone answers it");
                    continue;
                }
                PickLog.step(this, "picker route " + names[i] + " opened");
                startActivityForResult(routes[i], PICK_CLIP);
                return;
            } catch (Throwable t) {
                PickLog.step(this, "picker route " + names[i] + " did not open: " + t);
            }
        }
        PickLog.step(this, "no file picker on this phone");
        showClipHint("مفيش تطبيق على التليفون بيفتح الملفات. نزّل مدير ملفات من المتجر وجرب تاني.");
    }

    private void showClipHint(String message) {
        PickLog.step(this, "said to him: " + message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    
    
    
    /** The picker took over the screen: make sure the form is still there when it returns. */
    private void restoreForm() {
        try {
            if (formDialog != null && !formDialog.isShowing()) formDialog.show();
        } catch (Throwable ignored) {
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_CLIP) return;
        // read back what this pick was for, in case the phone killed us while the picker was open
        String forRule = pickingForRule.isEmpty() ? PickState.ruleId(this) : pickingForRule;
        int forAction = pickingForAction >= 0 ? pickingForAction : PickState.actionIndex(this);
        boolean formWasOpen = (formDialog != null && formDialog.isShowing()) || PickState.formWasOpen(this);
        Uri cameBack = data == null ? null : data.getData();
        PickLog.step(this, "picker came back: result " + resultCode + ", file "
                + (cameBack == null ? "none" : cameBack)
                + (forRule.isEmpty() ? " (for the form)" : " (for rule " + forRule + ")"));
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            pickingForRule = "";
            PickState.clear(this);
            PickLog.step(this, "nothing was picked, no rule was touched");
            if (formWasOpen) restoreForm();
            return;
        }
        Uri uri = data.getData();
        try {
            // this is what keeps the file readable tomorrow, and after a reboot
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            PickLog.step(this, "kept read access to the file");
        } catch (Throwable t) {
            PickLog.step(this, "could not keep access to the file (that is fine, the copy is what plays): " + t);
        }
        final boolean canOpen = openable(uri);
        PickLog.step(this, "the picker gave back " + uri + " (scheme " + uri.getScheme() + "), can the app open it now? "
                + (canOpen ? "yes" : "no"));
        final String name = nameOf(uri);
        PickLog.step(this, "its name is «" + name + "»");
        String copy;
        try {
            copy = ClipStore.copyIn(this, uri, name);
        } catch (Exception e) {
            String why = e.getMessage() == null ? "مقدرتش أحفظ المقطع في التطبيق" : e.getMessage();
            PickLog.step(this, "the copy failed: " + why);
            showClipHint(why);
            pickingForRule = "";
            PickState.clear(this);
            if (formWasOpen) restoreForm();
            return;
        }
        long bytes = new java.io.File(copy).length();
        PickLog.step(this, "the copy finished: " + copy + " (" + bytes + " bytes, "
                + (ClipStore.exists(copy) ? "checked and it is there" : "MISSING right after copying") + ")");
        if (!forRule.isEmpty()) {
            // the one-tap fix on a rule's card: it lands on the rule straight away, no form, no احفظ
            pickingForRule = "";
            pickingForAction = -1;
            PickState.clear(this);
            Rule target = store.get(forRule);
            if (target == null || target.actions == null || forAction < 0 || forAction >= target.actions.size()) {
                PickLog.step(this, "the action this was for is gone, the copy is not used by anything");
                ClipStore.delete(copy);
                if (formWasOpen) restoreForm();
                return;
            }
            Action act = target.actions.get(forAction);
            ClipStore.delete(act.clipPath);
            act.clipUri = uri.toString();
            act.clipName = name;
            act.clipPath = copy;
            target.lastError = "";          // the old failure is not true any more
            target.armed = true;
            target.primed = false;
            store.put(target);
            PickLog.step(this, "action " + forAction + " now plays from " + act.clipPath
                    + " (old file it pointed at: " + act.clipUri + ")");
            refresh();
            tellService();
            Toast.makeText(this, "المقطع اتحفظ جوه التطبيق", Toast.LENGTH_LONG).show();
            if (formWasOpen) restoreForm();
            return;
        }
        PickState.clear(this);
        pickingForAction = -1;
        if (forAction >= 0 && forAction < draft.size()) {
            Action act = draft.get(forAction);
            ClipStore.delete(act.clipPath);
            act.clipUri = uri.toString();
            act.clipName = name;
            act.clipPath = copy;
            PickLog.step(this, "action " + forAction + " in the form now holds «" + name + "» at " + copy);
            renderActions();
        } else {
            ClipStore.delete(copy);
            PickLog.step(this, "no action was waiting for this file");
        }
        Toast.makeText(this, "المقطع اتحفظ جوه التطبيق", Toast.LENGTH_SHORT).show();
        if (formWasOpen) restoreForm();
    }

    private String nameOf(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (i >= 0) {
                    String n = c.getString(i);
                    if (n != null) return n;
                }
            }
        } catch (Throwable ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "" : last;
    }

    // ---------- watching ----------

    private void toggleWatch() {
        boolean on = store.watchOn();
        if (on) {
            stopService(new Intent(this, WatchService.class));
            store.setWatchOn(false);
            refresh();
            return;
        }
        if (store.load().isEmpty()) {
            Toast.makeText(this, "ظبط قاعدة الأول", Toast.LENGTH_LONG).show();
            return;
        }
        if (needsCall() && !granted(Manifest.permission.CALL_PHONE)) {
            ask(Manifest.permission.CALL_PHONE, "عشان القاعدة تقدر تتصل بالرقم اللي انت كتبته من غير ما تسألك كل مرة.");
            return;
        }
        store.setWatchOn(true);
        Intent svc = new Intent(this, WatchService.class);
        svc.setAction(WatchService.ACTION_USER_START);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
        refresh();
    }

    private boolean needsCall() {
        for (Rule r : store.load()) {
            if (!r.enabled || r.actions == null) continue;
            for (Action a : r.actions) if (Rule.CALL.equals(a.type)) return true;
        }
        return false;
    }

    // ---------- permissions ----------

    private void buildPermissions() {
        permsBox.removeAllViews();
        permBtn(Manifest.permission.CALL_PHONE, "الاتصال بأرقام");
        permBtn(Manifest.permission.SEND_SMS, "إرسال رسائل");
        permBtn(Manifest.permission.READ_CALL_LOG, "معرفة المكالمات الفايتة");
        permBtn(Manifest.permission.READ_PHONE_STATE, "اختيار الشريحة");
        if (Build.VERSION.SDK_INT >= 33) permBtn(Manifest.permission.POST_NOTIFICATIONS, "الإشعارات");
        // the OEM screens are the ones that decide whether the service survives on a Xiaomi, Oppo, Vivo
        Button sys = compactButton("خلي النظام ما يقفلش التطبيق");
        sys.setTextColor(INK);
        sys.setBackgroundColor(CARD);
        sys.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openBackgroundSettings(); }
        });
        permsBox.addView(sys, buttonParams());

        // what the app did with his clip, in words he can send to me from the phone itself
        Button diag = compactButton("تشخيص المقطع");
        diag.setTextColor(INK);
        diag.setBackgroundColor(CARD);
        diag.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showClipDiagnostics(); }
        });
        permsBox.addView(diag, buttonParams());

        // what the app itself saw each time a rule fired, for the notifications his phone does not keep
        Button fireLog = compactButton("سجل");
        fireLog.setTextColor(INK);
        fireLog.setBackgroundColor(CARD);
        fireLog.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showFireLog(); }
        });
        permsBox.addView(fireLog, buttonParams());
    }

    /**
     * Every clip rule and what the app knows about its file right now, then the step-by-step log of the last
     * picks, with a button that puts the whole thing on the clipboard so he can paste it in a message.
     */
    private void showClipDiagnostics() {
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        for (Rule r : store.load()) {
            if (r.actions == null) continue;
            for (int i = 0; i < r.actions.size(); i++) {
                Action a = r.actions.get(i);
                if (!(Rule.SOUND.equals(a.type) || Rule.CLIP.equals(a.type))) continue;
                any = true;
                sb.append(Rule.describeTrigger(r)).append(" → ").append(a.describe("")).append('\n');
                sb.append("الملف اللي القاعدة بتشاور عليه: ").append(a.clipUri.isEmpty() ? "مفيش" : a.clipUri).append('\n');
                if (a.clipPath.isEmpty()) {
                    sb.append("نسخة جوه التطبيق: مفيش\n");
                } else {
                    long size = ClipStore.exists(a.clipPath) ? new java.io.File(a.clipPath).length() : -1;
                    sb.append("نسخة جوه التطبيق: ").append(a.clipPath)
                            .append(size >= 0 ? " (" + size + " بايت)" : " (مش موجودة)").append('\n');
                }
                sb.append("التطبيق يقدر يفتحه دلوقتي؟ ").append(clipOpenable(a) ? "أيوه" : "لأ").append('\n');
            }
            sb.append("آخر خطأ: ").append(r.lastError.isEmpty() ? "مفيش" : r.lastError).append('\n');
            sb.append('\n');
        }
        if (!any) sb.append("مفيش قواعد صوت\n\n");
        sb.append("--- سجل آخر المحاولات (الأحدث فوق) ---\n");
        String log = PickLog.text(this);
        sb.append(log.isEmpty() ? "مفيش حاجة متسجلة" : log);
        final String body = sb.toString();

        TextView t = text(body, 12, INK, Typeface.NORMAL);
        t.setTextIsSelectable(true);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        ScrollView sc = new ScrollView(this);
        sc.addView(t);
        new AlertDialog.Builder(this)
                .setTitle("تشخيص المقطع")
                .setView(sc)
                .setPositiveButton("انسخ", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("تشخيص المقطع", body));
                        Toast.makeText(MainActivity.this, "اتنسخ، ابعته في رسالة", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("امسح السجل", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { PickLog.clear(MainActivity.this); }
                })
                .setNegativeButton("قفل", null)
                .show();
    }

    /** The last fifty fires, newest first, with a button that puts them on the clipboard. */
    private void showFireLog() {
        String log = FireLog.text(this);
        if (log.isEmpty()) log = "لسه مفيش حاجة اشتغلت.";
        TextView t = text(log, 13, INK, Typeface.NORMAL);
        t.setTextIsSelectable(true);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        ScrollView sc = new ScrollView(this);
        sc.addView(t);
        final String body = log;
        new AlertDialog.Builder(this)
                .setTitle("سجل اللي حصل")
                .setView(sc)
                .setPositiveButton("انسخ", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("سجل", body));
                        Toast.makeText(MainActivity.this, "اتنسخ، ابعته في رسالة", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("امسح السجل", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { FireLog.clear(MainActivity.this); }
                })
                .setNegativeButton("قفل", null)
                .show();
    }

    /** Plays a rule's sound right now, so he can see it work without waiting for the trigger. */
    private void testClip(final Rule r) {
        PickLog.step(this, "he tapped «جرّب الصوت دلوقتي» on rule " + r.id);
        new Thread(new Runnable() {
            @Override public void run() {
                final String err = Actions.testSounds(MainActivity.this, r);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        r.lastError = err == null ? "" : err;
                        if (err == null) r.lastFiredAt = System.currentTimeMillis();
                        store.put(r);
                        PickLog.step(MainActivity.this, "the test play "
                                + (err == null ? "worked" : "failed: " + err));
                        Toast.makeText(MainActivity.this, err == null ? "المقطع اشتغل" : err, Toast.LENGTH_LONG).show();
                        refresh();
                    }
                });
            }
        }).start();
    }

    /** Can the app open this rule's clip right now: its own copy, or the file the rule still points at. */
    private boolean clipOpenable(Action a) {
        if (a == null) return false;
        if (ClipStore.exists(a.clipPath)) return true;
        return a.clipUri != null && !a.clipUri.isEmpty() && openable(Uri.parse(a.clipUri));
    }

    /** Whether a file can really be read, asked the same way the player will ask. */
    private boolean openable(Uri uri) {
        if (uri == null) return false;
        try (android.content.res.AssetFileDescriptor a =
                     getContentResolver().openAssetFileDescriptor(uri, "r")) {
            return a != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** One button per permission, labelled by what it lets a rule do. */
    private void permBtn(final String perm, String label) {
        final boolean ok = granted(perm);
        Button b = compactButton(ok ? label + " ✓" : label);
        b.setTextColor(ok ? MUTED : INK);
        b.setBackgroundColor(ok ? 0xFFE6EBE9 : CARD);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (granted(perm)) {
                    Toast.makeText(MainActivity.this, "دي مسموحة", Toast.LENGTH_SHORT).show();
                } else {
                    ask(perm, why(perm));
                }
            }
        });
        permsBox.addView(b, buttonParams());
    }

    private String why(String perm) {
        if (Manifest.permission.CALL_PHONE.equals(perm)) return "عشان القاعدة تتصل بالرقم اللي انت كتبته.";
        if (Manifest.permission.SEND_SMS.equals(perm)) return "عشان القاعدة تبعت الرسالة اللي انت كتبتها.";
        if (Manifest.permission.READ_CALL_LOG.equals(perm)) return "عشان يعرف إن فيه مكالمة فايتة من الرقم اللي انت حددته.";
        if (Manifest.permission.READ_PHONE_STATE.equals(perm)) return "عشان يعرف الشرائح اللي في التليفون وتختار القاعدة تتصرف من أنهي واحدة.";
        return "عشان تعرف إن قاعدة اشتغلت.";
    }

    private Button compactButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private LinearLayout.LayoutParams buttonParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        return lp;
    }

    private boolean granted(String perm) {
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private void ask(final String perm, String why) {
        new AlertDialog.Builder(this)
                .setTitle("ليه محتاج الصلاحية دي؟")
                .setMessage(why)
                .setPositiveButton("اسمح", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        requestPermissions(new String[]{perm}, 7);
                    }
                })
                .setNegativeButton("مش دلوقتي", null)
                .show();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        refresh();
        for (int i = 0; i < results.length; i++) {
            if (results[i] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "من غير الصلاحية دي القاعدة مش هتقدر تنفذ الحركة", Toast.LENGTH_LONG).show();
            }
        }
    }

    /**
     * Opens whatever screen this phone actually uses to stop killing the app in the background. The OEM
     * intents come first because on MIUI/HyperOS the standard settings page does not switch autostart.
     */
    private void openBackgroundSettings() {
        Intent[] tries = new Intent[]{
                new Intent().setComponent(new android.content.ComponentName("com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                new Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
                new Intent("miui.intent.action.APP_PERM_EDITOR")
                        .setComponent(new android.content.ComponentName("com.miui.securitycenter",
                                "com.miui.permcenter.permissions.PermissionsEditorActivity"))
                        .putExtra("extra_pkgname", getPackageName()),
                new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())),
        };
        for (Intent i : tries) {
            try {
                if (i.resolveActivity(getPackageManager()) == null) {
                    Log.i(PICK_TAG, "no answer for " + i);
                    continue;
                }
                Log.i(PICK_TAG, "opening settings with " + i);
                startActivity(i);
                return;
            } catch (Throwable t) {
                Log.w(PICK_TAG, i + " did not open: " + t);
            }
        }
        Toast.makeText(this, "مفيش شاشة إعدادات أقدر أفتحها", Toast.LENGTH_LONG).show();
    }

    private void openAppPermissionPage() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Throwable ignored) { }
        }
    }

    // ---------- small view helpers ----------

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout card() {
        LinearLayout l = column();
        l.setBackgroundColor(CARD);
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        l.setLayoutParams(lp);
        return l;
    }

    private TextView text(String s, int size, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, style);
        t.setGravity(Gravity.START);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 13, MUTED, Typeface.BOLD);
        t.setPadding(0, dp(10), 0, dp(2));
        return t;
    }

    private TextView section(String s) {
        TextView t = text(s, 18, INK, Typeface.BOLD);
        t.setPadding(0, dp(18), 0, dp(8));
        return t;
    }

    private EditText field(LinearLayout parent, String hint, String value, int type) {
        EditText e = new EditText(this);
        if (!hint.isEmpty()) e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setInputType(type);
        e.setGravity(Gravity.START);
        parent.addView(e);
        return e;
    }

    private int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
        return 0;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

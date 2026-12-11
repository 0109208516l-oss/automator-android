package com.manhazem.automator;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.ParcelFileDescriptor;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.List;

/** Shared helpers for the instrumented tests. Plain class, not a test itself. */
public class Helper {

    static Instrumentation inst() {
        return InstrumentationRegistry.getInstrumentation();
    }

    static Context app() {
        return ApplicationProvider.getApplicationContext();
    }

    static String pkg() {
        return app().getPackageName();
    }

    /** Runs a shell command on the emulator and returns what it printed. */
    static String shell(String command) {
        ParcelFileDescriptor pfd = inst().getUiAutomation().executeShellCommand(command);
        StringBuilder out = new StringBuilder();
        try (InputStream in = new FileInputStream(pfd.getFileDescriptor())) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.append(new String(buf, 0, n, "UTF-8"));
        } catch (Throwable ignored) {
        } finally {
            try { pfd.close(); } catch (Throwable ignored) { }
        }
        return out.toString();
    }

    static void grant(String permission) {
        try {
            inst().getUiAutomation().grantRuntimePermission(pkg(), permission);
        } catch (Throwable ignored) {
        }
    }

    static boolean granted(String permission) {
        return app().checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static void clearRules() {
        SharedPreferences p = app().getSharedPreferences("rules_v1", Context.MODE_PRIVATE);
        p.edit().clear().commit();
    }

    static int simCount() {
        List<Sims.Info> sims = Sims.active(app());
        return sims == null ? 0 : sims.size();
    }

    static String describeSims() {
        List<Sims.Info> sims = Sims.active(app());
        if (sims == null) return "the app could not read the SIM list";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < sims.size(); i++) {
            b.append(RuleEngine.simLabel(i))
                    .append(sims.get(i).isDefault ? " (default)" : "")
                    .append(sims.get(i).carrier.isEmpty() ? "" : " " + sims.get(i).carrier)
                    .append("; ");
        }
        return sims.size() + " SIM(s): " + b;
    }

    /** Waits for a shell command's output to contain something, up to a timeout. */
    static boolean waitForShell(String command, String needle, int timeoutSeconds) {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (shell(command).contains(needle)) return true;
            try { Thread.sleep(2000); } catch (InterruptedException ignored) { }
        }
        return shell(command).contains(needle);
    }

    static String notifications() {
        return shell("dumpsys notification --noredact");
    }
}

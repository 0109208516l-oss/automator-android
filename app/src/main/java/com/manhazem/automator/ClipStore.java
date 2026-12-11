package com.manhazem.automator;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Keeps his clip inside the app. The moment he picks a file it is copied into the app's own storage, so the
 * rule cannot break because he moved, renamed or deleted the original, or because a cache was cleared.
 */
public class ClipStore {

    private static final String TAG = "AutomatorClip";
    /** A clip for a rule is a ring, not a film: 20 MB is generous. */
    public static final long MAX_BYTES = 20L * 1024L * 1024L;
    /** And ten minutes of audio is already far beyond anything a rule needs. */
    public static final long MAX_MS = 10L * 60L * 1000L;

    private static File folder(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "clips");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static boolean exists(String path) {
        return path != null && !path.isEmpty() && new File(path).isFile();
    }

    /**
     * Copies the picked file in and returns the copy's path. Throws with a short Arabic reason when the file
     * is too big, too long, or cannot be read.
     */
    public static String copyIn(Context ctx, Uri uri, String displayName) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        long size = -1;
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.SIZE, OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) size = c.getLong(i);
                int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (n >= 0 && displayName != null && displayName.isEmpty() && !c.isNull(n)) {
                    displayName = c.getString(n);
                }
            }
        } catch (Throwable ignored) {
        }
        if (size > MAX_BYTES) throw new Exception("الملف كبير أوي. اختار مقطع أصغر من ٢٠ ميجا.");
        PickLog.step(ctx, "copy: the provider says the file is «" + displayName + "», "
                + (size >= 0 ? size + " bytes" : "size unknown") + " at " + uri);

        long lengthMs = -1;
        try (InputStream probe = cr.openInputStream(uri)) {
            if (probe == null) throw new Exception("مقدرتش أقرا الملف");
            PickLog.step(ctx, "copy: reading it into the app");
            File probeFile = new File(folder(ctx), "probe");
            try (FileOutputStream out = new FileOutputStream(probeFile)) {
                byte[] buf = new byte[65536];
                long total = 0;
                int n;
                while ((n = probe.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) {
                        probeFile.delete();
                        throw new Exception("الملف كبير أوي. اختار مقطع أصغر من ٢٠ ميجا.");
                    }
                    out.write(buf, 0, n);
                }
                size = total;
            }
            PickLog.step(ctx, "copy: " + size + " bytes read");
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(probeFile.getAbsolutePath());
                String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (d != null) lengthMs = Long.parseLong(d);
            } catch (Throwable ignored) {
            } finally {
                try { mmr.release(); } catch (Throwable ignored) { }
            }
            if (lengthMs > MAX_MS) {
                probeFile.delete();
                throw new Exception("المقطع طويل أوي. اختار مقطع أقصر من ١٠ دقايق.");
            }
            String name = safeName(displayName);
            File dest = new File(folder(ctx), System.currentTimeMillis() + "-" + name);
            if (!probeFile.renameTo(dest)) {
                throw new Exception("مقدرتش أحفظ المقطع في التطبيق");
            }
            PickLog.step(ctx, "copy: stored at " + dest.getAbsolutePath() + " (" + dest.length() + " bytes, "
                    + (dest.isFile() && dest.length() == size ? "checked" : "SIZE MISMATCH") + ", "
                    + lengthMs + " ms)");
            Log.i(TAG, "clip copied into the app: " + dest.getAbsolutePath() + " (" + size + " bytes, "
                    + lengthMs + " ms)");
            return dest.getAbsolutePath();
        } catch (Exception e) {
            PickLog.step(ctx, "copy: stopped — " + e.getMessage());
            throw e;
        } catch (Throwable t) {
            Log.w(TAG, "could not copy the clip in: " + t);
            PickLog.step(ctx, "copy: stopped — " + t);
            throw new Exception("مقدرتش أقرا الملف. جرب ملف تاني.");
        }
    }

    public static void delete(String path) {
        if (path == null || path.isEmpty()) return;
        try {
            File f = new File(path);
            if (f.isFile() && f.delete()) Log.i(TAG, "clip copy deleted: " + path);
        } catch (Throwable ignored) {
        }
    }

    private static String safeName(String name) {
        if (name == null || name.trim().isEmpty()) return "clip.mp3";
        String n = name.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        if (n.length() > 60) n = n.substring(n.length() - 60);
        return n;
    }
}

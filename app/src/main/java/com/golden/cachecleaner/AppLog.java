package com.golden.cachecleaner;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Registro de diagnóstico simple (últimas 400 líneas), visible desde la app. */
public final class AppLog {
    private static final int MAX = 400;
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private static File file;
    private static final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private AppLog() {
    }

    public static synchronized void init(Context ctx) {
        if (file != null) return;
        file = new File(ctx.getApplicationContext().getFilesDir(), "registro.txt");
        try {
            if (file.exists()) {
                String txt = new String(java.nio.file.Files.readAllBytes(file.toPath()), "UTF-8");
                for (String l : txt.split("\n")) if (!l.isEmpty()) push(l);
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized void d(String msg) {
        String l = fmt.format(new Date()) + "  " + msg;
        push(l);
        android.util.Log.d("CacheCleaner", msg);
        if (file != null) {
            try (FileOutputStream os = new FileOutputStream(file, true)) {
                os.write((l + "\n").getBytes("UTF-8"));
            } catch (Exception ignored) {
            }
            if (file.length() > 200_000) rewrite();
        }
    }

    private static void push(String l) {
        lines.addLast(l);
        while (lines.size() > MAX) lines.removeFirst();
    }

    private static void rewrite() {
        try (FileOutputStream os = new FileOutputStream(file, false)) {
            for (String l : lines) os.write((l + "\n").getBytes("UTF-8"));
        } catch (Exception ignored) {
        }
    }

    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        sb.append("Equipo: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT)
                .append(") · app ").append(BuildConfigLite.VERSION).append("\n\n");
        for (String l : lines) sb.append(l).append('\n');
        return sb.toString();
    }

    public static synchronized void clear() {
        lines.clear();
        if (file != null) //noinspection ResultOfMethodCallIgnored
            file.delete();
    }

    /** Versión mostrada en el registro (sin depender de BuildConfig). */
    public static final class BuildConfigLite {
        public static final String VERSION = "1.0";
    }
}

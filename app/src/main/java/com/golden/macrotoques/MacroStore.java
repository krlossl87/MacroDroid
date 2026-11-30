package com.golden.macrotoques;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Guarda cada perfil como un archivo JSON en el almacenamiento privado de la app. */
public class MacroStore {

    private static final String PREFS = "macrotoques";
    private static final String KEY_SELECTED = "selected_id";

    private final Context ctx;
    private final File dir;

    public MacroStore(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.dir = new File(this.ctx.getFilesDir(), "macros");
        if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
    }

    public List<Macro> list() {
        List<Macro> out = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                try {
                    out.add(Macro.fromJson(new JSONObject(readAll(new FileInputStream(f)))));
                } catch (Exception ignored) {
                    // archivo dañado: se ignora
                }
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.createdAt, a.createdAt));
        return out;
    }

    public Macro load(String id) {
        if (id == null) return null;
        File f = new File(dir, safe(id) + ".json");
        if (!f.exists()) return null;
        try {
            return Macro.fromJson(new JSONObject(readAll(new FileInputStream(f))));
        } catch (Exception e) {
            return null;
        }
    }

    public boolean save(Macro m) {
        File f = new File(dir, safe(m.id) + ".json");
        try (FileOutputStream os = new FileOutputStream(f)) {
            os.write(m.toJson().toString(2).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public void delete(String id) {
        //noinspection ResultOfMethodCallIgnored
        new File(dir, safe(id) + ".json").delete();
        if (id.equals(getSelectedId())) setSelectedId(null);
    }

    public String getSelectedId() {
        return prefs().getString(KEY_SELECTED, null);
    }

    public void setSelectedId(String id) {
        prefs().edit().putString(KEY_SELECTED, id).apply();
    }

    /** Perfil seleccionado, o el más reciente si no hay ninguno elegido. */
    public Macro getSelectedOrLatest() {
        Macro m = load(getSelectedId());
        if (m != null) return m;
        List<Macro> all = list();
        return all.isEmpty() ? null : all.get(0);
    }

    private SharedPreferences prefs() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String safe(String id) {
        return id.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    static String readAll(InputStream is) throws IOException {
        try (InputStream in = is) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toString("UTF-8");
        }
    }
}

package com.golden.macrotoques;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Un perfil de macro: lista de gestos grabados + opciones de reproducción. */
public class Macro {

    /** Un gesto de un dedo (toque, toque largo o deslizamiento). */
    public static class Gesture {
        /** Momento de inicio, en ms desde el comienzo de la macro. */
        public long start;
        /** Puntos del recorrido: x, y (px de pantalla) y t (ms desde el inicio del gesto). */
        public final List<float[]> points = new ArrayList<>();

        public long duration() {
            if (points.isEmpty()) return 0;
            return (long) points.get(points.size() - 1)[2];
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("start", start);
            JSONArray arr = new JSONArray();
            for (float[] p : points) {
                JSONArray pt = new JSONArray();
                pt.put(Math.round(p[0]));
                pt.put(Math.round(p[1]));
                pt.put(Math.round(p[2]));
                arr.put(pt);
            }
            o.put("points", arr);
            return o;
        }

        static Gesture fromJson(JSONObject o) throws JSONException {
            Gesture g = new Gesture();
            g.start = o.getLong("start");
            JSONArray arr = o.getJSONArray("points");
            for (int i = 0; i < arr.length(); i++) {
                JSONArray pt = arr.getJSONArray(i);
                g.points.add(new float[]{(float) pt.getDouble(0), (float) pt.getDouble(1), (float) pt.getDouble(2)});
            }
            return g;
        }
    }

    public String id = UUID.randomUUID().toString();
    public String name = "Macro";
    public long createdAt = System.currentTimeMillis();
    /** Cantidad de repeticiones; 0 = infinito (hasta que la detengas). */
    public int repeat = 1;
    /** Velocidad: 2.0 = esperas entre gestos a la mitad. No altera la duración de cada gesto. */
    public float speed = 1f;
    /** Pausa entre repeticiones, en ms. */
    public long loopDelayMs = 500;
    /** Resolución de pantalla al grabar (para reescalar si cambia). */
    public int screenW, screenH;
    public final List<Gesture> gestures = new ArrayList<>();

    public long totalDuration() {
        long max = 0;
        for (Gesture g : gestures) max = Math.max(max, g.start + g.duration());
        return max;
    }

    public String summary() {
        String rep = repeat == 0 ? "∞" : String.valueOf(repeat);
        return gestures.size() + " gestos · " + String.format(java.util.Locale.US, "%.1f", totalDuration() / 1000f)
                + " s · x" + trimFloat(speed) + " · repetir " + rep;
    }

    static String trimFloat(float f) {
        if (f == (long) f) return String.valueOf((long) f);
        return String.valueOf(f);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("format", "macrotoques-1");
        o.put("id", id);
        o.put("name", name);
        o.put("createdAt", createdAt);
        o.put("repeat", repeat);
        o.put("speed", (double) speed);
        o.put("loopDelayMs", loopDelayMs);
        o.put("screenW", screenW);
        o.put("screenH", screenH);
        JSONArray arr = new JSONArray();
        for (Gesture g : gestures) arr.put(g.toJson());
        o.put("gestures", arr);
        return o;
    }

    public static Macro fromJson(JSONObject o) throws JSONException {
        Macro m = new Macro();
        m.id = o.optString("id", m.id);
        m.name = o.optString("name", "Macro");
        m.createdAt = o.optLong("createdAt", m.createdAt);
        m.repeat = Math.max(0, o.optInt("repeat", 1));
        m.speed = (float) o.optDouble("speed", 1.0);
        if (m.speed <= 0) m.speed = 1f;
        m.loopDelayMs = Math.max(0, o.optLong("loopDelayMs", 500));
        m.screenW = o.optInt("screenW", 0);
        m.screenH = o.optInt("screenH", 0);
        JSONArray arr = o.getJSONArray("gestures");
        for (int i = 0; i < arr.length(); i++) m.gestures.add(Gesture.fromJson(arr.getJSONObject(i)));
        return m;
    }

    public Macro copyAsNew(String newName) throws JSONException {
        Macro c = fromJson(toJson());
        c.id = UUID.randomUUID().toString();
        c.name = newName;
        c.createdAt = System.currentTimeMillis();
        return c;
    }
}

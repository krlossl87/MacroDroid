package com.golden.macrotoques;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Editor de un perfil: nombre, repeticiones/infinito, velocidad decimal, pausa, gestos. */
public class EditorActivity extends Activity {

    public static final String EXTRA_ID = "id";
    public static final String EXTRA_NEW = "nuevo";

    private MacroStore store;
    private Macro macro;
    private EditText etName, etRepeat, etSpeed, etPause;
    private Switch swInfinite;
    private TextView tvInfo;
    private LinearLayout gestureList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        store = new MacroStore(this);
        macro = store.load(getIntent().getStringExtra(EXTRA_ID));
        if (macro == null) {
            Toast.makeText(this, "No se encontró el perfil", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        boolean isNew = getIntent().getBooleanExtra(EXTRA_NEW, false);
        setTitle(isNew ? "Guardar macro nueva" : "Editar macro");

        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(12), dp(18), dp(24));
        sv.addView(root);

        // ---- nombre ----
        label(root, "Nombre");
        etName = new EditText(this);
        etName.setSingleLine(true);
        etName.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        etName.setText(macro.name);
        root.addView(etName);

        tvInfo = new TextView(this);
        tvInfo.setTextColor(Color.GRAY);
        tvInfo.setPadding(0, dp(4), 0, dp(4));
        root.addView(tvInfo);

        // ---- repeticiones ----
        label(root, "Repeticiones");
        LinearLayout repRow = new LinearLayout(this);
        repRow.setOrientation(LinearLayout.HORIZONTAL);
        repRow.setGravity(Gravity.CENTER_VERTICAL);
        etRepeat = new EditText(this);
        etRepeat.setInputType(InputType.TYPE_CLASS_NUMBER);
        etRepeat.setSingleLine(true);
        etRepeat.setHint("veces");
        swInfinite = new Switch(this);
        swInfinite.setText("Infinito");
        repRow.addView(etRepeat, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        repRow.addView(swInfinite, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(repRow);
        if (macro.repeat == 0) {
            swInfinite.setChecked(true);
            etRepeat.setText("1");
            etRepeat.setEnabled(false);
        } else {
            etRepeat.setText(String.valueOf(macro.repeat));
        }
        swInfinite.setOnCheckedChangeListener((CompoundButton b, boolean on) -> etRepeat.setEnabled(!on));
        hint(root, "En infinito se detiene con ■ en el panel o con Volumen ‑.");

        // ---- velocidad ----
        label(root, "Velocidad (0.1 a 20, admite decimales)");
        etSpeed = decimalField(fmt(macro.speed));
        root.addView(etSpeed);
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        for (String p : new String[]{"0.5", "1", "1.5", "2", "3", "5"}) {
            Button b = new Button(this);
            b.setText(p + "x");
            b.setAllCaps(false);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(0, 0, 0, 0);
            b.setOnClickListener(v -> etSpeed.setText(p));
            presets.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(presets);
        hint(root, "2 = el doble de rápido (esperas y gestos a la mitad). 0.5 = a la mitad de velocidad.");

        // ---- pausa ----
        label(root, "Pausa entre repeticiones (segundos)");
        etPause = decimalField(fmt(macro.loopDelayMs / 1000f));
        root.addView(etPause);

        TextWatcher tw = new SimpleWatcher(this::updateInfo);
        etSpeed.addTextChangedListener(tw);
        etRepeat.addTextChangedListener(tw);
        etPause.addTextChangedListener(tw);
        swInfinite.setOnCheckedChangeListener((b, on) -> {
            etRepeat.setEnabled(!on);
            updateInfo();
        });

        // ---- botones ----
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(0, dp(16), 0, 0);
        Button save = new Button(this);
        save.setText("Guardar");
        save.setOnClickListener(v -> {
            if (saveFromFields()) {
                Toast.makeText(this, "Guardado", Toast.LENGTH_SHORT).show();
                finish();
            }
        });
        Button play = new Button(this);
        play.setText("▶ Guardar y reproducir");
        play.setOnClickListener(v -> {
            if (!saveFromFields()) return;
            MacroService s = MacroService.get();
            if (s == null) {
                Toast.makeText(this, "Activá el servicio de accesibilidad", Toast.LENGTH_LONG).show();
                return;
            }
            if (s.isBusy()) {
                Toast.makeText(this, "Hay una grabación o reproducción en curso", Toast.LENGTH_SHORT).show();
                return;
            }
            s.playFromApp(macro.id);
            Toast.makeText(this, "Reproduciendo en 1,5 s (Volumen ‑ para detener)", Toast.LENGTH_SHORT).show();
            finish();
            moveTaskToBack(true);
        });
        row1.addView(save, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row1.addView(play, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button rerec = new Button(this);
        rerec.setText("Regrabar");
        rerec.setOnClickListener(v -> reRecord());
        Button del = new Button(this);
        del.setText("Eliminar");
        del.setTextColor(0xFFDC2626);
        del.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("¿Eliminar \"" + macro.name + "\"?")
                .setPositiveButton("Eliminar", (d, w) -> {
                    store.delete(macro.id);
                    finish();
                })
                .setNegativeButton("Cancelar", null)
                .show());
        row2.addView(rerec, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row2.addView(del, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row2);

        // ---- gestos ----
        TextView gh = new TextView(this);
        gh.setText("Gestos grabados (tocá ✕ para quitar uno)");
        gh.setTypeface(Typeface.DEFAULT_BOLD);
        gh.setTextSize(16);
        gh.setPadding(0, dp(20), 0, dp(4));
        root.addView(gh);
        gestureList = new LinearLayout(this);
        gestureList.setOrientation(LinearLayout.VERTICAL);
        root.addView(gestureList);

        setContentView(sv);
        rebuildGestures();
        updateInfo();

        if (isNew) {
            etName.requestFocus();
            etName.selectAll();
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        } else {
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        }
    }

    private boolean saveFromFields() {
        String name = etName.getText().toString().trim();
        if (TextUtils.isEmpty(name)) {
            etName.setError("Poné un nombre");
            return false;
        }
        int repeat;
        if (swInfinite.isChecked()) {
            repeat = 0;
        } else {
            Integer r = parseInt(etRepeat.getText().toString());
            if (r == null || r < 1 || r > 1_000_000) {
                etRepeat.setError("Número entero de 1 en adelante");
                return false;
            }
            repeat = r;
        }
        Float sp = parseDecimal(etSpeed.getText().toString());
        if (sp == null || sp < 0.1f || sp > 20f) {
            etSpeed.setError("Entre 0.1 y 20 (ej: 1.5)");
            return false;
        }
        Float pause = parseDecimal(etPause.getText().toString());
        if (pause == null || pause < 0 || pause > 3600) {
            etPause.setError("Segundos, ej: 0.5");
            return false;
        }
        macro.name = name;
        macro.repeat = repeat;
        macro.speed = sp;
        macro.loopDelayMs = Math.round(pause * 1000);
        if (!store.save(macro)) {
            Toast.makeText(this, "Error al guardar. ¿Almacenamiento lleno?", Toast.LENGTH_LONG).show();
            AppLog.d("EDITOR error al guardar " + macro.id);
            return false;
        }
        store.setSelectedId(macro.id);
        AppLog.d("EDITOR guardado '" + name + "' rep=" + (repeat == 0 ? "inf" : repeat) + " x" + sp + " pausa=" + pause + "s");
        return true;
    }

    private void reRecord() {
        MacroService s = MacroService.get();
        if (s == null) {
            Toast.makeText(this, "Activá el servicio de accesibilidad", Toast.LENGTH_LONG).show();
            return;
        }
        if (s.isBusy()) {
            Toast.makeText(this, "Hay una grabación o reproducción en curso", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Regrabar \"" + macro.name + "\"")
                .setMessage("Se conservan el nombre y la configuración; los gestos se reemplazan.\n\n"
                        + "Andá a la app donde querés grabar y tocá ● en el panel flotante. ■ para terminar.")
                .setPositiveButton("Entendido", (d, w) -> {
                    saveFromFields();
                    s.armReRecord(macro.id);
                    finish();
                    moveTaskToBack(true);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void rebuildGestures() {
        gestureList.removeAllViews();
        for (int i = 0; i < macro.gestures.size(); i++) {
            final int idx = i;
            Macro.Gesture g = macro.gestures.get(i);
            float[] p0 = g.points.get(0);
            float[] pN = g.points.get(g.points.size() - 1);
            String kind;
            float dx = pN[0] - p0[0], dy = pN[1] - p0[1];
            if (dx * dx + dy * dy < 15 * 15) kind = g.duration() >= 450 ? "Toque largo" : "Toque";
            else kind = "Deslizar → (" + Math.round(pN[0]) + "," + Math.round(pN[1]) + ")";

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = new TextView(this);
            t.setText(String.format(Locale.US, "#%d  %.2f s  %s en (%d,%d)  %d ms",
                    i + 1, g.start / 1000f, kind, Math.round(p0[0]), Math.round(p0[1]), g.duration()));
            t.setTextSize(13);
            TextView x = new TextView(this);
            x.setText("✕");
            x.setTextSize(18);
            x.setTextColor(0xFFDC2626);
            x.setPadding(dp(12), dp(6), dp(8), dp(6));
            x.setOnClickListener(v -> {
                if (macro.gestures.size() <= 1) {
                    Toast.makeText(this, "La macro necesita al menos un gesto", Toast.LENGTH_SHORT).show();
                    return;
                }
                macro.gestures.remove(idx);
                store.save(macro);
                rebuildGestures();
                updateInfo();
            });
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(x);
            gestureList.addView(row);
        }
    }

    private void updateInfo() {
        Float sp = parseDecimal(etSpeed.getText().toString());
        float speed = (sp == null || sp <= 0) ? macro.speed : sp;
        float base = macro.totalDuration() / 1000f;
        String reps;
        if (swInfinite.isChecked()) reps = "infinito";
        else {
            Integer r = parseInt(etRepeat.getText().toString());
            reps = (r == null ? "?" : r) + " vez/veces";
        }
        tvInfo.setText(String.format(Locale.US, "%d gestos · %.1f s grabados → %.1f s por vuelta a x%s · %s",
                macro.gestures.size(), base, base / speed, fmt(speed), reps));
    }

    // ---------------------------------------------------------------------

    private EditText decimalField(String value) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        // Aceptar coma o punto, sin importar el idioma del teclado
        e.setKeyListener(DigitsKeyListener.getInstance("0123456789.,"));
        e.setText(value);
        return e;
    }

    static Float parseDecimal(String s) {
        try {
            String t = s.trim().replace(',', '.');
            if (t.isEmpty()) return null;
            float f = Float.parseFloat(t);
            return Float.isNaN(f) || Float.isInfinite(f) ? null : f;
        } catch (Exception e) {
            return null;
        }
    }

    static Integer parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    static String fmt(float f) {
        String s = String.format(Locale.US, "%.2f", f);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    private void label(LinearLayout root, String text) {
        TextView l = new TextView(this);
        l.setText(text);
        l.setTypeface(Typeface.DEFAULT_BOLD);
        l.setPadding(0, dp(14), 0, 0);
        root.addView(l);
    }

    private void hint(LinearLayout root, String text) {
        TextView l = new TextView(this);
        l.setText(text);
        l.setTextSize(12);
        l.setTextColor(Color.GRAY);
        root.addView(l);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static class SimpleWatcher implements TextWatcher {
        private final Runnable r;

        SimpleWatcher(Runnable r) {
            this.r = r;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int a, int b, int c) {
        }

        @Override
        public void onTextChanged(CharSequence s, int a, int b, int c) {
        }

        @Override
        public void afterTextChanged(Editable e) {
            r.run();
        }
    }
}

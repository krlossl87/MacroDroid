package com.golden.macrotoques;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final int REQ_EXPORT = 1;
    private static final int REQ_IMPORT = 2;

    private MacroStore store;
    private TextView status;
    private Button btnService, btnPanel;
    private final List<Macro> macros = new ArrayList<>();
    private MacroAdapter adapter;
    private TextView empty;
    private Macro pendingExport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new MacroStore(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(8));

        status = new TextView(this);
        status.setTextSize(14);
        status.setPadding(0, 0, 0, dp(8));
        root.addView(status);

        btnService = new Button(this);
        btnService.setOnClickListener(v -> openAccessibilitySettings());
        root.addView(btnService);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        btnPanel = new Button(this);
        btnPanel.setOnClickListener(v -> togglePanel());
        Button btnImport = new Button(this);
        btnImport.setText("Importar");
        btnImport.setOnClickListener(v -> startImport());
        row.addView(btnPanel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(btnImport, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row);

        TextView header = new TextView(this);
        header.setText("Perfiles guardados");
        header.setTextSize(18);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setPadding(0, dp(16), 0, dp(4));
        root.addView(header);

        empty = new TextView(this);
        empty.setText("Todavía no hay macros. Activá el servicio, tocá ● en el panel flotante, "
                + "hacé tus toques en cualquier app y tocá ■ para guardar.");
        empty.setPadding(0, dp(8), 0, dp(8));
        root.addView(empty);

        ListView list = new ListView(this);
        adapter = new MacroAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> showOptions(macros.get(pos)));
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView help = new TextView(this);
        help.setTextSize(12);
        help.setTextColor(Color.GRAY);
        help.setText("Panel: ⠿ mover · ● grabar/■ parar · ▶ reproducir el perfil elegido · ☰ elegir perfil · ✕ ocultar.\n"
                + "Durante la reproducción, Volumen ‑ la detiene.\n"
                + "Si Android no deja activar el servicio (\"configuración restringida\"): Ajustes › Apps › Macro Toques › ⋮ › Permitir configuración restringida.");
        help.setPadding(0, dp(8), 0, 0);
        root.addView(help);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        boolean on = MacroService.get() != null;
        status.setText(on ? "✅ Servicio activo" : "⚠️ El servicio de accesibilidad está desactivado");
        status.setTextColor(on ? 0xFF15803D : 0xFFB45309);
        btnService.setText(on ? "Ajustes de accesibilidad" : "Activar servicio de accesibilidad");
        btnPanel.setEnabled(on);
        btnPanel.setText(on && MacroService.get().isPanelVisible() ? "Ocultar panel" : "Mostrar panel");

        macros.clear();
        macros.addAll(store.list());
        empty.setVisibility(macros.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void openAccessibilitySettings() {
        Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        // En algunos equipos esto abre directo el detalle del servicio
        Bundle b = new Bundle();
        String comp = new ComponentName(this, MacroService.class).flattenToString();
        b.putString(":settings:fragment_args_key", comp);
        i.putExtra(":settings:fragment_args_key", comp);
        i.putExtra(":settings:show_fragment_args", b);
        startActivity(i);
        Toast.makeText(this, "Buscá \"Macro Toques\" y activalo", Toast.LENGTH_LONG).show();
    }

    private void togglePanel() {
        MacroService s = MacroService.get();
        if (s == null) return;
        if (s.isPanelVisible()) s.hidePanel();
        else s.showPanel();
        refresh();
    }

    // ---------------------------------------------------------------------

    private void showOptions(Macro m) {
        String[] opts = {"▶ Reproducir", "Configurar (nombre, repeticiones, velocidad)", "Usar en el panel", "Duplicar", "Exportar a archivo", "Eliminar"};
        new AlertDialog.Builder(this)
                .setTitle(m.name)
                .setItems(opts, (d, which) -> {
                    switch (which) {
                        case 0: play(m); break;
                        case 1: edit(m); break;
                        case 2:
                            store.setSelectedId(m.id);
                            toast("Elegido para ▶ del panel");
                            refresh();
                            break;
                        case 3: duplicate(m); break;
                        case 4: startExport(m); break;
                        case 5: confirmDelete(m); break;
                    }
                })
                .show();
    }

    private void play(Macro m) {
        MacroService s = MacroService.get();
        if (s == null) {
            toast("Primero activá el servicio de accesibilidad");
            return;
        }
        if (s.isBusy()) {
            toast("Ya hay una grabación o reproducción en curso");
            return;
        }
        s.playFromApp(m.id);
        toast("Reproduciendo en 1,5 s… (Volumen ‑ para detener)");
        moveTaskToBack(true);
    }

    private void edit(Macro m) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);

        EditText name = field(box, "Nombre", m.name, InputType.TYPE_CLASS_TEXT);
        EditText repeat = field(box, "Repeticiones (0 = infinito)", String.valueOf(m.repeat), InputType.TYPE_CLASS_NUMBER);
        EditText speed = field(box, "Velocidad (1 = normal, 2 = el doble de rápido)", Macro.trimFloat(m.speed),
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText pause = field(box, "Pausa entre repeticiones (ms)", String.valueOf(m.loopDelayMs), InputType.TYPE_CLASS_NUMBER);

        new AlertDialog.Builder(this)
                .setTitle("Configurar perfil")
                .setView(box)
                .setPositiveButton("Guardar", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (!TextUtils.isEmpty(n)) m.name = n;
                    m.repeat = Math.max(0, parseInt(repeat.getText().toString(), m.repeat));
                    float sp = parseFloat(speed.getText().toString().replace(',', '.'), m.speed);
                    m.speed = Math.max(0.1f, Math.min(20f, sp));
                    m.loopDelayMs = Math.max(0, parseInt(pause.getText().toString(), (int) m.loopDelayMs));
                    if (!store.save(m)) toast("Error al guardar");
                    refresh();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private EditText field(LinearLayout box, String label, String value, int type) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setPadding(0, dp(10), 0, 0);
        box.addView(l);
        EditText e = new EditText(this);
        e.setInputType(type);
        e.setText(value);
        e.setSingleLine(true);
        box.addView(e);
        return e;
    }

    private void duplicate(Macro m) {
        try {
            Macro c = m.copyAsNew(m.name + " (copia)");
            store.save(c);
            refresh();
        } catch (Exception e) {
            toast("No se pudo duplicar");
        }
    }

    private void confirmDelete(Macro m) {
        new AlertDialog.Builder(this)
                .setTitle("¿Eliminar \"" + m.name + "\"?")
                .setPositiveButton("Eliminar", (d, w) -> {
                    store.delete(m.id);
                    refresh();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---- exportar / importar (archivos .json) ----

    private void startExport(Macro m) {
        pendingExport = m;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, m.name.replaceAll("[\\\\/:*?\"<>|]", "_") + ".json");
        startActivityForResult(i, REQ_EXPORT);
    }

    private void startImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
        startActivityForResult(i, REQ_IMPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT && pendingExport != null) {
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IllegalStateException();
                os.write(pendingExport.toJson().toString(2).getBytes(StandardCharsets.UTF_8));
                toast("Exportado");
            } catch (Exception e) {
                toast("Error al exportar");
            }
            pendingExport = null;
        } else if (requestCode == REQ_IMPORT) {
            try {
                String txt = MacroStore.readAll(getContentResolver().openInputStream(uri)).trim();
                int count = 0;
                if (txt.startsWith("[")) {
                    JSONArray arr = new JSONArray(txt);
                    for (int i = 0; i < arr.length(); i++) count += importOne(arr.getJSONObject(i));
                } else {
                    count = importOne(new JSONObject(txt));
                }
                toast(count + " perfil(es) importado(s)");
                refresh();
            } catch (Exception e) {
                toast("El archivo no es una macro válida");
            }
        }
    }

    private int importOne(JSONObject o) throws Exception {
        Macro m = Macro.fromJson(o);
        // Siempre como perfil nuevo, para no pisar uno existente
        Macro c = m.copyAsNew(m.name);
        return store.save(c) ? 1 : 0;
    }

    // ---------------------------------------------------------------------

    private class MacroAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return macros.size();
        }

        @Override
        public Object getItem(int i) {
            return macros.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row;
            TextView title, sub;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                title = (TextView) row.getChildAt(0);
                sub = (TextView) row.getChildAt(1);
            } else {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(4), dp(10), dp(4), dp(10));
                row.setGravity(Gravity.CENTER_VERTICAL);
                title = new TextView(MainActivity.this);
                title.setTextSize(16);
                sub = new TextView(MainActivity.this);
                sub.setTextSize(13);
                sub.setTextColor(Color.GRAY);
                row.addView(title);
                row.addView(sub);
            }
            Macro m = macros.get(pos);
            boolean sel = m.id.equals(store.getSelectedId());
            title.setText((sel ? "★ " : "") + m.name);
            title.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            sub.setText(m.summary());
            return row;
        }
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static float parseFloat(String s, float def) {
        try {
            return Float.parseFloat(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}

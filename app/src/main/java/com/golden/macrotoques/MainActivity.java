package com.golden.macrotoques;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int REQ_EXPORT = 1;
    private static final int REQ_IMPORT = 2;
    public static final String EXTRA_CLEAN_SUMMARY = "clean_summary";
    private static final String PREFS_CLEAN = "limpieza";
    private static final String KEY_EXCLUDED = "excluidas";
    private static final String STATE_AUTO_OPENED = "auto_abierto";

    private MacroStore store;
    private TextView status;
    private Button btnService, btnPanel, btnClean, btnRestricted;
    /** Ya mandamos al usuario a Accesibilidad en esta apertura (para no hacerlo en bucle). */
    private boolean autoOpened;
    private final List<Macro> macros = new ArrayList<>();
    private MacroAdapter adapter;
    private TextView empty;
    private Macro pendingExport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new MacroStore(this);
        AppLog.init(this);
        if (savedInstanceState != null) autoOpened = savedInstanceState.getBoolean(STATE_AUTO_OPENED);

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

        btnRestricted = new Button(this);
        btnRestricted.setText("¿El interruptor está gris? Permitir configuración restringida");
        btnRestricted.setAllCaps(false);
        btnRestricted.setOnClickListener(v -> openRestrictedSettingsHelp());
        root.addView(btnRestricted);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        btnPanel = new Button(this);
        btnPanel.setOnClickListener(v -> togglePanel());
        Button btnImport = new Button(this);
        btnImport.setText("Importar");
        btnImport.setOnClickListener(v -> startImport());
        row.addView(btnPanel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button btnLog = new Button(this);
        btnLog.setText("Registro");
        btnLog.setOnClickListener(v -> showLog());
        row.addView(btnImport, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(btnLog, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row);

        btnClean = new Button(this);
        btnClean.setText("🧹 Limpiar caché de apps");
        btnClean.setOnClickListener(v -> startCleanFlow());
        root.addView(btnClean);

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
        list.setOnItemClickListener((p, v, pos, id) -> openEditor(macros.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            showOptions(macros.get(pos));
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView help = new TextView(this);
        help.setTextSize(12);
        help.setTextColor(Color.GRAY);
        help.setText("Tocá un perfil para editarlo; mantenelo presionado para más opciones.\n"
                + "Panel: ⠿ mover · ● grabar/■ parar · ▶ reproducir el perfil elegido · ☰ elegir perfil · ✕ ocultar.\n"
                + "Durante la reproducción o la limpieza, Volumen ‑ la detiene.\n"
                + "Si Android no deja activar el servicio (\"configuración restringida\"): Ajustes › Apps › Macro Toques › ⋮ › Permitir configuración restringida.");
        help.setPadding(0, dp(8), 0, 0);
        root.addView(help);

        setContentView(root);
        handleCleanSummary(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleCleanSummary(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean(STATE_AUTO_OPENED, autoOpened);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        // A prueba de tontos: si el servicio está apagado, llevar directo a activarlo (una vez por apertura).
        if (MacroService.get() == null && !autoOpened) {
            autoOpened = true;
            status.postDelayed(() -> {
                if (MacroService.get() == null && !isFinishing()) openAccessibilitySettings();
            }, 400);
        }
    }

    private void refresh() {
        boolean on = MacroService.get() != null;
        status.setText(on ? "✅ Servicio activo" : "⚠️ El servicio de accesibilidad está desactivado");
        status.setTextColor(on ? 0xFF15803D : 0xFFB45309);
        btnService.setText(on ? "Ajustes de accesibilidad" : "Activar servicio de accesibilidad");
        btnPanel.setEnabled(on);
        btnClean.setEnabled(on);
        btnRestricted.setVisibility(on ? View.GONE : View.VISIBLE);
        btnPanel.setText(on && MacroService.get().isPanelVisible() ? "Ocultar panel" : "Mostrar panel");

        macros.clear();
        macros.addAll(store.list());
        empty.setVisibility(macros.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void openAccessibilitySettings() {
        String comp = new ComponentName(this, MacroService.class).flattenToString();
        // 1) Ficha directa del servicio. Android la reserva a apps del sistema, pero algunos
        //    equipos la dejan abrir: se intenta y, si no, se sigue con el plan B.
        try {
            Intent d = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS");
            d.putExtra(Intent.EXTRA_COMPONENT_NAME, comp);
            d.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY);
            startActivity(d);
            AppLog.d("Activación: abrí la ficha directa del servicio");
            toastLong("Activá el interruptor de Macro Toques");
            return;
        } catch (Exception e) {
            AppLog.d("Activación: ficha directa no permitida (" + e.getClass().getSimpleName() + "), uso la lista");
        }
        // 2) Lista de accesibilidad con Macro Toques resaltado (en los equipos que lo soportan).
        try {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            Bundle b = new Bundle();
            b.putString(":settings:fragment_args_key", comp);
            i.putExtra(":settings:fragment_args_key", comp);
            i.putExtra(":settings:show_fragment_args", b);
            startActivity(i);
        } catch (Exception e) {
            toast("No se pudo abrir Accesibilidad. Abrila desde Ajustes.");
            return;
        }
        boolean samsung = "samsung".equalsIgnoreCase(android.os.Build.MANUFACTURER);
        toastLong(samsung
                ? "Tocá «Aplicaciones instaladas» › Macro Toques › activar"
                : "Tocá «Macro Toques» y activalo");
    }

    /** Android 13+: las apps instaladas desde APK tienen la accesibilidad bloqueada hasta permitirla. */
    private void openRestrictedSettingsHelp() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null));
            startActivity(i);
            toastLong("Tocá ⋮ (arriba a la derecha) › Permitir configuración restringida. Después volvé.");
            autoOpened = false; // al volver, te llevo de nuevo a Accesibilidad
        } catch (Exception e) {
            toast("Ajustes › Apps › Macro Toques › ⋮ › Permitir configuración restringida");
        }
    }

    // ---------------------------------------------------------------------
    // Limpieza de caché
    // ---------------------------------------------------------------------

    private void handleCleanSummary(Intent intent) {
        if (intent == null) return;
        String summary = intent.getStringExtra(EXTRA_CLEAN_SUMMARY);
        if (summary == null) return;
        intent.removeExtra(EXTRA_CLEAN_SUMMARY);
        new AlertDialog.Builder(this)
                .setTitle("🧹 Limpieza terminada")
                .setMessage(summary)
                .setPositiveButton("Listo", null)
                .show();
    }

    private void startCleanFlow() {
        MacroService s = MacroService.get();
        if (s == null) {
            openAccessibilitySettings();
            return;
        }
        if (s.isBusy()) {
            toast("Ya hay una grabación, reproducción o limpieza en curso");
            return;
        }
        toast("Buscando apps…");
        new Thread(() -> {
            List<CacheCleaner.Target> apps = loadUserApps();
            runOnUiThread(() -> {
                if (!isFinishing()) showCleanPicker(apps);
            });
        }).start();
    }

    /** Apps instaladas por el usuario, ordenadas por nombre, sin las que nunca hay que tocar. */
    private List<CacheCleaner.Target> loadUserApps() {
        PackageManager pm = getPackageManager();
        Set<String> never = neverTouch(pm);
        List<CacheCleaner.Target> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (!CleanRules.shouldClean(ai.packageName, system, never, null)) continue;
            String label = String.valueOf(pm.getApplicationLabel(ai));
            out.add(new CacheCleaner.Target(ai.packageName, label));
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    /** Esta app, el launcher por defecto y el teclado por defecto. */
    private Set<String> neverTouch(PackageManager pm) {
        Set<String> s = new HashSet<>();
        s.add(getPackageName());
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null) s.add(ri.activityInfo.packageName);
        } catch (Exception ignored) {
        }
        try {
            String ime = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            ComponentName c = ime == null ? null : ComponentName.unflattenFromString(ime);
            if (c != null) s.add(c.getPackageName());
        } catch (Exception ignored) {
        }
        return s;
    }

    private void showCleanPicker(List<CacheCleaner.Target> apps) {
        if (apps.isEmpty()) {
            toast("No encontré apps instaladas por vos");
            return;
        }
        SharedPreferences prefs = getSharedPreferences(PREFS_CLEAN, MODE_PRIVATE);
        Set<String> excluded = new HashSet<>(prefs.getStringSet(KEY_EXCLUDED, new HashSet<>()));
        String[] names = new String[apps.size()];
        boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            names[i] = apps.get(i).label;
            checked[i] = !excluded.contains(apps.get(i).pkg);
        }
        new AlertDialog.Builder(this)
                .setTitle("Apps a limpiar (desmarcá las que no)")
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Empezar", (d, w) -> {
                    Set<String> newExcl = new HashSet<>();
                    List<CacheCleaner.Target> sel = new ArrayList<>();
                    for (int i = 0; i < apps.size(); i++) {
                        if (checked[i]) sel.add(apps.get(i));
                        else newExcl.add(apps.get(i).pkg);
                    }
                    prefs.edit().putStringSet(KEY_EXCLUDED, newExcl).apply();
                    if (sel.isEmpty()) {
                        toast("No marcaste ninguna app");
                        return;
                    }
                    MacroService s = MacroService.get();
                    if (s == null || !s.startCacheClean(sel)) {
                        toast("El servicio no está listo. Probá de nuevo.");
                        return;
                    }
                    toast("Limpiando " + sel.size() + " apps… (Volumen ‑ para detener)");
                    moveTaskToBack(true);
                })
                .setNegativeButton("Cancelar", null)
                .show();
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
        String[] opts = {"▶ Reproducir", "Editar (nombre, repeticiones, velocidad)", "Usar en el panel", "Duplicar", "Exportar a archivo", "Eliminar"};
        new AlertDialog.Builder(this)
                .setTitle(m.name)
                .setItems(opts, (d, which) -> {
                    switch (which) {
                        case 0: play(m); break;
                        case 1: openEditor(m); break;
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

    private void openEditor(Macro m) {
        Intent i = new Intent(this, EditorActivity.class);
        i.putExtra(EditorActivity.EXTRA_ID, m.id);
        startActivity(i);
    }

    private void showLog() {
        TextView tv = new TextView(this);
        tv.setTextIsSelectable(true);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(dp(14), dp(8), dp(14), dp(8));
        String txt = AppLog.dump();
        tv.setText(txt);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        new AlertDialog.Builder(this)
                .setTitle("Registro de diagnóstico")
                .setView(sv)
                .setPositiveButton("Copiar", (d, w) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("registro", txt));
                    toast("Registro copiado");
                })
                .setNeutralButton("Borrar", (d, w) -> {
                    AppLog.clear();
                    toast("Registro borrado");
                })
                .setNegativeButton("Cerrar", null)
                .show();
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** Toast largo (Android lo muestra ~3,5 s). */
    private void toastLong(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}

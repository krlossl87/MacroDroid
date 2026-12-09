package com.golden.cachecleaner;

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
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {

    public static final String EXTRA_SUMMARY = "resumen";
    private static final String PREFS = "limpieza";
    private static final String KEY_EXCLUDED = "excluidas";
    private static final String STATE_AUTO_OPENED = "auto_abierto";

    private TextView status;
    private Button btnService, btnRestricted, btnClean;
    /** Ya mandamos al usuario a Accesibilidad en esta apertura (para no hacerlo en bucle). */
    private boolean autoOpened;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLog.init(this);
        if (savedInstanceState != null) autoOpened = savedInstanceState.getBoolean(STATE_AUTO_OPENED);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(8));

        status = new TextView(this);
        status.setTextSize(15);
        status.setPadding(0, 0, 0, dp(8));
        root.addView(status);

        btnService = new Button(this);
        btnService.setAllCaps(false);
        btnService.setOnClickListener(v -> openAccessibilitySettings());
        root.addView(btnService);

        btnRestricted = new Button(this);
        btnRestricted.setAllCaps(false);
        btnRestricted.setText("¿El interruptor está gris? Permitir configuración restringida");
        btnRestricted.setOnClickListener(v -> openRestrictedSettingsHelp());
        root.addView(btnRestricted);

        btnClean = new Button(this);
        btnClean.setAllCaps(false);
        btnClean.setText("🧹 Limpiar caché de apps");
        btnClean.setTextSize(20);
        btnClean.setPadding(0, dp(18), 0, dp(18));
        btnClean.setOnClickListener(v -> startCleanFlow());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        root.addView(btnClean, lp);

        Button btnLog = new Button(this);
        btnLog.setAllCaps(false);
        btnLog.setText("Registro (si algo falla)");
        btnLog.setOnClickListener(v -> showLog());
        root.addView(btnLog);

        TextView help = new TextView(this);
        help.setTextSize(13);
        help.setTextColor(Color.GRAY);
        help.setPadding(0, dp(16), 0, 0);
        help.setText("Para cada app que marques: abre su ficha en Ajustes, toca Forzar detención → Aceptar → "
                + "Almacenamiento → Borrar caché, y sigue con la próxima.\n\n"
                + "Nunca toca las apps del sistema, el launcher ni el teclado.\n"
                + "Para detener: tocá el cartel de arriba o Volumen ‑.");
        root.addView(help);

        setContentView(root);
        handleSummary(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSummary(intent);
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
        if (CleanerService.get() == null && !autoOpened) {
            autoOpened = true;
            status.postDelayed(() -> {
                if (CleanerService.get() == null && !isFinishing()) openAccessibilitySettings();
            }, 400);
        }
    }

    private void refresh() {
        boolean on = CleanerService.get() != null;
        status.setText(on ? "✅ Listo para limpiar" : "⚠️ Falta activar Cache Cleaner en Accesibilidad");
        status.setTextColor(on ? 0xFF15803D : 0xFFB45309);
        btnService.setText(on ? "Ajustes de accesibilidad" : "Activar en Accesibilidad");
        btnRestricted.setVisibility(on ? View.GONE : View.VISIBLE);
        btnClean.setEnabled(on);
    }

    // ---------------------------------------------------------------------
    // Activación
    // ---------------------------------------------------------------------

    private void openAccessibilitySettings() {
        String comp = new ComponentName(this, CleanerService.class).flattenToString();
        // 1) Ficha directa del servicio. Android la reserva a apps del sistema, pero algunos
        //    equipos la dejan abrir: se intenta y, si no, se sigue con el plan B.
        try {
            Intent d = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS");
            d.putExtra(Intent.EXTRA_COMPONENT_NAME, comp);
            startActivity(d);
            AppLog.d("Activación: abrí la ficha directa del servicio");
            toastLong("Activá el interruptor de Cache Cleaner");
            return;
        } catch (Exception e) {
            AppLog.d("Activación: ficha directa no permitida (" + e.getClass().getSimpleName() + "), uso la lista");
        }
        // 2) Lista de accesibilidad con la app resaltada (en los equipos que lo soportan).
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
        boolean samsung = "samsung".equalsIgnoreCase(Build.MANUFACTURER);
        toastLong(samsung
                ? "Tocá «Aplicaciones instaladas» › Cache Cleaner › activar"
                : "Tocá «Cache Cleaner» y activalo");
    }

    /** Android 13+: las apps instaladas desde APK tienen la accesibilidad bloqueada hasta permitirla. */
    private void openRestrictedSettingsHelp() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
            toastLong("Tocá ⋮ (arriba a la derecha) › Permitir configuración restringida. Después volvé.");
            autoOpened = false; // al volver, te llevo de nuevo a Accesibilidad
        } catch (Exception e) {
            toast("Ajustes › Apps › Cache Cleaner › ⋮ › Permitir configuración restringida");
        }
    }

    // ---------------------------------------------------------------------
    // Limpieza
    // ---------------------------------------------------------------------

    private void handleSummary(Intent intent) {
        if (intent == null) return;
        String summary = intent.getStringExtra(EXTRA_SUMMARY);
        if (summary == null) return;
        intent.removeExtra(EXTRA_SUMMARY);
        new AlertDialog.Builder(this)
                .setTitle("🧹 Limpieza terminada")
                .setMessage(summary)
                .setPositiveButton("Listo", null)
                .show();
    }

    private void startCleanFlow() {
        CleanerService s = CleanerService.get();
        if (s == null) {
            openAccessibilitySettings();
            return;
        }
        if (s.isBusy()) {
            toast("Ya hay una limpieza en curso");
            return;
        }
        new Thread(() -> {
            List<CacheCleaner.Target> apps = loadUserApps();
            runOnUiThread(() -> {
                if (!isFinishing()) showPicker(apps);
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
            out.add(new CacheCleaner.Target(ai.packageName, String.valueOf(pm.getApplicationLabel(ai))));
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

    private void showPicker(List<CacheCleaner.Target> apps) {
        if (apps.isEmpty()) {
            toast("No encontré apps instaladas por vos");
            return;
        }
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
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
                    CleanerService s = CleanerService.get();
                    if (s == null || !s.start(sel)) {
                        toast("El servicio no está listo. Probá de nuevo.");
                        return;
                    }
                    moveTaskToBack(true);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showLog() {
        TextView tv = new TextView(this);
        tv.setTextIsSelectable(true);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(dp(14), dp(8), dp(14), dp(8));
        String txt = AppLog.dump();
        tv.setText(txt);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        new AlertDialog.Builder(this)
                .setTitle("Registro")
                .setView(sv)
                .setPositiveButton("Copiar", (d, w) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("registro", txt));
                    toast("Registro copiado");
                })
                .setNeutralButton("Borrar", (d, w) -> AppLog.clear())
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void toastLong(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}

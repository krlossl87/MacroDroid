package com.golden.cachecleaner;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Servicio de accesibilidad: corre la limpieza ({@link CacheCleaner}) y muestra un cartelito
 * con el avance mientras dura. Tocar el cartel o Volumen ‑ cancela.
 */
public class CleanerService extends AccessibilityService {

    private static CleanerService instance;

    public static CleanerService get() {
        return instance;
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private CacheCleaner cleaner;
    private TextView badge;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        AppLog.init(this);
        AppLog.d("Servicio conectado (API " + Build.VERSION.SDK_INT + ", " + Build.MODEL + ")");
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No se usa: CacheCleaner sondea la pantalla por su cuenta.
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    private void cleanup() {
        if (cleaner != null) cleaner.cancel();
        hideBadge();
        if (instance == this) instance = null;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (cleaner != null && event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) cleaner.cancel();
            return true;
        }
        return false;
    }

    public boolean isBusy() {
        return cleaner != null;
    }

    public boolean start(List<CacheCleaner.Target> targets) {
        if (cleaner != null || targets == null || targets.isEmpty()) return false;
        showBadge("🧹 Preparando…");
        cleaner = new CacheCleaner(this, h, targets, new CacheCleaner.Listener() {
            @Override
            public void onProgress(int index, int total, CacheCleaner.Target t) {
                setBadge("🧹 " + (index + 1) + "/" + total + "  " + t.label + "\nTocá acá o Volumen ‑ para detener");
            }

            @Override
            public void onFinished(String summary) {
                cleaner = null;
                hideBadge();
                try {
                    Intent i = new Intent(CleanerService.this, MainActivity.class);
                    i.putExtra(MainActivity.EXTRA_SUMMARY, summary);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(i);
                } catch (Exception e) {
                    AppLog.d("No se pudo abrir el resumen: " + e);
                    Toast.makeText(CleanerService.this, "Limpieza terminada", Toast.LENGTH_SHORT).show();
                }
            }
        });
        // Dejar que la app pase a segundo plano antes de empezar.
        h.postDelayed(() -> {
            if (cleaner != null && !cleaner.isRunning()) cleaner.start();
        }, 600);
        return true;
    }

    // ---- cartel de avance ----

    private void showBadge(String text) {
        if (badge != null) {
            setBadge(text);
            return;
        }
        badge = new TextView(this);
        badge.setTextColor(0xFFF1F5F9);
        badge.setTextSize(13);
        int p = dp(10);
        badge.setPadding(p, dp(6), p, dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE61E293B);
        bg.setCornerRadius(dp(12));
        badge.setBackground(bg);
        badge.setText(text);
        badge.setOnClickListener(v -> {
            if (cleaner != null) cleaner.cancel();
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(56);
        try {
            wm.addView(badge, lp);
        } catch (Exception e) {
            AppLog.d("No se pudo mostrar el cartel: " + e);
            badge = null;
        }
    }

    private void setBadge(String text) {
        if (badge != null) badge.setText(text);
    }

    private void hideBadge() {
        if (badge != null && badge.isAttachedToWindow()) wm.removeView(badge);
        badge = null;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

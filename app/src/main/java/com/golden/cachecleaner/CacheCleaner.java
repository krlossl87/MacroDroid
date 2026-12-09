package com.golden.cachecleaner;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Recorre una lista de apps y, en la ficha de cada una (Ajustes › Apps › X):
 * Forzar detención → Aceptar → Almacenamiento → Borrar caché.
 * <p>
 * No usa coordenadas: sondea el árbol de accesibilidad cada {@link #POLL_MS} ms, busca los
 * botones por texto (ver {@link CleanRules}) y les hace clic. Cada paso tiene un tiempo máximo;
 * si algo falla en una app, la anota y sigue con la próxima.
 */
final class CacheCleaner {

    static final class Target {
        final String pkg, label;

        Target(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    interface Listener {
        void onProgress(int index, int total, Target t);

        void onFinished(String summary);
    }

    private enum Step {WAIT_PAGE, FORCE_STOP, CONFIRM, AFTER_CONFIRM, STORAGE, CLEAR, AFTER_CLEAR}

    private static final long POLL_MS = 80;
    private static final long PAGE_TIMEOUT = 3500;    // abrir la ficha
    private static final long LABEL_GRACE = 1200;     // si no vemos el nombre, seguimos igual
    private static final long STEP_TIMEOUT = 2500;    // cada paso dentro de la ficha
    private static final long SETTLE_MS = 250;        // dejar que se cierre el diálogo
    private static final int MAX_SCROLLS = 4;

    private final AccessibilityService svc;
    private final Handler h;
    private final Listener listener;
    private final List<Target> targets;
    private final String selfPkg;

    private int index = -1;
    private Step step;
    private long stepStart;
    private int scrolls;
    private boolean running;
    private boolean finished;
    private boolean stoppedThisApp;
    private AccessibilityNodeInfo clickedClear;

    private int ok;
    private final List<String> failed = new ArrayList<>();
    private final long t0 = SystemClock.uptimeMillis();

    CacheCleaner(AccessibilityService svc, Handler h, List<Target> targets, Listener listener) {
        this.svc = svc;
        this.h = h;
        this.targets = targets;
        this.listener = listener;
        this.selfPkg = svc.getPackageName();
    }

    void start() {
        running = true;
        AppLog.d("CLEAN inicio: " + targets.size() + " apps");
        nextApp();
    }

    void cancel() {
        if (finished) return;
        AppLog.d("CLEAN cancelado por el usuario en " + (index + 1) + "/" + targets.size());
        finish(true);
    }

    boolean isRunning() {
        return running;
    }

    // ---------------------------------------------------------------------

    private final Runnable tick = this::tick;

    private void nextApp() {
        if (!running) return;
        index++;
        if (index >= targets.size()) {
            finish(false);
            return;
        }
        Target t = targets.get(index);
        listener.onProgress(index, targets.size(), t);
        stoppedThisApp = false;
        clickedClear = null;
        scrolls = 0;
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", t.pkg, null));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            svc.startActivity(i);
        } catch (Exception e) {
            fail(t, "no se pudo abrir su ficha (" + e.getClass().getSimpleName() + ")");
            return;
        }
        go(Step.WAIT_PAGE);
    }

    private void go(Step s) {
        step = s;
        stepStart = SystemClock.uptimeMillis();
        h.removeCallbacks(tick);
        h.postDelayed(tick, POLL_MS);
    }

    private long elapsed() {
        return SystemClock.uptimeMillis() - stepStart;
    }

    private void again() {
        h.postDelayed(tick, POLL_MS);
    }

    private void tick() {
        if (!running) return;
        Target t = targets.get(index);
        List<AccessibilityNodeInfo> roots = roots();
        switch (step) {
            case WAIT_PAGE: {
                // Esperar a que aparezca la ficha de ESTA app (no la de la anterior).
                AccessibilityNodeInfo fs = find(roots, CleanRules.FORCE_STOP);
                boolean labelOk = findLabel(roots, t.label);
                if (fs != null && (labelOk || elapsed() > LABEL_GRACE)) {
                    go(Step.FORCE_STOP);
                } else if (elapsed() > PAGE_TIMEOUT) {
                    // Algunas fichas no tienen "Forzar detención": probar directo con Almacenamiento.
                    if (find(roots, CleanRules.STORAGE) != null) go(Step.STORAGE);
                    else fail(t, "no se abrió su ficha");
                } else again();
                break;
            }
            case FORCE_STOP: {
                AccessibilityNodeInfo fs = find(roots, CleanRules.FORCE_STOP);
                if (fs == null) {
                    if (elapsed() > STEP_TIMEOUT) go(Step.STORAGE);
                    else again();
                } else if (!fs.isEnabled()) {
                    go(Step.STORAGE); // ya estaba detenida
                } else if (click(fs)) {
                    go(Step.CONFIRM);
                } else if (elapsed() > STEP_TIMEOUT) {
                    go(Step.STORAGE);
                } else again();
                break;
            }
            case CONFIRM: {
                AccessibilityNodeInfo b = findConfirm(roots);
                if (b != null && click(b)) {
                    stoppedThisApp = true;
                    go(Step.AFTER_CONFIRM);
                } else if (elapsed() > STEP_TIMEOUT) {
                    AppLog.d("CLEAN " + t.pkg + ": no apareció la confirmación de Forzar detención");
                    go(Step.STORAGE);
                } else again();
                break;
            }
            case AFTER_CONFIRM: {
                if (elapsed() >= SETTLE_MS && findConfirm(roots) == null) go(Step.STORAGE);
                else if (elapsed() > STEP_TIMEOUT) go(Step.STORAGE);
                else again();
                break;
            }
            case STORAGE: {
                AccessibilityNodeInfo st = find(roots, CleanRules.STORAGE);
                if (st != null && click(st)) {
                    go(Step.CLEAR);
                } else if (st == null && scrolls < MAX_SCROLLS && elapsed() > 300) {
                    scrolls++;
                    scrollForward(roots);
                    stepStart = SystemClock.uptimeMillis() - 200; // dar otra ventana corta
                    again();
                } else if (elapsed() > STEP_TIMEOUT) {
                    fail(t, "no encontré \"Almacenamiento\"");
                } else again();
                break;
            }
            case CLEAR: {
                AccessibilityNodeInfo cc = find(roots, CleanRules.CLEAR_CACHE);
                if (cc != null && !cc.isEnabled()) {
                    success(t, "caché ya vacía");
                } else if (cc != null && click(cc)) {
                    clickedClear = cc;
                    go(Step.AFTER_CLEAR);
                } else if (elapsed() > STEP_TIMEOUT) {
                    fail(t, "no encontré \"Borrar caché\"");
                } else again();
                break;
            }
            case AFTER_CLEAR: {
                // Esperar a que el botón quede deshabilitado (caché en 0) o un rato corto.
                AccessibilityNodeInfo cc = find(roots, CleanRules.CLEAR_CACHE);
                boolean done = cc == null || !cc.isEnabled() || (clickedClear != null && clickedClear.refresh() && !clickedClear.isEnabled());
                if (done || elapsed() > 700) success(t, null);
                else again();
                break;
            }
        }
    }

    private void success(Target t, String note) {
        ok++;
        AppLog.d("CLEAN OK " + t.pkg + (stoppedThisApp ? " (detenida)" : "") + (note != null ? " — " + note : ""));
        nextApp();
    }

    private void fail(Target t, String why) {
        failed.add(t.label + ": " + why);
        AppLog.d("CLEAN FALLA " + t.pkg + " — " + why);
        nextApp();
    }

    private void finish(boolean cancelled) {
        if (finished) return;
        finished = true;
        running = false;
        h.removeCallbacks(tick);
        long secs = (SystemClock.uptimeMillis() - t0) / 1000;
        StringBuilder sb = new StringBuilder();
        if (cancelled) sb.append("Cancelado en ").append(index + 1).append(" de ").append(targets.size()).append(".\n");
        sb.append("Limpias: ").append(ok).append(" de ").append(targets.size())
                .append(" (").append(secs).append(" s).");
        if (!failed.isEmpty()) {
            sb.append("\n\nNo se pudieron limpiar:");
            for (String f : failed) sb.append("\n• ").append(f);
        }
        AppLog.d("CLEAN fin: " + ok + " OK, " + failed.size() + " fallas, " + secs + " s");
        listener.onFinished(sb.toString());
    }

    // ---------------------------------------------------------------------
    // Búsqueda en pantalla
    // ---------------------------------------------------------------------

    /** Raíces de todas las ventanas visibles salvo las nuestras (panel flotante). */
    private List<AccessibilityNodeInfo> roots() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            // Las de arriba primero: un diálogo tapa a la ficha.
            for (AccessibilityWindowInfo w : ws) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && !selfPkg.contentEquals(String.valueOf(r.getPackageName()))) out.add(r);
            }
        } catch (Exception ignored) {
        }
        if (out.isEmpty()) {
            AccessibilityNodeInfo r = svc.getRootInActiveWindow();
            if (r != null) out.add(r);
        }
        return out;
    }

    private static CharSequence textOf(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        return (t == null || t.length() == 0) ? n.getContentDescription() : t;
    }

    private static AccessibilityNodeInfo find(List<AccessibilityNodeInfo> roots, String[] texts) {
        for (AccessibilityNodeInfo r : roots) {
            AccessibilityNodeInfo n = bfs(r, texts);
            if (n != null) return n;
        }
        return null;
    }

    private static AccessibilityNodeInfo bfs(AccessibilityNodeInfo root, String[] texts) {
        ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        int seen = 0;
        while (!q.isEmpty() && seen++ < 1500) {
            AccessibilityNodeInfo n = q.poll();
            if (n.isVisibleToUser() && CleanRules.matchesAny(textOf(n), texts)) return n;
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) q.add(c);
            }
        }
        return null;
    }

    private static boolean findLabel(List<AccessibilityNodeInfo> roots, String label) {
        for (AccessibilityNodeInfo r : roots) {
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            q.add(r);
            int seen = 0;
            while (!q.isEmpty() && seen++ < 1500) {
                AccessibilityNodeInfo n = q.poll();
                if (CleanRules.labelMatches(textOf(n), label)) return true;
                for (int i = 0; i < n.getChildCount(); i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) q.add(c);
                }
            }
        }
        return false;
    }

    /** Botón positivo del diálogo: primero por id estándar, después por texto. */
    private static AccessibilityNodeInfo findConfirm(List<AccessibilityNodeInfo> roots) {
        for (AccessibilityNodeInfo r : roots) {
            List<AccessibilityNodeInfo> l = r.findAccessibilityNodeInfosByViewId("android:id/button1");
            if (l != null) for (AccessibilityNodeInfo n : l) if (n.isVisibleToUser() && n.isEnabled()) return n;
        }
        return find(roots, CleanRules.CONFIRM);
    }

    private void scrollForward(List<AccessibilityNodeInfo> roots) {
        for (AccessibilityNodeInfo r : roots) {
            ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
            q.add(r);
            int seen = 0;
            while (!q.isEmpty() && seen++ < 1500) {
                AccessibilityNodeInfo n = q.poll();
                if (n.isScrollable() && n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return;
                for (int i = 0; i < n.getChildCount(); i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) q.add(c);
                }
            }
        }
    }

    /** Clic en el ancestro clicable más cercano; si no hay, toque en el centro del nodo. */
    private boolean click(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo c = n;
        for (int d = 0; c != null && d < 6; d++) {
            if (c.isClickable() && c.isEnabled()) return c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            c = c.getParent();
        }
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        if (b.isEmpty()) return false;
        Path p = new Path();
        p.moveTo(b.exactCenterX(), b.exactCenterY());
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 50)).build();
        return svc.dispatchGesture(g, null, null);
    }
}

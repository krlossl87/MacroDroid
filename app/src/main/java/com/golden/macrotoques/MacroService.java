package com.golden.macrotoques;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.SuppressLint;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Servicio de accesibilidad:
 *  - muestra un panel flotante (grabar / reproducir / perfiles / ocultar)
 *  - graba gestos con una capa transparente a pantalla completa y los "deja pasar"
 *    re-inyectándolos con dispatchGesture, para que la app de abajo reciba el toque
 *  - reproduce perfiles guardados
 * Durante la reproducción, Volumen ‑ detiene la macro.
 */
public class MacroService extends AccessibilityService {

    private static MacroService instance;

    public static MacroService get() {
        return instance;
    }

    private enum State {IDLE, RECORDING, PLAYING}

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private MacroStore store;
    private State state = State.IDLE;

    // ---- panel ----
    private LinearLayout panel;
    private WindowManager.LayoutParams panelLp;
    private TextView btnRec, btnPlay, tvName;
    private View listPopup;

    // ---- grabación ----
    private View capture;
    private WindowManager.LayoutParams captureLp;
    private Macro recMacro;
    private long recStart;
    private Macro.Gesture curGesture;
    private long curDownTime;
    private boolean passingThrough;

    // ---- reproducción ----
    private Macro playMacro;
    private int playIndex, playLoop;
    private long loopStart;
    private int playToken;
    private float scaleX = 1f, scaleY = 1f;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        store = new MacroStore(this);
        showPanel();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No se usa: no leemos el contenido de otras apps.
    }

    @Override
    public void onInterrupt() {
        stopPlayback();
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    private void cleanup() {
        stopPlayback();
        removeCapture();
        closeList();
        if (panel != null && panel.isAttachedToWindow()) wm.removeView(panel);
        panel = null;
        if (instance == this) instance = null;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (state == State.PLAYING && event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                stopPlayback();
                toast("Macro detenida");
            }
            return true;
        }
        return false;
    }

    // =====================================================================
    // Panel flotante
    // =====================================================================

    public boolean isPanelVisible() {
        return panel != null && panel.isAttachedToWindow();
    }

    @SuppressLint("ClickableViewAccessibility")
    public void showPanel() {
        if (isPanelVisible()) return;

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE61E293B);
        bg.setCornerRadius(dp(14));
        panel.setBackground(bg);
        panel.setPadding(dp(6), dp(4), dp(6), dp(6));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView drag = makeButton("⠿", 0xFF94A3B8);
        btnRec = makeButton("●", 0xFFF43F5E);
        btnPlay = makeButton("▶", 0xFF4ADE80);
        TextView btnList = makeButton("☰", 0xFF38BDF8);
        TextView btnHide = makeButton("✕", 0xFF94A3B8);

        row.addView(drag);
        row.addView(btnRec);
        row.addView(btnPlay);
        row.addView(btnList);
        row.addView(btnHide);
        panel.addView(row);

        tvName = new TextView(this);
        tvName.setTextColor(0xFFCBD5E1);
        tvName.setTextSize(11);
        tvName.setMaxWidth(dp(220));
        tvName.setSingleLine(true);
        tvName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tvName.setPadding(dp(4), 0, dp(4), 0);
        panel.addView(tvName);

        btnRec.setOnClickListener(v -> {
            if (state == State.RECORDING) stopRecording();
            else if (state == State.IDLE) startRecording();
        });
        btnPlay.setOnClickListener(v -> {
            if (state == State.PLAYING) stopPlayback();
            else if (state == State.IDLE) {
                Macro m = store.getSelectedOrLatest();
                if (m == null) toast("No hay macros guardadas todavía");
                else startPlayback(m, 400);
            }
        });
        btnList.setOnClickListener(v -> {
            if (state == State.IDLE) toggleList();
        });
        btnHide.setOnClickListener(v -> {
            if (state == State.RECORDING) stopRecording();
            stopPlayback();
            hidePanel();
            toast("Panel oculto. Abrí Macro Toques para mostrarlo de nuevo.");
        });

        // Arrastrar el panel desde el ícono ⠿
        drag.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy;
            int ox, oy;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX();
                        sy = e.getRawY();
                        ox = panelLp.x;
                        oy = panelLp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        panelLp.x = ox + (int) (e.getRawX() - sx);
                        panelLp.y = oy + (int) (e.getRawY() - sy);
                        if (isPanelVisible()) wm.updateViewLayout(panel, panelLp);
                        return true;
                }
                return false;
            }
        });

        panelLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        panelLp.gravity = Gravity.TOP | Gravity.START;
        panelLp.x = dp(8);
        panelLp.y = dp(160);
        wm.addView(panel, panelLp);
        refreshPanel();
    }

    public void hidePanel() {
        closeList();
        if (isPanelVisible()) wm.removeView(panel);
    }

    private TextView makeButton(String text, int color) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(color);
        b.setTextSize(22);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(dp(44));
        b.setMinHeight(dp(44));
        b.setClickable(true);
        return b;
    }

    private void refreshPanel() {
        if (panel == null) return;
        btnRec.setText(state == State.RECORDING ? "■" : "●");
        btnPlay.setText(state == State.PLAYING ? "■" : "▶");
        btnRec.setAlpha(state == State.PLAYING ? 0.3f : 1f);
        btnPlay.setAlpha(state == State.RECORDING ? 0.3f : 1f);
        String txt;
        if (state == State.RECORDING) {
            txt = "● Grabando… (" + (recMacro == null ? 0 : recMacro.gestures.size()) + ")";
        } else if (state == State.PLAYING && playMacro != null) {
            String rep = playMacro.repeat == 0 ? "∞" : String.valueOf(playMacro.repeat);
            txt = "▶ " + playMacro.name + "  " + (playLoop + 1) + "/" + rep + "  (Vol‑ para)";
        } else {
            Macro m = store.getSelectedOrLatest();
            txt = m == null ? "Sin macros" : m.name;
        }
        tvName.setText(txt);
    }

    /** Re-agrega el panel para que quede por encima de otras capas. */
    private void bringPanelToFront() {
        if (isPanelVisible()) {
            wm.removeView(panel);
            wm.addView(panel, panelLp);
        }
    }

    // ---- lista de perfiles ----

    private void toggleList() {
        if (listPopup != null) {
            closeList();
            return;
        }
        List<Macro> all = store.list();
        if (all.isEmpty()) {
            toast("No hay macros guardadas todavía");
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21E293B);
        bg.setCornerRadius(dp(14));
        box.setBackground(bg);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));

        TextView title = new TextView(this);
        title.setText("Elegí un perfil");
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        title.setPadding(dp(8), dp(4), dp(8), dp(8));
        box.addView(title);

        ScrollView sv = new ScrollView(this);
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        String sel = store.getSelectedId();
        for (Macro m : all) {
            TextView it = new TextView(this);
            boolean isSel = m.id.equals(sel);
            it.setText((isSel ? "✓ " : "   ") + m.name + "\n     " + m.summary());
            it.setTextColor(isSel ? 0xFF4ADE80 : 0xFFE2E8F0);
            it.setTextSize(14);
            it.setPadding(dp(8), dp(8), dp(8), dp(8));
            it.setClickable(true);
            it.setOnClickListener(v -> {
                store.setSelectedId(m.id);
                closeList();
                refreshPanel();
            });
            items.addView(it);
        }
        sv.addView(items);
        box.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView close = new TextView(this);
        close.setText("Cerrar");
        close.setTextColor(0xFF38BDF8);
        close.setGravity(Gravity.CENTER);
        close.setTextSize(15);
        close.setPadding(dp(8), dp(10), dp(8), dp(6));
        close.setClickable(true);
        close.setOnClickListener(v -> closeList());
        box.addView(close);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(300), Math.min(dp(420), dp(90) + all.size() * dp(62)),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        listPopup = box;
        wm.addView(box, lp);
    }

    private void closeList() {
        if (listPopup != null && listPopup.isAttachedToWindow()) wm.removeView(listPopup);
        listPopup = null;
    }

    // =====================================================================
    // Grabación
    // =====================================================================

    @SuppressLint("ClickableViewAccessibility")
    private void startRecording() {
        closeList();
        state = State.RECORDING;
        recMacro = new Macro();
        DisplayMetrics dm = screenMetrics();
        recMacro.screenW = dm.widthPixels;
        recMacro.screenH = dm.heightPixels;
        recStart = SystemClock.uptimeMillis();
        passingThrough = false;

        capture = new View(this);
        capture.setBackgroundColor(0x14F43F5E); // leve tinte rojo = grabando
        capture.setOnTouchListener((v, e) -> {
            onCaptureTouch(e);
            return true;
        });

        captureLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        captureLp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) {
            captureLp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        wm.addView(capture, captureLp);
        bringPanelToFront();
        refreshPanel();
        toast("Grabando. Usá el teléfono normalmente; tocá ■ para terminar.");
    }

    private void onCaptureTouch(MotionEvent e) {
        if (passingThrough) return;
        // Coordenadas de pantalla: offset entre raw y local (la capa está en 0,0 pero por las dudas)
        float offX = e.getRawX() - e.getX();
        float offY = e.getRawY() - e.getY();

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                curGesture = new Macro.Gesture();
                curDownTime = e.getEventTime();
                curGesture.start = curDownTime - recStart;
                curGesture.points.add(new float[]{e.getRawX(), e.getRawY(), 0});
                break;
            case MotionEvent.ACTION_MOVE:
                if (curGesture == null) break;
                for (int i = 0; i < e.getHistorySize(); i++) {
                    addPoint(e.getHistoricalX(0, i) + offX, e.getHistoricalY(0, i) + offY,
                            e.getHistoricalEventTime(i) - curDownTime, false);
                }
                addPoint(e.getX(0) + offX, e.getY(0) + offY, e.getEventTime() - curDownTime, false);
                break;
            case MotionEvent.ACTION_UP:
                if (curGesture == null) break;
                addPoint(e.getRawX(), e.getRawY(), e.getEventTime() - curDownTime, true);
                finishGesture();
                break;
            case MotionEvent.ACTION_CANCEL:
                curGesture = null;
                break;
            default:
                // Multi-toque: solo se graba el primer dedo.
                break;
        }
    }

    private void addPoint(float x, float y, long t, boolean force) {
        float[] last = curGesture.points.get(curGesture.points.size() - 1);
        float dx = x - last[0], dy = y - last[1];
        if (!force && dx * dx + dy * dy < 9f) return; // descarta micro-movimientos (<3 px)
        if (t <= last[2]) t = (long) last[2] + 1;
        curGesture.points.add(new float[]{x, y, t});
    }

    private void finishGesture() {
        final Macro.Gesture g = curGesture;
        curGesture = null;
        // Un toque sin movimiento: dejamos solo inicio y fin en el mismo punto.
        if (isStationary(g)) {
            float[] first = g.points.get(0);
            float[] last = g.points.get(g.points.size() - 1);
            g.points.clear();
            g.points.add(first);
            g.points.add(new float[]{first[0], first[1], Math.max(40, last[2])});
        }
        recMacro.gestures.add(g);
        refreshPanel();

        // Dejar pasar el gesto a la app de abajo: la capa deja de recibir toques
        // y re-inyectamos el mismo gesto.
        passingThrough = true;
        captureLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        safeUpdate(capture, captureLp);
        h.postDelayed(() -> {
            GestureDescription gd = buildGesture(g, 1f, 1f);
            boolean ok = gd != null && dispatchGesture(gd, new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription d) {
                    h.postDelayed(MacroService.this::restoreCapture, 60);
                }

                @Override
                public void onCancelled(GestureDescription d) {
                    h.postDelayed(MacroService.this::restoreCapture, 60);
                }
            }, null);
            if (!ok) restoreCapture();
        }, 40);
    }

    private static boolean isStationary(Macro.Gesture g) {
        float[] a = g.points.get(0);
        for (float[] p : g.points) {
            float dx = p[0] - a[0], dy = p[1] - a[1];
            if (dx * dx + dy * dy > 15f * 15f) return false;
        }
        return true;
    }

    private void restoreCapture() {
        passingThrough = false;
        if (state != State.RECORDING || capture == null) return;
        captureLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        safeUpdate(capture, captureLp);
    }

    private void stopRecording() {
        if (state != State.RECORDING) return;
        state = State.IDLE;
        removeCapture();
        Macro m = recMacro;
        recMacro = null;
        if (m == null || m.gestures.isEmpty()) {
            toast("No se grabó ningún toque");
            refreshPanel();
            return;
        }
        // Normalizar: el primer gesto arranca a los 300 ms
        long shift = m.gestures.get(0).start - 300;
        for (Macro.Gesture g : m.gestures) g.start -= shift;
        m.name = "Macro " + new SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(new Date());
        if (store.save(m)) {
            store.setSelectedId(m.id);
            toast("Guardada: " + m.name + " (" + m.gestures.size() + " gestos)");
        } else {
            toast("Error al guardar la macro");
        }
        refreshPanel();
    }

    private void removeCapture() {
        if (capture != null && capture.isAttachedToWindow()) wm.removeView(capture);
        capture = null;
        passingThrough = false;
    }

    // =====================================================================
    // Reproducción
    // =====================================================================

    /** Llamado desde la app: reproduce el perfil tras una pequeña demora. */
    public void playFromApp(String id) {
        Macro m = store.load(id);
        if (m == null || state != State.IDLE) return;
        store.setSelectedId(id);
        if (!isPanelVisible()) showPanel();
        startPlayback(m, 1500);
    }

    private void startPlayback(Macro m, long initialDelay) {
        if (state != State.IDLE || m.gestures.isEmpty()) return;
        closeList();
        state = State.PLAYING;
        playMacro = m;
        playLoop = 0;
        final int token = ++playToken;
        DisplayMetrics dm = screenMetrics();
        scaleX = (m.screenW > 0) ? dm.widthPixels / (float) m.screenW : 1f;
        scaleY = (m.screenH > 0) ? dm.heightPixels / (float) m.screenH : 1f;
        refreshPanel();
        h.postDelayed(() -> {
            if (token == playToken) startLoop(token);
        }, initialDelay);
    }

    private void startLoop(int token) {
        if (token != playToken || state != State.PLAYING) return;
        playIndex = 0;
        loopStart = SystemClock.uptimeMillis();
        refreshPanel();
        scheduleNext(token);
    }

    private void scheduleNext(int token) {
        if (token != playToken || state != State.PLAYING) return;
        Macro m = playMacro;
        if (playIndex >= m.gestures.size()) {
            playLoop++;
            if (m.repeat == 0 || playLoop < m.repeat) {
                h.postDelayed(() -> startLoop(token), m.loopDelayMs);
            } else {
                stopPlayback();
                toast("Macro terminada");
            }
            return;
        }
        Macro.Gesture g = m.gestures.get(playIndex);
        long at = loopStart + (long) (g.start / m.speed);
        h.postAtTime(() -> playGesture(token, g), at);
    }

    private void playGesture(int token, Macro.Gesture g) {
        if (token != playToken || state != State.PLAYING) return;
        GestureDescription gd = buildGesture(g, scaleX, scaleY);
        GestureResultCallback cb = new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription d) {
                next();
            }

            @Override
            public void onCancelled(GestureDescription d) {
                next(); // p. ej. si tocaste la pantalla: seguimos con el siguiente
            }

            private void next() {
                if (token != playToken) return;
                playIndex++;
                scheduleNext(token);
            }
        };
        boolean ok = gd != null && dispatchGesture(gd, cb, null);
        if (!ok) {
            playIndex++;
            scheduleNext(token);
        }
    }

    public void stopPlayback() {
        playToken++;
        h.removeCallbacksAndMessages(null);
        if (state == State.PLAYING) state = State.IDLE;
        playMacro = null;
        if (state == State.RECORDING && passingThrough) restoreCapture();
        refreshPanel();
    }

    public boolean isBusy() {
        return state != State.IDLE;
    }

    // =====================================================================
    // Utilidades
    // =====================================================================

    private GestureDescription buildGesture(Macro.Gesture g, float sx, float sy) {
        if (g.points.isEmpty()) return null;
        DisplayMetrics dm = screenMetrics();
        Path p = new Path();
        for (int i = 0; i < g.points.size(); i++) {
            float[] pt = g.points.get(i);
            float x = clamp(pt[0] * sx, 0, dm.widthPixels - 1);
            float y = clamp(pt[1] * sy, 0, dm.heightPixels - 1);
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        long max = GestureDescription.getMaxGestureDuration();
        long dur = Math.max(1, Math.min(max, g.duration()));
        return new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, dur))
                .build();
    }

    private DisplayMetrics screenMetrics() {
        DisplayMetrics dm = new DisplayMetrics();
        //noinspection deprecation
        wm.getDefaultDisplay().getRealMetrics(dm);
        return dm;
    }

    private void safeUpdate(View v, WindowManager.LayoutParams lp) {
        if (v != null && v.isAttachedToWindow()) wm.updateViewLayout(v, lp);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}

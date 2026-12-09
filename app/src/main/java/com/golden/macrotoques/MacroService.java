package com.golden.macrotoques;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.SuppressLint;
import android.content.Intent;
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

    private enum State {IDLE, RECORDING, PLAYING, CLEANING}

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

    // ---- limpieza de caché ----
    private CacheCleaner cleaner;
    private String cleanStatus;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        AppLog.init(this);
        AppLog.d("Servicio conectado (API " + Build.VERSION.SDK_INT + ", " + Build.MODEL + ")");
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        store = new MacroStore(this);
        showPanel();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No se usa: la limpieza de caché sondea la pantalla por su cuenta (CacheCleaner).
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
        if (cleaner != null) cleaner.cancel();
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
        if (state == State.CLEANING && event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && cleaner != null) cleaner.cancel();
            return true;
        }
        return false;
    }

    // =====================================================================
    // Limpieza de caché
    // =====================================================================

    /** Llamado desde la app: limpia la caché de estas apps, una por una. */
    public boolean startCacheClean(java.util.List<CacheCleaner.Target> targets) {
        if (state != State.IDLE || targets == null || targets.isEmpty()) return false;
        closeList();
        state = State.CLEANING;
        cleaner = new CacheCleaner(this, h, targets, new CacheCleaner.Listener() {
            @Override
            public void onProgress(int index, int total, CacheCleaner.Target t) {
                cleanStatus = "🧹 " + (index + 1) + "/" + total + " " + t.label + "  (Vol‑ para)";
                refreshPanel();
            }

            @Override
            public void onFinished(String summary) {
                state = State.IDLE;
                cleaner = null;
                cleanStatus = null;
                refreshPanel();
                try {
                    Intent i = new Intent(MacroService.this, MainActivity.class);
                    i.putExtra(MainActivity.EXTRA_CLEAN_SUMMARY, summary);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(i);
                } catch (Exception e) {
                    AppLog.d("No se pudo abrir el resumen: " + e);
                    toast("Limpieza terminada. Mirá el Registro en la app.");
                }
            }
        });
        // Pequeña demora para que la app pase a segundo plano antes de empezar.
        h.postDelayed(() -> {
            if (cleaner != null && state == State.CLEANING) cleaner.start();
        }, 600);
        refreshPanel();
        return true;
    }

    public void cancelCacheClean() {
        if (cleaner != null) cleaner.cancel();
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
            else if (state == State.IDLE) {
                String rid = armedReplaceId;
                armedReplaceId = null;
                startRecording(rid);
            }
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
            cancelCacheClean();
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
        btnRec.setAlpha(state == State.PLAYING || state == State.CLEANING ? 0.3f : 1f);
        btnPlay.setAlpha(state == State.RECORDING || state == State.CLEANING ? 0.3f : 1f);
        String txt;
        if (state == State.CLEANING) {
            txt = cleanStatus != null ? cleanStatus : "🧹 Preparando limpieza…";
        } else if (state == State.RECORDING) {
            txt = "● Grabando… (" + (recMacro == null ? 0 : recMacro.gestures.size()) + ")";
        } else if (state == State.PLAYING && playMacro != null) {
            String rep = playMacro.repeat == 0 ? "∞" : String.valueOf(playMacro.repeat);
            txt = "▶ " + playMacro.name + "  " + (playLoop + 1) + "/" + rep + "  (Vol‑ para)";
        } else {
            Macro armed = armedReplaceId != null ? store.load(armedReplaceId) : null;
            if (armed != null) {
                txt = "● regrabará: " + armed.name;
            } else {
                Macro m = store.getSelectedOrLatest();
                txt = m == null ? "Sin macros" : m.name;
            }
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

    /** Si no es null, la grabación reemplaza los gestos de este perfil (regrabar). */
    private String recReplaceId;
    /** Secuencia del pase actual (para descartar callbacks viejos). */
    private int passSeq;
    /** Si la capa recibe nuestro propio gesto inyectado, pasamos a quitarla por completo en cada pase. */
    private boolean removeModeForPass;
    private boolean warnedDispatchFail;

    /** Perfil que se va a regrabar con el próximo ● del panel. */
    private String armedReplaceId;

    /** Desde el editor: el próximo ● del panel regraba este perfil. */
    public void armReRecord(String id) {
        armedReplaceId = id;
        if (!isPanelVisible()) showPanel();
        refreshPanel();
        AppLog.d("REC armado para regrabar " + id);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void startRecording(String replaceId) {
        if (state != State.IDLE) return;
        closeList();
        state = State.RECORDING;
        recReplaceId = replaceId;
        recMacro = new Macro();
        DisplayMetrics dm = screenMetrics();
        recMacro.screenW = dm.widthPixels;
        recMacro.screenH = dm.heightPixels;
        recStart = SystemClock.uptimeMillis();
        passingThrough = false;
        warnedDispatchFail = false;
        AppLog.d("REC inicio " + dm.widthPixels + "x" + dm.heightPixels
                + (replaceId != null ? " (regrabar)" : "") + " modoQuitar=" + removeModeForPass);

        capture = new View(this);
        capture.setBackgroundColor(COLOR_REC_IDLE);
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
        toast("Grabando: hacé cada toque y esperá a que la app responda. ■ para terminar.");
    }

    private static final int COLOR_REC_IDLE = 0x14F43F5E;   // tinte rojo: listo para el próximo toque
    private static final int COLOR_REC_BUSY = 0x1438BDF8;   // tinte celeste: pasando el toque a la app

    private void onCaptureTouch(MotionEvent e) {
        if (passingThrough) {
            // Nos llegó un toque mientras re-inyectábamos: casi seguro es nuestro propio gesto
            // que la capa no dejó pasar. A partir de ahora quitamos la capa en cada pase.
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && !removeModeForPass) {
                removeModeForPass = true;
                AppLog.d("REC la capa recibió el gesto inyectado -> paso a modo 'quitar capa'");
            }
            return;
        }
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
                break; // multi-toque: solo el primer dedo
        }
    }

    private void addPoint(float x, float y, long t, boolean force) {
        float[] last = curGesture.points.get(curGesture.points.size() - 1);
        float dx = x - last[0], dy = y - last[1];
        if (!force && dx * dx + dy * dy < 9f) return;
        if (t <= last[2]) t = (long) last[2] + 1;
        curGesture.points.add(new float[]{x, y, t});
    }

    private void finishGesture() {
        final Macro.Gesture g = curGesture;
        curGesture = null;
        if (isStationary(g)) {
            float[] first = g.points.get(0);
            float[] last = g.points.get(g.points.size() - 1);
            g.points.clear();
            g.points.add(first);
            g.points.add(new float[]{first[0], first[1], Math.max(40, last[2])});
        }
        recMacro.gestures.add(g);
        refreshPanel();
        float[] p0 = g.points.get(0);
        AppLog.d("REC #" + recMacro.gestures.size() + " " + describe(g) + " en ("
                + Math.round(p0[0]) + "," + Math.round(p0[1]) + ") dur=" + g.duration() + "ms");

        // --- pasar el gesto a la app de abajo ---
        passingThrough = true;
        final int seq = ++passSeq;
        final boolean removeMode = removeModeForPass;
        if (removeMode) {
            if (capture != null && capture.isAttachedToWindow()) wm.removeViewImmediate(capture);
        } else {
            captureLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            capture.setBackgroundColor(COLOR_REC_BUSY);
            safeUpdate(capture, captureLp);
        }
        final long t0 = SystemClock.uptimeMillis();
        // Esperar a que el sistema aplique el cambio de ventana antes de inyectar
        h.postDelayed(() -> {
            if (seq != passSeq || state != State.RECORDING) return;
            GestureDescription gd = buildGesture(g, 1f, 1f, 1f);
            boolean ok = gd != null && dispatchGesture(gd, new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription d) {
                    AppLog.d("REC pase OK (" + (SystemClock.uptimeMillis() - t0) + "ms)");
                    h.postDelayed(() -> restoreCapture(seq), 50);
                }

                @Override
                public void onCancelled(GestureDescription d) {
                    AppLog.d("REC pase CANCELADO por el sistema");
                    h.postDelayed(() -> restoreCapture(seq), 50);
                }
            }, null);
            if (!ok) {
                AppLog.d("REC dispatchGesture devolvió false");
                if (!warnedDispatchFail) {
                    warnedDispatchFail = true;
                    toast("Android rechazó el gesto. Revisá que el servicio tenga permiso para realizar gestos.");
                }
                restoreCapture(seq);
            }
        }, 80);
        // Vigilante: si el sistema nunca avisa, restauramos igual (evita pantalla congelada)
        h.postDelayed(() -> {
            if (seq == passSeq && passingThrough) {
                AppLog.d("REC vigilante: sin respuesta del sistema, restauro la capa");
                restoreCapture(seq);
            }
        }, 80 + g.duration() + 1500);
    }

    private static String describe(Macro.Gesture g) {
        if (isStationary(g)) return g.duration() >= 450 ? "toque largo" : "toque";
        return "deslizamiento";
    }

    private static boolean isStationary(Macro.Gesture g) {
        float[] a = g.points.get(0);
        for (float[] p : g.points) {
            float dx = p[0] - a[0], dy = p[1] - a[1];
            if (dx * dx + dy * dy > 15f * 15f) return false;
        }
        return true;
    }

    private void restoreCapture(int seq) {
        if (seq != passSeq) return;
        passingThrough = false;
        if (state != State.RECORDING || capture == null) return;
        if (!capture.isAttachedToWindow()) {
            captureLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            capture.setBackgroundColor(COLOR_REC_IDLE);
            wm.addView(capture, captureLp);
            bringPanelToFront();
        } else {
            captureLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            capture.setBackgroundColor(COLOR_REC_IDLE);
            safeUpdate(capture, captureLp);
        }
    }

    private void stopRecording() {
        if (state != State.RECORDING) return;
        state = State.IDLE;
        passSeq++;
        removeCapture();
        Macro m = recMacro;
        recMacro = null;
        String replaceId = recReplaceId;
        recReplaceId = null;
        if (m == null || m.gestures.isEmpty()) {
            AppLog.d("REC fin sin gestos");
            toast("No se grabó ningún toque");
            refreshPanel();
            return;
        }
        long shift = m.gestures.get(0).start - 300;
        for (Macro.Gesture g : m.gestures) g.start -= shift;

        Macro target = replaceId != null ? store.load(replaceId) : null;
        if (target != null) {
            target.gestures.clear();
            target.gestures.addAll(m.gestures);
            target.screenW = m.screenW;
            target.screenH = m.screenH;
            m = target;
        } else {
            m.name = "Macro " + new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(new Date());
        }
        if (store.save(m)) {
            store.setSelectedId(m.id);
            AppLog.d("REC guardada '" + m.name + "' con " + m.gestures.size() + " gestos");
            openEditor(m.id, target == null);
        } else {
            AppLog.d("REC ERROR al guardar (¿almacenamiento lleno?)");
            toast("Error al guardar la macro. ¿Almacenamiento lleno?");
        }
        refreshPanel();
    }

    private void openEditor(String id, boolean isNew) {
        try {
            Intent i = new Intent(this, EditorActivity.class);
            i.putExtra(EditorActivity.EXTRA_ID, id);
            i.putExtra(EditorActivity.EXTRA_NEW, isNew);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
        } catch (Exception e) {
            AppLog.d("No se pudo abrir el editor: " + e);
            toast("Guardada. Abrí Macro Toques para ponerle nombre.");
        }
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
        AppLog.d("PLAY '" + m.name + "' gestos=" + m.gestures.size() + " x" + m.speed
                + " rep=" + (m.repeat == 0 ? "inf" : m.repeat));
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
        GestureDescription gd = buildGesture(g, scaleX, scaleY, playMacro.speed);
        GestureResultCallback cb = new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription d) {
                next();
            }

            @Override
            public void onCancelled(GestureDescription d) {
                AppLog.d("PLAY gesto #" + (playIndex + 1) + " cancelado por el sistema");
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
            AppLog.d("PLAY dispatchGesture devolvió false en gesto #" + (playIndex + 1));
            playIndex++;
            scheduleNext(token);
        }
    }

    public void stopPlayback() {
        playToken++; // los callbacks pendientes ven el token viejo y no hacen nada
        if (state == State.PLAYING) {
            state = State.IDLE;
            AppLog.d("PLAY detenida");
        }
        playMacro = null;
        refreshPanel();
    }

    public boolean isBusy() {
        return state != State.IDLE;
    }

    // =====================================================================
    // Utilidades
    // =====================================================================

    /** speed escala también la duración del gesto (mínimo 20 ms). */
    private GestureDescription buildGesture(Macro.Gesture g, float sx, float sy, float speed) {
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
        long dur = Math.max(20, Math.min(max, (long) (g.duration() / Math.max(0.05f, speed))));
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

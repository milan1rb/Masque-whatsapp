package com.perso.tgsmasque;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Une barre en bas de Telegram et de Signal : deux boutons pour passer de l'une à l'autre.
 * Elle s'efface dans une conversation et dès que le clavier s'ouvre.
 */
public class BarService extends AccessibilityService {

    static final String PREFS = "tgs";
    static volatile boolean running = false;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private WindowManager wm;
    private Bar bar;
    private Rect barAt;
    private int W, H;
    private int active = 0;          // 1 Telegram, 2 Signal, 0 ailleurs
    private long lastScan = 0;
    private long lastTap = 0;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        metrics();
        log("Service connecté");
    }

    private void metrics() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        W = dm.widthPixels;
        H = dm.heightPixels;
    }

    // ---------- Quelle application est devant ----------

    private boolean isTelegram(String p) {
        String custom = prefs.getString("pkg_tg", "").trim();
        if (!custom.isEmpty()) return custom.equals(p);
        return p.contains("telegram") || p.startsWith("nekox") || p.contains("nekogram");
    }

    private boolean isSignal(String p) {
        String custom = prefs.getString("pkg_sg", "").trim();
        if (!custom.isEmpty()) return custom.equals(p);
        return p.contains("securesms") || p.contains("signal");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (prefs == null || wm == null) return;
        String pkg = String.valueOf(e.getPackageName());
        if (pkg.equals(getPackageName()) || pkg.equals("com.android.systemui")) return;

        int now_app = isTelegram(pkg) ? 1 : (isSignal(pkg) ? 2 : 0);
        if (now_app == 0) { active = 0; hide(); return; }

        long now = SystemClock.uptimeMillis();
        if (now - lastScan < 180) return;
        lastScan = now;
        active = now_app;

        if (!prefs.getBoolean("on", true)) { hide(); return; }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        if (keyboard()) { hide(); return; }
        if (prefs.getBoolean("hide_chat", true) && writingBox(root)) { hide(); return; }
        show();
    }

    /** Le clavier est-il à l'écran ? */
    private boolean keyboard() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** Un champ de saisie en bas : on est dans une conversation. */
    private boolean writingBox(AccessibilityNodeInfo root) {
        List<Item> items = new ArrayList<>();
        collect(root, 0, items);
        for (Item it : items) {
            if (it.node.isEditable() && it.r.centerY() > H * 0.70f) return true;
        }
        return false;
    }

    // ---------- La barre ----------

    private Rect barRect() {
        int h = dp(prefs.getInt("height", 72));
        int bottom = H - dp(prefs.getInt("bottom", navBar()));
        return new Rect(0, bottom - h, W, bottom);
    }

    /** Hauteur de la barre de navigation du téléphone, en dp. */
    private int navBar() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id <= 0) return 0;
        return (int) (getResources().getDimensionPixelSize(id)
                / getResources().getDisplayMetrics().density);
    }

    private void show() {
        Rect r = barRect();
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    r.width(), r.height(), r.left, r.top,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            if (bar == null) {
                bar = new Bar(this);
                bar.setOnTouchListener((v, ev) -> {
                    if (ev.getAction() == MotionEvent.ACTION_UP) tap(ev.getX());
                    return true;
                });
                wm.addView(bar, lp);
                log("Barre posée en " + r.toShortString());
            } else if (!r.equals(barAt)) {
                wm.updateViewLayout(bar, lp);
            }
            barAt = new Rect(r);
            bar.invalidate();
        } catch (Exception e) {
            log("Barre impossible : " + e);
        }
    }

    private void hide() {
        if (bar == null) return;
        try { wm.removeView(bar); } catch (Exception ignored) { }
        bar = null;
        barAt = null;
    }

    /** Un appui : moitié gauche Telegram, moitié droite Signal. */
    private void tap(float x) {
        long now = SystemClock.uptimeMillis();
        if (now - lastTap < 500) return;
        lastTap = now;
        int slot = x < W / 2f ? 1 : 2;
        if (slot == active) { log("Déjà dans cette application"); return; }
        String target = slot == 1 ? findApp(true) : findApp(false);
        if (target == null) { log(slot == 1 ? "Telegram introuvable" : "Signal introuvable"); return; }
        Intent i = getPackageManager().getLaunchIntentForPackage(target);
        if (i == null) { log("Pas de raccourci pour " + target); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            log("Ouverture de " + target);
        } catch (Exception e) {
            log("Ouverture refusée : " + target);
        }
    }

    /** Le paquet installé qui correspond, choisi à la main ou reconnu au nom. */
    private String findApp(boolean telegram) {
        String custom = prefs.getString(telegram ? "pkg_tg" : "pkg_sg", "").trim();
        if (!custom.isEmpty()) return custom;
        for (android.content.pm.ResolveInfo r : getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String p = r.activityInfo.packageName;
            if (telegram ? isTelegram(p) : isSignal(p)) return p;
        }
        return null;
    }

    /** Le dessin de la barre. */
    private class Bar extends View {
        Bar(android.content.Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            Paint bg = new Paint();
            bg.setColor(color(prefs.getString(active == 2 ? "col_sg" : "col_tg",
                    active == 2 ? "#1B1C1F" : "#1C2733"), 0xFF1B1B1D));
            c.drawRect(0, 0, w, h, bg);

            Paint line = new Paint();
            line.setColor(0x33FFFFFF);
            float sep = dp(prefs.getInt("sep", 0));
            c.drawRect(0, sep, w, sep + Math.max(1, dp(1) / 2f), line);

            int size = prefs.getInt("icon", 26);
            for (int i = 1; i <= 2; i++) {
                float cx = w * (i == 1 ? 0.25f : 0.75f), cy = h / 2f;
                boolean on = i == active;
                if (on) {
                    Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
                    pill.setColor(0x33FFFFFF);
                    float pw = dp(34), ph = dp(17);
                    c.drawRoundRect(cx - pw, cy - ph, cx + pw, cy + ph, ph, ph, pill);
                }
                Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
                ink.setColor(on ? 0xFFFFFFFF : 0xFFC9CCD1);
                Path p = i == 1 ? phos_tg() : phos_sg();
                float s = dp(size) / 256f;
                Matrix m = new Matrix();
                m.setScale(s, s);
                m.postTranslate(cx - 128 * s, cy - 128 * s);
                p.transform(m);
                c.drawPath(p, ink);
            }
        }
    }

    private int color(String hex, int fallback) {
        try { return Color.parseColor(hex.trim()); }
        catch (Exception e) { return fallback; }
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        hide();
        super.onDestroy();
    }

    // ---------- Outils ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static class Item {
        AccessibilityNodeInfo node;
        Rect r;
    }

    private void collect(AccessibilityNodeInfo n, int depth, List<Item> out) {
        if (n == null || depth > 26 || out.size() > 400) return;
        if (n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (!r.isEmpty()) {
                Item it = new Item();
                it.node = n;
                it.r = r;
                out.add(it);
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), depth + 1, out);
    }

    static void log(String s) {
        synchronized (JOURNAL) {
            JOURNAL.addLast(new java.text.SimpleDateFormat("HH:mm:ss", Locale.FRANCE)
                    .format(new java.util.Date()) + "  " + s);
            while (JOURNAL.size() > 10) JOURNAL.removeFirst();
        }
    }

    static String journal() {
        synchronized (JOURNAL) {
            if (JOURNAL.isEmpty()) return "Rien pour l'instant";
            StringBuilder b = new StringBuilder();
            for (String s : JOURNAL) b.append(s).append('\n');
            return b.toString().trim();
        }
    }

    private Path phos_tg() {
        Path p = new Path();
        p.moveTo(228.88f, 26.19f);
        p.cubicTo(226.35f, 24.01f, 222.83f, 23.40f, 219.72f, 24.62f);
        p.lineTo(17.06f, 103.93f);
        p.cubicTo(11.16f, 106.22f, 7.49f, 112.14f, 8.05f, 118.45f);
        p.cubicTo(8.61f, 124.75f, 13.28f, 129.93f, 19.49f, 131.14f);
        p.lineTo(72.00f, 141.45f);
        p.lineTo(72.00f, 200.00f);
        p.cubicTo(71.98f, 206.53f, 75.94f, 212.40f, 82.00f, 214.83f);
        p.cubicTo(88.05f, 217.30f, 94.99f, 215.82f, 99.51f, 211.10f);
        p.lineTo(124.83f, 184.84f);
        p.lineTo(165.00f, 220.00f);
        p.cubicTo(167.90f, 222.57f, 171.64f, 223.99f, 175.51f, 224.00f);
        p.cubicTo(177.21f, 224.00f, 178.89f, 223.73f, 180.51f, 223.21f);
        p.cubicTo(185.88f, 221.51f, 189.94f, 217.08f, 191.18f, 211.58f);
        p.lineTo(231.77f, 35.00f);
        p.cubicTo(232.51f, 31.75f, 231.40f, 28.37f, 228.88f, 26.19f);
        p.close();
        p.moveTo(167.74f, 62.19f);
        p.lineTo(78.15f, 126.35f);
        p.lineTo(28.55f, 116.62f);
        p.close();
        p.moveTo(88.00f, 200.00f);
        p.lineTo(88.00f, 152.52f);
        p.lineTo(112.79f, 174.26f);
        p.close();
        p.moveTo(175.53f, 208.00f);
        p.lineTo(92.85f, 135.50f);
        p.lineTo(211.85f, 50.21f);
        p.close();
        return p;
    }

    private Path phos_sg() {
        Path p = new Path();
        p.moveTo(132.00f, 24.00f);
        p.cubicTo(76.80f, 24.06f, 32.06f, 68.80f, 32.00f, 124.00f);
        p.lineTo(32.00f, 208.00f);
        p.cubicTo(32.00f, 216.84f, 39.16f, 224.00f, 48.00f, 224.00f);
        p.lineTo(132.00f, 224.00f);
        p.cubicTo(187.23f, 224.00f, 232.00f, 179.23f, 232.00f, 124.00f);
        p.cubicTo(232.00f, 68.77f, 187.23f, 24.00f, 132.00f, 24.00f);
        p.close();
        p.moveTo(132.00f, 208.00f);
        p.lineTo(48.00f, 208.00f);
        p.lineTo(48.00f, 124.00f);
        p.cubicTo(48.00f, 77.61f, 85.61f, 40.00f, 132.00f, 40.00f);
        p.cubicTo(178.39f, 40.00f, 216.00f, 77.61f, 216.00f, 124.00f);
        p.cubicTo(216.00f, 170.39f, 178.39f, 208.00f, 132.00f, 208.00f);
        p.close();
        return p;
    }

}

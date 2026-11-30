package com.perso.kiwimasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/** Dans Kiwi Browser, le « + » d'un groupe d'onglets appuie sur le bouton Accueil. */
public class KiwiService extends AccessibilityService {

    static final String KIWI = "com.kiwibrowser.browser";
    static volatile boolean running = false;

    private WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private View plus;
    private int screenW, screenH;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (wm == null) return;
        SharedPreferences prefs = getSharedPreferences("kiwi", MODE_PRIVATE);
        if (!prefs.getBoolean("on", true)) { hide(); return; }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !KIWI.equals(String.valueOf(root.getPackageName()))) { hide(); return; }
        Rect r = findPlus(root, 0);
        if (r == null) { hide(); return; }
        show(r);
    }

    @Override
    public void onInterrupt() {
        hide();
    }

    @Override
    public void onDestroy() {
        running = false;
        hide();
        super.onDestroy();
    }

    /** Le « + » : cliquable, en bas à droite, assez petit pour être un bouton. */
    private Rect findPlus(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 30) return null;
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        if (n.isVisibleToUser() && !b.isEmpty() && b.centerY() > screenH * 0.9f
                && b.centerX() > screenW * 0.8f && b.width() < screenW * 0.3f && isClickable(n)) {
            return b;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            Rect r = findPlus(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private boolean isClickable(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 4 && cur != null; i++) {
            if (cur.isClickable()) return true;
            cur = cur.getParent();
        }
        return false;
    }

    /** Une fenêtre transparente, juste à la taille du « + », qui reçoit l'appui. */
    private void show(Rect r) {
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    r.width(), r.height(), r.left, r.top,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            if (plus == null) {
                plus = new View(this);
                plus.setOnTouchListener((v, ev) -> {
                    if (ev.getAction() == MotionEvent.ACTION_UP) homeTap();
                    return true;
                });
                wm.addView(plus, lp);
            } else {
                wm.updateViewLayout(plus, lp);
            }
        } catch (Exception ignored) { }
    }

    private void hide() {
        if (plus == null) return;
        try { wm.removeView(plus); } catch (Exception ignored) { }
        plus = null;
    }

    /** Touche le bouton Accueil, après le délai réglé dans l'application. */
    private void homeTap() {
        int delay = getSharedPreferences("kiwi", MODE_PRIVATE).getInt("delay", 300);
        handler.postDelayed(this::tapHomeNow, delay);
    }

    private void tapHomeNow() {
        float x = screenW * 0.065f, y = screenH * 0.0625f;
        Path p = new Path();
        p.moveTo(x, y);
        p.lineTo(x + 1, y);
        dispatchGesture(new GestureDescription.Builder().addStroke(
                new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }
}

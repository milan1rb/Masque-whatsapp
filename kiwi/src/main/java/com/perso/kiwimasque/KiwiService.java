package com.perso.kiwimasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Dans Kiwi Browser, quand on appuie sur le « + » d'un groupe d'onglets, la nouvelle page
 * s'ouvre normalement ; après un court délai, on appuie sur le bouton Accueil.
 */
public class KiwiService extends AccessibilityService {

    static final String KIWI = "com.kiwibrowser.browser";
    static volatile boolean running = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int screenW, screenH;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_VIEW_CLICKED) return;
        if (!KIWI.equals(String.valueOf(e.getPackageName()))) return;
        if (!getSharedPreferences("kiwi", MODE_PRIVATE).getBoolean("on", true)) return;
        AccessibilityNodeInfo src = e.getSource();
        if (src == null) return;
        Rect b = new Rect();
        src.getBoundsInScreen(b);
        // le « + » : en bas à droite, assez petit pour être un bouton
        if (b.isEmpty() || b.centerY() < screenH * 0.9f || b.centerX() < screenW * 0.8f
                || b.width() > screenW * 0.3f) return;
        homeAfterDelay();
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** Appuie sur Accueil après le délai réglé dans l'application. */
    private void homeAfterDelay() {
        int delay = getSharedPreferences("kiwi", MODE_PRIVATE).getInt("delay", 800);
        handler.postDelayed(this::tapHome, delay);
    }

    /** Touche le bouton Accueil, en haut à gauche de Kiwi. */
    private void tapHome() {
        float x = screenW * 0.065f, y = screenH * 0.0625f;
        Path p = new Path();
        p.moveTo(x, y);
        p.lineTo(x + 1, y);
        dispatchGesture(new GestureDescription.Builder().addStroke(
                new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }
}

package com.perso.kiwimasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Browser;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Une seule mission : le « + » en bas à droite de la barre des onglets crée un nouvel
 * onglet, au lieu de remettre l'onglet courant sur la page d'accueil.
 *
 * L'appui est intercepté par une petite fenêtre transparente posée sur le bouton,
 * pour que le navigateur ne le reçoive pas.
 */
public class KiwiService extends AccessibilityService {

    static final String PREFS = "kiwi";
    static final String DEFAULT_PKG = "com.kiwibrowser.browser";
    static volatile boolean running = false;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    private static final String[] NEWTAB = {
            "nouvel onglet", "nouvel onglet dans le groupe", "ajouter un onglet",
            "new tab", "new tab in group", "add tab", "add new tab", "+"};
    private static final String[] MENU = {
            "plus d'options", "more options", "paramètres et commandes",
            "customize and control", "menu"};
    private static final String[] HOME = {"accueil", "page d'accueil", "home", "home page"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View shield;              // la fenêtre qui avale l'appui
    private Rect shieldAt;
    private int screenW, screenH;
    private long lastFire = 0;
    private long lastScan = 0;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        log("Service connecté");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        if (!prefs.getBoolean("on", true)) { hide(); return; }
        if (!prefs.getString("pkg", DEFAULT_PKG).equals(String.valueOf(e.getPackageName()))) {
            // une autre application est devant : on retire la fenêtre
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r == null || !prefs.getString("pkg", DEFAULT_PKG)
                    .equals(String.valueOf(r.getPackageName()))) {
                hide();
            }
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastScan < 200) return;        // on ne cherche pas à chaque frémissement
        lastScan = now;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { hide(); return; }
        Rect plus = findPlus(root);
        if (plus == null) hide();
        else show(plus);
    }















    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show();
    }





    /** Le « + » de la barre des onglets : en bas, près du bord droit, petit et cliquable. */
    private Rect findPlus(AccessibilityNodeInfo root) {
        Rect best = null;
        for (Node n : nodes(root)) {
            if (n.r.centerY() < screenH * 0.88f) continue;
            if (n.r.centerX() < screenW * 0.80f) continue;
            if (n.r.width() > screenW * 0.25f || n.r.width() < 20) continue;
            if (!clickable(n.node)) continue;
            if (best == null || n.r.width() < best.width()) best = new Rect(n.r);
        }
        return best;
    }

    private boolean clickable(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 3 && cur != null; i++) {
            if (cur.isClickable()) return true;
            cur = cur.getParent();
        }
        return false;
    }

    /** Pose la fenêtre transparente sur le bouton. */
    private void show(Rect r) {
        if (shield != null && r.equals(shieldAt)) return;
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    r.width(), r.height(), r.left, r.top,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            if (shield == null) {
                shield = new View(this);
                shield.setOnTouchListener((v, ev) -> {
                    if (ev.getAction() == MotionEvent.ACTION_UP) tapped();
                    return true;
                });
                wm.addView(shield, lp);
                log("« + » repéré en " + r.centerX() + "," + r.centerY() + " : appui intercepté");
            } else {
                wm.updateViewLayout(shield, lp);
            }
            shieldAt = new Rect(r);
        } catch (Exception e) {
            log("Impossible de poser la fenêtre sur le « + »");
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void hide() {
        if (shield == null) return;
        try { wm.removeView(shield); } catch (Exception ignored) { }
        shield = null;
        shieldAt = null;
    }

    /** Le « + » a été touché : on crée l'onglet nous-mêmes. */
    private void tapped() {
        long now = SystemClock.uptimeMillis();
        if (now - lastFire < 900) return;
        lastFire = now;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String how = prefs.getString("mode", "url");
        log("« + » touché → " + how);
        handler.postDelayed(() -> {
            switch (how) {
                case "menu": viaMenu(); break;
                case "home": viaHome(); break;
                default: viaUrl(); break;
            }
        }, prefs.getInt("delay", 60));
    }

    /** Demander au navigateur d'ouvrir une adresse dans un onglet neuf. */
    private void viaUrl() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String url = prefs.getString("url", "").trim();
        if (url.isEmpty()) { log("Aucune adresse enregistrée : écris-la dans les réglages"); return; }
        if (!url.startsWith("http")) url = "https://" + url;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.setPackage(prefs.getString("pkg", DEFAULT_PKG));
        i.putExtra(Browser.EXTRA_CREATE_NEW_TAB, true);
        i.putExtra(Browser.EXTRA_APPLICATION_ID, getPackageName());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            log("Nouvel onglet demandé : " + url);
        } catch (Exception e) {
            log("Le navigateur a refusé l'adresse");
        }
    }

    /** Le menu à trois points, puis « Nouvel onglet ». */
    private void viaMenu() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { log("Écran illisible"); return; }
        for (Node n : nodes(root)) {
            if (n.r.centerY() > screenH * 0.22f) continue;
            if (match(n.label, MENU) && click(n.node)) {
                log("Menu ouvert");
                handler.postDelayed(this::menuNewTab, 500);
                return;
            }
        }
        log("Menu à trois points introuvable");
    }

    private void menuNewTab() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        for (Node n : nodes(root)) {
            if (match(n.label, NEWTAB) && click(n.node)) { log("« Nouvel onglet » touché"); return; }
        }
        log("« Nouvel onglet » absent du menu");
    }

    /** Le bouton Accueil : agit sur l'onglet affiché. */
    private void viaHome() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            for (Node n : nodes(root)) {
                if (n.r.centerY() < screenH * 0.22f && match(n.label, HOME) && click(n.node)) {
                    log("Bouton Accueil touché");
                    return;
                }
            }
        }
        tap(screenW * 0.065f, screenH * 0.0625f);
        log("Accueil introuvable : appui en haut à gauche");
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

    private boolean match(String label, String[] list) {
        if (label.isEmpty()) return false;
        for (String s : list) if (label.equals(s) || label.startsWith(s)) return true;
        return false;
    }

    private boolean click(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            cur = cur.getParent();
        }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return false;
        tap(r.centerX(), r.centerY());
        return true;
    }

    private void tap(float x, float y) {
        Path p = new Path();
        p.moveTo(x, y);
        p.lineTo(x + 1, y);
        try {
            dispatchGesture(new GestureDescription.Builder().addStroke(
                    new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
        } catch (Exception ignored) { }
    }

    private String label(AccessibilityNodeInfo n) {
        String t = n.getContentDescription() != null ? n.getContentDescription().toString()
                : (n.getText() == null ? "" : n.getText().toString());
        return t.toLowerCase(Locale.ROOT).trim();
    }

    private static class Node {
        AccessibilityNodeInfo node;
        String label;
        String id;
        Rect r;
    }

    /** Tous les éléments affichés, y compris ceux des fenêtres surgissantes comme le menu. */
    private List<Node> allNodes() {
        List<Node> out = new ArrayList<>();
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null) collect(r, 0, out);
            }
        } catch (Exception ignored) { }
        if (out.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null) collect(r, 0, out);
        }
        return out;
    }

    private List<Node> nodes(AccessibilityNodeInfo root) {
        List<Node> out = new ArrayList<>();
        collect(root, 0, out);
        return out;
    }

    private void collect(AccessibilityNodeInfo n, int depth, List<Node> out) {
        if (n == null || depth > 28 || out.size() > 500) return;
        if (n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (!r.isEmpty()) {
                Node item = new Node();
                item.node = n;
                item.label = label(n);
                String vid = n.getViewIdResourceName();
                item.id = vid == null ? "" : vid.toLowerCase(Locale.ROOT);
                item.r = r;
                out.add(item);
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
}

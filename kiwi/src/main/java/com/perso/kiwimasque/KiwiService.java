package com.perso.kiwimasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Browser;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Une seule mission : quand on touche le « + » en bas à droite d'un groupe d'onglets,
 * créer un nouvel onglet dans ce groupe.
 */
public class KiwiService extends AccessibilityService {

    static final String PREFS = "kiwi";
    static final String DEFAULT_PKG = "com.kiwibrowser.browser";
    static volatile boolean running = false;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    /** Noms possibles d'un bouton « nouvel onglet ». */
    private static final String[] NEWTAB = {
            "nouvel onglet", "nouvel onglet dans le groupe", "ajouter un onglet",
            "new tab", "new tab in group", "add tab", "add new tab", "+"};

    /** Noms possibles du menu à trois points. */
    private static final String[] MENU = {
            "plus d'options", "more options", "paramètres et commandes",
            "customize and control", "menu"};

    private static final String[] HOME = {"accueil", "page d'accueil", "home", "home page"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int screenW, screenH;
    private long lastFire = 0;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        log("Service connecté");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_VIEW_CLICKED) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean("on", true)) return;
        if (!prefs.getString("pkg", DEFAULT_PKG).equals(String.valueOf(e.getPackageName()))) return;

        AccessibilityNodeInfo src = e.getSource();
        if (src == null) return;
        Rect b = new Rect();
        src.getBoundsInScreen(b);
        if (b.isEmpty()) return;

        // Le « + » du bas : dans la barre des onglets, près du bord droit, petit.
        boolean low = b.centerY() > screenH * 0.88f;
        boolean right = b.centerX() > screenW * 0.75f;
        boolean small = b.width() < screenW * 0.3f;
        if (!(low && right && small)) {
            log("Ignoré : « " + label(src) + " » en " + b.centerX() + "," + b.centerY());
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastFire < 1200) return;
        lastFire = now;

        int delay = prefs.getInt("delay", 600);
        String how = prefs.getString("mode", "top");
        log("« + » du bas touché → " + how + ", dans " + delay + " ms");
        handler.postDelayed(() -> act(how), delay);
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** Crée l'onglet, de la façon choisie dans les réglages. */
    private void act(String how) {
        switch (how) {
            case "menu": viaMenu(); break;
            case "url": viaUrl(); break;
            case "home": viaHome(); break;
            default: viaTopPlus(); break;
        }
    }

    /** 1. Le « + » de la barre du haut. */
    private void viaTopPlus() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { log("Écran illisible"); return; }
        for (Node n : nodes(root)) {
            if (n.r.centerY() > screenH * 0.22f) continue;
            if (matches(n.label, NEWTAB)) {
                if (click(n.node)) { log("« + » du haut touché : « " + n.label + " »"); return; }
            }
        }
        // rien trouvé : on note ce qu'il y a en haut, pour pouvoir régler
        StringBuilder b = new StringBuilder("« + » du haut introuvable. En haut :");
        int k = 0;
        for (Node n : nodes(root)) {
            if (n.r.centerY() > screenH * 0.22f || n.label.isEmpty()) continue;
            b.append(" [").append(n.label).append(" @").append(n.r.centerX()).append("]");
            if (++k > 8) break;
        }
        log(b.toString());
    }

    /** 2. Le menu à trois points, puis « Nouvel onglet ». */
    private void viaMenu() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { log("Écran illisible"); return; }
        for (Node n : nodes(root)) {
            if (n.r.centerY() > screenH * 0.22f) continue;
            if (matches(n.label, MENU) && click(n.node)) {
                log("Menu ouvert, « Nouvel onglet » dans 500 ms");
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
            if (matches(n.label, NEWTAB) && click(n.node)) {
                log("« Nouvel onglet » touché dans le menu");
                return;
            }
        }
        log("« Nouvel onglet » absent du menu");
    }

    /** 3. Demander au navigateur d'ouvrir une adresse dans un onglet neuf. */
    private void viaUrl() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String url = prefs.getString("url", "").trim();
        if (url.isEmpty()) { log("Aucune adresse enregistrée"); return; }
        if (!url.startsWith("http")) url = "https://" + url;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.setPackage(prefs.getString("pkg", DEFAULT_PKG));
        i.putExtra(Browser.EXTRA_CREATE_NEW_TAB, true);
        i.putExtra(Browser.EXTRA_APPLICATION_ID, getPackageName());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            log("Adresse ouverte dans un nouvel onglet : " + url);
        } catch (Exception e) {
            log("Le navigateur a refusé l'adresse");
        }
    }

    /** 4. Le bouton Accueil : agit sur l'onglet affiché. */
    private void viaHome() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            for (Node n : nodes(root)) {
                if (n.r.centerY() < screenH * 0.22f && matches(n.label, HOME) && click(n.node)) {
                    log("Bouton Accueil touché");
                    return;
                }
            }
        }
        tap(screenW * 0.065f, screenH * 0.0625f);
        log("Accueil introuvable : appui en haut à gauche");
    }

    // ---------- Outils ----------

    private boolean matches(String label, String[] list) {
        if (label.isEmpty()) return false;
        for (String s : list) {
            if (label.equals(s) || label.startsWith(s)) return true;
        }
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
        Rect r;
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

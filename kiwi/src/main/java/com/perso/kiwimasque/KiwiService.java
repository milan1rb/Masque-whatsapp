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

import java.util.Locale;

/**
 * Dans le navigateur choisi, quand on appuie sur le « + » d'un groupe d'onglets,
 * la nouvelle page s'ouvre normalement, puis le bouton Accueil est pressé.
 */
public class KiwiService extends AccessibilityService {

    static final String PREFS = "kiwi";
    static final String DEFAULT_PKG = "com.kiwibrowser.browser";
    static volatile boolean running = false;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    /** Noms possibles du bouton Accueil, selon la langue. */
    private static final String[] HOME = {"accueil", "page d'accueil", "home", "home page"};

    /** Noms possibles du bouton « + », quand l'application en donne un. */
    private static final String[] PLUS = {
            "nouvel onglet", "nouvel onglet dans le groupe", "new tab", "new tab in group",
            "ajouter un onglet", "add tab", "add new tab", "+"};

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
        log("Service connecté");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_VIEW_CLICKED) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean("on", true)) return;
        String target = prefs.getString("pkg", DEFAULT_PKG);
        if (!target.equals(String.valueOf(e.getPackageName()))) return;
        AccessibilityNodeInfo src = e.getSource();
        if (src == null) return;
        Rect b = new Rect();
        src.getBoundsInScreen(b);
        if (b.isEmpty()) return;

        String label = src.getContentDescription() != null
                ? src.getContentDescription().toString()
                : (src.getText() == null ? "" : src.getText().toString());
        label = label.toLowerCase(Locale.ROOT).trim();

        boolean named = false;
        for (String s : PLUS) {
            if (label.equals(s) || (!label.isEmpty() && label.startsWith(s))) { named = true; break; }
        }

        // sinon : un petit bouton, en bas, près d'un bord
        String side = prefs.getString("side", "right");
        boolean low = b.centerY() > screenH * 0.88f;
        boolean small = b.width() < screenW * 0.3f;
        boolean atLeft = b.centerX() < screenW * 0.25f;
        boolean atRight = b.centerX() > screenW * 0.75f;
        boolean edge = "left".equals(side) ? atLeft : "right".equals(side) ? atRight : (atLeft || atRight);
        boolean placed = low && small && edge;

        if (!named && !placed) {
            log("Appui ignoré : « " + label + " » en " + b.centerX() + "," + b.centerY()
                    + " taille " + b.width() + "x" + b.height());
            return;
        }
        int delay = prefs.getInt("delay", 800);
        log("« + » reconnu (" + (named ? "par son nom" : "par sa place") + "), suite dans " + delay + " ms");
        handler.postDelayed(this::afterPlus, delay);
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** Ce qu'on fait une fois le « + » touché : selon la méthode choisie. */
    private void afterPlus() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String url = prefs.getString("url", "").trim();
        if ("url".equals(prefs.getString("mode", "home")) && !url.isEmpty()) {
            if (!url.startsWith("http")) url = "https://" + url;
            android.content.Intent i = new android.content.Intent(
                    android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url));
            i.setPackage(prefs.getString("pkg", DEFAULT_PKG));
            i.putExtra(android.provider.Browser.EXTRA_CREATE_NEW_TAB, true);
            i.putExtra(android.provider.Browser.EXTRA_APPLICATION_ID, getPackageName());
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(i);
                log("Page ouverte dans un nouvel onglet : " + url);
            } catch (Exception e) {
                log("Le navigateur a refusé l'adresse");
            }
            return;
        }
        tapHome();
    }

    /** Touche le bouton Accueil : par son nom si on le trouve, sinon en haut à gauche. */
    private void tapHome() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo home = root == null ? null : findHome(root, 0);
        if (home != null) {
            AccessibilityNodeInfo cur = home;
            for (int i = 0; i < 4 && cur != null; i++) {
                if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    log("Bouton Accueil touché");
                    return;
                }
                cur = cur.getParent();
            }
            Rect r = new Rect();
            home.getBoundsInScreen(r);
            if (!r.isEmpty()) { tap(r.centerX(), r.centerY()); log("Accueil touché à sa position"); return; }
        }
        tap(screenW * 0.065f, screenH * 0.0625f);
        log("Accueil introuvable : appui en haut à gauche");
    }

    /** Cherche le bouton Accueil dans la barre du haut. */
    private AccessibilityNodeInfo findHome(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 25) return null;
        if (n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (!r.isEmpty() && r.centerY() < screenH * 0.2f) {
                String label = n.getContentDescription() != null
                        ? n.getContentDescription().toString()
                        : (n.getText() == null ? "" : n.getText().toString());
                label = label.toLowerCase(Locale.ROOT).trim();
                for (String h : HOME) {
                    if (label.equals(h)) return n;
                }
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findHome(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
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

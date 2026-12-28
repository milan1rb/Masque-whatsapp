package com.perso.lingamasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.Gravity;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Trois choses dans Linga :
 *
 * 1. Un écran de passage à l'ouverture, avec l'icône de l'application.
 * 2. Un cache blanc sur la barre du bas.
 * 3. À l'arrivée, l'onglet Livres est ouvert et la page défile jusqu'à « Mes livres ».
 */
public class LingaService extends AccessibilityService {

    static final String PREFS = "linga";
    static final String DEFAULT_PKG = "com.linga.app";

    static volatile boolean running = false;
    static volatile LingaService live = null;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private boolean dedans = false;
    private final Map<String, View> masks = new LinkedHashMap<>();
    private int screenW, screenH;
    private long lastScan = 0;
    private String dernierEtat = "";
    private String vuDevant = "";
    private long sortiA = 0;          // quand une autre application est passée devant


    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        live = this;
        try {
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(android.content.Intent.ACTION_SCREEN_OFF);
            f.addAction(android.content.Intent.ACTION_USER_PRESENT);
            registerReceiver(ecran, f);
        } catch (Exception ignored) { }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        log("Service connecté");
    }

    @Override
    public void onInterrupt() { }

    /** Écran éteint : on retire les caches, ils seront reposés au retour. */
    private final android.content.BroadcastReceiver ecran = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, android.content.Intent i) {
            clearMasks();
            dedans = false;
        }
    };

    @Override
    public boolean onUnbind(android.content.Intent i) {
        running = false;
        live = null;
        try { unregisterReceiver(ecran); } catch (Exception ignored) { }
        clearMasks();
        return super.onUnbind(i);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String pkg = prefs.getString("pkg", DEFAULT_PKG);

        String devant = String.valueOf(e.getPackageName());
        if (!devant.equals(vuDevant) && !devant.equals("null")) {
            vuDevant = devant;
            log((devant.equals(pkg) ? "Linga devant : " : "Autre application devant : ") + devant);
        }

        // Comme WaMasque : c'est la fenêtre active qui fait foi.
        boolean ici = pkg.equals(devant);
        if (!ici) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            ici = r != null && pkg.equals(String.valueOf(r.getPackageName()));
        }
        // Juste après qu'une autre application est passée devant, la fenêtre active répond
        // encore Linga pendant un instant : on laisse ce sursis s'écouler avant d'y croire.
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && !pkg.equals(devant) && !devant.equals("null")
                && !devant.equals(getPackageName())
                && !devant.contains("inputmethod") && !devant.contains("systemui")) {
            sortiA = SystemClock.uptimeMillis();
        }
        if (ici && SystemClock.uptimeMillis() - sortiA < 500) ici = false;

        if (!ici) {
            dedans = false;
            clearMasks();
            return;
        }

        if (!dedans) {
            dedans = true;
            log("Linga ouverte");
        }

        long now = SystemClock.uptimeMillis();
        if (now - lastScan < 150) return;
        lastScan = now;

        poserCaches(prefs);
    }

    // ---------- le cache blanc du bas ----------

    private void poserCaches(SharedPreferences prefs) {
        Map<String, Rect> voulus = new LinkedHashMap<>();
        if (prefs.getBoolean("bas_on", true)) {
            int h = dp(prefs.getInt("bas_h", 72));
            int nav = navPx(prefs);
            if (h > nav) {
                // la partie haute avale les appuis : c'est elle qui neutralise la barre de Linga
                voulus.put("bas", new Rect(0, screenH - h, screenW, screenH - nav));
            }
            if (nav > 0) {
                // la bande du bas n'est que peinte : les traits de navigation du téléphone
                // restent utilisables, exactement comme dans WaMasque
                voulus.put("basnav", new Rect(0, screenH - nav, screenW, screenH));
            }
        }
        appliquer(prefs, voulus);
        String etat = voulus.keySet().toString();
        if (!etat.equals(dernierEtat)) {
            dernierEtat = etat;
            log("Caches : " + (voulus.isEmpty() ? "aucun" : etat));
        }
    }

    /** La hauteur des traits de navigation : celle du système, ou la tienne. */
    private int navPx(SharedPreferences prefs) {
        int manuel = prefs.getInt("nav_h", 0);
        if (manuel > 0) return dp(manuel);
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    private void appliquer(SharedPreferences prefs, Map<String, Rect> voulus) {
        int col = couleur(prefs, "bas_col", "#FFFFFF");
        for (java.util.Iterator<Map.Entry<String, View>> it = masks.entrySet().iterator();
             it.hasNext(); ) {
            Map.Entry<String, View> e = it.next();
            if (voulus.containsKey(e.getKey())) continue;
            try { wm.removeView(e.getValue()); } catch (Exception ignored) { }
            it.remove();
        }
        for (Map.Entry<String, Rect> e : voulus.entrySet()) {
            Rect r = e.getValue();
            if (r.width() <= 0 || r.height() <= 0) continue;
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            boolean bloque = e.getKey().equals("bas") && prefs.getBoolean("bas_bloque", true);
            if (!bloque) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    r.width(), r.height(), r.left, r.top,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    flags, Color.alpha(col) == 255 ? PixelFormat.OPAQUE : PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            try {
                View v = masks.get(e.getKey());
                if (v == null) {
                    v = new View(this);
                    v.setBackgroundColor(col);
                    if (bloque) v.setOnTouchListener((vv, ev) -> true);
                    wm.addView(v, lp);
                    masks.put(e.getKey(), v);
                } else {
                    v.setBackgroundColor(col);
                    wm.updateViewLayout(v, lp);
                }
            } catch (Exception ignored) { }
        }
    }

    private void clearMasks() {
        if (masks.isEmpty()) return;
        for (View v : masks.values()) {
            try { wm.removeView(v); } catch (Exception ignored) { }
        }
        masks.clear();
        dernierEtat = "";
    }

    private int couleur(SharedPreferences prefs, String cle, String defaut) {
        try { return Color.parseColor(prefs.getString(cle, defaut).trim()); }
        catch (Exception e) { return Color.WHITE; }
    }

    // ---------- outils ----------

    private boolean estUn(String label, String[] list) {
        if (label.isEmpty()) return false;
        for (String s : list) if (label.equals(s)) return true;
        return false;
    }

    private boolean contientUn(String label, String[] list) {
        for (String s : list) if (label.contains(s)) return true;
        return false;
    }

    private boolean click(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            cur = cur.getParent();
        }
        return false;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static class Node {
        AccessibilityNodeInfo node;
        String label;
        String brut;
        Rect r;
    }

    private List<Node> allNodes() {
        List<Node> out = new ArrayList<>();
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r != null) collect(r, 0, out);
        return out;
    }

    private void collect(AccessibilityNodeInfo n, int depth, List<Node> out) {
        if (n == null || depth > 30 || out.size() > 900) return;
        if (n.isVisibleToUser()) {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (!r.isEmpty()) {
                Node item = new Node();
                item.node = n;
                CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
                item.brut = t == null ? "" : t.toString().trim();
                item.label = item.brut.toLowerCase(Locale.ROOT);
                item.r = r;
                out.add(item);
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), depth + 1, out);
    }

    /** Ce que le service lit à l'écran, pour le diagnostic. */
    String vuALEcran() {
        StringBuilder b = new StringBuilder();
        for (Node n : allNodes()) {
            if (n.brut.isEmpty() || n.brut.length() > 40) continue;
            if (b.length() > 700) break;
            b.append('[').append(n.brut).append(" y=").append(n.r.top).append(']');
        }
        return b.length() == 0 ? "Rien de lisible" : b.toString();
    }

    static void log(String s) {
        synchronized (JOURNAL) {
            JOURNAL.addLast(new java.text.SimpleDateFormat("HH:mm:ss", Locale.FRANCE)
                    .format(new java.util.Date()) + "  " + s);
            while (JOURNAL.size() > 14) JOURNAL.removeFirst();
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

package com.perso.lingamasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Gravity;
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

    /** Le nom de l'onglet à ouvrir, en français comme en anglais. */
    private static final String[] LIVRES = {"livres", "books", "bibliothèque", "library"};
    /** Le repère à amener en haut de l'écran. */
    private static final String[] REPERE = {"mes livres", "my books"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private final Map<String, View> masks = new LinkedHashMap<>();
    private int screenW, screenH;
    private long lastScan = 0;
    private String dernierEtat = "";
    private String vuDevant = "";

    // --- macro d'arrivée ---
    private boolean dedans = false;
    private int etape = 0;              // 0 rien, 1 ouvrir l'onglet, 2 faire défiler
    private int essais = 0;
    private long dernierGeste = 0;

    // --- voile ---
    private View voile = null;
    private long voileAt = 0;
    private String etatStable = null;
    private int passesStables = 0;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        live = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        log("Service connecté");
    }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(android.content.Intent i) {
        running = false;
        live = null;
        retirerVoile(0);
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

        boolean ici = pkg.equals(devant);
        if (!ici) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            ici = r != null && pkg.equals(String.valueOf(r.getPackageName()));
        }
        if (!ici) {
            if (dedans) { dedans = false; etape = 0; }
            clearMasks();
            return;
        }

        if (!dedans) {
            dedans = true;
            etape = prefs.getBoolean("macro_on", true) ? 1 : 0;
            essais = 0;
            if (prefs.getBoolean("voile_on", true)) poserVoile();
            log("Linga ouverte" + (etape == 1 ? ", macro lancée" : ""));
        }

        long now = SystemClock.uptimeMillis();
        if (now - lastScan < 150) return;
        lastScan = now;

        List<Node> all = allNodes();
        macro(prefs, all, now);
        poserCaches(prefs);
    }

    // ---------- le cache blanc du bas ----------

    private void poserCaches(SharedPreferences prefs) {
        Map<String, Rect> voulus = new LinkedHashMap<>();
        if (prefs.getBoolean("bas_on", true)) {
            int h = dp(prefs.getInt("bas_h", 72));
            if (h > 0) voulus.put("bas", new Rect(0, screenH - h, screenW, screenH));
        }
        appliquer(prefs, voulus);
        String etat = voulus.keySet().toString();
        if (!etat.equals(dernierEtat)) {
            dernierEtat = etat;
            log("Caches : " + (voulus.isEmpty() ? "aucun" : etat));
        }
        peutLeverVoile(etat);
    }

    private void appliquer(SharedPreferences prefs, Map<String, Rect> voulus) {
        int col = couleur(prefs, "bas_col", "#FFFFFF");
        boolean bloque = prefs.getBoolean("bas_bloque", true);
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
                    v.setOnTouchListener((vv, ev) -> true);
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

    // ---------- la macro d'arrivée ----------

    /** Ouvre l'onglet Livres, puis fait défiler jusqu'à « Mes livres ». */
    private void macro(SharedPreferences prefs, List<Node> all, long now) {
        if (etape == 0) return;
        if (now - dernierGeste < prefs.getInt("pause", 420)) return;
        if (++essais > prefs.getInt("essais", 14)) {
            log("Macro abandonnée après " + (essais - 1) + " tentatives");
            etape = 0;
            return;
        }
        dernierGeste = now;

        if (etape == 1) {
            // l'onglet Livres est en bas de l'écran, sous le cache : on l'actionne par le nœud
            for (Node n : all) {
                if (!estUn(n.label, LIVRES)) continue;
                if (n.r.centerY() < screenH * 0.80f) continue;
                if (click(n.node)) {
                    log("Onglet Livres ouvert");
                    etape = 2;
                    essais = 0;
                    return;
                }
            }
            // déjà dessus ? si le repère est là, on passe à la suite
            if (trouve(all, REPERE) != null) { etape = 2; essais = 0; }
            return;
        }

        // étape 2 : amener « Mes livres » en haut
        Node repere = trouve(all, REPERE);
        if (repere == null) { glisser(prefs); return; }
        int cible = (int) (screenH * prefs.getInt("haut", 22) / 100f);
        if (repere.r.top <= cible) {
            log("Page placée sur « Mes livres »");
            etape = 0;
            return;
        }
        glisser(prefs);
    }

    private Node trouve(List<Node> all, String[] mots) {
        for (Node n : all) {
            if (contientUn(n.label, mots)) return n;
        }
        return null;
    }

    private void glisser(SharedPreferences prefs) {
        float x = screenW / 2f;
        float y1 = screenH * prefs.getInt("depart", 72) / 100f;
        float y2 = screenH * prefs.getInt("arrivee", 32) / 100f;
        Path p = new Path();
        p.moveTo(x, y1);
        p.lineTo(x, y2);
        try {
            dispatchGesture(new GestureDescription.Builder().addStroke(
                    new GestureDescription.StrokeDescription(p, 0,
                            prefs.getInt("duree", 240))).build(), null, null);
        } catch (Exception ignored) { }
    }

    // ---------- l'écran de passage ----------

    private void poserVoile() {
        voileAt = SystemClock.uptimeMillis();
        etatStable = null;
        passesStables = 0;
        if (voile != null) { voile.setAlpha(1f); return; }
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            android.widget.FrameLayout f = new android.widget.FrameLayout(this);
            f.setBackgroundColor(couleur(prefs, "voile_col", "#FFFFFF"));
            try {
                android.graphics.drawable.Drawable ic = getPackageManager()
                        .getApplicationIcon(prefs.getString("pkg", DEFAULT_PKG));
                android.widget.ImageView iv = new android.widget.ImageView(this);
                iv.setImageDrawable(ic);
                int t = dp(prefs.getInt("voile_icone", 96));
                android.widget.FrameLayout.LayoutParams lp =
                        new android.widget.FrameLayout.LayoutParams(t, t);
                lp.gravity = Gravity.CENTER;
                f.addView(iv, lp);
            } catch (Exception ignored) { }
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, 0, 0,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.OPAQUE);
            lp.gravity = Gravity.TOP | Gravity.START;
            f.setOnTouchListener((v, e) -> true);
            wm.addView(f, lp);
            voile = f;
            handler.postDelayed(() -> {
                if (voile != null) { log("Voile levé au temps maximum"); retirerVoile(200); }
            }, prefs.getInt("voile_max", 4000));
        } catch (Exception e) {
            voile = null;
        }
    }

    /** Le voile attend que la macro ait fini et que les caches ne bougent plus. */
    private void peutLeverVoile(String etat) {
        if (voile == null) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (etape != 0) { etatStable = null; passesStables = 0; return; }
        if (SystemClock.uptimeMillis() - voileAt < prefs.getInt("voile_min", 500)) return;
        if (etat.equals(etatStable)) passesStables++;
        else { etatStable = etat; passesStables = 1; }
        if (passesStables >= 2) {
            log("Voile levé, tout est en place");
            retirerVoile(prefs.getInt("voile_fondu", 220));
        }
    }

    private void retirerVoile(int fondu) {
        final View v = voile;
        if (v == null) return;
        voile = null;
        if (fondu <= 0) {
            try { wm.removeView(v); } catch (Exception ignored) { }
            return;
        }
        v.animate().alpha(0f).setDuration(fondu).withEndAction(() -> {
            try { wm.removeView(v); } catch (Exception ignored) { }
        }).start();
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

    /** Ce que le service lit à l'écran, pour régler la macro. */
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

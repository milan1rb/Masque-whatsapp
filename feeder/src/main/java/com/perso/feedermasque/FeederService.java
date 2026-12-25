package com.perso.feedermasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Deux missions dans Feeder :
 *
 * 1. Quand la liste est vide, l'application affiche au milieu de l'écran « Rien à lire ici »
 *    et deux liens. On pose un cache noir dessus.
 *
 * 2. Un raccourci du bureau demande l'ouverture d'une étiquette : le service ouvre le menu
 *    latéral et appuie sur la ligne portant ce nom.
 */
public class FeederService extends AccessibilityService {

    static final String PREFS = "feeder";
    static final String DEFAULT_PKG = "com.nononsenseapps.feeder";
    static volatile boolean running = false;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    /** Les phrases de l'écran vide, en français et en anglais. */
    private static final String[] VIDE = {
            "rien à lire ici", "rien a lire ici", "souhaitez-vous",
            "ouvrir un autre flux", "ajouter d'autres flux", "ajouter d’autres flux",
            "nothing to read here", "open another feed", "add more feeds",
            "would you like to"};

    /** La ligne « Lu » du menu de tri, à ne pas confondre avec « Non lu » ni « Lu récemment ». */
    private static final String[] LU = {"lu", "read"};

    /** Ce qui prouve que le menu latéral est bien ouvert. */
    private static final String[] TIROIR_OUVERT = {
            "tous les flux", "all feeds", "articles sauvegardés", "articles sauvegardes",
            "saved articles"};

    /** Noms possibles du bouton qui ouvre le menu latéral. */
    private static final String[] TIROIR = {
            "ouvrir le menu", "ouvrir le panneau de navigation", "menu de navigation",
            "open navigation drawer", "open menu", "navigation drawer", "menu"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private final java.util.LinkedHashMap<String, View> masks = new java.util.LinkedHashMap<>();
    private int screenW, screenH;
    private long lastScan = 0;
    private String dernierEtat = "";

    // --- ouverture d'une étiquette ---
    private String cible = null;        // étiquette demandée par le raccourci
    private long cibleAt = 0;           // quand elle a été demandée
    private int essais = 0;
    private long dernierGeste = 0;
    private String vuDevant = "";          // dernière application vue, pour le journal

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
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(android.content.Intent i) {
        running = false;
        clearMasks();
        return super.onUnbind(i);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String pkg = prefs.getString("pkg", DEFAULT_PKG);

        // Dire ce qu'on voit, même quand ce n'est pas la bonne application : sans ça,
        // un nom de paquet erroné rend le service totalement muet.
        String devant = String.valueOf(e.getPackageName());
        if (!devant.equals(vuDevant) && !devant.equals("null")) {
            vuDevant = devant;
            log((devant.equals(pkg) ? "Feeder devant : " : "Autre application devant : ") + devant);
        }

        if (!pkg.equals(String.valueOf(e.getPackageName()))) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r == null || !pkg.equals(String.valueOf(r.getPackageName()))) {
                clearMasks();
                return;
            }
        }

        long now = SystemClock.uptimeMillis();
        if (now - lastScan < 150) return;
        lastScan = now;

        List<Node> all = allNodes();
        ouvrirEtiquette(prefs, all);
        poserCaches(prefs, all);
    }

    /** Rassemble tout ce qu'il y a à cacher, chaque cache gardant sa propre fenêtre. */
    private void poserCaches(SharedPreferences prefs, List<Node> all) {
        boolean tiroir = tiroirOuvert(all);
        java.util.LinkedHashMap<String, Cache> voulus = new java.util.LinkedHashMap<>();

        if (!tiroir) {
            Rect vide = zoneVide(prefs, all);
            if (vide != null) voulus.put("vide", new Cache(vide,
                    couleur(prefs, "vide_col", "#000000"),
                    prefs.getBoolean("vide_bloque", true)));

            Rect barre = zoneBarre(prefs, all);
            if (barre != null) voulus.put("barre", new Cache(barre,
                    couleur(prefs, "burger_col", "#000000"),
                    // toute la barre cachée : les appuis passent, sinon la loupe,
                    // le tri et le ⋮ deviendraient inatteignables
                    prefs.getBoolean("barre_bloque", !prefs.getBoolean("barre_tout", true))));
        }
        Rect lu = zoneLu(prefs, all);
        if (lu != null) voulus.put("lu", new Cache(lu,
                couleur(prefs, "lu_col", "#262B31"),
                prefs.getBoolean("lu_bloque", true)));

        appliquer(voulus);
        String etat = voulus.keySet().toString();
        if (!etat.equals(dernierEtat)) {
            dernierEtat = etat;
            log("Caches : " + (voulus.isEmpty() ? "aucun" : etat));
        }
    }

    private static class Cache {
        final Rect r; final int col; final boolean bloque;
        Cache(Rect r, int col, boolean bloque) { this.r = r; this.col = col; this.bloque = bloque; }
    }

    /** Pose, déplace ou retire les fenêtres, une par nom : elles ne se mélangent jamais. */
    private void appliquer(java.util.Map<String, Cache> voulus) {
        for (java.util.Iterator<java.util.Map.Entry<String, View>> it = masks.entrySet().iterator();
             it.hasNext(); ) {
            java.util.Map.Entry<String, View> e = it.next();
            if (voulus.containsKey(e.getKey())) continue;
            try { wm.removeView(e.getValue()); } catch (Exception ignored) { }
            it.remove();
        }
        for (java.util.Map.Entry<String, Cache> e : voulus.entrySet()) {
            Cache c = e.getValue();
            if (c.r.width() <= 0 || c.r.height() <= 0) continue;
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            if (!c.bloque) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    c.r.width(), c.r.height(), c.r.left, c.r.top,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    flags, PixelFormat.OPAQUE);
            lp.gravity = Gravity.TOP | Gravity.START;
            try {
                View v = masks.get(e.getKey());
                if (v == null) {
                    v = new View(this);
                    v.setBackgroundColor(c.col);
                    v.setOnTouchListener((vv, ev) -> true);
                    wm.addView(v, lp);
                    masks.put(e.getKey(), v);
                } else {
                    v.setBackgroundColor(c.col);
                    wm.updateViewLayout(v, lp);
                }
            } catch (Exception ignored) { }
        }
    }

    private int couleur(SharedPreferences prefs, String cle, String defaut) {
        try { return Color.parseColor(prefs.getString(cle, defaut).trim()); }
        catch (Exception e) { return 0xFF000000; }
    }

    /** La ligne « Lu » du menu de tri : son nom est « lu » et rien d'autre. */
    private Rect zoneLu(SharedPreferences prefs, List<Node> all) {
        if (!prefs.getBoolean("lu_on", true)) return null;
        Node trouve = null;
        for (Node n : all) {
            if (!estUn(n.label, LU)) continue;
            trouve = n;
            break;
        }
        if (trouve == null) return null;
        Rect ligne = ligneDe(trouve, all);
        if (ligne == null) return null;
        int m = dp(prefs.getInt("lu_marge", 6));
        ligne.inset(-m, -m);
        return ligne;
    }

    /**
     * La barre du haut. Sa hauteur est fixe et réglable : la déduire du contenu faisait
     * mordre le cache sur les premiers articles de la liste.
     */
    private Rect zoneBarre(SharedPreferences prefs, List<Node> all) {
        if (!prefs.getBoolean("burger_on", true)) return null;
        if (prefs.getBoolean("barre_tout", true)) {
            int haut = dp(prefs.getInt("barre_haut", 0));
            int bas = dp(prefs.getInt("barre_h", 76));
            if (bas <= haut) return null;
            return new Rect(0, haut, screenW, Math.min(bas, screenH));
        }
        Rect best = null;
        for (Node n : all) {
            if (n.r.centerY() > screenH * 0.14f) continue;
            if (n.r.centerX() > screenW * 0.18f) continue;
            if (n.r.width() > screenW * 0.25f || n.r.width() < dp(16)) continue;
            if (best == null || n.r.width() > best.width()) best = new Rect(n.r);
        }
        if (best == null) return null;
        int m = dp(prefs.getInt("burger_marge", 4));
        best.inset(-m, -m);
        if (best.left < 0) best.left = 0;
        if (best.top < 0) best.top = 0;
        return best;
    }

    /**
     * La ligne qui porte ce texte : la plus petite boîte affichée qui le contient et qui est
     * nettement plus large que lui. Remonter les parents donnait parfois tout le menu.
     */
    private Rect ligneDe(Node n, List<Node> all) {
        Rect best = null;
        for (Node a : all) {
            if (a == n) continue;
            if (!a.r.contains(n.r)) continue;
            if (a.r.width() < n.r.width() * 3 / 2) continue;
            if (a.r.height() > n.r.height() * 3) continue;
            if (a.r.height() > dp(90)) continue;
            if (best == null || a.r.width() * a.r.height() < best.width() * best.height()) {
                best = new Rect(a.r);
            }
        }
        if (best != null) return best;
        // rien trouvé : on élargit la boîte du texte vers la gauche, où est la case à cocher
        Rect r = new Rect(n.r);
        r.left = Math.max(0, r.left - dp(56));
        r.right = Math.min(screenW, r.right + dp(16));
        return r;
    }

    /** La zone des phrases de l'écran vide, ou rien si elles ne sont pas là. */
    private Rect zoneVide(SharedPreferences prefs, List<Node> all) {
        if (!prefs.getBoolean("vide_on", true)) return null;

        Rect zone = null;
        for (Node n : all) {
            if (n.label.isEmpty() || n.label.length() > 80) continue;
            if (!contientUn(n.label, VIDE)) continue;
            // seulement le milieu de l'écran : jamais la barre du haut ni celle du bas
            if (n.r.centerY() < screenH * 0.18f || n.r.centerY() > screenH * 0.92f) continue;
            if (zone == null) zone = new Rect(n.r);
            else zone.union(n.r);
        }
        if (zone == null) return null;

        int marge = dp(prefs.getInt("vide_marge", 14));
        zone.inset(-marge, -marge);
        if (prefs.getBoolean("vide_large", true)) { zone.left = 0; zone.right = screenW; }
        if (zone.top < 0) zone.top = 0;
        if (zone.bottom > screenH) zone.bottom = screenH;
        return zone;
    }

    private void clearMasks() {
        if (masks.isEmpty()) return;
        for (View v : masks.values()) {
            try { wm.removeView(v); } catch (Exception ignored) { }
        }
        masks.clear();
        dernierEtat = "";
    }

    // ---------- 2. l'ouverture d'une étiquette ----------

    /** Appelé par le raccourci du bureau. */
    static void demander(android.content.Context ctx, String etiquette) {
        ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("cible", etiquette)
                .putLong("cible_at", System.currentTimeMillis())
                .apply();
        log("Raccourci : « " + etiquette + " » demandée");
    }

    /**
     * Si une étiquette est demandée, on la cherche dans l'écran. Tant qu'elle n'y est pas,
     * on ouvre le menu latéral, puis on réessaie.
     */
    private void ouvrirEtiquette(SharedPreferences prefs, List<Node> all) {
        long at = prefs.getLong("cible_at", 0);
        String voulue = prefs.getString("cible", "");
        if (voulue.isEmpty() || at == 0) { cible = null; return; }

        if (System.currentTimeMillis() - at > 12000) {      // trop vieux : on abandonne
            fini(prefs, "Abandon : « " + voulue + " » introuvable");
            return;
        }
        if (!voulue.equals(cible)) { cible = voulue; essais = 0; }

        long now = SystemClock.uptimeMillis();
        if (now - dernierGeste < prefs.getInt("etq_pause", 450)) return;

        String cherche = voulue.toLowerCase(Locale.ROOT).trim();
        if (!tiroirOuvert(all)) {
            if (++essais > prefs.getInt("etq_essais", 10)) {
                fini(prefs, "Abandon : le menu de Feeder ne s'ouvre pas");
                return;
            }
            dernierGeste = now;
            ouvrirTiroir(all);
            return;
        }
        for (Node n : all) {
            if (n.label.isEmpty()) continue;
            if (!n.label.equals(cherche)) continue;
            if (n.r.width() < dp(40)) continue;             // le chevron seul ne compte pas
            dernierGeste = now;
            click(n.node);
            fini(prefs, "Étiquette « " + voulue + " » ouverte");
            return;
        }

        if (++essais > prefs.getInt("etq_essais", 10)) {
            fini(prefs, "Abandon : « " + voulue + " » absente du menu");
        }
    }

    private boolean tiroirOuvert(List<Node> all) {
        for (Node n : all) {
            if (!n.label.isEmpty() && contientUn(n.label, TIROIR_OUVERT)) return true;
        }
        return false;
    }

    private void fini(SharedPreferences prefs, String message) {
        prefs.edit().remove("cible").remove("cible_at").apply();
        cible = null;
        essais = 0;
        log(message);
    }

    /** Appuie sur le ☰ en haut à gauche, ou balaie depuis le bord si on ne le trouve pas. */
    private void ouvrirTiroir(List<Node> all) {
        for (Node n : all) {
            if (n.label.isEmpty()) continue;
            if (!contientUn(n.label, TIROIR)) continue;
            if (n.r.centerY() > screenH * 0.18f) continue;
            if (n.r.centerX() > screenW * 0.30f) continue;
            click(n.node);
            return;
        }
        // repli : le bouton est toujours en haut à gauche de la barre de titre
        for (Node n : all) {
            if (n.r.centerY() > screenH * 0.14f) continue;
            if (n.r.centerX() > screenW * 0.18f) continue;
            if (n.r.width() > screenW * 0.25f || n.r.width() < dp(20)) continue;
            click(n.node);
            return;
        }
        balayer();
    }

    /** Dernier recours : tirer le menu depuis le bord gauche. */
    private void balayer() {
        Path p = new Path();
        p.moveTo(dp(4), screenH * 0.45f);
        p.lineTo(screenW * 0.72f, screenH * 0.45f);
        try {
            dispatchGesture(new GestureDescription.Builder().addStroke(
                    new GestureDescription.StrokeDescription(p, 0, 260)).build(), null, null);
        } catch (Exception ignored) { }
    }

    // ---------- outils ----------

    /** Le texte est exactement l'un de ceux-là : « lu » oui, « non lu » non. */
    private boolean estUn(String label, String[] list) {
        if (label.isEmpty()) return false;
        for (String s : list) if (label.equals(s)) return true;
        return false;
    }

    private boolean contientUn(String label, String[] list) {
        for (String s : list) if (label.contains(s)) return true;
        return false;
    }

    private void click(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
            cur = cur.getParent();
        }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return;
        tap(r.centerX(), r.centerY());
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

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private String label(AccessibilityNodeInfo n) {
        String t = n.getText() != null ? n.getText().toString()
                : (n.getContentDescription() == null ? "" : n.getContentDescription().toString());
        return t.toLowerCase(Locale.ROOT).trim();
    }

    private static class Node {
        AccessibilityNodeInfo node;
        String label;
        Rect r;
    }

    private List<Node> allNodes() {
        List<Node> out = new ArrayList<>();
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                List<Node> one = new ArrayList<>();
                collect(r, 0, one);
                out.addAll(one);
            }
        } catch (Exception ignored) { }
        if (out.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null) collect(r, 0, out);
        }
        return out;
    }

    private void collect(AccessibilityNodeInfo n, int depth, List<Node> out) {
        if (n == null || depth > 28 || out.size() > 900) return;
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
            while (JOURNAL.size() > 12) JOURNAL.removeFirst();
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

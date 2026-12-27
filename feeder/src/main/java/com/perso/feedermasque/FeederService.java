package com.perso.feedermasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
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
    static volatile FeederService live = null;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    /** Les phrases de l'écran vide, en français et en anglais. */
    private static final String[] VIDE = {
            "rien à lire ici", "rien a lire ici", "souhaitez-vous",
            "ouvrir un autre flux", "ajouter d'autres flux", "ajouter d’autres flux",
            "nothing to read here", "open another feed", "add more feeds",
            "would you like to"};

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
    private String listeCourante = "";     // le titre affiché en haut, donc la liste ouverte

    // --- voile de lancement ---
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

    /** Demandé par les réglages : ouvrir le menu, relever les noms, refermer. */
    static void releverEtiquettes(android.content.Context ctx) {
        ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putLong("releve_at", System.currentTimeMillis()).apply();
        log("Relevé des étiquettes demandé");
    }

    /**
     * Pendant un relevé, les caches s'effacent pour ne pas gêner, le menu s'ouvre seul,
     * les noms sont notés, puis le menu se referme.
     * Renvoie vrai tant que le relevé occupe l'écran.
     */
    private boolean releve(SharedPreferences prefs, List<Node> all) {
        long at = prefs.getLong("releve_at", 0);
        if (at == 0) return false;
        if (System.currentTimeMillis() - at > 15000) {
            prefs.edit().remove("releve_at").apply();
            log("Relevé abandonné");
            return false;
        }
        clearMasks();
        long now = SystemClock.uptimeMillis();
        if (now - dernierGeste < 500) return true;
        dernierGeste = now;
        if (!tiroirOuvert(all)) { ouvrirTiroir(all); return true; }
        noterEtiquettes(prefs, all);
        prefs.edit().remove("releve_at").apply();
        performGlobalAction(GLOBAL_ACTION_BACK);
        log("Relevé terminé");
        return true;
    }

    /** Rassemble tout ce qu'il y a à cacher, chaque cache gardant sa propre fenêtre. */
    private void poserCaches(SharedPreferences prefs, List<Node> all) {
        if (releve(prefs, all)) return;
        boolean tiroir = tiroirOuvert(all);
        if (tiroir) noterEtiquettes(prefs, all);
        else titreCourant(all);
        java.util.LinkedHashMap<String, Cache> voulus = new java.util.LinkedHashMap<>();

        if (!tiroir && prefs.getBoolean("barre_on", true)) {
            int h = dp(prefs.getInt("bbar_h", 56));
            int nav = navPx(prefs);
            Rect r = new Rect(0, screenH - h - nav, screenW, screenH - nav);
            voulus.put("bbar", new Cache(r, couleur(prefs, "bbar_col", "#15161A"), true));
            if (nav > 0) {
                voulus.put("bbarnav", new Cache(
                        new Rect(0, screenH - nav, screenW, screenH),
                        couleur(prefs, "bbar_col", "#15161A"), false));
            }
        }
        if (!tiroir) {
            Rect vide = zoneVide(prefs, all);
            if (vide != null) voulus.put("vide", new Cache(vide,
                    couleur(prefs, "vide_col", "#000000"),
                    prefs.getBoolean("vide_bloque", true)));

            Rect bord = zoneBord(prefs);
            if (bord != null) voulus.put("bord", new Cache(bord,
                    couleur(prefs, "bord_col", "#00000000"), true));

            Rect barre = zoneBarre(prefs, all);
            if (barre != null) voulus.put("barre", new Cache(barre,
                    couleur(prefs, "burger_col", "#000000"),
                    // un cache n'est pas une zone cliquable : il avale les appuis
                    prefs.getBoolean("barre_bloque", true)));
        }
        appliquer(voulus);
        String etat = voulus.keySet().toString();
        peutLeverVoile(etat, tiroir);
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
                    flags, Color.alpha(c.col) == 255
                            ? PixelFormat.OPAQUE : PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            try {
                View v = masks.get(e.getKey());
                boolean dessine = e.getKey().equals("bbar");
                if (v == null) {
                    v = dessine ? new BarreVue(this) : new View(this);
                    v.setBackgroundColor(dessine ? 0 : c.col);
                    final boolean b = c.bloque;
                    v.setOnTouchListener((vv, ev) -> {
                        if (b && dessine && ev.getAction() == android.view.MotionEvent.ACTION_UP) {
                            barreAppui(ev.getX(), vv.getWidth());
                        }
                        return b;
                    });
                    wm.addView(v, lp);
                    masks.put(e.getKey(), v);
                } else {
                    if (!dessine) v.setBackgroundColor(c.col);
                    wm.updateViewLayout(v, lp);
                    v.invalidate();
                }
            } catch (Exception ignored) { }
        }
    }

    private int couleur(SharedPreferences prefs, String cle, String defaut) {
        try { return Color.parseColor(prefs.getString(cle, defaut).trim()); }
        catch (Exception e) { return 0xFF000000; }
    }

    /**
     * Une lisière invisible le long du bord gauche : elle avale le glissement qui ouvrirait
     * le menu de navigation. Transparente par défaut, donc rien ne se voit.
     */
    private Rect zoneBord(SharedPreferences prefs) {
        if (!prefs.getBoolean("bord_on", true)) return null;
        int l = dp(prefs.getInt("bord_l", 20));
        int haut = dp(prefs.getInt("bord_haut", 0));
        int bas = screenH - dp(prefs.getInt("bord_bas", 0));
        if (l <= 0 || bas <= haut) return null;
        return new Rect(0, haut, l, bas);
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

    /** La hauteur des traits de navigation : celle du système, ou la tienne. */
    private int navPx(SharedPreferences prefs) {
        int manuel = prefs.getInt("nav_h", 0);
        if (manuel > 0) return dp(manuel);
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    /** Les noms des cases, dans l'ordre. Une case vide ne s'affiche pas. */
    private String[] cases(SharedPreferences prefs) {
        String[] out = new String[5];
        for (int i = 0; i < 5; i++) out[i] = prefs.getString("case" + (i + 1), "").trim();
        return out;
    }

    private int nbCases(SharedPreferences prefs) {
        int n = 0;
        for (String c : cases(prefs)) if (!c.isEmpty()) n++;
        return Math.max(n, 1);
    }

    /** Appui sur la barre : on demande la liste de cette case. */
    private void barreAppui(float x, int largeur) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String[] noms = cases(prefs);
        java.util.List<String> actifs = new ArrayList<>();
        for (String n : noms) if (!n.isEmpty()) actifs.add(n);
        if (actifs.isEmpty()) return;
        int i = (int) (x / (largeur / (float) actifs.size()));
        if (i < 0) i = 0;
        if (i >= actifs.size()) i = actifs.size() - 1;
        String voulue = actifs.get(i);
        if (voulue.equalsIgnoreCase(listeCourante)) return;
        if (prefs.getBoolean("voile_on", true)) poserVoile();
        demander(this, voulue);
        log("Barre : « " + voulue + " » demandée");
    }

    /** La vue de la barre : un fond, des icônes, et une pastille sur la liste ouverte. */
    private class BarreVue extends View {
        BarreVue(android.content.Context c) { super(c); }

        @Override
        protected void onDraw(Canvas c) {
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            String[] noms = cases(prefs);
            java.util.List<String> actifs = new ArrayList<>();
            java.util.List<Integer> icones = new ArrayList<>();
            java.util.List<String> textes = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                if (noms[i].isEmpty()) continue;
                actifs.add(noms[i]);
                icones.add(prefs.getInt("icone" + (i + 1), i));
                textes.add(prefs.getString("emoji" + (i + 1), "").trim());
            }
            if (actifs.isEmpty()) return;
            c.drawColor(couleur(prefs, "bbar_col", "#15161A"));
            float w = getWidth() / (float) actifs.size();
            int taille = prefs.getInt("bbar_icone", 25);
            for (int i = 0; i < actifs.size(); i++) {
                Rect cell = new Rect((int) (i * w), 0, (int) ((i + 1) * w), getHeight());
                boolean ici = actifs.get(i).equalsIgnoreCase(listeCourante);
                if (ici) {
                    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                    p.setColor(couleur(prefs, "bbar_sel", "#2F313D"));
                    float m = dp(6);
                    RectF pil = new RectF(cell.left + m, cell.top + m * 0.7f,
                            cell.right - m, cell.bottom - m * 0.7f);
                    c.drawRoundRect(pil, pil.height() / 2f, pil.height() / 2f, p);
                }
                iconColor = ici ? couleur(prefs, "bbar_actif", "#FFFFFF")
                        : couleur(prefs, "bbar_inactif", "#9BA1AC");
                String libre = textes.get(i);
                if (!libre.isEmpty()) dessineTexte(c, cell, libre, taille);
                else fillIcon(c, cell, icone(icones.get(i)), taille);
            }
        }
    }

    /** Une icône écrite à la main : emoji, lettre, ce que tu veux. */
    private void dessineTexte(Canvas c, Rect g, String t, int tailleDp) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(iconColor);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(dp(tailleDp) * 0.95f);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(t, g.centerX(), g.centerY() - (fm.ascent + fm.descent) / 2f, p);
    }

    private int iconColor = 0xFFFFFFFF;

    private Path icone(int n) {
        switch (n) {
            case 1: return ic_etoile();
            case 2: return ic_film();
            case 3: return ic_journal();
            case 4: return ic_marque();
            case 5: return ic_globe();
            case 6: return ic_dossier();
            case 7: return ic_bulle();
            default: return ic_liste();
        }
    }

    private void fillIcon(Canvas c, Rect g, Path p, int sizeDp) {
        float s = dp(1) * sizeDp / 256f;
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate(g.centerX() - 128 * s, g.centerY() - 128 * s);
        p.transform(m);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(iconColor);
        paint.setStyle(Paint.Style.FILL);
        c.drawPath(p, paint);
    }

    private Path ic_liste() {
        Path p = new Path();
        p.moveTo(80.00f, 64.00f);
        p.cubicTo(80.00f, 59.58f, 83.58f, 56.00f, 88.00f, 56.00f);
        p.lineTo(216.00f, 56.00f);
        p.cubicTo(220.42f, 56.00f, 224.00f, 59.58f, 224.00f, 64.00f);
        p.cubicTo(224.00f, 68.42f, 220.42f, 72.00f, 216.00f, 72.00f);
        p.lineTo(88.00f, 72.00f);
        p.cubicTo(83.58f, 72.00f, 80.00f, 68.42f, 80.00f, 64.00f);
        p.close();
        p.moveTo(216.00f, 120.00f);
        p.lineTo(88.00f, 120.00f);
        p.cubicTo(83.58f, 120.00f, 80.00f, 123.58f, 80.00f, 128.00f);
        p.cubicTo(80.00f, 132.42f, 83.58f, 136.00f, 88.00f, 136.00f);
        p.lineTo(216.00f, 136.00f);
        p.cubicTo(220.42f, 136.00f, 224.00f, 132.42f, 224.00f, 128.00f);
        p.cubicTo(224.00f, 123.58f, 220.42f, 120.00f, 216.00f, 120.00f);
        p.close();
        p.moveTo(216.00f, 184.00f);
        p.lineTo(88.00f, 184.00f);
        p.cubicTo(83.58f, 184.00f, 80.00f, 187.58f, 80.00f, 192.00f);
        p.cubicTo(80.00f, 196.42f, 83.58f, 200.00f, 88.00f, 200.00f);
        p.lineTo(216.00f, 200.00f);
        p.cubicTo(220.42f, 200.00f, 224.00f, 196.42f, 224.00f, 192.00f);
        p.cubicTo(224.00f, 187.58f, 220.42f, 184.00f, 216.00f, 184.00f);
        p.close();
        p.moveTo(44.00f, 52.00f);
        p.cubicTo(37.37f, 52.00f, 32.00f, 57.37f, 32.00f, 64.00f);
        p.cubicTo(32.00f, 70.63f, 37.37f, 76.00f, 44.00f, 76.00f);
        p.cubicTo(50.63f, 76.00f, 56.00f, 70.63f, 56.00f, 64.00f);
        p.cubicTo(56.00f, 57.37f, 50.63f, 52.00f, 44.00f, 52.00f);
        p.close();
        p.moveTo(44.00f, 116.00f);
        p.cubicTo(37.37f, 116.00f, 32.00f, 121.37f, 32.00f, 128.00f);
        p.cubicTo(32.00f, 134.63f, 37.37f, 140.00f, 44.00f, 140.00f);
        p.cubicTo(50.63f, 140.00f, 56.00f, 134.63f, 56.00f, 128.00f);
        p.cubicTo(56.00f, 121.37f, 50.63f, 116.00f, 44.00f, 116.00f);
        p.close();
        p.moveTo(44.00f, 180.00f);
        p.cubicTo(37.37f, 180.00f, 32.00f, 185.37f, 32.00f, 192.00f);
        p.cubicTo(32.00f, 198.63f, 37.37f, 204.00f, 44.00f, 204.00f);
        p.cubicTo(50.63f, 204.00f, 56.00f, 198.63f, 56.00f, 192.00f);
        p.cubicTo(56.00f, 185.37f, 50.63f, 180.00f, 44.00f, 180.00f);
        p.close();
        return p;
    }

    private Path ic_etoile() {
        Path p = new Path();
        p.moveTo(239.18f, 97.26f);
        p.cubicTo(237.13f, 90.97f, 231.51f, 86.53f, 224.92f, 86.00f);
        p.lineTo(165.92f, 81.24f);
        p.lineTo(143.14f, 26.15f);
        p.cubicTo(140.62f, 20.01f, 134.64f, 16.00f, 128.00f, 16.00f);
        p.cubicTo(121.37f, 16.00f, 115.39f, 20.01f, 112.87f, 26.15f);
        p.lineTo(90.11f, 81.23f);
        p.lineTo(31.08f, 86.00f);
        p.cubicTo(24.48f, 86.56f, 18.86f, 91.02f, 16.81f, 97.32f);
        p.cubicTo(14.77f, 103.62f, 16.70f, 110.53f, 21.71f, 114.86f);
        p.lineTo(66.71f, 153.69f);
        p.lineTo(53.00f, 211.75f);
        p.cubicTo(51.43f, 218.20f, 53.91f, 224.96f, 59.28f, 228.87f);
        p.cubicTo(64.65f, 232.77f, 71.85f, 233.05f, 77.50f, 229.57f);
        p.lineTo(128.00f, 198.49f);
        p.lineTo(178.53f, 229.57f);
        p.cubicTo(184.19f, 233.01f, 191.35f, 232.71f, 196.70f, 228.81f);
        p.cubicTo(202.05f, 224.92f, 204.54f, 218.19f, 203.00f, 211.75f);
        p.lineTo(189.24f, 153.68f);
        p.lineTo(234.24f, 114.85f);
        p.cubicTo(239.30f, 110.53f, 241.25f, 103.58f, 239.18f, 97.26f);
        p.close();
        p.moveTo(223.84f, 102.73f);
        p.lineTo(175.14f, 144.73f);
        p.cubicTo(172.88f, 146.68f, 171.89f, 149.73f, 172.58f, 152.64f);
        p.lineTo(187.46f, 215.44f);
        p.cubicTo(187.54f, 215.62f, 187.47f, 215.83f, 187.29f, 215.92f);
        p.cubicTo(187.11f, 216.06f, 187.06f, 216.03f, 186.91f, 215.92f);
        p.lineTo(132.19f, 182.27f);
        p.cubicTo(129.62f, 180.69f, 126.38f, 180.69f, 123.81f, 182.27f);
        p.lineTo(69.09f, 215.94f);
        p.cubicTo(68.94f, 216.03f, 68.90f, 216.06f, 68.71f, 215.94f);
        p.cubicTo(68.53f, 215.85f, 68.46f, 215.64f, 68.54f, 215.46f);
        p.lineTo(83.42f, 152.66f);
        p.cubicTo(84.11f, 149.75f, 83.12f, 146.70f, 80.86f, 144.75f);
        p.lineTo(32.16f, 102.75f);
        p.cubicTo(32.04f, 102.65f, 31.93f, 102.56f, 32.03f, 102.25f);
        p.cubicTo(32.13f, 101.94f, 32.21f, 101.98f, 32.36f, 101.96f);
        p.lineTo(96.28f, 96.80f);
        p.cubicTo(99.27f, 96.54f, 101.86f, 94.64f, 103.00f, 91.86f);
        p.lineTo(127.62f, 32.25f);
        p.cubicTo(127.70f, 32.08f, 127.73f, 32.00f, 127.97f, 32.00f);
        p.cubicTo(128.21f, 32.00f, 128.24f, 32.08f, 128.32f, 32.25f);
        p.lineTo(153.00f, 91.86f);
        p.cubicTo(154.15f, 94.64f, 156.75f, 96.54f, 159.75f, 96.78f);
        p.lineTo(223.67f, 101.94f);
        p.cubicTo(223.82f, 101.94f, 223.91f, 101.94f, 224.00f, 102.23f);
        p.cubicTo(224.09f, 102.52f, 224.00f, 102.63f, 223.84f, 102.73f);
        p.close();
        return p;
    }

    private Path ic_film() {
        Path p = new Path();
        p.moveTo(216.00f, 40.00f);
        p.lineTo(40.00f, 40.00f);
        p.cubicTo(31.16f, 40.00f, 24.00f, 47.16f, 24.00f, 56.00f);
        p.lineTo(24.00f, 200.00f);
        p.cubicTo(24.00f, 208.84f, 31.16f, 216.00f, 40.00f, 216.00f);
        p.lineTo(216.00f, 216.00f);
        p.cubicTo(224.84f, 216.00f, 232.00f, 208.84f, 232.00f, 200.00f);
        p.lineTo(232.00f, 56.00f);
        p.cubicTo(232.00f, 47.16f, 224.84f, 40.00f, 216.00f, 40.00f);
        p.close();
        p.moveTo(40.00f, 88.00f);
        p.lineTo(120.00f, 88.00f);
        p.lineTo(120.00f, 168.00f);
        p.lineTo(40.00f, 168.00f);
        p.close();
        p.moveTo(136.00f, 72.00f);
        p.lineTo(136.00f, 56.00f);
        p.lineTo(168.00f, 56.00f);
        p.lineTo(168.00f, 72.00f);
        p.close();
        p.moveTo(120.00f, 72.00f);
        p.lineTo(88.00f, 72.00f);
        p.lineTo(88.00f, 56.00f);
        p.lineTo(120.00f, 56.00f);
        p.close();
        p.moveTo(120.00f, 184.00f);
        p.lineTo(120.00f, 200.00f);
        p.lineTo(88.00f, 200.00f);
        p.lineTo(88.00f, 184.00f);
        p.close();
        p.moveTo(136.00f, 184.00f);
        p.lineTo(168.00f, 184.00f);
        p.lineTo(168.00f, 200.00f);
        p.lineTo(136.00f, 200.00f);
        p.close();
        p.moveTo(136.00f, 168.00f);
        p.lineTo(136.00f, 88.00f);
        p.lineTo(216.00f, 88.00f);
        p.lineTo(216.00f, 168.00f);
        p.close();
        p.moveTo(216.00f, 72.00f);
        p.lineTo(184.00f, 72.00f);
        p.lineTo(184.00f, 56.00f);
        p.lineTo(216.00f, 56.00f);
        p.close();
        p.moveTo(72.00f, 56.00f);
        p.lineTo(72.00f, 72.00f);
        p.lineTo(40.00f, 72.00f);
        p.lineTo(40.00f, 56.00f);
        p.close();
        p.moveTo(40.00f, 184.00f);
        p.lineTo(72.00f, 184.00f);
        p.lineTo(72.00f, 200.00f);
        p.lineTo(40.00f, 200.00f);
        p.close();
        p.moveTo(216.00f, 200.00f);
        p.lineTo(184.00f, 200.00f);
        p.lineTo(184.00f, 184.00f);
        p.lineTo(216.00f, 184.00f);
        p.lineTo(216.00f, 200.00f);
        p.close();
        return p;
    }

    private Path ic_journal() {
        Path p = new Path();
        p.moveTo(88.00f, 112.00f);
        p.cubicTo(88.00f, 107.58f, 91.58f, 104.00f, 96.00f, 104.00f);
        p.lineTo(176.00f, 104.00f);
        p.cubicTo(180.42f, 104.00f, 184.00f, 107.58f, 184.00f, 112.00f);
        p.cubicTo(184.00f, 116.42f, 180.42f, 120.00f, 176.00f, 120.00f);
        p.lineTo(96.00f, 120.00f);
        p.cubicTo(91.58f, 120.00f, 88.00f, 116.42f, 88.00f, 112.00f);
        p.close();
        p.moveTo(96.00f, 152.00f);
        p.lineTo(176.00f, 152.00f);
        p.cubicTo(180.42f, 152.00f, 184.00f, 148.42f, 184.00f, 144.00f);
        p.cubicTo(184.00f, 139.58f, 180.42f, 136.00f, 176.00f, 136.00f);
        p.lineTo(96.00f, 136.00f);
        p.cubicTo(91.58f, 136.00f, 88.00f, 139.58f, 88.00f, 144.00f);
        p.cubicTo(88.00f, 148.42f, 91.58f, 152.00f, 96.00f, 152.00f);
        p.close();
        p.moveTo(232.00f, 64.00f);
        p.lineTo(232.00f, 184.00f);
        p.cubicTo(232.00f, 197.25f, 221.25f, 208.00f, 208.00f, 208.00f);
        p.lineTo(32.00f, 208.00f);
        p.cubicTo(18.79f, 208.00f, 8.06f, 197.32f, 8.00f, 184.11f);
        p.lineTo(8.00f, 88.00f);
        p.cubicTo(8.00f, 83.58f, 11.58f, 80.00f, 16.00f, 80.00f);
        p.cubicTo(20.42f, 80.00f, 24.00f, 83.58f, 24.00f, 88.00f);
        p.lineTo(24.00f, 184.00f);
        p.cubicTo(24.00f, 188.42f, 27.58f, 192.00f, 32.00f, 192.00f);
        p.cubicTo(36.42f, 192.00f, 40.00f, 188.42f, 40.00f, 184.00f);
        p.lineTo(40.00f, 64.00f);
        p.cubicTo(40.00f, 55.16f, 47.16f, 48.00f, 56.00f, 48.00f);
        p.lineTo(216.00f, 48.00f);
        p.cubicTo(224.84f, 48.00f, 232.00f, 55.16f, 232.00f, 64.00f);
        p.close();
        p.moveTo(216.00f, 64.00f);
        p.lineTo(56.00f, 64.00f);
        p.lineTo(56.00f, 184.00f);
        p.cubicTo(56.00f, 186.73f, 55.54f, 189.43f, 54.63f, 192.00f);
        p.lineTo(208.00f, 192.00f);
        p.cubicTo(212.42f, 192.00f, 216.00f, 188.42f, 216.00f, 184.00f);
        p.close();
        return p;
    }

    private Path ic_marque() {
        Path p = new Path();
        p.moveTo(184.00f, 32.00f);
        p.lineTo(72.00f, 32.00f);
        p.cubicTo(63.16f, 32.00f, 56.00f, 39.16f, 56.00f, 48.00f);
        p.lineTo(56.00f, 224.00f);
        p.cubicTo(56.00f, 226.91f, 57.58f, 229.59f, 60.12f, 230.99f);
        p.cubicTo(62.67f, 232.40f, 65.77f, 232.32f, 68.24f, 230.78f);
        p.lineTo(128.00f, 193.43f);
        p.lineTo(187.77f, 230.78f);
        p.cubicTo(190.24f, 232.32f, 193.34f, 232.39f, 195.88f, 230.99f);
        p.cubicTo(198.42f, 229.58f, 200.00f, 226.90f, 200.00f, 224.00f);
        p.lineTo(200.00f, 48.00f);
        p.cubicTo(200.00f, 39.16f, 192.84f, 32.00f, 184.00f, 32.00f);
        p.close();
        p.moveTo(184.00f, 209.57f);
        p.lineTo(132.23f, 177.22f);
        p.cubicTo(129.64f, 175.60f, 126.34f, 175.60f, 123.75f, 177.22f);
        p.lineTo(72.00f, 209.57f);
        p.lineTo(72.00f, 48.00f);
        p.lineTo(184.00f, 48.00f);
        p.close();
        return p;
    }

    private Path ic_globe() {
        Path p = new Path();
        p.moveTo(128.00f, 24.00f);
        p.lineTo(128.00f, 24.00f);
        p.cubicTo(70.56f, 24.00f, 24.00f, 70.56f, 24.00f, 128.00f);
        p.cubicTo(24.00f, 185.44f, 70.56f, 232.00f, 128.00f, 232.00f);
        p.cubicTo(185.44f, 232.00f, 232.00f, 185.44f, 232.00f, 128.00f);
        p.cubicTo(231.93f, 70.59f, 185.41f, 24.07f, 128.00f, 24.00f);
        p.close();
        p.moveTo(216.00f, 128.00f);
        p.cubicTo(216.01f, 136.12f, 214.89f, 144.19f, 212.67f, 152.00f);
        p.lineTo(174.16f, 152.00f);
        p.cubicTo(176.61f, 136.09f, 176.61f, 119.91f, 174.16f, 104.00f);
        p.lineTo(212.67f, 104.00f);
        p.cubicTo(214.89f, 111.81f, 216.01f, 119.88f, 216.00f, 128.00f);
        p.close();
        p.moveTo(102.00f, 168.00f);
        p.lineTo(154.00f, 168.00f);
        p.cubicTo(148.88f, 184.79f, 139.98f, 200.18f, 128.00f, 213.00f);
        p.cubicTo(116.02f, 200.17f, 107.13f, 184.78f, 102.00f, 168.00f);
        p.close();
        p.moveTo(98.10f, 152.00f);
        p.cubicTo(95.35f, 136.12f, 95.35f, 119.88f, 98.10f, 104.00f);
        p.lineTo(157.98f, 104.00f);
        p.cubicTo(160.73f, 119.88f, 160.73f, 136.12f, 157.98f, 152.00f);
        p.close();
        p.moveTo(40.00f, 128.00f);
        p.cubicTo(39.99f, 119.88f, 41.11f, 111.81f, 43.33f, 104.00f);
        p.lineTo(81.84f, 104.00f);
        p.cubicTo(79.39f, 119.91f, 79.39f, 136.09f, 81.84f, 152.00f);
        p.lineTo(43.33f, 152.00f);
        p.cubicTo(41.11f, 144.19f, 39.99f, 136.12f, 40.00f, 128.00f);
        p.close();
        p.moveTo(154.00f, 88.00f);
        p.lineTo(102.00f, 88.00f);
        p.cubicTo(107.12f, 71.21f, 116.02f, 55.82f, 128.00f, 43.00f);
        p.cubicTo(139.98f, 55.83f, 148.87f, 71.22f, 154.00f, 88.00f);
        p.close();
        p.moveTo(206.33f, 88.00f);
        p.lineTo(170.71f, 88.00f);
        p.cubicTo(166.22f, 71.53f, 158.65f, 56.06f, 148.41f, 42.40f);
        p.cubicTo(173.46f, 48.42f, 194.63f, 65.07f, 206.37f, 88.00f);
        p.close();
        p.moveTo(107.59f, 42.40f);
        p.cubicTo(97.35f, 56.06f, 89.78f, 71.53f, 85.29f, 88.00f);
        p.lineTo(49.63f, 88.00f);
        p.cubicTo(61.37f, 65.07f, 82.54f, 48.42f, 107.59f, 42.40f);
        p.close();
        p.moveTo(49.63f, 168.00f);
        p.lineTo(85.29f, 168.00f);
        p.cubicTo(89.78f, 184.47f, 97.35f, 199.94f, 107.59f, 213.60f);
        p.cubicTo(82.54f, 207.58f, 61.37f, 190.93f, 49.63f, 168.00f);
        p.close();
        p.moveTo(148.41f, 213.60f);
        p.cubicTo(158.65f, 199.94f, 166.22f, 184.47f, 170.71f, 168.00f);
        p.lineTo(206.37f, 168.00f);
        p.cubicTo(194.63f, 190.93f, 173.46f, 207.58f, 148.41f, 213.60f);
        p.close();
        return p;
    }

    private Path ic_dossier() {
        Path p = new Path();
        p.moveTo(216.00f, 72.00f);
        p.lineTo(131.31f, 72.00f);
        p.lineTo(104.00f, 44.69f);
        p.cubicTo(101.01f, 41.68f, 96.94f, 39.99f, 92.69f, 40.00f);
        p.lineTo(40.00f, 40.00f);
        p.cubicTo(31.16f, 40.00f, 24.00f, 47.16f, 24.00f, 56.00f);
        p.lineTo(24.00f, 200.62f);
        p.cubicTo(24.01f, 209.11f, 30.89f, 215.99f, 39.38f, 216.00f);
        p.lineTo(216.89f, 216.00f);
        p.cubicTo(225.23f, 215.99f, 231.99f, 209.23f, 232.00f, 200.89f);
        p.lineTo(232.00f, 88.00f);
        p.cubicTo(232.00f, 79.16f, 224.84f, 72.00f, 216.00f, 72.00f);
        p.close();
        p.moveTo(40.00f, 56.00f);
        p.lineTo(92.69f, 56.00f);
        p.lineTo(108.69f, 72.00f);
        p.lineTo(40.00f, 72.00f);
        p.close();
        p.moveTo(216.00f, 200.00f);
        p.lineTo(40.00f, 200.00f);
        p.lineTo(40.00f, 88.00f);
        p.lineTo(216.00f, 88.00f);
        p.close();
        return p;
    }

    private Path ic_bulle() {
        Path p = new Path();
        p.moveTo(128.00f, 24.00f);
        p.cubicTo(91.48f, 23.99f, 57.63f, 43.14f, 38.82f, 74.45f);
        p.cubicTo(20.02f, 105.76f, 19.01f, 144.64f, 36.18f, 176.88f);
        p.lineTo(24.83f, 210.93f);
        p.cubicTo(22.91f, 216.68f, 24.41f, 223.02f, 28.69f, 227.31f);
        p.cubicTo(32.98f, 231.59f, 39.32f, 233.09f, 45.07f, 231.17f);
        p.lineTo(79.12f, 219.82f);
        p.cubicTo(117.33f, 240.14f, 164.12f, 234.68f, 196.63f, 206.11f);
        p.cubicTo(229.13f, 177.53f, 240.54f, 131.82f, 225.28f, 91.33f);
        p.cubicTo(210.02f, 50.83f, 171.27f, 24.02f, 128.00f, 24.00f);
        p.close();
        p.moveTo(128.00f, 216.00f);
        p.cubicTo(112.53f, 216.01f, 97.33f, 211.94f, 83.94f, 204.19f);
        p.cubicTo(81.96f, 203.04f, 79.58f, 202.80f, 77.40f, 203.52f);
        p.lineTo(40.00f, 216.00f);
        p.lineTo(52.47f, 178.60f);
        p.cubicTo(53.20f, 176.43f, 52.96f, 174.04f, 51.81f, 172.06f);
        p.cubicTo(31.87f, 137.58f, 37.57f, 94.00f, 65.72f, 65.81f);
        p.cubicTo(93.87f, 37.63f, 137.44f, 31.87f, 171.95f, 51.77f);
        p.cubicTo(206.46f, 71.67f, 223.29f, 112.27f, 212.99f, 150.75f);
        p.cubicTo(202.70f, 189.23f, 167.83f, 215.99f, 128.00f, 216.00f);
        p.close();
        return p;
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

    /** Le raccourci demande le voile : il doit être là avant que Feeder ne s'affiche. */
    static void voileMaintenant(android.content.Context ctx) {
        FeederService f = live;
        if (f == null) return;
        if (!ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("voile_on", true)) return;
        f.handler.post(f::poserVoile);
    }

    /** Un écran noir avec l'icône de Feeder, le temps que les caches se mettent en place. */
    private void poserVoile() {
        voileAt = SystemClock.uptimeMillis();
        etatStable = null;
        passesStables = 0;
        if (voile != null) { voile.setAlpha(1f); return; }
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            android.widget.FrameLayout f = new android.widget.FrameLayout(this);
            f.setBackgroundColor(couleur(prefs, "voile_col", "#000000"));
            try {
                String pkg = prefs.getString("pkg", DEFAULT_PKG);
                android.graphics.drawable.Drawable ic =
                        getPackageManager().getApplicationIcon(pkg);
                android.widget.ImageView iv = new android.widget.ImageView(this);
                iv.setImageDrawable(ic);
                int t = dp(prefs.getInt("voile_icone", 84));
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
            log("Voile posé");
            // filet de sécurité : il ne doit jamais rester collé
            handler.postDelayed(() -> {
                if (voile != null) { log("Voile levé au temps maximum"); retirerVoile(150); }
            }, prefs.getInt("voile_max", 1800));
        } catch (Exception e) {
            voile = null;
        }
    }

    /** Le voile se lève quand les caches sont posés et ne bougent plus. */
    private void peutLeverVoile(String etat, boolean tiroir) {
        if (voile == null) return;
        // pendant que la macro ouvre le menu, le voile cache la manœuvre
        if (cible != null || tiroir) { etatStable = null; passesStables = 0; return; }
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (SystemClock.uptimeMillis() - voileAt < prefs.getInt("voile_min", 350)) return;
        if (etat.equals(etatStable)) passesStables++;
        else { etatStable = etat; passesStables = 1; }
        if (passesStables >= 2) {
            log("Voile levé, caches en place");
            retirerVoile(prefs.getInt("voile_fondu", 180));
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

    /**
     * Pendant que le menu est ouvert, on relève les noms des étiquettes tels que Feeder
     * les écrit. Plus besoin de les retaper, donc plus de faute d'accent ou de casse.
     */
    private void noterEtiquettes(SharedPreferences prefs, List<Node> all) {
        java.util.LinkedHashSet<String> vues = new java.util.LinkedHashSet<>();
        for (String s : prefs.getString("etiquettes", "").split("\n")) {
            if (!s.trim().isEmpty()) vues.add(s.trim());
        }
        int avant = vues.size();
        for (Node n : all) {
            if (n.brut == null || n.brut.isEmpty() || n.brut.length() > 40) continue;
            if (contientUn(n.label, TIROIR_OUVERT)) continue;
            if (contientUn(n.label, TIROIR)) continue;
            if (n.r.left > screenW * 0.45f) continue;        // le menu occupe la gauche
            if (n.r.width() < dp(60)) continue;
            if (n.brut.matches("\\d+")) continue;             // les compteurs ne sont pas des noms
            vues.add(n.brut);
        }
        if (vues.size() == avant) return;
        StringBuilder b = new StringBuilder();
        for (String v : vues) b.append(v).append('\n');
        prefs.edit().putString("etiquettes", b.toString().trim()).apply();
        log("Étiquettes relevées : " + vues.size());
    }

    /** Le titre de la barre du haut dit quelle liste est ouverte. */
    private void titreCourant(List<Node> all) {
        for (Node n : all) {
            if (n.brut == null || n.brut.isEmpty() || n.brut.length() > 40) continue;
            if (n.r.centerY() > screenH * 0.12f) continue;
            if (n.r.left > screenW * 0.5f) continue;
            if (n.r.width() < dp(30)) continue;
            if (!n.brut.equals(listeCourante)) {
                boolean premier = listeCourante.isEmpty();
                listeCourante = n.brut;
                View v = masks.get("bbar");
                if (v != null) v.invalidate();
                SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                if (!premier && voile == null && prefs.getBoolean("voile_tab", true)
                        && prefs.getBoolean("voile_on", true)) {
                    poserVoile();
                }
            }
            return;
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

    private String brut(AccessibilityNodeInfo n) {
        CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
        return t == null ? "" : t.toString().trim();
    }

    private static class Node {
        AccessibilityNodeInfo node;
        String label;     // en minuscules, pour comparer
        String brut;      // tel qu'affiché, pour le réutiliser dans un lien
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
                item.brut = brut(n);
                item.label = item.brut.toLowerCase(Locale.ROOT).trim();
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

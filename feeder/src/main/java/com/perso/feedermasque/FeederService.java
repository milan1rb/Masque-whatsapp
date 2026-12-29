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
    private final java.util.HashMap<String, String> poses = new java.util.HashMap<>();
    private int screenW, screenH;
    private long lastScan = 0;
    private String dernierEtat = "";

    // --- ouverture d'une étiquette ---
    private String cible = null;        // étiquette demandée par le raccourci
    private long cibleAt = 0;           // quand elle a été demandée
    private int essais = 0;
    private int cliques = 0;               // appuis déjà donnés sur la ligne visée
    private long dernierGeste = 0;
    private String vuDevant = "";
    private long sortiA = 0;          // quand une autre application est passée devant          // dernière application vue, pour le journal
    private String listeCourante = "";     // le titre affiché en haut, donc la liste ouverte
    private int caseActive = -1;           // la dernière case touchée, en secours

    private boolean dedans = false;        // Feeder est-il devant ?
    private View voile = null;             // l'écran qui cache l'ouverture du menu
    private long voileSerie = 0;           // numéro de la pose en cours
    private String voileNom = "";          // la liste visée, pour son icône
    private long entreA = 0;               // quand il est passé devant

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
    public void onInterrupt() {
        abandonner("service interrompu");
    }

    private final android.content.BroadcastReceiver ecran = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, android.content.Intent i) {
            abandonner("écran éteint");
            retirerVoile();
            clearMasks();
            dedans = false;
        }
    };

    @Override
    public boolean onUnbind(android.content.Intent i) {
        running = false;
        live = null;
        try { unregisterReceiver(ecran); } catch (Exception ignored) { }
        abandonner("service arrêté");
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

        // Comme WaMasque : c'est la fenêtre active qui fait foi.
        boolean ici = pkg.equals(devant);
        if (!ici) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            ici = r != null && pkg.equals(String.valueOf(r.getPackageName()));
        }
        // Juste après qu'une autre application est passée devant, la fenêtre active répond
        // encore Feeder pendant un instant : on laisse ce sursis s'écouler.
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && !pkg.equals(devant) && !devant.equals("null")
                && !devant.equals(getPackageName())
                && !devant.contains("inputmethod") && !devant.contains("systemui")) {
            sortiA = SystemClock.uptimeMillis();
        }
        if (ici && SystemClock.uptimeMillis() - sortiA < 500) ici = false;

        if (!ici) {
            if (dedans) abandonner("Feeder n'est plus devant");
            dedans = false;
            clearMasks();
            return;
        }

        if (!dedans) {
            dedans = true;
            entreA = SystemClock.uptimeMillis();
            String premiere = prefs.getString("case1", "").trim();
            if (prefs.getBoolean("ouvrir_case1", true) && !premiere.isEmpty()
                    && !premiere.equalsIgnoreCase(listeCourante)) {
                caseActive = 0;
                listeCourante = premiere;
                poserVoile(premiere);
                demander(this, premiere);
                log("Ouverture : première case « " + premiere + " »");
            }
        }

        long now = SystemClock.uptimeMillis();
        if (now - lastScan < 220) return;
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
        // Pendant un changement de liste, nos caches gênent : un appui simulé sur le ☰ ou
        // sur une ligne du menu était absorbé par nos propres fenêtres. Le voile couvre
        // l'écran de toute façon, donc on les retire le temps de la manœuvre.
        if (cible != null) { clearMasks(); return; }
        if (releve(prefs, all)) return;
        boolean tiroir = tiroirOuvert(all);
        if (tiroir) {
            noterEtiquettes(prefs, all);
        } else {
            titreCourant(all);
            // la manœuvre est finie : le menu est refermé et plus rien n'est en attente
            if (voile != null && cible == null) retirerVoile();
        }
        java.util.LinkedHashMap<String, Cache> voulus = new java.util.LinkedHashMap<>();

        if (!tiroir && prefs.getBoolean("barre_on", true)) {
            int h = dp(prefs.getInt("bbar_h", 56));
            int nav = navPx(prefs);
            Rect r = new Rect(0, screenH - h - nav, screenW, screenH - nav);
            voulus.put("bbar", new Cache(r, couleur(prefs, "bbar_col", "#000000"), true));
            if (nav > 0) {
                voulus.put("bbarnav", new Cache(
                        new Rect(0, screenH - nav, screenW, screenH),
                        couleur(prefs, "bbar_col", "#000000"), false));
            }
        }
        if (!tiroir && prefs.getBoolean("fab_on", true)) {
            int hb = prefs.getBoolean("barre_on", true) ? dp(prefs.getInt("bbar_h", 56)) : 0;
            int bas = screenH - navPx(prefs) - hb + dp(prefs.getInt("fab_chevauche", 0));
            int haut = bas - dp(prefs.getInt("fab_h", 46));
            int droite = screenW - dp(prefs.getInt("fab_droite", 0));
            int gauche = droite - dp(prefs.getInt("fab_l", 110));
            voulus.put("fab", new Cache(new Rect(Math.max(0, gauche), Math.max(0, haut),
                    droite, bas), couleur(prefs, "fab_col", "#000000"), true));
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
            poses.remove(e.getKey());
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
            // Reposer une fenêtre identique à chaque passage coûtait cher et saccadait
            // l'ouverture : on ne la touche que si sa place ou sa couleur a bougé.
            String signature = c.r.flattenToString() + "|" + c.col + "|" + c.bloque;
            if (signature.equals(poses.get(e.getKey())) && masks.containsKey(e.getKey())) {
                if (e.getKey().equals("bbar")) masks.get(e.getKey()).invalidate();
                continue;
            }
            poses.put(e.getKey(), signature);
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
        int l = dp(prefs.getInt("bord_l", 36));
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
        if (prefs.getBoolean("vide_plein", true)) {
            // rien à lire : toute la page devient un cache, donc plus aucun glissement
            // ne peut ouvrir le menu depuis le milieu de l'écran
            zone.top = dp(prefs.getInt("barre_h", 76));
            int hb = prefs.getBoolean("barre_on", true) ? dp(prefs.getInt("bbar_h", 56)) : 0;
            zone.bottom = screenH - navPx(prefs) - hb;
        }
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
        // déjà sur cette liste : on ne refait pas le trajet pour rien
        if (i == caseActive) return;
        log("Barre : case " + (i + 1) + " touchée, « " + voulue + " »");
        // la pastille suit l'appui sans attendre que le titre du haut change
        listeCourante = voulue;
        caseActive = i;
        View bv = masks.get("bbar");
        if (bv != null) bv.invalidate();
        poserVoile(voulue);
        demander(this, voulue);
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
            c.drawColor(couleur(prefs, "bbar_col", "#000000"));
            float w = getWidth() / (float) actifs.size();
            int taille = prefs.getInt("bbar_icone", 25);
            for (int i = 0; i < actifs.size(); i++) {
                Rect cell = new Rect((int) (i * w), 0, (int) ((i + 1) * w), getHeight());
                boolean ici = i == caseActive
                        || (caseActive < 0 && actifs.get(i).equalsIgnoreCase(listeCourante));
                if (ici) {
                    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                    p.setColor(couleur(prefs, "bbar_sel", "#33FFFFFF"));
                    float mx = cell.width() * 0.16f, my = dp(7);
                    RectF pil = new RectF(cell.left + mx, cell.top + my,
                            cell.right - mx, cell.bottom - my);
                    float r = pil.height() / 2f;
                    c.drawRoundRect(pil, r, r, p);
                }
                iconColor = ici ? couleur(prefs, "bbar_actif", "#FFFFFF")
                        : couleur(prefs, "bbar_inactif", "#9BA1AC");
                String libre = textes.get(i);
                if (!libre.isEmpty()) dessineTexte(c, cell, libre, taille);
                else fillIcon(c, cell, Icones.get(icones.get(i)), taille);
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

    private void clearMasks() {
        if (masks.isEmpty()) return;
        for (View v : masks.values()) {
            try { wm.removeView(v); } catch (Exception ignored) { }
        }
        masks.clear();
        poses.clear();
        dernierEtat = "";
    }

    // ---------- 2. l'ouverture d'une étiquette ----------

    /**
     * L'écran qui cache l'ouverture du menu.
     *
     * Une seule minuterie le retire, sans condition et sans prolongation : c'est ce qui
     * garantit qu'il ne peut pas rester collé. Si la macro dépasse ce délai, on verra la
     * fin de la manœuvre — c'est préférable à un écran bloqué.
     */
    private void poserVoile(String nom) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean("voile_on", true)) return;
        retirerVoile();
        voileNom = nom == null ? "" : nom;
        try {
            android.widget.FrameLayout f = new android.widget.FrameLayout(this);
            f.setBackgroundColor(couleur(prefs, "voile_col", "#000000"));
            int t = dp(prefs.getInt("voile_icone", 84));
            android.widget.FrameLayout.LayoutParams ip =
                    new android.widget.FrameLayout.LayoutParams(t, t);
            ip.gravity = Gravity.CENTER;
            f.addView(vueIcone(prefs), ip);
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
            final long serie = ++voileSerie;
            handler.postDelayed(() -> { if (voileSerie == serie) retirerVoile(); },
                    Math.max(400, prefs.getInt("voile_max", 3500)));
            log("Voile posé");
        } catch (Exception e) {
            voile = null;
        }
    }

    /** Le retrait, sans aucune condition. */
    private void retirerVoile() {
        voileSerie++;
        View v = voile;
        voile = null;
        voileNom = "";
        if (v == null) return;
        try { wm.removeView(v); } catch (Exception ignored) { }
        log("Voile retiré");
    }

    /** L'icône de la case visée, ou celle de l'application. */
    private View vueIcone(SharedPreferences prefs) {
        int rang = -1;
        if (!voileNom.isEmpty()) {
            for (int i = 0; i < 5; i++) {
                if (prefs.getString("case" + (i + 1), "").trim()
                        .equalsIgnoreCase(voileNom)) { rang = i; break; }
            }
        }
        if (rang < 0) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            try {
                iv.setImageDrawable(getPackageManager()
                        .getApplicationIcon(prefs.getString("pkg", DEFAULT_PKG)));
            } catch (Exception ignored) { }
            return iv;
        }
        final String emoji = prefs.getString("emoji" + (rang + 1), "").trim();
        final int index = prefs.getInt("icone" + (rang + 1), rang);
        final int col = couleur(prefs, "voile_icone_col", "#FFFFFF");
        return new View(this) {
            @Override
            protected void onDraw(Canvas c) {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(col);
                if (!emoji.isEmpty()) {
                    p.setTextAlign(Paint.Align.CENTER);
                    p.setTextSize(getHeight() * 0.8f);
                    Paint.FontMetrics fm = p.getFontMetrics();
                    c.drawText(emoji, getWidth() / 2f,
                            getHeight() / 2f - (fm.ascent + fm.descent) / 2f, p);
                    return;
                }
                float s = Math.min(getWidth(), getHeight()) / 256f;
                Matrix m = new Matrix();
                m.setScale(s, s);
                Path pa = Icones.get(index);
                pa.transform(m);
                c.drawPath(pa, p);
            }
        };
    }

    /** Tout arrêter : la macro en cours est oubliée. */
    private void abandonner(String pourquoi) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (prefs.getLong("cible_at", 0) != 0 || cible != null) {
            prefs.edit().remove("cible").remove("cible_at").apply();
            cible = null;
            essais = 0;
            log("Macro annulée : " + pourquoi);
        }
        retirerVoile();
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
        if (!voulue.equals(cible)) { cible = voulue; essais = 0; cliques = 0; }

        long now = SystemClock.uptimeMillis();
        if (now - dernierGeste < prefs.getInt("etq_pause", 450)) return;

        String cherche = voulue.toLowerCase(Locale.ROOT).trim();
        if (!tiroirOuvert(all)) {
            // le menu s'est refermé après notre appui : c'est la preuve que la ligne a pris
            if (cliques > 0) { fini(prefs, "Étiquette « " + voulue + " » ouverte"); return; }
            if (++essais > prefs.getInt("etq_essais", 10)) {
                fini(prefs, "Abandon : le menu de Feeder ne s'ouvre pas");
                return;
            }
            dernierGeste = now;
            ouvrirTiroir(all);
            return;
        }
        // D'abord le nom exact, puis un nom qui commence pareil : selon la largeur du
        // menu, Feeder tronque parfois le libellé avec des points de suspension.
        Node trouve = chercheLigne(all, cherche, true);
        if (trouve == null && essais >= 2) trouve = chercheLigne(all, cherche, false);
        if (trouve != null) {
            dernierGeste = now;
            // on retient sa hauteur : si le nom venait à manquer, on saura où appuyer
            prefs.edit().putInt("posY_" + cherche.hashCode(), trouve.r.centerY()).apply();
            // Le nœud n'est pas toujours cliquable en Compose : si l'action échoue, on
            // appuie à sa place avec le doigt. Et on ne déclare rien tant que le menu
            // ne s'est pas refermé — c'est ce qui laissait le menu ouvert sous le voile.
            boolean pris = click(trouve.node);
            if (!pris) tap(Math.max(dp(60), trouve.r.centerX()), trouve.r.centerY());
            cliques++;
            log("Ligne « " + voulue + " » : " + (pris ? "action" : "appui") + " n°" + cliques);
            if (cliques >= 3) fini(prefs, "Abandon : la ligne ne réagit pas");
            return;
        }

        // Le nom reste introuvable : on retombe sur la place qu'occupait cette ligne
        // la dernière fois qu'elle a servi.
        int memoire = prefs.getInt("posY_" + cherche.hashCode(), -1);
        if (memoire > 0 && essais >= prefs.getInt("etq_essais", 10) - 2) {
            dernierGeste = now;
            tap(screenW * 0.35f, memoire);
            fini(prefs, "Étiquette « " + voulue + " » : appui sur sa place mémorisée");
            return;
        }

        if (++essais > prefs.getInt("etq_essais", 10)) {
            fini(prefs, "Abandon : « " + voulue + " » absente du menu");
        }
    }

    /** La ligne du menu portant ce nom : exactement, ou seulement au début. */
    private Node chercheLigne(List<Node> all, String cherche, boolean exact) {
        Node secours = null;
        for (Node n : all) {
            if (n.label.isEmpty()) continue;
            if (n.r.width() < dp(40)) continue;             // le chevron seul ne compte pas
            if (n.r.centerY() < screenH * 0.06f) continue;  // jamais le titre de la barre
            if (n.r.left > screenW * 0.60f) continue;       // le menu occupe la gauche
            boolean va = exact ? n.label.equals(cherche)
                    : (n.label.startsWith(cherche)
                       || (cherche.startsWith(n.label) && n.label.length() >= 3));
            if (!va) continue;
            // une ligne réellement cliquable vaut mieux qu'un simple texte
            if (cliquable(n.node)) return n;
            if (secours == null) secours = n;
        }
        return secours;
    }

    private boolean cliquable(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 4 && cur != null; i++) {
            if (cur.isClickable()) return true;
            cur = cur.getParent();
        }
        return false;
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

    /** Le rang d'une case parmi celles qui sont remplies : les vides ne s'affichent pas. */
    private int rangActif(SharedPreferences prefs, int caseNo) {
        int rang = 0;
        for (int k = 0; k < 5; k++) {
            if (prefs.getString("case" + (k + 1), "").trim().isEmpty()) continue;
            if (k == caseNo) return rang;
            rang++;
        }
        return -1;
    }

    /** Le titre de la barre du haut dit quelle liste est ouverte. */
    private void titreCourant(List<Node> all) {
        for (Node n : all) {
            if (n.brut == null || n.brut.isEmpty() || n.brut.length() > 40) continue;
            if (n.r.centerY() > screenH * 0.12f) continue;
            if (n.r.left > screenW * 0.5f) continue;
            if (n.r.width() < dp(30)) continue;
            if (!n.brut.equals(listeCourante)) {
                listeCourante = n.brut;
                // le titre confirme la case allumée, il ne l'éteint jamais
                SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                for (int k = 0; k < 5; k++) {
                    String nom = prefs.getString("case" + (k + 1), "").trim();
                    if (!nom.isEmpty() && nom.equalsIgnoreCase(listeCourante)) {
                        int rang = rangActif(prefs, k);
                        if (rang >= 0) caseActive = rang;
                        break;
                    }
                }
                View v = masks.get("bbar");
                if (v != null) v.invalidate();
            }
            return;
        }
    }

    /**
     * Le menu est ouvert seulement si DEUX de ses entrées fixes sont visibles en même temps.
     * Avec une seule, le titre de la barre du haut suffisait à nous tromper : quand la liste
     * ouverte s'appelle « Tous les flux », le service croyait voir le menu et appuyait sur
     * Retour — ce qui fermait Feeder aussitôt.
     */
    private boolean tiroirOuvert(List<Node> all) {
        java.util.HashSet<String> vus = new java.util.HashSet<>();
        for (Node n : all) {
            if (n.label.isEmpty()) continue;
            for (String s : TIROIR_OUVERT) {
                if (n.label.contains(s)) vus.add(s.startsWith("tous") || s.startsWith("all")
                        ? "flux" : "sauvegardes");
            }
        }
        return vus.size() >= 2;
    }

    private void fini(SharedPreferences prefs, String message) {
        prefs.edit().remove("cible").remove("cible_at").apply();
        cible = null;
        essais = 0;
        cliques = 0;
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

    /** Renvoie vrai si l'action a été acceptée par un nœud, faux si on a dû appuyer. */
    private boolean click(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true;
            }
            cur = cur.getParent();
        }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return false;
        tap(r.centerX(), r.centerY());
        return false;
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
        if (n == null || depth > 26 || out.size() > 600) return;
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

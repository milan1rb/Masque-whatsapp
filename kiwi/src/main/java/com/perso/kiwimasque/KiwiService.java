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
    private ExtButton extBtn;         // le bouton d'extension, à côté du « + » du haut
    private int extMiss = 0;          // échecs de suite à trouver la barre d'adresse
    private boolean longDone = false;
    private final Runnable grabUrl = () -> { longDone = true; captureUrl(0); };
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

        // Mode apprentissage : on note chaque appui de l'utilisateur dans le navigateur,
        // pour pouvoir rejouer exactement la même suite plus tard.
        if (e.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            boolean mine = prefs.getString("pkg", DEFAULT_PKG)
                    .equals(String.valueOf(e.getPackageName()));
            if (mine && prefs.getInt("inspect_left", 0) > 0) {
                int left = prefs.getInt("inspect_left", 0) - 1;
                prefs.edit().putInt("inspect_left", left).apply();
                inspect(prefs, e.getSource());
            } else if (mine && prefs.getBoolean("rec_on", false)) {
                record(prefs, e.getSource());
            }
            return;
        }
        if (!prefs.getBoolean("on", true)) { hide(); hideExt(); return; }
        if (!prefs.getString("pkg", DEFAULT_PKG).equals(String.valueOf(e.getPackageName()))) {
            // une autre application est devant : on retire la fenêtre
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r == null || !prefs.getString("pkg", DEFAULT_PKG)
                    .equals(String.valueOf(r.getPackageName()))) {
                hide();
                hideExt();
            }
            return;
        }
        long asked = prefs.getLong("test_at", 0);
        if (asked > 0 && System.currentTimeMillis() - asked < 15000) {
            prefs.edit().remove("test_at").apply();
            log("Essai demandé depuis les réglages");
            handler.postDelayed(this::openExtension, 400);
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastScan < 200) return;        // on ne cherche pas à chaque frémissement
        lastScan = now;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { hide(); return; }
        Rect plus = findPlus(root);
        if (plus == null) hide();
        else show(plus);
        showExt(prefs, root);
    }

    /**
     * Décrit en détail l'élément touché : c'est ainsi qu'on apprend comment le bouton
     * de l'extension est reconnu, et donc comment le retrouver tout seul.
     */
    private void inspect(SharedPreferences prefs, AccessibilityNodeInfo n) {
        if (n == null) { say("Rien à décrire"); return; }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        String id = n.getViewIdResourceName();
        StringBuilder b = new StringBuilder();
        b.append("identifiant : ").append(id == null ? "(aucun)" : id);
        b.append("\ntexte : ").append(n.getText() == null ? "(aucun)" : n.getText());
        b.append("\ndescription : ")
         .append(n.getContentDescription() == null ? "(aucune)" : n.getContentDescription());
        b.append("\nclasse : ").append(n.getClassName());
        b.append("\nposition : ").append(r.centerX()).append(",").append(r.centerY());
        b.append(" taille ").append(r.width()).append("x").append(r.height());
        // la lignée des parents aide à reconnaître l'élément s'il n'a pas d'identifiant
        AccessibilityNodeInfo p = n.getParent();
        for (int i = 0; i < 3 && p != null; i++) {
            String pid = p.getViewIdResourceName();
            b.append("\nparent ").append(i + 1).append(" : ")
             .append(pid == null ? p.getClassName() : pid);
            p = p.getParent();
        }
        int done = 3 - prefs.getInt("inspect_left", 0);
        String before = prefs.getString("inspect_result", "");
        if (done <= 1) before = "";
        String text = before + (before.isEmpty() ? "" : "\n\n")
                + "━━ appui " + done + " ━━\n" + b;
        prefs.edit().putString("inspect_result", text).apply();
        // on garde aussi de quoi le retrouver seul
        if (id != null && !id.isEmpty()) {
            prefs.edit().putString("open_id", id).apply();
        }
        log("Élément décrit : " + (id == null ? n.getClassName() : id));
        toast("Élément décrit — regarde Kiwi Masque");
    }

    /** Ouvre l'extension en retrouvant l'élément par son identifiant, où qu'il soit. */
    private void byId(SharedPreferences prefs) {
        String id = prefs.getString("open_id", "").trim();
        if (id.isEmpty()) { say("Aucun élément retenu : utilise l'inspecteur"); return; }
        for (Node n : allNodes()) {
            if (n.id.equalsIgnoreCase(id) && click(n.node)) {
                log("Extension ouverte par son identifiant");
                return;
            }
        }
        say("L'élément « " + id.substring(id.indexOf('/') + 1) + " » n'est pas affiché ici");
    }

    /** Note un appui : son identifiant, son texte et sa position. */
    private void record(SharedPreferences prefs, AccessibilityNodeInfo src) {
        if (src == null) return;
        Rect r = new Rect();
        src.getBoundsInScreen(r);
        String id = src.getViewIdResourceName();
        id = id == null ? "" : id;
        String txt = label(src);
        String step = id + "\u00a4" + txt + "\u00a4" + r.centerX() + "\u00a4" + r.centerY();
        String all = prefs.getString("rec_steps", "");
        all = all.isEmpty() ? step : all + "\n" + step;
        prefs.edit().putString("rec_steps", all).apply();
        log("Appris : " + (txt.isEmpty() ? id : txt) + " en " + r.centerX() + "," + r.centerY());
    }

    /** Rejoue la suite d'appuis apprise. */
    private void replay(int index) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String all = prefs.getString("rec_steps", "");
        if (all.isEmpty()) { say("Rien n'a été appris"); return; }
        String[] steps = all.split("\n");
        if (index >= steps.length) { log("Rejeu terminé"); return; }
        String[] f = steps[index].split("\u00a4", -1);
        if (f.length < 4) { log("Rejeu : étape illisible"); return; }
        String id = f[0], txt = f[1];
        int x = 0, y = 0;
        try { x = Integer.parseInt(f[2]); y = Integer.parseInt(f[3]); } catch (Exception ignored) { }

        AccessibilityNodeInfo hit = null;
        for (Node n : allNodes()) {
            if (!id.isEmpty() && n.id.equalsIgnoreCase(id)) { hit = n.node; break; }
        }
        if (hit == null && !txt.isEmpty()) {
            for (Node n : allNodes()) {
                if (n.label.equals(txt)) { hit = n.node; break; }
            }
        }
        if (hit != null) {
            click(hit);
            log("Rejeu " + (index + 1) + " : " + (txt.isEmpty() ? id : txt));
        } else {
            tap(x, y);
            log("Rejeu " + (index + 1) + " : appui en " + x + "," + y);
        }
        final int next = index + 1;
        handler.postDelayed(() -> replay(next), prefs.getInt("rec_delay", 700));
    }

    /** Es-tu en train d'écrire ? Clavier ouvert, ou champ de saisie en haut qui a le curseur. */
    private boolean typing(AccessibilityNodeInfo root) {
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() == android.view.accessibility.AccessibilityWindowInfo
                        .TYPE_INPUT_METHOD) {
                    return true;
                }
            }
        } catch (Exception ignored) { }
        if (root == null) return false;
        for (Node n : nodes(root)) {
            if (n.r.centerY() > screenH * 0.25f) continue;
            if (n.node.isEditable() && n.node.isFocused()) return true;
        }
        return false;
    }

    /** La barre d'adresse : l'élément large de la rangée du haut. Sa longueur change selon la page. */
    /**
     * La barre d'adresse du navigateur. On la reconnaît d'abord à son identifiant interne
     * (url_bar, location_bar) : c'est le seul moyen sûr de ne pas confondre avec le champ
     * de recherche de la gestion des onglets ou un bandeau de page.
     */
    private Rect findOmnibox(AccessibilityNodeInfo root) {
        if (root == null) return null;
        int row = dp(getSharedPreferences(PREFS, MODE_PRIVATE).getInt("ext_y", 49));
        int tol = dp(24);
        boolean sawIds = false;
        Rect byId = null, byShape = null;
        for (Node n : nodes(root)) {
            if (!n.id.isEmpty()) sawIds = true;
            if (n.r.centerY() > screenH * 0.22f) continue;      // la rangée du haut

            // L'identifiant d'abord, sans contrainte de largeur : sur la page d'accueil
            // la barre occupe presque tout l'écran, et un filtre de largeur l'écartait.
            if (n.id.contains("url_bar") || n.id.contains("location_bar")
                    || n.id.contains("omnibox")) {
                // Sur une page web, Chromium fait glisser la barre du haut quand on
                // défile. Si elle n'est plus à sa rangée, le bouton n'a pas à rester
                // posé dans le vide : on ne la retient pas.
                if (Math.abs(n.r.centerY() - row) > dp(30)) continue;
                if (n.r.width() > screenW * 0.2f
                        && (byId == null || n.r.width() > byId.width())) {
                    byId = new Rect(n.r);
                }
                continue;
            }

            // Sans identifiant : on s'en remet à la forme, et là on reste exigeant
            if (Math.abs(n.r.centerY() - row) > tol) continue;
            if (n.r.width() < screenW * 0.25f || n.r.width() > screenW * 0.85f) continue;
            if (!n.node.isEditable() && !clickable(n.node)) continue;
            if (!n.node.isEditable() && n.label.isEmpty()) continue;
            if (byShape == null || n.r.width() > byShape.width()) byShape = new Rect(n.r);
        }
        if (byId != null) return byId;
        // Le navigateur donne des identifiants mais aucun ne correspond : cet écran
        // n'est pas une page avec barre d'adresse, le bouton n'a rien à y faire.
        return sawIds ? null : byShape;
    }

    /** Le bouton d'extension, posé sur la barre d'adresse. */
    private void showExt(SharedPreferences prefs, AccessibilityNodeInfo root) {
        if (!prefs.getBoolean("ext_on", true)) { hideExt(); return; }
        // pendant la saisie dans la barre d'adresse, le bouton doit s'effacer
        if (prefs.getBoolean("ext_hide_typing", true) && typing(root)) { hideExt(); return; }
        // pas de barre d'adresse à l'écran : gestion des onglets, vidéo en plein écran,
        // page déroulée… le bouton n'a rien à recouvrir, il ne s'affiche pas
        Rect bar = findOmnibox(root);
        if (bar == null) {
            // un écran de transition peut faire manquer la barre un instant :
            // on ne retire le bouton qu'après trois échecs de suite
            if (++extMiss >= 2) hideExt();
            return;
        }
        extMiss = 0;
        int bw = dp(prefs.getInt("ext_w", 60));            // le bouton lui-même
        int more = dp(prefs.getInt("ext_right", 200));       // la rallonge, vers la droite
        int bh = dp(prefs.getInt("ext_h", 41));
        int left = (int) (screenW * prefs.getInt("ext_left", 430) / 1000f);
        int cy = dp(prefs.getInt("ext_y", 49));
        if (more > 0 && prefs.getBoolean("ext_auto", true)) {
            // la rallonge ne sert que sur l'accueil, où la barre d'adresse est plus longue :
            // ailleurs elle se réduit à ce qui dépasse réellement du bouton, souvent rien.
            // Quelques points de plus : le bord arrondi déborde de ses limites.
            more = Math.max(0, Math.min(more, bar.right - (left + bw) + dp(8)));
        }
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    bw + more, bh, left, cy - bh / 2,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            if (extBtn == null) {
                extBtn = new ExtButton(this);
                extBtn.setOnTouchListener((v, ev) -> {
                    if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                        longDone = false;
                        handler.postDelayed(grabUrl, 600);      // appui long : mémoriser l'adresse
                    } else if (ev.getAction() == MotionEvent.ACTION_UP
                            || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                        handler.removeCallbacks(grabUrl);
                        if (!longDone && ev.getAction() == MotionEvent.ACTION_UP) openExtension();
                    }
                    return true;
                });
                wm.addView(extBtn, lp);
                log("Bouton posé en " + left + "," + cy + " (" + (bw + more) + "x" + bh + ")");
            } else {
                wm.updateViewLayout(extBtn, lp);
            }
        } catch (Exception e) {
            log("Bouton impossible : " + e);
        }
    }

    private void hideExt() {
        if (extBtn == null) return;
        try { wm.removeView(extBtn); } catch (Exception ignored) { }
        extBtn = null;
    }

    /** Le bouton : le fond de la barre du haut, un bord pour refermer l'adresse, et l'icône. */
    private class ExtButton extends View {
        ExtButton(android.content.Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            float w = getWidth(), h = getHeight();
            float bw = dp(prefs.getInt("ext_w", 60));     // la partie « bouton », sans la rallonge

            // 1. le fond de la barre du haut, sur toute la largeur, rallonge comprise
            android.graphics.Paint bg = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            bg.setColor(color(prefs.getString("ext_bg", "#1B1B1D"), 0xFF1B1B1D));
            c.drawRect(0, 0, w, h, bg);

            // 2. on referme la barre d'adresse à gauche
            if (prefs.getBoolean("ext_cap", true)) {
                android.graphics.Paint pill = new android.graphics.Paint(
                        android.graphics.Paint.ANTI_ALIAS_FLAG);
                pill.setColor(color(prefs.getString("ext_pill", "#2C2F38"), 0xFF2C2F38));
                float rad = dp(prefs.getInt("ext_cap_r", 10));
                c.drawRoundRect(-h, 0, dp(6), h, rad, rad, pill);
            }

            // 3. l'icône, au milieu du bouton : la rallonge ne la déplace pas
            android.graphics.Paint ink = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            ink.setColor(0xFFE4E6EB);
            ink.setStyle(android.graphics.Paint.Style.FILL);
            Path p = phos_puzzle();
            float s = h * 0.55f / 256f;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(s, s);
            m.postTranslate(bw / 2f - 128 * s, h / 2f - 128 * s);
            p.transform(m);
            c.drawPath(p, ink);
        }

        private int color(String hex, int fallback) {
            try { return android.graphics.Color.parseColor(hex.trim()); }
            catch (Exception e) { return fallback; }
        }
    }

    /** Ouvre l'adresse choisie : par un lien si c'est du http, sinon par la barre d'adresse. */
    private void openExtension() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.getString("rec_steps", "").isEmpty()) { replay(0); return; }
        String mode = prefs.getString("ext_mode", "url");
        if ("id".equals(mode)) { byId(prefs); return; }
        if ("menu".equals(mode)) { byMenu(0); return; }
        String url = prefs.getString("ext_url", "").trim();
        if (url.isEmpty()) {
            log("Extension : aucune adresse enregistrée");
            toast("Écris l'adresse dans Kiwi Masque");
            return;
        }
        if (url.startsWith("http")) {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.setPackage(prefs.getString("pkg", DEFAULT_PKG));
            i.putExtra(Browser.EXTRA_CREATE_NEW_TAB, prefs.getBoolean("ext_newtab", true));
            i.putExtra(Browser.EXTRA_APPLICATION_ID, getPackageName());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(i);
                log("Extension ouverte par lien : " + url);
                return;
            } catch (Exception ignored) {
                log("Extension : lien refusé");
            }
        }
        // kiwi-extension://, chrome-extension://… : Android ne transmet pas ces adresses
        // d'une application à l'autre. On passe donc par la barre, comme à la main.
        log("Extension : passage par la barre d'adresse");
        typeInOmnibox(url, 0);
    }

    /**
     * Écrit l'adresse dans la barre du navigateur, en trois temps : ouvrir la barre,
     * écrire, valider. Chaque temps est noté dans le Diagnostic.
     */
    private void typeInOmnibox(String url, int step) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { log("Adresse : écran illisible"); return; }

        if (step == 0) {                       // 1. ouvrir la barre, pour lui donner le curseur
            Rect bar = findOmnibox(root);
            if (bar == null) { log("Adresse : barre introuvable"); return; }
            boolean done = false;
            for (Node n : nodes(root)) {
                if (n.r.equals(bar)) { done = click(n.node); break; }
            }
            log(done ? "Adresse : barre ouverte" : "Adresse : la barre refuse l'appui");
            handler.postDelayed(() -> typeInOmnibox(url, 1), 500);
            return;
        }

        if (step == 1) {                       // 2. écrire
            for (Node n : nodes(root)) {
                if (!n.node.isEditable()) continue;
                android.os.Bundle b = new android.os.Bundle();
                b.putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, url);
                boolean ok = n.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                log(ok ? "Adresse écrite" : "Adresse : écriture refusée");
                handler.postDelayed(() -> typeInOmnibox(url, 2), 350);
                return;
            }
            log("Adresse : aucun champ de saisie trouvé");
            return;
        }

        for (Node n : nodes(root)) {           // 3. valider
            if (!n.node.isEditable()) continue;
            boolean ok = false;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                ok = n.node.performAction(AccessibilityNodeInfo.AccessibilityAction
                        .ACTION_IME_ENTER.getId());
            }
            log(ok ? "Adresse validée" : "Adresse : validation refusée par le navigateur");
            return;
        }
        log("Adresse : le champ a disparu avant la validation");
    }

    /**
     * Ouvre l'extension par le menu ⋮ du navigateur, comme à la main. C'est la seule
     * voie quand l'extension s'ouvre en fenêtre surgissante : elle n'a pas d'adresse.
     */
    private void byMenu(int step) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String name = prefs.getString("ext_name", "").trim().toLowerCase(Locale.ROOT);
        if (name.isEmpty()) {
            log("Extension : écris son nom dans les réglages");
            toast("Écris le nom de l'extension dans Kiwi Masque");
            return;
        }

        if (step == 0) {                      // 1. ouvrir le menu ⋮
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) { say("Écran illisible"); return; }
            // Le vrai bouton ⋮ porte l'identifiant menu_button. Se fier au libellé
            // faisait toucher autre chose, et c'est un autre menu qui s'ouvrait.
            StringBuilder top = new StringBuilder();
            for (Node n : nodes(root)) {
                if (n.r.centerY() > screenH * 0.22f) continue;
                if (n.id.contains("menu_button") && click(n.node)) {
                    log("Menu ⋮ ouvert (" + n.id + ")");
                    handler.postDelayed(() -> byMenu(1), prefs.getInt("menu_delay", 700));
                    return;
                }
                if (!n.id.isEmpty() && top.length() < 300) {
                    top.append('[').append(n.id.substring(n.id.indexOf('/') + 1)).append(']');
                }
            }
            log("Bouton ⋮ introuvable. Identifiants vus en haut : " + top);
            say("Bouton ⋮ introuvable — voir le Diagnostic");
            return;
        }

        // 2. chercher l'extension. Le menu est une fenêtre à part : on regarde partout.
        StringBuilder seen = new StringBuilder();
        if (step == 1) {
            // le menu met un instant à se remplir : on redonne une chance avant de chercher
            handler.postDelayed(() -> byMenu(2), 250);
            return;
        }
        AccessibilityNodeInfo list = null;
        for (Node n : allNodes()) {
            if (!n.label.isEmpty() && n.label.length() < 40) {
                if (n.label.contains(name) && click(n.node)) {
                    say("Extension ouverte : " + n.label);
                    return;
                }
                if (seen.length() < 400) seen.append('[').append(n.label).append(']');
            }
            if (n.node.isScrollable() && n.r.height() > screenH * 0.2f) list = n.node;
        }
        if (step < 4 && list != null
                && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            handler.postDelayed(() -> byMenu(step + 1), 350);
            return;
        }
        log("Menu : « " + name + " » absent. Vu : " + seen);
        say("« " + name + " » introuvable dans le menu — voir le Diagnostic");
    }

    /** Écrit dans le journal et affiche le message à l'écran. */
    private void say(String s) {
        log(s);
        toast(s);
    }

    /**
     * Appui long : retenir l'adresse de la page affichée. La barre montre une adresse
     * raccourcie, alors on la touche d'abord : une fois ouverte, elle contient l'adresse
     * entière.
     */
    private void captureUrl(int step) {
        if (step == 0) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            Rect bar = findOmnibox(root);
            if (bar == null) { say("Barre d'adresse introuvable"); return; }
            boolean done = false;
            for (Node n : nodes(root)) {
                if (n.r.equals(bar)) { done = click(n.node); break; }
            }
            if (!done) { say("La barre refuse l'appui"); return; }
            handler.postDelayed(() -> captureUrl(1), 550);
            return;
        }

        // la barre est ouverte : elle contient l'adresse entière, pas la version raccourcie
        String best = null;
        for (Node n : allNodes()) {
            if (n.node.getText() == null) continue;
            String t = n.node.getText().toString().trim();
            if (t.isEmpty()) continue;
            boolean omni = n.id.contains("url_bar") || n.id.contains("location_bar")
                    || n.id.contains("omnibox");
            if (omni || t.contains("://")) {
                if (best == null || t.length() > best.length()) best = t;
            }
        }
        performGlobalAction(GLOBAL_ACTION_BACK);
        if (best == null) { say("Adresse illisible : ouvre d'abord la page de l'extension"); return; }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("ext_url", best)
                .putString("ext_mode", "url").apply();
        say("Retenu : " + best);
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show();
    }


    private Path phos_puzzle() {
        Path p = new Path();
        p.moveTo(220.27f, 158.54f);
        p.cubicTo(217.95f, 157.08f, 215.05f, 156.90f, 212.57f, 158.08f);
        p.cubicTo(204.17f, 162.05f, 194.13f, 159.71f, 188.35f, 152.43f);
        p.cubicTo(182.57f, 145.15f, 182.57f, 134.85f, 188.35f, 127.57f);
        p.cubicTo(194.13f, 120.29f, 204.17f, 117.95f, 212.57f, 121.92f);
        p.cubicTo(215.05f, 123.10f, 217.96f, 122.92f, 220.28f, 121.45f);
        p.cubicTo(222.60f, 119.99f, 224.00f, 117.43f, 224.00f, 114.69f);
        p.lineTo(224.00f, 72.00f);
        p.cubicTo(224.00f, 63.16f, 216.84f, 56.00f, 208.00f, 56.00f);
        p.lineTo(171.78f, 56.00f);
        p.cubicTo(171.93f, 54.67f, 172.00f, 53.34f, 172.00f, 52.00f);
        p.cubicTo(171.99f, 42.06f, 167.88f, 32.57f, 160.64f, 25.76f);
        p.cubicTo(150.52f, 16.26f, 135.84f, 13.42f, 122.91f, 18.46f);
        p.cubicTo(109.98f, 23.51f, 101.10f, 35.54f, 100.09f, 49.38f);
        p.cubicTo(99.94f, 51.59f, 99.98f, 53.80f, 100.23f, 56.00f);
        p.lineTo(64.00f, 56.00f);
        p.cubicTo(55.16f, 56.00f, 48.00f, 63.16f, 48.00f, 72.00f);
        p.lineTo(48.00f, 104.22f);
        p.cubicTo(46.67f, 104.07f, 45.34f, 104.00f, 44.00f, 104.00f);
        p.cubicTo(34.06f, 104.02f, 24.57f, 108.13f, 17.76f, 115.36f);
        p.cubicTo(10.90f, 122.61f, 7.38f, 132.40f, 8.07f, 142.36f);
        p.cubicTo(9.26f, 160.29f, 23.46f, 174.62f, 41.38f, 175.96f);
        p.cubicTo(43.59f, 176.12f, 45.80f, 176.07f, 48.00f, 175.82f);
        p.lineTo(48.00f, 208.00f);
        p.cubicTo(48.00f, 216.84f, 55.16f, 224.00f, 64.00f, 224.00f);
        p.lineTo(208.00f, 224.00f);
        p.cubicTo(216.84f, 224.00f, 224.00f, 216.84f, 224.00f, 208.00f);
        p.lineTo(224.00f, 165.31f);
        p.cubicTo(224.00f, 162.56f, 222.59f, 160.01f, 220.27f, 158.54f);
        p.close();
        p.moveTo(208.00f, 208.00f);
        p.lineTo(64.00f, 208.00f);
        p.lineTo(64.00f, 165.31f);
        p.cubicTo(64.00f, 162.57f, 62.60f, 160.01f, 60.28f, 158.55f);
        p.cubicTo(57.96f, 157.08f, 55.05f, 156.90f, 52.57f, 158.08f);
        p.cubicTo(44.17f, 162.05f, 34.13f, 159.71f, 28.35f, 152.43f);
        p.cubicTo(22.57f, 145.15f, 22.57f, 134.85f, 28.35f, 127.57f);
        p.cubicTo(34.13f, 120.29f, 44.17f, 117.95f, 52.57f, 121.92f);
        p.cubicTo(55.05f, 123.10f, 57.96f, 122.92f, 60.28f, 121.45f);
        p.cubicTo(62.60f, 119.99f, 64.00f, 117.43f, 64.00f, 114.69f);
        p.lineTo(64.00f, 72.00f);
        p.lineTo(110.69f, 72.00f);
        p.cubicTo(113.43f, 72.00f, 115.99f, 70.60f, 117.45f, 68.28f);
        p.cubicTo(118.92f, 65.96f, 119.10f, 63.05f, 117.92f, 60.57f);
        p.cubicTo(113.95f, 52.17f, 116.29f, 42.13f, 123.57f, 36.35f);
        p.cubicTo(130.85f, 30.57f, 141.15f, 30.57f, 148.43f, 36.35f);
        p.cubicTo(155.71f, 42.13f, 158.05f, 52.17f, 154.08f, 60.57f);
        p.cubicTo(152.90f, 63.05f, 153.08f, 65.96f, 154.55f, 68.28f);
        p.cubicTo(156.01f, 70.60f, 158.57f, 72.00f, 161.31f, 72.00f);
        p.lineTo(208.00f, 72.00f);
        p.lineTo(208.00f, 104.23f);
        p.cubicTo(205.80f, 103.98f, 203.59f, 103.93f, 201.38f, 104.09f);
        p.cubicTo(182.03f, 105.46f, 167.24f, 121.92f, 167.95f, 141.31f);
        p.cubicTo(168.65f, 160.70f, 184.60f, 176.04f, 204.00f, 176.00f);
        p.cubicTo(205.34f, 176.00f, 206.67f, 175.93f, 208.00f, 175.78f);
        p.close();
        return p;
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
        hideExt();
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

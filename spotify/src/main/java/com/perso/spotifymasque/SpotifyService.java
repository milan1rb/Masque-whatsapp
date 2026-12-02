package com.perso.spotifymasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * À l'ouverture de Spotify, va dans la bibliothèque et choisit un filtre :
 * les playlists d'habitude, les podcasts quand l'icône « Podcasts Spotify » a été touchée.
 */
public class SpotifyService extends AccessibilityService {

    static final String SPOTIFY = "com.spotify.music";
    static final String PREFS = "spotify";
    static volatile boolean running = false;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    /** Libellés de l'onglet « Bibliothèque », selon la langue et la version. */
    private static final String[] LIBRARY = {
            "bibliothèque", "votre bibliothèque", "ma bibliothèque", "library", "your library"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private int screenW, screenH;
    private boolean inSpotify = false;   // Spotify est au premier plan
    private long leftAt = 0;             // moment où on a quitté Spotify
    private boolean busy = false;        // une navigation est en cours

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        log("Service connecté");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (prefs == null) return;
        int type = e.getEventType();
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return;
        String pkg = String.valueOf(e.getPackageName());
        if (pkg.isEmpty() || "null".equals(pkg)) return;
        if (pkg.equals(getPackageName()) || pkg.equals("com.android.systemui")) return;

        if (!SPOTIFY.equals(pkg)) {
            // une autre application passe devant : on note le départ de Spotify
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && inSpotify && !spotifyOnTop()) {
                inSpotify = false;
                leftAt = SystemClock.uptimeMillis();
            }
            return;
        }

        // Une demande venant de l'icône « Podcasts Spotify » : elle passe avant tout,
        // et elle est consommée tout de suite pour ne pas gêner l'ouverture suivante.
        long asked = prefs.getLong("podcast_at", 0);
        if (asked > 0) {
            boolean fresh = System.currentTimeMillis() - asked < 15000;
            boolean already = prefs.getBoolean("podcast_sent", false);
            prefs.edit().remove("podcast_at").apply();
            inSpotify = true;
            if (fresh) {
                if (already && !prefs.getBoolean("macro", false)) {
                    log("Podcasts : lien déjà envoyé par l'icône");
                } else {
                    go("podcast");
                }
                return;
            }
        }

        if (busy || inSpotify) return;   // déjà dans Spotify : navigation interne, on ne touche à rien
        inSpotify = true;
        long away = leftAt == 0 ? Long.MAX_VALUE : SystemClock.uptimeMillis() - leftAt;
        if (!prefs.getBoolean("playlist_on", true)) { log("Spotify ouvert, playlists désactivées"); return; }
        long pause = prefs.getInt("pause", 0) * 1000L;
        if (away < pause) {
            log("Spotify revient après " + (away / 1000) + " s : on ne touche à rien");
            return;
        }
        log("Spotify ouvert" + (away == Long.MAX_VALUE ? "" : " après " + (away / 1000) + " s"));
        go("playlist");
    }

    /** Spotify est-il encore l'application affichée ? (le clavier et les bulles ne comptent pas) */
    private boolean spotifyOnTop() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        return r != null && SPOTIFY.equals(String.valueOf(r.getPackageName()));
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** cible : « podcast » ou « playlist ». */
    private void go(String target) {
        busy = true;
        boolean podcast = "podcast".equals(target);
        log("Ouverture : " + (podcast ? "podcasts" : "playlists"));
        handler.postDelayed(() -> {
            String uri = prefs.getString(podcast ? "uri_podcast" : "uri_playlist",
                    podcast ? Links.DEFAULT_PODCAST : Links.DEFAULT_PLAYLIST);
            boolean ok = !uri.trim().isEmpty() && Links.open(this, uri);
            log(ok ? "Lien envoyé" : "Lien non envoyé : " + uri);
            if (ok && prefs.getBoolean("toast", false)) {
                android.widget.Toast.makeText(this, podcast ? "Podcasts" : "Playlists",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
            if (ok) {
                // On ne renvoie le lien que si Spotify ne l'a pas suivi : sinon l'écran
                // se rechargeait une deuxième fois pour rien.
                final String again = uri;
                handler.postDelayed(() -> {
                    if (!landed(target)) {
                        Links.open(this, again);
                        log("Spotify n'a pas suivi : lien renvoyé");
                    }
                    if (prefs.getBoolean("macro", false)) openLibrary(target);
                    else busy = false;
                }, prefs.getInt("check", 1200));
                return;
            }
            handler.postDelayed(() -> openLibrary(target), 100);
        }, prefs.getInt("delay", 250));
    }

    /** Spotify est-il arrivé au bon endroit ? (le filtre est affiché en haut) */
    private boolean landed(String target) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        if (!SPOTIFY.equals(String.valueOf(root.getPackageName()))) return true;   // plus dans Spotify
        String want = "podcast".equals(target) ? "podcast" : "playlist";
        for (Node n : nodes(root)) {
            if (n.r.centerY() > screenH * 0.30f) continue;
            if (n.label.length() < 25 && n.label.startsWith(want)) return true;
        }
        return false;
    }

    /** Étape 1 : l'onglet « Bibliothèque », en bas de l'écran. */
    private void openLibrary(String target) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { busy = false; log("Écran illisible"); return; }
        AccessibilityNodeInfo tab = null;
        for (Node n : nodes(root)) {
            if (n.r.centerY() < screenH * 0.88f) continue;
            for (String s : LIBRARY) {
                if (n.label.equals(s)) { tab = n.node; break; }
            }
            if (tab != null) break;
        }
        if (tab == null) {
            log("Onglet « Bibliothèque » introuvable");
            busy = false;
            return;
        }
        click(tab);
        handler.postDelayed(() -> chipStep(target, 0), 500);
    }

    /** Étape 2 : le filtre « Playlists » ou « Podcasts », en haut de la bibliothèque. */
    private void chipStep(String target, int tries) {
        if (tries > 6) { busy = false; log("Filtre introuvable, abandon"); return; }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            handler.postDelayed(() -> chipStep(target, tries + 1), 400);
            return;
        }
        String want = "podcast".equals(target) ? "podcast" : "playlist";
        AccessibilityNodeInfo chip = null, other = null, clear = null, row = null;
        for (Node n : nodes(root)) {
            int cy = n.r.centerY();
            // la rangée des filtres : sous l'en-tête, au-dessus de la liste
            if (cy < screenH * 0.04f || cy > screenH * 0.23f) continue;
            if (n.node.isScrollable() && n.r.width() > screenW * 0.5f) row = n.node;
            if (n.label.length() > 24) continue;
            if (n.label.startsWith(want)) { chip = n.node; continue; }
            if (n.label.startsWith("playlist") || n.label.startsWith("podcast")
                    || n.label.startsWith("album") || n.label.startsWith("artiste")) {
                other = n.node;                                           // un autre filtre est actif
                continue;
            }
            boolean cross = n.label.contains("ffacer") || n.label.contains("clear")
                    || n.label.contains("supprimer") || n.label.isEmpty();
            if (cross && n.r.centerX() < screenW * 0.2f && n.r.width() < screenW * 0.25f
                    && n.node.isClickable()) {
                clear = n.node;                                           // la croix, à gauche
            }
        }
        if (chip != null) {
            if (selected(chip)) log("Déjà sur les " + want + "s");
            else { click(chip); log("Filtre « " + want + " » choisi"); }
            busy = false;
            return;
        }
        // Un autre filtre est actif : la rangée ne montre que lui et la croix. On efface.
        if (clear != null) click(clear);
        else if (other != null) click(other);
        else if (row != null) {
            // la rangée défile : le filtre voulu est peut-être plus loin à droite
            row.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        }
        handler.postDelayed(() -> chipStep(target, tries + 1), 400);
    }

    private boolean selected(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 3 && cur != null; i++) {
            if (cur.isSelected() || cur.isChecked()) return true;
            cur = cur.getParent();
        }
        return false;
    }

    /** Touche un élément : par l'accessibilité si possible, sinon par un appui sur l'écran. */
    private void click(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
            cur = cur.getParent();
        }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return;
        Path p = new Path();
        p.moveTo(r.centerX(), r.centerY());
        p.lineTo(r.centerX() + 1, r.centerY());
        try {
            dispatchGesture(new GestureDescription.Builder().addStroke(
                    new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
        } catch (Exception ignored) { }
    }

    /** Un élément de l'écran : son texte en minuscules et sa position. */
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
        if (n == null || depth > 28 || out.size() > 600) return;
        if (n.isVisibleToUser()) {
            Node item = new Node();
            item.node = n;
            String t = n.getText() == null ? "" : n.getText().toString();
            if (t.isEmpty() && n.getContentDescription() != null) t = n.getContentDescription().toString();
            item.label = t.toLowerCase(Locale.ROOT).trim();
            item.r = new Rect();
            n.getBoundsInScreen(item.r);
            if (!item.r.isEmpty()) out.add(item);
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

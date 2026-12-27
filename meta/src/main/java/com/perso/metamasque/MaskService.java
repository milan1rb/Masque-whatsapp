package com.perso.metamasque;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.SurfaceControlViewHost;
import android.view.Gravity;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MaskService extends AccessibilityService {

    static final String PREFS = "config";
    static final String DEFAULT_COLOR = "#080E15";
    static final String DEFAULT_COLOR_TOP = "#0A1013";
    static final String DEFAULT_COLOR_DIM = "#060A0D";
    static final String KEY_DIM = "colordim";
    static volatile boolean running = false;
    static volatile boolean forceMacro = false;
    static volatile MaskService instance = null;
    private static volatile String lastDump = "(aucune capture de l'écran principal de WhatsApp)";
    private static final StringBuilder LOG = new StringBuilder();
    private static String lastLogMsg = "";

    private static final int COLOR_TEST = 0x88FF0000;
    private static final String[] KEYS = {"title", "cam", "metaai", "actus", "commu", "disctxt", "appelstxt", "fb1", "fb2", "fb3", "fb4", "fb5", "fb6", "fo1", "fo2", "fo3", "fo4", "fo5", "ms1", "ms2", "ms3", "ms4", "ms5", "ms6", "fobar", "fbbar", "msbar", "fbsvback", "fbsvforum", "ig1", "ubar", "ig2", "ig3", "ptop", "ig4", "ig5", "ig6", "ig7", "ig8", "ig9", "ig10", "ig11", "ig12", "ig13", "ig14", "kplus", "igsrch", "pont"};
    static final String DEFAULT_COLOR_MS = "#000000";
    static final String DEFAULT_COLOR_FO = "#242526";
    static final String MESSENGER = "com.facebook.orca";
    static final String INSTA = "com.instagram.android";
    static final String DEFAULT_COLOR_IG = "#000000";
    private static final String[] FORUM_GUESS = {"com.facebook.ember", "com.facebook.forum", "com.meta.forum"};
    static final String FB = "com.facebook.katana";
    static final String DEFAULT_COLOR_FB = "#FFFFFF";
    private static final String KEY_TOP = "colortop";

    private WindowManager wm;
    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, View> slots = new HashMap<>();
    private boolean scheduled = false;
    private boolean inWhatsApp = false;
    // Barre unique : WhatsApp, Discussions Instagram, Messages, Téléphone
    private boolean ubarOn = false;        // faut-il la dessiner maintenant ?
    private boolean ubarWaHome = false;    // WhatsApp montre sa liste (barre du bas visible)
    private int ubarActive = 0;            // 1 = WhatsApp, 2 = Instagram, 0 = autre
    private int pontApp = 0;               // 4 = Gmail, 8 = Agenda : le pont entre les deux
    private long ubarTapTime = 0;          // anti-rebond des appuis
    private int barPage = 0;               // 0 : les cinq applications, 1 : Telegram et Signal
    private int lastBarApp = 0;            // application au dernier recalage de page
    private java.util.Set<String> coverKeys = null;   // caches vus au passage précédent
    private long pageAnimAt = 0;           // début du changement de page, 0 = aucun
    private int pageDir = 0;               // sens du balayage
    private boolean pageSwapped = false;   // le contenu a-t-il déjà été échangé
    private float downX = 0, downY = 0;    // début du geste sur la barre
    private int coverApp = 0;              // écran de passage : application visée, 0 = rien
    private int coverIcon = 0;             // icône gardée pendant le fondu de sortie
    private long coverAt = 0;              // début du fondu d'entrée
    private long coverEndAt = 0;           // début du fondu de sortie, 0 si aucun
    private int coverLastApp = 0;          // application précédente
    private int coverCur = 0;              // application affichée, Agenda compris (8)
    private int dernierAppReel = 0;        // dernière application réelle vue
    private int dernierCouvert = 0;        // dernière application déjà couverte
    private int coverSlot = 0;             // case de la barre touchée, pour son icône
    private View coverBlock;               // fenêtre qui retient les appuis pendant le passage
    private final Runnable coverOff = () -> setCover(0);
    private boolean igHome = false;        // Instagram : page d'accueil (« Pour vous »)
    private long phoneTabTime = 0;         // anti-rebond des onglets du Téléphone
    private long lastDumpTime = 0;
    private String launcherPkg = "";
    private int W = 1080, H = 2400;

    // Macro : 0 = rien, 1 = cliquer + placer la liste, 3 = vérification finale
    private int phase = 0;
    private long phaseDeadline = 0;
    private long waitUntil = 0;
    private boolean clickAfter = true;
    private int tries = 0;
    private int lastLeft = Integer.MIN_VALUE;
    private boolean gestureBusy = false;
    private long gestureStart = 0;

    // Retour automatique à la position de base
    private long misalignedSince = 0;
    private int watchPos = Integer.MIN_VALUE;

    // Apprentissage
    private long lastHomeTime = 0;
    private Map<String, Rect> lastWant = new HashMap<>();
    private final Map<String, Rect> fixed = new HashMap<>();
    private String savedCacheStr = null;
    private String pendingClass = null;
    private long pendingClassTime = 0;
    private String currentClass = "";
    private String pendingClick = null;
    private long pendingClickTime = 0;
    private int pendingFinger = 0;
    private long suppressUntil = 0;
    private boolean fastBroken = false;
    private int fastFails = 0;
    private long lastFullCheck = 0;
    private long lastChipScan = 0;
    private int lastHomeWinId = -1;
    // Apprentissage de la couleur exacte du fond
    private MaskCanvas canvas = null;
    private View picker = null;
    private View tuner = null;
    private View adjuster = null;
    private int adjustIndex = 0;
    private int tuneZone = 1;
    private boolean shotBusy = false;
    private long lastShot = 0;

    private final Runnable tick = () -> {
        scheduled = false;
        try {
            update();
        } catch (Exception e) {
            log("Erreur : " + e);
            schedule(300);      // on se remet en route quoi qu'il arrive
        }
    };

    static class Item {
        AccessibilityNodeInfo node;
        int depth;
        String text, desc, id, cls;
        Rect r = new Rect();
        boolean visible;
    }

    static class Chip {
        Rect r;
        AccessibilityNodeInfo node;
        String name;
        boolean selected;
    }

    static class Scan {
        boolean home, bigOther, selectionMode, callsSelected;
        List<Rect> system = new ArrayList<>();
        Map<String, Rect> want = new HashMap<>();
        List<Rect> popups = new ArrayList<>();
        List<Item> chipItems = new ArrayList<>();
        AccessibilityNodeInfo homeRoot;
        boolean homeActive = true;
        int homeWindowId = -1;
        Rect homeBounds = new Rect();
        String homePkg = "com.whatsapp";
    }

    // ---------- Journal ----------

    static synchronized void log(String msg) {
        if (msg.equals(lastLogMsg)) return;
        lastLogMsg = msg;
        String t = new SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(new Date());
        LOG.append(t).append("  ").append(msg).append('\n');
        if (LOG.length() > 6000) LOG.delete(0, LOG.length() - 6000);
    }

    static synchronized String diagnostic() {
        return "Service actif : " + running + "\n\n=== Journal ===\n"
                + (LOG.length() == 0 ? "(vide)\n" : LOG.toString())
                + "\n=== Éléments de l'écran WhatsApp ===\n" + lastDump;
    }

    // ---------- Cycle de vie ----------

    @Override
    protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        metrics();
        loadPositions();
        try {
            ResolveInfo ri = getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null) launcherPkg = ri.activityInfo.packageName;
        } catch (Exception ignored) { }
        running = true;
        instance = this;
        log("Service connecté (gestes autorisés : "
                + ((getServiceInfo().getCapabilities()
                & AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES) != 0) + ")");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (wm == null) return;
        long t = SystemClock.uptimeMillis();

        // Apprentissage : ce bouton mène en général à tel écran, donc on prépare les caches avant
        if (e.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED && isWa(e.getPackageName())) {
            String key = clickKey(e);
            // Une ligne de discussion ouvre TOUJOURS une conversation : on retire les caches
            // à l'instant de l'appui, sans attendre que la nouvelle fenêtre arrive.
            boolean leaves = key != null && (key.endsWith("contact_row_container")
                    || key.endsWith("conversations_row_header")
                    || key.endsWith("conversations_archive_header")
                    || key.endsWith(":id/fab")
                    || key.endsWith("search_bar_inner_layout"));
            if (!leaves) {
                // beaucoup de lignes de discussion sont signalées par leur nom, sans identifiant :
                // on reconnaît alors une ligne à sa forme, large et située dans la liste
                AccessibilityNodeInfo src = e.getSource();
                if (src != null) {
                    Rect b = bounds(src);
                    metrics();
                    if (b.width() > W * 0.6 && b.centerY() > H * 0.22 && b.centerY() < H * 0.88) {
                        leaves = true;
                    }
                }
            }
            if (leaves) {
                suppressUntil = t + 1200;
                showMasks(new HashMap<>(), 0);
            }
            if (key != null) {
                log("Appui sur " + key.replace("com.whatsapp:id/", ""));
                pendingClick = key;
                pendingClickTime = t;
                if (prefs.getBoolean("learn", true) && prefs.getInt("gon:" + key, 0) >= 1) {
                    String cls = prefs.getString("go:" + key, "");
                    int score = prefs.getInt("cls:" + cls, 0);
                    if (score >= 1 && imeBounds() == null) {
                        metrics();
                        suppressUntil = 0;
                        showMasks(loadCache(cls), 0);
                    }
                }
            }
        }

        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pk = e.getPackageName();
            String cls = String.valueOf(e.getClassName());
            if (isWa(pk) && cls.startsWith("com.whatsapp")) {
                // Écran déjà connu : on réagit tout de suite, sans attendre l'analyse
                pendingClass = cls;
                pendingClassTime = t;
                currentClass = cls;
                if (prefs.getBoolean("learn", true) && pendingClick != null
                        && t - pendingClickTime < 1500) {
                    String k = "go:" + pendingClick;
                    if (cls.equals(prefs.getString(k, ""))) {
                        prefs.edit().putInt("gon:" + pendingClick,
                                Math.min(5, prefs.getInt("gon:" + pendingClick, 0) + 1)).apply();
                    } else {
                        prefs.edit().putString(k, cls).putInt("gon:" + pendingClick, 1).apply();
                    }
                    pendingClick = null;
                }
                int score = prefs.getInt("cls:" + cls, 0);
                if (score >= 1 && imeBounds() == null) {
                    metrics();
                    suppressUntil = 0;
                    expandUntil = t + 450;
                    if (wasHome) {
                        showMasks(loadCache(cls), 0);   // on n'a jamais quitté : rien à attendre
                    } else {
                        showAt = Math.max(showAt, t + 90);
                    }
                    schedule(16);
                }
                // écran inconnu : on ne touche à rien, l'analyse tranchera juste après
            } else if (pk != null && pk.toString().equals(launcherPkg)) {
                showMasks(new HashMap<>(), 0);
            }
        }
        int type = e.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED
                || type == AccessibilityEvent.TYPE_VIEW_CLICKED
                || type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
            fastUntil = t + 900;
            scheduleNow();
        } else {
            schedule(30);
        }
    }

    private String clickKey(AccessibilityEvent e) {
        AccessibilityNodeInfo src = e.getSource();
        String id = src == null || src.getViewIdResourceName() == null ? "" : src.getViewIdResourceName();
        String txt = e.getText() == null || e.getText().isEmpty() ? "" : String.valueOf(e.getText().get(0));
        String key = !id.isEmpty() ? id : norm(txt);
        return key.isEmpty() ? null : key;
    }

    private void schedule(long delay) {
        if (!scheduled) {
            scheduled = true;
            handler.postDelayed(tick, delay);
        }
    }

    private void scheduleNow() {
        handler.removeCallbacks(tick);
        scheduled = true;
        handler.post(tick);
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        running = false;
        instance = null;
        handler.removeCallbacks(tick);
        for (View v : slots.values()) {
            try { wm.removeView(v); } catch (Exception ignored) { }
        }
        slots.clear();
        if (canvas != null) {
            try { wm.removeView(canvas); } catch (Exception ignored) { }
            canvas = null;
        }
        super.onDestroy();
    }

    private static boolean isWa(CharSequence pkg) {
        return pkg != null && (pkg.toString().equals("com.whatsapp") || pkg.toString().equals("com.whatsapp.w4b"));
    }

    private void metrics() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        if (dm.widthPixels != W || dm.heightPixels != H) {
            W = dm.widthPixels;
            H = dm.heightPixels;
            loadPositions();     // chaque taille d'écran a ses propres positions
        }
    }

    // ---------- Boucle principale ----------

    private void update() {
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active == null) {
            if (phase != 0) schedule(200);
            return;
        }
        String pkg = String.valueOf(active.getPackageName());
        // Meta Masque ne connaît que Facebook, Forum et Messenger. La barre du bas de
        // WaMasque et son pont vers l'Agenda n'ont rien à faire ici : sans ces trois lignes,
        // ils se poseraient sur WhatsApp, Instagram, Messages, Gmail et les autres.
        ubarActive = 0;
        pontApp = 0;
        ubarOn = false;
        coverCur = pkg.equals(FB) ? 9
                : isForum(pkg) ? 10
                : pkg.equals(MESSENGER) ? 11
                : 0;
        if (coverCur > 0) dernierAppReel = coverCur;
        if (coverCur != coverLastApp) {
            // changement d'application : on ne pose un voile que s'il n'y en a pas déjà un,
            // sinon celui de l'appui sur la barre serait remplacé en cours de route
            // un aller-retour vers une fenêtre système ne doit pas rejouer la transition
            if (coverCur > 0 && coverApp == 0 && coverCur != dernierCouvert) {
                coverSlot = 0;
                startCover(coverCur);
            }
            if (coverCur == 0) setCover(0);
            coverLastApp = coverCur;
        }
        if (isInsta(pkg) && !pkg.equals(prefs.getString("ig_pkg", ""))) {
            prefs.edit().putString("ig_pkg", pkg).apply();   // on retient le vrai nom, même cloné
        }
        if (pkg.equals(FB)) {
            handleFacebook(active, SystemClock.uptimeMillis());
            return;
        }
        if (prefs.getBoolean("forum_detect", false) && !pkg.equals(getPackageName())
                && !pkg.equals(launcherPkg) && !pkg.equals("com.android.systemui")
                && !isWa(pkg) && !pkg.equals(FB) && !pkg.equals(MESSENGER)
                && !pkg.equals(INSTA)) {
            prefs.edit().putString("forum_pkg", pkg).putBoolean("forum_detect", false).apply();
            log("Forum détecté : " + pkg);
        }
        if (isForum(pkg)) {
            handleForum(active, SystemClock.uptimeMillis());
            return;
        }
        if (pkg.equals(MESSENGER)) {
            handleMessenger(active, SystemClock.uptimeMillis());
            return;
        }
        // Meta Masque ne s'occupe que de Facebook, Forum et Messenger : partout ailleurs,
        // il retire ses caches et ne touche à rien.
        if (true) {
            hidePicker();
            hideTuner();
            hideAdjuster();
            showMasks(new HashMap<>(), 0);
            inWhatsApp = false;
            inFacebook = false;
            inMessenger = false;
            phase = 0;
            return;
        }
        if (isInsta(pkg)) {
            handleInstagram(active, SystemClock.uptimeMillis());
            return;
        }

        if (!pkg.equals("com.android.systemui")) inFacebook = false;
        if (pkg.equals(KIWI) && prefs.getBoolean("kiwi_on", true)) {
            // Kiwi Browser : le « + » de la rangée du bas d'un groupe d'onglets devient le bouton Accueil
            hidePicker();
            hideTuner();
            hideAdjuster();
            Map<String, Rect> k = new HashMap<>();
            Rect plus = kiwiPlusRect(active);
            if (plus != null) k.put("kplus", plus);
            showMasks(k, 0);
            inWhatsApp = false;
            phase = 0;
            return;
        }
        if (!isWa(pkg)) {
            hidePicker();
            hideTuner();
            hideAdjuster();
            showMasks(new HashMap<>(), 0);
            if (!pkg.equals("com.android.systemui")) {
                inWhatsApp = false;
                phase = 0;
            }
            return;
        }

        long now = SystemClock.uptimeMillis();
        if (!inWhatsApp || forceMacro) {
            inWhatsApp = true;
            forceMacro = false;
            String saved = prefs.getString("liste", "").trim();
            boolean wantMacro = !saved.isEmpty()
                    && (prefs.getBoolean("slide", true) || prefs.getBoolean("click", true));
            if (saved.isEmpty()) log("WhatsApp ouvert : aucune liste enregistrée, macro désactivée");
            else if (!wantMacro) log("WhatsApp ouvert : les 2 cases de la macro sont décochées");
            if (wantMacro) {
                startMacro(now, true);
                log("WhatsApp ouvert : macro pour « " + saved + " »");
            }
        }

        metrics();
        if (now < suppressUntil) {
            showMasks(new HashMap<>(), 0);
            schedule(120);
            return;
        }
        if (prefs.getBoolean("tune", false)) showTuner(); else hideTuner();
        if (prefs.getBoolean("adjust", false)) showAdjuster(); else hideAdjuster();
        Scan sc = scan(now);
        // la barre unique n'apparaît que sur la liste de WhatsApp, pas dans une discussion
        ubarWaHome = sc.home;
        ubarOn = prefs.getBoolean("ubar_on", true) && sc.home;

        if (sc.bigOther) {
            // une discussion (ou un autre écran complet) est passée devant : retrait immédiat
            wasHome = false;
            showMasks(new HashMap<>(), 0);
            if (now < fastUntil) schedule(16);
            if (phase != 0) runMacro(false, new ArrayList<>(), new ArrayList<>(), now);
            return;
        }
        if (!sc.home) {
            learnClass(now, false, sc);
            if (!sc.bigOther && now - lastHomeTime < 1500) {
                // fiche contact, menu, ou simple hoquet d'analyse pendant une animation :
                // l'écran principal est toujours là derrière, on ne touche à rien
                if (!dimMasks) {
                    dimMasks = true;
                    if (canvas != null) canvas.invalidate();
                }
                showMasks(lastWant, 0);
            } else {
                wasHome = false;
                showMasks(new HashMap<>(), 0);
            }
            if (now < fastUntil) schedule(16);
            if (phase != 0) runMacro(false, new ArrayList<>(), new ArrayList<>(), now);
            return;
        }

        if (!wasHome) {            // on vient de revenir sur l'écran principal
            wasHome = true;
            showAt = now + 90;     // laisser l'écran arriver avant de reposer les caches
        }
        lastHomeTime = now;
        suppressUntil = 0;
        if (now < showAt) {
            schedule(16);       // on attend simplement, sans rien retirer de ce qui est affiché
            return;
        }
        fastFails = 0;
        learnClass(now, true, sc);

        if (now - lastDumpTime > 10000) {
            lastDumpTime = now;
            List<Item> all = new ArrayList<>();
            collect(sc.homeRoot, 0, all, 1500);
            lastDump = dump(all, sc.homePkg);
        }

        if (prefs.getBoolean("reset_pos", false)) {
            prefs.edit().putBoolean("reset_pos", false).apply();
            for (String k : KEYS) prefs.edit().remove(posKey(k)).apply();
            fixed.clear();
            log("Positions des caches réinitialisées");
        }
        Map<String, Rect> masks = fixedMasks(sc);
        boolean attached = attachOverlay(sc, masks);
        boolean dim = !attached && (!sc.popups.isEmpty() || !sc.homeActive);
        if (dim != dimMasks) {
            dimMasks = dim;
            if (canvas != null) canvas.invalidate();
        }
        // attaché à la fenêtre : les menus passent naturellement au-dessus, rien à retirer
        Map<String, Rect> want = masks;   // jamais retirés : ils restent identiques
        if (!sc.system.isEmpty()) want = withoutPopups(want, sc.system);   // laisser passer les notifications
        noteMotion(now, want);
        drawOnDisplay = !attached;
        Rect ime = imeBounds();
        if (ime != null) {
            List<Rect> one = new ArrayList<>();
            one.add(ime);
            want = withoutPopups(want, one);
        }
        if (sc.popups.isEmpty()) {
            lastWant = new HashMap<>(want);
            saveCache(want);
        }
        showMasks(want, 0);

        List<Chip> chips = findChips(sc.chipItems);
        if (chips.isEmpty() && phase != 0 && now - lastChipScan > 1000) {
            lastChipScan = now;
            List<Item> all = new ArrayList<>();
            collect(sc.homeRoot, 0, all, 900);
            chips = findChips(all);
            if (!chips.isEmpty()) {
                sc.chipItems = all;
                log("Barre des listes trouvée par analyse complète");
            }
        }
        if (phase != 0) {
            runMacro(true, chips, sc.chipItems, now);
        } else if (prefs.getBoolean("slide", true) && sc.popups.isEmpty()) {
            watchdog(chips, sc.chipItems, now);
        }
    }

    private Rect imeBounds() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    Rect r = new Rect();
                    w.getBoundsInScreen(r);
                    if (!r.isEmpty()) return r;
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    // Tous les caches sont à une position fixe, retenue une fois pour toutes.
    // La détection ne sert plus qu'à trouver la position la première fois.
    private Map<String, Rect> fixedMasks(Scan sc) {
        Map<String, Rect> out = new HashMap<>();
        for (String key : KEYS) {
            if (!prefs.getBoolean(key, true)) continue;
            if (sc.selectionMode && (key.equals("cam") || key.equals("title"))) continue;
            Rect r = fixed.get(key);
            if (key.equals("metaai")) {
                Rect seenAi = sc.want.get(key);
                if (r != null && (r.width() > W * 0.35
                        || (seenAi != null && !seenAi.equals(r)))) {
                    r = null;                  // il a bougé : on reprend sa vraie position
                    fixed.remove(key);
                }
            }
            if (r == null) {
                Rect seen = sc.want.get(key);
                if (seen == null) continue;
                r = new Rect(seen);
                fixed.put(key, r);
                savePos(key, r);
                log("Position retenue pour " + key + " : " + r.toShortString());
            }
            out.put(key, r);
        }
        return out;
    }

    private String posKey(String key) {
        return "pos:" + key + ":" + W + "x" + H;
    }

    private void savePos(String key, Rect r) {
        prefs.edit().putString(posKey(key),
                r.left + "," + r.top + "," + r.right + "," + r.bottom).apply();
    }

    private void loadPositions() {
        fixed.clear();
        for (String key : KEYS) {
            String v = prefs.getString(posKey(key), "");
            String[] n = v.split(",");
            if (n.length != 4) continue;
            try {
                fixed.put(key, new Rect(Integer.parseInt(n[0]), Integer.parseInt(n[1]),
                        Integer.parseInt(n[2]), Integer.parseInt(n[3])));
            } catch (NumberFormatException ignored) { }
        }
    }

    private Map<String, Rect> withoutPopups(Map<String, Rect> in, List<Rect> popups) {
        Map<String, Rect> out = new HashMap<>();
        for (Map.Entry<String, Rect> e : in.entrySet()) {
            boolean hit = false;
            for (Rect pop : popups) if (Rect.intersects(e.getValue(), pop)) hit = true;
            if (!hit) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    // ---------- Analyse de l'écran ----------

    private Scan scan(long now) {
        Scan sc = new Scan();
        List<AccessibilityWindowInfo> windows = getWindows();
        for (AccessibilityWindowInfo w : windows) {
            // Fenêtres du système : notification affichée en haut, volet déroulé…
            // On ne masque rien par-dessus, sinon on cacherait la notification.
            if (w.getType() == AccessibilityWindowInfo.TYPE_SYSTEM) {
                Rect sb = new Rect();
                w.getBoundsInScreen(sb);
                if (sb.height() > dp(48)) sc.system.add(sb);   // ni la barre d'état ni la barre de navigation
                continue;
            }
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null || !isWa(root.getPackageName())) continue;
            String wp = String.valueOf(root.getPackageName());

            if (!sc.home) {
                boolean ok = fastBroken ? fullHome(root, sc) : fastHome(root, wp, sc);
                if (ok) {
                    sc.home = true;
                    sc.homeRoot = root;
                    sc.homePkg = wp;
                    sc.homeWindowId = w.getId();
                    lastHomeWinId = w.getId();
                    sc.homeActive = w.isActive();
                    w.getBoundsInScreen(sc.homeBounds);
                    continue;
                }
            }
            // Autre fenêtre : menu, boîte de dialogue ou autre écran
            List<Item> list = new ArrayList<>();
            collect(root, 0, list, 80);
            // la fenêtre de l'écran principal ne doit jamais être prise pour un autre écran,
            // même si la reconnaissance échoue une fraction de seconde pendant une animation
            if (w.getId() != lastHomeWinId) {
                if (list.size() >= 60) sc.bigOther = true;       // un écran entier, pas une fiche
                for (Item it : list) if (it.node.isEditable()) sc.bigOther = true;   // champ de saisie
            }
            Rect b = null;
            for (Item it : list) {
                if (!it.visible || it.r.isEmpty() || it.text.isEmpty()) continue;
                Rect r = bounds(clickableNode(it.node));
                if (r.width() > W * 0.95 || r.height() > H * 0.5) r = new Rect(it.r);
                if (b == null) b = new Rect(r); else b.union(r);
            }
            if (b != null) sc.popups.add(b);
        }

        // Sécurité : si une mise à jour de WhatsApp a changé ses identifiants,
        // on repasse en analyse complète (plus lente mais fiable)
        if (!sc.home && !fastBroken && now - lastFullCheck > 5000) {
            lastFullCheck = now;
            for (AccessibilityWindowInfo w : windows) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || !isWa(root.getPackageName())) continue;
                List<Item> list = new ArrayList<>();
                collect(root, 0, list, 700);
                if (isHome(list)) {
                    if (++fastFails >= 3) {
                        fastBroken = true;
                        log("Identifiants WhatsApp inconnus : passage en analyse complète");
                        schedule(30);
                    }
                    break;
                }
            }
        }
        return sc;
    }

    // Analyse rapide : quelques requêtes ciblées au lieu de parcourir tout l'écran
    private boolean fastHome(AccessibilityNodeInfo root, String wp, Scan sc) {
        String px = wp + ":id/";
        List<AccessibilityNodeInfo> nav = root.findAccessibilityNodeInfosByViewId(px + "bottom_nav");
        if (nav == null || nav.isEmpty() || bounds(nav.get(0)).isEmpty()) return false;

        boolean disc = false, calls = false;
        Map<String, Rect> tabs = new HashMap<>();
        for (String id : new String[]{"navigation_bar_item_small_label_view", "navigation_bar_item_large_label_view"}) {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(px + id)) {
                String t = norm(n.getText() == null ? "" : n.getText().toString());
                if (t.equals("discussions")) {
                    disc = true;
                    if (prefs.getBoolean("disctxt", true) && n.isVisibleToUser())
                        sc.want.put("disctxt", bounds(n));
                } else if (t.equals("appels")) {
                    calls = true;
                    if (n.isSelected()) sc.callsSelected = true;
                    if (prefs.getBoolean("appelstxt", true) && n.isVisibleToUser())
                        sc.want.put("appelstxt", bounds(n));
                }
                else if (t.equals("actus")) tabs.put("actus", bounds(clickableNode(n)));
                else if (t.startsWith("communaut")) tabs.put("commu", bounds(clickableNode(n)));
            }
        }
        if (!disc || !calls) return false;
        if (prefs.getBoolean("actus", true) && tabs.containsKey("actus")) sc.want.put("actus", tabs.get("actus"));
        if (prefs.getBoolean("commu", true) && tabs.containsKey("commu")) sc.want.put("commu", tabs.get("commu"));

        for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("Archiver")) {
            if (n.isVisibleToUser() && bounds(n).centerY() < H * 0.15) sc.selectionMode = true;
        }
        if (prefs.getBoolean("cam", true) && !sc.selectionMode) {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(px + "menuitem_camera")) {
                if (n.isVisibleToUser()) sc.want.put("cam", bounds(n));
            }
        }
        if (prefs.getBoolean("title", true) && !sc.selectionMode) {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(px + "toolbar_logo")) {
                if (n.isVisibleToUser()) sc.want.put("title", bounds(n));
            }
        }
        if (prefs.getBoolean("metaai", true) && !sc.callsSelected) {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(px + "extended_mini_fab")) {
                Rect r = bounds(n);
                // uniquement le petit bouton rond, jamais la version allongée
                if (n.isVisibleToUser() && r.width() < W * 0.35) sc.want.put("metaai", r);
            }
        }

        for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(
                px + "conversations_swipe_to_reveal_filter_recycler_view")) {
            if (!n.isVisibleToUser()) continue;
            AccessibilityNodeInfo base = n;
            for (int i = 0; i < 2; i++) {
                AccessibilityNodeInfo up = base.getParent();
                if (up == null) break;
                base = up;
            }
            collect(base, 0, sc.chipItems, 150);
            break;
        }
        return true;
    }

    // Analyse complète (secours)
    private boolean fullHome(AccessibilityNodeInfo root, Scan sc) {
        List<Item> items = new ArrayList<>();
        collect(root, 0, items, 1500);
        if (!isHome(items)) return false;

        for (Item it : items) {
            if (it.visible && it.r.centerY() < H * 0.15
                    && (has(it, "archiv") || starts(it, "Épingl") || starts(it, "Supprimer"))) {
                sc.selectionMode = true;
            }
            if (it.r.centerY() > H * 0.8 && is(it, "Appels") && it.node.isSelected()) sc.callsSelected = true;
        }
        for (Item it : items) {
            if (!it.visible) continue;
            int cy = it.r.centerY();
            if (prefs.getBoolean("title", true) && !sc.selectionMode && cy < H * 0.15
                    && it.id.endsWith("toolbar_logo")) {
                sc.want.put("title", new Rect(it.r));
            } else if (prefs.getBoolean("cam", true) && !sc.selectionMode && cy < H * 0.15
                    && (it.id.endsWith("menuitem_camera") || is(it, "Caméra", "Appareil photo"))) {
                sc.want.put("cam", new Rect(it.r));
            } else if (prefs.getBoolean("metaai", true) && !sc.callsSelected && cy > H * 0.4
                    && it.r.width() < W * 0.35
                    && (it.id.endsWith("extended_mini_fab") || has(it, "message à l'ia") || has(it, "meta ai"))
                    && !it.node.isEditable()) {
                if (!sc.want.containsKey("metaai")) sc.want.put("metaai", bounds(clickableNode(it.node)));
            } else if (prefs.getBoolean("actus", true) && cy > H * 0.8 && is(it, "Actus")) {
                sc.want.put("actus", bounds(clickableNode(it.node)));
            } else if (prefs.getBoolean("commu", true) && cy > H * 0.8 && starts(it, "Communaut")) {
                sc.want.put("commu", bounds(clickableNode(it.node)));
            } else if (prefs.getBoolean("disctxt", true) && cy > H * 0.8 && is(it, "Discussions")
                    && !it.text.isEmpty()) {
                sc.want.put("disctxt", new Rect(it.r));
            } else if (prefs.getBoolean("appelstxt", true) && cy > H * 0.8 && is(it, "Appels")
                    && !it.text.isEmpty()) {
                sc.want.put("appelstxt", new Rect(it.r));
            }
        }
        sc.chipItems = items;
        return true;
    }

    private boolean isHome(List<Item> items) {
        boolean disc = false, calls = false;
        for (Item it : items) {
            if (it.r.centerY() > H * 0.8) {
                if (is(it, "Discussions")) disc = true;
                if (is(it, "Appels")) calls = true;
            }
        }
        return disc && calls;
    }

    // Retient si un écran de WhatsApp (activité) est l'écran principal ou non
    private void learnClass(long now, boolean home, Scan sc) {
        if (pendingClass == null) return;
        long age = now - pendingClassTime;
        if (age < 120) return;
        if (age > 4000) { pendingClass = null; return; }
        if (!home && !sc.bigOther) return; // pas encore sûr
        String key = "cls:" + pendingClass;
        int score = prefs.getInt(key, 0);
        score = home ? Math.min(5, score + 1) : Math.max(-5, score - 1);
        prefs.edit().putInt(key, score).apply();
        pendingClass = null;
    }

    // ---------- Macro ----------

    private void startMacro(long now, boolean withClick) {
        phase = 1;
        clickAfter = withClick;
        tries = 0;
        lastLeft = Integer.MIN_VALUE;
        phaseDeadline = now + 15000;
        waitUntil = now;
    }

    private void runMacro(boolean home, List<Chip> chips, List<Item> items, long now) {
        if (now > phaseDeadline) {
            log("Macro abandonnée : délai dépassé");
            phase = 0;
            return;
        }
        schedule(60);

        if (!home) return;
        if (now < waitUntil) return;
        if (gestureBusy) {
            if (now - gestureStart < 3000) return;
            gestureBusy = false;
        }
        if (chips.isEmpty()) { log("Barre des listes introuvable"); return; }

        String wanted = norm(prefs.getString("liste", ""));
        Chip goal = findGoal(chips, wanted);

        if (phase == 1) {
            if (clickAfter && prefs.getBoolean("click", true)) {
                if (goal == null) log("Liste « " + wanted + " » pas visible — " + describe(chips));
                else if (goal.selected) log("Déjà sélectionnée : " + goal.name);
                else click(goal);
            }
            phase = 2;
            tries = 0;
            lastLeft = Integer.MIN_VALUE;
            waitUntil = now + 150;   // WhatsApp refait la mise en page après le clic
            log("Clic fait, placement dans 150 ms");
            return;
        }

        if (!prefs.getBoolean("slide", true)) { phase = 0; return; }

        if (goal == null) {
            // la liste est sortie de l'écran : on fait défiler la barre pour la retrouver
            if (tries < 5) {
                tries++;
                int dir = toutesVisible(chips) ? 1 : -1;
                swipeOnBar(chips, dir * W / 2);
                waitUntil = now;
            } else {
                log("« " + wanted + " » introuvable — " + describe(chips));
                phase = 0;
            }
            return;
        }

        int target = prefs.getInt("posx", 10);
        int d = goal.r.left - target;              // > 0 : trop à droite
        boolean stuck = lastLeft != Integer.MIN_VALUE && Math.abs(goal.r.left - lastLeft) < dp(2);

        // Apprentissage : combien la barre a réellement bougé pour le geste demandé
        if (prefs.getBoolean("learn", true) && lastLeft != Integer.MIN_VALUE && pendingFinger > 0) {
            int moved = Math.abs(lastLeft - goal.r.left);
            if (moved > 40) {
                int measured = (int) Math.round(moved * 1000.0 / pendingFinger);
                int gain = prefs.getInt("gain", 1000);
                int next = Math.max(500, Math.min(1600, (gain * 3 + measured) / 4));
                prefs.edit().putInt("gain", next).apply();
            }
            pendingFinger = 0;
        }

        if (Math.abs(d) <= dp(6) || tries >= 6 || stuck) {
            if (phase == 2) {
                // une dernière vérification une fois que WhatsApp a fini de bouger
                phase = 3;
                tries = 0;
                lastLeft = Integer.MIN_VALUE;
                waitUntil = now + 350;
                log("Placement : « " + goal.name + " » à x=" + goal.r.left + " (cible " + target + ")");
                return;
            }
            log("Macro terminée : « " + goal.name + " » à x=" + goal.r.left
                    + (stuck ? " (butée)" : "") + " — cible " + target);
            phase = 0;
            return;
        }
        tries++;
        lastLeft = goal.r.left;
        log("Glissement de " + d + " px (« " + goal.name + " » x=" + goal.r.left + " → " + target + ")");
        swipeOnBar(chips, d);
        waitUntil = now;
    }

    // Le glissement se fait toujours sur la ligne des listes, jamais ailleurs
    private void swipeOnBar(List<Chip> chips, int dist) {
        int top = Integer.MAX_VALUE, bottom = 0;
        for (Chip c : chips) {
            top = Math.min(top, c.r.top);
            bottom = Math.max(bottom, c.r.bottom);
        }
        swipe((top + bottom) / 2, dist);
    }

    // Si la liste s'éloigne vers la droite et que la barre reste immobile 2 s, on la remet en place
    private void watchdog(List<Chip> chips, List<Item> items, long now) {
        if (chips.isEmpty() || gestureBusy || !prefs.getBoolean("slide", true)) {
            misalignedSince = 0;
            return;
        }
        Chip goal = findGoal(chips, norm(prefs.getString("liste", "")));
        int target = prefs.getInt("posx", 10);
        int pos = goal == null ? chips.get(0).r.left : goal.r.left;
        boolean off = goal == null ? toutesVisible(chips) : goal.r.left > target + dp(6);
        if (!off) {
            misalignedSince = 0;
            watchPos = Integer.MIN_VALUE;
            return;
        }
        if (Math.abs(pos - watchPos) > dp(2)) {   // la barre bouge encore : on attend
            watchPos = pos;
            misalignedSince = now;
        }
        if (now - misalignedSince >= 2000) {
            misalignedSince = 0;
            watchPos = Integer.MIN_VALUE;
            log("Retour à la position de base");
            startMacro(now, false);
        }
        schedule(250);
    }

    // ---------- Barre des listes ----------
    // WhatsApp les décrit ainsi : RadioButton [Filtre POTO'S, ‎1, désélectionné]

    private List<Chip> findChips(List<Item> items) {
        List<Chip> chips = new ArrayList<>();
        for (Item it : items) {
            String d = it.desc.replace("\u200E", "").trim();
            if (it.r.isEmpty() || it.r.centerY() > H * 0.4) continue;
            if (!norm(d).startsWith("filtre ")) continue;
            String rest = d.substring(7);
            int comma = rest.indexOf(',');
            Chip c = new Chip();
            c.name = (comma >= 0 ? rest.substring(0, comma) : rest).trim();
            String state = norm(d);
            c.selected = it.node.isChecked()
                    || (state.endsWith("sélectionné") && !state.endsWith("désélectionné"));
            c.r = new Rect(it.r);
            c.node = it.node;
            boolean dup = false;
            for (Chip e : chips) if (e.r.equals(c.r)) dup = true;
            if (!dup) chips.add(c);
        }
        chips.sort((a, b) -> Integer.compare(a.r.left, b.r.left));
        return chips;
    }

    private Chip findGoal(List<Chip> chips, String wanted) {
        for (Chip c : chips) if (norm(c.name).startsWith(wanted)) return c;
        return null;
    }

    private boolean toutesVisible(List<Chip> chips) {
        for (Chip c : chips) if (norm(c.name).startsWith("toutes")) return true;
        return false;
    }

    private String describe(List<Chip> chips) {
        StringBuilder sb = new StringBuilder();
        for (Chip c : chips) {
            sb.append('[').append(c.name).append(" x=").append(c.r.left).append('-').append(c.r.right);
            if (c.selected) sb.append(" SEL");
            sb.append("] ");
        }
        return sb.toString();
    }

    // ---------- Gestes ----------

    private void click(Chip c) {
        if (c.node != null && c.node.isClickable() && c.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            log("Clic sur « " + c.name + " »");
            return;
        }
        Path path = new Path();
        path.moveTo(c.r.centerX(), c.r.centerY());
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 50)).build();
        startGesture();
        boolean ok = dispatchGesture(g, callback("Appui"), null);
        if (!ok) gestureBusy = false;
        log("Appui sur « " + c.name + " » (geste envoyé : " + ok + ")");
    }

    // dist > 0 : contenu vers la gauche, dist < 0 : vers la droite.
    // Mouvement rapide puis doigt immobile avant de relâcher (pas d'effet "lancer"),
    // loin des bords de l'écran (geste retour d'Android).
    private void swipe(int y, int dist) {
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        int gain = prefs.getInt("gain", 1000);
        int finger = prefs.getBoolean("learn", true) ? (int) Math.round(dist * 1000.0 / gain) : dist;
        pendingFinger = Math.abs(finger);
        swipeFinger(y, finger, slop);
    }

    // Glissement du doigt d'une distance exacte, sans correction
    private void swipeRaw(int y, int dist) {
        swipeFinger(y, dist, 0);
    }

    private void swipeFinger(int y, int dist, int slop) {
        int x0, x1;
        if (dist > 0) {
            x0 = (int) (W * 0.85);
            x1 = Math.max((int) (W * 0.08), x0 - dist - slop);
        } else {
            x0 = (int) (W * 0.15);
            x1 = Math.min((int) (W * 0.92), x0 - dist + slop);
        }
        int step = x1 > x0 ? 1 : -1;

        Path move = new Path();
        move.moveTo(x0, y);
        move.lineTo(x1, y);
        GestureDescription.StrokeDescription s1 =
                new GestureDescription.StrokeDescription(move, 0, 150, true);
        Path hold = new Path();
        hold.moveTo(x1, y);
        hold.lineTo(x1 + step, y);
        GestureDescription.StrokeDescription s2 = s1.continueStroke(hold, 0, 90, false);

        startGesture();
        boolean ok = dispatchGesture(new GestureDescription.Builder().addStroke(s1).build(),
                new GestureResultCallback() {
                    @Override public void onCompleted(GestureDescription g) {
                        if (!dispatchGesture(new GestureDescription.Builder().addStroke(s2).build(),
                                callback("Glissement"), null)) {
                            gestureBusy = false;
                            log("Glissement : 2e partie refusée");
                        }
                    }
                    @Override public void onCancelled(GestureDescription g) {
                        gestureBusy = false;
                        if (tries > 0) tries--;
                        log("Glissement annulé par Android, nouvel essai");
                        schedule(120);
                    }
                }, null);
        if (!ok) {
            gestureBusy = false;
            log("Geste refusé par Android : désactive puis réactive WA Masque dans Accessibilité");
        }
    }

    private void startGesture() {
        gestureBusy = true;
        gestureStart = SystemClock.uptimeMillis();
    }

    private GestureResultCallback callback(String name) {
        return new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription g) { gestureBusy = false; schedule(40); }
            @Override public void onCancelled(GestureDescription g) {
                gestureBusy = false;
                if (tries > 0) tries--;   // geste avalé pendant une animation : on réessaiera
                log(name + " annulé par Android, nouvel essai");
                schedule(120);
            }
        };
    }

    // ---------- Masques ----------

    static boolean isTopKey(String key) {
        return key.equals("cam") || key.equals("title");
    }

    private int maskColor(String key) {
        if (prefs.getBoolean("debug", false)) return COLOR_TEST;
        String own = prefs.getString("col:" + key, "");
        if (!own.isEmpty() && !dimMasks) {
            try { return Color.parseColor(own); } catch (Exception ignored) { }
        }
        if (key.equals("ubar")) return ubarBg();
        if (key.equals("igsrch")) return 0xFF000000;   // fond d'Instagram
        if (key.equals("pont")) {
            try { return Color.parseColor(prefs.getString("pont_col", "#4A6FA5").trim()); }
            catch (Exception e) { return 0xFF4A6FA5; }
        }
        if (key.startsWith("ig")) {
            try {
                return Color.parseColor(prefs.getString("igcolor", DEFAULT_COLOR_IG).trim());
            } catch (Exception e) {
                return Color.BLACK;
            }
        }
        if (key.equals("fbbar")) {
            try { return Color.parseColor(prefs.getString("focolor", DEFAULT_COLOR_FO).trim()); }
            catch (Exception e) { return Color.parseColor(DEFAULT_COLOR_FO); }
        }
        if (key.startsWith("fbsv") || (savedPage && key.startsWith("fb"))) {
            try {
                return Color.parseColor(prefs.getString("fbsvcolor", "#242526").trim());
            } catch (Exception e) {
                return Color.parseColor("#242526");
            }
        }
        if (key.startsWith("ms")) {
            try {
                return Color.parseColor(prefs.getString("mscolor", DEFAULT_COLOR_MS).trim());
            } catch (Exception e) {
                return Color.BLACK;
            }
        }
        if (key.startsWith("fo")) {
            try {
                return Color.parseColor(prefs.getString("focolor", DEFAULT_COLOR_FO).trim());
            } catch (Exception e) {
                return Color.parseColor(DEFAULT_COLOR_FO);
            }
        }
        if (key.startsWith("fb")) {
            try {
                return Color.parseColor(prefs.getString("fbcolor", DEFAULT_COLOR_FB).trim());
            } catch (Exception e) {
                return Color.WHITE;
            }
        }
        boolean top = isTopKey(key);
        String pref = dimMasks ? KEY_DIM : (top ? KEY_TOP : "color");
        String def = dimMasks ? DEFAULT_COLOR_DIM : (top ? DEFAULT_COLOR_TOP : DEFAULT_COLOR);
        try {
            return Color.parseColor(prefs.getString(pref, def).trim());
        } catch (Exception e) {
            return Color.parseColor(def);
        }
    }

    private int avg(Bitmap bmp, int x, int y) {
        long r = 0, g = 0, b = 0;
        int n = 0;
        float sx = bmp.getWidth() / (float) W, sy = bmp.getHeight() / (float) H;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                int px = Math.round((x + dx) * sx), py = Math.round((y + dy) * sy);
                if (px < 0 || py < 0 || px >= bmp.getWidth() || py >= bmp.getHeight()) continue;
                int c = bmp.getPixel(px, py);
                r += Color.red(c); g += Color.green(c); b += Color.blue(c);
                n++;
            }
        }
        return n == 0 ? 0 : Color.rgb((int) (r / n), (int) (g / n), (int) (b / n));
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    // ---------- Réglage manuel de la couleur, en direct sur WhatsApp ----------

    private void showTuner() {
        if (tuner != null) return;
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setBackgroundColor(0xEE202020);
        box.setPadding(dp(10), dp(10), dp(10), dp(10));

        final android.widget.TextView label = new android.widget.TextView(this);
        label.setTextColor(0xFFFFFFFF);
        box.addView(label);

        android.widget.LinearLayout zone = new android.widget.LinearLayout(this);
        zone.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.widget.Button top = new android.widget.Button(this);
        android.widget.Button bottom = new android.widget.Button(this);
        android.widget.Button over = new android.widget.Button(this);
        top.setText("Haut");
        bottom.setText("Bas");
        over.setText("Fiche");
        Runnable refresh = () -> {
            top.setTextColor(tuneZone == 0 ? 0xFF4CAF50 : 0xFFFFFFFF);
            bottom.setTextColor(tuneZone == 1 ? 0xFF4CAF50 : 0xFFFFFFFF);
            over.setTextColor(tuneZone == 2 ? 0xFF4CAF50 : 0xFFFFFFFF);
            label.setText(tuneLabel() + " : " + tuneHex());
        };
        top.setOnClickListener(v -> { tuneZone = 0; refresh.run(); });
        bottom.setOnClickListener(v -> { tuneZone = 1; refresh.run(); });
        over.setOnClickListener(v -> { tuneZone = 2; refresh.run(); });
        zone.addView(top);
        zone.addView(bottom);
        zone.addView(over);
        box.addView(zone);
        refresh.run();

        int[][] steps = {{1, 1, 1}, {1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        String[] names = {"Tout", "R", "V", "B"};
        for (int i = 0; i < steps.length; i++) {
            final int[] st = steps[i];
            android.widget.LinearLayout row = new android.widget.LinearLayout(this);
            row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            android.widget.TextView t = new android.widget.TextView(this);
            t.setText(names[i] + "  ");
            t.setTextColor(0xFFFFFFFF);
            row.addView(t);
            row.addView(tuneButton("-", st, -1, label));
            row.addView(tuneButton("+", st, 1, label));
            box.addView(row);
        }
        android.widget.Button done = new android.widget.Button(this);
        done.setText("Terminé");
        done.setOnClickListener(v -> {
            prefs.edit().putBoolean("tune", false).apply();
            hideTuner();
        });
        box.addView(done);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(16);
        lp.y = (int) (H * 0.35);
        lp.windowAnimations = 0;
        if (Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0);
        try {
            wm.addView(box, lp);
            tuner = box;
        } catch (Exception e) {
            log("Réglage couleur impossible : " + e);
        }
    }

    private String tunePref() {
        return tuneZone == 0 ? KEY_TOP : (tuneZone == 1 ? "color" : KEY_DIM);
    }

    private String tuneDefault() {
        return tuneZone == 0 ? DEFAULT_COLOR_TOP : (tuneZone == 1 ? DEFAULT_COLOR : DEFAULT_COLOR_DIM);
    }

    private String tuneLabel() {
        return tuneZone == 0 ? "Haut" : (tuneZone == 1 ? "Bas" : "Fiche contact");
    }

    private String tuneHex() {
        return prefs.getString(tunePref(), tuneDefault());
    }

    private android.widget.Button tuneButton(String text, int[] st, int sign, android.widget.TextView label) {
        android.widget.Button b = new android.widget.Button(this);
        b.setText(text);
        b.setOnClickListener(v -> {
            int c;
            try { c = Color.parseColor(tuneHex().trim()); } catch (Exception e) { c = Color.parseColor(tuneDefault()); }
            int nc = Color.rgb(clamp(Color.red(c) + st[0] * sign),
                    clamp(Color.green(c) + st[1] * sign), clamp(Color.blue(c) + st[2] * sign));
            String hex = String.format("#%06X", nc & 0xFFFFFF);
            prefs.edit().putString(tunePref(), hex).apply();
            painted.clear();
            label.setText(tuneLabel() + " : " + hex);
            if (canvas != null) canvas.invalidate();
        });
        return b;
    }

    private void hideTuner() {
        if (tuner == null) return;
        try { wm.removeView(tuner); } catch (Exception ignored) { }
        tuner = null;
    }

    // ---------- Facebook : blocage constant de la barre du bas ----------
    // La barre de Facebook a 6 boutons de même largeur. On mémorise leur position la
    // première fois qu'on les voit (sinon on la calcule), puis les caches choisis restent
    // posés en permanence tant que Facebook est à l'écran.

    static final boolean[] FB_DEFAULT = {true, true, true, false, false, true};
    private long lastFbDump = 0;
    private long fbBarSeen = 0;          // dernière fois que la barre a été vue
    private long fbCheckTime = 0;
    private boolean fbBarEver = false;   // la détection a-t-elle déjà fonctionné ?
    private boolean fbLoggedFallback = false;
    private boolean inFacebook = false;
    private boolean fbMacroPending = false;
    private long fbEnterTime = 0;

    private void handleFacebook(AccessibilityNodeInfo root, long now) {
        adjusterTick();
        inMessenger = false;
        if (!inFacebook) {
            inFacebook = true;
            fbEnterTime = now;
            int slot = prefs.getInt("fb_macro", 0);
            fbMacroPending = slot >= 1 && slot <= 6;
            if (fbMacroPending) log("Facebook ouvert : macro vers le bouton " + slot);
        }
        inWhatsApp = false;
        phase = 0;
        dimMasks = false;
        if (!prefs.getBoolean("fb_enabled", true)) {
            showMasks(new HashMap<>(), 0);
            return;
        }
        metrics();
        if (prefs.getBoolean("fb_reset", false)) {
            SharedPreferences.Editor ed = prefs.edit().putBoolean("fb_reset", false);
            for (int i = 1; i <= 6; i++) ed.remove(fbKey(i));
            ed.apply();
            log("Facebook : positions réinitialisées");
        }
        // apprentissage des positions réelles (une seule fois)
        if (prefs.getString(fbKey(1), "").isEmpty()) {
            List<Rect> tabs = new ArrayList<>();
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("onglet")) {
                Rect r = bounds(n);
                if (n.isVisibleToUser() && r.centerY() > H * 0.8 && r.width() < W / 3) addTab(tabs, r);
            }
            if (tabs.size() == 6) {
                tabs.sort((a, b) -> Integer.compare(a.left, b.left));
                SharedPreferences.Editor ed = prefs.edit();
                for (int i = 0; i < 6; i++) {
                    Rect r = tabs.get(i);
                    ed.putString(fbKey(i + 1), r.left + "," + r.top + "," + r.right + "," + r.bottom);
                }
                ed.apply();
                log("Facebook : positions des 6 boutons retenues");
            } else if (now - lastFbDump > 10000) {
                lastFbDump = now;
                List<Item> items = new ArrayList<>();
                collect(root, 0, items, 800);
                lastDump = dump(items, FB);
            }
        }
        // Condition : la barre du bas doit être à l'écran
        boolean bar = fbBarVisible(root, now);
        if (bar) {
            fbBarSeen = now;
            fbBarEver = true;
        }
        boolean show;
        if (!fbBarEver) {
            // la barre n'a jamais pu être reconnue : on reste en blocage permanent plutôt que rien
            show = true;
            if (!fbLoggedFallback) {
                fbLoggedFallback = true;
                log("Facebook : barre non reconnue, blocage permanent (envoie-moi le diagnostic)");
            }
        } else {
            show = now - fbBarSeen < 200;   // petit sursis pour ne pas clignoter
        }
        Map<String, Rect> want = new HashMap<>();
        if (show && prefs.getBoolean("fb_fakebar", true)) {
            // même barre redessinée que dans Forum, posée par-dessus celle de Facebook
            Rect b = barGeom();
            want.put("fbbar", new Rect(0, b.top, W, b.bottom));
        } else if (show) {
            for (int i = 1; i <= 6; i++) {
                if (prefs.getBoolean("fb" + i, FB_DEFAULT[i - 1])) want.put("fb" + i, fbRect(i));
            }
        }
        // Page des Enregistrements : flèche retour masquée, raccourci Forum à la place de la loupe
        if (prefs.getBoolean("fbsaved", true) && onSavedPage(root)) {
            int haut = statusBar() + dp(prefs.getInt("fbsv_top", 0));
            int bas = haut + dp(prefs.getInt("fbsv_h", 44));
            int large = dp(prefs.getInt("fbsv_w", 64));
            want.put("fbsvback", new Rect(0, haut, large, bas));
            want.put("fbsvforum", new Rect(W - large, haut, W, bas));
            savedPage = true;
        } else {
            savedPage = false;
        }
        showMasks(want, 0);

        if (fbMacroPending) {
            if (now - fbEnterTime > 8000) {
                fbMacroPending = false;
                log("Facebook : macro abandonnée, barre jamais trouvée");
            } else if (bar && now - fbEnterTime > 400) {
                fbMacroPending = false;
                fbClick(root, prefs.getInt("fb_macro", 0));
            }
        }
        schedule(100);     // vérifie régulièrement : la barre peut partir sans évènement
    }

    private boolean savedPage = false;

    private boolean onSavedPage(AccessibilityNodeInfo root) {
        int sb = statusBar();
        for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("Enregistrements")) {
            Rect r = bounds(n);
            if (n.isVisibleToUser() && r.centerY() < sb + dp(80) && r.centerX() > W * 0.25
                    && r.centerX() < W * 0.75) return true;     // le titre, centré en haut
        }
        return false;
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    // Appuie sur une des 6 cases : d'abord par l'accessibilité (fonctionne même sous un cache),
    // sinon par un vrai geste si la case n'est pas masquée
    private void fbClick(AccessibilityNodeInfo root, int slot) {
        Rect r = fbRect(slot);
        int cx = r.centerX(), cy = r.centerY();
        List<Item> items = new ArrayList<>();
        collect(root, 0, items, 1500);
        AccessibilityNodeInfo best = null;
        long bestArea = Long.MAX_VALUE;
        for (Item it : items) {
            if (it.visible && it.node.isClickable() && it.r.contains(cx, cy)) {
                long area = (long) it.r.width() * it.r.height();
                if (area < bestArea) { bestArea = area; best = it.node; }
            }
        }
        if (best != null && best.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            log("Facebook : bouton " + slot + " ouvert");
            return;
        }
        if (prefs.getBoolean("fb" + slot, FB_DEFAULT[slot - 1])) {
            log("Facebook : bouton " + slot + " masqué, appui impossible");
            return;
        }
        Path path = new Path();
        path.moveTo(cx, cy);
        startGesture();
        boolean ok = dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 50)).build(),
                callback("Appui Facebook"), null);
        if (!ok) gestureBusy = false;
        log("Facebook : appui sur le bouton " + slot + " (geste envoyé : " + ok + ")");
    }

    // La barre est présente si l'on trouve ses boutons en bas de l'écran
    private boolean fbBarVisible(AccessibilityNodeInfo root, long now) {
        int count = 0;
        for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("onglet")) {
            Rect r = bounds(n);
            if (n.isVisibleToUser() && r.centerY() > H * 0.8) count++;
        }
        if (count >= 3) return true;
        // secours, au plus 3 fois par seconde : des boutons cliquables alignés à l'emplacement de la barre
        if (now - fbCheckTime < 300) return now - fbBarSeen < 300;
        fbCheckTime = now;
        Rect slot = fbRect(1);
        List<Item> items = new ArrayList<>();
        collect(root, 0, items, 1500);
        List<Rect> found = new ArrayList<>();
        for (Item it : items) {
            if (it.visible && it.node.isClickable() && it.r.centerY() > slot.top && it.r.centerY() < slot.bottom
                    && it.r.width() > W / 10 && it.r.width() < W / 4) {
                addTab(found, it.r);
            }
        }
        return found.size() >= 3;
    }

    private String fbKey(int i) {
        return "fbpos:" + i + ":" + W + "x" + H;
    }

    private Rect fbRect(int i) {
        String[] n = prefs.getString(fbKey(i), "").split(",");
        if (n.length == 4) {
            try {
                return new Rect(Integer.parseInt(n[0]), Integer.parseInt(n[1]),
                        Integer.parseInt(n[2]), Integer.parseInt(n[3]));
            } catch (NumberFormatException ignored) { }
        }
        // position calculée : 6 cases égales, au-dessus de la barre de navigation d'Android
        int nav = 0;
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) nav = getResources().getDimensionPixelSize(id);
        int bottom = H - nav;
        int top = bottom - dp(88);
        int w = W / 6;
        return new Rect((i - 1) * w, top, i * w, bottom);
    }

    private void addTab(List<Rect> tabs, Rect r) {
        for (Rect t : tabs) if (t.contains(r.centerX(), r.centerY()) || r.contains(t.centerX(), t.centerY())) return;
        tabs.add(new Rect(r));
    }

    // ---------- Forum : barre du bas à 5 cases ----------
    // Cases 3 et 5 remplacées : 3 ouvre les Enregistrements de Facebook, 5 ouvre Messenger.

    static final boolean[] FO_DEFAULT = {false, false, true, false, true};
    private long foSeen = 0, foCheckTime = 0;
    private boolean foEver = false, foBarCached = false;

    private boolean isForum(String pkg) {
        String stored = prefs.getString("forum_pkg", "");
        if (!stored.isEmpty()) return pkg.equals(stored);
        for (String g : FORUM_GUESS) if (g.equals(pkg)) return true;
        return false;
    }

    private void handleForum(AccessibilityNodeInfo root, long now) {
        inMessenger = false;
        inFacebook = false;
        adjusterTick();
        inWhatsApp = false;
        inFacebook = false;
        phase = 0;
        dimMasks = false;
        if (!prefs.getBoolean("fo_enabled", true)) {
            showMasks(new HashMap<>(), 0);
            return;
        }
        metrics();
        if (now - foCheckTime > 300) {
            foCheckTime = now;
            Rect slot = foRect(1);
            List<Item> items = new ArrayList<>();
            collect(root, 0, items, 1500);
            List<Rect> found = new ArrayList<>();
            List<Item> tabs = new ArrayList<>();
            foTyping = false;
            for (Item it : items) {
                if (it.visible && it.node.isClickable() && it.r.centerY() > slot.top
                        && it.r.centerY() < slot.bottom && it.r.width() > W / 10 && it.r.width() < W / 3) {
                    int before = found.size();
                    addTab(found, it.r);
                    if (found.size() > before) tabs.add(it);
                }
                // un champ de saisie posé sur la zone de la barre : la fausse barre s'efface
                if (it.visible && it.node.isEditable() && Rect.intersects(it.r, slot)) foTyping = true;
            }
            foBarCached = found.size() >= 3;
            if (tabs.size() == 5) {
                tabs.sort((a, b) -> Integer.compare(a.r.left, b.r.left));
                foNodes.clear();
                for (Item it : tabs) foNodes.add(it.node);   // les vrais onglets, pour les actionner
                for (int i = 0; i < 5; i++) {
                    Item it = tabs.get(i);
                    String d = norm(it.desc);
                    if (it.node.isSelected() || (d.contains("sélectionné") && !d.contains("non sélectionné"))
                            || d.contains("selected")) {
                        if (foSelected != i + 1 && canvas != null) canvas.invalidate();
                        foSelected = i + 1;
                    }
                }
            }
        }
        if (foBarCached) {
            foSeen = now;
            foEver = true;
        }
        allerOngletVoulu();
        Map<String, Rect> want = new HashMap<>();
        if (prefs.getBoolean("fo_fakebar", true)) {
            // Fausse barre : toujours là, sauf si l'on tape du texte en bas de l'écran
            if (foEver && !foTyping && imeBounds() == null) {
                Rect bar = new Rect(0, foRect(1).top, W, foRect(1).bottom);
                want.put("fobar", bar);
            }
        } else {
            boolean show = !foEver || now - foSeen < 200;
            if (show) {
                for (int i = 1; i <= 5; i++) {
                    if (prefs.getBoolean("fo" + i, FO_DEFAULT[i - 1])) want.put("fo" + i, foRect(i));
                }
            }
        }
        showMasks(want, 0);
        schedule(100);
    }

    private boolean foTyping = false;
    private int foSelected = 1;
    private final List<AccessibilityNodeInfo> foNodes = new ArrayList<>();

    // Appui sur la fausse barre : même fonctionnement que la barre d'origine
    // ---------- Barre unique : WhatsApp, Instagram, Messages, Téléphone ----------

    /** Application Messages (SMS) : Google, Samsung, ou AOSP. */
    static boolean isSms(CharSequence pkg) {
        if (pkg == null) return false;
        String s = pkg.toString().toLowerCase(Locale.ROOT);
        return s.equals("com.android.mms") || s.contains("messaging");
    }

    /** Telegram, y compris ses versions dérivées. */
    static boolean isTelegram(CharSequence pkg) {
        if (pkg == null) return false;
        String s = pkg.toString().toLowerCase(Locale.ROOT);
        return s.contains("telegram") || s.contains("nekogram") || s.startsWith("nekox");
    }

    /** Signal. */
    static boolean isSignal(CharSequence pkg) {
        if (pkg == null) return false;
        String s = pkg.toString().toLowerCase(Locale.ROOT);
        return s.contains("securesms") || s.contains("org.signal");
    }

    /** Gmail. */
    static boolean isGmail(CharSequence pkg) {
        if (pkg == null) return false;
        String s = pkg.toString().toLowerCase(Locale.ROOT);
        return s.equals("com.google.android.gm") || s.startsWith("com.google.android.gm.");
    }

    /** Agenda Google. */
    static boolean isAgenda(CharSequence pkg) {
        if (pkg == null) return false;
        String s = pkg.toString().toLowerCase(Locale.ROOT);
        return s.equals("com.google.android.calendar")
                || s.startsWith("com.google.android.calendar.");
    }

    /** Application Téléphone (composeur) : Google, Samsung, ou AOSP. */
    static boolean isDialer(CharSequence pkg) {
        if (pkg == null) return false;
        String s = pkg.toString().toLowerCase(Locale.ROOT);
        return s.equals("com.android.phone") || s.contains("dialer");
    }

    static final String KIWI = "com.kiwibrowser.browser";
    private boolean kiwiLogged = false;

    /** Le « + » en bas à droite d'un groupe d'onglets de Kiwi, s'il est visible. */
    private Rect kiwiPlusRect(AccessibilityNodeInfo root) {
        List<Item> items = new ArrayList<>();
        collect(root, 0, items, 800);
        for (Item it : items) {
            if (!it.visible || it.r.isEmpty()) continue;
            if (it.r.centerY() < H * 0.9f || it.r.centerX() < W * 0.8f || it.r.width() > W * 0.3f) continue;
            AccessibilityNodeInfo c = clickableNode(it.node);
            if (c == null || !c.isClickable()) continue;
            if (!kiwiLogged) {
                kiwiLogged = true;
                log("Kiwi : « + » trouvé en " + it.r.toShortString());
            }
            return new Rect(it.r);
        }
        kiwiLogged = false;
        return null;
    }

    /** Touche le bouton Accueil en haut à gauche de Kiwi. */
    private void kiwiHomeTap() {
        tapXY(W * 0.065f, H * 0.0625f);
        log("Kiwi : bouton Accueil touché à la place du « + »");
    }

    static boolean isInsta(CharSequence pkg) {
        if (pkg == null) return false;
        String s = pkg.toString().toLowerCase(Locale.ROOT);
        return s.equals(INSTA) || s.contains("instagram");
    }

    /** Fond sombre, adapté à l'application affichée. */
    private int ubarBg() {
        switch (ubarActive) {
            case 1: return hexPref("ubar_col_wa", "#080E15");    // WhatsApp
            case 2: return hexPref("ubar_col_ig", "#000000");    // Instagram
            case 3: return hexPref("ubar_col_sms", "#10131A");    // Messages
            case 4: return hexPref("ubar_col_gmail", "#1C1F26");  // Gmail
            case 6: return hexPref("ubar_col_tg", "#1C2733");     // Telegram
            case 7: return hexPref("ubar_col_sg", "#1B1C1F");     // Signal
            default: return hexPref("ubar_col_phone", "#000000"); // Téléphone
        }
    }

    private int hexPref(String key, String def) {
        try { return Color.parseColor(prefs.getString(key, def).trim()); }
        catch (Exception e) { return Color.BLACK; }
    }

    /** Haut du clavier à l'écran, ou -1 s'il est fermé. */
    private int imeTop() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    Rect r = new Rect();
                    w.getBoundsInScreen(r);
                    return r.top;
                }
            }
        } catch (Exception ignored) { }
        return -1;
    }

    /** Écran de passage : fond noir et icône de l'application, le temps que les caches arrivent. */
    private void startCover(int app) {
        startCover(app, prefs.getInt("cover_max", 1500));
    }

    /** L'icône de la case touchée, pour que le passage montre où l'on va. */
    private Path barIcon(int slot) {
        if (slot == 1) return phos_home();
        if (slot == 2) return phos_ask();
        if (slot == 3) return phos_bookmark();
        if (slot == 4) return phos_bell();
        return phos_messenger();
    }

    private void startCover(int app, int max) {
        if (!prefs.getBoolean("cover_on", true)) return;
        if (coverApp != app) coverAt = SystemClock.uptimeMillis();
        else coverAt = SystemClock.uptimeMillis();
        coverApp = app;
        coverIcon = app;
        coverEndAt = 0;
        ensureCanvas();
        if (canvas != null) canvas.invalidate();
        blockTouches(true);
        handler.removeCallbacks(coverOff);
        handler.postDelayed(coverOff, max);
    }

    private void setCover(int app) {
        if (coverApp == app) return;
        if (app == 0) {
            coverEndAt = SystemClock.uptimeMillis();   // fondu de sortie
            blockTouches(false);
        }
        coverApp = app;
        if (canvas != null) canvas.invalidate();
    }

    /** Pendant le passage, les appuis ne doivent pas tomber dans l'application qui s'ouvre. */
    private void blockTouches(boolean on) {
        if (wm == null) return;
        if (!on || !prefs.getBoolean("cover_block", true)) {
            if (coverBlock != null) {
                try { wm.removeView(coverBlock); } catch (Exception ignored) { }
                coverBlock = null;
            }
            return;
        }
        if (coverBlock != null) return;
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            View v = new View(this);
            // l'appui ne passe pas à l'application qui se charge, mais il lève le voile
            // tout de suite : un deuxième appui est pris en compte normalement
            v.setOnTouchListener((vv, ev) -> {
                if (ev.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                    handler.removeCallbacks(coverOff);
                    setCover(0);
                }
                return true;
            });
            wm.addView(v, lp);
            coverBlock = v;
        } catch (Exception ignored) { }
    }

    private Rect ubarRect() {
        Rect b = barGeom();
        int h = dp(prefs.getInt("ubar_h", 72));
        int top = b.bottom - h;                 // les icônes ne bougent pas
        int bottom;
        if (prefs.getBoolean("ubar_cover_nav", true)) {
            // le fond descend par-dessus les traits de navigation ; la zone tactile,
            // elle, s'arrête au-dessus, donc les boutons du téléphone répondent encore
            bottom = H;
        } else if (ubarActive < 3) {
            bottom = b.bottom;
        } else {
            bottom = Math.max(b.bottom, H - navBarPx());
        }
        return new Rect(0, top, W, bottom);
    }

    /** Hauteur de la barre de navigation du système, en pixels. */
    private int navBarPx() {
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    /** Le bouton de recherche posé en haut à droite d'Instagram. */
    private Rect igSearchRect() {
        int half = dp(22);
        int cx = (int) (W * 0.76f), cy = (int) (H * 0.062f);   // sur la ligne du crayon
        return new Rect(cx - half, cy - half, cx + half, cy + half);
    }

    /** Le pont entre Gmail et l'Agenda : toujours au même endroit dans les deux. */
    private Rect pontRect() {
        int size = dp(prefs.getInt("pont_size", 56));
        int right = dp(prefs.getInt("pont_right", 22));
        int bottom = dp(prefs.getInt("pont_bottom", 95));
        int r = W - right, b = H - bottom;
        return new Rect(r - size, b - size, r, b);
    }

    /** Appui sur le pont : depuis Gmail on va à l'Agenda, depuis l'Agenda on revient. */
    private void pontTap() {
        long now = SystemClock.uptimeMillis();
        if (now - pontTapTime < 500) return;
        pontTapTime = now;
        String cible = pontApp == 8 ? "com.google.android.gm" : "com.google.android.calendar";
        Intent i = getPackageManager().getLaunchIntentForPackage(cible);
        if (i == null) { log("Pont : " + cible + " introuvable"); return; }
        startCover(pontApp == 8 ? 4 : 8, prefs.getInt("cover_max", 1500));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        log("Pont : " + (pontApp == 8 ? "Gmail" : "Agenda") + " ouvert");
    }

    private long pontTapTime = 0;

    /** Ouvre la recherche d'Instagram. */
    private void igSearch() {
        String pkg = igTarget();
        for (String uri : new String[]{"instagram://explore", "instagram://search"}) {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
            i.setPackage(pkg);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(i);
                log("Instagram : recherche ouverte (" + uri + ")");
                handler.postDelayed(() -> igSearchFocus(0), prefs.getInt("ig_field_delay", 550));
                return;
            } catch (Exception ignored) { }
        }
        log("Instagram : la recherche n'a pas voulu s'ouvrir");
    }

    /**
     * Deuxième temps : appuyer sur la barre « Rechercher », en haut de l'écran.
     * C'est elle qui fait apparaître les comptes récents.
     */
    private void igSearchFocus(int tries) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && isInsta(root.getPackageName())) {
            List<Item> items = new ArrayList<>();
            collect(root, 0, items, 800);
            for (Item it : items) {
                if (!it.visible || it.r.isEmpty()) continue;
                if (it.r.centerY() > H * 0.3 || it.r.height() > dp(90)) continue;
                String label = (it.text + " " + it.desc + " " + it.id).toLowerCase(Locale.ROOT);
                if (!it.node.isEditable() && !label.contains("recherch")
                        && !label.contains("search")) {
                    continue;
                }
                AccessibilityNodeInfo c = clickableNode(it.node);
                boolean done = false;
                try {
                    done = c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                } catch (Exception ignored) { }
                if (!done) tapXY(it.r.centerX(), it.r.centerY());
                log("Recherche : barre touchée " + it.r.toShortString());
                igSwipeDown();
                return;
            }
        }
        if (tries >= 4) {
            // la barre n'a pas été reconnue : on appuie là où elle se trouve d'habitude
            tapXY(W / 2f, dp(50));
            log("Recherche : barre non reconnue, appui direct");
            igSwipeDown();
            return;
        }
        handler.postDelayed(() -> igSearchFocus(tries + 1), 350);
    }

    /**
     * Troisième temps : un petit glissement vers le bas. Il referme le clavier
     * et laisse la liste des comptes récents affichée.
     */
    private void igSwipeDown() {
        if (!prefs.getBoolean("ig_swipe", true)) return;
        handler.postDelayed(() -> {
            int dist = dp(prefs.getInt("ig_swipe_dist", 55));
            int x = W / 2, y0 = (int) (H * 0.32);
            try {
                Path move = new Path();
                move.moveTo(x, y0);
                move.lineTo(x, y0 + dist);
                GestureDescription.StrokeDescription s1 =
                        new GestureDescription.StrokeDescription(move, 0, 260, true);
                Path hold = new Path();
                hold.moveTo(x, y0 + dist);
                hold.lineTo(x, y0 + dist + 1);
                GestureDescription.StrokeDescription s2 = s1.continueStroke(hold, 0, 160, false);
                dispatchGesture(new GestureDescription.Builder().addStroke(s1).build(),
                        new GestureResultCallback() {
                            @Override public void onCompleted(GestureDescription g) {
                                dispatchGesture(new GestureDescription.Builder()
                                        .addStroke(s2).build(), null, null);
                            }
                            @Override public void onCancelled(GestureDescription g) {
                                log("Recherche : glissement annulé par Android");
                            }
                        }, null);
                log("Recherche : glissement vers le bas");
            } catch (Exception e) {
                log("Recherche : glissement impossible");
            }
        }, prefs.getInt("ig_swipe_delay", 450));
    }

    /** Instagram : l'application DF Instagram si elle est installée, sinon la dernière vue. */
    private String igTarget() {
        String df = "com.dfinstagram.android";
        try {
            getPackageManager().getPackageInfo(df, 0);
            return df;
        } catch (Exception ignored) { }
        return prefs.getString("ig_pkg", INSTA);
    }

    private void ubarTap(float fx) {
        long now = SystemClock.uptimeMillis();
        if (now - ubarTapTime < 500) return;
        ubarTapTime = now;
        int count = barPage == 0 ? 5 : 2;
        int slot = Math.max(1, Math.min(count, (int) (fx / (W / (float) count)) + 1));
        int app = barPage == 0 ? slot : slot + 5;
        if (app != ubarActive) startCover(app, prefs.getInt("cover_max", 1500));
        switch (app) {
            case 1: ubarWhatsApp(); break;
            case 2: ubarInstagram(); break;
            case 3: ubarSms(); break;
            case 4: ubarGmail(); break;
            case 5: ubarPhone(); break;
            case 6: ubarLaunch(true); break;
            default: ubarLaunch(false); break;
        }
    }

    /** Discussions WhatsApp : sur la liste, on touche l'onglet ; ailleurs, on ouvre WhatsApp. */
    private void ubarWhatsApp() {
        if (ubarActive == 1) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("Discussions")) {
                    if (!n.isVisibleToUser()) continue;
                    AccessibilityNodeInfo c = clickableNode(n);
                    try {
                        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
                    } catch (Exception ignored) { }
                }
            }
            return;
        }
        Intent i = getPackageManager().getLaunchIntentForPackage("com.whatsapp");
        if (i == null) i = getPackageManager().getLaunchIntentForPackage("com.whatsapp.w4b");
        if (i == null) { log("Barre : WhatsApp introuvable"); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        log("Barre : WhatsApp ouvert");
    }

    /** Messages Instagram : ouvre directement la boîte de réception, dans la bonne application. */
    private void ubarInstagram() {
        String pkg = igTarget();
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("instagram://direct-inbox"));
        i.setPackage(pkg);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            log("Barre : messages Instagram ouverts (" + pkg + ")");
            return;
        } catch (Exception ignored) { }
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) { log("Barre : Instagram introuvable"); return; }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(launch);
    }

    private void ubarSms() {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            log("Barre : application Messages ouverte");
        } catch (Exception e) {
            log("Barre : application Messages introuvable");
        }
    }

    /** Ouvre Telegram ou Signal, en cherchant l'application installée qui correspond. */
    private void ubarLaunch(boolean telegram) {
        String found = null;
        for (android.content.pm.ResolveInfo r : getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String p = r.activityInfo.packageName;
            if (telegram ? isTelegram(p) : isSignal(p)) { found = p; break; }
        }
        if (found == null) { log("Barre : " + (telegram ? "Telegram" : "Signal") + " introuvable"); return; }
        Intent i = getPackageManager().getLaunchIntentForPackage(found);
        if (i == null) { log("Barre : pas de raccourci pour " + found); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            log("Barre : " + found + " ouvert");
            // l'application reprend là où on l'avait laissée : si c'est dans une
            // conversation, on remonte à la liste
            handler.postDelayed(() -> backToList(0), prefs.getInt("hub_delay", 700));
        } catch (Exception e) {
            log("Barre : " + found + " n'a pas voulu s'ouvrir");
        }
    }

    /** Remonte jusqu'au hub des discussions, deux retours au maximum. */
    private void backToList(int tries) {
        if (tries >= 2 || !prefs.getBoolean("hub_back", true)) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        String pkg = String.valueOf(root.getPackageName());
        if (!isTelegram(pkg) && !isSignal(pkg)) return;
        if (!editableAtBottom(root)) { log("Barre : liste des discussions atteinte"); return; }
        performGlobalAction(GLOBAL_ACTION_BACK);
        log("Barre : retour vers la liste des discussions");
        handler.postDelayed(() -> backToList(tries + 1), 450);
    }

    private void ubarGmail() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.google.android.gm");
        if (i == null) { log("Barre : Gmail introuvable"); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            log("Barre : Gmail ouvert");
        } catch (Exception e) {
            log("Barre : Gmail n'a pas voulu s'ouvrir");
        }
    }

    private void ubarPhone() {
        if (ubarActive == 5 && prefs.getBoolean("phone_bar_recent", true)) { dialerGo(1); return; }
        if (prefs.getBoolean("phone_bar_recent", true)) {
            // ouverture directe du journal d'appels (onglet Récents) ; sinon on touche l'onglet
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.provider.CallLog.Calls.CONTENT_URI)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                log("Barre : journal d'appels ouvert");
                return;
            } catch (Exception ignored) { }
        }
        Intent i = new Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            log("Barre : téléphone ouvert");
        } catch (Exception e) {
            log("Barre : téléphone introuvable");
            return;
        }
        if (prefs.getBoolean("phone_bar_recent", true)) {
            // le bouton ouvre l'onglet Récents : on le touche une fois l'application installée à l'écran
            handler.postDelayed(() -> dialerGo(1), 800);
            handler.postDelayed(() -> dialerGo(1), 1400);
        }
    }

    private Paint strokePaint() {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(iconColor);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(2) + dp(1) / 3f);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        return p;
    }

    /** Avion en papier, comme l'icône Messages d'Instagram. */
    private void drawPlane(Canvas c, Rect g) {
        Paint p = strokePaint();
        int cx = g.centerX(), cy = g.centerY();
        float s = dp(13);
        Path tri = new Path();
        tri.moveTo(cx - s, cy - s * 0.25f);
        tri.lineTo(cx + s, cy - s);
        tri.lineTo(cx + s * 0.1f, cy + s);
        tri.close();
        c.drawPath(tri, p);
        Path fold = new Path();
        fold.moveTo(cx - s, cy - s * 0.25f);
        fold.lineTo(cx + s * 0.1f, cy + s * 0.2f);
        fold.lineTo(cx + s, cy - s);
        c.drawPath(fold, p);
    }

    /** Enveloppe, pour les messages du téléphone. */
    private void drawEnvelope(Canvas c, Rect g) {
        Paint p = strokePaint();
        int cx = g.centerX(), cy = g.centerY();
        float s = dp(12);
        c.drawRoundRect(cx - s, cy - s * 0.75f, cx + s, cy + s * 0.75f, dp(2), dp(2), p);
        Path v = new Path();
        v.moveTo(cx - s, cy - s * 0.75f);
        v.lineTo(cx, cy + s * 0.1f);
        v.lineTo(cx + s, cy - s * 0.75f);
        c.drawPath(v, p);
    }

    /** Combiné téléphonique (forme standard du téléphone), tracé en plein. */
    private void drawPhone(Canvas c, Rect g) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(iconColor);
        p.setStyle(Paint.Style.FILL);
        float s = dp(1) * 0.8f;                       // 24 unités = 19 dp
        float ox = g.centerX() - 12 * s, oy = g.centerY() - 12 * s;
        Path ph = new Path();
        ph.moveTo(ox + 6.620f * s, oy + 10.790f * s);
        ph.cubicTo(ox + 8.060f * s, oy + 13.620f * s, ox + 10.380f * s, oy + 15.930f * s, ox + 13.210f * s, oy + 17.380f * s);
        ph.lineTo(ox + 15.410f * s, oy + 15.180f * s);
        ph.cubicTo(ox + 15.680f * s, oy + 14.910f * s, ox + 16.080f * s, oy + 14.820f * s, ox + 16.430f * s, oy + 14.940f * s);
        ph.cubicTo(ox + 17.550f * s, oy + 15.310f * s, ox + 18.760f * s, oy + 15.510f * s, ox + 20.000f * s, oy + 15.510f * s);
        ph.cubicTo(ox + 20.550f * s, oy + 15.510f * s, ox + 21.000f * s, oy + 15.960f * s, ox + 21.000f * s, oy + 16.510f * s);
        ph.lineTo(ox + 21.000f * s, oy + 20.000f * s);
        ph.cubicTo(ox + 21.000f * s, oy + 20.550f * s, ox + 20.550f * s, oy + 21.000f * s, ox + 20.000f * s, oy + 21.000f * s);
        ph.cubicTo(ox + 10.610f * s, oy + 21.000f * s, ox + 3.000f * s, oy + 13.390f * s, ox + 3.000f * s, oy + 4.000f * s);
        ph.cubicTo(ox + 3.000f * s, oy + 3.450f * s, ox + 3.450f * s, oy + 3.000f * s, ox + 4.000f * s, oy + 3.000f * s);
        ph.lineTo(ox + 7.500f * s, oy + 3.000f * s);
        ph.cubicTo(ox + 8.050f * s, oy + 3.000f * s, ox + 8.500f * s, oy + 3.450f * s, ox + 8.500f * s, oy + 4.000f * s);
        ph.cubicTo(ox + 8.500f * s, oy + 5.250f * s, ox + 8.700f * s, oy + 6.450f * s, ox + 9.070f * s, oy + 7.570f * s);
        ph.cubicTo(ox + 9.180f * s, oy + 7.920f * s, ox + 9.100f * s, oy + 8.310f * s, ox + 8.820f * s, oy + 8.590f * s);
        ph.lineTo(ox + 6.620f * s, oy + 10.790f * s);
        ph.close();
        c.drawPath(ph, p);
    }

    /** Icône Phosphor (viewBox 256), dessinée en plein, centrée dans sa case. */
    private void fillIcon(Canvas c, Rect g, Path p) {
        fillIcon(c, g, p, 24);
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

    private Path phos_chat() {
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

    private Path phos_plane() {
        Path p = new Path();
        p.moveTo(227.32f, 28.68f);
        p.cubicTo(223.22f, 24.59f, 217.23f, 23.03f, 211.66f, 24.60f);
        p.lineTo(211.51f, 24.60f);
        p.lineTo(19.57f, 82.84f);
        p.cubicTo(13.19f, 84.68f, 8.61f, 90.27f, 8.06f, 96.88f);
        p.cubicTo(7.50f, 103.50f, 11.09f, 109.77f, 17.08f, 112.64f);
        p.lineTo(102.00f, 154.00f);
        p.lineTo(143.30f, 238.87f);
        p.cubicTo(145.92f, 244.47f, 151.56f, 248.03f, 157.74f, 248.00f);
        p.cubicTo(158.20f, 248.00f, 158.66f, 247.98f, 159.12f, 247.94f);
        p.cubicTo(165.73f, 247.40f, 171.32f, 242.81f, 173.12f, 236.43f);
        p.lineTo(231.32f, 44.49f);
        p.cubicTo(231.32f, 44.44f, 231.32f, 44.39f, 231.32f, 44.34f);
        p.cubicTo(232.91f, 38.78f, 231.39f, 32.79f, 227.32f, 28.68f);
        p.close();
        p.moveTo(157.83f, 231.85f);
        p.lineTo(157.78f, 231.99f);
        p.lineTo(157.78f, 231.92f);
        p.lineTo(117.72f, 149.62f);
        p.lineTo(165.72f, 101.62f);
        p.cubicTo(168.71f, 98.47f, 168.64f, 93.52f, 165.58f, 90.45f);
        p.cubicTo(162.51f, 87.39f, 157.56f, 87.32f, 154.41f, 90.31f);
        p.lineTo(106.41f, 138.31f);
        p.lineTo(24.08f, 98.25f);
        p.lineTo(24.01f, 98.25f);
        p.lineTo(24.15f, 98.25f);
        p.lineTo(216.00f, 40.00f);
        p.close();
        return p;
    }

    private Path phos_mail() {
        Path p = new Path();
        p.moveTo(224.00f, 48.00f);
        p.lineTo(32.00f, 48.00f);
        p.cubicTo(27.58f, 48.00f, 24.00f, 51.58f, 24.00f, 56.00f);
        p.lineTo(24.00f, 192.00f);
        p.cubicTo(24.00f, 200.84f, 31.16f, 208.00f, 40.00f, 208.00f);
        p.lineTo(216.00f, 208.00f);
        p.cubicTo(224.84f, 208.00f, 232.00f, 200.84f, 232.00f, 192.00f);
        p.lineTo(232.00f, 56.00f);
        p.cubicTo(232.00f, 51.58f, 228.42f, 48.00f, 224.00f, 48.00f);
        p.close();
        p.moveTo(203.43f, 64.00f);
        p.lineTo(128.00f, 133.15f);
        p.lineTo(52.57f, 64.00f);
        p.close();
        p.moveTo(216.00f, 192.00f);
        p.lineTo(40.00f, 192.00f);
        p.lineTo(40.00f, 74.19f);
        p.lineTo(122.59f, 149.90f);
        p.cubicTo(125.65f, 152.71f, 130.35f, 152.71f, 133.41f, 149.90f);
        p.lineTo(216.00f, 74.19f);
        p.lineTo(216.00f, 192.00f);
        p.close();
        return p;
    }

    private Path phos_phone() {
        Path p = new Path();
        p.moveTo(222.37f, 158.46f);
        p.lineTo(175.26f, 137.35f);
        p.lineTo(175.13f, 137.29f);
        p.cubicTo(170.16f, 135.16f, 164.46f, 135.69f, 159.96f, 138.69f);
        p.cubicTo(159.70f, 138.86f, 159.45f, 139.05f, 159.21f, 139.25f);
        p.lineTo(134.87f, 160.00f);
        p.cubicTo(119.45f, 152.51f, 103.53f, 136.71f, 96.04f, 121.49f);
        p.lineTo(116.82f, 96.78f);
        p.cubicTo(117.02f, 96.53f, 117.21f, 96.28f, 117.39f, 96.01f);
        p.cubicTo(120.32f, 91.53f, 120.82f, 85.87f, 118.71f, 80.95f);
        p.lineTo(118.71f, 80.83f);
        p.lineTo(97.54f, 33.64f);
        p.cubicTo(94.72f, 27.13f, 87.96f, 23.26f, 80.92f, 24.12f);
        p.cubicTo(52.89f, 27.81f, 31.95f, 51.73f, 32.00f, 80.00f);
        p.cubicTo(32.00f, 159.40f, 96.60f, 224.00f, 176.00f, 224.00f);
        p.cubicTo(204.27f, 224.05f, 228.19f, 203.11f, 231.88f, 175.08f);
        p.cubicTo(232.74f, 168.05f, 228.87f, 161.28f, 222.37f, 158.46f);
        p.close();
        p.moveTo(176.00f, 208.00f);
        p.cubicTo(105.34f, 207.92f, 48.08f, 150.66f, 48.00f, 80.00f);
        p.cubicTo(47.92f, 59.80f, 62.85f, 42.68f, 82.87f, 40.00f);
        p.cubicTo(82.87f, 40.04f, 82.87f, 40.08f, 82.87f, 40.12f);
        p.lineTo(103.87f, 87.12f);
        p.lineTo(83.20f, 111.86f);
        p.cubicTo(82.99f, 112.10f, 82.80f, 112.36f, 82.63f, 112.63f);
        p.cubicTo(79.57f, 117.33f, 79.19f, 123.28f, 81.63f, 128.33f);
        p.cubicTo(90.69f, 146.86f, 109.36f, 165.39f, 128.09f, 174.44f);
        p.cubicTo(133.17f, 176.86f, 139.16f, 176.42f, 143.84f, 173.30f);
        p.cubicTo(144.10f, 173.13f, 144.34f, 172.94f, 144.58f, 172.74f);
        p.lineTo(168.89f, 152.00f);
        p.lineTo(215.89f, 173.05f);
        p.lineTo(215.89f, 173.05f);
        p.cubicTo(215.89f, 173.05f, 215.97f, 173.05f, 216.00f, 173.05f);
        p.cubicTo(213.35f, 193.10f, 196.23f, 208.07f, 176.00f, 208.00f);
        p.close();
        return p;
    }

    /** Haut du Téléphone : trois boutons (Clavier, Récents, Contacts) comme la barre du bas. */
    private Rect ptopRect() {
        int st = 0;
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (id > 0) st = getResources().getDimensionPixelSize(id);
        return new Rect(0, st, dp(168), st + dp(prefs.getInt("phone_top_h", 66)));   // hauteur réglable
    }

    private void drawPhoneTop(Canvas c, Rect g) {
        Paint bg = new Paint();
        bg.setColor(hexPref("phone_col", "#000000"));
        c.drawRect(g, bg);
        float w = g.width() / 3f;
        int size = prefs.getInt("phone_icon", 30);
        for (int i = 0; i < 3; i++) {
            Rect cell = new Rect((int) (g.left + i * w), g.top, (int) (g.left + (i + 1) * w), g.bottom);
            iconColor = 0xFFE4E6EB;
            fillIcon(c, cell, i == 0 ? phos_top_keypad() : i == 1 ? phos_top_recents() : phos_top_contacts(), size);
        }
        iconColor = 0xFFFFFFFF;
    }

    private void phoneTopTap(float x) {
        dialerGo(Math.max(0, Math.min(2, (int) (x / dp(56)))));   // 0 Clavier, 1 Récents, 2 Contacts
    }

    private void tapXY(float x, float y) {
        Path p = new Path();
        p.moveTo(x, y);
        p.lineTo(x + 1, y);
        dispatchGesture(new GestureDescription.Builder().addStroke(
                new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }

    /** Ouvre l'onglet du Téléphone : 0 Clavier, 1 Récents, 2 Contacts. */
    private void dialerGo(int t) {
        long now = SystemClock.uptimeMillis();
        if (now - phoneTabTime < 400) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        String[][] labels = {
                {"Clavier", "Keypad", "Dialpad"},
                {"Récents", "Recents", "Journal des appels", "Call log"},
                {"Contacts"}};
        for (String label : labels[t]) {
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(label)) {
                if (!n.isVisibleToUser()) continue;
                phoneTabTime = now;
                AccessibilityNodeInfo c = clickableNode(n);
                if (c != null && c.isClickable() && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
                // pas de parent cliquable : on touche le libellé lui-même
                Rect r = bounds(n);
                if (!r.isEmpty()) { tapXY(r.centerX(), r.centerY()); return; }
            }
        }
        log("Téléphone : onglet « " + labels[t][0] + " » introuvable");
    }

    private Path phos_top_keypad() {
        Path p = new Path();
        p.moveTo(80.00f, 48.00f);
        p.cubicTo(80.00f, 56.84f, 72.84f, 64.00f, 64.00f, 64.00f);
        p.cubicTo(55.16f, 64.00f, 48.00f, 56.84f, 48.00f, 48.00f);
        p.cubicTo(48.00f, 39.16f, 55.16f, 32.00f, 64.00f, 32.00f);
        p.cubicTo(72.84f, 32.00f, 80.00f, 39.16f, 80.00f, 48.00f);
        p.close();
        p.moveTo(128.00f, 32.00f);
        p.cubicTo(119.16f, 32.00f, 112.00f, 39.16f, 112.00f, 48.00f);
        p.cubicTo(112.00f, 56.84f, 119.16f, 64.00f, 128.00f, 64.00f);
        p.cubicTo(136.84f, 64.00f, 144.00f, 56.84f, 144.00f, 48.00f);
        p.cubicTo(144.00f, 39.16f, 136.84f, 32.00f, 128.00f, 32.00f);
        p.close();
        p.moveTo(192.00f, 64.00f);
        p.cubicTo(200.84f, 64.00f, 208.00f, 56.84f, 208.00f, 48.00f);
        p.cubicTo(208.00f, 39.16f, 200.84f, 32.00f, 192.00f, 32.00f);
        p.cubicTo(183.16f, 32.00f, 176.00f, 39.16f, 176.00f, 48.00f);
        p.cubicTo(176.00f, 56.84f, 183.16f, 64.00f, 192.00f, 64.00f);
        p.close();
        p.moveTo(64.00f, 88.00f);
        p.cubicTo(55.16f, 88.00f, 48.00f, 95.16f, 48.00f, 104.00f);
        p.cubicTo(48.00f, 112.84f, 55.16f, 120.00f, 64.00f, 120.00f);
        p.cubicTo(72.84f, 120.00f, 80.00f, 112.84f, 80.00f, 104.00f);
        p.cubicTo(80.00f, 95.16f, 72.84f, 88.00f, 64.00f, 88.00f);
        p.close();
        p.moveTo(128.00f, 88.00f);
        p.cubicTo(119.16f, 88.00f, 112.00f, 95.16f, 112.00f, 104.00f);
        p.cubicTo(112.00f, 112.84f, 119.16f, 120.00f, 128.00f, 120.00f);
        p.cubicTo(136.84f, 120.00f, 144.00f, 112.84f, 144.00f, 104.00f);
        p.cubicTo(144.00f, 95.16f, 136.84f, 88.00f, 128.00f, 88.00f);
        p.close();
        p.moveTo(192.00f, 88.00f);
        p.cubicTo(183.16f, 88.00f, 176.00f, 95.16f, 176.00f, 104.00f);
        p.cubicTo(176.00f, 112.84f, 183.16f, 120.00f, 192.00f, 120.00f);
        p.cubicTo(200.84f, 120.00f, 208.00f, 112.84f, 208.00f, 104.00f);
        p.cubicTo(208.00f, 95.16f, 200.84f, 88.00f, 192.00f, 88.00f);
        p.close();
        p.moveTo(64.00f, 144.00f);
        p.cubicTo(55.16f, 144.00f, 48.00f, 151.16f, 48.00f, 160.00f);
        p.cubicTo(48.00f, 168.84f, 55.16f, 176.00f, 64.00f, 176.00f);
        p.cubicTo(72.84f, 176.00f, 80.00f, 168.84f, 80.00f, 160.00f);
        p.cubicTo(80.00f, 151.16f, 72.84f, 144.00f, 64.00f, 144.00f);
        p.close();
        p.moveTo(128.00f, 144.00f);
        p.cubicTo(119.16f, 144.00f, 112.00f, 151.16f, 112.00f, 160.00f);
        p.cubicTo(112.00f, 168.84f, 119.16f, 176.00f, 128.00f, 176.00f);
        p.cubicTo(136.84f, 176.00f, 144.00f, 168.84f, 144.00f, 160.00f);
        p.cubicTo(144.00f, 151.16f, 136.84f, 144.00f, 128.00f, 144.00f);
        p.close();
        p.moveTo(128.00f, 200.00f);
        p.cubicTo(119.16f, 200.00f, 112.00f, 207.16f, 112.00f, 216.00f);
        p.cubicTo(112.00f, 224.84f, 119.16f, 232.00f, 128.00f, 232.00f);
        p.cubicTo(136.84f, 232.00f, 144.00f, 224.84f, 144.00f, 216.00f);
        p.cubicTo(144.00f, 207.16f, 136.84f, 200.00f, 128.00f, 200.00f);
        p.close();
        p.moveTo(192.00f, 144.00f);
        p.cubicTo(183.16f, 144.00f, 176.00f, 151.16f, 176.00f, 160.00f);
        p.cubicTo(176.00f, 168.84f, 183.16f, 176.00f, 192.00f, 176.00f);
        p.cubicTo(200.84f, 176.00f, 208.00f, 168.84f, 208.00f, 160.00f);
        p.cubicTo(208.00f, 151.16f, 200.84f, 144.00f, 192.00f, 144.00f);
        p.close();
        return p;
    }

    private Path phos_top_recents() {
        Path p = new Path();
        p.moveTo(136.00f, 80.00f);
        p.lineTo(136.00f, 123.47f);
        p.lineTo(172.12f, 145.14f);
        p.cubicTo(175.91f, 147.42f, 177.14f, 152.33f, 174.86f, 156.12f);
        p.cubicTo(172.58f, 159.91f, 167.67f, 161.14f, 163.88f, 158.86f);
        p.lineTo(123.88f, 134.86f);
        p.cubicTo(121.47f, 133.41f, 120.00f, 130.81f, 120.00f, 128.00f);
        p.lineTo(120.00f, 80.00f);
        p.cubicTo(120.00f, 75.58f, 123.58f, 72.00f, 128.00f, 72.00f);
        p.cubicTo(132.42f, 72.00f, 136.00f, 75.58f, 136.00f, 80.00f);
        p.close();
        p.moveTo(128.00f, 32.00f);
        p.cubicTo(102.51f, 31.94f, 78.05f, 42.07f, 60.08f, 60.15f);
        p.cubicTo(52.81f, 67.51f, 46.35f, 74.59f, 40.00f, 82.00f);
        p.lineTo(40.00f, 64.00f);
        p.cubicTo(40.00f, 59.58f, 36.42f, 56.00f, 32.00f, 56.00f);
        p.cubicTo(27.58f, 56.00f, 24.00f, 59.58f, 24.00f, 64.00f);
        p.lineTo(24.00f, 104.00f);
        p.cubicTo(24.00f, 108.42f, 27.58f, 112.00f, 32.00f, 112.00f);
        p.lineTo(72.00f, 112.00f);
        p.cubicTo(76.42f, 112.00f, 80.00f, 108.42f, 80.00f, 104.00f);
        p.cubicTo(80.00f, 99.58f, 76.42f, 96.00f, 72.00f, 96.00f);
        p.lineTo(49.00f, 96.00f);
        p.cubicTo(56.15f, 87.58f, 63.27f, 79.65f, 71.39f, 71.43f);
        p.cubicTo(102.42f, 40.40f, 152.65f, 40.16f, 183.98f, 70.89f);
        p.cubicTo(215.31f, 101.62f, 216.03f, 151.84f, 185.61f, 183.47f);
        p.cubicTo(155.18f, 215.09f, 104.96f, 216.30f, 73.05f, 186.18f);
        p.cubicTo(69.84f, 183.14f, 64.77f, 183.29f, 61.73f, 186.50f);
        p.cubicTo(58.69f, 189.71f, 58.84f, 194.78f, 62.05f, 197.82f);
        p.cubicTo(93.39f, 227.40f, 140.61f, 232.46f, 177.52f, 210.21f);
        p.cubicTo(214.42f, 187.95f, 231.97f, 143.82f, 220.43f, 102.30f);
        p.cubicTo(208.90f, 60.77f, 171.10f, 32.03f, 128.00f, 32.00f);
        p.close();
        return p;
    }

    private Path phos_top_contacts() {
        Path p = new Path();
        p.moveTo(83.19f, 174.40f);
        p.cubicTo(84.89f, 175.68f, 87.02f, 176.22f, 89.13f, 175.92f);
        p.cubicTo(91.23f, 175.62f, 93.13f, 174.50f, 94.40f, 172.80f);
        p.cubicTo(104.22f, 159.71f, 119.63f, 152.00f, 136.00f, 152.00f);
        p.cubicTo(152.37f, 152.00f, 167.78f, 159.71f, 177.60f, 172.80f);
        p.cubicTo(180.25f, 176.33f, 185.27f, 177.05f, 188.80f, 174.40f);
        p.cubicTo(192.33f, 171.75f, 193.05f, 166.73f, 190.40f, 163.20f);
        p.cubicTo(183.32f, 153.70f, 173.87f, 146.22f, 163.00f, 141.51f);
        p.cubicTo(175.19f, 130.38f, 179.29f, 112.90f, 173.32f, 97.51f);
        p.cubicTo(167.35f, 82.11f, 152.54f, 71.97f, 136.03f, 71.97f);
        p.cubicTo(119.52f, 71.97f, 104.71f, 82.11f, 98.74f, 97.51f);
        p.cubicTo(92.77f, 112.90f, 96.87f, 130.38f, 109.06f, 141.51f);
        p.cubicTo(98.17f, 146.22f, 88.70f, 153.69f, 81.60f, 163.20f);
        p.cubicTo(78.95f, 166.73f, 79.66f, 171.75f, 83.19f, 174.40f);
        p.close();
        p.moveTo(112.00f, 112.00f);
        p.cubicTo(112.00f, 98.75f, 122.75f, 88.00f, 136.00f, 88.00f);
        p.cubicTo(149.25f, 88.00f, 160.00f, 98.75f, 160.00f, 112.00f);
        p.cubicTo(160.00f, 125.25f, 149.25f, 136.00f, 136.00f, 136.00f);
        p.cubicTo(122.75f, 136.00f, 112.00f, 125.25f, 112.00f, 112.00f);
        p.close();
        p.moveTo(208.00f, 24.00f);
        p.lineTo(64.00f, 24.00f);
        p.cubicTo(55.16f, 24.00f, 48.00f, 31.16f, 48.00f, 40.00f);
        p.lineTo(48.00f, 64.00f);
        p.lineTo(32.00f, 64.00f);
        p.cubicTo(27.58f, 64.00f, 24.00f, 67.58f, 24.00f, 72.00f);
        p.cubicTo(24.00f, 76.42f, 27.58f, 80.00f, 32.00f, 80.00f);
        p.lineTo(48.00f, 80.00f);
        p.lineTo(48.00f, 120.00f);
        p.lineTo(32.00f, 120.00f);
        p.cubicTo(27.58f, 120.00f, 24.00f, 123.58f, 24.00f, 128.00f);
        p.cubicTo(24.00f, 132.42f, 27.58f, 136.00f, 32.00f, 136.00f);
        p.lineTo(48.00f, 136.00f);
        p.lineTo(48.00f, 176.00f);
        p.lineTo(32.00f, 176.00f);
        p.cubicTo(27.58f, 176.00f, 24.00f, 179.58f, 24.00f, 184.00f);
        p.cubicTo(24.00f, 188.42f, 27.58f, 192.00f, 32.00f, 192.00f);
        p.lineTo(48.00f, 192.00f);
        p.lineTo(48.00f, 216.00f);
        p.cubicTo(48.00f, 224.84f, 55.16f, 232.00f, 64.00f, 232.00f);
        p.lineTo(208.00f, 232.00f);
        p.cubicTo(216.84f, 232.00f, 224.00f, 224.84f, 224.00f, 216.00f);
        p.lineTo(224.00f, 40.00f);
        p.cubicTo(224.00f, 31.16f, 216.84f, 24.00f, 208.00f, 24.00f);
        p.close();
        p.moveTo(208.00f, 216.00f);
        p.lineTo(64.00f, 216.00f);
        p.lineTo(64.00f, 40.00f);
        p.lineTo(208.00f, 40.00f);
        p.close();
        return p;
    }


    private Path phos_wa() {
        Path p = new Path();
        p.moveTo(187.58f, 144.84f);
        p.lineTo(155.58f, 128.84f);
        p.cubicTo(153.02f, 127.56f, 149.96f, 127.75f, 147.58f, 129.34f);
        p.lineTo(132.89f, 139.14f);
        p.cubicTo(126.15f, 135.43f, 120.60f, 129.88f, 116.89f, 123.14f);
        p.lineTo(126.69f, 108.45f);
        p.cubicTo(128.28f, 106.07f, 128.47f, 103.01f, 127.19f, 100.45f);
        p.lineTo(111.19f, 68.45f);
        p.cubicTo(109.84f, 65.72f, 107.05f, 63.99f, 104.00f, 64.00f);
        p.cubicTo(81.91f, 64.00f, 64.00f, 81.91f, 64.00f, 104.00f);
        p.cubicTo(64.06f, 152.58f, 103.42f, 191.94f, 152.00f, 192.00f);
        p.cubicTo(174.09f, 192.00f, 192.00f, 174.09f, 192.00f, 152.00f);
        p.cubicTo(192.00f, 148.97f, 190.29f, 146.20f, 187.58f, 144.84f);
        p.close();
        p.moveTo(152.00f, 176.00f);
        p.cubicTo(112.25f, 175.96f, 80.04f, 143.75f, 80.00f, 104.00f);
        p.cubicTo(80.00f, 92.56f, 88.07f, 82.71f, 99.29f, 80.46f);
        p.lineTo(110.77f, 103.46f);
        p.lineTo(101.00f, 118.00f);
        p.cubicTo(99.52f, 120.22f, 99.24f, 123.04f, 100.27f, 125.51f);
        p.cubicTo(105.99f, 139.11f, 116.82f, 149.94f, 130.42f, 155.66f);
        p.cubicTo(132.90f, 156.73f, 135.75f, 156.48f, 138.00f, 155.00f);
        p.lineTo(152.61f, 145.26f);
        p.lineTo(175.61f, 156.74f);
        p.cubicTo(173.35f, 167.97f, 163.46f, 176.04f, 152.00f, 176.00f);
        p.close();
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

    private Path phos_ig() {
        Path p = new Path();
        p.moveTo(128.00f, 80.00f);
        p.cubicTo(101.49f, 80.00f, 80.00f, 101.49f, 80.00f, 128.00f);
        p.cubicTo(80.00f, 154.51f, 101.49f, 176.00f, 128.00f, 176.00f);
        p.cubicTo(154.51f, 176.00f, 176.00f, 154.51f, 176.00f, 128.00f);
        p.cubicTo(175.97f, 101.50f, 154.50f, 80.03f, 128.00f, 80.00f);
        p.close();
        p.moveTo(128.00f, 160.00f);
        p.cubicTo(110.33f, 160.00f, 96.00f, 145.67f, 96.00f, 128.00f);
        p.cubicTo(96.00f, 110.33f, 110.33f, 96.00f, 128.00f, 96.00f);
        p.cubicTo(145.67f, 96.00f, 160.00f, 110.33f, 160.00f, 128.00f);
        p.cubicTo(160.00f, 145.67f, 145.67f, 160.00f, 128.00f, 160.00f);
        p.close();
        p.moveTo(176.00f, 24.00f);
        p.lineTo(80.00f, 24.00f);
        p.cubicTo(49.09f, 24.03f, 24.03f, 49.09f, 24.00f, 80.00f);
        p.lineTo(24.00f, 176.00f);
        p.cubicTo(24.03f, 206.91f, 49.09f, 231.97f, 80.00f, 232.00f);
        p.lineTo(176.00f, 232.00f);
        p.cubicTo(206.91f, 231.97f, 231.97f, 206.91f, 232.00f, 176.00f);
        p.lineTo(232.00f, 80.00f);
        p.cubicTo(231.97f, 49.09f, 206.91f, 24.03f, 176.00f, 24.00f);
        p.close();
        p.moveTo(216.00f, 176.00f);
        p.cubicTo(216.00f, 198.09f, 198.09f, 216.00f, 176.00f, 216.00f);
        p.lineTo(80.00f, 216.00f);
        p.cubicTo(57.91f, 216.00f, 40.00f, 198.09f, 40.00f, 176.00f);
        p.lineTo(40.00f, 80.00f);
        p.cubicTo(40.00f, 57.91f, 57.91f, 40.00f, 80.00f, 40.00f);
        p.lineTo(176.00f, 40.00f);
        p.cubicTo(198.09f, 40.00f, 216.00f, 57.91f, 216.00f, 80.00f);
        p.close();
        p.moveTo(192.00f, 76.00f);
        p.cubicTo(192.00f, 82.63f, 186.63f, 88.00f, 180.00f, 88.00f);
        p.cubicTo(173.37f, 88.00f, 168.00f, 82.63f, 168.00f, 76.00f);
        p.cubicTo(168.00f, 69.37f, 173.37f, 64.00f, 180.00f, 64.00f);
        p.cubicTo(186.63f, 64.00f, 192.00f, 69.37f, 192.00f, 76.00f);
        p.close();
        return p;
    }

    private Path phos_sms() {
        Path p = new Path();
        p.moveTo(140.00f, 128.00f);
        p.cubicTo(140.00f, 134.63f, 134.63f, 140.00f, 128.00f, 140.00f);
        p.cubicTo(121.37f, 140.00f, 116.00f, 134.63f, 116.00f, 128.00f);
        p.cubicTo(116.00f, 121.37f, 121.37f, 116.00f, 128.00f, 116.00f);
        p.cubicTo(134.63f, 116.00f, 140.00f, 121.37f, 140.00f, 128.00f);
        p.close();
        p.moveTo(84.00f, 116.00f);
        p.cubicTo(77.37f, 116.00f, 72.00f, 121.37f, 72.00f, 128.00f);
        p.cubicTo(72.00f, 134.63f, 77.37f, 140.00f, 84.00f, 140.00f);
        p.cubicTo(90.63f, 140.00f, 96.00f, 134.63f, 96.00f, 128.00f);
        p.cubicTo(96.00f, 121.37f, 90.63f, 116.00f, 84.00f, 116.00f);
        p.close();
        p.moveTo(172.00f, 116.00f);
        p.cubicTo(165.37f, 116.00f, 160.00f, 121.37f, 160.00f, 128.00f);
        p.cubicTo(160.00f, 134.63f, 165.37f, 140.00f, 172.00f, 140.00f);
        p.cubicTo(178.63f, 140.00f, 184.00f, 134.63f, 184.00f, 128.00f);
        p.cubicTo(184.00f, 121.37f, 178.63f, 116.00f, 172.00f, 116.00f);
        p.close();
        p.moveTo(232.00f, 128.00f);
        p.cubicTo(232.01f, 164.52f, 212.86f, 198.37f, 181.55f, 217.18f);
        p.cubicTo(150.24f, 235.98f, 111.36f, 236.99f, 79.12f, 219.82f);
        p.lineTo(45.07f, 231.17f);
        p.cubicTo(39.32f, 233.09f, 32.98f, 231.59f, 28.69f, 227.31f);
        p.cubicTo(24.41f, 223.02f, 22.91f, 216.68f, 24.83f, 210.93f);
        p.lineTo(36.18f, 176.88f);
        p.cubicTo(15.86f, 138.67f, 21.32f, 91.88f, 49.89f, 59.37f);
        p.cubicTo(78.47f, 26.87f, 124.18f, 15.46f, 164.67f, 30.72f);
        p.cubicTo(205.17f, 45.98f, 231.98f, 84.73f, 232.00f, 128.00f);
        p.close();
        p.moveTo(216.00f, 128.00f);
        p.cubicTo(215.99f, 91.00f, 192.84f, 57.96f, 158.07f, 45.32f);
        p.cubicTo(123.30f, 32.68f, 84.34f, 43.14f, 60.57f, 71.49f);
        p.cubicTo(36.80f, 99.84f, 33.30f, 140.03f, 51.81f, 172.06f);
        p.cubicTo(52.96f, 174.04f, 53.20f, 176.43f, 52.47f, 178.60f);
        p.lineTo(40.00f, 216.00f);
        p.lineTo(77.40f, 203.53f);
        p.cubicTo(78.21f, 203.25f, 79.07f, 203.11f, 79.93f, 203.11f);
        p.cubicTo(81.34f, 203.11f, 82.71f, 203.48f, 83.93f, 204.19f);
        p.cubicTo(111.16f, 219.94f, 144.73f, 219.96f, 171.97f, 204.25f);
        p.cubicTo(199.22f, 188.53f, 216.01f, 159.46f, 216.00f, 128.00f);
        p.close();
        return p;
    }

    private Path phos_gmail() {
        Path p = new Path();
        p.moveTo(224.00f, 48.00f);
        p.lineTo(32.00f, 48.00f);
        p.cubicTo(27.58f, 48.00f, 24.00f, 51.58f, 24.00f, 56.00f);
        p.lineTo(24.00f, 192.00f);
        p.cubicTo(24.00f, 200.84f, 31.16f, 208.00f, 40.00f, 208.00f);
        p.lineTo(216.00f, 208.00f);
        p.cubicTo(224.84f, 208.00f, 232.00f, 200.84f, 232.00f, 192.00f);
        p.lineTo(232.00f, 56.00f);
        p.cubicTo(232.00f, 51.58f, 228.42f, 48.00f, 224.00f, 48.00f);
        p.close();
        p.moveTo(203.43f, 64.00f);
        p.lineTo(128.00f, 133.15f);
        p.lineTo(52.57f, 64.00f);
        p.close();
        p.moveTo(216.00f, 192.00f);
        p.lineTo(40.00f, 192.00f);
        p.lineTo(40.00f, 74.19f);
        p.lineTo(122.59f, 149.90f);
        p.cubicTo(125.65f, 152.71f, 130.35f, 152.71f, 133.41f, 149.90f);
        p.lineTo(216.00f, 74.19f);
        p.lineTo(216.00f, 192.00f);
        p.close();
        return p;
    }

    private Path phos_agenda() {
        Path p = new Path();
        p.moveTo(208.00f, 32.00f);
        p.lineTo(184.00f, 32.00f);
        p.lineTo(184.00f, 24.00f);
        p.cubicTo(184.00f, 19.58f, 180.42f, 16.00f, 176.00f, 16.00f);
        p.cubicTo(171.58f, 16.00f, 168.00f, 19.58f, 168.00f, 24.00f);
        p.lineTo(168.00f, 32.00f);
        p.lineTo(88.00f, 32.00f);
        p.lineTo(88.00f, 24.00f);
        p.cubicTo(88.00f, 19.58f, 84.42f, 16.00f, 80.00f, 16.00f);
        p.cubicTo(75.58f, 16.00f, 72.00f, 19.58f, 72.00f, 24.00f);
        p.lineTo(72.00f, 32.00f);
        p.lineTo(48.00f, 32.00f);
        p.cubicTo(39.16f, 32.00f, 32.00f, 39.16f, 32.00f, 48.00f);
        p.lineTo(32.00f, 208.00f);
        p.cubicTo(32.00f, 216.84f, 39.16f, 224.00f, 48.00f, 224.00f);
        p.lineTo(208.00f, 224.00f);
        p.cubicTo(216.84f, 224.00f, 224.00f, 216.84f, 224.00f, 208.00f);
        p.lineTo(224.00f, 48.00f);
        p.cubicTo(224.00f, 39.16f, 216.84f, 32.00f, 208.00f, 32.00f);
        p.close();
        p.moveTo(72.00f, 48.00f);
        p.lineTo(72.00f, 56.00f);
        p.cubicTo(72.00f, 60.42f, 75.58f, 64.00f, 80.00f, 64.00f);
        p.cubicTo(84.42f, 64.00f, 88.00f, 60.42f, 88.00f, 56.00f);
        p.lineTo(88.00f, 48.00f);
        p.lineTo(168.00f, 48.00f);
        p.lineTo(168.00f, 56.00f);
        p.cubicTo(168.00f, 60.42f, 171.58f, 64.00f, 176.00f, 64.00f);
        p.cubicTo(180.42f, 64.00f, 184.00f, 60.42f, 184.00f, 56.00f);
        p.lineTo(184.00f, 48.00f);
        p.lineTo(208.00f, 48.00f);
        p.lineTo(208.00f, 80.00f);
        p.lineTo(48.00f, 80.00f);
        p.lineTo(48.00f, 48.00f);
        p.close();
        p.moveTo(208.00f, 208.00f);
        p.lineTo(48.00f, 208.00f);
        p.lineTo(48.00f, 96.00f);
        p.lineTo(208.00f, 96.00f);
        p.lineTo(208.00f, 208.00f);
        p.close();
        return p;
    }

    private Path phos_fb() {
        Path p = new Path();
        p.moveTo(128.00f, 24.00f);
        p.cubicTo(70.56f, 24.00f, 24.00f, 70.56f, 24.00f, 128.00f);
        p.cubicTo(24.00f, 185.44f, 70.56f, 232.00f, 128.00f, 232.00f);
        p.cubicTo(185.44f, 232.00f, 232.00f, 185.44f, 232.00f, 128.00f);
        p.cubicTo(231.94f, 70.59f, 185.41f, 24.06f, 128.00f, 24.00f);
        p.close();
        p.moveTo(136.00f, 215.63f);
        p.lineTo(136.00f, 152.00f);
        p.lineTo(160.00f, 152.00f);
        p.cubicTo(164.42f, 152.00f, 168.00f, 148.42f, 168.00f, 144.00f);
        p.cubicTo(168.00f, 139.58f, 164.42f, 136.00f, 160.00f, 136.00f);
        p.lineTo(136.00f, 136.00f);
        p.lineTo(136.00f, 112.00f);
        p.cubicTo(136.00f, 103.16f, 143.16f, 96.00f, 152.00f, 96.00f);
        p.lineTo(168.00f, 96.00f);
        p.cubicTo(172.42f, 96.00f, 176.00f, 92.42f, 176.00f, 88.00f);
        p.cubicTo(176.00f, 83.58f, 172.42f, 80.00f, 168.00f, 80.00f);
        p.lineTo(152.00f, 80.00f);
        p.cubicTo(134.33f, 80.00f, 120.00f, 94.33f, 120.00f, 112.00f);
        p.lineTo(120.00f, 136.00f);
        p.lineTo(96.00f, 136.00f);
        p.cubicTo(91.58f, 136.00f, 88.00f, 139.58f, 88.00f, 144.00f);
        p.cubicTo(88.00f, 148.42f, 91.58f, 152.00f, 96.00f, 152.00f);
        p.lineTo(120.00f, 152.00f);
        p.lineTo(120.00f, 215.63f);
        p.cubicTo(73.15f, 211.35f, 37.95f, 170.99f, 40.09f, 123.99f);
        p.cubicTo(42.23f, 76.99f, 80.96f, 39.99f, 128.00f, 39.99f);
        p.cubicTo(175.04f, 39.99f, 213.77f, 76.99f, 215.91f, 123.99f);
        p.cubicTo(218.05f, 170.99f, 182.85f, 211.35f, 136.00f, 215.63f);
        p.close();
        return p;
    }

    private Path phos_messenger() {
        Path p = new Path();
        p.moveTo(181.66f, 106.34f);
        p.cubicTo(183.16f, 107.84f, 184.01f, 109.88f, 184.01f, 112.00f);
        p.cubicTo(184.01f, 114.12f, 183.16f, 116.16f, 181.66f, 117.66f);
        p.lineTo(149.66f, 149.66f);
        p.cubicTo(148.16f, 151.16f, 146.12f, 152.01f, 144.00f, 152.01f);
        p.cubicTo(141.88f, 152.01f, 139.84f, 151.16f, 138.34f, 149.66f);
        p.lineTo(112.00f, 123.31f);
        p.lineTo(85.66f, 149.66f);
        p.cubicTo(82.53f, 152.79f, 77.47f, 152.79f, 74.34f, 149.66f);
        p.cubicTo(71.21f, 146.53f, 71.21f, 141.47f, 74.34f, 138.34f);
        p.lineTo(106.34f, 106.34f);
        p.cubicTo(107.84f, 104.84f, 109.88f, 103.99f, 112.00f, 103.99f);
        p.cubicTo(114.12f, 103.99f, 116.16f, 104.84f, 117.66f, 106.34f);
        p.lineTo(144.00f, 132.69f);
        p.lineTo(170.34f, 106.34f);
        p.cubicTo(171.84f, 104.84f, 173.88f, 103.99f, 176.00f, 103.99f);
        p.cubicTo(178.12f, 103.99f, 180.16f, 104.84f, 181.66f, 106.34f);
        p.close();
        p.moveTo(232.00f, 128.00f);
        p.cubicTo(232.01f, 164.52f, 212.86f, 198.37f, 181.55f, 217.18f);
        p.cubicTo(150.24f, 235.98f, 111.36f, 236.99f, 79.12f, 219.82f);
        p.lineTo(45.07f, 231.17f);
        p.cubicTo(39.32f, 233.09f, 32.98f, 231.59f, 28.69f, 227.31f);
        p.cubicTo(24.41f, 223.02f, 22.91f, 216.68f, 24.83f, 210.93f);
        p.lineTo(36.18f, 176.88f);
        p.cubicTo(15.86f, 138.67f, 21.32f, 91.88f, 49.89f, 59.37f);
        p.cubicTo(78.47f, 26.87f, 124.18f, 15.46f, 164.67f, 30.72f);
        p.cubicTo(205.17f, 45.98f, 231.98f, 84.73f, 232.00f, 128.00f);
        p.close();
        p.moveTo(216.00f, 128.00f);
        p.cubicTo(215.99f, 91.00f, 192.84f, 57.96f, 158.07f, 45.32f);
        p.cubicTo(123.30f, 32.68f, 84.34f, 43.14f, 60.57f, 71.49f);
        p.cubicTo(36.80f, 99.84f, 33.30f, 140.03f, 51.81f, 172.06f);
        p.cubicTo(52.96f, 174.04f, 53.20f, 176.43f, 52.47f, 178.60f);
        p.lineTo(40.00f, 216.00f);
        p.lineTo(77.40f, 203.52f);
        p.cubicTo(79.58f, 202.80f, 81.96f, 203.04f, 83.94f, 204.19f);
        p.cubicTo(111.17f, 219.94f, 144.73f, 219.96f, 171.98f, 204.24f);
        p.cubicTo(199.22f, 188.52f, 216.01f, 159.45f, 216.00f, 128.00f);
        p.close();
        return p;
    }

    private Path phos_forum() {
        Path p = new Path();
        p.moveTo(172.00f, 112.00f);
        p.cubicTo(172.00f, 116.42f, 168.42f, 120.00f, 164.00f, 120.00f);
        p.lineTo(96.00f, 120.00f);
        p.cubicTo(91.58f, 120.00f, 88.00f, 116.42f, 88.00f, 112.00f);
        p.cubicTo(88.00f, 107.58f, 91.58f, 104.00f, 96.00f, 104.00f);
        p.lineTo(164.00f, 104.00f);
        p.cubicTo(168.42f, 104.00f, 172.00f, 107.58f, 172.00f, 112.00f);
        p.close();
        p.moveTo(164.00f, 136.00f);
        p.lineTo(96.00f, 136.00f);
        p.cubicTo(91.58f, 136.00f, 88.00f, 139.58f, 88.00f, 144.00f);
        p.cubicTo(88.00f, 148.42f, 91.58f, 152.00f, 96.00f, 152.00f);
        p.lineTo(164.00f, 152.00f);
        p.cubicTo(168.42f, 152.00f, 172.00f, 148.42f, 172.00f, 144.00f);
        p.cubicTo(172.00f, 139.58f, 168.42f, 136.00f, 164.00f, 136.00f);
        p.close();
        p.moveTo(232.00f, 124.00f);
        p.cubicTo(231.94f, 179.20f, 187.20f, 223.94f, 132.00f, 224.00f);
        p.lineTo(48.00f, 224.00f);
        p.cubicTo(39.16f, 224.00f, 32.00f, 216.84f, 32.00f, 208.00f);
        p.lineTo(32.00f, 124.00f);
        p.cubicTo(32.00f, 68.77f, 76.77f, 24.00f, 132.00f, 24.00f);
        p.cubicTo(187.23f, 24.00f, 232.00f, 68.77f, 232.00f, 124.00f);
        p.close();
        p.moveTo(216.00f, 124.00f);
        p.cubicTo(216.00f, 77.61f, 178.39f, 40.00f, 132.00f, 40.00f);
        p.cubicTo(85.61f, 40.00f, 48.00f, 77.61f, 48.00f, 124.00f);
        p.lineTo(48.00f, 208.00f);
        p.lineTo(132.00f, 208.00f);
        p.cubicTo(178.37f, 207.95f, 215.95f, 170.37f, 216.00f, 124.00f);
        p.close();
        return p;
    }

    private Path phos_bookmark() {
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

    private Path phos_home() {
        Path p = new Path();
        p.moveTo(219.31f, 108.68f);
        p.lineTo(139.31f, 28.68f);
        p.cubicTo(133.06f, 22.44f, 122.94f, 22.44f, 116.69f, 28.68f);
        p.lineTo(36.69f, 108.68f);
        p.cubicTo(33.67f, 111.67f, 31.98f, 115.75f, 32.00f, 120.00f);
        p.lineTo(32.00f, 216.00f);
        p.cubicTo(32.00f, 220.42f, 35.58f, 224.00f, 40.00f, 224.00f);
        p.lineTo(104.00f, 224.00f);
        p.cubicTo(108.42f, 224.00f, 112.00f, 220.42f, 112.00f, 216.00f);
        p.lineTo(112.00f, 160.00f);
        p.lineTo(144.00f, 160.00f);
        p.lineTo(144.00f, 216.00f);
        p.cubicTo(144.00f, 220.42f, 147.58f, 224.00f, 152.00f, 224.00f);
        p.lineTo(216.00f, 224.00f);
        p.cubicTo(220.42f, 224.00f, 224.00f, 220.42f, 224.00f, 216.00f);
        p.lineTo(224.00f, 120.00f);
        p.cubicTo(224.02f, 115.75f, 222.33f, 111.67f, 219.31f, 108.68f);
        p.close();
        p.moveTo(208.00f, 208.00f);
        p.lineTo(160.00f, 208.00f);
        p.lineTo(160.00f, 152.00f);
        p.cubicTo(160.00f, 147.58f, 156.42f, 144.00f, 152.00f, 144.00f);
        p.lineTo(104.00f, 144.00f);
        p.cubicTo(99.58f, 144.00f, 96.00f, 147.58f, 96.00f, 152.00f);
        p.lineTo(96.00f, 208.00f);
        p.lineTo(48.00f, 208.00f);
        p.lineTo(48.00f, 120.00f);
        p.lineTo(128.00f, 40.00f);
        p.lineTo(208.00f, 120.00f);
        p.close();
        return p;
    }

    private Path phos_ask() {
        Path p = new Path();
        p.moveTo(197.58f, 129.06f);
        p.lineTo(146.00f, 110.00f);
        p.lineTo(127.00f, 58.38f);
        p.cubicTo(124.70f, 52.12f, 118.73f, 47.96f, 112.06f, 47.96f);
        p.cubicTo(105.39f, 47.96f, 99.42f, 52.12f, 97.12f, 58.38f);
        p.lineTo(78.00f, 110.00f);
        p.lineTo(26.38f, 129.00f);
        p.cubicTo(20.12f, 131.30f, 15.96f, 137.27f, 15.96f, 143.94f);
        p.cubicTo(15.96f, 150.61f, 20.12f, 156.58f, 26.38f, 158.88f);
        p.lineTo(78.00f, 178.00f);
        p.lineTo(97.00f, 229.62f);
        p.cubicTo(99.30f, 235.88f, 105.27f, 240.04f, 111.94f, 240.04f);
        p.cubicTo(118.61f, 240.04f, 124.58f, 235.88f, 126.88f, 229.62f);
        p.lineTo(146.00f, 178.00f);
        p.lineTo(197.62f, 159.00f);
        p.cubicTo(203.88f, 156.70f, 208.04f, 150.73f, 208.04f, 144.06f);
        p.cubicTo(208.04f, 137.39f, 203.88f, 131.42f, 197.62f, 129.12f);
        p.close();
        p.moveTo(137.00f, 164.22f);
        p.cubicTo(134.80f, 165.03f, 133.07f, 166.76f, 132.26f, 168.96f);
        p.lineTo(112.00f, 223.85f);
        p.lineTo(91.78f, 169.00f);
        p.cubicTo(90.97f, 166.78f, 89.22f, 165.03f, 87.00f, 164.22f);
        p.lineTo(32.15f, 144.00f);
        p.lineTo(87.00f, 123.78f);
        p.cubicTo(89.22f, 122.97f, 90.97f, 121.22f, 91.78f, 119.00f);
        p.lineTo(112.00f, 64.15f);
        p.lineTo(132.22f, 119.00f);
        p.cubicTo(133.03f, 121.20f, 134.76f, 122.93f, 136.96f, 123.74f);
        p.lineTo(191.85f, 144.00f);
        p.close();
        p.moveTo(144.00f, 40.00f);
        p.cubicTo(144.00f, 35.58f, 147.58f, 32.00f, 152.00f, 32.00f);
        p.lineTo(168.00f, 32.00f);
        p.lineTo(168.00f, 16.00f);
        p.cubicTo(168.00f, 11.58f, 171.58f, 8.00f, 176.00f, 8.00f);
        p.cubicTo(180.42f, 8.00f, 184.00f, 11.58f, 184.00f, 16.00f);
        p.lineTo(184.00f, 32.00f);
        p.lineTo(200.00f, 32.00f);
        p.cubicTo(204.42f, 32.00f, 208.00f, 35.58f, 208.00f, 40.00f);
        p.cubicTo(208.00f, 44.42f, 204.42f, 48.00f, 200.00f, 48.00f);
        p.lineTo(184.00f, 48.00f);
        p.lineTo(184.00f, 64.00f);
        p.cubicTo(184.00f, 68.42f, 180.42f, 72.00f, 176.00f, 72.00f);
        p.cubicTo(171.58f, 72.00f, 168.00f, 68.42f, 168.00f, 64.00f);
        p.lineTo(168.00f, 48.00f);
        p.lineTo(152.00f, 48.00f);
        p.cubicTo(147.58f, 48.00f, 144.00f, 44.42f, 144.00f, 40.00f);
        p.close();
        p.moveTo(248.00f, 88.00f);
        p.cubicTo(248.00f, 92.42f, 244.42f, 96.00f, 240.00f, 96.00f);
        p.lineTo(232.00f, 96.00f);
        p.lineTo(232.00f, 104.00f);
        p.cubicTo(232.00f, 108.42f, 228.42f, 112.00f, 224.00f, 112.00f);
        p.cubicTo(219.58f, 112.00f, 216.00f, 108.42f, 216.00f, 104.00f);
        p.lineTo(216.00f, 96.00f);
        p.lineTo(208.00f, 96.00f);
        p.cubicTo(203.58f, 96.00f, 200.00f, 92.42f, 200.00f, 88.00f);
        p.cubicTo(200.00f, 83.58f, 203.58f, 80.00f, 208.00f, 80.00f);
        p.lineTo(216.00f, 80.00f);
        p.lineTo(216.00f, 72.00f);
        p.cubicTo(216.00f, 67.58f, 219.58f, 64.00f, 224.00f, 64.00f);
        p.cubicTo(228.42f, 64.00f, 232.00f, 67.58f, 232.00f, 72.00f);
        p.lineTo(232.00f, 80.00f);
        p.lineTo(240.00f, 80.00f);
        p.cubicTo(244.42f, 80.00f, 248.00f, 83.58f, 248.00f, 88.00f);
        p.close();
        return p;
    }

    private Path phos_bell() {
        Path p = new Path();
        p.moveTo(221.80f, 175.94f);
        p.cubicTo(216.25f, 166.38f, 208.00f, 139.33f, 208.00f, 104.00f);
        p.cubicTo(208.00f, 59.82f, 172.18f, 24.00f, 128.00f, 24.00f);
        p.cubicTo(83.82f, 24.00f, 48.00f, 59.82f, 48.00f, 104.00f);
        p.cubicTo(48.00f, 139.34f, 39.74f, 166.38f, 34.19f, 175.94f);
        p.cubicTo(31.31f, 180.89f, 31.28f, 187.00f, 34.13f, 191.96f);
        p.cubicTo(36.99f, 196.93f, 42.27f, 200.00f, 48.00f, 200.00f);
        p.lineTo(88.81f, 200.00f);
        p.cubicTo(92.62f, 218.62f, 109.00f, 231.99f, 128.00f, 231.99f);
        p.cubicTo(147.00f, 231.99f, 163.38f, 218.62f, 167.19f, 200.00f);
        p.lineTo(208.00f, 200.00f);
        p.cubicTo(213.72f, 199.99f, 219.01f, 196.93f, 221.86f, 191.96f);
        p.cubicTo(224.71f, 186.99f, 224.68f, 180.89f, 221.80f, 175.94f);
        p.close();
        p.moveTo(128.00f, 216.00f);
        p.cubicTo(117.83f, 216.00f, 108.77f, 209.59f, 105.38f, 200.00f);
        p.lineTo(150.62f, 200.00f);
        p.cubicTo(147.23f, 209.59f, 138.17f, 216.00f, 128.00f, 216.00f);
        p.close();
        p.moveTo(48.00f, 184.00f);
        p.cubicTo(55.70f, 170.76f, 64.00f, 140.08f, 64.00f, 104.00f);
        p.cubicTo(64.00f, 68.65f, 92.65f, 40.00f, 128.00f, 40.00f);
        p.cubicTo(163.35f, 40.00f, 192.00f, 68.65f, 192.00f, 104.00f);
        p.cubicTo(192.00f, 140.05f, 200.28f, 170.73f, 208.00f, 184.00f);
        p.close();
        return p;
    }

    private Path phos_plus() {
        Path p = new Path();
        p.moveTo(224.00f, 128.00f);
        p.cubicTo(224.00f, 132.42f, 220.42f, 136.00f, 216.00f, 136.00f);
        p.lineTo(136.00f, 136.00f);
        p.lineTo(136.00f, 216.00f);
        p.cubicTo(136.00f, 220.42f, 132.42f, 224.00f, 128.00f, 224.00f);
        p.cubicTo(123.58f, 224.00f, 120.00f, 220.42f, 120.00f, 216.00f);
        p.lineTo(120.00f, 136.00f);
        p.lineTo(40.00f, 136.00f);
        p.cubicTo(35.58f, 136.00f, 32.00f, 132.42f, 32.00f, 128.00f);
        p.cubicTo(32.00f, 123.58f, 35.58f, 120.00f, 40.00f, 120.00f);
        p.lineTo(120.00f, 120.00f);
        p.lineTo(120.00f, 40.00f);
        p.cubicTo(120.00f, 35.58f, 123.58f, 32.00f, 128.00f, 32.00f);
        p.cubicTo(132.42f, 32.00f, 136.00f, 35.58f, 136.00f, 40.00f);
        p.lineTo(136.00f, 120.00f);
        p.lineTo(216.00f, 120.00f);
        p.cubicTo(220.42f, 120.00f, 224.00f, 123.58f, 224.00f, 128.00f);
        p.close();
        return p;
    }

    private Path phos_profile() {
        Path p = new Path();
        p.moveTo(128.00f, 24.00f);
        p.cubicTo(70.56f, 24.00f, 24.00f, 70.56f, 24.00f, 128.00f);
        p.cubicTo(24.00f, 185.44f, 70.56f, 232.00f, 128.00f, 232.00f);
        p.cubicTo(185.44f, 232.00f, 232.00f, 185.44f, 232.00f, 128.00f);
        p.cubicTo(231.94f, 70.59f, 185.41f, 24.06f, 128.00f, 24.00f);
        p.close();
        p.moveTo(74.08f, 197.50f);
        p.cubicTo(85.84f, 179.11f, 106.17f, 167.98f, 128.00f, 167.98f);
        p.cubicTo(149.83f, 167.98f, 170.16f, 179.11f, 181.92f, 197.50f);
        p.cubicTo(150.20f, 222.17f, 105.80f, 222.17f, 74.08f, 197.50f);
        p.close();
        p.moveTo(96.00f, 120.00f);
        p.cubicTo(96.00f, 102.33f, 110.33f, 88.00f, 128.00f, 88.00f);
        p.cubicTo(145.67f, 88.00f, 160.00f, 102.33f, 160.00f, 120.00f);
        p.cubicTo(160.00f, 137.67f, 145.67f, 152.00f, 128.00f, 152.00f);
        p.cubicTo(110.33f, 152.00f, 96.00f, 137.67f, 96.00f, 120.00f);
        p.close();
        p.moveTo(193.76f, 186.41f);
        p.cubicTo(184.84f, 173.48f, 172.29f, 163.48f, 157.70f, 157.66f);
        p.cubicTo(173.77f, 145.01f, 180.05f, 123.56f, 173.35f, 104.24f);
        p.cubicTo(166.66f, 84.91f, 148.45f, 71.95f, 128.00f, 71.95f);
        p.cubicTo(107.55f, 71.95f, 89.34f, 84.91f, 82.65f, 104.24f);
        p.cubicTo(75.95f, 123.56f, 82.23f, 145.01f, 98.30f, 157.66f);
        p.cubicTo(83.71f, 163.48f, 71.16f, 173.48f, 62.24f, 186.41f);
        p.cubicTo(30.83f, 151.09f, 32.93f, 97.27f, 67.00f, 64.50f);
        p.cubicTo(101.07f, 31.74f, 154.93f, 31.74f, 189.00f, 64.50f);
        p.cubicTo(223.07f, 97.27f, 225.17f, 151.09f, 193.76f, 186.41f);
        p.close();
        return p;
    }

    private Path phos_phone2() {
        Path p = new Path();
        p.moveTo(222.37f, 158.46f);
        p.lineTo(175.26f, 137.35f);
        p.lineTo(175.13f, 137.29f);
        p.cubicTo(170.16f, 135.16f, 164.46f, 135.69f, 159.96f, 138.69f);
        p.cubicTo(159.70f, 138.86f, 159.45f, 139.05f, 159.21f, 139.25f);
        p.lineTo(134.87f, 160.00f);
        p.cubicTo(119.45f, 152.51f, 103.53f, 136.71f, 96.04f, 121.49f);
        p.lineTo(116.82f, 96.78f);
        p.cubicTo(117.02f, 96.53f, 117.21f, 96.28f, 117.39f, 96.01f);
        p.cubicTo(120.32f, 91.53f, 120.82f, 85.87f, 118.71f, 80.95f);
        p.lineTo(118.71f, 80.83f);
        p.lineTo(97.54f, 33.64f);
        p.cubicTo(94.72f, 27.13f, 87.96f, 23.26f, 80.92f, 24.12f);
        p.cubicTo(52.89f, 27.81f, 31.95f, 51.73f, 32.00f, 80.00f);
        p.cubicTo(32.00f, 159.40f, 96.60f, 224.00f, 176.00f, 224.00f);
        p.cubicTo(204.27f, 224.05f, 228.19f, 203.11f, 231.88f, 175.08f);
        p.cubicTo(232.74f, 168.05f, 228.87f, 161.28f, 222.37f, 158.46f);
        p.close();
        p.moveTo(176.00f, 208.00f);
        p.cubicTo(105.34f, 207.92f, 48.08f, 150.66f, 48.00f, 80.00f);
        p.cubicTo(47.92f, 59.80f, 62.85f, 42.68f, 82.87f, 40.00f);
        p.cubicTo(82.87f, 40.04f, 82.87f, 40.08f, 82.87f, 40.12f);
        p.lineTo(103.87f, 87.12f);
        p.lineTo(83.20f, 111.86f);
        p.cubicTo(82.99f, 112.10f, 82.80f, 112.36f, 82.63f, 112.63f);
        p.cubicTo(79.57f, 117.33f, 79.19f, 123.28f, 81.63f, 128.33f);
        p.cubicTo(90.69f, 146.86f, 109.36f, 165.39f, 128.09f, 174.44f);
        p.cubicTo(133.17f, 176.86f, 139.16f, 176.42f, 143.84f, 173.30f);
        p.cubicTo(144.10f, 173.13f, 144.34f, 172.94f, 144.58f, 172.74f);
        p.lineTo(168.89f, 152.00f);
        p.lineTo(215.89f, 173.05f);
        p.lineTo(215.89f, 173.05f);
        p.cubicTo(215.89f, 173.05f, 215.97f, 173.05f, 216.00f, 173.05f);
        p.cubicTo(213.35f, 193.10f, 196.23f, 208.07f, 176.00f, 208.00f);
        p.close();
        return p;
    }

    private Path phos_search() {
        Path p = new Path();
        p.moveTo(229.66f, 218.34f);
        p.lineTo(179.59f, 168.28f);
        p.cubicTo(209.74f, 132.09f, 206.08f, 78.58f, 171.30f, 46.82f);
        p.cubicTo(136.51f, 15.06f, 82.89f, 16.28f, 49.59f, 49.59f);
        p.cubicTo(16.28f, 82.89f, 15.06f, 136.51f, 46.82f, 171.30f);
        p.cubicTo(78.58f, 206.08f, 132.09f, 209.74f, 168.28f, 179.59f);
        p.lineTo(218.34f, 229.66f);
        p.cubicTo(221.47f, 232.79f, 226.53f, 232.79f, 229.66f, 229.66f);
        p.cubicTo(232.79f, 226.53f, 232.79f, 221.47f, 229.66f, 218.34f);
        p.close();
        p.moveTo(40.00f, 112.00f);
        p.cubicTo(40.00f, 72.24f, 72.24f, 40.00f, 112.00f, 40.00f);
        p.cubicTo(151.76f, 40.00f, 184.00f, 72.24f, 184.00f, 112.00f);
        p.cubicTo(184.00f, 151.76f, 151.76f, 184.00f, 112.00f, 184.00f);
        p.cubicTo(72.25f, 183.96f, 40.04f, 151.75f, 40.00f, 112.00f);
        p.close();
        return p;
    }

    private Path phos_tg() {
        Path p = new Path();
        p.moveTo(228.88f, 26.19f);
        p.cubicTo(226.35f, 24.01f, 222.83f, 23.40f, 219.72f, 24.62f);
        p.lineTo(17.06f, 103.93f);
        p.cubicTo(11.16f, 106.22f, 7.49f, 112.14f, 8.05f, 118.45f);
        p.cubicTo(8.61f, 124.75f, 13.28f, 129.93f, 19.49f, 131.14f);
        p.lineTo(72.00f, 141.45f);
        p.lineTo(72.00f, 200.00f);
        p.cubicTo(71.98f, 206.53f, 75.94f, 212.40f, 82.00f, 214.83f);
        p.cubicTo(88.05f, 217.30f, 94.99f, 215.82f, 99.51f, 211.10f);
        p.lineTo(124.83f, 184.84f);
        p.lineTo(165.00f, 220.00f);
        p.cubicTo(167.90f, 222.57f, 171.64f, 223.99f, 175.51f, 224.00f);
        p.cubicTo(177.21f, 224.00f, 178.89f, 223.73f, 180.51f, 223.21f);
        p.cubicTo(185.88f, 221.51f, 189.94f, 217.08f, 191.18f, 211.58f);
        p.lineTo(231.77f, 35.00f);
        p.cubicTo(232.51f, 31.75f, 231.40f, 28.37f, 228.88f, 26.19f);
        p.close();
        p.moveTo(167.74f, 62.19f);
        p.lineTo(78.15f, 126.35f);
        p.lineTo(28.55f, 116.62f);
        p.close();
        p.moveTo(88.00f, 200.00f);
        p.lineTo(88.00f, 152.52f);
        p.lineTo(112.79f, 174.26f);
        p.close();
        p.moveTo(175.53f, 208.00f);
        p.lineTo(92.85f, 135.50f);
        p.lineTo(211.85f, 50.21f);
        p.close();
        return p;
    }

    private Path phos_sg() {
        Path p = new Path();
        p.moveTo(132.00f, 24.00f);
        p.cubicTo(76.80f, 24.06f, 32.06f, 68.80f, 32.00f, 124.00f);
        p.lineTo(32.00f, 208.00f);
        p.cubicTo(32.00f, 216.84f, 39.16f, 224.00f, 48.00f, 224.00f);
        p.lineTo(132.00f, 224.00f);
        p.cubicTo(187.23f, 224.00f, 232.00f, 179.23f, 232.00f, 124.00f);
        p.cubicTo(232.00f, 68.77f, 187.23f, 24.00f, 132.00f, 24.00f);
        p.close();
        p.moveTo(132.00f, 208.00f);
        p.lineTo(48.00f, 208.00f);
        p.lineTo(48.00f, 124.00f);
        p.cubicTo(48.00f, 77.61f, 85.61f, 40.00f, 132.00f, 40.00f);
        p.cubicTo(178.39f, 40.00f, 216.00f, 77.61f, 216.00f, 124.00f);
        p.cubicTo(216.00f, 170.39f, 178.39f, 208.00f, 132.00f, 208.00f);
        p.close();
        return p;
    }

    private void drawUnifiedBar(Canvas c, Rect g) {
        int ink = 0xFFE4E6EB;          // icônes inactives
        int inkOn = 0xFFFFFFFF;        // icône active
        int pillColor = 0xFF3A3B3C;    // pastille de l'onglet actif
        Paint line = new Paint();
        line.setColor(0xFF3A3B3C);
        int sep = g.top + dp(prefs.getInt("ubar_sep", 0));   // trait de séparation, réglable
        c.drawRect(g.left, sep, g.right, sep + Math.max(1, dp(1) / 2), line);
        Rect area = new Rect(g.left, g.top, g.right, g.top + dp(prefs.getInt("ubar_h", 72)));

        // Le changement de page, en deux temps : les icônes sortent dans le sens du
        // geste, le contenu est échangé à mi-parcours, puis elles entrent de l'autre côté.
        float dx = 0, alpha = 1f;
        if (pageAnimAt > 0) {
            long el = SystemClock.uptimeMillis() - pageAnimAt;
            float shift = area.width() * 0.3f;
            int out = prefs.getInt("page_out", 120), in = prefs.getInt("page_in", 180);
            if (el < out) {
                float t = el / (float) out;
                dx = -pageDir * shift * t;
                alpha = 1f - t;
            } else if (el < out + in) {
                if (!pageSwapped) { barPage = (barPage + pageDir + 2) % 2; pageSwapped = true; }
                float t = (el - out) / (float) in;
                dx = pageDir * shift * (1f - t);
                alpha = t;
            } else {
                pageAnimAt = 0;
            }
        }
        int a = Math.max(0, Math.min(255, (int) (alpha * 255)));

        int count = barPage == 0 ? 5 : 2;
        float w = area.width() / (float) count;
        c.save();
        c.translate(dx, 0);
        for (int i = 1; i <= count; i++) {
            Rect cell = new Rect((int) (area.left + (i - 1) * w), area.top,
                    (int) (area.left + i * w), area.bottom);
            boolean active = i == slotOfApp(ubarActive);
            if (active) {
                Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
                pill.setColor((a << 24) | (pillColor & 0xFFFFFF));
                float pw = dp(barPage == 0 ? 26 : 40), ph = dp(17);
                c.drawRoundRect(cell.centerX() - pw, cell.centerY() - ph,
                        cell.centerX() + pw, cell.centerY() + ph, ph, ph, pill);
            }
            iconColor = (a << 24) | ((active ? inkOn : ink) & 0xFFFFFF);
            fillIcon(c, cell, pageIcon(i), prefs.getInt("ubar_icon", 26));
            iconColor = 0xFFFFFFFF;
        }
        c.restore();
        if (pageAnimAt > 0 && canvas != null) canvas.postInvalidateOnAnimation();
    }

    /** L'icône de la case i, sur la page affichée. */
    private Path pageIcon(int i) {
        if (barPage == 1) return i == 1 ? phos_tg() : phos_sg();
        return i == 1 ? phos_wa() : i == 2 ? phos_ig() : i == 3 ? phos_sms()
                : i == 4 ? phos_gmail() : phos_phone2();
    }

    /** La case où se trouve l'application donnée, sur la page affichée ; 0 si absente. */
    private int slotOfApp(int app) {
        if (barPage == 1) return app == 6 ? 1 : (app == 7 ? 2 : 0);
        return app >= 1 && app <= 5 ? app : 0;
    }

    /** Balayage sur la barre : page suivante ou précédente, avec verrou. */
    private void changeBarPage(int dir) {
        if (pageAnimAt > 0) return;             // une animation est déjà en cours
        pageAnimAt = SystemClock.uptimeMillis();
        pageDir = dir;
        pageSwapped = false;
        if (canvas != null) canvas.invalidate();
    }

    private int fbSelected = 0;

    /**
     * La barre de Facebook reprend les cases de Forum : accueil, IA, Enregistrements,
     * notifications, Messenger. Les deux raccourcis gardent le même rôle qu'ailleurs.
     */
    /**
     * Une seule barre pour les trois applications, à la façon de WaMasque : les cinq cases
     * mènent toujours aux mêmes endroits, où qu'on se trouve. Dans Forum, les trois cases
     * de navigation appuient sur ses vrais onglets ; ailleurs, elles ouvrent Forum.
     */
    private void barTap(float x) {
        int slot = Math.max(1, Math.min(5, (int) (x / (W / 5f)) + 1));
        coverSlot = slot;
        if (prefs.getBoolean("cover_tab", true) && coverCur > 0) {
            startCover(coverCur, prefs.getInt("cover_max", 1500));
        }
        if (slot == 3) { openSaved(); return; }
        if (slot == 5) { openMessenger(); return; }
        if (inForumNow() && foNodes.size() == 5) {
            try {
                AccessibilityNodeInfo n = foNodes.get(slot - 1);
                n.refresh();
                if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    foSelected = slot;
                    if (canvas != null) canvas.invalidate();
                    return;
                }
            } catch (Exception ignored) { }
        }
        // on vient d'ailleurs : Forum s'ouvre, et l'onglet voulu est appuyé dès qu'il paraît
        foVoulu = slot;
        foVouluAt = SystemClock.uptimeMillis();
        openForum();
    }

    private int foVoulu = 0;
    private long foVouluAt = 0;

    /** À l'arrivée dans Forum, aller sur l'onglet demandé depuis une autre application. */
    private void allerOngletVoulu() {
        if (foVoulu == 0) return;
        if (SystemClock.uptimeMillis() - foVouluAt > 8000) { foVoulu = 0; return; }
        if (foNodes.size() != 5) return;
        try {
            AccessibilityNodeInfo n = foNodes.get(foVoulu - 1);
            n.refresh();
            if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                log("Forum : onglet " + foVoulu + " ouvert à l'arrivée");
                foSelected = foVoulu;
                foVoulu = 0;
                if (canvas != null) canvas.invalidate();
            }
        } catch (Exception ignored) { }
    }

    private boolean inForumNow() {
        return !inFacebook && !inMessenger;
    }

    private void fakeBarTap(float x) {
        int slot = Math.max(1, Math.min(5, (int) (x / (W / 5f)) + 1));
        if (foSelected != slot && prefs.getBoolean("cover_tab", true)) {
            startCover(10, prefs.getInt("cover_max", 1500));
        }
        if (slot == 3 && prefs.getBoolean("fo3", true)) { openSaved(); return; }
        if (slot == 5 && prefs.getBoolean("fo5", true)) { openMessenger(); return; }
        if (foNodes.size() == 5) {
            AccessibilityNodeInfo n = foNodes.get(slot - 1);
            try {
                n.refresh();
                if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    foSelected = slot;                      // retour visuel immédiat
                    if (canvas != null) canvas.invalidate();
                    return;
                }
            } catch (Exception ignored) { }
        }
        log("Forum : l'onglet " + slot + " n'a pas pu être ouvert (barre d'origine pas encore vue)");
    }

    // Dessin de la fausse barre : fond, trait fin, cinq icônes au trait, onglet actif grisé
    private void drawFakeBar(Canvas c, Rect g) {
        Paint line = new Paint();
        line.setColor(0xFF3A3B3C);
        c.drawRect(g.left, g.top, g.right, g.top + Math.max(1, dp(1) / 2), line);
        float w = g.width() / 5f;
        for (int i = 1; i <= 5; i++) {
            Rect cell = new Rect((int) (g.left + (i - 1) * w), g.top, (int) (g.left + i * w), g.bottom);
            // la case allumée dit où l'on se trouve, comme dans WaMasque
            boolean active = inMessenger ? i == 5 : inFacebook ? i == fbSelected : i == foSelected;
            if (active) {
                Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
                pill.setColor(0xFF3A3B3C);
                float pw = dp(32), ph = dp(17);
                c.drawRoundRect(cell.centerX() - pw, cell.centerY() - ph,
                        cell.centerX() + pw, cell.centerY() + ph, ph, ph, pill);
            }
            iconColor = active ? 0xFFFFFFFF : 0xFFE4E6EB;
            int taille = prefs.getInt("bar_icon", 25);
            Path ic;
            if (i == 1) ic = phos_home();
            else if (i == 2) ic = phos_ask();
            else if (i == 3) ic = prefs.getBoolean("fo3", true) ? phos_bookmark() : phos_plus();
            else if (i == 4) ic = phos_bell();
            else ic = phos_messenger();
            fillIcon(c, cell, ic, taille);
            iconColor = 0xFFFFFFFF;
        }
    }

    private int iconColor = 0xFFFFFFFF;

    // Maison aux angles arrondis, porte au centre (remplie quand l'onglet est actif)
    private void drawHome(Canvas c, Rect g, boolean filled) {
        iconStyle();
        float cx = g.centerX(), cy = g.centerY() + dp(1), s = dp(11);
        Path p = new Path();
        p.moveTo(cx - s, cy - s * 0.15f);
        p.lineTo(cx, cy - s * 1.05f);
        p.lineTo(cx + s, cy - s * 0.15f);
        p.lineTo(cx + s, cy + s);
        p.lineTo(cx - s, cy + s);
        p.close();
        if (filled) {
            Paint f = new Paint(iconPaint);
            f.setStyle(Paint.Style.FILL_AND_STROKE);
            c.drawPath(p, f);
            Paint door = new Paint(Paint.ANTI_ALIAS_FLAG);
            door.setColor(0xFF3A3B3C);
            c.drawRoundRect(cx - s * 0.32f, cy + s * 0.2f, cx + s * 0.32f, cy + s, dp(2), dp(2), door);
        } else {
            c.drawPath(p, iconPaint);
            c.drawRoundRect(cx - s * 0.32f, cy + s * 0.2f, cx + s * 0.32f, cy + s, dp(2), dp(2), iconPaint);
        }
    }

    // Bulle de discussion avec l'étincelle de l'IA, comme l'onglet « Demander »
    private void drawAsk(Canvas c, Rect g) {
        iconStyle();
        float cx = g.centerX() - dp(2), cy = g.centerY() - dp(1), r = dp(11);
        Path b = new Path();
        b.addCircle(cx, cy, r, Path.Direction.CW);
        c.drawPath(b, iconPaint);
        Path spark = new Path();                  // étincelle à 4 branches
        float k = r * 0.5f;
        spark.moveTo(cx, cy - k);
        spark.quadTo(cx, cy, cx + k, cy);
        spark.quadTo(cx, cy, cx, cy + k);
        spark.quadTo(cx, cy, cx - k, cy);
        spark.quadTo(cx, cy, cx, cy - k);
        c.drawPath(spark, iconPaint);
        c.drawCircle(cx + r * 0.95f, cy + r * 0.95f, r * 0.42f, iconPaint);
    }

    private void drawPlus(Canvas c, Rect g) {
        iconStyle();
        float cx = g.centerX(), cy = g.centerY(), r = dp(12);
        c.drawCircle(cx, cy, r, iconPaint);
        c.drawLine(cx, cy - r * 0.5f, cx, cy + r * 0.5f, iconPaint);
        c.drawLine(cx - r * 0.5f, cy, cx + r * 0.5f, cy, iconPaint);
    }

    // Cloche arrondie avec son battant
    private void drawBell(Canvas c, Rect g) {
        iconStyle();
        float cx = g.centerX(), cy = g.centerY() - dp(1), s = dp(10);
        Path p = new Path();
        p.moveTo(cx - s * 1.05f, cy + s * 0.75f);
        p.quadTo(cx - s * 0.75f, cy + s * 0.45f, cx - s * 0.75f, cy - s * 0.05f);
        p.cubicTo(cx - s * 0.75f, cy - s * 1.15f, cx + s * 0.75f, cy - s * 1.15f, cx + s * 0.75f, cy - s * 0.05f);
        p.quadTo(cx + s * 0.75f, cy + s * 0.45f, cx + s * 1.05f, cy + s * 0.75f);
        p.close();
        c.drawPath(p, iconPaint);
        c.drawArc(cx - s * 0.35f, cy + s * 0.75f, cx + s * 0.35f, cy + s * 1.35f, 0, 180, false, iconPaint);
    }

    private void drawProfile(Canvas c, Rect g) {
        iconStyle();
        float cx = g.centerX(), cy = g.centerY(), r = dp(12);
        c.drawCircle(cx, cy, r, iconPaint);
        c.drawCircle(cx, cy - r * 0.22f, r * 0.33f, iconPaint);
        c.drawArc(cx - r * 0.6f, cy + r * 0.2f, cx + r * 0.6f, cy + r * 1.1f, 200, 140, false, iconPaint);
    }

    // Géométrie commune aux fausses barres (référence : Forum)
    private Rect barGeom() {
        int nav = 0;
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) nav = getResources().getDimensionPixelSize(id);
        int bottom = H - nav;
        return new Rect(0, bottom - dp(prefs.getInt("bar_h", 52)), W, bottom);
    }

    private Rect foRect(int i) {
        Rect b = barGeom();
        int w = W / 5;
        return new Rect((i - 1) * w, b.top, i * w, b.bottom);
    }

    private void openMessenger() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(MESSENGER);
            if (i == null) i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("fb-messenger://"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            log("Messenger introuvable : " + e);
        }
    }

    // Plusieurs adresses internes possibles pour les Enregistrements : Facebook accepte
    // toutes ses adresses mais n'en honore que certaines, on laisse donc choisir la méthode.
    static final String[] SAVED_URIS = {
            "fb://facewebmodal/f?href=https%3A%2F%2Fm.facebook.com%2Fsaved%2F",
            "fb://saved",
            "fb://bookmarks/saved",
            "https://www.facebook.com/saved/"};

    void openSaved() {
        int start = Math.max(0, Math.min(SAVED_URIS.length - 1, prefs.getInt("saved_method", 1)));
        for (int k = 0; k < SAVED_URIS.length; k++) {
            String u = SAVED_URIS[(start + k) % SAVED_URIS.length];
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u));
                i.setPackage(FB);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(i);
                log("Enregistrements : ouverture par " + u);
                return;
            } catch (Exception ignored) { }
        }
        log("Impossible d'ouvrir les Enregistrements de Facebook");
    }

    // ---------- Messenger : barre du bas à 4 cases ----------
    // Cases 2, 3 et 4 masquées ; la 4e devient un bouton qui ramène sur Forum.

    static final boolean[] MS_DEFAULT = {false, true, true, true};
    private long msSeen = 0, msCheckTime = 0;
    private boolean msEver = false, msBarCached = false;

    private void handleMessenger(AccessibilityNodeInfo root, long now) {
        inMessenger = true;
        inFacebook = false;
        adjusterTick();
        inWhatsApp = false;
        inFacebook = false;
        phase = 0;
        dimMasks = false;
        if (!prefs.getBoolean("ms_enabled", true)) {
            showMasks(new HashMap<>(), 0);
            return;
        }
        metrics();
        if (now - msCheckTime > 200) {
            msCheckTime = now;
            Rect slot = msRect(1);
            msAi = null;
            List<Item> items = new ArrayList<>();
            collect(root, 0, items, 1500);
            List<Rect> found = new ArrayList<>();
            List<Item> tabs = new ArrayList<>();
            for (Item it : items) {
                if (it.visible && it.node.isClickable() && it.r.centerY() > slot.top
                        && it.r.centerY() < slot.bottom && it.r.width() > W / 10 && it.r.width() < W / 3) {
                    int before = found.size();
                    addTab(found, it.r);
                    if (found.size() > before) tabs.add(it);
                }
                // le bouton Meta AI : collé à droite, posé juste sur la barre, rond ou allongé
                if (it.visible && it.node.isClickable() && it.r.right > W * 0.85
                        && it.r.bottom <= slot.top + dp(8) && it.r.bottom > slot.top - dp(40)
                        && it.r.height() > dp(36) && it.r.height() < dp(80) && it.r.width() >= dp(36)) {
                    if (msAi == null || it.r.width() > msAi.width()) msAi = new Rect(it.r);
                }
            }
            msBarCached = found.size() >= 3;
            if (found.size() >= 3) {
                int top = Integer.MAX_VALUE;
                for (Rect r : found) top = Math.min(top, r.top);
                msBarTop = top;           // le haut réel des onglets = le trait de séparation
            }
            if (tabs.size() == 4) {
                tabs.sort((a, b) -> Integer.compare(a.r.left, b.r.left));
                msNodes.clear();
                for (Item it : tabs) msNodes.add(it.node);
                int sel = 0;
                for (int i = 0; i < 4; i++) {
                    Item it = tabs.get(i);
                    String d = norm(it.desc) + " " + norm(it.text);
                    if (it.node.isSelected() || (d.contains("sélectionné") && !d.contains("non sélectionné"))
                            || d.contains("selected")) sel = i + 1;
                }
                if (sel != msSelected && canvas != null) canvas.invalidate();
                msSelected = sel;
            }
        }
        if (msBarCached) {
            msSeen = now;
            msEver = true;
        }
        boolean show = !msEver || now - msSeen < 200;
        Map<String, Rect> want = new HashMap<>();
        if (show) {
            if (prefs.getBoolean("ms_fakebar", true)) {
                Rect r1 = msRect(1);
                Rect bg = barGeom();
                want.put("msbar", new Rect(0, bg.top, W, bg.bottom));
            } else {
                for (int i = 1; i <= 4; i++) {
                    if (prefs.getBoolean("ms" + i, MS_DEFAULT[i - 1])) want.put("ms" + i, msRect(i));
                }
            }
            // bouton Meta AI : pastille ronde ou version allongée, juste au-dessus de la barre
            if (prefs.getBoolean("ms6", true)) {
                // toujours la taille de la grande pastille « Demandez à Meta AI »
                // Position fixe, mesurée sur tes captures et ancrée au bas de l'écran :
                // la pastille va de 413 px à 282 px du bas, le trait de la barre est juste dessous.
                want.put("ms6", ms6Rect());
            }
            // les 2 icônes en haut à droite (nouveau message, Facebook), sur l'écran principal
            if (prefs.getBoolean("ms5", true)) {
                int sb = 0;
                int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
                if (id > 0) sb = getResources().getDimensionPixelSize(id);
                want.put("ms5", new Rect((int) (W * 0.74), sb + dp(8), (int) (W * 0.98), sb + dp(62)));
            }
        }
        showMasks(want, 0);
        schedule(100);
    }

    private Rect msRect(int i) {
        int nav = 0;
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) nav = getResources().getDimensionPixelSize(id);
        Rect b = barGeom();                // même hauteur et même trait que la barre de Forum
        int bottom = b.bottom;
        int top = b.top;
        int w = W / 4;
        return new Rect((i - 1) * w, top, i * w, bottom);
    }

    private Rect ms6Rect() {
        // D'abord le bouton tel qu'il est vraiment à l'écran : sa place a changé avec les
        // versions de Messenger, et une position figée finit toujours par tomber à côté.
        if (msAi != null && prefs.getBoolean("ms6_auto", true)) {
            Rect r = new Rect(msAi);
            int m = dp(prefs.getInt("ms6_marge", 4));
            r.inset(-m, -m);
            if (r.left < 0) r.left = 0;
            if (r.right > W) r.right = W;
            return r;
        }
        return new Rect(W - dp(275) + prefs.getInt("ms6L", 0), H - dp(158) + prefs.getInt("ms6T", 0),
                W - dp(2) + prefs.getInt("ms6R", 0), H - dp(108) + prefs.getInt("ms6B", 0));
    }

    private final List<AccessibilityNodeInfo> msNodes = new ArrayList<>();
    private Rect msAi = null;
    private int msBarTop = -1;
    private int msSelected = 1;

    private boolean inMessenger = false;

    private void msBarTapNeuf(float x) {
        int slot = Math.max(1, Math.min(5, (int) (x / (W / 5f)) + 1));
        if (msSelected != slot) {
            msSelected = slot;
            if (prefs.getBoolean("cover_tab", true)) startCover(11, prefs.getInt("cover_max", 1500));
            if (canvas != null) canvas.invalidate();
        }
        if (slot == 3) { openSaved(); return; }
        if (slot == 5) { openForum(); return; }
        if (slot == 1 && msNodes.size() >= 1) {
            try {
                AccessibilityNodeInfo n = msNodes.get(0);
                n.refresh();
                n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            } catch (Exception ignored) { }
        }
    }

    private void msBarTap(float x) {
        int slot = Math.max(1, Math.min(5, (int) (x / (W / 5f)) + 1));
        if (slot == 5) { openForum(); return; }
        if (slot == 1 && msNodes.size() == 4) {
            try {
                AccessibilityNodeInfo n = msNodes.get(0);
                n.refresh();
                if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    msSelected = 1;
                    if (canvas != null) canvas.invalidate();
                }
            } catch (Exception ignored) { }
        }
        // cases 2 et 3 : bloquées
    }

    // Barre Messenger identique à celle de Forum : même trait, même grille de 5 cases,
    // même pastille, mêmes icônes. Discussions en case 1, Forum en case 5.
    private void drawMsBar(Canvas c, Rect g) {
        Paint line = new Paint();
        line.setColor(0xFF3A3B3C);
        c.drawRect(g.left, g.top, g.right, g.top + Math.max(1, dp(1) / 2), line);
        float w = g.width() / 5f;
        Rect c1 = new Rect(g.left, g.top, (int) (g.left + w), g.bottom);
        Rect c5 = new Rect((int) (g.left + 4 * w), g.top, g.right, g.bottom);
        boolean active = msSelected == 1;
        if (active) {
            Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
            pill.setColor(0xFF3A3B3C);
            float pw = dp(32), ph = dp(17);
            c.drawRoundRect(c1.centerX() - pw, c1.centerY() - ph, c1.centerX() + pw, c1.centerY() + ph, ph, ph, pill);
        }
        drawChat(c, c1, active);
        iconColor = 0xFFE4E6EB;
        drawForumLogo(c, c5);
        iconColor = 0xFFFFFFFF;
    }

    // Bulle de discussion, dans le même trait que les icônes de Forum (pleine si active)
    private void drawChat(Canvas c, Rect g, boolean filled) {
        iconColor = filled ? 0xFFFFFFFF : 0xFFE4E6EB;
        iconStyle();
        float cx = g.centerX(), cy = g.centerY() - dp(1), r = dp(11);
        Path p = new Path();
        p.addOval(cx - r * 1.1f, cy - r * 0.9f, cx + r * 1.1f, cy + r * 0.8f, Path.Direction.CW);
        Path tail = new Path();
        tail.moveTo(cx - r * 0.7f, cy + r * 0.45f);
        tail.lineTo(cx - r * 0.95f, cy + r * 1.15f);
        tail.lineTo(cx - r * 0.15f, cy + r * 0.72f);
        if (filled) {
            Paint f = new Paint(iconPaint);
            f.setStyle(Paint.Style.FILL_AND_STROKE);
            c.drawPath(p, f);
            tail.close();
            c.drawPath(tail, f);
        } else {
            c.drawPath(p, iconPaint);
            c.drawPath(tail, iconPaint);
        }
        iconColor = 0xFFFFFFFF;
    }

    // Logo Forum simplifié : bulle de discussion au trait, trois lignes de texte
    private float logoScale = 1f;

    private void drawForumLogo(Canvas c, Rect g) {
        iconStyle();
        float k = logoScale;
        float cx = g.centerX(), cy = g.centerY() - dp(1) * k;
        float w = dp(12) * k, h = dp(9) * k, r = dp(4) * k;
        Path p = new Path();
        p.moveTo(cx - w + r, cy - h);
        p.lineTo(cx + w - r, cy - h);
        p.quadTo(cx + w, cy - h, cx + w, cy - h + r);
        p.lineTo(cx + w, cy + h - r);
        p.quadTo(cx + w, cy + h, cx + w - r, cy + h);
        p.lineTo(cx - w * 0.2f, cy + h);
        p.lineTo(cx - w * 0.6f, cy + h + dp(5) * k);    // la pointe de la bulle
        p.lineTo(cx - w * 0.6f, cy + h);
        p.lineTo(cx - w + r, cy + h);
        p.quadTo(cx - w, cy + h, cx - w, cy + h - r);
        p.lineTo(cx - w, cy - h + r);
        p.quadTo(cx - w, cy - h, cx - w + r, cy - h);
        p.close();
        c.drawPath(p, iconPaint);
        c.drawLine(cx - w * 0.55f, cy - h * 0.4f, cx + w * 0.55f, cy - h * 0.4f, iconPaint);
        c.drawLine(cx - w * 0.55f, cy + h * 0.1f, cx + w * 0.55f, cy + h * 0.1f, iconPaint);
        c.drawLine(cx - w * 0.55f, cy + h * 0.6f, cx + w * 0.15f, cy + h * 0.6f, iconPaint);
    }

    private void quote(Canvas c, Paint f, float x, float y, float s) {
        Path p = new Path();
        float w = s * 1.25f, h = s * 1.15f, rr = s * 0.35f;
        p.addRoundRect(x - w / 2, y - h / 2, x + w / 2, y + h / 2, rr, rr, Path.Direction.CW);
        c.drawPath(p, f);
        Path tail = new Path();                                 // la queue du guillemet
        tail.moveTo(x - w / 2, y + h / 2 - rr);
        tail.quadTo(x - w / 2 + s * 0.1f, y + h / 2 + s * 0.95f, x - w / 2 + s * 0.2f, y + h / 2 + s * 1.05f);
        tail.quadTo(x - w / 2 + s * 0.55f, y + h / 2 + s * 0.4f, x - w / 2 + s * 0.7f, y + h / 2 - 1);
        tail.close();
        c.drawPath(tail, f);
    }

    private void openForum() {
        String fp = prefs.getString("forum_pkg", "");
        if (fp.isEmpty()) fp = "com.facebook.ember";     // identifiant connu de Forum
        try {
            Intent i = fp.isEmpty() ? null : getPackageManager().getLaunchIntentForPackage(fp);
            if (i == null) {
                log("Forum : application pas encore détectée (page Forum du menu)");
                return;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            log("Forum introuvable : " + e);
        }
    }

    // Icône Forum : deux bulles de discussion, avec le libellé comme les autres onglets
    private void drawForum(Canvas c, Rect g) {
        if (true) { drawForumLogo(c, g); return; }
        iconStyle();
        float cx = g.centerX(), cy = g.top + g.height() * 0.40f, r = dp(11);
        c.drawRoundRect(cx - r * 1.4f, cy - r, cx + r * 0.6f, cy + r * 0.5f, r * 0.6f, r * 0.6f, iconPaint);
        c.drawRoundRect(cx - r * 0.4f, cy - r * 0.2f, cx + r * 1.5f, cy + r * 1.2f, r * 0.6f, r * 0.6f, iconPaint);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(0xFFB0B3B8);
        t.setTextSize(dp(15));
        t.setTextAlign(Paint.Align.CENTER);
        c.drawText("Forum", cx, g.top + g.height() * 0.86f, t);
    }

    // ---------- Instagram : section « Suggestions » de l'écran Notifications ----------
    // Le cache part du titre « Suggestions » et descend jusqu'à la barre du bas.

    private long igCheck = 0;
    private long igCachesAt = 0;                 // dernier calcul complet des caches Instagram
    private Map<String, Rect> igLastWant = null;
    private Rect igSugg = null;
    private boolean igLogged = false;

    private boolean igChat = false;

    /** Caches d'Instagram repris de l'ancienne application DF Instagram. */
    private void igCaches(List<Item> items, Map<String, Rect> want) {
        boolean chat = igChat;
        if (prefs.getBoolean("mask_recent", true) && recentPage(items)) {
            // page « Récent » : haut (flèche, recherche, titre) et colonne de droite
            want.put("ig4", maskTopRectIg());
            want.put("ig5", maskRightRectIg());
        }
        Rect menu = prefs.getBoolean("mask_menu", true) ? menuActionRect(items) : new Rect();
        if (!menu.isEmpty()) want.put("ig6", menu);
        Rect notif = prefs.getBoolean("mask_notif", true) ? notifRect(items) : new Rect();
        if (!notif.isEmpty()) want.put("ig7", notif);
        Rect sugg = prefs.getBoolean("mask_sugg", true) ? suggRect(items) : new Rect();
        if (!sugg.isEmpty()) want.put("ig8", sugg);
        if (!chat) {
            Rect reel = prefs.getBoolean("mask_reel", true) ? reelRect(items) : new Rect();
            if (!reel.isEmpty()) want.put("ig9", reel);
        } else if (prefs.getBoolean("mask_chat", true)) {
            want.put("ig10", pxRectIg("chat", 480, 149, 600, 112));    // nom et photo, en haut d'une conversation
        }
        if (chat && prefs.getBoolean("mask_chatpic", true)) {
            List<Rect> pics = chatPicRects(items);
            for (int i = 0; i < pics.size() && i < 4; i++) want.put("ig" + (11 + i), pics.get(i));
        }
    }

    private Rect maskTopRectIg() {
        return new Rect(0, dp(18), W, dp(115));
    }

    private Rect maskRightRectIg() {
        int w = dp(58);
        int top = dp(115);
        int bottom = H - dp(71);                   // le haut de la barre d'Instagram, comme IgMasque
        return new Rect(W - w, top, W, bottom);
    }

    private Rect pxRectIg(String p, int dx, int dy, int dw, int dh) {
        return new Rect(dx - dw / 2, dy - dh / 2, dx + dw / 2, dy + dh / 2);
    }

    /** La page « Récent » : titre « Récent » et champ de recherche ou « Voir tout », hors galerie. */
    private boolean recentPage(List<Item> items) {
        String title = null, gallery = null;
        boolean field = false;
        for (Item it : items) {
            if (!it.visible || it.r.isEmpty()) continue;
            String s = (it.text + " " + it.desc).toLowerCase(Locale.ROOT).trim();
            if (it.r.centerY() < H - dp(150)
                    && (s.contains("appareil photo") || s.contains("galerie")
                        || s.contains("gallery") || s.contains("pellicule"))) {
                gallery = s;
            }
            if (it.r.centerY() > H * 0.35) continue;
            if (it.node.isEditable()) field = true;
            if (s.equals("voir tout") || s.equals("see all") || s.equals("tout voir")) field = true;
            if (s.equals("récent") || s.equals("recent")) title = it.text + it.desc;
        }
        if (title != null && gallery != null) return false;
        if (title != null && !field) return false;
        return title != null;
    }

    private Rect menuActionRect(List<Item> items) {
        boolean page = false;
        Rect label = null;
        for (Item it : items) {
            if (!it.visible || it.r.isEmpty()) continue;
            if (it.r.centerY() > H - dp(150)) continue;
            String s = (it.text + " " + it.desc).toLowerCase(Locale.ROOT).trim();
            if (s.contains("sourdine") || s.contains("confidentialité")
                    || s.contains("thème") || s.contains("lien d'invitation")) page = true;
            boolean first = s.equals("profil") || s.equals("profile")
                    || s.equals("ajouter") || s.equals("add");
            if (first && it.r.left < W / 3 && it.r.centerY() < H * 0.6) {
                if (label == null || it.r.top < label.top) label = new Rect(it.r);
            }
        }
        if (!page || label == null) return new Rect();
        int up = dp(50), sx = dp(12);
        return new Rect(Math.max(0, label.left - sx), Math.max(0, label.top - up),
                Math.min(W, label.right + sx), Math.min(H, label.bottom + dp(10)));
    }

    private List<Rect> chatPicRects(List<Item> items) {
        List<Rect> out = new ArrayList<>();
        int pad = dp(4), min = dp(18), max = dp(44);
        for (Item it : items) {
            if (!it.visible || it.r.isEmpty()) continue;
            if (it.r.left > dp(50)) continue;
            if (it.r.centerY() < dp(90) || it.r.centerY() > H - dp(110)) continue;
            int w = it.r.width(), h = it.r.height();
            if (w < min || w > max || Math.abs(w - h) > dp(6)) continue;
            Rect r = new Rect(it.r);
            r.inset(-pad, -pad);
            boolean merged = false;
            for (Rect e : out) {
                if (Rect.intersects(e, r)) { e.union(r); merged = true; break; }
            }
            if (!merged && out.size() < 4) out.add(r);
        }
        return out;
    }

    private Rect notifRect(List<Item> items) {
        boolean page = false;
        Rect row = null;
        for (Item it : items) {
            if (!it.visible || it.r.isEmpty()) continue;
            String s = (it.text + " " + it.desc).toLowerCase(Locale.ROOT).trim();
            if (it.r.centerY() < H * 0.09 && s.startsWith("notification")) page = true;
            if (s.startsWith("demandes de suivi") || s.startsWith("follow request")
                    || s.startsWith("approuvez") || s.contains("ignorez les demandes")) {
                Rect r = new Rect(it.r);
                AccessibilityNodeInfo c = clickableNode(it.node);
                if (c != null) {
                    Rect box = new Rect();
                    c.getBoundsInScreen(box);
                    if (!box.isEmpty() && box.height() < dp(170)) r = box;
                }
                if (row == null) row = r;
                else if (r.bottom > row.bottom) row = r;
            }
        }
        if (!page) return new Rect();
        int top = row == null ? dp(64) : row.bottom + dp(13);
        int bottom = H - dp(71);
        if (bottom <= top) bottom = H;
        return new Rect(0, top, W, bottom);
    }

    private Rect suggRect(List<Item> items) {
        boolean page = false;
        Rect head = null;
        for (Item it : items) {
            if (!it.visible || it.r.isEmpty()) continue;
            String s = (it.text + " " + it.desc).toLowerCase(Locale.ROOT).trim();
            if (it.r.centerY() < H * 0.09
                    && (s.startsWith("demandes de suivi") || s.startsWith("follow request"))) page = true;
            if (s.equals("suggestions") || s.startsWith("suggestions ") || s.startsWith("suggestions pour")) {
                if (head == null || it.r.top < head.top) head = new Rect(it.r);
            }
        }
        if (!page || head == null) return new Rect();
        int top = Math.max(0, head.top - dp(10));
        int bottom = H - dp(71);
        if (bottom <= top) bottom = H;
        return new Rect(0, top, W, bottom);
    }

    private Rect reelRect(List<Item> items) {
        boolean signature = false;
        Rect follow = null;
        List<Rect> pics = new ArrayList<>();
        for (Item it : items) {
            if (!it.visible || it.r.isEmpty()) continue;
            String s = (it.text + " " + it.desc).toLowerCase(Locale.ROOT).trim();
            if (it.r.centerX() > W * 0.8
                    && (s.contains("aime") || s.equals("like") || s.contains("liker")
                        || s.contains("son original") || s.contains("audio original"))) {
                signature = true;
            }
            int cy = it.r.centerY();
            if (cy < H * 0.45 || cy > H * 0.93) continue;
            if (s.equals("suivre") || s.equals("s'abonner") || s.equals("follow")
                    || s.equals("se désabonner") || s.equals("abonné")) {
                if (follow == null) follow = new Rect(it.r);
            }
            if (it.node.isClickable() && it.r.left < W / 5
                    && Math.abs(it.r.width() - it.r.height()) < dp(12)
                    && it.r.width() > dp(28) && it.r.width() < dp(70)) {
                pics.add(new Rect(it.r));
            }
        }
        if (!signature) return new Rect();
        Rect row = follow;
        if (row == null) {
            for (Rect p : pics) if (row == null || p.top > row.top) row = new Rect(p);
            if (row == null) return new Rect();
        }
        for (Rect p : pics) {
            if (Math.abs(p.centerY() - row.centerY()) <= dp(30)) row.union(p);
        }
        if (row.height() > dp(80)) return new Rect();
        int pad = dp(6);
        return new Rect(0, Math.max(0, row.top - pad), Math.min(W, 860), Math.min(H, row.bottom + pad));
    }

    private void handleInstagram(AccessibilityNodeInfo root, long now) {
        adjusterTick();
        inWhatsApp = false;
        inFacebook = false;
        phase = 0;
        dimMasks = false;
        if (!prefs.getBoolean("ig_enabled", true)) {
            // caches désactivés : la barre suit quand même la discussion et le clavier
            metrics();
            igChat = editableAtBottom(root);
            ubarOn = prefs.getBoolean("ubar_on", true) && !igChat && imeTop() < 0;
            showMasks(new HashMap<>(), 0);
            schedule(200);
            return;
        }
        metrics();
        if (now - igCheck > 150) {
            igCheck = now;
            igSugg = null;
            igChat = editableAtBottom(root);
            igHome = false;
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("Pour vous")) {
                if (n.isVisibleToUser() && bounds(n).centerY() < H * 0.2) igHome = true;
            }
            // l'écran Notifications : son titre est en haut de l'écran
            boolean notifs = false;
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("Notifications")) {
                if (n.isVisibleToUser() && bounds(n).centerY() < H * 0.12) notifs = true;
            }
            if (notifs) {
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("Suggestions")) {
                    Rect r = bounds(n);
                    if (!n.isVisibleToUser() || r.isEmpty()) continue;
                    if (r.left > W * 0.5 || r.width() > W * 0.7) continue;   // le titre de section
                    if (igSugg == null || r.top < igSugg.top) igSugg = new Rect(r);
                }
                if (igSugg == null && !igLogged) {
                    igLogged = true;
                    List<Item> items = new ArrayList<>();
                    collect(root, 0, items, 1200);
                    lastDump = dump(items, INSTA);
                    log("Instagram : « Suggestions » pas trouvé (envoie-moi le diagnostic)");
                }
            }
        }
        // la barre s'efface dans une discussion et dès que le clavier est ouvert
        ubarOn = prefs.getBoolean("ubar_on", true) && !igChat && imeTop() < 0;
        // fluidité : le calcul complet (parcours de tout l'écran) est refait au plus toutes les 150 ms
        if (igLastWant != null && now - igCachesAt < 150) {
            showMasks(new HashMap<>(igLastWant), 0);
            schedule(200);
            return;
        }
        igCachesAt = now;
        Map<String, Rect> want = new HashMap<>();
        if (igSugg != null) {
            int top = Math.max((int) (H * 0.10), igSugg.top - dp(12));   // jamais sur la barre du haut
            int bottom = igBarTop();                                      // jusqu'à la barre du bas
            if (bottom > top + dp(20)) want.put("ig1", new Rect(0, top, W, bottom));
        }
        List<Item> igItems = new ArrayList<>();
        collect(root, 0, igItems, 1500);
        igCaches(igItems, want);
        if (igHome && !igChat && prefs.getBoolean("ig_home", true)) {
            // accueil : header et stories à gauche, zone du fil sous les icônes du haut ;
            // le cœur et l'avion en haut à droite restent accessibles
            want.put("ig2", new Rect(0, (int) (H * 0.025f), (int) (W * 0.49f), (int) (H * 0.85f)));
            want.put("ig3", new Rect((int) (W * 0.49f), (int) (H * 0.2f), W, (int) (H * 0.85f)));
        }
        if (!igChat && prefs.getBoolean("ig_search", true)) want.put("igsrch", igSearchRect());
        igLastWant = new HashMap<>(want);
        showMasks(want, 0);
        schedule(200);
    }

    /** Une conversation ouverte : son champ de saisie est en bas de l'écran. */
    private boolean editableAtBottom(AccessibilityNodeInfo root) {
        // Clavier ouvert : le champ de saisie remonte au-dessus de lui, il n'est plus
        // en bas de l'écran. On compare donc au bas de la zone visible, pas au bas de l'écran.
        int ime = imeTop();
        int floor = ime > 0 ? ime : H;
        List<Item> items = new ArrayList<>();
        collect(root, 0, items, 900);
        for (Item it : items) {
            if (it.visible && it.node.isEditable() && it.r.centerY() > floor - dp(120)) return true;
        }
        return false;
    }

    // Haut de la barre de navigation d'Instagram, mesuré sur ses onglets
    private int igBarTop() {
        int nav = 0;
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) nav = getResources().getDimensionPixelSize(id);
        return H - nav - dp(56);
    }

    // ---------- Personnalisation à la main de chaque bloc (toutes les applications) ----------
    // Panneau flottant : choix du bloc affiché, position, taille, forme et couleur.

    private String adjKey = null;
    private boolean adjLow = false;

    private void adjusterTick() {
        if (prefs.getBoolean("adjust", false)) showAdjuster(); else hideAdjuster();
    }

    private void showAdjuster() {
        if (adjuster != null) return;
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setBackgroundColor(0xEE1C1C1C);
        box.setPadding(dp(6), dp(6), dp(6), dp(6));

        final android.widget.TextView label = new android.widget.TextView(this);
        label.setTextColor(0xFFFFFFFF);
        label.setTextSize(12);
        box.addView(label);
        final Runnable refresh = () -> {
            if (adjKey == null || !shownKeys.contains(adjKey)) {
                adjKey = shownKeys.isEmpty() ? null : shownKeys.get(0);
            }
            if (adjKey == null) {
                label.setText("Aucun bloc affiché sur cet écran");
            } else {
                int sh = prefs.getInt("shape:" + adjKey, -1);
                String[] shapes = {"rectangle", "arrondi", "pastille"};
                label.setText(adjustName(adjKey) + "  ·  forme : " + (sh < 0 ? "auto" : shapes[sh])
                        + "  ·  " + String.format("#%06X", maskColor(adjKey) & 0xFFFFFF));
            }
            if (canvas != null) canvas.invalidate();
        };

        box.addView(row(new String[]{"◀ Bloc", "Bloc ▶", "Panneau ↕"}, new Runnable[]{
                () -> { cycle(-1); refresh.run(); },
                () -> { cycle(1); refresh.run(); },
                () -> {
                    adjLow = !adjLow;
                    WindowManager.LayoutParams lp = (WindowManager.LayoutParams) adjuster.getLayoutParams();
                    lp.y = (int) (H * (adjLow ? 0.55 : 0.12));
                    try { wm.updateViewLayout(adjuster, lp); } catch (Exception ignored) { }
                }}));
        box.addView(row(new String[]{"←", "→", "↑", "↓"}, new Runnable[]{
                () -> { nudge(-3, 0, -3, 0); refresh.run(); },
                () -> { nudge(3, 0, 3, 0); refresh.run(); },
                () -> { nudge(0, -3, 0, -3); refresh.run(); },
                () -> { nudge(0, 3, 0, 3); refresh.run(); }}));
        box.addView(row(new String[]{"larg −", "larg +", "haut −", "haut +"}, new Runnable[]{
                () -> { nudge(2, 0, -2, 0); refresh.run(); },
                () -> { nudge(-2, 0, 2, 0); refresh.run(); },
                () -> { nudge(0, 2, 0, -2); refresh.run(); },
                () -> { nudge(0, -2, 0, 2); refresh.run(); }}));
        box.addView(row(new String[]{"Forme", "Plus clair", "Plus foncé", "Réinit."}, new Runnable[]{
                () -> {
                    if (adjKey == null) return;
                    int sh = prefs.getInt("shape:" + adjKey, -1);
                    prefs.edit().putInt("shape:" + adjKey, sh >= 2 ? -1 : sh + 1).apply();
                    refresh.run();
                },
                () -> { tint(2, 2, 2); refresh.run(); },
                () -> { tint(-2, -2, -2); refresh.run(); },
                () -> {
                    if (adjKey == null) return;
                    prefs.edit().remove("adj:" + adjKey).remove("col:" + adjKey)
                            .remove("shape:" + adjKey).apply();
                    showMasks(lastWant, 0);
                    refresh.run();
                }}));
        box.addView(row(new String[]{"R −", "R +", "V −", "V +", "B −", "B +"}, new Runnable[]{
                () -> { tint(-1, 0, 0); refresh.run(); },
                () -> { tint(1, 0, 0); refresh.run(); },
                () -> { tint(0, -1, 0); refresh.run(); },
                () -> { tint(0, 1, 0); refresh.run(); },
                () -> { tint(0, 0, -1); refresh.run(); },
                () -> { tint(0, 0, 1); refresh.run(); }}));
        android.widget.Button done = new android.widget.Button(this);
        done.setText("Terminé");
        done.setOnClickListener(v -> {
            prefs.edit().putBoolean("adjust", false).apply();
            hideAdjuster();
            if (canvas != null) canvas.invalidate();
        });
        box.addView(done);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = (int) (H * (adjLow ? 0.55 : 0.12));
        lp.windowAnimations = 0;
        if (Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0);
        try {
            wm.addView(box, lp);
            adjuster = box;
        } catch (Exception e) {
            log("Réglage impossible : " + e);
        }
        refresh.run();
        // le panneau se remet à jour quand on change d'écran
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (adjuster == null) return;
                refresh.run();
                handler.postDelayed(this, 700);
            }
        }, 700);
    }

    private android.widget.LinearLayout row(String[] names, Runnable[] actions) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        for (int i = 0; i < names.length; i++) {
            final Runnable a = actions[i];
            android.widget.Button b = new android.widget.Button(this);
            b.setText(names[i]);
            b.setTextSize(11);
            b.setAllCaps(false);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(dp(2), 0, dp(2), 0);
            b.setOnClickListener(v -> a.run());
            row.addView(b, new android.widget.LinearLayout.LayoutParams(0,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        return row;
    }

    private void cycle(int dir) {
        if (shownKeys.isEmpty()) { adjKey = null; return; }
        int i = adjKey == null ? -1 : shownKeys.indexOf(adjKey);
        i = (i + dir + shownKeys.size()) % shownKeys.size();
        adjKey = shownKeys.get(i);
    }

    private void nudge(int dl, int dt, int dr, int db) {
        if (adjKey == null) return;
        int[] o = userOffsets(adjKey);
        o[0] += dl; o[1] += dt; o[2] += dr; o[3] += db;
        prefs.edit().putString("adj:" + adjKey, o[0] + "," + o[1] + "," + o[2] + "," + o[3]).apply();
        showMasks(lastShownRaw, 0);
    }

    private void tint(int dr, int dg, int db) {
        if (adjKey == null) return;
        int c = maskColor(adjKey);
        int n = Color.rgb(clamp(Color.red(c) + dr), clamp(Color.green(c) + dg), clamp(Color.blue(c) + db));
        prefs.edit().putString("col:" + adjKey, String.format("#%06X", n & 0xFFFFFF)).apply();
        if (canvas != null) canvas.invalidate();
    }

    private static String adjustName(String key) {
        switch (key) {
            case "title": return "WhatsApp · nom";
            case "cam": return "WhatsApp · appareil photo";
            case "metaai": return "WhatsApp · bouton IA";
            case "actus": return "WhatsApp · Actus";
            case "commu": return "WhatsApp · Communautés";
            case "disctxt": return "WhatsApp · texte Discussions";
            case "appelstxt": return "WhatsApp · texte Appels";
            case "fobar": return "Forum · barre";
            case "fbbar": return "Facebook · barre";
            case "msbar": return "Messenger · barre";
            case "ms5": return "Messenger · icônes du haut";
            case "ms6": return "Messenger · bouton Meta AI";
            case "fbsvback": return "Enregistrements · flèche";
            case "fbsvforum": return "Enregistrements · raccourci Forum";
            case "ig1": return "Instagram · Suggestions";
            case "ubar": return "Barre unique";
            case "igsrch": return "Instagram · Recherche";
            case "pont": return "Pont Gmail / Agenda";
            default:
                if (key.startsWith("fb")) return "Facebook · case " + key.substring(2);
                if (key.startsWith("fo")) return "Forum · case " + key.substring(2);
                if (key.startsWith("ms")) return "Messenger · case " + key.substring(2);
                return key;
        }
    }

    private void hideAdjuster() {
        if (adjuster == null) return;
        try { wm.removeView(adjuster); } catch (Exception ignored) { }
        adjuster = null;
    }

    // ---------- Pipette ----------

    private void showPicker() {
        if (picker != null) return;
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.setBackgroundColor(0x01000000);
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText("Touche la zone dont tu veux copier la couleur");
        t.setTextColor(0xFFFFFFFF);
        t.setBackgroundColor(0xCC000000);
        t.setPadding(dp(12), dp(12), dp(12), dp(12));
        android.widget.FrameLayout.LayoutParams flp = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
        flp.gravity = Gravity.TOP;
        flp.topMargin = dp(80);
        f.addView(t, flp);
        f.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == android.view.MotionEvent.ACTION_UP) {
                final int x = Math.round(ev.getRawX()), y = Math.round(ev.getRawY());
                hidePicker();
                handler.postDelayed(() -> sampleAt(x, y), 250);
            }
            return true;
        });

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = 0;
        lp.windowAnimations = 0;
        if (Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0);
        try {
            wm.addView(f, lp);
            picker = f;
            log("Pipette : en attente de ton appui");
        } catch (Exception e) {
            log("Pipette impossible : " + e);
        }
    }

    private void hidePicker() {
        if (picker == null) return;
        try { wm.removeView(picker); } catch (Exception ignored) { }
        picker = null;
    }

    private void sampleAt(int x, int y) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            log("Pipette : Android 11 minimum");
            prefs.edit().putBoolean("calibcolor", false).apply();
            return;
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult result) {
                    int color = 0;
                    try {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(result.getHardwareBuffer(), result.getColorSpace());
                        if (hw != null) {
                            Bitmap bmp = hw.copy(Bitmap.Config.ARGB_8888, false);
                            hw.recycle();
                            if (bmp != null) {
                                long r = 0, g = 0, b = 0;
                                int n = 0;
                                float sx = bmp.getWidth() / (float) W, sy = bmp.getHeight() / (float) H;
                                for (int dx = -2; dx <= 2; dx++) {
                                    for (int dy = -2; dy <= 2; dy++) {
                                        int px = Math.round((x + dx) * sx), py = Math.round((y + dy) * sy);
                                        if (px < 0 || py < 0 || px >= bmp.getWidth() || py >= bmp.getHeight()) continue;
                                        int c = bmp.getPixel(px, py);
                                        r += Color.red(c); g += Color.green(c); b += Color.blue(c);
                                        n++;
                                    }
                                }
                                if (n > 0) color = Color.rgb((int) (r / n), (int) (g / n), (int) (b / n));
                                bmp.recycle();
                            }
                        }
                        result.getHardwareBuffer().close();
                    } catch (Exception e) {
                        log("Pipette : " + e);
                    }
                    prefs.edit().putBoolean("calibcolor", false).apply();
                    if (color != 0) {
                        String hex = String.format("#%06X", color & 0xFFFFFF);
                        prefs.edit().putString(y < H * 0.2 ? KEY_TOP : "color", hex).apply();
                        painted.clear();
                        log("Pipette : couleur " + hex + " pour la zone "
                                + (y < H * 0.2 ? "haut" : "bas") + " (" + x + "," + y + ")");
                        schedule(30);
                    } else {
                        log("Pipette : mesure impossible");
                    }
                }
                @Override public void onFailure(int errorCode) {
                    prefs.edit().putBoolean("calibcolor", false).apply();
                    log("Pipette : capture refusée (" + errorCode + ")");
                }
            });
        } catch (Exception e) {
            prefs.edit().putBoolean("calibcolor", false).apply();
            log("Pipette : " + e);
        }
    }

    private String cacheKey(String cls) {
        return "cache:" + (cls == null || cls.isEmpty() ? "?" : cls) + ":" + W + "x" + H;
    }

    private void saveCache(Map<String, Rect> want) {
        StringBuilder sb = new StringBuilder();
        for (String k : KEYS) {
            Rect r = want.get(k);
            if (r == null) continue;
            sb.append(k).append(':').append(r.left).append(',').append(r.top).append(',')
                    .append(r.right).append(',').append(r.bottom).append(';');
        }
        String str = sb.toString();
        if (!str.equals(savedCacheStr)) {
            savedCacheStr = str;
            prefs.edit().putString(cacheKey(currentClass), str).putString(cacheKey(""), str).apply();
        }
    }

    private Map<String, Rect> loadCache(String cls) {
        Map<String, Rect> m = new HashMap<>();
        String str = prefs.getString(cacheKey(cls), "");
        if (str.isEmpty()) str = prefs.getString(cacheKey(""), "");
        for (String part : str.split(";")) {
            String[] kv = part.split(":");
            if (kv.length != 2 || !prefs.getBoolean(kv[0], true)) continue;
            String[] n = kv[1].split(",");
            if (n.length != 4) continue;
            try {
                m.put(kv[0], new Rect(Integer.parseInt(n[0]), Integer.parseInt(n[1]),
                        Integer.parseInt(n[2]), Integer.parseInt(n[3])));
            } catch (NumberFormatException ignored) { }
        }
        return m;
    }

    private boolean dimMasks = false;
    private boolean drawOnDisplay = true;

    class MaskCanvas extends View {
        private Map<String, Rect> shown = new HashMap<>();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        MaskCanvas(MaskService ctx) {
            super(ctx);
            setWillNotDraw(false);
        }

        private int shownUbarApp = -1;   // application de la barre au dernier dessin

        private int shownCover = -1;

        void set(Map<String, Rect> want) {
            if (want.equals(shown) && shownUbarApp == ubarActive && shownCover == coverApp) return;
            shownCover = coverApp;
            shown = new HashMap<>(want);
            shownUbarApp = ubarActive;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            drawMasks(c);
            drawCover(c);
        }

        /** Le voile de passage, par-dessus les caches, avec un fondu des deux côtés. */
        private void drawCover(Canvas c) {
            int a;
            long now = SystemClock.uptimeMillis();
            if (coverApp > 0) {
                int fade = prefs.getInt("cover_fade", 150);
                long el = now - coverAt;
                a = fade > 0 && el < fade ? (int) (255L * el / fade) : 255;
            } else if (coverEndAt > 0) {
                int fade = prefs.getInt("cover_fade", 150);
                long el = now - coverEndAt;
                if (fade <= 0 || el >= fade) { coverEndAt = 0; coverSlot = 0; return; }
                a = (int) (255 - 255L * el / fade);
            } else {
                return;
            }
            c.drawColor(a << 24);
            Rect g = new Rect(W / 2 - dp(40), H / 2 - dp(40), W / 2 + dp(40), H / 2 + dp(40));
            iconColor = (a << 24) | 0x00E4E6EB;
            // Surtout pas de sortie anticipée ici : la dernière ligne de cette méthode
            // est ce qui relance le dessin, donc sans elle le fondu se fige à mi-chemin.
            Path ic = coverSlot > 0 ? barIcon(coverSlot)
                    : coverIcon == 1 ? phos_wa() : coverIcon == 2 ? phos_ig()
                    : coverIcon == 3 ? phos_sms() : coverIcon == 4 ? phos_gmail()
                    : coverIcon == 6 ? phos_tg() : coverIcon == 7 ? phos_sg()
                    : coverIcon == 8 ? phos_agenda()
                    : coverIcon == 9 ? phos_fb() : coverIcon == 10 ? phos_forum()
                    : coverIcon == 11 ? phos_messenger()
                    : phos_phone2();
            fillIcon(c, g, ic, prefs.getInt("cover_icon", 44));
            iconColor = 0xFFFFFFFF;
            if (a < 255 || coverEndAt > 0) postInvalidateOnAnimation();
        }

        private void drawMasks(Canvas c) {
            for (Map.Entry<String, Rect> e : shown.entrySet()) {
                if (e.getKey().matches("ig(9|1[0-4])") || e.getKey().equals("kplus")) continue;   // caches invisibles : ils avalent juste l'appui
                Rect g = maskRect(e.getKey(), e.getValue());
                paint.setColor(maskColor(e.getKey()));
                int shape = prefs.getInt("shape:" + e.getKey(), -1);
                if (shape >= 0) {
                    // forme choisie à la main : 0 rectangle, 1 coins arrondis, 2 pastille
                    float rad = shape == 0 ? 0 : (shape == 1 ? dp(12) : Math.min(g.width(), g.height()) / 2f);
                    c.drawRoundRect(g.left, g.top, g.right, g.bottom, rad, rad, paint);
                    drawIcons(c, e.getKey(), g);
                } else if (e.getKey().equals("ms6") && (prefs.getBoolean("ai_debug", false)
                        || prefs.getBoolean("adjust", false))) {
                    // mode réglage : rectangle rouge, on voit le vrai bouton à travers
                    Paint fill = new Paint();
                    fill.setColor(0x33FF1744);
                    c.drawRect(g.left, g.top, g.right, g.bottom, fill);
                    Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
                    red.setColor(0xFFFF1744);
                    red.setStyle(Paint.Style.STROKE);
                    red.setStrokeWidth(dp(2));
                    c.drawRect(g.left + dp(1), g.top + dp(1), g.right - dp(1), g.bottom - dp(1), red);
                } else if (e.getKey().equals("ms6")) {
                    float rad = g.height() / 2f;       // rond replié, pastille allongée dépliée
                    c.drawRoundRect(g.left, g.top, g.right, g.bottom, rad, rad, paint);
                } else if (e.getKey().equals("metaai")) {
                    float rad = g.width() > g.height() * 1.4f
                            ? g.height() / 2f : Math.min(g.width(), g.height()) * 0.30f;
                    c.drawRoundRect(g.left, g.top, g.right, g.bottom, rad, rad, paint);
                } else if (e.getKey().equals("pont")) {
                    drawPont(c, g);
                } else if (e.getKey().equals("ptop")) {
                    drawPhoneTop(c, g);
                } else {
                    c.drawRect(g.left, g.top, g.right, g.bottom, paint);
                    drawIcons(c, e.getKey(), g);
                }
                if (adjuster != null && e.getKey().equals(adjKey)) {     // bloc en cours de réglage
                    Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
                    red.setColor(0xFFFF1744);
                    red.setStyle(Paint.Style.STROKE);
                    red.setStrokeWidth(dp(2));
                    c.drawRect(g.left + dp(1), g.top + dp(1), g.right - dp(1), g.bottom - dp(1), red);
                }
            }
        }
    }

    /** Le pont : pastille ronde, ombre portée, et l'icône de l'application visée. */
    private void drawPont(Canvas c, Rect g) {
        float r = Math.min(g.width(), g.height()) / 2f;
        Paint ombre = new Paint(Paint.ANTI_ALIAS_FLAG);
        ombre.setColor(0x55000000);
        c.drawCircle(g.centerX(), g.centerY() + dp(2), r, ombre);
        Paint fond = new Paint(Paint.ANTI_ALIAS_FLAG);
        fond.setColor(maskColor("pont"));
        c.drawCircle(g.centerX(), g.centerY(), r, fond);
        int memo = iconColor;
        iconColor = 0xFFFFFFFF;
        fillIcon(c, g, pontApp == 8 ? phos_gmail() : phos_agenda(),
                prefs.getInt("pont_icon", 26));
        iconColor = memo;
    }

    private void drawIcons(Canvas c, String key, Rect g) {
        {
            {
                {
                    if (key.equals("igsrch")) {
                        iconColor = 0xFFFFFFFF;
                        fillIcon(c, g, phos_search(), prefs.getInt("igsrch_icon", 24));
                    }
                    else if (key.equals("ubar")) drawUnifiedBar(c, g);
                    else if (key.equals("fobar") || key.equals("fbbar")) drawFakeBar(c, g);
                    else if (key.equals("msbar")) drawFakeBar(c, g);
                    else if (key.equals("fo5"))
                        fillIcon(c, g, phos_messenger(), prefs.getInt("meta_icon", 24));
                    else if (key.equals("fo3"))
                        fillIcon(c, g, phos_bookmark(), prefs.getInt("meta_icon", 24));
                    else if (key.equals("ms4"))
                        fillIcon(c, g, phos_forum(), prefs.getInt("meta_icon", 24));
                }
            }
        }
    }

    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void iconStyle() {
        iconPaint.setColor(iconColor);
        iconPaint.setStyle(Paint.Style.STROKE);
        iconPaint.setStrokeWidth(dp(2) + dp(1) / 3f);
        iconPaint.setStrokeJoin(Paint.Join.ROUND);
        iconPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    // Icône Messenger : bulle ronde avec l'éclair
    private void drawMessenger(Canvas c, Rect g) {
        iconStyle();
        float cx = g.centerX(), cy = g.centerY() - dp(1), r = dp(12);
        Path p = new Path();
        p.addCircle(cx, cy, r, Path.Direction.CW);
        c.drawPath(p, iconPaint);
        Path tail = new Path();
        tail.moveTo(cx - r * 0.75f, cy + r * 0.55f);
        tail.lineTo(cx - r * 0.95f, cy + r * 1.15f);
        tail.lineTo(cx - r * 0.25f, cy + r * 0.95f);
        c.drawPath(tail, iconPaint);
        Path bolt = new Path();
        bolt.moveTo(cx - r * 0.55f, cy + r * 0.22f);
        bolt.lineTo(cx - r * 0.18f, cy - r * 0.22f);
        bolt.lineTo(cx + r * 0.08f, cy + r * 0.04f);
        bolt.lineTo(cx + r * 0.55f, cy - r * 0.3f);
        bolt.lineTo(cx + r * 0.18f, cy + r * 0.14f);
        bolt.lineTo(cx - r * 0.08f, cy - r * 0.1f);
        bolt.close();
        Paint fill = new Paint(iconPaint);
        fill.setStyle(Paint.Style.FILL_AND_STROKE);
        fill.setStrokeWidth(dp(1));
        c.drawPath(bolt, fill);
    }

    // Icône Enregistrements : marque-page
    private void drawBookmark(Canvas c, Rect g) {
        iconStyle();
        float cx = g.centerX(), cy = g.centerY(), w = dp(8), h = dp(11);
        Path p = new Path();
        p.moveTo(cx - w, cy - h);
        p.lineTo(cx + w, cy - h);
        p.lineTo(cx + w, cy + h);
        p.lineTo(cx, cy + h * 0.45f);
        p.lineTo(cx - w, cy + h);
        p.close();
        c.drawPath(p, iconPaint);
    }

    private Rect maskRect(String key, Rect r) {
        boolean tab = key.equals("actus") || key.equals("commu")
                || key.equals("disctxt") || key.equals("appelstxt");
        int m = (key.startsWith("fb") || key.startsWith("fo") || key.startsWith("ms")
                || key.startsWith("ig") || key.equals("ubar") || key.equals("ptop")
                || key.equals("kplus") || key.equals("pont"))
                ? 0 : prefs.getInt("margin", 8);   // marge permanente, réglable
        Rect g = tab ? new Rect(r.left - m, r.top + dp(1), r.right + m, r.bottom + m)
                     : new Rect(r.left - m, r.top - m, r.right + m, r.bottom + m);

        return g;
    }

    private long expandUntil = 0;
    private long fastUntil = 0;
    private long showAt = 0;
    private boolean wasHome = true;

    // Un mouvement ou un changement d'écran déclenche la marge de transition
    private void noteMotion(long now, Map<String, Rect> want) {
        boolean moved = want.size() != lastWant.size();
        if (!moved) {
            for (Map.Entry<String, Rect> e : want.entrySet()) {
                Rect old = lastWant.get(e.getKey());
                if (old == null || Math.abs(old.top - e.getValue().top) > 2
                        || Math.abs(old.left - e.getValue().left) > 2) {
                    moved = true;
                    break;
                }
            }
        }
        if (moved) expandUntil = now + 400;
        if (now < expandUntil) {
            if (canvas != null) canvas.invalidate();
            schedule(16);
        } else if (now < fastUntil) {
            schedule(16);       // juste après un appui : on suit l'écran image par image
        }
    }

    private SurfaceControlViewHost host = null;
    private MaskCanvas hostCanvas = null;
    private int hostW = 0, hostH = 0;
    private int attachedWindowId = -1;
    private boolean attachOk = true;

    // Android 14+ : on colle notre calque À LA FENÊTRE de WhatsApp. Il est alors composé
    // avec elle : il suit ses animations, s'assombrit avec elle et disparaît avec elle.
    private boolean attachOverlay(Scan sc, Map<String, Rect> want) {
        if (Build.VERSION.SDK_INT < 34 || !attachOk || sc.homeWindowId == -1) return false;
        Rect wb = sc.homeBounds;
        if (wb.isEmpty()) return false;
        try {
            if (host == null) {
                Display display = ((android.hardware.display.DisplayManager)
                        getSystemService(DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
                host = new SurfaceControlViewHost(this, display, (android.os.IBinder) null);
                hostCanvas = new MaskCanvas(this);
                host.setView(hostCanvas, wb.width(), wb.height());
                hostW = wb.width();
                hostH = wb.height();
            } else if (hostW != wb.width() || hostH != wb.height()) {
                host.relayout(wb.width(), wb.height());
                hostW = wb.width();
                hostH = wb.height();
            }
            if (attachedWindowId != sc.homeWindowId) {
                attachAccessibilityOverlayToWindow(sc.homeWindowId,
                        host.getSurfacePackage().getSurfaceControl());
                attachedWindowId = sc.homeWindowId;
                log("Calque attaché à la fenêtre de WhatsApp");
            }
            Map<String, Rect> local = new HashMap<>();
            for (Map.Entry<String, Rect> e : want.entrySet()) {
                Rect r = e.getValue();
                local.put(e.getKey(), new Rect(r.left - wb.left, r.top - wb.top,
                        r.right - wb.left, r.bottom - wb.top));
            }
            hostCanvas.set(local);
            return true;
        } catch (Throwable t) {
            attachOk = false;
            log("Calque attaché impossible, mode normal : " + t);
            return false;
        }
    }

    private void ensureCanvas() {
        if (wm == null) return;
        if (canvas != null && !canvas.isAttachedToWindow()) {
            try { wm.removeView(canvas); } catch (Exception ignored) { }
            canvas = null;
            log("Calque perdu, recréation");
        }
        if (canvas != null) return;
        MaskCanvas c = new MaskCanvas(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = 0;
        lp.windowAnimations = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        if (Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0);
        try {
            wm.addView(c, lp);
            canvas = c;
        } catch (Exception e) {
            log("Calque impossible : " + e);
        }
    }

    // Le dessin se fait dans une seule fenêtre transparente (instantané, une image suffit) ;
    // les petites fenêtres ci-dessous ne servent plus qu'à bloquer le toucher.
    private void showMasks(Map<String, Rect> want0, int unusedColor) {
        if (wm == null) return;
        if (ubarActive == 5 && prefs.getBoolean("phone_top", true)) {
            want0 = new HashMap<>(want0);
            want0.put("ptop", ptopRect());
        }
        if (pontApp > 0 && prefs.getBoolean("pont_on", true) && imeTop() < 0) {
            want0 = new HashMap<>(want0);
            want0.put("pont", pontRect());
        }
        if (ubarOn && imeTop() < 0) {
            // le clavier ouvert cache la barre, dans toutes les applications ;
            // la barre unique remplace l'ancienne barre de WhatsApp (onglets du bas)
            want0 = new HashMap<>(want0);
            want0.remove("actus");
            want0.remove("commu");
            want0.remove("disctxt");
            want0.remove("appelstxt");
            want0.put("ubar", ubarRect());
        }
        lastShownRaw = new HashMap<>(want0);
        Map<String, Rect> want = applyUser(want0);      // réglages à la main de chaque bloc
        shownKeys.clear();
        shownKeys.addAll(want.keySet());
        java.util.Collections.sort(shownKeys);
        ensureCanvas();
        if (canvas != null) canvas.set(drawOnDisplay ? want : new HashMap<>());
        long ageVoile = SystemClock.uptimeMillis() - coverAt;
        if (coverApp > 0 && coverApp == coverCur
                && ageVoile >= prefs.getInt("cover_min", 600)
                && (!want.isEmpty() || ageVoile > 400)) {
            // Le voile ne se lève que lorsque les caches de l'application visée sont
            // posés ET stables : deux passages de suite doivent donner les mêmes.
            // Sans cela il se lèverait sur un écran encore à moitié construit.
            java.util.Set<String> keys = new java.util.HashSet<>(want.keySet());
            if (keys.equals(coverKeys)) {
                handler.removeCallbacks(coverOff);
                handler.post(coverOff);
                dernierCouvert = coverApp;
            }
            coverKeys = keys;
        } else if (coverApp == 0) {
            coverKeys = null;
        }
        // les fenêtres ci-dessous ne servent qu'à bloquer le toucher : on les met à jour
        // juste après, pour ne pas retarder l'image
        final Map<String, Rect> copy = new HashMap<>(want);
        handler.post(() -> touchWindows(copy));
    }

    private final List<String> shownKeys = new ArrayList<>();
    private Map<String, Rect> lastShownRaw = new HashMap<>();

    // Décalage des bords (gauche, haut, droite, bas) enregistré pour chaque bloc
    private int[] userOffsets(String key) {
        String[] n = prefs.getString("adj:" + key, "").split(",");
        int[] o = new int[4];
        if (n.length == 4) {
            try { for (int i = 0; i < 4; i++) o[i] = Integer.parseInt(n[i]); } catch (Exception ignored) { }
        }
        return o;
    }

    private Map<String, Rect> applyUser(Map<String, Rect> in) {
        Map<String, Rect> out = new HashMap<>();
        for (Map.Entry<String, Rect> e : in.entrySet()) {
            int[] o = userOffsets(e.getKey());
            Rect r = e.getValue();
            out.put(e.getKey(), new Rect(r.left + o[0], r.top + o[1], r.right + o[2], r.bottom + o[3]));
        }
        return out;
    }

    private void touchWindows(Map<String, Rect> want) {
        if (wm == null) return;
        int m = dp(2);
        for (String key : KEYS) {
            Rect r = want.get(key);
            View v = slots.get(key);

            if (r == null || r.isEmpty()) {
                if (v != null && v.getVisibility() == View.VISIBLE) {
                    v.setVisibility(View.INVISIBLE);
                    WindowManager.LayoutParams lp = (WindowManager.LayoutParams) v.getLayoutParams();
                    lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                    try { wm.updateViewLayout(v, lp); } catch (Exception ignored) { }
                }
                continue;
            }
            Rect g = maskRect(key, r);
            if (key.equals("ubar") && prefs.getBoolean("ubar_cover_nav", true)) {
                // le dessin recouvre les traits de navigation, mais pas la zone tactile :
                // les boutons du téléphone continuent de répondre
                int stop = H - navBarPx();
                if (g.bottom > stop && stop > g.top) g = new Rect(g.left, g.top, g.right, stop);
            }

            if (v == null) {
                v = new View(this);
                paint(v, key, maskColor(key));
                v.setClickable(true);
                if (key.equals("fo5")) v.setOnClickListener(x -> openMessenger());
                else if (key.equals("fo3")) v.setOnClickListener(x -> openSaved());
                else if (key.equals("ms4")) v.setOnClickListener(x -> openForum());
                else if (key.equals("fbsvforum")) v.setOnClickListener(x -> openForum());

                else if (key.equals("igsrch")) v.setOnTouchListener((vv, ev) -> {
                    if (ev.getAction() == android.view.MotionEvent.ACTION_UP) igSearch();
                    return true;
                });
                else if (key.equals("ubar")) v.setOnTouchListener((vv, ev) -> {
                    if (ev.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                        downX = ev.getRawX();
                        downY = ev.getRawY();
                    } else if (ev.getAction() == android.view.MotionEvent.ACTION_UP) {
                        float mx = ev.getRawX() - downX, my = ev.getRawY() - downY;
                        // un vrai balayage horizontal change de page, sinon c'est un appui
                        if (Math.abs(mx) > dp(prefs.getInt("page_swipe", 50))
                                && Math.abs(mx) > Math.abs(my)) {
                            changeBarPage(mx < 0 ? 1 : -1);
                        } else {
                            ubarTap(ev.getRawX());
                        }
                    }
                    return true;
                });
                else if (key.equals("pont")) v.setOnTouchListener((vv, ev) -> {
                    if (ev.getAction() == android.view.MotionEvent.ACTION_UP) pontTap();
                    return true;
                });
                else if (key.equals("kplus")) v.setOnTouchListener((vv, ev) -> {
                    if (ev.getAction() == android.view.MotionEvent.ACTION_UP) kiwiHomeTap();
                    return true;
                });
                else if (key.equals("ptop")) v.setOnTouchListener((vv, ev) -> {
                    if (ev.getAction() == android.view.MotionEvent.ACTION_UP) phoneTopTap(ev.getRawX());
                    return true;
                });
                else if (key.equals("fobar") || key.equals("fbbar") || key.equals("msbar"))
                    v.setOnTouchListener((vv, ev) -> {
                        if (ev.getAction() == android.view.MotionEvent.ACTION_UP) barTap(ev.getRawX());
                        return true;
                    });
                try { wm.addView(v, params(g)); slots.put(key, v); } catch (Exception ignored) { }
                continue;
            }
            paint(v, key, maskColor(key));
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) v.getLayoutParams();
            boolean changed = false;
            if ((lp.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) {
                lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                changed = true;
            }
            if (lp.x != g.left || lp.y != g.top || lp.width != g.width() || lp.height != g.height()) {
                lp.x = g.left;
                lp.y = g.top;
                lp.width = g.width();
                lp.height = g.height();
                changed = true;
            }
            if (changed) {
                try { wm.updateViewLayout(v, lp); } catch (Exception ignored) { }
            }
            if (v.getVisibility() != View.VISIBLE) v.setVisibility(View.VISIBLE);
        }
    }

    private final Map<String, Integer> painted = new HashMap<>();

    private void paint(View v, String key, int color) {
        v.setBackgroundColor(Color.TRANSPARENT);   // le visuel est dessiné par le calque
    }

    private WindowManager.LayoutParams params(Rect r) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                r.width(), r.height(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = r.left;
        lp.y = r.top;
        lp.windowAnimations = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        if (Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0);
        return lp;
    }

    // ---------- Outils ----------

    private Item makeItem(AccessibilityNodeInfo n, int depth) {
        Item it = new Item();
        it.node = n;
        it.depth = depth;
        it.text = n.getText() == null ? "" : n.getText().toString().trim();
        it.desc = n.getContentDescription() == null ? "" : n.getContentDescription().toString().trim();
        it.id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName();
        String cls = n.getClassName() == null ? "" : n.getClassName().toString();
        it.cls = cls.substring(cls.lastIndexOf('.') + 1);
        it.visible = n.isVisibleToUser();
        n.getBoundsInScreen(it.r);
        return it;
    }

    private void collect(AccessibilityNodeInfo n, int depth, List<Item> out, int max) {
        if (n == null || depth > 45 || out.size() >= max) return;
        out.add(makeItem(n, depth));
        int count = n.getChildCount();
        for (int i = 0; i < count && out.size() < max; i++) collect(n.getChild(i), depth + 1, out, max);
    }

    private AccessibilityNodeInfo clickableNode(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 4 && cur != null; i++) {
            if (cur.isClickable()) {
                if (bounds(cur).width() < W * 0.6) return cur;
                break;
            }
            cur = cur.getParent();
        }
        return n;
    }

    private static Rect bounds(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return r;
    }

    private String dump(List<Item> items, String pkg) {
        StringBuilder sb = new StringBuilder("Paquet : " + pkg + "\n");
        for (Item it : items) {
            if (sb.length() > 40000) { sb.append("…(tronqué)"); break; }
            if (!it.visible) continue;
            for (int i = 0; i < Math.min(it.depth, 20); i++) sb.append(' ');
            sb.append(it.cls);
            if (!it.text.isEmpty()) sb.append(" \"").append(it.text).append('"');
            if (!it.desc.isEmpty()) sb.append(" [").append(it.desc).append(']');
            if (!it.id.isEmpty()) sb.append(" #").append(it.id.replace(pkg + ":id/", ""));
            sb.append(' ').append(it.r.toShortString());
            if (it.node.isClickable()) sb.append(" CLIC");
            if (it.node.isSelected() || it.node.isChecked()) sb.append(" SELECT");
            if (it.node.isScrollable()) sb.append(" SCROLL");
            sb.append('\n');
        }
        return sb.toString();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static String norm(String s) {
        return s == null ? "" : s.replace('\u2019', '\'').replace("\u200E", "").trim().toLowerCase(Locale.ROOT);
    }

    private static boolean is(Item it, String... words) {
        String t = norm(it.text), d = norm(it.desc);
        for (String w : words) {
            String x = norm(w);
            if (t.equals(x) || d.equals(x)) return true;
        }
        return false;
    }

    private static boolean starts(Item it, String w) {
        String x = norm(w), t = norm(it.text), d = norm(it.desc);
        if (x.isEmpty()) return false;
        return (!t.isEmpty() && t.startsWith(x)) || (!d.isEmpty() && d.startsWith(x));
    }

    private static boolean has(Item it, String w) {
        String x = norm(w);
        return norm(it.text).contains(x) || norm(it.desc).contains(x);
    }
}

package com.perso.couleurmasque;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Locale;

/**
 * Éteint la correction des couleurs quand une application de la liste passe devant,
 * et la rallume dès qu'on en sort.
 *
 * Le réglage vit dans Settings.Secure, donc l'application a besoin du droit
 * WRITE_SECURE_SETTINGS, accordé une seule fois par ADB.
 */
public class CouleurService extends AccessibilityService {

    static final String PREFS = "couleur";
    /** Clés cachées d'Android, stables depuis Lollipop. */
    static final String ACTIF = "accessibility_display_daltonizer_enabled";
    static final String MODE = "accessibility_display_daltonizer";

    static volatile boolean running = false;
    private static final java.util.ArrayDeque<String> JOURNAL = new java.util.ArrayDeque<>();

    private String devant = "";
    private boolean eteintParNous = false;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        log("Service connecté");
    }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(android.content.Intent i) {
        running = false;
        if (eteintParNous) rallumer(getSharedPreferences(PREFS, MODE_PRIVATE), "service arrêté");
        return super.onUnbind(i);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean("on", true)) return;

        String pkg = devantReel(String.valueOf(e.getPackageName()));
        if (pkg == null) return;
        if (pkg.equals(getPackageName())) return;          // nos propres réglages

        boolean change = !pkg.equals(devant);
        devant = pkg;

        boolean listee = estListee(prefs, pkg);
        if (listee && !eteintParNous) eteindre(prefs, pkg);
        else if (!listee && eteintParNous) rallumer(prefs, pkg);
        else if (change && prefs.getBoolean("journal_tout", false)) log("Devant : " + pkg);
    }

    /**
     * L'application réellement au premier plan.
     *
     * Le clavier, le panneau système et les boîtes de dialogue déclenchent eux aussi un
     * changement de fenêtre, avec leur propre nom de paquet. En s'y fiant, le masque
     * croyait avoir quitté l'application et rallumait la correction : la couleur revenait
     * dès que le clavier s'ouvrait. On interroge donc la fenêtre active, qui reste celle
     * de l'application en dessous.
     */
    private String devantReel(String duEvenement) {
        try {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null) {
                String p = String.valueOf(r.getPackageName());
                if (!p.equals("null") && !p.isEmpty()) return p;
            }
        } catch (Exception ignored) { }
        if (duEvenement == null || duEvenement.equals("null") || duEvenement.isEmpty()) return null;
        if (duEvenement.contains("inputmethod") || duEvenement.contains("honeyboard")
                || duEvenement.contains("keyboard") || duEvenement.contains("systemui")) {
            return null;
        }
        return duEvenement;
    }

    static boolean estListee(SharedPreferences prefs, String pkg) {
        String liste = prefs.getString("apps", "");
        if (liste.isEmpty()) return false;
        for (String l : liste.split("\n")) {
            if (l.trim().equalsIgnoreCase(pkg)) return true;
        }
        return false;
    }

    /** On note le mode choisi par l'utilisateur avant d'éteindre, pour le remettre ensuite. */
    private void eteindre(SharedPreferences prefs, String pkg) {
        int actif = lire(this, ACTIF, 0);
        if (actif == 0) return;                 // déjà éteinte : ce n'est pas à nous de la gérer
        int mode = lire(this, MODE, 0);
        prefs.edit().putInt("mode_garde", mode).apply();
        if (ecrire(this, ACTIF, 0)) {
            eteintParNous = true;
            log("Éteinte pour " + pkg);
        } else {
            log("Refusé : l'autorisation ADB manque");
        }
    }

    private void rallumer(SharedPreferences prefs, String pkg) {
        int mode = prefs.getInt("mode_garde", -1);
        if (mode >= 0) ecrire(this, MODE, mode);
        if (ecrire(this, ACTIF, 1)) {
            eteintParNous = false;
            log("Rallumée en quittant (" + pkg + ")");
        } else {
            log("Refusé : l'autorisation ADB manque");
        }
    }

    // ---------- accès au réglage ----------

    static int lire(Context c, String cle, int defaut) {
        try { return Settings.Secure.getInt(c.getContentResolver(), cle, defaut); }
        catch (Exception e) { return defaut; }
    }

    static boolean ecrire(Context c, String cle, int valeur) {
        try { return Settings.Secure.putInt(c.getContentResolver(), cle, valeur); }
        catch (Exception e) { return false; }
    }

    static boolean autorise(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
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

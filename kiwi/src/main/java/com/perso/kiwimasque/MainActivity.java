package com.perso.kiwimasque;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status;
    private TextView chosen;
    private TextView method;
    private TextView journal;
    private TextView mode;
    private TextView learned;
    private TextView inspect;
    private LinearLayout root;
    private LinearLayout appList;
    private boolean allApps = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(KiwiService.PREFS, MODE_PRIVATE);
        int pad = dp(16);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, dp(40));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, 0, 0, dp(10));
        root.addView(status);
        button("Ouvrir les réglages d'accessibilité",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        title("Kiwi Masque");
        help("Une seule mission : quand tu touches le « + » en bas à droite de la barre "
                + "des onglets, créer un nouvel onglet dans le groupe où tu es.");
        check("on", "Activer", true);

        title("Navigateur");
        chosen = new TextView(this);
        chosen.setTextSize(13);
        chosen.setPadding(0, 0, 0, dp(6));
        root.addView(chosen);
        help("Choisis l'application à surveiller. Les navigateurs sont listés en premier.");
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        root.addView(appList);
        button("Afficher toutes les applications", () -> { allApps = true; fillApps(); });

        title("Comment créer l'onglet");
        method = new TextView(this);
        method.setTextSize(13);
        method.setPadding(0, 0, 0, dp(6));
        root.addView(method);
        help("Le « + » du haut n'est jamais touché. Trois façons de faire : garde celle "
                + "qui crée vraiment un onglet dans ton groupe.");
        button("1 · Ouvrir une adresse dans un onglet neuf", () -> setMode("url"));
        button("2 · Menu ⋮ puis « Nouvel onglet »", () -> setMode("menu"));
        button("3 · Le bouton Accueil", () -> setMode("home"));
        text("url", "", "Adresse, pour la façon 1");

        title("Bouton extension")
        ;
        help("Un bouton posé sur la fin de la barre d'adresse, à gauche du « + ». Il prend la "
                + "couleur de la barre du haut et referme la pilule d'adresse par un bord "
                + "arrondi, pour que ça paraisse normal. Il ouvre l'adresse que tu écris ici : "
                + "page d'extension, signet, n'importe quelle adresse. Si Android refuse le "
                + "lien, l'application l'écrit dans la barre d'adresse et valide.");
        check("ext_on", "Afficher le bouton", true);
        help("Le plus simple, une seule fois : dans Kiwi, ouvre la page de ton extension, "
                + "touche la barre d'adresse, appui long sur le texte, Copier. Reviens ici et "
                + "touche « Coller l'adresse copiée » plus bas. C'est fait. "
                + "L'appui long sur le bouton tente la même chose automatiquement, "
                + "et la façon PAR LE MENU ⋮ reste là en secours.");
        title("Inspecteur : comment ce bouton est-il reconnu ?");
        help("Pour comprendre plutôt que deviner. Touche le bouton ci-dessous, le navigateur "
                + "s'ouvre, puis ouvre ton extension comme d'habitude. Les trois appuis suivants "
                + "sont décrits ici : identifiant interne, texte, classe, position. "
                + "Une classe « android.view.View » sans identifiant veut dire que l'élément "
                + "est dans une page web : il n'est alors atteignable que par sa position.");
        inspect = new TextView(this);
        inspect.setTextSize(12);
        inspect.setTypeface(Typeface.MONOSPACE);
        inspect.setTextIsSelectable(true);
        inspect.setPadding(0, dp(4), 0, dp(6));
        root.addView(inspect);
        button("🔍  Décrire mes 3 prochains appuis", () -> {
            prefs.edit().putInt("inspect_left", 3).putString("inspect_result", "").apply();
            toast("Ouvre ton extension : les 3 appuis seront décrits");
            Intent i = getPackageManager().getLaunchIntentForPackage(
                    prefs.getString("pkg", KiwiService.DEFAULT_PKG));
            if (i == null) { toast("Navigateur introuvable"); return; }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        });
        button("Ouvrir par cet élément", () -> {
            prefs.edit().putString("ext_mode", "id").apply();
            refresh();
        });

        title("Apprendre l'ouverture (recommandé pour une popup)");
        help("L'application te regarde ouvrir ton extension à la main, puis refait les mêmes "
                + "gestes. C'est la seule façon fiable pour une fenêtre surgissante, "
                + "qui n'a pas d'adresse.\n"
                + "1. Touche « Commencer à apprendre » : le navigateur s'ouvre.\n"
                + "2. Ouvre ton extension comme d'habitude, sans te presser.\n"
                + "3. Reviens ici et touche « J'ai fini ».");
        learned = new TextView(this);
        learned.setTextSize(13);
        learned.setPadding(0, dp(4), 0, dp(6));
        root.addView(learned);
        button("1 · Commencer à apprendre", () -> {
            prefs.edit().putBoolean("rec_on", true).putString("rec_steps", "").apply();
            toast("J'enregistre : ouvre ton extension");
            Intent i = getPackageManager().getLaunchIntentForPackage(
                    prefs.getString("pkg", KiwiService.DEFAULT_PKG));
            if (i == null) { toast("Navigateur introuvable"); return; }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        });
        button("2 · J'ai fini", () -> {
            prefs.edit().putBoolean("rec_on", false).putString("ext_mode", "rec").apply();
            toast("Appris. Le bouton refera ces gestes.");
            refresh();
        });
        button("Effacer ce qui a été appris", () -> {
            prefs.edit().putString("rec_steps", "").apply();
            refresh();
        });
        number("rec_delay", 700, 200, 3000, "Temps entre deux gestes rejoués (ms)");

        title("Autres façons");
        button("Par le menu ⋮ (fenêtre surgissante)",
                () -> { prefs.edit().putString("ext_mode", "menu").apply(); refresh(); });
        button("Par l'adresse (onglet)",
                () -> { prefs.edit().putString("ext_mode", "url").apply(); refresh(); });
        mode = new TextView(this);
        mode.setTextSize(13);
        mode.setPadding(0, dp(4), 0, dp(6));
        root.addView(mode);
        text("ext_name", "", "Nom de l'extension, tel qu'il apparaît dans le menu ⋮");
        number("menu_delay", 500, 150, 2000, "Attente après l'ouverture du menu (ms)");
        button("Essayer maintenant (ouvre le navigateur et lance l'extension)", () -> {
            prefs.edit().putLong("test_at", System.currentTimeMillis()).apply();
            Intent i = getPackageManager().getLaunchIntentForPackage(
                    prefs.getString("pkg", KiwiService.DEFAULT_PKG));
            if (i == null) { toast("Navigateur introuvable : choisis-le plus bas"); return; }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        });
        button("Par les gestes appris", () -> {
            prefs.edit().putString("ext_mode", "rec").apply();
            refresh();
        });
        text("ext_url", "", "Adresse à ouvrir (pour la façon « adresse »)");
        button("📋  Coller l'adresse copiée", () -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            android.content.ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) { toast("Presse-papiers vide"); return; }
            CharSequence cs = clip.getItemAt(0).coerceToText(this);
            String url = cs == null ? "" : cs.toString().trim();
            if (url.isEmpty()) { toast("Presse-papiers vide"); return; }
            prefs.edit().putString("ext_url", url).putString("ext_mode", "url").apply();
            toast("Enregistré : " + url);
            recreate();
        });
        check("ext_newtab", "Ouvrir dans un nouvel onglet", true);

        number("ext_left", 430, 0, 1000, "Gauche ou droite (pour mille de la largeur)");
        number("ext_y", 49, 0, 200, "Haut ou bas (dp depuis le haut)");
        number("ext_w", 60, 20, 200, "Largeur du bouton (dp)");
        number("ext_h", 41, 16, 80, "Hauteur (dp)");
        number("ext_right", 200, 0, 400, "+ rallonge vers la droite (dp) — cache seulement");
        check("ext_auto", "Rallonge seulement si la barre d'adresse dépasse (accueil)", true);
        check("ext_hide_typing", "Cacher le bouton pendant la saisie dans la barre", true);
        help("Le bouton ne s'affiche que si la barre d'adresse est visible sur sa rangée. "
                + "Il reste donc absent de la gestion des onglets, des vidéos en plein écran "
                + "et des pages où la barre est masquée.");

        check("ext_cap", "Refermer la barre d'adresse à gauche", true);
        number("ext_cap_r", 10, 0, 40, "Arrondi de ce bord (dp)");
        text("ext_bg", "#1B1B1D", "Couleur de la barre du haut");
        text("ext_pill", "#2C2F38", "Couleur de la barre d'adresse");

        title("Réglage");
        number("delay", 600, 0, 3000, "Attente avant d'agir (millisecondes)");

        title("Diagnostic");
        help("Dernière action du service. À regarder si rien ne se passe.");
        journal = new TextView(this);
        journal.setTextSize(13);
        journal.setTypeface(Typeface.MONOSPACE);
        journal.setTextIsSelectable(true);
        root.addView(journal);
        button("Rafraîchir", this::refresh);
    }

    @Override
    protected void onResume() {
        super.onResume();
        fillApps();
        refresh();
    }

    /** La liste des applications : navigateurs d'abord, puis tout le reste si demandé. */
    private void fillApps() {
        appList.removeAllViews();
        PackageManager pm = getPackageManager();
        Map<String, String> apps = new LinkedHashMap<>();

        List<ResolveInfo> browsers = pm.queryIntentActivities(
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), 0);
        for (ResolveInfo r : browsers) {
            apps.put(r.activityInfo.packageName, String.valueOf(r.loadLabel(pm)));
        }
        if (allApps) {
            List<ResolveInfo> all = pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
            List<String> names = new ArrayList<>();
            Map<String, String> rest = new LinkedHashMap<>();
            for (ResolveInfo r : all) {
                String pkg = r.activityInfo.packageName;
                if (apps.containsKey(pkg) || rest.containsKey(pkg)) continue;
                rest.put(pkg, String.valueOf(r.loadLabel(pm)));
                names.add(pkg);
            }
            Collections.sort(names, (a, b) ->
                    String.valueOf(rest.get(a)).compareToIgnoreCase(String.valueOf(rest.get(b))));
            for (String pkg : names) apps.put(pkg, rest.get(pkg));
        }

        String current = prefs.getString("pkg", KiwiService.DEFAULT_PKG);
        for (Map.Entry<String, String> e : apps.entrySet()) {
            final String pkg = e.getKey();
            boolean sel = pkg.equals(current);
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setText((sel ? "✅  " : "") + e.getValue() + "\n" + pkg);
            b.setTextSize(12);
            b.setOnClickListener(v -> {
                prefs.edit().putString("pkg", pkg).apply();
                Toast.makeText(this, "Surveillé : " + pkg, Toast.LENGTH_SHORT).show();
                fillApps();
                refresh();
            });
            appList.addView(b);
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void refresh() {
        boolean on = KiwiService.running;
        status.setText(on ? "✅ Service actif"
                : "❌ Service inactif : active « Kiwi Masque » dans l'accessibilité");
        status.setTextColor(on ? 0xFF4CAF50 : 0xFFE53935);
        String pkg = prefs.getString("pkg", KiwiService.DEFAULT_PKG);
        String label = pkg;
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            label = getPackageManager().getApplicationLabel(ai) + "  (" + pkg + ")";
        } catch (Exception e) {
            label = pkg + "  — pas installée";
        }
        if (chosen != null) chosen.setText("Application surveillée : " + label);
        if (journal != null) journal.setText(KiwiService.journal());
        if (inspect != null) {
            String d = prefs.getString("inspect_result", "");
            inspect.setText(d.isEmpty() ? "Rien de décrit pour l'instant" : d);
        }
        if (learned != null) {
            String all = prefs.getString("rec_steps", "");
            int n = all.isEmpty() ? 0 : all.split("\n").length;
            learned.setText(prefs.getBoolean("rec_on", false)
                    ? "Enregistrement en cours… " + n + " geste(s)"
                    : (n == 0 ? "Aucun geste appris" : n + " geste(s) appris"));
        }
        if (mode != null) {
            String m = prefs.getString("ext_mode", "url");
            mode.setText("Façon choisie : " + ("rec".equals(m) ? "les gestes appris"
                    : "id".equals(m) ? "l'élément décrit"
                    : "menu".equals(m) ? "le menu ⋮" : "l'adresse"));
        }
        if (method != null) {
            String m = prefs.getString("mode", "url");
            method.setText("Façon choisie : " + ("menu".equals(m) ? "2 · menu ⋮"
                    : "home".equals(m) ? "3 · bouton Accueil" : "1 · adresse dans un onglet neuf"));
        }

    }

    private void setMode(String m) {
        prefs.edit().putString("mode", m).apply();
        refresh();
    }

    private void text(String key, String def, String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, dp(8), 0, 0);
        root.addView(t);
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(prefs.getString(key, def));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            public void onTextChanged(CharSequence c, int a, int b, int d) { }
            public void afterTextChanged(Editable s) {
                prefs.edit().putString(key, s.toString().trim()).apply();
            }
        });
        root.addView(e);
    }

    // ---------- Petits outils d'interface ----------

    private void title(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(20);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(20), 0, dp(4));
        root.addView(t);
    }

    private void help(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setPadding(0, 0, 0, dp(6));
        root.addView(t);
    }

    private void check(String key, String label, boolean def) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setChecked(prefs.getBoolean(key, def));
        c.setOnCheckedChangeListener((b, v) -> prefs.edit().putBoolean(key, v).apply());
        root.addView(c);
    }

    private void number(String key, int def, int min, int max, String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, dp(8), 0, 0);
        root.addView(t);
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(prefs.getInt(key, def)));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            public void onTextChanged(CharSequence c, int a, int b, int d) { }
            public void afterTextChanged(Editable s) {
                int v = def;
                try { v = Integer.parseInt(s.toString().trim()); } catch (Exception ignored) { }
                prefs.edit().putInt(key, Math.max(min, Math.min(max, v))).apply();
            }
        });
        root.addView(e);
    }

    private void button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        root.addView(b);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}

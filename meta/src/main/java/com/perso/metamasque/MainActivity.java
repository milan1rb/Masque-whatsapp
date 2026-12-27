package com.perso.metamasque;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Les réglages de Meta Masque : l'essentiel à l'écran, le reste replié. */
public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status, forumInfo;
    private LinearLayout root, cur, avance;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(MaskService.PREFS, MODE_PRIVATE);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(40));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        cur = root;

        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, 0, 0, dp(8));
        root.addView(status);
        button("Activer dans l'accessibilité",
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        // ---------- Facebook ----------
        title("Facebook");
        help("Les cases cochées sont masquées et bloquées dans la barre du bas.");
        check("fb_enabled", "Activer sur Facebook", true);
        check("fb1", "Accueil", true);
        check("fb2", "Vidéos", true);
        check("fb3", "Amis", true);
        check("fb4", "Groupes", false);
        check("fb5", "Notifications", false);
        check("fb6", "Profil et menu", true);
        check("fbsaved", "Page Enregistrements : flèche cachée, raccourci Forum à droite", true);

        // ---------- Forum ----------
        title("Forum");
        help("Barre du bas à cinq cases. La troisième ouvre tes Enregistrements Facebook, "
                + "la cinquième ouvre Messenger.");
        check("fo_enabled", "Activer sur Forum", true);
        check("fo1", "Accueil", false);
        check("fo2", "Demander à l'IA", false);
        check("fo3", "Créer → devient Enregistrements", true);
        check("fo4", "Notifications", false);
        check("fo5", "Profil → devient Messenger", true);
        forumInfo = new TextView(this);
        forumInfo.setTextSize(13);
        forumInfo.setPadding(0, dp(8), 0, dp(4));
        cur.addView(forumInfo);
        button("Détecter l'application Forum", v -> {
            prefs.edit().putBoolean("forum_detect", true).apply();
            toast("Ouvre maintenant l'application Forum");
        });

        // ---------- Messenger ----------
        title("Messenger");
        help("Même barre que dans Forum. La troisième case ouvre tes Enregistrements, "
                + "la cinquième ramène sur Forum.");
        check("ms_enabled", "Activer sur Messenger", true);
        check("ms_fakebar", "Barre du bas redessinée", true);
        check("ms5", "Cacher les icônes en haut à droite", true);
        check("ms6", "Cacher le bouton Meta AI", true);
        check("ms6_auto", "Suivre le bouton Meta AI tout seul", true);

        // ---------- Avancé ----------
        CheckBox plus = new CheckBox(this);
        plus.setText("Afficher les réglages avancés");
        cur.addView(plus);
        avance = new LinearLayout(this);
        avance.setOrientation(LinearLayout.VERTICAL);
        avance.setVisibility(View.GONE);
        cur.addView(avance);
        plus.setOnCheckedChangeListener((v, on) ->
                avance.setVisibility(on ? View.VISIBLE : View.GONE));
        cur = avance;

        title("Position des caches");
        help("Ouvre l'application en mode réglage : tu déplaces chaque bloc au doigt.");
        button("Placer les blocs dans Facebook",
                v -> openApp("com.facebook.katana", "adjust"));
        button("Placer les blocs dans Messenger",
                v -> openApp("com.facebook.orca", "adjust"));
        button("Remettre le bouton Meta AI à sa place", v -> {
            prefs.edit().remove("ms6L").remove("ms6T").remove("ms6R").remove("ms6B").apply();
            toast("Position d'origine rétablie");
        });
        button("Placer les blocs dans Forum", v -> {
            String fp = prefs.getString("forum_pkg", "");
            openApp(fp.isEmpty() ? "com.facebook.ember" : fp, "adjust");
        });
        button("Redétecter la position des boutons de Facebook", v -> {
            prefs.edit().putBoolean("fb_reset", true).apply();
            toast("Positions redétectées à la prochaine ouverture de Facebook");
        });

        title("Ouverture automatique");
        final String[] names = {"Aucune", "Accueil", "Vidéos", "Amis",
                "Groupes", "Notifications", "Profil et menu"};
        Button macro = new Button(this);
        Runnable label = () -> macro.setText("Facebook s'ouvre sur : "
                + names[prefs.getInt("fb_macro", 0)]);
        label.run();
        macro.setOnClickListener(v -> {
            prefs.edit().putInt("fb_macro",
                    (prefs.getInt("fb_macro", 0) + 1) % names.length).apply();
            label.run();
        });
        cur.addView(macro);

        title("Bouton Enregistrements");
        help("Si ce bouton ouvre Facebook sans aller sur la bonne page, change de méthode "
                + "et teste.");
        Button method = new Button(this);
        Runnable mLabel = () -> method.setText("Méthode "
                + (prefs.getInt("saved_method", 1) + 1) + " sur " + MaskService.SAVED_URIS.length);
        mLabel.run();
        method.setOnClickListener(v -> {
            prefs.edit().putInt("saved_method",
                    (prefs.getInt("saved_method", 1) + 1) % MaskService.SAVED_URIS.length).apply();
            mLabel.run();
        });
        cur.addView(method);
        button("Tester cette méthode", v -> {
            if (MaskService.instance != null) MaskService.instance.openSaved();
            else toast("Active d'abord le service");
        });

        title("Apparence");
        check("fo_fakebar", "Barre de Forum toujours visible, même au défilement", true);
        check("fb_fakebar", "Même barre redessinée dans Facebook", true);
        number("bar_h", 52, 30, 110, "Hauteur de la barre du bas (dp)");
        number("bar_icon", 25, 14, 40, "Taille des icônes de la barre (dp)");
        number("meta_icon", 24, 14, 40, "Taille des autres icônes (dp)");
        hex("fbcolor", MaskService.DEFAULT_COLOR_FB, "Couleur des caches de Facebook");
        hex("fbsvcolor", "#242526", "Couleur de la barre des Enregistrements");
        hex("focolor", MaskService.DEFAULT_COLOR_FO, "Couleur de la barre de Forum");
        hex("mscolor", MaskService.DEFAULT_COLOR_MS, "Couleur de la barre de Messenger");

        title("Écran de passage");
        help("L'écran noir à l'ouverture, le temps que les caches se posent.");
        check("cover_on", "Afficher l'écran de passage", true);
        check("cover_tab", "Aussi en changeant de case dans la barre", true);
        check("cover_block", "Retenir les appuis pendant le passage", true);
        number("cover_min", 600, 0, 4000, "Durée minimale (ms) — plus grand, plus long");
        number("cover_fade", 150, 0, 600, "Douceur du fondu (ms)");
        number("cover_max", 1500, 300, 5000, "Attente maximale si les caches tardent (ms)");
        number("cover_icon", 44, 16, 120, "Taille de l'icône (dp)");

        title("Caches du haut, page Enregistrements");
        help("Deux rectangles de couleur, sans icône, posés aux deux coins de la barre "
                + "du haut. Ajuste-les si l'un déborde.");
        number("fbsv_top", 0, 0, 60, "Décalage sous l'heure (dp)");
        number("fbsv_h", 44, 20, 90, "Hauteur (dp)");
        number("fbsv_w", 64, 30, 140, "Largeur de chacun (dp)");
        number("ms6_marge", 4, 0, 40, "Marge autour du bouton Meta AI (dp)");
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        status.setText(MaskService.instance != null
                ? "Service actif ✓"
                : "Service inactif — active « Meta Masque » dans l'accessibilité");
        if (forumInfo != null) {
            String fp = prefs.getString("forum_pkg", "");
            forumInfo.setText(fp.isEmpty()
                    ? "Application Forum : pas encore détectée"
                    : "Application Forum : " + fp);
        }
    }

    private void openApp(String pkg, String flag) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { toast("Application introuvable"); return; }
        if (flag != null) prefs.edit().putBoolean(flag, true).apply();
        startActivity(i);
    }

    // ---------- petits éléments ----------

    private void title(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(19);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(24), 0, dp(2));
        cur.addView(t);
    }

    private void help(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setAlpha(0.75f);
        t.setPadding(0, 0, 0, dp(6));
        cur.addView(t);
    }

    private void button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        cur.addView(b);
    }

    private void check(String key, String label, boolean def) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setChecked(prefs.getBoolean(key, def));
        cb.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(key, checked).apply();
            refresh();
        });
        cur.addView(cb);
    }

    private EditText field(String label, int inputType) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, dp(8), 0, 0);
        cur.addView(t);
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(inputType);
        cur.addView(e);
        return e;
    }

    private void number(String key, int def, int min, int max, String label) {
        EditText e = field(label, InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(prefs.getInt(key, def)));
        e.addTextChangedListener(new Watcher(s -> {
            int v = def;
            try { v = Integer.parseInt(s.trim()); } catch (Exception ignored) { }
            prefs.edit().putInt(key, Math.max(min, Math.min(max, v))).apply();
        }));
    }

    private void hex(String key, String def, String label) {
        EditText e = field(label, InputType.TYPE_CLASS_TEXT);
        e.setText(prefs.getString(key, def));
        e.addTextChangedListener(new Watcher(s -> {
            String c = s.trim();
            if (!c.startsWith("#")) c = "#" + c;
            try {
                Color.parseColor(c);
                prefs.edit().putString(key, c).apply();
            } catch (Exception ignored) { }
        }));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static class Watcher implements TextWatcher {
        interface OnText { void run(String s); }
        private final OnText action;
        Watcher(OnText action) { this.action = action; }
        public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
        public void onTextChanged(CharSequence c, int a, int b, int d) { }
        public void afterTextChanged(Editable e) { action.run(e.toString()); }
    }
}

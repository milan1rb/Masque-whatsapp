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
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Les réglages de Meta Masque : Facebook et Forum, rien d'autre. */
public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status, forumInfo;
    private LinearLayout root, cur;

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
        button("Ouvrir les réglages d'accessibilité",
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        // ---------- Facebook ----------
        title("Facebook");
        help("Barre du bas : les boutons cochés sont masqués et bloqués en permanence.");
        check("fb_enabled", "Activer sur Facebook", true);
        check("fb1", "1 · Accueil", true);
        check("fb2", "2 · Vidéos", true);
        check("fb3", "3 · Amis", true);
        check("fb4", "4 · Groupes", false);
        check("fb5", "5 · Notifications", false);
        check("fb6", "6 · Profil / menu", true);
        hex("fbcolor", MaskService.DEFAULT_COLOR_FB, "Couleur des caches sur Facebook");
        button("Personnaliser les blocs dans Facebook",
                v -> openApp("com.facebook.katana", "adjust"));
        check("fbsaved", "Page Enregistrements : flèche masquée, raccourci Forum en haut à droite", true);
        hex("fbsvcolor", "#242526", "Couleur de la barre du haut des Enregistrements");

        title("Macro Facebook");
        help("À l'ouverture de Facebook, appuyer automatiquement sur une des 6 cases.");
        final String[] names = {"Aucune", "1 · Accueil", "2 · Vidéos", "3 · Amis",
                "4 · Groupes", "5 · Notifications", "6 · Profil / menu"};
        Button macro = new Button(this);
        Runnable label = () -> macro.setText("Ouvrir au lancement : "
                + names[prefs.getInt("fb_macro", 0)]);
        label.run();
        macro.setOnClickListener(v -> {
            prefs.edit().putInt("fb_macro",
                    (prefs.getInt("fb_macro", 0) + 1) % names.length).apply();
            label.run();
        });
        cur.addView(macro);
        button("Redétecter la position des boutons", v -> {
            prefs.edit().putBoolean("fb_reset", true).apply();
            toast("Positions redétectées à la prochaine ouverture de Facebook");
        });

        // ---------- Forum ----------
        title("Forum");
        help("Barre du bas à 5 cases. La 3e ouvre tes Enregistrements Facebook, "
                + "la 5e ouvre Messenger.");
        check("fo_enabled", "Activer sur Forum", true);
        check("fo_fakebar", "Fausse barre toujours visible (ne disparaît plus au défilement)", true);
        check("fo1", "1 · Accueil", false);
        check("fo2", "2 · Demander (IA)", false);
        check("fo3", "3 · Créer → remplacé par Enregistrements", true);
        check("fo4", "4 · Notifications", false);
        check("fo5", "5 · Profil → remplacé par Messenger", true);
        hex("focolor", MaskService.DEFAULT_COLOR_FO, "Couleur de la barre de Forum");
        button("Personnaliser les blocs dans Forum", v -> {
            String fp = prefs.getString("forum_pkg", "");
            openApp(fp.isEmpty() ? "com.facebook.ember" : fp, "adjust");
        });

        help("Si le bouton Enregistrements ouvre Facebook sans aller sur la bonne page, "
                + "change de méthode et teste.");
        Button method = new Button(this);
        Runnable mLabel = () -> method.setText("Méthode Enregistrements : "
                + (prefs.getInt("saved_method", 1) + 1) + " / " + MaskService.SAVED_URIS.length);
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
        forumInfo = new TextView(this);
        forumInfo.setTextSize(13);
        forumInfo.setPadding(0, dp(8), 0, 0);
        cur.addView(forumInfo);
        button("Détecter l'application Forum", v -> {
            prefs.edit().putBoolean("forum_detect", true).apply();
            toast("Ouvre maintenant l'application Forum");
        });

        // ---------- Apparence ----------
        title("Apparence");
        number("meta_icon", 24, 14, 40, "Taille des icônes Facebook et Forum (dp)");
        help("L'écran de passage noir s'affiche à l'ouverture de Facebook et de Forum, "
                + "le temps que les caches se posent.");
        check("cover_on", "Écran de passage", true);
        number("cover_fade", 150, 0, 600, "Fondu (ms)");
        number("cover_max", 1500, 300, 5000, "Durée maximale (ms)");
        number("cover_icon", 44, 20, 90, "Taille de l'icône de l'écran (dp)");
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
            forumInfo.setText(fp.isEmpty() ? "Application Forum : pas encore détectée"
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
        t.setPadding(0, 0, 0, dp(6));
        cur.addView(t);
    }

    private void button(String text, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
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

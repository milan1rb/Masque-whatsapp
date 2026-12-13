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
    private TextView journal;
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
        help("Dans un groupe d'onglets, le « + » du bas remet l'onglet courant sur l'accueil "
                + "au lieu d'en créer un. L'application intercepte cet appui et ouvre "
                + "vraiment un onglet neuf, sur l'adresse ci-dessous.\n\n"
                + "Pour ouvrir une extension, passe par Kiwi lui-même : ⋮ → Paramètres → "
                + "Raccourci de la barre d'outils → « Extensions ».");
        check("on", "Activer", true);
        text("url", "", "Adresse du nouvel onglet");
        number("delay", 600, 0, 3000, "Attente avant d'agir (millisecondes)");

        title("Menu des extensions");
        help("Le menu « Extensions » de Kiwi les liste toutes. L'application recouvre celles "
                + "que tu ne veux pas y voir, pour ne garder que les tiennes.\n"
                + "Écris ci-dessous les noms à GARDER, un par ligne, tels qu'ils apparaissent "
                + "dans le menu. Le début du nom suffit.");
        check("filter_on", "Ne garder que les extensions listées", true);
        multiline("keep", "", "Extensions à garder, une par ligne");
        text("menu_bg", "#2F313D", "Couleur du fond du menu");

        title("Navigateur");
        chosen = new TextView(this);
        chosen.setTextSize(13);
        chosen.setPadding(0, 0, 0, dp(6));
        root.addView(chosen);
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        root.addView(appList);
        button("Afficher toutes les applications", () -> { allApps = true; fillApps(); });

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

    }


    private void multiline(String key, String def, String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, dp(8), 0, 0);
        root.addView(t);
        EditText e = new EditText(this);
        e.setSingleLine(false);
        e.setMinLines(3);
        e.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setText(prefs.getString(key, def));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            public void onTextChanged(CharSequence c, int a, int b, int d) { }
            public void afterTextChanged(Editable s) {
                prefs.edit().putString(key, s.toString()).apply();
            }
        });
        root.addView(e);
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

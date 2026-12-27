package com.perso.lingamasque;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status, chosen, journal;
    private LinearLayout root, cur, avance, appList;
    private boolean toutesApps = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(LingaService.PREFS, MODE_PRIVATE);
        int pad = dp(16);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, dp(40));
        ScrollView s = new ScrollView(this);
        s.addView(root);
        setContentView(s);
        cur = root;

        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, 0, 0, dp(8));
        cur.addView(status);
        button("Activer dans l'accessibilité",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        title("Ce que fait le masque");
        check("voile_on", "Écran d'arrivée avec l'icône", true);
        check("bas_on", "Cacher la barre du bas", true);
        check("macro_on", "Ouvrir sur les livres et descendre à « Mes livres »", true);
        number("bas_h", 72, 20, 200, "Hauteur du cache du bas (dp)");

        title("Application surveillée");
        help("Choisis Linga dans la liste. Sans le bon nom de paquet, le service ne voit rien.");
        chosen = new TextView(this);
        chosen.setTextSize(13);
        cur.addView(chosen);
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        cur.addView(appList);
        button("Afficher toutes les applications", () -> { toutesApps = true; fillApps(); });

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

        title("Cache du bas");
        text("bas_col", "#FFFFFF", "Couleur");
        check("bas_bloque", "Le cache avale les appuis", true);

        title("Arrivée sur les livres");
        help("Le masque appuie sur l'onglet Livres, puis fait glisser la page jusqu'à ce que "
                + "« Mes livres » arrive en haut.");
        number("haut", 22, 5, 60, "Hauteur visée pour « Mes livres » (% de l'écran)");
        number("depart", 72, 40, 95, "Le doigt part d'ici (% de l'écran)");
        number("arrivee", 32, 5, 70, "et s'arrête là (% de l'écran)");
        number("duree", 240, 80, 900, "Durée du glissement (ms)");
        number("pause", 420, 150, 1500, "Attente entre deux gestes (ms)");
        number("essais", 14, 3, 40, "Tentatives avant d'abandonner");

        title("Écran d'arrivée");
        text("voile_col", "#FFFFFF", "Couleur");
        number("voile_icone", 96, 0, 220, "Taille de l'icône (dp)");
        number("voile_min", 500, 0, 3000, "Durée minimale (ms)");
        number("voile_max", 4000, 500, 9000, "Durée maximale (ms)");
        number("voile_fondu", 220, 0, 800, "Fondu de sortie (ms)");

        title("Diagnostic");
        journal = new TextView(this);
        journal.setTextSize(13);
        journal.setTypeface(Typeface.MONOSPACE);
        journal.setTextIsSelectable(true);
        cur.addView(journal);
        button("Rafraîchir", this::refresh);
        button("Lire l'écran de Linga", () -> {
            if (LingaService.live == null) { toast("Active d'abord le service"); return; }
            journal.setText(LingaService.live.vuALEcran());
        });
        help("Ouvre Linga, reviens ici et touche ce bouton : tu verras les textes que le "
                + "service lit, avec leur hauteur. C'est ce qui sert à régler la macro.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        fillApps();
        refresh();
    }

    private void refresh() {
        status.setText(LingaService.running
                ? "Service actif ✓"
                : "Service inactif — active « Linga Masque » dans l'accessibilité");
        if (journal != null) journal.setText(LingaService.journal());
        if (chosen != null) {
            chosen.setText("Surveillé : " + prefs.getString("pkg", LingaService.DEFAULT_PKG));
        }
    }

    private void fillApps() {
        if (appList == null) return;
        appList.removeAllViews();
        PackageManager pm = getPackageManager();
        List<ResolveInfo> all = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Map<String, String> apps = new LinkedHashMap<>();
        Map<String, String> rest = new LinkedHashMap<>();
        for (ResolveInfo r : all) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            String nom = String.valueOf(r.loadLabel(pm));
            if (pkg.toLowerCase(Locale.ROOT).contains("linga")
                    || nom.toLowerCase(Locale.ROOT).contains("linga")) apps.put(pkg, nom);
            else rest.put(pkg, nom);
        }
        if (toutesApps) {
            List<String> noms = new ArrayList<>(rest.keySet());
            Collections.sort(noms, (a, b) ->
                    String.valueOf(rest.get(a)).compareToIgnoreCase(String.valueOf(rest.get(b))));
            for (String pkg : noms) apps.put(pkg, rest.get(pkg));
        }
        String courant = prefs.getString("pkg", LingaService.DEFAULT_PKG);
        for (Map.Entry<String, String> e : apps.entrySet()) {
            final String pkg = e.getKey();
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setTextSize(12);
            b.setText((pkg.equals(courant) ? "✅  " : "") + e.getValue() + "\n" + pkg);
            b.setOnClickListener(v -> {
                prefs.edit().putString("pkg", pkg).apply();
                toast("Surveillé : " + pkg);
                fillApps();
                refresh();
            });
            appList.addView(b);
        }
    }

    // ---------- petits éléments ----------

    private void title(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(19);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(22), 0, dp(4));
        cur.addView(t);
    }

    private void help(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(13);
        t.setAlpha(0.75f);
        t.setPadding(0, 0, 0, dp(6));
        cur.addView(t);
    }

    private void button(String s, Runnable r) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(v -> r.run());
        cur.addView(b);
    }

    private void check(String key, String label, boolean def) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setChecked(prefs.getBoolean(key, def));
        c.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean(key, on).apply());
        cur.addView(c);
    }

    private void text(String key, String def, String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, dp(8), 0, 0);
        cur.addView(t);
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(prefs.getString(key, def));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                prefs.edit().putString(key, s.toString()).apply();
            }
        });
        cur.addView(e);
    }

    private void number(String key, int def, int min, int max, String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(0, dp(8), 0, 0);
        cur.addView(t);
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(prefs.getInt(key, def)));
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                try {
                    int v = Integer.parseInt(s.toString().trim());
                    if (v < min) v = min;
                    if (v > max) v = max;
                    prefs.edit().putInt(key, v).apply();
                } catch (Exception ignored) { }
            }
        });
        cur.addView(e);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}

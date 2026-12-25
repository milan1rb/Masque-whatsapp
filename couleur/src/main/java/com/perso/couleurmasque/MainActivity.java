package com.perso.couleurmasque;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status, droit, etat, journal;
    private LinearLayout root, appList;
    private EditText filtre;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(CouleurService.PREFS, MODE_PRIVATE);
        int pad = dp(16);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, dp(40));
        ScrollView s = new ScrollView(this);
        s.addView(root);
        setContentView(s);

        status = new TextView(this);
        status.setTextSize(17);
        root.addView(status);
        droit = new TextView(this);
        droit.setTextSize(17);
        droit.setPadding(0, 0, 0, dp(10));
        root.addView(droit);

        button("Ouvrir les réglages d'accessibilité",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        title("L'autorisation, une seule fois");
        help("La correction des couleurs est un réglage protégé : aucune application ne peut "
                + "y toucher sans le droit ci-dessous, et Android ne le donne pas tout seul. "
                + "La commande se lance une fois, et le droit reste acquis, même après un "
                + "redémarrage. Il n'est perdu qu'en désinstallant l'application.");
        TextView cmd = new TextView(this);
        cmd.setText(commande());
        cmd.setTextSize(12);
        cmd.setTypeface(Typeface.MONOSPACE);
        cmd.setTextIsSelectable(true);
        cmd.setPadding(0, dp(6), 0, dp(6));
        root.addView(cmd);
        button("Copier la commande", () -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("adb", commande()));
            toast("Commande copiée");
        });
        button("Ouvrir les options pour développeurs",
                () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)));

        title("État de la correction");
        etat = new TextView(this);
        etat.setTextSize(14);
        root.addView(etat);
        button("Éteindre maintenant (essai)", () -> {
            if (!CouleurService.ecrire(this, CouleurService.ACTIF, 0)) toast("Refusé : droit manquant");
            refresh();
        });
        button("Rallumer maintenant (essai)", () -> {
            if (!CouleurService.ecrire(this, CouleurService.ACTIF, 1)) toast("Refusé : droit manquant");
            refresh();
        });
        help("Ces deux boutons servent à vérifier que le droit est bien accordé, "
                + "sans attendre de changer d'application.");

        title("Réglages");
        check("on", "Activer le masque", true);
        check("journal_tout", "Noter chaque application vue (journal bavard)", false);

        title("Applications sans correction");
        help("Coche celles où la correction doit s'éteindre. Elle se rallume dès que tu en "
                + "sors, avec le même mode qu'avant.");
        filtre = new EditText(this);
        filtre.setHint("Filtrer par nom…");
        filtre.setSingleLine(true);
        filtre.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            public void onTextChanged(CharSequence c, int a, int b, int d) { }
            public void afterTextChanged(android.text.Editable e) { fillApps(); }
        });
        root.addView(filtre);
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        root.addView(appList);

        title("Diagnostic");
        journal = new TextView(this);
        journal.setTextSize(13);
        journal.setTypeface(Typeface.MONOSPACE);
        journal.setTextIsSelectable(true);
        root.addView(journal);
        button("Rafraîchir", this::refresh);
    }

    private String commande() {
        return "adb shell pm grant " + getPackageName()
                + " android.permission.WRITE_SECURE_SETTINGS";
    }

    @Override
    protected void onResume() {
        super.onResume();
        fillApps();
        refresh();
    }

    private void refresh() {
        status.setText(CouleurService.running
                ? "Service actif ✓"
                : "Service inactif — active « Couleur Masque » dans l'accessibilité");
        boolean ok = CouleurService.autorise(this);
        droit.setText(ok ? "Autorisation accordée ✓"
                : "Autorisation manquante — lance la commande ci-dessous");
        int actif = CouleurService.lire(this, CouleurService.ACTIF, 0);
        int mode = CouleurService.lire(this, CouleurService.MODE, -1);
        etat.setText("En ce moment : correction " + (actif == 1 ? "allumée" : "éteinte")
                + "  ·  mode " + mode);
        if (journal != null) journal.setText(CouleurService.journal());
    }

    // ---------- la liste des applications ----------

    private Set<String> choisies() {
        Set<String> out = new LinkedHashSet<>();
        for (String l : prefs.getString("apps", "").split("\n")) {
            if (!l.trim().isEmpty()) out.add(l.trim());
        }
        return out;
    }

    private void enregistrer(Set<String> set) {
        StringBuilder b = new StringBuilder();
        for (String s : set) b.append(s).append('\n');
        prefs.edit().putString("apps", b.toString().trim()).apply();
    }

    private void fillApps() {
        appList.removeAllViews();
        PackageManager pm = getPackageManager();
        List<ResolveInfo> all = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        String q = filtre == null ? "" : filtre.getText().toString().trim().toLowerCase(Locale.ROOT);

        Map<String, String> tri = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, String> parNom = new java.util.HashMap<>();
        for (ResolveInfo r : all) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            String nom = String.valueOf(r.loadLabel(pm));
            if (!q.isEmpty() && !nom.toLowerCase(Locale.ROOT).contains(q)
                    && !pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
            tri.put(nom + "\u0000" + pkg, pkg);
            parNom.put(pkg, nom);
        }

        Set<String> choisies = choisies();
        // les applications choisies d'abord, pour les retrouver sans chercher
        List<String> ordre = new ArrayList<>(tri.keySet());
        Collections.sort(ordre, (a, b) -> {
            boolean ca = choisies.contains(tri.get(a)), cb = choisies.contains(tri.get(b));
            if (ca != cb) return ca ? -1 : 1;
            return a.compareToIgnoreCase(b);
        });

        for (String cle : ordre) {
            final String pkg = tri.get(cle);
            CheckBox c = new CheckBox(this);
            c.setText(parNom.get(pkg) + "\n" + pkg);
            c.setTextSize(13);
            c.setChecked(choisies.contains(pkg));
            c.setOnCheckedChangeListener((v, on) -> {
                Set<String> set = choisies();
                if (on) set.add(pkg); else set.remove(pkg);
                enregistrer(set);
            });
            appList.addView(c);
        }
        if (ordre.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("Aucune application ne correspond.");
            t.setAlpha(0.7f);
            appList.addView(t);
        }
    }

    // ---------- petits éléments ----------

    private void title(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(19);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(22), 0, dp(4));
        root.addView(t);
    }

    private void help(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(13);
        t.setAlpha(0.75f);
        t.setPadding(0, 0, 0, dp(6));
        root.addView(t);
    }

    private void button(String s, Runnable r) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(v -> r.run());
        root.addView(b);
    }

    private void check(String key, String label, boolean def) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setChecked(prefs.getBoolean(key, def));
        c.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean(key, on).apply());
        root.addView(c);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}

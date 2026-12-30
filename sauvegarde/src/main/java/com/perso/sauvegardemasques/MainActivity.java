package com.perso.sauvegardemasques;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

public class MainActivity extends Activity {

    private JSONObject coffre;
    private LinearLayout racine;
    private TextView resume;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        coffre = Depot.charger(this);
        Depot.dossierImport(this);

        ScrollView s = new ScrollView(this);
        racine = new LinearLayout(this);
        racine.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        racine.setPadding(p, p, p, dp(40));
        s.addView(racine);
        setContentView(s);

        construire();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Sauvegarde discrète à chaque ouverture. Une application qui rend moins de
        // réglages qu'il n'y en a de gardés n'écrase rien, donc une réinstallation
        // ne détruit pas le coffre.
        Depot.sauvegarder(this, coffre, false);
        construire();
    }

    // ------------------------------------------------------------------ vues

    private void construire() {
        racine.removeAllViews();

        titre("Sauvegarde Masques");
        TextView intro = new TextView(this);
        intro.setText("Garde les réglages de chaque masque pour pouvoir les remettre "
                + "après une réinstallation. La sauvegarde se fait toute seule à chaque "
                + "ouverture de cette application.");
        intro.setTextSize(14);
        intro.setPadding(0, 0, 0, dp(12));
        racine.addView(intro);

        resume = new TextView(this);
        resume.setTextSize(14);
        resume.setPadding(0, 0, 0, dp(12));
        racine.addView(resume);
        majResume();

        bouton("Sauvegarder maintenant", () -> {
            java.util.List<String> maigres = Depot.appauvries(this, coffre);
            if (maigres.isEmpty()) {
                sauvegarder(false);
                return;
            }
            StringBuilder sb = new StringBuilder(
                    "Ces applications ont moins de réglages qu'en sauvegarde :\n\n");
            for (String s : maigres) sb.append("• ").append(s).append("\n");
            sb.append("\nC'est ce qui arrive juste après une réinstallation. "
                    + "Si tu continues, la sauvegarde sera remplacée par l'état actuel.");
            new AlertDialog.Builder(this)
                    .setTitle("Attention")
                    .setMessage(sb.toString())
                    .setNegativeButton("Garder la sauvegarde", (d, w) -> sauvegarder(false))
                    .setPositiveButton("Remplacer", (d, w) -> sauvegarder(true))
                    .show();
        });

        bouton("Tout restaurer", () -> demander("Tout restaurer",
                "Les réglages sauvegardés vont être réécrits dans toutes les applications "
                        + "installées. Les réglages actuels seront remplacés.",
                () -> {
                    dire(Depot.restaurerTout(this, coffre));
                    construire();
                }));

        titre("Applications");
        for (Catalogue.App app : Catalogue.TOUTES) ligne(app);

        TextView note = new TextView(this);
        note.setText("Appui long sur « Restaurer » : revenir à la version d'avant "
                + "le dernier remplacement, quand il y en a une.");
        note.setTextSize(12);
        note.setPadding(0, dp(6), 0, 0);
        racine.addView(note);

        titre("Fichiers");
        TextView aide = new TextView(this);
        aide.setText("Une copie est écrite dans Téléchargements / " + Depot.FICHIER
                + " à chaque sauvegarde manuelle. Garde ce fichier à l'abri.\n\n"
                + "Pour récupérer des réglages sortis par ADB, dépose les fichiers ici :\n"
                + Depot.dossierImport(this).getAbsolutePath());
        aide.setTextSize(13);
        aide.setPadding(0, 0, 0, dp(10));
        racine.addView(aide);

        bouton("Exporter dans Téléchargements", () -> dire(Depot.exporter(this, coffre)));
        bouton("Importer les fichiers déposés", () -> {
            String m = Depot.importer(this, coffre);
            new AlertDialog.Builder(this)
                    .setTitle("Import")
                    .setMessage(m)
                    .setPositiveButton("OK", (d, w) -> construire())
                    .show();
        });

        titre("Après une restauration");
        TextView fin = new TextView(this);
        fin.setText("Les services d'accessibilité gardent certains réglages en mémoire. "
                + "Après avoir restauré, désactive puis réactive le masque concerné dans "
                + "Paramètres → Accessibilité pour qu'il relise tout.");
        fin.setTextSize(13);
        racine.addView(fin);
    }

    private void sauvegarder(boolean force) {
        String m = Depot.sauvegarder(this, coffre, force);
        String e = Depot.exporter(this, coffre);
        dire(m + "\n" + e);
        construire();
    }

    private void ligne(Catalogue.App app) {
        boolean installee = Depot.installee(this, app.paquet);
        int nb = 0;
        long date = 0;
        try {
            JSONObject apps = coffre.getJSONObject("apps");
            if (apps.has(app.paquet)) {
                JSONObject fiche = apps.getJSONObject(app.paquet);
                nb = fiche.getJSONObject("valeurs").length();
                date = fiche.optLong("date", 0);
            }
        } catch (Exception ignored) {
        }

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0, dp(6), 0, dp(6));

        TextView t = new TextView(this);
        t.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        String etat;
        if (nb == 0) etat = installee ? "aucun réglage gardé" : "non installée, rien de gardé";
        else etat = nb + " réglages • " + Depot.date(date) + (installee ? "" : " • non installée");
        t.setText(app.nom + "\n" + etat);
        t.setTextSize(14);
        l.addView(t);

        Button r = new Button(this);
        r.setText("Restaurer");
        r.setEnabled(nb > 0 && installee);
        r.setOnClickListener(v -> demander("Restaurer " + app.nom,
                "Les " + nbTexte(app) + " seront réécrits dans l'application.",
                () -> {
                    dire(Depot.restaurer(this, coffre, app.paquet));
                    construire();
                }));
        if (Depot.aUnPrecedent(coffre, app.paquet)) {
            r.setOnLongClickListener(v -> {
                demander("Version précédente",
                        "Remettre la sauvegarde d'avant le dernier remplacement ?",
                        () -> {
                            dire(Depot.restaurerPrecedent(this, coffre, app.paquet));
                            construire();
                        });
                return true;
            });
        }
        l.addView(r);

        racine.addView(l);

        View trait = new View(this);
        trait.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
        trait.setBackgroundColor(Color.parseColor("#33888888"));
        racine.addView(trait);
    }

    private String nbTexte(Catalogue.App app) {
        try {
            return coffre.getJSONObject("apps").getJSONObject(app.paquet)
                    .getJSONObject("valeurs").length() + " réglages sauvegardés";
        } catch (Exception e) {
            return "réglages sauvegardés";
        }
    }

    private void majResume() {
        int apps = 0, reglages = 0;
        try {
            JSONObject m = coffre.getJSONObject("apps");
            java.util.Iterator<String> it = m.keys();
            while (it.hasNext()) {
                reglages += m.getJSONObject(it.next()).getJSONObject("valeurs").length();
                apps++;
            }
        } catch (Exception ignored) {
        }
        resume.setText("Coffre : " + apps + " application(s), " + reglages + " réglage(s).\n"
                + "Dernière sauvegarde : " + Depot.date(coffre.optLong("date", 0)));
    }

    // --------------------------------------------------------------- outils

    private void titre(String texte) {
        TextView t = new TextView(this);
        t.setText(texte);
        t.setTextSize(17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(18), 0, dp(6));
        racine.addView(t);
    }

    private void bouton(String texte, Runnable action) {
        Button b = new Button(this);
        b.setText(texte);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        racine.addView(b);
    }

    private void demander(String titre, String message, Runnable action) {
        new AlertDialog.Builder(this)
                .setTitle(titre)
                .setMessage(message)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Continuer", (d, w) -> action.run())
                .show();
    }

    private void dire(String m) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

package com.perso.feedermasque;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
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
    private TextView status, journal, chosen;
    private LinearLayout root, cur, avance, etqList, appList;
    private EditText etiquette;
    private boolean toutesApps = false;

    /** Une icône de la banque, dessinée telle qu'elle apparaîtra dans la barre. */
    private class IconeVue extends View {
        int index;
        boolean choisie;
        IconeVue(android.content.Context c) { super(c); }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            if (choisie) {
                android.graphics.Paint f = new android.graphics.Paint(
                        android.graphics.Paint.ANTI_ALIAS_FLAG);
                f.setColor(0xFF2F313D);
                c.drawRoundRect(new android.graphics.RectF(0, 0, getWidth(), getHeight()),
                        dp(10), dp(10), f);
            }
            android.graphics.Path p = Icones.get(index);
            float s = Math.min(getWidth(), getHeight()) * 0.62f / 256f;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(s, s);
            m.postTranslate(getWidth() / 2f - 128 * s, getHeight() / 2f - 128 * s);
            p.transform(m);
            android.graphics.Paint paint = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setColor(choisie ? 0xFFFFFFFF : 0xFF9BA1AC);
            c.drawPath(p, paint);
        }
    }

    /** La grille : on touche une icône, elle est prise. */
    private void grilleIcones(int n, IconeVue apercu) {
        int courant = prefs.getInt("icone" + n, n - 1);
        android.widget.GridLayout g = new android.widget.GridLayout(this);
        g.setColumnCount(6);
        int pad = dp(10);
        g.setPadding(pad, pad, pad, pad);
        final android.app.AlertDialog[] boite = new android.app.AlertDialog[1];
        for (int i = 0; i < Icones.nombre(); i++) {
            final int idx = i;
            IconeVue v = new IconeVue(this);
            v.index = i;
            v.choisie = i == courant;
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams();
            lp.width = dp(48);
            lp.height = dp(48);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            v.setLayoutParams(lp);
            v.setOnClickListener(x -> {
                prefs.edit().putInt("icone" + n, idx).apply();
                apercu.index = idx;
                apercu.invalidate();
                if (boite[0] != null) boite[0].dismiss();
            });
            g.addView(v);
        }
        ScrollView sc = new ScrollView(this);
        sc.addView(g);
        boite[0] = new android.app.AlertDialog.Builder(this)
                .setTitle("Icône de la case " + n)
                .setView(sc)
                .setNegativeButton("Annuler", null)
                .create();
        boite[0].show();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(FeederService.PREFS, MODE_PRIVATE);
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

        // ---------- ce qui est caché ----------
        title("Ce qui est caché dans Feeder");
        check("burger_on", "La barre du haut", true);
        check("vide_on", "Le texte « Rien à lire ici »", true);
        check("bord_on", "Le glissement qui ouvre le menu", true);
        number("barre_h", 76, 20, 220, "Hauteur de la barre du haut (dp)");

        // ---------- raccourcis ----------
        title("Barre du bas");
        help("Une barre dessinée en bas de Feeder, avec une case par liste. Écris le nom "
                + "exact de l'étiquette dans chaque case — laisse vide pour ne pas l'utiliser. "
                + "Le bas de la barre reste traversant, tu gardes tes traits de navigation.");
        check("barre_on", "Afficher la barre du bas", true);
        check("ouvrir_case1", "Ouvrir la première case au lancement de Feeder", true);
        check("tiroir_ferme", "Refermer le menu latéral dès qu'il s'ouvre", true);
        help("Le glissement qui ouvre le menu peut partir du milieu de l'écran, hors de "
                + "portée de la lisière gauche. On le laisse donc s'ouvrir et on le referme "
                + "aussitôt — sauf pendant un changement de liste, qui en a besoin.");
        for (int i = 1; i <= 5; i++) {
            final int n = i;
            text("case" + i, "", "Case " + i + " · nom de la liste");
            text("emoji" + i, "", "Case " + i + " · ton icône : un emoji, une lettre…");
            LinearLayout ligne = new LinearLayout(this);
            ligne.setOrientation(LinearLayout.HORIZONTAL);
            ligne.setGravity(android.view.Gravity.CENTER_VERTICAL);
            IconeVue apercu = new IconeVue(this);
            apercu.index = prefs.getInt("icone" + n, n - 1);
            ligne.addView(apercu, new LinearLayout.LayoutParams(dp(44), dp(44)));
            Button choisir = new Button(this);
            choisir.setAllCaps(false);
            choisir.setText("Choisir l'icône de la case " + n);
            choisir.setOnClickListener(v -> grilleIcones(n, apercu));
            ligne.addView(choisir);
            cur.addView(ligne);
        }
        help("Si tu écris un emoji, c'est lui qui s'affiche. Sinon, l'icône dessinée "
                + "du bouton juste en dessous est utilisée.");

        title("Raccourcis vers une liste");
        help("Un appui sur le raccourci ouvre Feeder directement sur la liste voulue, "
                + "derrière un écran noir qui masque la manœuvre.");
        etiquette = new EditText(this);
        etiquette.setHint("Nom de l'étiquette");
        etiquette.setSingleLine(true);
        etiquette.setText(prefs.getString("derniere", ""));
        cur.addView(etiquette);
        button("Essayer", () -> {
            String e = etiquette.getText().toString().trim();
            if (e.isEmpty()) { toast("Écris d'abord un nom"); return; }
            prefs.edit().putString("derniere", e).apply();
            Intent i = new Intent(this, ShortcutActivity.class);
            i.putExtra(ShortcutActivity.EXTRA, nomExact(e));
            startActivity(i);
        });
        button("Créer le raccourci sur le bureau", () -> creerRaccourci(
                etiquette.getText().toString().trim(), ShortcutActivity.ID_AUCUN));
        button("Raccourci « Tous les flux »", () -> creerRaccourci(
                "Tous les flux", ShortcutActivity.ID_TOUS));
        button("Raccourci « Articles sauvegardés »", () -> creerRaccourci(
                "Articles sauvegardés", ShortcutActivity.ID_SAUVEGARDES));

        help("Si tu ne connais pas l'orthographe exacte d'une étiquette, fais-la relever : "
                + "Feeder s'ouvre, son menu se déroule seul, et les noms apparaissent ici.");
        button("Relever les étiquettes dans Feeder", this::relever);
        etqList = new LinearLayout(this);
        etqList.setOrientation(LinearLayout.VERTICAL);
        cur.addView(etqList);

        // ---------- avancé ----------
        CheckBox plus = new CheckBox(this);
        plus.setText("Afficher les réglages avancés");
        plus.setChecked(false);
        cur.addView(plus);
        avance = new LinearLayout(this);
        avance.setOrientation(LinearLayout.VERTICAL);
        avance.setVisibility(View.GONE);
        cur.addView(avance);
        plus.setOnCheckedChangeListener((v, on) ->
                avance.setVisibility(on ? View.VISIBLE : View.GONE));
        cur = avance;

        title("Façon d'ouvrir la liste");
        check("lien_direct", "Par l'adresse interne de Feeder", false);
        help("L'adresse est instantanée mais dépend de la version de Feeder, et ouvre parfois "
                + "une liste vide. Décochée, l'application déroule le menu et appuie sur la "
                + "ligne elle-même : une demi-seconde de plus, mais jamais faux.");
        number("lien_forme", 0, 0, 2, "Forme de l'adresse : 0, 1 ou 2");
        number("etq_essais", 10, 2, 30, "Tentatives avant d'abandonner");
        number("etq_pause", 450, 150, 2000, "Attente entre deux tentatives (ms)");


        title("Écran qui cache l'ouverture du menu");
        help("Pendant un changement de liste, un écran se pose pour masquer le menu qui "
                + "s'ouvre. Il porte l'icône de la case visée. Une seule minuterie le retire, "
                + "sans condition : il ne peut pas rester bloqué. Si tu vois la fin de la "
                + "manœuvre, allonge la durée.");
        check("voile_on", "Afficher cet écran", true);
        number("voile_max", 2500, 400, 6000, "Durée maximale (ms)");
        number("voile_icone", 84, 0, 200, "Taille de l'icône (dp)");
        text("voile_col", "#000000", "Couleur de l'écran");
        text("voile_icone_col", "#FFFFFF", "Couleur de l'icône");

        title("Détail des caches");
        check("barre_tout", "Toute la barre, et pas seulement le ☰", true);
        check("barre_bloque", "La barre avale les appuis", true);
        number("barre_haut", 0, 0, 120, "Laisser visible en haut (dp)");
        text("burger_col", "#000000", "Couleur de la barre");
        check("vide_large", "Texte caché sur toute la largeur", true);
        check("vide_bloque", "Le texte caché avale les appuis", true);
        number("vide_marge", 14, 0, 60, "Marge autour du texte (dp)");
        text("vide_col", "#000000", "Couleur du texte caché");
        number("bord_l", 36, 4, 140, "Largeur de la lisière gauche (dp)");
        number("bord_haut", 0, 0, 400, "Lisière : libre en haut (dp)");
        number("bord_bas", 0, 0, 400, "Lisière : libre en bas (dp)");

        title("Application surveillée");
        chosen = new TextView(this);
        chosen.setTextSize(13);
        cur.addView(chosen);
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        cur.addView(appList);
        button("Afficher toutes les applications", () -> { toutesApps = true; fillApps(); });

        title("Bouton rond de Feeder");
        help("Le bouton bleu qui dépasse juste au-dessus de la barre est recouvert. "
                + "Ajuste sa taille si un morceau reste visible.");
        check("fab_on", "Le recouvrir", true);
        number("fab_l", 110, 30, 260, "Largeur (dp)");
        number("fab_h", 46, 20, 120, "Hauteur (dp)");
        number("fab_droite", 0, 0, 120, "Distance au bord droit (dp)");
        number("fab_chevauche", 2, 0, 40, "Recouvrement sur la barre (dp)");
        text("fab_col", "#000000", "Couleur");

        title("Apparence de la barre");
        number("bbar_h", 56, 30, 110, "Hauteur (dp)");
        number("bbar_icone", 25, 14, 44, "Taille des icônes (dp)");
        number("nav_h", 0, 0, 80, "Hauteur laissée cliquable en bas (dp, 0 = automatique)");
        text("bbar_col", "#15161A", "Couleur du fond");
        text("bbar_sel", "#2F313D", "Couleur de la pastille");
        text("bbar_actif", "#FFFFFF", "Icône de la liste ouverte");
        text("bbar_inactif", "#9BA1AC", "Icônes des autres");

        title("Diagnostic");
        journal = new TextView(this);
        journal.setTextSize(13);
        journal.setTypeface(Typeface.MONOSPACE);
        journal.setTextIsSelectable(true);
        cur.addView(journal);
        button("Rafraîchir", this::refresh);
        button("Comparer le nom tapé aux noms relevés", this::comparer);
        button("Oublier les étiquettes relevées", () -> {
            prefs.edit().remove("etiquettes").apply();
            fillEtiquettes();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        fillApps();
        fillEtiquettes();
        refresh();
    }

    private void refresh() {
        status.setText(FeederService.running
                ? "Service actif ✓"
                : "Service inactif — active « Feeder Masque » dans l'accessibilité");
        if (journal != null) journal.setText(FeederService.journal());
        if (chosen != null) {
            chosen.setText("Surveillé : "
                    + prefs.getString("pkg", FeederService.DEFAULT_PKG));
        }
    }

    private void relever() {
        if (!FeederService.running) { toast("Active d'abord le service"); return; }
        FeederService.releverEtiquettes(this);
        String pkg = prefs.getString("pkg", FeederService.DEFAULT_PKG);
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { toast("Feeder est introuvable"); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        toast("Feeder s'ouvre, son menu se déroule seul. Reviens ensuite ici.");
    }

    private void comparer() {
        String tape = etiquette.getText().toString().trim();
        StringBuilder b = new StringBuilder("Tapé : ").append(points(tape)).append('\n');
        for (String v : prefs.getString("etiquettes", "").split("\n")) {
            if (v.trim().isEmpty()) continue;
            b.append("Relevé : ").append(points(v.trim())).append('\n');
        }
        journal.setText(b.toString().trim());
    }

    /** Le nom, caractère par caractère, pour voir l'invisible. */
    private String points(String s) {
        StringBuilder b = new StringBuilder(s).append("  (");
        for (int i = 0; i < s.length(); i++) {
            if (i > 0) b.append(' ');
            b.append(String.format(Locale.FRANCE, "%04X", (int) s.charAt(i)));
        }
        return b.append(')').toString();
    }

    /**
     * Deux noms peuvent se ressembler à l'œil et différer pour la base de données :
     * « é » s'écrit d'un seul caractère ou d'un « e » suivi d'un accent. On remplace donc
     * ce qui a été tapé par le nom exact relevé dans Feeder, dès qu'il y correspond.
     */
    private String nomExact(String tape) {
        String a = java.text.Normalizer.normalize(tape, java.text.Normalizer.Form.NFC).trim();
        for (String brut : prefs.getString("etiquettes", "").split("\n")) {
            String v = brut.trim();
            if (v.isEmpty()) continue;
            String c = java.text.Normalizer.normalize(v, java.text.Normalizer.Form.NFC).trim();
            if (a.equalsIgnoreCase(c)) return v;
        }
        return tape;
    }

    private void creerRaccourci(String e, long id) {
        if (e.isEmpty()) { toast("Écris d'abord un nom"); return; }
        if (id == ShortcutActivity.ID_AUCUN) {
            e = nomExact(e);
            prefs.edit().putString("derniere", e).apply();
        }
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            toast("Ton lanceur n'accepte pas les raccourcis automatiques");
            return;
        }
        Intent i = new Intent(this, ShortcutActivity.class);
        i.setAction(Intent.ACTION_VIEW);
        i.putExtra(ShortcutActivity.EXTRA, e);
        if (id != ShortcutActivity.ID_AUCUN) i.putExtra(ShortcutActivity.EXTRA_ID, id);

        ShortcutInfo info = new ShortcutInfo.Builder(this, "etq_" + e.toLowerCase(Locale.ROOT))
                .setShortLabel(e)
                .setLongLabel(e + " — Feeder")
                .setIcon(Icon.createWithBitmap(icone(e)))
                .setIntent(i)
                .build();
        sm.requestPinShortcut(info, null);
        toast("Raccourci « " + e + " » proposé à ton écran d'accueil");
    }

    /** Une pastille sombre portant l'initiale de l'étiquette. */
    private Bitmap icone(String nom) {
        int s = dp(108);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF15161A);
        c.drawRoundRect(new RectF(0, 0, s, s), s * 0.24f, s * 0.24f, p);
        p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextSize(s * 0.52f);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(nom.substring(0, 1).toUpperCase(Locale.ROOT), s / 2f,
                s / 2f - (fm.ascent + fm.descent) / 2f, p);
        return b;
    }

    private void fillEtiquettes() {
        if (etqList == null) return;
        etqList.removeAllViews();
        String brut = prefs.getString("etiquettes", "");
        if (brut.trim().isEmpty()) return;
        for (String e : brut.split("\n")) {
            final String nom = e.trim();
            if (nom.isEmpty()) continue;
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setTextSize(13);
            b.setText(nom);
            b.setOnClickListener(v -> {
                etiquette.setText(nom);
                toast("« " + nom + " » recopié");
            });
            etqList.addView(b);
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
            String nom = String.valueOf(r.loadLabel(pm));
            if (pkg.toLowerCase(Locale.ROOT).contains("feed")
                    || nom.toLowerCase(Locale.ROOT).contains("feed")) apps.put(pkg, nom);
            else rest.put(pkg, nom);
        }
        if (toutesApps) {
            List<String> noms = new ArrayList<>(rest.keySet());
            Collections.sort(noms, (a, b) ->
                    String.valueOf(rest.get(a)).compareToIgnoreCase(String.valueOf(rest.get(b))));
            for (String pkg : noms) apps.put(pkg, rest.get(pkg));
        }
        String courant = prefs.getString("pkg", FeederService.DEFAULT_PKG);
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

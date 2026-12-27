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
    private TextView status;
    private TextView journal;
    private TextView chosen;
    private LinearLayout root;
    private LinearLayout appList;
    private LinearLayout etqList;
    private boolean allApps = false;
    private EditText etiquette;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(FeederService.PREFS, MODE_PRIVATE);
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

        title("Cache de l'écran vide");
        help("Quand Feeder n'a rien à afficher, il écrit « Rien à lire ici » au milieu de "
                + "l'écran, avec deux liens en dessous. L'application pose un cache par-dessus "
                + "dès que ce texte apparaît.");
        check("vide_on", "Activer le cache", true);
        check("vide_large", "Cache sur toute la largeur de l'écran", true);
        check("vide_bloque", "Empêcher d'appuyer sur les liens cachés", true);
        number("vide_marge", 14, 0, 60, "Marge autour du texte (dp)");
        text("vide_col", "#000000", "Couleur du cache");

        title("Barre du haut");
        help("Toute la barre du haut est recouverte : le ☰, le titre, la loupe, le tri et le ⋮. "
                + "Le cache avale les appuis, donc rien dessous ne réagit. Décoche la case "
                + "ci-dessous si tu veux garder la loupe et le tri utilisables à l'aveugle, "
                + "ou décoche « toute la barre » pour ne cacher que le ☰.");
        check("burger_on", "Cacher la barre du haut", true);
        check("barre_tout", "Toute la barre, et pas seulement le ☰", true);
        check("barre_bloque", "Le cache avale les appuis", true);
        number("barre_h", 76, 20, 220, "Hauteur du cache, depuis le haut de l'écran (dp)");
        number("barre_haut", 0, 0, 120, "Laisser visible en haut, sous l'heure (dp)");
        help("La hauteur est fixe et c'est voulu : la mesurer sur le contenu faisait parfois "
                + "mordre le cache sur les premiers articles. Monte ou descends ce chiffre "
                + "jusqu'à ce que le bas du cache tombe pile sous la barre.");
        number("burger_marge", 4, 0, 40, "Marge autour du ☰ seul (dp)");
        text("burger_col", "#000000", "Couleur du cache");

        title("Raccourci vers une étiquette");
        help("Écris le nom d'une étiquette exactement comme Feeder l'affiche dans son menu "
                + "— « Média », « Vidéo »… — puis crée le raccourci. En appuyant dessus sur "
                + "le bureau, Feeder s'ouvre directement sur cette liste.\n\n"
                + "Tu peux en créer plusieurs : change le nom et appuie de nouveau.");
        etiquette = new EditText(this);
        etiquette.setHint("Nom de l'étiquette");
        etiquette.setSingleLine(true);
        etiquette.setText(prefs.getString("derniere", ""));
        root.addView(etiquette);
        button("Créer le raccourci sur le bureau", () -> creerRaccourci(
                etiquette.getText().toString().trim(), ShortcutActivity.ID_AUCUN));
        button("Raccourci « Tous les flux »", () -> creerRaccourci(
                "Tous les flux", ShortcutActivity.ID_TOUS));
        button("Raccourci « Articles sauvegardés »", () -> creerRaccourci(
                "Articles sauvegardés", ShortcutActivity.ID_SAUVEGARDES));
        button("Essayer tout de suite", () -> {
            String e = etiquette.getText().toString().trim();
            if (e.isEmpty()) { toast("Écris d'abord un nom d'étiquette"); return; }
            prefs.edit().putString("derniere", e).apply();
            Intent i = new Intent(this, ShortcutActivity.class);
            i.putExtra(ShortcutActivity.EXTRA, nomExact(e));
            startActivity(i);
        });
        check("lien_direct", "Passer par le lien direct de Feeder", true);
        number("lien_forme", 0, 0, 2, "Forme du lien : 0 = id -10 + tag, 1 = tag seul, 2 = id 0 + tag");
        help("Si la liste s'ouvre au bon nom mais vide, c'est cette forme qu'il faut changer. "
                + "Essaie 0, puis 1, puis 2, avec « Essayer tout de suite » entre chaque — "
                + "inutile de recréer le raccourci, il lit ce réglage à chaque appui.");
        help("Feeder sait ouvrir une liste par une simple adresse, sans que rien n'ait besoin "
                + "d'appuyer sur son menu. C'est instantané et sans surprise. Décoche cette "
                + "case pour revenir à l'ancienne méthode, qui ouvre le menu et appuie sur la "
                + "ligne — elle ne sert que si ta version de Feeder ignore ces adresses. Les "
                + "deux réglages ci-dessous ne concernent qu'elle.");
        number("etq_essais", 10, 2, 30, "Nombre de tentatives avant d'abandonner");
        number("etq_pause", 450, 150, 2000, "Attente entre deux tentatives (millisecondes)");

        title("Application surveillée");
        help("Choisis ton Feeder dans la liste. Si le nom du paquet n'est pas le bon, "
                + "le service ne voit rien et ne fait rien.");
        chosen = new TextView(this);
        chosen.setTextSize(13);
        chosen.setPadding(0, 0, 0, dp(6));
        root.addView(chosen);
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        root.addView(appList);
        button("Afficher toutes les applications", () -> { allApps = true; fillApps(); });

        title("Bord gauche");
        help("Une lisière invisible le long du bord gauche avale le glissement vers la droite, "
                + "celui qui fait surgir le menu de navigation. Elle est transparente, donc "
                + "rien ne change à l'écran. Élargis-la si le geste passe encore.");
        check("bord_on", "Bloquer le glissement depuis le bord gauche", true);
        number("bord_l", 20, 4, 80, "Largeur de la lisière (dp)");
        number("bord_haut", 0, 0, 400, "Laisser libre en haut (dp)");
        number("bord_bas", 0, 0, 400, "Laisser libre en bas (dp)");
        text("bord_col", "#00000000", "Couleur, transparente par défaut");

        title("Écran de passage");
        help("À l'ouverture d'un raccourci, un écran noir avec l'icône de Feeder couvre tout, "
                + "le temps que les caches se mettent en place. Il se lève dès qu'ils ne "
                + "bougent plus, et de toute façon au bout du délai maximum.");
        check("voile_on", "Afficher l'écran de passage", true);
        number("voile_icone", 84, 0, 200, "Taille de l'icône (dp)");
        number("voile_min", 350, 0, 2000, "Durée minimale (ms)");
        number("voile_max", 1800, 400, 6000, "Durée maximale (ms)");
        number("voile_fondu", 180, 0, 800, "Fondu de sortie (ms)");
        text("voile_col", "#000000", "Couleur de l'écran");

        title("Étiquettes vues dans Feeder");
        help("Ouvre le menu latéral de Feeder une fois : le service y relève le nom exact de "
                + "tes étiquettes. Touche l'une d'elles pour la recopier dans le champ "
                + "ci-dessus — c'est plus sûr que de la retaper, les accents comptent.");
        etqList = new LinearLayout(this);
        etqList.setOrientation(LinearLayout.VERTICAL);
        root.addView(etqList);
        button("Relever les étiquettes dans Feeder", () -> {
            if (!FeederService.running) { toast("Active d'abord le service dans l'accessibilité"); return; }
            FeederService.releverEtiquettes(this);
            String pkg = prefs.getString("pkg", FeederService.DEFAULT_PKG);
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) { toast("Feeder est introuvable"); return; }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            toast("Feeder s'ouvre, le menu se déroule tout seul. Reviens ici ensuite.");
        });
        button("Oublier les étiquettes relevées", () -> {
            prefs.edit().remove("etiquettes").apply();
            fillEtiquettes();
        });

        title("Diagnostic");
        journal = new TextView(this);
        journal.setTextSize(13);
        journal.setTypeface(Typeface.MONOSPACE);
        root.addView(journal);
        button("Rafraîchir le journal", this::refresh);
        button("Comparer le nom tapé aux noms relevés", () -> {
            String tape = etiquette.getText().toString().trim();
            StringBuilder b = new StringBuilder("Tapé : ").append(points(tape)).append('\n');
            for (String v : prefs.getString("etiquettes", "").split("\n")) {
                if (v.trim().isEmpty()) continue;
                b.append("Relevé : ").append(points(v.trim())).append('\n');
            }
            journal.setText(b.toString().trim());
        });
        help("Affiche le détail des caractères. Deux noms qui s'affichent pareil mais dont "
                + "les codes diffèrent ne désignent pas la même étiquette pour Feeder.");
        help("Le journal dit quelle application le service voit passer devant. Ouvre Feeder, "
                + "reviens ici, rafraîchis : si tu n'y lis jamais « Feeder devant », c'est que "
                + "l'application surveillée n'est pas la bonne.");
    }

    /** Les étiquettes relevées dans le menu de Feeder, prêtes à recopier. */
    private void fillEtiquettes() {
        if (etqList == null) return;
        etqList.removeAllViews();
        String brut = prefs.getString("etiquettes", "");
        if (brut.trim().isEmpty()) {
            TextView t = new TextView(this);
            t.setText("Aucune pour l'instant — ouvre le menu de Feeder.");
            t.setAlpha(0.7f);
            etqList.addView(t);
            return;
        }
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

    /** La liste des applications installées, pour désigner le bon Feeder. */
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
            boolean proche = pkg.toLowerCase(Locale.ROOT).contains("feed")
                    || nom.toLowerCase(Locale.ROOT).contains("feed");
            if (proche) apps.put(pkg, nom); else rest.put(pkg, nom);
        }
        if (allApps) {
            List<String> noms = new ArrayList<>(rest.keySet());
            Collections.sort(noms, (a, b) ->
                    String.valueOf(rest.get(a)).compareToIgnoreCase(String.valueOf(rest.get(b))));
            for (String pkg : noms) apps.put(pkg, rest.get(pkg));
        }

        String current = prefs.getString("pkg", FeederService.DEFAULT_PKG);
        chosen.setText("Surveillé : " + current);
        for (Map.Entry<String, String> e : apps.entrySet()) {
            final String pkg = e.getKey();
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setTextSize(12);
            b.setText((pkg.equals(current) ? "✅  " : "") + e.getValue() + "\n" + pkg);
            b.setOnClickListener(v -> {
                prefs.edit().putString("pkg", pkg).apply();
                toast("Surveillé : " + pkg);
                fillApps();
            });
            appList.addView(b);
        }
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
            String b = java.text.Normalizer.normalize(v, java.text.Normalizer.Form.NFC).trim();
            if (a.equalsIgnoreCase(b)) return v;
        }
        return tape;
    }

    private void creerRaccourci(String e, long id) {
        if (e.isEmpty()) { toast("Écris d'abord un nom d'étiquette"); return; }
        if (id == ShortcutActivity.ID_AUCUN) e = nomExact(e);
        if (id == ShortcutActivity.ID_AUCUN) prefs.edit().putString("derniere", e).apply();

        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            toast("Ton lanceur n'accepte pas les raccourcis automatiques.\n"
                    + "Ajoute-le à la main depuis la liste des raccourcis.");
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
        float y = s / 2f - (fm.ascent + fm.descent) / 2f;
        c.drawText(nom.substring(0, 1).toUpperCase(Locale.ROOT), s / 2f, y, p);
        return b;
    }

    // ---------- petits éléments de réglage ----------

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
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                prefs.edit().putString(key, s.toString()).apply();
            }
        });
        root.addView(e);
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
        root.addView(e);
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

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}

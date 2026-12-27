package com.perso.wamasque;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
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

public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status;
    private TextView summary;
    private TextView dumpView;
    private TextView forumInfo;
    private LinearLayout root;
    private LinearLayout cur;
    private LinearLayout pageBar, pageWa, pageIg, pagePhone, pageAutres;
    private Button tabBar, tabWa, tabIg, tabPhone, tabAutres;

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

        // ---------- État ----------
        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, 0, 0, dp(8));
        root.addView(status);
        button("Ouvrir les réglages d'accessibilité",
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        summary = new TextView(this);
        summary.setPadding(0, dp(8), 0, 0);
        root.addView(summary);

        // ---------- Onglets : une page par thème ----------
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(0, dp(16), 0, 0);
        tabBar = tabButton(tabs, "Barre");
        tabWa = tabButton(tabs, "WhatsApp");
        tabIg = tabButton(tabs, "Instagram");
        tabPhone = tabButton(tabs, "Téléphone");
        tabAutres = tabButton(tabs, "Autres");
        root.addView(tabs);
        tabBar.setOnClickListener(v -> showPage(0));
        tabWa.setOnClickListener(v -> showPage(1));
        tabIg.setOnClickListener(v -> showPage(2));
        tabPhone.setOnClickListener(v -> showPage(3));
        tabAutres.setOnClickListener(v -> showPage(4));

        pageBar = page();
        pageWa = page();
        pageIg = page();
        pagePhone = page();
        pageAutres = page();

        // ---------- Page Barre ----------
        cur = pageBar;
        title("Barre du bas");
        help("Deux pages, que l'on fait défiler en balayant la barre du doigt. "
                + "Première page : WhatsApp, Instagram, Messages, Gmail, Téléphone. "
                + "Deuxième page : Telegram et Signal. La barre s'affiche en bas de ces sept "
                + "applications, se place sur la page de celle où tu es, et disparaît dès que "
                + "le clavier s'ouvre ou que tu es dans une discussion.");
        check("ubar_on", "Afficher la barre", true);
        number("ubar_h", 72, 30, 120, "Hauteur de la barre (dp)");
        number("ubar_icon", 26, 12, 44, "Taille des icônes (dp)");
        number("ubar_sep", 0, 0, 40, "Position du trait de séparation (dp depuis le haut de la barre)");
        hex("ubar_col_wa", "#080E15", "Fond sur WhatsApp");
        hex("ubar_col_ig", "#000000", "Fond sur Instagram");
        hex("ubar_col_sms", "#10131A", "Fond sur Messages");
        hex("ubar_col_gmail", "#1C1F26", "Fond sur Gmail");
        hex("ubar_col_tg", "#1C2733", "Fond sur Telegram");
        hex("ubar_col_sg", "#1B1C1F", "Fond sur Signal");
        check("ubar_cover_nav",
                "Recouvrir les traits de navigation (ils restent cliquables)", true);
        check("hub_back", "Telegram et Signal : arriver sur la liste des discussions", true);
        number("hub_delay", 700, 200, 3000, "Telegram et Signal : attente avant d'y remonter (ms)");
        number("page_swipe", 50, 15, 200, "Balayage : distance minimale (dp)");
        number("page_out", 120, 40, 600, "Balayage : durée de la sortie (ms)");
        number("page_in", 180, 40, 600, "Balayage : durée de l'entrée (ms)");
        hex("ubar_col_phone", "#000000", "Fond sur Téléphone");
        button("Personnaliser la barre dans WhatsApp", v -> openApp("com.whatsapp", "adjust"));

        title("Passage d'une application à l'autre");
        help("Un fond noir avec l'icône de l'application, le temps que les caches se posent. "
                + "Il ne se lève que lorsqu'ils sont tous en place et stables, jamais avant.");
        check("cover_on", "Afficher l'écran de passage", true);
        check("cover_block", "Retenir les appuis pendant le passage", true);
        number("cover_fade", 150, 0, 600, "Douceur du fondu (ms) — plus grand, plus doux");
        number("cover_max", 1500, 300, 5000, "Attente maximale si les caches tardent (ms)");
        number("cover_icon", 44, 16, 120, "Taille de l'icône (dp)");

        title("Réinitialiser");
        button("Effacer toutes les personnalisations", v -> {
            SharedPreferences.Editor ed = prefs.edit();
            for (String k : prefs.getAll().keySet()) {
                if (k.startsWith("adj:") || k.startsWith("col:") || k.startsWith("shape:")) ed.remove(k);
            }
            ed.apply();
            toast("Personnalisations effacées");
        });

        title("Diagnostic");
        help("À envoyer en cas de problème : le journal indique ce que l'app a vu et fait.");
        button("Afficher", v -> dumpView.setText(MaskService.diagnostic()));
        button("Copier", v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("diagnostic", MaskService.diagnostic()));
            toast("Copié");
        });
        dumpView = new TextView(this);
        dumpView.setTextIsSelectable(true);
        dumpView.setTextSize(10);
        dumpView.setTypeface(Typeface.MONOSPACE);
        cur.addView(dumpView);

        // ---------- Page WhatsApp ----------
        cur = pageWa;
        // ---------- Éléments masqués ----------
        title("Éléments masqués");
        help("Les caches restent en place tant que tu es sur l'écran principal de WhatsApp.");
        check("title", "Nom « WhatsApp » en haut", true);
        check("cam", "Bouton appareil photo", true);
        check("metaai", "Bouton Meta AI", true);
        check("actus", "Onglet Actus", true);
        check("commu", "Onglet Communautés", true);
        check("disctxt", "Texte « Discussions »", true);
        check("appelstxt", "Texte « Appels »", true);

        // ---------- Position et taille ----------
        title("Position et taille des caches");
        help("Les positions sont retenues automatiquement à la première utilisation.");
        number("margin", 8, 0, 60, "Marge autour de chaque cache, en pixels");
        button("Personnaliser les blocs dans WhatsApp", v -> openApp("com.whatsapp", "adjust"));
        button("Redétecter les positions", v -> {
            prefs.edit().putBoolean("reset_pos", true).apply();
            toast("Les positions seront redétectées à la prochaine ouverture");
        });

        // ---------- Couleurs ----------
        title("Couleurs");
        help("Une couleur par zone, pour se fondre exactement dans le fond de WhatsApp.");
        hex("colortop", MaskService.DEFAULT_COLOR_TOP, "Zone du haut (nom, appareil photo)");
        hex("color", MaskService.DEFAULT_COLOR, "Zone du bas (onglets, bouton IA)");
        hex("colordim", MaskService.DEFAULT_COLOR_DIM, "Quand une fiche s'ouvre par-dessus");
        button("Régler les couleurs à l'œil dans WhatsApp", v -> openWhatsApp("tune"));
        check("debug", "Mode test : caches rouges transparents", false);

        // ---------- Macro ----------
        title("Macro au lancement");
        help("Au démarrage de WhatsApp : ouvrir une liste et la placer à gauche.");
        text("liste", "Nom de la liste (vide = macro désactivée)");
        check("click", "Ouvrir cette liste", true);
        check("slide", "La placer tout à gauche", true);
        number("posx", 10, 0, 500, "Position X voulue, en pixels depuis le bord gauche");
        button("Tester maintenant", v -> {
            MaskService.forceMacro = true;
            openWhatsApp(null);
        });

        // ---------- Apprentissage ----------
        title("Apprentissage");
        help("L'app retient les écrans et les enchaînements pour réagir plus vite avec le temps.");
        check("learn", "Apprentissage activé", true);
        button("Réinitialiser l'apprentissage", v -> {
            SharedPreferences.Editor ed = prefs.edit();
            for (String k : prefs.getAll().keySet()) {
                if (k.startsWith("cls:") || k.startsWith("cache:") || k.startsWith("go:")
                        || k.startsWith("gon:") || k.equals("gain") || k.equals("loss")) {
                    ed.remove(k);
                }
            }
            ed.apply();
            refresh();
            toast("Apprentissage effacé");
        });


        // ---------- Page Instagram ----------
        cur = pageIg;
        title("Instagram");
        help("Les caches se posent sur les écrans à risque. Coche ceux que tu veux garder.");
        check("ig_enabled", "Activer sur Instagram", true);
        check("ig_search", "Bouton Recherche en haut à droite", true);
        check("ig_swipe", "Recherche : glissement qui referme le clavier", true);
        number("ig_field_delay", 550, 100, 3000, "Recherche : attente avant de toucher la barre (ms)");
        number("ig_swipe_delay", 450, 100, 3000, "Recherche : attente avant le glissement (ms)");
        number("ig_swipe_dist", 55, 10, 200, "Recherche : longueur du glissement (dp)");
        check("ig_home", "Accueil « Pour vous » : haut de l'écran masqué (sauf le cœur et l'avion)", true);
        check("mask_recent", "Page Récent : haut et colonne de droite", true);
        check("mask_menu", "Menu d'une conversation : premier bouton (Profil ou Ajouter)", true);
        check("mask_notif", "Page Notifications : tout masqué sous l'en-tête", true);
        check("mask_sugg", "Demandes de suivi : suggestions masquées", true);
        check("mask_reel", "Reels : ligne de l'auteur (invisible, avale les appuis)", true);
        check("mask_chat", "Conversation : nom et photo en haut (invisible)", true);
        check("mask_chatpic", "Conversation : petites photos de profil (invisibles)", true);
        hex("igcolor", MaskService.DEFAULT_COLOR_IG, "Couleur des caches");
        button("Personnaliser les blocs dans Instagram", v -> openApp(igPackage(), "adjust"));

        // ---------- Page Téléphone ----------
        cur = pagePhone;
        title("Téléphone");
        help("En haut à gauche : trois boutons, Clavier, Récents et Contacts. "
                + "En bas, la barre commune ouvre Récents quand la case ci-dessous est cochée.");
        check("phone_top", "Boutons du haut (Clavier, Récents, Contacts)", true);
        number("phone_icon", 30, 8, 44, "Taille des icônes du haut (dp)");
        number("phone_top_h", 66, 24, 140, "Hauteur du cache noir sous les boutons du haut (dp)");
        hex("phone_col", "#000000", "Fond des boutons du haut");
        check("phone_bar_recent", "Bouton Téléphone de la barre du bas : ouvre Récents", true);
        help("Le trait et la hauteur de la barre se règlent dans la page Barre.");

        // ---------- Autres applications : Facebook, Forum, Messenger ----------
        cur = pageAutres;
        title("Pont Gmail / Agenda");
        help("Une pastille ronde, posée au même endroit dans Gmail et dans l'Agenda : "
                + "elle fait passer de l'une à l'autre. Elle se place juste au-dessus du "
                + "« + » de l'Agenda, et disparaît quand le clavier s'ouvre. "
                + "L'Agenda n'a pas la barre du bas.");
        check("pont_on", "Activer le pont", true);
        number("pont_size", 56, 32, 80, "Diamètre de la pastille (dp)");
        number("pont_right", 22, 0, 80, "Distance au bord droit (dp)");
        number("pont_bottom", 95, 40, 300, "Distance au bas de l'écran (dp)");
        number("pont_icon", 26, 12, 44, "Taille de l'icône (dp)");
        hex("pont_col", "#4A6FA5", "Couleur de la pastille");

        cur = pageAutres;
        title("Facebook et Forum");
        help("Ces deux masques reprennent maintenant les codes du reste : les icônes sont "
                + "celles de Phosphor, comme la barre du bas, et l'écran de passage noir "
                + "s'affiche à l'ouverture, le temps que les caches se posent. Les durées "
                + "de cet écran se règlent dans la section Barre.");
        number("meta_icon", 24, 14, 40, "Taille des icônes Facebook et Forum (dp)");

        cur = pageAutres;
        title("Kiwi Browser");
        help("Dans un groupe d'onglets, le « + » en bas à droite ouvre une page d'accueil : "
                + "il appuie sur le bouton Accueil en haut à gauche.");
        check("kiwi_on", "Activer sur Kiwi Browser", true);

        cur = pageAutres;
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
        button("Personnaliser les blocs dans Facebook", v -> openApp("com.facebook.katana", "adjust"));
        check("fbsaved", "Page Enregistrements : flèche masquée, raccourci Forum en haut à droite", true);
        hex("fbsvcolor", "#242526", "Couleur de la barre du haut des Enregistrements");

        title("Macro Facebook");
        help("À l'ouverture de Facebook, appuyer automatiquement sur une des 6 cases.");
        final String[] names = {"Aucune", "1 · Accueil", "2 · Vidéos", "3 · Amis",
                "4 · Groupes", "5 · Notifications", "6 · Profil / menu"};
        Button macro = new Button(this);
        Runnable label = () -> macro.setText("Ouvrir au lancement : " + names[prefs.getInt("fb_macro", 0)]);
        label.run();
        macro.setOnClickListener(v -> {
            prefs.edit().putInt("fb_macro", (prefs.getInt("fb_macro", 0) + 1) % names.length).apply();
            label.run();
        });
        cur.addView(macro);
        button("Redétecter la position des boutons", v -> {
            prefs.edit().putBoolean("fb_reset", true).apply();
            toast("Positions redétectées à la prochaine ouverture de Facebook");
        });

        // ---------- Page Forum ----------
        cur = pageAutres;
        title("Forum");
        help("Barre du bas à 5 cases. La 3e ouvre tes Enregistrements Facebook, la 5e ouvre Messenger.");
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

        help("Si le bouton Enregistrements ouvre Facebook sans aller sur la bonne page, change de méthode et teste.");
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

        // ---------- Page Messenger ----------
        cur = pageAutres;
        title("Messenger");
        help("Barre du bas à 4 cases. La 4e devient un bouton qui ramène sur Forum.");
        check("ms_enabled", "Activer sur Messenger", true);
        check("ms_fakebar", "Barre du bas redessinée dans le style de Forum", true);
        check("ms1", "1 · Discussions", false);
        check("ms2", "2 · Personnes", true);
        check("ms3", "3 · Notifications", true);
        check("ms4", "4 · Menu → remplacé par Forum", true);
        check("ms5", "Icônes en haut à droite (nouveau message, Facebook)", true);
        check("ms6", "Bouton Meta AI (rond ou allongé)", true);
        check("ai_debug", "Afficher le cache Meta AI en rectangle rouge (pour le régler)", false);
        button("Ajuster le cache Meta AI dans Messenger", v -> {
            prefs.edit().putBoolean("adjust", true).apply();
            Intent ms = getPackageManager().getLaunchIntentForPackage("com.facebook.orca");
            if (ms == null) { toast("Messenger introuvable"); return; }
            startActivity(ms);
        });
        button("Remettre le cache Meta AI à sa position d'origine", v -> {
            prefs.edit().remove("ms6L").remove("ms6T").remove("ms6R").remove("ms6B").apply();
            toast("Position d'origine rétablie");
        });
        hex("mscolor", MaskService.DEFAULT_COLOR_MS, "Couleur de la barre de Messenger");
        button("Personnaliser les blocs dans Messenger", v -> openApp("com.facebook.orca", "adjust"));


        // ---------- Diagnostic ----------
        cur = root;
    }

    /** Une page du panneau : vide au départ, remplie par onCreate. */
    private LinearLayout page() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        root.addView(l);
        return l;
    }

    private Button tabButton(LinearLayout row, String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(11);
        b.setAllCaps(false);
        row.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return b;
    }

    /** Le paquet d'Instagram à ouvrir : DF Instagram s'il est installé. */
    private String igPackage() {
        try {
            getPackageManager().getPackageInfo("com.dfinstagram.android", 0);
            return "com.dfinstagram.android";
        } catch (Exception e) {
            return "com.instagram.android";
        }
    }

    private void showPage(int page) {
        LinearLayout[] pages = {pageBar, pageWa, pageIg, pagePhone, pageAutres};
        Button[] tabs = {tabBar, tabWa, tabIg, tabPhone, tabAutres};
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == page ? android.view.View.VISIBLE : android.view.View.GONE);
            tabs[i].setTextColor(i == page ? 0xFF4CAF50 : 0xFF888888);
        }
        prefs.edit().putInt("page", page).apply();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showPage(prefs.getInt("page", 0));
        refresh();
    }

    private void refresh() {
        if (forumInfo != null) {
            String fp = prefs.getString("forum_pkg", "");
            forumInfo.setText(fp.isEmpty() ? "Application Forum : pas encore détectée"
                    : "Application Forum : " + fp);
        }
        boolean on = MaskService.running;
        status.setText(on ? "✅ Service actif" : "❌ Service inactif");
        status.setTextColor(on ? 0xFF4CAF50 : 0xFFE53935);

        int screens = 0, shortcuts = 0;
        for (String k : prefs.getAll().keySet()) {
            if (k.startsWith("cls:")) screens++;
            if (k.startsWith("go:")) shortcuts++;
        }
        String list = prefs.getString("liste", "").trim();
        summary.setText("Barre : " + (prefs.getBoolean("ubar_on", true) ? "active" : "désactivée")
                + "\nMacro WhatsApp : " + (list.isEmpty() ? "désactivée" : "liste « " + list + " »")
                + "\nÉcrans WhatsApp connus : " + screens + ", boutons anticipés : " + shortcuts);
    }

    // ---------- Petits outils d'interface ----------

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

    private void text(String key, String label) {
        EditText e = field(label, InputType.TYPE_CLASS_TEXT);
        e.setText(prefs.getString(key, ""));
        e.addTextChangedListener(new Watcher(s -> {
            prefs.edit().putString(key, s.trim()).apply();
            refresh();
        }));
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

    private void openApp(String pkg, String flag) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            toast("Application introuvable");
            return;
        }
        if (flag != null) prefs.edit().putBoolean(flag, true).apply();
        startActivity(i);
    }

    private void openWhatsApp(String flag) {
        Intent wa = getPackageManager().getLaunchIntentForPackage("com.whatsapp");
        if (wa == null) {
            toast("WhatsApp introuvable");
            return;
        }
        if (flag != null) prefs.edit().putBoolean(flag, true).apply();
        startActivity(wa);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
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

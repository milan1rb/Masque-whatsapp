package com.perso.spotifymasque;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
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

public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status;
    private TextView journal;
    private TextView chosen;
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(SpotifyService.PREFS, MODE_PRIVATE);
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

        title("Podcasts Spotify");
        help("Les podcasts sont une application séparée, « Podcasts Spotify », avec son icône verte. "
                + "Installe PodcastsSpotify.apk et pose-la sur ton écran d'accueil. "
                + "Elle marche toute seule, sans service.");
        button("Essayer l'ouverture des podcasts",
                () -> startActivity(new Intent(this, PodcastActivity.class)));

        title("Spotify normal");
        help("Quand tu ouvres Spotify par son icône habituelle, l'application va aux playlists. "
                + "Cela demande le service d'accessibilité : la ligne tout en haut doit dire « actif ».");
        button("Essayer l'ouverture des playlists",
                () -> startActivity(new Intent(this, PlaylistActivity.class)));
        check("playlist_on", "Aller aux playlists à l'ouverture de Spotify", true);
        number("pause", 0, 0, 600,
                "Ne rien faire si Spotify a été quitté depuis moins de (secondes) — 0 = toujours agir");

        title("Trouver le bon lien");
        help("Les liens web sont déjà réglés et devraient suffire. "
                + "Si un jour Spotify change, touche un autre lien ci-dessous, regarde où il atterrit, "
                + "reviens ici et garde-le avec les boutons du bas.");
        chosen = new TextView(this);
        chosen.setTextSize(13);
        chosen.setPadding(0, dp(4), 0, dp(6));
        root.addView(chosen);
        for (String[] c : Links.CANDIDATES) {
            final String uri = c[0];
            button(c[1] + "  —  " + uri, () -> {
                prefs.edit().putString("last_try", uri).apply();
                if (!Links.open(this, uri)) toast("Spotify a refusé ce lien");
                refresh();
            });
        }
        button("➜ Garder le dernier lien essayé pour les PODCASTS", () -> keep("uri_podcast"));
        button("➜ Garder le dernier lien essayé pour les PLAYLISTS", () -> keep("uri_playlist"));
        button("Revenir aux liens d'origine", () -> {
            prefs.edit().putString("uri_podcast", Links.DEFAULT_PODCAST)
                    .putString("uri_playlist", Links.DEFAULT_PLAYLIST).apply();
            refresh();
        });

        title("Réglages communs");
        check("toast", "Afficher « Playlists » ou « Podcasts » quand le service agit", false);
        check("macro", "Terminer par des appuis sur l'écran (seulement si le lien ne suffit pas)", false);
        number("delay", 250, 0, 4000,
                "Attente avant d'agir, après l'ouverture de Spotify (millisecondes)");
        number("check", 1200, 400, 5000,
                "Vérification : si Spotify n'a pas suivi au bout de (millisecondes), renvoyer le lien");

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
        refresh();
    }

    private void refresh() {
        boolean on = SpotifyService.running;
        status.setText(on ? "✅ Service actif"
                : "❌ Service inactif : active « Spotify Masque » dans l'accessibilité");
        status.setTextColor(on ? 0xFF4CAF50 : 0xFFE53935);
        if (journal != null) journal.setText(SpotifyService.journal());
        if (chosen != null) {
            chosen.setText("Dernier essai : " + prefs.getString("last_try", "aucun")
                    + "\nPodcasts : " + prefs.getString("uri_podcast", Links.DEFAULT_PODCAST)
                    + "\nPlaylists : " + prefs.getString("uri_playlist", Links.DEFAULT_PLAYLIST));
        }
    }

    private void keep(String key) {
        String uri = prefs.getString("last_try", "");
        if (uri.isEmpty()) { toast("Essaie d'abord un lien"); return; }
        prefs.edit().putString(key, uri).apply();
        toast("Gardé : " + uri);
        refresh();
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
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

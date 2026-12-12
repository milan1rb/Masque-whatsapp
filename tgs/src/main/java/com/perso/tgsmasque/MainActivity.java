package com.perso.tgsmasque;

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
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(BarService.PREFS, MODE_PRIVATE);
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

        title("La barre");
        help("Deux boutons en bas de Telegram et de Signal : Telegram à gauche, Signal à droite. "
                + "Elle s'efface dans une conversation et dès que le clavier s'ouvre.");
        check("on", "Afficher la barre", true);
        check("hide_chat", "La cacher dans une conversation", true);
        number("height", 72, 30, 140, "Hauteur de la barre (dp)");
        number("bottom", 0, 0, 120, "Distance du bas de l'écran (dp) — 0 = au ras");
        number("sep", 0, 0, 40, "Position du trait de séparation (dp)");
        number("icon", 26, 12, 50, "Taille des icônes (dp)");
        text("col_tg", "#1C2733", "Couleur du fond dans Telegram");
        text("col_sg", "#1B1C1F", "Couleur du fond dans Signal");

        title("Applications");
        help("Elles sont reconnues toutes seules à leur nom. Remplis un champ seulement si "
                + "tu utilises une version particulière que l'application ne trouve pas.");
        text("pkg_tg", "", "Paquet de Telegram (vide = automatique)");
        text("pkg_sg", "", "Paquet de Signal (vide = automatique)");

        title("Diagnostic");
        help("Les dernières actions du service. À regarder si rien ne se passe.");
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
        boolean on = BarService.running;
        status.setText(on ? "✅ Service actif"
                : "❌ Service inactif : active « Masque Telegram Signal » dans l'accessibilité");
        status.setTextColor(on ? 0xFF4CAF50 : 0xFFE53935);
        if (journal != null) journal.setText(BarService.journal());
    }

    // ---------- Petits outils d'interface ----------

    private void title(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(20);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(20), 0, dp(4));
        root.addView(v);
    }

    private void help(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(13);
        v.setPadding(0, 0, 0, dp(6));
        root.addView(v);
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

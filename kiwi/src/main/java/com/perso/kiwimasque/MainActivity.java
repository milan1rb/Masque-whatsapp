package com.perso.kiwimasque;

import android.app.Activity;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.EditText;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("kiwi", MODE_PRIVATE);
        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        setContentView(root);

        status = new TextView(this);
        status.setTextSize(17);
        status.setPadding(0, 0, 0, dp(12));
        root.addView(status);

        TextView title = new TextView(this);
        title.setText("Kiwi Masque");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, 0, dp(8));
        root.addView(title);

        TextView help = new TextView(this);
        help.setText("Dans Kiwi Browser, dans un groupe d'onglets : le « + » en bas à droite ouvre "
                + "la nouvelle page normalement, puis le bouton Accueil en haut à gauche est pressé "
                + "après le délai ci-dessous.");
        help.setTextSize(14);
        help.setPadding(0, 0, 0, dp(12));
        root.addView(help);

        CheckBox on = new CheckBox(this);
        on.setText("Activer");
        on.setChecked(prefs.getBoolean("on", true));
        on.setOnCheckedChangeListener((b, c) -> {
            prefs.edit().putBoolean("on", c).apply();
            refresh();
        });
        root.addView(on);

        TextView dl = new TextView(this);
        dl.setText("Délai avant l'appui sur Accueil (en millisecondes, 0 à 3000)");
        dl.setTextSize(14);
        dl.setPadding(0, dp(8), 0, 0);
        root.addView(dl);
        EditText delay = new EditText(this);
        delay.setSingleLine(true);
        delay.setInputType(InputType.TYPE_CLASS_NUMBER);
        delay.setText(String.valueOf(prefs.getInt("delay", 800)));
        delay.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            public void onTextChanged(CharSequence c, int a, int b, int d) { }
            public void afterTextChanged(Editable e) {
                int v = 800;
                try { v = Integer.parseInt(e.toString().trim()); } catch (Exception ignored) { }
                prefs.edit().putInt("delay", Math.max(0, Math.min(3000, v))).apply();
            }
        });
        root.addView(delay);

        Button acc = new Button(this);
        acc.setText("Ouvrir les réglages d'accessibilité");
        acc.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(acc);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        boolean on = KiwiService.running;
        status.setText(on ? "✅ Service actif" : "❌ Service inactif : active-le dans l'accessibilité");
        status.setTextColor(on ? 0xFF4CAF50 : 0xFFE53935);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}

package com.perso.kiwimasque;

import android.app.Activity;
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
        help.setText("Dans Kiwi Browser, quand tu es dans un groupe d'onglets, le « + » en bas à droite "
                + "appuie sur le bouton Accueil en haut à gauche.");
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

package com.perso.feedermasque;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Le raccourci du bureau passe par ici : on note l'étiquette voulue, puis on ouvre Feeder.
 * Le service d'accessibilité fait le reste, une fois l'application devant.
 */
public class ShortcutActivity extends Activity {

    static final String EXTRA = "etiquette";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String etiquette = getIntent() == null ? null : getIntent().getStringExtra(EXTRA);
        if (etiquette == null || etiquette.trim().isEmpty()) {
            Toast.makeText(this, "Raccourci sans étiquette", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (!FeederService.running) {
            Toast.makeText(this, "Feeder Masque n'est pas activé dans l'accessibilité",
                    Toast.LENGTH_LONG).show();
        }
        FeederService.demander(this, etiquette.trim());

        String pkg = getSharedPreferences(FeederService.PREFS, MODE_PRIVATE)
                .getString("pkg", FeederService.DEFAULT_PKG);
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            Toast.makeText(this, "Feeder est introuvable", Toast.LENGTH_LONG).show();
        } else {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        }
        finish();
    }
}

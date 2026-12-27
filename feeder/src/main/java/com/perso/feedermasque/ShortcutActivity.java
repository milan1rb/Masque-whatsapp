package com.perso.feedermasque;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.net.URLEncoder;

/**
 * Le raccourci du bureau passe par ici.
 *
 * Feeder sait ouvrir une liste précise par un lien :
 *     https://feederapp.nononsenseapps.com/feed?tag=Média
 *     https://feederapp.nononsenseapps.com/feed?id=-10   (tous les flux)
 *     https://feederapp.nononsenseapps.com/feed?id=-20   (articles sauvegardés)
 *
 * C'est la voie directe, sans service d'accessibilité ni appui simulé. La macro d'autrefois
 * reste en secours pour les versions de Feeder qui ne connaîtraient pas ces liens.
 */
public class ShortcutActivity extends Activity {

    static final String EXTRA = "etiquette";
    static final String EXTRA_ID = "id";
    static final String BASE = "https://feederapp.nononsenseapps.com/feed";

    static final long ID_AUCUN = 0;
    static final long ID_TOUS = -10;
    static final long ID_SAUVEGARDES = -20;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent recu = getIntent();
        String etiquette = recu == null ? null : recu.getStringExtra(EXTRA);
        long id = recu == null ? ID_AUCUN : recu.getLongExtra(EXTRA_ID, ID_AUCUN);
        if (etiquette != null) etiquette = etiquette.trim();

        if (id == ID_AUCUN && (etiquette == null || etiquette.isEmpty())) {
            Toast.makeText(this, "Raccourci sans étiquette", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        String pkg = getSharedPreferences(FeederService.PREFS, MODE_PRIVATE)
                .getString("pkg", FeederService.DEFAULT_PKG);

        // le voile doit être là avant que Feeder ne s'affiche, pas après
        FeederService.voileMaintenant(this);

        boolean direct = id != ID_AUCUN || getSharedPreferences(FeederService.PREFS, MODE_PRIVATE)
                .getBoolean("lien_direct", false);
        if (direct && lienDirect(pkg, id, etiquette)) {
            finish();
            return;
        }
        macro(pkg, etiquette);
        finish();
    }

    /** La voie directe : on demande la page, Feeder s'y rend tout seul. */
    private boolean lienDirect(String pkg, long id, String etiquette) {
        // La forme du lien a changé selon les versions de Feeder : certaines veulent
        // l'identifiant à côté du tag, d'autres le tag seul. Le réglage « forme » permet
        // d'essayer les trois sans recréer le raccourci.
        String url;
        if (id != ID_AUCUN) {
            url = BASE + "?id=" + id + "&tag=";
        } else {
            int forme = getSharedPreferences(FeederService.PREFS, MODE_PRIVATE)
                    .getInt("lien_forme", 0);
            String t = encode(etiquette);
            if (forme == 1) url = BASE + "?tag=" + t;
            else if (forme == 2) url = BASE + "?id=0&tag=" + t;
            else url = BASE + "?id=" + ID_TOUS + "&tag=" + t;
        }
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.setPackage(pkg);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (getPackageManager().resolveActivity(i, 0) == null) {
            FeederService.log("Lien direct refusé par " + pkg + ", passage par la macro");
            return false;
        }
        try {
            startActivity(i);
            FeederService.log("Ouvert par lien : " + url);
            return true;
        } catch (Exception e) {
            FeederService.log("Lien direct en échec : " + e.getMessage());
            return false;
        }
    }

    /** L'ancienne voie : ouvrir Feeder, puis laisser le service appuyer sur la ligne. */
    private void macro(String pkg, String etiquette) {
        if (etiquette == null || etiquette.isEmpty()) {
            Toast.makeText(this, "Impossible d'ouvrir cette liste", Toast.LENGTH_LONG).show();
            return;
        }
        if (!FeederService.running) {
            Toast.makeText(this, "Feeder Masque n'est pas activé dans l'accessibilité",
                    Toast.LENGTH_LONG).show();
        }
        FeederService.demander(this, etiquette);
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            Toast.makeText(this, "Feeder est introuvable", Toast.LENGTH_LONG).show();
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        startActivity(i);
    }

    private String encode(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); }
        catch (Exception e) { return s; }
    }
}

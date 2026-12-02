package com.perso.spotifymasque;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/** Les liens directs de Spotify, et comment les ouvrir. */
public class Links {

    public static final String DEFAULT_PODCAST = "https://open.spotify.com/collection/podcasts";
    public static final String DEFAULT_PLAYLIST = "https://open.spotify.com/collection/playlists";

    /** Liens à essayer : le bon dépend de la version de Spotify. */
    public static final String[][] CANDIDATES = {
            {"spotify:collection:podcasts", "Podcasts"},
            {"spotify:collection:shows", "Podcasts (autre nom)"},
            {"spotify:collection:podcasts:episodes", "Podcasts, épisodes"},
            {"spotify:collection:your-episodes", "Vos épisodes"},
            {"spotify:your-library:podcasts", "Podcasts (bibliothèque)"},
            {"https://open.spotify.com/collection/podcasts", "Podcasts (lien web)"},
            {"spotify:collection:playlists", "Playlists"},
            {"spotify:collection:playlist", "Playlists (singulier)"},
            {"spotify:your-library:playlists", "Playlists (bibliothèque)"},
            {"https://open.spotify.com/collection/playlists", "Playlists (lien web)"},
            {"spotify:collection", "Bibliothèque, sans filtre"},
    };

    /** Ouvre un lien dans Spotify. Renvoie faux si Spotify ne l'accepte pas. */
    public static boolean open(Context c, String uri) {
        if (uri == null || uri.trim().isEmpty()) return false;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(uri.trim()));
        i.setPackage(SpotifyService.SPOTIFY);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Ouvre Spotify normalement, quand aucun lien ne fonctionne. */
    public static void launch(Context c) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(SpotifyService.SPOTIFY);
        if (i == null) {
            Toast.makeText(c, "Spotify n'est pas installé", Toast.LENGTH_SHORT).show();
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }
}

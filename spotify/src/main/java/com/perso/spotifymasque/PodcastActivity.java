package com.perso.spotifymasque;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;

/** L'icône « Podcasts Spotify » : ouvre Spotify sur les podcasts. */
public class PodcastActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences(SpotifyService.PREFS, MODE_PRIVATE);
        String uri = prefs.getString("uri_podcast", Links.DEFAULT_PODCAST);
        boolean sent = Links.open(this, uri);
        // le service le sait : il ne doit pas envoyer les playlists par-dessus,
        // et il prend le relais si le lien n'est pas parti
        prefs.edit().putLong("podcast_at", System.currentTimeMillis())
                .putBoolean("podcast_sent", sent).apply();
        if (!sent) Links.launch(this);
        finish();
    }
}

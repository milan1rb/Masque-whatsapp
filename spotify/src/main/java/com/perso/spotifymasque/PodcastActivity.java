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
        // le service prend le relais si le lien ne suffit pas
        prefs.edit().putLong("podcast_at", System.currentTimeMillis()).apply();
        String uri = prefs.getString("uri_podcast", Links.DEFAULT_PODCAST);
        if (!Links.open(this, uri)) Links.launch(this);
        finish();
    }
}

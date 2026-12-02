package com.perso.spotifymasque;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** L'icône « Podcasts Spotify » : ouvre Spotify, le service va ensuite sur les podcasts. */
public class PodcastActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getSharedPreferences(SpotifyService.PREFS, MODE_PRIVATE)
                .edit().putLong("podcast_at", System.currentTimeMillis()).apply();
        Intent i = getPackageManager().getLaunchIntentForPackage(SpotifyService.SPOTIFY);
        if (i == null) {
            Toast.makeText(this, "Spotify n'est pas installé", Toast.LENGTH_SHORT).show();
        } else {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        }
        finish();
    }
}

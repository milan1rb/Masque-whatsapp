package com.perso.spotifymasque;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** L'application « Podcasts Spotify » prévient ici qu'elle vient d'ouvrir les podcasts. */
public class PodcastSignal extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent i) {
        c.getSharedPreferences(SpotifyService.PREFS, Context.MODE_PRIVATE).edit()
                .putLong("podcast_at", System.currentTimeMillis())
                .putBoolean("podcast_sent", true)
                .apply();
        SpotifyService.log("Signal reçu : ouverture des podcasts");
    }
}

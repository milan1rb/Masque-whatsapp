package com.perso.spotifymasque;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;

/** L'icône « Playlists Spotify » : ouvre Spotify sur les playlists, sans passer par le service. */
public class PlaylistActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences(SpotifyService.PREFS, MODE_PRIVATE);
        String uri = prefs.getString("uri_playlist", Links.DEFAULT_PLAYLIST);
        if (!Links.open(this, uri)) Links.launch(this);
        finish();
    }
}

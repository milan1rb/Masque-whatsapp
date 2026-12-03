package com.perso.spotifyplaylist;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Une application à elle seule : ouvre Spotify sur les playlists. */
public class OpenActivity extends Activity {

    private static final String SPOTIFY = "com.spotify.music";
    private static final String LINK = "https://open.spotify.com/collection/playlists";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(LINK));
        i.setPackage(SPOTIFY);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            Intent fallback = getPackageManager().getLaunchIntentForPackage(SPOTIFY);
            if (fallback == null) {
                Toast.makeText(this, "Spotify n'est pas installé", Toast.LENGTH_SHORT).show();
            } else {
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(fallback);
            }
        }
        finish();
    }
}

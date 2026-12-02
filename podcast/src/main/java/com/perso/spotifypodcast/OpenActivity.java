package com.perso.spotifypodcast;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Une application à elle seule : ouvre Spotify sur les podcasts. */
public class OpenActivity extends Activity {

    private static final String SPOTIFY = "com.spotify.music";
    private static final String LINK = "https://open.spotify.com/collection/podcasts";
    private static final String MASQUE = "com.perso.spotifymasque";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Prévenir Spotify Masque, s'il est installé, pour qu'il n'envoie pas
        // les playlists par-dessus les podcasts.
        try {
            sendBroadcast(new Intent("com.perso.spotifymasque.PODCAST").setPackage(MASQUE));
        } catch (Exception ignored) { }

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

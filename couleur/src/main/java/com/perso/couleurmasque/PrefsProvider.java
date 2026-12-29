package com.perso.couleurmasque;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Porte de service : expose les reglages de cette application a Sauvegarde Masques,
 * et a elle seule. Rien d'autre n'est accessible.
 */
public class PrefsProvider extends ContentProvider {

    /** Fichier de reglages de cette application. */
    private static final String FICHIER = "couleur";

    /** Seule application autorisee a lire et a ecrire. */
    private static final String SAUVEGARDE = "com.perso.sauvegardemasques";

    @Override
    public boolean onCreate() {
        return true;
    }

    @SuppressWarnings("unchecked")
    @Override
    public Bundle call(String methode, String arg, Bundle extras) {
        String appelant = getCallingPackage();
        if (appelant == null || !appelant.equals(SAUVEGARDE)) return null;

        Context c = getContext();
        if (c == null) return null;
        SharedPreferences p = c.getSharedPreferences(FICHIER, Context.MODE_PRIVATE);
        Bundle sortie = new Bundle();

        if ("lire".equals(methode)) {
            for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
                String k = e.getKey();
                Object v = e.getValue();
                if (v instanceof Boolean) sortie.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) sortie.putInt(k, (Integer) v);
                else if (v instanceof Long) sortie.putLong(k, (Long) v);
                else if (v instanceof Float) sortie.putFloat(k, (Float) v);
                else if (v instanceof String) sortie.putString(k, (String) v);
                else if (v instanceof Set) sortie.putStringArrayList(k, new ArrayList<>((Set<String>) v));
            }
            sortie.putString("_fichier", FICHIER);
            return sortie;
        }

        if ("ecrire".equals(methode) && extras != null) {
            SharedPreferences.Editor ed = p.edit();
            int n = 0;
            for (String k : extras.keySet()) {
                if (k.startsWith("_")) continue;
                Object v = extras.get(k);
                if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) ed.putInt(k, (Integer) v);
                else if (v instanceof Long) ed.putLong(k, (Long) v);
                else if (v instanceof Float) ed.putFloat(k, (Float) v);
                else if (v instanceof String) ed.putString(k, (String) v);
                else if (v instanceof ArrayList) ed.putStringSet(k, new HashSet<>((ArrayList<String>) v));
                else continue;
                n++;
            }
            ed.commit();
            sortie.putInt("ecrits", n);
            return sortie;
        }

        return null;
    }

    @Override public Cursor query(Uri u, String[] a, String b, String[] c, String d) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}

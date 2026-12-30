package com.perso.sauvegardemasques;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Le coffre : lit les reglages des masques, les garde en JSON et les reecrit.
 */
public class Depot {

    static final String FICHIER = "masques-sauvegarde.json";
    private static final String MEMOIRE = "coffre.json";

    // ---------------------------------------------------------------- coffre

    public static JSONObject charger(Context c) {
        try {
            File f = new File(c.getFilesDir(), MEMOIRE);
            if (!f.exists()) return neuf();
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            int lus = in.read(b);
            in.close();
            if (lus <= 0) return neuf();
            JSONObject o = new JSONObject(new String(b, 0, lus, StandardCharsets.UTF_8));
            if (!o.has("apps")) o.put("apps", new JSONObject());
            return o;
        } catch (Exception e) {
            return neuf();
        }
    }

    public static void enregistrer(Context c, JSONObject coffre) {
        try {
            File f = new File(c.getFilesDir(), MEMOIRE);
            FileOutputStream out = new FileOutputStream(f);
            out.write(coffre.toString(2).getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Exception ignored) {
        }
    }

    private static JSONObject neuf() {
        try {
            JSONObject o = new JSONObject();
            o.put("version", 1);
            o.put("apps", new JSONObject());
            return o;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    // ----------------------------------------------------------- les masques

    public static boolean installee(Context c, String paquet) {
        try {
            c.getPackageManager().getPackageInfo(paquet, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Lit les reglages d'une application. null si injoignable. */
    public static Bundle lire(Context c, Catalogue.App app) {
        try {
            ContentResolver r = c.getContentResolver();
            return r.call(Uri.parse("content://" + app.autorite), "lire", null, null);
        } catch (Exception e) {
            return null;
        }
    }

    /** Reecrit des reglages dans une application. -1 si injoignable. */
    public static int ecrire(Context c, Catalogue.App app, Bundle valeurs) {
        try {
            ContentResolver r = c.getContentResolver();
            Bundle rep = r.call(Uri.parse("content://" + app.autorite), "ecrire", null, valeurs);
            if (rep == null) return -1;
            return rep.getInt("ecrits", 0);
        } catch (Exception e) {
            return -1;
        }
    }

    // ------------------------------------------------------- bundle <-> json

    public static JSONObject versJson(Bundle b) throws Exception {
        JSONObject valeurs = new JSONObject();
        for (String k : b.keySet()) {
            if (k.startsWith("_")) continue;
            Object v = b.get(k);
            JSONObject e = new JSONObject();
            if (v instanceof Boolean) {
                e.put("t", "b");
                e.put("v", (Boolean) v);
            } else if (v instanceof Integer) {
                e.put("t", "i");
                e.put("v", (Integer) v);
            } else if (v instanceof Long) {
                e.put("t", "l");
                e.put("v", (Long) v);
            } else if (v instanceof Float) {
                e.put("t", "f");
                e.put("v", (double) (Float) v);
            } else if (v instanceof String) {
                e.put("t", "s");
                e.put("v", (String) v);
            } else if (v instanceof ArrayList) {
                e.put("t", "e");
                e.put("v", new JSONArray((ArrayList<?>) v));
            } else {
                continue;
            }
            valeurs.put(k, e);
        }
        return valeurs;
    }

    public static Bundle versBundle(JSONObject valeurs) {
        Bundle b = new Bundle();
        Iterator<String> it = valeurs.keys();
        while (it.hasNext()) {
            String k = it.next();
            try {
                JSONObject e = valeurs.getJSONObject(k);
                String t = e.getString("t");
                if (t.equals("b")) b.putBoolean(k, e.getBoolean("v"));
                else if (t.equals("i")) b.putInt(k, e.getInt("v"));
                else if (t.equals("l")) b.putLong(k, e.getLong("v"));
                else if (t.equals("f")) b.putFloat(k, (float) e.getDouble("v"));
                else if (t.equals("s")) b.putString(k, e.getString("v"));
                else if (t.equals("e")) {
                    JSONArray a = e.getJSONArray("v");
                    ArrayList<String> liste = new ArrayList<>();
                    for (int i = 0; i < a.length(); i++) liste.add(a.getString(i));
                    b.putStringArrayList(k, liste);
                }
            } catch (Exception ignored) {
            }
        }
        return b;
    }

    // ------------------------------------------------------------ sauvegarde

    /**
     * Noms des applications dont la lecture est plus maigre que ce qui est deja garde.
     * C'est le signe d'une application fraichement reinstallee : on ne l'ecrase pas.
     */
    public static List<String> appauvries(Context c, JSONObject coffre) {
        List<String> liste = new ArrayList<>();
        try {
            JSONObject apps = coffre.getJSONObject("apps");
            for (Catalogue.App app : Catalogue.TOUTES) {
                if (!apps.has(app.paquet) || !installee(c, app.paquet)) continue;
                int garde = apps.getJSONObject(app.paquet).getJSONObject("valeurs").length();
                Bundle b = lire(c, app);
                if (b == null) continue;
                int lu = versJson(b).length();
                if (lu < garde) liste.add(app.nom + " : " + garde + " → " + lu);
            }
        } catch (Exception ignored) {
        }
        return liste;
    }

    /**
     * Relit toutes les applications joignables.
     * Une application qui rend moins de reglages que ce qui est deja garde n'ecrase rien
     * tant que force vaut faux : c'est ce qui protege le coffre apres une reinstallation.
     */
    public static String sauvegarder(Context c, JSONObject coffre, boolean force) {
        int faits = 0, ignores = 0, absents = 0;
        try {
            JSONObject apps = coffre.getJSONObject("apps");
            for (Catalogue.App app : Catalogue.TOUTES) {
                if (!installee(c, app.paquet)) {
                    absents++;
                    continue;
                }
                Bundle b = lire(c, app);
                if (b == null) {
                    absents++;
                    continue;
                }
                JSONObject valeurs = versJson(b);
                if (valeurs.length() == 0) {
                    ignores++;
                    continue;
                }
                JSONObject precedent = null;
                if (apps.has(app.paquet)) {
                    JSONObject ancienne = apps.getJSONObject(app.paquet);
                    if (valeurs.length() < ancienne.getJSONObject("valeurs").length()) {
                        if (!force) {
                            ignores++;
                            continue;
                        }
                        // Copie independante, sinon on s'emboiterait dans soi-meme.
                        precedent = new JSONObject(ancienne.toString());
                        precedent.remove("precedent");
                    }
                }
                JSONObject fiche = new JSONObject();
                fiche.put("nom", app.nom);
                fiche.put("date", System.currentTimeMillis());
                fiche.put("valeurs", valeurs);
                if (precedent != null) fiche.put("precedent", precedent);
                apps.put(app.paquet, fiche);
                faits++;
            }
            coffre.put("date", System.currentTimeMillis());
        } catch (Exception e) {
            return "Erreur : " + e;
        }
        enregistrer(c, coffre);
        String m = faits + " application(s) sauvegardée(s)";
        if (ignores > 0) m += ", " + ignores + " laissée(s) de côté (ancienne sauvegarde gardée)";
        if (absents > 0) m += ", " + absents + " absente(s)";
        return m;
    }

    public static String restaurer(Context c, JSONObject coffre, String paquet) {
        try {
            JSONObject apps = coffre.getJSONObject("apps");
            if (!apps.has(paquet)) return "Rien de sauvegardé pour " + Catalogue.nomDe(paquet);
            Catalogue.App app = Catalogue.parPaquet(paquet);
            if (app == null) return "Application inconnue";
            if (!installee(c, paquet)) return Catalogue.nomDe(paquet) + " n'est pas installée";
            JSONObject valeurs = apps.getJSONObject(paquet).getJSONObject("valeurs");
            int n = ecrire(c, app, versBundle(valeurs));
            if (n < 0) return Catalogue.nomDe(paquet) + " : injoignable (version trop ancienne ?)";
            return Catalogue.nomDe(paquet) + " : " + n + " réglage(s) remis";
        } catch (Exception e) {
            return "Erreur : " + e;
        }
    }

    public static boolean aUnPrecedent(JSONObject coffre, String paquet) {
        try {
            return coffre.getJSONObject("apps").getJSONObject(paquet).has("precedent");
        } catch (Exception e) {
            return false;
        }
    }

    /** Remet la sauvegarde d'avant le dernier remplacement, et la rend courante. */
    public static String restaurerPrecedent(Context c, JSONObject coffre, String paquet) {
        try {
            JSONObject apps = coffre.getJSONObject("apps");
            JSONObject fiche = apps.getJSONObject(paquet);
            if (!fiche.has("precedent")) return "Pas de version précédente";
            Catalogue.App app = Catalogue.parPaquet(paquet);
            if (app == null || !installee(c, paquet)) return Catalogue.nomDe(paquet) + " absente";
            JSONObject avant = fiche.getJSONObject("precedent");
            int n = ecrire(c, app, versBundle(avant.getJSONObject("valeurs")));
            if (n < 0) return Catalogue.nomDe(paquet) + " : injoignable";
            apps.put(paquet, new JSONObject(avant.toString()));
            enregistrer(c, coffre);
            return Catalogue.nomDe(paquet) + " : version précédente remise (" + n + " réglages)";
        } catch (Exception e) {
            return "Erreur : " + e;
        }
    }

    public static String restaurerTout(Context c, JSONObject coffre) {
        int faits = 0, rates = 0;
        try {
            JSONObject apps = coffre.getJSONObject("apps");
            Iterator<String> it = apps.keys();
            List<String> paquets = new ArrayList<>();
            while (it.hasNext()) paquets.add(it.next());
            for (String p : paquets) {
                Catalogue.App app = Catalogue.parPaquet(p);
                if (app == null || !installee(c, p)) continue;
                JSONObject valeurs = apps.getJSONObject(p).getJSONObject("valeurs");
                if (ecrire(c, app, versBundle(valeurs)) < 0) rates++;
                else faits++;
            }
        } catch (Exception e) {
            return "Erreur : " + e;
        }
        String m = faits + " application(s) restaurée(s)";
        if (rates > 0) m += ", " + rates + " injoignable(s)";
        return m;
    }

    // --------------------------------------------------------------- fichier

    /** Ecrit une copie lisible dans Téléchargements. */
    public static String exporter(Context c, JSONObject coffre) {
        String texte;
        try {
            texte = coffre.toString(2);
        } catch (Exception e) {
            return "Erreur : " + e;
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver r = c.getContentResolver();
                Uri racine = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                r.delete(racine, MediaStore.Downloads.DISPLAY_NAME + "=?", new String[]{FICHIER});
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, FICHIER);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                Uri u = r.insert(racine, cv);
                if (u == null) return "Export impossible";
                OutputStream out = r.openOutputStream(u);
                if (out == null) return "Export impossible";
                out.write(texte.getBytes(StandardCharsets.UTF_8));
                out.close();
                return "Copie écrite dans Téléchargements / " + FICHIER;
            }
            File d = c.getExternalFilesDir(null);
            File f = new File(d, FICHIER);
            FileOutputStream out = new FileOutputStream(f);
            out.write(texte.getBytes(StandardCharsets.UTF_8));
            out.close();
            return "Copie écrite dans " + f.getAbsolutePath();
        } catch (Exception e) {
            return "Export impossible : " + e;
        }
    }

    public static File dossierImport(Context c) {
        File d = new File(c.getExternalFilesDir(null), "import");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /**
     * Avale les fichiers deposes dans le dossier d'import :
     * les .xml sortis par ADB et les .json d'une ancienne sauvegarde.
     * Le nom du fichier doit etre celui du paquet, par exemple com.perso.wamasque.xml
     */
    public static String importer(Context c, JSONObject coffre) {
        File d = dossierImport(c);
        File[] fichiers = d.listFiles();
        if (fichiers == null || fichiers.length == 0) {
            return "Aucun fichier dans " + d.getAbsolutePath();
        }
        Arrays.sort(fichiers);
        StringBuilder bilan = new StringBuilder();
        int pris = 0;
        for (File f : fichiers) {
            String nom = f.getName();
            try {
                if (nom.endsWith(".json")) {
                    JSONObject o = new JSONObject(lireTexte(f));
                    if (o.has("apps")) {
                        JSONObject apps = o.getJSONObject("apps");
                        Iterator<String> it = apps.keys();
                        while (it.hasNext()) {
                            String p = it.next();
                            coffre.getJSONObject("apps").put(p, apps.getJSONObject(p));
                            pris++;
                        }
                        bilan.append("• ").append(nom).append(" : sauvegarde complète\n");
                        continue;
                    }
                }
                String paquet = nom.replace(".xml", "").replace(".json", "");
                if (Catalogue.parPaquet(paquet) == null) {
                    bilan.append("• ").append(nom).append(" : nom de paquet inconnu\n");
                    continue;
                }
                JSONObject valeurs = nom.endsWith(".xml")
                        ? lireXml(f)
                        : new JSONObject(lireTexte(f));
                if (valeurs.length() == 0) {
                    bilan.append("• ").append(nom).append(" : vide\n");
                    continue;
                }
                JSONObject fiche = new JSONObject();
                fiche.put("nom", Catalogue.nomDe(paquet));
                fiche.put("date", f.lastModified());
                fiche.put("valeurs", valeurs);
                coffre.getJSONObject("apps").put(paquet, fiche);
                pris++;
                bilan.append("• ").append(Catalogue.nomDe(paquet)).append(" : ")
                        .append(valeurs.length()).append(" réglage(s)\n");
            } catch (Exception e) {
                bilan.append("• ").append(nom).append(" : illisible\n");
            }
        }
        if (pris > 0) enregistrer(c, coffre);
        return bilan.length() == 0 ? "Rien d'exploitable" : bilan.toString().trim();
    }

    private static String lireTexte(File f) throws Exception {
        byte[] b = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        int lus = in.read(b);
        in.close();
        return new String(b, 0, Math.max(lus, 0), StandardCharsets.UTF_8);
    }

    /** Lit un shared_prefs Android tel qu'ADB le sort. */
    private static JSONObject lireXml(File f) throws Exception {
        JSONObject valeurs = new JSONObject();
        InputStream in = new FileInputStream(f);
        XmlPullParser p = Xml.newPullParser();
        p.setInput(in, "UTF-8");
        String ensembleNom = null;
        JSONArray ensemble = null;
        int ev = p.getEventType();
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String balise = p.getName();
                String cle = p.getAttributeValue(null, "name");
                String val = p.getAttributeValue(null, "value");
                if (balise.equals("set") && cle != null) {
                    ensembleNom = cle;
                    ensemble = new JSONArray();
                } else if (ensemble != null && balise.equals("string")) {
                    ensemble.put(p.nextText());
                } else if (cle != null) {
                    JSONObject e = new JSONObject();
                    if (balise.equals("boolean")) {
                        e.put("t", "b");
                        e.put("v", "true".equals(val));
                    } else if (balise.equals("int")) {
                        e.put("t", "i");
                        e.put("v", Integer.parseInt(val));
                    } else if (balise.equals("long")) {
                        e.put("t", "l");
                        e.put("v", Long.parseLong(val));
                    } else if (balise.equals("float")) {
                        e.put("t", "f");
                        e.put("v", Double.parseDouble(val));
                    } else if (balise.equals("string")) {
                        e.put("t", "s");
                        e.put("v", p.nextText());
                    } else {
                        ev = p.next();
                        continue;
                    }
                    valeurs.put(cle, e);
                }
            } else if (ev == XmlPullParser.END_TAG && "set".equals(p.getName())) {
                if (ensembleNom != null && ensemble != null) {
                    JSONObject e = new JSONObject();
                    e.put("t", "e");
                    e.put("v", ensemble);
                    valeurs.put(ensembleNom, e);
                }
                ensembleNom = null;
                ensemble = null;
            }
            ev = p.next();
        }
        in.close();
        return valeurs;
    }

    public static String date(long t) {
        if (t <= 0) return "jamais";
        return new SimpleDateFormat("d MMM yyyy 'à' HH:mm", Locale.FRENCH).format(new Date(t));
    }
}

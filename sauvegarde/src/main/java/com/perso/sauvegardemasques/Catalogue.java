package com.perso.sauvegardemasques;

import java.util.ArrayList;
import java.util.List;

/** Les applications dont on garde les reglages. */
public class Catalogue {

    public static class App {
        public final String paquet;
        public final String nom;
        public final String autorite;

        App(String paquet, String nom) {
            this.paquet = paquet;
            this.nom = nom;
            this.autorite = paquet + ".prefs";
        }
    }

    public static final List<App> TOUTES = new ArrayList<>();

    static {
        TOUTES.add(new App("com.perso.wamasque", "WhatsApp Masque"));
        TOUTES.add(new App("com.perso.metamasque", "Meta Masque"));
        TOUTES.add(new App("com.perso.feedermasque", "Feeder Masque"));
        TOUTES.add(new App("com.perso.lingamasque", "Linga Masque"));
        TOUTES.add(new App("com.perso.couleurmasque", "Couleur Masque"));
        TOUTES.add(new App("com.perso.tgsmasque", "Telegram / Signal Masque"));
        TOUTES.add(new App("com.perso.kiwimasque", "Kiwi Masque"));
        TOUTES.add(new App("app.olauncher.v2", "Olauncher"));
    }

    public static App parPaquet(String paquet) {
        for (App a : TOUTES) {
            if (a.paquet.equals(paquet)) return a;
        }
        return null;
    }

    public static String nomDe(String paquet) {
        App a = parPaquet(paquet);
        return a == null ? paquet : a.nom;
    }
}

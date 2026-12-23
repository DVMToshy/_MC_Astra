package fr.pandoramc.agriculture;

import org.jetbrains.annotations.Nullable;

/** Matériel posé près des bacs, et ses valeurs de départ (F6 › Systèmes › Agriculture). */
public enum Materiel {
    AMPOULE_DE_FORTUNE("Ampoule de fortune", Genre.LAMPE, 1, 1, 2, 0, 0, 4),
    TUBES_NEON("Tubes néon", Genre.LAMPE, 1, 2, 4, 0, 0, 0),
    LAMPE_AU_SODIUM("Lampe au sodium", Genre.LAMPE, 2, 4, 10, 0, 50, 0),
    PANNEAU_LED("Panneau LED", Genre.LAMPE, 2, 4, 5, 20, 0, 0),
    REFLECTEUR_SOLAIRE("Réflecteur solaire", Genre.LAMPE, 2, 2, 0, 0, 0, 0);

    public enum Genre { LAMPE }

    public final String nom;
    public final Genre genre;
    /** Lumière donnée (1 moyenne, 2 forte), blocs de bac servis, dixièmes de litre par heure, bonus de pousse et de séchage, risque de griller par heure (%). */
    final int lumiere, bacs, conso, vitesse, seche, grille;

    Materiel(String nom, Genre genre, int lumiere, int bacs, int conso, int vitesse, int seche, int grille) {
        this.nom = nom;
        this.genre = genre;
        this.lumiere = lumiere;
        this.bacs = bacs;
        this.conso = conso;
        this.vitesse = vitesse;
        this.seche = seche;
        this.grille = grille;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Accroché sous un plafond. */
    public boolean plafond() {
        return genre == Genre.LAMPE && this != REFLECTEUR_SOLAIRE;
    }

    public int v(String param) {
        return AgriReglages.v("lampes", id(), param);
    }

    @Nullable
    static Materiel parId(String id) {
        for (Materiel m : values()) if (m.id().equals(id)) return m;
        return null;
    }
}

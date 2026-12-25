package fr.pandoramc.agriculture;

import org.jetbrains.annotations.Nullable;

/** Matériel posé près des bacs, et ses valeurs de départ (F6 › Systèmes › Agriculture). */
public enum Materiel {
    AMPOULE_DE_FORTUNE("Ampoule de fortune", Genre.LAMPE, 1, 1, 2, 0, 0, 4),
    TUBES_NEON("Tubes néon", Genre.LAMPE, 1, 2, 4, 0, 0, 0),
    LAMPE_AU_SODIUM("Lampe au sodium", Genre.LAMPE, 2, 4, 10, 0, 50, 0),
    PANNEAU_LED("Panneau LED", Genre.LAMPE, 2, 4, 5, 20, 0, 0),
    REFLECTEUR_SOLAIRE("Réflecteur solaire", Genre.LAMPE, 2, 2, 0, 0, 0, 0),
    BIDON_GOUTTE_A_GOUTTE("Bidon goutte à goutte", 2, 0, 4, 0),
    CUVE_A_POMPE("Cuve à pompe", 0, 3, 40, 0),
    RAMPE_GOUTTEURS("Rampe de goutteurs", 8, 0, 0, 0),
    ASPERSEUR("Asperseur de plafond", 16, 2, 0, 100),
    BRUMISATEUR("Brumisateur", 8, 2, 8, 0),
    /** Remplit les arrosoirs, et porte le tuyau à eau (voir {@link Lance}). */
    ROBINET_D_ARROSAGE("Robinet d'arrosage", 0, 0, 0, 0);

    public enum Genre { LAMPE, ARROSAGE }

    public final String nom;
    public final Genre genre;
    /** Lumière donnée (1 moyenne, 2 forte), blocs de bac servis, dixièmes de litre par heure, bonus de pousse et de séchage, risque de griller par heure (%). */
    final int lumiere, bacs, conso, vitesse, seche, grille;
    /** Arrosage : bacs qu'une réserve pleine remplit, et eau perdue (%). */
    final int reserve, perte;

    Materiel(String nom, Genre genre, int lumiere, int bacs, int conso, int vitesse, int seche, int grille) {
        this.nom = nom;
        this.genre = genre;
        this.lumiere = lumiere;
        this.bacs = bacs;
        this.conso = conso;
        this.vitesse = vitesse;
        this.seche = seche;
        this.grille = grille;
        this.reserve = this.perte = 0;
    }

    Materiel(String nom, int bacs, int conso, int reserve, int perte) {
        this.nom = nom;
        this.genre = Genre.ARROSAGE;
        this.bacs = bacs;
        this.conso = conso;
        this.reserve = reserve;
        this.perte = perte;
        this.lumiere = this.vitesse = this.seche = this.grille = 0;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Accroché sous un plafond. */
    public boolean plafond() {
        return this == ASPERSEUR || genre == Genre.LAMPE && this != REFLECTEUR_SOLAIRE;
    }

    /** Se branche sur un tuyau d'arrosage. */
    public boolean prise() {
        return this == CUVE_A_POMPE || this == RAMPE_GOUTTEURS || this == ASPERSEUR || this == ROBINET_D_ARROSAGE;
    }

    public int v(String param) {
        return AgriReglages.v(genre == Genre.LAMPE ? "lampes" : "arrosage", id(), param);
    }

    @Nullable
    static Materiel parId(String id) {
        for (Materiel m : values()) if (m.id().equals(id)) return m;
        return null;
    }
}

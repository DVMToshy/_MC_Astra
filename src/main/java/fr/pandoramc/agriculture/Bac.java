package fr.pandoramc.agriculture;

import org.jetbrains.annotations.Nullable;

/** Les bacs et leurs valeurs de départ : vitesse de pousse, vitesse à laquelle ils sèchent, maladies (100 = normal). */
public enum Bac {
    DEMI_FUT("Demi-fût", 100, 50, 150, 100, 1, 0),
    BAC_EN_BOIS("Bac en bois", 100, 100, 100, 100, 1, 0),
    ETAGERE("Étagère", 100, 200, 100, 100, 1, 0),
    SAC_SUSPENDU("Sac suspendu", 100, 100, 100, 100, 1, 0),
    BAC_HYDROPONIQUE("Bac hydroponique", 130, 100, 50, 100, 1, 4),
    GRAND_BAC_EN_BOIS("Grand bac en bois", 100, 100, 100, 100, 2, 0),
    CARRE_POTAGER("Carré potager", 100, 100, 100, 100, 4, 0),
    LONG_BAC_EN_TOLE("Long bac en tôle", 100, 100, 100, 150, 3, 0),
    BAIGNOIRE("Baignoire", 100, 33, 100, 100, 2, 0),
    GRANDE_TABLE_HYDROPONIQUE("Grande table hydro", 130, 100, 50, 100, 2, 8),
    GRANDE_ETAGERE("Grande étagère", 100, 200, 100, 100, 2, 0);

    public final String nom;
    /** Blocs occupés au sol : une lampe ou un arrosage en sert un certain nombre. */
    public final int blocs;
    final int vitesse, seche, maladie, soleil, conso;

    Bac(String nom, int vitesse, int seche, int maladie, int soleil, int blocs, int conso) {
        this.nom = nom;
        this.vitesse = vitesse;
        this.seche = seche;
        this.maladie = maladie;
        this.soleil = soleil;
        this.blocs = blocs;
        this.conso = conso;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Bac à eau : pas de terreau à nourrir. */
    public boolean sansTerreau() {
        return this == BAC_HYDROPONIQUE || this == GRANDE_TABLE_HYDROPONIQUE;
    }

    public int v(String param) {
        return AgriReglages.v("bacs", id(), param);
    }

    @Nullable
    static Bac parId(String id) {
        for (Bac b : values()) if (b.id().equals(id)) return b;
        return null;
    }
}

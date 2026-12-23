package fr.pandoramc.agriculture;

import org.jetbrains.annotations.Nullable;

/** Les bacs et leurs valeurs de départ : vitesse de pousse, vitesse à laquelle ils sèchent, maladies (100 = normal). */
public enum Bac {
    DEMI_FUT("Demi-fût", 100, 50, 150, 100),
    BAC_EN_BOIS("Bac en bois", 100, 100, 100, 100),
    ETAGERE("Étagère", 100, 200, 100, 100),
    SAC_SUSPENDU("Sac suspendu", 100, 100, 100, 100),
    BAC_HYDROPONIQUE("Bac hydroponique", 130, 100, 50, 100),
    GRAND_BAC_EN_BOIS("Grand bac en bois", 100, 100, 100, 100),
    CARRE_POTAGER("Carré potager", 100, 100, 100, 100),
    LONG_BAC_EN_TOLE("Long bac en tôle", 100, 100, 100, 150),
    BAIGNOIRE("Baignoire", 100, 33, 100, 100),
    GRANDE_TABLE_HYDROPONIQUE("Grande table hydro", 130, 100, 50, 100),
    GRANDE_ETAGERE("Grande étagère", 100, 200, 100, 100);

    public final String nom;
    final int vitesse, seche, maladie, soleil;

    Bac(String nom, int vitesse, int seche, int maladie, int soleil) {
        this.nom = nom;
        this.vitesse = vitesse;
        this.seche = seche;
        this.maladie = maladie;
        this.soleil = soleil;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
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

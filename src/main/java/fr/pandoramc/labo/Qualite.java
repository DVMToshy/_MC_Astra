package fr.pandoramc.labo;

/** Qualité d'un produit, d'après la moyenne des notes (1 à 3) de toutes les étapes. */
public enum Qualite {
    TERNE("Terne", 0x9AA0A6, 0.7F), CORRECTE("Correcte", 0xC9D1C4, 1F), LUMINEUSE("Lumineuse", 0x7FD8FF, 1.25F), PURE("Pure", 0xE6A8FF, 1.5F);

    public final String nom;
    public final int couleur;
    /** Durée de l'effet par rapport à la normale. */
    public final float duree;

    Qualite(String nom, int couleur, float duree) {
        this.nom = nom;
        this.couleur = couleur;
        this.duree = duree;
    }

    public static Qualite de(float note) {
        return note < 1.5F ? TERNE : note < 2.25F ? CORRECTE : note < 2.75F ? LUMINEUSE : PURE;
    }

    /** Une note au milieu de cette qualité. */
    public float note() {
        return switch (this) {
            case TERNE -> 1.2F;
            case CORRECTE -> 2F;
            case LUMINEUSE -> 2.5F;
            case PURE -> 3F;
        };
    }

    public Qualite pire() {
        return values()[Math.max(0, ordinal() - 1)];
    }
}

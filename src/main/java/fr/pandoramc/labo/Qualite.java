package fr.pandoramc.labo;

/** Qualité d'un produit, d'après la moyenne des notes (1 à 3) de toutes les étapes. Réglable dans F6 › Systèmes › Drogue › Qualités. */
public enum Qualite {
    TERNE("Terne", 0x9AA0A6, 0, 70), CORRECTE("Correcte", 0xC9D1C4, 150, 100), LUMINEUSE("Lumineuse", 0x7FD8FF, 225, 125), PURE("Pure", 0xE6A8FF, 275, 150);

    final String baseNom;
    final int baseCouleur, baseSeuil, baseDuree;

    Qualite(String nom, int couleur, int seuil, int duree) {
        this.baseNom = nom;
        this.baseCouleur = couleur;
        this.baseSeuil = seuil;
        this.baseDuree = duree;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public String nom() {
        return LaboReglages.qualite(this).nom;
    }

    public int couleur() {
        return LaboReglages.qualite(this).couleur;
    }

    /** Durée de l'effet par rapport à la normale. */
    public float duree() {
        return LaboReglages.qualite(this).duree / 100F;
    }

    /** Note moyenne à partir de laquelle on a cette qualité. */
    private float seuil() {
        return LaboReglages.qualite(this).seuil / 100F;
    }

    public static Qualite de(float note) {
        Qualite best = TERNE;
        for (Qualite q : values()) if (note >= q.seuil()) best = q;
        return best;
    }

    /** Une note au milieu de cette qualité. */
    public float note() {
        if (this == PURE) return 3F;
        return (Math.max(1F, seuil()) + values()[ordinal() + 1].seuil()) / 2 - 0.01F;
    }

    public Qualite pire() {
        return values()[Math.max(0, ordinal() - 1)];
    }
}

package fr.pandoramc.mob;

/** Les catégories du menu Systèmes › Mob, dans l'ordre où elles s'affichent. Chaque mob en a une, voir {@link Mobs.Def}. */
public enum Famille {
    MONSTRE("Monstres"),
    HUMAIN("Humains"),
    MUTANT("Mutants"),
    PREDATEUR("Prédateurs"),
    GIBIER("Gibier"),
    ELEVAGE("Élevage"),
    COMPAGNON("Compagnons"),
    PETIT("Petits animaux");

    public final String label;

    Famille(String label) {
        this.label = label;
    }
}

package fr.pandoramc.armes.client;

import java.util.List;

/** Catégories d'armes des menus, d'après le type que TaCZ donne à chaque arme. */
final class Categories {
    private Categories() {
    }

    /** Une catégorie : son nom dans la liste, son nom court (puces de tri) et les types TaCZ qu'elle regroupe. */
    record Categorie(String nom, String court, List<String> types) {
    }

    static final Categorie AUTRES = new Categorie("Autres", "Autres", List.of());
    static final List<Categorie> TOUTES = List.of(
            new Categorie("Pistolets", "Pistolets", List.of("pistol")),
            new Categorie("Mitraillettes", "Mitraillettes", List.of("smg")),
            new Categorie("Fusils", "Fusils", List.of("rifle")),
            new Categorie("Fusils à pompe", "Pompes", List.of("shotgun")),
            new Categorie("Snipers", "Snipers", List.of("sniper")),
            new Categorie("Armes lourdes", "Lourdes", List.of("mg", "rpg")),
            AUTRES);

    static Categorie de(String type) {
        for (Categorie c : TOUTES) if (c.types().contains(type)) return c;
        return AUTRES;
    }
}

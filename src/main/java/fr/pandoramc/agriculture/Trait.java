package fr.pandoramc.agriculture;

import java.util.Locale;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Ce qu'une greffe peut donner à une plante, et l'item qui l'apporte (F6 › Systèmes › Agriculture › OGM). */
public enum Trait {
    LUMINEUX("Lumineux", "chapeau_de_lampion", "Ses nervures et ses fruits brillent, il éclaire son bac", "Lumière donnée", 10, 1, 15, 1, "", 0xFF6FD8FF),
    GEANT("Géant", "tranche_de_parasol", "Donne plus, mais boit deux fois plus", "Récolte en plus", 100, 0, 500, 10, " %", 0xFFE0A860),
    RAPIDE("Rapide", "petale_de_braise", "Pousse plus vite, mais pourrit deux fois plus vite", "Pousse plus vite de", 40, 0, 1000, 10, " %", 0xFFFF9A5A),
    SOBRE("Sobre", "feuille_de_fougere", "Boit moins, mais donne un quart de moins", "Eau économisée", 50, 0, 100, 5, " %", 0xFF7CC4FF),
    RESISTANT("Résistant", "tige_de_ronce", "Pas de maladie, mais pique à la récolte main nue", "Maladies en moins", 100, 0, 100, 5, " %", 0xFF7BD88F),
    NOCTURNE("Nocturne", "clochette_fantome", "Pousse vite la nuit sans lampe, mais dort le jour", "Vitesse la nuit", 200, 0, 500, 10, " %", 0xFFB9A6FF),
    NOURRISSANT("Nourrissant", "cepe_frais", "Nourrit davantage, mais fatigue vite le terreau", "Faim rendue en plus", 3, 0, 20, 1, "", 0xFFE8C98A);

    public final String nom, donneur, texte;
    public final int couleur;
    /** Réglage de l'effet : nom, valeur de départ, limites, pas, unité. */
    final String reglage, unite;
    final int effet, min, max, pas;

    Trait(String nom, String donneur, String texte, String reglage, int effet, int min, int max, int pas, String unite, int couleur) {
        this.nom = nom;
        this.donneur = donneur;
        this.texte = texte;
        this.reglage = reglage;
        this.effet = effet;
        this.min = min;
        this.max = max;
        this.pas = pas;
        this.unite = unite;
        this.couleur = couleur;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public int v(String param) {
        return AgriReglages.v("ogm", id(), param);
    }

    @Nullable
    public static Trait deDonneur(ItemStack s) {
        if (s.isEmpty()) return null;
        for (Trait t : values()) if (ArrosoirItem.est(s, t.donneur)) return t;
        return null;
    }

    @Nullable
    static Trait parId(String id) {
        for (Trait t : values()) if (t.id().equals(id)) return t;
        return null;
    }
}

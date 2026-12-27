package fr.pandoramc.agriculture;

import net.minecraft.core.BlockPos;

/** Ce qui alimente un robinet, une rampe ou un asperseur par les tuyaux : une cuve à pompe, une cuve de pluie, un filtre. */
public interface Reservoir {
    /** Un litre, en % de bac : un seau de 10 L en remplit 4. */
    float LITRE = 40;

    /** Eau disponible, en % de bac. */
    float eau();

    /** Part d'eau non filtrée, 0 à 1. */
    float salete();

    /** Peut-elle envoyer son eau ? */
    boolean pompe();

    void retirer(float quantite);

    BlockPos getBlockPos();

    default boolean sale() {
        return salete() > 0.3F;
    }

    /** Verse son eau dans un bac. */
    default void donner(BacBlockEntity b, float quantite) {
        float q = Math.min(quantite, eau());
        if (q <= 0) return;
        b.verser(q, salete());
        retirer(q);
    }
}

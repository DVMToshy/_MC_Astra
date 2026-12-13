package fr.pandoramc.station;

import net.minecraft.world.entity.player.Player;

/** Ce qui porte des recettes configurables : une station (machine) ou un PNJ marchand. */
public interface RecipeHost {
    StationConfig config();

    /** À appeler après chaque modification, pour que le monde la sauvegarde. */
    void markChanged();

    /** Vrai pour une machine (durées utilisées), faux pour un PNJ marchand. */
    boolean isMachine();

    /** Le joueur est-il encore assez près pour garder le menu ouvert ? */
    boolean stillValid(Player player);

    void rename(String name);

    /** Skin (PNJ uniquement). */
    default boolean hasSkin() {
        return false;
    }

    default int skin() {
        return 0;
    }

    default void cycleSkin(int delta) {}
}

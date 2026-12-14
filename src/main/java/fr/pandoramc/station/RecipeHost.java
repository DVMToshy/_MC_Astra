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

    /** Immortalité, points de vie ou réapparition modifiés (PNJ uniquement). */
    default void lifeChanged() {}

    /** Tourne le PNJ de {@code degrees} degrés (PNJ uniquement). */
    default void turn(float degrees) {}

    /** Change le skin (source déjà nettoyée par {@link MerchantSkins#normalize}). */
    default void setSkin(String source, boolean slim) {}

    // --- Synchronisation avec la plateforme ---

    SyncState sync();

    /** « machine » ou « merchant » (préfixe des fichiers sur GitHub). */
    String syncType();

    /** Position lisible (dimension x y z), pour s'y retrouver sur la plateforme. */
    String where();

    /** Applique une configuration modifiée depuis la plateforme. */
    void applyRemote(StationConfig remote);
}

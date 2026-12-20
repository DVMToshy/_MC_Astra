package fr.pandoramc.content;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredBlock;

/**
 * Blocs de contenu plus grands que ce qu'un modèle Minecraft permet (champ "echelle" du JSON, ex. 2 = deux fois plus grand).
 * Le modèle Blockbench garde sa taille normale ; le client l'agrandit à l'affichage (voir client.GiantModel),
 * et la hitbox est agrandie à la génération (limitée à -16..32 px sur les côtés et 32 px de haut).
 */
public final class GiantBlocks {
    /** Bloc → échelle, rempli par {@link ContentItems}. */
    public static final Map<DeferredBlock<? extends Block>, Float> SCALES = new LinkedHashMap<>();

    private GiantBlocks() {}

    static void add(DeferredBlock<? extends Block> block, float scale) {
        SCALES.put(block, scale);
    }
}

package fr.pandoramc.tableau;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Tableaux d'affichage (champ "affiches" des blocs) : on y punaise des feuilles au clic droit. */
public final class Tableaux {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);

    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TableauBlockEntity>> TABLEAU =
            BLOCK_ENTITIES.register("tableau", () -> BlockEntityType.Builder.of(TableauBlockEntity::new,
                    BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    private Tableaux() {}
}

package fr.pandoramc.epave;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Épaves de véhicules dont le capot, le coffre et les portières s'ouvrent (champ "ouvrants" du JSON). */
public final class Epaves {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    public static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EpaveBlockEntity>> TYPE = BLOCK_ENTITIES.register("epave",
            () -> BlockEntityType.Builder.of(EpaveBlockEntity::new, BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    private Epaves() {}

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
    }
}

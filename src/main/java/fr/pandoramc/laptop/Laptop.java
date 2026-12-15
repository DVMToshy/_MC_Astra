package fr.pandoramc.laptop;

import java.util.ArrayList;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** PC portable : fermé à la pose ; clic droit = il s'ouvre, puis s'allume (connexion, bureau, page), puis se referme. */
public final class Laptop {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);

    public static final DeferredBlock<LaptopBlock> BLOCK = PandoraMC.BLOCKS.register("pc_portable",
            () -> new LaptopBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(1.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .lightLevel(state -> state.getValue(LaptopBlock.ETAT) >= LaptopBlock.CONNEXION ? 3 : 0)));

    public static final DeferredItem<BlockItem> ITEM = PandoraMC.ITEMS.registerSimpleBlockItem("pc_portable", BLOCK);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LaptopBlockEntity>> BLOCK_ENTITY =
            BLOCK_ENTITIES.register("pc_portable",
                    () -> BlockEntityType.Builder.of(LaptopBlockEntity::new, BLOCK.get()).build(null));

    private Laptop() {}

    /** À appeler après {@link ContentItems#register()} : le PC va dans l'onglet « Matériel ». */
    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        ContentItems.ITEMS_BY_TAB.computeIfAbsent("materiel", k -> new ArrayList<>()).add(ITEM);
    }
}

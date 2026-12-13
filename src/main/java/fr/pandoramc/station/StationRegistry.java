package fr.pandoramc.station;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Enregistre le bloc Station, son item, son « block entity » et ses deux menus. */
public final class StationRegistry {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, PandoraMC.MODID);

    /** Incassable en survie (comme la bedrock) : seuls les joueurs en créatif peuvent la retirer. */
    public static final DeferredBlock<StationBlock> STATION = PandoraMC.BLOCKS.register("station",
            () -> new StationBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(-1.0F, 3600000.0F)
                    .sound(SoundType.WOOD)
                    .noLootTable()));

    public static final DeferredItem<BlockItem> STATION_ITEM =
            PandoraMC.ITEMS.registerSimpleBlockItem("station", STATION);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StationBlockEntity>> STATION_BE =
            BLOCK_ENTITIES.register("station",
                    () -> BlockEntityType.Builder.of(StationBlockEntity::new, STATION.get()).build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<StationMenu>> STATION_MENU =
            MENUS.register("station", () -> IMenuTypeExtension.create(StationMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<StationEditMenu>> STATION_EDIT_MENU =
            MENUS.register("station_edit", () -> IMenuTypeExtension.create(StationEditMenu::new));

    private StationRegistry() {}

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        MENUS.register(modEventBus);
        modEventBus.addListener(StationNetwork::register);
    }
}

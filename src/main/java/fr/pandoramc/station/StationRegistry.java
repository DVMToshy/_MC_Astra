package fr.pandoramc.station;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Enregistre la Station (machine), le PNJ marchand, leurs menus et leur onglet créatif. */
public final class StationRegistry {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, PandoraMC.MODID);
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, PandoraMC.MODID);

    // --- Station (machine) ---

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

    // --- PNJ marchand ---

    public static final DeferredHolder<EntityType<?>, EntityType<MerchantNpc>> MERCHANT =
            ENTITIES.register("merchant", () -> EntityType.Builder.of(MerchantNpc::new, MobCategory.MISC)
                    .sized(0.6F, 1.8F)
                    .eyeHeight(1.62F)
                    .clientTrackingRange(10)
                    .build("merchant"));

    public static final DeferredItem<DeferredSpawnEggItem> MERCHANT_EGG =
            PandoraMC.ITEMS.register("merchant_spawn_egg",
                    () -> new DeferredSpawnEggItem(MERCHANT, 0x2B2B2B, 0xD9D9D9, new Item.Properties()));

    // --- Menus ---

    public static final DeferredHolder<MenuType<?>, MenuType<MachineMenu>> MACHINE_MENU =
            MENUS.register("machine", () -> new MenuType<MachineMenu>(MachineMenu::new, FeatureFlags.DEFAULT_FLAGS));

    public static final DeferredHolder<MenuType<?>, MenuType<TradeMenu>> TRADE_MENU =
            MENUS.register("trade", () -> new MenuType<TradeMenu>(TradeMenu::new, FeatureFlags.DEFAULT_FLAGS));

    /** Coffre de vente d'un PNJ de faction (double coffre, prix, bénéfices). */
    public static final DeferredHolder<MenuType<?>, MenuType<SaleChestMenu>> SALE_CHEST_MENU =
            MENUS.register("coffre_vente", () -> new MenuType<SaleChestMenu>(SaleChestMenu::new, FeatureFlags.DEFAULT_FLAGS));

    public static final DeferredHolder<MenuType<?>, MenuType<EditMenu>> EDIT_MENU =
            MENUS.register("edit", () -> new MenuType<EditMenu>(EditMenu::new, FeatureFlags.DEFAULT_FLAGS));

    /** Configuration d'un PNJ marchand : même menu, écran admin dédié. */
    public static final DeferredHolder<MenuType<?>, MenuType<EditMenu>> EDIT_MERCHANT_MENU =
            MENUS.register("edit_merchant", () -> new MenuType<EditMenu>(EditMenu::merchant, FeatureFlags.DEFAULT_FLAGS));

    // --- Onglet créatif ---

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB =
            PandoraMC.CREATIVE_MODE_TABS.register("stations", () -> CreativeModeTab.builder()
                    .title(Component.literal("PandoraMC : Stations & PNJ"))
                    .icon(() -> new ItemStack(STATION_ITEM.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(STATION_ITEM.get());
                        output.accept(MERCHANT_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.FOSSOYEUR_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.RAT_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.MULOT_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.RATON_LAVEUR_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.CHENILLE_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.LOUP_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.MEUTE_LOUPS_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.LOUP_MUTANT_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.MEUTE_LOUPS_MUTANTS_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.OURS_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.OURS_MUTANT_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.RAT_MUTANT_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.NUEE_RATS_EGG.get());
                        fr.pandoramc.mob.Gibier.oeufs(output::accept);
                        output.accept(fr.pandoramc.mob.Mobs.VEILLEUR_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.CHIEN_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.CHAT_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.CHIEN_MUTANT_EGG.get());
                        output.accept(fr.pandoramc.mob.Mobs.CHAT_MUTANT_EGG.get());
                        fr.pandoramc.mob.Elevage.oeufs().forEach(output::accept);
                    })
                    .build());

    private StationRegistry() {}

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        MENUS.register(modEventBus);
        ENTITIES.register(modEventBus);
        modEventBus.addListener(StationNetwork::register);
        modEventBus.addListener(StationRegistry::attributes);
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(MERCHANT.get(), MerchantNpc.createAttributes().build());
    }
}

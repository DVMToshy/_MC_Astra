package fr.pandoramc.content;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Les blocs de contenu qui s'ouvrent (coffre-fort...) : leur bloc-entité commun et les modèles de leurs portes.
 * Remplis par {@link ContentItems} à partir de blocks.json (champ "door").
 */
public final class ContentDoors {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);

    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, PandoraMC.MODID);

    /** Écran du coffre-fort ouvert (9 cases + inventaire du joueur). */
    public static final DeferredHolder<MenuType<?>, MenuType<SafeMenu>> SAFE_MENU =
            MENUS.register("coffre", () -> new MenuType<SafeMenu>(SafeMenu::new, FeatureFlags.DEFAULT_FLAGS));

    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();
    /** Modèles des portes (dessinées à part pour pouvoir pivoter), chargés par le client. */
    public static final List<ResourceLocation> MODELS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DoorBlockEntity>> DOOR =
            BLOCK_ENTITIES.register("porte", () -> BlockEntityType.Builder.of(DoorBlockEntity::new,
                    BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    /** Moitié du haut (invisible) des coffres de deux blocs de haut. */
    public static final DeferredBlock<SafeTopBlock> TOP = PandoraMC.BLOCKS.register("coffre_haut",
            () -> new SafeTopBlock(BlockBehaviour.Properties.of().strength(5f).sound(SoundType.METAL).noOcclusion().noLootTable()));

    private ContentDoors() {}

    static void add(DeferredBlock<? extends Block> block, ResourceLocation model) {
        BLOCKS.add(block);
        MODELS.add(model);
    }

    /**
     * Les coffres-forts posés avant qu'ils s'ouvrent n'ont pas de bloc-entité : on la crée au chargement du chunk,
     * sinon leur porte ne serait pas dessinée.
     */
    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel().isClientSide() || !(event.getChunk() instanceof LevelChunk chunk)) return;
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(state -> state.getBlock() instanceof ContentDoorBlock)) continue;
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (section.getBlockState(x, y, z).getBlock() instanceof ContentDoorBlock) {
                    chunk.getBlockEntity(chunk.getPos().getBlockAt(x, baseY + y, z), LevelChunk.EntityCreationType.IMMEDIATE);
                }
            }
        }
    }
}

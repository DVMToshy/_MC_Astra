package fr.pandoramc.computer;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * La gamme d'ordinateurs (portables en plusieurs coloris, PC fixes anciens et récents), décrite par computers.json.
 * Ils marchent comme le PC portable (même interface à l'écran) ; les PC fixes s'allument sans écran à ouvrir.
 */
public final class Computers {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    public static final List<DeferredBlock<ComputerBlock>> BLOCKS = new ArrayList<>();
    public static final List<ComputerSpec> SPECS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ComputerBlockEntity>> BLOCK_ENTITY =
            BLOCK_ENTITIES.register("ordinateur", () -> BlockEntityType.Builder.of(ComputerBlockEntity::new,
                    BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    private Computers() {}

    /** À appeler après {@link ContentItems#register()} : les ordinateurs vont dans l'onglet « Matériel ». */
    public static void register(IEventBus modEventBus) {
        for (JsonElement e : read()) {
            ComputerSpec spec = ComputerSpec.parse(e.getAsJsonObject());
            SPECS.add(spec);
            DeferredBlock<ComputerBlock> block = PandoraMC.BLOCKS.register(spec.id(), () -> new ComputerBlock(
                    BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(1.0F).sound(SoundType.METAL).noOcclusion()
                            .lightLevel(state -> state.getValue(fr.pandoramc.laptop.LaptopBlock.ETAT) >= fr.pandoramc.laptop.LaptopBlock.CONNEXION ? 3 : 0), spec));
            BLOCKS.add(block);
            DeferredItem<BlockItem> item = PandoraMC.ITEMS.registerSimpleBlockItem(spec.id(), block);
            ContentItems.ITEMS_BY_TAB.computeIfAbsent("materiel", k -> new ArrayList<>()).add(item);
        }
        BLOCK_ENTITIES.register(modEventBus);
    }

    private static Iterable<JsonElement> read() {
        try (InputStream in = Computers.class.getResourceAsStream("computers.json")) {
            if (in == null) {
                PandoraMC.LOGGER.warn("PandoraMC : computers.json introuvable, aucun ordinateur chargé");
                return List.of();
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (Exception e) {
            throw new IllegalStateException("PandoraMC : impossible de lire computers.json", e);
        }
    }
}

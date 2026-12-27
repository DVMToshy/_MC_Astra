package fr.pandoramc.agriculture;

import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraft.core.component.DataComponents;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.labo.Lot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Système Agriculture : bacs, semences, arrosoir. Réglages : F6 › Systèmes › Agriculture. */
public final class Agriculture {
    private static final List<DeferredBlock<? extends Block>> BACS = new ArrayList<>(), MATERIELS = new ArrayList<>(), TUYAUX = new ArrayList<>(), ENGRAIS_BLOCS = new ArrayList<>(), GREFFES = new ArrayList<>();
    /** Bacs chargés, par monde (côté serveur). */
    private static final Map<Level, Set<BacBlockEntity>> CHARGES = new WeakHashMap<>();

    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BacBlockEntity>> BAC = BLOCK_ENTITIES.register("bac_de_culture",
            () -> BlockEntityType.Builder.of(BacBlockEntity::new, BACS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MaterielBlockEntity>> MATERIEL = BLOCK_ENTITIES.register("materiel_de_culture",
            () -> BlockEntityType.Builder.of(MaterielBlockEntity::new, MATERIELS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FuiteBlockEntity>> FUITE = BLOCK_ENTITIES.register("fuite_de_tuyau",
            () -> BlockEntityType.Builder.of(FuiteBlockEntity::new, TUYAUX.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EngraisBlockEntity>> ENGRAIS = BLOCK_ENTITIES.register("engrais_de_culture",
            () -> BlockEntityType.Builder.of(EngraisBlockEntity::new, ENGRAIS_BLOCS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GreffeBlockEntity>> GREFFE = BLOCK_ENTITIES.register("table_de_greffe",
            () -> BlockEntityType.Builder.of(GreffeBlockEntity::new, GREFFES.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    /** Eau d'un arrosoir, en %. */
    public static final Supplier<DataComponentType<Float>> EAU = COMPONENTS.registerComponentType("arrosoir_eau",
            b -> b.persistent(Codec.FLOAT).networkSynchronized(ByteBufCodecs.FLOAT));
    public static final Supplier<DataComponentType<Boolean>> EAU_SALE = COMPONENTS.registerComponentType("arrosoir_sale",
            b -> b.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** Doses qui restent dans un bloc d'engrais ramassé. */
    public static final Supplier<DataComponentType<Integer>> DOSES = COMPONENTS.registerComponentType("engrais_doses",
            b -> b.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));

    /** Le robinet auquel est attaché un tuyau à eau. */
    public static final Supplier<DataComponentType<BlockPos>> ROBINET = COMPONENTS.registerComponentType("lance_robinet",
            b -> b.persistent(BlockPos.CODEC).networkSynchronized(BlockPos.STREAM_CODEC));

    /** Gènes d'une plante greffée (graines, bocal de mycélium et récolte). */
    public static final Supplier<DataComponentType<Genes>> GENES = COMPONENTS.registerComponentType("genes",
            b -> b.persistent(Genes.CODEC).networkSynchronized(Genes.STREAM_CODEC));

    private Agriculture() {}

    public static void addBac(DeferredBlock<? extends Block> block) {
        BACS.add(block);
    }

    /** Lampe ({@code "materiel": true}). */
    public static void addMateriel(DeferredBlock<? extends Block> block) {
        MATERIELS.add(block);
    }

    /** Tuyau et raccord ({@code "tuyau": true}). */
    public static void addTuyau(DeferredBlock<? extends Block> block) {
        TUYAUX.add(block);
    }

    /** Composteur, fumier… ({@code "engrais": true}). */
    public static void addEngrais(DeferredBlock<? extends Block> block) {
        ENGRAIS_BLOCS.add(block);
    }

    /** Table de greffe ({@code "greffe": true}). */
    public static void addGreffe(DeferredBlock<? extends Block> block) {
        GREFFES.add(block);
    }

    static void charge(BacBlockEntity be, boolean la) {
        charge(CHARGES, be, la);
    }

    private static <T extends BlockEntity> void charge(Map<Level, Set<T>> charges, T be, boolean la) {
        if (be.getLevel() == null || be.getLevel().isClientSide) return;
        Set<T> s = charges.computeIfAbsent(be.getLevel(), l -> new HashSet<>());
        if (la) s.add(be);
        else s.remove(be);
    }

    /** Bacs chargés dont un emplacement est à {@code r} blocs ou moins de côté, au plus {@code bas} plus bas et {@code haut} plus haut. */
    static List<BacBlockEntity> autour(Level level, BlockPos pos, int r, int bas, int haut) {
        List<BacBlockEntity> l = new ArrayList<>();
        for (BacBlockEntity b : CHARGES.getOrDefault(level, Set.of())) {
            int dy = b.getBlockPos().getY() - pos.getY();
            if (dy >= -bas && dy <= haut && b.distance(pos) <= r + 0.5) l.add(b);
        }
        return l;
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
        COMPONENTS.register(bus);
        GuideAgriculture.init();
        bus.addListener(AgriReglages::register);
        bus.addListener(Gestes::register);
        bus.addListener(Ensachage::register);
        bus.addListener(Variete::register);
        bus.addListener(Serrage::register);
        NeoForge.EVENT_BUS.register(Agriculture.class);
        NeoForge.EVENT_BUS.register(AgriReglages.class);
        NeoForge.EVENT_BUS.register(Gestes.class);
        NeoForge.EVENT_BUS.register(Ensachage.class);
        NeoForge.EVENT_BUS.register(Variete.class);
        NeoForge.EVENT_BUS.register(Serrage.class);
        NeoForge.EVENT_BUS.register(Lance.class);
    }

    /**
     * Note d'une récolte, gardée par l'item (la même que celle du labo). Le lampion la garde toujours ;
     * pour le reste, seules les très belles récoltes sont marquées, sinon les piles ne se rangeraient plus ensemble.
     */
    static void noter(ItemStack s, float note) {
        if (s.is(Plante.item(Plante.LAMPIONS_BLEUS.recolte))) s.set(Lot.TYPE.get(), Lot.of(Math.round(note * 2) / 2F, 1));
        else if (note >= 2.75F) s.set(Lot.TYPE.get(), Lot.of(3, 1));
    }

    /** Table de semis : un légume mûr et un sachet vide donnent des graines, un champignon et un bocal vide donnent un bocal de mycélium. */
    @SubscribeEvent
    public static void onTable(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !AgriReglages.oui("actif")) return;
        Plante plante = Plante.deRecolte(event.getItemStack());
        if (plante == null) return;
        if (!Ensachage.table(event.getLevel(), event.getPos())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (plante.v("actif") == 0) {
            p.displayClientMessage(Component.literal("Cette plante ne se sème pas pour l’instant"), true);
            return;
        }
        if (!plante.champignon) {
            boolean demande = Ensachage.sachetDemande(p);
            ItemStack vide = demande ? Ensachage.sachet(p) : ItemStack.EMPTY;
            if (demande && vide.isEmpty()) {
                p.displayClientMessage(Component.literal("Il te faut un sachet vide dans l’inventaire"), true);
                return;
            }
            if (AgriReglages.oui("sachet_jeu")) {
                Ensachage.ouvrir(p, event.getPos(), plante);
                return;
            }
            if (demande) vide.shrink(1);
        } else if (AgriReglages.oui("bocal") && !p.hasInfiniteMaterials()) {
            ItemStack vide = p.getInventory().items.stream().filter(s -> ArrosoirItem.est(s, "bocal")).findFirst().orElse(ItemStack.EMPTY);
            if (vide.isEmpty()) {
                p.displayClientMessage(Component.literal("Il te faut un bocal vide dans l’inventaire"), true);
                return;
            }
            vide.shrink(1);
        }
        Gestes.geste(p, Gestes.Type.TABLE);
        semence(p, event.getPos(), event.getItemStack(), plante, plante.champignon ? 1 : AgriReglages.g("graines"), "");
    }

    /** Change une récolte en {@code n} semences, qui gardent ses gènes. */
    static void semence(ServerPlayer p, BlockPos pos, ItemStack recolte, Plante plante, int n, String avis) {
        Genes genes = Genes.de(recolte);
        recolte.consume(1, p);
        ItemStack semence = new ItemStack(Plante.item(plante.semence()), n);
        Genes.mettre(semence, genes);
        Gestes.donner(p, semence);
        p.level().playSound(null, pos, plante.champignon ? SoundEvents.BOTTLE_FILL : SoundEvents.SHEEP_SHEAR, SoundSource.BLOCKS, 0.7F, 1.2F);
        p.displayClientMessage(Component.literal(plante.nom + (plante.champignon ? " : bocal de mycélium prêt" : " : " + n + (n > 1 ? " graines" : " graine") + avis)), true);
    }

    /** Une récolte nourrissante rend plus de faim. */
    @SubscribeEvent
    public static void onMange(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !event.getItem().has(DataComponents.FOOD)) return;
        int plus = Genes.effet(Genes.de(event.getItem()), Trait.NOURRISSANT);
        if (plus > 0) p.getFoodData().eat(plus, 0.6F);
    }
}

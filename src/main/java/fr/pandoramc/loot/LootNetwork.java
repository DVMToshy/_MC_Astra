package fr.pandoramc.loot;

import java.util.HashMap;
import java.util.Map;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Fouille : clic droit sur un bloc relié à une catégorie de loot → le coffre aux cases éparpillées s'ouvre tout de suite,
 * chaque case sous un voile (voir {@link LootMenu}). Pendant qu'il fouille, les autres voient ses bras fouiller,
 * puis l'objet trouvé dans sa main. Un bloc fouillé ne peut pas être refouillé avant sa réapparition (réglée dans
 * la catégorie) ; s'il y reste du loot, on peut le rouvrir pour le prendre.
 */
public final class LootNetwork {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, PandoraMC.MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<LootMenu>> MENU =
            MENUS.register("fouille", () -> IMenuTypeExtension.create(LootMenu::new));

    private static final SoundEvent[] RUMMAGE = {
            SoundEvents.BUNDLE_INSERT, SoundEvents.BOOK_PAGE_TURN, SoundEvents.BUNDLE_REMOVE_ONE, SoundEvents.ARMOR_EQUIP_LEATHER.value()};

    /** Bloc fouillé : son contenu, les cases déjà dévoilées et la fin du délai de réapparition. */
    private record Spot(SimpleContainer box, long seed, long until, int[] revealed) {}

    private static final Map<String, Spot> SPOTS = new HashMap<>();
    /** Distance max (pieds du joueur → bas du bloc) pour fouiller, et pour garder le coffre ouvert. */
    static final double REACH = 2.0, KEEP = 4.5;

    private LootNetwork() {}

    /** Serveur → client : toutes les catégories. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "loot_categories"));
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise toutes les catégories. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "loot_actualiser"));
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → joueurs proches : animation de fouille d'un joueur (voir {@link SearchAnim}), avec l'objet trouvé. */
    public record AnimPayload(int entity, int mode, ItemStack shown) implements CustomPacketPayload {
        public static final Type<AnimPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "loot_animation"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AnimPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, AnimPayload::entity, ByteBufCodecs.VAR_INT, AnimPayload::mode,
                ItemStack.OPTIONAL_STREAM_CODEC, AnimPayload::shown, AnimPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : bloc déjà vidé (le client affiche une petite case vide « … »). */
    public record EmptyPayload() implements CustomPacketPayload {
        public static final EmptyPayload INSTANCE = new EmptyPayload();
        public static final Type<EmptyPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "loot_vide"));
        public static final StreamCodec<ByteBuf, EmptyPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Heure (ms, côté client) du dernier bloc déjà vidé, pour la petite case « … ». */
    public static volatile long emptyAt = 0;

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Loot.load(p.json());
            Loot.listener.run();
        }));
        registrar.playToClient(AnimPayload.TYPE, AnimPayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> SearchAnim.set(p.entity(), p.mode(), p.shown())));
        registrar.playToClient(EmptyPayload.TYPE, EmptyPayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> emptyAt = System.currentTimeMillis()));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, LootNetwork::handleSave);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier le loot."), true);
                return;
            }
            Loot.load(payload.json());
            LootData.get(player.server).store(Loot.json());
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé le loot ({} catégories)", player.getGameProfile().getName(), Loot.categories().size());
            PacketDistributor.sendToAllPlayers(new AllPayload(Loot.json()));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        Loot.load(LootData.get(event.getServer()).state());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        Loot.load("");
        SPOTS.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new AllPayload(Loot.json()));
    }

    private static String key(ServerLevel level, BlockPos pos) {
        return level.dimension().location() + "|" + pos.asLong();
    }

    /** Clic droit : sur les deux côtés on bloque l'action normale du bloc ; le serveur ouvre le coffre voilé. */
    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        // Grand meuble : cliquer sur n'importe quel morceau fouille le meuble entier.
        BlockPos clic = event.getPos().immutable();
        net.minecraft.world.level.block.state.BlockState vise = event.getLevel().getBlockState(clic);
        BlockPos pos = vise.getBlock() instanceof fr.pandoramc.content.GiantPartBlock ? fr.pandoramc.content.GiantPartBlock.main(vise, clic) : clic;
        Loot.Category category = Loot.forBlock(event.getLevel().getBlockState(pos).getBlock());
        // Coffre énigme : il faut d'abord taper son code, il ouvre la fouille lui-même.
        if (category == null || fr.pandoramc.content.Enigmes.est(event.getLevel().getBlockState(pos).getBlock())) return;
        // Outil à carburant en main sur un bloc à carburant (F6 › Loot › Carburant) : on remplit, on ne fouille pas.
        if (fr.pandoramc.carburant.Pompage.isFuelClick(player, event.getLevel(), event.getPos(), event.getItemStack())) return;
        // En créatif, accroupi : on peut toujours poser des blocs contre la caisse.
        if (player.isCreative() && player.isShiftKeyDown()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(player instanceof ServerPlayer sp) || !(event.getLevel() instanceof ServerLevel level)) return;
        // Il faut être tout contre le bloc (à un bloc au plus), pour que l'animation soit logique.
        if (sp.position().distanceToSqr(Vec3.atBottomCenterOf(clic.atY(pos.getY()))) > REACH * REACH) {
            sp.displayClientMessage(Component.literal("Approche-toi pour fouiller"), true);
            return;
        }
        fouiller(sp, level, pos, category, 0);
    }

    /**
     * Ouvre la fouille de ce bloc, ou montre qu'il est déjà vidé.
     * @param vide temps du monde jusqu'auquel il reste vide même si le serveur a redémarré entre-temps (coffres énigmes), 0 sinon
     * @return quand son loot réapparaîtra
     */
    public static long fouiller(ServerPlayer sp, ServerLevel level, BlockPos pos, Loot.Category category, long vide) {
        Spot spot = SPOTS.get(key(level, pos));
        if (spot == null && level.getGameTime() < vide) {
            PacketDistributor.sendToPlayer(sp, EmptyPayload.INSTANCE);
            return vide;
        }
        if (spot != null && level.getGameTime() < spot.until()) {
            // Pas de nouvelle fouille avant la réapparition ; s'il reste du loot, on peut le reprendre.
            if (hasLoot(spot)) {
                open(sp, level, pos, category, spot);
            } else {
                // Déjà vidé : rien ne s'ouvre, juste une petite case vide « … » un instant à l'écran.
                PacketDistributor.sendToPlayer(sp, EmptyPayload.INSTANCE);
            }
            return spot.until();
        }
        spot = new Spot(Loot.roll(category, level.random), level.random.nextLong(),
                level.getGameTime() + Math.max(1L, category.respawn() * 1200L), new int[]{0});
        SPOTS.put(key(level, pos), spot);
        open(sp, level, pos, category, spot);
        return spot.until();
    }

    /** Bloc cassé : ce qu'il contenait est oublié. */
    public static void oublier(ServerLevel level, BlockPos pos) {
        SPOTS.remove(key(level, pos));
    }

    static void rummageSound(ServerPlayer player) {
        SoundEvent sound = RUMMAGE[player.getRandom().nextInt(RUMMAGE.length)];
        player.level().playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, 0.6F, 0.8F + player.getRandom().nextFloat() * 0.4F);
    }

    /** Montre l'animation des mains de ce joueur à lui-même et aux joueurs proches. */
    public static void anim(ServerPlayer player, int mode, ItemStack shown) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new AnimPayload(player.getId(), mode, shown));
    }

    /** Reste-t-il du loot (pas de la poussière) dans le bloc, voilé ou non ? */
    private static boolean hasLoot(Spot spot) {
        for (int i = 0; i < spot.box().getContainerSize(); i++) {
            ItemStack stack = spot.box().getItem(i);
            if (!stack.isEmpty() && !LootMenu.isDust(stack)) return true;
        }
        return false;
    }

    /** Dixièmes de seconde → ticks. */
    private static int reveal(Loot.Category category) {
        return Math.max(1, category.reveal() * 2);
    }

    private static void open(ServerPlayer player, ServerLevel level, BlockPos pos, Loot.Category category, Spot spot) {
        level.playSound(null, pos, SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 0.5F, 1.1F);
        Component title = level.getBlockState(pos).getBlock().getName();
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new LootMenu(id, inv, spot.box(), spot.seed(), reveal(category), spot.revealed(), pos), title), buf -> {
            buf.writeVarInt(spot.box().getContainerSize());
            buf.writeLong(spot.seed());
            buf.writeVarInt(reveal(category));
        });
    }
}

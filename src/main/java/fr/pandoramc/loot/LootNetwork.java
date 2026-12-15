package fr.pandoramc.loot;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Fouille : clic droit sur un bloc relié à une catégorie de loot → bruit de fouille, bras qui fouillent,
 * joueur ralenti ; s'il bouge, la fouille s'annule. Au bout du temps choisi, le coffre s'ouvre.
 * Un bloc fouillé garde son contenu jusqu'à sa réapparition (minutes réglées dans la catégorie).
 */
public final class LootNetwork {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, PandoraMC.MODID);
    public static final DeferredHolder<MenuType<?>, MenuType<LootMenu>> MENU =
            MENUS.register("fouille", () -> IMenuTypeExtension.create(LootMenu::new));

    private static final SoundEvent[] RUMMAGE = {
            SoundEvents.BUNDLE_INSERT, SoundEvents.BOOK_PAGE_TURN, SoundEvents.BUNDLE_REMOVE_ONE, SoundEvents.ARMOR_EQUIP_LEATHER.value()};

    private record Search(String dim, BlockPos pos, String category, Vec3 start, int total, int[] ticks) {}

    private record Spot(SimpleContainer box, long seed, long until) {}

    private static final Map<UUID, Search> SEARCHES = new HashMap<>();
    private static final Map<String, Spot> SPOTS = new HashMap<>();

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

    /** Serveur → client : fouille commencée ({@code ticks} > 0), annulée (0) ou finie (-1). */
    public record SearchPayload(int ticks) implements CustomPacketPayload {
        public static final Type<SearchPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "loot_fouille"));
        public static final StreamCodec<ByteBuf, SearchPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SearchPayload::ticks, SearchPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Loot.load(p.json());
            Loot.listener.run();
        }));
        registrar.playToClient(SearchPayload.TYPE, SearchPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> SearchState.set(p.ticks())));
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
        SEARCHES.clear();
        SPOTS.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new AllPayload(Loot.json()));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SEARCHES.remove(event.getEntity().getUUID());
    }

    private static String key(ServerLevel level, BlockPos pos) {
        return level.dimension().location() + "|" + pos.asLong();
    }

    /** Clic droit : sur les deux côtés on bloque l'action normale du bloc ; le serveur lance la fouille. */
    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        Loot.Category category = Loot.forBlock(event.getLevel().getBlockState(event.getPos()).getBlock());
        if (category == null) return;
        // En créatif, accroupi : on peut toujours poser des blocs contre la caisse.
        if (player.isCreative() && player.isShiftKeyDown()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(player instanceof ServerPlayer sp) || !(event.getLevel() instanceof ServerLevel level)) return;
        if (SEARCHES.containsKey(sp.getUUID())) return;
        BlockPos pos = event.getPos().immutable();
        Spot spot = SPOTS.get(key(level, pos));
        if (spot != null && level.getGameTime() < spot.until()) {
            open(sp, level, pos, category, spot);
            return;
        }
        int total = category.secs() * 20;
        SEARCHES.put(sp.getUUID(), new Search(level.dimension().location().toString(), pos, category.id(), sp.position(), total, new int[]{0}));
        PacketDistributor.sendToPlayer(sp, new SearchPayload(total));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (SEARCHES.isEmpty()) return;
        MinecraftServer server = event.getServer();
        Iterator<Map.Entry<UUID, Search>> it = SEARCHES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Search> e = it.next();
            Search s = e.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null) {
                it.remove();
                continue;
            }
            ServerLevel level = player.serverLevel();
            Loot.Category category = Loot.forBlock(level.getBlockState(s.pos()).getBlock());
            Vec3 now = player.position();
            double moved = Math.hypot(now.x - s.start().x, now.z - s.start().z);
            boolean cancel = !player.isAlive() || category == null || !category.id().equals(s.category())
                    || !level.dimension().location().toString().equals(s.dim())
                    || moved > 0.3 || Math.abs(now.y - s.start().y) > 0.5
                    || player.distanceToSqr(Vec3.atCenterOf(s.pos())) > 36;
            if (cancel) {
                it.remove();
                stop(player);
                PacketDistributor.sendToPlayer(player, new SearchPayload(0));
                player.displayClientMessage(Component.literal("Fouille annulée"), true);
                continue;
            }
            int t = ++s.ticks()[0];
            // Ralenti pendant la fouille (sans particules ni icône).
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 6, 3, false, false, false));
            if (t % 5 == 0) player.swing((t / 5) % 2 == 0 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND, true);
            if (t % 7 == 1) {
                SoundEvent sound = RUMMAGE[(t / 7) % RUMMAGE.length];
                level.playSound(null, s.pos(), sound, SoundSource.PLAYERS, 0.6F, 0.8F + level.random.nextFloat() * 0.4F);
            }
            if (t >= s.total()) {
                it.remove();
                stop(player);
                PacketDistributor.sendToPlayer(player, new SearchPayload(-1));
                Spot spot = new Spot(Loot.roll(category, level.random), level.random.nextLong(),
                        level.getGameTime() + Math.max(1L, category.respawn() * 1200L));
                SPOTS.put(key(level, s.pos()), spot);
                open(player, level, s.pos(), category, spot);
            }
        }
    }

    private static void stop(ServerPlayer player) {
        player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
    }

    private static void open(ServerPlayer player, ServerLevel level, BlockPos pos, Loot.Category category, Spot spot) {
        level.playSound(null, pos, SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 0.5F, 1.1F);
        Component title = level.getBlockState(pos).getBlock().getName();
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new LootMenu(id, inv, spot.box(), spot.seed()), title), buf -> {
            buf.writeVarInt(spot.box().getContainerSize());
            buf.writeLong(spot.seed());
        });
    }
}

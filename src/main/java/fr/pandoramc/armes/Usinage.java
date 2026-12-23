package fr.pandoramc.armes;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Qui travaille sur quelle machine à composants. Tout est décidé par le serveur : il vérifie la place du joueur et ses
 * ingrédients au début, compte le temps, puis revérifie, prend les ingrédients et donne la pièce. Arrêté avant la fin (écran
 * fermé, joueur poussé, machine cassée) : rien n'est pris. Tous ceux qui voient le joueur reçoivent l'animation.
 */
public final class Usinage {
    /** Phases : rien (fini ou arrêté), la machine tourne, le joueur regarde la pièce finie. */
    public static final int FIN = 0, TRAVAIL = 1, FINAL = 2;
    /** Durée de la phase FINAL, en ticks. */
    public static final int FINAL_TICKS = 44;

    private record Seance(ServerLevel level, BlockPos pos, String item, int phase, int debut, int duree) {
    }

    private static final Map<UUID, Seance> SEANCES = new HashMap<>();
    /** Côté client, branchés par l'affichage. */
    public static Consumer<VuePayload> receiver = p -> {};
    public static Consumer<ResultPayload> onResult = p -> {};

    private Usinage() {
    }

    /** Quelqu'un travaille-t-il en ce moment sur cette machine ? */
    static boolean active(ServerLevel level, BlockPos pos) {
        for (Seance s : SEANCES.values()) if (s.phase() == TRAVAIL && s.level() == level && s.pos().equals(pos)) return true;
        return false;
    }

    /** Un autre joueur est-il déjà sur cette machine ? */
    static boolean occupe(ServerPlayer player, BlockPos pos) {
        for (Map.Entry<UUID, Seance> e : SEANCES.entrySet())
            if (!e.getKey().equals(player.getUUID()) && e.getValue().level() == player.level() && e.getValue().pos().equals(pos)) return true;
        return false;
    }

    private static void refuse(ServerPlayer player, String text) {
        PacketDistributor.sendToPlayer(player, new ResultPayload(false, text));
    }

    private static void start(ServerPlayer player, BlockPos pos, String item) {
        if (SEANCES.containsKey(player.getUUID()) || !player.isAlive() || player.isSpectator()) return;
        ServerLevel level = player.serverLevel();
        // d'abord la distance : on ne lit jamais un bloc loin du joueur
        BlockState state = player.distanceToSqr(pos.getCenter()) > 12 ? null : level.getBlockState(pos);
        Composants.Recette r = Composants.recette(item);
        if (state == null || !(state.getBlock() instanceof ComposantsBlock) || !ArmurierBlock.devant(state, pos, player)) refuse(player, "Mets-toi devant la machine, tout près.");
        else if (r == null || Composants.stack(r.item(), 1).isEmpty()) refuse(player, "Cette pièce ne se fabrique plus.");
        else if (occupe(player, pos)) refuse(player, "Quelqu'un travaille déjà sur cette machine.");
        else if (Composants.manque(player, r) > 0) refuse(player, "Il te manque des ingrédients.");
        else {
            Montage.placer(player, state, ArmurierBlock.poste(state, pos, ComposantsBlock.PLACE));
            SEANCES.put(player.getUUID(), new Seance(level, pos, item, TRAVAIL, player.server.getTickCount(), r.temps() * 20));
            ComposantsBlock.tourner(level, pos, true);
            level.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.4F, 0.7F);
            send(player);
        }
    }

    /** Arrête tout : la machine et l'animation. */
    private static void stop(ServerPlayer player) {
        Seance s = SEANCES.remove(player.getUUID());
        if (s == null) return;
        if (s.phase() == TRAVAIL) ComposantsBlock.tourner(s.level(), s.pos(), false);
        send(player);
    }

    /** Temps écoulé : les ingrédients sont pris et la pièce donnée. */
    private static void finir(ServerPlayer player, Seance s) {
        Composants.Recette r = Composants.recette(s.item());
        ItemStack piece = r == null ? ItemStack.EMPTY : Composants.stack(r.item(), r.nombre());
        if (piece.isEmpty() || Composants.manque(player, r) > 0) {
            stop(player);
            refuse(player, piece.isEmpty() ? "Cette pièce ne se fabrique plus." : "Il te manque des ingrédients.");
            return;
        }
        Composants.prendre(player, r);
        String nom = (r.nombre() > 1 ? r.nombre() + " × " : "") + piece.getHoverName().getString();
        while (!piece.isEmpty()) player.getInventory().placeItemBackInInventory(piece.split(piece.getMaxStackSize()));
        SEANCES.put(player.getUUID(), new Seance(s.level(), s.pos(), s.item(), FINAL, player.server.getTickCount(), FINAL_TICKS));
        ComposantsBlock.tourner(s.level(), s.pos(), false);
        s.level().playSound(null, s.pos(), SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.4F, 0.6F);
        s.level().playSound(null, s.pos(), SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 0.8F, 1.1F);
        send(player);
        PacketDistributor.sendToPlayer(player, new ResultPayload(true, nom));
    }

    private static VuePayload vue(ServerPlayer player) {
        Seance s = SEANCES.get(player.getUUID());
        return s == null ? new VuePayload(player.getId(), BlockPos.ZERO, "", FIN, 0, 0)
                : new VuePayload(player.getId(), s.pos(), s.item(), s.phase(), player.server.getTickCount() - s.debut(), s.duree());
    }

    private static void send(ServerPlayer player) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, vue(player));
    }

    // ---- événements ----

    /** Un joueur en voit un autre : il reçoit ce qu'il est en train de faire. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer
                && SEANCES.containsKey(target.getUUID())) PacketDistributor.sendToPlayer(viewer, vue(target));
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Seance s = SEANCES.get(player.getUUID());
        if (s == null) return;
        boolean la = player.isAlive() && player.level() == s.level() && player.distanceToSqr(s.pos().getCenter()) < 12
                && s.level().getBlockState(s.pos()).getBlock() instanceof ComposantsBlock;
        if (!la) {
            stop(player);
            if (s.phase() == TRAVAIL) refuse(player, "Travail interrompu : tu gardes tes ingrédients.");
        } else if (player.server.getTickCount() - s.debut() >= s.duree()) {
            if (s.phase() == TRAVAIL) finir(player, s);
            else stop(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) stop(player);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SEANCES.clear();
    }

    // ---- réseau ----

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String nom) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, nom));
    }

    /** Serveur → clients : ce que fait ce joueur à la machine, depuis {@code ecoule} ticks sur {@code duree}. */
    public record VuePayload(int entity, BlockPos pos, String item, int phase, int ecoule, int duree) implements CustomPacketPayload {
        public static final Type<VuePayload> TYPE = Usinage.type("usinage_vue");
        public static final StreamCodec<FriendlyByteBuf, VuePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, VuePayload::entity, BlockPos.STREAM_CODEC, VuePayload::pos,
                ByteBufCodecs.stringUtf8(120), VuePayload::item, ByteBufCodecs.VAR_INT, VuePayload::phase,
                ByteBufCodecs.VAR_INT, VuePayload::ecoule, ByteBufCodecs.VAR_INT, VuePayload::duree, VuePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : commence cette pièce ; {@code item} vide = arrête. */
    public record ActionPayload(BlockPos pos, String item) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = Usinage.type("usinage_action");
        public static final StreamCodec<FriendlyByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ActionPayload::pos, ByteBufCodecs.stringUtf8(120), ActionPayload::item, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : pièce obtenue ({@code text} = son nom), ou refus et sa raison. */
    public record ResultPayload(boolean ok, String text) implements CustomPacketPayload {
        public static final Type<ResultPayload> TYPE = Usinage.type("usinage_resultat");
        public static final StreamCodec<FriendlyByteBuf, ResultPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, ResultPayload::ok, ByteBufCodecs.stringUtf8(256), ResultPayload::text, ResultPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void registerPayloads(PayloadRegistrar r) {
        r.playToClient(VuePayload.TYPE, VuePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> receiver.accept(p)));
        r.playToClient(ResultPayload.TYPE, ResultPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> onResult.accept(p)));
        r.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (p.item().isEmpty()) stop(player);
            else start(player, p.pos().immutable(), p.item());
        }));
    }
}

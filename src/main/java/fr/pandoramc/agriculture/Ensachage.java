package fr.pandoramc.agriculture;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Mettre des graines en sachet sur la table de semis, avec le mini-jeu du sachet du labo. Le serveur retient qui a commencé et où ;
 * rien n'est pris avant la fin du geste, et les autres joueurs voient les mains travailler pendant ce temps.
 */
public final class Ensachage {
    /** Remplir puis fermer un sachet prend au moins ce temps, en ticks. */
    private static final int MINIMUM = 30;
    private static final double PORTEE = 6;

    private record Essai(ServerLevel level, BlockPos pos, Plante plante, long debut) {}

    private static final Map<UUID, Essai> ESSAIS = new HashMap<>();
    /** Côté client : ouvre le mini-jeu (branché par AgricultureClient). */
    public static Consumer<Ouvre> ouvreur = o -> {};

    private Ensachage() {}

    static boolean table(Level level, BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).equals(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "table_de_semis"));
    }

    /** Un sachet vide dans l'inventaire ; vide s'il n'y en a pas. */
    static ItemStack sachet(ServerPlayer p) {
        return p.getInventory().items.stream().filter(s -> ArrosoirItem.est(s, "sachet_vide")).findFirst().orElse(ItemStack.EMPTY);
    }

    static boolean sachetDemande(ServerPlayer p) {
        return AgriReglages.oui("sachet") && !p.hasInfiniteMaterials();
    }

    static void ouvrir(ServerPlayer p, BlockPos pos, Plante plante) {
        ESSAIS.put(p.getUUID(), new Essai(p.serverLevel(), pos.immutable(), plante, p.level().getGameTime()));
        Gestes.montrer(p, Gestes.Type.TABLE, true);
        PacketDistributor.sendToPlayer(p, new Ouvre(pos, plante.ordinal()));
    }

    /** {@code note} : 3 parfait, 2 bords touchés, 1 mal fermé, 0 déchiré, -1 abandonné. */
    private static void fin(ServerPlayer p, int note) {
        Essai e = ESSAIS.remove(p.getUUID());
        if (e == null) return;
        Gestes.montrer(p, Gestes.Type.TABLE, false);
        ItemStack legume = p.getMainHandItem();
        if (note < 0 || !p.isAlive() || p.serverLevel() != e.level || p.getEyePosition().distanceTo(Vec3.atCenterOf(e.pos)) > PORTEE
                || !e.level.isLoaded(e.pos) || !table(e.level, e.pos) || Plante.deRecolte(legume) != e.plante) return;
        if (e.level.getGameTime() - e.debut < MINIMUM) note = Math.min(note, 1);
        if (sachetDemande(p)) {
            ItemStack vide = sachet(p);
            if (vide.isEmpty()) return;
            vide.shrink(1);
        }
        if (note == 0) {
            e.level.playSound(null, e.pos, SoundEvents.SHEEP_SHEAR, SoundSource.BLOCKS, 0.8F, 0.6F);
            p.displayClientMessage(Component.literal("Le sachet s’est déchiré. Tu gardes le légume."), true);
            return;
        }
        int n = AgriReglages.g("graines") + (note >= 3 ? AgriReglages.g("sachet_bonus") : note == 1 ? -1 : 0);
        Agriculture.semence(p, e.pos, legume, e.plante, Math.max(1, n), note >= 3 ? ", sachet parfait" : note == 1 ? ", sachet mal fermé" : "");
    }

    /** Serveur → client : à toi de remplir le sachet. */
    public record Ouvre(BlockPos pos, int plante) implements CustomPacketPayload {
        public static final Type<Ouvre> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_sachet"));
        public static final StreamCodec<ByteBuf, Ouvre> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Ouvre::pos, ByteBufCodecs.VAR_INT, Ouvre::plante, Ouvre::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le sachet est fermé, déchiré (0) ou abandonné (-1). */
    public record Fin(int note) implements CustomPacketPayload {
        public static final Type<Fin> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_sachet_fin"));
        public static final StreamCodec<ByteBuf, Fin> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Fin::note, Fin::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Ouvre.TYPE, Ouvre.STREAM_CODEC, (o, ctx) -> ctx.enqueueWork(() -> ouvreur.accept(o)))
                .playToServer(Fin.TYPE, Fin.STREAM_CODEC, (f, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer p) fin(p, Math.clamp(f.note(), -1, 3));
                }));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ESSAIS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ESSAIS.clear();
    }
}

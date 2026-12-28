package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Adoption : la partie commune à tous les animaux apprivoisables ({@link Adoptable}) : réglages du menu Mob,
 * fiche de l'animal et ordres donnés depuis cette fiche. Le serveur vérifie toujours qui a le droit de quoi.
 */
public final class Adoption {
    /** Début des clés de ses réglages dans le système Mob. */
    public static final String CLE = "adopt_";
    /** On ne donne d'ordre à son animal que s'il est à portée de voix. */
    private static final double PORTEE = 24;

    /** Côté client : reçoit la fiche d'un animal (branché par le client). */
    public static Consumer<FichePayload> surFiche = p -> {};

    private Adoption() {}

    /**
     * Les réglages d'un animal adoptable, à ajouter aux siens dans {@link Mobs#DEFS} ; durées en minutes de jeu réelles.
     *
     * @param faim       temps pour avoir le ventre vide
     * @param gestation  gestation ou couvée
     * @param petits     petits au maximum par portée
     * @param croissance temps pour devenir adulte
     * @param repos      temps entre deux portées
     */
    public static List<Mobs.Stat> reglages(Espece espece, int faim, int gestation, int petits, int croissance, int repos) {
        List<Mobs.Stat> list = new ArrayList<>();
        if (!espece.elevage()) {
            list.add(new Mobs.Stat(CLE + "actif", "Adoptable", "", 0, 1, 1, 1));
            list.add(new Mobs.Stat(CLE + "effort", "Effort pour l'adopter", "%", 25, 400, 100, 1));
        }
        list.addAll(List.of(
                new Mobs.Stat(CLE + "faim", "Ventre vide en", "min", 5, 2880, faim, 1),
                new Mobs.Stat(CLE + "gestation", espece.accouplement().couvee() ? "Durée de la couvée" : "Durée de gestation", "min", 1, 2880, gestation, 1),
                new Mobs.Stat(CLE + "petits", "Petits au maximum", "", 1, 12, petits, 1),
                new Mobs.Stat(CLE + "croissance", "Adulte en", "min", 1, 2880, croissance, 1),
                new Mobs.Stat(CLE + "repos", "Entre deux portées", "min", 0, 2880, repos, 1)));
        if (espece.garde()) list.add(new Mobs.Stat(CLE + "defense", "Défend son maître", "", 0, 1, 1, 1));
        return List.copyOf(list);
    }

    // ---- joueurs immobiles ----

    /** Tick où chaque joueur a bougé pour la dernière fois. */
    private static final java.util.Map<java.util.UUID, Long> BOUGE = new java.util.HashMap<>();

    /** Le joueur n'a pas changé de place depuis une demi-seconde. */
    static boolean immobile(ServerPlayer player) {
        return player.level().getGameTime() - BOUGE.getOrDefault(player.getUUID(), 0L) > 10;
    }

    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        double dx = p.getX() - p.xOld, dz = p.getZ() - p.zOld;
        if (dx * dx + dz * dz > 1.0E-5 || p.swingTime > 0) BOUGE.put(p.getUUID(), p.level().getGameTime());
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        BOUGE.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        BOUGE.clear();
    }

    // ---- réseau ----

    /** Serveur → client : la fiche d'un animal ; {@code ouvrir} = affiche l'écran, sinon met à jour celui déjà ouvert. */
    public record FichePayload(int entity, boolean ouvrir, CompoundTag fiche) implements CustomPacketPayload {
        public static final Type<FichePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "animal_fiche"));
        public static final StreamCodec<ByteBuf, FichePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, FichePayload::entity, ByteBufCodecs.BOOL, FichePayload::ouvrir,
                ByteBufCodecs.TRUSTED_COMPOUND_TAG, FichePayload::fiche, FichePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client → serveur, depuis la fiche. {@code action} : « voir » (la fiche à jour), « ordre » (arg = nom de l'ordre),
     * « nom » (arg = le nouveau nom), « relacher », « confier » (au joueur le plus proche).
     */
    public record ActionPayload(int entity, String action, String arg) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "animal_action"));
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ActionPayload::entity, ByteBufCodecs.stringUtf8(16), ActionPayload::action,
                ByteBufCodecs.stringUtf8(64), ActionPayload::arg, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(FichePayload.TYPE, FichePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> surFiche.accept(p)));
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, Adoption::handle);
        NeoForge.EVENT_BUS.register(Adoption.class);
    }

    static void envoyer(ServerPlayer player, Adoptable animal, boolean ouvrir) {
        PacketDistributor.sendToPlayer(player, new FichePayload(animal.getId(), ouvrir, animal.fiche(player)));
    }

    private static void handle(ActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!(player.level().getEntity(payload.entity()) instanceof Adoptable animal) || !animal.isAlive()) return;
            if (animal.distanceToSqr(player) > PORTEE * PORTEE) return;
            if (!payload.action().equals("voir")) {
                boolean maitre = player.getUUID().equals(animal.getOwnerUUID());
                // Un animal d'élevage n'a pas de maître : tout le monde peut le nommer, comme avec une étiquette.
                if (animal.elevage() ? !payload.action().equals("nom") : animal.getOwnerUUID() == null || !maitre && !ItemEditsNetwork.canEdit(player)) {
                    player.displayClientMessage(Component.literal("Cet animal ne t'appartient pas."), true);
                    return;
                }
                switch (payload.action()) {
                    case "ordre" -> animal.ordonner(payload.arg());
                    case "nom" -> animal.nommer(payload.arg());
                    case "relacher" -> animal.relacher();
                    case "confier" -> animal.confier();
                    default -> {
                        return;
                    }
                }
            }
            envoyer(player, animal, false);
        });
    }
}

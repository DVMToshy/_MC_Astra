package fr.pandoramc.labo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Hallucinations en cours d'un joueur. Le serveur garde les effets et le temps qui reste, et prévient les joueurs autour :
 * le consommateur voit les hallucinations, les autres ne voient que ses yeux qui brillent et sa démarche.
 */
public final class Trip {
    /** Le temps s'ajoute quand on en reprend, jusqu'à cette limite (30 min). */
    private static final int MAX = 30 * 1200;

    public record Etat(List<String> effets, int reste) {
        static final Codec<Etat> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.listOf().fieldOf("effets").forGetter(Etat::effets), Codec.INT.fieldOf("reste").forGetter(Etat::reste)).apply(i, Etat::new));
        public static final Etat RIEN = new Etat(List.of(), 0);
    }

    /** Pas gardé à la mort : mourir arrête tout. */
    static final Supplier<AttachmentType<Etat>> ETAT = Labo.ATTACHMENTS.register("labo_trip",
            () -> AttachmentType.builder(() -> Etat.RIEN).serialize(Etat.CODEC).build());

    /** Client : hallucination de chaque joueur visible (numéro d'entité → effets, début et fin en millisecondes). */
    public record Vu(List<Effet> effets, long debut, long fin) {}

    public static final Map<Integer, Vu> VUS = new ConcurrentHashMap<>();

    private Trip() {}

    /** Charge la classe, pour que l'état soit enregistré à temps. */
    static void init() {}

    /** Serveur → clients : effets d'un joueur et temps qui reste (0 = fini). */
    public record Montre(int joueur, List<String> effets, int reste) implements CustomPacketPayload {
        public static final Type<Montre> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "labo_trip"));
        public static final StreamCodec<ByteBuf, Montre> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Montre::joueur,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(16)), Montre::effets, ByteBufCodecs.VAR_INT, Montre::reste, Montre::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void payloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Montre.TYPE, Montre.STREAM_CODEC, (p, c) -> c.enqueueWork(() -> {
            long now = net.minecraft.Util.getMillis();
            Vu old = VUS.get(p.joueur());
            if (p.reste() <= 0) {
                // Fin en douceur : les hallucinations s'effacent en trois secondes.
                if (old != null) VUS.put(p.joueur(), new Vu(old.effets(), old.debut(), Math.min(old.fin(), now + 3000)));
            } else {
                VUS.put(p.joueur(), new Vu(Effet.liste(p.effets()), old == null || old.fin() < now ? now : old.debut(), now + p.reste() * 50L));
            }
        }));
    }

    static void commencer(ServerPlayer p, List<String> effets, int ticks) {
        Etat old = p.getData(ETAT);
        List<String> tous = new ArrayList<>(old.reste() > 0 ? old.effets() : List.of());
        for (Effet e : Effet.liste(effets)) {
            tous.remove(e.id());
            tous.add(e.id());
        }
        while (tous.size() > 3) tous.removeFirst();   // trois effets à la fois au plus
        p.setData(ETAT, new Etat(List.copyOf(tous), Math.min(MAX, Math.max(old.reste(), 0) / 2 + ticks)));
        envoyer(p);
        p.displayClientMessage(Component.literal("Tes yeux s'ouvrent autrement… " + Effet.noms(effets)).withColor(Effet.couleur(effets)), true);
    }

    private static void envoyer(ServerPlayer p) {
        Etat e = p.getData(ETAT);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Montre(p.getId(), e.effets(), e.reste()));
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 20 != 7) return;
        Etat e = p.getData(ETAT);
        if (e.reste() <= 0) return;
        Etat suite = new Etat(e.effets(), e.reste() - 20);
        if (suite.reste() <= 0) {
            p.setData(ETAT, Etat.RIEN);
            envoyer(p);
            p.displayClientMessage(Component.literal("Tout redevient normal."), true);
            return;
        }
        p.setData(ETAT, suite);
        if (e.effets().contains(Effet.FLOTTEMENT.id())) {
            // Saute plus haut et retombe doucement : seul effet qui change vraiment quelque chose dans le monde.
            p.addEffect(new MobEffectInstance(MobEffects.JUMP, 50, 1, false, false, false));
            p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 50, 0, false, false, false));
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.getData(ETAT).reste() > 0) envoyer(p);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) envoyer(p);
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.getData(ETAT).reste() > 0) envoyer(p);
    }

    /** Un joueur arrive en vue : on lui montre l'état de l'autre. */
    @SubscribeEvent
    public static void onSuivi(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer moi && event.getTarget() instanceof ServerPlayer autre && autre.getData(ETAT).reste() > 0) {
            Etat e = autre.getData(ETAT);
            PacketDistributor.sendToPlayer(moi, new Montre(autre.getId(), e.effets(), e.reste()));
        }
    }
}

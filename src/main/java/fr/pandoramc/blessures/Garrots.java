package fr.pandoramc.blessures;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEdits;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Garrots posés sur les bras et les jambes. Laissé trop longtemps, un garrot fait noircir le membre ; le noir continue de
 * gagner même une fois le garrot retiré, jusqu'à l'injection de sérum. Un membre tout noir empoisonne le joueur.
 * Le temps ne compte que quand le joueur est connecté.
 */
public final class Garrots {
    private static final int PERIODE = 20;
    /** Après l'injection, un membre tout noir reprend sa couleur en 20 secondes. */
    private static final int GUERISON = 20 * 20;
    private static final String GARROT = "garrot";

    /**
     * Un membre, vu par tout le monde.
     *
     * @param serre un garrot y est posé
     * @param noir  de 0 (sain) à 100 (tout noir)
     */
    public record Membre(int partie, boolean serre, int noir) {}

    /** Ce que garde le serveur : ticks depuis la pose du garrot (0 = aucun), ticks de noir, et si le sérum agit. */
    private record Etat(int partie, int serre, int noir, boolean gueri) {
        static final Codec<Etat> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("partie").forGetter(Etat::partie), Codec.INT.fieldOf("serre").forGetter(Etat::serre),
                Codec.INT.fieldOf("noir").forGetter(Etat::noir), Codec.BOOL.optionalFieldOf("gueri", false).forGetter(Etat::gueri))
                .apply(i, Etat::new));

        Membre membre() {
            // Par pas de 4 : l'image du joueur n'est pas refaite à chaque seconde.
            return new Membre(partie, serre > 0, noir == 0 ? 0 : Mth.clamp(Math.round(noir * 25F / limite()) * 4, 4, 100));
        }
    }

    /** Gardé avec le joueur, mais pas après la mort. */
    private static final Supplier<AttachmentType<List<Etat>>> DATA = Blessures.ATTACHMENTS.register("garrots",
            () -> AttachmentType.<List<Etat>>builder(() -> List.of()).serialize(Etat.CODEC.listOf()).build());

    /** Côté client : membres des joueurs, reçus du serveur. */
    public static final Map<UUID, List<Membre>> CLIENT = new ConcurrentHashMap<>();

    private Garrots() {}

    /** Force le chargement de la classe avant l'enregistrement des données de joueur. */
    static void init() {}

    /** Ticks de noir avant l'empoisonnement. */
    private static int limite() {
        return Soins.get().garrot().noir() * 1200;
    }

    /** Membres serrés ou noircis, des deux côtés (client et serveur). */
    public static List<Membre> membres(Player player) {
        if (player.level().isClientSide) return CLIENT.getOrDefault(player.getUUID(), List.of());
        return player.getData(DATA).stream().map(Etat::membre).toList();
    }

    static boolean serre(Player player, int partie) {
        return membres(player).stream().anyMatch(m -> m.partie() == partie && m.serre());
    }

    private static void changer(ServerPlayer player, List<Etat> etats) {
        List<Membre> avant = membres(player);
        player.setData(DATA, etats.stream().filter(e -> e.serre > 0 || e.noir > 0).toList());
        if (!avant.equals(membres(player))) PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, payload(player));
    }

    private static Etat etat(Player player, int partie) {
        return player.getData(DATA).stream().filter(e -> e.partie == partie).findFirst().orElse(new Etat(partie, 0, 0, false));
    }

    private static void mettre(ServerPlayer player, Etat etat) {
        List<Etat> etats = new ArrayList<>(player.getData(DATA));
        etats.removeIf(e -> e.partie == etat.partie);
        etats.add(etat);
        changer(player, etats);
    }

    static void poser(ServerPlayer player, int partie) {
        Etat e = etat(player, partie);
        mettre(player, new Etat(partie, Math.max(1, e.serre), e.noir, e.gueri));
    }

    /** Sérum : le membre reprend sa couleur ; un garrot encore serré repart de zéro. */
    static void injecter(ServerPlayer player, int partie) {
        Etat e = etat(player, partie);
        mettre(player, new Etat(partie, Math.min(1, e.serre), e.noir, true));
    }

    static void effacer(ServerPlayer player) {
        changer(player, List.of());
    }

    /** Menu Médical : garrot posé à l'instant (0), ou bras qui commence à noircir (1), à moitié noir (2), tout noir (3). */
    static void essayer(ServerPlayer player, int etape) {
        int attente = Soins.get().garrot().attente() * 1200;
        mettre(player, new Etat(Impact.BRAS_GAUCHE, etape == 0 ? 1 : attente + 1, etape == 0 ? 0 : etape == 1 ? 1 : etape == 2 ? limite() / 2 : limite(), false));
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % PERIODE != 0) return;
        List<Etat> avant = player.getData(DATA);
        if (avant.isEmpty() || !player.isAlive() || fr.pandoramc.coma.Coma.actif(player)) return;
        Soins.Garrot r = Soins.get().garrot();
        int limite = limite(), toutNoirs = 0;
        List<Etat> apres = new ArrayList<>();
        for (Etat e : avant) {
            int serre = e.serre == 0 ? 0 : e.serre + PERIODE, noir = e.noir;
            boolean gueri = e.gueri;
            if (!r.actif()) {
                noir = 0;
            } else if (gueri) {
                noir = Math.max(0, Math.min(noir, limite) - Math.max(1, limite / (GUERISON / PERIODE)));
                if (noir == 0) gueri = false;
            } else if (noir > 0 || serre >= r.attente() * 1200) {
                noir = Math.min(limite, noir + PERIODE);
                if (noir == limite) toutNoirs++;
            }
            apres.add(new Etat(e.partie, serre, noir, gueri));
        }
        changer(player, apres);
        if (toutNoirs > 0) empoisonner(player, r);
    }

    /** Un membre tout noir : une perte de vie régulière, qui ne tue que si c'est réglé ainsi. */
    private static void empoisonner(ServerPlayer player, Soins.Garrot r) {
        if (r.poison() == 0 || player.isCreative() || player.isSpectator()) return;
        int t = player.tickCount, pv = (int) ((long) r.poison() * t / 1200 - (long) r.poison() * (t - PERIODE) / 1200);
        if (pv <= 0) return;
        if (player.getHealth() - pv >= 1) {
            player.setHealth(player.getHealth() - pv);
        } else if (r.mortel()) {
            player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
            return;
        } else if (player.getHealth() > 1) {
            player.setHealth(1);
        } else {
            return;
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 0.5F, 0.8F);
    }

    /** Empoisonné, le corps ne récupère plus tout seul (sinon un joueur bien nourri ne sentirait rien) ; les soins marchent toujours. */
    @SubscribeEvent
    public static void onHeal(LivingHealEvent event) {
        if (event.getAmount() > 1 || !(event.getEntity() instanceof ServerPlayer player)) return;
        Soins.Garrot r = Soins.get().garrot();
        if (r.actif() && r.poison() > 0 && player.getData(DATA).stream().anyMatch(e -> !e.gueri && e.noir >= limite())) event.setCanceled(true);
    }

    // --- Sérum : quel membre ? --------------------------------------------------------------------

    /** Le membre noirci à piquer : le plus noir sur soi, celui qu'on regarde sur un autre ; -1 s'il n'y en a pas. */
    static int aPiquer(Player soignant, Player cible) {
        Membre m = choisir(soignant, cible, membres(cible).stream().filter(e -> e.noir() > 0).toList());
        return m == null ? -1 : m.partie();
    }

    @Nullable
    private static Membre choisir(Player soignant, Player cible, List<Membre> membres) {
        if (membres.size() < 2) return membres.isEmpty() ? null : membres.get(0);
        Vec3 oeil = soignant.getEyePosition().subtract(cible.position()), regard = soignant.getLookAngle();
        Impact.Pose pose = Blessures.pose(cible, cible.yBodyRot);
        Membre mieux = null;
        double best = -2;
        for (Membre m : membres) {
            Vector3f p = Impact.placer(pose, m.partie()).transformPosition(Impact.local(milieu(m.partie())));
            double c = soignant == cible ? m.noir() : new Vec3(p.x, p.y, p.z).subtract(oeil).normalize().dot(regard);
            if (c > best) {
                best = c;
                mieux = m;
            }
        }
        return mieux;
    }

    static Impact.Point milieu(int partie) {
        return new Impact.Point(partie, Impact.DEVANT, 0.5F, 0.4F);
    }

    // --- Retirer un garrot : accroupi, clic droit à main vide -------------------------------------

    private static boolean geste(Player player) {
        return player.isSecondaryUseActive() && player.getMainHandItem().isEmpty() && !player.isSpectator();
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getTarget() instanceof Player cible) || !geste(event.getEntity())
                || !Soins.get().autrui() || membres(cible).stream().noneMatch(Membre::serre)) return;
        if (event.getEntity() instanceof ServerPlayer s && cible instanceof ServerPlayer c) retirer(s, c);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** Sur soi, dans le vide : seul l'écran du joueur voit ce clic. */
    @SubscribeEvent
    public static void onEmpty(PlayerInteractEvent.RightClickEmpty event) {
        if (event.getHand() == InteractionHand.MAIN_HAND && surSoi(event.getEntity())) PacketDistributor.sendToServer(RetirerPayload.INSTANCE);
    }

    @SubscribeEvent
    public static void onBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !surSoi(event.getEntity())) return;
        if (event.getEntity() instanceof ServerPlayer p) retirer(p, p);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static boolean surSoi(Player player) {
        return geste(player) && membres(player).stream().anyMatch(Membre::serre);
    }

    private static void retirer(ServerPlayer soignant, ServerPlayer cible) {
        Membre m = choisir(soignant, cible, membres(cible).stream().filter(Membre::serre).toList());
        if (m == null || !cible.isAlive() || Actes.occupe(soignant)) return;
        Etat e = etat(cible, m.partie());
        mettre(cible, new Etat(e.partie, 0, e.noir, e.gueri));
        if (Soins.get().garrot().saigne()) Blessures.reprendre(cible, m.partie());
        Item garrot = ItemEdits.item(GARROT);
        if (garrot != null && !soignant.getAbilities().instabuild) soignant.getInventory().placeItemBackInInventory(new ItemStack(garrot));
        soignant.swing(InteractionHand.MAIN_HAND, true);
        cible.level().playSound(null, cible.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1F, 0.8F);
    }

    // --- Réseau -----------------------------------------------------------------------------------

    private static Payload payload(Player player) {
        return new Payload(player.getUUID(), membres(player));
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer) {
            PacketDistributor.sendToPlayer(viewer, payload(target));
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, payload(player));
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, payload(player));
    }

    static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (p.membres().isEmpty()) CLIENT.remove(p.joueur());
            else CLIENT.put(p.joueur(), p.membres());
        })).playToServer(RetirerPayload.TYPE, StreamCodec.unit(RetirerPayload.INSTANCE), (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player && surSoi(player)) retirer(player, player);
        }));
    }

    public record Payload(UUID joueur, List<Membre> membres) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "garrots"));
        private static final StreamCodec<ByteBuf, Membre> MEMBRE = StreamCodec.of((buf, m) -> {
            buf.writeByte(m.partie() | (m.serre() ? 8 : 0));
            buf.writeByte(m.noir());
        }, buf -> {
            int a = buf.readUnsignedByte();
            return new Membre(a & 7, (a & 8) != 0, buf.readUnsignedByte());
        });
        public static final StreamCodec<ByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Payload::joueur, MEMBRE.apply(ByteBufCodecs.list(6)), Payload::membres, Payload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le joueur retire son propre garrot. */
    public record RetirerPayload() implements CustomPacketPayload {
        public static final RetirerPayload INSTANCE = new RetirerPayload();
        public static final Type<RetirerPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "garrot_retirer"));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}

package fr.pandoramc.mob;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Marque que chaque mob laisse sur le skin du joueur qu'il frappe (bleu, coupure, morsure ou rien), réglée dans
 * Systèmes › Médical. Un mob qui tient une lame laisse toujours une coupure.
 */
public final class Marques {
    /** En plus des types de {@link Blessure} : ce mob ne marque pas. */
    public static final int AUCUNE = 4;
    /** Ordre des choix dans le menu. */
    public static final int[] CHOIX = {Blessure.BLEU, Blessure.COUPURE, Blessure.MORSURE, AUCUNE};

    /** Une ligne du menu : clé (« minecraft:wolf »), nom (null = celui du jeu) et marque de base. */
    public record Ligne(String cle, String nom, int base) {
        public Component titre() {
            return nom != null ? Component.literal(nom)
                    : BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(cle)).getDescription();
        }
    }

    private static final String GRIFFE = "#griffe";

    public static final List<Ligne> LIGNES = java.util.stream.Stream.concat(java.util.stream.Stream.of(Gibier.marques(), Elevage.marques()).flatMap(List::stream), java.util.stream.Stream.of(
            mod(Fossoyeur.ID, "Fossoyeur : morsure", Blessure.MORSURE),
            mod(Fossoyeur.ID + GRIFFE, "Fossoyeur : griffe", Blessure.COUPURE),
            mod(Veilleur.ID, "Veilleur : griffe", Blessure.COUPURE),
            mod(Rat.ID, "Rat", Blessure.MORSURE),
            mod(Mulot.ID, "Mulot", Blessure.MORSURE),
            mod(RatonLaveur.ID, "Raton laveur", Blessure.MORSURE),
            mod(Chenille.ID, "Chenille", Blessure.MORSURE),
            mod(Loup.ID, "Loup", Blessure.MORSURE),
            mod(Loup.MUTANT, "Loup mutant", Blessure.MORSURE),
            mod(Ours.ID, "Ours : morsure", Blessure.MORSURE),
            mod(Ours.ID + GRIFFE, "Ours : griffe", Blessure.COUPURE),
            mod(Ours.MUTANT, "Ours mutant : morsure", Blessure.MORSURE),
            mod(Ours.MUTANT + GRIFFE, "Ours mutant : griffe", Blessure.COUPURE),
            mod(RatMutant.ID, "Rat mutant : morsure", Blessure.MORSURE),
            mod(RatMutant.ID + GRIFFE, "Rat mutant : griffe", Blessure.COUPURE),
            mod(Chien.ID, "Chien", Blessure.MORSURE), mod(Chat.ID, "Chat", Blessure.COUPURE),
            mod(ChienMutant.ID, "Chien mutant", Blessure.MORSURE), mod(ChatMutant.ID, "Chat mutant", Blessure.COUPURE),
            mc("zombie", Blessure.MORSURE), mc("husk", Blessure.MORSURE), mc("drowned", Blessure.MORSURE),
            mc("zombie_villager", Blessure.MORSURE), mc("zombified_piglin", Blessure.BLEU),
            mc("wolf", Blessure.MORSURE), mc("spider", Blessure.MORSURE), mc("cave_spider", Blessure.MORSURE),
            mc("silverfish", Blessure.MORSURE), mc("endermite", Blessure.MORSURE), mc("phantom", Blessure.MORSURE),
            mc("ravager", Blessure.MORSURE), mc("panda", Blessure.MORSURE), mc("polar_bear", Blessure.COUPURE),
            mc("hoglin", Blessure.COUPURE), mc("zoglin", Blessure.COUPURE), mc("bee", Blessure.COUPURE),
            mc("piglin", Blessure.BLEU), mc("piglin_brute", Blessure.BLEU), mc("wither_skeleton", Blessure.BLEU),
            mc("vindicator", Blessure.BLEU), mc("vex", Blessure.COUPURE), mc("enderman", Blessure.BLEU),
            mc("iron_golem", Blessure.BLEU), mc("slime", Blessure.BLEU), mc("magma_cube", Blessure.BLEU),
            mc("warden", Blessure.BLEU))).toList();

    /** Choix faits en jeu, différents ou non de la base (serveur : la sauvegarde ; client : sa copie). */
    private static volatile Map<String, Integer> choix = Map.of();

    private Marques() {}

    private static Ligne mod(String id, String nom, int base) {
        return new Ligne(PandoraMC.MODID + ":" + id, nom, base);
    }

    private static Ligne mc(String id, int base) {
        return new Ligne("minecraft:" + id, null, base);
    }

    public static int de(Ligne ligne) {
        return choix.getOrDefault(ligne.cle(), ligne.base());
    }

    /** Marque laissée par ce mob, pour l'attaque qu'il est en train de faire. */
    public static int de(LivingEntity mob) {
        Ligne ligne = ligne(mob);
        return ligne == null ? Blessure.BLEU : de(ligne);
    }

    /** Ligne du menu de ce mob, pour l'attaque qu'il est en train de faire ; null s'il n'y est pas. */
    public static Ligne ligne(LivingEntity mob) {
        String cle = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        if (mob instanceof Fossoyeur f && !f.mord() || mob instanceof Fauve v && v.griffe()) cle += GRIFFE;
        return ligne(cle);
    }

    private static Ligne ligne(String cle) {
        for (Ligne l : LIGNES) if (l.cle().equals(cle)) return l;
        return null;
    }

    private static boolean valide(int marque) {
        for (int c : CHOIX) if (c == marque) return true;
        return false;
    }

    // --- Texte gardé dans la sauvegarde et envoyé aux clients : « clé=valeur;… » ----------------------

    private static void lire(String texte) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (String morceau : texte.split(";")) {
            int egal = morceau.lastIndexOf('=');
            if (egal < 0) continue;
            try {
                int marque = Integer.parseInt(morceau.substring(egal + 1));
                String cle = morceau.substring(0, egal);
                if (valide(marque) && ligne(cle) != null) map.put(cle, marque);
            } catch (NumberFormatException ignored) {
                // morceau illisible : ce mob garde sa marque de base
            }
        }
        choix = Map.copyOf(map);
    }

    private static String texte() {
        return choix.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(";"));
    }

    // --- Réseau -----------------------------------------------------------------------------------

    /** Serveur → client : tous les choix. */
    public record EtatPayload(String texte) implements CustomPacketPayload {
        public static final Type<EtatPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_marques"));
        public static final StreamCodec<ByteBuf, EtatPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 14), EtatPayload::texte, EtatPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur change la marque d'un mob. */
    public record ChoixPayload(String cle, int marque) implements CustomPacketPayload {
        public static final Type<ChoixPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "mob_marque_choix"));
        public static final StreamCodec<ByteBuf, ChoixPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), ChoixPayload::cle, ByteBufCodecs.VAR_INT, ChoixPayload::marque, ChoixPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(EtatPayload.TYPE, EtatPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> lire(p.texte())));
        registrar.playToServer(ChoixPayload.TYPE, ChoixPayload.STREAM_CODEC, Marques::changer);
    }

    private static void changer(ChoixPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les monstres."), true);
                return;
            }
            if (ligne(payload.cle()) == null || !valide(payload.marque())) return;
            Map<String, Integer> map = new LinkedHashMap<>(choix);
            map.put(payload.cle(), payload.marque());
            choix = Map.copyOf(map);
            MobData.get(player.server).storeMarques(texte());
            PacketDistributor.sendToAllPlayers(new EtatPayload(texte()));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        lire(MobData.get(event.getServer()).marques());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        lire("");
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new EtatPayload(texte()));
    }
}

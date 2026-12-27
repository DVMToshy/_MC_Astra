package fr.pandoramc.depart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.rendu.RenduReglages.Param;
import fr.pandoramc.staff.Staff;
import fr.pandoramc.thirst.Thirst;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

/**
 * Où un nouveau joueur commence. Il choisit son départ en créant son personnage ; le staff pose les lieux de chaque départ
 * à la main (F6 › Systèmes › Spawn) et le serveur en tire un au sort. Les joueurs ne reçoivent jamais la liste des lieux.
 */
public final class Departs {
    public enum Depart {
        SUR("sur", "Zone de départ"), COMPLIQUE("complique", "Départ compliqué"), HARDCORE("hardcore", "Départ hardcore");

        public final String id;
        public final String nom;

        Depart(String id, String nom) {
            this.id = id;
            this.nom = nom;
        }

        public static @Nullable Depart de(String id) {
            for (Depart d : values()) if (d.id.equals(id)) return d;
            return null;
        }
    }

    /** Un endroit où l'on peut apparaître, avec la direction du regard. */
    public record Lieu(int id, Depart depart, String nom, String dim, double x, double y, double z, float yaw, float pitch) {
        Lieu nomme(String nom) {
            return new Lieu(id, depart, nom, dim, x, y, z, yaw, pitch);
        }
    }

    public static final int MAX_NOM = 28;
    private static final int MAX_LIEUX = 200;
    /** À peine arrivé, rien ne le blesse le temps que son écran charge les environs, en ticks. */
    private static final int REPIT = 200;

    /** Revenir à la zone de départ après une vraie mort, sans lit. */
    public static final String MORT = "mort";

    /** L'état dans lequel on arrive avec le départ hardcore. */
    public static final List<Param> HARDCORE = List.of(
            new Param("blessures", "Blessures", 3, 0, 8, 1, ""),
            new Param("gravite", "Gravité", 2, 1, 4, 1, "", "", "Légère", "Moyenne", "Forte", "Très grave"),
            new Param("jambe", "Jambe cassée", 0, 0, 1, 1, ""),
            new Param("vie", "Vie", 50, 5, 100, 5, " %"),
            new Param("faim", "Faim", 50, 0, 100, 5, " %"),
            new Param("soif", "Soif", 50, 0, 100, 5, " %"));

    private static final Map<String, Param> PARAMS = new LinkedHashMap<>();

    static {
        for (Depart d : Depart.values()) PARAMS.put(d.id, new Param(d.id, d.nom, 1, 0, 1, 1, ""));
        PARAMS.put(MORT, new Param(MORT, "Revenir à la zone de départ", 1, 0, 1, 1, ""));
        for (Param p : HARDCORE) PARAMS.put(p.id(), p);
    }

    /** Tous les réglages et tous les lieux. */
    public record Etat(Map<String, Integer> valeurs, List<Lieu> lieux) {
        public int valeur(String id) {
            return valeurs.get(id);
        }

        public List<Lieu> lieux(Depart depart) {
            return lieux.stream().filter(l -> l.depart == depart).toList();
        }
    }

    private static Etat serveur = lire("");
    /** Côté client : la copie d'un administrateur, pour son menu. */
    public static Etat client = serveur;

    /** Joueurs qui viennent d'arriver → tick du serveur où ils redeviennent vulnérables. */
    private static final Map<UUID, Integer> REPITS = new HashMap<>();

    private Departs() {}

    private static Map<String, Integer> base() {
        Map<String, Integer> m = new HashMap<>();
        PARAMS.forEach((k, p) -> m.put(k, p.base()));
        return m;
    }

    /** Les lieux de ce départ dont la dimension existe. */
    private static List<Lieu> lieux(MinecraftServer server, Depart depart) {
        return serveur.lieux(depart).stream().filter(l -> monde(server, l) != null).toList();
    }

    // --- Le choix du joueur -----------------------------------------------------------------------

    /** Sans lieu posé, la zone de départ est l'endroit où le monde fait apparaître tout le monde. */
    private static boolean ouvert(Depart d) {
        return serveur.valeur(d.id) > 0 && (d == Depart.SUR || !serveur.lieux(d).isEmpty());
    }

    private static List<Depart> ouverts() {
        return List.of(Depart.values()).stream().filter(Departs::ouvert).toList();
    }

    /** Ajoute à l'ouverture du créateur les départs à proposer. Un admin voit aussi ceux auxquels il manque un lieu. */
    public static void proposer(ServerPlayer player, CompoundTag data) {
        boolean admin = Staff.isOp(player);
        List<Depart> choix = List.of(Depart.values()).stream().filter(d -> ouvert(d) || admin && serveur.valeur(d.id) > 0).toList();
        if (choix.size() < 2) return; // rien à choisir
        data.putIntArray("departs", choix.stream().mapToInt(Depart::ordinal).toArray());
        data.putIntArray("departs_vides", choix.stream().filter(d -> !ouvert(d)).mapToInt(Depart::ordinal).toArray());
    }

    /** Le départ demandé s'il est ouvert, sinon le plus sûr de ceux qui le sont. */
    public static Depart valider(String demande) {
        Depart d = Depart.de(demande);
        if (d != null && ouvert(d)) return d;
        List<Depart> ouverts = ouverts();
        return ouverts.isEmpty() ? Depart.SUR : ouverts.get(0);
    }

    /** Envoie le joueur dans un lieu de ce départ, tiré au sort. */
    public static void partir(ServerPlayer player, Depart depart) {
        if (!player.isAlive()) return;
        List<Lieu> choix = lieux(player.server, depart);
        if (!choix.isEmpty()) aller(player, choix.get(player.getRandom().nextInt(choix.size())));
        if (depart == Depart.HARDCORE) {
            Blessures.depart(player, serveur.valeur("blessures"), serveur.valeur("gravite"), serveur.valeur("jambe") > 0);
            player.setHealth(Math.max(1, player.getMaxHealth() * serveur.valeur("vie") / 100F));
            int faim = Math.round(serveur.valeur("faim") / 5F);
            player.getFoodData().setFoodLevel(faim);
            player.getFoodData().setSaturation(Math.min(faim, player.getFoodData().getSaturationLevel()));
            Thirst.set(player, Math.round(serveur.valeur("soif") / 100F * Thirst.MAX));
        }
        REPITS.put(player.getUUID(), player.server.getTickCount() + REPIT);
    }

    private static @Nullable ServerLevel monde(MinecraftServer server, Lieu l) {
        ResourceLocation id = ResourceLocation.tryParse(l.dim);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    private static void aller(ServerPlayer player, Lieu l) {
        ServerLevel level = monde(player.server, l);
        if (level == null) return;
        player.stopRiding();
        player.teleportTo(level, l.x, l.y, l.z, l.yaw, l.pitch);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static boolean protege(UUID joueur, MinecraftServer server) {
        Integer fin = REPITS.get(joueur);
        if (fin == null) return false;
        if (server.getTickCount() < fin) return true;
        REPITS.remove(joueur);
        return false;
    }

    @SubscribeEvent
    public static void onDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && protege(player.getUUID(), player.server)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTarget(LivingChangeTargetEvent event) {
        if (event.getNewAboutToBeSetTarget() instanceof ServerPlayer player && protege(player.getUUID(), player.server)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        REPITS.remove(event.getEntity().getUUID());
    }

    /** Après une vraie mort (vide, /kill), sans lit : retour dans un lieu de la zone de départ. */
    @SubscribeEvent
    public static void onRespawn(PlayerRespawnPositionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.isFromEndFight() || serveur.valeur(MORT) == 0) return;
        boolean sansLit = event.getDimensionTransition().missingRespawnBlock();
        if (player.getRespawnPosition() != null && !sansLit) return;
        List<Lieu> choix = lieux(player.server, Depart.SUR);
        if (choix.isEmpty()) return;
        Lieu l = choix.get(player.getRandom().nextInt(choix.size()));
        event.setDimensionTransition(new DimensionTransition(monde(player.server, l), new Vec3(l.x, l.y, l.z), Vec3.ZERO, l.yaw, l.pitch,
                sansLit, DimensionTransition.DO_NOTHING));
    }

    // --- Sauvegarde -------------------------------------------------------------------------------

    private static String toJson(Etat etat) {
        JsonObject o = new JsonObject();
        JsonObject r = new JsonObject();
        etat.valeurs.forEach(r::addProperty);
        o.add("reglages", r);
        JsonArray a = new JsonArray();
        for (Lieu l : etat.lieux) {
            JsonObject j = new JsonObject();
            j.addProperty("id", l.id);
            j.addProperty("depart", l.depart.id);
            j.addProperty("nom", l.nom);
            j.addProperty("dim", l.dim);
            j.addProperty("x", l.x);
            j.addProperty("y", l.y);
            j.addProperty("z", l.z);
            j.addProperty("yaw", l.yaw);
            j.addProperty("pitch", l.pitch);
            a.add(j);
        }
        o.add("lieux", a);
        return o.toString();
    }

    private static Etat lire(String json) {
        Map<String, Integer> m = base();
        List<Lieu> liste = new ArrayList<>();
        try {
            JsonObject o = json.isBlank() ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject();
            if (o.has("reglages")) {
                JsonObject r = o.getAsJsonObject("reglages");
                PARAMS.forEach((k, p) -> {
                    if (r.has(k)) m.put(k, Math.clamp(r.get(k).getAsInt(), p.min(), p.max()));
                });
            }
            if (o.has("lieux")) for (JsonElement e : o.getAsJsonArray("lieux")) {
                JsonObject j = e.getAsJsonObject();
                Depart d = Depart.de(j.get("depart").getAsString());
                if (d != null) liste.add(new Lieu(j.get("id").getAsInt(), d, j.get("nom").getAsString(), j.get("dim").getAsString(), j.get("x").getAsDouble(),
                        j.get("y").getAsDouble(), j.get("z").getAsDouble(), j.get("yaw").getAsFloat(), j.get("pitch").getAsFloat()));
            }
        } catch (RuntimeException e) {
            PandoraMC.LOGGER.warn("PandoraMC : réglages du spawn illisibles", e);
        }
        return new Etat(m, List.copyOf(liste));
    }

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_departs");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            // Texte trop long pour une seule chaîne NBT au-delà de quelques centaines de lieux : gardé en octets.
            d.json = new String(tag.getByteArray("Json"), java.nio.charset.StandardCharsets.UTF_8);
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putByteArray("Json", json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return tag;
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        serveur = lire(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        serveur = lire("");
        REPITS.clear();
    }

    // --- Menu F6 ----------------------------------------------------------------------------------

    /** Serveur → administrateurs : tout. */
    public record Tout(String json) implements CustomPacketPayload {
        public static final Type<Tout> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "departs"));
        public static final StreamCodec<ByteBuf, Tout> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(1 << 17), Tout::json, Tout::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static final int OUVRIR = 0, AJOUTER = 1, SUPPRIMER = 2, RENOMMER = 3, DEPLACER = 4, ALLER = 5, REGLER = 6, ESSAYER = 7;

    /**
     * Administrateur → serveur : un seul geste à la fois, pour que deux admins ne s'effacent pas leur travail.
     *
     * @param cible  numéro du lieu, ou du départ ({@link #AJOUTER}, {@link #ESSAYER})
     * @param texte  nom du lieu ou du réglage ; @param valeur valeur du réglage
     */
    public record Action(int geste, int cible, int valeur, String texte) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "departs_action"));
        public static final StreamCodec<ByteBuf, Action> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Action::geste,
                ByteBufCodecs.VAR_INT, Action::cible, ByteBufCodecs.VAR_INT, Action::valeur, ByteBufCodecs.stringUtf8(64), Action::texte, Action::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(Tout.TYPE, Tout.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> client = lire(p.json)));
        r.playToServer(Action.TYPE, Action.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (ItemEditsNetwork.canEdit(player)) agir(player, p);
            else player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier le spawn."), true);
        }));
    }

    private static void agir(ServerPlayer player, Action p) {
        List<Lieu> liste = new ArrayList<>(serveur.lieux);
        Map<String, Integer> valeurs = new HashMap<>(serveur.valeurs);
        Lieu lieu = liste.stream().filter(l -> l.id == p.cible).findFirst().orElse(null);
        Depart depart = p.cible >= 0 && p.cible < Depart.values().length ? Depart.values()[p.cible] : null;
        switch (p.geste) {
            case OUVRIR -> {
                PacketDistributor.sendToPlayer(player, new Tout(toJson(serveur)));
                return;
            }
            case ALLER -> {
                if (lieu != null) aller(player, lieu);
                return;
            }
            case ESSAYER -> {
                if (depart != null) partir(player, depart);
                return;
            }
            case AJOUTER -> {
                if (depart == null || liste.size() >= MAX_LIEUX) return;
                int id = liste.stream().mapToInt(Lieu::id).max().orElse(0) + 1;
                String nom = nettoyer(p.texte);
                liste.add(ici(player, id, depart, nom.isEmpty() ? "Lieu " + (serveur.lieux(depart).size() + 1) : nom));
            }
            case SUPPRIMER -> liste.remove(lieu);
            case RENOMMER -> {
                String nom = nettoyer(p.texte);
                if (lieu == null || nom.isEmpty()) return;
                liste.set(liste.indexOf(lieu), lieu.nomme(nom));
            }
            case DEPLACER -> {
                if (lieu == null) return;
                liste.set(liste.indexOf(lieu), ici(player, lieu.id, lieu.depart, lieu.nom));
            }
            case REGLER -> {
                Param param = PARAMS.get(p.texte);
                if (param == null) return;
                valeurs.put(p.texte, Math.clamp(p.valeur, param.min(), param.max()));
            }
            default -> {
                return;
            }
        }
        serveur = new Etat(valeurs, List.copyOf(liste));
        Data data = Data.get(player.server);
        data.json = toJson(serveur);
        data.setDirty();
        for (ServerPlayer autre : player.server.getPlayerList().getPlayers()) {
            if (ItemEditsNetwork.canEdit(autre)) PacketDistributor.sendToPlayer(autre, new Tout(data.json));
        }
    }

    private static Lieu ici(ServerPlayer p, int id, Depart depart, String nom) {
        return new Lieu(id, depart, nom, p.level().dimension().location().toString(), arrondi(p.getX()), arrondi(p.getY()), arrondi(p.getZ()),
                Math.round(p.getYRot()), Math.round(p.getXRot()));
    }

    private static double arrondi(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private static String nettoyer(String nom) {
        String s = nom.replaceAll("[\\p{Cntrl}§]", "").strip();
        return s.length() > MAX_NOM ? s.substring(0, MAX_NOM) : s;
    }
}

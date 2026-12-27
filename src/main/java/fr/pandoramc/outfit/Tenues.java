package fr.pandoramc.outfit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.mob.Marques;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Réglages des vêtements et armures (Systèmes › Vêtements) : protection de chaque pièce par type de dégâts, dossiers où elles
 * sont rangées, type de dégâts de chaque arme et de chaque monstre. Seul ce qui diffère de la plateforme est gardé, dans la
 * sauvegarde du monde. Un administrateur n'envoie que ce qu'il a changé : deux personnes peuvent régler en même temps.
 */
public final class Tenues {
    /** Un type de dégâts n'est jamais arrêté entièrement. */
    public static final int MAX = 95;
    public static final double ARMURE_MAX = 20;
    private static final int DOSSIERS_MAX = 60;
    /** Morceaux envoyés au serveur : sous la limite d'un paquet. */
    private static final int MORCEAU = 200;

    /** Dossiers de départ, dans l'ordre du menu. */
    private static final Map<String, String> DOSSIERS = new LinkedHashMap<>();
    static {
        DOSSIERS.put("gilets_balles", "Gilets pare-balles");
        DOSSIERS.put("casques", "Casques");
        DOSSIERS.put("armures", "Armures");
        DOSSIERS.put("rembourres", "Rembourrés");
        DOSSIERS.put("cuirs", "Cuirs");
        DOSSIERS.put("hauts", "Hauts");
        DOSSIERS.put("bas", "Bas");
        DOSSIERS.put("chaussures", "Chaussures");
        DOSSIERS.put("chapeaux", "Chapeaux");
        DOSSIERS.put("cagoules", "Cagoules et masques");
        DOSSIERS.put("gilets", "Gilets et tabliers");
        DOSSIERS.put("gants", "Gants et montres");
        DOSSIERS.put("colliers", "Colliers et grades");
        DOSSIERS.put("sacs", "Sacs et ceintures");
    }

    /** Ce que protège une pièce : points d'armure (explosions et le reste), et % arrêté de chaque type de {@link Degat}. */
    public record Stats(double armure, List<Integer> arrete) {
        public Stats {
            armure = Math.clamp(armure, 0, ARMURE_MAX);
            arrete = arrete.stream().map(v -> Math.clamp(v, 0, MAX)).toList();
        }

        public int arrete(Degat d) {
            return arrete.get(d.ordinal());
        }

        public Stats avec(Degat d, int valeur) {
            List<Integer> l = new ArrayList<>(arrete);
            l.set(d.ordinal(), valeur);
            return new Stats(armure, l);
        }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("armure", armure);
            for (Degat d : Degat.values()) o.addProperty(d.cle(), arrete(d));
            return o;
        }

        static Stats lire(JsonObject o, Stats base) {
            List<Integer> l = new ArrayList<>();
            for (Degat d : Degat.values()) l.add(o.has(d.cle()) ? o.get(d.cle()).getAsInt() : base == null ? 0 : base.arrete(d));
            return new Stats(o.has("armure") ? o.get("armure").getAsDouble() : base == null ? 0 : base.armure(), l);
        }
    }

    /** Pièces du mod : id de l'item → pièce, dans l'ordre de la plateforme. */
    private static final Map<String, Outfits.Piece> PIECES = new LinkedHashMap<>();

    /** Ce qui a été changé en jeu. */
    private record Etat(Map<String, Stats> stats, Map<String, String> rangees, Map<String, String> dossiers,
                        Map<String, Degat> armes, Map<String, Degat> monstres, boolean actif, int force) {
        static final Etat VIDE = new Etat(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), true, 100);

        JsonObject toJson() {
            JsonObject o = new JsonObject(), s = new JsonObject(), r = new JsonObject(), d = new JsonObject(), a = new JsonObject(), m = new JsonObject();
            stats.forEach((k, v) -> s.add(k, v.toJson()));
            rangees.forEach(r::addProperty);
            dossiers.forEach(d::addProperty);
            armes.forEach((k, v) -> a.addProperty(k, v.cle()));
            monstres.forEach((k, v) -> m.addProperty(k, v.cle()));
            o.add("stats", s);
            o.add("rangees", r);
            o.add("dossiers", d);
            o.add("armes", a);
            o.add("monstres", m);
            o.addProperty("actif", actif);
            o.addProperty("force", force);
            return o;
        }

        /** Cet état avec les changements de {@code o} (même format ; une valeur vide remet celle de départ). */
        Etat avec(JsonObject o) {
            Map<String, Stats> s = new TreeMap<>(stats);
            Map<String, String> r = new TreeMap<>(rangees), d = new LinkedHashMap<>(dossiers);
            Map<String, Degat> a = new TreeMap<>(armes), m = new TreeMap<>(monstres);
            objet(o, "stats").entrySet().forEach(e -> {
                Outfits.Piece p = PIECES.get(e.getKey());
                if (p == null) return;
                Stats v = e.getValue().isJsonObject() ? Stats.lire(e.getValue().getAsJsonObject(), p.base()) : p.base();
                if (v.equals(p.base())) s.remove(e.getKey());
                else s.put(e.getKey(), v);
            });
            objet(o, "dossiers").entrySet().forEach(e -> {
                String id = e.getKey(), nom = e.getValue().getAsString().strip();
                if (id.length() > 24 || !id.matches("[a-z0-9_]+")) return;
                if (nom.length() > 30) nom = nom.substring(0, 30);
                boolean depart = DOSSIERS.containsKey(id);
                if (nom.isEmpty() || nom.equals(DOSSIERS.get(id))) d.remove(id);
                else if (depart || d.containsKey(id) || d.size() < DOSSIERS_MAX) d.put(id, nom);
            });
            objet(o, "rangees").entrySet().forEach(e -> {
                if (PIECES.containsKey(e.getKey())) r.put(e.getKey(), e.getValue().getAsString());
            });
            // Un dossier supprimé rend ses pièces à leur dossier de départ.
            r.entrySet().removeIf(e -> !DOSSIERS.containsKey(e.getValue()) && !d.containsKey(e.getValue())
                    || e.getValue().equals(PIECES.get(e.getKey()).dossier()));
            types(objet(o, "armes"), a);
            types(objet(o, "monstres"), m);
            return new Etat(s, r, d, a, m, o.has("actif") ? o.get("actif").getAsBoolean() : actif,
                    o.has("force") ? Math.clamp(o.get("force").getAsInt(), 0, 200) : force);
        }

        private static void types(JsonObject o, Map<String, Degat> map) {
            o.entrySet().forEach(e -> {
                Degat d = Degat.par(e.getValue().getAsString());
                if (d == null) map.remove(e.getKey());
                else if (ResourceLocation.tryParse(e.getKey().replace("#", "/")) != null && map.size() < 2000) map.put(e.getKey(), d);
            });
        }

        private static JsonObject objet(JsonObject o, String cle) {
            JsonElement e = o.get(cle);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        }

        static Etat lire(String json) {
            try {
                return json == null || json.isBlank() ? VIDE : VIDE.avec(JsonParser.parseString(json).getAsJsonObject());
            } catch (RuntimeException e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages des vêtements illisibles", e);
                return VIDE;
            }
        }
    }

    private static volatile Etat etat = Etat.VIDE;
    /** Prévenu, côté client, quand le serveur envoie de nouveaux réglages. */
    public static Runnable listener = () -> {};

    private Tenues() {}

    static void ajouter(String item, Outfits.Piece piece) {
        PIECES.put(item, piece);
    }

    // ---- lecture ----

    public static Map<String, Outfits.Piece> pieces() {
        return java.util.Collections.unmodifiableMap(PIECES);
    }

    /** Protection actuelle d'une pièce. */
    public static Stats stats(Outfits.Piece piece) {
        return etat.stats.getOrDefault(piece.item(), piece.base());
    }

    public static String dossier(String item) {
        return etat.rangees.getOrDefault(item, PIECES.get(item).dossier());
    }

    /** Dossiers : id → nom. Ceux de départ, puis ceux créés en jeu. */
    public static Map<String, String> dossiers() {
        Map<String, String> out = new LinkedHashMap<>(DOSSIERS);
        out.putAll(etat.dossiers);
        return out;
    }

    /** Un dossier de départ se renomme mais ne se supprime pas. */
    public static boolean deDepart(String dossier) {
        return DOSSIERS.containsKey(dossier);
    }

    @Nullable
    static Degat arme(String item) {
        return etat.armes.get(item);
    }

    /** Armes dont le type a été choisi en jeu. */
    public static Map<String, Degat> armes() {
        return etat.armes;
    }

    /** Type de dégâts d'un monstre du menu : celui choisi, sinon celui de sa marque (Systèmes › Médical). */
    public static Degat monstre(Marques.Ligne ligne) {
        Degat d = etat.monstres.get(ligne.cle());
        return d != null ? d : deMarque(Marques.de(ligne) == Marques.AUCUNE ? ligne.base() : Marques.de(ligne));
    }

    static Degat monstre(LivingEntity attaquant) {
        Marques.Ligne ligne = attaquant instanceof Player ? null : Marques.ligne(attaquant);
        return ligne == null ? Degat.CONTONDANT : monstre(ligne);
    }

    private static Degat deMarque(int marque) {
        return marque == Blessure.MORSURE ? Degat.MORSURE : marque == Blessure.COUPURE ? Degat.GRIFFURE : Degat.CONTONDANT;
    }

    public static boolean actif() {
        return etat.actif;
    }

    /** Efficacité de tous les vêtements, en %. */
    public static int force() {
        return etat.force;
    }

    // ---- envoi depuis le menu ----

    /** Envoie des changements ; les longues listes partent en plusieurs morceaux. */
    public static void envoyer(JsonObject changements) {
        JsonObject reste = new JsonObject();
        for (Map.Entry<String, JsonElement> partie : changements.entrySet()) {
            if (!partie.getValue().isJsonObject() || partie.getValue().getAsJsonObject().size() <= MORCEAU) {
                if (!partie.getKey().equals("stats")) {
                    reste.add(partie.getKey(), partie.getValue());
                    continue;
                }
            }
            JsonObject morceau = new JsonObject();
            for (Map.Entry<String, JsonElement> e : partie.getValue().getAsJsonObject().entrySet()) {
                morceau.add(e.getKey(), e.getValue());
                if (morceau.size() == MORCEAU) {
                    envoyer(partie.getKey(), morceau);
                    morceau = new JsonObject();
                }
            }
            if (morceau.size() > 0) envoyer(partie.getKey(), morceau);
        }
        if (reste.size() > 0) PacketDistributor.sendToServer(new SavePayload(reste.toString()));
    }

    private static void envoyer(String cle, JsonObject morceau) {
        JsonObject o = new JsonObject();
        o.add(cle, morceau);
        PacketDistributor.sendToServer(new SavePayload(o.toString()));
    }

    // ---- sauvegarde ----

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_vetements");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            data.json = new String(tag.getByteArray("Reglages"), java.nio.charset.StandardCharsets.UTF_8);
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            // En octets : un texte de sauvegarde ne peut pas dépasser 65 535 caractères.
            tag.putByteArray("Reglages", json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return tag;
        }
    }

    // ---- réseau ----

    /** Serveur → client : tous les réglages. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "vetements_reglages"));
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 19), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : ce qu'un administrateur a changé. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "vetements_actualiser"));
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 16), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            etat = Etat.lire(p.json());
            listener.run();
        }));
        r.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, Tenues::handleSave);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les vêtements."), true);
                return;
            }
            try {
                etat = etat.avec(JsonParser.parseString(payload.json()).getAsJsonObject());
            } catch (RuntimeException e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages des vêtements refusés", e);
                return;
            }
            Data data = Data.get(player.server);
            data.json = etat.toJson().toString();
            data.setDirty();
            Protection.toutActualiser(player.server);
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages des vêtements", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new AllPayload(data.json));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        etat = Etat.lire(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        etat = Etat.VIDE;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new AllPayload(etat.toJson().toString()));
    }
}

package fr.pandoramc.rendu;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Réglages de l'ambiance (F6 › Systèmes › Ambiance), les mêmes pour tout le serveur : temps qu'il fait, brume, neige, ciel, lumière.
 * Le menu se dessine à partir de {@link #PAGES} : un réglage de plus = un {@link Param} de plus.
 */
public final class RenduReglages {
    /** Un nombre réglable. De 0 à 1 sans {@code choix} : un interrupteur. {@code choix} : des noms à la place des nombres. */
    public record Param(String id, String nom, int base, int min, int max, int pas, String unite, String... choix) {
        public boolean interrupteur() {
            return min == 0 && max == 1 && choix.length == 0;
        }

        public String texte(int v) {
            return choix.length > 0 ? choix[Math.clamp(v, 0, choix.length - 1)] : v + unite;
        }
    }

    public record Page(String nom, String aide, List<Param> params) {}

    public static final int NATUREL = 0, DEGAGE = 1, PLUIE = 2, ORAGE = 3, NEIGE = 4, TEMPETE = 5;

    public static final List<Page> PAGES = List.of(
            new Page("Météo", "Le temps choisi reste tant que tu ne le changes pas.", List.of(
                    new Param("meteo", "Temps", NATUREL, 0, TEMPETE, 1, "", "Naturel", "Dégagé", "Pluie", "Orage", "Neige", "Tempête de neige"))),
            new Page("Brume", "Des nappes qui flottent au ras du sol.", List.of(
                    oui("brume", "Brume", true),
                    pct("force", "Épaisseur", 100, 400),
                    pct("matin", "Le matin et le soir", 100, 300),
                    pct("jour", "En plein jour", 100, 600),
                    pct("nuit", "La nuit", 100, 300),
                    new Param("hauteur", "Hauteur", 4, 1, 40, 1, " blocs"),
                    pct("nappes", "Nappes", 70, 100),
                    pct("derive", "Vitesse des nappes", 100, 400),
                    pct("halos", "Halos des lampes et feux", 100, 300),
                    new Param("teinte", "Couleur", 0, 0, 3, 1, "", "Naturelle", "Bleutée", "Verdâtre", "Ocre"))),
            new Page("Neige", "Pour la faire tomber : Météo › Neige.", List.of(
                    oui("sol", "Le sol se couvre", true),
                    oui("toujours", "Sol toujours enneigé", false),
                    pct("flocons", "Nombre de flocons", 100, 300),
                    pct("taille", "Taille des flocons", 100, 250),
                    pct("vent", "Vent", 40, 200),
                    pct("couche", "Couverture du sol", 85, 100))),
            new Page("Ciel", "Le ciel et les nuits.", List.of(
                    pct("nuages", "Nuages", 100, 200),
                    pct("etoiles", "Étoiles", 100, 300),
                    pct("clarte", "Clarté de la nuit", 100, 300))),
            new Page("Lumière", "Le soleil, les ombres et les feux.", List.of(
                    pct("ombres", "Force des ombres", 100, 100),
                    pct("rayons", "Rayons du soleil", 100, 300),
                    pct("feux", "Lumière des feux et lampes", 100, 200),
                    pct("couleurs", "Couleurs", 100, 150),
                    pct("contraste", "Contraste", 100, 150))));

    private static final Map<String, Param> PARAMS = new LinkedHashMap<>();
    private static volatile Map<String, Integer> current;
    /** Côté client : appelé quand de nouveaux réglages arrivent. */
    public static Runnable listener = () -> {};

    static {
        for (Page p : PAGES) for (Param x : p.params) PARAMS.put(x.id, x);
        current = base();
    }

    private RenduReglages() {}

    private static Param oui(String id, String nom, boolean base) {
        return new Param(id, nom, base ? 1 : 0, 0, 1, 1, "");
    }

    private static Param pct(String id, String nom, int base, int max) {
        return new Param(id, nom, base, 0, max, 5, " %");
    }

    private static Map<String, Integer> base() {
        Map<String, Integer> m = new HashMap<>();
        PARAMS.forEach((k, p) -> m.put(k, p.base));
        return m;
    }

    public static Map<String, Integer> copie() {
        return new HashMap<>(current);
    }

    /** Seulement ce qui n'est plus à sa valeur de départ. */
    public static String toJson(Map<String, Integer> m) {
        JsonObject o = new JsonObject();
        PARAMS.forEach((k, p) -> {
            int v = m.getOrDefault(k, p.base);
            if (v != p.base) o.addProperty(k, v);
        });
        return o.toString();
    }

    static Map<String, Integer> fromJson(String json) {
        Map<String, Integer> m = base();
        try {
            JsonObject o = json == null || json.isBlank() ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject();
            PARAMS.forEach((k, p) -> {
                if (o.has(k)) m.put(k, Math.clamp(o.get(k).getAsInt(), p.min, p.max));
            });
        } catch (RuntimeException e) {
            PandoraMC.LOGGER.warn("PandoraMC : réglages de l'ambiance illisibles", e);
        }
        return m;
    }

    // ---- météo ----

    private static void meteo(MinecraftServer server, int meteo) {
        if (meteo == NATUREL) return;
        boolean pluie = meteo != DEGAGE;
        server.overworld().setWeatherParameters(pluie ? 0 : 12000, pluie ? 12000 : 0, pluie, meteo == ORAGE);
    }

    /** Le temps imposé est redonné souvent : dormir ou la météo du jeu ne le changent pas. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 100 == 0) meteo(event.getServer(), current.get("meteo"));
    }

    // ---- sauvegarde et réseau ----

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_ambiance");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            d.json = tag.getString("Reglages");
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Reglages", json);
            return tag;
        }
    }

    /** Dans les deux sens : le serveur envoie les réglages, un administrateur les actualise. */
    public record Tout(String json) implements CustomPacketPayload {
        public static final Type<Tout> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ambiance_reglages"));
        public static final StreamCodec<ByteBuf, Tout> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(1 << 14), Tout::json, Tout::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playBidirectional(Tout.TYPE, Tout.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) {
                current = fromJson(p.json());
                listener.run();
                return;
            }
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier l'ambiance."), true);
                return;
            }
            int avant = current.get("meteo");
            current = fromJson(p.json());
            Data data = Data.get(player.server);
            data.json = toJson(current);
            data.setDirty();
            int apres = current.get("meteo");
            if (apres == NATUREL && avant != NATUREL) player.server.overworld().setWeatherParameters(12000, 0, false, false);
            meteo(player.server, apres);
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages de l'ambiance", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new Tout(data.json));
        }));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = base();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new Tout(toJson(current)));
    }
}

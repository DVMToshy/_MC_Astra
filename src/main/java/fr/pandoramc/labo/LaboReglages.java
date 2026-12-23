package fr.pandoramc.labo;

import java.util.EnumMap;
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
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Réglages du labo (F6 › Systèmes › Labo) : durées, difficulté des mini-jeux, quantités, électricité et effets. */
public final class LaboReglages {
    /** Pages du menu. */
    public static final String[] PAGES = {"Séchoir", "Sachet", "Broyeur", "Cuve", "Presse", "Alambic", "Effets"};

    /** Un réglage : sa page, son nom, sa valeur de départ, ses limites, son pas et son unité. */
    public enum Cle {
        SECHAGE(0, "Durée du séchage", 8, 1, 240, 1, " min"),
        VENTILATEUR(0, "Durée avec le ventilateur", 50, 10, 100, 5, " %"),
        RETOURNER(0, "Temps pour retourner", 60, 10, 600, 10, " s"),
        OUBLI(0, "Perte si oublié après", 10, 1, 600, 1, " min"),
        MOISI(0, "Un chapeau humide moisit en", 20, 1, 600, 1, " min"),
        REPRISES(0, "Retours possibles au séchoir", 2, 0, 9, 1, ""),
        CONSO_VENTILATEUR(0, "Ventilateur : consommation", 2, 0, 100, 1, " x 0,1 L/h"),
        SACHET_LARGE(1, "Ouverture du sachet", 100, 50, 200, 10, " %"),
        MAL_FERME(1, "Mal fermé : s'abîme en", 30, 1, 600, 1, " min"),
        TOURS(2, "Tours de manivelle", 10, 3, 40, 1, ""),
        BROYEUR_VITESSE(2, "Vitesse demandée", 100, 50, 200, 10, " %"),
        BROYEUR_ZONE(2, "Taille de la zone verte", 100, 40, 200, 10, " %"),
        REPOS(2, "Refroidissement si trop vite", 60, 0, 600, 10, " s"),
        CUVE_DUREE(3, "Passage des couleurs", 14, 5, 60, 1, " s"),
        CUVE_ZONE(3, "Précision demandée", 100, 40, 300, 10, " %"),
        FLAQUE(3, "Sol glissant si ça déborde", 30, 0, 300, 5, " s"),
        CONSO_CUVE(3, "Consommation en marche", 8, 0, 100, 1, " x 0,1 L/h"),
        PRESSE_VITESSE(4, "Vitesse du levier", 100, 40, 200, 10, " %"),
        PRESSE_ZONE(4, "Taille de la zone verte", 100, 40, 200, 10, " %"),
        PASTILLES(4, "Pastilles si c'est parfait", 4, 1, 16, 1, ""),
        ALAMBIC_DUREE(5, "Durée de la distillation", 45, 10, 300, 5, " s"),
        ALAMBIC_ZONE(5, "Taille de la zone verte", 100, 40, 200, 10, " %"),
        SECOURS(5, "Temps pour ouvrir la vanne", 3, 1, 15, 1, " s"),
        FUMEE(5, "Fumée si ça éclate", 30, 0, 300, 5, " s"),
        FIOLES(5, "Fioles si c'est parfait", 2, 1, 16, 1, ""),
        ODEUR(5, "Attire les monstres à", 24, 0, 64, 4, " blocs"),
        CONSO_ALAMBIC(5, "Consommation en marche", 15, 0, 100, 1, " x 0,1 L/h"),
        SACHET_EFFET(6, "Effet du sachet", 2, 1, 60, 1, " min"),
        PASTILLE_EFFET(6, "Effet de la pastille", 4, 1, 60, 1, " min"),
        FIOLE_EFFET(6, "Effet de la fiole", 6, 1, 60, 1, " min"),
        FORCE(6, "Force des hallucinations", 100, 20, 150, 10, " %");

        public final int page, base, min, max, pas;
        public final String nom, unite;

        Cle(int page, String nom, int base, int min, int max, int pas, String unite) {
            this.page = page;
            this.nom = nom;
            this.base = base;
            this.min = min;
            this.max = max;
            this.pas = pas;
            this.unite = unite;
        }

        /** Valeur actuelle sur ce serveur. */
        public int val() {
            return current.getOrDefault(this, base);
        }

        /** Valeur actuelle, en fraction de 100 %. */
        public float pct() {
            return val() / 100F;
        }
    }

    private static volatile Map<Cle, Integer> current = Map.of();
    /** Côté client : appelé quand de nouveaux réglages arrivent (menu ouvert). */
    public static Runnable listener = () -> {};

    private LaboReglages() {}

    public static Map<Cle, Integer> copie() {
        Map<Cle, Integer> m = new EnumMap<>(Cle.class);
        for (Cle c : Cle.values()) m.put(c, c.val());
        return m;
    }

    public static String toJson(Map<Cle, Integer> m) {
        JsonObject o = new JsonObject();
        for (Cle c : Cle.values()) o.addProperty(c.name().toLowerCase(java.util.Locale.ROOT), m.getOrDefault(c, c.base));
        return o.toString();
    }

    private static Map<Cle, Integer> fromJson(String json) {
        Map<Cle, Integer> m = new EnumMap<>(Cle.class);
        try {
            JsonObject o = json == null || json.isBlank() ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject();
            for (Cle c : Cle.values()) {
                String k = c.name().toLowerCase(java.util.Locale.ROOT);
                m.put(c, o.has(k) ? Math.clamp(o.get(k).getAsInt(), c.min, c.max) : c.base);
            }
        } catch (RuntimeException e) {
            PandoraMC.LOGGER.warn("PandoraMC : réglages du labo illisibles", e);
        }
        return m;
    }

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_labo");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            data.json = tag.getString("Reglages");
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Reglages", json);
            return tag;
        }
    }

    /** Dans les deux sens : le serveur envoie les réglages, un administrateur les actualise. */
    public record Tout(String json) implements CustomPacketPayload {
        public static final Type<Tout> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "labo_reglages"));
        public static final StreamCodec<ByteBuf, Tout> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(1 << 14), Tout::json, Tout::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playBidirectional(Tout.TYPE, Tout.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) {
                current = fromJson(p.json());
                listener.run();
                return;
            }
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier le labo."), true);
                return;
            }
            current = fromJson(p.json());
            Data data = Data.get(player.server);
            data.json = toJson(current);
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages du labo", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new Tout(data.json));
        }));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = Map.of();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new Tout(toJson(current)));
    }
}

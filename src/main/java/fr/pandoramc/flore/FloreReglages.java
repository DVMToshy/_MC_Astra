package fr.pandoramc.flore;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.mob.Butin;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Réglages des champignons et plantes (Systèmes › Flore) : pour chaque plante la repousse, le mini-jeu de cueillette, le butin, le poison et les dégâts au contact ; pour toutes, le couteau. */
public final class FloreReglages {
    /** Une semaine de vrai temps, au plus. */
    public static final int MINUTES_MAX = 7 * 24 * 60;

    /**
     * Couteau de cueillette tenu en main. actif : il aide ; obligatoire : sans lui on ne cueille rien ; autres : les couteaux de cuisine
     * et de chasse comptent aussi. coupes : lignes à couper sur la tige ; zone, vitesse : en % des valeurs à mains nues ;
     * craquements (coupes ratées), temps : ajoutés aux valeurs de la plante (temps en secondes) ;
     * usure : points perdus par plante (0 = ne s'use pas) ; chance : probabilité, en %, de récupérer le double de butin.
     */
    public record Couteau(boolean actif, boolean obligatoire, boolean autres, int coupes, int zone, int vitesse, int craquements, int temps,
                          int usure, int chance) {
        public static final Couteau DEFAULT = new Couteau(true, false, false, 3, 150, 80, 2, 10, 1, 0);

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("actif", actif);
            o.addProperty("obligatoire", obligatoire);
            o.addProperty("autres", autres);
            o.addProperty("coupes", coupes);
            o.addProperty("zone", zone);
            o.addProperty("vitesse", vitesse);
            o.addProperty("craquements", craquements);
            o.addProperty("temps", temps);
            o.addProperty("usure", usure);
            o.addProperty("chance", chance);
            return o;
        }

        static Couteau fromJson(JsonObject o) {
            Couteau d = DEFAULT;
            if (o == null) return d;
            return new Couteau(Settings.flag(o, "actif", d.actif), Settings.flag(o, "obligatoire", d.obligatoire), Settings.flag(o, "autres", d.autres),
                    Settings.num(o, "coupes", d.coupes, 1, 8), Settings.num(o, "zone", d.zone, 100, 250), Settings.num(o, "vitesse", d.vitesse, 40, 100),
                    Settings.num(o, "craquements", d.craquements, 0, 9), Settings.num(o, "temps", d.temps, 0, 60),
                    Settings.num(o, "usure", d.usure, 0, 50), Settings.num(o, "chance", d.chance, 0, 100));
        }
    }

    /**
     * Passer dans la plante. blesse : {@code degats} demi-cœurs toutes les {@code delai} dixièmes de seconde ; coupures : laisse aussi des coupures
     * sur le corps ; immobile : blesse même sans bouger ; accroupi : avancer accroupi protège ; animaux : blesse aussi les animaux et les monstres ;
     * ralentit : on avance moins vite dedans (0 à 90 %).
     */
    public record Contact(boolean blesse, int degats, int delai, boolean coupures, boolean immobile, boolean accroupi, boolean animaux, int ralentit) {
        static Contact base(String plante) {
            return switch (plante) {
                case "ronces" -> new Contact(true, 1, 10, true, false, false, true, 40);
                case "chardon" -> new Contact(true, 1, 15, true, false, false, true, 20);
                case "orties" -> new Contact(true, 1, 15, false, false, false, true, 10); // ça brûle, sans coupure
                default -> new Contact(false, 1, 10, true, false, false, true, 0);
            };
        }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("blesse", blesse);
            o.addProperty("degats", degats);
            o.addProperty("delai", delai);
            o.addProperty("coupures", coupures);
            o.addProperty("immobile", immobile);
            o.addProperty("accroupi", accroupi);
            o.addProperty("animaux", animaux);
            o.addProperty("ralentit", ralentit);
            return o;
        }

        static Contact fromJson(JsonObject o, Contact d) {
            if (o == null) return d;
            return new Contact(Settings.flag(o, "blesse", d.blesse), Settings.num(o, "degats", d.degats, 1, 20), Settings.num(o, "delai", d.delai, 5, 100),
                    Settings.flag(o, "coupures", d.coupures), Settings.flag(o, "immobile", d.immobile), Settings.flag(o, "accroupi", d.accroupi),
                    Settings.flag(o, "animaux", d.animaux), Settings.num(o, "ralentit", d.ralentit, 0, 90));
        }
    }

    /**
     * Réglages d'une plante (ses variantes seule, à deux et en groupe les partagent).
     * repousse : elle repousse de ses racines, en {@code minutes} ; racinesSiRate : les racines restent aussi quand la tige casse.
     * miniJeu : sans lui, un clic droit suffit ; zone, vitesse, resistance : en % ; craquements : à ce nombre la tige casse ;
     * temps : secondes pour y arriver. poison : elle empoisonne à {@code rayon} blocs, avec la {@code force} (1 à 3) et la durée données ;
     * murs : le poison passe à travers les murs. butin : ce qu'on récupère en la cueillant (voir {@link FloreButin}).
     * contact : ce qui arrive quand on passe dedans.
     */
    public record Plante(boolean repousse, int minutes, boolean racinesSiRate,
                         boolean miniJeu, int zone, int vitesse, int resistance, int craquements, int temps,
                         boolean poison, int rayon, int force, int poisonSec, boolean murs,
                         List<Butin.Drop> butin, Contact contact) {
        static Plante base(FloreBlock block) {
            return new Plante(true, block.mushroom() ? 15 : 20, true, true, 100, 100, 100, 3, 30, block.toxic(), 4, 1, 5, false,
                    FloreButin.base(block.plante()), Contact.base(block.plante()));
        }

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("repousse", repousse);
            o.addProperty("minutes", minutes);
            o.addProperty("racinesSiRate", racinesSiRate);
            o.addProperty("miniJeu", miniJeu);
            o.addProperty("zone", zone);
            o.addProperty("vitesse", vitesse);
            o.addProperty("resistance", resistance);
            o.addProperty("craquements", craquements);
            o.addProperty("temps", temps);
            o.addProperty("poison", poison);
            o.addProperty("rayon", rayon);
            o.addProperty("force", force);
            o.addProperty("poisonSec", poisonSec);
            o.addProperty("murs", murs);
            o.add("butin", FloreButin.toJson(butin));
            o.add("contact", contact.toJson());
            return o;
        }

        static Plante fromJson(JsonObject o, Plante d) {
            if (o == null) return d;
            return new Plante(Settings.flag(o, "repousse", d.repousse), Settings.num(o, "minutes", d.minutes, 1, MINUTES_MAX),
                    Settings.flag(o, "racinesSiRate", d.racinesSiRate), Settings.flag(o, "miniJeu", d.miniJeu),
                    Settings.num(o, "zone", d.zone, 40, 200), Settings.num(o, "vitesse", d.vitesse, 40, 200),
                    Settings.num(o, "resistance", d.resistance, 30, 400), Settings.num(o, "craquements", d.craquements, 1, 9),
                    Settings.num(o, "temps", d.temps, 10, 120), Settings.flag(o, "poison", d.poison), Settings.num(o, "rayon", d.rayon, 1, 16),
                    Settings.num(o, "force", d.force, 1, 3), Settings.num(o, "poisonSec", d.poisonSec, 2, 60), Settings.flag(o, "murs", d.murs),
                    o.has("butin") ? FloreButin.fromJson(o.getAsJsonArray("butin")) : d.butin,
                    Contact.fromJson(o.getAsJsonObject("contact"), d.contact));
        }

        /** Anciens réglages, communs à toutes les plantes : chacune part de là. */
        static Plante fromOld(JsonObject o, FloreBlock block) {
            JsonObject c = o.deepCopy();
            String key = block.mushroom() ? "champignonsMin" : "plantesMin";
            if (o.has(key)) c.add("minutes", o.get(key));
            if (!block.toxic()) c.remove("poison");
            return fromJson(c, base(block));
        }
    }

    /** Réglages de chaque plante (par nom de plante, voir {@link FloreBlock#plante()}) et du couteau. */
    public record Settings(Map<String, Plante> plantes, Couteau couteau) {
        public Plante plante(BlockState state) {
            FloreBlock block = (FloreBlock) state.getBlock();
            Plante p = plantes.get(block.plante());
            return p != null ? p : Plante.base(block);
        }

        public JsonObject toJson() {
            JsonObject o = new JsonObject(), all = new JsonObject();
            plantes.forEach((id, p) -> all.add(id, p.toJson()));
            o.add("plantes", all);
            o.add("couteau", couteau.toJson());
            return o;
        }

        public static Settings fromJson(String json) {
            JsonObject o = new JsonObject();
            try {
                if (json != null && !json.isBlank()) o = JsonParser.parseString(json).getAsJsonObject();
                return read(o);
            } catch (Exception e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages de la flore illisibles", e);
                return read(new JsonObject());
            }
        }

        private static Settings read(JsonObject o) {
            JsonObject all = o.getAsJsonObject("plantes");
            Map<String, Plante> plantes = new LinkedHashMap<>();
            especes().forEach((id, block) -> plantes.put(id, all == null ? Plante.fromOld(o, block) : Plante.fromJson(all.getAsJsonObject(id), Plante.base(block))));
            return new Settings(plantes, Couteau.fromJson(o.getAsJsonObject("couteau")));
        }

        private static boolean flag(JsonObject o, String key, boolean def) {
            return o.has(key) ? o.get(key).getAsBoolean() : def;
        }

        private static int num(JsonObject o, String key, int def, int lo, int hi) {
            return o.has(key) ? Math.clamp(o.get(key).getAsInt(), lo, hi) : def;
        }
    }

    /** null = réglages de base (pas encore calculés : les blocs doivent être enregistrés). */
    private static volatile Settings current = null;
    /** Côté client : appelé quand de nouveaux réglages arrivent (menu ouvert). */
    public static Runnable listener = () -> {};

    private FloreReglages() {}

    public static Settings get() {
        Settings s = current;
        if (s == null) current = s = Settings.fromJson("");
        return s;
    }

    /** Toutes les plantes, chacune avec son bloc principal (celui sans « seul » ni « duo »). */
    public static Map<String, FloreBlock> especes() {
        Map<String, FloreBlock> all = new LinkedHashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block instanceof FloreBlock f && BuiltInRegistries.BLOCK.getKey(f).getPath().equals(f.plante())) all.put(f.plante(), f);
        }
        return all;
    }

    /** 90 → « 1 h 30 ». */
    public static String duree(int minutes) {
        if (minutes < 60) return minutes + " min";
        int d = minutes / 1440, h = minutes / 60 % 24, m = minutes % 60;
        return ((d > 0 ? d + " j " : "") + (h > 0 ? h + " h " : "") + (m > 0 ? (m < 10 ? "0" : "") + m : "")).trim();
    }

    // ---- sauvegarde ----

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_flore");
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

    // ---- réseau ----

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path));
    }

    /** Serveur → client : les réglages. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = id("flore_reglages");
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les réglages. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = id("flore_actualiser");
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            current = Settings.fromJson(p.json());
            listener.run();
        }));
        r.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, FloreReglages::handleSave);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier la flore."), true);
                return;
            }
            current = Settings.fromJson(payload.json());
            Data data = Data.get(player.server);
            data.json = get().toJson().toString();
            data.setDirty();
            Poison.wake(player.server);
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages de la flore", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new AllPayload(data.json));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = Settings.fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = null;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new AllPayload(get().toJson().toString()));
    }
}

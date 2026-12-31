package fr.pandoramc.food;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.Config;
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
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Réglages du système Nourriture (menu Systèmes › Nourriture), gardés dans la sauvegarde du monde
 * et envoyés à tous les joueurs : durée de péremption par défaut, info-bulle, et frigo
 * (les aliments rangés dans un frigo périment moins vite) et congélateur (ils ne périment plus).
 */
public final class FoodSettings {
    /** Frigos du mod, comptés comme frigo tant qu'on n'a rien changé. */
    public static final List<String> DEFAULT_FRIDGES = List.of(
            "pandoramc:ck_fridge", "pandoramc:ck_fridge_white", "pandoramc:ck_fridge_with_dish", "pandoramc:cm_fridge");
    /** Frigos à deux portes, doubles (54 cases) tant qu'on n'a rien changé. */
    public static final List<String> DEFAULT_DOUBLE_FRIDGES = List.of("pandoramc:ck_fridge_white", "pandoramc:cm_fridge");

    /** Viandes de dépeçage devenues cuisables après les premières cuissons réglées en jeu. */
    private static final List<String> NEW_MEATS = List.of("viande_humaine", "viande_de_fossoyeur", "viande_de_veilleur", "viande_de_rat", "viande_de_mulot");
    /** Viandes ajoutées ensuite (cuissonsV 3). */
    private static final List<String> NEW_MEATS_3 = List.of("viande_de_raton_laveur");
    /** Puis la chair de chenille (cuissonsV 4). */
    private static final List<String> NEW_MEATS_4 = List.of("chair_de_chenille");
    /** Toutes les suivantes, à la fin de cette liste : la sauvegarde note celles déjà ajoutées (« viandesVues »). */
    private static final List<String> NEW_MEATS_NEXT = List.of("viande_mutante",
            "viande_de_cerf", "viande_de_sanglier", "viande_de_castor", "viande_de_lievre",
            "viande_de_loup", "viande_d_ours",
            "brochettes_de_sanglier_crues", "brochettes_de_champignons_crues", "poisson_a_l_ail_des_ours_cru", "saucisses_de_gibier_crues", "pommes_de_terre_farcies_crues", "lievre_a_la_moutarde_cru",
            "dinde_farcie_crue", "gigot_de_mouton_cru", "viande_sechee_crue", "poisson_fume_cru", "travers_de_porc_au_miel_crus", "champignons_seches_crus");

    /** Les réglages : -1 jour = celui de la config. */
    public record Settings(double days, boolean tooltip, boolean fridge, int fridgePct, List<String> fridges,
                           boolean freezer, List<String> freezers, List<Cook> cooks,
                           boolean burn, int burnPct, int burnXp, boolean needRecipe,
                           boolean water, int waterMinutes, int waterSprint,
                           boolean scorch, int scorchSec, boolean qte, int qtePct, int thawSec, QteTuning qteTuning,
                           int fridgeLoad, int freezerLoad, List<String> doubleFridges) {
        /** Consommation ajoutée au générateur qui alimente un frigo / un congélateur (dixièmes de L/h). */
        public static final int MAX_LOAD = 100;
        public static final Settings DEFAULT = new Settings(-1, true, true, 50, DEFAULT_FRIDGES, true, List.of(), null, true, 30, 40, false,
                true, -1, 2, true, 10, true, 30, 10, QteTuning.NORMAL, 10, 20, DEFAULT_DOUBLE_FRIDGES);

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("jours", days);
            o.addProperty("bulle", tooltip);
            o.addProperty("frigo", fridge);
            o.addProperty("frigoPct", fridgePct);
            JsonArray list = new JsonArray();
            fridges.forEach(list::add);
            o.add("frigos", list);
            o.addProperty("congel", freezer);
            JsonArray cl = new JsonArray();
            freezers.forEach(cl::add);
            o.add("congels", cl);
            o.addProperty("rate", burn);
            o.addProperty("ratePct", burnPct);
            o.addProperty("rateXp", burnXp);
            // Recette obligatoire : sans la recette dans son carnet, on ne peut pas la cuisiner.
            o.addProperty("recetteCarnet", needRecipe);
            // Eau : soif active, minutes pour passer de plein à vide (-1 = config), fois plus vite en courant.
            o.addProperty("eau", water);
            o.addProperty("eauMinutes", waterMinutes);
            o.addProperty("eauCourse", waterSprint);
            // Plat qui crame : laissé trop longtemps dans la marmite / poêle après la cuisson.
            o.addProperty("crame", scorch);
            o.addProperty("crameSec", scorchSec);
            // Mini-jeux : touiller la marmite, faire sauter la poêle (chance par cuisson), découper sur la planche.
            o.addProperty("qte", qte);
            o.addProperty("qtePct", qtePct);
            // Décongélation : secondes pour qu'un aliment sorti du congélateur dégèle.
            o.addProperty("degel", thawSec);
            // Difficulté des mini-jeux (menu Nourriture › Mini-jeux).
            o.add("qteJeux", qteTuning.toJson());
            // Frigo / congélateur en marche : litres par heure en plus sur le générateur (en dixièmes).
            o.addProperty("frigoConso", fridgeLoad);
            o.addProperty("congelConso", freezerLoad);
            JsonArray dl = new JsonArray();
            doubleFridges.forEach(dl::add);
            o.add("frigosDoubles", dl);
            if (cooks != null) {
                JsonArray ck = new JsonArray();
                for (Cook c : cooks) {
                    JsonObject e = new JsonObject();
                    e.addProperty("cru", c.raw());
                    e.addProperty("cuit", c.result());
                    e.addProperty("sec", c.seconds());
                    e.addProperty("bloc", c.block());
                    ck.add(e);
                }
                o.add("cuissons", ck);
                o.addProperty("cuissonsV", 4);
                JsonArray vues = new JsonArray();
                NEW_MEATS_NEXT.forEach(vues::add);
                o.add("viandesVues", vues);
            }
            return o;
        }

        public static Settings fromJson(String json) {
            if (json == null || json.isBlank()) return DEFAULT;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                List<String> fridges = new ArrayList<>();
                if (o.has("frigos")) {
                    for (JsonElement e : o.getAsJsonArray("frigos")) {
                        String id = e.getAsString();
                        if (ResourceLocation.tryParse(id) != null && !fridges.contains(id) && fridges.size() < 64) fridges.add(id);
                    }
                } else {
                    fridges.addAll(DEFAULT_FRIDGES);
                }
                List<String> doubles = new ArrayList<>();
                if (o.has("frigosDoubles")) {
                    for (JsonElement e : o.getAsJsonArray("frigosDoubles")) {
                        String id = e.getAsString();
                        if (ResourceLocation.tryParse(id) != null && !doubles.contains(id) && doubles.size() < 64) doubles.add(id);
                    }
                } else {
                    doubles.addAll(DEFAULT_DOUBLE_FRIDGES);
                }
                List<String> freezers = new ArrayList<>();
                if (o.has("congels")) {
                    for (JsonElement e : o.getAsJsonArray("congels")) {
                        String id = e.getAsString();
                        if (ResourceLocation.tryParse(id) != null && !freezers.contains(id) && freezers.size() < 64) freezers.add(id);
                    }
                }
                List<Cook> cooks = null;
                if (o.has("cuissons")) {
                    cooks = new ArrayList<>();
                    for (JsonElement e : o.getAsJsonArray("cuissons")) {
                        JsonObject c = e.getAsJsonObject();
                        String raw = c.has("cru") ? c.get("cru").getAsString() : "";
                        String res = c.has("cuit") ? c.get("cuit").getAsString() : "";
                        String block = c.has("bloc") ? c.get("bloc").getAsString() : "";
                        if (ResourceLocation.tryParse(raw) == null || ResourceLocation.tryParse(res) == null || raw.isEmpty() || res.isEmpty()) continue;
                        if (!block.isEmpty() && ResourceLocation.tryParse(block) == null) block = "";
                        int sec = c.has("sec") ? Math.clamp(c.get("sec").getAsInt(), 1, 3600) : 30;
                        if (cooks.size() < 512) cooks.add(new Cook(raw, res, sec, block));
                    }
                    // Liste enregistrée avant certaines viandes de mobs cuites : on ajoute leurs cuissons, une seule fois.
                    int seen = o.has("cuissonsV") ? o.get("cuissonsV").getAsInt() : 1;
                    List<String> added = new ArrayList<>(NEW_MEATS_NEXT);
                    if (o.has("viandesVues")) for (JsonElement e : o.getAsJsonArray("viandesVues")) added.remove(e.getAsString());
                    if (seen < 4 || !added.isEmpty()) {
                        var content = fr.pandoramc.cuisine.Cuisine.contentRecipes();
                        if (seen < 4) added.addAll(NEW_MEATS_4);
                        if (seen < 3) added.addAll(NEW_MEATS_3);
                        if (seen < 2) added.addAll(NEW_MEATS);
                        for (String id : added) {
                            String raw = PandoraMC.MODID + ":" + id;
                            String[] r = content.get(id);
                            if (r != null && cooks.stream().noneMatch(c -> c.raw().equals(raw))) cooks.add(new Cook(raw, r[0], Integer.parseInt(r[1]), ""));
                        }
                    }
                    cooks = List.copyOf(cooks);
                }
                double days = o.has("jours") ? o.get("jours").getAsDouble() : -1;
                return new Settings(days < 0 ? -1 : Math.min(365, days),
                        !o.has("bulle") || o.get("bulle").getAsBoolean(),
                        !o.has("frigo") || o.get("frigo").getAsBoolean(),
                        o.has("frigoPct") ? Math.clamp(o.get("frigoPct").getAsInt(), 0, 100) : 50,
                        List.copyOf(fridges),
                        !o.has("congel") || o.get("congel").getAsBoolean(),
                        List.copyOf(freezers),
                        cooks,
                        !o.has("rate") || o.get("rate").getAsBoolean(),
                        o.has("ratePct") ? Math.clamp(o.get("ratePct").getAsInt(), 0, 100) : 30,
                        o.has("rateXp") ? Math.clamp(o.get("rateXp").getAsInt(), 1, 1000) : 40,
                        o.has("recetteCarnet") && o.get("recetteCarnet").getAsBoolean(),
                        !o.has("eau") || o.get("eau").getAsBoolean(),
                        o.has("eauMinutes") ? (o.get("eauMinutes").getAsInt() < 0 ? -1 : Math.clamp(o.get("eauMinutes").getAsInt(), 1, 600)) : -1,
                        o.has("eauCourse") ? Math.clamp(o.get("eauCourse").getAsInt(), 1, 5) : 2,
                        !o.has("crame") || o.get("crame").getAsBoolean(),
                        o.has("crameSec") ? Math.clamp(o.get("crameSec").getAsInt(), 1, 3600) : 10,
                        !o.has("qte") || o.get("qte").getAsBoolean(),
                        o.has("qtePct") ? Math.clamp(o.get("qtePct").getAsInt(), 0, 100) : 30,
                        o.has("degel") ? Math.clamp(o.get("degel").getAsInt(), 1, 7200) : 10,
                        o.has("qteJeux") && o.get("qteJeux").isJsonObject() ? QteTuning.fromJson(o.getAsJsonObject("qteJeux")) : QteTuning.NORMAL,
                        o.has("frigoConso") ? Math.clamp(o.get("frigoConso").getAsInt(), 0, MAX_LOAD) : 10,
                        o.has("congelConso") ? Math.clamp(o.get("congelConso").getAsInt(), 0, MAX_LOAD) : 20,
                        List.copyOf(doubles));
            } catch (Exception e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages de nourriture illisibles", e);
                return DEFAULT;
            }
        }
    }

    /**
     * Difficulté des mini-jeux de cuisine.
     * Marmite / poêle : vitesse demandée (% de la normale), largeur de la zone verte (%), temps à tenir dans la zone
     * (dixièmes de seconde), temps limite (s). Planche : nombre de traits (0 = selon les ingrédients), précision
     * (largeur de la zone de coupe, %), coups ratés avant l'échec, temps limite (s).
     * Plus le délai (s) pour lancer le mini-jeu avant que le plat soit fichu.
     */
    public record QteTuning(int potSpeed, int potZone, int potHold, int potTime,
                            int panSpeed, int panZone, int panHold, int panTime,
                            int cutCount, int cutTol, int cutMiss, int cutTime, int startSec) {
        public static final QteTuning EASY = new QteTuning(100, 150, 35, 20, 100, 150, 35, 20, 0, 150, 5, 20, 30);
        /** Le comportement d'origine. */
        public static final QteTuning NORMAL = new QteTuning(100, 100, 45, 15, 100, 100, 45, 15, 0, 100, 3, 14, 20);
        public static final QteTuning HARD = new QteTuning(100, 70, 60, 12, 100, 70, 60, 12, 0, 70, 2, 10, 15);

        /** Remet chaque valeur dans ses bornes. */
        public QteTuning clamped() {
            return new QteTuning(Math.clamp(potSpeed, 50, 200), Math.clamp(potZone, 40, 250), Math.clamp(potHold, 10, 150), Math.clamp(potTime, 5, 120),
                    Math.clamp(panSpeed, 50, 200), Math.clamp(panZone, 40, 250), Math.clamp(panHold, 10, 150), Math.clamp(panTime, 5, 120),
                    cutCount <= 0 ? 0 : Math.clamp(cutCount, 2, 8), Math.clamp(cutTol, 40, 250), Math.clamp(cutMiss, 1, 10), Math.clamp(cutTime, 5, 120),
                    Math.clamp(startSec, 5, 120));
        }

        /** Le plus long des temps limite (pour que le serveur n'abandonne pas un mini-jeu en cours). */
        public int longest() {
            return Math.max(potTime, Math.max(panTime, cutTime));
        }

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("marmiteVitesse", potSpeed);
            o.addProperty("marmiteZone", potZone);
            o.addProperty("marmiteTenir", potHold);
            o.addProperty("marmiteTemps", potTime);
            o.addProperty("poeleVitesse", panSpeed);
            o.addProperty("poeleZone", panZone);
            o.addProperty("poeleTenir", panHold);
            o.addProperty("poeleTemps", panTime);
            o.addProperty("plancheTraits", cutCount);
            o.addProperty("plancheZone", cutTol);
            o.addProperty("plancheRates", cutMiss);
            o.addProperty("plancheTemps", cutTime);
            o.addProperty("delai", startSec);
            return o;
        }

        private static int get(JsonObject o, String key, int def) {
            try {
                return o.has(key) ? o.get(key).getAsInt() : def;
            } catch (Exception e) {
                return def;
            }
        }

        public static QteTuning fromJson(JsonObject o) {
            QteTuning d = NORMAL;
            return new QteTuning(get(o, "marmiteVitesse", d.potSpeed), get(o, "marmiteZone", d.potZone), get(o, "marmiteTenir", d.potHold),
                    get(o, "marmiteTemps", d.potTime), get(o, "poeleVitesse", d.panSpeed), get(o, "poeleZone", d.panZone),
                    get(o, "poeleTenir", d.panHold), get(o, "poeleTemps", d.panTime), get(o, "plancheTraits", d.cutCount),
                    get(o, "plancheZone", d.cutTol), get(o, "plancheRates", d.cutMiss), get(o, "plancheTemps", d.cutTime),
                    get(o, "delai", d.startSec)).clamped();
        }
    }

    /**
     * Une cuisson réglée en jeu : item cru → item cuit (ids complets), durée en secondes,
     * et le bloc de cuisson où ça marche ("" = tous les blocs de cuisson).
     */
    public record Cook(String raw, String result, int seconds, String block) {}

    private static volatile Settings current = Settings.DEFAULT;
    /** Côté client : appelé quand de nouveaux réglages arrivent (pour rafraîchir le menu ouvert). */
    public static Runnable listener = () -> {};

    private FoodSettings() {}

    public static Settings get() {
        return current;
    }

    public static void set(Settings settings) {
        current = settings;
    }

    /** Durée de péremption par défaut, en jours de jeu (réglage en jeu, sinon la config). */
    /** Minutes pour que la soif passe de pleine à vide (réglage en jeu, sinon la config). */
    public static double waterMinutes() {
        if (current.waterMinutes() > 0) return current.waterMinutes();
        return Config.SPEC.isLoaded() ? Config.THIRST_MINUTES.get() : 20.0;
    }

    public static double defaultDays() {
        if (current.days() >= 0) return current.days();
        return Config.SPEC.isLoaded() ? Config.FOOD_DEFAULT_EXPIRY_DAYS.get() : 3.0;
    }

    /** Bloc compté comme congélateur : rien n'y périme (tant que le réglage est actif). */
    public static boolean isFreezer(ResourceLocation block) {
        return current.freezers().contains(block.toString());
    }

    /** Frigo double : 54 cases au lieu de 27. */
    public static boolean isDoubleFridge(ResourceLocation block) {
        return current.doubleFridges().contains(block.toString());
    }

    public static boolean isFridge(ResourceLocation block) {
        return current.fridges().contains(block.toString());
    }

    // ---- sauvegarde ----

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_nourriture");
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

    /** Serveur → client : les réglages. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "nourriture_reglages"));
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 16), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les réglages. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "nourriture_actualiser"));
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 16), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            current = Settings.fromJson(p.json());
            listener.run();
        }));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, FoodSettings::handleSave);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier la nourriture."), true);
                return;
            }
            current = Settings.fromJson(payload.json());
            String json = current.toJson().toString();
            Data data = Data.get(player.server);
            data.json = json;
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages de nourriture", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new AllPayload(json));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = Settings.fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = Settings.DEFAULT;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new AllPayload(current.toJson().toString()));
        }
    }
}

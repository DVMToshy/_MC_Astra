package fr.pandoramc.carnet;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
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
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
 * Les recettes du carnet, réglées en jeu (menu Systèmes › Nourriture › Recettes), gardées dans la sauvegarde
 * du monde et envoyées à tous les joueurs. Une recette : un plat (item + quantité), une méthode de cuisson,
 * jusqu'à 6 ingrédients dans l'ordre, un ustensile, comment on l'apprend (de base, page à trouver, cachée),
 * la rareté sur les pages et jusqu'à 3 astuces (un ingrédient en plus donne un bonus).
 */
public final class Recipes {
    public static final List<String> METHODS = List.of("marmite", "poele", "grill", "main");
    public static final List<String> LEARNS = List.of("base", "page", "cache");
    public static final List<String> RARITIES = List.of("commune", "peu", "rare");
    public static final List<String> BONUSES = List.of("nut2", "nut4", "jours2", "vit30", "regen10", "force30");
    public static final int MAX_RECIPES = 100, MAX_INGREDIENTS = 6, MAX_TIPS = 3;

    /** Un ingrédient (id complet) et sa quantité. */
    public record Ing(String item, int count) {}

    /** Une astuce : un ingrédient en plus (id complet) et le bonus qu'il donne. */
    public record Tip(String item, String bonus) {}

    public record Recipe(String id, String name, String result, int count, String method, int seconds, String tool,
                         List<Ing> ingredients, String learn, String rarity, List<Tip> tips) {

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            o.addProperty("nom", name);
            o.addProperty("plat", result);
            o.addProperty("qte", count);
            o.addProperty("meth", method);
            o.addProperty("sec", seconds);
            o.addProperty("ust", tool);
            JsonArray ing = new JsonArray();
            for (Ing i : ingredients) {
                JsonArray e = new JsonArray();
                e.add(i.item());
                e.add(i.count());
                ing.add(e);
            }
            o.add("ing", ing);
            o.addProperty("app", learn);
            o.addProperty("rar", rarity);
            JsonArray ast = new JsonArray();
            for (Tip t : tips) {
                JsonArray e = new JsonArray();
                e.add(t.item());
                e.add(t.bonus());
                ast.add(e);
            }
            o.add("ast", ast);
            return o;
        }

        static Recipe fromJson(JsonObject o) {
            String id = str(o, "id", "");
            if (id.isEmpty() || id.length() > 32) return null;
            String result = item(str(o, "plat", ""));
            List<Ing> ing = new ArrayList<>();
            if (o.has("ing")) {
                for (JsonElement e : o.getAsJsonArray("ing")) {
                    JsonArray a = e.getAsJsonArray();
                    String it = item(a.get(0).getAsString());
                    if (!it.isEmpty() && ing.size() < MAX_INGREDIENTS) ing.add(new Ing(it, Math.clamp(a.get(1).getAsInt(), 1, 64)));
                }
            }
            List<Tip> tips = new ArrayList<>();
            if (o.has("ast")) {
                for (JsonElement e : o.getAsJsonArray("ast")) {
                    JsonArray a = e.getAsJsonArray();
                    String it = item(a.get(0).getAsString());
                    String b = a.get(1).getAsString();
                    if (!it.isEmpty() && BONUSES.contains(b) && tips.size() < MAX_TIPS) tips.add(new Tip(it, b));
                }
            }
            String name = str(o, "nom", "").strip();
            return new Recipe(id, name.length() > 40 ? name.substring(0, 40) : name, result,
                    o.has("qte") ? Math.clamp(o.get("qte").getAsInt(), 1, 64) : 1,
                    oneOf(str(o, "meth", ""), METHODS),
                    o.has("sec") ? Math.clamp(o.get("sec").getAsInt(), 0, 3600) : 30,
                    item(str(o, "ust", "")),
                    List.copyOf(ing), oneOf(str(o, "app", "page"), LEARNS), oneOf(str(o, "rar", "peu"), RARITIES), List.copyOf(tips));
        }
    }

    private static String str(JsonObject o, String key, String def) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : def;
    }

    private static String oneOf(String value, List<String> allowed) {
        return allowed.contains(value) ? value : allowed.get(0);
    }

    /** Id d'item valide, ou "" (case vide). */
    private static String item(String id) {
        ResourceLocation rl = id.isEmpty() ? null : ResourceLocation.tryParse(id);
        return rl == null ? "" : rl.toString();
    }

    private static volatile List<Recipe> current = List.of();
    /** Côté client : appelé quand de nouvelles recettes arrivent (pour rafraîchir le menu ouvert). */
    public static Runnable listener = () -> {};

    private Recipes() {}

    public static List<Recipe> all() {
        return current;
    }

    public static Recipe get(String id) {
        if (id == null) return null;
        for (Recipe r : current) if (r.id().equals(id)) return r;
        return null;
    }

    public static void set(List<Recipe> recipes) {
        current = List.copyOf(recipes);
    }

    /** Les recettes qu'on peut trouver sur une page. */
    public static List<Recipe> pageRecipes() {
        return current.stream().filter(r -> r.learn().equals("page")).toList();
    }

    /** Poids d'une rareté pour le tirage : commune 3, peu commune 2, rare 1. */
    public static int weight(String rarity) {
        return switch (rarity) {
            case "commune" -> 3;
            case "rare" -> 1;
            default -> 2;
        };
    }

    /** Une recette « page à trouver » au hasard, selon sa rareté ; null s'il n'y en a aucune. */
    public static Recipe draw(RandomSource random) {
        List<Recipe> pages = pageRecipes();
        int total = 0;
        for (Recipe r : pages) total += weight(r.rarity());
        if (total <= 0) return null;
        int n = random.nextInt(total);
        for (Recipe r : pages) {
            n -= weight(r.rarity());
            if (n < 0) return r;
        }
        return pages.get(pages.size() - 1);
    }

    public static ItemStack stack(String fullId) {
        ResourceLocation rl = fullId == null || fullId.isEmpty() ? null : ResourceLocation.tryParse(fullId);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    /** Nom de la recette : celui choisi, sinon le nom du plat. */
    public static String displayName(Recipe r) {
        if (!r.name().isEmpty()) return r.name();
        ItemStack s = stack(r.result());
        return s.isEmpty() ? "Recette sans nom" : s.getHoverName().getString();
    }

    public static String methodName(String m) {
        return switch (m) {
            case "poele" -> "Poêle";
            case "grill" -> "Grill";
            case "main" -> "Sans cuisson";
            default -> "Marmite";
        };
    }

    public static String rarityName(String r) {
        return switch (r) {
            case "commune" -> "Commune";
            case "rare" -> "Rare";
            default -> "Peu commune";
        };
    }

    public static String bonusName(String b) {
        return switch (b) {
            case "nut4" -> "plus nourrissant (+4)";
            case "jours2" -> "se garde 2 jours de plus";
            case "vit30" -> "effet Vitesse (30 s)";
            case "regen10" -> "effet Régénération (10 s)";
            case "force30" -> "effet Force (30 s)";
            default -> "plus nourrissant (+2)";
        };
    }

    public static String toJson(List<Recipe> recipes) {
        JsonArray list = new JsonArray();
        for (Recipe r : recipes) list.add(r.toJson());
        JsonObject o = new JsonObject();
        o.add("recettes", list);
        return o.toString();
    }

    public static List<Recipe> fromJson(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            List<Recipe> out = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("recettes")) {
                Recipe r = Recipe.fromJson(e.getAsJsonObject());
                if (r == null || ids.contains(r.id()) || out.size() >= MAX_RECIPES) continue;
                ids.add(r.id());
                out.add(r);
            }
            return List.copyOf(out);
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : recettes illisibles", e);
            return List.of();
        }
    }

    // ---- sauvegarde ----

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_recettes");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            data.json = tag.getString("Recettes");
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Recettes", json);
            return tag;
        }
    }

    // ---- réseau ----

    /** Serveur → client : toutes les recettes. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "recettes_liste"));
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les recettes. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "recettes_actualiser"));
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            current = fromJson(p.json());
            listener.run();
        }));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, Recipes::handleSave);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les recettes."), true);
                return;
            }
            current = fromJson(payload.json());
            String json = toJson(current);
            Data data = Data.get(player.server);
            data.json = json;
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les recettes ({})", player.getGameProfile().getName(), current.size());
            PacketDistributor.sendToAllPlayers(new AllPayload(json));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = List.of();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new AllPayload(toJson(current)));
        }
    }
}

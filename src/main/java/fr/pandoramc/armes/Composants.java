package fr.pandoramc.armes;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Recettes de la machine à composants : chaque pièce d'arme (item), ce qu'il faut pour la fabriquer, combien on en obtient
 * et le temps de travail. Réglées dans F6 › Systèmes › Craft › Craft Composant, gardées dans la sauvegarde. Le travail lui-même
 * (qui est à la machine, fin du travail, objets pris et donnés) est dans {@link Usinage}.
 */
public final class Composants {
    public static final int MAX_RECETTES = 128, MAX_INGREDIENTS = 9, MAX_NOMBRE = 64, MIN_TEMPS = 1, MAX_TEMPS = 600;

    /** Un item et sa quantité. */
    public record Ingredient(String item, int nombre) {
    }

    /** {@code item} : la pièce fabriquée (sert aussi d'identifiant) ; {@code temps} : secondes de travail. */
    public record Recette(String item, int nombre, int temps, List<Ingredient> ingredients) {
    }

    private static volatile List<Recette> recettes = defaults();

    /** Côté client, branchés par l'interface. */
    public static final List<Runnable> LISTENERS = new ArrayList<>();
    public static Consumer<BlockPos> opener = p -> {};

    private Composants() {
    }

    public static List<Recette> recettes() {
        return recettes;
    }

    public static Recette recette(String item) {
        for (Recette r : recettes) if (r.item().equals(item)) return r;
        return null;
    }

    /** L'item de cet identifiant (vide s'il n'existe pas ou plus). */
    public static ItemStack stack(String id, int nombre) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        var item = rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
        return item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item, nombre);
    }

    /** Combien d'exemplaires de cet item le joueur a sur lui (les 36 cases, comme à l'établi). */
    public static int compte(Player player, String item) {
        int n = 0;
        Inventory inv = player.getInventory();
        for (int i = 0; i < 36; i++) if (!inv.getItem(i).isEmpty() && Armurerie.itemId(inv.getItem(i)).equals(item)) n += inv.getItem(i).getCount();
        return n;
    }

    /** Combien d'objets manquent au joueur pour cette recette. */
    public static int manque(Player player, Recette r) {
        int n = 0;
        for (Ingredient i : r.ingredients()) n += Math.max(0, i.nombre() - compte(player, i.item()));
        return n;
    }

    /** Retire les ingrédients ; à n'appeler que si rien ne manque. */
    public static void prendre(ServerPlayer player, Recette r) {
        Inventory inv = player.getInventory();
        for (Ingredient i : r.ingredients()) {
            int reste = i.nombre();
            for (int k = 0; k < 36 && reste > 0; k++) {
                ItemStack s = inv.getItem(k);
                if (s.isEmpty() || !Armurerie.itemId(s).equals(i.item())) continue;
                int n = Math.min(reste, s.getCount());
                s.shrink(n);
                reste -= n;
            }
        }
        inv.setChanged();
    }

    // ---- recettes de base ----

    private static Recette r(String item, int temps, Object... ing) {
        List<Ingredient> l = new ArrayList<>();
        for (int i = 0; i < ing.length; i += 2) l.add(new Ingredient("pandoramc:" + ing[i], (Integer) ing[i + 1]));
        return new Recette("pandoramc:" + item, 1, temps, List.copyOf(l));
    }

    /** Toutes les pièces d'armes du mod. */
    public static List<Recette> defaults() {
        return List.of(
                r("carcasse_d_arme", 16, "tole_d_acier", 2, "plaque_de_fer", 1, "vis", 2),
                r("glissiere", 14, "tole_d_acier", 2, "ressort", 1),
                r("canon_d_arme", 16, "tuyau_en_metal", 1, "plaque_de_fer", 1),
                r("canon_de_pistolet", 12, "tuyau_en_metal", 1, "chute_de_tole", 1),
                r("canon_long", 20, "tuyau_en_metal", 2, "plaque_de_fer", 1),
                r("mecanisme_de_detente", 12, "chute_de_tole", 1, "ressort", 2, "engrenage", 1),
                r("chien_d_arme", 8, "chute_de_tole", 1, "ressort", 1),
                r("arretoir_et_surete", 8, "chute_de_tole", 1, "ressort", 1, "vis", 1),
                r("organes_de_visee", 8, "chute_de_tole", 1, "vis", 2),
                r("barillet", 14, "plaque_de_fer", 1, "roulement_a_billes", 1),
                r("culasse_a_verrou", 14, "plaque_de_fer", 1, "tuyau_en_metal", 1, "ressort", 1),
                r("poignee_d_arme", 10, "planche", 1, "vis", 2),
                r("garde_main", 10, "planche", 1, "vis", 2),
                r("crosse_d_arme", 12, "planche", 2, "vis", 2),
                r("crosse_en_bois", 12, "planche", 2, "vis", 2),
                r("pompe_de_fusil", 10, "planche", 1, "tuyau_en_metal", 1),
                r("chargeur_vide", 10, "chute_de_tole", 2, "ressort", 1),
                r("chargeur_de_pistolet", 10, "chute_de_tole", 2, "ressort", 1),
                r("boite_chargeur", 12, "tole_d_acier", 1, "chute_de_tole", 1, "ressort", 2),
                r("tube_magasin", 10, "tuyau_en_metal", 1, "ressort", 1),
                r("chargeur_ak", 12, "tole_d_acier", 1, "ressort", 1),
                r("crosse_ak", 12, "planche", 2, "plaque_de_fer", 1, "vis", 2),
                r("garde_main_ak", 10, "planche", 1, "chute_de_tole", 1, "vis", 2),
                r("tube_a_gaz", 10, "tuyau_en_metal", 1, "chute_de_tole", 1),
                r("couvre_culasse_ak", 12, "tole_d_acier", 1, "ressort", 1),
                r("bipied", 10, "tuyau_en_metal", 1, "vis", 2, "ressort", 1),
                r("tube_lance_roquettes", 20, "tuyau_en_metal", 3, "tole_d_acier", 2));
    }

    // ---- lecture / écriture (sauvegarde et réseau) ----

    public static CompoundTag write(List<Recette> list) {
        CompoundTag tag = new CompoundTag();
        ListTag out = new ListTag();
        for (Recette r : list) {
            CompoundTag rt = new CompoundTag();
            rt.putString("Item", r.item());
            rt.putInt("Nombre", r.nombre());
            rt.putInt("Temps", r.temps());
            ListTag il = new ListTag();
            for (Ingredient i : r.ingredients()) {
                CompoundTag it = new CompoundTag();
                it.putString("Item", i.item());
                it.putInt("Nombre", i.nombre());
                il.add(it);
            }
            rt.put("Ingredients", il);
            out.add(rt);
        }
        tag.put("Recettes", out);
        return tag;
    }

    /** Lit et nettoie : valeurs bornées, une seule recette par pièce, un même ingrédient une seule fois. */
    public static List<Recette> read(CompoundTag tag) {
        return read(tag, MAX_RECETTES);
    }

    public static List<Recette> read(CompoundTag tag, int max) {
        List<Recette> out = new ArrayList<>();
        Set<String> vus = new HashSet<>();
        ListTag list = tag.getList("Recettes", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && out.size() < max; i++) {
            CompoundTag rt = list.getCompound(i);
            String item = rt.getString("Item");
            if (ResourceLocation.tryParse(item) == null || item.isEmpty() || item.length() > 120 || !vus.add(item)) continue;
            List<Ingredient> ing = new ArrayList<>();
            Set<String> dedans = new HashSet<>();
            ListTag il = rt.getList("Ingredients", Tag.TAG_COMPOUND);
            for (int k = 0; k < il.size() && ing.size() < MAX_INGREDIENTS; k++) {
                String id = il.getCompound(k).getString("Item");
                if (id.isEmpty() || id.length() > 120 || ResourceLocation.tryParse(id) == null || !dedans.add(id)) continue;
                ing.add(new Ingredient(id, Math.clamp(il.getCompound(k).getInt("Nombre"), 1, MAX_NOMBRE)));
            }
            out.add(new Recette(item, Math.clamp(rt.getInt("Nombre"), 1, MAX_NOMBRE), Math.clamp(rt.getInt("Temps"), MIN_TEMPS, MAX_TEMPS), List.copyOf(ing)));
        }
        return List.copyOf(out);
    }

    public static final class Data extends SavedData {
        private static final String NAME = "pandoramc_composants";
        private CompoundTag tag = new CompoundTag();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), NAME);
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            d.tag = tag.copy();
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.merge(this.tag);
            return tag;
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        CompoundTag tag = Data.get(event.getServer()).tag;
        recettes = tag.contains("Recettes") ? read(tag) : defaults();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        recettes = defaults();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new StatePayload(write(recettes)));
    }

    static void open(ServerPlayer player, BlockPos pos) {
        PacketDistributor.sendToPlayer(player, new OpenPayload(pos));
    }

    // ---- réseau ----

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String nom) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, nom));
    }

    /** Serveur → client : toutes les recettes. */
    public record StatePayload(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = Composants.type("composants");
        public static final StreamCodec<FriendlyByteBuf, StatePayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, StatePayload::tag, StatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : ouvre l'écran de cette machine. */
    public record OpenPayload(BlockPos pos) implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = Composants.type("composants_ouvrir");
        public static final StreamCodec<FriendlyByteBuf, OpenPayload> STREAM_CODEC =
                StreamCodec.composite(BlockPos.STREAM_CODEC, OpenPayload::pos, OpenPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur (admin) : remplace toutes les recettes. */
    public record EditPayload(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<EditPayload> TYPE = Composants.type("composants_modifier");
        public static final StreamCodec<FriendlyByteBuf, EditPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, EditPayload::tag, EditPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1");
        r.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            recettes = read(p.tag());
            LISTENERS.forEach(Runnable::run);
        }));
        r.playToClient(OpenPayload.TYPE, OpenPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p.pos())));
        r.playToServer(EditPayload.TYPE, EditPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les composants."), true);
                return;
            }
            recettes = read(p.tag());
            Data d = Data.get(player.server);
            d.tag = write(recettes);
            d.setDirty();
            PacketDistributor.sendToAllPlayers(new StatePayload(write(recettes)));
        }));
        Usinage.registerPayloads(r);
    }
}

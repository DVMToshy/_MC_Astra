package fr.pandoramc.atelier;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.ambiance.AmbianceBlock;
import fr.pandoramc.armes.Composants;
import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.content.ItemEditsNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Crafts des tables par métier et des forges : un {@link Dossier} de recettes par table (les 4 forges partagent le leur), réglé
 * dans F6 › Systèmes › Craft et gardé dans la sauvegarde. Un bloc choisit son dossier avec le champ "atelier" de son JSON.
 * Tout est décidé par le serveur : place du joueur, ingrédients, temps de travail ; rien n'est pris avant la fin.
 */
public final class Atelier {
    /** {@code bloc} : la table montrée en icône dans F6 ; {@code son} : ce qu'on entend pendant le travail. */
    public enum Dossier {
        FORTUNE("Table de fortune", "table_de_fortune", "Assembler", SoundEvents.WOOD_HIT),
        MUNITIONS("Table à munitions", "table_a_munitions", "Sertir", SoundEvents.LEVER_CLICK),
        MENUISIER("Établi de menuisier", "etabli_menuisier", "Tailler", SoundEvents.AXE_STRIP),
        COUTURE("Table de couture", "table_de_couture", "Coudre", SoundEvents.WOOL_HIT),
        PHARMACIE("Table de pharmacie", "table_de_pharmacie", "Préparer", SoundEvents.BOTTLE_FILL),
        ELECTRONIQUE("Établi d'électronicien", "etabli_electronique", "Souder", SoundEvents.REDSTONE_TORCH_BURNOUT),
        MECANICIEN("Établi de mécanicien", "etabli_mecanicien", "Monter", SoundEvents.CHAIN_PLACE),
        FORGE("Forge", "forge_four", "Forger", SoundEvents.ANVIL_PLACE);

        public final String nom, bloc, action;
        final SoundEvent son;

        Dossier(String nom, String bloc, String action, SoundEvent son) {
            this.nom = nom;
            this.bloc = bloc;
            this.action = action;
            this.son = son;
        }

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        /** Le dossier de cet identifiant, ou null. */
        public static Dossier de(String id) {
            for (Dossier d : values()) if (d.id().equals(id)) return d;
            return null;
        }
    }

    private record Travail(ServerLevel level, BlockPos pos, Dossier dossier, String item, int debut, int duree) {}

    private static final int COUP = 9;

    private static volatile Map<Dossier, List<Recette>> recettes = Map.of();
    private static final Map<UUID, Travail> TRAVAUX = new HashMap<>();

    /** Côté client, branchés par l'interface. */
    public static final List<Runnable> LISTENERS = new ArrayList<>();
    public static BiConsumer<BlockPos, Dossier> opener = (p, d) -> {};
    public static Consumer<ResultPayload> onResult = p -> {};

    private Atelier() {}

    public static List<Recette> recettes(Dossier d) {
        return recettes.getOrDefault(d, List.of());
    }

    private static Recette recette(Dossier d, String item) {
        for (Recette r : recettes(d)) if (r.item().equals(item)) return r;
        return null;
    }

    // ---- sauvegarde ----

    private static CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        recettes.forEach((d, l) -> tag.put(d.id(), Composants.write(l)));
        return tag;
    }

    private static Map<Dossier, List<Recette>> read(CompoundTag tag) {
        Map<Dossier, List<Recette>> out = new EnumMap<>(Dossier.class);
        for (Dossier d : Dossier.values()) if (tag.contains(d.id())) out.put(d, Composants.read(tag.getCompound(d.id())));
        return out;
    }

    public static final class Data extends SavedData {
        private static final String NAME = "pandoramc_ateliers";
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
        recettes = read(Data.get(event.getServer()).tag);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        recettes = Map.of();
        TRAVAUX.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new StatePayload(write()));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        TRAVAUX.remove(event.getEntity().getUUID());
    }

    // ---- travail ----

    public static void ouvrir(ServerPlayer player, BlockPos pos, Dossier d) {
        PacketDistributor.sendToPlayer(player, new OpenPayload(pos, d.id()));
    }

    private static void refuse(ServerPlayer player, String text) {
        PacketDistributor.sendToPlayer(player, new ResultPayload(false, text));
    }

    /** Le dossier de la table où se tient le joueur, ou null (trop loin, plus de table). */
    private static Dossier table(ServerPlayer player, BlockPos pos) {
        if (!player.isAlive() || player.isSpectator() || player.distanceToSqr(pos.getCenter()) > 30) return null;
        return player.level().getBlockState(pos).getBlock() instanceof AmbianceBlock b ? b.atelier() : null;
    }

    private static void commencer(ServerPlayer player, BlockPos pos, String item) {
        if (TRAVAUX.containsKey(player.getUUID())) return;
        Dossier d = table(player, pos);
        Recette r = d == null ? null : recette(d, item);
        if (d == null) refuse(player, "Rapproche-toi de la table.");
        else if (r == null || Composants.stack(r.item(), 1).isEmpty()) refuse(player, "Cette recette n'existe plus.");
        else if (TRAVAUX.values().stream().anyMatch(t -> t.level() == player.level() && t.pos().equals(pos))) refuse(player, "Quelqu'un travaille déjà ici.");
        else if (Composants.manque(player, r) > 0) refuse(player, "Il te manque des ingrédients.");
        else TRAVAUX.put(player.getUUID(), new Travail(player.serverLevel(), pos, d, item, player.server.getTickCount(), r.temps() * 20));
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Travail t = TRAVAUX.get(player.getUUID());
        if (t == null) return;
        if (player.level() != t.level() || table(player, t.pos()) != t.dossier()) {
            TRAVAUX.remove(player.getUUID());
            refuse(player, "Travail interrompu : tu gardes tes ingrédients.");
            return;
        }
        int ecoule = player.server.getTickCount() - t.debut();
        if (ecoule >= t.duree()) finir(player, t);
        else if (ecoule % COUP == 0) {
            // les autres joueurs voient les gestes et entendent le travail
            player.swing(InteractionHand.MAIN_HAND, true);
            t.level().playSound(null, t.pos(), t.dossier().son, SoundSource.BLOCKS, t.dossier() == Dossier.FORGE ? 0.25F : 0.5F, 0.9F + player.getRandom().nextFloat() * 0.3F);
        }
    }

    /** Temps écoulé : les ingrédients sont pris et l'objet donné. */
    private static void finir(ServerPlayer player, Travail t) {
        TRAVAUX.remove(player.getUUID());
        Recette r = recette(t.dossier(), t.item());
        ItemStack objet = r == null ? ItemStack.EMPTY : Composants.stack(r.item(), r.nombre());
        if (objet.isEmpty() || Composants.manque(player, r) > 0) {
            refuse(player, objet.isEmpty() ? "Cette recette n'existe plus." : "Il te manque des ingrédients.");
            return;
        }
        Composants.prendre(player, r);
        String nom = (r.nombre() > 1 ? r.nombre() + " × " : "") + objet.getHoverName().getString();
        while (!objet.isEmpty()) player.getInventory().placeItemBackInInventory(objet.split(objet.getMaxStackSize()));
        t.level().playSound(null, t.pos(), SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.6F, 0.8F);
        PacketDistributor.sendToPlayer(player, new ResultPayload(true, nom));
    }

    // ---- réseau ----

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String nom) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, nom));
    }

    /** Serveur → client : les recettes de tous les dossiers. */
    public record StatePayload(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = Atelier.type("ateliers");
        public static final StreamCodec<FriendlyByteBuf, StatePayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, StatePayload::tag, StatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : ouvre l'écran de cette table. */
    public record OpenPayload(BlockPos pos, String dossier) implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = Atelier.type("atelier_ouvrir");
        public static final StreamCodec<FriendlyByteBuf, OpenPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OpenPayload::pos, ByteBufCodecs.stringUtf8(32), OpenPayload::dossier, OpenPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : fabrique cet objet ; {@code item} vide = arrête. */
    public record ActionPayload(BlockPos pos, String item) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = Atelier.type("atelier_action");
        public static final StreamCodec<FriendlyByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ActionPayload::pos, ByteBufCodecs.stringUtf8(120), ActionPayload::item, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : objet obtenu ({@code text} = son nom), ou refus et sa raison. */
    public record ResultPayload(boolean ok, String text) implements CustomPacketPayload {
        public static final Type<ResultPayload> TYPE = Atelier.type("atelier_resultat");
        public static final StreamCodec<FriendlyByteBuf, ResultPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, ResultPayload::ok, ByteBufCodecs.stringUtf8(256), ResultPayload::text, ResultPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur (admin) : remplace les recettes d'un seul dossier. */
    public record EditPayload(String dossier, CompoundTag tag) implements CustomPacketPayload {
        public static final Type<EditPayload> TYPE = Atelier.type("atelier_modifier");
        public static final StreamCodec<FriendlyByteBuf, EditPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), EditPayload::dossier, ByteBufCodecs.COMPOUND_TAG, EditPayload::tag, EditPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1");
        r.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            recettes = read(p.tag());
            List.copyOf(LISTENERS).forEach(Runnable::run);
        }));
        r.playToClient(OpenPayload.TYPE, OpenPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Dossier d = Dossier.de(p.dossier());
            if (d != null) opener.accept(p.pos(), d);
        }));
        r.playToClient(ResultPayload.TYPE, ResultPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> onResult.accept(p)));
        r.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (p.item().isEmpty()) TRAVAUX.remove(player.getUUID());
            else commencer(player, p.pos().immutable(), p.item());
        }));
        r.playToServer(EditPayload.TYPE, EditPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            Dossier d = Dossier.de(p.dossier());
            if (d == null) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les crafts."), true);
                return;
            }
            Map<Dossier, List<Recette>> m = new EnumMap<>(Dossier.class);
            m.putAll(recettes);
            m.put(d, Composants.read(p.tag()));
            recettes = m;
            Data data = Data.get(player.server);
            data.tag = write();
            data.setDirty();
            PacketDistributor.sendToAllPlayers(new StatePayload(write()));
        }));
    }
}

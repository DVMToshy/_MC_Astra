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
import fr.pandoramc.armes.Montage;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Crafts des tables par métier et des forges : un {@link Dossier} de recettes par table (les 3 forges partagent le leur), réglé
 * dans F6 › Systèmes › Craft et gardé dans la sauvegarde. Un bloc choisit son dossier avec le champ "atelier" de son JSON.
 * Fabriquer = poser les ingrédients à leur place puis réussir les gestes du métier (joués dans client.Fabrication ; à la forge,
 * les étapes de {@link Forge}, aux autres tables celles de {@link Etapes}) ; à trop d'erreurs, c'est raté et un ingrédient est perdu. Le serveur garde l'avancée, vérifie la place du joueur, les
 * ingrédients et le temps minimum de la recette, et montre le travail à ceux qui voient le joueur (client.AtelierClient).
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

        /** Gestes réussis pour finir un objet, et erreurs qui le ratent. */
        public int coups() {
            return this == FORGE ? Forge.COUPS : Etapes.de(this).isEmpty() ? COUPS : Etapes.coups(this);
        }

        public int erreurs() {
            return this == FORGE || !Etapes.de(this).isEmpty() ? Forge.ERREURS : ERREURS;
        }

        /** Le dossier de cet identifiant, ou null. */
        public static Dossier de(String id) {
            for (Dossier d : values()) if (d.id().equals(id)) return d;
            return null;
        }
    }

    /** Gestes et erreurs des tables sans étapes ({@link Etapes}, {@link Forge}). */
    public static final int COUPS = 4, ERREURS = 3;
    /** Ce que fait le joueur : il pose les ingrédients, travaille, montre l'objet fini, ou plus rien. */
    public static final int POSE = 0, TRAVAIL = 1, FINAL = 2, FIN = 3;
    /** Messages du joueur : un ingrédient posé, un geste réussi, une erreur. */
    public static final int POSER = 0, REUSSI = 1, ERREUR = 2;

    /** {@code posees} : un bit par ingrédient posé. */
    private record Travail(ServerLevel level, BlockPos pos, Dossier dossier, String item, int nombre, int debut, int duree, int posees, int coups, int erreurs) {
        Travail avec(int posees, int coups, int erreurs) {
            return new Travail(level, pos, dossier, item, nombre, debut, duree, posees, coups, erreurs);
        }

        boolean pose() {
            return posees == (1 << nombre) - 1;
        }
    }

    private static volatile Map<Dossier, List<Recette>> recettes = Map.of();
    private static final Map<UUID, Travail> TRAVAUX = new HashMap<>();

    /** Côté client, branchés par l'interface. */
    public static final List<Runnable> LISTENERS = new ArrayList<>();
    public static BiConsumer<BlockPos, Dossier> opener = (p, d) -> {};
    public static Consumer<ResultPayload> onResult = p -> {};
    public static Consumer<VuePayload> onVue = p -> {};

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

    /** Ajoute une recette de départ, une seule fois par monde : un admin peut ensuite la changer ou la supprimer au F6. */
    private static void proposer(Data data, String cle, Dossier d, Recette r) {
        if (data.tag.getBoolean(cle)) return;
        if (recette(d, r.item()) == null) {
            Map<Dossier, List<Recette>> m = new EnumMap<>(Dossier.class);
            m.putAll(recettes);
            List<Recette> l = new ArrayList<>(recettes(d));
            l.add(r);
            m.put(d, List.copyOf(l));
            recettes = m;
            data.tag = data.tag.copy().merge(write());
        }
        data.tag.putBoolean(cle, true);
        data.setDirty();
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        Data data = Data.get(event.getServer());
        recettes = read(data.tag);
        proposer(data, "TuyauPropose", Dossier.MECANICIEN, new Recette("pandoramc:tuyau_d_arrosage", 8, 8,
                List.of(new Composants.Ingredient("pandoramc:tuyau_en_metal", 1), new Composants.Ingredient("pandoramc:tuyau_en_caoutchouc", 1))));
        proposer(data, "RaccordPropose", Dossier.MECANICIEN, new Recette("pandoramc:raccord_de_tuyaux", 2, 6,
                List.of(new Composants.Ingredient("pandoramc:tuyau_en_metal", 1), new Composants.Ingredient("pandoramc:ecrous", 1))));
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
        else {
            TRAVAUX.put(player.getUUID(), new Travail(player.serverLevel(), pos, d, item, r.ingredients().size(), player.server.getTickCount(), r.temps() * 20, 0, 0, 0));
            BlockState state = player.level().getBlockState(pos);
            if (state.getBlock() instanceof AmbianceBlock b) Montage.placer(player, state, AmbianceBlock.point(pos, state, poste(b), 0, -5.8));
            montrer(player);
        }
    }

    /** Où l'on travaille sur la largeur de la table, en pixels du modèle : au milieu, mais devant l'enclume pour les forges. */
    public static double poste(AmbianceBlock b) {
        return b.atelier() == Dossier.FORGE ? -8 : b.reglages().devant()[0];
    }

    /** Arrêt sans rien perdre : fermeture de l'écran, bouton Arrêter, joueur éloigné. */
    private static void arreter(ServerPlayer player) {
        if (TRAVAUX.remove(player.getUUID()) != null) montrer(player);
    }

    private static VuePayload vue(ServerPlayer player) {
        Travail t = TRAVAUX.get(player.getUUID());
        return t == null ? new VuePayload(player.getId(), BlockPos.ZERO, "", "", FIN, 0, 0)
                : new VuePayload(player.getId(), t.pos(), t.dossier().id(), t.item(), t.pose() ? TRAVAIL : POSE, t.posees(), t.coups());
    }

    /** Envoie ce que fait ce joueur à lui et à tous ceux qui le voient. */
    private static void montrer(ServerPlayer player) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, vue(player));
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer && TRAVAUX.containsKey(target.getUUID()))
            PacketDistributor.sendToPlayer(viewer, vue(target));
    }

    private static void geste(ServerPlayer player, int type, int piece) {
        Travail t = TRAVAUX.get(player.getUUID());
        if (t == null || t.coups() >= t.dossier().coups()) return;
        if (type == POSER) {
            if (piece < 0 || piece >= t.nombre() || (t.posees() >> piece & 1) != 0) return;
            t = t.avec(t.posees() | 1 << piece, t.coups(), t.erreurs());
        } else if (type == REUSSI) {
            if (!t.pose()) return;
            float hasard = 0.9F + player.getRandom().nextFloat() * 0.3F;
            if (t.dossier() == Dossier.FORGE) {
                Forge f = Forge.etape(t.coups());
                t.level().playSound(null, t.pos(), f.son, SoundSource.BLOCKS, f.volume, f.ton * hasard);
            } else if (!Etapes.de(t.dossier()).isEmpty()) {
                Etapes.Etape e = Etapes.de(t.dossier()).get(Etapes.rang(t.dossier(), t.coups()));
                t.level().playSound(null, t.pos(), e.son(), SoundSource.BLOCKS, e.volume(), e.ton() * hasard);
            } else t.level().playSound(null, t.pos(), t.dossier().son, SoundSource.BLOCKS, 0.7F, hasard);
            t = t.avec(t.posees(), t.coups() + 1, t.erreurs());
        } else if (type == ERREUR) {
            t = t.avec(t.posees(), t.coups(), t.erreurs() + 1);
            if (t.erreurs() >= t.dossier().erreurs()) {
                rater(player, t);
                return;
            }
        } else return;
        TRAVAUX.put(player.getUUID(), t);
        if (type != ERREUR) montrer(player);
    }

    /** Trop d'erreurs : un exemplaire d'un ingrédient au hasard est perdu, le reste est gardé. */
    private static void rater(ServerPlayer player, Travail t) {
        TRAVAUX.remove(player.getUUID());
        montrer(player);
        t.level().playSound(null, t.pos(), SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.6F, 0.8F);
        Recette r = recette(t.dossier(), t.item());
        List<Composants.Ingredient> la = r == null ? List.of() : r.ingredients().stream().filter(i -> Composants.compte(player, i.item()) > 0).toList();
        if (la.isEmpty()) {
            refuse(player, "Raté !");
            return;
        }
        String perdu = la.get(player.getRandom().nextInt(la.size())).item();
        String nom = Composants.stack(perdu, 1).getHoverName().getString();
        Composants.prendre(player, new Recette(r.item(), r.nombre(), r.temps(), List.of(new Composants.Ingredient(perdu, 1))));
        refuse(player, "Raté ! Tu perds : " + nom);
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Travail t = TRAVAUX.get(player.getUUID());
        if (t == null) return;
        if (player.level() != t.level() || table(player, t.pos()) != t.dossier()) {
            arreter(player);
            refuse(player, "Travail interrompu : tu gardes tes ingrédients.");
            return;
        }
        if (t.coups() >= t.dossier().coups() && player.server.getTickCount() - t.debut() >= t.duree()) finir(player, t);
    }

    /** Tous les gestes réussis et le temps écoulé : les ingrédients sont pris et l'objet donné. */
    private static void finir(ServerPlayer player, Travail t) {
        TRAVAUX.remove(player.getUUID());
        Recette r = recette(t.dossier(), t.item());
        ItemStack objet = r == null ? ItemStack.EMPTY : Composants.stack(r.item(), r.nombre());
        if (objet.isEmpty() || Composants.manque(player, r) > 0) {
            refuse(player, objet.isEmpty() ? "Cette recette n'existe plus." : "Il te manque des ingrédients.");
            montrer(player);
            return;
        }
        Composants.prendre(player, r);
        String nom = (r.nombre() > 1 ? r.nombre() + " × " : "") + objet.getHoverName().getString();
        while (!objet.isEmpty()) player.getInventory().placeItemBackInInventory(objet.split(objet.getMaxStackSize()));
        t.level().playSound(null, t.pos(), SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.6F, 0.8F);
        PacketDistributor.sendToPlayer(player, new ResultPayload(true, nom));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new VuePayload(player.getId(), t.pos(), t.dossier().id(), t.item(), FINAL, 0, t.dossier().coups()));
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

    /** Client → serveur : {@link #POSER} (l'ingrédient {@code piece}), {@link #REUSSI} ou {@link #ERREUR}. */
    public record GestePayload(int geste, int piece) implements CustomPacketPayload {
        public static final Type<GestePayload> TYPE = Atelier.type("atelier_geste");
        public static final StreamCodec<FriendlyByteBuf, GestePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, GestePayload::geste, ByteBufCodecs.VAR_INT, GestePayload::piece, GestePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → clients : ce que fait ce joueur à la table ({@code phase} FIN = plus rien). */
    public record VuePayload(int entity, BlockPos pos, String dossier, String item, int phase, int posees, int coups) implements CustomPacketPayload {
        public static final Type<VuePayload> TYPE = Atelier.type("atelier_vue");
        public static final StreamCodec<FriendlyByteBuf, VuePayload> STREAM_CODEC = StreamCodec.of((b, p) -> {
            b.writeVarInt(p.entity());
            b.writeBlockPos(p.pos());
            b.writeUtf(p.dossier(), 32);
            b.writeUtf(p.item(), 120);
            b.writeVarInt(p.phase());
            b.writeVarInt(p.posees());
            b.writeVarInt(p.coups());
        }, b -> new VuePayload(b.readVarInt(), b.readBlockPos(), b.readUtf(32), b.readUtf(120), b.readVarInt(), b.readVarInt(), b.readVarInt()));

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
        r.playToClient(VuePayload.TYPE, VuePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> onVue.accept(p)));
        r.playToServer(GestePayload.TYPE, GestePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) geste(player, p.geste(), p.piece());
        }));
        r.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (p.item().isEmpty()) arreter(player);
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
            data.tag = data.tag.copy().merge(write());
            data.setDirty();
            PacketDistributor.sendToAllPlayers(new StatePayload(write()));
        }));
    }
}

package fr.pandoramc.labo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.generateur.Comptes;
import fr.pandoramc.labo.LaboReglages.Cle;
import fr.pandoramc.labo.LaboReglages.Objet;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Parcours des champignons lumineux : sécher, ensacher, broyer, mélanger, presser, distiller. Produits, plantes et effets inventés.
 * Le mini-jeu se joue côté client ; le serveur réserve la machine, vérifie la distance, le courant et le temps, et donne le résultat.
 */
public final class Labo {
    public static final String FRAIS = "chapeau_de_lampion", HUMIDE = "chapeau_humide", SECHE = "chapeau_seche", POUDRE = "poudre_lumineuse",
            MELANGE = "melange_lumineux", PASTILLE = "pastille_lumineuse", FIOLE = "fiole_lumineuse", SACHET = "sachet_vide", SACHET_PLEIN = "sachet_seche",
            VENTILATEUR = "ventilateur", TUYAU = "tuyau_en_metal", RUBAN = "ruban_adhesif";

    /** Étapes d'un geste, dans les messages : préparation, machine lancée, fin, joueur parti. */
    public static final int PREPARE = 0, MARCHE = 1, FINI = 2, QUITTE = 3;

    private static final List<DeferredBlock<? extends Block>> MACHINES = new ArrayList<>();
    private static final Set<ResourceLocation> TABLES = new HashSet<>();

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LaboBlockEntity>> MACHINE =
            BLOCK_ENTITIES.register("labo", () -> BlockEntityType.Builder.of(LaboBlockEntity::new,
                    MACHINES.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);
    /** Mélanges dont le joueur connaît la couleur (gardés à la mort). */
    public static final Supplier<AttachmentType<List<String>>> MELANGES = ATTACHMENTS.register("labo_melanges",
            () -> AttachmentType.<List<String>>builder(() -> List.of()).serialize(Codec.STRING.listOf()).copyOnDeath().build());

    /** Côté client : ouvre le mini-jeu, montre le geste d'un autre, pose une nappe, ambiance d'une machine (branchés par LaboClient). */
    public static Consumer<Ouvre> ouvreur = p -> {};
    public static Consumer<Vue> spectateur = p -> {};
    public static Consumer<Nappes.Pose> nappeur = p -> {};
    public static Consumer<LaboBlockEntity> ambiance = b -> {};
    public static Runnable coupeur = () -> {};

    private Labo() {}

    public static void addMachine(DeferredBlock<? extends Block> block) {
        MACHINES.add(block);
    }

    /** Bloc sur lequel on remplit les sachets ({@code "ensachage": true}). */
    public static void addTable(String id) {
        TABLES.add(rl(id));
    }

    private static ResourceLocation rl(String id) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id);
    }

    public static Item item(String id) {
        return BuiltInRegistries.ITEM.get(rl(id));
    }

    public static boolean est(ItemStack s, String id) {
        return !s.isEmpty() && s.is(item(id));
    }

    /** Première pile qui convient dans l'inventaire ; vide sinon. */
    static ItemStack chercher(ServerPlayer p, Predicate<ItemStack> convient) {
        for (ItemStack s : p.getInventory().items) if (!s.isEmpty() && convient.test(s)) return s;
        return ItemStack.EMPTY;
    }

    public static String cle(List<String> effets) {
        return effets.isEmpty() ? Effet.LUEUR.id() : String.join("+", new TreeSet<>(effets));
    }

    /** Le joueur connaît maintenant la couleur de ce mélange ; vrai si c'est nouveau. */
    static boolean apprendre(ServerPlayer p, List<String> effets) {
        List<String> deja = p.getData(MELANGES);
        if (deja.contains(cle(effets))) return false;
        List<String> plus = new ArrayList<>(deja);
        plus.add(cle(effets));
        p.setData(MELANGES, List.copyOf(plus));
        return true;
    }

    /** Motif demandé, vérifié : le signe est toujours celui de la faction du joueur. */
    static String motif(ServerPlayer p, String motif) {
        if (motif.equals("oeil")) return motif;
        if (motif.equals("signe")) {
            var f = Comptes.appartenance(p.server, p.getUUID().toString());
            if (f != null) return "signe:" + f.nom();
        }
        return "etoile";
    }

    // ---- réseau ----

    /** Serveur → client : à toi de jouer. {@code cible} : couleur connue du mélange (0 à 1), -1 s'il faut deviner. {@code signe} : nom de la faction, ou vide. */
    public record Ouvre(BlockPos pos, int machine, float cible, String signe, List<String> connus) implements CustomPacketPayload {
        public static final Type<Ouvre> TYPE = new Type<>(rl("labo_ouvre"));
        public static final StreamCodec<ByteBuf, Ouvre> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Ouvre::pos, ByteBufCodecs.VAR_INT, Ouvre::machine,
                ByteBufCodecs.FLOAT, Ouvre::cible, ByteBufCodecs.STRING_UTF8, Ouvre::signe, ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(64)), Ouvre::connus, Ouvre::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur, plusieurs fois par seconde : où en est le geste. */
    public record Pas(BlockPos pos, int etape, float angle, float avance, float force) implements CustomPacketPayload {
        public static final Type<Pas> TYPE = new Type<>(rl("labo_pas"));
        public static final StreamCodec<ByteBuf, Pas> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Pas::pos, ByteBufCodecs.VAR_INT, Pas::etape,
                ByteBufCodecs.FLOAT, Pas::angle, ByteBufCodecs.FLOAT, Pas::avance, ByteBufCodecs.FLOAT, Pas::force, Pas::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → clients autour : le geste d'un joueur. */
    public record Vue(int joueur, BlockPos pos, int etape, float angle, float avance, float force) implements CustomPacketPayload {
        public static final Type<Vue> TYPE = new Type<>(rl("labo_vue"));
        public static final StreamCodec<ByteBuf, Vue> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Vue::joueur, BlockPos.STREAM_CODEC, Vue::pos,
                ByteBufCodecs.VAR_INT, Vue::etape, ByteBufCodecs.FLOAT, Vue::angle, ByteBufCodecs.FLOAT, Vue::avance, ByteBufCodecs.FLOAT, Vue::force, Vue::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le geste est fini. */
    public record Fin(BlockPos pos, int note, int detail, String motif) implements CustomPacketPayload {
        public static final Type<Fin> TYPE = new Type<>(rl("labo_fin"));
        public static final StreamCodec<ByteBuf, Fin> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Fin::pos, ByteBufCodecs.VAR_INT, Fin::note,
                ByteBufCodecs.VAR_INT, Fin::detail, ByteBufCodecs.stringUtf8(16), Fin::motif, Fin::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : plus de courant, le geste s'arrête. */
    public record Coupure(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Coupure> TYPE = new Type<>(rl("labo_coupure"));
        public static final StreamCodec<ByteBuf, Coupure> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Coupure::pos, Coupure::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur demande un exemplaire de chaque qualité, pour régler les prix d'un marchand. */
    public record Echantillons(String produit) implements CustomPacketPayload {
        public static final Type<Echantillons> TYPE = new Type<>(rl("labo_echantillons"));
        public static final StreamCodec<ByteBuf, Echantillons> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(120), Echantillons::produit, Echantillons::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(IEventBus bus) {
        Trip.init();
        GuideLabo.init();
        BLOCK_ENTITIES.register(bus);
        ATTACHMENTS.register(bus);
        Lot.COMPONENTS.register(bus);
        bus.addListener(Labo::payloads);
        bus.addListener(LaboReglages::register);
        bus.addListener(Trip::payloads);
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(Ouvre.TYPE, Ouvre.STREAM_CODEC, (p, c) -> c.enqueueWork(() -> ouvreur.accept(p)));
        r.playToClient(Vue.TYPE, Vue.STREAM_CODEC, (p, c) -> c.enqueueWork(() -> spectateur.accept(p)));
        r.playToClient(Nappes.Pose.TYPE, Nappes.Pose.STREAM_CODEC, (p, c) -> c.enqueueWork(() -> nappeur.accept(p)));
        r.playToClient(Coupure.TYPE, Coupure.STREAM_CODEC, (p, c) -> c.enqueueWork(() -> coupeur.run()));
        r.playToServer(Pas.TYPE, Pas.STREAM_CODEC, Labo::pas);
        r.playToServer(Fin.TYPE, Fin.STREAM_CODEC, Labo::fin);
        r.playToServer(Echantillons.TYPE, Echantillons.STREAM_CODEC, Labo::echantillons);
    }

    static void ouvrir(ServerPlayer p, BlockPos pos, Machine m, float cible) {
        var f = Comptes.appartenance(p.server, p.getUUID().toString());
        List<String> connus = p.getData(MELANGES);
        PacketDistributor.sendToPlayer(p, new Ouvre(pos, m.ordinal(), cible, f == null ? "" : f.nom(), connus.subList(0, Math.min(64, connus.size()))));
    }

    static void montrer(ServerLevel level, ServerPlayer sauf, Vue v) {
        for (ServerPlayer p : level.getChunkSource().chunkMap.getPlayers(new net.minecraft.world.level.ChunkPos(v.pos()), false)) {
            if (p != sauf) PacketDistributor.sendToPlayer(p, v);
        }
    }

    private static void pas(Pas g, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer p) || !p.level().isLoaded(g.pos())) return;
            if (!(p.level().getBlockEntity(g.pos()) instanceof LaboBlockEntity be) || !be.tient(p)) return;
            if (!Float.isFinite(g.angle()) || !Float.isFinite(g.avance()) || !Float.isFinite(g.force())) return;
            if (!be.nouvelles(p, g)) {
                PacketDistributor.sendToPlayer(p, new Coupure(g.pos()));
                be.coupure(p);
                return;
            }
            if (g.etape() == QUITTE) return;
            montrer(p.serverLevel(), p, new Vue(p.getId(), g.pos(), g.etape(), g.angle(), Math.clamp(g.avance(), 0F, 1F), Math.clamp(g.force(), 0F, 1F)));
            if (g.force() > 0.3F && p.tickCount % 3 == 0) p.swing(InteractionHand.MAIN_HAND, false);
        });
    }

    private static void fin(Fin f, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer p) || !p.level().isLoaded(f.pos())) return;
            if (p.level().getBlockEntity(f.pos()) instanceof LaboBlockEntity be) {
                if (be.tient(p)) be.fin(p, f.note(), f.detail(), f.motif());
            } else if (table(p, f.pos()) && p.distanceToSqr(Vec3.atCenterOf(f.pos())) < LaboBlockEntity.PORTEE * LaboBlockEntity.PORTEE) {
                ensacher(p, f.note());
            }
        });
    }

    private static void echantillons(Echantillons e, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer p) || !ItemEditsNetwork.canEdit(p)) return;
            ResourceLocation id = ResourceLocation.tryParse(e.produit());
            if (id == null || !Objet.fini(e.produit())) return;
            for (Qualite q : Qualite.values()) {
                ItemStack s = new ItemStack(BuiltInRegistries.ITEM.get(id));
                s.set(Lot.TYPE.get(), Lot.of(q.note(), 5));
                if (!p.getInventory().add(s)) p.drop(s, false);
            }
        });
    }

    // ---- ensachage, sur la table de semis ----

    private static boolean table(ServerPlayer p, BlockPos pos) {
        return TABLES.contains(BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(pos).getBlock()));
    }

    @SubscribeEvent
    public static void onClicBloc(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !Objet.SACHET_VIDE.est(event.getItemStack())) return;
        if (!TABLES.contains(BuiltInRegistries.BLOCK.getKey(event.getLevel().getBlockState(event.getPos()).getBlock()))) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (!Machine.TABLE.active()) {
            p.displayClientMessage(Component.literal("L'ensachage est désactivé."), true);
            return;
        }
        if (seches(p) < Cle.SACHET_CHAPEAUX.val()) {
            p.displayClientMessage(Component.literal("Il te faut dans l'inventaire : ").append(Objet.SACHET_ENTREE.noms(" ou ")).append(" (" + seches(p) + "/" + Cle.SACHET_CHAPEAUX.val() + ")."), true);
            return;
        }
        ouvrir(p, event.getPos(), Machine.TABLE, -1);
    }

    private static int seches(ServerPlayer p) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (Objet.SACHET_ENTREE.est(s)) n += s.getCount();
        return n;
    }

    /** {@code note} : 3 parfait, 2 bords touchés, 1 mal fermé, 0 déchiré. */
    private static void ensacher(ServerPlayer p, int note) {
        ItemStack sachet = chercher(p, Objet.SACHET_VIDE::est);
        if (!Machine.TABLE.active() || sachet.isEmpty() || seches(p) < Cle.SACHET_CHAPEAUX.val()) return;
        sachet.shrink(1);
        if (note <= 0) {   // le sachet est perdu, pas les chapeaux
            p.level().playSound(null, p.blockPosition(), SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 0.8F, 0.6F);
            p.displayClientMessage(Component.literal("Le sachet s'est déchiré. Tu gardes ce que tu voulais mettre dedans."), true);
            return;
        }
        List<ItemStack> pris = new ArrayList<>();
        int reste = Cle.SACHET_CHAPEAUX.val();
        for (ItemStack s : p.getInventory().items) if (reste > 0 && Objet.SACHET_ENTREE.est(s)) {
            int n = Math.min(reste, s.getCount());
            pris.add(s.split(n));
            reste -= n;
        }
        ItemStack plein = Objet.SACHET_SORTIE.pile();
        Lot l = Lot.fusion(pris).plus(note >= 3 ? 3 : 2);
        if (note == 1) l = l.jusqua(p.level().getGameTime() + Cle.MAL_FERME.val() * 1200L, 0, true);
        plein.set(Lot.TYPE.get(), l);
        if (!p.getInventory().add(plein)) p.drop(plein, false);
        p.level().playSound(null, p.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 1.2F);
        p.displayClientMessage(Component.literal(note == 1 ? "Sachet mal fermé : clic droit pour le refermer." : "Sachet prêt, qualité " + l.qualite().nom().toLowerCase(java.util.Locale.ROOT) + "."), true);
    }

    // ---- événements ----

    @SubscribeEvent
    public static void onTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.getGameTime() % 20 == 0) Nappes.tick(level);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        Nappes.vider();
        Courant.vider();
    }
}

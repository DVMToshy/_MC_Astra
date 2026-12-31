package fr.pandoramc.casino;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.generateur.BaseAdmin;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

/** Tables de casino : enregistrement, clé, sons et messages entre les joueurs et le serveur. */
public final class Casino {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    private static final DeferredRegister<SoundEvent> SONS = DeferredRegister.create(Registries.SOUND_EVENT, PandoraMC.MODID);
    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CasinoBlockEntity>> TYPE = BLOCK_ENTITIES.register("casino",
            () -> BlockEntityType.Builder.of(CasinoBlockEntity::new, BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final Supplier<SoundEvent> SON_JETON = son("jeton"), SON_CARTE = son("carte"), SON_BILLE = son("bille"), SON_DES = son("des"),
            SON_ROUE = son("roue"), SON_GAIN = son("gain");

    private static final String CLE = "CasinoCle";

    /** Côté client, branchés par le client. */
    public static Consumer<BlockPos> opener = p -> {};
    public static Consumer<String> surAvis = s -> {};
    public static Consumer<Privee> surPrivee = p -> {};
    public static Consumer<OuvrirReglages> surReglages = r -> {};
    public static BiConsumer<CasinoBlockEntity, CasinoBlockEntity.Evenement> surGeste = (be, e) -> {};

    private Casino() {}

    private static Supplier<SoundEvent> son(String nom) {
        return SONS.register("casino." + nom, () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "casino." + nom)));
    }

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
        SONS.register(bus);
        bus.addListener(Casino::reseau);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) Jetons.solder(p);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) Jetons.solder(p);
        });
    }

    // ---- clé ----

    static boolean admin(ServerPlayer p) {
        return BaseAdmin.isAdmin(p);
    }

    public static boolean estCle(ItemStack s) {
        return !s.isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).equals(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "cle_de_casino"));
    }

    static @Nullable UUID idCle(ItemStack s) {
        CompoundTag t = s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return estCle(s) && t.hasUUID(CLE) ? t.getUUID(CLE) : null;
    }

    private static UUID graver(ItemStack s) {
        UUID id = idCle(s);
        if (id != null) return id;
        UUID neuf = UUID.randomUUID();
        CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putUUID(CLE, neuf));
        return neuf;
    }

    // ---- messages ----

    public enum Action {
        QUITTER, MISER, ANNULER, REJOUER, PRET, LANCER, CARTE, RESTER, DOUBLER, SEPARER, ASSURANCE, CAVE, LEVER, SE_COUCHER, SUIVRE, RELANCER, POURBOIRE, CROUPIER
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String nom) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "casino_" + nom));
    }

    /** Serveur → client : penche-toi sur cette table. */
    public record Ouvrir(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Ouvrir> TYPE = Casino.type("ouvrir");
        public static final StreamCodec<ByteBuf, Ouvrir> CODEC = BlockPos.STREAM_CODEC.map(Ouvrir::new, Ouvrir::pos);

        @Override
        public Type<Ouvrir> type() {
            return TYPE;
        }
    }

    /** Serveur → client : une phrase pour ce joueur seul. */
    public record Avis(String texte) implements CustomPacketPayload {
        public static final Type<Avis> TYPE = Casino.type("avis");
        public static final StreamCodec<ByteBuf, Avis> CODEC = ByteBufCodecs.STRING_UTF8.map(Avis::new, Avis::texte);

        @Override
        public Type<Avis> type() {
            return TYPE;
        }
    }

    /** Serveur → client : ses deux cartes de poker, que lui seul reçoit. */
    public record Privee(BlockPos pos, int numero, int a, int b) implements CustomPacketPayload {
        public static final Type<Privee> TYPE = Casino.type("cartes");
        public static final StreamCodec<ByteBuf, Privee> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Privee::pos, ByteBufCodecs.VAR_INT, Privee::numero,
                ByteBufCodecs.VAR_INT, Privee::a, ByteBufCodecs.VAR_INT, Privee::b, Privee::new);

        @Override
        public Type<Privee> type() {
            return TYPE;
        }
    }

    /** Serveur → client : l'écran de réglages, ou sa mise à jour. */
    public record OuvrirReglages(BlockPos pos, CompoundTag donnees) implements CustomPacketPayload {
        public static final Type<OuvrirReglages> TYPE = Casino.type("reglages");
        public static final StreamCodec<ByteBuf, OuvrirReglages> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, OuvrirReglages::pos,
                ByteBufCodecs.COMPOUND_TAG, OuvrirReglages::donnees, OuvrirReglages::new);

        @Override
        public Type<OuvrirReglages> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un geste à la table. */
    public record Geste(BlockPos pos, int action, String cible, int montant) implements CustomPacketPayload {
        public static final Type<Geste> TYPE = Casino.type("geste");
        public static final StreamCodec<ByteBuf, Geste> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Geste::pos, ByteBufCodecs.VAR_INT, Geste::action,
                ByteBufCodecs.stringUtf8(32), Geste::cible, ByteBufCodecs.VAR_INT, Geste::montant, Geste::new);

        @Override
        public Type<Geste> type() {
            return TYPE;
        }
    }

    /** Client → serveur, clé en main. {@code quoi} : 0 enregistrer, 1 caisse (montant positif = déposer), 2 réserver ou libérer la serrure. */
    public record Regler(BlockPos pos, int quoi, int montant, CompoundTag regles) implements CustomPacketPayload {
        public static final Type<Regler> TYPE = Casino.type("regler");
        public static final StreamCodec<ByteBuf, Regler> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Regler::pos, ByteBufCodecs.VAR_INT, Regler::quoi,
                ByteBufCodecs.VAR_INT, Regler::montant, ByteBufCodecs.COMPOUND_TAG, Regler::regles, Regler::new);

        @Override
        public Type<Regler> type() {
            return TYPE;
        }
    }

    private static void reseau(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1");
        r.playToClient(Ouvrir.TYPE, Ouvrir.CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p.pos)));
        r.playToClient(Avis.TYPE, Avis.CODEC, (p, ctx) -> ctx.enqueueWork(() -> surAvis.accept(p.texte)));
        r.playToClient(Privee.TYPE, Privee.CODEC, (p, ctx) -> ctx.enqueueWork(() -> surPrivee.accept(p)));
        r.playToClient(OuvrirReglages.TYPE, OuvrirReglages.CODEC, (p, ctx) -> ctx.enqueueWork(() -> surReglages.accept(p)));
        r.playToServer(Geste.TYPE, Geste.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp) || p.action < 0 || p.action >= Action.values().length) return;
            CasinoBlockEntity be = table(sp, p.pos);
            if (be != null) be.geste(sp, Action.values()[p.action], p.cible, p.montant);
        }));
        r.playToServer(Regler.TYPE, Regler.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) regler(sp, p);
        }));
    }

    private static @Nullable CasinoBlockEntity table(ServerPlayer p, BlockPos pos) {
        return p.level().isLoaded(pos) && p.level().getBlockEntity(pos) instanceof CasinoBlockEntity be ? be : null;
    }

    private static void regler(ServerPlayer p, Regler r) {
        CasinoBlockEntity be = table(p, r.pos);
        if (be == null || !p.isAlive() || p.position().distanceTo(be.centre()) > CasinoBlockEntity.LOIN + 2) return;
        ItemStack cle = estCle(p.getMainHandItem()) ? p.getMainHandItem() : p.getOffhandItem();
        if (!estCle(cle) || !be.ouvreAvec(p, cle)) {
            avis(p, "Garde la clé de cette table en main");
            return;
        }
        switch (r.quoi) {
            case 0 -> be.regler(p, r.regles);
            case 1 -> be.caisse(p, r.montant);
            case 2 -> {
                be.serrure = be.serrure == null ? graver(cle) : null;
                be.setChanged();
            }
            default -> {
                return;
            }
        }
        reglages(p, be);
    }

    static void reglages(ServerPlayer p, CasinoBlockEntity be) {
        PacketDistributor.sendToPlayer(p, new OuvrirReglages(be.getBlockPos(), be.pourReglages(p)));
    }

    static void ouvrir(ServerPlayer p, BlockPos pos) {
        PacketDistributor.sendToPlayer(p, new Ouvrir(pos));
    }

    static void avis(ServerPlayer p, String texte) {
        PacketDistributor.sendToPlayer(p, new Avis(texte));
    }

    static void privee(ServerPlayer p, BlockPos pos, int numero, int a, int b) {
        PacketDistributor.sendToPlayer(p, new Privee(pos, numero, a, b));
    }
}

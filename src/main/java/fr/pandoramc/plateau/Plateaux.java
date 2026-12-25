package fr.pandoramc.plateau;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Jeux de plateau à deux (échecs, dames) : enregistrement du bloc et messages entre les joueurs et le serveur. */
public final class Plateaux {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PlateauBlockEntity>> TYPE = BLOCK_ENTITIES.register("plateau",
            () -> BlockEntityType.Builder.of(PlateauBlockEntity::new, BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    /** Côté client : ouvre la partie posée à cet endroit. Branché par le client. */
    public static Consumer<BlockPos> opener = pos -> {};

    /** Côté client : un coup vient d'être joué sur ce plateau. */
    public static Consumer<PlateauBlockEntity> surCoup = be -> {};

    private Plateaux() {}

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
        modEventBus.addListener(Plateaux::registerPayloads);
    }

    public enum Action {
        QUITTER, JOUER, RECOMMENCER, REFUSER
    }

    /** Serveur → client : regarde ce plateau. */
    public record Ouvrir(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Ouvrir> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "plateau_ouvrir"));
        public static final StreamCodec<ByteBuf, Ouvrir> STREAM_CODEC = BlockPos.STREAM_CODEC.map(Ouvrir::new, Ouvrir::pos);

        @Override
        public Type<Ouvrir> type() {
            return TYPE;
        }
    }

    /** Client → serveur. {@code chemin} et {@code promo} : le coup joué, vides pour les autres actions. */
    public record Geste(BlockPos pos, int action, List<Integer> chemin, int promo) implements CustomPacketPayload {
        public static final Type<Geste> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "plateau_geste"));
        public static final StreamCodec<ByteBuf, Geste> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Geste::pos,
                ByteBufCodecs.VAR_INT, Geste::action, ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(24)), Geste::chemin,
                ByteBufCodecs.VAR_INT, Geste::promo, Geste::new);

        public Geste(BlockPos pos, Action action) {
            this(pos, action.ordinal(), List.of(), 0);
        }

        @Override
        public Type<Geste> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(Ouvrir.TYPE, Ouvrir.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p.pos())));
        registrar.playToServer(Geste.TYPE, Geste.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) recevoir(sp, p);
        }));
    }

    private static void recevoir(ServerPlayer p, Geste g) {
        Action[] actions = Action.values();
        if (g.action() < 0 || g.action() >= actions.length || !p.level().isLoaded(g.pos())
                || !(p.level().getBlockEntity(g.pos()) instanceof PlateauBlockEntity be)) return;
        switch (actions[g.action()]) {
            case QUITTER -> be.quitter(p);
            case JOUER -> be.jouer(p, g.chemin().stream().mapToInt(Integer::intValue).toArray(), g.promo());
            case RECOMMENCER -> be.recommencer(p);
            case REFUSER -> be.refuser(p);
        }
    }

    static void ouvrir(ServerPlayer p, BlockPos pos) {
        PacketDistributor.sendToPlayer(p, new Ouvrir(pos));
    }
}

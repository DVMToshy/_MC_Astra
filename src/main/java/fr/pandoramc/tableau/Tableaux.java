package fr.pandoramc.tableau;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Tableaux d'affichage (champ "affiches" des blocs) : on y punaise des feuilles au clic droit. */
public final class Tableaux {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);

    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TableauBlockEntity>> TABLEAU =
            BLOCK_ENTITIES.register("tableau", () -> BlockEntityType.Builder.of(TableauBlockEntity::new,
                    BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    /** Côté client : ouvre la feuille n° i du tableau (position du bloc du bas) pour la lire. Branché par le client. */
    public static BiConsumer<BlockPos, Integer> opener = (pos, i) -> {};

    /** Client → serveur : le joueur a réussi le petit QTE « Arracher » sur la feuille (repérée par son n° et sa place). */
    public record Arracher(BlockPos pos, int index, float x, float y) implements CustomPacketPayload {
        public static final Type<Arracher> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "tableau_arracher"));
        public static final StreamCodec<ByteBuf, Arracher> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Arracher::pos, ByteBufCodecs.VAR_INT, Arracher::index,
                ByteBufCodecs.FLOAT, Arracher::x, ByteBufCodecs.FLOAT, Arracher::y, Arracher::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Arracher.TYPE, Arracher.STREAM_CODEC, Tableaux::handleArracher);
    }

    private static void handleArracher(Arracher p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            BlockPos pos = p.pos();
            if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5) > 64) return;
            if (!(player.level().getBlockEntity(pos) instanceof TableauBlockEntity tableau)) return;
            if (p.index() < 0 || p.index() >= tableau.sheets().size()) return;
            TableauBlockEntity.Sheet s = tableau.sheets().get(p.index());
            if (Math.abs(s.x() - p.x()) > 0.01F || Math.abs(s.y() - p.y()) > 0.01F) return;   // la feuille a déjà bougé
            ItemStack taken = tableau.unpin(p.index());
            if (!player.addItem(taken)) player.drop(taken, false);
            player.level().playSound(null, pos.above(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1F, 0.6F);
        });
    }

    private Tableaux() {}
}

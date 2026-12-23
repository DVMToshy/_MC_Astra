package fr.pandoramc.agriculture;

import com.mojang.serialization.MapCodec;
import fr.pandoramc.content.ContentBlock;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Composteur, seau de cendre, brouette de fumier… : main vide pour prendre une dose, clic avec des déchets pour le remplir. */
public class EngraisBlock extends ContentBlock implements EntityBlock {
    private final Engrais engrais;
    private final MapCodec<EngraisBlock> codec;

    private EngraisBlock(Properties properties, double[][] boxes, Engrais engrais) {
        super(properties, boxes);
        this.engrais = engrais;
        this.codec = simpleCodec(p -> new EngraisBlock(p, boxes, engrais));
    }

    public static EngraisBlock creer(Properties properties, double[][] boxes, String id) {
        Engrais e = Engrais.parId(id);
        if (e == null) throw new IllegalStateException("content/blocks/" + id + ".json : engrais inconnu (voir agriculture.Engrais)");
        return new EngraisBlock(properties, boxes, e);
    }

    public Engrais engrais() {
        return engrais;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EngraisBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != Agriculture.ENGRAIS.get()) return null;
        BlockEntityTicker<EngraisBlockEntity> t = EngraisBlockEntity::serverTick;
        return (BlockEntityTicker<T>) t;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof EngraisBlockEntity be) be.poser(stack.get(Agriculture.DOSES.get()));
    }

    /** Le bloc cassé garde ses doses : le reposer ne le remplit pas. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> l = super.getDrops(state, params);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof EngraisBlockEntity be) {
            for (ItemStack s : l) if (s.is(asItem()) && be.doses() != engrais.neuf) s.set(Agriculture.DOSES.get(), be.doses());
        }
        return l;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        boolean met = engrais.apport(stack) > 0;
        if (hand != InteractionHand.MAIN_HAND || !met && !stack.isEmpty() && Engrais.deDose(stack) != engrais
                || !(level.getBlockEntity(pos) instanceof EngraisBlockEntity be)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof ServerPlayer p) {
            if (met) be.remplir(p, stack);
            else be.prendre(p);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
}

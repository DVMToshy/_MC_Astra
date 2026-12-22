package fr.pandoramc.catalogue;

import java.util.List;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

/** Catalogue de troc posé, ouvert : clic droit pour le parcourir. Seul son propriétaire peut le ramasser (ou le staff en créatif). */
public class CatalogueBlock extends ContentBlock implements EntityBlock {
    private final MapCodec<CatalogueBlock> codec;

    public CatalogueBlock(Properties properties, double[][] boxes) {
        super(properties.explosionResistance(3600000F), boxes);
        this.codec = simpleCodec(p -> new CatalogueBlock(p, boxes));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CatalogueBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player && level.getBlockEntity(pos) instanceof CatalogueBlockEntity be) {
            var data = be.data().copy();
            Catalogues.bind(data, player);
            be.setData(data);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof CatalogueBlockEntity be) {
            level.playSound(null, pos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 1F, 1F);
            Catalogues.send(sp, new Catalogues.Lieu(Catalogues.POSE, pos), be.data(), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Le catalogue d'un autre ne se casse pas. */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof CatalogueBlockEntity be && !be.isOwner(player)) return 0F;
        return super.getDestroyProgress(state, player, level, pos);
    }

    /** Ramassé, il garde ses articles. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of(params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof CatalogueBlockEntity be ? be.toItem() : new ItemStack(this));
    }

    /** En créatif, casser un bloc ne donne rien : un catalogue rempli tombe quand même, pour ne pas perdre ce qui est écrit. */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && player.isCreative() && level.getBlockEntity(pos) instanceof CatalogueBlockEntity be
                && !Catalogues.articles(be.data()).isEmpty()) popResource(level, pos, be.toItem());
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return new ItemStack(this);
    }
}

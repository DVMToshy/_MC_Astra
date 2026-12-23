package fr.pandoramc.immobilier;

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
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Catalogue immobilier posé (champ "catalogue_immobilier") : tout le monde le lit, seuls ceux qui travaillent pour son agence le ramassent. */
public class ImmobilierBlock extends ContentBlock implements EntityBlock {
    private final MapCodec<ImmobilierBlock> codec;

    public ImmobilierBlock(Properties properties, double[][] boxes) {
        super(properties.explosionResistance(3600000F), boxes);
        this.codec = simpleCodec(p -> new ImmobilierBlock(p, boxes));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ImmobilierBlockEntity(pos, state);
    }

    private static String agence(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof ImmobilierBlockEntity be ? be.agence() : "";
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(placer instanceof ServerPlayer p) || !(level.getBlockEntity(pos) instanceof ImmobilierBlockEntity be)) return;
        String cle = ImmobilierNetwork.pourPoser(p, ImmobilierItem.agence(stack));
        be.agence(cle == null ? "" : cle);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            level.playSound(null, pos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 1F, 1F);
            ImmobilierNetwork.envoyer(sp, ImmobilierNetwork.LIVRE, 0, agence(level, pos));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        String cle = agence(level, pos);
        boolean metier = player instanceof ServerPlayer sp ? ImmobilierNetwork.metier(sp, cle) : ImmobilierNetwork.metiers.dans(cle);
        return metier ? super.getDestroyProgress(state, player, level, pos) : 0F;
    }

    /** Ramassé, il reste le livre de son agence. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        ItemStack stack = new ItemStack(this);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof ImmobilierBlockEntity be && !be.agence().isEmpty()) {
            ImmobilierItem.lier(stack, be.agence(), fr.pandoramc.generateur.Bases.name(params.getLevel().getServer(), be.agence()));
        }
        return List.of(stack);
    }
}

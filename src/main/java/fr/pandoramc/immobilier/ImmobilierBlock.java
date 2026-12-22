package fr.pandoramc.immobilier;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Catalogue immobilier posé (champ "catalogue_immobilier") : tout le monde le lit, seuls les agents et les administrateurs le ramassent. */
public class ImmobilierBlock extends ContentBlock {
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
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            level.playSound(null, pos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 1F, 1F);
            ImmobilierNetwork.envoyer(sp, ImmobilierNetwork.LIVRE, 0);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    static boolean metier(Player player) {
        return player instanceof ServerPlayer sp ? ImmobilierNetwork.metier(sp) : ImmobilierNetwork.dansLeMetier;
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return metier(player) ? super.getDestroyProgress(state, player, level, pos) : 0F;
    }
}

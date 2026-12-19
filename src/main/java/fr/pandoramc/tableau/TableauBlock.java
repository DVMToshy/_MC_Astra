package fr.pandoramc.tableau;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentTallBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Tableau d'affichage (deux blocs de haut) : clic droit avec une feuille = elle est punaisée à l'endroit visé,
 * clic droit main vide sur une feuille = on la lit ; bouton « Arracher » + petit QTE pour la reprendre. Les feuilles sont gardées par le bloc du bas.
 */
public class TableauBlock extends ContentTallBlock implements EntityBlock {
    /** Items qu'on peut punaiser : la feuille du mod, le papier de Minecraft et les documents imprimés. */
    public static final ResourceLocation FEUILLE = ResourceLocation.fromNamespaceAndPath(fr.pandoramc.PandoraMC.MODID, "feuille");

    private final MapCodec<TableauBlock> codec;

    public TableauBlock(Properties properties, double[][] boxes, double[][] boxesHaut) {
        super(properties, boxes, boxesHaut);
        this.codec = simpleCodec(p -> new TableauBlock(p, boxes, boxesHaut));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    public static boolean pinnable(ItemStack stack) {
        return stack.is(Items.PAPER) || BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(FEUILLE)
                || stack.is(fr.pandoramc.document.Documents.DOCUMENT.get());
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(HAUT) ? null : new TableauBlockEntity(pos, state);
    }

    private static BlockPos base(BlockState state, BlockPos pos) {
        return state.getValue(HAUT) ? pos.below() : pos;
    }

    private static TableauBlockEntity entity(Level level, BlockState state, BlockPos pos) {
        return level.getBlockEntity(base(state, pos)) instanceof TableauBlockEntity t ? t : null;
    }

    /** Point visé en pixels dans le repère du modèle tourné vers le nord (x, y depuis le bas du tableau, z). */
    static float[] localHit(BlockState state, BlockPos base, BlockHitResult hit) {
        float x = (float) (hit.getLocation().x - base.getX()) * 16, z = (float) (hit.getLocation().z - base.getZ()) * 16;
        float y = (float) (hit.getLocation().y - base.getY()) * 16;
        return switch (shapeIndex(state)) {
            case 1 -> new float[] {z, y, 16 - x};
            case 2 -> new float[] {16 - x, y, 16 - z};
            case 3 -> new float[] {16 - z, y, x};
            default -> new float[] {x, y, z};
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!pinnable(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        TableauBlockEntity tableau = entity(level, state, pos);
        if (tableau == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        float[] p = localHit(state, base(state, pos), hit);
        if (!TableauBlockEntity.onFront(p)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide) {
            if (tableau.pin(stack.copyWithCount(1), p, level.random.nextFloat())) {
                if (!player.getAbilities().instabuild) stack.shrink(1);
                level.playSound(null, pos, SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.6F, 1.6F);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        // Main vide sur une feuille : on l'ouvre pour la lire (Échap pour fermer, « Arracher » + petit QTE pour la prendre).
        TableauBlockEntity tableau = entity(level, state, pos);
        if (tableau == null) return InteractionResult.PASS;
        int i = tableau.at(localHit(state, base(state, pos), hit));
        if (i < 0) return InteractionResult.PASS;
        if (level.isClientSide) Tableaux.opener.accept(base(state, pos), i);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof TableauBlockEntity tableau) {
            for (ItemStack stack : tableau.drops()) Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, stack);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}

package fr.pandoramc.agriculture;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.eau.Eau;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/** Lampe ou arrosage ({@code "materiel": true} dans content/blocks) : clic droit pour l'allumer ou l'éteindre. */
public class MaterielBlock extends ContentBlock implements EntityBlock {
    /** En marche : modèle allumé et lumière autour. */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    private final Materiel materiel;
    private final MapCodec<MaterielBlock> codec;

    private MaterielBlock(Properties properties, double[][] boxes, Materiel materiel) {
        super(properties, boxes);
        this.materiel = materiel;
        this.codec = simpleCodec(p -> new MaterielBlock(p, boxes, materiel));
        registerDefaultState(defaultBlockState().setValue(LIT, false));
    }

    public static MaterielBlock creer(Properties properties, double[][] boxes, String id) {
        Materiel m = Materiel.parId(id);
        if (m == null) throw new IllegalStateException("content/blocks/" + id + ".json : matériel inconnu (voir agriculture.Materiel)");
        if (m.genre == Materiel.Genre.LAMPE && m.conso > 0) properties.lightLevel(s -> s.getValue(LIT) ? 9 + 3 * m.lumiere : 0);
        return new MaterielBlock(properties, boxes, m);
    }

    public Materiel materiel() {
        return materiel;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LIT);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MaterielBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != Agriculture.MATERIEL.get()) return null;
        BlockEntityTicker<MaterielBlockEntity> t = MaterielBlockEntity::serverTick;
        return (BlockEntityTicker<T>) t;
    }

    /** Vrai si le bloc du dessus peut le porter ; prévient le joueur sinon. */
    static boolean plafond(BlockPlaceContext c, String quoi) {
        BlockPos haut = c.getClickedPos().above();
        if (c.getLevel().getBlockState(haut).isFaceSturdy(c.getLevel(), haut, Direction.DOWN)) return true;
        if (!c.getLevel().isClientSide && c.getPlayer() != null) c.getPlayer().displayClientMessage(Component.literal(quoi + " s’accroche sous un plafond"), true);
        return false;
    }

    /** L'eau tombe des goutteurs de la rampe et du robinet du bidon. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        super.animateTick(state, level, pos, random);
        if (!state.getValue(LIT) || materiel != Materiel.RAMPE_GOUTTEURS && materiel != Materiel.BIDON_GOUTTE_A_GOUTTE) return;
        Vec3 v = materiel == Materiel.BIDON_GOUTTE_A_GOUTTE ? BacBlock.monde(state, pos, 8, 6.4, 2.3) : BacBlock.monde(state, pos, random.nextBoolean() ? 4 : 12, 20.8, 12.6);
        level.addParticle(ParticleTypes.FALLING_WATER, v.x, v.y, v.z, 0, 0, 0);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return materiel.plafond() && !plafond(context, materiel.nom) ? null : super.getStateForPlacement(context);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && materiel.prise()) TuyauBlock.brancher(level, pos);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        // Tuyau en main : on le pose contre la machine au lieu de l'allumer.
        if (stack.getItem() instanceof BlockItem b && b.getBlock() instanceof TuyauBlock) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (materiel == Materiel.ROBINET_D_ARROSAGE && level.getBlockEntity(pos) instanceof MaterielBlockEntity r) {
            if (hand != InteractionHand.MAIN_HAND) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
            if (player instanceof ServerPlayer p) {
                if (stack.getItem() instanceof ArrosoirItem) r.robinet(p, stack);
                else if (Eau.vide(stack)) r.bouteille(p, stack);
                else Lance.clic(p, r);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.getBlockEntity(pos) instanceof MaterielBlockEntity m && m.capacite() > 0 && (stack.getItem() instanceof ArrosoirItem || stack.is(Items.WATER_BUCKET))) {
            if (!level.isClientSide) m.remplir(player, hand, stack);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!(level.getBlockEntity(pos) instanceof MaterielBlockEntity be) || !be.grille() || !ArrosoirItem.est(stack, "ampoule")) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            stack.consume(1, player);
            be.reparer();
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.8F, 1.4F);
            player.displayClientMessage(Component.literal("Ampoule changée"), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (materiel == Materiel.REFLECTEUR_SOLAIRE || materiel == Materiel.ROBINET_D_ARROSAGE || !(level.getBlockEntity(pos) instanceof MaterielBlockEntity be)) return InteractionResult.PASS;
        if (!level.isClientSide) {
            String refus = be.basculer();
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, be.marche() ? 1.3F : 1);
            if (refus != null) player.displayClientMessage(Component.literal(refus), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}

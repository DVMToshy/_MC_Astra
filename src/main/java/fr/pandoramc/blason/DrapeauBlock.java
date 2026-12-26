package fr.pandoramc.blason;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.cadre.CadreBlock;
import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.generateur.Comptes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Drapeau de faction (champ "drapeau") : sur un mât de trois blocs si on clique sur le sol, tendu sous une barre si on clique
 * sur un mur. Il prend tout seul le blason de la faction de celui qui le pose.
 */
public class DrapeauBlock extends ContentBlock implements EntityBlock {
    public static final BooleanProperty MUR = CadreBlock.MUR;
    /** Quarts de quart de tour (22,5°) ajoutés à FACING, comme pour le cadre photo. */
    public static final IntegerProperty CRAN = CadreBlock.CRAN;
    private static final VoxelShape[] AU_MUR = rotatedShapes(new double[][] {{0, 0, 12.5, 16, 16, 16}});

    private final MapCodec<DrapeauBlock> codec;

    public DrapeauBlock(Properties properties, double[][] boxes) {
        super(properties, boxes);
        this.codec = simpleCodec(p -> new DrapeauBlock(p, boxes));
        registerDefaultState(defaultBlockState().setValue(MUR, false).setValue(CRAN, 0));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(MUR, CRAN);
    }

    /** Tout est dessiné par DrapeauRenderer : le mât est plus haut qu'un modèle de bloc. */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(MUR) ? AU_MUR[shapeIndex(state)] : super.getShape(state, level, pos, context);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(MUR) ? Shapes.empty() : super.getCollisionShape(state, level, pos, context);
    }

    /** Angle (degrés, sens des aiguilles d'une montre vu du dessus) entre le modèle tourné vers le nord et ce drapeau. */
    public static float angle(BlockState state) {
        return shapeIndex(state) * 90 + (state.getValue(MUR) ? 0 : state.getValue(CRAN) * 22.5F);
    }

    // ---------------------------------------------------------------- pose

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        if (face == Direction.DOWN) return null;
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState s;
        if (face == Direction.UP) {
            for (int h = 1; h <= 2; h++) if (!level.getBlockState(pos.above(h)).getCollisionShape(level, pos.above(h)).isEmpty()) {
                if (!level.isClientSide && context.getPlayer() != null) dire(context.getPlayer(), "Il faut trois blocs de haut pour le mât.");
                return null;
            }
            int seizieme = RotationSegment.convertToSegment(context.getRotation() + 180);   // 0 = sud, 4 = ouest...
            s = defaultBlockState().setValue(FACING, Direction.from2DDataValue(seizieme / 4)).setValue(CRAN, seizieme % 4);
        } else {
            s = defaultBlockState().setValue(MUR, true).setValue(FACING, face);
        }
        return s.canSurvive(level, pos) ? s : null;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(placer instanceof ServerPlayer p) || !(level.getBlockEntity(pos) instanceof DrapeauBlockEntity be)) return;
        String cle = Comptes.cleDe(p.server, p.getStringUUID());
        if (cle.isEmpty()) {
            dire(p, "Tu n'as pas de faction : le drapeau reste vierge.");
            return;
        }
        be.mettre(Bases.identifiant(p.server, cle));
        dire(p, "Drapeau de « " + Bases.name(p.server, cle) + " »");
    }

    private static void dire(Player player, String texte) {
        player.displayClientMessage(Component.literal(texte), true);
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DrapeauBlockEntity(pos, state);
    }

    private static Direction appui(BlockState state) {
        return state.getValue(MUR) ? state.getValue(FACING).getOpposite() : Direction.DOWN;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos p = pos.relative(appui(state));
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction cote, BlockState voisin, LevelAccessor level, BlockPos pos, BlockPos autre) {
        return cote == appui(state) && !state.canSurvive(level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, cote, voisin, level, pos, autre);
    }

    // ---------------------------------------------------------------- à qui est ce drapeau ?

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide && level.getBlockEntity(pos) instanceof DrapeauBlockEntity be) {
            Drapeaux.Fiche f = be.fiche();
            dire(player, f == null ? "Drapeau vierge" : "Drapeau de « " + f.nom() + " »");
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}

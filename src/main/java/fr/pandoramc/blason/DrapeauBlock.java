package fr.pandoramc.blason;

import java.util.List;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.cadre.CadreBlock;
import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.generateur.Comptes;
import fr.pandoramc.staff.Staff;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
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
 * Drapeau de faction (champ "drapeau"), en cinq tailles : sur un mât si on clique sur le sol, tendu sous une barre si on clique
 * sur un mur. Il prend tout seul le blason de la faction de celui qui le pose.
 */
public class DrapeauBlock extends ContentBlock implements EntityBlock {
    public static final BooleanProperty MUR = CadreBlock.MUR;
    /** Quarts de quart de tour (22,5°) ajoutés à FACING, comme pour le cadre photo. */
    public static final IntegerProperty CRAN = CadreBlock.CRAN;
    /** Rang dans {@link #TAILLES}. */
    public static final IntegerProperty TAILLE = IntegerProperty.create("taille", 0, 4);

    /**
     * @param toile échelle de la toile sur mât (1 = 30 x 20 pixels)
     * @param tenture échelle de la toile au mur (1 = 20 x 32,5 pixels)
     * @param bois épaisseur du mât, du pied et de la barre : ils grossissent moins vite que la toile
     * @param mat hauteur du mât en blocs, sans la pointe
     */
    public record Taille(String nom, float toile, float tenture, float bois, float mat) {
        /** Blocs libres qu'il faut au-dessus (sol) ou en dessous (mur) du bloc posé. */
        int place(boolean mur) {
            // Au mur, la toile s'arrête un peu avant le bord du dernier bloc compté.
            return mur ? tenture <= 1 ? 0 : Mth.ceil(0.1F * bois + 2.03F * tenture - 0.1F) - 1 : Mth.ceil(mat) - 1;
        }
    }

    public static final List<Taille> TAILLES = List.of(new Taille("petit", 0.5F, 0.45F, 0.6F, 1.8F), new Taille("moyen", 1, 0.7F, 1, 3),
            new Taille("grand", 1.75F, 1.4F, 1.3F, 5), new Taille("très grand", 2.5F, 2.3F, 1.6F, 7), new Taille("géant", 4, 4, 2, 11));
    private static final int NORMALE = 1;
    /** Dernière taille choisie par un joueur : ses drapeaux suivants la prennent. */
    private static final String CHOIX = "pandoramc_taille_drapeau";
    private static final VoxelShape[][] SUR_MAT = TAILLES.stream().map(t -> rotatedShapes(new double[][] {
            {8 - 7 * t.bois(), 0, 8 - 7 * t.bois(), 8 + 7 * t.bois(), 4.9 * t.bois(), 8 + 7 * t.bois()},
            {8 - 1.2 * t.bois(), 0, 8 - 1.2 * t.bois(), 8 + 1.2 * t.bois(), 16, 8 + 1.2 * t.bois()}})).toArray(VoxelShape[][]::new);
    private static final VoxelShape[] AU_MUR = rotatedShapes(new double[][] {{0, 0, 12.5, 16, 16, 16}});

    private final MapCodec<DrapeauBlock> codec;

    public DrapeauBlock(Properties properties, double[][] boxes) {
        super(properties, boxes);
        this.codec = simpleCodec(p -> new DrapeauBlock(p, boxes));
        registerDefaultState(defaultBlockState().setValue(MUR, false).setValue(CRAN, 0).setValue(TAILLE, NORMALE));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(MUR, CRAN, TAILLE);
    }

    /** Tout est dessiné par DrapeauRenderer : le mât est plus haut qu'un modèle de bloc. */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(MUR) ? AU_MUR[shapeIndex(state)] : SUR_MAT[state.getValue(TAILLE)][shapeIndex(state)];
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(MUR) ? Shapes.empty() : getShape(state, level, pos, context);
    }

    /** Angle (degrés, sens des aiguilles d'une montre vu du dessus) entre le modèle tourné vers le nord et ce drapeau. */
    public static float angle(BlockState state) {
        return shapeIndex(state) * 90 + (state.getValue(MUR) ? 0 : state.getValue(CRAN) * 22.5F);
    }

    public static Taille taille(BlockState state) {
        return TAILLES.get(state.getValue(TAILLE));
    }

    /** Vrai s'il y a la place pour cette taille : au-dessus pour un mât, en dessous pour une toile au mur. */
    private static boolean tient(LevelReader level, BlockPos pos, boolean mur, int taille) {
        for (int h = 1; h <= TAILLES.get(taille).place(mur); h++) {
            BlockPos p = mur ? pos.below(h) : pos.above(h);
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) return false;
        }
        return true;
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
            if (!tient(level, pos, false, 0)) {
                if (!level.isClientSide && context.getPlayer() != null) dire(context.getPlayer(), "Il faut au moins deux blocs de haut pour le mât.");
                return null;
            }
            int seizieme = RotationSegment.convertToSegment(context.getRotation() + 180);   // 0 = sud, 4 = ouest...
            s = defaultBlockState().setValue(FACING, Direction.from2DDataValue(seizieme / 4)).setValue(CRAN, seizieme % 4);
            if (!tient(level, pos, false, NORMALE)) s = s.setValue(TAILLE, 0);
        } else {
            s = defaultBlockState().setValue(MUR, true).setValue(FACING, face);
        }
        return s.canSurvive(level, pos) ? s : null;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(placer instanceof ServerPlayer p) || !(level.getBlockEntity(pos) instanceof DrapeauBlockEntity be)) return;
        int choix = p.getPersistentData().contains(CHOIX) ? Mth.clamp(p.getPersistentData().getInt(CHOIX), 0, TAILLES.size() - 1) : NORMALE;
        while (choix > 0 && !tient(level, pos, state.getValue(MUR), choix)) choix--;
        if (choix != state.getValue(TAILLE)) level.setBlock(pos, state.setValue(TAILLE, choix), Block.UPDATE_ALL);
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

    // ---------------------------------------------------------------- à qui est ce drapeau, et sa taille

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isSecondaryUseActive()) {
            if (player instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof DrapeauBlockEntity be) changerTaille(state, level, pos, p, be);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.isClientSide && level.getBlockEntity(pos) instanceof DrapeauBlockEntity be) {
            Drapeaux.Fiche f = be.fiche();
            dire(player, f == null ? "Drapeau vierge" : "Drapeau de « " + f.nom() + " »");
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Taille suivante qui a la place, puis retour à la plus petite. Le drapeau d'une faction n'obéit qu'à ses membres (et aux admins). */
    private static void changerTaille(BlockState state, Level level, BlockPos pos, ServerPlayer p, DrapeauBlockEntity be) {
        if (!p.mayBuild()) return;
        if (Bases.fiches(p.server).containsKey(be.faction()) && !Staff.isOp(p)) {
            String cle = Comptes.cleDe(p.server, p.getStringUUID());
            if (cle.isEmpty() || !Bases.identifiant(p.server, cle).equals(be.faction())) {
                dire(p, "Seule sa faction peut changer la taille de ce drapeau.");
                return;
            }
        }
        boolean mur = state.getValue(MUR);
        int avant = state.getValue(TAILLE), t = avant + 1;
        boolean bloque = t < TAILLES.size() && !tient(level, pos, mur, t);
        if (bloque || t == TAILLES.size()) t = 0;
        level.setBlock(pos, state.setValue(TAILLE, t), Block.UPDATE_ALL);
        p.getPersistentData().putInt(CHOIX, t);
        dire(p, "Taille du drapeau : " + TAILLES.get(t).nom() + (bloque ? " (pas la place pour « " + TAILLES.get(avant + 1).nom() + " »)" : ""));
    }
}

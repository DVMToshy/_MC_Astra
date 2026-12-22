package fr.pandoramc.flore;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Champignon ou plante (champ "surfaces" de content/blocks) : se pose au sol, au mur et au plafond.
 * Il se récupère en le cueillant (voir {@link Cueillette}) et tombe en item si son support est cassé. Ses particules sont dessinées par le client.
 */
public class FloreBlock extends ContentBlock {
    public static final EnumProperty<AttachFace> FACE = BlockStateProperties.ATTACH_FACE;

    /** En train d'être cueillie : le bloc est invisible, le client dessine la plante qui bouge (voir {@link Cueillette}). */
    public static final BooleanProperty CUEILLIE = BooleanProperty.create("cueillie");

    /** Particules : mouvement (monte, tombe, flotte, jet, goutte), couleur, nombre, taille et zone de départ (pixels du modèle). */
    public record Particules(String mouvement, int couleur, int nombre, float taille, double[] zone) {
        static Particules fromJson(JsonObject o) {
            JsonArray z = o.getAsJsonArray("zone");
            double[] zone = new double[6];
            for (int i = 0; i < 6; i++) zone[i] = z.get(i).getAsDouble();
            return new Particules(o.get("mouvement").getAsString(), Integer.parseInt(o.get("couleur").getAsString().substring(1), 16),
                    o.get("nombre").getAsInt(), o.get("taille").getAsFloat(), zone);
        }
    }

    /** Le modèle pend du plafond (lianes) au lieu de pousser depuis le sol. */
    private final boolean hangs;
    @Nullable
    private final Particules particles;
    /** Formes par surface (ordre de AttachFace), puis par direction (nord, est, sud, ouest). */
    private final VoxelShape[][] shapes = new VoxelShape[3][4];

    public FloreBlock(Properties properties, double[][] boxes, double[] wallBox, boolean hangs, @Nullable Particules particles) {
        super(properties, boxes);
        this.hangs = hangs;
        this.particles = particles;
        for (AttachFace face : AttachFace.values()) {
            double[] b = face == AttachFace.WALL ? wallBox : boxes[0];
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                Vec3 p = place(face, facing, b[0], b[1], b[2]), q = place(face, facing, b[3], b[4], b[5]);
                shapes[face.ordinal()][index(facing)] = Block.box(Math.min(p.x, q.x), Math.min(p.y, q.y), Math.min(p.z, q.z),
                        Math.max(p.x, q.x), Math.max(p.y, q.y), Math.max(p.z, q.z));
            }
        }
        registerDefaultState(defaultBlockState().setValue(FACE, AttachFace.FLOOR).setValue(CUEILLIE, false));
    }

    public static FloreBlock fromJson(Properties props, double[][] boxes, JsonObject json) {
        JsonArray w = json.getAsJsonArray("shapeMur");
        double[] wall = new double[6];
        for (int i = 0; i < 6; i++) wall[i] = w.get(i).getAsDouble();
        return new FloreBlock(props.pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY), boxes, wall,
                json.get("surfaces").getAsString().equals("plafond"),
                json.has("particules") ? Particules.fromJson(json.getAsJsonObject("particules")) : null);
    }

    private static int index(Direction facing) {
        return switch (facing) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    /** Un point du modèle (pixels) à sa place dans le monde (pixels), comme les rotations du fichier blockstates. */
    private Vec3 place(AttachFace face, Direction facing, double x, double y, double z) {
        if (face == AttachFace.WALL) {
            if (!hangs) {   // la base (y = 0) contre le mur, le chapeau vers l'extérieur, l'avant du modèle vers le haut
                double t = y;
                x = 16 - x;
                y = 16 - z;
                z = 16 - t;
            }
        } else if ((face == AttachFace.CEILING) != hangs) {   // tête en bas
            x = 16 - x;
            y = 16 - y;
        }
        return switch (facing) {
            case EAST -> new Vec3(16 - z, y, x);
            case SOUTH -> new Vec3(16 - x, y, 16 - z);
            case WEST -> new Vec3(z, y, 16 - x);
            default -> new Vec3(x, y, z);
        };
    }

    /** Point du modèle (pixels) en coordonnées du monde. */
    public Vec3 toWorld(BlockState state, BlockPos pos, double x, double y, double z) {
        return place(state.getValue(FACE), state.getValue(FACING), x, y, z).scale(1 / 16.0).add(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Direction qui s'éloigne de la surface (vers le haut au sol, vers le bas au plafond). */
    public static Direction outward(BlockState state) {
        return switch (state.getValue(FACE)) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            case WALL -> state.getValue(FACING);
        };
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACE, CUEILLIE);
    }

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // D'abord la surface cliquée, sinon la plus proche du regard.
        BlockState state = on(context, context.getClickedFace());
        if (state.canSurvive(context.getLevel(), context.getClickedPos())) return state;
        for (Direction look : context.getNearestLookingDirections()) {
            state = on(context, look.getOpposite());
            if (state.canSurvive(context.getLevel(), context.getClickedPos())) return state;
        }
        return null;
    }

    private BlockState on(BlockPlaceContext context, Direction outward) {
        if (outward.getAxis().isHorizontal()) return defaultBlockState().setValue(FACE, AttachFace.WALL).setValue(FACING, outward);
        return defaultBlockState().setValue(FACE, outward == Direction.UP ? AttachFace.FLOOR : AttachFace.CEILING)
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    /** N'importe quel bloc sert de support (même une dalle ou un meuble), sauf l'air, l'eau et les herbes. */
    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return !level.getBlockState(pos.relative(outward(state).getOpposite())).canBeReplaced();
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (direction == outward(state).getOpposite() && !state.canSurvive(level, pos)) return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes[state.getValue(FACE).ordinal()][index(state.getValue(FACING))];
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(CUEILLIE) ? RenderShape.INVISIBLE : super.getRenderShape(state);
    }

    /** Clic droit : on cueille (mini-jeu). Accroupi avec un bloc en main, on pose normalement. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) Cueillette.start(sp, sl, pos, state);
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Cueillette.tick(level, pos, state);
    }

    /** Cassée à la main, la plante est écrasée : elle ne se récupère qu'en la cueillant. */
    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity entity, ItemStack tool) {
        player.awardStat(Stats.BLOCK_MINED.get(this));
        player.causeFoodExhaustion(0.005F);
        Cueillette.crushed(player);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (particles != null) fr.pandoramc.flore.client.FloreParticle.spawn(this, particles, state, level, pos, random);
    }
}

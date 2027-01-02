package fr.pandoramc.flore;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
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
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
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

    /** Pousse : 0 = seulement les racines, {@link #MUR} = plante entière (voir {@link Repousse}). */
    public static final int MUR = 8;
    public static final IntegerProperty AGE = IntegerProperty.create("age", 0, MUR);
    /** En train d'être cueillie : le bloc ne montre que les racines, le client dessine la plante qui bouge (voir {@link Cueillette}). */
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

    /** Champignon ou plante : le temps de pousse se règle à part. */
    private final boolean mushroom;
    /** Empoisonne les joueurs proches de base (voir {@link Poison}) ; se change dans les réglages. */
    private final boolean toxic;
    /** Buissons : aucun cadre quand on les vise, et seul le milieu se vise (« contour »: false). */
    private final boolean outlined;
    /** Le modèle pend du plafond (lianes) au lieu de pousser depuis le sol. */
    private final boolean hangs;
    @Nullable
    private final Particules particles;
    private String plante = null;
    /** Formes par âge, par surface (ordre de AttachFace), puis par direction (nord, est, sud, ouest). */
    private final VoxelShape[][][] shapes = new VoxelShape[MUR + 1][3][4];

    public FloreBlock(Properties properties, double[][] boxes, double[] wallBox, boolean hangs, boolean mushroom, boolean toxic, boolean outlined, @Nullable Particules particles) {
        super(properties, boxes);
        this.hangs = hangs;
        this.mushroom = mushroom;
        this.toxic = toxic;
        this.outlined = outlined;
        this.particles = particles;
        for (AttachFace face : AttachFace.values()) {
            double[] full = face == AttachFace.WALL ? wallBox : boxes[0];
            double[] roots = !hangs ? new double[]{2, 0, 2, 14, mushroom ? 0.5 : 2, 14} : face == AttachFace.WALL ? new double[]{1, 12, 12, 15, 16, 16} : new double[]{2, 13, 2, 14, 16, 14};
            for (int age = 0; age <= MUR; age++) {
                double[] b = new double[6];
                // Une souche reste entière : seuls ses champignons repoussent.
                for (int i = 0; i < 6; i++) b[i] = stump() ? full[i] : roots[i] + (full[i] - roots[i]) * age / MUR;
                if (!outlined) {
                    b[0] = b[2] = 5;
                    b[3] = b[5] = 11;
                }
                for (Direction facing : Direction.Plane.HORIZONTAL) {
                    Vec3 p = place(face, facing, b[0], b[1], b[2]), q = place(face, facing, b[3], b[4], b[5]);
                    shapes[age][face.ordinal()][index(facing)] = Block.box(Math.min(p.x, q.x), Math.min(p.y, q.y), Math.min(p.z, q.z),
                            Math.max(p.x, q.x), Math.max(p.y, q.y), Math.max(p.z, q.z));
                }
            }
        }
        registerDefaultState(defaultBlockState().setValue(FACE, AttachFace.FLOOR).setValue(CUEILLIE, false).setValue(AGE, MUR));
    }

    public static FloreBlock fromJson(Properties props, double[][] boxes, JsonObject json) {
        JsonArray w = json.getAsJsonArray("shapeMur");
        double[] wall = new double[6];
        for (int i = 0; i < 6; i++) wall[i] = w.get(i).getAsDouble();
        return new FloreBlock(props.pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY), boxes, wall,
                json.get("surfaces").getAsString().equals("plafond"), !json.get("sound").getAsString().equals("grass"),
                json.has("toxique") && json.get("toxique").getAsBoolean(),
                !json.has("contour") || json.get("contour").getAsBoolean(),
                json.has("particules") ? Particules.fromJson(json.getAsJsonObject("particules")) : null);
    }

    public boolean hangs() {
        return hangs;
    }

    public boolean mushroom() {
        return mushroom;
    }

    public boolean toxic() {
        return toxic;
    }

    public boolean outlined() {
        return outlined;
    }

    /** Nom de la plante, commun à ses variantes : « morilles » pour morilles_seul et morilles_duo, « buisson » pour buisson_petit et buisson_grand. */
    public String plante() {
        if (plante == null) plante = BuiltInRegistries.BLOCK.getKey(this).getPath().replaceFirst("_(seul|duo|petit|grand|tres_grand)$", "");
        return plante;
    }

    /** Empoisonne ceux qui s'approchent, d'après ses réglages. */
    public static boolean empoisonnee(BlockState state) {
        return poison(state);
    }

    private static boolean poison(BlockState state) {
        return FloreReglages.get().plante(state).poison();
    }

    /** Champignons sur une souche (le seul modèle solide) : la souche ne se cueille pas. */
    public boolean stump() {
        return hasCollision;
    }

    /** Un champignon cueilli ne laisse que des fils de mycélium à plat (demande d'Ethan) ; il repousse au même endroit. */
    private boolean trace(BlockState state) {
        return mushroom && !stump() && state.getValue(AGE) == 0;
    }

    /** Là où un champignon a été cueilli, on peut poser un bloc. */
    @Override
    protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
        return trace(state) || super.canBeReplaced(state, context);
    }

    /** Lumière du bloc : elle revient avec la pousse. */
    public static int light(BlockState state, int light) {
        return state.hasProperty(AGE) ? light * state.getValue(AGE) / MUR : light;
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
        builder.add(FACE, CUEILLIE, AGE);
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
        return shapes[state.getValue(AGE)][state.getValue(FACE).ordinal()][index(state.getValue(FACING))];
    }

    /** Clic droit : on cueille (mini-jeu). Accroupi avec un bloc en main, on pose normalement. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) Cueillette.start(sp, sl, pos, state);
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    /** Passer dedans : ralentit et blesse selon les réglages (voir {@link Epines}). */
    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        super.entityInside(state, level, pos, entity);
        if (state.getValue(AGE) >= MUR && entity instanceof LivingEntity living) Epines.touch(state, level, pos, living);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (poison(state)) {
            Poison.tick(level, pos, state);
            level.scheduleTick(pos, this, Poison.EVERY);
        }
        if (state.getValue(CUEILLIE)) Cueillette.tick(level, pos, state);
        else if (state.getValue(AGE) < MUR) Repousse.tick(level, pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!level.isClientSide() && poison(state)) level.scheduleTick(pos, this, Poison.EVERY);
    }

    /** Filet de sécurité : relance la pousse ou le poison si la vérification régulière manque (bloc copié, posé avant la mise à jour). */
    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return true;   // le poison peut être réglé sur n'importe quelle plante
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!level.getBlockTicks().hasScheduledTick(pos, this)) tick(state, level, pos, random);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (level instanceof ServerLevel sl && !now.is(this)) Repousse.forget(sl, pos);
        super.onRemove(state, level, pos, now, moving);
    }

    /** Les racines seules, ou une plante pas encore mûre, ne donnent rien. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return state.getValue(AGE) < MUR ? List.of() : super.getDrops(state, params);
    }

    /** Cassée à la main, la plante est écrasée : elle ne se récupère qu'en la cueillant. Ses racines restent ; les casser l'enlève pour de bon. */
    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity entity, ItemStack tool) {
        player.awardStat(Stats.BLOCK_MINED.get(this));
        player.causeFoodExhaustion(0.005F);
        if (level instanceof ServerLevel sl) Cueillette.crushed(player, sl, pos, state);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (particles != null && state.getValue(AGE) >= MUR - 1) fr.pandoramc.flore.client.FloreParticle.spawn(this, particles, state, level, pos, random);
        if (poison(state) && state.getValue(AGE) >= MUR) fr.pandoramc.flore.client.FloreParticle.cloud(state, level, pos, random);
    }
}

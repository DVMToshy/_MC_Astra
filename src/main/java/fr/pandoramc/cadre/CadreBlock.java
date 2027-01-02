package fr.pandoramc.cadre;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.cadre.Cadres.Boite;
import fr.pandoramc.cadre.Cadres.Tirage;
import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.content.Formes;
import fr.pandoramc.polaroid.PhotoItem;
import fr.pandoramc.polaroid.Polaroid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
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
 * Cadre photo (champ "cadre") : accroché si on clique sur un mur, debout si on clique sur le dessus d'un bloc.
 * Debout, il regarde le joueur qui le pose, dans 16 directions comme une pancarte : FACING + CRAN x 22,5°.
 * La photo, le cadre et la taille sont tirés au hasard à la pose, comme un tableau (voir {@link Cadres}).
 */
public class CadreBlock extends ContentBlock implements EntityBlock {
    public static final BooleanProperty MUR = BooleanProperty.create("mur");
    /** Quarts de quart de tour (22,5°) ajoutés à FACING, dans le sens des aiguilles d'une montre vu du dessus. */
    public static final IntegerProperty CRAN = IntegerProperty.create("cran", 0, 3);

    private record Forme(String modele, float taille, float angle) {}

    private static final Map<Forme, VoxelShape> FORMES = new ConcurrentHashMap<>();

    private final MapCodec<CadreBlock> codec;
    /** Cadre vide (champ "cadre_vide") : son style. On y met une photo instantanée. Null : cadre au hasard. */
    @Nullable
    private final String vide;

    /** Autre support d'un code d'énigme (champ "indice") : postit, note, ardoise, graffiti. Null : un vrai cadre. */
    @Nullable
    private final String indice;

    public CadreBlock(Properties properties, double[][] boxes, @Nullable String vide, @Nullable String indice) {
        super(properties, boxes);
        this.vide = vide;
        this.indice = indice;
        this.codec = simpleCodec(p -> new CadreBlock(p, boxes, vide, indice));
        registerDefaultState(defaultBlockState().setValue(MUR, false).setValue(CRAN, 0));
    }

    @Nullable
    public String vide() {
        return vide;
    }

    @Nullable
    public String indice() {
        return indice;
    }

    // ---------------------------------------------------------------- forme

    /** Agrandit le modèle autour de ce point (pixels) : le milieu du mur, ou le milieu du sol. */
    public static double[] centre(boolean mur) {
        return new double[]{8, mur ? 8 : 0, mur ? 16 : 8};
    }

    /** Le cadre découpé en pixels : on garde les pixels dont le centre tombe dans une de ses boîtes. */
    private static VoxelShape forme(Forme f, boolean mur) {
        double[] o = centre(mur);
        double a = Math.toRadians(f.angle), cos = Math.cos(a), sin = Math.sin(a), marge = 0.5 / f.taille;
        List<double[]> out = new ArrayList<>();
        for (int y = 0; y < 16; y++) for (int z = -4; z < 20; z++) {
            int debut = Integer.MIN_VALUE;
            for (int x = -4; x <= 20; x++) {
                double dx = x - 7.5, dz = z - 7.5;
                double mx = 8 + dx * cos + dz * sin, mz = 8 - dx * sin + dz * cos;   // point du cadre tourné vers le nord
                boolean plein = false;
                if (x < 20) for (Boite b : Cadres.MODELES.get(f.modele)) {
                    double px = o[0] + (mx - o[0]) / f.taille, py = o[1] + (y + 0.5 - o[1]) / f.taille, pz = o[2] + (mz - o[2]) / f.taille;
                    double p = Math.toRadians(-b.angle()), ry = py - b.py(), rz = pz - b.pz();   // puis redressé
                    py = b.py() + ry * Math.cos(p) - rz * Math.sin(p);
                    pz = b.pz() + ry * Math.sin(p) + rz * Math.cos(p);
                    plein |= px >= b.x1() - marge / 2 && px <= b.x2() + marge / 2 && py >= b.y1() - marge / 2 && py <= b.y2() + marge / 2 && pz >= b.z1() - marge && pz <= b.z2() + marge;
                }
                if (plein && debut == Integer.MIN_VALUE) debut = x;
                if (!plein && debut != Integer.MIN_VALUE) {
                    out.add(new double[] {debut / 16.0, y / 16.0, z / 16.0, x / 16.0, (y + 1) / 16.0, (z + 1) / 16.0});
                    debut = Integer.MIN_VALUE;
                }
            }
        }
        return out.isEmpty() ? Shapes.block() : Formes.union(out);
    }

    /** Ce que montre le cadre posé à cet endroit. */
    public static Tirage tirage(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof CadreBlockEntity be ? be.tirage() : Cadres.defaut(level.getBlockState(pos));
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

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        boolean mur = state.getValue(MUR);
        Tirage t = tirage(level, pos);
        if (!Cadres.MODELES.containsKey(t.modele(mur))) return super.getShape(state, level, pos, context);
        return FORMES.computeIfAbsent(new Forme(t.modele(mur), t.taille(), angle(state)), f -> forme(f, mur));
    }

    /** Angle (degrés, sens des aiguilles d'une montre vu du dessus) entre le modèle tourné vers le nord et ce cadre. */
    public static float angle(BlockState state) {
        return shapeIndex(state) * 90 + (state.getValue(MUR) ? 0 : state.getValue(CRAN) * 22.5F);
    }

    // ---------------------------------------------------------------- pose

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        BlockState s;
        if (face.getAxis().isHorizontal()) {
            s = defaultBlockState().setValue(MUR, true).setValue(FACING, face);
        } else {
            int seizieme = RotationSegment.convertToSegment(context.getRotation() + 180);   // 0 = sud, 4 = ouest...
            s = defaultBlockState().setValue(FACING, Direction.from2DDataValue(seizieme / 4)).setValue(CRAN, seizieme % 4);
        }
        return s.canSurvive(context.getLevel(), context.getClickedPos()) ? s : null;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CadreBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level.getBlockEntity(pos) instanceof CadreBlockEntity be)) return;
        if (vide != null) return;
        if (level.isClientSide) be.attendre();
        else be.tirer(level.random);
    }

    /** Posé autrement que par un joueur (commande, structure) : le tirage se fait juste après. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState ancien, boolean pousse) {
        super.onPlace(state, level, pos, ancien, pousse);
        if (!level.isClientSide && vide == null && !ancien.is(this)) level.scheduleTick(pos, this, 1);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        super.tick(state, level, pos, random);
        if (level.getBlockEntity(pos) instanceof CadreBlockEntity be) be.tirer(random);
    }

    // ---------------------------------------------------------------- cadre vide : la photo qu'on y met

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (vide == null || !stack.has(Polaroid.PHOTO.get()) || !(stack.getItem() instanceof PhotoItem) || !(level.getBlockEntity(pos) instanceof CadreBlockEntity be)) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (!level.isClientSide) {
            ItemStack avant = be.instantanee();
            be.mettre(stack.copyWithCount(1));
            stack.shrink(1);   // même en créatif : une photo est unique
            if (!avant.isEmpty()) rendre(player, hand, avant);
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 1, 1);
            dire(player, "Accroupi, main vide : reprendre la photo.");
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (vide == null || !(level.getBlockEntity(pos) instanceof CadreBlockEntity be)) return super.useWithoutItem(state, level, pos, player, hit);
        Polaroid.Photo photo = be.instantanee().get(Polaroid.PHOTO.get());
        boolean accroupi = player.isSecondaryUseActive();
        if (photo != null && !accroupi) {
            if (level.isClientSide) fr.pandoramc.polaroid.client.PhotoScreen.ouvrir(photo);
        } else if (!level.isClientSide) {
            if (photo != null) {
                rendre(player, InteractionHand.MAIN_HAND, be.instantanee());
                be.mettre(ItemStack.EMPTY);
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 1, 1);
            } else {
                be.changer(accroupi);
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.BLOCKS, 1, 1);
                dire(player, accroupi ? "Taille changée. Clic droit avec une photo : la mettre dans le cadre."
                        : "Forme changée. Accroupi : changer la taille. Avec une photo en main : la mettre dans le cadre.");
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static void dire(Player player, String texte) {
        player.displayClientMessage(Component.literal(texte), true);
    }

    private static void rendre(Player player, InteractionHand main, ItemStack photo) {
        if (player.getItemInHand(main).isEmpty()) player.setItemInHand(main, photo);
        else if (player.getInventory().getFreeSlot() < 0 || !player.getInventory().add(photo)) player.drop(photo, false);
    }

    /** Cadre cassé : sa photo tombe avec lui. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!state.is(now.getBlock()) && !level.isClientSide && level.getBlockEntity(pos) instanceof CadreBlockEntity be && !be.instantanee().isEmpty()) {
            Block.popResource(level, pos, be.instantanee());
        }
        super.onRemove(state, level, pos, now, moving);
    }

    private static Direction appui(BlockState state) {
        return state.getValue(MUR) ? state.getValue(FACING).getOpposite() : Direction.DOWN;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos p = pos.relative(appui(state));
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /** Le mur ou le meuble est cassé : le cadre tombe. */
    @Override
    protected BlockState updateShape(BlockState state, Direction cote, BlockState voisin, LevelAccessor level, BlockPos pos, BlockPos autre) {
        return cote == appui(state) && !state.canSurvive(level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, cote, voisin, level, pos, autre);
    }
}

package fr.pandoramc.content;

import java.util.ArrayList;
import java.util.List;
import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Un bloc décoratif créé sur la plateforme à partir d'un modèle Blockbench.
 * Il se tourne vers le joueur qui le pose ; sa forme (collisions, contour) suit les cubes du modèle, limitée à un bloc.
 *
 * Plus tard : certains de ces blocs deviendront interactifs (coffre de loot, établi...). Le type
 * d'interaction viendra de content/blocks/<id>.json ; ce bloc reste la base commune.
 */
public class ContentBlock extends HorizontalDirectionalBlock {
    private final VoxelShape[] shapes = new VoxelShape[4];   // nord, est, sud, ouest
    private final MapCodec<ContentBlock> codec;
    /** Bloc avec un feu (feu de camp...) : petites flammes, fumée et crépitements. */
    private final boolean flames;
    /** Hauteur (en pixels) des flammes (brasero : en haut du fût) ; 0 = au sol. */
    private double flameHeight;
    /** Hauteur (en pixels) d'où sort la vapeur d'une marmite ; 0 = pas de vapeur. */
    private final double steam;

    /** Échange de bloc : avec cet item (marmite...), le bloc devient {@code block}. */
    public record Swap(ResourceLocation item, ResourceLocation block) {}

    /** Clic droit avec un de ces items : le bloc devient un autre (feu de camp vide -> avec marmite ou poêle). */
    private java.util.List<Swap> put = java.util.List.of();
    /** Clic droit main vide : on reprend l'item et le bloc devient un autre (avec marmite -> vide). */
    private Swap take;

    /** Bloc agrandi ("echelle") : les morceaux de hitbox posés autour, ou null. */
    private GiantBlocks.Parts parts;

    /** Points d'où tombent des gouttes (pixels du modèle tourné vers le nord), ou null. */
    private double[][] drips;
    /** Barricade à pieux : dégâts en touchant le modèle dans une de ces zones (par direction, depuis le bloc posé) ; 0 = aucun. */
    private float spikeDamage;
    private AABB[][] spikeZones;
    /** Chaise ou lit : clic droit = s'asseoir / s'allonger à ce point du modèle, ou null. */
    private Seat seat;
    /** Toutes les places (canapé, banc, lit double) : un joueur par place. */
    private java.util.List<Seat> seats = java.util.List.of();
    /** Petit objet posé sur les meubles bas (voir {@link #lower}). */
    private boolean small;
    /** Lampe ou poêle : clic droit = devient ce bloc (allumé / éteint), ou null. */
    private ResourceLocation toggle;

    /** x, y, z en pixels du modèle : dessus de l'assise, ou haut de la tête sur le matelas (lying) ; turns = où regarde le joueur (ou la tête du lit), en quarts de tour depuis l'avant (2 = vers l'arrière). */
    public record Seat(double x, double y, double z, boolean lying, int turns) {}

    void setDrips(double[][] points) {
        this.drips = points;
    }

    @org.jetbrains.annotations.Nullable
    public Seat seat() {
        return seat;
    }

    void setSeats(java.util.List<Seat> seats) {
        this.seats = java.util.List.copyOf(seats);
        this.seat = this.seats.get(0);
    }

    void setSmall() {
        this.small = true;
    }

    void setToggle(ResourceLocation toggle) {
        this.toggle = toggle;
    }

    void setSpikes(float damage, double[][] zones) {
        this.spikeDamage = damage;
        this.spikeZones = new AABB[4][zones.length];
        for (int d = 0; d < 4; d++) {
            for (int i = 0; i < zones.length; i++) {
                double[] z = zones[i];
                spikeZones[d][i] = new AABB(turned(d, z[0], z[1], z[2]), turned(d, z[3], z[4], z[5]));
            }
        }
    }

    /** Un point du modèle (pixels, tourné vers le nord) → en blocs depuis le coin du bloc posé, pour la direction index. */
    protected static Vec3 turned(int index, double x, double y, double z) {
        return switch (index) {
            case 1 -> new Vec3(16 - z, y, x).scale(1 / 16.0);
            case 2 -> new Vec3(16 - x, y, 16 - z).scale(1 / 16.0);
            case 3 -> new Vec3(z, y, 16 - x).scale(1 / 16.0);
            default -> new Vec3(x, y, z).scale(1 / 16.0);
        };
    }

    void setFlameHeight(double pixels) {
        this.flameHeight = pixels;
    }

    void setParts(GiantBlocks.Parts parts) {
        this.parts = parts == null || parts.offsets.isEmpty() ? null : parts;
    }

    /** Toutes les cases qu'il occupe : la sienne et celles de ses morceaux. */
    public java.util.List<BlockPos> cases(BlockState state, BlockPos pos) {
        if (parts == null) return java.util.List.of(pos);
        java.util.List<BlockPos> l = new java.util.ArrayList<>(java.util.List.of(pos));
        for (BlockPos d : parts.cells(shapeIndex(state))) l.add(pos.offset(d));
        return l;
    }

    protected GiantBlocks.Parts parts() {
        return parts;
    }

    /** Forme du morceau au décalage monde (dx, dy, dz) ; collision : là où on se cogne (sinon le contour, où on clique). */
    protected VoxelShape partShape(BlockGetter level, BlockPos pos, BlockState state, int dx, int dy, int dz, boolean collision) {
        return parts.shape(shapeIndex(state), dx, dy, dz);
    }

    /** Cases (décalages monde) où il peut avoir posé un morceau : vidées quand on l'enlève. */
    protected java.util.List<BlockPos> partCells(BlockState state) {
        return parts.cells(shapeIndex(state));
    }

    public void setSwaps(java.util.List<Swap> put, java.util.List<Swap> take) {
        this.put = put;
        this.take = take.isEmpty() ? null : take.get(0);
    }

    /** boxes = boîtes x1, y1, z1, x2, y2, z2 en pixels (0 à 16) qui suivent le modèle tourné vers le nord. */
    public ContentBlock(Properties properties, double[][] boxes) {
        this(properties, boxes, false, 0);
    }

    public ContentBlock(Properties properties, double[][] boxes, boolean flames, double steam) {
        super(properties);
        this.flames = flames;
        this.steam = steam;
        this.codec = simpleCodec(p -> new ContentBlock(p, boxes, flames, steam));
        System.arraycopy(rotatedShapes(boxes), 0, shapes, 0, 4);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    /** Les boîtes (modèle tourné vers le nord) tournées pour chaque direction : nord, est, sud, ouest. */
    protected static VoxelShape[] rotatedShapes(double[][] boxes) {
        List<double[]> nord = new ArrayList<>(), est = new ArrayList<>(), sud = new ArrayList<>(), ouest = new ArrayList<>();
        for (double[] b : boxes) {
            double x1 = b[0] / 16, y1 = b[1] / 16, z1 = b[2] / 16, x2 = b[3] / 16, y2 = b[4] / 16, z2 = b[5] / 16;
            nord.add(new double[] {x1, y1, z1, x2, y2, z2});
            est.add(new double[] {1 - z2, y1, x1, 1 - z1, y2, x2});
            sud.add(new double[] {1 - x2, y1, 1 - z2, 1 - x1, y2, 1 - z1});
            ouest.add(new double[] {z1, y1, 1 - x2, z2, y2, 1 - x1});
        }
        return new VoxelShape[] {Formes.union(nord), Formes.union(est), Formes.union(sud), Formes.union(ouest)};
    }

    /** Index dans les tableaux de formes (nord, est, sud, ouest). */
    protected static int shapeIndex(BlockState state) {
        return switch (state.getValue(FACING)) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        if (parts != null) {
            // Bloc agrandi : toutes les cases de ses morceaux doivent être libres.
            Level level = context.getLevel();
            for (BlockPos d : parts.cells(shapeIndex(state))) {
                BlockPos p = context.getClickedPos().offset(d);
                if (p.getY() >= level.getMaxBuildHeight() || !level.getBlockState(p).canBeReplaced(context)) {
                    if (!level.isClientSide && context.getPlayer() != null) {
                        context.getPlayer().displayClientMessage(net.minecraft.network.chat.Component.literal("Pas assez de place"), true);
                    }
                    return null;
                }
            }
        }
        return state;
    }

    /** Bloc agrandi : pose les morceaux invisibles de sa hitbox autour de lui. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @org.jetbrains.annotations.Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (parts == null || level.isClientSide) return;
        for (BlockPos d : parts.cells(shapeIndex(state))) {
            BlockPos p = pos.offset(d);
            if (level.getBlockState(p).canBeReplaced()) level.setBlock(p, GiantPartBlock.at(d.getX(), d.getY(), d.getZ()), Block.UPDATE_ALL);
        }
    }

    /** Bloc agrandi enlevé (pas seulement changé en sa version ouverte / fermée) : ses morceaux partent avec lui. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (parts != null && !level.isClientSide && !(now.getBlock() instanceof ContentBlock other && other.parts != null)) {
            for (BlockPos d : partCells(state)) {
                BlockPos p = pos.offset(d);
                BlockState s = level.getBlockState(p);
                if (s.getBlock() instanceof GiantPartBlock && GiantPartBlock.main(s, p).equals(pos)) {
                    level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
                }
            }
        }
        super.onRemove(state, level, pos, now, moving);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!small) return shapes[shapeIndex(state)];
        Vec3 d = state.getOffset(level, pos);
        return shapes[shapeIndex(state)].move(d.x, d.y, d.z);
    }

    /** Petit objet : il descend jusqu'au plateau du meuble de contenu posé juste dessous (jamais sur les autres blocs). */
    static Vec3 lower(BlockState state, BlockGetter level, BlockPos pos) {
        BlockPos below = pos.below();
        BlockState s = level.getBlockState(below);
        if (!(s.getBlock() instanceof GiantPartBlock) && !(s.getBlock() instanceof ContentBlock c && !c.small)) return Vec3.ZERO;
        VoxelShape shape = s.getShape(level, below);
        double top = shape.isEmpty() ? 1 : shape.max(Direction.Axis.Y, 0.5, 0.5);
        if (!(top > 0.1)) top = shape.isEmpty() ? 1 : shape.max(Direction.Axis.Y);
        return top > 0.1 && top < 1 ? new Vec3(0, top - 1, 0) : Vec3.ZERO;
    }

    /** Le bloc cible, tourné comme celui-ci. */
    private static BlockState swapped(BlockState state, ResourceLocation id) {
        Block target = BuiltInRegistries.BLOCK.get(id);
        if (!(target instanceof ContentBlock)) return null;
        return target.defaultBlockState().setValue(FACING, state.getValue(FACING));
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        ResourceLocation held = BuiltInRegistries.ITEM.getKey(stack.getItem());
        Swap swap = put.stream().filter(s -> s.item().equals(held)).findFirst().orElse(null);
        if (swap == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        BlockState next = swapped(state, swap.block());
        if (next == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide) {
            level.setBlock(pos, next, Block.UPDATE_ALL);
            if (!player.getAbilities().instabuild) stack.shrink(1);
            level.playSound(null, pos, SoundEvents.LANTERN_PLACE, SoundSource.BLOCKS, 0.8F, 0.9F);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (seat != null && !player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                // La place libre la plus proche de l'endroit visé ; toutes prises : « Déjà occupé ».
                java.util.function.Function<Seat, Vec3> place = q -> turned(shapeIndex(state), q.x(), q.y(), q.z()).add(Vec3.atLowerCornerOf(pos));
                java.util.List<Seat> near = seats.stream()
                        .sorted(java.util.Comparator.comparingDouble(q -> place.apply(q).distanceToSqr(hit.getLocation()))).toList();
                Seat s = near.stream().filter(q -> fr.pandoramc.assise.Assises.libre(level, place.apply(q))).findFirst().orElse(near.get(0));
                fr.pandoramc.assise.Assises.installer(level, pos, player, place.apply(s), state.getValue(FACING).toYRot() + 90 * s.turns(), s.lying());
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        BlockState other = toggle == null || player.isShiftKeyDown() ? null : swapped(state, toggle);
        if (other != null) {
            if (!level.isClientSide) {
                level.setBlock(pos, other, Block.UPDATE_ALL);
                boolean fire = flames || ((ContentBlock) other.getBlock()).flames;
                level.playSound(null, pos, !fire ? SoundEvents.LEVER_CLICK : flames ? SoundEvents.FIRE_EXTINGUISH : SoundEvents.FLINTANDSTEEL_USE,
                        SoundSource.BLOCKS, 0.5F, 1.2F);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        // Shift + clic droit, main vide : on reprend la marmite / la poêle.
        if (take == null || !player.getMainHandItem().isEmpty() || !player.isShiftKeyDown()) return InteractionResult.PASS;
        BlockState next = swapped(state, take.block());
        ItemStack item = new ItemStack(BuiltInRegistries.ITEM.get(take.item()));
        if (next == null || item.isEmpty()) return InteractionResult.PASS;
        if (!level.isClientSide) {
            level.setBlock(pos, next, Block.UPDATE_ALL);
            if (!player.addItem(item)) player.drop(item, false);
            level.playSound(null, pos, SoundEvents.LANTERN_BREAK, SoundSource.BLOCKS, 0.8F, 1.0F);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Feu : marcher dessus brûle, comme un bloc de magma (sauf en restant accroupi). */
    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (flames && !level.isClientSide && entity instanceof LivingEntity && !entity.isSteppingCarefully()
                && !entity.fireImmune() && entity.getY() >= pos.getY() + Math.max(0, flameHeight - 4) / 16) {
            entity.hurt(level.damageSources().hotFloor(), 1.0F);
        }
        prick(state, level, pos, pos, shapes[shapeIndex(state)], entity);
        super.entityInside(state, level, pos, entity);
    }

    /**
     * Pieux et barbelés : toucher le modèle blesse et ralentit, on ne peut donc pas l'escalader.
     * cell / shape = la case touchée et sa hitbox (le bloc posé ou un de ses morceaux).
     */
    void prick(BlockState state, Level level, BlockPos pos, BlockPos cell, VoxelShape shape, Entity entity) {
        if (spikeDamage <= 0 || shape.isEmpty() || !(entity instanceof LivingEntity)) return;
        AABB body = entity.getBoundingBox().inflate(0.06);
        // Il faut toucher le modèle DANS la zone : être appuyé au dos de la barricade, pieux de l'autre côté, ne blesse pas.
        boolean touch = false;
        for (AABB z : spikeZones[shapeIndex(state)]) {
            AABB zone = z.move(pos);
            if (!zone.intersects(body)) continue;
            AABB common = zone.intersect(body).move(-cell.getX(), -cell.getY(), -cell.getZ());
            if (touch = Shapes.joinIsNotEmpty(shape, Shapes.create(common), net.minecraft.world.phys.shapes.BooleanOp.AND)) break;
        }
        if (!touch) return;
        float fall = entity.fallDistance;
        entity.makeStuckInBlock(state, new Vec3(0.5, 0.6, 0.5));
        entity.fallDistance = fall;   // tomber sur des pieux n'amortit pas la chute
        if (!level.isClientSide) entity.hurt(level.damageSources().cactus(), spikeDamage);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (drips != null) {
            for (int i = 0; i < drips.length; i++) {
                if (random.nextInt(2) == 0) continue;
                Vec3 p = turned(shapeIndex(state), drips[i][0], drips[i][1], drips[i][2]).add(Vec3.atLowerCornerOf(pos));
                level.addParticle(ParticleTypes.FALLING_WATER, p.x, p.y, p.z, 0, 0, 0);
                if (i == drips.length - 1) {
                    level.playLocalSound(p.x, p.y, p.z, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER_INTO_CAULDRON, SoundSource.BLOCKS,
                            0.25F + random.nextFloat() * 0.2F, 0.9F + random.nextFloat() * 0.3F, false);
                }
            }
        }
        if (!flames) return;
        double x = pos.getX() + 0.5, y = pos.getY() + 0.1 + flameHeight / 16, z = pos.getZ() + 0.5;
        // Crépitement du feu, entendu autour du bloc.
        if (random.nextInt(5) == 0) {
            level.playLocalSound(x, y, z, SoundEvents.CAMPFIRE_CRACKLE, SoundSource.BLOCKS,
                    0.6F + random.nextFloat(), random.nextFloat() * 0.7F + 0.6F, false);
        }
        // En dessous : petites flammes qui dansent et braises qui sautent des bûches.
        for (int i = 0; i < 3; i++) {
            if (random.nextInt(3) == 0) continue;
            level.addParticle(ParticleTypes.SMALL_FLAME, x + (random.nextDouble() - 0.5) * 0.3, y,
                    z + (random.nextDouble() - 0.5) * 0.5, 0, 0.01 + random.nextDouble() * 0.01, 0);
        }
        if (random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.FLAME, x + (random.nextDouble() - 0.5) * 0.4, y + 0.02,
                    z + (random.nextDouble() - 0.5) * 0.5, (random.nextDouble() - 0.5) * 0.02, 0.005, (random.nextDouble() - 0.5) * 0.02);
        }
        if (random.nextInt(6) == 0) {
            level.addParticle(ParticleTypes.LAVA, x + (random.nextDouble() - 0.5) * 0.3, y,
                    z + (random.nextDouble() - 0.5) * 0.4, 0, 0, 0);
        }
        // Au-dessus : vapeur de la marmite (s'il y en a une) et fumée qui monte.
        if (steam > 0 && random.nextInt(2) == 0) {
            level.addParticle(ParticleTypes.WHITE_SMOKE, x + (random.nextDouble() - 0.5) * 0.3, pos.getY() + steam / 16,
                    z + (random.nextDouble() - 0.5) * 0.3, 0, 0.02 + random.nextDouble() * 0.02, 0);
        }
        if (random.nextInt(4) == 0) {
            double top = steam > 0 ? steam / 16 + 0.05 : 0.5;
            level.addParticle(ParticleTypes.SMOKE, x + (random.nextDouble() - 0.5) * 0.5, pos.getY() + flameHeight / 16 + top,
                    z + (random.nextDouble() - 0.5) * 0.5, 0, 0.04, 0);
        }
    }
}

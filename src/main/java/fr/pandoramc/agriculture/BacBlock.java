package fr.pandoramc.agriculture;

import net.minecraft.world.level.BlockGetter;
import net.neoforged.neoforge.common.world.AuxiliaryLightManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Un bac de culture : clic droit avec des graines, un arrosoir ou la main, voir {@link Gestes}. */
public class BacBlock extends ContentBlock implements EntityBlock {
    private final Bac bac;
    /** Emplacements des plants, en pixels du modèle tourné vers le nord. */
    private final float[][] places;
    private final float legumes, champignons;
    private final MapCodec<BacBlock> codec;

    private BacBlock(Properties properties, double[][] boxes, Bac bac, float[][] places, float legumes, float champignons) {
        super(properties, boxes);
        this.bac = bac;
        this.places = places;
        this.legumes = legumes;
        this.champignons = champignons;
        this.codec = simpleCodec(p -> new BacBlock(p, boxes, bac, places, legumes, champignons));
    }

    public static BacBlock fromJson(Properties properties, double[][] boxes, String id, JsonObject json) {
        JsonArray l = json.getAsJsonArray("places");
        float[][] places = new float[l.size()][3];
        for (int i = 0; i < l.size(); i++) for (int k = 0; k < 3; k++) places[i][k] = l.get(i).getAsJsonArray().get(k).getAsFloat();
        Bac bac = Bac.parId(id);
        if (bac == null) throw new IllegalStateException("content/blocks/" + id + ".json : bac inconnu (voir agriculture.Bac)");
        return new BacBlock(properties, boxes, bac, places, json.get("legumes").getAsFloat(), json.get("champignons").getAsFloat());
    }

    public Bac bac() {
        return bac;
    }

    public float[][] places() {
        return places;
    }

    /** Taille d'une plante dans ce bac ; 0 = elle n'y pousse pas. */
    public float echelle(Plante p) {
        return p.champignon ? champignons : legumes;
    }

    /** Quarts de tour du modèle : nord, est, sud, ouest. */
    public static int tours(BlockState state) {
        return shapeIndex(state);
    }

    /** Point du modèle (pixels, tourné vers le nord) → dans le monde. */
    public static Vec3 monde(BlockState state, BlockPos pos, double x, double y, double z) {
        double[] r = switch (shapeIndex(state)) {
            case 1 -> new double[] {16 - z, x};
            case 2 -> new double[] {16 - x, 16 - z};
            case 3 -> new double[] {z, 16 - x};
            default -> new double[] {x, z};
        };
        return new Vec3(pos.getX() + r[0] / 16, pos.getY() + y / 16, pos.getZ() + r[1] / 16);
    }

    /** L'inverse : point du monde → pixels du modèle tourné vers le nord. */
    static double[] modele(BlockState state, BlockPos pos, Vec3 v) {
        double x = (v.x - pos.getX()) * 16, z = (v.z - pos.getZ()) * 16, y = (v.y - pos.getY()) * 16;
        return switch (shapeIndex(state)) {
            case 1 -> new double[] {z, y, 16 - x};
            case 2 -> new double[] {16 - x, y, 16 - z};
            case 3 -> new double[] {16 - z, y, x};
            default -> new double[] {x, y, z};
        };
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BacBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != Agriculture.BAC.get()) return null;
        BlockEntityTicker<BacBlockEntity> t = BacBlockEntity::serverTick;
        return (BlockEntityTicker<T>) t;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (bac == Bac.SAC_SUSPENDU && !MaterielBlock.plafond(context, "Le sac")) return null;
        return super.getStateForPlacement(context);
    }

    /** Les plants lumineux éclairent : le bac donne sa lumière au monde. */
    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return true;
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        AuxiliaryLightManager m = level.getAuxLightManager(pos);
        return m == null ? 0 : m.getLightAt(pos);
    }

    /** Petites lueurs qui montent des plants lumineux. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        super.animateTick(state, level, pos, random);
        if (!(level.getBlockEntity(pos) instanceof BacBlockEntity be)) return;
        int i = random.nextInt(places.length);
        Plant p = be.plant(i);
        if (p == null || !p.luit()) return;
        double haut = 0.1 + random.nextDouble() * (p.plante.champignon ? 0.35 : 0.7) * echelle(p.plante) * (p.etape() + 1) / 4;
        fr.pandoramc.flore.client.FloreParticle.lueur(level, be.monde(i).add((random.nextDouble() - 0.5) * 0.4, haut, (random.nextDouble() - 0.5) * 0.4), p.plante.lueur(), random);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer instanceof Player p && level.getBlockEntity(pos) instanceof BacBlockEntity be) be.jardinier = p.getUUID();
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!(level.getBlockEntity(pos) instanceof BacBlockEntity be)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        Gestes.Geste g = Gestes.choisir(be, player, stack, hit.getLocation());
        // Rien à faire ici : un bloc en main peut se poser, une nourriture se manger.
        if (g.rien() && !stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof ServerPlayer p) Gestes.commence(p, be, g);
        else Gestes.client.accept(be, g);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return InteractionResult.PASS;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!state.is(now.getBlock()) && level.getBlockEntity(pos) instanceof BacBlockEntity be) be.casser();
        super.onRemove(state, level, pos, now, moving);
    }
}

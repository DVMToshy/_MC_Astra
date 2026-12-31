package fr.pandoramc.trappe;

import fr.pandoramc.immobilier.Logement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Se pose dans le sol visé : elle prend la place de 2 x 2 blocs et garde leur apparence sur son couvercle. */
public class TrappeItem extends BlockItem {
    public TrappeItem(Block block, Properties props) {
        super(block, props);
    }

    @Override
    public InteractionResult useOn(UseOnContext c) {
        Level level = c.getLevel();
        Player player = c.getPlayer();
        if (player == null) return InteractionResult.FAIL;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        BlockPos vise = c.getClickedPos();
        // Herbe, neige : le sol est dessous. Sur le côté d'un trou : dans le trou.
        if (level.getBlockState(vise).canBeReplaced()) vise = vise.below();
        else if (c.getClickedFace() != Direction.UP) vise = vise.relative(c.getClickedFace());
        Direction f = c.getHorizontalDirection(), droite = f.getClockWise();
        // La case visée est devant lui ; l'autre est du côté du bloc où il vise.
        Vec3 h = c.getClickLocation().subtract(Vec3.atCenterOf(c.getClickedPos()));
        BlockPos p0 = vise.relative(f);
        if (h.x * droite.getStepX() + h.z * droite.getStepZ() < 0) p0 = p0.relative(droite.getOpposite());
        BlockState[] sol = new BlockState[4];
        String non = refus(level, player, p0, f, sol);
        if (non != null) {
            Trappes.dire(player, non);
            return InteractionResult.FAIL;
        }
        BlockState s = getBlock().defaultBlockState().setValue(TrappeBlock.FACING, f);
        for (int q = 0; q < 4; q++) {
            BlockPos p = p0.offset(TrappeBlock.decalage(f, q));
            if (!player.hasInfiniteMaterials()) Block.dropResources(level.getBlockState(p), level, p, null, player, player.getMainHandItem());
            level.setBlock(p, s.setValue(TrappeBlock.PARTIE, q), Block.UPDATE_ALL);
        }
        if (level.getBlockEntity(p0) instanceof TrappeBlockEntity be) be.pose(player.getUUID(), sol);
        level.playSound(null, p0, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 1, 0.7F);
        level.playSound(null, p0, sol[0].getSoundType(level, p0, player).getPlaceSound(), SoundSource.BLOCKS, 1, 0.8F);
        c.getItemInHand().consume(1, player);
        return InteractionResult.CONSUME;
    }

    /** Pourquoi elle ne peut pas aller là, ou null ; remplit {@code sol}. */
    @Nullable
    private static String refus(Level level, Player player, BlockPos p0, Direction f, BlockState[] sol) {
        BlockState modele = null;
        for (int q = 0; q < 4; q++) {
            BlockPos p = p0.offset(TrappeBlock.decalage(f, q));
            BlockState s = level.getBlockState(p);
            if (level.isOutsideBuildHeight(p) || !level.mayInteract(player, p) || !player.mayUseItemAt(p, Direction.UP, player.getMainHandItem())) return "Impossible de creuser ici.";
            if (player instanceof ServerPlayer && !Logement.peutConstruire(player, p)) return "C'est un logement privé.";
            if (s.hasBlockEntity() || s.getDestroySpeed(level, p) < 0 || s.getBlock() instanceof TrappeBlock) return "Il y a déjà quelque chose dans ce sol.";
            if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) return "Il faut 2 × 2 blocs de sol dégagés.";
            if (s.isFaceSturdy(level, p, Direction.UP)) {
                sol[q] = s;
                modele = s;
            }
        }
        if (!Trappes.place(level, p0, f)) return "Il faut 2 blocs libres au-dessus, pour lever le couvercle.";
        // Au-dessus d'un trou : le sol d'à côté.
        for (BlockPos p : BlockPos.betweenClosed(p0.offset(-2, 0, -2), p0.offset(2, 0, 2))) {
            if (modele != null) break;
            BlockState s = level.getBlockState(p);
            if (s.isFaceSturdy(level, p, Direction.UP) && !s.hasBlockEntity() && !(s.getBlock() instanceof TrappeBlock)) modele = s;
        }
        for (int q = 0; q < 4; q++) if (sol[q] == null) sol[q] = modele == null ? Blocks.DIRT.defaultBlockState() : modele;
        return null;
    }
}

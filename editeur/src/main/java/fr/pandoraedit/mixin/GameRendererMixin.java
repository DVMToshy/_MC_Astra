package fr.pandoraedit.mixin;

import java.util.HashSet;
import java.util.Set;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Viser un bloc dont la forme dépasse de sa case (plan de travail sur 1,5 bloc, bloc décalé dans l'éditeur...).
 * Minecraft ne teste que les blocs des cases que le regard traverse : la partie qui dépasse chez le voisin
 * ne se visait pas. Après le calcul normal, on teste aussi les voisins de ces cases.
 * Le point visé est ensuite ramené près de la case du bloc (le serveur refuse un clic trop loin de sa case).
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "pick(F)V", at = @At("TAIL"))
    private void pandoraedit$pickLarge(float partialTick, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        Entity camera = mc.getCameraEntity();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (camera == null || player == null || level == null) return;
        HitResult current = mc.hitResult;
        double reach = player.blockInteractionRange();
        Vec3 from = camera.getEyePosition(partialTick);
        Vec3 to = from.add(camera.getViewVector(partialTick).scale(reach));
        double best = current == null || current.getType() == HitResult.Type.MISS ? Double.MAX_VALUE : current.getLocation().distanceToSqr(from);
        if (current != null && current.getType() != HitResult.Type.MISS) to = current.getLocation();   // rien au-delà de ce qui est déjà visé

        // Cases traversées par le regard, puis leurs voisines.
        Set<BlockPos> cells = new HashSet<>();
        BlockGetter.traverseBlocks(from, to, cells, (set, pos) -> {
            set.add(pos.immutable());
            return null;
        }, set -> null);
        Set<BlockPos> seen = new HashSet<>(cells);
        BlockHitResult found = null;
        CollisionContext ctx = CollisionContext.of(camera);
        for (BlockPos cell : cells) {
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos pos = cell.offset(dx, dy, dz);
                if (!seen.add(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) continue;
                VoxelShape shape = state.getShape(level, pos, ctx);
                if (shape.isEmpty()) continue;
                AABB b = shape.bounds();
                if (b.minX >= 0 && b.minY >= 0 && b.minZ >= 0 && b.maxX <= 1 && b.maxY <= 1 && b.maxZ <= 1) continue;   // ne dépasse pas
                BlockHitResult hit = shape.clip(from, to, pos);
                if (hit == null) continue;
                double d = hit.getLocation().distanceToSqr(from);
                if (d < best) {
                    best = d;
                    found = hit;
                }
            }
        }
        if (found != null) {
            mc.hitResult = found;
            mc.crosshairPickEntity = null;
        }
        // Point visé ramené dans la case du bloc.
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            Vec3 l = hit.getLocation();
            Vec3 c = new Vec3(clamp(l.x, pos.getX()), clamp(l.y, pos.getY()), clamp(l.z, pos.getZ()));
            if (!c.equals(l)) mc.hitResult = new BlockHitResult(c, hit.getDirection(), pos, hit.isInside());
        }
    }

    /** Le serveur accepte un point à moins d'un bloc du centre de la case : on reste juste en dessous. */
    private static double clamp(double v, int cell) {
        return Math.max(cell - 0.49, Math.min(cell + 1.49, v));
    }
}

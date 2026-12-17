package fr.pandoraedit.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoraedit.Hitboxes;
import fr.pandoraedit.Offsets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Applique le décalage de l'éditeur :
 *  - à l'affichage (Minecraft décale déjà les fleurs et les herbes avec getOffset, on ajoute le nôtre) ;
 *  - aux formes : contour de sélection, collisions, visée ;
 *  - et remplace la forme par la hitbox choisie dans l'éditeur pour ce type de bloc.
 * Les blocs qui ont leur propre décalage (fleurs...) appliquent déjà getOffset à leur forme : on ne le refait pas.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin {
    @org.spongepowered.asm.mixin.Unique
    private BlockState pandoraedit$state() {
        return (BlockState) (Object) this;
    }

    /**
     * Minecraft ne cherche les collisions dans les blocs voisins que pour les formes qui dépassent de leur bloc.
     * Une hitbox choisie dans l'éditeur ou un bloc décalé peuvent dépasser : on le signale.
     */
    @Inject(method = "hasLargeCollisionShape", at = @At("HEAD"), cancellable = true)
    private void pandoraedit$large(CallbackInfoReturnable<Boolean> cir) {
        if (Hitboxes.has(pandoraedit$state().getBlock()) || Offsets.anyMoved()) cir.setReturnValue(true);
    }

    @Inject(method = "getOffset", at = @At("RETURN"), cancellable = true)
    private void pandoraedit$offset(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Vec3> cir) {
        Vec3 o = Offsets.offset(level, pos, pandoraedit$state());
        if (o != null) cir.setReturnValue(cir.getReturnValue().add(o));
    }

    @Inject(method = "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"), cancellable = true)
    private void pandoraedit$shape(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        move(level, pos, cir);
    }

    /** La version sans contexte lit un cache : si le bloc est décalé, on passe par la version complète (décalée). */
    @Inject(method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("HEAD"), cancellable = true)
    private void pandoraedit$collisionCached(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
        BlockState state = pandoraedit$state();
        if (!state.hasOffsetFunction() && (Hitboxes.has(state.getBlock()) || Offsets.offset(level, pos, state) != null)) {
            cir.setReturnValue(pandoraedit$state().getCollisionShape(level, pos, CollisionContext.empty()));
        }
    }

    @Inject(method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"), cancellable = true)
    private void pandoraedit$collision(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        move(level, pos, cir);
    }

    @Inject(method = "getVisualShape", at = @At("RETURN"), cancellable = true, require = 0)
    private void pandoraedit$visual(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        move(level, pos, cir);
    }

    @Inject(method = "getInteractionShape", at = @At("RETURN"), cancellable = true, require = 0)
    private void pandoraedit$interaction(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
        move(level, pos, cir);
    }

    private void move(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
        BlockState state = pandoraedit$state();
        if (state.hasOffsetFunction()) return;
        VoxelShape shape = cir.getReturnValue();
        if (shape.isEmpty()) return;   // pas de collision / pas de contour : on n'en ajoute pas
        VoxelShape custom = Hitboxes.get(state);
        Vec3 o = Offsets.offset(level, pos, state);
        if (custom == null && o == null) return;
        if (custom != null) shape = custom;
        if (o != null) shape = shape.move(o.x, o.y, o.z);
        cir.setReturnValue(shape);
    }
}

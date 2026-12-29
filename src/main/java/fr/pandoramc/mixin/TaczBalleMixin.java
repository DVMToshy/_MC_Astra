package fr.pandoramc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.tacz.guns.entity.EntityKineticBullet;

import fr.pandoramc.armes.Impacts;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Au moment où TaCZ annonce un trou de balle aux joueurs, le serveur le garde. Sans TaCZ, ce fichier ne sert pas. */
@Pseudo
@Mixin(value = EntityKineticBullet.class, remap = false)
public abstract class TaczBalleMixin {
    @Inject(method = "onHitBlock(Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At(value = "INVOKE", target = "Lcom/tacz/guns/entity/EntityKineticBullet;sendBulletHitBlockEffect(Lnet/minecraft/server/level/ServerLevel;Lcom/tacz/guns/network/message/ServerMessageBulletHitBlock;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)V"),
            remap = false)
    private void pandoramc$impact(BlockHitResult hit, Vec3 debut, Vec3 fin, CallbackInfo ci) {
        if (((EntityKineticBullet) (Object) this).level() instanceof ServerLevel level) Impacts.touche(level, hit);
    }
}

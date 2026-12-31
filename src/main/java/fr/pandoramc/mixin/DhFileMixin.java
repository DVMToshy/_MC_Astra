package fr.pandoramc.mixin;

import java.util.concurrent.locks.LockSupport;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons 3.5.0 : tant qu'un morceau du monde attend d'être simplifié, ce fil tourne à vide et occupe un coeur entier, sur le serveur
 * comme chez les joueurs. Une milliseconde de repos entre deux tours suffit : il en traite encore jusqu'à mille par seconde.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateQueueManager", remap = false)
public abstract class DhFileMixin {
    @Inject(method = "processQueue", at = @At("TAIL"), remap = false, require = 0)
    private void pandoramc$repos(CallbackInfo ci) {
        LockSupport.parkNanos(1_000_000L);
    }
}

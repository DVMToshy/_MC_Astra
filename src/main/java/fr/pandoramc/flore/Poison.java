package fr.pandoramc.flore;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Plante toxique ("toxique" dans content/blocks, ex. la vesse) : une fois mûre, elle empoisonne les joueurs dans son rayon.
 * Rayon, force, durée et passage à travers les murs : {@link FloreReglages}.
 */
public final class Poison {
    /** Une vérification par seconde. */
    static final int EVERY = 20;

    private Poison() {}

    static void tick(ServerLevel level, BlockPos pos, BlockState state) {
        FloreReglages.Settings s = FloreReglages.get();
        if (!s.poison() || state.getValue(FloreBlock.AGE) < FloreBlock.MUR) return;
        Vec3 from = source(state, pos);
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isCreative() || player.isSpectator()) continue;
            Vec3 body = player.position().add(0, player.getBbHeight() / 2, 0);
            if (body.distanceToSqr(from) > s.rayon() * s.rayon()) continue;
            if (!s.murs() && !open(level, from, player.getEyePosition()) && !open(level, from, body)) continue;
            // Renouvelé seulement à la fin : relancé chaque seconde, le poison de Minecraft pourrait ne jamais blesser.
            MobEffectInstance now = player.getEffect(MobEffects.POISON);
            if (now != null && now.getAmplifier() >= s.force() - 1 && !now.endsWithin(EVERY)) continue;
            // Sans les particules de potion autour du joueur : le nuage de la plante suffit. L'icône reste affichée.
            player.addEffect(new MobEffectInstance(MobEffects.POISON, s.poisonSec() * 20, s.force() - 1, false, false, true));
            if (now == null) player.displayClientMessage(Component.literal("L'air est toxique ici.").withColor(0xC9D44A), true);
        }
    }

    /** Milieu du bloc, un peu décollé de la surface. */
    public static Vec3 source(BlockState state, BlockPos pos) {
        return Vec3.atCenterOf(pos).relative(FloreBlock.outward(state), 0.1);
    }

    /** Aucun mur entre les deux points. */
    public static boolean open(Level level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()))
                .getType() == HitResult.Type.MISS;
    }
}

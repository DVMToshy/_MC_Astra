package fr.pandoramc.flore;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Plantes qui blessent quand on passe dedans, comme les ronces (Systèmes › Flore › Dégâts). */
final class Epines {
    /** Moment de la dernière piqûre de chacun : plusieurs plantes côte à côte ne piquent pas plus vite qu'une seule. */
    private static final Map<LivingEntity, Long> LAST = new WeakHashMap<>();

    private Epines() {}

    /** Appelé à chaque instant passé dans le bloc, côté joueur (pour le ralentir sans à-coups) et côté serveur. */
    static void touch(BlockState state, Level level, BlockPos pos, LivingEntity entity) {
        FloreReglages.Contact s = FloreReglages.get().plante(state).contact();
        if (!s.blesse() && s.ralentit() == 0) return;
        if (!(entity instanceof Player) && !s.animaux() || entity.isSpectator()) return;
        AABB plant = state.getShape(level, pos).bounds().move(pos);
        if (!plant.intersects(entity.getBoundingBox())) return;
        if (s.ralentit() > 0 && !(entity instanceof Player p && p.getAbilities().flying)) {
            double k = 1 - s.ralentit() / 100.0;
            entity.makeStuckInBlock(state, new Vec3(k, Math.max(k, 0.75), k));
        }
        if (level.isClientSide() || !s.blesse() || s.accroupi() && entity.isSteppingCarefully()) return;
        boolean moving = Math.abs(entity.getX() - entity.xOld) >= 0.003 || Math.abs(entity.getY() - entity.yOld) >= 0.003 || Math.abs(entity.getZ() - entity.zOld) >= 0.003;
        if (!moving && !s.immobile()) return;
        long now = level.getGameTime();
        Long last = LAST.get(entity);
        if (last != null && now >= last && now - last < s.delai() * 2L) return;
        // La piqûre d'un buisson laisse des coupures (voir Blessures) ; sans coupures, un dégât simple.
        DamageSource source = s.coupures() ? level.damageSources().sweetBerryBush() : level.damageSources().generic();
        if (!entity.hurt(source, s.degats())) return;
        LAST.put(entity, now);
        level.playSound(null, entity.blockPosition(), SoundEvents.SWEET_BERRY_BUSH_PLACE, SoundSource.BLOCKS, 0.7F, 0.8F + level.random.nextFloat() * 0.3F);
    }
}

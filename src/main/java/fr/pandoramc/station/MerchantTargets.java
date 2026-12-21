package fr.pandoramc.station;

import fr.pandoramc.mob.Mobs;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Option « Attaquable par les mobs » des PNJ marchands : les monstres hostiles les prennent pour cible.
 * Les monstres de Minecraft reçoivent ce but en arrivant dans le monde ; ceux du mod l'ont dans leur cerveau.
 */
public final class MerchantTargets {
    private MerchantTargets() {}

    /** Un PNJ marchand que les monstres ont le droit d'attaquer. */
    public static boolean attackable(LivingEntity e) {
        return e instanceof MerchantNpc npc && npc.isAlive() && npc.config().attackable;
    }

    /** But de ciblage : le marchand attaquable le plus proche, lâché dès que l'option est coupée. */
    public static NearestAttackableTargetGoal<MerchantNpc> goal(Mob mob) {
        return goal(mob, e -> true);
    }

    /** Pareil, mais seulement les marchands acceptés par {@code also} (un bandit épargne certaines factions). */
    public static NearestAttackableTargetGoal<MerchantNpc> goal(Mob mob, java.util.function.Predicate<LivingEntity> also) {
        return new NearestAttackableTargetGoal<>(mob, MerchantNpc.class, 10, true, false, e -> attackable(e) && also.test(e)) {
            @Override
            public boolean canContinueToUse() {
                return attackable(mob.getTarget()) && also.test(mob.getTarget()) && super.canContinueToUse();
            }
        };
    }

    /** Un bandit réglé « Attaqué par les mobs ». */
    public static boolean attackableBandit(LivingEntity e) {
        return e instanceof fr.pandoramc.mob.Bandit b && b.isAlive() && b.attackedByMobs();
    }

    /** But de ciblage : le bandit attaquable le plus proche (accepté par {@code also}). */
    public static NearestAttackableTargetGoal<fr.pandoramc.mob.Bandit> banditGoal(Mob mob, java.util.function.Predicate<LivingEntity> also) {
        return new NearestAttackableTargetGoal<>(mob, fr.pandoramc.mob.Bandit.class, 10, true, false, e -> attackableBandit(e) && also.test(e)) {
            @Override
            public boolean canContinueToUse() {
                return attackableBandit(mob.getTarget()) && also.test(mob.getTarget()) && super.canContinueToUse();
            }
        };
    }

    /** Monstres hostiles de Minecraft (zombies, squelettes…) ; pas les neutres comme les endermen. */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof Mob mob) || !(mob instanceof Enemy)) return;
        if (mob instanceof NeutralMob || mob instanceof Mobs.Custom) return;
        mob.targetSelector.addGoal(3, goal(mob));
        mob.targetSelector.addGoal(3, banditGoal(mob, e -> true));
    }
}

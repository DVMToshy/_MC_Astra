package fr.pandoramc.mob;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Enemy;

/**
 * Qui chasse quel animal. Les mutants s'en prennent à tous les animaux, jamais aux monstres ni aux autres
 * mutants ; le loup chasse tous les animaux, sauf les loups et les ours. S'active par mob dans Systèmes › Mob.
 */
public final class Chasse {
    private Chasse() {}

    /** Un animal : du mod ou de Minecraft, ni monstre, ni mutant, ni humain. */
    public static boolean animal(LivingEntity e) {
        Mobs.Def d = Mobs.def(e.getType());
        if (d == null) return e instanceof Animal && !(e instanceof Enemy);
        return switch (d.famille()) {
            case PREDATEUR, GIBIER, ELEVAGE, COMPAGNON, PETIT -> true;
            case MONSTRE, HUMAIN, MUTANT -> false;
        };
    }

    /** Un prédateur naturel : les loups et les ours, qui ne se chassent pas entre eux. */
    private static boolean predateur(LivingEntity e) {
        Mobs.Def d = Mobs.def(e.getType());
        return d != null ? d.famille() == Famille.PREDATEUR
                : e.getType() == EntityType.WOLF || e.getType() == EntityType.POLAR_BEAR;
    }

    static boolean proie(LivingEntity chasseur, LivingEntity e) {
        return animal(e) && !e.isInvulnerable() && !(predateur(chasseur) && predateur(e));
    }
}

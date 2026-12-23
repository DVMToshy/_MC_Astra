package fr.pandoramc.mob;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/**
 * Raton laveur : bâti sur le rat (mêmes comportements, il fuit les joueurs), en plus gros.
 * À l'arrêt, il cherche à manger le museau au sol, ou se dresse pour renifler et se frotter les mains.
 */
public class RatonLaveur extends Rat {
    public static final String ID = "raton_laveur";
    public static final String[] COLORS = {"sauvage"};
    /** Il fouille le sol deux fois plus souvent qu'il ne se dresse. */
    private static final Geste[] GESTES = {Geste.CHERCHE, Geste.CHERCHE, new Geste("renifle", 70)};

    public RatonLaveur(EntityType<? extends RatonLaveur> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 10.0)
                .add(Attributes.ATTACK_DAMAGE, 2.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String[] colors() {
        return COLORS;
    }

    @Override
    public Geste[] gestes() {
        return GESTES;
    }

    @Override
    protected int gesteChance() {
        return 80;
    }

    @Override
    public float stride() {
        return 1.3F;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.FOX_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.FOX_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 1.2F + (random.nextFloat() - 0.5F) * 0.2F;
    }
}

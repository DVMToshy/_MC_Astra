package fr.pandoramc.mob;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ours : solitaire et territorial. De loin, il se dresse sur ses pattes arrière et rugit avant de charger ;
 * il mord ou donne un grand coup de griffe qui repousse. L'ours mutant est plus gros et transmet l'infection.
 */
public class Ours extends Fauve {
    public static final String ID = "ours", MUTANT = "ours_mutant";
    public static final String[] COLORS = {"brun", "noir"}, COLORS_MUTANT = {"mutant"};
    private static final Geste[] GESTES = {new Geste("renifle", 100), new Geste("dresse", 77)};
    private static final Attaque[] ATTAQUES = {new Attaque("morsure", 29, 10, "morsure"), new Attaque("griffe", 31, 13, "griffe")};

    public Ours(EntityType<? extends Ours> type, Level level) {
        super(type, level);
        xpReward = 10;
    }

    @Override
    protected boolean mutant() {
        return getType() == Mobs.OURS_MUTANT.get();
    }

    @Override
    public String id() {
        return mutant() ? MUTANT : ID;
    }

    @Override
    public String[] colors() {
        return mutant() ? COLORS_MUTANT : COLORS;
    }

    @Override
    public Geste[] gestes() {
        return GESTES;
    }

    @Override
    protected Attaque[] attaques() {
        return ATTAQUES;
    }

    @Override
    protected Attaque choisirAttaque() {
        return ATTAQUES[random.nextInt(ATTAQUES.length)];
    }

    @Override
    protected double portee() {
        return 1.15;
    }

    @Override
    protected int gesteMenace() {
        return 1;
    }

    @Override
    protected int menaceTicks() {
        return 74;
    }

    @Override
    protected void crier() {
        son(SoundEvents.POLAR_BEAR_WARNING, 2F);
    }

    @Override
    protected void crierAttaque() {
        son(SoundEvents.POLAR_BEAR_WARNING, 1F);
    }

    /** Le coup de griffe repousse en plus. */
    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        boolean hurt = super.doHurtTarget(target);
        if (hurt && griffe() && target instanceof LivingEntity e) e.knockback(0.7, getX() - e.getX(), getZ() - e.getZ());
        return hurt;
    }

    @Override
    public float walkCycle() {
        return 0.73F;
    }

    @Override
    public float runCycle() {
        return 1.87F;
    }

    @Override
    public float grandeur() {
        return mutant() ? 2.2F : 1.65F;
    }

    @Override
    public float previewZoom() {
        return 1.45F;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return isAggressive() || random.nextInt(3) == 0 ? SoundEvents.POLAR_BEAR_AMBIENT : null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.POLAR_BEAR_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.POLAR_BEAR_DEATH;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.POLAR_BEAR_STEP, 0.2F, getVoicePitch());
    }
}

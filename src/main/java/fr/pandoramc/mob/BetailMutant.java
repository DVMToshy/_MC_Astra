package fr.pandoramc.mob;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** Version mutante d'un animal d'élevage ({@link Elevage}) : plus grosse, hostile, et on ne l'apprivoise pas. */
public class BetailMutant extends Rat implements Enemy {
    private static final String[] PELAGE = {"mutant"}, PELAGE_F = {"mutante"};
    private static final Geste[] GESTES = {new Geste("mange", 92), new Geste("secoue", 27), new Geste("cri", 33), new Geste("morsure", 20)};
    private static final Geste[] VOLAILLE = {new Geste("mange", 83), new Geste("secoue", 25), new Geste("cri", 33), new Geste("morsure", 18)};

    // Pas de valeur de départ : le constructeur du Rat s'en sert avant qu'elle soit posée.
    private Elevage race;

    public BetailMutant(EntityType<? extends BetailMutant> type, Level level) {
        super(type, level);
        xpReward = 5;
    }

    public Elevage race() {
        if (race == null) race = Elevage.de(getType());
        return race;
    }

    /** Fichier de la texture : accordé avec le nom de l'animal. */
    public static String[] pelage(Elevage e) {
        return e.mutant.id().endsWith("mutante") ? PELAGE_F : PELAGE;
    }

    @Override
    public String id() {
        return race().mutant.id();
    }

    @Override
    public String[] colors() {
        return pelage(race());
    }

    @Override
    public Geste[] gestes() {
        return race().volaille() ? VOLAILLE : GESTES;
    }

    @Override
    protected int gestesLibres() {
        return 3;
    }

    @Override
    protected int gesteAttaque() {
        return 3;
    }

    @Override
    public float grandeur() {
        return race().mutant.grandeur();
    }

    @Override
    public float walkCycle() {
        return race().forme.marche();
    }

    @Override
    public float runCycle() {
        return race().forme.course();
    }

    @Override
    public boolean montre(String os) {
        return !os.endsWith("_m");
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(0.8 * getScale(), 0.6 * getScale(), 0.8 * getScale());
    }

    /** Une volaille ne se fait pas mal en tombant. */
    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return !race().volaille() && super.causeFallDamage(distance, multiplier, source);
    }

    // La voix de l'animal, plus grave et cassée.

    @Override
    protected SoundEvent getAmbientSound() {
        return race().voix.cri().get();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return race().voix.blesse().get();
    }

    @Override
    protected SoundEvent getDeathSound() {
        return race().voix.mort().get();
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(race().voix.pas().get(), 0.2F, 0.7F);
    }

    @Override
    public float getVoicePitch() {
        return Mth.clamp(race().voix.hauteur() * 0.6F + (random.nextFloat() - 0.5F) * 0.15F, 0.4F, 1F);
    }
}

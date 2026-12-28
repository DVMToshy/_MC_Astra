package fr.pandoramc.mob;

import java.util.List;

import fr.pandoramc.mob.Espece.Accouplement;
import fr.pandoramc.mob.Espece.Etape;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Chat errant : c'est lui qui choisit de venir. Adopté et laissé libre, il chasse les rats et les mulots autour de la maison. */
public class Chat extends Adoptable {
    public static final String ID = "chat";
    public static final String[] COLORS = {"calico", "tigre", "noir", "roux"};
    public static final Espece ESPECE = new Espece("Chat", "Chatte", "Chaton", Espece.aliments("repas_chat"), "du poisson, du poulet cru ou du rongeur",
            List.of(
                    Etape.patienter(15, Espece.ACCROUPI_IMMOBILE, "Accroupis-toi à moins de 7 blocs et ne bouge plus : c'est lui qui vient."),
                    Etape.donner(Espece.aliments("poisson"), 3, 6, Espece.ACCROUPI, "Reste accroupi et tends-lui du poisson.",
                            "Accroupis-toi : debout, tu lui fais peur."),
                    Etape.caresser(3, 6, Espece.ACCROUPI, "Toujours accroupi, caresse-le doucement, main vide.", "Accroupis-toi : debout, tu lui fais peur.")),
            new Accouplement(Espece.aliments("poisson"), Espece.NUIT, "Les chats ne se cherchent que la nuit.", false, 2,
                    "Rassasiés et la nuit, donne du poisson au mâle et à la femelle."),
            false);
    private static final Geste[] GESTES = {new Geste("toilette", 100), new Geste("renifle", 80), new Geste("mange", 50), new Geste("content", 50),
            new Geste("morsure", 17)};

    public Chat(EntityType<? extends Chat> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 10.0)
                .add(Attributes.ATTACK_DAMAGE, 3.0)
                .add(Attributes.MOVEMENT_SPEED, 0.36)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    public Espece espece() {
        return ESPECE;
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
    protected int gestesLibres() {
        return 2;
    }

    @Override
    protected int gesteChance() {
        return 220;
    }

    @Override
    protected void showGeste(int geste) {
        super.showGeste(geste);
        if (gestes()[geste].anim().equals("content")) playSound(SoundEvents.CAT_PURR, 0.8F, getVoicePitch());
    }

    @Override
    protected boolean proie(LivingEntity cible) {
        return cible.getClass() == Rat.class || cible instanceof Mulot;
    }

    /** Un chat retombe sur ses pattes. */
    @Override
    protected int calculateFallDamage(float distance, float multiplier) {
        return super.calculateFallDamage(Math.max(0F, distance - 8F), multiplier);
    }

    @Override
    public float walkCycle() {
        return 0.226F;
    }

    @Override
    public float runCycle() {
        return 0.75F;
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return estApprivoise() ? SoundEvents.CAT_AMBIENT : SoundEvents.CAT_STRAY_AMBIENT;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 500;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.CAT_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.CAT_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 1F + 0.5F * enfance() + (random.nextFloat() - 0.5F) * 0.15F;
    }
}

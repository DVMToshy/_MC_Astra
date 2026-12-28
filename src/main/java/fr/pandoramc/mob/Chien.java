package fr.pandoramc.mob;

import java.util.List;

import fr.pandoramc.mob.Espece.Accouplement;
import fr.pandoramc.mob.Espece.Etape;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Chien errant : rôde autour des joueurs, se laisse gagner par la viande. Adopté, il suit, garde et défend son maître. */
public class Chien extends Adoptable {
    public static final String ID = "chien";
    public static final String[] COLORS = {"berger", "noir_feu", "tachete", "sable"};
    public static final Espece ESPECE = new Espece("Chien", "Chienne", "Chiot", Espece.aliments("repas_chien"), "de la viande",
            List.of(
                    Etape.jeter(Espece.aliments("viande"), 3, "Jette-lui de la viande crue au sol et laisse-le venir la manger."),
                    Etape.donner(Espece.aliments("viande"), 2, 8, Espece.ACCROUPI, "Accroupis-toi et tends-lui de la viande crue.",
                            "Accroupis-toi : debout, tu lui fais peur."),
                    Etape.caresser(2, 8, Espece.ACCROUPI, "Reste accroupi et caresse-le, main vide.", "Accroupis-toi : debout, tu lui fais peur.")),
            new Accouplement(Espece.aliments("viande_cuite"), (a, j) -> !a.level().canSeeSky(a.blockPosition().above()),
                    "Il leur faut un abri : mets-les sous un toit.", false, 2,
                    "Rassasiés et sous un toit, donne de la viande cuite au mâle et à la femelle."),
            true);
    private static final Geste[] GESTES = {new Geste("renifle", 80), new Geste("aboie", 30), new Geste("mange", 50), new Geste("content", 50),
            new Geste("morsure", 17)};

    public Chien(EntityType<? extends Chien> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 24.0)
                .add(Attributes.ATTACK_DAMAGE, 4.0)
                .add(Attributes.MOVEMENT_SPEED, 0.38)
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
        return 260;
    }

    @Override
    protected void showGeste(int geste) {
        super.showGeste(geste);
        if (gestes()[geste].anim().equals("aboie")) playSound(SoundEvents.WOLF_AMBIENT, 1F, getVoicePitch());
    }

    // Cycles mesurés sur les animations : longueur d'une foulée, à la taille 1.

    @Override
    public float walkCycle() {
        return 0.42F;
    }

    @Override
    public float runCycle() {
        return 1.33F;
    }

    @Override
    public float grandeur() {
        return 1.15F;
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return estApprivoise() && faim() < 25 ? SoundEvents.WOLF_WHINE : random.nextInt(3) == 0 ? SoundEvents.WOLF_PANT : null;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 300;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.WOLF_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.WOLF_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 1F + 0.5F * enfance() + (random.nextFloat() - 0.5F) * 0.15F;
    }
}

package fr.pandoramc.mob;

import java.util.List;

import fr.pandoramc.mob.Espece.Accouplement;
import fr.pandoramc.mob.Espece.Etape;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Chien mutant : hostile, mâchoire fendue en deux. Il ne respecte que la force : presque mort, il se soumet un moment
 * à celui qui l'a battu ; c'est là qu'on peut le nourrir et l'adopter.
 */
public class ChienMutant extends Chien implements Enemy {
    public static final String ID = "chien_mutant";
    public static final String[] COLORS = {"mutant"};
    /** Temps de soumission, en ticks, et vie sous laquelle il se soumet. */
    private static final int SOUMIS_TICKS = 90 * 20;
    private static final float SEUIL = 0.35F;
    public static final Espece ESPECE = new Espece("Chien mutant", "Chienne mutante", "Chiot mutant", Espece.aliments("repas_mutant"),
            "de la chair (humaine, mutante, pourrie) ou de la viande crue",
            List.of(
                    Etape.special(1, "Bats-le presque à mort, sans le tuer : il ne se soumet qu'au plus fort."),
                    Etape.donner(Espece.aliments("chair"), 3, 5, Espece.TOUJOURS, "Il est à terre. Vite, donne-lui de la chair : humaine, mutante ou pourrie.", ""),
                    Etape.caresser(1, 5, Espece.TOUJOURS, "Pose la main sur sa tête, main vide.", "")),
            new Accouplement(Espece.aliments("chair"), Espece.DANS_LE_NOIR, "Il y a trop de lumière ici.", false, 1,
                    "Rassasiés et dans le noir, donne de la chair au mâle et à la femelle."),
            true);
    private static final Geste[] GESTES = {new Geste("renifle", 80), new Geste("aboie", 30), new Geste("mange", 50), new Geste("content", 50),
            new Geste("morsure", 20), new Geste("griffe", 20)};
    private static final EntityDataAccessor<Boolean> SOUMIS = SynchedEntityData.defineId(ChienMutant.class, EntityDataSerializers.BOOLEAN);

    private int soumis;

    public ChienMutant(EntityType<? extends ChienMutant> type, Level level) {
        super(type, level);
        xpReward = 8;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40.0)
                .add(Attributes.ATTACK_DAMAGE, 7.0)
                .add(Attributes.MOVEMENT_SPEED, 0.34)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SOUMIS, false);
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

    /** Il mord le plus souvent, et griffe parfois. */
    @Override
    protected int gesteAttaque() {
        return geste(random.nextInt(3) == 0 ? "griffe" : "morsure");
    }

    @Override
    public float grandeur() {
        return 1.5F;
    }

    @Override
    public @Nullable String poseTenue() {
        return entityData.get(SOUMIS) ? "dort" : super.poseTenue();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean touche = super.hurt(source, amount);
        if (touche && !level().isClientSide && isAlive() && source.getEntity() instanceof ServerPlayer p && etape() == ESPECE.etapes().get(0)
                && getHealth() <= getMaxHealth() * SEUIL) {
            soumis = SOUMIS_TICKS;
            entityData.set(SOUMIS, true);
            setTarget(null);
            getNavigation().stop();
            avancer(p, 1);
        }
        return touche;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide || !entityData.get(SOUMIS)) return;
        // Battu encore, adopté, ou trop attendu : il se relève.
        if (--soumis > 0 && !estApprivoise() && etape() != ESPECE.etapes().get(0)) {
            getNavigation().stop();
            return;
        }
        entityData.set(SOUMIS, false);
        if (!estApprivoise()) perdreConfiance();
    }

    @Override
    protected boolean epargne(LivingEntity e) {
        return entityData.get(SOUMIS) || super.epargne(e);
    }

    @Override
    protected boolean rassure(Player p) {
        return entityData.get(SOUMIS) || super.rassure(p);
    }

    @Override
    public float getVoicePitch() {
        return 0.55F + 0.3F * enfance() + (random.nextFloat() - 0.5F) * 0.1F;
    }
}

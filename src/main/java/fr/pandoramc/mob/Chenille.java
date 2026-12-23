package fr.pandoramc.mob;

import java.util.EnumSet;

import fr.pandoramc.agriculture.Chenilles;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;

/**
 * Chenille : petit animal d'ambiance très lent, bâti sur le rat (mêmes comportements et réglages).
 * Six variantes, chacune avec son propre modèle ; les taches de la luisante brillent dans le noir.
 * À l'arrêt, elle grignote le sol ou se dresse pour regarder autour d'elle. Quand on la frappe, elle se met en boule,
 * sauf si elle est réglée pour se défendre (neutre, agressive).
 * Elle grimpe dans les bacs de culture pour manger les plantes que sa variante aime, voir {@link Chenilles}.
 */
public class Chenille extends Rat {
    public static final String ID = "chenille";
    public static final String[] COLORS = {"verte", "ourson", "rayee", "epineuse", "luisante", "cornue"};
    /** Fichier du modèle de chaque variante : même squelette et mêmes animations, silhouettes différentes. */
    public static final String[] MODELES = {"chenille", "chenille_ourson", "chenille_rayee", "chenille_epineuse",
            "chenille_luisante", "chenille_cornue"};
    private static final Geste GRIGNOTE = new Geste("grignote", 80);
    /** La boule vient en dernier : elle n'est jamais tirée au hasard, voir {@link #gestesLibres()}. */
    private static final Geste[] GESTES = {GRIGNOTE, GRIGNOTE, new Geste("dresse", 80), new Geste("boule", 90)};
    private static final int BOULE = GESTES.length - 1;

    /** On vient de la frapper : elle va se mettre en boule. */
    private boolean frappee;

    /** 0 : au sol ; 1 : elle rampe dans un bac ; 2 : elle monte le long d'une paroi. */
    private static final EntityDataAccessor<Byte> GRIMPE = SynchedEntityData.defineId(Chenille.class, EntityDataSerializers.BYTE);

    /** Dernier tick où elle a grimpé : sans nouvelles, elle retombe. */
    private int grimpeTick;
    private float pente, penteAvant;

    public Chenille(EntityType<? extends Chenille> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 4.0)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.MOVEMENT_SPEED, 0.1)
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
    protected int gestesLibres() {
        return BOULE;
    }

    @Override
    protected int gesteChance() {
        return 80;
    }

    /** Le modèle fait 37 cm : elle en mesure environ 15 en jeu, la moitié du mulot. */
    @Override
    public float grandeur() {
        return 0.4F;
    }

    /** Sa boîte de collision est un peu plus large qu'elle, pour qu'on arrive à la viser. */
    @Override
    public float previewZoom() {
        return 1.9F;
    }

    /** Elle met plusieurs secondes à passer d'un bloc au suivant : on patiente plus avant de la croire coincée. */
    @Override
    protected PathNavigation createNavigation(Level level) {
        return new Navigation(this, level, 120);
    }

    // Elle avance par petites vagues : cycles bien plus courts que ceux du rat, et allures atteintes à très basse vitesse.

    @Override
    public float walkCycle() {
        return 0.2F;
    }

    @Override
    public float runCycle() {
        return 0.36F;
    }

    @Override
    public float allure() {
        return 8F;
    }

    // ---- grimper ----

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GRIMPE, (byte) 0);
    }

    /** À rappeler à chaque tick tant qu'elle grimpe (voir GRIMPE pour les valeurs). */
    public void grimper(int comment) {
        entityData.set(GRIMPE, (byte) comment);
        grimpeTick = tickCount;
    }

    public boolean monte() {
        return entityData.get(GRIMPE) == 2;
    }

    /** Joue le geste « grignote » chez tous ceux qui la voient. */
    public void grignote() {
        showGeste(0);
    }

    /** Redressée contre une paroi, 0 à 1. */
    public float pente(float partialTick) {
        return Mth.lerp(partialTick, penteAvant, pente);
    }

    @Override
    public boolean isNoGravity() {
        return super.isNoGravity() || entityData.get(GRIMPE) != 0;
    }

    /** Une chenille ne saute pas : elle passe les blocs en rampant dessus. */
    @Override
    protected float getJumpPower() {
        return 0;
    }

    /** Contre une paroi, c'est la montée qui fait onduler son corps. */
    @Override
    public void calculateEntityAnimation(boolean vertical) {
        super.calculateEntityAnimation(vertical || monte());
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            if (entityData.get(GRIMPE) != 0 && tickCount - grimpeTick > 5) entityData.set(GRIMPE, (byte) 0);
            return;
        }
        penteAvant = pente;
        pente = Mth.approach(pente, monte() ? 1 : 0, 0.1F);
    }

    // ---- boule ----

    @Override
    protected void registerGoals() {
        super.registerGoals();
        goalSelector.addGoal(0, new BouleGoal());
        goalSelector.addGoal(1, Chenilles.manger(this));
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean touched = super.hurt(source, amount);
        if (touched && !level().isClientSide && isAlive()
                && !Comportement.of(Mobs.get(id(), Comportement.KEY)).fights()) frappee = true;
        return touched;
    }

    /** En boule, elle ne bouge plus : passe avant la fuite. Les coups reçus pendant ce temps ne la font pas recommencer. */
    private class BouleGoal extends Goal {
        private int left;

        BouleGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return frappee;
        }

        @Override
        public boolean canContinueToUse() {
            return left > 0;
        }

        @Override
        public void start() {
            left = GESTES[BOULE].ticks();
            getNavigation().stop();
            showGeste(BOULE);
        }

        @Override
        public void stop() {
            frappee = false;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            left--;
        }
    }

    // ---- sons ----

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.SILVERFISH_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.SILVERFISH_DEATH;
    }

    @Override
    protected float getSoundVolume() {
        return 0.5F;
    }
}

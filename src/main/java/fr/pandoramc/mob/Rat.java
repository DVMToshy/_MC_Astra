package fr.pandoramc.mob;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * Rat : petit animal d'ambiance. Il trottine et se dresse de temps en temps pour renifler.
 * Par défaut fuyant (il détale quand on le regarde et reste caché) ; comportement réglable dans Systèmes › Mob.
 * Ses réglages (vie, taille, vitesses, distance de fuite) viennent du système Mob ; 3 pelages possibles.
 */
public class Rat extends PathfinderMob implements Mobs.Custom {
    public static final String ID = "rat";
    private static final String[] COLORS = {"classique", "urbain", "albinos"};
    /** Un geste fait à l'arrêt : son animation et sa durée en ticks (les animations sont à 24 images par seconde). */
    public record Geste(String anim, int ticks) {
        static final Geste RENIFLE = new Geste("renifle", 40);
        static final Geste CHERCHE = new Geste("cherche", 80);
    }

    private static final Geste[] GESTES = {Geste.RENIFLE};
    /** La mort dure 50 ticks, puis le corps reste un moment au sol avant de disparaître. */
    public static final int DEATH_TICKS = 80;
    /** Premier événement de geste ; le numéro du geste s'y ajoute. */
    private static final byte EVENT_GESTE = 82;
    /** Un mob qui marche au sol avance de 43,17 × (attribut de vitesse)² blocs par seconde. */
    private static final double SPEED_K = 43.17;

    private static final EntityDataAccessor<Integer> VARIANT =
            SynchedEntityData.defineId(Rat.class, EntityDataSerializers.INT);

    /** Vitesse de marche par rapport à la course (multiplie l'attribut de vitesse). */
    private double walkFactor = 0.45;

    // Côté client : ce que le modèle doit jouer.
    /** Tick où le dernier geste a commencé (-1000 = aucun) et son animation. */
    public int gesteStart = -1000;
    public String gesteAnim = "renifle";
    /** Tick où la dernière attaque a commencé (-1000 = aucune) et son animation. */
    public int attaqueStart = -1000;
    public String attaqueAnim = "morsure";
    /** Aperçu du menu Mob : animation imposée (null en jeu) et temps écoulé en ticks. */
    public @Nullable String previewAnim = null;
    public float previewTicks = 0F;

    /** Mouvement adouci, pour les modèles à peau souple (côté client). */
    public final Allure mouvement = new Allure();

    /** La harde avec laquelle il migre ({@link Migration}), côté serveur ; null pour un animal qui vit sur place. */
    @Nullable Migration.Harde harde;
    /** Depuis combien de secondes il est loin derrière sa harde. */
    int retard;
    /** Secondes pendant lesquelles il se faufile : un grand animal passe entre les troncs et les branches basses. */
    private int faufile;

    void faufiler() {
        boolean deja = faufile > 0;
        faufile = 12;
        if (!deja) refreshDimensions();
    }

    /** Appelé chaque seconde : il reprend sa largeur dès qu'il a la place. */
    void largeur() {
        if (faufile <= 0 || --faufile > 0) return;
        if (level().noCollision(this, super.getDefaultDimensions(getPose()).scale(getScale()).makeBoundingBox(position()).deflate(1.0E-3))) refreshDimensions();
        else faufile = 1;
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        EntityDimensions d = super.getDefaultDimensions(pose);
        return faufile <= 0 ? d : d.scale(Math.min(1, 0.95F / (d.width() * getScale())), Math.min(1, 1.9F / (d.height() * getScale())));
    }

    /** Une harde est gardée par {@link Migration}, qui refait venir ses animaux : les sauver aussi les doublerait. */
    @Override
    public boolean shouldBeSaved() {
        return (harde == null || isDeadOrDying()) && super.shouldBeSaved();
    }

    /** Nom du mob dans le système Mob (le mulot, bâti sur le rat, donne le sien). */
    public String id() {
        return ID;
    }

    /** Noms des pelages dans la sauvegarde, dans l'ordre des textures. */
    public String[] colors() {
        return COLORS;
    }

    /** Les gestes qu'il fait à l'arrêt, tirés au hasard. */
    public Geste[] gestes() {
        return GESTES;
    }

    /** Combien de ces gestes (les premiers) sont faits spontanément ; les autres sont des réactions. */
    protected int gestesLibres() {
        return gestes().length;
    }

    /** À l'arrêt, une chance sur tant de commencer un geste. */
    protected int gesteChance() {
        return 140;
    }

    /** Taille par rapport au rat : règle la cadence des pattes. */
    public float stride() {
        return 1F;
    }

    /** Distance parcourue pendant un cycle de marche, en blocs, à la taille 1. */
    public float walkCycle() {
        return 0.25F * stride();
    }

    /** Distance parcourue pendant un cycle de course, en blocs, à la taille 1. */
    public float runCycle() {
        return 0.9F * stride();
    }

    /** Multiplie la vitesse vue par le modèle pour choisir repos, marche ou course (plus de 1 pour un animal très lent). */
    public float allure() {
        return 1F;
    }

    /** Grossissement de base : la taille que donne le réglage « Taille » à 100 %. */
    public float grandeur() {
        return 1.3F;
    }

    public Rat(EntityType<? extends Rat> type, Level level) {
        super(type, level);
        xpReward = 1;
        if (!level.isClientSide) applyStats();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 4.0)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    /** Déplacement avec garde-fou : il ne tourne plus en rond sur les blocs à plusieurs boîtes. */
    @Override
    protected PathNavigation createNavigation(Level level) {
        return new Navigation(this, level);
    }

    /** Ses comportements (fuyant par défaut, curieux, agressif…) et ses sens, réglés dans Systèmes › Mob. */
    private Cerveau brain;

    protected Cerveau brain() {
        if (brain == null) brain = new Cerveau(this, id(), () -> walkFactor);
        return brain;
    }

    @Override
    protected void registerGoals() {
        brain().install(goalSelector, targetSelector, hunt());
        goalSelector.addGoal(5, new GesteGoal());
        if (Migration.migrateur(id())) goalSelector.addGoal(4, new Migration.MarcheGoal(this));
        if (Nourriture.herbivore(id())) goalSelector.addGoal(3, new Nourriture.RepasGoal(this));
        Goal charogne = Charogne.goal(this);
        // Un grand prédateur y va avant de suivre sa meute.
        if (charogne != null) goalSelector.addGoal(this instanceof Fauve ? 2 : 3, charogne);
    }

    /** Il baisse la tête et mange : le geste le plus proche qu'il connaît. Renvoie sa durée. */
    int gesteManger() {
        for (String nom : new String[]{"mange", "cherche", "renifle"})
            for (int i = 0; i < gestes().length; i++) if (gestes()[i].anim().equals(nom)) {
                showGeste(i);
                return gestes()[i].ticks();
            }
        return 40;
    }

    /** Quelqu'un lui fait peur en ce moment : il ne pense pas à manger. */
    boolean apeure() {
        return brain().menace();
    }

    /** Sa façon de poursuivre et d'attaquer. */
    protected Goal hunt() {
        return new MeleeAttackGoal(this, 1.0, true) {
            @Override
            public boolean canUse() {
                return brain().validTarget(getTarget()) && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return brain().validTarget(getTarget()) && super.canContinueToUse();
            }
        };
    }

    /** L'objectif des gestes à l'arrêt, pour un animal qui pose lui-même ses objectifs. */
    protected Goal gesteGoal() {
        return new GesteGoal();
    }

    /** Vitesse de marche, à donner aux déplacements (la course vaut 1). */
    protected double allureMarche() {
        return walkFactor;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VARIANT, 0);
    }

    // ---- réglages du système Mob ----

    /** Ce qui multiplie un réglage pour cet animal-là (qualités héritées de ses parents…). */
    protected double facteur(String reglage) {
        return 1;
    }

    /** Taille par rapport à l'adulte : moins de 1 pour un petit. */
    protected double tailleAge() {
        return 1;
    }

    /** Applique la taille (réglage × âge). */
    protected void applySize() {
        setBase(Attributes.SCALE, Mobs.get(id(), "taille") / 100.0 * grandeur() * tailleAge());
    }

    @Override
    public void applyStats() {
        double runSpeed = Mobs.get(id(), "course") / 10.0 * facteur("course");
        double walkSpeed = Math.min(runSpeed, Mobs.get(id(), "marche") / 10.0);
        float ratio = getMaxHealth() > 0F ? getHealth() / getMaxHealth() : 1F;
        setBase(Attributes.MAX_HEALTH, Math.max(1, Math.round(Mobs.get(id(), "vie") * facteur("vie"))));
        applySize();
        setBase(Attributes.ATTACK_DAMAGE, Mobs.get(id(), "morsure") * facteur("morsure"));
        setBase(Attributes.MOVEMENT_SPEED, Math.sqrt(runSpeed / SPEED_K));
        walkFactor = Math.sqrt(walkSpeed / runSpeed);
        if (!isDeadOrDying()) setHealth(Math.max(1F, ratio * getMaxHealth()));
        // Le comportement a pu changer : on refait ses objectifs.
        if (!level().isClientSide) {
            goalSelector.removeAllGoals(goal -> true);
            targetSelector.removeAllGoals(goal -> true);
            registerGoals();
            setBase(Attributes.FOLLOW_RANGE, brain().range());
        }
    }

    protected void setBase(Holder<Attribute> attribute, double value) {
        AttributeInstance instance = getAttribute(attribute);
        if (instance != null && instance.getBaseValue() != value) instance.setBaseValue(value);
    }

    // ---- pelage ----

    public int getVariant() {
        return Mth.clamp(entityData.get(VARIANT), 0, colors().length - 1);
    }

    @Override
    public void setVariant(int variant) {
        entityData.set(VARIANT, Mth.clamp(variant, 0, colors().length - 1));
    }

    @Override
    public void preview(String anim, float ticks, int variant) {
        previewAnim = anim;
        previewTicks = ticks;
        setVariant(variant);
    }

    /** À l'apparition : un pelage au hasard parmi ceux cochés dans le système Mob. */
    @Override
    public @Nullable SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                                  MobSpawnType spawnType, @Nullable SpawnGroupData spawnGroupData) {
        setVariant(Mobs.pickVariant(this, level, spawnType));
        return super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Couleur", colors()[getVariant()]);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        String color = tag.getString("Couleur");
        String[] names = colors();
        for (int i = 0; i < names.length; i++) if (names[i].equals(color)) setVariant(i);
    }

    // ---- gestes à l'arrêt ----

    @Override
    public void handleEntityEvent(byte id) {
        int geste = id - EVENT_GESTE;
        if (geste >= 0 && geste < gestes().length) {
            gesteStart = tickCount;
            gesteAnim = gestes()[geste].anim();
        } else super.handleEntityEvent(id);
    }

    /** Fait jouer un geste chez tous les joueurs qui le voient. */
    protected void showGeste(int geste) {
        level().broadcastEntityEvent(this, (byte) (EVENT_GESTE + geste));
    }

    /** Le geste joué quand il attaque (numéro dans {@link #gestes()}), ou -1 ; les animations « morsure » et « griffe » se voient aussi en courant. */
    protected int gesteAttaque() {
        return -1;
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (gesteAttaque() >= 0) showGeste(gesteAttaque());
        return super.doHurtTarget(target);
    }

    // ---- pose tenue (assis, couché) ----

    /** Animation en boucle qui remplace le repos (assis, couché…), ou null. Lue côté client : elle doit venir de données synchronisées. */
    public @Nullable String poseTenue() {
        return null;
    }

    /** Son collier se voit (os « collier » du modèle). */
    public boolean collier() {
        return false;
    }

    /** Ce morceau du modèle se voit : pour les os dont le nom finit par « _m » (mâle), « _f » (femelle) ou « _l » (laine). */
    public boolean montre(String os) {
        return true;
    }

    /** 1 = nouveau-né, 0 = adulte : le modèle lui fait une plus grosse tête. */
    public float enfance() {
        return 0F;
    }

    private String poseVue = "";
    private float poseK, poseKO;

    /** La pose tenue à dessiner (la dernière, pendant qu'il en sort). */
    public String poseVue() {
        return poseVue;
    }

    /** Sa part dans le dessin : 0 = debout, 1 = dans la pose. */
    public float posePart(float partialTick) {
        return Mth.lerp(partialTick, poseKO, poseK);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) return;
        mouvement.tick(this);
        String pose = poseTenue();
        poseKO = poseK;
        // D'une pose à l'autre (assis puis couché), il repasse d'abord par la position debout.
        boolean tient = pose != null && (poseVue.equals(pose) || poseK <= 0F);
        if (tient) poseVue = pose;
        poseK = Mth.approach(poseK, tient ? 1F : 0F, 0.125F);
    }

    /** De temps en temps, à l'arrêt, il fait un geste (se dresse et renifle, fouille le sol). La fuite passe avant. */
    private class GesteGoal extends Goal {
        private int left = 0;

        GesteGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return getNavigation().isDone() && onGround() && getRandom().nextInt(gesteChance()) == 0;
        }

        @Override
        public boolean canContinueToUse() {
            return left > 0;
        }

        @Override
        public void start() {
            int geste = getRandom().nextInt(gestesLibres());
            left = gestes()[geste].ticks();
            getNavigation().stop();
            showGeste(geste);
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

    // ---- mort ----

    /** La mort est animée (il tombe sur le flanc) : le corps reste un peu plus longtemps. */
    @Override
    protected void tickDeath() {
        // Puis le cadavre reste au sol le temps réglé (Systèmes › Mob › Butin et cadavre), pour le dépeçage.
        Corps.tickDeath(this, DEATH_TICKS);
    }

    // ---- divers ----

    /** La queue dépasse de sa boîte de collision : on le dessine dès qu'un bout est à l'écran. */
    @Override
    public AABB getBoundingBoxForCulling() {
        double s = getScale();
        return getBoundingBox().inflate(0.4 * s, 0.25 * s, 0.4 * s);
    }

    /** Posé par un admin (œuf ou menu Mob) : il ne disparaît pas quand les joueurs s'éloignent. */
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.RABBIT_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.RABBIT_DEATH;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        // pas de bruit de pas : il est trop léger
    }

    @Override
    public float getVoicePitch() {
        return 1.5F + (random.nextFloat() - 0.5F) * 0.2F;
    }
}

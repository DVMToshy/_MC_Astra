package fr.pandoramc.mob;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Loup : il vit en meute derrière un alpha (son dernier pelage), plus grand et plus fort. La meute suit l'alpha,
 * partage ses proies, les encercle et attaque à tour de rôle. Quand l'alpha meurt, la meute s'enfuit, puis un autre
 * loup finit par prendre sa place. L'alpha posé par un admin (œuf de meute, menu Mob) amène sa meute avec lui.
 */
public class Loup extends Fauve {
    public static final String ID = "loup", MUTANT = "loup_mutant";
    public static final String[] COLORS = {"gris", "brun", "noir", "alpha"}, COLORS_MUTANT = {"mutant", "mutant_alpha"};
    /** Fichier du modèle de chaque pelage. */
    public static final String[] MODELES = {"loup", "loup", "loup", "loup_alpha"}, MODELES_MUTANT = {"loup_mutant", "loup_mutant_alpha"};
    private static final int MENACE = 1, HURLE = 2;
    private static final Geste[] GESTES = {new Geste("renifle", 100), new Geste("menace", 50), new Geste("hurle", 92)};
    private static final Attaque[] ATTAQUES = {new Attaque("morsure", 22, 8, "morsure")};
    /** Un loup rejoint un alpha à cette distance, et la meute se prévient à cette distance. */
    private static final double RAYON = 48;
    /** Fuite après la mort de l'alpha (12 s). */
    private static final int DEROUTE = 240;

    /** L'alpha qu'il suit ; null pour l'alpha lui-même et les loups solitaires. */
    private @Nullable UUID chef;
    /** Ticks passés sans alpha. */
    private int sansChef;
    private int deroute;
    private @Nullable Vec3 danger;
    /** Posé par un admin : s'il est alpha, il fait venir sa meute à son premier tick. */
    private boolean amener;
    /** Sa cible lui vient d'un autre loup de la meute ; {@code preter} = on est en train de la lui donner. */
    private boolean empruntee, preter;
    private int oubli;
    /** C'est son tour d'attaquer (ticks restants) ; après un coup, il recule un moment. */
    private int assaut, recul;
    private boolean sensHoraire;
    /** Ticks avant de répondre au hurlement de l'alpha. */
    private int reponse;

    public Loup(EntityType<? extends Loup> type, Level level) {
        super(type, level);
        sensHoraire = random.nextBoolean();
    }

    @Override
    protected boolean mutant() {
        return getType() == Mobs.LOUP_MUTANT.get();
    }

    @Override
    public String id() {
        return mutant() ? MUTANT : ID;
    }

    @Override
    public String[] colors() {
        return mutant() ? COLORS_MUTANT : COLORS;
    }

    public boolean alpha() {
        return getVariant() == colors().length - 1;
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
    protected double portee() {
        return 0.9;
    }

    @Override
    protected int gesteMenace() {
        return MENACE;
    }

    @Override
    protected int menaceTicks() {
        return 34;
    }

    @Override
    protected void crier() {
        son(SoundEvents.WOLF_GROWL, 1.2F);
    }

    @Override
    protected void crierAttaque() {
        son(SoundEvents.WOLF_GROWL, 0.8F);
    }

    // ---- alpha ----

    /** L'alpha est plus grand, plus solide et mord plus fort que les autres (réglable). */
    @Override
    protected double facteur(String reglage) {
        if (!alpha()) return 1;
        return switch (reglage) {
            case "vie" -> Mobs.get(id(), "alpha_vie") / 100.0;
            case "morsure" -> Mobs.get(id(), "alpha_degats") / 100.0;
            default -> 1;
        };
    }

    @Override
    public void setVariant(int variant) {
        boolean avant = alpha();
        super.setVariant(variant);
        if (level().isClientSide || avant == alpha()) return;
        chef = null;
        applyStats();
    }

    /** Un loup ordinaire au hasard ; le premier d'un groupe venu tout seul est l'alpha. */
    @Override
    public @Nullable SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                                  MobSpawnType spawnType, @Nullable SpawnGroupData group) {
        SpawnGroupData data = super.finalizeSpawn(level, difficulty, spawnType, group);
        int last = colors().length - 1;
        boolean permis = (Mobs.get(id(), Mobs.VARIANTS) >> last & 1) != 0;
        if (group instanceof Meute m) {
            setVariant(pelage());
            chef = m.chef();
            return m;
        }
        if (spawnType == MobSpawnType.NATURAL && permis) {
            setVariant(last);
            return new Meute(getUUID());
        }
        setVariant(pelage());
        amener = spawnType == MobSpawnType.SPAWN_EGG || spawnType == MobSpawnType.COMMAND;
        return data;
    }

    /** L'alpha d'un groupe en train d'apparaître. */
    private record Meute(UUID chef) implements SpawnGroupData {}

    /** Un pelage ordinaire, parmi ceux cochés dans le menu (tous s'il ne reste que l'alpha). */
    private int pelage() {
        int n = colors().length - 1, mask = Mobs.get(id(), Mobs.VARIANTS) & (1 << n) - 1;
        if (mask == 0) mask = (1 << n) - 1;
        int i = random.nextInt(Integer.bitCount(mask));
        while (i-- > 0) mask &= mask - 1;
        return Integer.numberOfTrailingZeros(mask);
    }

    private void amenerMeute(ServerLevel level) {
        for (int i = stat("meute_taille"), essais = 40; i > 0 && essais > 0; essais--) {
            double a = random.nextDouble() * Math.PI * 2, d = 2.5 + random.nextDouble() * 4;
            Loup l = (Loup) getType().create(level);
            if (l == null) return;
            l.moveTo(getX() + Math.cos(a) * d, getY(), getZ() + Math.sin(a) * d, random.nextFloat() * 360F, 0F);
            boolean libre = level.noCollision(l) && !level.noCollision(l, l.getBoundingBox().move(0, -1.2, 0));
            if (!libre) {
                l.discard();
                continue;
            }
            l.finalizeSpawn(level, level.getCurrentDifficultyAt(l.blockPosition()), MobSpawnType.MOB_SUMMONED, new Meute(getUUID()));
            level.addFreshEntity(l);
            i--;
        }
    }

    // ---- vie de la meute ----

    private @Nullable Loup chef() {
        if (chef == null || !(level() instanceof ServerLevel level)) return null;
        return level.getEntity(chef) instanceof Loup l && l.isAlive() && l.alpha() ? l : null;
    }

    /** Les loups de sa meute, lui compris (alpha en tête de meute, ou loups sans alpha des environs). */
    private List<Loup> meute() {
        UUID tete = alpha() ? getUUID() : chef;
        return level().getEntitiesOfClass(Loup.class, getBoundingBox().inflate(RAYON, 16, RAYON), l -> l.isAlive() && l.getType() == getType()
                && (l == this || tete != null && (tete.equals(l.chef) || tete.equals(l.getUUID()))));
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (amener) {
            amener = false;
            if (alpha()) amenerMeute((ServerLevel) level());
        }
        if (assaut > 0) assaut--;
        if (recul > 0) recul--;
        if (deroute > 0) deroute--;
        if (reponse > 0 && --reponse == 0 && getTarget() == null) hurler();
        if (tickCount % 10 == getId() % 10) vivreEnMeute();
        // La nuit, l'alpha hurle de temps en temps et sa meute lui répond.
        if (alpha() && level().isNight() && getTarget() == null && getNavigation().isDone() && random.nextInt(1600) == 0) {
            hurler();
            for (Loup l : meute()) if (l != this) l.reponse = 25 + random.nextInt(60);
        }
    }

    private void hurler() {
        getNavigation().stop();
        showGeste(HURLE);
        playSound(SoundEvents.WOLF_HOWL, 3F, (mutant() ? 0.6F : 0.95F) + random.nextFloat() * 0.12F);
    }

    /** Toutes les demi-secondes : trouver un alpha, partager les proies, ou prendre la tête de la meute. */
    private void vivreEnMeute() {
        if (!alpha() && chef() == null) {
            sansChef += 10;
            Loup proche = level().getNearestEntity(level().getEntitiesOfClass(Loup.class, getBoundingBox().inflate(RAYON, 16, RAYON),
                            l -> l.alpha() && l.getType() == getType()),
                    net.minecraft.world.entity.ai.targeting.TargetingConditions.forNonCombat().ignoreLineOfSight().range(RAYON), this, getX(), getY(), getZ());
            if (proche != null && deroute == 0) {
                chef = proche.getUUID();
                sansChef = 0;
            } else succeder();
        }
        if (deroute > 0) return;
        List<Loup> meute = meute();
        LivingEntity cible = getTarget();
        if (cible == null) {
            for (Loup l : meute) {
                if (l == this || l.empruntee || !brain().validTarget(l.getTarget())) continue;
                preter(l.getTarget());
                break;
            }
        } else if (empruntee) {
            // Une proie prêtée est oubliée quand plus aucun loup ne la piste vraiment.
            boolean suivie = meute.stream().anyMatch(l -> l != this && !l.empruntee && l.getTarget() == cible);
            oubli = suivie || cible instanceof Player p && brain().perceives(p) ? 0 : oubli + 10;
            if (oubli > 60) setTarget(null);
        }
    }

    private void preter(LivingEntity cible) {
        preter = true;
        setTarget(cible);
        preter = false;
        empruntee = true;
        oubli = 0;
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        if (!preter) empruntee = false;
        super.setTarget(target);
    }

    /** Sans alpha depuis assez longtemps, le plus vigoureux des loups restés ensemble devient l'alpha, loin des regards. */
    private void succeder() {
        int delai = stat("succession") * 1200;
        if (delai == 0 || sansChef < delai || getTarget() != null || level().getNearestPlayer(this, 16) != null) return;
        if ((Mobs.get(id(), Mobs.VARIANTS) >> colors().length - 1 & 1) == 0) return;
        List<Loup> autres = level().getEntitiesOfClass(Loup.class, getBoundingBox().inflate(RAYON, 16, RAYON),
                l -> l != this && l.isAlive() && l.getType() == getType() && l.chef() == null);
        if (autres.isEmpty()) return;
        for (Loup l : autres) if (l.getHealth() > getHealth() || l.getHealth() == getHealth() && l.getId() < getId()) return;
        setVariant(colors().length - 1);
        for (Loup l : autres) {
            l.chef = getUUID();
            l.sansChef = 0;
        }
        hurler();
    }

    /** L'alpha mort, sa meute s'enfuit. */
    @Override
    public void die(DamageSource source) {
        if (!level().isClientSide && alpha()) {
            for (Loup l : level().getEntitiesOfClass(Loup.class, getBoundingBox().inflate(RAYON, 16, RAYON), l -> l != this && getUUID().equals(l.chef))) {
                l.chef = null;
                l.sansChef = 0;
                l.deroute = DEROUTE + l.random.nextInt(80);
                l.danger = source.getEntity() != null ? source.getEntity().position() : position();
                l.setTarget(null);
                l.son(SoundEvents.WOLF_WHINE, 1F);
            }
        }
        super.die(source);
    }

    // ---- comportements ----

    @Override
    protected void registerGoals() {
        brain().groupe = () -> meute().stream().map(Loup::brain).toList();
        super.registerGoals();
        goalSelector.addGoal(1, new DerouteGoal());
        goalSelector.addGoal(3, new SuivreGoal());
        goalSelector.addGoal(5, new PatrouilleGoal());
    }

    @Override
    protected Goal hunt() {
        return new ChasseGoal();
    }

    @Override
    protected void finAttaque() {
        assaut = 0;
        recul = 24 + random.nextInt(20);
    }

    /** Chasse en meute : ils encerclent la proie, et seuls quelques-uns attaquent à la fois. */
    private class ChasseGoal extends HuntGoal {
        @Override
        public boolean canUse() {
            return deroute == 0 && super.canUse();
        }

        @Override
        protected boolean peutAttaquer() {
            return assaut > 0;
        }

        @Override
        public void tick() {
            LivingEntity target = getTarget();
            if (target != null && assaut == 0 && recul == 0 && tickCount % 5 == 0) {
                int autres = 0;
                for (Loup l : meute()) if (l != Loup.this && l.assaut > 0 && l.getTarget() == target) autres++;
                if (autres < stat("assaut")) assaut = 100;
            }
            super.tick();
        }

        @Override
        protected void poursuivre(LivingEntity target) {
            double dx = getX() - target.getX(), dz = getZ() - target.getZ(), d = Math.sqrt(dx * dx + dz * dz);
            if (assaut > 0) {
                getNavigation().moveTo(target, 1.0);
                return;
            }
            // Pas son tour : il tourne autour de la proie, chacun de son côté, en montrant les crocs.
            double cercle = 5.4 + (getId() % 3);
            if (d > cercle + 8) {
                getNavigation().moveTo(target, 1.0);
                return;
            }
            double a = Math.atan2(dz, dx) + (sensHoraire ? 0.8 : -0.8);
            boolean ok = getNavigation().moveTo(target.getX() + Math.cos(a) * cercle, target.getY(), target.getZ() + Math.sin(a) * cercle, 0.72);
            if (!ok) sensHoraire = !sensHoraire;
            repath = 8 + random.nextInt(8);
            if (random.nextInt(8) == 0) {
                getNavigation().stop();
                repath = 24;
                showGeste(MENACE);
                crier();
            }
        }
    }

    /** L'alpha est mort : chacun détale. */
    private class DerouteGoal extends Goal {
        DerouteGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return deroute > 0 && danger != null;
        }

        @Override
        public void tick() {
            if (!getNavigation().isDone()) return;
            Vec3 pos = DefaultRandomPos.getPosAway(Loup.this, 20, 7, danger);
            if (pos != null) getNavigation().moveTo(pos.x, pos.y, pos.z, 1.0);
        }
    }

    /** Il reste près de l'alpha, chacun à sa place derrière lui ; il court pour le rattraper. */
    private class SuivreGoal extends Goal {
        private @Nullable Loup tete;
        private int repath;

        SuivreGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            tete = getTarget() == null ? chef() : null;
            return tete != null && distanceToSqr(tete) > 7.5 * 7.5;
        }

        @Override
        public boolean canContinueToUse() {
            return tete != null && tete.isAlive() && getTarget() == null
                    && (!tete.getNavigation().isDone() || distanceToSqr(tete) > 4.5 * 4.5 && !getNavigation().isDone());
        }

        @Override
        public void start() {
            repath = 0;
        }

        @Override
        public void stop() {
            getNavigation().stop();
        }

        @Override
        public void tick() {
            if (--repath > 0) return;
            repath = 5;
            int rang = Math.floorMod(getUUID().hashCode(), 7);
            double cote = (rang % 2 == 0 ? 1 : -1) * (1.7 + rang % 3), arriere = 2.3 + rang * 0.8;
            Vec3 f = Vec3.directionFromRotation(0F, tete.yBodyRot);
            double d = distanceTo(tete), allure = d > 12 ? 1.0 : d > 6 ? allureMarche() * 1.5 : allureMarche() * 1.05;
            getNavigation().moveTo(tete.getX() - f.x * arriere - f.z * cote, tete.getY(), tete.getZ() - f.z * arriere + f.x * cote, Math.min(1.0, allure));
        }
    }

    /** L'alpha mène sa meute d'un endroit à l'autre, plus loin qu'une simple balade. */
    private class PatrouilleGoal extends Goal {
        private @Nullable Vec3 but;

        PatrouilleGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            if (!alpha() || getTarget() != null || random.nextInt(reducedTickDelay(160)) != 0) return false;
            but = LandRandomPos.getPos(Loup.this, 28, 8);
            return but != null;
        }

        @Override
        public void start() {
            getNavigation().moveTo(but.x, but.y, but.z, allureMarche());
        }

        @Override
        public boolean canContinueToUse() {
            return !getNavigation().isDone();
        }
    }

    // ---- sauvegarde ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (chef != null) tag.putUUID("Chef", chef);
        tag.putInt("SansChef", sansChef);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        chef = tag.hasUUID("Chef") ? tag.getUUID("Chef") : null;
        sansChef = tag.getInt("SansChef");
    }

    // ---- divers ----

    @Override
    public float walkCycle() {
        return 0.62F;
    }

    @Override
    public float runCycle() {
        return 1.85F;
    }

    @Override
    public float grandeur() {
        return (mutant() ? 1.65F : 1.45F) * (alpha() ? 1.2F : 1F);
    }

    @Override
    public float previewZoom() {
        return 1.05F;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.WOLF_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.WOLF_DEATH;
    }
}

package fr.pandoramc.mob;

import java.util.EnumSet;
import java.util.function.DoubleSupplier;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Le « cerveau » d'un monstre du mod : il pose les comportements choisis dans Systèmes › Mob
 * (fuyant, curieux, neutre, agressif, très agressif) et ses sens (vue, ouïe, toucher ; sourd, aveugle).
 * Le monstre lui donne seulement sa façon d'attaquer (sa poursuite) et sa vitesse de marche.
 */
public final class Cerveau {
    private static final ResourceLocation RAGE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "rage");
    /** À cette distance, il sent le joueur même sourd et aveugle (on le touche presque). */
    private static final double TOUCH = 1.8;

    private final PathfinderMob mob;
    private final String id;
    /** Vitesse de marche, par rapport à la course (la course = vitesse 1.0). */
    private final DoubleSupplier walk;

    public Comportement type = Comportement.NEUTRE;
    /** Ceux qu'il épargne toujours (bandit : membres et PNJ des factions choisies). */
    public java.util.function.Predicate<LivingEntity> spare = e -> false;
    /** Joueurs qui ne lui font pas peur (il se laisse approcher : propriétaire, joueur en train de l'apprivoiser). */
    public java.util.function.Predicate<Player> calme = p -> false;
    /** D'où viennent ses réglages (par défaut ceux de son espèce dans le système Mob ; un bandit a les siens). */
    public java.util.function.ToIntFunction<String> stat;
    public boolean deaf, blind;
    private int vue, ouie, peur, cachette, approche, abandon, memoire, rage, meute;
    /** Curieux : il ne revient pas tout de suite après avoir fui ou s'être lassé. */
    private long calmUntil = 0;
    /** Ceux qui chassent avec lui (la meute) : après une prise, ils s'arrêtent ensemble. */
    public java.util.function.Supplier<java.util.List<Cerveau>> groupe = java.util.List::of;
    /** Après une prise, il ne cherche plus d'animal avant ce moment. */
    private long repuUntil = 0;

    public Cerveau(PathfinderMob mob, String id, DoubleSupplier walk) {
        this.mob = mob;
        this.id = id;
        this.walk = walk;
        this.stat = key -> Mobs.get(id, key);
    }

    /** Relit les réglages du système Mob. */
    public void reload() {
        type = Comportement.of(stat.applyAsInt(Comportement.KEY));
        deaf = stat.applyAsInt(Comportement.DEAF) != 0;
        blind = stat.applyAsInt(Comportement.BLIND) != 0;
        vue = stat.applyAsInt("vue");
        ouie = stat.applyAsInt("ouie");
        peur = stat.applyAsInt("peur");
        cachette = stat.applyAsInt("cachette");
        approche = stat.applyAsInt("approche");
        abandon = stat.applyAsInt("abandon");
        memoire = stat.applyAsInt("memoire");
        rage = stat.applyAsInt("rage");
        meute = stat.applyAsInt("meute");
    }

    /** Portée utile pour chercher un chemin (attribut « follow range »). */
    public double range() {
        return Math.max(16, Math.max(Math.max(vue, ouie), type.fights() ? abandon : cachette + 8));
    }

    /**
     * Pose tous les comportements. {@code hunt} = la poursuite propre au monstre (court vers sa cible
     * et l'attaque), ou null s'il ne sait pas attaquer. Priorités libres pour le monstre : 3 et 5.
     */
    public void install(GoalSelector goals, GoalSelector targets, @Nullable Goal hunt) {
        reload();
        boolean fights = type.fights() && hunt != null;
        goals.addGoal(0, new FloatGoal(mob));
        if (!fights) goals.addGoal(1, new PanicGoal(mob, 1.0));
        if (fights) goals.addGoal(2, hunt);
        if (type == Comportement.FUYANT || type == Comportement.CURIEUX) goals.addGoal(2, new FleeGoal());
        if (type == Comportement.FUYANT) goals.addGoal(4, new HideGoal());
        if (type == Comportement.CURIEUX) goals.addGoal(4, new CuriousGoal());
        goals.addGoal(6, new StrollGoal());
        if (!blind && type != Comportement.FUYANT) goals.addGoal(7, new LookAtPlayerGoal(mob, Player.class, Math.min(vue, 10)));
        goals.addGoal(8, new RandomLookAroundGoal(mob));
        if (fights) targets.addGoal(1, new TrackGoal());
        // PNJ marchands réglés « Attaquable par les mobs » : cibles quand aucun joueur n'est traqué.
        if (fights) targets.addGoal(2, fr.pandoramc.station.MerchantTargets.goal(mob, e -> !spare.test(e)));
        // Bandits réglés « Attaqué par les mobs » (un bandit, lui, épargne toujours les autres bandits).
        if (fights) targets.addGoal(2, fr.pandoramc.station.MerchantTargets.banditGoal(mob, e -> !spare.test(e)));
        // Les autres animaux passent après les joueurs, les marchands et les bandits.
        if (fights && stat.applyAsInt(Comportement.CHASSE) != 0) targets.addGoal(3, new ProieGoal());
    }

    // ---- sens ----

    private boolean present(@Nullable Player p) {
        return p != null && p.isAlive() && !p.isSpectator() && !fr.pandoramc.coma.Coma.actif(p);
    }

    /** Une proie possible : pas en créatif, et pas en Paisible. */
    private boolean prey(@Nullable LivingEntity e) {
        if (e == null || !e.isAlive() || mob.level().getDifficulty() == Difficulty.PEACEFUL) return false;
        if (spare.test(e)) return false;
        if (e instanceof fr.pandoramc.station.MerchantNpc) return fr.pandoramc.station.MerchantTargets.attackable(e);
        if (e instanceof Bandit b) return b.attackedByMobs();
        return !(e instanceof Player p) || (!p.isCreative() && !p.isSpectator() && !fr.pandoramc.coma.Coma.actif(p));
    }

    public boolean sees(Player p) {
        if (blind) return false;
        double range = p.isInvisible() ? vue * 0.2 : vue;
        if (p.isShiftKeyDown()) range *= 0.7;
        return mob.distanceToSqr(p) <= range * range && mob.getSensing().hasLineOfSight(p);
    }

    /** Il l'entend : plus le joueur fait de bruit (sprint, saut, marche), plus il l'entend de loin. Accroupi, presque rien. */
    public boolean hears(Player p) {
        if (deaf) return false;
        double moving = p.getDeltaMovement().horizontalDistanceSqr();
        double noise = p.isSprinting() || !p.onGround() ? 1.0 : p.isShiftKeyDown() ? 0.15 : moving > 0.0005 ? 0.6 : 0.2;
        if (p.swingTime > 0 || p.hurtTime > 0) noise = Math.max(noise, 0.8);   // combat, coups
        double range = ouie * noise;
        return mob.distanceToSqr(p) <= range * range;
    }

    public boolean perceives(Player p) {
        return mob.distanceToSqr(p) <= TOUCH * TOUCH || sees(p) || hears(p);
    }

    /** Le joueur le regarde (il faut qu'il voie le joueur pour s'en rendre compte). */
    private boolean watchedBy(Player p) {
        if (!sees(p)) return false;
        Vec3 look = p.getViewVector(1F).normalize();
        Vec3 to = mob.getBoundingBox().getCenter().subtract(p.getEyePosition());
        double d = to.length();
        if (d < 0.01) return true;
        // Cône d'environ 30° (plus large de près, le mob est plus gros à l'écran).
        double cos = d < 6 ? 0.80 : 0.88;
        return look.dot(to.scale(1.0 / d)) > cos && p.hasLineOfSight(mob);
    }

    /** Le joueur peut voir ce point (rien de solide entre ses yeux et lui). */
    private boolean visibleFrom(Player p, Vec3 point) {
        Vec3 eye = p.getEyePosition();
        if (eye.distanceToSqr(point) > 48 * 48) return false;
        return mob.level().clip(new ClipContext(eye, point, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, p))
                .getType() == HitResult.Type.MISS;
    }

    private @Nullable Player nearest(java.util.function.Predicate<Player> test, double range) {
        Player best = null;
        double bd = range * range;
        for (Player p : mob.level().players()) {
            if (!present(p)) continue;
            double d = mob.distanceToSqr(p);
            if (d <= bd && test.test(p)) {
                best = p;
                bd = d;
            }
        }
        return best;
    }

    /** Fuyant ou curieux : un joueur est trop près, ou le regarde. */
    boolean menace() {
        if (type != Comportement.FUYANT && type != Comportement.CURIEUX) return false;
        return nearest(p -> !calme.test(p) && (mob.distanceToSqr(p) <= peur * peur && perceives(p) || type == Comportement.FUYANT && watchedBy(p)), Math.max(vue, peur) + 1) != null;
    }

    /** Un endroit à l'écart du joueur, si possible hors de sa vue. */
    private @Nullable Vec3 hideSpot(Player from, int dist, boolean mustHide) {
        Vec3 fallback = null;
        for (int i = 0; i < 12; i++) {
            Vec3 pos = DefaultRandomPos.getPosAway(mob, dist, 7, from.position());
            if (pos == null) continue;
            if (pos.distanceToSqr(from.position()) < mob.distanceToSqr(from)) continue;
            boolean ok = !awkward(pos);
            if (ok && !visibleFrom(from, pos.add(0, 0.4, 0))) return pos;
            if (fallback == null || ok && awkward(fallback)) fallback = pos;
        }
        return mustHide ? null : fallback;
    }

    /**
     * Un endroit sur ou dans un bloc fait de plusieurs boîtes (bureau, PC, coffre…) : le calcul de chemin
     * y vise un point que le mob n'atteint pas toujours, alors on évite d'en faire une destination.
     */
    private boolean awkward(Vec3 pos) {
        BlockPos at = BlockPos.containing(pos);
        return awkwardBlock(at) || awkwardBlock(at.below());
    }

    private boolean awkwardBlock(BlockPos pos) {
        VoxelShape shape = mob.level().getBlockState(pos).getCollisionShape(mob.level(), pos);
        return !shape.isEmpty() && shape.toAabbs().size() > 1;
    }

    // ---- comportements ----

    /** Fuyant / curieux : détale quand on le regarde (fuyant) ou qu'on s'approche trop. */
    private class FleeGoal extends Goal {
        private @Nullable Vec3 spot;
        private Player from;

        FleeGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        private boolean threat(Player p) {
            if (calme.test(p)) return false;
            double d = Math.sqrt(mob.distanceToSqr(p));
            if (d <= peur && perceives(p)) return true;
            if (type == Comportement.FUYANT) return watchedBy(p);
            // Curieux : un joueur qui fonce sur lui le fait fuir un peu plus tôt.
            Vec3 to = mob.position().subtract(p.position()).normalize();
            Vec3 v = p.getDeltaMovement();
            return d <= peur * 1.6 && v.x * to.x + v.z * to.z > 0.12 && perceives(p);
        }

        @Override
        public boolean canUse() {
            Player p = nearest(this::threat, Math.max(vue, peur * 1.6) + 1);
            if (p == null) return false;
            int dist = type == Comportement.FUYANT ? cachette : Math.max(peur + 4, approche + 2);
            spot = hideSpot(p, dist, false);
            from = p;
            return spot != null;
        }

        @Override
        public void start() {
            mob.getNavigation().moveTo(spot.x, spot.y, spot.z, 1.0);
            if (type == Comportement.CURIEUX) calmUntil = mob.level().getGameTime() + 60 + mob.getRandom().nextInt(60);
        }

        @Override
        public boolean canContinueToUse() {
            return !mob.getNavigation().isDone() && from.isAlive();
        }
    }

    /** Fuyant : quand un joueur proche peut le voir, il va se mettre à l'abri, sans courir. */
    private class HideGoal extends Goal {
        private @Nullable Vec3 spot;

        HideGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            if (mob.getRandom().nextInt(10) != 0) return false;
            Player p = nearest(pl -> !calme.test(pl) && perceives(pl) && pl.hasLineOfSight(mob), Math.max(vue, ouie));
            if (p == null) return false;
            spot = hideSpot(p, Math.max(6, cachette / 2), true);
            return spot != null;
        }

        @Override
        public void start() {
            mob.getNavigation().moveTo(spot.x, spot.y, spot.z, walk.getAsDouble() * 1.3);
        }

        @Override
        public boolean canContinueToUse() {
            return !mob.getNavigation().isDone();
        }
    }

    /** Curieux : comme un chat, il s'approche, s'assoit à distance et observe ; il se lasse au bout d'un moment. */
    private class CuriousGoal extends Goal {
        private Player target;
        private int left, repath, lastSensed;

        CuriousGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (mob.level().getGameTime() < calmUntil || mob.getRandom().nextInt(8) != 0) return false;
            target = nearest(Cerveau.this::perceives, Math.max(vue, ouie));
            return target != null && mob.distanceToSqr(target) > peur * peur;
        }

        @Override
        public void start() {
            left = 400 + mob.getRandom().nextInt(400);
            repath = 0;
            lastSensed = 0;
        }

        @Override
        public boolean canContinueToUse() {
            if (--left <= 0 || !present(target)) return false;
            if (perceives(target)) lastSensed = 0;
            else lastSensed++;
            return lastSensed < 80 && mob.distanceToSqr(target) < Math.pow(Math.max(vue, ouie) * 1.5, 2);
        }

        @Override
        public void stop() {
            mob.getNavigation().stop();
            if (left <= 0) calmUntil = mob.level().getGameTime() + 300 + mob.getRandom().nextInt(300);
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            mob.getLookControl().setLookAt(target, 20F, 20F);
            double d = Math.sqrt(mob.distanceToSqr(target));
            if (--repath > 0) return;
            repath = 10;
            if (d > approche + 1.5) {
                mob.getNavigation().moveTo(target, walk.getAsDouble());
            } else if (d < approche - 1.0) {
                mob.getNavigation().stop();
            } else if (mob.getNavigation().isDone() && mob.getRandom().nextInt(12) == 0) {
                // Il tourne un peu autour en gardant ses distances.
                double a = Math.atan2(mob.getZ() - target.getZ(), mob.getX() - target.getX()) + (mob.getRandom().nextBoolean() ? 0.7 : -0.7);
                mob.getNavigation().moveTo(target.getX() + Math.cos(a) * approche, target.getY(),
                        target.getZ() + Math.sin(a) * approche, walk.getAsDouble());
            } else if (!mob.getNavigation().isDone() && d <= approche + 0.5) {
                mob.getNavigation().stop();
            }
        }
    }

    /** Balade au pas. Fuyant : il reste dans sa cachette tant qu'un joueur est dans les parages. */
    private class StrollGoal extends WaterAvoidingRandomStrollGoal {
        StrollGoal() {
            super(Cerveau.this.mob, 1.0);
        }

        @Override
        public boolean canUse() {
            if (type == Comportement.FUYANT && nearest(p -> !calme.test(p) && perceives(p), Math.max(vue, ouie)) != null) return false;
            return super.canUse();
        }

        /** Il ne choisit pas pour but un bloc à plusieurs boîtes (meuble, PC…) : il y tournait en rond. */
        @Override
        protected @Nullable Vec3 getPosition() {
            for (int i = 0; i < 6; i++) {
                Vec3 pos = super.getPosition();
                if (pos == null || !awkward(pos)) return pos;
            }
            return null;
        }

        @Override
        public void start() {
            mob.getNavigation().moveTo(wantedX, wantedY, wantedZ, walk.getAsDouble());
        }
    }

    /**
     * Choix de la cible : celui qui l'a frappé (neutre, agressif, très agressif) ou un joueur repéré
     * (agressif, très agressif). Il lâche quand il ne le sent plus depuis un moment ou qu'il est trop loin ;
     * le très agressif ne lâche qu'à la distance d'abandon.
     */
    private class TrackGoal extends Goal {
        private LivingEntity target;
        private int lastHurtStamp = 0;
        private int sinceSensed = 0;

        TrackGoal() {
            setFlags(EnumSet.of(Goal.Flag.TARGET));
        }

        @Override
        public boolean canUse() {
            LivingEntity attacker = mob.getLastHurtByMob();
            if (attacker != null && mob.getLastHurtByMobTimestamp() != lastHurtStamp && prey(attacker)) {
                lastHurtStamp = mob.getLastHurtByMobTimestamp();
                target = attacker;
                return true;
            }
            if (type == Comportement.NEUTRE || mob.getRandom().nextInt(5) != 0) return false;
            target = nearest(p -> prey(p) && perceives(p), Math.max(vue, ouie));
            return target != null;
        }

        @Override
        public void start() {
            mob.setTarget(target);
            sinceSensed = 0;
            if (type == Comportement.TRES_AGRESSIF) {
                AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
                if (speed != null && rage > 0 && !speed.hasModifier(RAGE)) {
                    speed.addTransientModifier(new AttributeModifier(RAGE, rage / 100.0, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
                }
                if (meute > 0) callPack();
            }
        }

        /** Très agressif : les monstres de la même espèce autour se joignent à la chasse. */
        private void callPack() {
            for (Entity e : mob.level().getEntities(mob, mob.getBoundingBox().inflate(meute), e -> e.getType() == mob.getType())) {
                if (e instanceof PathfinderMob other && other.getTarget() == null && other.isAlive()) other.setTarget(target);
            }
        }

        @Override
        public boolean canContinueToUse() {
            if (!prey(target) || mob.getTarget() != target) return false;
            if (mob.distanceToSqr(target) > (double) abandon * abandon) return false;
            if (type == Comportement.TRES_AGRESSIF) return true;
            if (target instanceof Player p && !perceives(p)) sinceSensed++;
            else sinceSensed = 0;
            // canContinueToUse est appelé un tick sur deux : 10 appels ≈ 1 seconde.
            return sinceSensed < memoire * 10;
        }

        @Override
        public void stop() {
            mob.setTarget(null);
            target = null;
            AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(RAGE);
        }
    }

    /**
     * Chasse aux animaux (loups, mutants) : le plus proche qu'il voit ou entend. Il renonce à une proie
     * qu'il n'arrive pas à toucher, et s'arrête un moment après une prise.
     */
    private class ProieGoal extends Goal {
        /** Sans la blesser pendant ce temps, il laisse filer sa proie, et ne la reprend pas tout de suite. */
        private static final int PATIENCE = 300, OUBLI = 600;
        private LivingEntity target, perdue;
        private long perdueUntil, dernier;
        private float vie;

        ProieGoal() {
            setFlags(EnumSet.of(Goal.Flag.TARGET));
        }

        private boolean sent(LivingEntity e) {
            double d = mob.distanceToSqr(e), pres = deaf ? TOUCH : Math.max(TOUCH, ouie * 0.4);
            return d <= pres * pres || !blind && d <= (double) vue * vue && mob.getSensing().hasLineOfSight(e);
        }

        @Override
        public boolean canUse() {
            if (mob.getTarget() != null || mob.getRandom().nextInt(reducedTickDelay(20)) != 0) return false;
            long now = mob.level().getGameTime();
            if (now < repuUntil) return false;
            double r = blind ? ouie : vue;
            target = mob.level().getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(r, 8, r),
                            e -> e != mob && Chasse.proie(mob, e) && prey(e) && (e != perdue || now >= perdueUntil)).stream()
                    .sorted(java.util.Comparator.comparingDouble(mob::distanceToSqr)).limit(8).filter(this::sent).findFirst().orElse(null);
            return target != null;
        }

        @Override
        public void start() {
            mob.setTarget(target);
            vie = target.getHealth();
            dernier = mob.level().getGameTime();
        }

        @Override
        public boolean canContinueToUse() {
            if (!prey(target) || mob.getTarget() != target) return false;
            if (mob.distanceToSqr(target) > (double) abandon * abandon) return false;
            long now = mob.level().getGameTime();
            if (target.getHealth() < vie) dernier = now;
            vie = target.getHealth();
            if (now - dernier <= PATIENCE) return true;
            perdue = target;
            perdueUntil = now + OUBLI;
            return false;
        }

        @Override
        public void stop() {
            if (target.isDeadOrDying()) {
                long fin = mob.level().getGameTime() + stat.applyAsInt(Comportement.CHASSE_PAUSE) * 20L;
                repuUntil = fin;
                for (Cerveau c : groupe.get()) c.repuUntil = fin;
            }
            if (mob.getTarget() == target) mob.setTarget(null);
            target = null;
        }
    }

    /** Petit utilitaire pour les poursuites : la cible est-elle encore valable ? */
    public boolean validTarget(@Nullable LivingEntity e) {
        return prey(e);
    }
}

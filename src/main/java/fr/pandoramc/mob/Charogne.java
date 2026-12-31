package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Une carcasse laissée au sol attire les animaux : les loups et les ours des environs la sentent de loin, et des rats sortent
 * quand il n'y a plus personne à côté. Ils mangent la viande tranche par tranche, puis rongent les os, et le squelette disparaît plus vite.
 */
public final class Charogne {
    /** De combien de blocs il la sent, et ce qu'il avale par tick (un loup mange quatre fois plus vite qu'un rat). */
    private record Appetit(int flair, int bouchee) {}

    private static final Map<String, Appetit> APPETITS = Map.of(
            Loup.ID, new Appetit(48, 4), Loup.MUTANT, new Appetit(48, 5),
            Ours.ID, new Appetit(48, 8), Ours.MUTANT, new Appetit(48, 9),
            Rat.ID, new Appetit(24, 1), "mulot", new Appetit(16, 1), "raton_laveur", new Appetit(28, 2), RatMutant.ID, new Appetit(32, 3));

    /** L'odeur met un moment à se répandre ; les rats, eux, sortent un peu plus tard. */
    private static final int ODEUR = 30 * 20, SORTIE = 60 * 20;
    /** Combien d'animaux à la fois sur une même carcasse. */
    private static final int PLACES = 4;
    /** Il mange une minute au plus, puis n'a plus faim pendant cinq. */
    private static final int REPAS = 60 * 20, REPU = 5 * 60 * 20;
    private static final String RATS = "pandoramc_rats", VENU = "pandoramc_charogne";

    /** Les carcasses au sol, et la dernière fois qu'elles l'ont signalé. */
    private static final Map<LivingEntity, Long> CARCASSES = new HashMap<>();
    /** Qui mange quoi, et de quel côté du corps il se met. */
    private record Place(LivingEntity body, double cote, boolean fauve) {}

    private static final Map<UUID, Place> CONVIVES = new HashMap<>();

    private Charogne() {}

    static void clear() {
        CARCASSES.clear();
        CONVIVES.clear();
    }

    /** À chaque tick d'une carcasse, côté serveur. */
    static void signale(LivingEntity body) {
        ServerLevel level = (ServerLevel) body.level();
        CARCASSES.put(body, level.getGameTime());
        if ((level.getGameTime() + body.getId()) % 200 == 0) {
            CARCASSES.entrySet().removeIf(e -> e.getKey().isRemoved() || e.getKey().level() == level && level.getGameTime() - e.getValue() > 5);
            CONVIVES.values().removeIf(p -> p.body.isRemoved());
            rats(level, body);
        }
    }

    private static boolean la(LivingEntity body, ServerLevel level) {
        Long vue = CARCASSES.get(body);
        return vue != null && !body.isRemoved() && body.level() == level && level.getGameTime() - vue <= 5;
    }

    /** Combien sont déjà dessus ; un loup ne compte pas les rats, qui lui laissent la place. */
    private static int convives(LivingEntity body, Rat sauf) {
        int n = 0;
        for (var e : CONVIVES.entrySet())
            if (e.getValue().body == body && !e.getKey().equals(sauf.getUUID()) && (e.getValue().fauve || !(sauf instanceof Fauve))) n++;
        return n;
    }

    /** Quelques rats sortent de leur trou, une seule fois par carcasse, sans que personne les voie arriver. */
    private static void rats(ServerLevel level, LivingEntity body) {
        if (body.getPersistentData().getBoolean(RATS) || Corps.depuis(body) < SORTIE || Corps.occupe(body) || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || body instanceof Rat r && r.id().equals(Rat.ID) || level.getNearestPlayer(body, 64) == null || level.getNearestPlayer(body, 5) != null) return;
        RandomSource hasard = level.getRandom();
        for (int i = 0; i < 30; i++) {
            double a = hasard.nextDouble() * Math.PI * 2, d = 10 + hasard.nextDouble() * 10;
            BlockPos pos = Apparitions.sol(level, (int) Math.floor(body.getX() + Math.cos(a) * d), (int) Math.floor(body.getZ() + Math.sin(a) * d));
            if (pos == null || Math.abs(pos.getY() - body.getY()) > 6 || vu(level, pos)) continue;
            body.getPersistentData().putBoolean(RATS, true);
            Apparitions.groupe(level, Mobs.RAT.get(), pos, 2 + hasard.nextInt(3), hasard, m -> m.getPersistentData().putBoolean(VENU, true));
            return;
        }
    }

    private static boolean vu(ServerLevel level, BlockPos pos) {
        Vec3 la = Vec3.atBottomCenterOf(pos).add(0, 0.3, 0);
        for (ServerPlayer p : level.players()) {
            Vec3 vers = la.subtract(p.getEyePosition());
            double d = vers.length();
            if (p.isSpectator() || d > 48) continue;
            if (d < 8) return true;
            if (p.getViewVector(1F).dot(vers.scale(1 / d)) > 0.4 && level.clip(new ClipContext(p.getEyePosition(), la, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }

    /** Son envie d'aller manger une carcasse, ou null s'il n'en mange pas. */
    static @Nullable Goal goal(Rat mob) {
        Appetit a = APPETITS.get(mob.id());
        return a == null ? null : new Festin(mob, a);
    }

    private static final class Festin extends Goal {
        private final Rat mob;
        private final Appetit appetit;
        private @Nullable LivingEntity body;
        private int mange, chemin, geste, attente;
        private double cote;
        private long repu;

        Festin(Rat mob, Appetit appetit) {
            this.mob = mob;
            this.appetit = appetit;
            attente = mob.getRandom().nextInt(40);
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        /** Personne de trop près : un rat n'ose pas, et il file quand un loup arrive ; un ours s'en moque. */
        private boolean tranquille(LivingEntity c) {
            return !Corps.occupe(c) && (mob instanceof Fauve || mob.level().getNearestPlayer(c, 5) == null
                    && mob.level().getEntitiesOfClass(Fauve.class, c.getBoundingBox().inflate(6), LivingEntity::isAlive).isEmpty());
        }

        @Override
        public boolean canUse() {
            if (--attente > 0 || !(mob.level() instanceof ServerLevel level)) return false;
            attente = 20 + mob.getRandom().nextInt(20);
            if (mob.getTarget() != null || level.getGameTime() < repu || CARCASSES.isEmpty()) {
                part(level);
                return false;
            }
            List<LivingEntity> choix = new ArrayList<>();
            for (LivingEntity c : CARCASSES.keySet())
                if (la(c, level) && c.getType() != mob.getType() && Corps.depuis(c) > ODEUR && mob.distanceToSqr(c) < appetit.flair * appetit.flair
                        && convives(c, mob) < PLACES && tranquille(c)) choix.add(c);
            body = choix.stream().min(java.util.Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
            if (body == null) part(level);
            return body != null;
        }

        /** Un rat venu pour une carcasse s'en va quand il n'y a plus rien, et plus personne pour le voir. */
        private void part(ServerLevel level) {
            if (mob.getPersistentData().getBoolean(VENU) && !mob.hasCustomName() && !mob.isLeashed() && level.getNearestPlayer(mob, 32) == null) mob.discard();
        }

        @Override
        public boolean canContinueToUse() {
            return body != null && mob.getTarget() == null && mob.hurtTime == 0 && mange < REPAS && (chemin < 600 || mange > 0) && la(body, (ServerLevel) mob.level()) && tranquille(body);
        }

        @Override
        public void start() {
            mange = chemin = geste = 0;
            // Il se met du côté par lequel il arrive, ou à la première place libre autour.
            double arrive = Math.atan2(mob.getZ() - body.getZ(), mob.getX() - body.getX());
            cote = arrive;
            for (int i = 0; i < 6; i++) {
                double a = arrive + (i % 2 == 0 ? -1 : 1) * ((i + 1) / 2) * Math.PI / 3;
                if (CONVIVES.values().stream().noneMatch(p -> p.body == body && Math.cos(p.cote - a) > 0.6)) {
                    cote = a;
                    break;
                }
            }
            CONVIVES.put(mob.getUUID(), new Place(body, cote, mob instanceof Fauve));
        }

        @Override
        public void stop() {
            CONVIVES.remove(mob.getUUID());
            mob.getNavigation().stop();
            // Rassasié, ou il n'a pas trouvé de chemin : il n'y revient pas tout de suite.
            if (mange >= REPAS || chemin >= 600) repu = mob.level().getGameTime() + (mange >= REPAS ? REPU : 1200);
            body = null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            Vec3 la = body.position();
            mob.getLookControl().setLookAt(la.x, la.y + 0.1, la.z, 30, 30);
            double pres = body.getBbWidth() * 0.5 + mob.getBbWidth() * 0.5 + (mob instanceof Fauve ? 0.45 : 0.15);
            Vec3 place = la.add(Math.cos(cote) * pres, 0, Math.sin(cote) * pres);
            // Une fois à table, une bousculade ne le fait pas repartir.
            double d = mob.position().subtract(place).horizontalDistance();
            if (d > (mange > 0 ? 1 : 0.35) || Math.abs(mob.getY() - la.y) > 1.5) {
                if (mob.tickCount % 10 == 0 || mob.getNavigation().isDone()) {
                    // Les derniers pas tout droit : un chemin s'arrête souvent un bloc trop tôt.
                    if (mob.position().subtract(la).horizontalDistance() < pres + 2) {
                        mob.getNavigation().stop();
                        mob.getMoveControl().setWantedPosition(place.x, la.y, place.z, mob.allureMarche());
                    } else mob.getNavigation().moveTo(la.x, la.y, la.z, Math.min(1, mob.allureMarche() * (mob instanceof Fauve ? 1.5 : 2)));
                }
                // Coincé trop longtemps, il renonce.
                if (++chemin < 400 || d > 1.5) return;
            }
            mange();
        }

        private void mange() {
            mob.getNavigation().stop();
            float vers = (float) (Math.atan2(body.getZ() - mob.getZ(), body.getX() - mob.getX()) * 180 / Math.PI) - 90F;
            mob.setYRot(net.minecraft.util.Mth.approachDegrees(mob.getYRot(), vers, 10));
            mob.yBodyRot = mob.getYRot();
            mange++;
            if (--geste <= 0) geste = mob.gesteManger();
            boolean os = Corps.squelette(body);
            if (mange % 12 == 0) {
                Vec3 v = body.position().subtract(mob.position()).multiply(1, 0, 1).normalize().scale(mob.getBbWidth() * 0.5 + 0.25);
                ((ServerLevel) mob.level()).sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, (os ? Blocks.BONE_BLOCK : Blocks.NETHER_WART_BLOCK).defaultBlockState()),
                        mob.getX() + v.x, mob.getY() + 0.15, mob.getZ() + v.z, 2, 0.06, 0.03, 0.06, 0.02);
            }
            if (mange % 16 == 0) mob.playSound(os ? SoundEvents.BONE_BLOCK_HIT : SoundEvents.GENERIC_EAT, mob instanceof Fauve ? 0.5F : 0.2F, mob instanceof Fauve ? 0.8F : 1.5F);
            Corps.mange(body, appetit.bouchee);
        }
    }
}

package fr.pandoramc.mob;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.flore.FloreBlock;
import fr.pandoramc.flore.Glanage;
import fr.pandoramc.immobilier.Logement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Ce que mangent les mobs de la forêt : les champignons et plantes du mod d'abord (ils repoussent ensuite, comme après
 * une cueillette), sinon un peu d'herbe ou de baies de Minecraft, qui restent en place. Une plante dont le poison est
 * activé, ou dans un logement protégé, ne les intéresse pas.
 */
final class Nourriture {
    private static final Set<String> CHAMPIGNONS = Set.of("cepe", "champignon_de_paris", "morilles", "girolles", "pleurotes", "coulemelle", "shiitakes");
    private static final Set<String> VERDURE = Set.of("trefles", "hautes_herbes", "pissenlits", "marguerites", "fougere", "ronces", "buisson", "lierre");
    private static final Set<Block> HERBES = Set.of(Blocks.SHORT_GRASS, Blocks.TALL_GRASS, Blocks.FERN, Blocks.LARGE_FERN, Blocks.DANDELION, Blocks.SWEET_BERRY_BUSH, Blocks.BROWN_MUSHROOM);
    private static final Set<Block> BAIES = Set.of(Blocks.SWEET_BERRY_BUSH, Blocks.BROWN_MUSHROOM, Blocks.FERN, Blocks.LARGE_FERN);
    /** Ce qui pousse dans leurs coins. */
    private static final List<String> SEMIS = List.of("cepe", "cepe_duo", "cepe_seul", "girolles", "girolles_duo", "morilles", "morilles_seul", "coulemelle_seul",
            "champignon_de_paris", "champignon_de_paris_duo", "trefles", "fougere");

    /** Un seul animal à la fois sur une plante : jusqu'à quand elle est prise, ou mise de côté faute de chemin. */
    private static final Map<BlockPos, Long> PRISES = new HashMap<>();

    private Nourriture() {}

    static void clear() {
        PRISES.clear();
    }

    /** Il mange des plantes : gibier des bois et ours ; ni les loups ni les mutants. */
    static boolean herbivore(String id) {
        return switch (id) {
            case "cerf", "biche", "sanglier", Ours.ID -> true;
            default -> false;
        };
    }

    /** Une plante du mod, mûre, qu'il aime. */
    private static boolean plante(String id, BlockState s) {
        if (!(s.getBlock() instanceof FloreBlock f) || s.getValue(FloreBlock.AGE) < FloreBlock.MUR || s.getValue(FloreBlock.CUEILLIE)) return false;
        boolean aime = CHAMPIGNONS.contains(f.plante()) || !id.equals(Ours.ID) && VERDURE.contains(f.plante()) || f.plante().equals("ronces");
        return aime && !FloreBlock.empoisonnee(s);
    }

    private static boolean herbe(String id, BlockState s) {
        return (id.equals("cerf") || id.equals("biche") ? HERBES : BAIES).contains(s.getBlock());
    }

    /** Coup d'oeil rapide : y a-t-il ce bloc quelque part autour ? Évite de lire des milliers de blocs un par un pour rien. */
    private static boolean possible(Rat mob, int rayon, java.util.function.Predicate<BlockState> bon) {
        BlockPos c = mob.blockPosition();
        for (int x = c.getX() - rayon >> 4; x <= c.getX() + rayon >> 4; x++) for (int z = c.getZ() - rayon >> 4; z <= c.getZ() + rayon >> 4; z++) {
            LevelChunk chunk = mob.level().getChunkSource().getChunkNow(x, z);
            if (chunk == null) continue;
            for (int y = c.getY() - 4 >> 4; y <= c.getY() + 4 >> 4; y++) {
                int i = chunk.getSectionIndexFromSectionY(y);
                if (i >= 0 && i < chunk.getSectionsCount() && chunk.getSection(i).maybeHas(bon)) return true;
            }
        }
        return false;
    }

    private static @Nullable BlockPos chercher(Rat mob, int rayon, java.util.function.Predicate<BlockState> bon) {
        if (!possible(mob, rayon, bon)) return null;
        long now = mob.level().getGameTime();
        Optional<BlockPos> p = BlockPos.findClosestMatch(mob.blockPosition(), rayon, 4, b -> mob.level().isLoaded(b) && bon.test(mob.level().getBlockState(b))
                && PRISES.getOrDefault(b, 0L) < now && !Logement.protege(mob.level(), b));
        return p.map(BlockPos::immutable).orElse(null);
    }

    /** Combien de plantes du mod à manger autour d'un endroit ; {@code mures} : sans celles qui repoussent. */
    static int compter(ServerLevel level, BlockPos centre, int rayon, boolean mures) {
        int n = 0;
        for (BlockPos b : BlockPos.betweenClosed(centre.offset(-rayon, -6, -rayon), centre.offset(rayon, 6, rayon))) {
            BlockState s = level.getBlockState(b);
            if (s.getBlock() instanceof FloreBlock f && (CHAMPIGNONS.contains(f.plante()) || VERDURE.contains(f.plante())) && (!mures || plante("biche", s))) n++;
        }
        return n;
    }

    /** Fait pousser ce qui manque dans un coin de forêt, hors de la vue des joueurs. */
    static void semer(ServerLevel level, BlockPos centre, int voulu) {
        RandomSource random = level.getRandom();
        int manque = voulu - compter(level, centre, 14, false);
        for (int i = 0; i < 60 && manque > 0; i++) {
            BlockPos p = Apparitions.sol(level, centre.getX() + random.nextInt(25) - 12, centre.getZ() + random.nextInt(25) - 12);
            if (p == null || Math.abs(p.getY() - centre.getY()) > 6 || Apparitions.vu(level, p, 48) || Logement.protege(level, p)) continue;
            BlockState la = level.getBlockState(p);
            if (!la.isAir() && !la.is(Blocks.SHORT_GRASS)) continue;
            Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, SEMIS.get(random.nextInt(SEMIS.size()))));
            if (!(b instanceof FloreBlock)) continue;
            BlockState s = b.defaultBlockState().setValue(FloreBlock.FACING, net.minecraft.core.Direction.Plane.HORIZONTAL.getRandomDirection(random));
            if (!s.canSurvive(level, p)) continue;
            level.setBlock(p, s, Block.UPDATE_ALL);
            manque--;
        }
    }

    /** Il va jusqu'à une plante, baisse la tête et la mange. */
    static final class RepasGoal extends Goal {
        private final Rat mob;
        private @Nullable BlockPos ou;
        private int attente, chemin, mange, duree;

        RepasGoal(Rat mob) {
            this.mob = mob;
            attente = 20 + mob.getRandom().nextInt(100);
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private boolean derange() {
            return mob.getTarget() != null || mob.hurtTime > 0 || mob.apeure();
        }

        @Override
        public boolean canUse() {
            // Appelé un tick sur deux.
            if (--attente > 0) return false;
            attente = 20;
            if (Migration.get(Migration.MANGE) == 0 || derange()) return false;
            boolean route = mob.harde != null && mob.harde.enRoute();
            ou = chercher(mob, route ? 9 : 16, s -> plante(mob.id(), s));
            // En chemin, il ne s'arrête pas pour de l'herbe.
            if (ou == null && !route) ou = chercher(mob, 7, s -> herbe(mob.id(), s));
            if (ou == null) attente = 60 + mob.getRandom().nextInt(60);
            return ou != null;
        }

        @Override
        public void start() {
            chemin = mange = 0;
            PRISES.put(ou, mob.level().getGameTime() + 600);
            aller();
        }

        private void aller() {
            mob.getNavigation().moveTo(ou.getX() + 0.5, ou.getY(), ou.getZ() + 0.5, Math.min(1, mob.allureMarche() * 1.15));
        }

        private double distance() {
            return Math.hypot(ou.getX() + 0.5 - mob.getX(), ou.getZ() + 0.5 - mob.getZ());
        }

        @Override
        public boolean canContinueToUse() {
            if (derange() || chemin > 400 || duree > 0 && mange > duree) return false;
            BlockState s = mob.level().getBlockState(ou);
            return plante(mob.id(), s) || herbe(mob.id(), s);
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            mob.getLookControl().setLookAt(ou.getX() + 0.5, ou.getY() + 0.1, ou.getZ() + 0.5, 30, 30);
            // La tête arrive au-dessus de la plante, pas le corps.
            double pres = mob.getBbWidth() * 0.5 + 0.7;
            if (mange == 0 && (distance() > pres || Math.abs(ou.getY() - mob.getY()) > 2)) {
                chemin++;
                if (mob.getNavigation().isDone()) {
                    if (chemin % 20 == 0) aller();
                    // Le chemin s'arrête parfois un bloc trop tôt : les derniers pas tout droit.
                    if (distance() < pres + 1.5) mob.getMoveControl().setWantedPosition(ou.getX() + 0.5, ou.getY(), ou.getZ() + 0.5, mob.allureMarche());
                }
                return;
            }
            mob.getNavigation().stop();
            float vers = (float) (Mth.atan2(ou.getZ() + 0.5 - mob.getZ(), ou.getX() + 0.5 - mob.getX()) * Mth.RAD_TO_DEG) - 90F;
            mob.setYRot(Mth.approachDegrees(mob.getYRot(), vers, 12));
            mob.yBodyRot = mob.getYRot();
            if (mange++ == 0) duree = mob.gesteManger();
            BlockState s = mob.level().getBlockState(ou);
            ServerLevel level = (ServerLevel) mob.level();
            if (mange > 15 && mange % 14 == 0) {
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), ou.getX() + 0.5, ou.getY() + 0.25, ou.getZ() + 0.5, 4, 0.15, 0.1, 0.15, 0.02);
                mob.playSound(SoundEvents.GENERIC_EAT, 0.35F, 0.8F + mob.getRandom().nextFloat() * 0.2F);
            }
            if (mange == duree && plante(mob.id(), s)) {
                Glanage.broute(level, ou, s);
                attente = 700 + mob.getRandom().nextInt(600);
            }
        }

        @Override
        public void stop() {
            mob.getNavigation().stop();
            boolean fini = duree > 0 && mange >= duree;
            // Une herbe broutée ou hors d'atteinte : il ira voir plus loin la prochaine fois.
            long now = mob.level().getGameTime();
            PRISES.put(ou, now + (fini || chemin > 400 ? 2400 : 0));
            if (PRISES.size() > 500) PRISES.values().removeIf(t -> t < now);
            if (attente <= 20) attente = fini ? 200 + mob.getRandom().nextInt(300) : 60;
            duree = 0;
        }
    }
}

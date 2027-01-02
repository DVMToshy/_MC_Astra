package fr.pandoramc.mob;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Apparition naturelle des animaux du mod : autour de chaque joueur, à l'air libre et hors de sa vue.
 * Combien et tous les combien de temps se règle par animal dans Systèmes › Mob. On ne passe pas par les listes
 * de biomes de Minecraft : la carte du serveur n'a qu'un biome, et ses quotas sont partagés avec les vaches et moutons.
 * Pour qu'un animal apparaisse : {@link #reglages} dans ses réglages, et une ligne dans {@link #REGLES}.
 */
public final class Apparitions {
    public static final String NOMBRE = "apparition", DELAI = "apparition_delai";

    /** Où l'animal vit : partout sur l'herbe, près des arbres, ou au bord de l'eau. */
    public enum Milieu { PRE, FORET, EAU }

    /**
     * Taille du groupe et milieu. {@code reste} = il ne disparaît jamais quand les joueurs s'éloignent
     * (animaux d'élevage, qu'on peut avoir mis dans un enclos).
     */
    public record Regle(int min, int max, Milieu milieu, boolean reste) {
        public Regle(int min, int max, Milieu milieu) {
            this(min, max, milieu, false);
        }
    }

    /** Un animal par ligne. */
    private static final Map<String, Regle> REGLES = regles(Map.ofEntries(
            Map.entry(Loup.ID, new Regle(3, 6, Milieu.FORET)),
            Map.entry(Loup.MUTANT, new Regle(3, 6, Milieu.FORET)),
            Map.entry(Ours.ID, new Regle(1, 1, Milieu.FORET)),
            Map.entry(Ours.MUTANT, new Regle(1, 1, Milieu.FORET)),
            Map.entry(RatMutant.ID, new Regle(4, 8, Milieu.PRE)),
            // Chiens et chats : errants ; les mutants seulement si on leur met un nombre.
            Map.entry(Chien.ID, new Regle(1, 2, Milieu.PRE)),
            Map.entry(Chat.ID, new Regle(1, 1, Milieu.PRE)),
            Map.entry(ChienMutant.ID, new Regle(1, 2, Milieu.PRE)),
            Map.entry(ChatMutant.ID, new Regle(1, 1, Milieu.PRE))), Gibier.regles(), Elevage.regles());

    @SafeVarargs
    private static Map<String, Regle> regles(Map<String, Regle>... groupes) {
        Map<String, Regle> toutes = new java.util.LinkedHashMap<>();
        for (Map<String, Regle> g : groupes) toutes.putAll(g);
        return toutes;
    }

    /** Les deux réglages d'apparition d'un animal ({@code nombre} 0 = il n'apparaît jamais tout seul). */
    public static List<Mobs.Stat> reglages(int nombre, int delai) {
        return List.of(new Mobs.Stat(NOMBRE, "Apparaît seul (par joueur)", "", 0, 20, nombre, 1),
                new Mobs.Stat(DELAI, "Délai avant d'autres", "min", 1, 120, delai, 1));
    }

    /** On regarde toutes les 2 secondes. */
    private static final int PERIODE = 40;
    /** Distance d'apparition, rayon où l'on compte les animaux d'un joueur, distance où ils disparaissent. */
    private static final int PRES = 28, LOIN = 68, COMPTE = 96, OUBLI = 120;
    private static final int ESSAIS = 6;

    /** Pour chaque joueur et chaque animal, le moment où d'autres peuvent apparaître. */
    private static final Map<UUID, Map<String, Long>> PROCHAIN = new HashMap<>();

    private Apparitions() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % PERIODE != 0) return;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            if (level.players().isEmpty() || !level.dimensionType().hasSkyLight()) continue;
            Map<String, List<Mob>> vivants = recenser(level);
            if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) continue;
            for (ServerPlayer player : level.players()) {
                if (player.isSpectator()) continue;
                for (Map.Entry<String, Regle> r : REGLES.entrySet()) {
                    peupler(level, player, r.getKey(), r.getValue(), vivants.getOrDefault(r.getKey(), List.of()));
                }
            }
        }
    }

    /** Les animaux vivants de ce monde, par espèce ; ceux venus seuls et loin de tout joueur disparaissent. */
    private static Map<String, List<Mob>> recenser(ServerLevel level) {
        Map<String, List<Mob>> vivants = new HashMap<>();
        List<Mob> partis = new java.util.ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (!(e instanceof Mob mob) || !mob.isAlive()) continue;
            String id = Corps.id(mob);
            Regle regle = id == null ? null : REGLES.get(id);
            if (regle == null) continue;
            if (!regle.reste() && libre(mob) && !Migration.membre(mob) && level.getNearestPlayer(mob, OUBLI) == null) partis.add(mob);
            else vivants.computeIfAbsent(id, k -> new java.util.ArrayList<>()).add(mob);
        }
        partis.forEach(Entity::discard);
        return vivants;
    }

    /** Venu tout seul, et personne n'y tient (ni nommé, ni en laisse, ni apprivoisé…). */
    private static boolean libre(Mob mob) {
        return mob.getSpawnType() == MobSpawnType.NATURAL && !mob.isPersistenceRequired() && !mob.hasCustomName()
                && !mob.isLeashed() && !mob.isPassenger() && !mob.isVehicle()
                && !(mob instanceof OwnableEntity o && o.getOwnerUUID() != null);
    }

    private static void peupler(ServerLevel level, ServerPlayer player, String id, Regle regle, List<Mob> vivants) {
        int voulu = Mobs.get(id, NOMBRE);
        if (voulu <= 0) return;
        Mobs.Def def = Mobs.def(id);
        if (def == null || level.getDifficulty() == Difficulty.PEACEFUL && !def.type().get().getCategory().isFriendly()) return;
        long now = level.getGameTime();
        RandomSource random = level.getRandom();
        Map<String, Long> suivant = PROCHAIN.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
        long delai = (long) (Mobs.get(id, DELAI) * 1200L * (0.7 + 0.6 * random.nextDouble()));
        int la = 0;
        for (Mob mob : vivants) if (horizontal(mob.position(), player.position()) < COMPTE * COMPTE) la++;
        if (la >= voulu) {
            suivant.put(id, now + delai);
            return;
        }
        // Juste arrivé : les premiers animaux viennent vite, mais pas tous au même instant.
        Long quand = suivant.putIfAbsent(id, now + 100 + random.nextInt(500));
        if (quand == null || now < quand) return;
        for (int i = 0; i < ESSAIS; i++) {
            BlockPos pos = endroit(level, player, regle.milieu(), random);
            if (pos == null) continue;
            int groupe = Math.min(voulu - la, regle.min() + random.nextInt(regle.max() - regle.min() + 1));
            int venus = groupe(level, def.type().get(), pos, groupe, random);
            // Refusé par une zone anti-spawn : on retentera ailleurs un peu plus tard.
            suivant.put(id, now + (venus == 0 ? 200 : la + venus >= voulu ? delai : 600 + random.nextInt(600)));
            return;
        }
    }

    private static double horizontal(Vec3 a, Vec3 b) {
        double x = a.x - b.x, z = a.z - b.z;
        return x * x + z * z;
    }

    /** Un endroit au sol, à l'air libre, dans son milieu et que personne ne voit ; null si le tirage ne convient pas. */
    private static @Nullable BlockPos endroit(ServerLevel level, ServerPlayer player, Milieu milieu, RandomSource random) {
        double angle = random.nextDouble() * Math.PI * 2, dist = PRES + random.nextDouble() * (LOIN - PRES);
        BlockPos pos = sol(level, player.getBlockX() + (int) (Math.cos(angle) * dist), player.getBlockZ() + (int) (Math.sin(angle) * dist));
        if (pos == null || vu(level, pos, LOIN + 30)) return null;
        return switch (milieu) {
            case PRE -> pos;
            case FORET -> level.getBiome(pos).is(BiomeTags.IS_FOREST) || level.getBiome(pos).is(BiomeTags.IS_TAIGA)
                    || autour(level, pos, false, random) ? pos : null;
            case EAU -> autour(level, pos, true, random) ? pos : null;
        };
    }

    /** Le dessus du sol à cet endroit, si c'est de l'herbe ou de la terre (jamais un toit, une route ou l'eau). */
    static @Nullable BlockPos sol(ServerLevel level, int x, int z) {
        BlockPos colonne = new BlockPos(x, 0, z);
        if (!level.isPositionEntityTicking(colonne)) return null;
        BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, colonne);
        return level.getBlockState(pos.below()).is(BlockTags.DIRT) && level.getFluidState(pos).isEmpty() ? pos : null;
    }

    /** Trop près d'un joueur, ou à la vue de l'un d'eux à moins de {@code portee} blocs : on le verrait surgir. */
    static boolean vu(ServerLevel level, BlockPos pos, double portee) {
        Vec3 corps = Vec3.atBottomCenterOf(pos).add(0, 1, 0);
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator()) continue;
            Vec3 vers = corps.subtract(p.getEyePosition());
            double d = vers.length();
            if (d < PRES - 4) return true;
            if (d > portee || p.getViewVector(1F).dot(vers.scale(1 / d)) < 0.4) continue;
            if (level.clip(new ClipContext(p.getEyePosition(), corps, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, p))
                    .getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }

    /** De l'eau (ou des feuillages) à moins de 10 blocs. */
    private static boolean autour(ServerLevel level, BlockPos pos, boolean eau, RandomSource random) {
        for (int i = 0; i < 40; i++) {
            BlockPos c = pos.offset(random.nextInt(21) - 10, 0, random.nextInt(21) - 10);
            if (!level.isLoaded(c)) continue;
            BlockPos haut = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, c).below();
            if (eau ? level.getFluidState(haut).is(FluidTags.WATER) && Math.abs(haut.getY() - pos.getY()) < 5
                    : level.getBlockState(haut).is(BlockTags.LEAVES)) return true;
        }
        return false;
    }

    private static int groupe(ServerLevel level, EntityType<? extends LivingEntity> type, BlockPos centre, int nombre, RandomSource random) {
        return groupe(level, type, centre, nombre, random, m -> {});
    }

    /** Fait apparaître le groupe autour de ce point ; renvoie combien sont venus. {@code marque} : ce qu'on note sur chacun. */
    static int groupe(ServerLevel level, EntityType<? extends LivingEntity> type, BlockPos centre, int nombre, RandomSource random, java.util.function.Consumer<Mob> marque) {
        SpawnGroupData data = null;
        int venus = 0;
        for (int i = 0; i < nombre * 4 && venus < nombre; i++) {
            BlockPos pos = i == 0 ? centre : sol(level, centre.getX() + random.nextInt(9) - 4, centre.getZ() + random.nextInt(9) - 4);
            if (pos == null || Math.abs(pos.getY() - centre.getY()) > 4) continue;
            Vec3 at = Vec3.atBottomCenterOf(pos);
            if (!level.noCollision(type.getSpawnAABB(at.x, at.y, at.z)) || !(type.create(level) instanceof Mob mob)) continue;
            mob.moveTo(at.x, at.y, at.z, random.nextFloat() * 360F, 0F);
            data = EventHooks.finalizeMobSpawn(mob, level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, data);
            if (mob.isSpawnCancelled()) {
                mob.discard();
                continue;
            }
            marque.accept(mob);
            if (level.addFreshEntity(mob)) venus++;
        }
        return venus;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PROCHAIN.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PROCHAIN.clear();
    }
}

package fr.pandoramc.generateur;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.joml.Vector3f;

import fr.pandoramc.agriculture.TuyauBlock;
import fr.pandoramc.armes.Composants;
import fr.pandoramc.content.GiantPartBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Améliorer un générateur posé vers la taille au-dessus, depuis son interface : contre des pièces (voir {@link Modele#cout}),
 * moteur éteint, et s'il y a la place autour. Il grandit sur place : faction, comptes, carburant et pièces montées restent.
 */
final class Amelioration {
    /** Secondes pendant lesquelles la place nécessaire reste dessinée. */
    private static final int VUE = 12;
    private static final DustParticleOptions CONTOUR = new DustParticleOptions(new Vector3f(.95F, .7F, .2F), 1), GENE = new DustParticleOptions(new Vector3f(1, .1F, .1F), 1.6F);

    private record Vue(ServerLevel level, BlockPos pos, int fin) {}
    private static final Map<UUID, Vue> VUES = new HashMap<>();

    private Amelioration() {}

    /** Les cases qu'il occuperait une taille au-dessus (vide : déjà le plus gros). */
    private static List<BlockPos> cases(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof GeneratorBlock g) || g.modele().suivant() == null) return List.of();
        BlockState grand = g.en(g.modele().suivant(), s);
        return grand.getBlock() instanceof GeneratorBlock b ? b.cases(grand, pos) : List.of();
    }

    /** Celles qui ne sont pas libres. Les tuyaux de carburant ne gênent pas : ceux qui sont dessous sont rendus. */
    static List<BlockPos> gene(ServerLevel level, BlockPos pos) {
        List<BlockPos> l = new ArrayList<>();
        for (BlockPos p : cases(level, pos)) {
            BlockState s = level.getBlockState(p);
            boolean lui = p.equals(pos) || s.getBlock() instanceof GiantPartBlock && GiantPartBlock.main(s, p).equals(pos);
            if (!lui && (level.isOutsideBuildHeight(p) || !s.canBeReplaced() && !TuyauBlock.carburant(s))) l.add(p);
        }
        return l;
    }

    static void ameliorer(ServerPlayer player, ServerLevel level, BlockPos pos, int taille) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof GeneratorBlock gen)) return;
        Modele de = gen.modele(), vers = de.suivant();
        // Un autre joueur vient de l'améliorer : on ne passe pas deux tailles d'un coup.
        if (vers == null || vers.ordinal() != taille) return;
        MinecraftServer server = level.getServer();
        String key = Bases.key(level, pos);
        String non = null;
        if (Bases.locked(level, pos, player)) non = "Réservé aux membres de " + Bases.name(server, key) + ".";
        else if (gen.etat() == GeneratorBlock.Etat.PANNE) non = "En panne : répare-le avant de l'améliorer.";
        else if (gen.etat() == GeneratorBlock.Etat.ALLUME) non = "Arrête le moteur avant de l'améliorer.";
        else if (!player.hasInfiniteMaterials() && Composants.manque(player, vers.cout()) > 0) non = "Il te manque des pièces pour l'améliorer.";
        if (non != null) {
            player.displayClientMessage(Component.literal(non), true);
            return;
        }
        if (!gene(level, pos).isEmpty()) {
            montrer(player, level, pos);
            return;
        }
        if (!player.hasInfiniteMaterials()) Composants.prendre(player, vers.cout());
        player.closeContainer();
        VUES.remove(player.getUUID());

        List<BlockPos> cases = cases(level, pos);
        Carburant.tank(server, key).usure = 0;   // moteur neuf
        Bases.agrandir(server, key, de, vers);
        for (BlockPos p : gen.cases(state, pos)) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof GiantPartBlock && GiantPartBlock.main(s, p).equals(pos)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (BlockPos p : cases) if (TuyauBlock.carburant(level.getBlockState(p))) level.destroyBlock(p, true);
        BlockState grand = gen.en(vers, state);
        level.setBlock(pos, grand, Block.UPDATE_ALL);
        // Ses morceaux, puis les tuyaux voisins.
        grand.getBlock().setPlacedBy(level, pos, grand, null, ItemStack.EMPTY);
        degager(level, boite(cases));

        player.swing(InteractionHand.MAIN_HAND, true);
        level.playSound(null, pos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.7F, 0.7F);
        level.playSound(null, pos, SoundEvents.IRON_GOLEM_REPAIR, SoundSource.BLOCKS, 0.8F, 0.6F);
        for (BlockPos p : cases) level.sendParticles(ParticleTypes.CLOUD, p.getX() + .5, p.getY() + .5, p.getZ() + .5, 3, .35, .35, .35, .02);
        player.displayClientMessage(Component.literal("Générateur amélioré : " + vers.puissance + ", courant à " + Bases.portee(server, key) + " blocs. Il est éteint."), true);
    }

    private static AABB boite(List<BlockPos> cases) {
        AABB b = new AABB(cases.get(0));
        for (BlockPos p : cases) b = b.minmax(new AABB(p));
        return b;
    }

    /** Ceux qui se retrouvent dans la machine sont poussés à l'endroit libre le plus proche. */
    private static void degager(ServerLevel level, AABB zone) {
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, zone, e -> !e.isSpectator() && !level.noCollision(e))) {
            BlockPos ici = e.blockPosition();
            BlockPos.betweenClosedStream(ici.offset(-5, -1, -5), ici.offset(5, 4, 5)).map(BlockPos::immutable)
                    .filter(p -> !zone.contains(Vec3.atCenterOf(p)) || p.getY() >= zone.maxY)
                    .filter(p -> !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty())
                    .filter(p -> level.noCollision(e, e.getDimensions(e.getPose()).makeBoundingBox(Vec3.atBottomCenterOf(p))))
                    .min(Comparator.comparingDouble(p -> Vec3.atBottomCenterOf(p).distanceToSqr(e.position())))
                    .ifPresent(p -> e.teleportTo(p.getX() + .5, p.getY(), p.getZ() + .5));
        }
    }

    // --- La place nécessaire, dessinée pour ce joueur --------------------------------------------

    static void montrer(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (cases(level, pos).isEmpty()) return;
        player.closeContainer();
        VUES.put(player.getUUID(), new Vue(level, pos.immutable(), level.getServer().getTickCount() + VUE * 20));
        int n = gene(level, pos).size();
        player.displayClientMessage(Component.literal(n == 0 ? "Il y a la place : le contour montre sa taille."
                : n == 1 ? "Pas assez de place : enlève le bloc marqué en rouge." : "Pas assez de place : enlève les " + n + " blocs marqués en rouge."), true);
        dessiner(player, level, pos);
    }

    static void tick(MinecraftServer server) {
        VUES.entrySet().removeIf(v -> {
            ServerPlayer p = server.getPlayerList().getPlayer(v.getKey());
            if (p == null || server.getTickCount() > v.getValue().fin() || p.serverLevel() != v.getValue().level()) return true;
            dessiner(p, v.getValue().level(), v.getValue().pos());
            return false;
        });
    }

    private static void dessiner(ServerPlayer player, ServerLevel level, BlockPos pos) {
        List<BlockPos> cases = cases(level, pos);
        if (cases.isEmpty()) return;
        aretes(player, level, boite(cases), .5, CONTOUR);
        for (BlockPos p : gene(level, pos)) aretes(player, level, new AABB(p).inflate(.03), .34, GENE);
    }

    /** Des points le long des douze arêtes. */
    private static void aretes(ServerPlayer player, ServerLevel level, AABB b, double pas, DustParticleOptions grain) {
        double[] min = {b.minX, b.minY, b.minZ}, max = {b.maxX, b.maxY, b.maxZ};
        for (int a = 0; a < 3; a++) {
            int u = (a + 1) % 3, v = (a + 2) % 3, n = Math.max(1, (int) Math.round((max[a] - min[a]) / pas));
            for (int c = 0; c < 4; c++) for (int i = 0; i <= n; i++) {
                double[] p = new double[3];
                p[a] = min[a] + (max[a] - min[a]) * i / n;
                p[u] = (c & 1) == 0 ? min[u] : max[u];
                p[v] = (c & 2) == 0 ? min[v] : max[v];
                level.sendParticles(player, grain, true, p[0], p[1], p[2], 1, 0, 0, 0, 0);
            }
        }
    }
}

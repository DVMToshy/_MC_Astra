package fr.pandoramc.agriculture.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import fr.pandoramc.agriculture.BacBlock;
import fr.pandoramc.agriculture.BacBlockEntity;
import fr.pandoramc.agriculture.Materiel;
import fr.pandoramc.agriculture.MaterielBlock;
import fr.pandoramc.agriculture.MaterielBlockEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Les tuyaux de l'arrosage, posés selon ce qui est vraiment branché : de la cuve à la rampe ou à l'asperseur (au sol, le long des murs
 * ou du plafond, en contournant les blocs), puis de la rampe ou du bidon jusqu'à la terre de chaque bac, d'un bac au suivant.
 */
public class TuyauxRenderer implements BlockEntityRenderer<MaterielBlockEntity> {
    private static final ResourceLocation NOIR = ResourceLocation.withDefaultNamespace("block/black_concrete"), BLANC = ResourceLocation.fromNamespaceAndPath("neoforge", "white");
    /** Demi-épaisseurs : tuyau d'arrivée, tuyau de goutte à goutte. */
    private static final double GROS = 0.7 / 16, FIN = 0.36 / 16;
    private static final int COUDE = 0xFFFFFFFF, TUYAU = 0xFFD8DCE0, BLEU = 0xFF2F78B4;
    /** Temps entre deux tracés, en ticks. */
    private static final int REFAIRE = 40;

    /** Un morceau droit, prêt à dessiner. */
    private record Morceau(AABB boite, int couleur, boolean uni, int lumiere) {}

    private record Trace(long heure, Object cle, List<Morceau> morceaux, AABB cadre) {}

    private final Map<MaterielBlockEntity, Trace> traces = new WeakHashMap<>();

    public TuyauxRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(MaterielBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        if (be.materiel().genre != Materiel.Genre.ARROSAGE || be.getLevel() == null) return;
        List<Morceau> l = trace(be).morceaux;
        if (l.isEmpty()) return;
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        TextureAtlasSprite noir = atlas.apply(NOIR), blanc = atlas.apply(BLANC);
        VertexConsumer vc = buffer.getBuffer(Sheets.solidBlockSheet());
        BlockPos o = be.getBlockPos();
        ps.pushPose();
        ps.translate(-o.getX(), -o.getY(), -o.getZ());
        for (Morceau m : l) boite(ps.last(), vc, m, m.uni ? blanc : noir, o);
        ps.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(MaterielBlockEntity be) {
        return be.getLevel() == null || be.materiel().genre != Materiel.Genre.ARROSAGE ? new AABB(be.getBlockPos()) : trace(be).cadre;
    }

    @Override
    public boolean shouldRenderOffScreen(MaterielBlockEntity be) {
        return be.materiel().genre == Materiel.Genre.ARROSAGE;
    }

    // ---- le tracé ----

    private Trace trace(MaterielBlockEntity be) {
        long now = be.getLevel().getGameTime();
        Object cle = List.of(be.bacsRelies(), be.source() == null ? BlockPos.ZERO : be.source(), be.getBlockState());
        Trace t = traces.get(be);
        if (t != null && Math.abs(now - t.heure) < REFAIRE && t.cle.equals(cle)) return t;
        List<Morceau> l = new ArrayList<>();
        Level level = be.getLevel();
        switch (be.materiel()) {
            case RAMPE_GOUTTEURS -> {
                if (be.source() != null && !suit(be)) arrivee(be, l, new Vec3(8, 24.6, 14.2), new Vec3(8, 24.6, 12.6));
                gouttes(be, l, List.of(modele(be, 3.8, 22.6, 12.6), modele(be, 11.6, 22.6, 12.6)));
            }
            case ASPERSEUR -> {
                if (be.source() != null) arrivee(be, l, new Vec3(8, 14.2, 8), null);
            }
            case BIDON_GOUTTE_A_GOUTTE -> gouttes(be, l, List.of(modele(be, 8, 8.4, 2.3)));
            case CUVE_A_POMPE -> voisins(be, l);
            default -> {}
        }
        AABB cadre = new AABB(be.getBlockPos());
        for (Morceau m : l) cadre = cadre.minmax(m.boite);
        t = new Trace(now, cle, l, cadre);
        traces.put(be, t);
        return t;
    }

    private static Vec3 modele(MaterielBlockEntity be, double x, double y, double z) {
        return BacBlock.monde(be.getBlockState(), be.getBlockPos(), x, y, z);
    }

    /** Cette rampe continue une autre rampe, plus près de la cuve : l'eau vient par la barre. */
    private static boolean suit(MaterielBlockEntity be) {
        BlockPos p = be.getBlockPos(), s = be.source();
        Direction d = be.getBlockState().getValue(MaterielBlock.FACING).getClockWise();
        for (Direction c : new Direction[] {d, d.getOpposite()}) {
            BlockPos q = p.relative(c);
            BlockState b = be.getLevel().getBlockState(q);
            if (!b.is(be.getBlockState().getBlock()) || b.getValue(MaterielBlock.FACING) != be.getBlockState().getValue(MaterielBlock.FACING)) continue;
            double e = q.distSqr(s) - p.distSqr(s);
            if (e < 0 || e == 0 && q.asLong() < p.asLong()) return true;
        }
        return false;
    }

    /** De la sortie de la cuve jusqu'à ce bloc. {@code monte} : pied puis haut du tuyau, {@code bout} : où il se branche (pixels du modèle). */
    private static void arrivee(MaterielBlockEntity be, List<Morceau> l, Vec3 monte, @Nullable Vec3 bout) {
        Level level = be.getLevel();
        BlockState cuve = level.getBlockState(be.source());
        if (!(cuve.getBlock() instanceof MaterielBlock b) || b.materiel() != Materiel.CUVE_A_POMPE) return;
        Vec3 sortie = BacBlock.monde(cuve, be.source(), 8.7, 6.4, -2.6), fin = modele(be, monte.x, monte.y, monte.z);
        // Deux tuyaux qui se suivent ne se mélangent pas.
        int h = Mth.murmurHash3Mixer(be.getBlockPos().hashCode());
        double ox = 0.5 + ((h & 7) - 3.5) * 0.07, oz = 0.5 + ((h >>> 4 & 7) - 3.5) * 0.07;
        List<Vec3> pts = new ArrayList<>();
        pts.add(sortie);
        List<BlockPos> chemin = chemin(level, BlockPos.containing(sortie), be.getBlockPos());
        double y = sortie.y;
        for (int i = 0; i < chemin.size(); i++) {
            BlockPos c = chemin.get(i);
            y = c.getY() + hauteur(level, c);
            if (i == 0) pts.add(new Vec3(sortie.x, y, sortie.z));
            if (i < chemin.size() - 1) pts.add(new Vec3(c.getX() + ox, y, c.getZ() + oz));
        }
        pts.add(new Vec3(fin.x, y, fin.z));
        pts.add(fin);
        if (bout != null) pts.add(modele(be, bout.x, bout.y, bout.z));
        tuyau(level, l, pts, GROS);
    }

    /** Hauteur du tuyau dans cette case : posé au sol, sinon contre le plafond, sinon au milieu. */
    private static double hauteur(Level level, BlockPos c) {
        VoxelShape bas = level.getBlockState(c.below()).getCollisionShape(level, c.below());
        if (!bas.isEmpty()) return Math.min(1, bas.max(Direction.Axis.Y)) - 1 + GROS;
        return level.getBlockState(c.above()).getCollisionShape(level, c.above()).isEmpty() ? 0.5 : 1 - GROS;
    }

    private static boolean libre(Level level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /** Prix d'une case : au sol, au plafond, contre un mur, puis en l'air. */
    private static double prix(Level level, BlockPos p) {
        if (!libre(level, p.below())) return 1;
        if (!libre(level, p.above())) return 1.2;
        for (Direction d : Direction.Plane.HORIZONTAL) if (!libre(level, p.relative(d))) return 1.6;
        return 4;
    }

    /** Le chemin le moins cher, case par case, sans traverser de bloc ; tout droit s'il n'y en a pas. */
    private static List<BlockPos> chemin(Level level, BlockPos de, BlockPos vers) {
        record Etape(BlockPos p, double prix) {}
        AABB zone = AABB.encapsulatingFullBlocks(de, vers).inflate(4, 3, 4);
        Map<BlockPos, BlockPos> avant = new HashMap<>();
        Map<BlockPos, Double> cout = new HashMap<>();
        PriorityQueue<Etape> file = new PriorityQueue<>(Comparator.comparingDouble(Etape::prix));
        file.add(new Etape(de, 0));
        cout.put(de, 0.0);
        while (!file.isEmpty()) {
            Etape e = file.poll();
            if (e.p.equals(vers)) break;
            if (e.prix > cout.get(e.p)) continue;
            for (Direction d : Direction.values()) {
                BlockPos q = e.p.relative(d);
                if (!zone.contains(q.getX() + 0.5, q.getY() + 0.5, q.getZ() + 0.5) || !q.equals(vers) && !libre(level, q)) continue;
                // Un virage coûte un peu : le tuyau va droit quand il peut.
                BlockPos a = avant.get(e.p);
                double c = e.prix + prix(level, q) + (a != null && !a.relative(d, 2).equals(q) ? 0.3 : 0);
                if (c < cout.getOrDefault(q, Double.MAX_VALUE)) {
                    cout.put(q, c);
                    avant.put(q, e.p);
                    file.add(new Etape(q, c));
                }
            }
        }
        List<BlockPos> l = new ArrayList<>();
        if (!de.equals(vers) && !avant.containsKey(vers)) return List.of(de, vers);
        for (BlockPos p = vers; p != null; p = p.equals(de) ? null : avant.get(p)) l.addFirst(p);
        return l;
    }

    /** Du bloc aux bacs qu'il arrose, de proche en proche : chaque bac se branche sur le plus près déjà branché. */
    private static void gouttes(MaterielBlockEntity be, List<Morceau> l, List<Vec3> departs) {
        Level level = be.getLevel();
        List<BacBlockEntity> reste = new ArrayList<>();
        for (BlockPos p : be.bacsRelies()) if (level.getBlockEntity(p) instanceof BacBlockEntity b) reste.add(b);
        List<Vec3> branches = new ArrayList<>(departs);
        while (!reste.isEmpty()) {
            BacBlockEntity bac = null;
            Vec3 de = null, a = null;
            double mieux = Double.MAX_VALUE;
            for (BacBlockEntity b : reste) for (int i = 0; i < b.places(); i++) for (Vec3 c : branches) {
                Vec3 v = b.monde(i);
                double d = Math.abs(v.x - c.x) + Math.abs(v.z - c.z) + Math.abs(v.y - c.y) * 0.5;
                if (d < mieux) {
                    mieux = d;
                    bac = b;
                    de = c;
                    a = v;
                }
            }
            reste.remove(bac);
            double terre = a.y + FIN, haut = departs.contains(de) ? Math.max(a.y + 0.25, Math.min(de.y, a.y + 0.45)) : Math.max(de.y, a.y) + 0.25;
            boolean enX = Math.abs(a.x - de.x) > Math.abs(a.z - de.z);
            tuyau(level, l, List.of(de, new Vec3(de.x, haut, de.z), enX ? new Vec3(a.x, haut, de.z) : new Vec3(de.x, haut, a.z), new Vec3(a.x, haut, a.z), new Vec3(a.x, terre, a.z)), FIN);
            goutteur(level, l, a);
            branches.add(a);
            // Dans le bac, le tuyau court sur la terre jusqu'au plant le plus loin.
            Vec3 loin = a;
            for (int i = 0; i < bac.places(); i++) {
                Vec3 v = bac.monde(i);
                if (Math.abs(v.y - a.y) > 0.1) continue;
                branches.add(v);
                if (v.distanceToSqr(a) > loin.distanceToSqr(a)) loin = v;
            }
            if (loin == a) continue;
            boolean x = Math.abs(loin.x - a.x) > Math.abs(loin.z - a.z);
            Vec3 coin = x ? new Vec3(loin.x, terre, a.z) : new Vec3(a.x, terre, loin.z);
            tuyau(level, l, List.of(new Vec3(a.x, terre, a.z), coin, new Vec3(loin.x, terre, loin.z)), FIN);
            goutteur(level, l, coin);
            goutteur(level, l, loin);
        }
    }

    private static void goutteur(Level level, List<Morceau> l, Vec3 v) {
        l.add(new Morceau(new AABB(v.x - 0.05, v.y - 0.02, v.z - 0.05, v.x + 0.05, v.y + 0.1, v.z + 0.05), BLEU, true, lumiere(level, v.add(0, 0.2, 0))));
    }

    /** Un filtre ou un récupérateur collé à la cuve : un raccord court entre les deux. */
    private static void voisins(MaterielBlockEntity be, List<Morceau> l) {
        Level level = be.getLevel();
        BlockPos p = be.getBlockPos();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            BlockState s = level.getBlockState(q);
            if (s.getBlock() instanceof fr.pandoramc.content.GiantPartBlock) s = level.getBlockState(fr.pandoramc.content.GiantPartBlock.main(s, q));
            String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
            if (!id.equals("filtre_a_eau") && !id.equals("recuperateur_eau")) continue;
            Vec3 c = new Vec3(p.getX() + 0.5, p.getY() + 0.24, p.getZ() + 0.5), v = Vec3.atLowerCornerOf(d.getNormal());
            tuyau(level, l, List.of(c.add(v.scale(0.38)), c.add(v.scale(0.95))), GROS * 1.2);
            l.add(new Morceau(AABB.ofSize(c.add(v.scale(0.5)), 0.14 + 0.02 * Math.abs(v.x), 0.16, 0.14 + 0.02 * Math.abs(v.z)), BLEU, true, lumiere(level, c.add(v.scale(0.5)).add(0, 0.8, 0))));
        }
    }

    // ---- le dessin ----

    /** Relie ces points par des morceaux droits le long des axes, avec un coude à chaque angle. */
    private static void tuyau(Level level, List<Morceau> l, List<Vec3> pts, double r) {
        List<Vec3> v = new ArrayList<>();
        for (Vec3 b : pts) {
            if (!v.isEmpty()) {
                Vec3 a = v.getLast();
                // Monter avant d'avancer, descendre après : le tuyau ne passe pas dans le sol.
                if (b.y > a.y) v.add(a = new Vec3(a.x, b.y, a.z));
                if (a.x != b.x) v.add(a = new Vec3(b.x, a.y, a.z));
                if (a.z != b.z) v.add(new Vec3(b.x, a.y, b.z));
            }
            v.add(b);
        }
        List<Vec3> s = new ArrayList<>();
        for (Vec3 b : v) {
            if (!s.isEmpty() && s.getLast().distanceToSqr(b) < 1.0E-6) continue;
            if (s.size() > 1) {
                Vec3 a = s.getLast(), p = s.get(s.size() - 2);
                if (a.subtract(p).normalize().dot(b.subtract(a).normalize()) > 0.999) s.removeLast();
            }
            s.add(b);
        }
        for (int i = 1; i < s.size(); i++) {
            Vec3 a = s.get(i - 1), b = s.get(i), d = b.subtract(a);
            int n = Math.max(1, Mth.ceil(d.length()));
            for (int j = 0; j < n; j++) {
                Vec3 p = a.add(d.scale(j / (double) n)), q = a.add(d.scale((j + 1) / (double) n));
                l.add(new Morceau(new AABB(p, q).inflate(r), TUYAU, false, lumiere(level, p.add(q).scale(0.5))));
            }
            if (i < s.size() - 1) l.add(new Morceau(AABB.ofSize(b, r * 3, r * 3, r * 3), COUDE, false, lumiere(level, b)));
        }
    }

    private static int lumiere(Level level, Vec3 v) {
        BlockPos p = BlockPos.containing(v);
        int a = LevelRenderer.getLightColor(level, p), b = LevelRenderer.getLightColor(level, p.above());
        // Dans un bac ou un bloc plein, il ferait noir : on prend la lumière au-dessus.
        return Math.max(a & 0xFFFF, b & 0xFFFF) | Math.max(a >>> 16, b >>> 16) << 16;
    }

    private static void boite(PoseStack.Pose pose, VertexConsumer vc, Morceau m, TextureAtlasSprite s, BlockPos o) {
        AABB b = m.boite;
        float x0 = (float) (b.minX), y0 = (float) (b.minY), z0 = (float) (b.minZ), x1 = (float) (b.maxX), y1 = (float) (b.maxY), z1 = (float) (b.maxZ);
        face(pose, vc, m, s, 0, 1, 0, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        face(pose, vc, m, s, 0, -1, 0, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1);
        face(pose, vc, m, s, 0, 0, -1, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
        face(pose, vc, m, s, 0, 0, 1, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
        face(pose, vc, m, s, -1, 0, 0, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
        face(pose, vc, m, s, 1, 0, 0, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
    }

    private static void face(PoseStack.Pose pose, VertexConsumer vc, Morceau m, TextureAtlasSprite s, int nx, int ny, int nz, float... v) {
        float a = Math.min(1, Mth.sqrt(Mth.square(v[3] - v[0]) + Mth.square(v[4] - v[1]) + Mth.square(v[5] - v[2])));
        float b = Math.min(1, Mth.sqrt(Mth.square(v[6] - v[3]) + Mth.square(v[7] - v[4]) + Mth.square(v[8] - v[5])));
        for (int i = 0; i < 4; i++) {
            vc.addVertex(pose, v[i * 3], v[i * 3 + 1], v[i * 3 + 2]).setColor(m.couleur).setUv(s.getU(i > 1 ? b : 0), s.getV(i == 1 || i == 2 ? a : 0))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(m.lumiere).setNormal(pose, nx, ny, nz);
        }
    }
}

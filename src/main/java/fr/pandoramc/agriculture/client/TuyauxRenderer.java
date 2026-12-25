package fr.pandoramc.agriculture.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import fr.pandoramc.agriculture.BacBlock;
import fr.pandoramc.agriculture.BacBlockEntity;
import fr.pandoramc.agriculture.Materiel;
import fr.pandoramc.agriculture.MaterielBlockEntity;
import fr.pandoramc.agriculture.TuyauBlock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Ce qui relie l'arrosage à ses voisins : le raccord en acier entre un {@link TuyauBlock} posé par un joueur et l'entrée de la
 * machine, puis le petit tuyau souple de la rampe ou du bidon jusqu'à la terre de chaque bac, d'un bac au suivant.
 */
public class TuyauxRenderer implements BlockEntityRenderer<MaterielBlockEntity> {
    private static final ResourceLocation NOIR = ResourceLocation.withDefaultNamespace("block/black_concrete"), BLANC = ResourceLocation.fromNamespaceAndPath("neoforge", "white");
    /** Demi-épaisseur du petit tuyau de goutte à goutte. */
    private static final double FIN = 0.36 / 16;
    private static final int COUDE = 0xFFFFFFFF, TUYAU = 0xFFD8DCE0, BLEU = 0xFF2F78B4;
    /** Temps entre deux tracés, en ticks. */
    private static final int REFAIRE = 40;

    /** Un morceau droit, prêt à dessiner. */
    private record Morceau(AABB boite, int couleur, boolean uni, int lumiere) {}

    /** {@code pieces} : raccords en acier, en pixels depuis le bloc ; {@code cadre} : ce qui est dessiné. */
    private record Trace(long heure, Object cle, List<Morceau> morceaux, List<TuyauModel.Morceau> pieces, List<Quad> quads, AABB[] cadre) {}

    private record Quad(BakedQuad quad, int lumiere) {}

    private final Map<MaterielBlockEntity, Trace> traces = new WeakHashMap<>();

    public TuyauxRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(MaterielBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        if (be.materiel().genre != Materiel.Genre.ARROSAGE || be.getLevel() == null) return;
        Trace t = trace(be);
        if (!t.quads.isEmpty()) {
            VertexConsumer c = buffer.getBuffer(Sheets.cutoutBlockSheet());
            for (Quad q : t.quads) c.putBulkData(ps.last(), q.quad, 1, 1, 1, 1, q.lumiere, OverlayTexture.NO_OVERLAY);
        }
        if (t.morceaux.isEmpty()) return;
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        TextureAtlasSprite noir = atlas.apply(NOIR), blanc = atlas.apply(BLANC);
        VertexConsumer vc = buffer.getBuffer(Sheets.solidBlockSheet());
        BlockPos o = be.getBlockPos();
        ps.pushPose();
        ps.translate(-o.getX(), -o.getY(), -o.getZ());
        for (Morceau m : t.morceaux) boite(ps.last(), vc, m, m.uni ? blanc : noir, o);
        ps.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(MaterielBlockEntity be) {
        return be.getLevel() == null || be.materiel().genre != Materiel.Genre.ARROSAGE ? new AABB(be.getBlockPos()) : trace(be).cadre[0];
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
        t = new Trace(now, cle, l, new ArrayList<>(), new ArrayList<>(), new AABB[1]);
        switch (be.materiel()) {
            case RAMPE_GOUTTEURS -> {
                raccords(be, t, new Vec3(8, 24.6, 14.4), new Vec3(8, 24.6, 12.6));
                gouttes(be, l, List.of(modele(be, 3.8, 22.6, 12.6), modele(be, 11.6, 22.6, 12.6)));
            }
            case ASPERSEUR -> raccords(be, t, new Vec3(8, 14.2, 8));
            case BIDON_GOUTTE_A_GOUTTE -> gouttes(be, l, List.of(modele(be, 8, 8.4, 2.3)));
            case CUVE_A_POMPE -> {
                raccords(be, t);
                voisins(be, t);
            }
            default -> {}
        }
        AABB cadre = new AABB(be.getBlockPos());
        for (Morceau m : l) cadre = cadre.minmax(m.boite);
        RandomSource rand = RandomSource.create(42);
        Vec3 o = Vec3.atLowerCornerOf(be.getBlockPos());
        for (TuyauModel.Morceau m : t.pieces) {
            Vec3 p = o.add(m.ou().scale(1 / 16.0));
            cadre = cadre.minmax(AABB.ofSize(p, 2, 2, 2));
            int lum = lumiere(level, p);
            for (BakedQuad q : m.quads(rand, RenderType.cutout())) t.quads.add(new Quad(q, lum));
        }
        t.cadre[0] = cadre;
        traces.put(be, t);
        return t;
    }

    private static Vec3 modele(MaterielBlockEntity be, double x, double y, double z) {
        return BacBlock.monde(be.getBlockState(), be.getBlockPos(), x, y, z);
    }

    /**
     * Des tuyaux posés contre la machine jusqu'à son entrée. {@code points} : le trajet dans la machine, en pixels du modèle ;
     * vide pour une cuve, dont chaque côté a sa prise.
     */
    private static void raccords(MaterielBlockEntity be, Trace t, Vec3... points) {
        Level level = be.getLevel();
        for (BlockPos c : TuyauBlock.cases(level, be.getBlockPos())) for (Direction d : Direction.values()) {
            BlockPos q = c.relative(d);
            BlockState s = level.getBlockState(q);
            if (!(s.getBlock() instanceof TuyauBlock) || !TuyauBlock.relie(level, q, d.getOpposite())) continue;
            // Le bord commun, à la hauteur du tuyau ; tout est en pixels depuis le bloc de la machine.
            Vec3 o = Vec3.atLowerCornerOf(c.subtract(be.getBlockPos())).scale(16), n = TuyauBlock.noeud(s);
            double bord = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 16 : 0;
            Vec3 a = o.add(d.getAxis() == Direction.Axis.X ? bord : n.x, d.getAxis() == Direction.Axis.Y ? bord : n.y, d.getAxis() == Direction.Axis.Z ? bord : n.z);
            List<Vec3> pts = new ArrayList<>(List.of(a));
            if (points.length == 0) pts.add(d.getAxis() == Direction.Axis.Y ? new Vec3(8, 20, 8) : new Vec3(d.getAxis() == Direction.Axis.X ? bord : 8, TuyauBlock.ECART, d.getAxis() == Direction.Axis.Z ? bord : 8));
            else for (int i = 0; i < points.length; i++) {
                Vec3 v = modele(be, points[i].x, points[i].y, points[i].z).subtract(Vec3.atLowerCornerOf(be.getBlockPos())).scale(16);
                if (i == 0) pts.add(new Vec3(v.x, a.y, v.z));
                pts.add(v);
            }
            List<Vec3> v = droits(pts);
            for (int i = 1; i < v.size(); i++) {
                Vec3 de = v.get(i - 1), e = v.get(i).subtract(de);
                TuyauModel.tube(t.pieces, new TuyauBlock.Segment(de, Direction.getNearest(e.x, e.y, e.z), e.length()));
                if (i < v.size() - 1) t.pieces.add(TuyauModel.coude(v.get(i)));
            }
        }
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
    private static void voisins(MaterielBlockEntity be, Trace t) {
        Level level = be.getLevel();
        BlockPos p = be.getBlockPos();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            BlockState s = level.getBlockState(q);
            if (s.getBlock() instanceof fr.pandoramc.content.GiantPartBlock) s = level.getBlockState(fr.pandoramc.content.GiantPartBlock.main(s, q));
            String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
            if (!id.equals("filtre_a_eau") && !id.equals("recuperateur_eau")) continue;
            Vec3 a = new Vec3(8, TuyauBlock.ECART, 8).relative(d, 7.5);
            TuyauModel.tube(t.pieces, new TuyauBlock.Segment(a, d, 8));
            t.pieces.add(TuyauModel.bague(a.relative(d, 1.5), d));
        }
    }

    // ---- le dessin ----

    /** Ces points reliés le long des axes, sans point inutile. Monter avant d'avancer, descendre après : rien ne passe dans le sol. */
    private static List<Vec3> droits(List<Vec3> pts) {
        List<Vec3> v = new ArrayList<>();
        for (Vec3 b : pts) {
            if (!v.isEmpty()) {
                Vec3 a = v.getLast();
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
        return s;
    }

    /** Le petit tuyau souple : des morceaux droits le long des axes, avec un coude à chaque angle. */
    private static void tuyau(Level level, List<Morceau> l, List<Vec3> pts, double r) {
        List<Vec3> s = droits(pts);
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

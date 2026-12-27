package fr.pandoramc.agriculture.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import fr.pandoramc.agriculture.BacBlock;
import fr.pandoramc.agriculture.Materiel;
import fr.pandoramc.agriculture.MaterielBlockEntity;
import fr.pandoramc.agriculture.TuyauBlock;
import fr.pandoramc.eau.EauBlock;
import fr.pandoramc.eau.EauBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Ce qui relie l'arrosage à ses voisins : le raccord en acier entre un {@link TuyauBlock} posé par un joueur et l'entrée de la
 * machine. Pour un robinet, aussi son tuyau à eau ({@link LanceRenderer}).
 */
public class TuyauxRenderer implements BlockEntityRenderer<MaterielBlockEntity> {
    /** Temps entre deux tracés, en ticks. */
    private static final int REFAIRE = 40;

    /** {@code pieces} : raccords en acier, en pixels depuis le bloc ; {@code cadre} : ce qui est dessiné. */
    private record Trace(long heure, Object cle, List<TuyauModel.Morceau> pieces, List<Quad> quads, AABB[] cadre) {}

    private record Quad(BakedQuad quad, int lumiere) {}

    private final Map<MaterielBlockEntity, Trace> traces = new WeakHashMap<>();

    public TuyauxRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(MaterielBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        if (be.materiel().genre != Materiel.Genre.ARROSAGE || be.getLevel() == null) return;
        Trace t = trace(be);
        quads(t, ps, buffer);
        if (be.materiel() == Materiel.ROBINET_D_ARROSAGE) LanceRenderer.dessiner(be, partialTick, ps, buffer, light, overlay);
    }

    @Override
    public AABB getRenderBoundingBox(MaterielBlockEntity be) {
        return be.getLevel() == null || be.materiel().genre != Materiel.Genre.ARROSAGE ? new AABB(be.getBlockPos()) : be.materiel() == Materiel.ROBINET_D_ARROSAGE && be.porteur() >= 0 ? trace(be).cadre[0].inflate(32) : trace(be).cadre[0];
    }

    @Override
    public boolean shouldRenderOffScreen(MaterielBlockEntity be) {
        return be.materiel().genre == Materiel.Genre.ARROSAGE;
    }

    // ---- le tracé ----

    private Trace trace(MaterielBlockEntity be) {
        long now = be.getLevel().getGameTime();
        Object cle = List.of(be.source() == null ? BlockPos.ZERO : be.source(), be.getBlockState());
        Trace t = traces.get(be);
        if (t != null && Math.abs(now - t.heure) < REFAIRE && t.cle.equals(cle)) return t;
        Level level = be.getLevel();
        t = new Trace(now, cle, new ArrayList<>(), new ArrayList<>(), new AABB[1]);
        switch (be.materiel()) {
            case RAMPE_GOUTTEURS -> raccords(be, t, new Vec3(8, 24.6, 12.6));
            case ASPERSEUR -> raccords(be, t, new Vec3(8, 16 - TuyauBlock.ECART, 8));
            case ROBINET_D_ARROSAGE -> raccords(be, t, new Vec3(8, 2.25, 8));
            case CUVE_A_POMPE -> {
                raccords(be, t);
                voisins(be, t);
            }
            default -> {}
        }
        assembler(be, t);
        traces.put(be, t);
        return t;
    }

    /** Change les raccords en faces à dessiner, avec leur lumière. */
    private static void assembler(BlockEntity be, Trace t) {
        Level level = be.getLevel();
        AABB cadre = new AABB(be.getBlockPos());
        RandomSource rand = RandomSource.create(42);
        Vec3 o = Vec3.atLowerCornerOf(be.getBlockPos());
        for (TuyauModel.Morceau m : t.pieces) {
            Vec3 p = o.add(m.ou().scale(1 / 16.0));
            cadre = cadre.minmax(AABB.ofSize(p, 2, 2, 2));
            int lum = lumiere(level, p);
            for (BakedQuad q : m.quads(rand, RenderType.cutout())) t.quads.add(new Quad(q, lum));
        }
        t.cadre[0] = cadre;
    }

    private static void quads(Trace t, PoseStack ps, MultiBufferSource buffer) {
        if (t.quads.isEmpty()) return;
        VertexConsumer c = buffer.getBuffer(Sheets.cutoutBlockSheet());
        for (Quad q : t.quads) c.putBulkData(ps.last(), q.quad, 1, 1, 1, 1, q.lumiere, OverlayTexture.NO_OVERLAY);
    }

    /** Les raccords d'une machine à eau : ses tuyaux jusqu'à sa prise, et un bout de tuyau vers une machine collée à elle. */
    public static final class Raccords {
        private final Map<EauBlockEntity, Trace> traces = new WeakHashMap<>();

        public void dessiner(EauBlockEntity be, Vec3 prise, PoseStack ps, MultiBufferSource buffer) {
            long now = be.getLevel().getGameTime();
            Trace t = traces.get(be);
            if (t == null || Math.abs(now - t.heure) >= REFAIRE || !t.cle.equals(be.getBlockState())) {
                t = new Trace(now, be.getBlockState(), new ArrayList<>(), new ArrayList<>(), new AABB[1]);
                raccords(be, t, prise);
                colles(be, t);
                assembler(be, t);
                traces.put(be, t);
            }
            quads(t, ps, buffer);
        }

        /** Une seule des deux machines dessine le bout de tuyau, et un seul par voisine. */
        private static void colles(EauBlockEntity be, Trace t) {
            Level level = be.getLevel();
            BlockPos p = be.getBlockPos();
            java.util.Set<BlockPos> faits = new java.util.HashSet<>();
            for (BlockPos c : TuyauBlock.cases(level, p)) for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = EauBlockEntity.principal(level, c.relative(d));
                if (c.getY() != p.getY() || q.getY() != p.getY() || p.compareTo(q) >= 0 || !(level.getBlockState(q).getBlock() instanceof EauBlock) || !faits.add(q)) continue;
                Vec3 a = new Vec3(8, TuyauBlock.ECART, 8).add(Vec3.atLowerCornerOf(c.subtract(p)).scale(16)).relative(d, 3);
                TuyauModel.tube(t.pieces, new TuyauBlock.Segment(a, d, 10));
                t.pieces.add(TuyauModel.bague(a.relative(d, 5), d));
            }
        }
    }

    private static Vec3 modele(BlockEntity be, double x, double y, double z) {
        return BacBlock.monde(be.getBlockState(), be.getBlockPos(), x, y, z);
    }

    /**
     * Des tuyaux posés contre la machine jusqu'à son entrée. {@code points} : le trajet dans la machine, en pixels du modèle ;
     * vide pour une cuve, dont chaque côté a sa prise.
     */
    private static void raccords(BlockEntity be, Trace t, Vec3... points) {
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
            List<TuyauBlock.Segment> b = new ArrayList<>();
            for (int i = 1; i < v.size(); i++) {
                Vec3 de = v.get(i - 1), e = v.get(i).subtract(de);
                b.add(new TuyauBlock.Segment(de, Direction.getNearest(e.x, e.y, e.z), e.length()));
            }
            TuyauModel.chemin(t.pieces, b);
            if (b.isEmpty()) continue;
            // L'arrivée : un manchon contre la vanne de la rampe ; ailleurs sur sa barre, ou sur l'asperseur, il faut aussi une boule.
            Vec3 fin = v.getLast();
            Materiel m = be instanceof MaterielBlockEntity b2 ? b2.materiel() : null;
            boolean rampe = m == Materiel.RAMPE_GOUTTEURS;
            if (!rampe && m != Materiel.ASPERSEUR) continue;
            if (!rampe || !RampeModel.vanne(level, be.getBlockPos(), be.getBlockState())) t.pieces.add(TuyauModel.noyau(fin));
            t.pieces.add(TuyauModel.manchon(fin, b.getLast().vers().getOpposite()));
        }
    }

    /** Un filtre ou un récupérateur collé à la cuve : un raccord court entre les deux. */
    private static void voisins(MaterielBlockEntity be, Trace t) {
        Level level = be.getLevel();
        BlockPos p = be.getBlockPos();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            BlockState s = level.getBlockState(q);
            if (s.getBlock() instanceof fr.pandoramc.content.GiantPartBlock) s = level.getBlockState(fr.pandoramc.content.GiantPartBlock.main(s, q));
            if (!(s.getBlock() instanceof EauBlock)) continue;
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

    private static int lumiere(Level level, Vec3 v) {
        BlockPos p = BlockPos.containing(v);
        int a = LevelRenderer.getLightColor(level, p), b = LevelRenderer.getLightColor(level, p.above());
        // Dans un bac ou un bloc plein, il ferait noir : on prend la lumière au-dessus.
        return Math.max(a & 0xFFFF, b & 0xFFFF) | Math.max(a >>> 16, b >>> 16) << 16;
    }
}

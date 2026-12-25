package fr.pandoramc.agriculture.client;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.agriculture.BacBlock;
import fr.pandoramc.agriculture.Lance;
import fr.pandoramc.agriculture.MaterielBlock;
import fr.pandoramc.agriculture.MaterielBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

/**
 * Le tuyau à eau d'un robinet : enroulé sur son crochet, ou déroulé jusqu'à la main du joueur (une corde qui pend et traîne au sol),
 * et le jet quand il arrose. Tous les joueurs autour le voient.
 */
public final class LanceRenderer {
    private static final ResourceLocation BLANC = ResourceLocation.fromNamespaceAndPath("neoforge", "white");
    private static final int NOEUDS = 40, PANS = 6;
    private static final double RAYON = 0.045;
    /** Le tuyau est vert, avec une bande claire. */
    private static final int VERT = 0xFF3F8F55, BANDE = 0xFFE6C24A;
    private static final int EAU = 0xA06FC3EA, ECUME = 0xD8E4F6FF;

    private static final class Corde {
        final Vec3[] p = new Vec3[NOEUDS], avant = new Vec3[NOEUDS];
        final int joueur;
        long heure;

        Corde(int joueur, Vec3 a, Vec3 b, long heure) {
            this.joueur = joueur;
            this.heure = heure;
            for (int i = 0; i < NOEUDS; i++) p[i] = avant[i] = a.lerp(b, i / (NOEUDS - 1.0));
        }
    }

    private static final Map<MaterielBlockEntity, Corde> CORDES = new WeakHashMap<>();

    private LanceRenderer() {}

    static void dessiner(MaterielBlockEntity be, float partiel, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        Level level = be.getLevel();
        if (!(level.getEntity(be.porteur()) instanceof Player j) || be.porteur() < 0) {
            CORDES.remove(be);
            enroule(be, ps, buffer, light, overlay);
            return;
        }
        BlockPos o = be.getBlockPos();
        Vec3 a = BacBlock.monde(be.getBlockState(), o, 11.9, 8.2, 8), b = main(j, partiel);
        Corde c = CORDES.get(be);
        long h = level.getGameTime();
        if (c == null || c.joueur != j.getId() || h - c.heure > 40 || h < c.heure) CORDES.put(be, c = new Corde(j.getId(), a, b, h));
        for (; c.heure < h; c.heure++) avancer(c, level, a, b);
        Vec3[] v = new Vec3[NOEUDS];
        for (int i = 0; i < NOEUDS; i++) v[i] = c.avant[i].lerp(c.p[i], partiel);
        v[0] = a;
        v[NOEUDS - 1] = b;
        v[NOEUDS - 2] = v[NOEUDS - 2].lerp(b, 0.3);
        TextureAtlasSprite s = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(BLANC);
        ps.pushPose();
        ps.translate(-o.getX(), -o.getY(), -o.getZ());
        tube(ps, buffer.getBuffer(Sheets.solidBlockSheet()), s, level, v);
        if (Lance.arrose(j)) jet(ps, buffer.getBuffer(Sheets.translucentCullBlockSheet()), s, j, partiel, level);
        ps.popPose();
    }

    /** Le tuyau rangé sur le crochet, derrière le robinet. */
    private static void enroule(MaterielBlockEntity be, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        ps.pushPose();
        ps.translate(0.5F, 0.5F, 0.5F);
        ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180 - be.getBlockState().getValue(MaterielBlock.FACING).toYRot()));
        ps.translate(-0.5F, -0.5F, -0.5F);
        FlaqueRenderer.modele(ps, buffer, "robinet_tuyau", light, overlay);
        ps.popPose();
    }

    /** Où le tuyau arrive : derrière la lance. */
    private static Vec3 main(Player j, float partiel) {
        if (j == Minecraft.getInstance().player && Minecraft.getInstance().options.getCameraType().isFirstPerson()) return repere(j, partiel, 0.42, -0.62, 0.35);
        return repere(j, partiel, 0.2, -0.62, 0.3);
    }

    private static Vec3 bec(Player j, float partiel) {
        if (j == Minecraft.getInstance().player && Minecraft.getInstance().options.getCameraType().isFirstPerson()) return repere(j, partiel, 0.47, -0.17, 0.9);
        return repere(j, partiel, 0.16, -0.48, 1);
    }

    /** Un point devant le joueur : à droite, en haut et en avant de ses yeux. */
    private static Vec3 repere(Player j, float partiel, double droite, double haut, double avant) {
        Vec3 f = j.getViewVector(partiel), d = Vec3.directionFromRotation(0, j.getViewYRot(partiel) + 90);
        if (j.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT) droite = -droite;
        return j.getEyePosition(partiel).add(d.scale(droite)).add(d.cross(f).scale(haut)).add(f.scale(avant));
    }

    // ---- la corde ----

    private static void avancer(Corde c, Level level, Vec3 a, Vec3 b) {
        // Un peu de mou, pour qu'il traîne au sol, sans dépasser la longueur du tuyau.
        double droit = a.distanceTo(b), pas = Math.max(droit, Math.min(droit * 1.12 + 1.2, Lance.longueur() + 2)) / (NOEUDS - 1);
        Vec3[] n = new Vec3[NOEUDS];
        for (int i = 0; i < NOEUDS; i++) {
            Vec3 v = c.p[i].subtract(c.avant[i]).scale(0.72);
            n[i] = c.p[i].add(v.lengthSqr() > 1 ? v.normalize() : v).add(0, -0.05, 0);
        }
        for (int k = 0; k < 14; k++) {
            n[0] = a;
            n[NOEUDS - 1] = b;
            for (int i = 1; i < NOEUDS; i++) {
                Vec3 d = n[i].subtract(n[i - 1]);
                double l = d.length();
                if (l < 1.0E-5) continue;
                Vec3 e = d.scale((l - pas) / l * 0.5);
                if (i > 1) n[i - 1] = n[i - 1].add(e);
                if (i < NOEUDS - 1) n[i] = n[i].subtract(e);
            }
            if (k % 5 == 3) for (int i = 1; i < NOEUDS - 1; i++) n[i] = sol(level, n[i]);
        }
        for (int i = 1; i < NOEUDS - 1; i++) n[i] = sol(level, n[i]);
        for (int i = 0; i < NOEUDS; i++) {
            c.avant[i] = c.p[i];
            c.p[i] = n[i];
        }
    }

    /** Un point dans un bloc plein remonte dessus. */
    private static Vec3 sol(Level level, Vec3 v) {
        BlockPos p = BlockPos.containing(v.x, v.y - RAYON, v.z);
        VoxelShape f = level.getBlockState(p).getCollisionShape(level, p);
        if (f.isEmpty()) return v;
        double x = v.x - p.getX(), z = v.z - p.getZ(), haut = -1;
        for (var b : f.toAabbs()) if (x >= b.minX && x <= b.maxX && z >= b.minZ && z <= b.maxZ && v.y - RAYON - p.getY() >= b.minY) haut = Math.max(haut, b.maxY);
        return haut < 0 || p.getY() + haut + RAYON <= v.y ? v : new Vec3(v.x, p.getY() + haut + RAYON, v.z);
    }

    // ---- le dessin ----

    private static void tube(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Level level, Vec3[] v) {
        Vec3[][] rond = new Vec3[NOEUDS][];
        int[] lum = new int[NOEUDS];
        Vec3 u = new Vec3(0, 1, 0);
        for (int i = 0; i < NOEUDS; i++) {
            Vec3 d = v[Math.min(NOEUDS - 1, i + 1)].subtract(v[Math.max(0, i - 1)]).normalize();
            // Le même repère se transmet d'un point au suivant : le tuyau ne vrille pas.
            u = u.subtract(d.scale(u.dot(d)));
            u = u.lengthSqr() < 1.0E-4 ? d.cross(new Vec3(1, 0, 0.3)).normalize() : u.normalize();
            Vec3 w = d.cross(u);
            rond[i] = new Vec3[PANS];
            for (int k = 0; k < PANS; k++) rond[i][k] = u.scale(Mth.cos(k * Mth.TWO_PI / PANS)).add(w.scale(Mth.sin(k * Mth.TWO_PI / PANS)));
            lum[i] = LevelRenderer.getLightColor(level, BlockPos.containing(v[i].x, v[i].y + 0.1, v[i].z));
        }
        for (int i = 1; i < NOEUDS; i++) for (int k = 0; k < PANS; k++) {
            int m = (k + 1) % PANS, couleur = k == 0 ? BANDE : VERT;
            point(ps, vc, s, v[i - 1], rond[i - 1][k], RAYON, couleur, lum[i - 1]);
            point(ps, vc, s, v[i - 1], rond[i - 1][m], RAYON, couleur, lum[i - 1]);
            point(ps, vc, s, v[i], rond[i][m], RAYON, couleur, lum[i]);
            point(ps, vc, s, v[i], rond[i][k], RAYON, couleur, lum[i]);
        }
    }

    private static void point(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vec3 c, Vec3 n, double r, int couleur, int lumiere) {
        vc.addVertex(ps.last(), (float) (c.x + n.x * r), (float) (c.y + n.y * r), (float) (c.z + n.z * r)).setColor(couleur).setUv(s.getU(0.5F), s.getV(0.5F))
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(lumiere).setNormal(ps.last(), (float) n.x, (float) n.y, (float) n.z);
    }

    /** Un jet plein près du bec, qui s'ouvre et se casse en gouttes. */
    private static void jet(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Player j, float partiel, Level level) {
        List<Vec3> l = Lance.trajet(j, partiel);
        Vec3 ecart = bec(j, partiel).subtract(l.getFirst());
        double temps = (level.getGameTime() % 24000 + partiel) * 0.045;
        int lum = LevelRenderer.getLightColor(level, BlockPos.containing(l.getLast()).above());
        for (int i = 0; i < 260; i++) {
            float hx = hasard(i, 1), hy = hasard(i, 2), hz = hasard(i, 3), ht = hasard(i, 4);
            // Plus serré au départ, pour un jet sans trou devant le bec.
            double t = Math.pow((i / 260.0 + temps) % 1, 1.5), x = t * (l.size() - 1);
            int n = Math.min(l.size() - 2, (int) x);
            // Le jet part du bec, puis rejoint la ligne du regard.
            double colle = Math.max(0, 1 - t * 1.6), large = 0.01 + 0.3 * t * t;
            Vec3 c = l.get(n).lerp(l.get(n + 1), x - n).add(ecart.scale(colle * colle)).add(hx * large, hy * large, hz * large);
            float r = (float) (0.018 + 0.022 * Math.abs(ht) + 0.018 * t);
            cube(ps, vc, s, c, r, ht > 0.35F ? ECUME : EAU, lum);
        }
    }

    private static float hasard(int i, int k) {
        return (Mth.murmurHash3Mixer(i * 7919 + k * 104729) & 0xFFFF) / 32768F - 1;
    }

    private static void cube(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vec3 c, float r, int couleur, int lum) {
        for (Direction d : Direction.values()) {
            Vec3 n = Vec3.atLowerCornerOf(d.getNormal()), u = d.getAxis() == Direction.Axis.Y ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0), w = n.cross(u);
            for (int i = 0; i < 4; i++) {
                Vec3 q = n.add(u.scale(i == 0 || i == 3 ? 1 : -1)).add(w.scale(i < 2 ? -1 : 1));
                vc.addVertex(ps.last(), (float) (c.x + q.x * r), (float) (c.y + q.y * r), (float) (c.z + q.z * r)).setColor(couleur).setUv(s.getU(0.5F), s.getV(0.5F))
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(lum).setNormal(ps.last(), (float) n.x, (float) n.y, (float) n.z);
            }
        }
    }

    // ---- le joueur ----

    /** Utiliser un objet ralentit beaucoup : avec la lance, on marche presque normalement. */
    @SubscribeEvent
    public static void onMarche(MovementInputUpdateEvent event) {
        if (!Lance.arrose(event.getEntity()) || event.getEntity().isPassenger()) return;
        event.getInput().leftImpulse *= 3.2F;
        event.getInput().forwardImpulse *= 3.2F;
    }

    /** Au bout du tuyau, on ne peut plus s'éloigner. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        LocalPlayer p = Minecraft.getInstance().player;
        MaterielBlockEntity r = p == null ? null : Lance.robinet(p.level(), p.getMainHandItem());
        if (r == null) return;
        Vec3 d = p.position().subtract(Vec3.atBottomCenterOf(r.getBlockPos()));
        double l = d.length();
        if (l <= Lance.longueur()) return;
        Vec3 n = new Vec3(d.x, 0, d.z).normalize(), v = p.getDeltaMovement();
        double dehors = v.x * n.x + v.z * n.z, tire = Math.min(0.25, (l - Lance.longueur()) * 0.3);
        p.setDeltaMovement(v.subtract(n.scale(Math.max(0, dehors) + tire)));
    }
}

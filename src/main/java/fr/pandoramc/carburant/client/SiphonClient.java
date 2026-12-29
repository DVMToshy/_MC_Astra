package fr.pandoramc.carburant.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.agriculture.BacBlock;
import fr.pandoramc.agriculture.client.BacModel;
import fr.pandoramc.carburant.BidonBlock;
import fr.pandoramc.carburant.Siphon;
import fr.pandoramc.mob.Mobs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Le siphon branché, vu et entendu par tous : la canne dans le réservoir, le robinet sur le jerrican, le tuyau entre les deux et l'essence qui coule. */
public final class SiphonClient {
    private static final ResourceLocation BLANC = ResourceLocation.fromNamespaceAndPath("neoforge", "white");
    private static final int NOEUDS = 36, PANS = 6;
    private static final double RAYON = 0.03, VUE = 64;
    /** Taille du siphon dans le monde, comme en main. */
    private static final float TAILLE = 0.62F;
    private static final int CLAIR = 0xFFCDBB86, REFLET = 0xFFE8DDB6, ESSENCE = 0xFFA85C18, ESSENCE_REFLET = 0xFFCB8233, BULLE = 0xFFEBCB8C;
    /** Agrandissement des épaves (content/blocks, « echelle »). */
    private static final double EPAVE = 2.5;
    /** Dans le modèle siphon_tete, en pixels : le bas de la poire, et le point de la canne au ras de la goulotte. */
    private static final Vec3 BAS = new Vec3(8, -1, 8), RAS = new Vec3(8 - 3.4 * Math.sqrt(0.5), 8.6 + 3.4 * Math.sqrt(0.5), 8);

    /** Un tuyau qui pend. */
    private static final class Corde {
        final Vec3[] p = new Vec3[NOEUDS], avant = new Vec3[NOEUDS];
        long heure;

        Corde(Vec3 a, Vec3 b, long heure) {
            this.heure = heure;
            for (int i = 0; i < NOEUDS; i++) p[i] = avant[i] = a.lerp(b, i / (NOEUDS - 1.0));
        }
    }

    /** Un bout de tuyau : où il arrive, et vers où il sort. */
    private record Bout(Vec3 p, Vec3 sens) {}

    private static final Map<Object, Corde> CORDES = new HashMap<>();
    private static final Map<BlockPos, Coule> SONS = new HashMap<>();

    private SiphonClient() {}

    public static void init() {
        Siphon.recevoir = e -> Siphon.vu = e;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Siphon.vu = Siphon.Etat.VIDE;
        CORDES.clear();
        SONS.clear();
    }

    // ---- le son ----

    /** L'essence qui tombe dans le jerrican : de plus en plus aigu quand il se remplit. */
    private static final class Coule extends AbstractTickableSoundInstance {
        private final BlockPos bidon;

        Coule(BlockPos bidon) {
            super(Mobs.SIPHON_COULE.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.bidon = bidon;
            looping = true;
            delay = 0;
            volume = 0.05F;
            x = bidon.getX() + 0.5;
            y = bidon.getY() + 0.5;
            z = bidon.getZ() + 0.5;
        }

        @Override
        public void tick() {
            Level level = Minecraft.getInstance().level;
            boolean coule = level != null && Siphon.vu.liens().stream().anyMatch(l -> l.actif() && l.bidon().equals(bidon));
            BlockState s = coule ? level.getBlockState(bidon) : null;
            volume = Mth.clamp(volume + (coule ? 0.08F : -0.2F), 0, 0.9F);
            if (s != null && s.getBlock() instanceof BidonBlock) pitch = 0.88F + 0.013F * s.getValue(BidonBlock.LITRES);
            if (!coule && volume <= 0) stop();
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        SONS.values().removeIf(s -> s.isStopped() || !mc.getSoundManager().isActive(s));
        for (Siphon.Lien l : Siphon.vu.liens()) {
            if (!l.actif() || SONS.containsKey(l.bidon()) || mc.player.distanceToSqr(Vec3.atCenterOf(l.bidon())) > 20 * 20) continue;
            Coule c = new Coule(l.bidon());
            SONS.put(l.bidon(), c);
            mc.getSoundManager().play(c);
        }
    }

    // ---- le dessin ----

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Siphon.Etat etat = Siphon.vu;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || etat.liens().isEmpty() && etat.prises().isEmpty()) {
            CORDES.clear();
            return;
        }
        float partiel = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = event.getPoseStack();
        Set<Object> vus = new HashSet<>();
        ps.pushPose();
        ps.translate(-camera.x, -camera.y, -camera.z);
        for (Siphon.Lien l : etat.liens()) {
            if (camera.distanceToSqr(Vec3.atCenterOf(l.bidon())) > VUE * VUE) continue;
            Bout a = accroche(ps, buffers, mc.level, l.bidon()), b = accroche(ps, buffers, mc.level, l.epave());
            if (a == null || b == null) continue;
            vus.add(l.bidon());
            tuyau(ps, buffers, mc.level, l.bidon(), a, b, partiel, l.actif());
        }
        for (Siphon.Prise p : etat.prises()) {
            if (camera.distanceToSqr(Vec3.atCenterOf(p.pos())) > VUE * VUE || !(mc.level.getEntity(p.joueur()) instanceof Player j)) continue;
            Bout a = accroche(ps, buffers, mc.level, p.pos());
            if (a == null) continue;
            vus.add(p.joueur());
            tuyau(ps, buffers, mc.level, p.joueur(), a, new Bout(main(j, partiel), premiere(j) ? j.getViewVector(partiel) : new Vec3(0, -1, 0)), partiel, false);
        }
        CORDES.keySet().retainAll(vus);
        ps.popPose();
        buffers.endBatch(Sheets.solidBlockSheet());
        buffers.endBatch(Sheets.cutoutBlockSheet());
    }

    /** Dessine le robinet sur un jerrican ou la canne dans un réservoir, et rend le point où le tuyau s'y attache. */
    @Nullable
    private static Bout accroche(PoseStack ps, MultiBufferSource buffers, Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) return null;
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof BidonBlock) {
            // Le goulot du jerrican : content/blocks/jerrican_*_vide.
            Vec3 g = BacBlock.monde(s, pos, 10.6, 11.2, 8.3);
            float tour = -s.getValue(BacBlock.FACING).toYRot() + 180;
            modele(ps, buffers, level, "siphon_robinet", g, new Quaternionf().rotateY(tour * Mth.DEG_TO_RAD), new Vec3(8, 0.4, 8), g.add(0, 0.2, 0));
            return new Bout(g.add(0, 2.5 * TAILLE / 16, 0), new Vec3(0, 1, 0));
        }
        Siphon.Reservoir r = Siphon.reservoir(s);
        if (r == null) return null;
        Vec3 o = BacBlock.monde(s, BlockPos.ZERO, 8, 0, 8);
        Vec3 g = BacBlock.monde(s, pos, 8 + (r.x() - 8) * EPAVE, r.y() * EPAVE, 8 + (r.z() - 8) * EPAVE);
        // La canne entre par le côté opposé à la charnière de la trappe ; la poire pend dessous.
        Vec3 entre = BacBlock.monde(s, BlockPos.ZERO, 8 + (r.dessus() ? -0.1 : -0.75) * 16, (r.dessus() ? -1 : -0.12) * 16, 8 + (r.dessus() ? 0.6 : 1) * 16).subtract(o).normalize();
        Vec3 cote = new Vec3(0, 1, 0).cross(entre).normalize(), sous = cote.cross(entre);
        double k = Math.sqrt(0.5);
        // Colonnes : où vont les axes x, y et z du modèle (la canne y est coudée à 45° vers -x).
        Vec3 x = entre.add(sous).scale(-k), y = entre.subtract(sous).scale(k);
        Quaternionf q = new Quaternionf().setFromNormalized(new Matrix3f(vec(x), vec(y), vec(cote)));
        Vec3 bas = g.add(y.scale((BAS.y - RAS.y) * TAILLE / 16)).add(x.scale((BAS.x - RAS.x) * TAILLE / 16));
        modele(ps, buffers, level, "siphon_tete", g, q, RAS, bas);
        return new Bout(bas, y.scale(-1));
    }

    private static Vector3f vec(Vec3 v) {
        return v.toVector3f();
    }

    /** Un modèle de content/cultures : son point « pivot » (pixels) arrive en p. */
    private static void modele(PoseStack ps, MultiBufferSource buffers, Level level, String nom, Vec3 p, Quaternionf q, Vec3 pivot, Vec3 jour) {
        BakedModel m = BacModel.modele(nom);
        if (m == null) return;
        ps.pushPose();
        ps.translate(p.x, p.y, p.z);
        ps.mulPose(q);
        ps.scale(TAILLE, TAILLE, TAILLE);
        ps.translate(-pivot.x / 16, -pivot.y / 16, -pivot.z / 16);
        Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), null, m, 1, 1, 1,
                LevelRenderer.getLightColor(level, BlockPos.containing(jour)), OverlayTexture.NO_OVERLAY);
        ps.popPose();
    }

    private static boolean premiere(Player j) {
        return j == Minecraft.getInstance().player && Minecraft.getInstance().options.getCameraType().isFirstPerson();
    }

    /** Le bas du siphon tenu en main ; à la première personne, juste sous l'écran. */
    private static Vec3 main(Player j, float partiel) {
        boolean moi = premiere(j);
        double droite = moi ? 0.42 : 0.3, haut = moi ? -0.72 : -0.85, avant = moi ? 0.6 : 0.35;
        if (j.getMainArm() == HumanoidArm.LEFT) droite = -droite;
        Vec3 d = Vec3.directionFromRotation(0, (moi ? j.getViewYRot(partiel) : Mth.rotLerp(partiel, j.yBodyRotO, j.yBodyRot)) + 90);
        Vec3 f = moi ? j.getViewVector(partiel) : Vec3.directionFromRotation(0, Mth.rotLerp(partiel, j.yBodyRotO, j.yBodyRot));
        return j.getEyePosition(partiel).add(d.scale(droite)).add((moi ? d.cross(f) : new Vec3(0, 1, 0)).scale(haut)).add(f.scale(avant));
    }

    private static void tuyau(PoseStack ps, MultiBufferSource buffers, Level level, Object cle, Bout a, Bout b, float partiel, boolean coule) {
        Corde c = CORDES.get(cle);
        long h = level.getGameTime();
        if (c == null || h - c.heure > 40 || h < c.heure) {
            CORDES.put(cle, c = new Corde(a.p, b.p, h));
            // Il apparaît déjà posé.
            for (int i = 0; i < 40; i++) avancer(c, level, a, b);
        }
        for (; c.heure < h; c.heure++) avancer(c, level, a, b);
        Vec3[] v = new Vec3[NOEUDS];
        for (int i = 0; i < NOEUDS; i++) v[i] = c.avant[i].lerp(c.p[i], partiel);
        v[0] = a.p;
        v[NOEUDS - 1] = b.p;
        dessiner(ps, buffers.getBuffer(Sheets.solidBlockSheet()), Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(BLANC), level, v, coule, h % 24000 + partiel);
    }

    private static void avancer(Corde c, Level level, Bout a, Bout b) {
        double pas = (a.p.distanceTo(b.p) * 1.1 + 0.45) / (NOEUDS - 1);
        Vec3[] n = new Vec3[NOEUDS];
        for (int i = 0; i < NOEUDS; i++) {
            Vec3 v = c.p[i].subtract(c.avant[i]).scale(0.7);
            n[i] = c.p[i].add(v.lengthSqr() > 1 ? v.normalize() : v).add(0, -0.04, 0);
        }
        for (int k = 0; k < 14; k++) {
            // Les deux premiers points suivent l'embout : le tuyau n'y fait pas de pli.
            for (int i = 0; i < 2; i++) {
                n[i] = a.p.add(a.sens.scale(pas * i));
                n[NOEUDS - 1 - i] = b.p.add(b.sens.scale(pas * i));
            }
            for (int i = 1; i < NOEUDS; i++) {
                Vec3 d = n[i].subtract(n[i - 1]);
                double l = d.length();
                if (l < 1.0E-5) continue;
                Vec3 e = d.scale((l - pas) / l * 0.5);
                n[i - 1] = n[i - 1].add(e);
                n[i] = n[i].subtract(e);
            }
            // Un tuyau est raide : il fait des courbes, pas des angles.
            for (int i = 2; i < NOEUDS - 2; i++) n[i] = n[i].lerp(n[i - 1].add(n[i + 1]).scale(0.5), 0.25);
            if (k % 5 == 3) for (int i = 4; i < NOEUDS - 4; i++) n[i] = sol(level, n[i]);
        }
        for (int i = 4; i < NOEUDS - 4; i++) n[i] = sol(level, n[i]);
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

    private static void dessiner(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Level level, Vec3[] v, boolean coule, float temps) {
        Vec3[][] rond = new Vec3[NOEUDS][PANS];
        int[] lum = new int[NOEUDS];
        Vec3 u = new Vec3(0, 1, 0);
        for (int i = 0; i < NOEUDS; i++) {
            Vec3 d = v[Math.min(NOEUDS - 1, i + 1)].subtract(v[Math.max(0, i - 1)]).normalize();
            u = u.subtract(d.scale(u.dot(d)));
            u = u.lengthSqr() < 1.0E-4 ? d.cross(new Vec3(1, 0, 0.3)).normalize() : u.normalize();
            Vec3 w = d.cross(u);
            for (int k = 0; k < PANS; k++) rond[i][k] = u.scale(Mth.cos(k * Mth.TWO_PI / PANS)).add(w.scale(Mth.sin(k * Mth.TWO_PI / PANS)));
            lum[i] = LevelRenderer.getLightColor(level, BlockPos.containing(v[i].x, v[i].y + 0.1, v[i].z));
        }
        for (int i = 1; i < NOEUDS; i++) {
            // Les bulles descendent de l'épave (dernier point) vers le jerrican (premier point).
            int bulle = Mth.murmurHash3Mixer((i + (int) (temps * 0.7F)) * 7919) & 7;
            for (int k = 0; k < PANS; k++) {
                int m = (k + 1) % PANS, couleur = !coule ? (k == 0 ? REFLET : CLAIR) : bulle == k ? BULLE : k == 0 ? ESSENCE_REFLET : ESSENCE;
                point(ps, vc, s, v[i - 1], rond[i - 1][k], couleur, lum[i - 1]);
                point(ps, vc, s, v[i - 1], rond[i - 1][m], couleur, lum[i - 1]);
                point(ps, vc, s, v[i], rond[i][m], couleur, lum[i]);
                point(ps, vc, s, v[i], rond[i][k], couleur, lum[i]);
            }
        }
    }

    private static void point(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vec3 c, Vec3 n, int couleur, int lumiere) {
        vc.addVertex(ps.last(), (float) (c.x + n.x * RAYON), (float) (c.y + n.y * RAYON), (float) (c.z + n.z * RAYON)).setColor(couleur).setUv(s.getU(0.5F), s.getV(0.5F))
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(lumiere).setNormal(ps.last(), (float) n.x, (float) n.y, (float) n.z);
    }
}

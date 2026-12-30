package fr.pandoramc.carburant.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Le siphon branché, vu et entendu par tous : la canne dans le réservoir, le robinet sur le jerrican, le tuyau entre les deux et l'essence qui coule. */
public final class SiphonClient {
    private static final ResourceLocation BLANC = ResourceLocation.fromNamespaceAndPath("neoforge", "white");
    /** Pans du tuyau, et anneaux dessinés entre deux points de la corde. */
    private static final int PANS = 8, FIN = 3;
    private static final double RAYON = 0.031, VUE = 64;
    /** Vitesse de l'essence, en blocs par tick. */
    private static final double VITESSE = 0.085;
    /** Taille du siphon dans le monde, comme en main. */
    private static final float TAILLE = 0.62F;
    /** Le plastique jauni (à moitié transparent), l'intérieur vide, l'essence et ses bulles. */
    private static final int PLASTIQUE = 0xE6D9A6, CREUX = 0x7A6A42, ESSENCE = 0x8A420C, DESSUS = 0xB0621A, BULLE = 0xDDB26C;
    /** Agrandissement des épaves (content/blocks, « echelle »). */
    private static final double EPAVE = 2.5;
    /** Dans le modèle siphon_tete, en pixels : le bas de la poire, et le point de la canne au ras de la goulotte. */
    private static final Vec3 BAS = new Vec3(8, -1, 8), RAS = new Vec3(8 - 3.4 * Math.sqrt(0.5), 8.6 + 3.4 * Math.sqrt(0.5), 8);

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
            tuyau(ps, buffers, mc.level, l.bidon(), l.bidon(), l.epave(), a, b, partiel, l);
        }
        for (Siphon.Prise p : etat.prises()) {
            if (camera.distanceToSqr(Vec3.atCenterOf(p.pos())) > VUE * VUE || !(mc.level.getEntity(p.joueur()) instanceof Player j)) continue;
            Bout a = accroche(ps, buffers, mc.level, p.pos());
            if (a == null) continue;
            vus.add(p.joueur());
            tuyau(ps, buffers, mc.level, p.joueur(), p.pos(), p.joueur(), a, new Bout(main(j, partiel), premiere(j) ? j.getViewVector(partiel) : new Vec3(0, -1, 0)), partiel, null);
        }
        CORDES.keySet().retainAll(vus);
        ps.popPose();
        buffers.endBatch(Sheets.solidBlockSheet());
        buffers.endBatch(Sheets.cutoutBlockSheet());
        buffers.endBatch(Sheets.translucentCullBlockSheet());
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

    // ---- le tuyau ----

    private static double[] t(Vec3 v) {
        return new double[] {v.x, v.y, v.z};
    }

    /** a : le bout accroché en premier (« debut »), b : l'autre. lien = null si b est dans une main. */
    private static void tuyau(PoseStack ps, MultiBufferSource buffers, Level level, Object cle, Object debut, Object fin, Bout a, Bout b, float partiel, Siphon.Lien lien) {
        Corde c = CORDES.get(cle);
        long h = level.getGameTime();
        double d = a.p.distanceTo(b.p), voulue = lien == null ? d * 1.12 + 0.25 : d * 1.22 + 0.7;
        // À la sortie du robinet, le tuyau penche déjà vers l'autre bout.
        Bout x = penche(a, b), y = penche(b, a);
        if (c == null && lien != null) c = reprendre(debut, fin);
        if (c == null || h - c.heure > 40 || h < c.heure) {
            c = new Corde(t(a.p), t(b.p), Math.max(d * 1.05, voulue - 0.5), RAYON);
            c.debut = debut;
            c.fin = fin;
            c.heure = h;
            // Un siphon déjà branché quand on arrive est déjà posé, et déjà plein.
            if (lien != null) for (int i = 0; i < 60; i++) c.avancer(t(x.p), t(x.sens), t(y.p), t(y.sens), voulue, decor(level, c));
            if (lien != null && lien.actif()) c.front = 0;
        }
        CORDES.put(cle, c);
        for (; c.heure < h; c.heure++) {
            Corde.Decor decor = decor(level, c);
            c.avancer(t(x.p), t(x.sens), t(y.p), t(y.sens), voulue, decor);
            c.couleAvant = c.coule;
            if (lien == null) continue;
            double pas = VITESSE / c.longueur;
            if (lien.actif()) {
                c.queue = 1;
                c.front = Math.max(0, c.front - pas);
                c.coule += VITESSE;
            } else if (!plein(level, lien.bidon())) {
                // Réservoir vide : l'air suit la dernière goutte.
                c.queue = Math.max(0, c.queue - pas);
                if (c.queue > c.front) c.coule += VITESSE;
            }
        }
        dessiner(ps, buffers, level, c, a.p, b.p, partiel);
    }

    private static boolean plein(Level level, BlockPos bidon) {
        BlockState s = level.getBlockState(bidon);
        return s.getBlock() instanceof BidonBlock && s.getValue(BidonBlock.LITRES) >= fr.pandoramc.carburant.Pompage.JERRICAN;
    }

    private static Bout penche(Bout a, Bout b) {
        if (a.sens.y < 0.5) return a;
        Vec3 v = new Vec3(b.p.x - a.p.x, 0, b.p.z - a.p.z);
        return v.lengthSqr() < 1.0E-4 ? a : new Bout(a.p, a.sens.add(v.normalize().scale(0.6)).normalize());
    }

    /** On vient de brancher le deuxième bout : le tuyau que le joueur tenait reste où il est, au lieu d'en faire apparaître un autre. */
    @Nullable
    private static Corde reprendre(Object debut, Object fin) {
        for (Map.Entry<Object, Corde> e : CORDES.entrySet()) {
            Corde c = e.getValue();
            if (!(e.getKey() instanceof Integer) || !c.debut.equals(debut) && !c.debut.equals(fin)) continue;
            if (c.debut.equals(fin)) c.retourner();
            CORDES.remove(e.getKey());
            c.debut = debut;
            c.fin = fin;
            c.calme = 0;
            return c;
        }
        return null;
    }

    /** Les blocs et les joueurs autour de la corde, relus à chaque tick. */
    private static Corde.Decor decor(Level level, Corde c) {
        Map<BlockPos, List<AABB>> blocs = new HashMap<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        AABB tour = new AABB(c.p[0][0], c.p[0][1], c.p[0][2], c.p[Corde.N - 1][0], c.p[Corde.N - 1][1], c.p[Corde.N - 1][2]).inflate(2);
        List<AABB> pieds = new ArrayList<>();
        for (Player j : level.players()) {
            if (j.isSpectator() || !j.getBoundingBox().intersects(tour)) continue;
            AABB b = j.getBoundingBox();
            pieds.add(new AABB(b.minX + 0.1, b.minY, b.minZ + 0.1, b.maxX - 0.1, b.minY + 0.35, b.maxZ - 0.1));
            // On marche dedans : il se remet à bouger.
            if (j.getDeltaMovement().horizontalDistanceSqr() > 1.0E-4 || j.xo != j.getX() || j.zo != j.getZ()) c.calme = 0;
        }
        return (p, r) -> {
            boolean touche = false;
            for (AABB b : pieds) pousser(p, r, b);
            // Le bloc où il est, et celui juste dessous.
            for (int i = 0; i < 2; i++) {
                m.set(p[0], p[1] - i * r * 1.5, p[2]);
                List<AABB> l = blocs.get(m);
                if (l == null) {
                    BlockPos q = m.immutable();
                    l = level.getBlockState(q).getCollisionShape(level, q).toAabbs().stream().map(b -> b.move(q)).toList();
                    blocs.put(q, l);
                }
                for (AABB b : l) touche |= sortir(p, r, b, l);
            }
            return touche;
        };
    }

    /** Un pied bouscule le tuyau de côté, sans le tendre : trop tendu, il passe dessous. */
    private static void pousser(double[] p, double r, AABB b) {
        double x = p[0] - (b.minX + b.maxX) / 2, z = p[2] - (b.minZ + b.maxZ) / 2, l = Math.sqrt(x * x + z * z), trop = b.getXsize() / 2 + r - l;
        if (trop <= 0 || l < 1.0E-4 || p[1] > b.maxY || p[1] < b.minY - 0.1) return;
        p[0] += x / l * trop * 0.2;
        p[2] += z / l * trop * 0.2;
    }

    /** Sort p de la boîte b (grossie de r) par la face la plus proche qui ne donne pas dans une autre boîte. */
    private static boolean sortir(double[] p, double r, AABB b, List<AABB> autres) {
        double[] e = {p[0] - b.minX + r, b.maxX + r - p[0], p[1] - b.minY + r, b.maxY + r - p[1], p[2] - b.minZ + r, b.maxZ + r - p[2]};
        for (double v : e) if (v <= 0) return false;
        int mieux = -1;
        for (int i = 0; i < 6; i++) {
            if (mieux >= 0 && e[i] >= e[mieux]) continue;
            double x = p[0], y = p[1], z = p[2], v = i % 2 == 0 ? -e[i] : e[i];
            if (i < 2) x += v;
            else if (i < 4) y += v;
            else z += v;
            boolean libre = true;
            for (AABB o : autres) if (o != b && o.contains(x, y, z)) {
                libre = false;
                break;
            }
            if (libre) mieux = i;
        }
        if (mieux < 0) mieux = 3;
        p[mieux / 2] += mieux % 2 == 0 ? -e[mieux] : e[mieux];
        return true;
    }

    /** Un nombre au hasard, toujours le même pour ce n, de 0 à 1. */
    private static float hasard(int n) {
        return (Mth.murmurHash3Mixer(n * 7919 + 17) & 1023) / 1023F;
    }

    /** Bulle à cette distance du jerrican : 0 = aucune, 1 = le milieu d'une grosse bulle. */
    private static float bulle(double s, double coule) {
        double v = (s + coule) / 0.26;
        int n = Mth.floor(v);
        float taille = 0.08F + 0.2F * hasard(n + 5000), milieu = 0.28F + 0.44F * hasard(n + 9000);
        return hasard(n) < 0.45F ? 0 : (float) Math.max(0, 1 - Math.abs(v - n - milieu) / taille);
    }

    private static int teinte(int c, float k) {
        return FastColor.ARGB32.color(255, Math.min(255, (int) ((c >> 16 & 255) * k)), Math.min(255, (int) ((c >> 8 & 255) * k)), Math.min(255, (int) ((c & 255) * k)));
    }

    private static void dessiner(PoseStack ps, MultiBufferSource buffers, Level level, Corde c, Vec3 a, Vec3 b, float partiel) {
        int nb = (Corde.N - 1) * FIN + 1;
        Vec3[] v = new Vec3[Corde.N], q = new Vec3[nb];
        for (int i = 0; i < Corde.N; i++) v[i] = new Vec3(Mth.lerp(partiel, c.avant[i][0], c.p[i][0]), Mth.lerp(partiel, c.avant[i][1], c.p[i][1]), Mth.lerp(partiel, c.avant[i][2], c.p[i][2]));
        // Les bouts suivent exactement la main et les embouts, sans saut.
        Vec3 da = a.subtract(v[0]), db = b.subtract(v[Corde.N - 1]);
        for (int i = 0; i < 6; i++) {
            double k = 1 - i / 6.0;
            v[i] = v[i].add(da.scale(k * k));
            v[Corde.N - 1 - i] = v[Corde.N - 1 - i].add(db.scale(k * k));
        }
        for (int i = 0; i < nb; i++) {
            int n = Math.min(i / FIN, Corde.N - 2);
            float u = (i - n * FIN) / (float) FIN;
            Vec3 o = v[Math.max(0, n - 1)], e = v[n], f = v[n + 1], g = v[Math.min(Corde.N - 1, n + 2)];
            q[i] = new Vec3(Mth.catmullrom(u, (float) (o.x - e.x), 0, (float) (f.x - e.x), (float) (g.x - e.x)) + e.x,
                    Mth.catmullrom(u, (float) (o.y - e.y), 0, (float) (f.y - e.y), (float) (g.y - e.y)) + e.y,
                    Mth.catmullrom(u, (float) (o.z - e.z), 0, (float) (f.z - e.z), (float) (g.z - e.z)) + e.z);
        }
        Vec3[][] rond = new Vec3[nb][PANS];
        int[] lum = new int[nb];
        Vec3 h = new Vec3(0, 1, 0);
        for (int i = 0; i < nb; i++) {
            Vec3 s = q[Math.min(nb - 1, i + 1)].subtract(q[Math.max(0, i - 1)]).normalize();
            h = h.subtract(s.scale(h.dot(s)));
            h = h.lengthSqr() < 1.0E-4 ? s.cross(new Vec3(1, 0, 0.3)).normalize() : h.normalize();
            Vec3 w = s.cross(h);
            for (int k = 0; k < PANS; k++) rond[i][k] = h.scale(Mth.cos(k * Mth.TWO_PI / PANS)).add(w.scale(Mth.sin(k * Mth.TWO_PI / PANS)));
            lum[i] = i % FIN == 0 || i == 0 ? LevelRenderer.getLightColor(level, BlockPos.containing(q[i].x, q[i].y + 0.1, q[i].z)) : lum[i - 1];
        }
        TextureAtlasSprite blanc = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(BLANC);
        double coule = Mth.lerp(partiel, c.couleAvant, c.coule), anneau = c.longueur / (nb - 1);
        VertexConsumer vc = buffers.getBuffer(Sheets.solidBlockSheet());
        // L'intérieur : l'essence et ses bulles d'air, ou le creux du tuyau.
        double[] rayon = new double[nb];
        float[] air = new float[nb];
        boolean[] plein = new boolean[nb];
        for (int i = 0; i < nb; i++) {
            double s = i / (nb - 1.0);
            plein[i] = s >= c.front && s <= c.queue && c.front < c.queue;
            air[i] = plein[i] ? bulle(i * anneau, coule) : 0;
            rayon[i] = RAYON * (plein[i] ? 0.8 - 0.16 * air[i] : 0.6);
        }
        for (int i = 1; i < nb; i++) for (int k = 0; k < PANS; k++) {
            int m = (k + 1) % PANS;
            float haut = (float) (rond[i][k].y + rond[i][m].y) / 2, g = 0.93F + 0.14F * hasard(i * PANS + k);
            int couleur = !plein[i] ? teinte(CREUX, g) : air[i] > 0.35F && haut > -0.2F ? teinte(BULLE, g) : teinte(haut > 0.55F ? DESSUS : ESSENCE, g);
            face(ps, vc, blanc, q, rond, rayon, lum, i, k, m, couleur);
        }
        // Le plastique, à moitié transparent : plus clair dessus, avec un peu de grain et de crasse.
        vc = buffers.getBuffer(Sheets.translucentCullBlockSheet());
        Arrays.fill(rayon, RAYON);
        for (int i = 1; i < nb; i++) {
            float crasse = 0.86F + 0.14F * hasard(i / 4 + 900);
            for (int k = 0; k < PANS; k++) {
                int m = (k + 1) % PANS;
                float haut = (float) (rond[i][k].y + rond[i][m].y) / 2;
                int alpha = haut > 0.8F ? 96 : 44;
                face(ps, vc, blanc, q, rond, rayon, lum, i, k, m, teinte(PLASTIQUE, crasse * (0.94F + 0.1F * hasard(i * PANS + k + 77))) & 0xFFFFFF | alpha << 24);
            }
        }
    }

    private static void face(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vec3[] q, Vec3[][] rond, double[] rayon, int[] lum, int i, int k, int m, int couleur) {
        point(ps, vc, s, q[i - 1], rond[i - 1][k], rayon[i - 1], couleur, lum[i - 1]);
        point(ps, vc, s, q[i - 1], rond[i - 1][m], rayon[i - 1], couleur, lum[i - 1]);
        point(ps, vc, s, q[i], rond[i][m], rayon[i], couleur, lum[i]);
        point(ps, vc, s, q[i], rond[i][k], rayon[i], couleur, lum[i]);
    }

    private static void point(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vec3 c, Vec3 n, double r, int couleur, int lumiere) {
        vc.addVertex(ps.last(), (float) (c.x + n.x * r), (float) (c.y + n.y * r), (float) (c.z + n.z * r)).setColor(couleur).setUv(s.getU(0.5F), s.getV(0.5F))
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(lumiere).setNormal(ps.last(), (float) n.x, (float) n.y, (float) n.z);
    }
}

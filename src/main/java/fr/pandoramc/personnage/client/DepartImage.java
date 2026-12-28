package fr.pandoramc.personnage.client;

import java.io.IOException;
import java.util.List;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.accueil.client.Photo;
import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.blessures.client.BlessurePeinture;
import fr.pandoramc.personnage.Questions;
import fr.pandoramc.station.CharacterLook;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Image d'un départ : un décor préparé à l'avance (assets/pandoramc/personnage/depart), où l'ombre du personnage est déjà
 * posée, et le personnage du joueur dessiné par-dessus avec la même caméra, la même pose et les mêmes lumières.
 */
final class DepartImage {
    /** Taille d'une image, en pixels de maquette. */
    static final float W = 400, H = 520;
    private static final int RES = CharacterLook.RES;

    /** Lumière à un endroit du décor (en blocs), avec sa couleur : 1 = la couleur exacte du skin. */
    private record Lampe(float x, float y, float z, float r, float v, float b) {}

    /**
     * @param camera position de la caméra, point visé
     * @param place  pieds du personnage debout, et de combien il tourne (degrés)
     * @param membres rotations x, y, z de la tête, des bras droit et gauche, des jambes droite et gauche
     * @param genoux pli des genoux droit et gauche
     * @param souffle rythme et ampleur de la respiration
     */
    private record Scene(String nom, float[] camera, float fov, float[] place, float[][] membres, float[] genoux, float[] souffle,
                         float[] fond, List<Lampe> lampes, boolean blesse) {}

    private static final List<Scene> SCENES = List.of(
            // assis au coin du feu, avec d'autres survivants
            new Scene("sur", new float[] {0.05F, 1.5F, 4.6F, 0.05F, 0.6F, 0}, 40, new float[] {0.6F, -0.2F, -0.42F, -22},
                    new float[][] {{0.1F, 0.12F, 0}, {-1.05F, -0.25F, 0}, {-0.95F, 0.3F, 0}, {-1.2F, 0.12F, 0}, {-1.3F, -0.14F, 0}},
                    new float[] {1.15F, 1.05F}, new float[] {0.0014F, 0.02F}, new float[] {0.25F, 0.18F, 0.20F},
                    List.of(new Lampe(-0.8F, 0.8F, 0.7F, 0.92F, 0.60F, 0.35F), new Lampe(-0.6F, 1.9F, 2.6F, 0.44F, 0.30F, 0.20F),
                            new Lampe(1.9F, 2.1F, -1.8F, 0.35F, 0.24F, 0.12F)), false),
            // debout sur une route perdue dans la brume, des loups derrière lui
            new Scene("complique", new float[] {0, 1.5F, 5.6F, 0, 0.72F, 0}, 40, new float[] {0.05F, 0, 0, 24},
                    new float[][] {{0.02F, 0.75F, 0}, {0.12F, 0, 0.12F}, {-0.9F, 0.45F, -0.1F}, {0.28F, 0, 0.03F}, {-0.3F, 0, -0.03F}},
                    new float[] {0.25F, 0.1F}, new float[] {0.0022F, 0.025F}, new float[] {0.40F, 0.43F, 0.46F},
                    List.of(new Lampe(-14, 30, 16, 0.34F, 0.36F, 0.38F), new Lampe(0, 3, 12, 0.14F, 0.15F, 0.16F)), false),
            // effondré contre un mur, blessé, et il n'est pas seul
            new Scene("hardcore", new float[] {-0.25F, 1.45F, 4.2F, -0.02F, 0.34F, 0}, 42, new float[] {0.35F, -0.6F, -0.72F, -14},
                    new float[][] {{0.32F, -0.28F, 0.16F}, {-0.55F, -0.75F, 0}, {-0.1F, 0, -0.35F}, {-1.5F, 0.14F, 0}, {-0.95F, -0.12F, 0}},
                    new float[] {0.05F, 1.25F}, new float[] {0.0042F, 0.035F}, new float[] {0.13F, 0.07F, 0.07F},
                    List.of(new Lampe(-1.6F, 2.6F, -3.6F, 1.1F, 0.16F, 0.10F), new Lampe(1.6F, 2.2F, 3, 0.62F, 0.50F, 0.41F)), true));

    /** Coupures, morsure et bleus du départ hardcore : toujours les mêmes, l'image n'annonce pas les vraies blessures. */
    private static final List<Blessure> PLAIES = List.of(
            new Blessure(Blessure.COUPURE, 2, Impact.TETE, Impact.DEVANT, 0.78F, 0.38F, 11, 0, true, 0),
            new Blessure(Blessure.BLEU, 2, Impact.TETE, Impact.DEVANT, 0.2F, 0.72F, 12, 0, false, 0),
            new Blessure(Blessure.MORSURE, 3, Impact.CORPS, Impact.DEVANT, 0.42F, 0.6F, 13, 0, true, 0),
            new Blessure(Blessure.COUPURE, 3, Impact.BRAS_GAUCHE, Impact.DEVANT, 0.5F, 0.45F, 14, 0, true, 0),
            new Blessure(Blessure.COUPURE, 3, Impact.JAMBE_GAUCHE, Impact.DEVANT, 0.5F, 0.3F, 15, 0, true, 0));

    private final Scene scene;
    private final ResourceLocation decorId, skinId;
    private @Nullable Photo decor;
    private @Nullable DynamicTexture skin;
    private boolean slim;
    /** De 0 à 1 : l'image avance un peu quand la souris passe dessus. */
    private float zoom;
    private long avant = Util.getMillis();

    DepartImage(int depart) {
        scene = SCENES.get(depart);
        decorId = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_depart_" + scene.nom);
        skinId = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_depart_" + scene.nom + "_moi");
    }

    /** Prépare le personnage, dans les habits de sa voie ({@code null} : habits simples). */
    void prendre(CharacterLook look, @Nullable Questions.Voie voie) {
        var textures = Minecraft.getInstance().getTextureManager();
        if (decor == null) {
            try {
                decor = Photo.lire(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage/depart/" + scene.nom + ".jpg"));
                textures.register(decorId, decor);
            } catch (IOException e) {
                PandoraMC.LOGGER.error("Décor du départ illisible : {}", scene.nom, e);
            }
        }
        if (skin == null) {
            skin = new DynamicTexture(new NativeImage(RES, RES, true));
            textures.register(skinId, skin);
        }
        slim = look.slim;
        int haut = voie == null ? 0x5D6B45 : Famille.couleur(voie.haut()), bas = voie == null ? 0x3B3F4A : Famille.couleur(voie.bas());
        int[] px = Famille.habiller(look.paint(), slim, haut, bas, false, voie != null && voie.tablier());
        if (scene.blesse) BlessurePeinture.peindre(px, RES, slim, PLAIES);
        NativeImage image = skin.getPixels();
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            image.setPixelRGBA(i % RES, i / RES, (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF));
        }
        skin.upload();
    }

    void fermer() {
        var textures = Minecraft.getInstance().getTextureManager();
        if (decor != null) textures.release(decorId);
        if (skin != null) textures.release(skinId);
        decor = null;
        skin = null;
    }

    /** Dessine l'image dans la case (x, y, W, h) aux coins arrondis ; si la case est moins haute, le haut est coupé. */
    void dessiner(GuiGraphics g, float x, float y, float h, float rayon, PlayerModel<LivingEntity> modele, boolean dessus) {
        long t = Util.getMillis();
        zoom = Mth.lerp(1 - (float) Math.exp(-(t - avant) / 110.0), zoom, dessus ? 1 : 0);
        avant = t;
        if (decor == null || skin == null) return;
        g.flush();
        // L'image entière, agrandie autour du personnage, dépasse de la case.
        float e = 1 + 0.045F * zoom, iw = W * e, ih = H * e, ix = x - (iw - W) / 2, iy = y + h - H - (ih - H) * 0.45F;
        fond(g, x, y, h, rayon, ix, iy, iw, ih);

        Matrix4f ecran = g.pose().last().pose();
        Vector3f a = ecran.transformPosition(new Vector3f(x, y, 0)), b = ecran.transformPosition(new Vector3f(x + W, y + h, 0));
        Vector3f c = ecran.transformPosition(new Vector3f(ix, iy, 0)), d = ecran.transformPosition(new Vector3f(ix + iw, iy + ih, 0));
        g.enableScissor(Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
        personnage(modele, (c.x + d.x) / g.guiWidth() - 1, 1 - (c.y + d.y) / g.guiHeight(), (d.x - c.x) / g.guiWidth(), (d.y - c.y) / g.guiHeight(), t);
        // Le texte de la case passe devant le personnage.
        RenderSystem.clear(256, Minecraft.ON_OSX);
        g.disableScissor();
    }

    private void fond(GuiGraphics g, float x, float y, float h, float rayon, float ix, float iy, float iw, float ih) {
        Matrix4f m = g.pose().last().pose();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, decorId);
        RenderSystem.disableCull();
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_TEX);
        float cx = x + W / 2, cy = y + h / 2;
        bb.addVertex(m, cx, cy, 0).setUv((cx - ix) / iw, (cy - iy) / ih);
        for (int i = 0; i <= 36; i++) { // quatre coins de 8 pas, puis retour au premier point
            int coin = i / 9 % 4;
            double angle = Math.PI / 2 * (coin + i % 9 / 8.0);
            float px = (coin == 0 || coin == 3 ? x + W - rayon : x + rayon) + rayon * (float) Math.cos(angle);
            float py = (coin < 2 ? y + h - rayon : y + rayon) + rayon * (float) Math.sin(angle);
            bb.addVertex(m, px, py, 0).setUv((px - ix) / iw, (py - iy) / ih);
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        RenderSystem.enableCull();
    }

    /** (cx, cy) : centre de l'image sur l'écran, de -1 à 1 ; (ew, eh) : part de l'écran qu'elle occupe. */
    private void personnage(PlayerModel<LivingEntity> m, float cx, float cy, float ew, float eh, long t) {
        float[] c = scene.camera;
        Matrix4f camera = new Matrix4f().perspective(scene.fov * Mth.DEG_TO_RAD, W / H, 0.5F, 60).lookAt(c[0], c[1], c[2], c[3], c[4], c[5], 0, 1, 0);
        Matrix4f projection = new Matrix4f().translation(cx, cy, -0.7F).scale(ew, eh, 0.2F).mul(camera);
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.getModelViewStack().pushMatrix().identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, skinId);
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.disableBlend();

        ModelPart[] parties = {m.head, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg, m.body};
        ModelPart[] habits = {m.hat, m.rightSleeve, m.leftSleeve, m.rightPants, m.leftPants, m.jacket};
        float souffle = Mth.sin(t % 3_600_000 * scene.souffle[0]) * scene.souffle[1];
        PoseStack pose = new PoseStack();
        pose.translate(scene.place[0], scene.place[1], scene.place[2]);
        pose.mulPose(Axis.YP.rotationDegrees(scene.place[3]));
        pose.scale(0.9375F, 0.9375F, 0.9375F);
        pose.translate(0, 1.5F, 0);
        pose.mulPose(Axis.XP.rotationDegrees(180));
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        Eclaire vc = new Eclaire(bb, scene, camera);
        for (int i = 0; i < parties.length; i++) {
            parties[i].resetPose();
            if (i < 5) {
                float[] r = scene.membres[i];
                parties[i].setRotation(r[0] + (i < 3 ? souffle * (i == 0 ? 0.7F : 1) : 0), r[1], r[2]);
            }
            habits[i].copyFrom(parties[i]);
            boolean jambe = i == 3 || i == 4;
            for (ModelPart p : new ModelPart[] {parties[i], habits[i]}) {
                if (jambe) Genou.plier(p, scene.genoux[i - 3]);
                p.render(pose, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, -1);
                if (jambe) Genou.plier(p, 0);
                p.resetPose(); // ces modèles servent aussi aux autres étapes
            }
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());

        RenderSystem.enableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
    }

    /** Colore chaque sommet selon les lampes du décor : Minecraft n'a que deux lumières blanches dans ses menus. */
    private static final class Eclaire implements VertexConsumer {
        private final VertexConsumer vers;
        private final Scene scene;
        private final Matrix4f camera;
        private float x, y, z, u, v;

        Eclaire(VertexConsumer vers, Scene scene, Matrix4f camera) {
            this.vers = vers;
            this.scene = scene;
            this.camera = camera;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            this.u = u;
            this.v = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        /** Dernier appel d'un sommet : tout est connu. */
        @Override
        public VertexConsumer setNormal(float nx, float ny, float nz) {
            float r = scene.fond[0], g = scene.fond[1], b = scene.fond[2];
            for (Lampe l : scene.lampes) {
                float dx = l.x - x, dy = l.y - y, dz = l.z - z;
                float k = Math.max(0, (dx * nx + dy * ny + dz * nz) / Mth.sqrt(dx * dx + dy * dy + dz * dz));
                r += l.r * k;
                g += l.v * k;
                b += l.b * k;
            }
            // Le bas du décor est assombri pour le texte : le personnage aussi, de la même façon.
            float bas = (0.5F - camera.transformProject(x, y, z, new Vector3f()).y / 2 - 0.6F) / 0.17F;
            float jour = (1 - 0.93F * (float) Math.pow(Mth.clamp(bas, 0, 1), 1.3)) / Math.max(1, Math.max(r, Math.max(g, b)));
            vers.addVertex(x, y, z).setUv(u, v).setColor(r * jour, g * jour, b * jour, 1);
            return this;
        }
    }
}

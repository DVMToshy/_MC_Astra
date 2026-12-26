package fr.pandoramc.rendu.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import fr.pandoramc.PandoraMC;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Flocons de neige, chacun à sa place dans l'air autour du joueur. Rien n'est gardé en mémoire : la position d'un flocon se calcule
 * à partir de son numéro et du temps. Un flocon ne se dessine pas sous un toit ni sous terre.
 */
public final class Flocons {
    private static final ResourceLocation IMAGE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/environment/flocon.png");
    /** Boîte autour de l'oeil, en blocs : quand un flocon en sort d'un côté, il rentre de l'autre. */
    private static final int COTE = 32, HAUT = 24, NOMBRE = 6500;
    /** La lumière est lue une fois pour deux blocs de haut. */
    private static final int TRANCHES = HAUT / 2 + 1;

    private static double chute, soufflex, soufflez;
    private static double dernier = -1;

    private Flocons() {}

    public static void dessiner(LightTexture lumiere, float partialTick, double cx, double cy, double cz) {
        Minecraft mc = Minecraft.getInstance();
        float pluie = mc.level.getRainLevel(partialTick);
        if (pluie <= 0) return;
        boolean tempete = RenduClient.tempete();
        double temps = (mc.level.getGameTime() + partialTick) / 20.0;
        double dt = dernier < 0 ? 0 : Mth.clamp(temps - dernier, 0, 0.5);
        dernier = temps;
        float vent = RenduClient.reglage("vent") * (tempete ? 9 : 2.6F);
        double rafale = 0.75 + 0.25 * Math.sin(temps * 0.7) + 0.2 * Math.sin(temps * 1.9 + 1);
        chute += dt * (tempete ? 3.4 : 1.35);
        soufflex += dt * vent * rafale;
        soufflez += dt * vent * 0.45 * rafale;

        int n = (int) Math.min(14000, NOMBRE * RenduClient.reglage("flocons") * (tempete ? 2.2F : 1) * pluie);
        float taille = 0.032F * RenduClient.reglage("taille");
        int[] sols = new int[COTE * COTE], clartes = new int[COTE * COTE * TRANCHES];
        java.util.Arrays.fill(sols, Integer.MIN_VALUE);
        java.util.Arrays.fill(clartes, -1);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Vector3f gauche = mc.gameRenderer.getMainCamera().getLeftVector(), dessus = mc.gameRenderer.getMainCamera().getUpVector(),
                devant = mc.gameRenderer.getMainCamera().getLookVector();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        for (int i = 0; i < n; i++) {
            double r1 = hasard(i, 0.7548776662), r2 = hasard(i, 0.5698402909), r3 = hasard(i, 0.8191725134), r4 = hasard(i, 0.6180339887);
            double vitesse = 0.7 + 0.6 * r4, danse = tempete ? 0.15 : 0.32;
            double x = tourne(r1 * COTE + soufflex * vitesse + danse * Math.sin(temps * (0.8 + r2) + r3 * 6.28), cx, COTE);
            double y = tourne(r2 * HAUT - chute * vitesse, cy, HAUT);
            double z = tourne(r3 * COTE + soufflez * vitesse + danse * Math.cos(temps * (0.7 + r1) + r4 * 6.28), cz, COTE);
            double dx = x - cx, dy = y - cy, dz = z - cz;
            if (dx * devant.x + dy * devant.y + dz * devant.z < 0.25) continue;
            int bx = Mth.floor(x), bz = Mth.floor(z), k = Math.floorMod(bx, COTE) * COTE + Math.floorMod(bz, COTE);
            if (sols[k] == Integer.MIN_VALUE) sols[k] = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            if (y < sols[k]) continue;
            // la lumière se lit à la hauteur du flocon, sinon ceux qui passent devant une lampe restent noirs
            int etage = Mth.floor(y), c = k * TRANCHES + Math.floorMod(etage >> 1, TRANCHES);
            if (clartes[c] < 0) clartes[c] = LevelRenderer.getLightColor(mc.level, pos.set(bx, etage, bz));
            double loin = Math.sqrt(dx * dx + dy * dy + dz * dz);
            float a = (float) (Mth.clamp((COTE * 0.5 - loin) / 4, 0, 1) * Mth.clamp((loin - 0.4) / 0.8, 0, 1)) * Math.min(1, pluie * 1.5F);
            if (a <= 0.02F) continue;
            // au loin les flocons seraient plus petits qu'un point de l'écran : on les grossit un peu
            float t = (float) (taille * (0.6 + 0.9 * r4 * r4) * (1 + loin * 0.035));
            sommet(b, dx, dy, dz, gauche, dessus, t, t, 0, 0, a, clartes[c]);
            sommet(b, dx, dy, dz, gauche, dessus, t, -t, 0, 1, a, clartes[c]);
            sommet(b, dx, dy, dz, gauche, dessus, -t, -t, 1, 1, a, clartes[c]);
            sommet(b, dx, dy, dz, gauche, dessus, -t, t, 1, 0, a, clartes[c]);
        }
        MeshData mesh = b.build();
        if (mesh == null) return;
        lumiere.turnOnLightLayer();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getParticleShader);
        RenderSystem.setShaderTexture(0, IMAGE);
        BufferUploader.drawWithShader(mesh);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        lumiere.turnOffLightLayer();
    }

    private static void sommet(BufferBuilder b, double x, double y, double z, Vector3f g, Vector3f h, float a, float c, float u, float v, float alpha, int lumiere) {
        b.addVertex((float) x + g.x * a + h.x * c, (float) y + g.y * a + h.y * c, (float) z + g.z * a + h.z * c).setUv(u, v).setColor(1F, 1F, 1F, alpha).setLight(lumiere);
    }

    private static double hasard(int i, double pas) {
        double v = (i + 1) * pas;
        return v - Math.floor(v);
    }

    /** Ramène dans la boîte centrée sur {@code centre}. */
    private static double tourne(double v, double centre, int taille) {
        double d = (v - centre + taille * 0.5) % taille;
        return centre - taille * 0.5 + (d < 0 ? d + taille : d);
    }
}

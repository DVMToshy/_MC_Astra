package fr.pandoramc.plateau.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.plateau.PlateauBlock;
import fr.pandoramc.plateau.PlateauBlockEntity;
import fr.pandoramc.plateau.Regles;
import fr.pandoramc.plateau.Regles.Coup;
import fr.pandoramc.plateau.Regles.Jeu;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Les pièces d'un échiquier ou d'un damier, le coup qui se joue et, pour le joueur penché dessus, les cases à cliquer. */
public class PlateauRenderer implements BlockEntityRenderer<PlateauBlockEntity> {
    private static final String[] ECHECS = {"pion", "cavalier", "fou", "tour", "dame", "roi"}, DAMES = {"jeton", "reine"};
    /** Hauteur des pièces, en unités de leur modèle (une case = 7 unités). */
    private static final float[] HAUT_ECHECS = {7.2F, 10.6F, 11.2F, 8.7F, 12, 14.6F}, HAUT_DAMES = {1.8F, 3.8F};
    /** Dessus des cases, en pixels. */
    static final float SOL = 1;

    public PlateauRenderer(BlockEntityRendererProvider.Context context) {}

    // ---- géométrie, en pixels du modèle tourné vers le nord ----

    static float cote(Jeu jeu) {
        return 14F / jeu.taille;
    }

    static float x(Jeu jeu, int c) {
        return 15 - (c % jeu.taille + 0.5F) * cote(jeu);
    }

    static float z(Jeu jeu, int c) {
        return 1 + (c / jeu.taille + 0.5F) * cote(jeu);
    }

    static float hauteur(Jeu jeu, int piece) {
        return (jeu == Jeu.DAMES ? HAUT_DAMES : HAUT_ECHECS)[Regles.sorte(piece) - 1] * cote(jeu) / 7;
    }

    static float angle(BlockState state) {
        return switch (state.getValue(PlateauBlock.FACING)) {
            case EAST -> 90;
            case SOUTH -> 180;
            case WEST -> 270;
            default -> 0;
        };
    }

    static Vec3 monde(PlateauBlockEntity be, Vector3f p) {
        Vector3f v = new Vector3f(p).sub(8, 0, 8).div(16).rotate(Axis.YP.rotationDegrees(-angle(be.getBlockState())));
        return new Vec3(v.x + be.getBlockPos().getX() + 0.5, v.y + be.getBlockPos().getY(), v.z + be.getBlockPos().getZ() + 0.5);
    }

    // ---- modèles ----

    private static ModelResourceLocation cle(Jeu jeu, int piece) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/jeux/" + jeu.id + "_"
                + (jeu == Jeu.DAMES ? DAMES : ECHECS)[Regles.sorte(piece) - 1] + (Regles.noir(piece) ? "_noir" : "_blanc")));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (Jeu jeu : Jeu.values()) for (int i = 1; i <= (jeu == Jeu.DAMES ? DAMES : ECHECS).length; i++) {
            event.register(cle(jeu, i));
            event.register(cle(jeu, i | Regles.NOIR));
        }
    }

    /** Le modèle seul, posé en (8, 0, 8) pixels. */
    static void modele(PoseStack ps, MultiBufferSource buffers, Jeu jeu, int piece, int light) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel m = mc.getModelManager().getModel(cle(jeu, piece));
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), null, m, 1, 1, 1,
                light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
    }

    /** {@code taille} : 1 = normale, 0 = disparue. */
    private static void piece(PoseStack ps, MultiBufferSource buffers, Jeu jeu, int piece, Vector3f p, float taille, int light) {
        if (taille <= 0) return;
        float k = cote(jeu) / 7 * taille;
        ps.pushPose();
        ps.translate(p.x / 16, p.y / 16, p.z / 16);
        // chaque camp regarde l'autre
        if (!Regles.noir(piece)) ps.mulPose(Axis.YP.rotationDegrees(180));
        ps.scale(k, k, k);
        ps.translate(-0.5F, 0, -0.5F);
        modele(ps, buffers, jeu, piece, light);
        ps.popPose();
    }

    // ---- le coup qui se joue ----

    /** Avancée en cases du chemin ; négatif : la main arrive ; -10 : rien ne bouge. */
    private static float avancee(PlateauBlockEntity be) {
        if (be.dernier() == null || be.coupAt() == 0) return -10;
        long t = Util.getMillis() - be.coupAt();
        return t >= PlateauBlockEntity.duree(be.dernier()) ? -10 : (t - PlateauBlockEntity.MAIN_MS) / (float) PlateauBlockEntity.PAS_MS;
    }

    static boolean joue(PlateauBlockEntity be) {
        return avancee(be) > -10;
    }

    /** Le bras se tend au début du coup et revient après, 0 à 1. */
    static float tendu(PlateauBlockEntity be) {
        if (be.dernier() == null || be.coupAt() == 0) return 0;
        float t = Util.getMillis() - be.coupAt(), fin = PlateauBlockEntity.duree(be.dernier());
        float k = Mth.clamp(Math.min(t / PlateauBlockEntity.MAIN_MS, (fin + 300 - t) / 300), 0, 1);
        // le tout premier instant compte déjà, sinon le geste serait oublié
        return Math.max(t < PlateauBlockEntity.MAIN_MS ? 0.001F : 0, k * k * (3 - 2 * k));
    }

    private static Vector3f deplacee(PlateauBlockEntity be, Coup c, float a) {
        Jeu jeu = be.jeu();
        int n = c.chemin().length - 1, i = Mth.clamp((int) a, 0, n - 1), de = c.chemin()[i], vers = c.chemin()[i + 1];
        float k = Mth.clamp(a - i, 0, 1), e = k * k * (3 - 2 * k);
        boolean saute = c.pris().length > 0 || jeu == Jeu.ECHECS && Regles.sorte(be.avant()[c.de()]) == Regles.CAVALIER;
        return new Vector3f(Mth.lerp(e, x(jeu, de), x(jeu, vers)), SOL + (saute ? 2.6F : 0.7F) * Mth.sin(e * Mth.PI), Mth.lerp(e, z(jeu, de), z(jeu, vers)));
    }

    /** Là où la main tient la pièce. */
    static Vector3f main(PlateauBlockEntity be) {
        Coup c = be.dernier();
        long t = Util.getMillis() - be.coupAt();
        Vector3f p = deplacee(be, c, Math.max(0, Math.min(c.chemin().length - 1 - 1e-3F, (t - PlateauBlockEntity.MAIN_MS) / (float) PlateauBlockEntity.PAS_MS)));
        return p.add(0, hauteur(be.jeu(), be.avant()[c.de()]) * 0.8F, 0);
    }

    // ---- dessin ----

    @Override
    public int getViewDistance() {
        return 48;
    }

    @Override
    public void render(PlateauBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        Jeu jeu = be.jeu();
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(-angle(be.getBlockState())));
        ps.translate(-0.5, 0, -0.5);
        PlateauScreen ecran = PlateauVue.regarde(be) && Minecraft.getInstance().screen instanceof PlateauScreen s ? s : null;
        float a = avancee(be);
        boolean bouge = a > -10;
        Coup c = be.dernier();
        byte[] cases = bouge ? be.avant() : be.position().cases();
        for (int i = 0; i < cases.length; i++) {
            if (cases[i] == Regles.VIDE) continue;
            Vector3f p = new Vector3f(x(jeu, i), SOL, z(jeu, i));
            float taille = 1;
            if (bouge) {
                if (i == c.de()) p = deplacee(be, c, Math.max(0, a));
                else if (c.tour().length > 0 && i == c.tour()[0]) {
                    float k = Mth.clamp(a, 0, 1);
                    p.lerp(new Vector3f(x(jeu, c.tour()[1]), SOL, z(jeu, c.tour()[1])), k * k * (3 - 2 * k));
                } else for (int j = 0; j < c.pris().length; j++) if (c.pris()[j] == i) taille = 1 - Mth.clamp((a - j - 0.55F) / 0.35F, 0, 1);
            } else if (ecran != null && ecran.choisie() == i) {
                int ici = ecran.arrivee();
                p.set(x(jeu, ici), SOL + 0.5F + 0.12F * Mth.sin(Util.getMillis() / 220F), z(jeu, ici));
            }
            piece(ps, buffers, jeu, cases[i], p, taille, light);
        }
        if (ecran != null) {
            marques(ps, buffers.getBuffer(RenderType.debugQuads()), be, ecran, bouge);
            LocalPlayer moi = Minecraft.getInstance().player;
            float k = tendu(be);
            int auteur = be.position().noirs() ? 0 : 1;
            if (k > 0 && moi != null && be.cote(moi) == auteur) bras(ps, buffers, moi, main(be), auteur == 0 ? -1 : 1, k, light);
        }
        ps.popPose();
    }

    /** Le bras du joueur, à moitié de sa taille pour ne pas cacher le plateau ; {@code sens} : de quel côté du plateau il est. */
    private static void bras(PoseStack ps, MultiBufferSource buffers, LocalPlayer moi, Vector3f p, int sens, float k, int light) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(moi) instanceof PlayerRenderer r)) return;
        boolean droite = moi.getMainArm() == HumanoidArm.RIGHT;
        ps.pushPose();
        float recul = (1 - k) * 12;
        ps.translate(p.x / 16, (p.y + recul * 0.4F) / 16, (p.z + sens * recul) / 16);
        // du coude à la main : vers le bas et vers l'adversaire
        ps.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(0, -0.5F, -sens).normalize()));
        ps.scale(0.42F, 0.42F, 0.42F);
        ps.translate(droite ? 6 / 16F : -6 / 16F, -12 / 16F, 0);
        PlateauVue.mainPosee = true;
        try {
            if (droite) r.renderRightHand(ps, buffers, light, moi);
            else r.renderLeftHand(ps, buffers, light, moi);
        } finally {
            PlateauVue.mainPosee = false;
        }
        ps.popPose();
    }

    // ---- cases à cliquer ----

    private static void marques(PoseStack ps, VertexConsumer b, PlateauBlockEntity be, PlateauScreen ecran, boolean bouge) {
        Jeu jeu = be.jeu();
        Coup c = be.dernier();
        if (c != null) for (int i : new int[] {c.de(), c.vers()}) carre(ps, b, jeu, i, 0, 7, 0x50F2D34B);
        if (bouge) return;
        if (jeu == Jeu.ECHECS && Regles.echec(be.position().cases(), be.position().noirs()))
            carre(ps, b, jeu, Regles.roi(be.position().cases(), be.position().noirs()), 0, 7, 0xA0D93A2B);
        List<Integer> vers = new ArrayList<>(ecran.cibles());
        if (ecran.choisie() >= 0) cadre(ps, b, jeu, ecran.choisie(), 0xE0F2D34B);
        for (int i : vers) {
            boolean prise = jeu == Jeu.ECHECS && be.position().cases()[i] != Regles.VIDE;
            if (prise) cadre(ps, b, jeu, i, 0xF0E2573F);
            else carre(ps, b, jeu, i, 2, 5, 0xD05FC25A);
        }
        for (int i : ecran.obligees()) cadre(ps, b, jeu, i, 0xC05FC25A);
        if (ecran.survol() >= 0) cadre(ps, b, jeu, ecran.survol(), 0xFFFFFFFF);
    }

    private static void cadre(PoseStack ps, VertexConsumer b, Jeu jeu, int c, int argb) {
        rect(ps, b, jeu, c, 0, 0, 7, 1, argb);
        rect(ps, b, jeu, c, 0, 6, 7, 7, argb);
        rect(ps, b, jeu, c, 0, 1, 1, 6, argb);
        rect(ps, b, jeu, c, 6, 1, 7, 6, argb);
    }

    private static void carre(PoseStack ps, VertexConsumer b, Jeu jeu, int c, int de, int a, int argb) {
        rect(ps, b, jeu, c, de, de, a, a, argb);
    }

    /** Un morceau de case, en pixels de sa texture (7 par case). */
    private static void rect(PoseStack ps, VertexConsumer b, Jeu jeu, int c, float x0, float z0, float x1, float z1, int argb) {
        float u = cote(jeu) / 7 / 16, x = x(jeu, c) / 16 - 3.5F * u, z = z(jeu, c) / 16 - 3.5F * u, y = (SOL + 0.03F) / 16;
        PoseStack.Pose p = ps.last();
        b.addVertex(p, x + x0 * u, y, z + z0 * u).setColor(argb);
        b.addVertex(p, x + x0 * u, y, z + z1 * u).setColor(argb);
        b.addVertex(p, x + x1 * u, y, z + z1 * u).setColor(argb);
        b.addVertex(p, x + x1 * u, y, z + z0 * u).setColor(argb);
    }
}

package fr.pandoramc.atelier.client;

import java.util.Locale;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Les outils du forgeron (models/forge/*.json) et des autres métiers (models/metiers/*.json), les mêmes à l'écran et dans les mains du personnage. Ce ne sont pas des objets : on
 * ne peut pas les ramasser. Une unité = un pixel de modèle, l'origine est dans la main, y vers l'avant de l'outil.
 */
enum Modeles {
    TENAILLE, SOUFFLET_FLASQUE, SOUFFLET_PEAU, SOUFFLET_BEC, BROSSE, MASSE, LINGOT, SEAU,
    CRAYON("metiers"), SCIE("metiers"), RABOT("metiers"), MARTEAU("metiers"), CLOU("metiers"), PINCEAU("metiers"),
    CISEAU("metiers"), EPINGLE("metiers"), AIGUILLE("metiers"), FER("metiers"),
    PILON("metiers"), CUILLERE("metiers"), FLACON_AMBRE("metiers"), FLACON_VERT("metiers"), FLACON_BLEU("metiers"),
    ECOUVILLON("metiers"), PINCE("metiers"), AMORCE("metiers"), MESURE("metiers"), BALLE("metiers"), LEVIER("metiers"),
    PINCE_DENUDER("metiers"), PUCE("metiers"), CONDENSATEUR("metiers"), RESISTANCE("metiers"), FER_SOUDER("metiers"), FICHE("metiers"),
    ENGRENAGE("metiers"), VIS("metiers"), TOURNEVIS("metiers"), BOULON("metiers"), CLE("metiers"), POIGNEE("metiers"),
    RESSORT("metiers"), ECROU("metiers"), CANETTE("metiers"), PILE("metiers"), CHIGNOLE("metiers"), MECHE("metiers"), ROUE("metiers"), ROULEAU("metiers");

    /** Le rivet des tenailles et la charnière du soufflet, le long de l'outil. */
    private static final float RIVET = 5.9F, CHARNIERE = 7;

    private final ModelResourceLocation cle;

    Modeles() {
        this("forge");
    }

    Modeles(String dossier) {
        cle = ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("pandoramc", dossier + "/" + name().toLowerCase(Locale.ROOT)));
    }

    static void enregistrer(ModelEvent.RegisterAdditional event) {
        for (Modeles m : values()) event.register(m.cle);
    }

    void dessiner(PoseStack ps, MultiBufferSource buffers, int light) {
        dessiner(ps, buffers, light, 1, 1, 1);
    }

    /** La couleur ne compte que pour le lingot, gris au départ. */
    void dessiner(PoseStack ps, MultiBufferSource buffers, int light, float r, float v, float b) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel modele = mc.getModelManager().getModel(cle);
        ps.pushPose();
        ps.translate(-0.5F, -0.5F, -0.5F);
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), null, modele, r, v, b,
                light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        ps.popPose();
    }

    /** Les deux branches, écartées de {@code angle} degrés autour du rivet. */
    static void tenailles(PoseStack ps, MultiBufferSource buffers, int light, float angle) {
        for (int i = 0; i < 2; i++) {
            ps.pushPose();
            ps.mulPose(Axis.YP.rotationDegrees(180 * i));
            ps.translate(0, RIVET / 16, 0);
            ps.mulPose(Axis.ZP.rotationDegrees(angle));
            ps.translate(0, -RIVET / 16, 0);
            TENAILLE.dessiner(ps, buffers, light);
            ps.popPose();
        }
    }

    /** Les deux lames des ciseaux, ouvertes de {@code angle} degrés chacune autour de la vis. */
    static void ciseaux(PoseStack ps, MultiBufferSource buffers, int light, float angle) {
        for (int i = 0; i < 2; i++) {
            ps.pushPose();
            ps.mulPose(Axis.YP.rotationDegrees(180 * i));
            ps.mulPose(Axis.ZP.rotationDegrees(-angle));
            CISEAU.dessiner(ps, buffers, light);
            ps.popPose();
        }
    }

    /** Le soufflet, de fermé (0) à ouvert (1) : deux flasques autour de la charnière, la peau plissée entre les deux. */
    static void soufflet(PoseStack ps, MultiBufferSource buffers, int light, float ouvert) {
        float angle = 2 + 15 * ouvert;
        SOUFFLET_BEC.dessiner(ps, buffers, light);
        for (int i = 0; i < 2; i++) {
            ps.pushPose();
            ps.mulPose(Axis.YP.rotationDegrees(180 * i));
            ps.translate(0, CHARNIERE / 16, 0);
            ps.mulPose(Axis.XP.rotationDegrees(-angle));
            ps.translate(0, -CHARNIERE / 16, 0);
            SOUFFLET_FLASQUE.dessiner(ps, buffers, light);
            ps.popPose();
        }
        for (int i = 0; i < 10; i++) {
            float y = -8.4F + 1.4F * i, large = (y > 3 ? 0.5F : y > 0.4F ? 0.78F : 1) * (i % 2 == 0 ? 1 : 0.93F);
            ps.pushPose();
            ps.translate(0, y / 16, 0);
            ps.scale(large, 1, (CHARNIERE - y) * Mth.sin(angle * Mth.DEG_TO_RAD));
            SOUFFLET_PEAU.dessiner(ps, buffers, light);
            ps.popPose();
        }
    }
}

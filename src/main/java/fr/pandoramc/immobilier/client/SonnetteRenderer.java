package fr.pandoramc.immobilier.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.immobilier.Immobilier;
import fr.pandoramc.immobilier.SonnetteBlock;
import fr.pandoramc.immobilier.SonnetteBlockEntity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

/** Écrit le nom et l'état du logement sur la plaque de la sonnette. */
public class SonnetteRenderer implements BlockEntityRenderer<SonnetteBlockEntity> {
    private static final ResourceLocation POCHOIR = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "profil_pochoir");
    /** Plaque du modèle, en pixels : milieu, haut et largeur utile, et devant de la plaque. */
    private static final float MILIEU = 8F, HAUT = 6.5F, LARGE = 7.2F, NOM = 2.5F, ETAT = 0.85F, DEVANT = 14.44F;
    private static final int[] COULEURS = {0xFF3D6B34, 0xFF9A5A12, 0xFF8C2A1C};
    private final Font font;

    public SonnetteRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
    }

    private static Component texte(String s) {
        return Component.literal(s).withStyle(st -> st.withFont(POCHOIR));
    }

    @Override
    public void render(SonnetteBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        float yRot = switch (be.getBlockState().getValue(SonnetteBlock.FACING)) {
            case EAST -> 90F;
            case SOUTH -> 180F;
            case WEST -> 270F;
            default -> 0F;
        };
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-yRot));
        pose.translate(-0.5, 0, -0.5);
        pose.translate(MILIEU / 16F, HAUT / 16F, DEVANT / 16F);
        // Texte vu depuis le nord, en pixels du modèle vers la droite et vers le bas.
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.scale(1 / 16F, -1 / 16F, 1 / 16F);
        String nom = be.nom().isEmpty() ? be.etat() < 0 ? "—" : "Sans nom" : be.nom();
        // Une ligne si elle reste lisible, sinon deux.
        Component c = texte(nom);
        List<FormattedCharSequence> lignes = List.of(c.getVisualOrderText());
        int w = font.width(c);
        if (w > 48) {
            int moitie = Math.max(w * 6 / 10, 40);
            List<FormattedCharSequence> deux = font.split(c, moitie);
            if (deux.size() == 2) lignes = deux;
        }
        int large = 1;
        for (FormattedCharSequence l : lignes) large = Math.max(large, font.width(l));
        float k = Math.min(LARGE / large, NOM / (lignes.size() * 9F - 1));
        float y = (NOM - (lignes.size() * 9F - 1) * k) / 2F;
        for (FormattedCharSequence l : lignes) {
            ligne(l, y, k, 0xFF2A2018, pose, buffers, light);
            y += 9 * k;
        }
        if (be.etat() >= 0) {
            FormattedCharSequence e = texte(Immobilier.ETATS[be.etat()].toUpperCase(java.util.Locale.ROOT)).getVisualOrderText();
            ligne(e, NOM, ETAT / 8F, COULEURS[be.etat()], pose, buffers, light);
        }
        pose.popPose();
    }

    private void ligne(FormattedCharSequence l, float y, float k, int couleur, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.translate(0, y, 0);
        pose.scale(k, k, k);
        font.drawInBatch(l, -font.width(l) / 2F, 0, couleur, false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
        pose.popPose();
    }

    @Override
    public int getViewDistance() {
        return 24;
    }
}

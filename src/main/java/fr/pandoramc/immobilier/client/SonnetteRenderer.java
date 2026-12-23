package fr.pandoramc.immobilier.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.document.client.DocumentDessin;
import fr.pandoramc.immobilier.Immobilier;
import fr.pandoramc.immobilier.SonnetteBlock;
import fr.pandoramc.immobilier.SonnetteBlockEntity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Écrit le nom et l'état du logement sur la plaque de la sonnette. */
public class SonnetteRenderer implements BlockEntityRenderer<SonnetteBlockEntity> {
    private static final ResourceLocation POCHOIR = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "profil_pochoir");
    /** Plaque du modèle, en pixels : milieu, haut et largeur utile, et devant de la plaque. */
    private static final float MILIEU = 8F, HAUT = 13.6F, LARGE = 6.6F, NOM = 1.9F, ETAT = 0.75F, DEVANT = 15.31F;
    /** Taille de l'avis d'expulsion, en pixels. */
    private static final float AVIS_L = 9.5F, AVIS_H = 12.5F;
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
        if (be.avis() != null) avis(be, pose, buffers, light, overlay);
        pose.translate(MILIEU / 16F, HAUT / 16F, DEVANT / 16F);
        // Texte vu depuis le nord, en pixels du modèle vers la droite et vers le bas.
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.scale(1 / 16F, -1 / 16F, 1 / 16F);
        String nom = be.nom().isEmpty() ? be.etat() < 0 ? "—" : "Sans nom" : be.nom();
        // Une ligne si elle reste lisible, sinon deux.
        Component c = texte(nom);
        List<FormattedCharSequence> lignes = List.of(c.getVisualOrderText());
        int w = font.width(c);
        if (w > 60) {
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

    /** L'avis d'expulsion, collé au mur : sous la sonnette, sinon au-dessus, sinon par-dessus. */
    private static void avis(SonnetteBlockEntity be, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        float haut = AVIS_H / 2;
        float y = place(be, -1) ? -haut - 0.5F : place(be, 1) ? 16F + haut + 0.5F : 8F;
        pose.pushPose();
        pose.translate(0.5F, y / 16F, y == 8F ? 0.5F : 15.9F / 16F);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.mulPose(Axis.ZP.rotationDegrees(-2.5F));
        pose.mulPose(Axis.XP.rotationDegrees(90));
        DocumentDessin.renderFlat(be.avis(), pose, buffers, light, overlay, AVIS_L / 32F, AVIS_H / 32F, 0);
        pose.popPose();
    }

    /** La case au-dessus ou en dessous est-elle libre, avec un mur derrière ? */
    private static boolean place(SonnetteBlockEntity be, int dy) {
        Level level = be.getLevel();
        BlockPos p = be.getBlockPos().above(dy), mur = p.relative(be.getBlockState().getValue(SonnetteBlock.FACING).getOpposite());
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getBlockState(mur).isCollisionShapeFullBlock(level, mur);
    }

    /** L'avis dépasse de la case de la sonnette. */
    @Override
    public AABB getRenderBoundingBox(SonnetteBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(0, 1, 0);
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

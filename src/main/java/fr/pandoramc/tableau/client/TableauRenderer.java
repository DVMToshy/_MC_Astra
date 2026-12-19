package fr.pandoramc.tableau.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.cuisine.client.GrillRenderer;
import fr.pandoramc.ecriture.Ecriture;
import fr.pandoramc.ecriture.Feuille;
import fr.pandoramc.ecriture.client.FeuilleDessin;
import fr.pandoramc.tableau.TableauBlock;
import fr.pandoramc.tableau.TableauBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/** Dessine les feuilles punaisées sur la face avant d'un tableau. */
public class TableauRenderer implements BlockEntityRenderer<TableauBlockEntity> {
    private final ItemRenderer items;

    public TableauRenderer(BlockEntityRendererProvider.Context context) {
        this.items = context.getItemRenderer();
    }

    @Override
    public void render(TableauBlockEntity tableau, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        List<TableauBlockEntity.Sheet> sheets = tableau.sheets();
        if (sheets.isEmpty() || tableau.getLevel() == null) return;
        float yRot = switch (tableau.getBlockState().getValue(TableauBlock.FACING)) {
            case EAST -> 90f;
            case SOUTH -> 180f;
            case WEST -> 270f;
            default -> 0f;
        };
        // Lumière prise devant le milieu du tableau (le bloc lui-même ne laisse pas passer la lumière dans son modèle).
        int lit = LevelRenderer.getLightColor(tableau.getLevel(), tableau.getBlockPos().above());
        for (int i = 0; i < sheets.size(); i++) {
            TableauBlockEntity.Sheet s = sheets.get(i);
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-yRot));
            pose.translate(-0.5, 0, -0.5);
            // Juste devant la surface touchée ; chaque feuille un peu plus en avant que la précédente.
            pose.translate(s.x() / 16f, s.y() / 16f, (s.z() - 0.06f - i * 0.012f) / 16f);
            // Le dessus du modèle de la feuille regarde vers l'avant (nord), sa punaise en haut.
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            pose.mulPose(Axis.YP.rotationDegrees(180 + s.angle()));
            GrillRenderer.draw(items, s.stack(), pose, buffers, lit, overlay, TableauBlockEntity.W / 16f, TableauBlockEntity.H / 16f, 1f, 1f, null, i);
            // Ce qui est écrit / dessiné dessus (modèle de la feuille : papier de 10 × 13 px, épais de 0,1 px).
            Feuille f = s.stack().get(Ecriture.CONTENU.get());
            if (f != null && !f.isEmpty()) {
                float scale = Math.min(TableauBlockEntity.W / 10f, TableauBlockEntity.H / 13f);
                pose.scale(scale, scale, scale);
                FeuilleDessin.renderFlat(f, pose, buffers, lit, overlay, 5f / 16f, 6.5f / 16f, 0.1f / 16f + 0.0008f);
            }
            pose.popPose();
        }
    }

    @Override
    public AABB getRenderBoundingBox(TableauBlockEntity entity) {
        BlockPos p = entity.getBlockPos();
        return new AABB(p.getX() - 1, p.getY(), p.getZ() - 1, p.getX() + 2, p.getY() + 3, p.getZ() + 2);
    }

    @Override
    public boolean shouldRenderOffScreen(TableauBlockEntity entity) {
        return true;
    }
}

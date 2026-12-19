package fr.pandoramc.tableau.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.cuisine.client.GrillRenderer;
import fr.pandoramc.document.Documents;
import fr.pandoramc.document.client.DocumentDessin;
import fr.pandoramc.ecriture.Ecriture;
import fr.pandoramc.ecriture.Feuille;
import fr.pandoramc.ecriture.client.FeuilleDessin;
import fr.pandoramc.tableau.TableauBlock;
import fr.pandoramc.tableau.TableauBlockEntity;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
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
            Feuille f = s.stack().get(Ecriture.CONTENU.get());
            Documents.Doc doc = s.stack().get(Documents.DOC.get());
            float scale = Math.min(TableauBlockEntity.W / 10f, TableauBlockEntity.H / 13f);
            if (doc != null) {
                // Quête / annonce : la page imprimée elle-même (texte lisible de près), tenue par son sceau de cire.
                pose.scale(scale, scale, scale);
                DocumentDessin.renderFlat(doc, pose, buffers, lit, overlay, 5f / 16f, 6.5f / 16f, 0.1f / 16f);
            } else if (f != null && (f.seed() != 0 || !f.isEmpty())) {
                // Feuille écrite ou usée : seulement la punaise du modèle, puis notre papier (sans les fausses lignes du modèle) et l'écrit.
                pinOnly(s.stack(), pose, buffers, lit, overlay, scale, i);
                pose.scale(scale, scale, scale);
                FeuilleDessin.renderFlat(f, pose, buffers, lit, overlay, 5f / 16f, 6.5f / 16f, 0.1f / 16f);
            } else {
                GrillRenderer.draw(items, s.stack(), pose, buffers, lit, overlay, TableauBlockEntity.W / 16f, TableauBlockEntity.H / 16f, 1f, 1f, null, i);
            }
            pose.popPose();
        }
    }

    /** Le modèle de la feuille sans son papier (faces à plat sous 0,1 px de haut) : seulement la punaise. */
    private void pinOnly(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, int overlay, float scale, int seed) {
        BakedModel model = items.getModel(stack, null, null, seed);
        pose.pushPose();
        pose.scale(scale, scale, scale);
        pose.translate(-0.5f, 0f, -0.5f);
        VertexConsumer vc = buffers.getBuffer(Sheets.translucentItemSheet());
        RandomSource random = RandomSource.create(42);
        for (Direction side : new Direction[] {null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
            for (BakedQuad quad : model.getQuads(null, side, random)) {
                int[] v = quad.getVertices();
                int stride = v.length / 4;
                boolean paper = true;
                for (int k = 0; k < 4; k++) if (Float.intBitsToFloat(v[k * stride + 1]) > 0.1f / 16f + 0.0005f) paper = false;
                if (!paper) vc.putBulkData(pose.last(), quad, 1f, 1f, 1f, 1f, light, overlay);
            }
        }
        pose.popPose();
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

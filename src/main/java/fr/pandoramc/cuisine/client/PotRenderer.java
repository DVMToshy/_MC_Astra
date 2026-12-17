package fr.pandoramc.cuisine.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.cuisine.PotBlock;
import fr.pandoramc.cuisine.PotBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemStack;

/** Dessine les ingrédients dans la marmite ou la poêle : couchés, en rond, un peu tournés chacun. */
public class PotRenderer implements BlockEntityRenderer<PotBlockEntity> {
    private final ItemRenderer items;

    public PotRenderer(BlockEntityRendererProvider.Context context) {
        this.items = context.getItemRenderer();
    }

    @Override
    public void render(PotBlockEntity pot, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        PotBlock.Spec spec = pot.spec();
        List<ItemStack> list = pot.items();
        if (spec == null || (list.isEmpty() && !pot.cooking())) return;
        float t = pot.progress(partialTick);
        boolean done = pot.done();
        long time = pot.getLevel() == null ? 0 : pot.getLevel().getGameTime();
        float yRot = switch (pot.getBlockState().getValue(PotBlock.FACING)) {
            case EAST -> 90f;
            case SOUTH -> 180f;
            case WEST -> 270f;
            default -> 0f;
        };
        int n = done ? 0 : list.size();
        // Pendant la cuisson : les ingrédients brunissent et disparaissent, le plat apparaît au milieu.
        float fade = pot.cooking() ? Math.min(1f, t * 1.2f) : 0f;
        float smooth = fade * fade * (3f - 2f * fade);
        float[] tint = pot.cooking() ? new float[] {1f - 0.35f * t, 1f - 0.5f * t, 1f - 0.6f * t} : null;
        float r = spec.radius() / 16f;
        // Un seul : au milieu, assez grand. Plusieurs : en rond, plus petits.
        float size = n == 1 ? r * 1.4f : n <= 3 ? r * 1.0f : r * 0.8f;
        float ring = n == 1 ? 0f : r * 0.5f;
        for (int i = 0; i < n; i++) {
            // Les ingrédients flottent : le cercle tourne doucement, chacun tourne sur lui-même,
            // monte et descend et se penche un peu (plus fort pendant la cuisson, ça bout).
            float tt = time + partialTick;
            float k = (pot.cooking() ? 1f : 0.5f) * (spec.liquid() ? 1f : 0.6f);
            double a = Math.PI * 2 * i / n + 0.4 + tt * 0.012 * k;
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-yRot));
            pose.translate(-0.5, 0, -0.5);
            // Chaque nouvel ingrédient un tout petit peu au-dessus du précédent (ils se chevauchent sans clignoter).
            pose.translate(spec.x() / 16f + Math.cos(a) * ring, spec.height() / 16f + 0.003f + i * 0.004f, spec.z() / 16f + Math.sin(a) * ring);
            double bob = Math.sin(tt * 0.18 + i * 1.7) * 0.012 + Math.max(0, Math.sin(tt * 0.9 + i * 2.3)) * 0.008 * (pot.cooking() ? 1 : 0);
            pose.translate(0, (0.012 + bob) * k, 0);
            pose.mulPose(Axis.YP.rotationDegrees(i * 137.5f + 20f + tt * (i % 2 == 0 ? 1.6f : -1.3f) * k));
            pose.mulPose(Axis.XP.rotationDegrees((float) Math.sin(tt * 0.13 + i) * 7f * k));
            pose.mulPose(Axis.ZP.rotationDegrees((float) Math.cos(tt * 0.11 + i * 1.3) * 7f * k));
            GrillRenderer.draw(items, list.get(i), pose, buffers, light, overlay, size, size, 1f, 1f - smooth, tint, i);
            pose.popPose();
        }
        if (pot.cooking() && smooth > 0.01f) {
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-yRot));
            pose.translate(-0.5, 0, -0.5);
            float tt = time + partialTick;
            pose.translate(spec.x() / 16f, spec.height() / 16f + 0.03f + Math.sin(tt * 0.15) * 0.01, spec.z() / 16f);
            pose.mulPose(Axis.YP.rotationDegrees(tt * 1.2f));
            GrillRenderer.draw(items, pot.result(), pose, buffers, light, overlay, r * 1.5f, r * 1.5f, 1f, smooth, null, 99);
            pose.popPose();
        }
    }
}

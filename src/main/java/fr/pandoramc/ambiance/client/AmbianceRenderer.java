package fr.pandoramc.ambiance.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.ambiance.AmbianceBlock;
import fr.pandoramc.ambiance.AmbianceBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Pièces qui bougent des {@link AmbianceBlock} : outils pendus, volant, lame, balance... */
public class AmbianceRenderer implements BlockEntityRenderer<AmbianceBlockEntity> {
    public AmbianceRenderer(BlockEntityRendererProvider.Context context) {}

    private static ModelResourceLocation cle(Block block, String piece) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID,
                "block/mobile/" + BuiltInRegistries.BLOCK.getKey(block).getPath() + "_" + piece));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (Block b : BuiltInRegistries.BLOCK) if (b instanceof AmbianceBlock a) a.reglages().pieces().keySet().forEach(n -> event.register(cle(b, n)));
    }

    @Override
    public AABB getRenderBoundingBox(AmbianceBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(1.5);
    }

    /** Aussi loin que possible : une pièce qui bouge n'est pas dans le modèle du bloc, elle disparaîtrait au loin. */
    @Override
    public int getViewDistance() {
        return 160;
    }

    @Override
    public void render(AmbianceBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!(state.getBlock() instanceof AmbianceBlock bloc)) return;
        Minecraft mc = Minecraft.getInstance();
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-switch (state.getValue(AmbianceBlock.FACING)) {
            case EAST -> 90F;
            case SOUTH -> 180F;
            case WEST -> 270F;
            default -> 0F;
        }));
        pose.translate(-0.5, 0, -0.5);
        bloc.reglages().pieces().forEach((nom, p) -> {
            BakedModel model = mc.getModelManager().getModel(cle(bloc, nom));
            float[] o = p.pivot();
            pose.pushPose();
            pose.translate(o[0] / 16, o[1] / 16, o[2] / 16);
            bouge(pose, p, p.proche() ? be.marche(partialTick) : be.temps(partialTick));
            pose.translate(-o[0] / 16, -o[1] / 16, -o[2] / 16);
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), state, model, 1, 1, 1,
                    light, overlay, ModelData.EMPTY, null);
            pose.popPose();
        });
        pose.popPose();
    }

    private static void bouge(PoseStack pose, AmbianceBlock.Piece p, double t) {
        double tour = t / p.periode() * 2 * Math.PI;
        if (p.mouvement() == AmbianceBlock.Mouvement.GLISSE) {
            double d = p.amplitude() / 16 * (0.5 - 0.5 * Math.cos(tour));
            pose.translate(p.axe().choose(d, 0, 0), p.axe().choose(0, d, 0), p.axe().choose(0, 0, d));
            return;
        }
        double angle = switch (p.mouvement()) {
            case TOURNE -> Math.toDegrees(tour % (2 * Math.PI));
            case LEVIER -> p.amplitude() * (0.5 - 0.5 * Math.cos(tour));
            default -> p.amplitude() * (0.7 * Math.sin(tour) + 0.3 * Math.sin(tour * 0.37 + p.pivot()[0]));   // un courant d'air, pas un métronome
        };
        pose.mulPose((switch (p.axe()) {
            case X -> Axis.XP;
            case Y -> Axis.YP;
            case Z -> Axis.ZP;
        }).rotationDegrees((float) angle));
    }
}

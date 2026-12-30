package fr.pandoramc.content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.Digicodes;
import fr.pandoramc.content.PorteBlindeeEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ModelEvent;

/** Le battant des portes à code (porte blindée, laboratoire, cellule...), qui pivote autour de ses paumelles. */
public class PorteBlindeeRenderer implements BlockEntityRenderer<PorteBlindeeEntity> {
    private static final Direction[] FACES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    /** Axe : au milieu de l'épaisseur (3 pixels), pour tomber juste sur la forme d'une porte ouverte de Minecraft. */
    private static final float AXE = 1.5F / 16;
    /**
     * Écran et voyants du digicode : "tint" = 10 (éclairé normalement) ou 20 (il brille) + les états où la face se voit
     * (1 en attente, 2 ouvert, 4 refusé). Dans l'inventaire, les faces "en attente" cachent les autres.
     */
    private static final int BRILLE = 20, NORMAL = 10;
    private final RandomSource random = RandomSource.create();

    public PorteBlindeeRenderer(BlockEntityRendererProvider.Context context) {}

    private static ModelResourceLocation modele(String nom) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/porte/" + nom));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (String id : Digicodes.portes()) {
            event.register(modele(id));
            event.register(modele(id + "_droite"));
        }
    }

    @Override
    public void render(PorteBlindeeEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        Level level = be.getLevel();
        if (level == null) return;
        boolean gauche = state.getValue(DoorBlock.HINGE) == DoorHingeSide.LEFT;
        BakedModel model = Minecraft.getInstance().getModelManager().getModel(modele(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath() + (gauche ? "" : "_droite")));
        // Le modèle est fait pour FACING = nord (dehors au sud).
        float tour = -90F * ((state.getValue(DoorBlock.FACING).get2DDataValue() + 2) % 4), angle = 90F * be.ouverture(partialTick) * (gauche ? 1 : -1);
        pose.pushPose();
        pose.translate(0.5F, 0, 0.5F);
        pose.mulPose(Axis.YP.rotationDegrees(tour));
        pose.translate(-0.5F, 0, -0.5F);
        float x = gauche ? AXE : 1 - AXE, z = 1 - AXE;
        pose.translate(x, 0, z);
        pose.mulPose(Axis.YP.rotationDegrees(angle));
        pose.translate(-x, 0, -z);

        // La porte fait deux blocs de haut : la lumière la plus forte des deux.
        int haut = LevelRenderer.getLightColor(level, be.getBlockPos().above());
        light = LightTexture.pack(Math.max(LightTexture.block(light), LightTexture.block(haut)), Math.max(LightTexture.sky(light), LightTexture.sky(haut)));
        // Ombrage des faces selon leur direction dans le monde, fondu pendant que la porte tourne.
        double a = Math.toRadians(tour + angle), cos = Math.cos(a), sin = Math.sin(a);
        int masque = 1 << be.affiche();
        VertexConsumer consumer = buffers.getBuffer(RenderType.cutout());
        for (Direction face : FACES) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(null, face, random)) {
                int teinte = quad.getTintIndex();
                if (teinte >= NORMAL && (teinte % 10 & masque) == 0) continue;
                if (teinte >= BRILLE) {
                    consumer.putBulkData(pose.last(), quad, 1F, 1F, 1F, 1F, LightTexture.FULL_BRIGHT, overlay);
                    continue;
                }
                Direction d = quad.getDirection();
                float ombre;
                if (d.getAxis().isVertical() || !quad.isShade()) ombre = level.getShade(d, quad.isShade());
                else {
                    double nx = d.getStepX() * cos + d.getStepZ() * sin, nz = -d.getStepX() * sin + d.getStepZ() * cos;
                    ombre = (float) (level.getShade(Direction.EAST, true) * nx * nx + level.getShade(Direction.NORTH, true) * nz * nz);
                }
                consumer.putBulkData(pose.last(), quad, ombre, ombre, ombre, 1F, light, overlay);
            }
        }
        pose.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(PorteBlindeeEntity be) {
        BlockPos p = be.getBlockPos();
        return new AABB(p.getX() - 1, p.getY(), p.getZ() - 1, p.getX() + 2, p.getY() + 2, p.getZ() + 2);
    }

    @Override
    public int getViewDistance() {
        return 128;
    }
}

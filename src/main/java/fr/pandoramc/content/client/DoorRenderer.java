package fr.pandoramc.content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.content.ContentDoorBlock;
import fr.pandoramc.content.ContentDoors;
import fr.pandoramc.content.DoorBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ModelEvent;

/** Dessine la porte des blocs qui s'ouvrent (coffre-fort...), tournée autour de sa charnière. */
public class DoorRenderer implements BlockEntityRenderer<DoorBlockEntity> {
    private static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    private final RandomSource random = RandomSource.create();

    public DoorRenderer(BlockEntityRendererProvider.Context context) {}

    /** Charge les modèles des portes (ils ne sont reliés à aucun bloc, donc pas chargés d'office). */
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (ResourceLocation model : ContentDoors.MODELS) event.register(ModelResourceLocation.standalone(model));
    }

    @Override
    public void render(DoorBlockEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = entity.getBlockState();
        Level level = entity.getLevel();
        if (level == null || !(state.getBlock() instanceof ContentDoorBlock block)) return;
        ContentDoorBlock.Door door = block.door();
        BakedModel model = Minecraft.getInstance().getModelManager().getModel(ModelResourceLocation.standalone(door.model()));

        // Même rotation que le modèle du bloc (variante "y" du blockstate) : nord 0, est 90, sud 180, ouest 270.
        Direction facing = state.getValue(HorizontalDirectionalBlock.FACING);
        int quarter = (facing.get2DDataValue() + 2) % 4;
        pose.pushPose();
        pose.translate(0.5f, 0f, 0.5f);
        pose.mulPose(Axis.YP.rotationDegrees(-90f * quarter));
        pose.translate(-0.5f, 0f, -0.5f);

        // Rotation de la porte autour de sa charnière, comme une rotation de cube dans un modèle Minecraft.
        float angle = entity.angle(block, partialTick);
        if (door.drawer()) {
            // Tiroir : le modèle est à sa place dans ce bloc (fermé ou ouvert) ; on le fait glisser depuis là.
            float k = (angle - door.angle()) / 16f;
            if (k != 0f) pose.translate(door.slide()[0] * k, door.slide()[1] * k, door.slide()[2] * k);
        } else if (angle != 0f) {
            float px = door.pivot()[0] / 16f, py = door.pivot()[1] / 16f, pz = door.pivot()[2] / 16f;
            pose.translate(px, py, pz);
            pose.mulPose(Axis.YP.rotationDegrees(angle));
            pose.translate(-px, -py, -pz);
        }

        // Ombrage des faces comme les blocs (haut clair, côtés plus sombres), selon leur orientation dans le monde.
        VertexConsumer consumer = buffers.getBuffer(RenderType.cutout());
        PoseStack.Pose last = pose.last();
        for (Direction side : SIDES) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(state, side, random)) {
                Direction world = quad.getDirection();
                if (world.getAxis().isHorizontal()) for (int i = 0; i < quarter; i++) world = world.getClockWise();
                float shade = level.getShade(world, quad.isShade());
                consumer.putBulkData(last, quad, shade, shade, shade, 1f, light, overlay);
            }
        }
        pose.popPose();
    }

    /** La porte dépasse du bloc en s'ouvrant, et l'armoire forte fait deux blocs de haut : on ne la cache pas trop tôt. */
    @Override
    public AABB getRenderBoundingBox(DoorBlockEntity entity) {
        BlockPos p = entity.getBlockPos();
        return new AABB(p.getX() - 1, p.getY(), p.getZ() - 1, p.getX() + 2, p.getY() + 2, p.getZ() + 2);
    }

    /** Visible de loin, comme le reste du bloc. */
    @Override
    public int getViewDistance() {
        return 128;
    }
}

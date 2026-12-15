package fr.pandoramc.laptop.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.laptop.LaptopBlock;
import fr.pandoramc.laptop.LaptopBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;

/**
 * Dessine l'écran du PC portable : le couvercle tourné autour de la charnière (animé à l'ouverture / fermeture),
 * puis, s'il est allumé, l'image de l'écran (fond de jour ou de nuit selon l'heure du jeu) et l'heure du jeu.
 * L'écran allumé est dessiné en pleine lumière : il se voit dans le noir.
 */
public class LaptopRenderer implements BlockEntityRenderer<LaptopBlockEntity> {
    private static final ModelResourceLocation LID = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/pc_portable_ecran"));
    private static final ResourceLocation WHITE = tex("blanc");
    private static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};

    // Repères du modèle (en pixels, modèle tourné vers le nord) : voir laptop_jeu.py.
    private static final float PIV_Y = 1.125f, PIV_Z = 11.5f;
    private static final float SX0 = 2.5f, SX1 = 13.5f, SY0 = 2.125f, SY1 = 8.875f, SZ = 11.08f;
    private static final int SCREEN_W = 88, SCREEN_H = 54;

    /** Chiffres 3x5 de l'écran (comme les images), ligne par ligne. */
    private static final String[] DIGITS = {"111101101101111", "010110010010111", "110001010100111", "110001010001110",
            "101101111001001", "111100110001110", "011100111101111", "111001010010010", "111101111101111", "111101111001110"};
    private static final String COLON = "000010000010000";

    private final RandomSource random = RandomSource.create();

    public LaptopRenderer(BlockEntityRendererProvider.Context context) {}

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(LID);
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/block/pc_portable/" + name + ".png");
    }

    @Override
    public void render(LaptopBlockEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = entity.getBlockState();
        Level level = entity.getLevel();
        if (level == null || !(state.getBlock() instanceof LaptopBlock)) return;

        // Même rotation que le modèle du bloc : nord 0, est 90, sud 180, ouest 270.
        Direction facing = state.getValue(HorizontalDirectionalBlock.FACING);
        int quarter = (facing.get2DDataValue() + 2) % 4;
        pose.pushPose();
        pose.translate(0.5f, 0f, 0.5f);
        pose.mulPose(Axis.YP.rotationDegrees(-90f * quarter));
        pose.translate(-0.5f, 0f, -0.5f);

        // Couvercle tourné autour de la charnière (axe X).
        float angle = entity.lidAngle(partialTick);
        pose.translate(0f, PIV_Y / 16f, PIV_Z / 16f);
        pose.mulPose(Axis.XP.rotationDegrees(angle));
        pose.translate(0f, -PIV_Y / 16f, -PIV_Z / 16f);

        BakedModel model = Minecraft.getInstance().getModelManager().getModel(LID);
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

        int etat = state.getValue(LaptopBlock.ETAT);
        if (etat >= LaptopBlock.CONNEXION && angle > 0f) drawScreen(level, etat, pose, buffers);
        pose.popPose();
    }

    private void drawScreen(Level level, int etat, PoseStack pose, MultiBufferSource buffers) {
        long time = Math.floorMod(level.getDayTime(), 24000L);
        boolean day = time < 12500L || time >= 23500L;
        String name = switch (etat) {
            case LaptopBlock.CONNEXION -> "ecran_login_vide";
            case LaptopBlock.MOT_DE_PASSE -> "ecran_login";
            case LaptopBlock.BUREAU -> "ecran_bureau";
            default -> "ecran_page";
        };
        PoseStack.Pose last = pose.last();
        VertexConsumer screen = buffers.getBuffer(RenderType.entityCutoutNoCull(tex(name + (day ? "_jour" : "_nuit"))));
        quad(screen, last, SX1, SY1, SX0, SY0, SZ, 255, 255, 255);

        // Heure du jeu : 0 = 6 h du matin.
        int hours = (int) ((time / 1000L + 6L) % 24L), minutes = (int) (time % 1000L * 60L / 1000L);
        String clock = String.format("%02d:%02d", hours, minutes);
        int width = clock.length() * 4 - 1;
        boolean login = etat == LaptopBlock.CONNEXION || etat == LaptopBlock.MOT_DE_PASSE;
        int x0 = login ? (SCREEN_W - width) / 2 : SCREEN_W - width - 2, y0 = login ? 4 : SCREEN_H - 5;
        int rgb = login ? 0xF2F5F9 : 0xE8EEF6;
        VertexConsumer text = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        float z = SZ - 0.02f;
        for (int c = 0; c < clock.length(); c++) {
            char ch = clock.charAt(c);
            String glyph = ch == ':' ? COLON : DIGITS[ch - '0'];
            for (int k = 0; k < 15; k++) {
                if (glyph.charAt(k) != '1') continue;
                int px = x0 + c * 4 + k % 3, py = y0 + k / 3;
                float xa = SX1 - px / 8f, ya = SY1 - py / 8f;
                quad(text, last, xa, ya, xa - 1 / 8f, ya - 1 / 8f, z, rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255);
            }
        }
    }

    /** Un rectangle tourné vers le nord (vers celui qui regarde l'écran), en pixels du modèle, en pleine lumière. */
    private static void quad(VertexConsumer c, PoseStack.Pose pose, float xLeft, float yTop, float xRight, float yBottom, float z,
                             int r, int g, int b) {
        float s = 1 / 16f;
        vertex(c, pose, xLeft * s, yTop * s, z * s, 0f, 0f, r, g, b);
        vertex(c, pose, xLeft * s, yBottom * s, z * s, 0f, 1f, r, g, b);
        vertex(c, pose, xRight * s, yBottom * s, z * s, 1f, 1f, r, g, b);
        vertex(c, pose, xRight * s, yTop * s, z * s, 1f, 0f, r, g, b);
    }

    private static void vertex(VertexConsumer c, PoseStack.Pose pose, float x, float y, float z, float u, float v, int r, int g, int b) {
        c.addVertex(pose, x, y, z).setColor(r, g, b, 255).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0f, 0f, -1f);
    }

    /** Visible de loin, comme le reste du bloc. */
    @Override
    public int getViewDistance() {
        return 128;
    }
}

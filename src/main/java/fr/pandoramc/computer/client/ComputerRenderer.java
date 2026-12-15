package fr.pandoramc.computer.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.computer.ComputerBlock;
import fr.pandoramc.computer.ComputerBlockEntity;
import fr.pandoramc.computer.ComputerSpec;
import fr.pandoramc.computer.Computers;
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
 * Dessine ce qui bouge ou brille sur les ordinateurs : l'écran rabattable des portables (tourné autour de la charnière),
 * les néons (pleine lumière, visibles dans le noir), et l'écran allumé avec l'heure du jeu (fond de jour ou de nuit).
 */
public class ComputerRenderer implements BlockEntityRenderer<ComputerBlockEntity> {
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/block/pc_portable/blanc.png");
    private static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    private static final String[] DIGITS = {"111101101101111", "010110010010111", "110001010100111", "110001010001110",
            "101101111001001", "111100110001110", "011100111101111", "111001010010010", "111101111101111", "111101111001110"};
    private static final String COLON = "000010000010000";

    private final RandomSource random = RandomSource.create();

    public ComputerRenderer(BlockEntityRendererProvider.Context context) {}

    private static ModelResourceLocation model(String name) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/ordinateurs/" + name));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (ComputerSpec spec : Computers.SPECS) {
            if (spec.lid()) event.register(model(spec.id() + "_ecran"));
            if (spec.glowLid()) event.register(model(spec.id() + "_ecran_neon"));
            if (spec.glowBase()) event.register(model(spec.id() + "_neon"));
        }
    }

    @Override
    public void render(ComputerBlockEntity entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = entity.getBlockState();
        Level level = entity.getLevel();
        if (level == null || !(state.getBlock() instanceof ComputerBlock block)) return;
        ComputerSpec spec = block.spec();

        // Même rotation que le modèle du bloc : nord 0, est 90, sud 180, ouest 270.
        int quarter = (state.getValue(HorizontalDirectionalBlock.FACING).get2DDataValue() + 2) % 4;
        pose.pushPose();
        pose.translate(0.5f, 0f, 0.5f);
        pose.mulPose(Axis.YP.rotationDegrees(-90f * quarter));
        pose.translate(-0.5f, 0f, -0.5f);

        if (spec.glowBase()) drawModel(model(spec.id() + "_neon"), state, level, quarter, pose, buffers, LightTexture.FULL_BRIGHT, overlay, true);

        float angle = ComputerBlockEntity.OPEN;
        if (spec.lid()) {
            angle = entity.lidAngle(partialTick);
            pose.translate(0f, spec.pivotY() / 16f, spec.pivotZ() / 16f);
            pose.mulPose(Axis.XP.rotationDegrees(angle));
            pose.translate(0f, -spec.pivotY() / 16f, -spec.pivotZ() / 16f);
            drawModel(model(spec.id() + "_ecran"), state, level, quarter, pose, buffers, light, overlay, false);
            if (spec.glowLid()) drawModel(model(spec.id() + "_ecran_neon"), state, level, quarter, pose, buffers, LightTexture.FULL_BRIGHT, overlay, true);
        }

        int etat = state.getValue(ComputerBlock.ETAT);
        if (etat >= ComputerBlock.CONNEXION && angle > 0f) drawScreen(spec, level, etat, pose, buffers);
        pose.popPose();
    }

    private void drawModel(ModelResourceLocation location, BlockState state, Level level, int quarter, PoseStack pose,
                           MultiBufferSource buffers, int light, int overlay, boolean glow) {
        BakedModel model = Minecraft.getInstance().getModelManager().getModel(location);
        VertexConsumer consumer = buffers.getBuffer(RenderType.cutout());
        PoseStack.Pose last = pose.last();
        for (Direction side : SIDES) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(state, side, random)) {
                Direction world = quad.getDirection();
                if (world.getAxis().isHorizontal()) for (int i = 0; i < quarter; i++) world = world.getClockWise();
                float shade = glow ? 1f : level.getShade(world, quad.isShade());
                consumer.putBulkData(last, quad, shade, shade, shade, 1f, light, overlay);
            }
        }
    }

    private static ResourceLocation screenTexture(ComputerSpec spec, String name, boolean day) {
        String j = day ? "_jour" : "_nuit";
        String path = spec.screenFamily().equals("std")
                ? "textures/block/pc_portable/ecran_" + name + j + ".png"
                : "textures/block/ordinateurs/ecrans/" + spec.screenFamily() + "/" + name + j + ".png";
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    private void drawScreen(ComputerSpec spec, Level level, int etat, PoseStack pose, MultiBufferSource buffers) {
        long time = Math.floorMod(level.getDayTime(), 24000L);
        boolean day = time < 12500L || time >= 23500L;
        String name = switch (etat) {
            case ComputerBlock.CONNEXION -> "login_vide";
            case ComputerBlock.MOT_DE_PASSE -> "login";
            case ComputerBlock.BUREAU -> "bureau";
            default -> "page";
        };
        VertexConsumer screen = buffers.getBuffer(RenderType.entityCutoutNoCull(screenTexture(spec, name, day)));
        for (ComputerSpec.Panel p : spec.panels()) {
            pushPanel(pose, p);
            quad(screen, pose.last(), p.x1(), p.y1(), p.x0(), p.y0(), p.z(), p.u0(), p.u1(), 255, 255, 255);
            pose.popPose();
        }
        if (!spec.clock()) return;

        // Heure du jeu (0 = 6 h du matin), en chiffres de 3x5 pixels d'écran.
        int hours = (int) ((time / 1000L + 6L) % 24L), minutes = (int) (time % 1000L * 60L / 1000L);
        String clock = String.format("%02d:%02d", hours, minutes);
        int width = clock.length() * 4 - 1, sw = spec.screenW(), sh = spec.screenH();
        boolean login = etat == ComputerBlock.CONNEXION || etat == ComputerBlock.MOT_DE_PASSE;
        int x0 = login ? (sw - width) / 2 : sw - width - 2, y0 = login ? 4 : sh - 5;
        int rgb = login ? 0xF2F5F9 : 0xE8EEF6;
        VertexConsumer text = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        for (int c = 0; c < clock.length(); c++) {
            char ch = clock.charAt(c);
            String glyph = ch == ':' ? COLON : DIGITS[ch - '0'];
            for (int k = 0; k < 15; k++) {
                if (glyph.charAt(k) != '1') continue;
                int px = x0 + c * 4 + k % 3, py = y0 + k / 3;
                for (ComputerSpec.Panel p : spec.panels()) {
                    float pu0 = p.u0() * sw, pu1 = p.u1() * sw;
                    if (px + 0.5f < pu0 || px + 0.5f >= pu1) continue;
                    float sx = (p.x1() - p.x0()) / (pu1 - pu0), sy = (p.y1() - p.y0()) / sh;
                    float xa = p.x1() - (px - pu0) * sx, ya = p.y1() - py * sy;
                    pushPanel(pose, p);
                    quad(text, pose.last(), xa, ya, xa - sx, ya - sy, p.z() - 0.02f, 0f, 1f, rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255);
                    pose.popPose();
                    break;
                }
            }
        }
    }

    /** Place une dalle : tournée autour de Y pour les côtés de l'écran incurvé. */
    private static void pushPanel(PoseStack pose, ComputerSpec.Panel p) {
        pose.pushPose();
        if (p.rot() != 0f) {
            pose.translate(p.ox() / 16f, 0f, p.oz() / 16f);
            pose.mulPose(Axis.YP.rotationDegrees(p.rot()));
            pose.translate(-p.ox() / 16f, 0f, -p.oz() / 16f);
        }
    }

    /** Un rectangle tourné vers le nord, en pixels du modèle, en pleine lumière ; u0 à gauche (x le plus grand). */
    private static void quad(VertexConsumer c, PoseStack.Pose pose, float xLeft, float yTop, float xRight, float yBottom, float z,
                             float u0, float u1, int r, int g, int b) {
        float s = 1 / 16f;
        vertex(c, pose, xLeft * s, yTop * s, z * s, u0, 0f, r, g, b);
        vertex(c, pose, xLeft * s, yBottom * s, z * s, u0, 1f, r, g, b);
        vertex(c, pose, xRight * s, yBottom * s, z * s, u1, 1f, r, g, b);
        vertex(c, pose, xRight * s, yTop * s, z * s, u1, 0f, r, g, b);
    }

    private static void vertex(VertexConsumer c, PoseStack.Pose pose, float x, float y, float z, float u, float v, int r, int g, int b) {
        c.addVertex(pose, x, y, z).setColor(r, g, b, 255).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0f, 0f, -1f);
    }

    @Override
    public int getViewDistance() {
        return 128;
    }
}

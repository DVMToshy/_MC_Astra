package fr.pandoraedit.client;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoraedit.EditNetwork;
import fr.pandoraedit.Hitboxes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Éditeur d'un bloc (touche K) : panneau à droite, le monde reste visible.
 *  - Position : X / Y / Z avec − et +, pas ¼ px / 1 px / 4 px, « Remettre en place » (flèches et Page ↑/↓ aussi).
 *  - Hitbox : « Actualiser la hitbox depuis le modèle » → aperçu 3D (actuelle en orange, nouvelle en bleu)
 *    → « Appliquer à tous » les blocs de ce type, ou « Annuler ». « Revenir à l'ancienne » retire la hitbox choisie.
 */
public class EditorScreen extends Screen {
    private static final int W = 232;
    private static final int TEXT = 0xFFF2F2F2, GREY = 0xFFA8ABB2, ORANGE = 0xFFFFB35C, BLUE = 0xFF7CC8FF, RED = 0xFFFF8A80;

    private enum Phase { IDLE, PREVIEW, DONE }

    private final BlockPos pos;
    private Phase phase = Phase.IDLE;
    private double[][] computed;
    private VoxelShape computedShape;
    private String error;
    private int left, top, height2;

    EditorScreen(BlockPos pos) {
        super(Component.literal("Éditeur de bloc"));
        this.pos = pos;
    }

    private BlockState state() {
        return Minecraft.getInstance().level.getBlockState(pos);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        left = width - W - 8;
        top = 8;
        int r = left + W - 8;
        // Pas
        double[] steps = {1 / 64d, 1 / 16d, 4 / 16d};
        String[] names = {"¼ px", "1 px", "4 px"};
        for (int i = 0; i < 3; i++) {
            double s = steps[i];
            boolean on = Math.abs(EditorClient.step - s) < 1e-9;
            addRenderableWidget(new Flat(r - (3 - i) * 30 + 2, top + 30, 28, 14, names[i], on ? Flat.SELECTED : Flat.NORMAL, () -> {
                EditorClient.step = s;
                rebuildWidgets();
            }));
        }
        // X / Y / Z
        Direction[][] dirs = {{Direction.WEST, Direction.EAST}, {Direction.DOWN, Direction.UP}, {Direction.NORTH, Direction.SOUTH}};
        for (int i = 0; i < 3; i++) {
            int y = top + 50 + i * 20;
            Direction minus = dirs[i][0], plus = dirs[i][1];
            addRenderableWidget(new Flat(r - 100, y, 20, 16, "−", Flat.NORMAL, () -> EditorClient.nudge(minus, EditorClient.step)));
            addRenderableWidget(new Flat(r - 20, y, 20, 16, "+", Flat.NORMAL, () -> EditorClient.nudge(plus, EditorClient.step)));
        }
        addRenderableWidget(new Flat(r - 100, top + 112, 100, 16, "Remettre en place", Flat.NORMAL, () -> EditorClient.set(Vec3.ZERO)));

        // Hitbox
        int y = top + 156;
        boolean custom = Hitboxes.has(state().getBlock());
        switch (phase) {
            case IDLE -> {
                addRenderableWidget(new Flat(left + 8, y + 14, W - 16, 18, "Actualiser la hitbox depuis le modèle", Flat.PRIMARY, this::compute));
                if (custom) addRenderableWidget(new Flat(left + 8, y + 36, W - 16, 16, "Revenir à l'ancienne hitbox", Flat.NORMAL, this::revert));
                height2 = (custom ? y + 56 : y + 36) - top + (error == null ? 4 : 10 + 10 * font.split(Component.literal(error), W - 16).size());
            }
            case PREVIEW -> {
                addRenderableWidget(new Flat(left + 8, y + 108, W - 16 - 64, 18, "Appliquer à tous", Flat.PRIMARY, this::apply));
                addRenderableWidget(new Flat(r - 60, y + 108, 60, 18, "Annuler", Flat.NORMAL, () -> {
                    phase = Phase.IDLE;
                    rebuildWidgets();
                }));
                height2 = y + 152 - top;
            }
            case DONE -> {
                addRenderableWidget(new Flat(left + 8, y + 108, W - 16, 16, "Revenir à l'ancienne hitbox", Flat.NORMAL, this::revert));
                height2 = y + 130 - top;
            }
        }
    }

    private void compute() {
        try {
            computed = ModelHitbox.compute(state());
            computedShape = Hitboxes.preview(state(), computed);
            error = null;
            phase = Phase.PREVIEW;
        } catch (ModelHitbox.Failure e) {
            error = e.getMessage();
        } catch (RuntimeException e) {
            error = "Calcul impossible : " + e;
        }
        rebuildWidgets();
    }

    private void apply() {
        PacketDistributor.sendToServer(new EditNetwork.SetHitboxPayload(state().getBlock(), computed));
        phase = Phase.DONE;
        rebuildWidgets();
    }

    private void revert() {
        PacketDistributor.sendToServer(new EditNetwork.SetHitboxPayload(state().getBlock(), new double[0][]));
        phase = Phase.IDLE;
        computed = null;
        rebuildWidgets();
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || state().isAir() || !EditNetwork.canEdit(mc.player)) onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (EditorClient.MODE.matches(key, scan) || key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (EditorClient.key(key, mods)) return true;
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Pas de fond flou : on voit le bloc bouger dans le monde.
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        BlockState state = state();
        g.fill(left, top, left + W, top + height2, 0xD0121418);
        g.renderOutline(left, top, W, height2, 0x30FFFFFF);
        g.fill(8, 8, 8 + font.width("Éditeur · K ou Échap pour fermer") + 12, 24, 0xB0121418);
        g.drawString(font, "Éditeur · K ou Échap pour fermer", 14, 12, TEXT, false);

        g.drawString(font, state.getBlock().getName(), left + 8, top + 8, TEXT, false);
        g.drawString(font, "x " + pos.getX() + " · y " + pos.getY() + " · z " + pos.getZ(), left + 8, top + 19, GREY, false);
        g.drawString(font, "POSITION", left + 8, top + 33, GREY, false);
        Vec3 o = EditorClient.current();
        double[] v = {o.x, o.y, o.z};
        String[] axes = {"X", "Y (hauteur)", "Z"};
        int r = left + W - 8;
        for (int i = 0; i < 3; i++) {
            int y = top + 50 + i * 20;
            g.fill(left + 8, y - 2, r + 0, y + 18, 0x14FFFFFF);
            g.drawString(font, axes[i], left + 14, y + 4, TEXT, false);
            String s = EditorClient.px(v[i]);
            g.drawString(font, s, r - 50 - font.width(s) / 2, y + 4, TEXT, false);
        }
        g.drawString(font, "Flèches, Page ↑/↓", left + 8, top + 116, GREY, false);
        g.fill(left + 8, top + 136, r, top + 137, 0x1AFFFFFF);
        g.drawString(font, "HITBOX", left + 8, top + 144, GREY, false);

        int y = top + 156;
        VoxelShape current = currentShape(state);
        switch (phase) {
            case IDLE -> {
                String now = Hitboxes.has(state.getBlock()) ? "Actuelle : hitbox choisie dans l'éditeur" : "Actuelle : " + count(current) + " boîte" + (count(current) > 1 ? "s" : "");
                g.drawString(font, now, left + 8, y, TEXT, false);
                if (error != null) {
                    int yy = y + (Hitboxes.has(state.getBlock()) ? 62 : 40);
                    for (FormattedCharSequence line : font.split(Component.literal(error), W - 16)) {
                        g.drawString(font, line, left + 8, yy, RED, false);
                        yy += 10;
                    }
                }
            }
            case PREVIEW, DONE -> {
                VoxelShape next = computedShape;
                preview(g, state, left + 8, y, current, next);
                int lx = left + 116;
                g.fill(lx, y + 8, lx + 12, y + 10, ORANGE);
                g.drawString(font, "Actuelle", lx + 16, y + 5, TEXT, false);
                g.fill(lx, y + 22, lx + 12, y + 24, BLUE);
                g.drawString(font, "Nouvelle : " + count(next) + " boîte" + (count(next) > 1 ? "s" : ""), lx + 16, y + 19, TEXT, false);
                String note = phase == Phase.DONE
                        ? "Appliquée à tous les blocs « " + state.getBlock().getName().getString() + " »."
                        : "Calculée depuis les cubes du modèle.";
                int yy = y + 38;
                for (FormattedCharSequence line : font.split(Component.literal(note), W - 124)) {
                    g.drawString(font, line, lx, yy, phase == Phase.DONE ? BLUE : GREY, false);
                    yy += 10;
                }
                if (phase == Phase.PREVIEW) {
                    String all = "Tous les « " + state.getBlock().getName().getString() + " » du monde prendront cette hitbox.";
                    int ny = y + 132;
                    for (FormattedCharSequence line : font.split(Component.literal(all), W - 16)) {
                        g.drawString(font, line, left + 8, ny, GREY, false);
                        ny += 10;
                    }
                }
            }
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    /** Forme actuelle du bloc, sans le décalage de l'éditeur. */
    private VoxelShape currentShape(BlockState state) {
        Minecraft mc = Minecraft.getInstance();
        VoxelShape s = state.getShape(mc.level, pos);
        Vec3 o = EditorClient.current();
        return s.isEmpty() ? Shapes.block() : s.move(-o.x, -o.y, -o.z);
    }

    private static int count(VoxelShape s) {
        return s.toAabbs().size();
    }

    /**
     * Petite vue 3D : le bloc, la hitbox actuelle (orange) et la nouvelle (bleu), cadrés sur le tout
     * (un modèle qui dépasse de son bloc reste dans le cadre).
     */
    private void preview(GuiGraphics g, BlockState state, int x, int y, VoxelShape current, VoxelShape next) {
        g.fill(x, y, x + 100, y + 100, 0x40000000);
        AABB box = new AABB(0, 0, 0, 1, 1, 1);
        if (!current.isEmpty()) box = box.minmax(current.bounds());
        if (!next.isEmpty()) box = box.minmax(next.bounds());
        double ext = Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize()));
        Vec3 c = box.getCenter();
        PoseStack ps = g.pose();
        g.enableScissor(x, y, x + 100, y + 100);
        ps.pushPose();
        ps.translate(x + 50, y + 50, 150);
        float s = (float) (36 / Math.max(1, ext));
        ps.scale(s, -s, s);
        ps.mulPose(Axis.XP.rotationDegrees(30));
        ps.mulPose(Axis.YP.rotationDegrees(225));
        ps.translate(-c.x, -c.y, -c.z);
        Lighting.setupFor3DItems();
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state, ps, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        g.flush();
        VertexConsumer lines = g.bufferSource().getBuffer(RenderType.lines());
        edges(ps, lines, current, 255, 179, 92);
        edges(ps, lines, next, 124, 200, 255);   // par-dessus l'orange là où elles sont pareilles
        g.flush();
        ps.popPose();
        g.disableScissor();
    }

    /** Contour d'une forme, comme le contour de sélection du jeu (les boîtes collées ne font qu'un seul contour). */
    private static void edges(PoseStack ps, VertexConsumer vc, VoxelShape shape, int r, int gr, int b) {
        PoseStack.Pose pose = ps.last();
        shape.forAllEdges((x1, y1, z1, x2, y2, z2) -> {
            float dx = (float) (x2 - x1), dy = (float) (y2 - y1), dz = (float) (z2 - z1);
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6f) return;
            dx /= len;
            dy /= len;
            dz /= len;
            vc.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(r, gr, b, 255).setNormal(pose, dx, dy, dz);
            vc.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(r, gr, b, 255).setNormal(pose, dx, dy, dz);
        });
    }

    /** Bouton plat, dans le style des autres menus PandoraMC. */
    static final class Flat extends AbstractButton {
        static final int NORMAL = 0, PRIMARY = 1, SELECTED = 2;
        private final int style;
        private final Runnable action;

        Flat(int x, int y, int w, int h, String label, int style, Runnable action) {
            super(x, y, w, h, Component.literal(label));
            this.style = style;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean hover = isHoveredOrFocused();
            int bg = switch (style) {
                case PRIMARY -> hover ? 0xFF9AD8FF : 0xFF7CC8FF;
                case SELECTED -> 0xFFFFFFFF;
                default -> hover ? 0x40FFFFFF : 0x20FFFFFF;
            };
            int fg = style == NORMAL ? 0xFFFFFFFF : 0xFF0B1A26;
            g.fill(getX(), getY(), getX() + width, getY() + height, bg);
            if (style == NORMAL) g.renderOutline(getX(), getY(), width, height, 0x24FFFFFF);
            var font = Minecraft.getInstance().font;
            g.drawString(font, getMessage(), getX() + (width - font.width(getMessage())) / 2, getY() + (height - 8) / 2 + 1, fg, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}

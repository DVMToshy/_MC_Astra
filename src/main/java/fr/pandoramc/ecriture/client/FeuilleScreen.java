package fr.pandoramc.ecriture.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.ecriture.Ecriture;
import fr.pandoramc.ecriture.Feuille;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringUtil;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Feuille ouverte en grand.
 * - Glisser la souris = dessiner (crayon gris, stylo bleu, trait fin ou épais) ; la gomme efface seulement le crayon.
 * - Un simple clic pose le curseur : on tape au clavier pour écrire à cet endroit (Entrée = ligne suivante).
 * - Ctrl+Z ou « Annuler » revient en arrière ; Échap ou « Ranger » ferme et garde ce qui est écrit.
 * Sans crayon ni stylo sur soi, on peut seulement lire.
 */
public class FeuilleScreen extends Screen {
    private static final int W = Feuille.W, H = Feuille.H, LINE = FeuilleDessin.LINE;
    private static final int BAR_W = 74, BTN_H = 20, BTN_GAP = 3, GROUP_GAP = 6;

    private enum Tool { CRAYON, STYLO, GOMME }

    /** Ligne de texte en cours de modification. */
    private static final class Line {
        int x, y, ink;
        String text;

        Line(int x, int y, int ink, String text) {
            this.x = x; this.y = y; this.ink = ink; this.text = text;
        }

        Line copy() {
            return new Line(x, y, ink, text);
        }
    }

    private record Snapshot(byte[] pixels, List<Line> lines) {}

    private record Button(int x, int y, int w, String label, Runnable action, java.util.function.BooleanSupplier selected, ItemStack icon) {}

    private final InteractionHand hand;
    private final boolean hasCrayon, hasStylo, editable;
    private final byte[] pixels;
    /** Usure de la feuille (aspect propre à elle) et son papier abîmé, alpha 0 = déchiré. */
    private final int seed, usure;
    private final int[] paper;
    private final List<Line> lines = new ArrayList<>();
    private final Deque<Snapshot> undo = new ArrayDeque<>();
    private final List<Button> buttons = new ArrayList<>();
    private Tool tool;
    private boolean thick, changed, saved;

    private DynamicTexture texture;
    private ResourceLocation textureId;
    private boolean textureDirty = true;

    private int k = 2, left, top;
    // souris
    private boolean pressing, moved;
    private int pressX, pressY, lastX, lastY;
    // curseur de texte
    private boolean cursor;
    private Line editing;
    private int cursorX, cursorY;

    public static void open(InteractionHand hand) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !Ecriture.is(mc.player.getItemInHand(hand), Ecriture.FEUILLE)) return;
        mc.setScreen(new FeuilleScreen(hand));
    }

    /** Lecture seule d'une feuille qui n'est pas en main (feuille punaisée sur un tableau...). */
    public static Screen viewer(ItemStack stack) {
        return new FeuilleScreen(stack.get(Ecriture.CONTENU.get()));
    }

    private final boolean viewOnly;

    /** Place de la feuille à l'écran : x, y, largeur, hauteur. */
    public int[] paperRect() {
        return new int[] {left, top, W * k, H * k};
    }

    private FeuilleScreen(Feuille f) {
        super(Component.literal("Feuille"));
        this.hand = InteractionHand.MAIN_HAND;
        this.hasCrayon = false;
        this.hasStylo = false;
        this.editable = false;
        this.viewOnly = true;
        this.tool = Tool.CRAYON;
        this.pixels = f == null ? new byte[W * H] : f.pixels().clone();
        this.seed = f != null && f.seed() != 0 ? f.seed() : new java.util.Random().nextInt() | 1;
        this.usure = f == null ? 0 : f.usure();
        this.paper = fr.pandoramc.ecriture.Usure.paper(seed, usure);
        if (f != null) for (Feuille.Note n : f.notes()) lines.add(new Line(n.x(), n.y(), n.ink(), n.text()));
    }

    private FeuilleScreen(InteractionHand hand) {
        super(Component.literal("Feuille"));
        Minecraft mc = Minecraft.getInstance();
        this.hand = hand;
        this.hasCrayon = Ecriture.has(mc.player, Ecriture.CRAYON);
        this.hasStylo = Ecriture.has(mc.player, Ecriture.STYLO);
        this.editable = hasCrayon || hasStylo;
        this.viewOnly = false;
        this.tool = hasCrayon ? Tool.CRAYON : Tool.STYLO;
        Feuille f = mc.player.getItemInHand(hand).get(Ecriture.CONTENU.get());
        this.pixels = f == null ? new byte[W * H] : f.pixels().clone();
        this.seed = f != null && f.seed() != 0 ? f.seed() : new java.util.Random().nextInt() | 1;
        this.usure = f == null ? 0 : f.usure();
        this.paper = fr.pandoramc.ecriture.Usure.paper(seed, usure);
        if (f != null) for (Feuille.Note n : f.notes()) lines.add(new Line(n.x(), n.y(), n.ink(), n.text()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        k = Math.max(1, Math.min(4, Math.min((height - 24) / H, (width - BAR_W - 24) / W)));
        if (texture == null) {
            texture = new DynamicTexture(new NativeImage(W, H, true));
            textureId = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "feuille_ecran");
            Minecraft.getInstance().getTextureManager().register(textureId, texture);
            textureDirty = true;
        }
        buttons.clear();
        if (!editable) {
            left = (width - W * k) / 2;
            top = (height - H * k) / 2;
            return;
        }
        // Boutons : une colonne à droite de la feuille ; s'ils ne tiennent pas en hauteur, une 2e colonne à côté.
        List<Button> spec = new ArrayList<>();
        List<Integer> gaps = new ArrayList<>();
        if (hasCrayon) { spec.add(new Button(0, 0, BAR_W, "Crayon", () -> setTool(Tool.CRAYON), () -> tool == Tool.CRAYON, stack(Ecriture.CRAYON))); gaps.add(0); }
        if (hasStylo) { spec.add(new Button(0, 0, BAR_W, "Stylo", () -> setTool(Tool.STYLO), () -> tool == Tool.STYLO, stack(Ecriture.STYLO))); gaps.add(0); }
        if (hasCrayon) { spec.add(new Button(0, 0, BAR_W, "Gomme", () -> setTool(Tool.GOMME), () -> tool == Tool.GOMME, ItemStack.EMPTY)); gaps.add(0); }
        spec.add(new Button(0, 0, BAR_W, "Trait fin", () -> thick = false, () -> !thick, ItemStack.EMPTY)); gaps.add(GROUP_GAP);
        spec.add(new Button(0, 0, BAR_W, "Trait épais", () -> thick = true, () -> thick, ItemStack.EMPTY)); gaps.add(0);
        spec.add(new Button(0, 0, BAR_W, "Annuler", this::undo, () -> false, ItemStack.EMPTY)); gaps.add(GROUP_GAP);
        spec.add(new Button(0, 0, BAR_W, "Ranger", this::onClose, () -> false, ItemStack.EMPTY)); gaps.add(GROUP_GAP);
        int ph = H * k;
        int[][] pos = new int[spec.size()][2];
        int col = 0, y = 0;
        for (int i = 0; i < spec.size(); i++) {
            int gy = y == 0 ? 0 : y + BTN_GAP + gaps.get(i);
            if (gy + BTN_H > ph && y > 0) {
                col++;
                gy = 0;
            }
            pos[i][0] = col;
            pos[i][1] = gy;
            y = gy + BTN_H;
        }
        // « Ranger » en bas de sa colonne s'il reste de la place.
        int last = spec.size() - 1;
        if (pos[last][1] < ph - BTN_H) pos[last][1] = ph - BTN_H;
        int barWidth = (col + 1) * BAR_W + col * 6;
        left = (width - (W * k + 10 + barWidth)) / 2;
        top = (height - ph) / 2;
        int bx = left + W * k + 10;
        for (int i = 0; i < spec.size(); i++) {
            Button b = spec.get(i);
            buttons.add(new Button(bx + pos[i][0] * (BAR_W + 6), top + pos[i][1], BAR_W, b.label(), b.action(), b.selected(), b.icon()));
        }
    }

    private static ItemStack stack(ResourceLocation id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(id));
    }

    private void setTool(Tool t) {
        if (editing != null) {
            // On change d'outil : le curseur reste au bout de la ligne, la suite sera une nouvelle ligne.
            cursorX = Math.round(editing.x + FeuilleDessin.width(font, editing.text));
            cursorY = editing.y;
            editing = null;
        }
        tool = t;
    }

    // ---------------------------------------------------------------- dessin

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int pw = W * k, ph = H * k;
        // Papier usé (taches, plis, coins déchirés) + ce qui est écrit, dans une seule image.
        if (textureDirty) {
            FeuilleDessin.fillSheet(texture.getPixels(), paper, pixels, seed, usure);
            texture.upload();
            textureDirty = false;
        }
        RenderSystem.enableBlend();
        g.blit(textureId, left, top, pw, ph, 0, 0, W, H, W, H);
        RenderSystem.disableBlend();

        for (Line l : lines) drawLine(g, l);
        if (editable && cursor && tool != Tool.GOMME && (System.currentTimeMillis() / 500) % 2 == 0) {
            float cx = editing != null ? editing.x + FeuilleDessin.width(font, editing.text) + 0.5F : cursorX;
            int cy = editing != null ? editing.y : cursorY;
            int x = left + Math.round(cx * k);
            g.fill(x, top + cy * k, x + Math.max(1, k / 2), top + (cy + LINE - 1) * k, ink() == Feuille.STYLO ? FeuilleDessin.ENCRE : FeuilleDessin.GRAPHITE);
        }
        if (editable && tool == Tool.GOMME && inPaper(mouseX, mouseY)) {
            int px = toX(mouseX), py = toY(mouseY), r = eraserRadius();
            int x0 = left + (px - r) * k, y0 = top + (py - r) * k, s = (2 * r + 1) * k;
            g.renderOutline(x0, y0, s, s, 0xAA9E4A52);
        }

        for (Button b : buttons) drawButton(g, b, mouseX, mouseY);
        if (!editable && !viewOnly) {
            Component hint = Ui.modern("Il te faut un crayon ou un stylo pour écrire.");
            g.drawString(font, hint, (width - font.width(hint)) / 2, top + ph + 6, Ui.MUTED, false);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x99000000);
    }

    private void drawLine(GuiGraphics g, Line l) {
        g.pose().pushPose();
        g.pose().translate(left + l.x * k, top + l.y * k, 0);
        float s = k * FeuilleDessin.TEXT;
        g.pose().scale(s, s, 1);
        g.drawString(font, FeuilleDessin.styled(l.text), 0, 0, FeuilleDessin.color(l.ink), false);
        g.pose().popPose();
    }

    private void drawButton(GuiGraphics g, Button b, int mx, int my) {
        boolean sel = b.selected().getAsBoolean(), hover = over(b, mx, my);
        Ui.smoothRound(g, b.x(), b.y(), b.w(), BTN_H, 4, sel ? 0xF0EDEDED : hover ? 0xE0303033 : 0xD01A1A1C);
        int tx = b.x() + 7;
        if (!b.icon().isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(b.x() + 3, b.y() + 2, 0);
            g.renderItem(b.icon(), 0, 0);
            g.pose().popPose();
            tx = b.x() + 22;
        } else if (b.label().equals("Gomme")) {
            g.fill(b.x() + 6, b.y() + 6, b.x() + 16, b.y() + 14, 0xFFCF737A);
            g.fill(b.x() + 6, b.y() + 6, b.x() + 16, b.y() + 8, 0xFFDE8D92);
            tx = b.x() + 22;
        }
        Component label = Ui.modern(b.label());
        g.drawString(font, label, tx, b.y() + (BTN_H - 8) / 2, sel ? 0xFF161616 : Ui.TEXT, false);
    }

    // ---------------------------------------------------------------- souris

    private boolean over(Button b, double mx, double my) {
        return mx >= b.x() && mx < b.x() + b.w() && my >= b.y() && my < b.y() + BTN_H;
    }

    private boolean inPaper(double mx, double my) {
        return mx >= left && mx < left + W * k && my >= top && my < top + H * k;
    }

    private int toX(double mx) {
        return (int) Math.floor((mx - left) / k);
    }

    private int toY(double my) {
        return (int) Math.floor((my - top) / k);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        for (Button b : buttons) {
            if (over(b, mx, my) && button == 0) {
                b.action().run();
                return true;
            }
        }
        if (editable && button == 0 && inPaper(mx, my)) {
            pressing = true;
            moved = false;
            pressX = lastX = toX(mx);
            pressY = lastY = toY(my);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!pressing) return super.mouseDragged(mx, my, button, dx, dy);
        int x = toX(mx), y = toY(my);
        if (!moved) {
            if (x == pressX && y == pressY) return true;
            moved = true;
            startEdit();
            if (tool == Tool.GOMME) erase(pressX, pressY);
            else plot(pressX, pressY);
        }
        stroke(lastX, lastY, x, y);
        lastX = x;
        lastY = y;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (!pressing) return super.mouseReleased(mx, my, button);
        pressing = false;
        if (moved) return true;
        if (tool == Tool.GOMME) {
            startEdit();
            erase(pressX, pressY);
            return true;
        }
        // Simple clic : on pose le curseur (sur une ligne déjà écrite avec cet outil = on la continue).
        editing = null;
        for (int i = lines.size() - 1; i >= 0; i--) {
            Line l = lines.get(i);
            if (l.ink == ink() && pressX >= l.x - 1 && pressX <= l.x + FeuilleDessin.width(font, l.text) + 2
                    && pressY >= l.y - 1 && pressY < l.y + LINE) {
                editing = l;
                break;
            }
        }
        cursorX = Math.max(0, Math.min(W - 3, pressX));
        cursorY = Math.max(0, Math.min(H - LINE, pressY - LINE / 2));
        cursor = true;
        return true;
    }

    private void startEdit() {
        pushUndo();
        if (editing != null) setTool(tool); // fige la ligne en cours
        cursor = false;
        changed = true;
    }

    private byte ink() {
        return tool == Tool.STYLO ? Feuille.STYLO : Feuille.CRAYON;
    }

    private int eraserRadius() {
        return thick ? 4 : 2;
    }

    private void stroke(int x0, int y0, int x1, int y1) {
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
        while (true) {
            if (tool == Tool.GOMME) erase(x0, y0);
            else plot(x0, y0);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 >= dy) { err += dy; x0 += sx; }
            if (e2 <= dx) { err += dx; y0 += sy; }
        }
    }

    private void plot(int x, int y) {
        int s = thick ? 2 : 1;
        for (int i = 0; i < s; i++) for (int j = 0; j < s; j++) set(x + i, y + j);
    }

    private void set(int x, int y) {
        if (x < 0 || y < 0 || x >= W || y >= H) return;
        int i = y * W + x;
        if ((paper[i] >>> 24) == 0) return;   // partie déchirée : plus de papier
        // Le crayon ne couvre pas l'encre du stylo.
        if (tool == Tool.CRAYON && pixels[i] == Feuille.STYLO) return;
        if (pixels[i] != ink()) {
            pixels[i] = ink();
            textureDirty = true;
        }
    }

    /** Gomme : efface le crayon (points et lignes de texte touchées), jamais l'encre. */
    private void erase(int cx, int cy) {
        int r = eraserRadius();
        for (int y = cy - r; y <= cy + r; y++) {
            for (int x = cx - r; x <= cx + r; x++) {
                if (x < 0 || y < 0 || x >= W || y >= H) continue;
                int i = y * W + x;
                if (pixels[i] == Feuille.CRAYON) {
                    pixels[i] = Feuille.VIDE;
                    textureDirty = true;
                }
            }
        }
        lines.removeIf(l -> l.ink == Feuille.CRAYON && cx + r >= l.x && cx - r <= l.x + FeuilleDessin.width(font, l.text)
                && cy + r >= l.y && cy - r < l.y + LINE - 1);
    }

    // ---------------------------------------------------------------- clavier

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (!editable || !cursor || tool == Tool.GOMME || !StringUtil.isAllowedChatCharacter(c)) return super.charTyped(c, modifiers);
        type(c);
        return true;
    }

    private void type(char c) {
        if (editing == null) {
            if (c == ' ') {
                cursorX = Math.min(W - 3, cursorX + 2);
                return;
            }
            if (lines.size() >= Feuille.MAX_NOTES) return;
            pushUndo();
            editing = new Line(cursorX, cursorY, ink(), "");
            lines.add(editing);
        }
        String next = editing.text + c;
        if (next.length() > Feuille.MAX_LEN || editing.x + FeuilleDessin.width(font, next) > W - 1) {
            // Bout de la feuille : on passe à la ligne (le mot commencé part avec).
            String carry = "";
            int space = editing.text.lastIndexOf(' ');
            if (c != ' ' && space > 0 && space < editing.text.length() - 1) {
                carry = editing.text.substring(space + 1);
                editing.text = editing.text.substring(0, space);
            }
            if (!newLine()) return;
            for (char ch : (carry + (c == ' ' ? "" : String.valueOf(c))).toCharArray()) type(ch);
            return;
        }
        editing.text = next;
        changed = true;
    }

    /** Entrée : le curseur descend d'une ligne, au même début de ligne. */
    private boolean newLine() {
        int x = editing != null ? editing.x : cursorX, y = (editing != null ? editing.y : cursorY) + LINE;
        if (y > H - LINE) return false;
        editing = null;
        cursorX = x;
        cursorY = y;
        cursor = true;
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if ((key == GLFW.GLFW_KEY_Z || key == GLFW.GLFW_KEY_W) && hasControlDown() && !hasShiftDown()) {
            undo();
            return true;
        }
        if (editable && cursor && tool != Tool.GOMME) {
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (editing != null && !editing.text.isEmpty()) {
                    editing.text = editing.text.substring(0, editing.text.length() - 1);
                    if (editing.text.isEmpty()) {
                        lines.remove(editing);
                        cursorX = editing.x;
                        cursorY = editing.y;
                        editing = null;
                    }
                    changed = true;
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                newLine();
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    // ---------------------------------------------------------------- annuler / garder

    private void pushUndo() {
        List<Line> copy = new ArrayList<>();
        for (Line l : lines) copy.add(l.copy());
        undo.push(new Snapshot(pixels.clone(), copy));
        while (undo.size() > 30) undo.removeLast();
    }

    private void undo() {
        if (undo.isEmpty()) return;
        Snapshot s = undo.pop();
        System.arraycopy(s.pixels(), 0, pixels, 0, pixels.length);
        lines.clear();
        lines.addAll(s.lines());
        editing = null;
        cursor = false;
        textureDirty = true;
        changed = true;
    }

    @Override
    public void removed() {
        if (editable && changed && !saved) {
            saved = true;
            List<Feuille.Note> notes = new ArrayList<>();
            for (Line l : lines) if (!l.text.isBlank()) notes.add(new Feuille.Note(l.x, l.y, l.ink, l.text));
            PacketDistributor.sendToServer(new Ecriture.Save(hand == InteractionHand.OFF_HAND, Feuille.of(pixels, notes, seed, usure)));
        }
        if (textureId != null) Minecraft.getInstance().getTextureManager().release(textureId);
        super.removed();
    }
}

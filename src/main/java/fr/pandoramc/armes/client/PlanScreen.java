package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Armurerie.Craft;
import fr.pandoramc.armes.PlanItem;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Plan d'arme ouvert devant soi, en largeur : à gauche le nom et l'arme en 3D, à droite tous les ingrédients d'un coup
 * (groupés par item, survol = pièces qu'ils donnent), et « Apprendre ce plan » (le plan disparaît).
 */
public class PlanScreen extends Screen {
    private final InteractionHand hand;
    private final long openedAt = Util.getMillis();
    private float yaw, pitch;
    private boolean rotating, touched;
    private double lastX, lastY;
    private int x0, y0, w, h;

    public PlanScreen(InteractionHand hand) {
        super(Component.literal("Plan d'arme"));
        this.hand = hand;
    }

    @Override
    protected void init() {
        w = Math.min(width - 20, 400);
        h = Math.min(height - 20, 220);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private Craft craft() {
        if (minecraft == null || minecraft.player == null) return null;
        ItemStack s = minecraft.player.getItemInHand(hand);
        if (!(s.getItem() instanceof PlanItem)) return null;
        return Armurerie.craft(s.get(Armurerie.PLAN.get()));
    }

    private int split() {
        return x0 + Math.round(w * 0.5F);
    }

    private int[] learnButton() {
        return new int[]{split() + 8, y0 + h - 30, x0 + w - 14 - split() - 8, 18};
    }

    /** Zone de l'arme (à gauche). */
    private int[] gunArea() {
        return new int[]{x0 + 8, y0 + 48, split() - x0 - 12, h - 56};
    }

    /** Ingrédients groupés par item : item → noms des pièces. */
    private static Map<String, List<String>> groups(Craft c) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (Armurerie.Part p : c.parts()) m.computeIfAbsent(p.item(), k -> new ArrayList<>()).add(p.nom());
        return m;
    }

    private int rowH(int n) {
        int avail = y0 + h - 36 - (y0 + 26);
        return Math.max(10, Math.min(16, avail / Math.max(1, n)));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void tick() {
        // le plan a été appris (ou lâché) : on referme
        if (craft() == null && Util.getMillis() - openedAt > 200) onClose();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        Craft c = craft();
        if (c == null) return;
        // la feuille se déroule à l'ouverture
        float k = Math.min(1, (Util.getMillis() - openedAt) / 180F);
        int hh = Math.max(20, Math.round(h * (0.3F + 0.7F * k)));
        int yy = y0 + (h - hh) / 2;
        Pages.paper(g, x0, yy, w, hh, 0);
        if (k < 1) return;
        int sx = split(), lw = sx - x0 - 22;
        g.drawString(font, Pages.handBig(Pages.fitHand(font, c.nom(), lw)), x0 + 14, y0 + 8, Pages.INK, false);
        g.drawString(font, Pages.hand(Pages.fitHand(font, ArmurerieClient.gunName(c.gun()) + " · base " + c.base() + " %"
                + (c.difficile() ? " · difficile" : ""), lw)), x0 + 14, y0 + 25, Pages.MUTED, false);
        if (c.source().equals("loot")) {
            int col = Armurerie.rareteCouleur(c);
            // couleur de la rareté, assombrie pour se lire sur le papier
            int dark = 0xFF000000 | (((col >> 16 & 0xFF) * 3 / 5) << 16) | (((col >> 8 & 0xFF) * 3 / 5) << 8) | ((col & 0xFF) * 3 / 5);
            g.drawString(font, Pages.hand("Rareté : " + Armurerie.rarete(c).nom()), x0 + 14, y0 + 36, dark, false);
        }
        // trait de crayon entre l'arme et les ingrédients
        g.fill(sx, y0 + 10, sx + 1, y0 + h - 10, 0x30000000);
        int[] ga = gunArea();
        if (!touched && !rotating) yaw = (float) Math.sin(Util.getMillis() / 1800.0) * 25;
        g.enableScissor(ga[0], ga[1], ga[0] + ga[2], ga[1] + ga[3]);
        Pages.gun(g, c, ga[0] + ga[2] / 2F, ga[1] + ga[3] / 2F, ga[2] * 0.9F, ga[3] * 0.8F, yaw, pitch, 1);
        g.disableScissor();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        int ix = sx + 8, iw = x0 + w - 14 - ix;
        g.drawString(font, Pages.handBig("Ingrédients"), ix, y0 + 8, Pages.INK, false);
        Map<String, List<String>> gr = groups(c);
        int rh = rowH(gr.size()), iy = y0 + 28, k = 0;
        List<String> hoverParts = null;
        for (Map.Entry<String, List<String>> e : gr.entrySet()) {
            int yy = iy + k * rh;
            ItemStack ic = Pages.icon(e.getKey());
            int n = e.getValue().size();
            ArmurerieClient.item(g, ic, ix, yy + (rh - 12) / 2, 12);
            String line = (n > 1 ? n + " × " : "") + ic.getHoverName().getString();
            g.drawString(font, Pages.hand(Pages.fitHand(font, line, iw - 16)), ix + 15, yy + (rh - 8) / 2, Pages.INK, false);
            if (ArmurerieClient.in(mx, my, ix, yy, iw, rh)) hoverParts = e.getValue();
            k++;
        }
        int[] b = learnButton();
        boolean known = Armurerie.knows(minecraft.player, c);
        Pages.plate(g, font, known ? "Déjà appris" : "Apprendre ce plan", b[0], b[1], b[2], b[3],
                ArmurerieClient.in(mx, my, b[0], b[1], b[2], b[3]), true, !known);
        if (hoverParts != null) {
            String txt = "Pour : " + String.join(", ", hoverParts).toLowerCase();
            Component tc = Pages.hand(Pages.fitHand(font, txt, w - 20));
            int tw = font.width(tc) + 10, tx = Math.max(4, Math.min(mx + 8, width - tw - 4));
            g.pose().translate(0, 0, 50);
            Pages.paper(g, tx, my - 19, tw, 15, 0);
            g.drawString(font, tc, tx + 5, my - 15, Pages.INK, false);
        }
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        Craft c = craft();
        if (c == null) return super.mouseClicked(mx, my, button);
        int[] b = learnButton();
        if (ArmurerieClient.in(mx, my, b[0], b[1], b[2], b[3])) {
            if (!Armurerie.knows(minecraft.player, c)) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 1.0F));
                PacketDistributor.sendToServer(new Armurerie.ActionPayload("apprendre", hand == InteractionHand.OFF_HAND ? "autre" : "main"));
            }
            return true;
        }
        int[] ga = gunArea();
        if (ArmurerieClient.in(mx, my, ga[0], ga[1], ga[2], ga[3])) {
            rotating = true;
            touched = true;
            lastX = mx;
            lastY = my;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (rotating) {
            yaw += (float) (mx - lastX) * 1.2F;
            pitch = Math.max(-80, Math.min(80, pitch + (float) (my - lastY) * 1.2F));
            lastX = mx;
            lastY = my;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        rotating = false;
        return super.mouseReleased(mx, my, button);
    }

}

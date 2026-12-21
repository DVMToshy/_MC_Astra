package fr.pandoramc.armes.client;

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

/** Plan d'arme ouvert devant soi : l'arme, ses ingrédients, et « Apprendre ce plan » (le plan disparaît). */
public class PlanScreen extends Screen {
    private final InteractionHand hand;
    private final long openedAt = Util.getMillis();
    private float yaw, pitch;
    private boolean rotating, touched;
    private double lastX, lastY;
    private int scroll;
    private int x0, y0, w, h;

    public PlanScreen(InteractionHand hand) {
        super(Component.literal("Plan d'arme"));
        this.hand = hand;
    }

    @Override
    protected void init() {
        w = Math.min(width - 20, 300);
        h = Math.min(height - 20, 250);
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

    private int[] learnButton() {
        return new int[]{x0 + 14, y0 + h - 30, w - 28, 18};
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
        g.drawString(font, Ui.modernTitle(ArmurerieClient.fit(font, c.nom(), w - 28)), x0 + 14, y0 + 10, Pages.INK, false);
        g.drawString(font, Ui.modern(ArmurerieClient.gunName(c.gun()) + " · " + c.parts().size() + " pièces · base " + c.base() + " %"),
                x0 + 14, y0 + 25, Pages.MUTED, false);
        int gh = Math.round(h * 0.36F);
        if (!touched && !rotating) yaw = (float) Math.sin(Util.getMillis() / 1800.0) * 25;
        g.enableScissor(x0 + 4, y0 + 38, x0 + w - 4, y0 + 38 + gh);
        Pages.gun(g, c, x0 + w / 2F, y0 + 38 + gh / 2F, w * 0.8F, gh * 0.9F, yaw, pitch, 1);
        g.disableScissor();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        int iy = y0 + 42 + gh;
        g.drawString(font, Ui.modernBold("Ingrédients"), x0 + 14, iy, Pages.INK, false);
        int rows = Math.max(1, (y0 + h - 36 - (iy + 13)) / 15);
        scroll = Math.max(0, Math.min(scroll, c.parts().size() - rows));
        Pages.ingredients(g, font, c, null, x0 + 14, iy + 13, w - 28, rows, scroll);
        int[] b = learnButton();
        boolean known = Armurerie.knows(minecraft.player, c);
        int bg = known ? 0x22000000 : ArmurerieClient.in(mx, my, b[0], b[1], b[2], b[3]) ? 0xFF2B2620 : 0xFF3A332B;
        Ui.smoothRound(g, b[0], b[1], b[2], b[3], 5, bg);
        Component bt = Ui.modernBold(known ? "Tu connais déjà ce plan" : "Apprendre ce plan");
        g.drawString(font, bt, b[0] + (b[2] - font.width(bt)) / 2, b[1] + 5, known ? 0x66000000 : 0xFFEAE3D2, false);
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
        int gh = Math.round(h * 0.36F);
        if (ArmurerieClient.in(mx, my, x0, y0 + 38, w, gh)) {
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

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        scroll -= (int) Math.signum(sy);
        return true;
    }
}

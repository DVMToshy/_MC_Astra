package fr.pandoramc.station.client;

import fr.pandoramc.station.MerchantSettings;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu F6 › Systèmes › PNJ : réglages des marchands. Pour l'instant, de combien la péremption des aliments
 * ralentit dans le coffre de vente des marchands de faction (0 % = normale, 100 % = ne périme plus).
 */
public class MerchantSystemScreen extends Screen {
    private static final int W = 300, H = 132, PAD = 12;
    private static final int[] STEPS = {-10, -1, 1, 10};
    private final Screen parent;
    private final long openedAt = Util.getMillis();

    public MerchantSystemScreen(Screen parent) {
        super(Component.literal("PNJ"));
        this.parent = parent;
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return Math.max(4, (height - H) / 2 - 10);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x0 = x0(), y0 = y0();
        float appear = Math.min(1F, (Util.getMillis() - openedAt) / 180F);
        g.pose().pushPose();
        g.pose().translate(0, (1F - appear) * 6F, 0);
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xD8141619);
        g.drawString(font, Ui.modernTitle("PNJ"), x0 + PAD + 2, y0 + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Réglages des marchands"), x0 + PAD + 2, y0 + 21, 0xFFA2A6AD, false);
        boolean closeHover = in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20);
        Ui.smoothRound(g, x0 + W - PAD - 20, y0 + 7, 20, 20, 5, closeHover ? 0x33FFFFFF : 0x18FFFFFF);
        Ui.icon(g, SystemsScreen.icon("fermer"), x0 + W - PAD - 15, y0 + 12, 10);
        g.fill(x0, y0 + 36, x0 + W, y0 + 37, 0x18FFFFFF);

        int cx = x0 + PAD, cy = y0 + 48, cw = W - 2 * PAD;
        Ui.smoothRound(g, cx, cy, cw, 72, 7, 0x14FFFFFF);
        g.drawString(font, Ui.modernBold("Péremption dans le coffre de vente"), cx + 10, cy + 9, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Les aliments déposés chez un marchand de faction"), cx + 10, cy + 21, 0xFFA8ACB3, false);
        g.drawString(font, Ui.modern("périment moins vite (100 % = plus du tout)."), cx + 10, cy + 31, 0xFFA8ACB3, false);
        int pct = MerchantSettings.chestSlowPct();
        String value = pct == 0 ? "Normale" : pct >= 100 ? "Arrêtée" : "Ralentie de " + pct + " %";
        g.drawString(font, Ui.modernBig(value), cx + 10, cy + 50, pct > 0 ? 0xFF7BD88F : Ui.TEXT, false);
        int bx = cx + cw - 10;
        for (int i = STEPS.length - 1; i >= 0; i--) {
            Component c = Ui.modern((STEPS[i] > 0 ? "+" : "−") + Math.abs(STEPS[i]));
            int w = font.width(c) + 12;
            bx -= w;
            boolean over = in(mouseX, mouseY, bx, cy + 47, w, 16);
            Ui.smoothRound(g, bx, cy + 47, w, 16, 5, over ? 0x40FFFFFF : 0x20FFFFFF);
            g.drawString(font, c, bx + 6, cy + 51, Ui.TEXT, false);
            bx -= 4;
        }
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x0 = x0(), y0 = y0();
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20)) {
            click();
            onClose();
            return true;
        }
        int cx = x0 + PAD, cy = y0 + 48, cw = W - 2 * PAD;
        int bx = cx + cw - 10;
        for (int i = STEPS.length - 1; i >= 0; i--) {
            Component c = Ui.modern((STEPS[i] > 0 ? "+" : "−") + Math.abs(STEPS[i]));
            int w = font.width(c) + 12;
            bx -= w;
            if (in(mouseX, mouseY, bx, cy + 47, w, 16)) {
                click();
                int next = Math.clamp(MerchantSettings.chestSlowPct() + STEPS[i], 0, 100);
                PacketDistributor.sendToServer(new MerchantSettings.SettingsPayload(next));
                return true;
            }
            bx -= 4;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}

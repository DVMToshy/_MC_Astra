package fr.pandoramc.comptes.client;

import java.util.List;

import fr.pandoramc.comptes.LedgerBlockEntity;
import fr.pandoramc.comptes.Ledgers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Le livre de comptes ouvert en grand (clic droit sur le bloc) : la double page en cours, lisible, mise à jour en direct
 * pendant que le marchand écrit. « ◀ » montre la double page d'avant quand le livre en a une.
 */
public class LedgerScreen extends Screen {
    private static final int PAGE_W = 180, PAGE_H = 236, ROW = 17, TOP = 34;
    private static final int PAPER = 0xFFF1E6CC, PAPER_DARK = 0xFFE2D3B2, RULE = 0x5578A0C8, MARGIN = 0x66C0504A;
    private static final int INK = 0xFF26304A, FAINT = 0xFF7A7466;
    private final BlockPos pos;
    private boolean before;

    private LedgerScreen(BlockPos pos) {
        super(Component.literal("Livre de comptes"));
        this.pos = pos;
    }

    public static void open(BlockPos pos) {
        Minecraft.getInstance().setScreen(new LedgerScreen(pos));
    }

    private LedgerBlockEntity ledger() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        return mc.level.getBlockEntity(pos) instanceof LedgerBlockEntity l ? l : null;
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (ledger() == null || mc.player == null || mc.player.distanceToSqr(pos.getCenter()) > 64) onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int left() {
        return width / 2 - PAGE_W;
    }

    private int top() {
        return Math.max(4, height / 2 - PAGE_H / 2);
    }

    /** Zone du bouton « ◀ » / « ▶ » sous le livre. */
    private boolean onToggle(double mx, double my) {
        int x = width / 2 - 40, y = top() + PAGE_H + 6;
        return mx >= x && mx < x + 80 && my >= y && my < y + 14;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        LedgerBlockEntity l = ledger();
        if (l != null && !l.previous().isEmpty() && onToggle(mx, my)) {
            before = !before;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        LedgerBlockEntity l = ledger();
        if (l == null) return;
        if (l.previous().isEmpty()) before = false;
        List<Ledgers.Entry> entries = before ? l.previous() : l.entries();
        int x0 = left(), y0 = top();
        // Couverture puis les deux pages.
        g.fill(x0 - 6, y0 - 5, x0 + 2 * PAGE_W + 6, y0 + PAGE_H + 5, 0xFF5A2E1E);
        for (int p = 0; p < 2; p++) page(g, entries, p, x0 + p * PAGE_W, y0);
        g.fill(x0 + PAGE_W - 1, y0, x0 + PAGE_W + 1, y0 + PAGE_H, 0x44000000);
        if (!l.previous().isEmpty()) {
            String t = before ? "Page actuelle ▶" : "◀ Page d'avant";
            boolean hover = onToggle(mx, my);
            g.drawCenteredString(font, t, width / 2, y0 + PAGE_H + 9, hover ? 0xFFFFFFFF : 0xFFCFC6B4);
        }
    }

    private void page(GuiGraphics g, List<Ledgers.Entry> entries, int p, int x, int y) {
        g.fill(x, y, x + PAGE_W, y + PAGE_H, PAPER);
        // Ombre près de la reliure.
        if (p == 0) g.fill(x + PAGE_W - 6, y, x + PAGE_W, y + PAGE_H, 0x1A000000);
        else g.fill(x, y, x + 6, y + PAGE_H, 0x1A000000);
        g.fill(x, y + PAGE_H - 3, x + PAGE_W, y + PAGE_H, PAPER_DARK);

        String head = p == 0 ? "Comptes" : "suite";
        g.drawString(font, head, x + PAGE_W / 2 - font.width(head) / 2, y + 12, FAINT, false);
        int colDate = x + 8, colText = x + 34, colAmount = x + PAGE_W - 8;
        for (int r = 0; r < Ledgers.LINES; r++) {
            int ly = y + TOP + r * ROW + ROW - 3;
            g.fill(x + 4, ly, x + PAGE_W - 4, ly + 1, RULE);
        }
        g.fill(colText - 4, y + TOP - 4, colText - 3, y + TOP + Ledgers.LINES * ROW, MARGIN);
        g.fill(colAmount - 38, y + TOP - 4, colAmount - 37, y + TOP + Ledgers.LINES * ROW, MARGIN);

        for (int r = 0; r < Ledgers.LINES; r++) {
            int i = p * Ledgers.LINES + r;
            if (i >= entries.size()) break;
            Ledgers.Entry e = entries.get(i);
            int ty = y + TOP + r * ROW + 3;
            g.drawString(font, "J" + e.day(), colDate, ty, FAINT, false);
            g.drawString(font, e.amount(), colAmount - font.width(e.amount()), ty, INK, false);
            // Libellé : réduit s'il est long, coupé s'il ne tient toujours pas.
            int room = colAmount - 42 - colText;
            String text = e.text();
            float k = Math.max(0.7F, Math.min(1F, room / (float) Math.max(1, font.width(text))));
            if (font.width(text) * k > room) text = font.plainSubstrByWidth(text, (int) (room / k) - font.width("…")) + "…";
            g.pose().pushPose();
            g.pose().translate(colText, ty + (1 - k) * 4, 0);
            g.pose().scale(k, k, 1);
            g.drawString(font, text, 0, 0, INK, false);
            g.pose().popPose();
        }
    }
}

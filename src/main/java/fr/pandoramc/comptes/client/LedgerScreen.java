package fr.pandoramc.comptes.client;

import java.util.List;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.comptes.LedgerBlockEntity;
import fr.pandoramc.comptes.Ledgers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;

/**
 * Le livre de comptes ouvert en grand (clic droit sur le bloc) : la double page en cours, sur le même papier usé que le
 * bloc (texture livre_comptes_encre.png), mise à jour en direct pendant que le marchand écrit. Colonnes : jour | donné |
 * reçu (et le nom RP du client dessous). Un nom trop long est écrit plus petit, sur deux lignes s'il le faut ; la ligne survolée s'affiche en entier.
 * « ◀ Page d'avant » montre la double page d'avant quand le livre en a une.
 */
public class LedgerScreen extends Screen {
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/block/livre_comptes_encre.png");
    /** Une page dans la texture : 78 x 112 px, 16 px par pixel du modèle. */
    private static final int TW = 78, TH = 112;
    private static final int INK = 0xFF26304A, FAINT = 0xFF6E6450;
    private final BlockPos pos;
    private boolean before;
    /** Échelle écran / texture, et coin haut-gauche de la page de gauche. */
    private float k = 2F;
    private int x0, y0;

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
    protected void init() {
        k = Math.max(1F, Math.min(2.2F, Math.min((height - 36) / (float) TH, (width / 2F - 12) / TW)));
        x0 = Math.round(width / 2F - TW * k);
        y0 = Math.max(8, Math.round(height / 2F - TH * k / 2 - 6));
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

    /** Position écran d'une distance u (en pixels du modèle) sur la page. */
    private float px(float u) {
        return u * 16 * k;
    }

    private int pageW() {
        return Math.round(TW * k);
    }

    private int pageH() {
        return Math.round(TH * k);
    }

    /** Zone du bouton « ◀ » / « ▶ » sous le livre. */
    private boolean onToggle(double mx, double my) {
        int x = width / 2 - 45, y = y0 + pageH() + 7;
        return mx >= x && mx < x + 90 && my >= y && my < y + 14;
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
        int pw = pageW(), ph = pageH();
        cover(g, x0 - 7, y0 - 6, x0 + 2 * pw + 7, y0 + ph + 6);
        // Les deux pages : le papier jauni et taché du bloc.
        g.blit(TEX, x0, y0, pw, ph, 0, 0, TW, TH, 256, 256);
        g.blit(TEX, x0 + pw, y0, pw, ph, TW, 0, TW, TH, 256, 256);
        g.fill(x0 + pw, y0, x0 + pw + 1, y0 + ph, 0x40000000);
        Ledgers.Entry hovered = null;
        for (int p = 0; p < 2; p++) {
            Ledgers.Entry h = page(g, entries, p, x0 + p * pw, mx, my);
            if (h != null) hovered = h;
        }
        if (!l.previous().isEmpty()) {
            String t = before ? "Page actuelle ▶" : "◀ Page d'avant";
            g.drawCenteredString(font, t, width / 2, y0 + ph + 10, onToggle(mx, my) ? 0xFFFFFFFF : 0xFFCFC6B4);
        }
        if (hovered != null) {
            String got = hovered.received().isEmpty() ? "" : " contre " + hovered.received();
            List<Component> tip = new java.util.ArrayList<>();
            tip.add(Component.literal(hovered.full()));
            if (!hovered.who().isEmpty()) tip.add(Component.literal("Client : " + hovered.who()));
            tip.add(Component.literal(hovered.text() + got));
            g.renderComponentTooltip(font, tip, mx, my);
        }
    }

    /** Couverture de cuir élimé autour des pages. */
    private void cover(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.fill(x1, y1, x2, y2, 0xFF3B2016);
        g.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, 0xFF4A2A1C);
        // Plaques usées, toujours les mêmes pour un livre donné.
        long seed = pos.asLong() * 31 + 7;
        for (int i = 0; i < 14; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            int bx = (int) Math.floorMod(seed >>> 16, (long) (x2 - x1 - 8)), by = (int) Math.floorMod(seed >>> 40, (long) (y2 - y1 - 4));
            boolean side = (i & 1) == 0;
            int w = side ? 3 + i % 5 : 2, h = side ? 2 : 3 + i % 6;
            int c = i % 3 == 0 ? 0xFF6E4A30 : 0xFF5A3826;
            g.fill(x1 + bx, y1 + by, x1 + bx + w, y1 + by + h, c);
        }
        // Coins renforcés, frottés.
        int c = 0xFF2A2119;
        g.fill(x1, y1, x1 + 8, y1 + 8, c);
        g.fill(x2 - 8, y1, x2, y1 + 8, c);
        g.fill(x1, y2 - 8, x1 + 8, y2, c);
        g.fill(x2 - 8, y2 - 8, x2, y2, c);
    }

    /** Écrit la page p ; rend la ligne survolée par la souris (ou null). */
    private Ledgers.Entry page(GuiGraphics g, List<Ledgers.Entry> entries, int p, int x, int mx, int my) {
        int pw = pageW();
        float row = px(Ledgers.LINE_H), first = y0 + px(Ledgers.LINE0);
        String head = p == 0 ? "Comptes" : "suite";
        g.drawString(font, head, x + pw / 2 - font.width(head) / 2, y0 + Math.round(5 * k), FAINT, false);
        int cDate = x + Math.round(px(Ledgers.COL_DATE)), cRecu = x + Math.round(px(Ledgers.COL_RECU));
        small(g, "Donné", cDate + 3, (int) first - 8, FAINT);
        small(g, "Reçu", cRecu + 3, (int) first - 8, FAINT);
        Ledgers.Entry hovered = null;
        for (int r = 0; r < Ledgers.LINES; r++) {
            int i = p * Ledgers.LINES + r;
            if (i >= entries.size()) break;
            Ledgers.Entry e = entries.get(i);
            float top = first + r * row;
            // Date sur deux lignes (« 20/12 » puis « 21:37 »), le client sous ce qu'il a donné.
            pair(g, e.date(), e.hour(), FAINT, x + 2, cDate - 1, top, row);
            cell(g, e.text(), cDate + 3, cRecu - 3, top, row);
            if (e.who().isEmpty()) cell(g, e.received(), cRecu + 3, x + pw - 4, top, row);
            else pair(g, e.received(), e.who(), INK, cRecu + 3, x + pw - 4, top, row);
            if (mx >= x && mx < x + pw && my >= top && my < top + row) hovered = e;
        }
        return hovered;
    }

    private void small(GuiGraphics g, String s, int x, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.drawString(font, s, 0, 0, color, false);
        g.pose().popPose();
    }

    /** Un nom dans sa case : taille normale s'il tient, sinon plus petit, puis sur deux lignes, puis coupé « … ». */
    private void cell(GuiGraphics g, String text, int x1, int x2, float top, float row) {
        if (text.isEmpty()) return;
        float room = x2 - x1, w = font.width(text);
        float s = Math.min(1F, room / w);
        if (s >= 0.8F) {
            draw(g, text, x1, top + row / 2 - 4.5F * s, s);
            return;
        }
        // Deux lignes, à la plus grande taille qui tient dans la hauteur de la ligne.
        s = Math.min(0.8F, (row - 1) / 18F);
        List<FormattedText> lines = font.getSplitter().splitLines(text, (int) (room / s), Style.EMPTY);
        String a = lines.get(0).getString(), b = lines.size() > 1 ? lines.get(1).getString() : "";
        if (lines.size() > 2) b = font.plainSubstrByWidth(b, (int) (room / s) - font.width("…")) + "…";
        float y = top + row / 2 - 9 * s;
        draw(g, a, x1, y, s);
        draw(g, b, x1, y + 9 * s, s);
    }

    /** Deux lignes dans une case : a (couleur donnée) puis b (plus pâle) ; chacune réduite puis coupée si trop longue. */
    private void pair(GuiGraphics g, String a, String b, int color, int x1, int x2, float top, float row) {
        if (b.isEmpty()) {
            if (color == INK) cell(g, a, x1, x2, top, row);
            else line(g, a, x1, x2, top + row / 2 - 4.5F, 1F, color);
            return;
        }
        float s = Math.min(0.8F, (row - 1) / 18F), y = top + row / 2 - 9 * s;
        if (!a.isEmpty()) line(g, a, x1, x2, y, s, color);
        line(g, b, x1, x2, a.isEmpty() ? top + row / 2 - 4.5F * s : y + 9 * s, s, FAINT);
    }

    /** Une ligne à la taille s au plus, réduite jusqu'à 0,55 pour tenir, puis coupée « … ». */
    private void line(GuiGraphics g, String text, int x1, int x2, float y, float s, int color) {
        float room = x2 - x1, w = Math.max(1, font.width(text));
        float k = Math.max(0.55F, Math.min(s, room / w));
        if (w * k > room) text = font.plainSubstrByWidth(text, (int) (room / k) - font.width("…")) + "…";
        draw(g, text, x1, y + (s - k) * 4.5F, k, color);
    }

    private void draw(GuiGraphics g, String s, float x, float y, float scale) {
        draw(g, s, x, y, scale, INK);
    }

    private void draw(GuiGraphics g, String s, float x, float y, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, s, 0, 0, color, false);
        g.pose().popPose();
    }
}

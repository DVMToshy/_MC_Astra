package fr.pandoramc.imprimante.client;

import fr.pandoramc.imprimante.PrinterMenu;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;

/**
 * Vieille imprimante : un pupitre en plastique beige jauni (comme le modèle ORBIX 24), à gauche le bac « papier vierge »,
 * à droite le bac où sortent les impressions, au milieu l'écran à cristaux liquides et la cartouche d'encre ;
 * dessous le panneau Bluetooth (terminal relié, ou terminaux proches à relier) puis l'inventaire du joueur.
 */
public class PrinterScreen extends AbstractContainerScreen<PrinterMenu> {
    private static final int W = 220;
    private static final int X = 12;
    private static final int BOX = 20;
    private static final int PITCH = 22;
    private static final int OFF = -10000;
    private static final int SIZE = PrinterMenu.SIZE;

    private static final int BEIGE = 0xFFC9BC93, BEIGE_D = 0xFFA89A72, BEIGE_L = 0xFFDCD1AC, INK = 0xFF3A3328;
    private static final int TRAY = 0xFF2A2622;

    private static final int PAPER_X = 22, OUT_X = W - 22 - BOX, SLOT_Y = 40;

    private final Player player;
    private int places = -1;
    private int invY, invH, bagY, rowsY;
    /** Panneau Bluetooth : haut, hauteur ; état vu au dernier placement (pour replacer quand il change). */
    private int btY, btH, btSig = -1;
    private static final int INK_Y = 58, ROW = 16;

    public PrinterScreen(PrinterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.player = inventory.player;
        this.imageWidth = W;
    }

    @Override
    protected void init() {
        layout();
        super.init();
        topPos = Math.max(2, (height - imageHeight) / 2);
    }

    private void layout() {
        places = Equipment.bagPlaces(player);
        btSig = signature();
        btY = 86;
        btH = menu.linked() ? 34 : 18 + Math.max(1, menu.nearCount()) * ROW;
        invY = btY + btH + 6;
        bagY = places > 0 ? invY + 18 : 0;
        rowsY = places > 0 ? bagY + BOX + 6 : invY + 8;
        invH = rowsY + BOX + 4 + BOX + 8 - invY;
        imageHeight = invY + invH + 4;
        for (Slot slot : menu.slots) {
            int i = slot.index, bx = OFF, by = OFF;
            if (i == PrinterMenu.PAPER) { bx = PAPER_X; by = SLOT_Y; }
            else if (i == PrinterMenu.OUT) { bx = OUT_X; by = SLOT_Y; }
            else if (i == PrinterMenu.INK) { bx = W / 2 - 40; by = INK_Y; }
            else {
                int inv = i - SIZE + 9; // 9-35 puis 0-8 (numérotés ici 36-44)
                if (inv <= 17) { bx = X + (inv - 9) * PITCH; by = rowsY; }
                else if (inv <= 25) { if (places > 0) { bx = X + (inv - 18) * PITCH; by = bagY; } }
                else if (inv >= 36 && inv <= 44) { bx = X + (inv - 36) * PITCH; by = rowsY + BOX + 4; }
            }
            slot.x = bx == OFF ? OFF : bx + 2;
            slot.y = by == OFF ? OFF : by + 2;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (Equipment.bagPlaces(player) != places || signature() != btSig) {
            layout();
            topPos = Math.max(2, (height - imageHeight) / 2);
        }
    }

    private int signature() {
        return menu.linked() ? -2 : menu.nearCount();
    }

    /** Clic sur « Connecter » d'un terminal proche. */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && !menu.linked()) {
            for (int k = 0; k < menu.nearCount(); k++) {
                int[] r = connectBox(k);
                if (mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
                    if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, k);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private int[] connectBox(int k) {
        return new int[] {leftPos + W - 14 - 64, topPos + btY + 16 + k * ROW, 64, 14};
    }

    private static int dist(int[] d) {
        return (int) Math.round(Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]));
    }

    private static String dir(int[] d) {
        if (Math.abs(d[0]) < 2 && Math.abs(d[2]) < 2) return d[1] > 0 ? "au-dessus" : d[1] < 0 ? "en dessous" : "ici";
        String ns = d[2] < -1 ? "nord" : d[2] > 1 ? "sud" : "", ew = d[0] > 1 ? "est" : d[0] < -1 ? "ouest" : "";
        return ns.isEmpty() ? ew : ew.isEmpty() ? ns : ns + "-" + ew;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        if (menu.getCarried().isEmpty() && hoveredSlot != null && !hoveredSlot.hasItem()) {
            String tip = hoveredSlot.index == PrinterMenu.PAPER ? "Papier vierge : mets du papier ici"
                    : hoveredSlot.index == PrinterMenu.OUT ? "Les pages imprimées sortiront ici"
                    : hoveredSlot.index == PrinterMenu.INK ? "Cartouche d'encre (20 pages chacune)" : null;
            if (tip != null) g.renderTooltip(font, Component.literal(tip), mouseX, mouseY);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x0 = leftPos, y0 = topPos, w = imageWidth;
        boolean paper = menu.getSlot(PrinterMenu.PAPER).hasItem();
        long t = System.currentTimeMillis();

        // Coque en plastique jauni, avec une ombre en bas et quelques taches.
        Ui.smoothRound(g, x0, y0, w, invY + 4, 8, BEIGE_D);
        Ui.smoothRound(g, x0, y0, w, invY, 8, BEIGE);
        g.fillGradient(x0 + 4, y0 + 2, x0 + w - 4, y0 + 10, 0x40FFFFFF, 0x00FFFFFF);
        g.fill(x0 + 150, y0 + 82, x0 + 153, y0 + 84, 0x30402C10);
        g.fill(x0 + 30, y0 + 86, x0 + 32, y0 + 87, 0x30402C10);

        // En-tête : marque et modèle.
        g.drawString(font, Ui.modernBold("ORBIX"), x0 + 10, y0 + 7, INK, false);
        g.drawString(font, Ui.modern("24 · matricielle"), x0 + 10 + font.width(Ui.modernBold("ORBIX")) + 4, y0 + 7, 0xFF6E634B, false);

        // Voyants : marche (vert), papier (rouge, clignote quand il n'y en a pas).
        int lx = x0 + w - 12;
        led(g, lx, y0 + 8, 0xFF47E05C);
        boolean blink = !paper && (t / 400) % 2 == 0;
        led(g, lx - 10, y0 + 8, blink ? 0xFFFF3A26 : 0xFF4A1A14);

        // Bac papier vierge (gauche) et bac des impressions (droite) : creux sombres.
        tray(g, x0 + PAPER_X - 12, y0 + 22, BOX + 24, 56);
        tray(g, x0 + OUT_X - 12, y0 + 22, BOX + 24, 56);
        label(g, "Papier", x0 + PAPER_X + BOX / 2, y0 + 26);
        label(g, "vierge", x0 + PAPER_X + BOX / 2, y0 + 64);
        label(g, "Pages", x0 + OUT_X + BOX / 2, y0 + 26);
        label(g, "sorties", x0 + OUT_X + BOX / 2, y0 + 64);

        // Au milieu : l'écran LCD vert et le chemin du papier.
        int cx = x0 + w / 2, ly = y0 + 30;
        Ui.smoothRound(g, cx - 46, ly - 2, 92, 26, 4, 0xFF3B3528);
        g.fill(cx - 43, ly + 1, cx + 43, ly + 21, 0xFF8FA36A);
        g.fill(cx - 43, ly + 1, cx + 43, ly + 3, 0x30FFFFFF);
        int cart = menu.getSlot(PrinterMenu.INK).getItem().getCount();
        int ink = menu.ink() + cart * fr.pandoramc.imprimante.Printers.INK_PER_CARTRIDGE;
        String l1 = !paper ? "PAS DE PAPIER" : ink <= 0 ? "PAS D'ENCRE" : !menu.linked() ? "NON RELIÉE" : "PRÊTE";
        String l2 = paper ? menu.getSlot(PrinterMenu.PAPER).getItem().getCount() + " feuille(s)" : "Ajoute du papier";
        g.drawString(font, Component.literal(l1), cx - font.width(l1) / 2, ly + 3, 0xFF22301A, false);
        g.drawString(font, Component.literal(l2), cx - font.width(l2) / 2, ly + 12, 0xFF3A4A2A, false);

        // Cartouche d'encre et jauge (doses restantes de la cartouche en place).
        int gx = cx - 14, gy = y0 + INK_Y + 2;
        g.drawString(font, Ui.modern("Encre"), gx, gy, 0xFF6E634B, false);
        int gw = 54, fillW = Math.round(gw * Math.min(1F, menu.ink() / (float) fr.pandoramc.imprimante.Printers.INK_PER_CARTRIDGE));
        Ui.smoothRound(g, gx, gy + 10, gw, 6, 3, 0xFF3B3528);
        if (fillW > 0) Ui.smoothRound(g, gx, gy + 10, Math.max(4, fillW), 6, 3, menu.ink() <= 3 ? 0xFFD0532E : 0xFF2B2F3A);
        String pages = ink + " p.";
        g.drawString(font, Ui.modern(pages), gx + gw - font.width(Ui.modern(pages)), gy, INK, false);

        // Panneau Bluetooth.
        int py = y0 + btY;
        Ui.smoothRound(g, x0 + 6, py, w - 12, btH, 6, BEIGE_D);
        Ui.smoothRound(g, x0 + 7, py + 1, w - 14, btH - 2, 5, 0xFFBFB188);
        boolean on = menu.linked();
        led(g, x0 + 15, py + 8, on ? 0xFF3D8BD9 : (t / 600) % 2 == 0 ? 0xFF3D8BD9 : 0xFF2A3A55);
        g.drawString(font, Ui.modernBold("Bluetooth"), x0 + 22, py + 4, INK, false);
        if (on) {
            int[] d = menu.link();
            String where = "Reliée au terminal à " + dist(d) + " bloc" + (dist(d) > 1 ? "s" : "") + (dir(d).isEmpty() ? "" : " (" + dir(d) + ")");
            g.drawString(font, Ui.modern(where), x0 + 12, py + 15, INK, false);
            g.drawString(font, Ui.modern("Pour changer, déconnecte-la depuis l'appli Document."), x0 + 12, py + 24, 0xFF6E634B, false);
        } else if (menu.nearCount() == 0) {
            g.drawString(font, Ui.modern("Aucun terminal libre à moins de 12 blocs."), x0 + 12, py + 18, 0xFF6E634B, false);
        } else {
            for (int k = 0; k < menu.nearCount(); k++) {
                int[] d = menu.near(k);
                int ry = py + 16 + k * ROW;
                String name = "Terminal à " + dist(d) + " bloc" + (dist(d) > 1 ? "s" : "") + (dir(d).isEmpty() ? "" : " (" + dir(d) + ")");
                g.drawString(font, Ui.modern(name), x0 + 12, ry + 3, INK, false);
                int[] r = connectBox(k);
                boolean hov = mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3];
                Ui.smoothRound(g, r[0], r[1], r[2], r[3], 4, hov ? 0xFF5AA0E6 : 0xFF3D8BD9);
                Component c = Ui.modern("Connecter");
                g.drawString(font, c, r[0] + (r[2] - font.width(c)) / 2, r[1] + 3, 0xFFFFFFFF, false);
            }
        }

        // Cadre sombre de l'inventaire du joueur.
        Ui.smoothRound(g, x0 + 4, y0 + invY, w - 8, invH, 8, 0xEB121418);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + X, y0 + bagY - 10, 0xFF9A9EA5, false);

        int selected = SIZE + 27 + player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive()) continue;
            int sx = x0 + slot.x - 2, sy = y0 + slot.y - 2;
            if (slot.index < SIZE) {
                Ui.smoothRound(g, sx, sy, BOX, BOX, 4, 0xFF4A443A);
                Ui.smoothRound(g, sx + 1, sy + 1, BOX - 2, BOX - 2, 3, 0xFF1C1A17);
                if (slot.index == PrinterMenu.PAPER && !slot.hasItem()) sheet(g, sx + 5, sy + 3, 0x50E8E0C8);
                if (slot.index == PrinterMenu.OUT && !slot.hasItem()) { sheet(g, sx + 5, sy + 3, 0x30E8E0C8); }
                if (slot.index == PrinterMenu.INK && !slot.hasItem()) g.fill(sx + 6, sy + 5, sx + 14, sy + 15, 0x40E8E0C8);
            } else Ui.smoothRound(g, sx, sy, BOX, BOX, 5, slot.index == selected ? 0x36FFFFFF : 0x14FFFFFF);
        }
    }

    private void label(GuiGraphics g, String s, int cx, int y) {
        Component c = Ui.modern(s);
        g.drawString(font, c, cx - font.width(c) / 2, y, BEIGE_L, false);
    }

    /** Creux sombre d'un bac. */
    private static void tray(GuiGraphics g, int x, int y, int w, int h) {
        Ui.smoothRound(g, x, y, w, h, 5, BEIGE_L);
        Ui.smoothRound(g, x, y, w, h - 1, 5, TRAY);
        g.fill(x + 3, y + 1, x + w - 3, y + 3, 0x40000000);
    }

    /** Silhouette de feuille dans une case vide. */
    private static void sheet(GuiGraphics g, int x, int y, int c) {
        g.fill(x, y, x + 10, y + 14, c);
        for (int k = 0; k < 4; k++) g.fill(x + 2, y + 3 + k * 3, x + 8 - (k % 2) * 2, y + 4 + k * 3, 0x30000000);
    }

    private static void led(GuiGraphics g, int x, int y, int c) {
        Ui.smoothRound(g, x - 3, y - 3, 6, 6, 3, 0xFF2A2622);
        Ui.smoothRound(g, x - 2, y - 2, 4, 4, 2, c);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // Tout est dessiné dans renderBg.
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (!slot.isHighlightable()) return;
        Ui.smoothRound(g, slot.x - 2, slot.y - 2, BOX, BOX, 5, slot.index < SIZE ? 0x30FFFFFF : 0x24FFFFFF);
    }
}

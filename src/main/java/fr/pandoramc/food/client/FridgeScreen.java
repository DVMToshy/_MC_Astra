package fr.pandoramc.food.client;

import fr.pandoramc.food.FoodSettings;
import fr.pandoramc.food.FridgeMenu;
import fr.pandoramc.food.Fridges;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;

/**
 * Frigo « Givre » (maquette, version A) : un panneau de verre bleu givré, des traces de givre
 * dans les coins, les 27 cases du frigo en verre glacé, puis l'inventaire du joueur en dessous.
 */
public class FridgeScreen extends AbstractContainerScreen<FridgeMenu> {
    private static final int W = 212;
    private static final int PAD = 8;
    private static final int BOX = 20;
    private static final int PITCH = 22;
    private static final int HEAD = 30;
    private static final int OFF = -10000;

    private static final int ICE = 0xFFE8F7FF;
    private static final int SOFT = 0xC8EBF8FF;

    private final Player player;
    private int places = -1;
    private int gridY, footY, lineY, bagY, rowsY;

    public FridgeScreen(FridgeMenu menu, Inventory inventory, Component title) {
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
        gridY = PAD + HEAD;
        footY = gridY + 3 * PITCH + 2;
        lineY = footY + 14;
        bagY = lineY + 18;
        rowsY = places > 0 ? bagY + BOX + 6 : lineY + 8;
        imageHeight = rowsY + BOX + 4 + BOX + PAD;

        for (Slot slot : menu.slots) {
            int i = slot.index;
            int bx = OFF, by = OFF;
            if (i < Fridges.SIZE) {
                bx = PAD + (i % 9) * PITCH;
                by = gridY + (i / 9) * PITCH;
            } else {
                int inv = i - Fridges.SIZE + 9; // 9-35 puis 0-8 (numérotés ici 36-44)
                if (inv <= 17) {
                    bx = PAD + (inv - 9) * PITCH;
                    by = rowsY;
                } else if (inv <= 25) {
                    if (places > 0) {
                        bx = PAD + (inv - 18) * PITCH;
                        by = bagY;
                    }
                } else if (inv >= 36 && inv <= 44) {
                    bx = PAD + (inv - 36) * PITCH;
                    by = rowsY + BOX + 4;
                }
            }
            slot.x = bx == OFF ? OFF : bx + 2;
            slot.y = by == OFF ? OFF : by + 2;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (Equipment.bagPlaces(player) != places) {
            layout();
            topPos = Math.max(2, (height - imageHeight) / 2);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    /** Ce que fait le froid, d'après les réglages de Systèmes › Nourriture. */
    private static String coldText() {
        FoodSettings.Settings s = FoodSettings.get();
        if (!s.fridge() || s.fridgePct() <= 0) return "Le froid est coupé";
        int pct = Math.min(100, s.fridgePct());
        if (pct >= 100) return "Ne périme plus · −100 %";
        double factor = 100.0 / (100 - pct);
        String f = Math.abs(factor - Math.round(factor)) < 0.05 ? String.valueOf(Math.round(factor))
                : String.format(java.util.Locale.FRANCE, "%.1f", factor);
        return "Périme " + f + "× moins vite · −" + pct + " %";
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x0 = leftPos, y0 = topPos, w = imageWidth, h = imageHeight, r = 10;

        // Verre givré : bord clair, puis dégradé bleu clair en haut → bleu nuit en bas.
        Ui.smoothRound(g, x0 - 1, y0 - 1, w + 2, h + 2, r + 1, 0x80DCF5FF);
        Ui.smoothRound(g, x0, y0, w, 2 * r, r, 0xE0467EA6);
        Ui.smoothRound(g, x0, y0 + h - 2 * r, w, 2 * r, r, 0xEC1C3349);
        g.fillGradient(x0, y0 + r, x0 + w, y0 + h - r, 0xE0467EA6, 0xEC1C3349);
        // Lueur intérieure le long des bords.
        g.fillGradient(x0 + 1, y0 + 1, x0 + w - 1, y0 + 14, 0x30FFFFFF, 0x00FFFFFF);

        // Traces de givre dans les coins (taches blanches très douces).
        frost(g, x0 + 2, y0 + 2, 46, 30, 0x2EFFFFFF);
        frost(g, x0 + w - 52, y0 + footY - 30, 50, 30, 0x22FFFFFF);
        frost(g, x0 + 2, y0 + h - 26, 38, 24, 0x18FFFFFF);

        // En-tête : flocon, nom du frigo, effet du froid, pastille « −4 °C ».
        Ui.smoothRound(g, x0 + PAD, y0 + PAD, 22, 22, 6, 0x38FFFFFF);
        flake(g, x0 + PAD + 11, y0 + PAD + 11, ICE);
        g.drawString(font, Ui.modernBold(title.getString()), x0 + PAD + 28, y0 + PAD + 2, ICE, false);
        g.drawString(font, Ui.modern(coldText()), x0 + PAD + 28, y0 + PAD + 13, SOFT, false);
        Component temp = Ui.modernBold("−4 °C");
        int tw = font.width(temp) + 12;
        int tx = x0 + w - PAD - tw;
        Ui.smoothRound(g, tx, y0 + PAD, tw, 12, 6, 0x2EFFFFFF);
        g.drawString(font, temp, tx + 6, y0 + PAD + 2, ICE, false);

        // Bas du frigo : places prises, petite légende.
        int used = 0;
        for (int i = 0; i < Fridges.SIZE; i++) if (menu.slots.get(i).hasItem()) used++;
        g.drawString(font, Ui.modern(used + " / " + Fridges.SIZE + " places"), x0 + PAD, y0 + footY, SOFT, false);
        Component legend = Ui.modern("Au frais");
        g.drawString(font, legend, x0 + w - PAD - font.width(legend), y0 + footY, SOFT, false);

        g.fill(x0 + PAD, y0 + lineY, x0 + w - PAD, y0 + lineY + 1, 0x38FFFFFF);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + PAD, y0 + bagY - 10, SOFT, false);

        int selected = Fridges.SIZE + 27 + player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive()) continue;
            int sx = x0 + slot.x - 2, sy = y0 + slot.y - 2;
            if (slot.index < Fridges.SIZE) {
                // Case de verre glacé : reflet clair en haut, givre doux à l'intérieur.
                Ui.smoothRound(g, sx, sy, BOX, BOX, 5, 0x30C8EBFF);
                g.fill(sx + 4, sy + 1, sx + BOX - 4, sy + 2, 0x5AFFFFFF);
                if (slot.hasItem()) {
                    g.fill(sx + 2, sy + BOX - 4, sx + 5, sy + BOX - 3, 0x50FFFFFF);
                    g.fill(sx + BOX - 6, sy + 3, sx + BOX - 3, sy + 4, 0x40FFFFFF);
                }
            } else {
                Ui.smoothRound(g, sx, sy, BOX, BOX, 5, slot.index == selected ? 0x36FFFFFF : 0x14FFFFFF);
            }
        }
    }

    /** Tache de givre : quelques ovales blancs transparents empilés. */
    private static void frost(GuiGraphics g, int x, int y, int w, int h, int argb) {
        Ui.smoothRound(g, x, y, w, h, Math.min(w, h) / 2, argb);
        Ui.smoothRound(g, x + w / 5, y + h / 5, w * 3 / 5, h * 3 / 5, Math.min(w, h) / 3, argb);
    }

    /** Petit flocon de neige en pixels (11×11), centré sur (cx, cy). */
    private static void flake(GuiGraphics g, int cx, int cy, int c) {
        g.fill(cx, cy - 5, cx + 1, cy + 6, c);
        g.fill(cx - 5, cy, cx + 6, cy + 1, c);
        for (int k = -3; k <= 3; k++) {
            if (k == 0) continue;
            g.fill(cx + k, cy + k, cx + k + 1, cy + k + 1, c);
            g.fill(cx + k, cy - k, cx + k + 1, cy - k + 1, c);
        }
        // Petites branches au bout des bras
        g.fill(cx - 1, cy - 4, cx + 2, cy - 3, c);
        g.fill(cx - 1, cy + 4, cx + 2, cy + 5, c);
        g.fill(cx - 4, cy - 1, cx - 3, cy + 2, c);
        g.fill(cx + 4, cy - 1, cx + 5, cy + 2, c);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // Pas de titre ni « Inventaire » vanilla : tout est dessiné dans renderBg.
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (!slot.isHighlightable()) return;
        Ui.smoothRound(g, slot.x - 2, slot.y - 2, BOX, BOX, 5, 0x24FFFFFF);
    }
}

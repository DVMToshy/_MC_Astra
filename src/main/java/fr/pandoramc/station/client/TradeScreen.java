package fr.pandoramc.station.client;

import fr.pandoramc.station.StationNetwork;
import fr.pandoramc.station.StationRecipe;
import fr.pandoramc.station.TradeMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Boutique d'un PNJ : chaque ligne = un article (à gauche), son prix (au milieu)
 * et un bouton « Acheter ». Maj + clic achète 10 fois.
 */
public class TradeScreen extends RecipeListScreen<TradeMenu> {
    private static final int BUY_X = 154;
    private static final int BUY_W = 42;
    private static final int ROW_H = 24;

    public TradeScreen(TradeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 230, TradeMenu.INV_Y + 82, 8, 42, 4, 198, ROW_H,
                TradeMenu.INV_X, TradeMenu.INV_Y);
    }

    @Override
    boolean shows(StationRecipe recipe) {
        return recipe.isUsable();
    }

    @Override
    int outputsX() {
        return 3;
    }

    @Override
    int inputsX() {
        return 80;
    }

    @Override
    int arrowX() {
        return -1;
    }

    @Override
    int rowColor(int index, StationRecipe recipe, boolean hovered) {
        if (menu.canAfford(recipe)) return hovered ? 0x2CFFFFFF : 0x18FFFFFF;
        return hovered ? 0x14FFFFFF : 0x0AFFFFFF;
    }

    @Override
    void drawRowExtra(GuiGraphics g, int index, StationRecipe recipe, int x, int y, boolean hovered,
                      int mouseX, int mouseY) {
        // Séparateur entre l'article et le prix.
        g.fill(x + 76, y + 4, x + 77, y + ROW_H - 5, 0x30FFFFFF);

        boolean affordable = menu.canAfford(recipe);
        int bx = x + BUY_X;
        int by = y + 4;
        boolean overButton = mouseX >= bx && mouseX < bx + BUY_W && mouseY >= by && mouseY < by + 15;
        int color = affordable ? (overButton ? 0xE04CAF50 : 0xB0388E3C) : 0x28FFFFFF;
        g.fill(bx, by, bx + BUY_W, by + 15, color);
        g.drawCenteredString(font, "Acheter", bx + BUY_W / 2, by + 4, affordable ? 0xFFFFFFFF : Ui.MUTED);
    }

    @Override
    boolean onRowClicked(int index, int relX, int relY, boolean shift) {
        if (relX < BUY_X || relX >= BUY_X + BUY_W || relY < 4 || relY >= 19) return false;
        if (minecraft == null || minecraft.gameMode == null) return false;
        clickSound();
        PacketDistributor.sendToServer(new StationNetwork.MenuActionPayload(menu.containerId, TradeMenu.buttonId(index, shift)));
        return true;
    }

    @Override
    String[] emptyText() {
        return new String[] {"Ce marchand n'a rien à vendre.", "Un admin peut le configurer :",
                "accroupi + clic droit, main vide."};
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        super.renderBg(g, partialTick, mouseX, mouseY);
        drawAwning(g, leftPos + 1, topPos + 1, imageWidth - 2);
        drawCart(g, leftPos + 8, topPos + 17);
    }

    /** Store à rayures en haut de la boutique. */
    private static void drawAwning(GuiGraphics g, int x, int y, int width) {
        int stripe = 14;
        for (int sx = 0; sx < width; sx += stripe) {
            int w = Math.min(stripe, width - sx);
            int color = (sx / stripe) % 2 == 0 ? 0x70FFFFFF : 0x22FFFFFF;
            g.fill(x + sx, y, x + sx + w, y + 9, color);
            // Festons arrondis sous chaque rayure.
            g.fill(x + sx + 1, y + 9, x + sx + w - 1, y + 10, color);
            g.fill(x + sx + 2, y + 10, x + sx + w - 2, y + 11, color);
            g.fill(x + sx + 4, y + 11, x + sx + w - 4, y + 12, color);
        }
    }

    /** Petit chariot de courses (logo boutique). */
    private static void drawCart(GuiGraphics g, int x, int y) {
        int c = 0xFFEDEDED;
        g.fill(x, y, x + 3, y + 1, c);              // poignée
        g.fill(x + 2, y + 1, x + 3, y + 7, c);      // montant
        g.fill(x + 3, y + 2, x + 13, y + 3, c);     // haut du panier
        g.fill(x + 3, y + 3, x + 12, y + 5, c);     // panier
        g.fill(x + 4, y + 5, x + 11, y + 7, c);
        g.fill(x + 3, y + 7, x + 12, y + 8, c);     // bas
        g.fill(x + 4, y + 9, x + 6, y + 11, c);     // roues
        g.fill(x + 9, y + 9, x + 11, y + 11, c);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 26, 19, Ui.TEXT, false);
        g.drawString(font, "Boutique", imageWidth - 8 - font.width("Boutique"), 19, Ui.MUTED, false);
        g.drawString(font, "Article", listX + 3, listY - 10, Ui.MUTED, false);
        g.drawString(font, "Prix", listX + 80, listY - 10, Ui.MUTED, false);
        String hint = "Maj+clic : x10";
        g.drawString(font, hint, listX + rowW - font.width(hint), listY - 10, Ui.MUTED, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, Ui.MUTED, false);
        if (visible().isEmpty()) {
            String[] lines = emptyText();
            for (int i = 0; i < lines.length; i++) {
                g.drawString(font, lines[i], listX + 6, listY + 6 + i * 11, Ui.MUTED, false);
            }
        }
    }
}

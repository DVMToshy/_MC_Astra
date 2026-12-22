package fr.pandoramc.inventory.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/**
 * Rangements de Minecraft (coffre, grand coffre, tonneau, coffre de l'Ender, boîte de Shulker, entonnoir,
 * distributeur) dans le style de l'inventaire RP : les cases du rangement en haut, puis seulement les cases
 * ouvertes du joueur (places du sac, une rangée, la barre rapide). Le menu du jeu reste le même, on ne fait
 * que placer et dessiner ses cases autrement.
 */
public class StorageScreen extends AbstractContainerScreen<AbstractContainerMenu> {
    private static final int PAD = 8;
    private static final int BOX = 18;
    private static final int PITCH = 20;
    private static final int W = PAD * 2 + 9 * PITCH - 2;
    private static final int STORE_Y = 26;
    /** Position d'une case cachée. */
    private static final int OFF = -10000;

    private final Player player;
    private final int columns;
    private final int rows;
    private final int storeX;
    private int places = -1;
    /** Espacement vertical : 18 px au lieu de 20 quand le panneau ne tient pas dans la hauteur de l'écran. */
    private int vp = PITCH;
    private int lineY;
    private int bagY;
    private int rowsY;

    /** @param columns nombre de cases par rangée dans le rangement (9 pour un coffre, 3 pour un distributeur...) */
    public StorageScreen(AbstractContainerMenu menu, Inventory inventory, Component title, int columns) {
        super(menu, inventory, title);
        this.player = inventory.player;
        this.columns = columns;
        this.rows = (storage(menu).size() + columns - 1) / columns;
        this.storeX = (W - (columns * PITCH - 2)) / 2;
        this.imageWidth = W;
    }

    /** Les cases du rangement, sans celles du joueur. */
    private static List<Slot> storage(AbstractContainerMenu menu) {
        List<Slot> list = new ArrayList<>();
        for (Slot slot : menu.slots) if (!(slot.container instanceof Inventory)) list.add(slot);
        return list;
    }

    @Override
    protected void init() {
        layout();
        super.init();
        topPos = top();
    }

    /** Hauteur du panneau et place des cases, selon le sac porté et la hauteur de l'écran. */
    private void layout() {
        places = Equipment.bagPlaces(player);
        for (boolean compact : new boolean[] {false, true}) {
            vp = compact ? BOX : PITCH;
            int gap = compact ? 4 : 6;
            lineY = STORE_Y + rows * vp + gap;
            bagY = lineY + (compact ? 14 : 18);
            rowsY = places > 0 ? bagY + vp + gap : lineY + gap + 2;
            imageHeight = rowsY + 2 * vp + (compact ? 8 : 10);
            if (imageHeight <= height - 4) break;
        }
        int k = 0;
        for (Slot slot : menu.slots) {
            int bx = OFF;
            int by = OFF;
            if (!(slot.container instanceof Inventory)) {
                bx = storeX + (k % columns) * PITCH;
                by = STORE_Y + (k / columns) * vp;
                k++;
            } else {
                int i = slot.getContainerSlot();
                if (i < 9) {
                    bx = PAD + i * PITCH;
                    by = rowsY + vp + 2;
                } else if (i < Equipment.OPEN) {
                    bx = PAD + (i - 9) * PITCH;
                    by = rowsY;
                } else if (i < Equipment.BAG_START + places) {
                    bx = PAD + (i - Equipment.BAG_START) * PITCH;
                    by = bagY;
                }
            }
            slot.x = bx == OFF ? OFF : bx + 1;
            slot.y = by == OFF ? OFF : by + 1;
        }
    }

    /** Centré, mais jamais coupé en haut de l'écran. */
    private int top() {
        return Math.max(2, (height - imageHeight) / 2);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (Equipment.bagPlaces(player) != places) {
            layout();
            topPos = top();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    /** Pas de flou ni d'assombrissement : on voit le monde autour du panneau. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x0 = leftPos;
        int y0 = topPos;
        Ui.smoothRound(g, x0 - 1, y0 - 1, imageWidth + 2, imageHeight + 2, 10, 0x30FFFFFF);
        Ui.smoothRound(g, x0, y0, imageWidth, imageHeight, 9, 0xB0121418);
        String name = font.plainSubstrByWidth(title.getString(), W - 2 * PAD);
        g.drawString(font, Ui.modernBold(name), x0 + PAD, y0 + PAD, Ui.TEXT, false);

        // Cadre enfoncé du rangement, puis séparation avec l'inventaire.
        Ui.smoothRound(g, x0 + storeX - 4, y0 + STORE_Y - 4, columns * PITCH + 6, rows * vp + 6, 7, 0x59000000);
        g.fill(x0 + PAD, y0 + lineY, x0 + imageWidth - PAD, y0 + lineY + 1, 0x1AFFFFFF);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + PAD, y0 + bagY - 10, Ui.MUTED, false);

        int selected = player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive()) continue;
            boolean held = slot.container instanceof Inventory && slot.getContainerSlot() == selected;
            Ui.smoothRound(g, x0 + slot.x - 1, y0 + slot.y - 1, BOX, BOX, 4, held ? 0x30FFFFFF : 0x12FFFFFF);
        }
    }

    /** Pas de titres Minecraft : on les dessine nous-mêmes. */
    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {}

    /** Survol : la case s'éclaircit doucement (au lieu du carré blanc de Minecraft). */
    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (slot.isHighlightable()) Ui.smoothRound(g, slot.x - 1, slot.y - 1, BOX, BOX, 4, 0x1CFFFFFF);
    }
}

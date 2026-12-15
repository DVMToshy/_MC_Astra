package fr.pandoramc.content.client;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.SafeMenu;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;

/**
 * Coffre-fort ouvert (maquette « Coffre-fort – interface ouverte ») : en haut les 9 cases du coffre en carré 3×3,
 * dans un cadre plus sombre, avec le nombre de cases prises ; en dessous l'inventaire du joueur
 * dans le même style que l'inventaire RP (places du sac, une rangée, la barre rapide).
 */
public class SafeScreen extends AbstractContainerScreen<SafeMenu> {
    private static final int W = 212;
    private static final int PAD = 8;
    private static final int BOX = 20;
    private static final int PITCH = 22;
    private static final int SAFE_Y = 28;
    private static final int SAFE_X = (W - 3 * BOX - 2 * 2) / 2;
    private static final int FRAME = 6;
    private static final int LINE_Y = SAFE_Y + 3 * BOX + 2 * 2 + FRAME + 8;
    private static final ResourceLocation ICON = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/keypad/safe.png");
    /** Position d'une case cachée. */
    private static final int OFF = -10000;

    private final Player player;
    private int places = -1;
    private int bagY;
    private int rowsY;

    public SafeScreen(SafeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.player = inventory.player;
        this.imageWidth = W;
    }

    @Override
    protected void init() {
        layout();
        super.init();
        topPos = top();
    }

    /** Hauteur du panneau et place des cases, selon le sac porté. */
    private void layout() {
        places = Equipment.bagPlaces(player);
        bagY = LINE_Y + 18;
        rowsY = places > 0 ? bagY + BOX + 6 : LINE_Y + 8;
        imageHeight = rowsY + BOX + 4 + BOX + PAD;
        for (Slot slot : menu.slots) {
            int i = slot.index;
            int bx = OFF;
            int by = OFF;
            if (i < SafeMenu.SIZE) {
                bx = SAFE_X + (i % 3) * PITCH;
                by = SAFE_Y + (i / 3) * PITCH;
            } else if (i <= 17) {
                bx = PAD + (i - 9) * PITCH;
                by = rowsY;
            } else if (i <= 25) {
                if (places > 0) {
                    bx = PAD + (i - 18) * PITCH;
                    by = bagY;
                }
            } else if (i >= 36 && i <= 44) {
                bx = PAD + (i - 36) * PITCH;
                by = rowsY + BOX + 4;
            }
            slot.x = bx == OFF ? OFF : bx + 2;
            slot.y = by == OFF ? OFF : by + 2;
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

        // Titre (nom du bloc) avec l'icône du coffre, et les cases prises à droite.
        RenderSystem.setShaderColor(1F, 1F, 1F, 0.8F);
        Ui.icon(g, ICON, x0 + PAD, y0 + PAD - 1, 10);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        g.drawString(font, Ui.modernTitle(title.getString()), x0 + PAD + 14, y0 + PAD, Ui.TEXT, false);
        Component count = Ui.modern(used() + " / " + SafeMenu.SIZE);
        g.drawString(font, count, x0 + imageWidth - PAD - font.width(count), y0 + PAD + 1, Ui.MUTED, false);

        // Cadre enfoncé autour du carré 3×3.
        int side = 3 * BOX + 2 * 2 + 2 * FRAME;
        Ui.smoothRound(g, x0 + SAFE_X - FRAME - 1, y0 + SAFE_Y - FRAME - 1, side + 2, side + 2, 8, 0x1AFFFFFF);
        Ui.smoothRound(g, x0 + SAFE_X - FRAME, y0 + SAFE_Y - FRAME, side, side, 7, 0x59000000);

        // Séparation entre le coffre et l'inventaire.
        g.fill(x0 + PAD, y0 + LINE_Y, x0 + imageWidth - PAD, y0 + LINE_Y + 1, 0x1AFFFFFF);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + PAD, y0 + bagY - 10, Ui.MUTED, false);

        int selected = 36 + player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive()) continue;
            int color = slot.index == selected ? 0x30FFFFFF : 0x12FFFFFF;
            Ui.smoothRound(g, x0 + slot.x - 2, y0 + slot.y - 2, BOX, BOX, 5, color);
        }
    }

    private int used() {
        int n = 0;
        for (int i = 0; i < SafeMenu.SIZE; i++) if (menu.getSlot(i).hasItem()) n++;
        return n;
    }

    /** Pas de titres Minecraft : on les dessine nous-mêmes. */
    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {}

    /** Survol : la case s'éclaircit doucement (au lieu du carré blanc de Minecraft). */
    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (slot.isHighlightable()) Ui.smoothRound(g, slot.x - 2, slot.y - 2, BOX, BOX, 5, 0x1CFFFFFF);
    }
}

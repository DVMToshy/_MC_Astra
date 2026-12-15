package fr.pandoramc.inventory.client;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.inventory.EquipSlot;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;

/**
 * Inventaire RP (maquette « Inventaire du joueur – 2 rangées ») :
 * à gauche tête, haut, bas, chaussures et seconde main ; au centre le personnage ;
 * à droite cagoule, collier, gilet pare-balles, sac et montre ; puis la fabrication 2×2.
 * En dessous : les places du sac (seulement avec un sac), une rangée et la barre rapide.
 *
 * Il remplace l'inventaire de Minecraft, en survie comme en créatif (en créatif, le bouton « Créatif »
 * ouvre les onglets d'items). Les cases sont celles du menu d'inventaire du jeu : on ne fait que les placer
 * et les dessiner autrement.
 */
public class PandoraInventoryScreen extends AbstractContainerScreen<InventoryMenu> {
    private static final int W = 212;
    private static final int PAD = 8;
    private static final int TOP = 26;
    private static final int BOX = 20;
    private static final int PITCH = 22;
    private static final int COL_H = 5 * BOX + 4 * 2;
    private static final int CHAR_X = 34;
    private static final int CHAR_W = 60;
    private static final int RIGHT_X = 100;
    private static final int CRAFT_X = 126;
    private static final int CRAFT_Y = 65;
    private static final int ARROW_X = 173;
    private static final int RESULT_X = 184;
    /** Position d'une case cachée. */
    private static final int OFF = -10000;

    private static final String[] LEFT_NAMES = {"Tête", "Haut", "Bas", "Chaussures", "Seconde main"};
    private static final String[] LEFT_ICONS = {"tete", "haut", "bas", "chaussures", "main"};
    private static final String[] RIGHT_ICONS = {"cagoule", "collier", "gilet", "sac", "montre"};
    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();

    private final Player player;
    private int places = -1;
    private int bagY;
    private int rowsY;
    private Button creative;

    public PandoraInventoryScreen(Player player) {
        super(player.inventoryMenu, player.getInventory(), Component.translatable("container.inventory"));
        this.player = player;
        this.imageWidth = W;
    }

    @Override
    protected void init() {
        layout();
        super.init();
        topPos = top();
        creative = null;
        if (player.hasInfiniteMaterials()) {
            creative = addRenderableWidget(new PillButton(leftPos + imageWidth - PAD - 46, topPos + 7, 46, 14,
                    Ui.modern("Créatif"), b -> openCreative()));
        }
    }

    /** Les onglets d'items du mode créatif de Minecraft. */
    private void openCreative() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        mc.setScreen(new CreativeModeInventoryScreen(p, p.connection.enabledFeatures(), mc.options.operatorItemsTab().get()));
    }

    /** Hauteur du panneau et place des cases, selon le sac porté. */
    private void layout() {
        places = Equipment.bagPlaces(player);
        bagY = TOP + COL_H + 14;
        rowsY = places > 0 ? bagY + BOX + 6 : TOP + COL_H + 6;
        imageHeight = rowsY + BOX + 4 + BOX + PAD;
        for (Slot slot : menu.slots) {
            int i = slot.index;
            int bx = OFF;
            int by = OFF;
            if (i == 0) {
                bx = RESULT_X;
                by = CRAFT_Y + 11;
            } else if (i <= 4) {
                bx = CRAFT_X + ((i - 1) % 2) * PITCH;
                by = CRAFT_Y + ((i - 1) / 2) * PITCH;
            } else if (i <= 8) {
                bx = PAD;
                by = TOP + (i - 5) * PITCH;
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
            } else if (i == 45) {
                bx = PAD;
                by = TOP + 4 * PITCH;
            } else if (slot instanceof EquipSlot equip) {
                bx = RIGHT_X;
                by = TOP + equip.kind.ordinal() * PITCH;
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
            if (creative != null) creative.setY(topPos + 7);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        if (hoveredSlot != null && !hoveredSlot.hasItem() && menu.getCarried().isEmpty()) {
            String name = nameOf(hoveredSlot);
            if (name != null) g.renderTooltip(font, Component.literal(name), mouseX, mouseY);
        }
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
        g.drawString(font, Ui.modernTitle("Inventaire"), x0 + PAD, y0 + PAD, Ui.TEXT, false);

        // Le personnage, qui suit la souris du regard.
        Ui.smoothRound(g, x0 + CHAR_X, y0 + TOP, CHAR_W, COL_H, 7, 0x0DFFFFFF);
        InventoryScreen.renderEntityInInventoryFollowsMouse(g, x0 + CHAR_X, y0 + TOP, x0 + CHAR_X + CHAR_W,
                y0 + TOP + COL_H, 44, 0.0625F, mouseX, mouseY, player);

        g.drawString(font, Ui.modern("Fabrication"), x0 + CRAFT_X, y0 + CRAFT_Y - 11, Ui.MUTED, false);
        faint(g, "fleche", x0 + ARROW_X, y0 + CRAFT_Y + 17, 8, 0.45F);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + PAD, y0 + bagY - 10, Ui.MUTED, false);

        int selected = 36 + player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive()) continue;
            int bx = x0 + slot.x - 2;
            int by = y0 + slot.y - 2;
            int color = slot.index == selected ? 0x30FFFFFF : slot.index == 0 ? 0x1CFFFFFF : 0x12FFFFFF;
            Ui.smoothRound(g, bx, by, BOX, BOX, 5, color);
            String icon = iconOf(slot);
            if (icon != null && !slot.hasItem()) faint(g, icon, bx + 3, by + 3, 14, 0.32F);
        }
    }

    /** Pas de titres Minecraft (« Inventaire », « Fabrication ») : on les dessine nous-mêmes. */
    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {}

    /**
     * Les cases d'armure et de seconde main vides montrent notre icône au lieu de celle de Minecraft,
     * même quand on tient un item.
     */
    @Override
    protected void renderSlot(GuiGraphics g, Slot slot) {
        if (leftIndex(slot.index) >= 0 && !slot.hasItem()) return;
        super.renderSlot(g, slot);
    }

    /** Survol : la case s'éclaircit doucement (au lieu du carré blanc de Minecraft). */
    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (slot.isHighlightable()) Ui.smoothRound(g, slot.x - 2, slot.y - 2, BOX, BOX, 5, 0x1CFFFFFF);
    }

    private static int leftIndex(int index) {
        if (index >= 5 && index <= 8) return index - 5;
        return index == 45 ? 4 : -1;
    }

    private static String iconOf(Slot slot) {
        if (slot instanceof EquipSlot equip) return RIGHT_ICONS[equip.kind.ordinal()];
        int k = leftIndex(slot.index);
        return k < 0 ? null : LEFT_ICONS[k];
    }

    private static String nameOf(Slot slot) {
        if (slot instanceof EquipSlot equip) return equip.kind.label;
        int k = leftIndex(slot.index);
        return k < 0 ? null : LEFT_NAMES[k];
    }

    /** Petit bouton arrondi et transparent, qui s'éclaire au survol. */
    private static class PillButton extends Button {
        private float hover = 0F;

        PillButton(int x, int y, int w, int h, Component message, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            float target = isHoveredOrFocused() ? 1F : 0F;
            hover += (target - hover) * 0.35F;
            Ui.smoothRound(g, getX(), getY(), width, height, 7, Ui.alpha(0xFFFFFF, 0.10F + 0.14F * hover));
            var font = Minecraft.getInstance().font;
            g.drawString(font, getMessage(), getX() + (width - font.width(getMessage())) / 2, getY() + (height - 7) / 2,
                    Ui.TEXT, false);
        }
    }

    /** Icône blanche à moitié transparente. */
    private static void faint(GuiGraphics g, String name, int x, int y, int size, float alpha) {
        ResourceLocation texture = TEXTURES.computeIfAbsent(name,
                n -> ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/inventory/" + n + ".png"));
        RenderSystem.setShaderColor(1F, 1F, 1F, alpha);
        Ui.icon(g, texture, x, y, size);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
    }
}

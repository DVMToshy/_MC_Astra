package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.EditMenu;
import fr.pandoramc.station.MerchantSkins;
import fr.pandoramc.station.StationNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.network.PacketDistributor;

/** Écran de configuration (OP) d'une station ou d'un PNJ : nom, skin, recettes, durées. */
public class EditScreen extends AbstractContainerScreen<EditMenu> {
    private static final int ROW_OPTIONS = 34;
    private static final int ROW_PAGE = 52;
    private static final int ROW_DELETE = 104;

    private EditBox nameBox;
    private final List<AbstractWidget> machineWidgets = new ArrayList<>();
    private final List<AbstractWidget> skinWidgets = new ArrayList<>();
    private boolean nameReceived = false;

    public EditScreen(EditMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 230;
        imageHeight = EditMenu.INV_Y + 82;
        inventoryLabelX = EditMenu.INV_X;
        inventoryLabelY = EditMenu.INV_Y - 11;
    }

    @Override
    protected void init() {
        super.init();
        String keep = nameBox != null ? nameBox.getValue() : "";
        machineWidgets.clear();
        skinWidgets.clear();
        int x = leftPos;
        int y = topPos;

        nameBox = new EditBox(font, x + 12, y + 21, 206, 10, Component.literal("Nom"));
        nameBox.setBordered(false);
        nameBox.setMaxLength(48);
        nameBox.setTextColor(0xFFFFFF);
        nameBox.setValue(keep);
        addRenderableWidget(nameBox);

        // Durée (station) : -60 -10 -1 +1 +10 +60 secondes.
        String[] labels = {"-60", "-10", "-1", "+1", "+10", "+60"};
        for (int i = 0; i < labels.length; i++) {
            int id = EditMenu.BUTTON_TIME + i;
            machineWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 88 + i * 23, y + ROW_OPTIONS, 22, 13,
                    Component.literal(labels[i]), b -> press(id))));
        }
        // Skin (PNJ).
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 180, y + ROW_OPTIONS, 20, 13,
                Component.literal("<"), b -> press(EditMenu.BUTTON_SKIN_PREVIOUS))));
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 202, y + ROW_OPTIONS, 20, 13,
                Component.literal(">"), b -> press(EditMenu.BUTTON_SKIN_NEXT))));

        addRenderableWidget(new Ui.FlatButton(x + 8, y + ROW_PAGE, 20, 14,
                Component.literal("<"), b -> press(EditMenu.BUTTON_PREVIOUS)));
        addRenderableWidget(new Ui.FlatButton(x + 202, y + ROW_PAGE, 20, 14,
                Component.literal(">"), b -> press(EditMenu.BUTTON_NEXT)));
        addRenderableWidget(new Ui.FlatButton(x + 8, y + ROW_DELETE, 64, 14,
                Component.literal("Supprimer"), b -> press(EditMenu.BUTTON_DELETE)));
        updateWidgets();
    }

    private void press(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }

    private void updateWidgets() {
        machineWidgets.forEach(w -> w.visible = menu.isMachine());
        skinWidgets.forEach(w -> w.visible = menu.hasSkin());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateWidgets();
        // Le nom arrive du serveur juste après l'ouverture.
        if (!nameReceived && !menu.config().name.isEmpty()) {
            nameReceived = true;
            if (nameBox.getValue().isEmpty()) nameBox.setValue(menu.config().name);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        Ui.panel(g, leftPos, topPos, imageWidth, imageHeight);
        g.fill(leftPos + 8, topPos + 18, leftPos + 222, topPos + 32, nameBox.isFocused() ? 0x50000000 : 0x30000000);
        Ui.outline(g, leftPos + 8, topPos + 18, 214, 14, nameBox.isFocused() ? 0x80FFFFFF : 0x30FFFFFF);
        for (Slot slot : menu.slots) {
            Ui.slot(g, leftPos + slot.x, topPos + slot.y);
        }
        Ui.arrow(g, leftPos + 98, topPos + EditMenu.GHOST_Y, 0);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 8, 6, Ui.TEXT, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, Ui.MUTED, false);

        if (menu.isMachine()) {
            g.drawString(font, "Durée : " + menu.seconds() + " s", 8, ROW_OPTIONS + 3, Ui.TEXT, false);
        }
        if (menu.hasSkin()) {
            g.drawString(font, "Skin : " + MerchantSkins.label(menu.skin()), 8, ROW_OPTIONS + 3, Ui.TEXT, false);
        }

        int count = menu.recipeCount();
        String page = menu.page() >= count
                ? "Nouvelle recette (" + (count + 1) + ")"
                : "Recette " + (menu.page() + 1) + " / " + count;
        g.drawCenteredString(font, page, imageWidth / 2, ROW_PAGE + 3, Ui.TEXT);

        g.drawString(font, "Le joueur donne", EditMenu.INPUT_X, EditMenu.GHOST_Y - 10, Ui.MUTED, false);
        g.drawString(font, "Il reçoit", EditMenu.OUTPUT_X, EditMenu.GHOST_Y - 10, Ui.MUTED, false);

        g.drawString(font, "Clic + item : copier", 80, ROW_DELETE - 1, Ui.MUTED, false);
        g.drawString(font, "Clic droit : +1 / -1", 80, ROW_DELETE + 9, Ui.MUTED, false);
        g.drawString(font, "Clic main vide : vider", 80, ROW_DELETE + 19, Ui.MUTED, false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) { // Échap
            onClose();
            return true;
        }
        if (nameBox.isFocused()) {
            // Empêche la touche « E » de fermer le menu pendant qu'on tape le nom.
            return nameBox.keyPressed(keyCode, scanCode, modifiers) || nameBox.canConsumeInput();
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        String name = nameBox.getValue().strip();
        if (nameReceived && !name.isEmpty() && !name.equals(menu.config().name)) {
            PacketDistributor.sendToServer(new StationNetwork.RenamePayload(name));
        }
        super.onClose();
    }
}

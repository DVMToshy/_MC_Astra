package fr.pandoramc.station.client;

import fr.pandoramc.station.StationConfig;
import fr.pandoramc.station.StationEditMenu;
import fr.pandoramc.station.StationNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.network.PacketDistributor;

/** Écran de configuration d'une station (OP) : nom, mode, recettes, durées. */
public class StationEditScreen extends AbstractContainerScreen<StationEditMenu> {
    private EditBox nameBox;
    private Button modeButton;
    private String sentName;

    public StationEditScreen(StationEditMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 210;
        imageHeight = 222;
        inventoryLabelX = StationEditMenu.INV_X;
        inventoryLabelY = StationEditMenu.INV_Y - 11;
        sentName = menu.initialName;
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;

        nameBox = new EditBox(font, x + 8, y + 18, 128, 16, Component.literal("Nom de la station"));
        nameBox.setMaxLength(StationConfig.MAX_NAME_LENGTH);
        nameBox.setValue(sentName);
        addRenderableWidget(nameBox);

        modeButton = addRenderableWidget(Button.builder(modeLabel(), b -> press(StationEditMenu.BUTTON_MODE))
                .bounds(x + 140, y + 17, 62, 18).build());

        addRenderableWidget(Button.builder(Component.literal("<"), b -> press(StationEditMenu.BUTTON_PREVIOUS))
                .bounds(x + 8, y + 40, 20, 16).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> press(StationEditMenu.BUTTON_NEXT))
                .bounds(x + 182, y + 40, 20, 16).build());

        addRenderableWidget(Button.builder(Component.literal("Vider"), b -> press(StationEditMenu.BUTTON_CLEAR))
                .bounds(x + 148, y + 64, 54, 20).build());

        addRenderableWidget(Button.builder(Component.literal("-10"), b -> press(StationEditMenu.BUTTON_TIME_MINUS_10))
                .bounds(x + 96, y + 92, 24, 16).build());
        addRenderableWidget(Button.builder(Component.literal("-1"), b -> press(StationEditMenu.BUTTON_TIME_MINUS_1))
                .bounds(x + 122, y + 92, 20, 16).build());
        addRenderableWidget(Button.builder(Component.literal("+1"), b -> press(StationEditMenu.BUTTON_TIME_PLUS_1))
                .bounds(x + 144, y + 92, 20, 16).build());
        addRenderableWidget(Button.builder(Component.literal("+10"), b -> press(StationEditMenu.BUTTON_TIME_PLUS_10))
                .bounds(x + 166, y + 92, 24, 16).build());
    }

    private Component modeLabel() {
        return Component.literal(menu.isMachine() ? "Machine" : "Échange");
    }

    private void press(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, buttonId);
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        modeButton.setMessage(modeLabel());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        StationGui.panel(g, leftPos, topPos, imageWidth, imageHeight);
        for (Slot slot : menu.slots) {
            StationGui.slot(g, leftPos + slot.x, topPos + slot.y);
        }
        StationGui.arrow(g, leftPos + StationEditMenu.GHOST_X + 58, topPos + StationEditMenu.GHOST_Y, 0);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, "Configurer la station", 8, 6, 0xFF404040, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFF404040, false);

        String page = "Recette " + (menu.page() + 1) + " / " + StationConfig.MAX_RECIPES;
        g.drawCenteredString(font, page, imageWidth / 2, 44, 0xFFFFFFFF);

        g.drawString(font, "Entrées", StationEditMenu.GHOST_X, StationEditMenu.GHOST_Y - 9, 0xFF404040, false);
        g.drawString(font, "Sortie", StationEditMenu.OUTPUT_X - 4, StationEditMenu.GHOST_Y - 9, 0xFF404040, false);

        int timeColor = menu.isMachine() ? 0xFF404040 : 0xFF909090;
        g.drawString(font, "Durée : " + menu.seconds() + " s", 8, 96, timeColor, false);
        String help = menu.isMachine()
                ? "Item posé = copié, pas consommé."
                : "Échange : immédiat (durée ignorée).";
        g.drawString(font, help, 8, 116, 0xFF606060, false);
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
        sendName();
        super.onClose();
    }

    private void sendName() {
        String name = nameBox.getValue().strip();
        if (!name.isEmpty() && !name.equals(sentName)) {
            PacketDistributor.sendToServer(new StationNetwork.RenamePayload(name));
            sentName = name;
        }
    }
}

package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.EditMenu;
import fr.pandoramc.station.MerchantSkins;
import fr.pandoramc.station.StationNetwork;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Écran de configuration (OP) d'une station ou d'un PNJ.
 * À gauche : toutes les recettes, et « + » pour en ajouter. À droite : la recette choisie.
 */
public class EditScreen extends RecipeListScreen<EditMenu> {
    private static final int E = EditMenu.EDITOR_X;
    private static final int ROW_OPTIONS = 34;
    private static final int ROW_PAGE = 52;
    private static final int ROW_DELETE = 104;

    private EditBox nameBox;
    private final List<AbstractWidget> machineWidgets = new ArrayList<>();
    private final List<AbstractWidget> skinWidgets = new ArrayList<>();
    private boolean nameReceived = false;
    private int lastPage = -1;

    public EditScreen(EditMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, E + 230, EditMenu.INV_Y + 82, 8, 34, 8, 166, 22,
                EditMenu.INV_X, EditMenu.INV_Y);
    }

    @Override
    protected void init() {
        super.init();
        String keep = nameBox != null ? nameBox.getValue() : "";
        machineWidgets.clear();
        skinWidgets.clear();
        int x = leftPos + E;
        int y = topPos;

        // Liste : bouton « + » pour ajouter une recette.
        addRenderableWidget(new Ui.FlatButton(leftPos + 8 + rowW - 20, y + 17, 20, 14,
                Component.literal("+"), b -> press(EditMenu.BUTTON_ADD)));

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

        addRenderableWidget(new Ui.FlatButton(x + 8, y + ROW_DELETE, 64, 14,
                Component.literal("Supprimer"), b -> press(EditMenu.BUTTON_DELETE)));
        updateWidgets();
    }

    private void press(int buttonId) {
        if (minecraft != null && minecraft.gameMode != null) {
            PacketDistributor.sendToServer(new StationNetwork.MenuActionPayload(menu.containerId, buttonId));
        }
    }

    private void updateWidgets() {
        machineWidgets.forEach(w -> w.visible = menu.isMachine());
        skinWidgets.forEach(w -> w.visible = menu.hasSkin());
    }

    // --- Liste des recettes (à gauche) --------------------------------------------------

    @Override
    boolean shows(StationRecipe recipe) {
        return true; // l'admin voit tout, même les recettes incomplètes
    }

    @Override
    int outputsX() {
        return 90;
    }

    @Override
    int arrowX() {
        return -1;
    }

    @Override
    int rowColor(int index, StationRecipe recipe, boolean hovered) {
        if (index == menu.page()) return 0x50FFFFFF;
        return hovered ? 0x28FFFFFF : 0x12FFFFFF;
    }

    @Override
    void drawRowExtra(GuiGraphics g, int index, StationRecipe recipe, int x, int y, boolean hovered,
                      int mouseX, int mouseY) {
        g.drawString(font, "›", x + 80, y + 7, Ui.MUTED, false);
    }

    @Override
    boolean onRowClicked(int index, int relX, int relY, boolean shift) {
        clickSound();
        press(EditMenu.BUTTON_SELECT + index);
        return true;
    }

    @Override
    String[] emptyText() {
        return new String[] {"Aucune recette.", "Clique sur + pour", "en créer une."};
    }

    // --- Mise à jour ----------------------------------------------------------------------

    @Override
    protected void containerTick() {
        super.containerTick();
        updateWidgets();
        // Le nom arrive du serveur juste après l'ouverture.
        if (!nameReceived && !menu.config().name.isEmpty()) {
            nameReceived = true;
            if (nameBox.getValue().isEmpty()) nameBox.setValue(menu.config().name);
        }
        // Garde la recette choisie visible dans la liste.
        if (menu.page() != lastPage) {
            lastPage = menu.page();
            scrollTo(lastPage);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        super.renderBg(g, partialTick, mouseX, mouseY);
        int x = leftPos + E;
        // Séparation liste / éditeur.
        g.fill(x - 4, topPos + 6, x - 3, topPos + imageHeight - 6, 0x30FFFFFF);
        g.fill(x + 8, topPos + 18, x + 222, topPos + 32, nameBox.isFocused() ? 0x50000000 : 0x30000000);
        Ui.outline(g, x + 8, topPos + 18, 214, 14, nameBox.isFocused() ? 0x80FFFFFF : 0x30FFFFFF);
        Ui.arrow(g, x + 98, topPos + EditMenu.GHOST_Y, 0);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        super.renderLabels(g, mouseX, mouseY);
        g.drawString(font, "Recettes (" + menu.config().recipes.size() + ")", 8, 21, Ui.MUTED, false);

        if (menu.isMachine()) {
            g.drawString(font, "Durée : " + menu.seconds() + " s", E + 8, ROW_OPTIONS + 3, Ui.TEXT, false);
        }
        if (menu.hasSkin()) {
            g.drawString(font, "Skin : " + MerchantSkins.label(menu.skin()), E + 8, ROW_OPTIONS + 3, Ui.TEXT, false);
        }

        int count = menu.recipeCount();
        String page = menu.page() >= count
                ? "Nouvelle recette"
                : "Recette " + (menu.page() + 1) + " / " + count;
        g.drawCenteredString(font, page, E + 115, ROW_PAGE + 3, Ui.TEXT);

        g.drawString(font, "Le joueur donne", EditMenu.INPUT_X, EditMenu.GHOST_Y - 10, Ui.MUTED, false);
        g.drawString(font, "Il reçoit", EditMenu.OUTPUT_X, EditMenu.GHOST_Y - 10, Ui.MUTED, false);

        g.drawString(font, "Clic + item : copier", E + 80, ROW_DELETE - 1, Ui.MUTED, false);
        g.drawString(font, "Clic droit : +1 / -1", E + 80, ROW_DELETE + 9, Ui.MUTED, false);
        g.drawString(font, "Clic main vide : vider", E + 80, ROW_DELETE + 19, Ui.MUTED, false);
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

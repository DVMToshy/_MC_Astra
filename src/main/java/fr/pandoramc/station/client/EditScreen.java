package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.EditMenu;
import fr.pandoramc.station.MerchantSkins;
import fr.pandoramc.station.StationConfig;
import fr.pandoramc.station.StationNetwork;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Écran de configuration (OP) d'une station ou d'un PNJ.
 * À gauche : toutes les recettes (« + » pour en ajouter) et l'inventaire.
 * À droite : la recette choisie, avec autant d'items donnés et reçus que voulu.
 */
public class EditScreen extends RecipeListScreen<EditMenu> {
    private static final int E = EditMenu.EDITOR_X;
    private static final int ROW_A = 36;
    private static final int ROW_B = 52;
    private static final int ROW_RECIPE = 70;
    private static final int COLS = 11;
    private static final int INPUT_Y = 98;
    private static final int INPUT_ROWS = 3;
    private static final int OUTPUT_Y = 168;
    private static final int OUTPUT_ROWS = 2;
    private static final int HINT_Y = 210;
    private static final String[] QTE_HELP = {
            "La recette démarre toute seule.",
            "Forge : frapper 3 fois dans la zone.",
            "Assemblage : taper 6 flèches à temps.",
            "Alchimie : garder la jauge en zone."};

    private EditBox nameBox;
    private EditBox skinBox;
    private final List<AbstractWidget> machineWidgets = new ArrayList<>();
    private final List<AbstractWidget> skinWidgets = new ArrayList<>();
    private AbstractWidget slimButton;
    private boolean nameReceived = false;
    private boolean skinReceived = false;
    private long skinErrorAt = 0;
    private int lastPage = -1;
    private int inputScroll = 0;
    private int outputScroll = 0;

    public EditScreen(EditMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, E + 230, EditMenu.HEIGHT, 8, 34, 166, 116,
                EditMenu.INV_X, EditMenu.INV_Y);
    }

    @Override
    protected void init() {
        super.init();
        String keepName = nameBox != null ? nameBox.getValue() : "";
        String keepSkin = skinBox != null ? skinBox.getValue() : "";
        machineWidgets.clear();
        skinWidgets.clear();
        int x = leftPos + E;
        int y = topPos;

        // Liste : bouton « + » pour ajouter une recette.
        addRenderableWidget(new Ui.FlatButton(leftPos + 8 + listW - 16, y + 18, 16, 13,
                Component.literal("+"), b -> press(EditMenu.BUTTON_ADD)));

        nameBox = new EditBox(font, x + 12, y + 21, 206, 10, Component.literal("Nom"));
        nameBox.setBordered(false);
        nameBox.setMaxLength(StationConfig.MAX_NAME_LENGTH);
        nameBox.setTextColor(0xFFFFFF);
        nameBox.setValue(keepName);
        addRenderableWidget(nameBox);

        // Station : durée et mini-jeu.
        String[] labels = {"-60", "-10", "-1", "+1", "+10", "+60"};
        for (int i = 0; i < labels.length; i++) {
            int id = EditMenu.BUTTON_TIME + i;
            machineWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 88 + i * 23, y + ROW_A, 22, 13,
                    Component.literal(labels[i]), b -> press(id))));
        }
        machineWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 88, y + ROW_B, 14, 13,
                Component.literal("<"), b -> press(EditMenu.BUTTON_QTE_PREVIOUS))));
        machineWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 204, y + ROW_B, 14, 13,
                Component.literal(">"), b -> press(EditMenu.BUTTON_QTE_NEXT))));

        // PNJ : skin par pseudo ou lien, skins de base, bras fins.
        skinBox = new EditBox(font, x + 12, y + ROW_A + 3, 116, 10, Component.literal("Skin"));
        skinBox.setBordered(false);
        skinBox.setMaxLength(StationConfig.MAX_SKIN_LENGTH);
        skinBox.setTextColor(0xFFFFFF);
        skinBox.setHint(Component.literal("Pseudo ou lien d'image"));
        skinBox.setValue(keepSkin);
        skinWidgets.add(addRenderableWidget(skinBox));
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 134, y + ROW_A, 26, 14,
                Component.literal("OK"), b -> applySkin())));
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 8, y + ROW_B, 14, 13,
                Component.literal("<"), b -> press(EditMenu.BUTTON_SKIN_PREVIOUS))));
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 98, y + ROW_B, 14, 13,
                Component.literal(">"), b -> press(EditMenu.BUTTON_SKIN_NEXT))));
        slimButton = addRenderableWidget(new Ui.FlatButton(x + 116, y + ROW_B, 70, 13,
                Component.literal("Bras fins"), b -> press(EditMenu.BUTTON_SLIM)));
        skinWidgets.add(slimButton);

        addRenderableWidget(new Ui.FlatButton(x + 166, y + ROW_RECIPE - 2, 56, 13,
                Component.literal("Supprimer"), b -> press(EditMenu.BUTTON_DELETE)));
        updateWidgets();
    }

    private void press(int action) {
        if (minecraft != null && minecraft.gameMode != null) {
            PacketDistributor.sendToServer(new StationNetwork.MenuActionPayload(menu.containerId, action));
        }
    }

    private void applySkin() {
        String typed = skinBox.getValue().strip();
        String clean = MerchantSkins.normalize(typed);
        if (clean == null) {
            skinErrorAt = Util.getMillis();
            return;
        }
        SkinCache.retry(clean);
        clickSound();
        PacketDistributor.sendToServer(new StationNetwork.SkinPayload(clean, menu.config().slim));
        skinBox.setFocused(false);
    }

    private void updateWidgets() {
        machineWidgets.forEach(w -> w.visible = menu.isMachine());
        skinWidgets.forEach(w -> w.visible = menu.hasSkin());
        String skin = menu.config().skin;
        boolean auto = MerchantSkins.kind(skin) == MerchantSkins.Kind.PLAYER;
        slimButton.active = !auto;
        slimButton.setMessage(Component.literal(auto ? "Bras : auto" : menu.config().slim ? "Bras fins" : "Bras larges"));
    }

    // --- Liste des recettes (à gauche) --------------------------------------------------

    @Override
    boolean shows(StationRecipe recipe) {
        return true; // l'admin voit tout, même les recettes incomplètes
    }

    @Override
    int outputsX() {
        return 88;
    }

    @Override
    int arrowX() {
        return -1;
    }

    @Override
    int rowColor(int index, StationRecipe recipe, boolean hovered) {
        if (index == menu.page()) return 0x38FFFFFF;
        return hovered ? 0x1CFFFFFF : 0x0CFFFFFF;
    }

    @Override
    void drawRowExtra(GuiGraphics g, int index, StationRecipe recipe, int x, int y, int h, boolean hovered,
                      int mouseX, int mouseY) {
        g.drawString(font, "›", x + 78, y + (h - 8) / 2, Ui.MUTED, false);
        if (recipe.isBlank()) g.drawString(font, "vide", x + 6, y + (h - 8) / 2, Ui.MUTED, false);
    }

    @Override
    boolean onRowClicked(int index, int relX, int relY, int rowH, boolean shift) {
        clickSound();
        press(EditMenu.BUTTON_SELECT + index);
        return true;
    }

    // --- Cases d'items de la recette (à droite) ---------------------------------------------

    private List<ItemStack> side(boolean output) {
        StationRecipe recipe = menu.shownRecipe();
        return recipe == null ? List.of() : recipe.side(output);
    }

    private int gridY(boolean output) {
        return output ? OUTPUT_Y : INPUT_Y;
    }

    private int gridRows(boolean output) {
        return output ? OUTPUT_ROWS : INPUT_ROWS;
    }

    private int scroll(boolean output) {
        int rows = (side(output).size() + COLS) / COLS; // + 1 case « + »
        int max = Math.max(0, rows - gridRows(output));
        int value = Math.clamp(output ? outputScroll : inputScroll, 0, max);
        if (output) outputScroll = value;
        else inputScroll = value;
        return value;
    }

    /** Case sous la souris : index (taille de la liste = case « + »), -1 = aucune. */
    private int cellAt(boolean output, double mouseX, double mouseY) {
        int x = (int) mouseX - leftPos - E - 8;
        int y = (int) mouseY - topPos - gridY(output);
        if (x < 0 || x >= COLS * CELL || y < 0 || y >= gridRows(output) * CELL) return -1;
        int index = (y / CELL + scroll(output)) * COLS + x / CELL;
        return index <= side(output).size() ? index : -1;
    }

    private void drawGrid(GuiGraphics g, boolean output, int mouseX, int mouseY) {
        List<ItemStack> items = side(output);
        int first = scroll(output) * COLS;
        int x0 = leftPos + E + 8;
        int y0 = topPos + gridY(output);
        int hovered = cellAt(output, mouseX, mouseY);
        for (int i = first; i <= items.size() && i < first + gridRows(output) * COLS; i++) {
            int x = x0 + ((i - first) % COLS) * CELL + 1;
            int y = y0 + ((i - first) / COLS) * CELL + 1;
            Ui.slot(g, x, y);
            if (i == hovered) g.fill(x, y, x + 16, y + 16, 0x30FFFFFF);
            if (i < items.size()) {
                g.renderItem(items.get(i), x, y);
                g.renderItemDecorations(font, items.get(i), x, y);
            } else {
                g.drawCenteredString(font, "+", x + 8, y + 4, i == hovered ? Ui.TEXT : Ui.MUTED);
            }
        }
        int rows = (items.size() + COLS) / COLS;
        if (rows > gridRows(output)) { // petite barre de défilement
            int trackH = gridRows(output) * CELL;
            int barH = Math.max(6, trackH * gridRows(output) / rows);
            int barY = y0 + (trackH - barH) * scroll(output) / (rows - gridRows(output));
            int bx = x0 + COLS * CELL + 3;
            g.fill(bx, y0, bx + 2, y0 + trackH, 0x18FFFFFF);
            g.fill(bx, barY, bx + 2, barY + barH, 0x80FFFFFF);
        }
    }

    /** Aperçu de face du skin (16 × 32 pixels). */
    private void drawSkinPreview(GuiGraphics g, int x, int y) {
        String source = menu.config().skin;
        boolean slim = SkinCache.slim(source, menu.config().slim);
        ResourceLocation texture = SkinCache.texture(source, slim);
        int a = slim ? 3 : 4;
        g.fill(x - 3, y - 2, x + 19, y + 34, 0x22000000);
        part(g, texture, x + 4, y, 8, 8, 8, 8, 40, 8);           // tête
        part(g, texture, x + 4, y + 8, 20, 20, 8, 12, 20, 36);   // corps
        part(g, texture, x + 4 - a, y + 8, 44, 20, a, 12, 44, 36); // bras droit
        part(g, texture, x + 12, y + 8, 36, 52, a, 12, 52, 52);  // bras gauche
        part(g, texture, x + 4, y + 20, 4, 20, 4, 12, 4, 36);    // jambe droite
        part(g, texture, x + 8, y + 20, 20, 52, 4, 12, 4, 52);   // jambe gauche
    }

    private static void part(GuiGraphics g, ResourceLocation texture, int x, int y, int u, int v, int w, int h,
                             int overlayU, int overlayV) {
        g.blit(texture, x, y, (float) u, (float) v, w, h, 64, 64);
        g.blit(texture, x, y, (float) overlayU, (float) overlayV, w, h, 64, 64);
    }

    // --- Mise à jour ----------------------------------------------------------------------

    @Override
    protected void containerTick() {
        super.containerTick();
        updateWidgets();
        // Le nom et le skin arrivent du serveur juste après l'ouverture.
        StationConfig config = menu.config();
        if (!nameReceived && !config.name.isEmpty()) {
            nameReceived = true;
            if (nameBox.getValue().isEmpty()) nameBox.setValue(config.name);
            if (!skinReceived && MerchantSkins.kind(config.skin) != MerchantSkins.Kind.PRESET) {
                skinBox.setValue(config.skin);
            }
            skinReceived = true;
        }
        // Garde la recette choisie visible dans la liste.
        if (menu.page() != lastPage) {
            lastPage = menu.page();
            inputScroll = 0;
            outputScroll = 0;
            scrollTo(lastPage);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        super.renderBg(g, partialTick, mouseX, mouseY);
        int x = leftPos + E;
        int y = topPos;
        // Séparation liste / éditeur.
        g.fill(x - 4, y + 8, x - 3, y + imageHeight - 8, 0x18FFFFFF);
        field(g, x + 8, y + 18, 214, nameBox.isFocused(), false);
        if (menu.hasSkin()) {
            boolean error = Util.getMillis() - skinErrorAt < 1200;
            field(g, x + 8, y + ROW_A, 124, skinBox.isFocused(), error);
            drawSkinPreview(g, x + 198, y + ROW_A - 1);
        }
        g.fill(x + 8, y + ROW_RECIPE + 13, x + 222, y + ROW_RECIPE + 14, 0x14FFFFFF);
        drawGrid(g, false, mouseX, mouseY);
        drawGrid(g, true, mouseX, mouseY);
    }

    private static void field(GuiGraphics g, int x, int y, int w, boolean focused, boolean error) {
        g.fill(x, y, x + w, y + 14, focused ? 0x48000000 : 0x28000000);
        int border = error ? 0xC0E57373 : focused ? 0x70FFFFFF : 0x20FFFFFF;
        Ui.outline(g, x, y, w, 14, border);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        super.renderLabels(g, mouseX, mouseY);
        g.drawString(font, "Recettes (" + menu.config().recipes.size() + ")", 8, 21, Ui.MUTED, false);
        if (menu.config().recipes.isEmpty()) {
            g.drawString(font, "Clique sur + pour créer", listX + 3, listY + 4, Ui.MUTED, false);
            g.drawString(font, "une recette.", listX + 3, listY + 14, Ui.MUTED, false);
        }

        if (menu.isMachine()) {
            g.drawString(font, "Durée : " + menu.seconds() + " s", E + 8, ROW_A + 3, Ui.TEXT, false);
            g.drawString(font, "Mini-jeu", E + 8, ROW_B + 3, Ui.TEXT, false);
            g.drawCenteredString(font, StationRecipe.QTE_NAMES[Math.floorMod(menu.qte(), StationRecipe.QTE_COUNT)],
                    E + 153, ROW_B + 3, Ui.TEXT);
        }
        if (menu.hasSkin()) {
            g.drawCenteredString(font, MerchantSkins.label(menu.config().skin), E + 60, ROW_B + 3, Ui.TEXT);
        }

        int count = menu.recipeCount();
        String page = menu.page() >= count ? "Nouvelle recette" : "Recette " + (menu.page() + 1) + " / " + count;
        g.drawString(font, page, E + 8, ROW_RECIPE + 1, Ui.TEXT, false);

        boolean machine = menu.isMachine();
        g.drawString(font, machine ? "Ingrédients" : "Le joueur donne", E + 8, INPUT_Y - 10, Ui.MUTED, false);
        g.drawString(font, machine ? "Résultat" : "Il reçoit", E + 8, OUTPUT_Y - 10, Ui.MUTED, false);

        String context = "Maj+clic dans l'inventaire : ajouter";
        if (machine && menu.qte() != StationRecipe.QTE_NONE) {
            context = QTE_HELP[Math.floorMod(menu.qte(), StationRecipe.QTE_COUNT)];
        }
        if (menu.hasSkin()) {
            String status = SkinCache.status(menu.config().skin);
            if (Util.getMillis() - skinErrorAt < 1200) context = "Pseudo Minecraft ou lien https://…png";
            else if (status != null) context = "Skin : " + status;
        }
        g.drawString(font, "Clic + item : poser · clic droit : +1", E + 8, HINT_Y, Ui.MUTED, false);
        g.drawString(font, "Main vide : retirer · molette : quantité", E + 8, HINT_Y + 10, Ui.MUTED, false);
        g.drawString(font, context, E + 8, HINT_Y + 20, Ui.MUTED, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (!menu.getCarried().isEmpty()) return;
        for (boolean output : new boolean[] {false, true}) {
            int cell = cellAt(output, mouseX, mouseY);
            if (cell < 0) continue;
            List<ItemStack> items = side(output);
            if (cell < items.size()) g.renderTooltip(font, items.get(cell), mouseX, mouseY);
            else g.renderTooltip(font, Component.literal("Clique ici avec un item pour l'ajouter"), mouseX, mouseY);
        }
    }

    // --- Entrées ------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (boolean output : new boolean[] {false, true}) {
            int cell = cellAt(output, mouseX, mouseY);
            if (cell >= 0 && (button == 0 || button == 1)) {
                int op = button == 0 ? EditMenu.OP_LEFT : EditMenu.OP_RIGHT;
                press(EditMenu.itemAction(output, op, cell));
                clickSound();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        for (boolean output : new boolean[] {false, true}) {
            int x = (int) mouseX - leftPos - E - 8;
            int y = (int) mouseY - topPos - gridY(output);
            if (x < 0 || x >= COLS * CELL + 8 || y < 0 || y >= gridRows(output) * CELL || scrollY == 0) continue;
            int cell = cellAt(output, mouseX, mouseY);
            if (cell >= 0 && cell < side(output).size()) {
                press(EditMenu.itemAction(output, scrollY > 0 ? EditMenu.OP_PLUS : EditMenu.OP_MINUS, cell));
            } else if (output) {
                outputScroll -= (int) Math.signum(scrollY);
            } else {
                inputScroll -= (int) Math.signum(scrollY);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) { // Échap
            onClose();
            return true;
        }
        if (skinBox.isFocused() && skinBox.visible) {
            if (keyCode == 257 || keyCode == 335) { // Entrée
                applySkin();
                return true;
            }
            return skinBox.keyPressed(keyCode, scanCode, modifiers) || skinBox.canConsumeInput();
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

package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.personnage.client.PersonnageScreen;
import fr.pandoramc.station.EditMenu;
import com.mojang.blaze3d.platform.NativeImage;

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
    // Onglet « Apparence et vie » d'un PNJ.
    private static final int S_SKIN = 56;
    private static final int S_PRESET = 72;
    private static final int S_DRAW = 88;
    private static final int S_LIFE = 112;
    private static final int S_IMMORTAL = 122;
    private static final int S_HEALTH = 140;
    private static final int S_RESPAWN = 158;
    private static final String[] QTE_HELP = {
            "La recette démarre toute seule.",
            "Forge : frapper 3 fois dans la zone.",
            "Assemblage : taper 6 flèches à temps.",
            "Alchimie : garder la jauge en zone."};

    private EditBox nameBox;
    private EditBox skinBox;
    /** PNJ : prix de l'article affiché, en dollars. */
    private EditBox priceBox;
    private final List<AbstractWidget> priceWidgets = new ArrayList<>();
    private long shownPrice = -1;
    private long priceErrorAt = 0;
    private final List<AbstractWidget> machineWidgets = new ArrayList<>();
    private final List<AbstractWidget> tabWidgets = new ArrayList<>();
    private final List<AbstractWidget> skinWidgets = new ArrayList<>();
    private final List<AbstractWidget> lifeWidgets = new ArrayList<>();
    private final List<AbstractWidget> recipeWidgets = new ArrayList<>();
    private AbstractWidget slimButton;
    private AbstractWidget immortalButton;
    /** PNJ : onglet « Apparence et vie » affiché à la place des articles. */
    private boolean settingsTab = false;
    private SkinEditor editor;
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

    /** PNJ : ouvert depuis l'écran admin du marchand, directement sur « Apparence et vie ». */
    static EditScreen appearance(EditMenu menu, Inventory inventory, Component title) {
        EditScreen screen = new EditScreen(menu, inventory, title);
        screen.settingsTab = true;
        return screen;
    }

    /** PNJ : l'onglet « Articles » est l'écran admin du marchand. */
    private void showArticles() {
        if (menu.getType() == fr.pandoramc.station.StationRegistry.EDIT_MERCHANT_MENU.get() && minecraft != null) {
            sendName();
            minecraft.setScreen(new MerchantAdminScreen(menu, minecraft.player.getInventory(), title));
        } else {
            settingsTab = false;
        }
    }

    @Override
    protected void init() {
        super.init();
        menu.slotsShown = true;
        String keepName = nameBox != null ? nameBox.getValue() : "";
        String keepSkin = skinBox != null ? skinBox.getValue() : "";
        String keepPrice = priceBox != null ? priceBox.getValue() : "";
        priceWidgets.clear();
        machineWidgets.clear();
        tabWidgets.clear();
        skinWidgets.clear();
        lifeWidgets.clear();
        recipeWidgets.clear();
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

        // PNJ : deux onglets, les articles et « Apparence et vie ».
        tabWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 8, y + ROW_A, 60, 14,
                Component.literal("Articles"), b -> showArticles())));
        tabWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 70, y + ROW_A, 96, 14,
                Component.literal("Apparence et vie"), b -> settingsTab = true)));

        // Skin : pseudo ou lien, skins de base, bras fins, dessin.
        skinBox = new EditBox(font, x + 12, y + S_SKIN + 3, 116, 10, Component.literal("Skin"));
        skinBox.setBordered(false);
        skinBox.setMaxLength(StationConfig.MAX_SKIN_LENGTH);
        skinBox.setTextColor(0xFFFFFF);
        skinBox.setHint(Component.literal("Pseudo ou lien d'image"));
        skinBox.setValue(keepSkin);
        skinWidgets.add(addRenderableWidget(skinBox));
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 134, y + S_SKIN, 26, 14,
                Component.literal("OK"), b -> applySkin())));
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 8, y + S_PRESET, 14, 13,
                Component.literal("<"), b -> press(EditMenu.BUTTON_SKIN_PREVIOUS))));
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 98, y + S_PRESET, 14, 13,
                Component.literal(">"), b -> press(EditMenu.BUTTON_SKIN_NEXT))));
        slimButton = addRenderableWidget(new Ui.FlatButton(x + 116, y + S_PRESET, 62, 13,
                Component.literal("Bras fins"), b -> press(EditMenu.BUTTON_SLIM)));
        skinWidgets.add(slimButton);
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 8, y + S_DRAW, 84, 14,
                Component.literal("Personnage…"), b -> openCreator())));
        skinWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 94, y + S_DRAW, 84, 14,
                Component.literal("Dessiner…"), b -> openEditor())));

        // Vie : immortel, points de vie, réapparition.
        immortalButton = addRenderableWidget(new Ui.FlatButton(x + 8, y + S_IMMORTAL, 110, 14,
                Component.literal("Immortel"), b -> press(EditMenu.BUTTON_IMMORTAL)));
        lifeWidgets.add(immortalButton);
        String[] health = {"-10", "-1", "+1", "+10"};
        for (int i = 0; i < health.length; i++) {
            int id = EditMenu.BUTTON_HEALTH + i;
            lifeWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 122 + i * 24, y + S_HEALTH, 22, 13,
                    Component.literal(health[i]), b -> press(id))));
        }
        String[] respawn = {"-5m", "-1m", "-10", "+10", "+1m", "+5m"};
        for (int i = 0; i < respawn.length; i++) {
            int id = EditMenu.BUTTON_RESPAWN + i;
            lifeWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 8 + i * 25, y + S_RESPAWN + 12, 23, 13,
                    Component.literal(respawn[i]), b -> press(id))));
        }

        // PNJ : prix de l'article, en dollars.
        priceBox = new EditBox(font, x + 42, y + ROW_B + 3, 66, 10, Component.literal("Prix"));
        priceBox.setBordered(false);
        priceBox.setMaxLength(12);
        priceBox.setTextColor(0xFFFFFF);
        priceBox.setHint(Component.literal("0"));
        priceBox.setValue(keepPrice);
        priceWidgets.add(addRenderableWidget(priceBox));
        priceWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 124, y + ROW_B, 26, 14,
                Component.literal("OK"), b -> applyPrice())));

        recipeWidgets.add(addRenderableWidget(new Ui.FlatButton(x + 166, y + ROW_RECIPE - 2, 56, 13,
                Component.literal("Supprimer"), b -> press(EditMenu.BUTTON_DELETE))));
        updateWidgets();
    }

    private void openEditor() {
        clickSound();
        skinBox.setFocused(false);
        nameBox.setFocused(false);
        String source = menu.config().skin;
        boolean slim = SkinCache.slim(source, menu.config().slim);
        editor = new SkinEditor(SkinCache.copyPixels(source, slim), slim, () -> editor = null, EditScreen::upload);
    }

    /** Met un skin fabriqué dans le jeu sur le PNJ en cours de configuration. */
    static void upload(byte[] png, NativeImage copy, boolean slim) {
        SkinCache.put(png, copy);
        PacketDistributor.sendToServer(new StationNetwork.SkinUploadPayload(png, slim));
    }

    private void openCreator() {
        clickSound();
        if (minecraft != null) minecraft.setScreen(new PersonnageScreen(this,
                SkinTarget.npcMenu(menu.config().name, menu.config().skin, menu.config().slim)));
    }

    /** Recettes visibles (pas l'onglet « Apparence et vie » d'un PNJ). */
    private boolean showsRecipe() {
        return !(menu.hasSkin() && settingsTab);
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

    private void applyPrice() {
        long cents = fr.pandoramc.money.Money.parse(priceBox.getValue());
        if (cents < 0 || cents > StationRecipe.MAX_PRICE) {
            priceErrorAt = Util.getMillis();
            return;
        }
        clickSound();
        press(EditMenu.PRICE | (int) cents);
        priceBox.setValue(priceText(cents));
        shownPrice = cents;
        priceBox.setFocused(false);
    }

    private static String priceText(long cents) {
        if (cents == 0) return "";
        return cents % 100 == 0 ? Long.toString(cents / 100)
                : String.format(java.util.Locale.FRANCE, "%d,%02d", cents / 100, cents % 100);
    }

    private void updateWidgets() {
        boolean npc = menu.hasSkin();
        priceWidgets.forEach(w -> w.visible = npc && !settingsTab);
        machineWidgets.forEach(w -> w.visible = menu.isMachine());
        tabWidgets.forEach(w -> w.visible = npc);
        skinWidgets.forEach(w -> w.visible = npc && settingsTab);
        lifeWidgets.forEach(w -> w.visible = npc && settingsTab);
        recipeWidgets.forEach(w -> w.visible = showsRecipe());
        boolean immortal = menu.config().immortal;
        immortalButton.setMessage(Component.literal(immortal ? "Immortel : oui" : "Immortel : non"));
        lifeWidgets.forEach(w -> {
            if (w != immortalButton) w.active = !immortal;
        });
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
        if (!showsRecipe() || editor != null) return -1;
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

    /** Aperçu de face du skin (16 × 32 pixels du skin, agrandis {@code s} fois). */
    private void drawSkinPreview(GuiGraphics g, int x, int y, int s) {
        String source = menu.config().skin;
        boolean slim = SkinCache.slim(source, menu.config().slim);
        ResourceLocation texture = SkinCache.texture(source, slim);
        int a = slim ? 3 : 4;
        g.fill(x - 3, y - 3, x + 16 * s + 3, y + 32 * s + 3, 0x22000000);
        part(g, texture, x + 4 * s, y, 8, 8, 8, 8, 40, 8, s);                 // tête
        part(g, texture, x + 4 * s, y + 8 * s, 20, 20, 8, 12, 20, 36, s);     // corps
        part(g, texture, x + (4 - a) * s, y + 8 * s, 44, 20, a, 12, 44, 36, s); // bras droit
        part(g, texture, x + 12 * s, y + 8 * s, 36, 52, a, 12, 52, 52, s);    // bras gauche
        part(g, texture, x + 4 * s, y + 20 * s, 4, 20, 4, 12, 4, 36, s);      // jambe droite
        part(g, texture, x + 8 * s, y + 20 * s, 20, 52, 4, 12, 4, 52, s);     // jambe gauche
    }

    private static void part(GuiGraphics g, ResourceLocation texture, int x, int y, int u, int v, int w, int h,
                             int overlayU, int overlayV, int s) {
        g.blit(texture, x, y, w * s, h * s, (float) u, (float) v, w, h, 64, 64);
        g.blit(texture, x, y, w * s, h * s, (float) overlayU, (float) overlayV, w, h, 64, 64);
    }

    /** « 45 s », « 2 min 30 s », « 1 h 5 min ». */
    private static String duration(int seconds) {
        if (seconds < 60) return seconds + " s";
        if (seconds < 3600) return seconds / 60 + " min" + (seconds % 60 != 0 ? " " + seconds % 60 + " s" : "");
        return seconds / 3600 + " h" + (seconds % 3600 / 60 != 0 ? " " + seconds % 3600 / 60 + " min" : "");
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
        // Prix de l'article affiché (sauf pendant que l'admin le tape).
        StationRecipe shown = menu.shownRecipe();
        long price = shown != null ? shown.price : 0;
        if (!priceBox.isFocused() && (price != shownPrice || menu.page() != lastPage)) {
            shownPrice = price;
            priceBox.setValue(priceText(price));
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
            // Onglet actif souligné.
            int tx = settingsTab ? x + 70 : x + 8;
            g.fill(tx, y + ROW_A + 14, tx + (settingsTab ? 96 : 60), y + ROW_A + 15, 0xC0FFFFFF);
        }
        if (!showsRecipe()) {
            boolean error = Util.getMillis() - skinErrorAt < 1200;
            field(g, x + 8, y + S_SKIN, 124, skinBox.isFocused(), error);
            drawSkinPreview(g, x + 188, y + S_SKIN, 2);
            g.fill(x + 8, y + S_LIFE + 4, x + 178, y + S_LIFE + 5, 0x14FFFFFF);
            return;
        }
        if (menu.hasSkin()) {
            field(g, x + 38, y + ROW_B, 82, priceBox.isFocused(), Util.getMillis() - priceErrorAt < 1200);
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
        if (!showsRecipe()) {
            StationConfig config = menu.config();
            g.drawCenteredString(font, MerchantSkins.label(config.skin), E + 60, S_PRESET + 3, Ui.TEXT);
            g.drawString(font, "Vie", E + 8, S_LIFE - 4, Ui.MUTED, false);
            int life = config.immortal ? Ui.MUTED : Ui.TEXT;
            g.drawString(font, "Points de vie : " + config.health, E + 8, S_HEALTH + 3, life, false);
            String back = !config.respawn ? "jamais" : duration(config.respawnSeconds);
            g.drawString(font, "Retour : " + back, E + 8, S_RESPAWN + 3, life, false);
            String status = SkinCache.status(config.skin);
            String first = config.immortal ? "Invincible."
                    : "Mortel : revient à sa place après le délai.";
            String second = config.immortal ? "Désactive « Immortel » pour régler sa vie."
                    : "Créatif ou /kill : retiré pour de bon.";
            String third = "Skin : pseudo, lien https://…png ou dessin.";
            if (Util.getMillis() - skinErrorAt < 1200) third = "Pseudo Minecraft ou lien https://…png";
            else if (status != null) third = "Skin : " + status;
            g.drawString(font, first, E + 8, HINT_Y, Ui.MUTED, false);
            g.drawString(font, second, E + 8, HINT_Y + 10, Ui.MUTED, false);
            g.drawString(font, third, E + 8, HINT_Y + 20, Ui.MUTED, false);
            return;
        }

        int count = menu.recipeCount();
        String page = menu.page() >= count ? "Nouvelle recette" : "Recette " + (menu.page() + 1) + " / " + count;
        g.drawString(font, page, E + 8, ROW_RECIPE + 1, Ui.TEXT, false);

        boolean machine = menu.isMachine();
        if (!machine) {
            g.drawString(font, "Prix", E + 8, ROW_B + 3, Ui.TEXT, false);
            g.drawString(font, "$", E + 112, ROW_B + 3, Ui.MUTED, false);
            g.drawString(font, "0 = gratuit", E + 156, ROW_B + 3, Ui.MUTED, false);
        }
        g.drawString(font, machine ? "Ingrédients" : "Items demandés en plus", E + 8, INPUT_Y - 10, Ui.MUTED, false);
        g.drawString(font, machine ? "Résultat" : "Il reçoit", E + 8, OUTPUT_Y - 10, Ui.MUTED, false);

        String context = "Maj+clic dans l'inventaire : ajouter";
        if (machine && menu.qte() != StationRecipe.QTE_NONE) {
            context = QTE_HELP[Math.floorMod(menu.qte(), StationRecipe.QTE_COUNT)];
        }
        g.drawString(font, "Clic + item : poser · clic droit : +1", E + 8, HINT_Y, Ui.MUTED, false);
        g.drawString(font, "Main vide : retirer · molette : quantité", E + 8, HINT_Y + 10, Ui.MUTED, false);
        g.drawString(font, context, E + 8, HINT_Y + 20, Ui.MUTED, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (editor != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 500);
            editor.render(g, font, mouseX, mouseY, width, height);
            g.pose().popPose();
            return;
        }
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
        if (editor != null) return editor.mouseClicked(mouseX, mouseY, button);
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
        if (editor != null) return true;
        if (!showsRecipe()) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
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
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (editor != null) return editor.mouseDragged(mouseX, mouseY, button);
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (editor != null) {
            editor.mouseReleased();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        return editor != null || super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (editor != null) return editor.keyPressed(keyCode);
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
        if (priceBox.isFocused() && priceBox.visible) {
            if (keyCode == 257 || keyCode == 335) { // Entrée
                applyPrice();
                return true;
            }
            return priceBox.keyPressed(keyCode, scanCode, modifiers) || priceBox.canConsumeInput();
        }
        if (nameBox.isFocused()) {
            // Empêche la touche « E » de fermer le menu pendant qu'on tape le nom.
            return nameBox.keyPressed(keyCode, scanCode, modifiers) || nameBox.canConsumeInput();
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        if (editor != null) editor.close();
        super.removed();
    }

    @Override
    public void onClose() {
        sendName();
        super.onClose();
    }

    private void sendName() {
        String name = nameBox.getValue().strip();
        if (nameReceived && !name.isEmpty() && !name.equals(menu.config().name)) {
            PacketDistributor.sendToServer(new StationNetwork.RenamePayload(name));
        }
    }
}

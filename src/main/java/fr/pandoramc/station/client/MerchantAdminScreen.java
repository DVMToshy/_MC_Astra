package fr.pandoramc.station.client;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import fr.pandoramc.personnage.client.PersonnageScreen;
import fr.pandoramc.money.Money;
import fr.pandoramc.station.EditMenu;
import fr.pandoramc.station.StationConfig;
import fr.pandoramc.station.StationNetwork;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import fr.pandoramc.outfit.OutfitItem;
import fr.pandoramc.station.MerchantDanger;
import fr.pandoramc.station.MerchantNpc;
import fr.pandoramc.station.MerchantSkins;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Écran admin d'un PNJ marchand (OP) : la liste des articles à gauche, l'article choisi
 * à droite (items reçus, prix en dollars, items demandés en plus). « Ajouter un item »
 * ouvre une recherche : on tape le nom ou on choisit une catégorie, puis on clique l'item.
 * L'onglet « Apparence et vie » ouvre l'ancien éditeur (skin, vie).
 */
public class MerchantAdminScreen extends AbstractContainerScreen<EditMenu> {
    private static final int W = 400;
    private static final int H = 236;
    private static final int HEADER_H = 42;
    private static final int SIDE_W = 140;
    private static final int LIST_X = 8;
    private static final int LIST_Y = 66;
    private static final int LIST_W = 124;
    private static final int LIST_H = H - LIST_Y - 8;
    private static final int ROW_H = 26;
    private static final int EX = 150;
    private static final int EY = 48;
    private static final int EW = 236;
    private static final int EH = H - EY - 8;
    private static final int LINE_H = 20;

    // Fenêtre de recherche d'items.
    private static final int PW = 272;
    private static final int PH = 196;
    private static final int COLS = 7;
    private static final int CELL_W = 35;
    private static final int CELL_H = 32;

    private static final int GREEN = 0xFF34C759;
    private static final int RED = 0xFFFF6B6B;
    private static final int SOFT = 0xFFA0A4AB;

    /** Zone cliquable enregistrée pendant le dessin (le dernier dessiné passe devant). */
    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private record Category(String name, List<Item> items) {}

    private static List<Category> categories;
    private static final Map<Item, String> SEARCH_NAMES = new HashMap<>();

    private final List<Hit> hits = new ArrayList<>();
    private final ModernField nameField = new ModernField(StationConfig.MAX_NAME_LENGTH, "Nom du marchand", c -> true);
    private final ModernField priceField = new ModernField(12, "0", c -> Character.isDigit(c) || c == ',' || c == '.');
    private final ModernField searchField = new ModernField(40, "Rechercher un item…", c -> true);
    private boolean nameReceived = false;
    private long shownPrice = -1;
    private int shownPage = -1;
    private long priceErrorAt = 0;
    private float listScroll = 0;
    private float editorScroll = 0;
    private int editorContentH = 0;
    private long openedAt;

    // Recherche : null = fermée, sinon true = item vendu, false = item demandé.
    private Boolean picking = null;
    /** Onglet Tenue affiché (sinon : Articles). */
    private boolean outfitTab = false;
    /** Onglet Apparence et vie affiché. */
    private boolean lookTab = false;
    private final ModernField skinField = new ModernField(StationConfig.MAX_SKIN_LENGTH, "Pseudo Minecraft ou lien https://…png", c -> true);
    private boolean skinReceived = false;
    private long skinErrorAt = 0;
    private SkinEditor editor;
    /** Recherche ouverte pour habiller le PNJ : index d'emplacement (0 tête … 3 chaussures), sinon -1. */
    private int outfitSlot = -1;
    private int category = 0;
    private boolean dropdownOpen = false;
    private float dropdownScroll = 0;
    /** Liste déroulante des factions (onglet Apparence et vie) : ouverte, défilement, place du champ et de la liste. */
    private boolean factionOpen = false;
    private float factionScroll = 0;
    private int[] factionBox, factionListBox;
    private float gridScroll = 0;
    private List<Item> results = List.of();

    public MerchantAdminScreen(EditMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = W;
        imageHeight = H;
        searchField.onChange = v -> refreshResults();
        priceField.onEnter = () -> {
            applyPrice();
            priceField.focused = false;
        };
        skinField.onEnter = this::applySkin;
        nameField.onEnter = () -> {
            sendName();
            nameField.focused = false;
        };
    }

    @Override
    protected void init() {
        super.init();
        menu.slotsShown = false;
        if (openedAt == 0) openedAt = Util.getMillis();
        if (categories == null) buildCategories();
        if (!menu.config().name.isEmpty() && !nameReceived) {
            nameReceived = true;
            nameField.setValue(menu.config().name);
        }
    }

    // --- Catégories et recherche --------------------------------------------------------

    private void buildCategories() {
        List<Category> list = new ArrayList<>();
        List<Item> all = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item != Items.AIR) all.add(item);
        }
        // Les items PandoraMC d'abord.
        all.sort((a, b) -> Boolean.compare(!isPandora(a), !isPandora(b)));
        list.add(new Category("Tous", all));
        List<Category> pandora = new ArrayList<>();
        List<Category> vanilla = new ArrayList<>();
        try {
            if (minecraft != null && minecraft.player != null && minecraft.level != null) {
                CreativeModeTabs.tryRebuildTabContents(minecraft.player.connection.enabledFeatures(), true,
                        minecraft.level.registryAccess());
            }
            for (CreativeModeTab tab : CreativeModeTabs.allTabs()) {
                if (tab.getType() != CreativeModeTab.Type.CATEGORY) continue;
                Set<Item> items = new LinkedHashSet<>();
                for (ItemStack stack : tab.getDisplayItems()) items.add(stack.getItem());
                if (items.isEmpty()) continue;
                ResourceLocation key = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab);
                Category category = new Category(tab.getDisplayName().getString(), new ArrayList<>(items));
                if (key != null && key.getNamespace().equals("pandoramc")) pandora.add(category);
                else vanilla.add(category);
            }
        } catch (RuntimeException e) {
            // Onglets indisponibles : on garde « Tous ».
        }
        list.addAll(pandora);
        list.addAll(vanilla);
        categories = list;
    }

    private static boolean isPandora(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("pandoramc");
    }

    private static String normalize(String text) {
        String n = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT);
    }

    private static String searchName(Item item) {
        return SEARCH_NAMES.computeIfAbsent(item, i -> normalize(new ItemStack(i).getHoverName().getString())
                + " " + BuiltInRegistries.ITEM.getKey(i).getPath().replace('_', ' '));
    }

    private void refreshResults() {
        String query = normalize(searchField.value().strip());
        List<Item> source = outfitSlot >= 0 ? outfitItems(outfitSlot)
                : categories.get(Math.clamp(category, 0, categories.size() - 1)).items();
        if (query.isEmpty()) {
            results = source;
        } else {
            List<Item> found = new ArrayList<>();
            for (Item item : source) if (searchName(item).contains(query)) found.add(item);
            results = found;
        }
        gridScroll = 0;
    }

    /** Vêtements (et armures) qui vont à l'emplacement de tenue {@code slot}, les tenues PandoraMC d'abord. */
    private static List<Item> outfitItems(int slot) {
        List<Item> items = new ArrayList<>();
        if (slot == MerchantNpc.WEAPON_SLOT) {
            for (Item item : BuiltInRegistries.ITEM) if (MerchantDanger.weapon(item)) items.add(item);
            return items;
        }
        EquipmentSlot target = MerchantNpc.OUTFIT_SLOTS[slot];
        for (Item item : BuiltInRegistries.ITEM) {
            if (item instanceof OutfitItem outfit ? outfit.piece().slot() == target
                    : item instanceof ArmorItem armor && armor.getEquipmentSlot() == target) {
                items.add(item);
            }
        }
        items.sort((a, b) -> Boolean.compare(!(a instanceof OutfitItem), !(b instanceof OutfitItem)));
        return items;
    }

    private void openOutfitPicker(int slot) {
        outfitSlot = slot;
        openPicker(true);
    }

    private void openPicker(boolean output) {
        applyPrice();
        priceField.focused = false;
        nameField.focused = false;
        picking = output;
        dropdownOpen = false;
        searchField.setValue("");
        searchField.focused = true;
        refreshResults();
        clickSound();
    }

    private void closePicker() {
        picking = null;
        outfitSlot = -1;
        searchField.focused = false;
        dropdownOpen = false;
    }

    // --- Actions envoyées au serveur ------------------------------------------------------

    private void press(int action) {
        PacketDistributor.sendToServer(new StationNetwork.MenuActionPayload(menu.containerId, action));
    }

    private void itemAction(boolean output, int op, int index) {
        press(EditMenu.ITEM | (output ? EditMenu.OUTPUT : 0) | (op << 20) | index);
    }

    private void applyPrice() {
        if (!priceField.focused && shownPrice >= 0 && priceField.value().equals(priceText(shownPrice))) return;
        long cents = Money.parse(priceField.value());
        if (cents < 0 || cents > StationRecipe.MAX_PRICE) {
            priceErrorAt = Util.getMillis();
            return;
        }
        StationRecipe recipe = menu.shownRecipe();
        long current = recipe != null ? recipe.price : 0;
        if (cents != current) press(EditMenu.PRICE | (int) cents);
        shownPrice = cents;
        priceField.setValue(priceText(cents));
    }

    private static String priceText(long cents) {
        if (cents == 0) return "";
        return cents % 100 == 0 ? Long.toString(cents / 100)
                : String.format(Locale.FRANCE, "%d,%02d", cents / 100, cents % 100);
    }

    private void sendName() {
        String name = nameField.value().strip();
        if (nameReceived && !name.isEmpty() && !name.equals(menu.config().name)) {
            PacketDistributor.sendToServer(new StationNetwork.RenamePayload(name));
        }
    }

    private void showTab(boolean outfit, boolean look) {
        applyPrice();
        priceField.focused = false;
        skinField.focused = false;
        outfitTab = outfit;
        lookTab = look;
        clickSound();
    }

    private void applySkin() {
        String clean = MerchantSkins.normalize(skinField.value().strip());
        if (clean == null) {
            skinErrorAt = Util.getMillis();
            return;
        }
        SkinCache.retry(clean);
        clickSound();
        PacketDistributor.sendToServer(new StationNetwork.SkinPayload(clean, menu.config().slim));
        skinField.focused = false;
    }

    private void openEditor() {
        clickSound();
        skinField.focused = false;
        nameField.focused = false;
        String source = menu.config().skin;
        boolean slim = SkinCache.slim(source, menu.config().slim);
        editor = new SkinEditor(SkinCache.copyPixels(source, slim), slim, () -> editor = null, EditScreen::upload);
    }

    private void openCreator() {
        clickSound();
        sendName();
        if (minecraft != null) minecraft.setScreen(new PersonnageScreen(this,
                SkinTarget.npcMenu(menu.config().name, menu.config().skin, menu.config().slim)));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        StationConfig config = menu.config();
        if (!nameReceived && !config.name.isEmpty()) {
            nameReceived = true;
            if (nameField.value().isEmpty()) nameField.setValue(config.name);
        }
        if (!skinReceived && !config.name.isEmpty()) {
            skinReceived = true;
            if (MerchantSkins.kind(config.skin) != MerchantSkins.Kind.PRESET) skinField.setValue(config.skin);
        }
        StationRecipe recipe = menu.shownRecipe();
        long price = recipe != null ? recipe.price : 0;
        if (menu.page() != shownPage) {
            shownPage = menu.page();
            editorScroll = 0;
            priceField.focused = false;
            shownPrice = price;
            priceField.setValue(priceText(price));
        } else if (!priceField.focused && price != shownPrice) {
            shownPrice = price;
            priceField.setValue(priceText(price));
        }
    }

    // --- Dessin -----------------------------------------------------------------------------

    private void hit(int x, int y, int w, int h, Runnable action) {
        hits.add(new Hit(x, y, w, h, action));
    }

    private static boolean over(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Pas de voile noir : on voit le monde derrière. Le fond du menu est dessiné ici. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        hits.clear();
        int x0 = leftPos;
        int y0 = topPos;
        Ui.smoothRound(g, x0 - 1, y0 - 1, W + 2, H + 2, 10, 0x30FFFFFF);
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xB8121418);
        g.fill(x0, y0 + HEADER_H, x0 + W, y0 + HEADER_H + 1, 0x16FFFFFF);
        g.fill(x0 + SIDE_W, y0 + HEADER_H + 1, x0 + SIDE_W + 1, y0 + H - 6, 0x16FFFFFF);
        int mx = picking != null ? -1000 : mouseX;
        int my = picking != null ? -1000 : mouseY;
        drawHeader(g, mx, my);
        if (outfitTab) {
            drawOutfit(g, mouseX, mouseY, mx, my);
        } else if (lookTab) {
            drawLook(g, mouseX, mouseY, mx, my);
        } else {
            drawList(g, mx, my);
            drawEditor(g, mx, my);
        }
        if (picking != null) drawPicker(g, mouseX, mouseY);
        if (lookTab && factionOpen && factionBox != null && picking == null) drawFactions(g, mx, my);
    }

    /** Liste déroulante des factions (sous le champ « Faction » de l'onglet Apparence et vie). */
    private void drawFactions(GuiGraphics g, int mx, int my) {
        List<String> choices = new ArrayList<>();
        choices.add("Aucune");
        choices.addAll(menu.config().factionChoices);
        int x = factionBox[0], y = factionBox[1], w = factionBox[2];
        int rowH = 13;
        int visible = Math.min(choices.size(), 9);
        int h = visible * rowH + 4;
        factionScroll = Math.clamp(factionScroll, 0, Math.max(0, (choices.size() - visible) * rowH));
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        Ui.smoothRound(g, x - 1, y - 1, w + 2, h + 2, 7, 0x40FFFFFF);
        Ui.smoothRound(g, x, y, w, h, 6, 0xFC2A2D33);
        hit(x, y, w, h, () -> {});
        factionListBox = new int[] {x, y, w, h};
        g.enableScissor(x, y + 2, x + w, y + h - 2);
        String current = menu.config().base.isEmpty() ? "" : menu.config().baseName;
        for (int i = 0; i < choices.size(); i++) {
            int ry = y + 2 + i * rowH - Math.round(factionScroll);
            if (ry + rowH < y || ry > y + h) continue;
            String[] parts = choices.get(i).split("\t", 2);
            boolean selected = i == 0 ? current.isEmpty() : parts[0].equals(current);
            boolean hoveredRow = over(mx, my, x + 2, ry, w - 4, rowH) && my >= y + 2 && my < y + h - 2;
            if (selected || hoveredRow) Ui.smoothRound(g, x + 2, ry, w - 4, rowH, 4, selected ? 0x3AFFFFFF : 0x1CFFFFFF);
            String where = parts.length > 1 ? parts[1] : "";
            int ww = where.isEmpty() ? 0 : font.width(Ui.modern(where)) + 6;
            g.drawString(font, fit(parts[0], w - 14 - ww), x + 6, ry + 3, i == 0 ? SOFT : Ui.TEXT, false);
            if (!where.isEmpty()) g.drawString(font, Ui.modern(where), x + w - 6 - ww + 6, ry + 3, 0xFF6E727A, false);
            int index = i;
            int top = Math.max(ry, y + 2);
            int bottom = Math.min(ry + rowH, y + h - 2);
            if (bottom > top) hit(x + 2, top, w - 4, bottom - top, () -> {
                press(EditMenu.FACTION_SET | index);
                factionOpen = false;
                clickSound();
            });
        }
        g.disableScissor();
        g.pose().popPose();
    }

    private void drawHeader(GuiGraphics g, int mx, int my) {
        int x0 = leftPos;
        int y0 = topPos;
        g.drawString(font, Ui.modern("CONFIGURER LE MARCHAND"), x0 + 14, y0 + 6, SOFT, false);
        // Nom du marchand.
        int fx = x0 + 14;
        int fy = y0 + 17;
        Ui.smoothRound(g, fx, fy, 170, 18, 6, nameField.focused ? 0x50FFFFFF : 0x22FFFFFF);
        Ui.smoothRound(g, fx + 1, fy + 1, 168, 16, 5, 0xFF1B1D22);
        nameField.render(g, font, fx + 7, fy + 4, 112, Ui.TEXT, true);
        hit(fx, fy, 170, 18, () -> focus(nameField));
        // Nom affiché au-dessus de sa tête, ou caché.
        boolean hidden = menu.config().hideName;
        int px = fx + 125;
        boolean hovered = over(mx, my, px, fy + 3, 42, 12);
        Ui.smoothRound(g, px, fy + 3, 42, 12, 4, hovered ? 0x40FFFFFF : 0x20FFFFFF);
        Component eye = Ui.modern(hidden ? "Caché" : "Visible");
        g.drawString(font, eye, px + (42 - font.width(eye)) / 2, fy + 5, hidden ? SOFT : Ui.TEXT, false);
        hit(px, fy + 3, 42, 12, () -> {
            press(EditMenu.BUTTON_HIDE_NAME);
            clickSound();
        });
        // Supprimer le PNJ : deux clics (le premier demande confirmation pendant 3 s).
        boolean confirm = Util.getMillis() - removeAskedAt < 3000;
        Component del = Ui.modern(confirm ? "Confirmer la suppression" : "Supprimer le PNJ");
        int dw = font.width(del) + 12;
        int dx = x0 + W - 12 - dw;
        boolean delHover = over(mx, my, dx, y0 + 1, dw, 12);
        Ui.smoothRound(g, dx, y0 + 1, dw, 12, 4, confirm ? (delHover ? 0xFFE0524F : 0xD0D0453F) : delHover ? 0x40FF6B6B : 0x1CFF6B6B);
        g.drawString(font, del, dx + 6, y0 + 3, confirm ? 0xFFFFFFFF : 0xFFFF9A9A, false);
        hit(dx, y0 + 1, dw, 12, () -> {
            clickSound();
            if (Util.getMillis() - removeAskedAt < 3000) press(EditMenu.BUTTON_REMOVE_NPC);
            else removeAskedAt = Util.getMillis();
        });
        // Onglets : Articles | Tenue | Apparence et vie.
        int tx = x0 + W - 12 - 196;
        int ty = y0 + 14;
        Ui.smoothRound(g, tx, ty, 196, 20, 7, 0x16FFFFFF);
        tab(g, "Articles", tx + 2, ty, 56, !outfitTab && !lookTab, mx, my, () -> showTab(false, false));
        tab(g, "Tenue", tx + 58, ty, 50, outfitTab, mx, my, () -> showTab(true, false));
        tab(g, "Apparence et vie", tx + 108, ty, 86, lookTab, mx, my, () -> showTab(false, true));
    }

    private void tab(GuiGraphics g, String label, int x, int y, int w, boolean selected, int mx, int my, Runnable action) {
        if (selected) Ui.smoothRound(g, x, y + 2, w, 16, 6, 0x3AFFFFFF);
        Component text = selected ? Ui.modernBold(label) : Ui.modern(label);
        boolean hovered = over(mx, my, x, y, w, 20);
        g.drawString(font, text, x + (w - font.width(text)) / 2, y + 5, selected || hovered ? Ui.TEXT : SOFT, false);
        if (!selected) hit(x, y, w, 20, action);
    }

    // --- Onglet Apparence et vie -----------------------------------------------------------

    private void drawLook(GuiGraphics g, int mouseX, int mouseY, int mx, int my) {
        int x0 = leftPos;
        int y0 = topPos;
        StationConfig config = menu.config();
        LivingEntity npc = npc();
        drawPreview(g, npc, mx, my);
        int x = x0 + EX;
        int y = y0 + EY;

        // Skin : pseudo ou lien, puis OK (l'état du skin s'affiche dans le champ, à droite).
        Component skinLabel = Ui.modernBold("Skin");
        g.drawString(font, skinLabel, x, y + 5, Ui.TEXT, false);
        int fx = x + font.width(skinLabel) + 6;
        int fw = x + EW - 38 - fx;
        String status = SkinCache.status(config.skin);
        boolean error = Util.getMillis() - skinErrorAt < 1500;
        Ui.smoothRound(g, fx, y, fw, 18, 6, error ? 0xC0FF6B6B : skinField.focused ? 0x60FFFFFF : 0x26FFFFFF);
        Ui.smoothRound(g, fx + 1, y + 1, fw - 2, 16, 5, 0xFF1B1D22);
        int textW = fw - 14;
        if (status != null && !skinField.focused && !skinField.value().isEmpty()) {
            Component c = fit(status, fw / 2);
            textW = fw - 20 - font.width(c);
            g.drawString(font, c, fx + fw - 7 - font.width(c), y + 5, SOFT, false);
        }
        skinField.render(g, font, fx + 7, y + 5, textW, Ui.TEXT, false);
        hit(fx, y, fw, 18, () -> focus(skinField));
        pill(g, "OK", x + EW - 34, y, 34, 18, true, true, mx, my, this::applySkin);
        y += 21;

        // Skins tout prêts ‹ nom › et largeur des bras.
        int sw = 140;
        Ui.smoothRound(g, x, y, sw, 16, 6, 0x14FFFFFF);
        roundButton(g, x + 3, y + 2, "‹", mx, my);
        hit(x + 3, y + 2, 12, 12, () -> {
            press(EditMenu.BUTTON_SKIN_PREVIOUS);
            clickSound();
        });
        roundButton(g, x + sw - 15, y + 2, "›", mx, my);
        hit(x + sw - 15, y + 2, 12, 12, () -> {
            press(EditMenu.BUTTON_SKIN_NEXT);
            clickSound();
        });
        Component preset = fit(MerchantSkins.label(config.skin), sw - 36);
        g.drawString(font, preset, x + (sw - font.width(preset)) / 2, y + 4, Ui.TEXT, false);
        boolean auto = MerchantSkins.kind(config.skin) == MerchantSkins.Kind.PLAYER;
        int bx = x + sw + 6;
        int bw = EW - sw - 6;
        Ui.smoothRound(g, bx, y, bw, 16, 6, 0x14FFFFFF);
        g.drawString(font, Ui.modern(auto ? "Bras : auto" : "Bras fins"), bx + 7, y + 4, auto ? SOFT : Ui.TEXT, false);
        if (!auto) {
            drawToggle(g, bx + bw - 21, y + 4, config.slim);
            hit(bx, y, bw, 16, () -> {
                press(EditMenu.BUTTON_SLIM);
                clickSound();
            });
        }
        y += 20;

        // Créer ou dessiner un skin.
        int half = (EW - 5) / 2;
        pill(g, "Créer ou modifier…", x, y, half, 16, false, true, mx, my, this::openCreator);
        pill(g, "Dessiner…", x + half + 5, y, EW - half - 5, 16, false, true, mx, my, this::openEditor);
        y += 20;

        // Base (générateur le plus proche) : ses ventes vont dans l'appli Gestion des terminaux, ses membres remplissent sa réserve.
        Ui.smoothRound(g, x, y, EW, 18, 6, 0x12FFFFFF);
        g.drawString(font, Ui.modern("Faction"), x + 8, y + 5, SOFT, false);
        String fname = config.base.isEmpty() ? "Aucune" : config.baseName;
        // Liste déroulante : toutes les factions du serveur (générateurs posés).
        int facX = x + 8 + font.width(Ui.modern("Faction")) + 8;
        int facW = x + EW - 3 - facX;
        boolean overFaction = over(mx, my, facX, y + 2, facW, 14);
        Ui.smoothRound(g, facX, y + 2, facW, 14, 5, overFaction || factionOpen ? 0x40FFFFFF : 0x20FFFFFF);
        g.drawString(font, fit(fname, facW - 20), facX + 6, y + 5, config.base.isEmpty() ? SOFT : Ui.TEXT, false);
        g.drawString(font, Ui.modern("\u25BE"), facX + facW - 11, y + 5, SOFT, false);
        hit(facX, y + 2, facW, 14, () -> {
            factionOpen = !factionOpen;
            factionScroll = 0;
            clickSound();
        });
        factionBox = new int[] {facX, y + 17, facW};
        y += 20;
        // Vie : immortel ou non, et les monstres l'attaquent ou non (même immortel, sans lui faire mal).
        boolean immortal = config.immortal;
        int lw = 84;
        Ui.smoothRound(g, x, y, lw, 18, 6, 0x12FFFFFF);
        g.drawString(font, Ui.modern("Immortel"), x + 8, y + 5, Ui.TEXT, false);
        drawToggle(g, x + lw - 21, y + 5, immortal);
        hit(x, y, lw, 18, () -> {
            press(EditMenu.BUTTON_IMMORTAL);
            clickSound();
        });
        int ax = x + lw + 4;
        int aw = EW - lw - 4;
        Ui.smoothRound(g, ax, y, aw, 18, 6, 0x12FFFFFF);
        g.drawString(font, fit("Attaquable par les mobs", aw - 36), ax + 8, y + 5, Ui.TEXT, false);
        drawToggle(g, ax + aw - 21, y + 5, config.attackable);
        hit(ax, y, aw, 18, () -> {
            press(EditMenu.BUTTON_ATTACKABLE);
            clickSound();
        });
        y += 20;
        stepRow(g, x, y, "Points de vie", Integer.toString(config.health),
                new String[] {"−10", "−1", "+1", "+10"}, EditMenu.BUTTON_HEALTH, !immortal, mx, my);
        y += 20;
        // Réapparition après sa mort (PNJ mortel) : oui / non, puis le délai.
        Ui.smoothRound(g, x, y, EW, 18, 6, 0x12FFFFFF);
        String respawnLabel = immortal ? "Réapparaît après sa mort (il est immortel)" : "Réapparaît à sa place après sa mort";
        g.drawString(font, fit(respawnLabel, EW - 36), x + 8, y + 5, immortal ? 0xFF6E727A : Ui.TEXT, false);
        drawToggle(g, x + EW - 23, y + 5, config.respawn);
        if (!immortal) hit(x, y, EW, 18, () -> {
            press(EditMenu.BUTTON_RESPAWN_TOGGLE);
            clickSound();
        });
        y += 20;
        String back = !config.respawn ? "jamais" : config.respawnSeconds == 0 ? "aussitôt" : duration(config.respawnSeconds);
        stepRow(g, x, y, "Délai", back, new String[] {"−5m", "−1m", "−10s", "+10s", "+1m", "+5m"},
                EditMenu.BUTTON_RESPAWN, !immortal && config.respawn, mx, my);
        y += 20;
        // Figé : ne regarde plus les joueurs ; on choisit son orientation.
        boolean frozen = config.frozen;
        Ui.smoothRound(g, x, y, EW, 18, 6, 0x12FFFFFF);
        Component frozenLabel = Ui.modern("Immobile");
        g.drawString(font, frozenLabel, x + 8, y + 5, Ui.TEXT, false);
        int tgx = x + 8 + font.width(frozenLabel) + 8;
        drawToggle(g, tgx, y + 5, frozen);
        hit(x, y, tgx + 15 - x + 4, 18, () -> {
            press(EditMenu.BUTTON_FROZEN);
            clickSound();
        });
        String[] turns = {"−45°", "−15°", "+15°", "+45°"};
        int tbx = x + EW - 3;
        for (int i = turns.length - 1; i >= 0; i--) {
            Component c = Ui.modern(turns[i]);
            int w = font.width(c) + 8;
            tbx -= w;
            int id = EditMenu.BUTTON_TURN + i;
            boolean hovered = frozen && over(mx, my, tbx, y + 3, w, 12);
            Ui.smoothRound(g, tbx, y + 3, w, 12, 4, !frozen ? 0x0CFFFFFF : hovered ? 0x40FFFFFF : 0x20FFFFFF);
            g.drawString(font, c, tbx + 4, y + 5, frozen ? Ui.TEXT : 0xFF6E727A, false);
            if (frozen) hit(tbx, y + 3, w, 12, () -> {
                press(id);
                clickSound();
            });
            tbx -= 3;
        }
    }

    // --- Aperçu du PNJ ----------------------------------------------------------------------

    private static final int PREVIEW_TOP = 50;
    private static final int SLIDER_Y = H - 20;
    /** Angle de l'aperçu, en degrés (0 = de face). */
    /** Moment du premier clic sur « Supprimer le PNJ » (le second, dans les 3 s, confirme). */
    private long removeAskedAt = -10000L;
    private float previewYaw = 0F;
    private boolean draggingSlider = false;

    /** Le PNJ, immobile (ni souris ni animation), tourné de {@link #previewYaw}, puis le curseur. */
    private void drawPreview(GuiGraphics g, LivingEntity npc, int mx, int my) {
        int x1 = leftPos + 10;
        int x2 = leftPos + SIDE_W - 10;
        int y1 = topPos + PREVIEW_TOP;
        int y2 = topPos + SLIDER_Y - 6;
        if (npc == null) {
            g.drawString(font, Ui.modern("PNJ trop loin"), x1 + 4, y1 + 6, SOFT, false);
        } else {
            g.enableScissor(x1, y1, x2, y2);
            Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI);
            Quaternionf camera = new Quaternionf().rotateX(0F);
            float body = npc.yBodyRot;
            float bodyO = npc.yBodyRotO;
            float yaw = npc.getYRot();
            float pitch = npc.getXRot();
            float head = npc.yHeadRot;
            float headO = npc.yHeadRotO;
            int age = npc.tickCount;
            float angle = 180F + previewYaw;
            npc.yBodyRot = angle;
            npc.yBodyRotO = angle;
            npc.setYRot(angle);
            npc.setXRot(0F);
            npc.yHeadRot = angle;
            npc.yHeadRotO = angle;
            npc.tickCount = 0; // bras immobiles
            float scale = npc.getScale();
            Vector3f translate = new Vector3f(0F, npc.getBbHeight() / 2F + 0.0625F * scale, 0F);
            InventoryScreen.renderEntityInInventory(g, (x1 + x2) / 2F, (y1 + y2) / 2F, 66F / scale, translate,
                    pose, camera, npc);
            npc.yBodyRot = body;
            npc.yBodyRotO = bodyO;
            npc.setYRot(yaw);
            npc.setXRot(pitch);
            npc.yHeadRot = head;
            npc.yHeadRotO = headO;
            npc.tickCount = age;
            g.disableScissor();
        }
        // Curseur pour tourner l'aperçu.
        int tx = x1 + 6;
        int tw = x2 - x1 - 12;
        int ty = topPos + SLIDER_Y;
        Ui.smoothRound(g, tx, ty, tw, 4, 2, 0x30FFFFFF);
        float t = (previewYaw + 180F) / 360F;
        int kx = tx + Math.round(t * tw);
        Ui.smoothRound(g, tx, ty, Math.max(4, kx - tx), 4, 2, 0x80FFFFFF);
        boolean hovered = draggingSlider || over(mx, my, tx - 4, ty - 5, tw + 8, 14);
        Ui.smoothRound(g, kx - 5, ty - 3, 10, 10, 5, hovered ? 0xFFFFFFFF : 0xFFD0D4DA);
        hit(tx - 4, ty - 5, tw + 8, 14, () -> {
            draggingSlider = true;
            dragSlider(mx);
        });
    }

    private void dragSlider(double mouseX) {
        int tx = leftPos + 16;
        int tw = SIDE_W - 32;
        float t = (float) Math.clamp((mouseX - tx) / tw, 0.0, 1.0);
        previewYaw = t * 360F - 180F;
    }

    /** Ligne « libellé · valeur » suivie de petits boutons de réglage. */
    private void stepRow(GuiGraphics g, int x, int y, String label, String value, String[] steps, int firstButton,
                         boolean active, int mx, int my) {
        Ui.smoothRound(g, x, y, EW, 18, 6, 0x12FFFFFF);
        g.drawString(font, Ui.modern(label), x + 8, y + 5, active ? SOFT : 0xFF6E727A, false);
        Component v = Ui.modernBold(value);
        g.drawString(font, v, x + 8 + font.width(Ui.modern(label)) + 6, y + 5, active ? Ui.TEXT : 0xFF6E727A, false);
        int bx = x + EW - 3;
        for (int i = steps.length - 1; i >= 0; i--) {
            Component c = Ui.modern(steps[i]);
            int w = font.width(c) + 8;
            bx -= w;
            int id = firstButton + i;
            boolean hovered = active && over(mx, my, bx, y + 3, w, 12);
            Ui.smoothRound(g, bx, y + 3, w, 12, 4, !active ? 0x0CFFFFFF : hovered ? 0x40FFFFFF : 0x20FFFFFF);
            g.drawString(font, c, bx + 4, y + 5, active ? Ui.TEXT : 0xFF6E727A, false);
            if (active) hit(bx, y + 3, w, 12, () -> {
                press(id);
                clickSound();
            });
            bx -= 3;
        }
    }

    /** Bouton arrondi plein (vert si {@code primary}). */
    private void pill(GuiGraphics g, String label, int x, int y, int w, int h, boolean primary, boolean active,
                      int mx, int my, Runnable action) {
        boolean hovered = active && over(mx, my, x, y, w, h);
        int color = primary ? (hovered ? 0xFF46D36A : GREEN) : (hovered ? 0x40FFFFFF : 0x22FFFFFF);
        Ui.smoothRound(g, x, y, w, h, 6, color);
        Component c = primary ? Ui.modernBold(label) : fit(label, w - 8);
        g.drawString(font, c, x + (w - font.width(c)) / 2, y + (h - 8) / 2, Ui.TEXT, false);
        if (active) hit(x, y, w, h, action);
    }

    /** Interrupteur : gris à gauche (éteint), vert à droite (allumé). */
    private static void drawToggle(GuiGraphics g, int x, int y, boolean on) {
        Ui.smoothRound(g, x, y, 15, 8, 4, on ? 0xFF3FBF7F : 0x50FFFFFF);
        Ui.smoothRound(g, on ? x + 8 : x + 1, y + 1, 6, 6, 3, on ? 0xFFFFFFFF : 0xFFD0D4DA);
    }

    /** « 45 s », « 2 min 30 s », « 1 h 5 min ». */
    private static String duration(int seconds) {
        if (seconds < 60) return seconds + " s";
        if (seconds < 3600) return seconds / 60 + " min" + (seconds % 60 != 0 ? " " + seconds % 60 + " s" : "");
        return seconds / 3600 + " h" + (seconds % 3600 / 60 != 0 ? " " + seconds % 3600 / 60 + " min" : "");
    }

    // --- Onglet Tenue ---------------------------------------------------------------------

    /** Les 4 emplacements de vêtements, puis l'arme ({@link MerchantNpc#WEAPON_SLOT}). */
    private static final String[] OUTFIT_NAMES = {"Tête", "Haut", "Bas", "Chaussures", "Arme"};

    private LivingEntity npc() {
        if (minecraft == null || minecraft.level == null) return null;
        return minecraft.level.getEntity(menu.entityId()) instanceof LivingEntity living ? living : null;
    }

    private void drawOutfit(GuiGraphics g, int mouseX, int mouseY, int mx, int my) {
        int x0 = leftPos;
        int y0 = topPos;
        LivingEntity npc = npc();
        // Aperçu du PNJ à gauche (immobile, tourné avec le curseur).
        drawPreview(g, npc, mx, my);
        int x = x0 + EX;
        int y = y0 + EY;
        g.drawString(font, Ui.modernBold("Ce que porte le PNJ"), x, y + 2, Ui.TEXT, false);
        y += 14;
        // Tête, haut, bas, chaussures, puis l'arme (sortie seulement quand il se défend).
        for (int i = 0; i < OUTFIT_NAMES.length; i++) {
            boolean weaponRow = i == MerchantNpc.WEAPON_SLOT;
            ItemStack worn = npc == null ? ItemStack.EMPTY
                    : weaponRow ? (npc instanceof MerchantNpc merchant ? merchant.weapon() : ItemStack.EMPTY)
                    : npc.getItemBySlot(MerchantNpc.OUTFIT_SLOTS[i]);
            Ui.smoothRound(g, x, y, EW, 22, 7, 0x12FFFFFF);
            g.drawString(font, Ui.modern(OUTFIT_NAMES[i]), x + 8, y + 7, SOFT, false);
            int ix = x + 72;
            if (worn.isEmpty()) {
                Ui.dashed(g, ix, y + 4, 14, 14, 0x40FFFFFF);
                g.drawString(font, Ui.modern(weaponRow ? "Mains nues" : "Rien"), ix + 20, y + 7, SOFT, false);
            } else {
                g.renderItem(worn, ix - 1, y + 3);
                g.drawString(font, fit(worn.getHoverName().getString(), EW - 170), ix + 20, y + 7, Ui.TEXT, false);
            }
            int index = i;
            Component choose = Ui.modernBold(worn.isEmpty() ? "Choisir" : "Changer");
            int cw = font.width(choose) + 14;
            int cx = x + EW - 26 - cw;
            boolean overChoose = over(mx, my, cx, y + 4, cw, 14);
            Ui.smoothRound(g, cx, y + 4, cw, 14, 5, overChoose ? 0x48FFFFFF : 0x24FFFFFF);
            g.drawString(font, choose, cx + 7, y + 7, Ui.TEXT, false);
            hit(cx, y + 4, cw, 14, () -> openOutfitPicker(index));
            if (!worn.isEmpty()) {
                boolean overRemove = over(mx, my, x + EW - 18, y + 5, 12, 12);
                g.drawString(font, Ui.modernBig("×"), x + EW - 15, y + 6, overRemove ? RED : SOFT, false);
                hit(x + EW - 18, y + 5, 12, 12, () -> {
                    PacketDistributor.sendToServer(new StationNetwork.AdminOutfitPayload(index,
                            BuiltInRegistries.ITEM.getKey(Items.AIR)));
                    clickSound();
                });
            }
            y += 24;
        }
        // Face aux monstres : rien, il s'enfuit, ou il se défend (avec l'arme ci-dessus).
        y += 2;
        Ui.smoothRound(g, x, y, EW, 18, 6, 0x12FFFFFF);
        String[] choices = {"Rien", "S'enfuit", "Se défend"};
        int reaction = menu.config().reaction;
        int bx = x + EW - 3;
        for (int i = choices.length - 1; i >= 0; i--) {
            Component c = Ui.modern(choices[i]);
            int w = font.width(c) + 10;
            bx -= w;
            int id = EditMenu.BUTTON_REACTION + i;
            boolean on = reaction == i;
            boolean hovered = over(mx, my, bx, y + 3, w, 12);
            Ui.smoothRound(g, bx, y + 3, w, 12, 4, on ? 0xFF3FBF7F : hovered ? 0x40FFFFFF : 0x20FFFFFF);
            g.drawString(font, c, bx + 5, y + 5, Ui.TEXT, false);
            hit(bx, y + 3, w, 12, () -> {
                press(id);
                clickSound();
            });
            bx -= 3;
        }
        g.drawString(font, fit("Face aux monstres", bx - x - 10), x + 8, y + 5, Ui.TEXT, false);
        y += 20;
        // Dégâts de chaque coup quand il se défend : selon l'arme (0), ou une valeur fixe en points de vie.
        int damage = menu.config().damage;
        String value = damage == 0 ? "selon l'arme" : damage + " PV";
        stepRow(g, x, y, "Dégâts / coup", value, new String[] {"−5", "−1", "+1", "+5"}, EditMenu.BUTTON_DAMAGE,
                reaction == MerchantDanger.DEFEND, mx, my);
    }

    private void drawList(GuiGraphics g, int mx, int my) {
        int x0 = leftPos;
        int y0 = topPos;
        List<StationRecipe> recipes = menu.config().recipes;
        g.drawString(font, Ui.modernBold("Articles en vente · " + recipes.size()), x0 + 12, y0 + 51, Ui.TEXT, false);
        Component add = Ui.modernBold("+ Nouveau");
        int aw = font.width(add) + 12;
        int ax = x0 + SIDE_W - 8 - aw;
        int ay = y0 + 47;
        boolean overAdd = over(mx, my, ax, ay, aw, 14);
        Ui.smoothRound(g, ax, ay, aw, 14, 5, overAdd ? 0xFF46D36A : GREEN);
        g.drawString(font, add, ax + 6, ay + 3, 0xFFFFFFFF, false);
        hit(ax, ay, aw, 14, () -> {
            // Nouvel article : il est créé au premier item choisi.
            applyPrice();
            press(EditMenu.BUTTON_SELECT + menu.config().recipes.size());
            openPicker(true);
        });

        int lx = x0 + LIST_X;
        int ly = y0 + LIST_Y;
        boolean adding = menu.page() >= recipes.size();
        int total = (recipes.size() + (adding ? 1 : 0)) * (ROW_H + 3);
        listScroll = Math.clamp(listScroll, 0, Math.max(0, total - LIST_H));
        if (recipes.isEmpty() && !adding) {
            List<FormattedCharSequence> lines = font.split(Ui.modern("Aucun article. Clique sur « + Nouveau »."), LIST_W - 4);
            for (int k = 0; k < lines.size(); k++) g.drawString(font, lines.get(k), lx + 4, ly + 4 + k * 9, SOFT, false);
            return;
        }
        g.enableScissor(lx, ly, lx + LIST_W, ly + LIST_H);
        for (int i = 0; i < recipes.size(); i++) {
            int ry = ly + i * (ROW_H + 3) - Math.round(listScroll);
            if (ry + ROW_H < ly || ry > ly + LIST_H) continue;
            StationRecipe recipe = recipes.get(i);
            boolean selected = i == menu.page();
            boolean hovered = over(mx, my, lx, Math.max(ry, ly), LIST_W, ROW_H) && my < ly + LIST_H;
            if (selected) Ui.smoothRound(g, lx, ry, LIST_W, ROW_H, 7, 0x40FFFFFF);
            Ui.smoothRound(g, lx + (selected ? 1 : 0), ry + (selected ? 1 : 0), LIST_W - (selected ? 2 : 0),
                    ROW_H - (selected ? 2 : 0), 6, selected ? 0xFF2A2D33 : hovered ? 0x1CFFFFFF : 0x0CFFFFFF);
            String name;
            if (recipe.outputs.isEmpty()) {
                Ui.dashed(g, lx + 5, ry + 5, 16, 16, 0x50FFFFFF);
                name = "Nouvel article";
            } else {
                ItemStack first = recipe.outputs.get(0);
                g.renderItem(first, lx + 5, ry + 5);
                name = first.getHoverName().getString() + (first.getCount() > 1 ? " ×" + first.getCount() : "")
                        + (recipe.outputs.size() > 1 ? " …" : "");
            }
            g.drawString(font, fit(name, LIST_W - 32), lx + 26, ry + 4, Ui.TEXT, false);
            String sub = recipe.inputs.isEmpty() ? "Pas de troc : non proposé"
                    : "Troc : " + recipe.inputs.size() + (recipe.inputs.size() > 1 ? " items" : " item");
            g.drawString(font, fit(sub, LIST_W - 32), lx + 26, ry + 14, SOFT, false);
            int index = i;
            int top = Math.max(ry, ly);
            int bottom = Math.min(ry + ROW_H, ly + LIST_H);
            if (bottom > top) hit(lx, top, LIST_W, bottom - top, () -> {
                applyPrice();
                press(EditMenu.BUTTON_SELECT + index);
                clickSound();
            });
        }
        if (adding) {
            int ry = ly + recipes.size() * (ROW_H + 3) - Math.round(listScroll);
            Ui.smoothRound(g, lx, ry, LIST_W, ROW_H, 7, 0x40FFFFFF);
            Ui.smoothRound(g, lx + 1, ry + 1, LIST_W - 2, ROW_H - 2, 6, 0xFF2A2D33);
            Ui.dashed(g, lx + 5, ry + 5, 16, 16, 0x50FFFFFF);
            g.drawString(font, Ui.modern("Nouvel article"), lx + 26, ry + 4, Ui.TEXT, false);
            g.drawString(font, Ui.modern("Ajoute un item"), lx + 26, ry + 14, SOFT, false);
        }
        g.disableScissor();
        if (total > LIST_H) {
            int barH = Math.max(12, LIST_H * LIST_H / total);
            int barY = ly + Math.round((LIST_H - barH) * listScroll / (total - LIST_H));
            Ui.smoothRound(g, lx + LIST_W + 2, barY, 2, barH, 1, 0x70FFFFFF);
        }
    }

    private void drawEditor(GuiGraphics g, int mx, int my) {
        int x = leftPos + EX;
        int top = topPos + EY;
        editorScroll = Math.clamp(editorScroll, 0, Math.max(0, editorContentH - EH));
        int start = top - Math.round(editorScroll);
        int y = start;
        StationRecipe recipe = menu.shownRecipe();
        int count = menu.config().recipes.size();
        g.enableScissor(x - 2, top, x + EW + 2, top + EH);

        // Position et suppression.
        String pos = menu.page() < count ? "Article " + (menu.page() + 1) + " sur " + count : "Nouvel article";
        if (recipe != null && !menu.config().base.isEmpty()) pos += " · stock " + recipe.stock;
        g.drawString(font, Ui.modern(pos), x, y + 2, SOFT, false);
        if (recipe != null) {
            Component delete = Ui.modern("Supprimer l'article");
            int dw = font.width(delete);
            boolean overDelete = over(mx, my, x + EW - dw - 2, y, dw + 4, 12);
            g.drawString(font, delete, x + EW - dw, y + 2, overDelete ? 0xFFFF9090 : RED, false);
            editorHit(x + EW - dw - 2, y, dw + 4, 12, top, () -> {
                press(EditMenu.BUTTON_DELETE);
                clickSound();
            });
        }
        y += 16;

        // Le joueur reçoit.
        g.drawString(font, Ui.modernBold("Le joueur reçoit"), x, y, Ui.TEXT, false);
        y += 12;
        y = drawItems(g, recipe != null ? recipe.outputs : List.of(), true, x, y, top, mx, my);
        y = drawAddButton(g, "+ Ajouter un item", true, x, y, top, mx, my) + 12;

        // Ce que le joueur donne en échange (monde post-apo : plus d'argent, tout se troque).
        Component extra = Ui.modernBold("Le joueur donne en échange");
        g.drawString(font, extra, x, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern("(troc)"), x + font.width(extra) + 4, y, SOFT, false);
        y += 12;
        y = drawItems(g, recipe != null ? recipe.inputs : List.of(), false, x, y, top, mx, my);
        y = drawAddButton(g, "+ Ajouter un item demandé", false, x, y, top, mx, my) + 4;

        g.disableScissor();
        editorContentH = y - start;
        if (editorContentH > EH) {
            int barH = Math.max(12, EH * EH / editorContentH);
            int barY = top + Math.round((EH - barH) * editorScroll / (editorContentH - EH));
            Ui.smoothRound(g, x + EW + 4, barY, 2, barH, 1, 0x70FFFFFF);
        }
    }

    /** Zone cliquable dans l'éditeur, limitée à sa partie visible. */
    private void editorHit(int x, int y, int w, int h, int top, Runnable action) {
        int y1 = Math.max(y, top);
        int y2 = Math.min(y + h, top + EH);
        if (y2 > y1) hit(x, y1, w, y2 - y1, action);
    }

    private int drawItems(GuiGraphics g, List<ItemStack> stacks, boolean output, int x, int y, int top, int mx, int my) {
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            Ui.smoothRound(g, x, y, EW, LINE_H, 6, 0x12FFFFFF);
            g.renderItem(stack, x + 3, y + 2);
            int removeX = x + EW - 13;
            int plusX = removeX - 15;
            int qtyX = plusX - 18;
            int minusX = qtyX - 12;
            g.drawString(font, fit(stack.getHoverName().getString(), minusX - x - 28), x + 23, y + 6, Ui.TEXT, false);
            int index = i;
            roundButton(g, minusX, y + 4, "−", mx, my);
            editorHit(minusX, y + 4, 12, 12, top, () -> step(output, index, -1));
            Component qty = Ui.modernBold(Integer.toString(stack.getCount()));
            g.drawString(font, qty, qtyX + (18 - font.width(qty)) / 2, y + 6, Ui.TEXT, false);
            roundButton(g, plusX, y + 4, "+", mx, my);
            editorHit(plusX, y + 4, 12, 12, top, () -> step(output, index, 1));
            boolean overRemove = over(mx, my, removeX, y + 4, 11, 12);
            g.drawString(font, Ui.modernBig("×"), removeX + 2, y + 5, overRemove ? RED : SOFT, false);
            editorHit(removeX, y + 4, 11, 12, top, () -> {
                itemAction(output, EditMenu.OP_REMOVE, index);
                clickSound();
            });
            y += LINE_H + 3;
        }
        return y;
    }

    private void step(boolean output, int index, int delta) {
        int times = Screen.hasShiftDown() ? 10 : 1;
        for (int k = 0; k < times; k++) itemAction(output, delta > 0 ? EditMenu.OP_PLUS : EditMenu.OP_MINUS, index);
        clickSound();
    }

    private int drawAddButton(GuiGraphics g, String label, boolean output, int x, int y, int top, int mx, int my) {
        boolean hovered = over(mx, my, x, y, EW, 16);
        if (hovered) Ui.smoothRound(g, x, y, EW, 16, 6, 0x12FFFFFF);
        Ui.dashed(g, x, y, EW, 16, hovered ? 0x70FFFFFF : 0x40FFFFFF);
        g.drawString(font, Ui.modern(label), x + 8, y + 4, hovered ? Ui.TEXT : SOFT, false);
        editorHit(x, y, EW, 16, top, () -> openPicker(output));
        return y + 16;
    }

    private void roundButton(GuiGraphics g, int x, int y, String text, int mx, int my) {
        boolean hovered = over(mx, my, x, y, 12, 12);
        Ui.smoothRound(g, x, y, 12, 12, 6, hovered ? 0x48FFFFFF : 0x22FFFFFF);
        Component c = Ui.modernBold(text);
        g.drawString(font, c, x + (13 - font.width(c)) / 2, y + 2, Ui.TEXT, false);
    }

    private void drawPicker(GuiGraphics g, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        // Voile sur le panneau : un clic dehors ferme la recherche.
        Ui.smoothRound(g, leftPos, topPos, W, H, 9, 0x70000000);
        hit(0, 0, width, height, this::closePicker);

        int px = leftPos + (W - PW) / 2;
        int py = topPos + (H - PH) / 2;
        Ui.smoothRound(g, px - 1, py - 1, PW + 2, PH + 2, 9, 0x30FFFFFF);
        Ui.smoothRound(g, px, py, PW, PH, 8, 0xFA1E2025);
        hit(px, py, PW, PH, () -> {
            dropdownOpen = false;
            searchField.focused = false;
        });
        String pickTitle = outfitSlot == MerchantNpc.WEAPON_SLOT ? "Choisir son arme"
                : outfitSlot >= 0 ? "Habiller : " + OUTFIT_NAMES[outfitSlot].toLowerCase(Locale.ROOT)
                : picking ? "Choisir l'item vendu" : "Choisir un item demandé";
        g.drawString(font, Ui.modernBig(pickTitle),
                px + 12, py + 10, Ui.TEXT, false);
        // Fermer.
        int cx = px + PW - 24;
        boolean overClose = over(mx, my, cx, py + 8, 14, 14);
        Ui.smoothRound(g, cx, py + 8, 14, 14, 7, overClose ? 0x48FFFFFF : 0x22FFFFFF);
        g.drawString(font, Ui.modernBig("×"), cx + 4, py + 10, Ui.TEXT, false);
        hit(cx, py + 8, 14, 14, this::closePicker);

        // Recherche.
        int sx = px + 12;
        int sy = py + 28;
        Ui.smoothRound(g, sx, sy, 172, 18, 6, searchField.focused ? 0x50FFFFFF : 0x22FFFFFF);
        Ui.smoothRound(g, sx + 1, sy + 1, 170, 16, 5, 0xFF26282E);
        Ui.icon(g, Ui.ICON_SEARCH, sx + 5, sy + 4, 10);
        searchField.render(g, font, sx + 19, sy + 5, 148, Ui.TEXT, false);
        hit(sx, sy, 172, 18, () -> {
            dropdownOpen = false;
            focus(searchField);
        });

        // Catégorie (menu déroulant), pas pour les tenues.
        int dx = px + 190;
        int dw = PW - 202;
        if (outfitSlot < 0) {
            boolean overDrop = over(mx, my, dx, sy, dw, 18);
            Ui.smoothRound(g, dx, sy, dw, 18, 6, overDrop || dropdownOpen ? 0x30FFFFFF : 0x1CFFFFFF);
            g.drawString(font, fit(categories.get(category).name(), dw - 18), dx + 6, sy + 5, Ui.TEXT, false);
            g.drawString(font, Ui.modern("▾"), dx + dw - 10, sy + 5, SOFT, false);
            hit(dx, sy, dw, 18, () -> {
                dropdownOpen = !dropdownOpen;
                dropdownScroll = 0;
                clickSound();
            });
        }

        // Grille d'items.
        int gx = px + 12;
        int gy = py + 52;
        int gh = PH - 52 - 8;
        int rows = (results.size() + COLS - 1) / COLS;
        int total = rows * CELL_H;
        gridScroll = Math.clamp(gridScroll, 0, Math.max(0, total - gh));
        ItemStack hovered = null;
        g.enableScissor(gx, gy, gx + COLS * CELL_W, gy + gh);
        int firstRow = (int) (gridScroll / CELL_H);
        for (int i = firstRow * COLS; i < results.size(); i++) {
            int cxi = gx + (i % COLS) * CELL_W;
            int cyi = gy + (i / COLS) * CELL_H - Math.round(gridScroll);
            if (cyi > gy + gh) break;
            Item item = results.get(i);
            ItemStack stack = new ItemStack(item);
            boolean overCell = !dropdownOpen && over(mx, my, cxi, Math.max(cyi, gy), CELL_W - 1, CELL_H - 1) && my < gy + gh;
            if (overCell) {
                Ui.smoothRound(g, cxi, cyi, CELL_W - 1, CELL_H - 1, 6, 0x24FFFFFF);
                hovered = stack;
            }
            g.renderItem(stack, cxi + (CELL_W - 17) / 2, cyi + 3);
            Component name = fit(stack.getHoverName().getString(), CELL_W - 3);
            g.drawString(font, name, cxi + (CELL_W - 1 - font.width(name)) / 2, cyi + 21, SOFT, false);
            int top = Math.max(cyi, gy);
            int bottom = Math.min(cyi + CELL_H - 1, gy + gh);
            boolean output = picking;
            int dressing = outfitSlot;
            if (bottom > top) hit(cxi, top, CELL_W - 1, bottom - top, () -> {
                ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
                if (dressing >= 0) PacketDistributor.sendToServer(new StationNetwork.AdminOutfitPayload(dressing, key));
                else PacketDistributor.sendToServer(new StationNetwork.AdminItemPayload(output, key));
                clickSound();
                closePicker();
            });
        }
        g.disableScissor();
        if (results.isEmpty()) {
            g.drawString(font, Ui.modern(outfitSlot >= 0 && searchField.value().isBlank()
                    ? "Aucun vêtement pour cet emplacement." : "Aucun item ne correspond."), gx + 2, gy + 6, SOFT, false);
        }
        if (total > gh) {
            int barH = Math.max(12, gh * gh / total);
            int barY = gy + Math.round((gh - barH) * gridScroll / (total - gh));
            Ui.smoothRound(g, gx + COLS * CELL_W + 2, barY, 2, barH, 1, 0x70FFFFFF);
        }

        if (dropdownOpen) drawDropdown(g, dx + dw - 120, sy + 20, mx, my);
        g.pose().popPose();
        if (hovered != null && !dropdownOpen) pickerTooltip = hovered;
    }

    private ItemStack pickerTooltip;

    private void drawDropdown(GuiGraphics g, int x, int y, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        int rowH = 12;
        int visible = Math.min(categories.size(), 11);
        int h = visible * rowH + 4;
        int w = 120;
        dropdownScroll = Math.clamp(dropdownScroll, 0, Math.max(0, categories.size() * rowH - visible * rowH));
        Ui.smoothRound(g, x - 1, y - 1, w + 2, h + 2, 7, 0x40FFFFFF);
        Ui.smoothRound(g, x, y, w, h, 6, 0xFC2A2D33);
        hit(x, y, w, h, () -> {});
        g.enableScissor(x, y + 2, x + w, y + h - 2);
        for (int i = 0; i < categories.size(); i++) {
            int ry = y + 2 + i * rowH - Math.round(dropdownScroll);
            if (ry + rowH < y || ry > y + h) continue;
            boolean selected = i == category;
            boolean hoveredRow = over(mx, my, x + 2, ry, w - 4, rowH) && my >= y + 2 && my < y + h - 2;
            if (selected || hoveredRow) Ui.smoothRound(g, x + 2, ry, w - 4, rowH, 4, selected ? 0x3AFFFFFF : 0x1CFFFFFF);
            g.drawString(font, fit(categories.get(i).name(), w - 12), x + 6, ry + 2, selected ? Ui.TEXT : SOFT, false);
            int index = i;
            int top = Math.max(ry, y + 2);
            int bottom = Math.min(ry + rowH, y + h - 2);
            if (bottom > top) hit(x + 2, top, w - 4, bottom - top, () -> {
                category = index;
                dropdownOpen = false;
                refreshResults();
                clickSound();
            });
        }
        g.disableScissor();
        g.pose().popPose();
    }

    /** Coupe un texte trop long avec « … » (police moderne). */
    private Component fit(String text, int width) {
        if (font.width(Ui.modern(text)) <= width) return Ui.modern(text);
        String cut = text;
        while (!cut.isEmpty() && font.width(Ui.modern(cut + "…")) > width) cut = cut.substring(0, cut.length() - 1);
        return Ui.modern(cut.stripTrailing() + "…");
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // Tout est dessiné dans renderBg (police moderne).
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        pickerTooltip = null;
        super.render(g, mouseX, mouseY, partialTick);
        if (editor != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 500);
            editor.render(g, font, mouseX, mouseY, width, height);
            g.pose().popPose();
            return;
        }
        if (pickerTooltip != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.renderTooltip(font, pickerTooltip, mouseX, mouseY);
            g.pose().popPose();
            return;
        }
        if (picking == null && !outfitTab && !lookTab) {
            ItemStack stack = hoveredEditorStack(mouseX, mouseY);
            if (stack != null) g.renderTooltip(font, stack, mouseX, mouseY);
        }
    }

    /** Item sous la souris dans la liste des items de l'article (pour l'infobulle). */
    private ItemStack hoveredEditorStack(int mx, int my) {
        int x = leftPos + EX;
        int top = topPos + EY;
        if (mx < x || mx >= x + 20 || my < top || my >= top + EH) return null;
        StationRecipe recipe = menu.shownRecipe();
        if (recipe == null) return null;
        int y = top - Math.round(editorScroll) + 28;
        for (ItemStack stack : recipe.outputs) {
            if (my >= y && my < y + LINE_H) return stack;
            y += LINE_H + 3;
        }
        y += 16 + 12 + 12 + 20 + 12 + 12;
        for (ItemStack stack : recipe.inputs) {
            if (my >= y && my < y + LINE_H) return stack;
            y += LINE_H + 3;
        }
        return null;
    }

    // --- Clavier et souris ------------------------------------------------------------------

    private void focus(ModernField field) {
        if (field != priceField && priceField.focused) applyPrice();
        if (field != nameField && nameField.focused) sendName();
        nameField.focused = field == nameField;
        priceField.focused = field == priceField;
        searchField.focused = field == searchField;
        skinField.focused = field == skinField;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (editor != null) return editor.mouseClicked(mouseX, mouseY, button);
        if (button == 0) {
            int mx = (int) mouseX;
            int my = (int) mouseY;
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (over(mx, my, h.x(), h.y(), h.w(), h.h())) {
                    boolean wasName = nameField.focused;
                    boolean inFactions = factionListBox != null && factionOpen
                            && over(mx, my, factionListBox[0], factionListBox[1], factionListBox[2], factionListBox[3]);
                    boolean wasOpen = factionOpen;
                    h.action().run();
                    if (wasOpen && factionOpen && !inFactions) factionOpen = false;
                    if (wasName && !nameField.focused) sendName();
                    return true;
                }
            }
            factionOpen = false;
            if (priceField.focused) {
                applyPrice();
                priceField.focused = false;
            }
            if (nameField.focused) {
                sendName();
                nameField.focused = false;
            }
            skinField.focused = false;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (editor != null) return editor.mouseDragged(mouseX, mouseY, button);
        if (draggingSlider) {
            dragSlider(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingSlider = false;
        if (editor != null) {
            editor.mouseReleased();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void removed() {
        if (editor != null) editor.close();
        super.removed();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (editor != null) return true;
        if (scrollY == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int mx = (int) mouseX;
        int my = (int) mouseY;
        if (picking != null) {
            if (dropdownOpen) dropdownScroll -= (float) scrollY * 12F;
            else gridScroll -= (float) scrollY * CELL_H;
            return true;
        }
        if (factionOpen && factionListBox != null
                && over(mx, my, factionListBox[0], factionListBox[1], factionListBox[2], factionListBox[3])) {
            factionScroll -= (float) scrollY * 13F;
            return true;
        }
        if (outfitTab || lookTab) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        if (over(mx, my, leftPos + LIST_X, topPos + LIST_Y, LIST_W + 6, LIST_H)) {
            listScroll -= (float) scrollY * 20F;
            return true;
        }
        if (over(mx, my, leftPos + EX, topPos + EY, EW + 8, EH)) {
            editorScroll -= (float) scrollY * 20F;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (editor != null) return editor.keyPressed(keyCode);
        if (factionOpen && keyCode == 256) { // Échap ferme d'abord la liste des factions
            factionOpen = false;
            return true;
        }
        if (picking != null && keyCode == 256) { // Échap ferme d'abord la recherche
            if (dropdownOpen) dropdownOpen = false;
            else closePicker();
            return true;
        }
        if (nameField.keyPressed(keyCode)) {
            if (!nameField.focused) sendName();
            return true;
        }
        if (priceField.keyPressed(keyCode)) {
            if (!priceField.focused) applyPrice();
            return true;
        }
        if (searchField.keyPressed(keyCode)) return true;
        if (skinField.keyPressed(keyCode)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (editor != null) return true;
        if (nameField.charTyped(codePoint) || priceField.charTyped(codePoint) || searchField.charTyped(codePoint)
                || skinField.charTyped(codePoint)) {
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public void onClose() {
        if (priceField.focused) applyPrice();
        sendName();
        super.onClose();
    }

    private void clickSound() {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }
}

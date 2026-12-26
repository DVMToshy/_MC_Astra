package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import com.google.gson.JsonObject;

import fr.pandoramc.content.ItemEdits;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.inventory.Equipment;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Systèmes › Items : la plateforme dans le jeu. Dossiers à gauche, items au milieu (leur vraie image),
 * fiche de l'item à droite. « Actualiser » envoie la modification au serveur, qui l'applique
 * tout de suite pour tous les joueurs (sans redémarrer). Les nouveaux items et les images
 * se font toujours sur la plateforme.
 */
public class ItemsScreen extends Screen {
    private static final int HEAD = 26;
    private static final int LEFT = 80;
    private static final int EDIT = 170;
    private static final int CARD_W = 46;
    private static final int CARD_H = 46;
    private static final int GREEN = 0xFF2F9E5A;
    private static final int TOAST_MS = 2800;

    private static final Map<String, String> TYPE_NAMES = new LinkedHashMap<>();
    static {
        TYPE_NAMES.put("simple", "Item simple");
        TYPE_NAMES.put("food", "Nourriture");
        TYPE_NAMES.put("drink", "Eau");
        TYPE_NAMES.put("medical", "Médical");
        TYPE_NAMES.put("sword", "Épée");
        TYPE_NAMES.put("pickaxe", "Pioche");
        TYPE_NAMES.put("axe", "Hache");
        TYPE_NAMES.put("shovel", "Pelle");
        TYPE_NAMES.put("hoe", "Houe");
        TYPE_NAMES.put("block", "Bloc");
    }

    private final Screen parent;
    private final long openedAt = Util.getMillis();
    private final Map<String, ItemStack> stacks = new HashMap<>();
    private boolean blocks = false;
    private String folder = "";
    private String selected = "";
    private JsonObject draft = new JsonObject();
    /** Modifications pas encore envoyées, item par item : « Actualiser » les envoie toutes d'un coup. */
    private final Map<String, JsonObject> drafts = new LinkedHashMap<>();
    /** Catégories de loot choisies pour un item (ou un bloc), pas encore envoyées. */
    private final Map<String, Set<String>> pendingLoot = new LinkedHashMap<>();
    /** Heure (ms) où chaque item vient d'être actualisé : petit carré vert pendant quelques secondes. */
    private final Map<String, Long> flashed = new HashMap<>();
    private static final long FLASH_MS = 4000;
    private int folderScroll = 0;
    private int gridScroll = 0;
    private int editScroll = 0;
    private int editContentH = 0;
    private long toastAt = -TOAST_MS;
    private String toastText = "";
    private boolean toastGood = true;

    private final ModernField search = new ModernField(40, "Rechercher", c -> true);
    /** Champs de la fiche : clé du JSON (food.nutrition…) → champ. */
    private final Map<String, ModernField> fields = new LinkedHashMap<>();
    /** Zones cliquables de la fiche, recalculées à chaque image. */
    private final List<Hit> hits = new ArrayList<>();

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    /** Dossier en train d'être renommé (""), son champ, et le dernier clic (double-clic = renommer). */
    private String renaming = "";
    private final ModernField renameField = new ModernField(40, "Nom du dossier", c -> true);
    private String lastFolderClick = "";
    private long lastFolderClickAt = 0;
    /** Glisser-déposer d'un item vers un dossier. */
    private String pressed = "";
    private double pressX, pressY;
    private String dragging = "";
    /** Menu déroulant ouvert ("" = aucun). */
    private String dropId = "";
    private int dropX, dropY, dropW, dropScroll;
    private List<String[]> dropOptions = List.of();
    private String dropValue = "";
    private @Nullable Consumer<String> dropPick;
    /** Liste à choix multiples (valeur = ids séparés par des virgules) : elle reste ouverte après un clic. */
    private boolean dropMulti, dropIsMulti;

    public ItemsScreen(Screen parent) {
        super(Component.literal("Items"));
        this.parent = parent;
        search.onChange = v -> gridScroll = 0;
        List<String> list = visible();
        if (!list.isEmpty()) select(list.get(0));
        ItemEdits.listener = this::onEditsChanged;
    }

    // ---- données ----

    private boolean isBlock(String id) {
        return "block".equals(str(ItemEdits.current(id), "kind", "item"));
    }

    private List<String> ofKind() {
        List<String> out = new ArrayList<>();
        for (String id : ItemEdits.ids()) if (isBlock(id) == blocks && ItemEdits.item(id) != null) out.add(id);
        return out;
    }

    private Map<String, Integer> folders() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<String> all = ofKind();
        counts.put("", all.size());
        for (String tab : ItemEdits.folders().keySet()) {
            int n = 0;
            for (String id : all) if (tab.equals(ItemEdits.tabOf(id))) n++;
            // Les dossiers créés en jeu restent visibles même vides (pour y glisser des items).
            if (n > 0 || ItemEdits.isExtra(tab)) counts.put(tab, n);
        }
        return counts;
    }

    private static String folderName(String key) {
        return key.isEmpty() ? "Tous" : ItemEdits.folders().getOrDefault(key, key);
    }

    /** Range l'item dans un autre dossier, tout de suite pour tout le monde. */
    private void moveTo(String id, String tab) {
        if (tab.isEmpty() || tab.equals(ItemEdits.tabOf(id))) return;
        JsonObject edit = ItemEdits.all().containsKey(id) ? ItemEdits.all().get(id).deepCopy() : new JsonObject();
        if (tab.equals(ItemEdits.baseTab(id))) edit.remove("tab");
        else edit.addProperty("tab", tab);
        PacketDistributor.sendToServer(new ItemEditsNetwork.SavePayload(id, edit.size() == 0 ? "" : edit.toString()));
        toast(str(ItemEdits.current(id), "name", id) + " → " + folderName(tab), true);
    }

    private List<String> visible() {
        String q = search.value().toLowerCase(Locale.ROOT).trim();
        List<String> out = new ArrayList<>();
        for (String id : ofKind()) {
            JsonObject j = ItemEdits.current(id);
            if (!folder.isEmpty() && !folder.equals(str(j, "tab", ""))) continue;
            if (!q.isEmpty() && !str(j, "name", id).toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(id);
        }
        return out;
    }

    private ItemStack stack(String id) {
        return stacks.computeIfAbsent(id, k -> {
            Item item = ItemEdits.item(k);
            return item == null ? ItemStack.EMPTY : new ItemStack(item);
        });
    }

    private String type() {
        return isBlock(selected) ? "block" : str(draft, "type", "simple");
    }

    private boolean isTool() {
        return ItemEdits.TOOL_TYPES.contains(type());
    }

    private boolean dirty() {
        return !drafts.isEmpty() || !pendingLoot.isEmpty();
    }

    private int pendingCount() {
        Set<String> ids = new LinkedHashSet<>(drafts.keySet());
        ids.addAll(pendingLoot.keySet());
        return ids.size();
    }

    private String actualiserLabel() {
        int n = pendingCount();
        return n == 0 ? "Actualiser" : "Actualiser (" + n + ")";
    }

    private void markDirty() {
        if (!selected.isEmpty()) drafts.put(selected, draft);
    }

    private void select(String id) {
        selected = id;
        JsonObject pending = drafts.get(id);
        draft = pending != null ? pending : ItemEdits.current(id).deepCopy();
        editScroll = 0;
        buildFields();
    }

    private void buildFields() {
        fields.clear();
        Predicate<Character> any = c -> true;
        Predicate<Character> integer = Character::isDigit;
        Predicate<Character> decimal = c -> Character.isDigit(c) || c == '.' || c == ',';
        field("name", 60, "Nom", any);
        field("description", 300, "Aucune", any);
        field("stack", 2, "64", integer);
        field("food.nutrition", 2, "4", integer);
        field("food.saturation", 4, "0.3", decimal);
        field("food.expiryDays", 5, "3", decimal);
        field("food.thirst", 2, "0", integer);
        field("medical.heal", 4, "2", decimal);
        field("medical.seconds", 4, "1", decimal);
        field("tool.damage", 5, "6", decimal);
        field("tool.durability", 6, "250", integer);
        field("tool.attackSpeed", 4, "1.6", decimal);
        field("places", 1, "2", integer);
    }

    private void field(String key, int max, String hint, Predicate<Character> allowed) {
        ModernField f = new ModernField(max, hint, allowed);
        f.setValue(read(key));
        f.onChange = v -> {
            write(key, v);
            markDirty();
        };
        fields.put(key, f);
    }

    private String read(String key) {
        JsonObject o = draft;
        String k = key;
        int dot = key.indexOf('.');
        if (dot > 0) {
            String group = key.substring(0, dot);
            if (!draft.has(group) || !draft.get(group).isJsonObject()) return "";
            o = draft.getAsJsonObject(group);
            k = key.substring(dot + 1);
        }
        if (!o.has(k) || o.get(k).isJsonNull()) return "";
        String v = o.get(k).getAsString();
        return v.endsWith(".0") ? v.substring(0, v.length() - 2) : v;
    }

    private void write(String key, String value) {
        JsonObject o = draft;
        String k = key;
        int dot = key.indexOf('.');
        if (dot > 0) {
            String group = key.substring(0, dot);
            if (!draft.has(group) || !draft.get(group).isJsonObject()) draft.add(group, new JsonObject());
            o = draft.getAsJsonObject(group);
            k = key.substring(dot + 1);
        }
        if (key.equals("name") || key.equals("description")) {
            o.addProperty(k, value);
            return;
        }
        try {
            double d = Double.parseDouble(value.replace(',', '.'));
            if (d == Math.rint(d) && !value.contains(".") && !value.contains(",")) o.addProperty(k, (long) d);
            else o.addProperty(k, d);
        } catch (NumberFormatException e) {
            o.remove(k);
        }
    }

    private void set(String key, String value) {
        draft.addProperty(key, value);
        markDirty();
    }

    private void set(String key, boolean value) {
        draft.addProperty(key, value);
        markDirty();
    }

    private void onEditsChanged() {
        if (minecraft == null || minecraft.screen != this) return;
        String by = ItemEdits.lastChangedBy;
        boolean byMe = minecraft.player != null && by.equals(minecraft.player.getGameProfile().getName());
        if (ItemEdits.lastChanged.startsWith("dossier:")) {
            String tab = ItemEdits.lastChanged.substring("dossier:".length());
            // Dossier qu'on vient de créer : on l'ouvre et on propose de le nommer.
            if (byMe && pendingNewFolder && ItemEdits.folders().containsKey(tab)) {
                pendingNewFolder = false;
                folder = tab;
                startRename(tab, "");
            }
            if (!ItemEdits.folders().containsKey(folder) && !folder.isEmpty()) folder = "";
            ItemEdits.lastChanged = "";
            return;
        }
        if (ItemEdits.lastChanged.equals(selected) && !ItemEdits.lastChanged.isEmpty() && !drafts.containsKey(selected)) {
            if (!byMe) toast(by + " vient de modifier cet item", true);
            select(selected);
        }
        ItemEdits.lastChanged = "";
    }

    private boolean pendingNewFolder = false;

    private void startRename(String tab, String value) {
        focus(null);
        renaming = tab;
        renameField.setValue(value);
        renameField.focused = true;
        renameField.onEnter = this::finishRename;
    }

    private void finishRename() {
        String name = renameField.value().strip();
        if (!renaming.isEmpty() && !name.isEmpty()) PacketDistributor.sendToServer(new ItemEditsNetwork.FolderPayload(renaming, name));
        renaming = "";
        renameField.focused = false;
    }

    /** Envoie toutes les modifications de la page (tous les items touchés), puis le loot. */
    private void actualiser() {
        if (!dirty()) {
            toast("Rien à actualiser", true);
            return;
        }
        int n = pendingCount();
        long now = Util.getMillis();
        for (Map.Entry<String, JsonObject> e : drafts.entrySet()) {
            JsonObject send = e.getValue().deepCopy();
            for (String k : List.of("id", "kind", "door", "hardness", "light", "sound", "collision", "shape", "boxes",
                    "flammes", "flammesHauteur", "gouttes", "piquants", "siege", "amenager", "surfaces", "shapeMur", "particules", "toxique", "grill", "cuisson", "poser", "retirer", "contenant", "ouvert", "code", "handheld", "keepDisplay")) send.remove(k);
            PacketDistributor.sendToServer(new ItemEditsNetwork.SavePayload(e.getKey(), send.toString()));
            flashed.put(e.getKey(), now);
        }
        if (!pendingLoot.isEmpty()) {
            sendLoot();
            pendingLoot.keySet().forEach(id -> flashed.put(id, now));
        }
        drafts.clear();
        pendingLoot.clear();
        toast(n == 1 ? "1 item actualisé pour tous les joueurs" : n + " items actualisés pour tous les joueurs", true);
    }

    private void retablir() {
        if (selected.isEmpty()) return;
        drafts.remove(selected);
        pendingLoot.remove(selected);
        PacketDistributor.sendToServer(new ItemEditsNetwork.SavePayload(selected, ""));
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 480);
    }

    private int H() {
        return Math.min(height - 16, 300);
    }

    private int x0() {
        return (width - W()) / 2;
    }

    private int y0() {
        return (height - H()) / 2;
    }

    private int bodyTop() {
        return y0() + HEAD + 1;
    }

    private int bodyH() {
        return H() - HEAD - 1;
    }

    private int gridX() {
        return x0() + LEFT;
    }

    private int gridW() {
        return W() - LEFT - EDIT;
    }

    private int cols() {
        return Math.max(1, (gridW() - 8) / (CARD_W + 4));
    }

    // ---- dessin ----

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        ItemEdits.listener = () -> {};
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, mouseX, mouseY);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LEFT - 1, bodyTop(), x0 + LEFT, y0 + H - 4, 0x14FFFFFF);
        g.fill(x0 + W - EDIT, bodyTop(), x0 + W - EDIT + 1, y0 + H - 4, 0x14FFFFFF);
        renderFolders(g, mouseX, mouseY);
        String hovered = renderGrid(g, mouseX, mouseY);
        renderEditor(g, mouseX, mouseY);
        renderToast(g);
        renderDropdown(g, mouseX, mouseY);
        if (!dropId.isEmpty()) return;
        if (!dragging.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(mouseX - 12, mouseY - 12, 300);
            g.pose().scale(1.5F, 1.5F, 1F);
            g.renderItem(stack(dragging), 0, 0);
            g.pose().popPose();
        } else if (hovered != null) {
            g.renderTooltip(font, stack(hovered), mouseX, mouseY);
        }
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0(), W = W();
        boolean back = SystemsScreen.in(mx, my, x0 + 7, y0 + 5, 16, 16);
        Ui.smoothRound(g, x0 + 7, y0 + 5, 16, 16, 4, back ? 0x33FFFFFF : 0x18FFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 10, y0 + 8, 10);
        g.drawString(font, Ui.modern("Systèmes"), x0 + 29, y0 + 4, 0xFF9DA1A8, false);
        g.drawString(font, Ui.modernBig("Items"), x0 + 29, y0 + 13, Ui.TEXT, false);
        // Items / Blocs
        int tx = x0 + 62;
        Ui.smoothRound(g, tx, y0 + 6, 64, 14, 5, 0x14FFFFFF);
        Ui.smoothRound(g, tx + (blocks ? 32 : 1) + 1, y0 + 7, 30, 12, 4, 0x30FFFFFF);
        g.drawCenteredString(font, Ui.modernBold("Items"), tx + 17, y0 + 9, blocks ? 0xFF9DA1A8 : Ui.TEXT);
        g.drawCenteredString(font, Ui.modernBold("Blocs"), tx + 48, y0 + 9, blocks ? Ui.TEXT : 0xFF9DA1A8);
        // Actualiser
        Component label = Ui.modernBold(actualiserLabel());
        int bw = font.width(label) + 16;
        int bx = x0 + W - bw - 8;
        boolean hover = SystemsScreen.in(mx, my, bx, y0 + 5, bw, 16);
        Ui.smoothRound(g, bx, y0 + 5, bw, 16, 5, hover ? 0xFF38B26A : GREEN);
        g.drawString(font, label, bx + 8, y0 + 9, 0xFFFFFFFF, false);
        // Recherche
        int sw = 96, sx = bx - sw - 6;
        Ui.smoothRound(g, sx, y0 + 5, sw, 16, 5, search.focused ? 0x26FFFFFF : 0x16FFFFFF);
        Ui.icon(g, Ui.ICON_SEARCH, sx + 4, y0 + 8, 10);
        search.render(g, font, sx + 17, y0 + 9, sw - 21, Ui.TEXT, false);
    }

    private void renderFolders(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, top = bodyTop() + 4, w = LEFT - 12;
        g.enableScissor(x0(), bodyTop(), x0() + LEFT - 1, y0() + H() - 4);
        g.drawString(font, Ui.modernBold("DOSSIERS"), x + 4, top + 2 - folderScroll, 0xFF7A7E86, false);
        int y = top + 13 - folderScroll;
        for (Map.Entry<String, Integer> e : folders().entrySet()) {
            boolean sel = e.getKey().equals(folder);
            boolean hover = SystemsScreen.in(mx, my, x, y, w, 14);
            boolean drop = !dragging.isEmpty() && hover && !e.getKey().isEmpty();
            if (drop) Ui.smoothRound(g, x, y, w, 14, 4, 0x5034C759);
            else if (sel || hover) Ui.smoothRound(g, x, y, w, 14, 4, sel ? 0x26FFFFFF : 0x12FFFFFF);
            if (e.getKey().equals(renaming)) {
                Ui.smoothRound(g, x, y, w, 14, 4, 0x30FFFFFF);
                renameField.render(g, font, x + 5, y + 4, w - 10, Ui.TEXT, false);
                y += 15;
                continue;
            }
            String count = String.valueOf(e.getValue());
            int cw = font.width(Ui.modern(count));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, folderName(e.getKey()), w - cw - 12)), x + 5, y + 4, Ui.TEXT, false);
            g.drawString(font, Ui.modern(count), x + w - cw - 4, y + 4, 0xFFA0A4AA, false);
            y += 15;
        }
        boolean addHover = SystemsScreen.in(mx, my, x, y + 2, w, 14);
        Ui.dashed(g, x, y + 2, w, 14, addHover ? 0x70FFFFFF : 0x35FFFFFF);
        g.drawCenteredString(font, Ui.modern("+ Dossier"), x + w / 2, y + 6, addHover ? Ui.TEXT : 0xFF9DA1A8);
        g.drawString(font, Ui.modern("Double-clic : renommer"), x + 1, y + 22, 0xFF6E727A, false);
        g.drawString(font, Ui.modern("Glisse un item dessus"), x + 1, y + 31, 0xFF6E727A, false);
        g.drawString(font, Ui.modern("Clic droit : supprimer"), x + 1, y + 40, 0xFF6E727A, false);
        g.disableScissor();
    }

    /** Dessine la grille ; renvoie l'item survolé (pour son infobulle), ou null. */
    private String renderGrid(GuiGraphics g, int mx, int my) {
        int gx = gridX() + 6, top = bodyTop() + 6, cols = cols();
        String hovered = null;
        List<String> list = visible();
        g.enableScissor(gridX(), bodyTop(), gridX() + gridW(), y0() + H() - 4);
        for (int i = 0; i < list.size(); i++) {
            String id = list.get(i);
            int cx = gx + (i % cols) * (CARD_W + 4);
            int cy = top + (i / cols) * (CARD_H + 4) - gridScroll;
            if (cy > y0() + H() || cy + CARD_H < bodyTop()) continue;
            boolean sel = id.equals(selected);
            boolean hover = SystemsScreen.in(mx, my, cx, cy, CARD_W, CARD_H) && my >= bodyTop() && my < y0() + H() - 4;
            Ui.smoothRound(g, cx, cy, CARD_W, CARD_H, 6, sel ? 0x30FFFFFF : hover ? 0x22FFFFFF : 0x12FFFFFF);
            if (sel) Ui.outline(g, cx + 1, cy + 1, CARD_W - 2, CARD_H - 2, 0x40FFFFFF);
            g.pose().pushPose();
            g.pose().translate(cx + CARD_W / 2F - 12, cy + 5, 0);
            g.pose().scale(1.5F, 1.5F, 1F);
            g.renderItem(stack(id), 0, 0);
            g.pose().popPose();
            String name = str(ItemEdits.current(id), "name", id);
            Component c = Ui.modern(SystemsScreen.fit(font, name, CARD_W - 4));
            g.drawCenteredString(font, c, cx + CARD_W / 2, cy + CARD_H - 13, Ui.TEXT);
            // Point blanc : modifié, pas encore actualisé. Carré vert : actualisé il y a quelques secondes.
            if (drafts.containsKey(id) || pendingLoot.containsKey(id)) {
                Ui.smoothRound(g, cx + CARD_W - 7, cy + 3, 4, 4, 2, 0xFFE6E8EB);
            } else {
                Long at = flashed.get(id);
                if (at != null && Util.getMillis() - at < FLASH_MS) g.fill(cx + CARD_W - 6, cy + 4, cx + CARD_W - 3, cy + 7, 0xFF5FD38A);
            }
            if (hover) hovered = id;
        }
        // Rappel : les nouveaux items et les images se font sur la plateforme.
        int n = list.size();
        int cx = gx + (n % cols) * (CARD_W + 4);
        int cy = top + (n / cols) * (CARD_H + 4) - gridScroll;
        Ui.dashed(g, cx, cy, CARD_W, CARD_H, 0x30FFFFFF);
        g.drawCenteredString(font, Ui.modern("Nouveaux"), cx + CARD_W / 2, cy + 14, 0xFF8A8E95);
        g.drawCenteredString(font, Ui.modern("items :"), cx + CARD_W / 2, cy + 22, 0xFF8A8E95);
        g.drawCenteredString(font, Ui.modern("plateforme"), cx + CARD_W / 2, cy + 30, 0xFF8A8E95);
        g.disableScissor();
        return hovered;
    }

    private void renderEditor(GuiGraphics g, int mx, int my) {
        hits.clear();
        if (selected.isEmpty()) return;
        int ex = x0() + W() - EDIT + 8, ew = EDIT - 16;
        int top = bodyTop() + 6;
        int bottom = y0() + H() - 4;
        g.enableScissor(ex - 8, bodyTop(), x0() + W(), bottom);
        int y = top - editScroll;

        // Aperçu : vraie image + infobulle telle qu'elle sera en jeu.
        Ui.smoothRound(g, ex, y, 40, 40, 7, 0x14FFFFFF);
        g.pose().pushPose();
        g.pose().translate(ex + 4, y + 4, 0);
        g.pose().scale(2F, 2F, 1F);
        g.renderItem(stack(selected), 0, 0);
        g.pose().popPose();
        List<Component> tip = tooltip();
        int tw = ew - 46, th = 6 + tip.size() * 9;
        int tx = ex + 46;
        g.fill(tx, y, tx + tw, y + th, 0xF0100010);
        Ui.outline(g, tx, y, tw, th, 0xFF2A0F5A);
        for (int i = 0; i < tip.size(); i++) {
            g.drawString(font, tip.get(i), tx + 4, y + 4 + i * 9, 0xFFFFFFFF, false);
        }
        y += Math.max(40, th) + 6;

        // Nom + pile
        boolean tool = isTool();
        int half = (ew - 6) / 2;
        y = input(g, "Nom", "name", ex, y, tool ? ew : half, mx, my, false);
        if (!tool) input(g, "Taille de pile", "stack", ex + half + 6, y - 27, half, mx, my, false);
        y = input(g, "Description", "description", ex, y, ew, mx, my, false);

        // Type
        if (!isBlock(selected)) {
            List<String[]> types = new ArrayList<>();
            for (String t : tool ? List.of(type()) : ItemEdits.FREE_TYPES) types.add(new String[]{t, TYPE_NAMES.getOrDefault(t, t)});
            dropdown(g, "type", tool ? "Type (fixe pour une arme ou un outil)" : "Type", type(), types, ex, y, ew, mx, my,
                    tool ? null : t -> set("type", t));
            y += 27;
        }

        // Eau : ce que la boisson rend sur la barre de soif.
        if (type().equals("drink")) {
            int third = (ew - 8) / 3;
            int row = y;
            input(g, "Eau (sur 20)", "food.thirst", ex, row, third, mx, my, false);
            input(g, "Faim", "food.nutrition", ex + third + 4, row, third, mx, my, false);
            y = input(g, "Péremption (j)", "food.expiryDays", ex + 2 * (third + 4), row, third, mx, my, false);
        }
        // Médical : clic droit pour se soigner.
        if (type().equals("medical")) {
            int row = y;
            input(g, "Soin (cœurs)", "medical.heal", ex, row, half, mx, my, false);
            y = input(g, "Délai (secondes)", "medical.seconds", ex + half + 6, row, half, mx, my, false);
        }
        // Nourriture
        if (type().equals("food")) {
            int third = (ew - 8) / 3;
            int row = y;
            input(g, "Faim", "food.nutrition", ex, row, third, mx, my, false);
            input(g, "Saturation", "food.saturation", ex + third + 4, row, third, mx, my, false);
            y = input(g, "Péremption (j)", "food.expiryDays", ex + 2 * (third + 4), row, third, mx, my, false);
            y = input(g, "Soif (sur 20)", "food.thirst", ex, y, third, mx, my, false);
        }
        // Arme / outil
        if (tool) {
            int third = (ew - 8) / 3;
            int row = y;
            input(g, "Dégâts", "tool.damage", ex, row, third, mx, my, false);
            input(g, "Solidité", "tool.durability", ex + third + 4, row, third, mx, my, false);
            y = input(g, "Vitesse", "tool.attackSpeed", ex + 2 * (third + 4), row, third, mx, my, false);
        }

        // Case d'équipement + loot
        if (!isBlock(selected)) {
            List<String[]> slots = new ArrayList<>();
            slots.add(new String[]{"", "Aucune"});
            for (Equipment.Kind k : Equipment.Kind.values()) slots.add(new String[]{k.id, k.label});
            dropdown(g, "equipement", "Case d'équipement", str(draft, "equipement", ""), slots, ex, y, half, mx, my,
                    v -> set("equipement", v));
        }
        List<String[]> loots = new ArrayList<>();
        loots.add(new String[]{"", "Aucune"});
        // Catégories créées dans Systèmes › Loot : choisir ici ajoute l'item (ou le bloc fouillable) à la catégorie.
        for (fr.pandoramc.loot.Loot.Category c : fr.pandoramc.loot.Loot.categories()) {
            // Les coffres énigmes ont déjà ce loot : les autres blocs n'y vont pas.
            if (!isBlock(selected) || !c.id().equals(fr.pandoramc.loot.Loot.ENIGME)) loots.add(new String[]{c.id(), c.name()});
        }
        int lx = isBlock(selected) ? ex : ex + half + 6;
        if (isBlock(selected)) {
            // Un bloc ne se fouille que dans une catégorie.
            Set<String> cur = lootsOf(selected);
            dropdown(g, "loot", "Fouillable (loot)", cur.isEmpty() ? "" : cur.iterator().next(), loots, lx, y, half, mx, my,
                    v -> setLoot(selected, v.isEmpty() ? Set.of() : Set.of(v)));
        } else {
            // Un item peut être dans autant de catégories qu'on veut : la liste reste ouverte, chaque clic coche ou décoche.
            dropMulti = true;
            dropdown(g, "loot", "Catégories de loot", String.join(",", lootsOf(selected)), loots, lx, y, half, mx, my, v -> {
                Set<String> next = new LinkedHashSet<>(lootsOf(selected));
                if (v.isEmpty()) next.clear();
                else if (!next.remove(v)) next.add(v);
                setLoot(selected, next);
            });
            dropMulti = false;
        }
        y += 27;
        List<String[]> tabs = new ArrayList<>();
        ItemEdits.folders().forEach((k, v) -> tabs.add(new String[]{k, v}));
        dropdown(g, "tab", "Dossier", str(draft, "tab", ItemEdits.tabOf(selected)), tabs, ex, y, ew, mx, my, v -> set("tab", v));
        y += 27;
        if ("sac".equals(str(draft, "equipement", "")) && !isBlock(selected)) {
            y = input(g, "Places en plus (1 à 8)", "places", ex, y, half, mx, my, false);
        }

        // Options
        if (!isBlock(selected)) {
            boolean fire = draft.has("fireproof") && draft.get("fireproof").getAsBoolean();
            Component c = Ui.modernBold("Résiste au feu");
            int cw = font.width(c) + 20;
            boolean hover = SystemsScreen.in(mx, my, ex, y, cw, 13);
            Ui.smoothRound(g, ex, y, cw, 13, 6, fire ? 0x36FFFFFF : hover ? 0x1CFFFFFF : 0x0CFFFFFF);
            Ui.smoothRound(g, ex + 4, y + 3, 7, 7, 3, fire ? 0xFF5FD38A : 0x40FFFFFF);
            g.drawString(font, c, ex + 14, y + 3, Ui.TEXT, false);
            hits.add(new Hit(ex, y, cw, 13, () -> set("fireproof", !fire)));
            y += 19;
        }
        if (ItemEdits.isEdited(selected)) {
            Component c = Ui.modernBold("Rétablir comme sur la plateforme");
            int cw = font.width(c) + 12;
            boolean hover = SystemsScreen.in(mx, my, ex, y, cw, 13);
            Ui.smoothRound(g, ex, y, cw, 13, 5, hover ? 0x40FF453A : 0x22FF453A);
            g.drawString(font, c, ex + 6, y + 3, 0xFFFF8A80, false);
            hits.add(new Hit(ex, y, cw, 13, this::retablir));
            y += 19;
        }
        editContentH = y + editScroll - top;
        g.disableScissor();
    }

    private List<Component> tooltip() {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(str(draft, "name", selected)));
        String desc = str(draft, "description", "");
        if (!desc.isBlank()) desc.lines().forEach(l -> lines.add(Component.literal(l).withStyle(s -> s.withColor(0xAAAAAA))));
        if (type().equals("drink") && draft.has("food")) {
            JsonObject f = draft.getAsJsonObject("food");
            if (f.has("thirst") && f.get("thirst").getAsInt() > 0) lines.add(green("+" + f.get("thirst").getAsInt() + " d'eau"));
            if (f.has("nutrition") && f.get("nutrition").getAsInt() > 0) lines.add(green("+" + f.get("nutrition").getAsInt() + " de nourriture"));
        }
        if (type().equals("medical")) {
            String heal = read("medical.heal").isEmpty() ? "2" : read("medical.heal");
            lines.add(green("Soigne " + heal + " cœur" + (heal.equals("1") || heal.startsWith("0") ? "" : "s")));
        }
        if (type().equals("food") && draft.has("food")) {
            JsonObject f = draft.getAsJsonObject("food");
            if (f.has("nutrition")) lines.add(green("+" + f.get("nutrition").getAsInt() + " de nourriture"));
            if (f.has("thirst") && f.get("thirst").getAsInt() > 0) lines.add(green("+" + f.get("thirst").getAsInt() + " de soif"));
            if (f.has("expiryDays") && f.get("expiryDays").getAsDouble() > 0) {
                lines.add(green("Se périme en " + read("food.expiryDays") + " jours"));
            }
        }
        if (isTool() && draft.has("tool")) {
            lines.add(green(read("tool.damage") + " Dégâts d'attaque"));
            lines.add(green(read("tool.attackSpeed") + " Vitesse d'attaque"));
        }
        if ("sac".equals(str(draft, "equipement", "")) && draft.has("places")) lines.add(green("+" + read("places") + " places"));
        if (draft.has("fireproof") && draft.get("fireproof").getAsBoolean()) lines.add(green("Résiste au feu"));
        List<Component> fitted = new ArrayList<>();
        int max = EDIT - 16 - 46 - 8;
        for (Component c : lines) {
            String s = c.getString();
            while (font.width(s) > max && s.length() > 1) s = s.substring(0, s.length() - 1);
            fitted.add(s.equals(c.getString()) ? c : Component.literal(s + "…").withStyle(c.getStyle()));
        }
        return fitted;
    }

    private static Component green(String text) {
        return Component.literal(text).withStyle(s -> s.withColor(0x55FF55));
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, 0xFF9DA1A8, false);
    }

    /** Étiquette + champ ; renvoie le y de la ligne suivante. */
    private int input(GuiGraphics g, String label, String key, int x, int y, int w, int mx, int my, boolean big) {
        label(g, label, x, y);
        ModernField f = fields.get(key);
        boolean hover = SystemsScreen.in(mx, my, x, y + 9, w, 14);
        Ui.smoothRound(g, x, y + 9, w, 14, 4, f.focused ? 0x2EFFFFFF : hover ? 0x1EFFFFFF : 0x12FFFFFF);
        f.render(g, font, x + 4, y + 13, w - 8, Ui.TEXT, big);
        hits.add(new Hit(x, y + 9, w, 14, () -> focus(f)));
        return y + 27;
    }

    /** Bouton qui passe au choix suivant à chaque clic. */
    /** Catégories de loot qui contiennent cet item (ou ce bloc), y compris les choix pas encore actualisés. */
    private Set<String> lootsOf(String id) {
        Set<String> pending = pendingLoot.get(id);
        if (pending != null) return pending;
        String key = "pandoramc:" + id;
        boolean block = isBlock(id);
        Set<String> out = new LinkedHashSet<>();
        for (fr.pandoramc.loot.Loot.Category c : fr.pandoramc.loot.Loot.categories()) {
            if (block ? c.blocks().contains(key) : c.items().stream().anyMatch(e -> e.item().equals(key))) out.add(c.id());
        }
        return out;
    }

    /** Choix des catégories de loot : gardé jusqu'à « Actualiser ». */
    private void setLoot(String id, Set<String> catIds) {
        pendingLoot.put(id, new LinkedHashSet<>(catIds));
    }

    /** Envoie au serveur les catégories de loot avec tous les choix en attente. */
    private void sendLoot() {
        List<fr.pandoramc.loot.Loot.Category> out = new ArrayList<>();
        for (fr.pandoramc.loot.Loot.Category c : fr.pandoramc.loot.Loot.categories()) {
            List<String> blocks = new ArrayList<>(c.blocks());
            List<fr.pandoramc.loot.Loot.Entry> items = new ArrayList<>(c.items());
            for (Map.Entry<String, Set<String>> p : pendingLoot.entrySet()) {
                String key = "pandoramc:" + p.getKey();
                boolean in = p.getValue().contains(c.id());
                if (isBlock(p.getKey())) {
                    blocks.remove(key);
                    if (in) blocks.add(key);
                } else {
                    boolean had = items.stream().anyMatch(e -> e.item().equals(key));
                    if (had && !in) items.removeIf(e -> e.item().equals(key));
                    if (!had && in) items.add(new fr.pandoramc.loot.Loot.Entry(key, 25, 1, 1));
                }
            }
            out.add(new fr.pandoramc.loot.Loot.Category(c.id(), c.name(), c.color(), c.rollsMin(), c.rollsMax(), c.reveal(),
                    c.slotsMin(), c.slots(), c.respawn(), c.nouveauCode(), blocks, items));
        }
        String json = fr.pandoramc.loot.Loot.toJson(out, fr.pandoramc.loot.Loot.fuel()).toString();
        PacketDistributor.sendToServer(new fr.pandoramc.loot.LootNetwork.SavePayload(json));
        // Copie locale tout de suite (le serveur renverra la même chose).
        fr.pandoramc.loot.Loot.load(json);
    }

    private static String nameOfLoot(String catId) {
        for (fr.pandoramc.loot.Loot.Category c : fr.pandoramc.loot.Loot.categories()) if (c.id().equals(catId)) return c.name();
        return catId;
    }

    /** Menu déroulant : un champ qui affiche le choix actuel ; un clic ouvre la liste par-dessus l'écran. */
    private void dropdown(GuiGraphics g, String id, String label, String value, List<String[]> options,
                          int x, int y, int w, int mx, int my, @Nullable Consumer<String> pick) {
        label(g, label, x, y);
        String shown = value;
        if (dropMulti) {
            List<String> names = new ArrayList<>();
            for (String[] o : options) if (!o[0].isEmpty() && isOn(value, o[0], true)) names.add(o[1]);
            shown = String.join(", ", names);
        } else {
            for (String[] o : options) if (o[0].equals(value)) shown = o[1];
        }
        if (shown.isEmpty()) shown = "Aucune";
        boolean multi = dropMulti;
        boolean open = id.equals(dropId);
        boolean hover = pick != null && SystemsScreen.in(mx, my, x, y + 9, w, 14) && dropId.isEmpty();
        Ui.smoothRound(g, x, y + 9, w, 14, 4, open ? 0x30FFFFFF : hover ? 0x1EFFFFFF : 0x12FFFFFF);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, shown, w - 16)), x + 4, y + 13, pick == null ? 0xFF9DA1A8 : Ui.TEXT, false);
        if (pick != null) g.drawString(font, Ui.modernBold(open ? "▴" : "▾"), x + w - 9, y + 12, 0xFF8A8E95, false);
        if (open) {
            // Position mise à jour à chaque image (l'éditeur peut défiler).
            dropX = x;
            dropY = y + 24;
            dropW = w;
            dropOptions = options;
            dropValue = value;
        }
        if (pick != null) hits.add(new Hit(x, y + 9, w, 14, () -> {
            dropId = open ? "" : id;
            dropX = x;
            dropY = y + 24;
            dropW = w;
            dropOptions = options;
            dropValue = value;
            dropPick = pick;
            dropIsMulti = multi;
            dropScroll = 0;
        }));
    }

    private static final int DROP_ROW = 13, DROP_MAX = 9;

    private static boolean isOn(String value, String option, boolean multi) {
        if (!multi) return option.equals(value);
        if (option.isEmpty()) return value.isEmpty();
        return ("," + value + ",").contains("," + option + ",");
    }

    private int dropHeight() {
        return Math.min(dropOptions.size(), DROP_MAX) * DROP_ROW + 4;
    }

    /** Dessine la liste ouverte, au-dessus de tout le reste. */
    private void renderDropdown(GuiGraphics g, int mx, int my) {
        if (dropId.isEmpty()) return;
        int h = dropHeight();
        // Pas assez de place en dessous : la liste s'ouvre au-dessus du champ.
        if (dropY + h > y0() + H() - 4) dropY = dropY - 15 - h - 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        Ui.smoothRound(g, dropX, dropY, dropW, h, 5, 0xF6202328);
        Ui.outline(g, dropX, dropY, dropW, h, 0x30FFFFFF);
        int first = dropScroll;
        for (int i = 0; i < Math.min(DROP_MAX, dropOptions.size() - first); i++) {
            String[] o = dropOptions.get(first + i);
            int ry = dropY + 2 + i * DROP_ROW;
            boolean on = isOn(dropValue, o[0], dropIsMulti);
            boolean hover = SystemsScreen.in(mx, my, dropX + 2, ry, dropW - 4, DROP_ROW);
            if (hover || on) Ui.smoothRound(g, dropX + 2, ry, dropW - 4, DROP_ROW, 3, hover ? 0x26FFFFFF : 0x14FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, o[1], dropW - 18)), dropX + 6, ry + 3, on ? 0xFFFFFFFF : 0xFFC8CBD0, false);
            if (on) g.drawString(font, Ui.modernBold("✓"), dropX + dropW - 11, ry + 2, 0xFF34C759, false);
        }
        if (dropOptions.size() > DROP_MAX) {
            int track = h - 4, bar = Math.max(8, track * DROP_MAX / dropOptions.size());
            int by = dropY + 2 + (track - bar) * dropScroll / (dropOptions.size() - DROP_MAX);
            g.fill(dropX + dropW - 3, by, dropX + dropW - 2, by + bar, 0x60FFFFFF);
        }
        g.pose().popPose();
    }

    /** Clic quand une liste est ouverte : choisit une option, ou ferme la liste. */
    private boolean clickDropdown(double mx, double my) {
        if (dropId.isEmpty()) return false;
        if (SystemsScreen.in(mx, my, dropX, dropY, dropW, dropHeight())) {
            int i = dropScroll + (int) ((my - dropY - 2) / DROP_ROW);
            if (i >= 0 && i < dropOptions.size() && dropPick != null) dropPick.accept(dropOptions.get(i)[0]);
            if (dropIsMulti) {
                click();
                return true;
            }
        }
        dropId = "";
        click();
        return true;
    }

    private void focus(ModernField f) {
        search.focused = false;
        fields.values().forEach(o -> o.focused = false);
        if (f != null) f.focused = true;
    }

    private void toast(String text, boolean good) {
        toastText = text;
        toastGood = good;
        toastAt = Util.getMillis();
    }

    private void renderToast(GuiGraphics g) {
        long age = Util.getMillis() - toastAt;
        if (age >= TOAST_MS) return;
        float a = age < 150 ? age / 150F : age > TOAST_MS - 300 ? (TOAST_MS - age) / 300F : 1F;
        if (a < 0.05F) return;
        Component c = Ui.modernBold(toastText);
        int w = font.width(c) + 20;
        int x = (width - w) / 2, y = y0() + H() + 4;
        if (y + 16 > height) y = y0() + H() - 22;
        Ui.smoothRound(g, x, y, w, 16, 6, Ui.alpha(toastGood ? 0x14301E : 0x301416, 0.95F * a));
        g.drawString(font, c, x + 10, y + 4, Ui.alpha(toastGood ? 0x9FE3BF : 0xFF8A80, Math.max(0.1F, a)), false);
    }

    // ---- souris et clavier ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (clickDropdown(mx, my)) return true;
        if (button == 1) {
            // Clic droit sur un dossier créé en jeu : le supprimer (ses items retournent dans leur dossier).
            int y = bodyTop() + 4 + 13 - folderScroll;
            for (String key : folders().keySet()) {
                if (ItemEdits.isExtra(key) && SystemsScreen.in(mx, my, x0() + 6, y, LEFT - 12, 14)) {
                    PacketDistributor.sendToServer(new ItemEditsNetwork.FolderPayload(key, ""));
                    toast("Dossier « " + folderName(key) + " » supprimé", true);
                    if (folder.equals(key)) folder = "";
                    click();
                    return true;
                }
                y += 15;
            }
        }
        if (button != 0) return super.mouseClicked(mx, my, button);
        int x0 = x0(), y0 = y0(), W = W();
        // En-tête
        if (SystemsScreen.in(mx, my, x0 + 7, y0 + 5, 16, 16)) {
            click();
            onClose();
            return true;
        }
        int tx = x0 + 62;
        if (SystemsScreen.in(mx, my, tx, y0 + 6, 64, 14)) {
            boolean next = mx >= tx + 32;
            if (next != blocks) {
                blocks = next;
                folder = "";
                gridScroll = 0;
                List<String> list = visible();
                if (!list.isEmpty()) select(list.get(0));
                else selected = "";
            }
            click();
            return true;
        }
        Component label = Ui.modernBold(actualiserLabel());
        int bw = font.width(label) + 16, bx = x0 + W - bw - 8;
        if (SystemsScreen.in(mx, my, bx, y0 + 5, bw, 16)) {
            click();
            actualiser();
            return true;
        }
        int sw = 96, sx = bx - sw - 6;
        if (SystemsScreen.in(mx, my, sx, y0 + 5, sw, 16)) {
            focus(null);
            search.focused = true;
            return true;
        }
        // Dossiers
        if (SystemsScreen.in(mx, my, x0, bodyTop(), LEFT, bodyH())) {
            if (!renaming.isEmpty()) finishRename();
            int y = bodyTop() + 4 + 13 - folderScroll;
            for (String key : folders().keySet()) {
                if (SystemsScreen.in(mx, my, x0 + 6, y, LEFT - 12, 14)) {
                    long now = Util.getMillis();
                    boolean twice = key.equals(lastFolderClick) && now - lastFolderClickAt < 350;
                    lastFolderClick = key;
                    lastFolderClickAt = now;
                    folder = key;
                    gridScroll = 0;
                    if (twice && !key.isEmpty()) startRename(key, folderName(key));
                    click();
                    return true;
                }
                y += 15;
            }
            if (SystemsScreen.in(mx, my, x0 + 6, y + 2, LEFT - 12, 14)) {
                pendingNewFolder = true;
                PacketDistributor.sendToServer(new ItemEditsNetwork.FolderPayload("", "Nouveau dossier"));
                click();
            }
            return true;
        }
        // Grille
        if (SystemsScreen.in(mx, my, gridX(), bodyTop(), gridW(), bodyH())) {
            List<String> list = visible();
            int cols = cols();
            for (int i = 0; i < list.size(); i++) {
                int cx = gridX() + 6 + (i % cols) * (CARD_W + 4);
                int cy = bodyTop() + 6 + (i / cols) * (CARD_H + 4) - gridScroll;
                if (SystemsScreen.in(mx, my, cx, cy, CARD_W, CARD_H)) {
                    focus(null);
                    select(list.get(i));
                    pressed = list.get(i);
                    pressX = mx;
                    pressY = my;
                    click();
                    return true;
                }
            }
            focus(null);
            return true;
        }
        // Fiche
        for (Hit h : new ArrayList<>(hits)) {
            if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h()) && my >= bodyTop()) {
                focus(null);
                h.action().run();
                return true;
            }
        }
        focus(null);
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button == 0 && !pressed.isEmpty() && dragging.isEmpty() && Math.abs(mx - pressX) + Math.abs(my - pressY) > 5) {
            dragging = pressed;
        }
        return !dragging.isEmpty() || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        String dragged = dragging;
        pressed = "";
        dragging = "";
        if (!dragged.isEmpty()) {
            int y = bodyTop() + 4 + 13 - folderScroll;
            for (String key : folders().keySet()) {
                if (!key.isEmpty() && SystemsScreen.in(mx, my, x0() + 6, y, LEFT - 12, 14)) {
                    moveTo(dragged, key);
                    click();
                    return true;
                }
                y += 15;
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int step = (int) Math.round(scrollY * 18);
        if (!dropId.isEmpty()) {
            dropScroll = Math.clamp(dropScroll - (int) Math.signum(scrollY), 0, Math.max(0, dropOptions.size() - DROP_MAX));
            return true;
        }
        if (mx < x0() + LEFT) {
            int max = Math.max(0, 13 + folders().size() * 15 + 48 - bodyH());
            folderScroll = Math.clamp(folderScroll - step, 0, max);
        } else if (mx < gridX() + gridW()) {
            int rows = (visible().size() + 1 + cols() - 1) / cols();
            int max = Math.max(0, rows * (CARD_H + 4) + 8 - bodyH());
            gridScroll = Math.clamp(gridScroll - step, 0, max);
        } else {
            int max = Math.max(0, editContentH + 10 - bodyH());
            editScroll = Math.clamp(editScroll - step, 0, max);
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (!dropId.isEmpty() && key == 256) {
            dropId = "";
            return true;
        }
        if (renameField.focused) {
            if (key == 256) {
                renaming = "";
                renameField.focused = false;
                return true;
            }
            return renameField.keyPressed(key);
        }
        if (search.focused) {
            if (key == 256) {
                search.focused = false;
                return true;
            }
            return search.keyPressed(key);
        }
        for (ModernField f : fields.values()) {
            if (!f.focused) continue;
            if (key == 258) { // Tab : champ suivant
                List<ModernField> list = new ArrayList<>(fields.values());
                focus(list.get((list.indexOf(f) + 1) % list.size()));
                return true;
            }
            if (key == 257 || key == 335) {
                focus(null);
                return true;
            }
            return f.keyPressed(key);
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (renameField.charTyped(c)) return true;
        if (search.charTyped(c)) return true;
        for (ModernField f : fields.values()) if (f.charTyped(c)) return true;
        return super.charTyped(c, modifiers);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : fallback;
    }
}

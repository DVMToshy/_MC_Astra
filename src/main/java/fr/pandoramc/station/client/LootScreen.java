package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fr.pandoramc.loot.Loot;
import fr.pandoramc.loot.LootNetwork;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Loot (maquette « Loot ») : catégories de loot créées en jeu. Pour chacune : ses items
 * (chance en %, quantité), les blocs qu'on fouille au clic droit, le temps de fouille, les cases du coffre
 * et la réapparition. Les cases sans loot sont remplies de Poussière. « Actualiser » l'envoie à tout le serveur.
 */
public class LootScreen extends Screen {
    private static final int HEAD = 26;
    private static final int LEFT = 104;
    private static final int TOAST_MS = 2600;
    private static final int[] COLORS = {0xFFD60A, 0xFF8A65, 0xFF6B6B, 0x5FD38A, 0x5AC8FA, 0xC7B3FF, 0xD0D3D8};

    /** Catégorie en cours de modification. */
    private static final class Cat {
        String id, name;
        int color, rollsMin, rollsMax, secs, slots, respawn;
        final List<String> blocks = new ArrayList<>();
        final List<int[]> nums = new ArrayList<>(); // pct, min, max pour chaque item
        final List<String> items = new ArrayList<>();

        Loot.Category freeze() {
            List<Loot.Entry> entries = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) entries.add(new Loot.Entry(items.get(i), nums.get(i)[0], nums.get(i)[1], nums.get(i)[2]));
            return new Loot.Category(id, name, color, rollsMin, rollsMax, secs, slots, respawn, List.copyOf(blocks), entries);
        }
    }

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Cat> cats = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final ModernField nameField = new ModernField(40, "Nom de la catégorie", c -> true);
    private final ModernField search = new ModernField(40, "Rechercher", c -> true);
    private int sel = 0;
    private boolean dirty = false;
    private int scroll = 0, contentH = 0;
    /** Fenêtre de choix : "" (fermée), "items" ou "blocs". */
    private String picker = "";
    private int pickScroll = 0;
    private List<ResourceLocation> pickList = List.of();
    private String pickQuery = null;
    private long toastAt = -TOAST_MS;
    private String toastText = "";

    public LootScreen(Screen parent) {
        super(Component.literal("Loot"));
        this.parent = parent;
        reload();
        Loot.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reload();
        };
        nameField.onChange = v -> {
            Cat c = cat();
            if (c != null) {
                c.name = v;
                dirty = true;
            }
        };
    }

    private void reload() {
        String keep = cat() == null ? "" : cat().id;
        cats.clear();
        for (Loot.Category c : Loot.categories()) {
            Cat d = new Cat();
            d.id = c.id();
            d.name = c.name();
            d.color = c.color();
            d.rollsMin = c.rollsMin();
            d.rollsMax = c.rollsMax();
            d.secs = c.secs();
            d.slots = c.slots();
            d.respawn = c.respawn();
            d.blocks.addAll(c.blocks());
            for (Loot.Entry e : c.items()) {
                d.items.add(e.item());
                d.nums.add(new int[]{e.pct(), e.min(), e.max()});
            }
            cats.add(d);
        }
        sel = 0;
        for (int i = 0; i < cats.size(); i++) if (cats.get(i).id.equals(keep)) sel = i;
        syncName();
    }

    private Cat cat() {
        return sel >= 0 && sel < cats.size() ? cats.get(sel) : null;
    }

    private void syncName() {
        Cat c = cat();
        nameField.setValue(c == null ? "" : c.name);
        nameField.focused = false;
    }

    private void addCat() {
        Cat c = new Cat();
        int n = 1;
        while (true) {
            String id = "c" + n;
            if (cats.stream().noneMatch(x -> x.id.equals(id))) break;
            n++;
        }
        c.id = "c" + n;
        c.name = "Nouvelle catégorie";
        c.color = COLORS[(cats.size()) % COLORS.length];
        c.rollsMin = 1;
        c.rollsMax = 2;
        c.secs = 3;
        c.slots = 9;
        c.respawn = 10;
        cats.add(c);
        sel = cats.size() - 1;
        scroll = 0;
        syncName();
        nameField.focused = true;
        dirty = true;
    }

    private void actualiser() {
        List<Loot.Category> out = new ArrayList<>();
        for (Cat c : cats) out.add(c.freeze());
        PacketDistributor.sendToServer(new LootNetwork.SavePayload(Loot.toJson(out).toString()));
        dirty = false;
        toast("Loot actualisé pour tout le serveur");
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 440);
    }

    private int H() {
        return Math.min(height - 16, 280);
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

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Loot.listener = () -> {};
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        boolean blocked = !picker.isEmpty();
        int hx = blocked ? -1 : mx, hy = blocked ? -1 : my;
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, hx, hy);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LEFT - 1, bodyTop(), x0 + LEFT, y0 + H - 4, 0x14FFFFFF);
        renderCats(g, hx, hy);
        if (cat() == null) renderEmpty(g, hx, hy);
        else renderEditor(g, hx, hy);
        renderToast(g);
        if (blocked) {
            hits.clear();
            renderPicker(g, mx, my);
        }
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0(), W = W();
        boolean back = SystemsScreen.in(mx, my, x0 + 7, y0 + 5, 16, 16);
        Ui.smoothRound(g, x0 + 7, y0 + 5, 16, 16, 4, back ? 0x33FFFFFF : 0x18FFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 10, y0 + 8, 10);
        hits.add(new Hit(x0 + 7, y0 + 5, 16, 16, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 29, y0 + 5, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Loot"), x0 + 29, y0 + 13, Ui.TEXT, false);

        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 16, bx = x0 + W - bw - 8;
        boolean hover = SystemsScreen.in(mx, my, bx, y0 + 5, bw, 16);
        Ui.smoothRound(g, bx, y0 + 5, bw, 16, 5, hover ? 0xFF38B26A : 0xFF2F9E5A);
        g.drawString(font, act, bx + 8, y0 + 9, 0xFFFFFFFF, false);
        hits.add(new Hit(bx, y0 + 5, bw, 16, this::actualiser));

        Component add = Ui.modernBold("+ Catégorie");
        int aw = font.width(add) + 14, ax = bx - aw - 6;
        boolean ah = SystemsScreen.in(mx, my, ax, y0 + 5, aw, 16);
        Ui.smoothRound(g, ax, y0 + 5, aw, 16, 5, ah ? 0x33FFFFFF : 0x1CFFFFFF);
        g.drawString(font, add, ax + 7, y0 + 9, Ui.TEXT, false);
        hits.add(new Hit(ax, y0 + 5, aw, 16, this::addCat));
    }

    private void renderCats(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, y = bodyTop() + 6, w = LEFT - 12;
        g.drawString(font, Ui.modernBold("CATÉGORIES"), x + 4, y, 0xFF7A7E86, false);
        y += 11;
        if (cats.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune pour l'instant"), x + 4, y + 2, 0xFF8E9298, false);
            y += 14;
        }
        for (int i = 0; i < cats.size(); i++) {
            Cat c = cats.get(i);
            boolean on = i == sel, hover = SystemsScreen.in(mx, my, x, y, w, 14);
            if (on || hover) Ui.smoothRound(g, x, y, w, 14, 4, on ? 0x26FFFFFF : 0x12FFFFFF);
            Ui.smoothRound(g, x + 5, y + 5, 4, 4, 1, 0xFF000000 | c.color);
            String count = String.valueOf(c.items.size());
            int cw = font.width(Ui.modern(count));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, c.name, w - cw - 20)), x + 13, y + 4, Ui.TEXT, false);
            g.drawString(font, Ui.modern(count), x + w - cw - 4, y + 4, 0xFFA0A4AA, false);
            int idx = i;
            hits.add(new Hit(x, y, w, 14, () -> {
                sel = idx;
                scroll = 0;
                syncName();
            }));
            y += 15;
        }
        boolean ah = SystemsScreen.in(mx, my, x, y + 2, w, 14);
        Ui.dashed(g, x, y + 2, w, 14, ah ? 0x70FFFFFF : 0x35FFFFFF);
        g.drawCenteredString(font, Ui.modern("+ Catégorie"), x + w / 2, y + 6, ah ? Ui.TEXT : 0xFF9DA1A8);
        hits.add(new Hit(x, y + 2, w, 14, this::addCat));
    }

    private void renderEmpty(GuiGraphics g, int mx, int my) {
        int cx = x0() + LEFT + (W() - LEFT) / 2, cy = bodyTop() + (H() - HEAD) / 2 - 24;
        Ui.smoothRound(g, cx - 14, cy - 14, 28, 28, 8, 0x30FFD60A);
        Ui.icon(g, SystemsScreen.icon("loot"), cx - 8, cy - 8, 16);
        Component t = Ui.modernBig("Aucune catégorie de loot");
        g.drawString(font, t, cx - font.width(t) / 2, cy + 20, Ui.TEXT, false);
        Component s = Ui.modern("Une catégorie regroupe des items et leur chance de tomber.");
        g.drawString(font, s, cx - font.width(s) / 2, cy + 33, 0xFF9DA1A8, false);
        Component b = Ui.modernBold("Créer une catégorie");
        int bw = font.width(b) + 16;
        boolean h = SystemsScreen.in(mx, my, cx - bw / 2, cy + 46, bw, 16);
        Ui.smoothRound(g, cx - bw / 2, cy + 46, bw, 16, 5, h ? 0xFFFFFFFF : 0xFFEDEDED);
        g.drawString(font, b, cx - bw / 2 + 8, cy + 50, 0xFF111111, false);
        hits.add(new Hit(cx - bw / 2, cy + 46, bw, 16, this::addCat));
    }

    private void renderEditor(GuiGraphics g, int mx, int my) {
        Cat c = cat();
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;

        // Nom + couleur
        label(g, "Nom de la catégorie", ex, y);
        int nw = ew - 7 * 12 - 6;
        Ui.smoothRound(g, ex, y + 9, nw, 14, 4, nameField.focused ? 0x2EFFFFFF : 0x12FFFFFF);
        nameField.render(g, font, ex + 4, y + 13, nw - 8, Ui.TEXT, false);
        hits.add(new Hit(ex, y + 9, nw, 14, () -> {
            nameField.focused = true;
            search.focused = false;
        }));
        label(g, "Couleur", ex + nw + 6, y);
        for (int i = 0; i < COLORS.length; i++) {
            int col = COLORS[i], cx = ex + nw + 6 + i * 12;
            if (col == c.color) Ui.smoothRound(g, cx - 1, y + 11, 12, 12, 3, 0x80FFFFFF);
            Ui.smoothRound(g, cx, y + 12, 10, 10, 3, 0xFF000000 | col);
            hits.add(new Hit(cx, y + 12, 10, 10, () -> {
                c.color = col;
                dirty = true;
            }));
        }
        y += 28;

        // Réglages de la fouille
        int q = (ew - 12) / 4;
        stepper(g, "Temps de fouille", c.secs + " s", ex, y, q, hx, hy, d -> c.secs = clamp(c.secs + d, 1, Loot.MAX_SECS));
        stepper(g, "Cases du coffre", String.valueOf(c.slots), ex + q + 4, y, q, hx, hy, d -> {
            c.slots = clamp(c.slots + d, Loot.MIN_SLOTS, Loot.MAX_SLOTS);
            c.rollsMax = Math.min(c.rollsMax, c.slots);
            c.rollsMin = Math.min(c.rollsMin, c.rollsMax);
        });
        stepper(g, "Items par fouille", c.rollsMin == c.rollsMax ? String.valueOf(c.rollsMax) : c.rollsMin + " à " + c.rollsMax,
                ex + 2 * (q + 4), y, q, hx, hy, d -> {
                    // + : monte le maximum ; − : baisse le maximum puis le minimum.
                    if (d > 0) c.rollsMax = clamp(c.rollsMax + 1, 1, c.slots);
                    else if (c.rollsMax > c.rollsMin) c.rollsMax--;
                    else c.rollsMin = c.rollsMax = clamp(c.rollsMax - 1, 0, c.slots);
                });
        stepper(g, "Réapparition", c.respawn == 0 ? "aussitôt" : c.respawn + " min", ex + 3 * (q + 4), y, q, hx, hy,
                d -> c.respawn = clamp(c.respawn + d, 0, 1440));
        y += 27;
        g.drawString(font, Ui.modern("Pendant la fouille : bruit, bras qui fouillent, joueur ralenti. S'il bouge, ça s'annule."),
                ex, y, 0xFF7A7E86, false);
        y += 14;

        // Items
        g.drawString(font, Ui.modernBold("Items de la catégorie · " + c.items.size()), ex, y, Ui.TEXT, false);
        Component hint = Ui.modern("Chance à chaque fouille · quantité");
        g.drawString(font, hint, ex + ew - font.width(hint), y, 0xFF7A7E86, false);
        y += 12;
        for (int i = 0; i < c.items.size(); i++) {
            int[] n = c.nums.get(i);
            Item item = Loot.item(c.items.get(i));
            Ui.smoothRound(g, ex, y, ew, 22, 5, 0x10FFFFFF);
            g.renderItem(new ItemStack(item), ex + 3, y + 3);
            String name = new ItemStack(item).getHoverName().getString();
            int nameW = ew - 196;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name, nameW)), ex + 24, y + 4, Ui.TEXT, false);
            g.drawString(font, Ui.modern(rarity(n[0])), ex + 24, y + 13, 0xFF8E9298, false);
            // Barre de chance
            int bx = ex + ew - 170, bw = 50;
            Ui.smoothRound(g, bx, y + 10, bw, 3, 1, 0x30FFFFFF);
            if (n[0] > 0) Ui.smoothRound(g, bx, y + 10, Math.max(3, bw * n[0] / 100), 3, 1, 0xFF000000 | c.color);
            int idx = i;
            inline(g, n[0] + " %", ex + ew - 116, y + 4, 52, hx, hy, d -> n[0] = clamp(n[0] + d, 0, 100));
            inline(g, n[1] == n[2] ? "×" + n[1] : "×" + n[1] + "-" + n[2], ex + ew - 62, y + 4, 44, hx, hy, d -> {
                if (d > 0) n[2] = clamp(n[2] + d, n[1], 64);
                else if (n[2] > n[1]) n[2] = Math.max(n[1], n[2] + d);
                else n[1] = n[2] = clamp(n[1] + d, 1, 64);
            });
            boolean xh = SystemsScreen.in(hx, hy, ex + ew - 15, y + 4, 12, 14);
            g.drawString(font, Ui.modernBold("×"), ex + ew - 12, y + 7, xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            hits.add(new Hit(ex + ew - 15, y + 4, 12, 14, () -> {
                c.items.remove(idx);
                c.nums.remove(idx);
                dirty = true;
            }));
            y += 24;
        }
        // Poussière (automatique)
        Ui.dashed(g, ex, y, ew, 22, 0x30FFFFFF);
        Item dust = BuiltInRegistries.ITEM.get(Loot.DUST);
        if (dust != Items.AIR) g.renderItem(new ItemStack(dust), ex + 3, y + 3);
        g.drawString(font, Ui.modern("Poussière"), ex + 24, y + 4, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Remplit toutes les autres cases du coffre"), ex + 24, y + 13, 0xFF8E9298, false);
        y += 26;
        y = button(g, "+ Ajouter des items", ex, y, ew, hx, hy, () -> openPicker("items")) + 8;

        // Blocs
        g.drawString(font, Ui.modernBold("Fouillable sur"), ex, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern("clic droit sur ces blocs"), ex + 72, y, 0xFF7A7E86, false);
        y += 12;
        int bx = ex;
        for (int i = 0; i < c.blocks.size(); i++) {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(c.blocks.get(i)));
            String name = block.getName().getString();
            int cw = Math.min(140, font.width(Ui.modern(name)) + 36);
            if (bx + cw > ex + ew) {
                bx = ex;
                y += 22;
            }
            Ui.smoothRound(g, bx, y, cw, 20, 5, 0x1AFFFFFF);
            Ui.outline(g, bx, y, cw, 20, 0x40000000 | c.color);
            g.renderItem(new ItemStack(block.asItem()), bx + 2, y + 2);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name, cw - 34)), bx + 20, y + 6, Ui.TEXT, false);
            int idx = i;
            boolean xh = SystemsScreen.in(hx, hy, bx + cw - 12, y, 12, 20);
            g.drawString(font, Ui.modernBold("×"), bx + cw - 9, y + 6, xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            hits.add(new Hit(bx + cw - 12, y, 12, 20, () -> {
                c.blocks.remove(idx);
                dirty = true;
            }));
            bx += cw + 4;
        }
        if (bx > ex) y += 24;
        y = button(g, "+ Ajouter un bloc", ex, y, ew, hx, hy, () -> openPicker("blocs")) + 12;

        // Supprimer
        Component del = Ui.modernBold("Supprimer la catégorie");
        int dw = font.width(del) + 14;
        boolean dh = SystemsScreen.in(hx, hy, ex, y, dw, 15);
        Ui.smoothRound(g, ex, y, dw, 15, 5, dh ? 0x40FF453A : 0x1FFF453A);
        g.drawString(font, del, ex + 7, y + 4, 0xFFFF8A80, false);
        hits.add(new Hit(ex, y, dw, 15, () -> {
            cats.remove(sel);
            sel = Math.max(0, sel - 1);
            scroll = 0;
            syncName();
            dirty = true;
        }));
        y += 22;
        contentH = y + scroll - top;
        g.disableScissor();
    }

    private static String rarity(int pct) {
        return pct >= 50 ? "Courant" : pct >= 20 ? "Peu courant" : pct >= 8 ? "Rare" : pct > 0 ? "Très rare" : "Ne tombe jamais";
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, 0xFF9DA1A8, false);
    }

    private interface Step {
        void apply(int delta);
    }

    /** Étiquette + « − valeur + ». Maj = par 10. */
    private void stepper(GuiGraphics g, String label, String value, int x, int y, int w, int mx, int my, Step step) {
        label(g, label, x, y);
        inline(g, value, x, y + 9, w, mx, my, step);
    }

    private void inline(GuiGraphics g, String value, int x, int y, int w, int mx, int my, Step step) {
        Ui.smoothRound(g, x, y, w, 14, 4, 0x12FFFFFF);
        boolean lh = SystemsScreen.in(mx, my, x, y, 12, 14), rh = SystemsScreen.in(mx, my, x + w - 12, y, 12, 14);
        if (lh) Ui.smoothRound(g, x, y, 12, 14, 4, 0x22FFFFFF);
        if (rh) Ui.smoothRound(g, x + w - 12, y, 12, 14, 4, 0x22FFFFFF);
        g.drawString(font, Ui.modernBold("−"), x + 3, y + 3, 0xFFB0B4BA, false);
        g.drawString(font, Ui.modernBold("+"), x + w - 9, y + 3, 0xFFB0B4BA, false);
        Component v = Ui.modern(SystemsScreen.fit(font, value, w - 26));
        g.drawString(font, v, x + (w - font.width(v)) / 2, y + 4, Ui.TEXT, false);
        hits.add(new Hit(x, y, 12, 14, () -> {
            step.apply(hasShiftDown() ? -10 : -1);
            dirty = true;
        }));
        hits.add(new Hit(x + w - 12, y, 12, 14, () -> {
            step.apply(hasShiftDown() ? 10 : 1);
            dirty = true;
        }));
    }

    private int button(GuiGraphics g, String text, int x, int y, int w, int mx, int my, Runnable action) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 18);
        Ui.dashed(g, x, y, w, 18, h ? 0x70FFFFFF : 0x35FFFFFF);
        g.drawCenteredString(font, Ui.modern(text), x + w / 2, y + 5, h ? Ui.TEXT : 0xFFB0B4BA);
        hits.add(new Hit(x, y, w, 18, action));
        return y + 18;
    }

    // ---- fenêtre de choix (items ou blocs) ----

    private void openPicker(String kind) {
        picker = kind;
        pickScroll = 0;
        pickQuery = null;
        search.setValue("");
        search.focused = true;
        nameField.focused = false;
    }

    private List<ResourceLocation> pickList() {
        String q = search.value().toLowerCase(Locale.ROOT).strip();
        if (q.equals(pickQuery)) return pickList;
        pickQuery = q;
        List<ResourceLocation> mod = new ArrayList<>(), other = new ArrayList<>();
        if (picker.equals("items")) {
            for (Item item : BuiltInRegistries.ITEM) {
                if (item == Items.AIR) continue;
                ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
                if (rl.equals(Loot.DUST) || !matches(rl, new ItemStack(item).getHoverName().getString(), q)) continue;
                (rl.getNamespace().equals("pandoramc") ? mod : other).add(rl);
            }
        } else {
            for (Block block : BuiltInRegistries.BLOCK) {
                if (block.asItem() == Items.AIR) continue;
                ResourceLocation rl = BuiltInRegistries.BLOCK.getKey(block);
                if (!matches(rl, block.getName().getString(), q)) continue;
                (rl.getNamespace().equals("pandoramc") ? mod : other).add(rl);
            }
        }
        mod.addAll(other);
        pickList = mod;
        return pickList;
    }

    private static boolean matches(ResourceLocation rl, String name, String q) {
        return q.isEmpty() || name.toLowerCase(Locale.ROOT).contains(q) || rl.getPath().contains(q);
    }

    private int pw() {
        return Math.min(W() - 40, 300);
    }

    private int ph() {
        return Math.min(H() - 30, 220);
    }

    private void renderPicker(GuiGraphics g, int mx, int my) {
        Cat c = cat();
        if (c == null) {
            picker = "";
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(x0(), y0(), x0() + W(), y0() + H(), 0x80000000);
        int w = pw(), h = ph(), x = (width - w) / 2, y = (height - h) / 2;
        Ui.smoothRound(g, x, y, w, h, 8, 0xF61B1D22);
        Ui.outline(g, x, y, w, h, 0x26FFFFFF);
        String title = picker.equals("items") ? "Ajouter à « " + c.name + " »" : "Blocs à fouiller";
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, title, w - 170)), x + 8, y + 9, Ui.TEXT, false);
        int sw = 90, sx = x + w - sw - 60;
        Ui.smoothRound(g, sx, y + 5, sw, 15, 4, 0x1FFFFFFF);
        search.render(g, font, sx + 5, y + 9, sw - 10, Ui.TEXT, false);
        hits.add(new Hit(sx, y + 5, sw, 15, () -> search.focused = true));
        Component ok = Ui.modernBold("Terminé");
        int ow = font.width(ok) + 14, ox = x + w - ow - 6;
        Ui.smoothRound(g, ox, y + 5, ow, 15, 5, 0xFFEDEDED);
        g.drawString(font, ok, ox + 7, y + 9, 0xFF111111, false);
        hits.add(new Hit(ox, y + 5, ow, 15, () -> picker = ""));
        g.fill(x, y + 25, x + w, y + 26, 0x18FFFFFF);

        List<ResourceLocation> list = pickList();
        int cell = 22, cols = (w - 12) / cell, gx = x + 6 + ((w - 12) - cols * cell) / 2, gy = y + 30;
        int viewH = h - 34;
        g.enableScissor(x, gy, x + w, gy + viewH);
        String hover = null;
        ItemStack hoverStack = ItemStack.EMPTY;
        for (int i = 0; i < list.size(); i++) {
            int cx = gx + (i % cols) * cell, cy = gy + (i / cols) * cell - pickScroll;
            if (cy + cell < gy || cy > gy + viewH) continue;
            ResourceLocation rl = list.get(i);
            String key = rl.toString();
            boolean on = picker.equals("items") ? c.items.contains(key) : c.blocks.contains(key);
            ItemStack stack = picker.equals("items") ? new ItemStack(BuiltInRegistries.ITEM.get(rl))
                    : new ItemStack(BuiltInRegistries.BLOCK.get(rl).asItem());
            boolean hv = SystemsScreen.in(mx, my, cx, cy, cell - 2, cell - 2) && my >= gy && my < gy + viewH;
            Ui.smoothRound(g, cx, cy, cell - 2, cell - 2, 4, on ? 0x40FFFFFF : hv ? 0x22FFFFFF : 0x0EFFFFFF);
            if (on) Ui.outline(g, cx, cy, cell - 2, cell - 2, 0xFF000000 | c.color);
            g.renderItem(stack, cx + 2, cy + 2);
            if (hv) {
                hover = key;
                hoverStack = stack;
            }
            if (cy >= gy - 2 && cy + cell <= gy + viewH + 2) hits.add(new Hit(cx, cy, cell - 2, cell - 2, () -> toggle(c, key)));
        }
        g.disableScissor();
        int rows = (list.size() + cols - 1) / cols;
        pickMax = Math.max(0, rows * cell - viewH);
        if (list.isEmpty()) g.drawCenteredString(font, Ui.modern("Rien ne correspond"), x + w / 2, gy + 20, 0xFF8E9298);
        if (hover != null) {
            if (picker.equals("items")) g.renderTooltip(font, hoverStack, mx, my);
            else g.renderTooltip(font, BuiltInRegistries.BLOCK.get(ResourceLocation.parse(hover)).getName(), mx, my);
        }
        g.pose().popPose();
    }

    private int pickMax = 0;

    private void toggle(Cat c, String key) {
        if (picker.equals("items")) {
            int i = c.items.indexOf(key);
            if (i >= 0) {
                c.items.remove(i);
                c.nums.remove(i);
            } else if (c.items.size() < 64) {
                c.items.add(key);
                c.nums.add(new int[]{25, 1, 1});
            }
        } else if (!c.blocks.remove(key) && c.blocks.size() < 64) {
            // Un bloc ne va que dans une catégorie : on le retire des autres.
            for (Cat o : cats) if (o != c) o.blocks.remove(key);
            c.blocks.add(key);
        }
        dirty = true;
    }

    // ---- toast ----

    private void toast(String text) {
        toastText = text;
        toastAt = Util.getMillis();
    }

    private void renderToast(GuiGraphics g) {
        long age = Util.getMillis() - toastAt;
        if (age >= TOAST_MS) return;
        float a = age < 150 ? age / 150F : age > TOAST_MS - 300 ? (TOAST_MS - age) / 300F : 1F;
        if (a < 0.05F) return;
        Component c = Ui.modernBold(toastText);
        int w = font.width(c) + 20, x = (width - w) / 2;
        int y = y0() + H() + 4;
        if (y + 16 > height) y = y0() + H() - 22;
        Ui.smoothRound(g, x, y, w, 16, 6, Ui.alpha(0x14301E, 0.95F * a));
        g.drawString(font, c, x + 10, y + 4, Ui.alpha(0x9FE3BF, Math.max(0.1F, a)), false);
    }

    // ---- souris et clavier ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        if (!picker.isEmpty()) {
            int w = pw(), h = ph(), x = (width - w) / 2, y = (height - h) / 2;
            if (!SystemsScreen.in(mx, my, x, y, w, h)) {
                picker = "";
                click();
                return true;
            }
        }
        boolean wasName = nameField.focused;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                if (wasName) nameField.focused = false;
                h.action().run();
                click();
                return true;
            }
        }
        nameField.focused = false;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int step = (int) Math.round(scrollY * 18);
        if (!picker.isEmpty()) {
            pickScroll = clamp(pickScroll - step, 0, pickMax);
        } else if (mx >= x0() + LEFT) {
            int view = H() - HEAD - 5;
            scroll = clamp(scroll - step, 0, Math.max(0, contentH - view));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (!picker.isEmpty()) {
            if (key == 256) {
                picker = "";
                return true;
            }
            if (search.keyPressed(key)) {
                search.focused = true;
                return true;
            }
            return true;
        }
        if (nameField.focused) return nameField.keyPressed(key);
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (!picker.isEmpty()) {
            if (search.charTyped(c)) pickScroll = 0;
            return true;
        }
        return nameField.charTyped(c) || super.charTyped(c, modifiers);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}

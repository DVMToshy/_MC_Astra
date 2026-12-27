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
    private static final int HEAD = 34;
    private static final int LEFT = 104;
    private static final int TOAST_MS = 2600;
    private static final int[] COLORS = {0xFFD60A, 0xFF8A65, 0xFF6B6B, 0x5FD38A, 0x5AC8FA, 0xC7B3FF, 0xD0D3D8};

    /** Catégorie en cours de modification. */
    private static final class Cat {
        String id, name;
        int color, rollsMin, rollsMax, reveal, slotsMin, slots, respawn;
        boolean nouveauCode = true;
        final List<String> blocks = new ArrayList<>();
        final List<int[]> nums = new ArrayList<>(); // pct, min, max pour chaque item
        final List<String> items = new ArrayList<>();

        Loot.Category freeze() {
            List<Loot.Entry> entries = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) entries.add(new Loot.Entry(items.get(i), nums.get(i)[0], nums.get(i)[1], nums.get(i)[2]));
            return new Loot.Category(id, name, color, rollsMin, rollsMax, reveal, slotsMin, slots, respawn, nouveauCode, List.copyOf(blocks), entries);
        }

        /** La catégorie de base des coffres énigmes : toujours là, pour tous ceux qu'aucune autre catégorie n'a pris. */
        boolean enigme() {
            return id.equals(Loot.ENIGME);
        }
    }

    /** Réglage carburant en cours de modification (voir Loot.Fuel). */
    private static final class FuelRow {
        String block, outil, qte;
        int litres, minutes;
        boolean stockage;

        Loot.Fuel freeze() {
            return new Loot.Fuel(block, litres, minutes, outil, qte, stockage);
        }
    }

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    /** Curseur de chance d'un item (valeur dans {@code n[0]}). */
    private record Slider(int x, int y, int w, int[] n) {}

    private final List<Slider> sliders = new ArrayList<>();
    /** Curseur en train d'être glissé (null = aucun). */
    private int[] slider = null;
    private int sliderX, sliderW;

    private final Screen parent;
    private final List<Cat> cats = new ArrayList<>();
    private final List<FuelRow> fuels = new ArrayList<>();
    /** Page « Blocs à carburant » ouverte (au lieu d'une catégorie). */
    private boolean fuelSel = false;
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
            d.reveal = c.reveal();
            d.slotsMin = c.slotsMin();
            d.slots = c.slots();
            d.respawn = c.respawn();
            d.nouveauCode = c.nouveauCode();
            d.blocks.addAll(c.blocks());
            for (Loot.Entry e : c.items()) {
                d.items.add(e.item());
                d.nums.add(new int[]{e.pct(), e.min(), e.max()});
            }
            if (d.enigme()) cats.add(0, d);   // toujours en premier
            else cats.add(d);
        }
        sel = 0;
        for (int i = 0; i < cats.size(); i++) if (cats.get(i).id.equals(keep)) sel = i;
        fuels.clear();
        for (Loot.Fuel f : Loot.fuel()) {
            FuelRow r = row(f.block(), f.litres(), f.minutes(), f.outil(), f.qte());
            r.stockage = f.stockage();
            fuels.add(r);
        }
        syncName();
    }

    private static FuelRow row(String block, int litres, int minutes, String outil, String qte) {
        FuelRow r = new FuelRow();
        r.block = block;
        r.litres = litres;
        r.minutes = minutes;
        r.outil = outil;
        r.qte = qte;
        return r;
    }

    private Cat cat() {
        return !fuelSel && sel >= 0 && sel < cats.size() ? cats.get(sel) : null;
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
        c.reveal = 15;
        c.slotsMin = 9;
        c.slots = 9;
        c.respawn = 10;
        cats.add(c);
        sel = cats.size() - 1;
        fuelSel = false;
        scroll = 0;
        syncName();
        nameField.focused = true;
        dirty = true;
    }

    private void actualiser() {
        List<Loot.Category> out = new ArrayList<>();
        for (Cat c : cats) out.add(c.freeze());
        List<Loot.Fuel> fuelOut = new ArrayList<>();
        for (FuelRow r : fuels) fuelOut.add(r.freeze());
        PacketDistributor.sendToServer(new LootNetwork.SavePayload(Loot.toJson(out, fuelOut).toString()));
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
        sliders.clear();
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        boolean blocked = !picker.isEmpty();
        int hx = blocked ? -1 : mx, hy = blocked ? -1 : my;
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, hx, hy);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LEFT - 1, bodyTop(), x0 + LEFT, y0 + H - 4, 0x14FFFFFF);
        renderCats(g, hx, hy);
        if (fuelSel) renderFuel(g, hx, hy);
        else if (cat() == null) renderEmpty(g, hx, hy);
        else renderEditor(g, hx, hy);
        renderToast(g);
        if (blocked) {
            hits.clear();
            renderPicker(g, mx, my);
        }
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0(), W = W();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Loot"), x0 + 33, y0 + 17, Ui.TEXT, false);

        int by = y0 + 9;
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 20, bx = x0 + W - bw - 10;
        pill(g, act, bx, by, bw, 16, SystemsScreen.in(mx, my, bx, by, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        hits.add(new Hit(bx, by, bw, 16, this::actualiser));

        Component add = Ui.modernBold("+ Catégorie");
        int aw = font.width(add) + 20, ax = bx - aw - 6;
        pill(g, add, ax, by, aw, 16, SystemsScreen.in(mx, my, ax, by, aw, 16) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
        hits.add(new Hit(ax, by, aw, 16, this::addCat));
    }

    private void renderCats(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, y = bodyTop() + 8, w = LEFT - 12;
        // Carburant : quels blocs en donnent, combien, avec quel outil (en haut : toujours visible).
        g.drawString(font, Ui.modernBold("CARBURANT"), x + 4, y, 0xFF8A8E95, false);
        y += 12;
        boolean fh = SystemsScreen.in(mx, my, x, y, w, 16);
        if (fuelSel || fh) Ui.smoothRound(g, x, y, w, 16, 5, fuelSel ? 0x2AFFFFFF : 0x12FFFFFF);
        Ui.smoothRound(g, x + 6, y + 6, 4, 4, 2, 0xFFFF9F0A);
        String fc = String.valueOf(fuels.size());
        int fcw = font.width(Ui.modern(fc));
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Blocs à carburant", w - fcw - 22)), x + 14, ty(y, 16), Ui.TEXT, false);
        g.drawString(font, Ui.modern(fc), x + w - fcw - 6, ty(y, 16), 0xFFA0A4AA, false);
        hits.add(new Hit(x, y, w, 16, () -> {
            fuelSel = true;
            scroll = 0;
            nameField.focused = false;
        }));
        y += 24;
        g.drawString(font, Ui.modernBold("CATÉGORIES"), x + 4, y, 0xFF8A8E95, false);
        y += 12;
        if (cats.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune pour l'instant"), x + 4, y + 2, 0xFF8E9298, false);
            y += 14;
        }
        for (int i = 0; i < cats.size(); i++) {
            Cat c = cats.get(i);
            boolean on = !fuelSel && i == sel, hover = SystemsScreen.in(mx, my, x, y, w, 16);
            if (on || hover) Ui.smoothRound(g, x, y, w, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            Ui.smoothRound(g, x + 6, y + 6, 4, 4, 2, 0xFF000000 | c.color);
            String count = String.valueOf(c.items.size());
            int cw = font.width(Ui.modern(count));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, c.name, w - cw - 22)), x + 14, ty(y, 16), Ui.TEXT, false);
            g.drawString(font, Ui.modern(count), x + w - cw - 6, ty(y, 16), 0xFFA0A4AA, false);
            int idx = i;
            hits.add(new Hit(x, y, w, 16, () -> {
                sel = idx;
                fuelSel = false;
                scroll = 0;
                syncName();
            }));
            y += 17;
        }
        button(g, "+ Catégorie", x, y + 4, w, mx, my, this::addCat);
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
        pill(g, b, cx - bw / 2, cy + 46, bw, 16, h ? 0xFFFFFFFF : 0xFFE6E6E6, 0xFF111111);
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
        Ui.smoothRound(g, ex, y + 10, nw, 16, 5, nameField.focused ? 0x2EFFFFFF : 0x16FFFFFF);
        nameField.render(g, font, ex + 6, ty(y + 10, 16), nw - 12, Ui.TEXT, false);
        hits.add(new Hit(ex, y + 10, nw, 16, () -> {
            nameField.focused = true;
            search.focused = false;
        }));
        label(g, "Couleur", ex + nw + 6, y);
        for (int i = 0; i < COLORS.length; i++) {
            int col = COLORS[i], cx = ex + nw + 6 + i * 12;
            if (col == c.color) Ui.smoothRound(g, cx - 1, y + 12, 12, 12, 6, 0xC0FFFFFF);
            Ui.smoothRound(g, cx, y + 13, 10, 10, 5, 0xFF000000 | col);
            hits.add(new Hit(cx, y + 13, 10, 10, () -> {
                c.color = col;
                dirty = true;
            }));
        }
        y += 32;

        // Réglages de la fouille
        int q = (ew - 8) / 3;
        stepper(g, "Fouille d'une case", tenths(c.reveal), ex, y, q, hx, hy,
                d -> c.reveal = clamp(c.reveal + d * 5, Loot.MIN_REVEAL, Loot.MAX_REVEAL));
        // Cases du coffre : tirées à chaque fouille entre un minimum et un maximum.
        stepper(g, "Cases du coffre min", String.valueOf(c.slotsMin), ex + q + 4, y, q, hx, hy, d -> {
            c.slotsMin = clamp(c.slotsMin + d, Loot.MIN_SLOTS, Loot.MAX_SLOTS);
            c.slots = Math.max(c.slots, c.slotsMin);
        });
        stepper(g, "Cases du coffre max", String.valueOf(c.slots), ex + 2 * (q + 4), y, q, hx, hy, d -> {
            c.slots = clamp(c.slots + d, Loot.MIN_SLOTS, Loot.MAX_SLOTS);
            c.slotsMin = Math.min(c.slotsMin, c.slots);
            c.rollsMax = Math.min(c.rollsMax, c.slots);
            c.rollsMin = Math.min(c.rollsMin, c.rollsMax);
        });
        y += 32;
        // Items par fouille : un minimum et un maximum, chacun réglable.
        stepper(g, "Items min", String.valueOf(c.rollsMin), ex, y, q, hx, hy, d -> {
            c.rollsMin = clamp(c.rollsMin + d, 0, c.slots);
            c.rollsMax = Math.max(c.rollsMax, c.rollsMin);
        });
        stepper(g, "Items max", String.valueOf(c.rollsMax), ex + q + 4, y, q, hx, hy, d -> {
            c.rollsMax = clamp(c.rollsMax + d, 0, c.slots);
            c.rollsMin = Math.min(c.rollsMin, c.rollsMax);
        });
        y += 32;

        // Réapparition : temps avant qu'un bloc fouillé puisse être refouillé
        Ui.smoothRound(g, ex, y, ew, 34, 8, 0x12FFFFFF);
        Ui.icon(g, SystemsScreen.icon("horloge"), ex + 9, y + 9, 16);
        g.drawString(font, Ui.modernBold("Réapparition du loot"), ex + 30, y + 6, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, c.respawn == 0
                ? "Un bloc peut être refouillé tout de suite."
                : "Un bloc fouillé reste vide " + duration(c.respawn) + " avant de pouvoir être refouillé.", ew - 150)),
                ex + 30, y + 19, 0xFF8A8E95, false);
        inline(g, c.respawn == 0 ? "aussitôt" : duration(c.respawn), ex + ew - 108, y + 9, 100, hx, hy,
                d -> c.respawn = clamp(c.respawn + d * respawnStep(c.respawn, d), 0, 1440));
        y += 40;
        // Coffres énigmes : le code change-t-il quand le loot revient ?
        if (c.enigme() || c.blocks.stream().anyMatch(b -> fr.pandoramc.content.Enigmes.est(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(b))))) {
            Ui.smoothRound(g, ex, y, ew, 34, 8, 0x12FFFFFF);
            g.drawString(font, Ui.modernBold("Code du coffre énigme"), ex + 9, y + 6, Ui.TEXT, false);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, c.nouveauCode ? "Un nouveau code s'écrit sur l'indice quand le loot revient."
                    : "Le code écrit sur l'indice reste toujours le même.", ew - 135)), ex + 9, y + 19, 0xFF8A8E95, false);
            segments(g, ex + ew - 118, y + 9, 110, new String[]{"Change", "Reste"}, c.nouveauCode ? 0 : 1, hx, hy, k -> c.nouveauCode = k == 0);
            y += 40;
        }
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Chaque case du coffre est sous un voile : le joueur passe la souris dessus pour la fouiller.", ew)),
                ex, y, 0xFF8A8E95, false);
        y += 16;

        // Items
        g.drawString(font, Ui.modernBold("Items de la catégorie · " + c.items.size()), ex, y, Ui.TEXT, false);
        Component hint = Ui.modern("Chance à chaque fouille · quantité");
        g.drawString(font, hint, ex + ew - font.width(hint), y, 0xFF8A8E95, false);
        y += 13;
        for (int i = 0; i < c.items.size(); i++) {
            int[] n = c.nums.get(i);
            Item item = Loot.item(c.items.get(i));
            Ui.smoothRound(g, ex, y, ew, 24, 6, 0x12FFFFFF);
            g.renderItem(new ItemStack(item), ex + 4, y + 4);
            String name = new ItemStack(item).getHoverName().getString();
            int nameW = ew - 214;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name, nameW)), ex + 25, y + 3, Ui.TEXT, false);
            g.drawString(font, Ui.modern(rarity(n[0])), ex + 25, y + 12, 0xFF8E9298, false);
            // Curseur de chance : on le glisse à gauche ou à droite.
            int bx = ex + ew - 186, bw = 56, barY = y + 11;
            boolean sh = SystemsScreen.in(hx, hy, bx - 3, y + 4, bw + 6, 16) || slider == n;
            Ui.smoothRound(g, bx, barY, bw, 3, 1, 0x30FFFFFF);
            int kx = bx + bw * n[0] / 100;
            if (n[0] > 0) Ui.smoothRound(g, bx, barY, Math.max(3, kx - bx), 3, 1, 0xFF000000 | c.color);
            Ui.smoothRound(g, kx - 4, barY - 3, 9, 9, 4, sh ? 0xFFFFFFFF : 0xFFE2E4E8);
            sliders.add(new Slider(bx, y + 4, bw, n));
            int idx = i;
            inline(g, n[0] + " %", ex + ew - 122, y + 4, 56, hx, hy, d -> n[0] = clamp(n[0] + d, 0, 100));
            inline(g, n[1] == n[2] ? "×" + n[1] : "×" + n[1] + "-" + n[2], ex + ew - 62, y + 4, 46, hx, hy, d -> {
                if (d > 0) n[2] = clamp(n[2] + d, n[1], 64);
                else if (n[2] > n[1]) n[2] = Math.max(n[1], n[2] + d);
                else n[1] = n[2] = clamp(n[1] + d, 1, 64);
            });
            boolean xh = SystemsScreen.in(hx, hy, ex + ew - 15, y + 4, 12, 16);
            g.drawString(font, Ui.modernBold("×"), ex + ew - 12, ty(y + 4, 16), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            hits.add(new Hit(ex + ew - 15, y + 4, 12, 16, () -> {
                c.items.remove(idx);
                c.nums.remove(idx);
                dirty = true;
            }));
            y += 26;
        }
        // Poussière (automatique)
        Ui.smoothRound(g, ex, y, ew, 24, 6, 0x0AFFFFFF);
        Item dust = BuiltInRegistries.ITEM.get(Loot.DUST);
        if (dust != Items.AIR) g.renderItem(new ItemStack(dust), ex + 4, y + 4);
        g.drawString(font, Ui.modern("Poussière"), ex + 25, y + 3, 0xFFC8CBD0, false);
        Component auto = Ui.modern("Automatique");
        g.drawString(font, auto, ex + ew - font.width(auto) - 8, ty(y, 24), 0xFF8A8E95, false);
        g.drawString(font, Ui.modern("Remplit toutes les autres cases du coffre"), ex + 25, y + 12, 0xFF8E9298, false);
        y += 30;
        y = button(g, "+ Ajouter des items", ex, y, ew, hx, hy, () -> openPicker("items")) + 8;

        if (c.enigme()) {
            renderEnigmes(g, ex, y, ew);
            y += enigmesH;
            contentH = y + scroll - top;
            g.disableScissor();
            return;
        }

        // Blocs
        g.drawString(font, Ui.modernBold("Fouillable sur"), ex, y, Ui.TEXT, false);
        Component cd = Ui.modern("clic droit sur ces blocs");
        g.drawString(font, cd, ex + ew - font.width(cd), y, 0xFF8A8E95, false);
        y += 13;
        int bx = ex;
        for (int i = 0; i < c.blocks.size(); i++) {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(c.blocks.get(i)));
            String name = blockName(block);
            int cw = Math.min(140, font.width(Ui.modern(name)) + 36);
            if (bx + cw > ex + ew) {
                bx = ex;
                y += 22;
            }
            Ui.smoothRound(g, bx, y, cw, 20, 6, 0x1CFFFFFF);
            g.renderItem(new ItemStack(block.asItem()), bx + 2, y + 2);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name, cw - 34)), bx + 20, ty(y, 20), Ui.TEXT, false);
            int idx = i;
            boolean xh = SystemsScreen.in(hx, hy, bx + cw - 12, y, 12, 20);
            g.drawString(font, Ui.modernBold("×"), bx + cw - 9, ty(y, 20), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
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
        dw += 6;
        boolean dh = SystemsScreen.in(hx, hy, ex, y, dw, 16);
        pill(g, del, ex, y, dw, 16, dh ? 0x40FF453A : 0x22FF453A, 0xFFFF8A80);
        hits.add(new Hit(ex, y, dw, 16, () -> {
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

    // ---- coffres énigmes ----

    private int enigmesH = 0;

    /** Les coffres qui utilisent ce loot : tous les coffres énigmes, sauf ceux ajoutés à une autre catégorie. */
    private void renderEnigmes(GuiGraphics g, int ex, int y0, int ew) {
        int y = y0, bx = ex;
        g.drawString(font, Ui.modernBold("Coffres énigmes concernés"), ex, y, Ui.TEXT, false);
        y += 13;
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!fr.pandoramc.content.Enigmes.estFerme(block) || owner(BuiltInRegistries.BLOCK.getKey(block).toString(), cat()) != null) continue;
            String name = blockName(block);
            int cw = Math.min(150, font.width(Ui.modern(name)) + 28);
            if (bx + cw > ex + ew) {
                bx = ex;
                y += 22;
            }
            Ui.smoothRound(g, bx, y, cw, 20, 6, 0x1CFFFFFF);
            g.renderItem(new ItemStack(block.asItem()), bx + 2, y + 2);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name, cw - 26)), bx + 20, ty(y, 20), Ui.TEXT, false);
            bx += cw + 4;
        }
        if (bx > ex) y += 26;
        for (String t : new String[]{"Pour donner un autre loot à l'un d'eux, ajoute-le à une autre catégorie.",
                "Le relier : accroupi + clic droit dessus, puis clic droit sur un indice posé. Un 2e indice coupe le code en deux."}) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, t, ew)), ex, y, 0xFF8A8E95, false);
            y += 12;
        }
        enigmesH = y + 8 - y0;
    }

    // ---- carburant ----

    private void renderFuel(GuiGraphics g, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;
        g.drawString(font, Ui.modernBold("Récolte de carburant · " + fuels.size()), ex, y, Ui.TEXT, false);
        y += 12;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "L'outil en main sur un de ces blocs : un jerrican vide se remplit (20 L).", ew)),
                ex, y, 0xFF8A8E95, false);
        y += 14;
        if (fuels.isEmpty()) {
            g.drawString(font, Ui.modern("Aucun bloc : personne ne peut récolter de carburant."), ex, y + 2, 0xFFFFB25A, false);
            y += 16;
        }
        for (int i = 0; i < fuels.size(); i++) {
            FuelRow r = fuels.get(i);
            int cy = y, pad = 6, ix = ex + pad, iw = ew - 2 * pad;
            Ui.smoothRound(g, ex, cy, ew, 120, 8, 0x12FFFFFF);
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(r.block));
            g.renderItem(new ItemStack(block.asItem()), ix, cy + 4);
            g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, blockName(block), iw - 120)), ix + 21, ty(cy + 4, 16), Ui.TEXT, false);
            Component cans = Ui.modern(r.litres / Pompage_JERRICAN + " jerricans");
            g.drawString(font, cans, ix + iw - 16 - font.width(cans), ty(cy + 4, 16), 0xFF8A8E95, false);
            int idx = i;
            boolean xh = SystemsScreen.in(hx, hy, ix + iw - 12, cy + 4, 12, 16);
            g.drawString(font, Ui.modernBold("×"), ix + iw - 9, ty(cy + 4, 16), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            hits.add(new Hit(ix + iw - 12, cy + 4, 12, 16, () -> {
                fuels.remove(idx);
                dirty = true;
            }));
            int half = (iw - 6) / 2;
            stepper(g, r.stockage ? "Capacité" : "Quantité (réserve pleine)", r.litres + " L", ix, cy + 24, half, hx, hy,
                    d -> r.litres = clamp(r.litres + d * Pompage_JERRICAN, Pompage_JERRICAN, Loot.MAX_LITRES));
            label(g, "Réserve", ix + half + 6, cy + 24);
            segments(g, ix + half + 6, cy + 34, half, new String[]{"Se recharge", "Stockage"}, r.stockage ? 1 : 0, hx, hy, k -> r.stockage = k == 1);
            label(g, "Outil en main", ix, cy + 52);
            segments(g, ix, cy + 62, half, new String[]{"Pompe à main", "Jerrican vide"}, Loot.OUTILS.indexOf(r.outil), hx, hy, k -> r.outil = Loot.OUTILS.get(k));
            label(g, "Mini-jeu (QTE)", ix + half + 6, cy + 52);
            segments(g, ix + half + 6, cy + 62, half, new String[]{"Pompe", "Vanne", "Aucun"}, Loot.QTES.indexOf(r.qte), hx, hy, k -> r.qte = Loot.QTES.get(k));
            if (r.stockage) {
                g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Vide quand on le pose, ne se recharge pas tout seul.", iw)), ix, cy + 84, 0xFFC8CBD0, false);
                g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Jerrican plein en main : on le verse dedans (+20 L).", iw)), ix, cy + 96, 0xFF8A8E95, false);
            } else {
                stepper(g, "Se remplit en", longDuration(r.minutes), ix, cy + 80, half, hx, hy,
                        d -> r.minutes = clamp(r.minutes + d * fuelStep(r.minutes, d), 1, Loot.MAX_MINUTES));
            }
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Pour prendre : " + ("pompe".equals(r.outil)
                    ? "pompe à main en main + un jerrican vide sur soi." : "jerrican vide en main."), iw)), ix, cy + 109, 0xFF8A8E95, false);
            y += 124;
        }
        y = button(g, "+ Ajouter un bloc", ex, y + 2, ew, hx, hy, () -> openPicker("carburant")) + 8;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Chaque jerrican pris enlève 20 L de la réserve.", ew)),
                ex, y, 0xFF8A8E95, false);
        y += 14;
        contentH = y + scroll - top;
        g.disableScissor();
    }

    private static final int Pompage_JERRICAN = fr.pandoramc.generateur.Carburant.JERRICAN;

    /** Choix parmi quelques options, côte à côte ; celle choisie en clair. */
    private void segments(GuiGraphics g, int x, int y, int w, String[] labels, int selected, int mx, int my, Step pick) {
        Ui.smoothRound(g, x, y, w, 16, 5, 0x16FFFFFF);
        int n = labels.length;
        for (int k = 0; k < n; k++) {
            int sx = x + w * k / n, sw = x + w * (k + 1) / n - sx;
            boolean on = k == selected, hv = SystemsScreen.in(mx, my, sx, y, sw, 16);
            if (on) Ui.smoothRound(g, sx + 1, y + 1, sw - 2, 14, 4, 0xFFE6E6E6);
            else if (hv) Ui.smoothRound(g, sx + 1, y + 1, sw - 2, 14, 4, 0x22FFFFFF);
            Component t = Ui.modern(SystemsScreen.fit(font, labels[k], sw - 4));
            g.drawString(font, t, sx + (sw - font.width(t)) / 2, ty(y, 16), on ? 0xFF111111 : Ui.TEXT, false);
            int kk = k;
            hits.add(new Hit(sx, y, sw, 16, () -> {
                pick.apply(kk);
                dirty = true;
            }));
        }
    }

    /** 1 min jusqu'à 10, 5 min jusqu'à 1 h, 15 min jusqu'à 4 h, 30 min jusqu'à 1 jour, puis 1 h. */
    private static int fuelStep(int min, int d) {
        int at = d > 0 ? min : min - 1;
        int step = at < 10 ? 1 : at < 60 ? 5 : at < 240 ? 15 : at < 1440 ? 30 : 60;
        return Math.abs(d) >= 10 ? step * 2 : step;
    }

    private static String longDuration(int min) {
        if (min < 1440) return duration(min);
        int d = min / 1440, h = (min % 1440) / 60;
        return h == 0 ? d + " j" : d + " j " + h + " h";
    }

    /** Bloc proposé dans la liste du carburant : pas la draisine ouverte (même réglage que la fermée) ni un jerrican posé. */
    private static boolean fuelCandidate(Block block) {
        return !(block instanceof fr.pandoramc.carburant.FuelSourceBlock f) || !(f.isOpen() || f.pickup());
    }

    private void toggleFuel(String key) {
        if (!fuels.removeIf(r -> r.block.equals(key)) && fuels.size() < 128) fuels.add(row(key, 40, 240, "jerrican", "vanne"));
        dirty = true;
    }

    private static String rarity(int pct) {
        return pct >= 50 ? "Courant" : pct >= 20 ? "Peu courant" : pct >= 8 ? "Rare" : pct > 0 ? "Très rare" : "Ne tombe jamais";
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, 0xFFB4B8BE, false);
    }

    private interface Step {
        void apply(int delta);
    }

    /** Étiquette + « − valeur + ». Maj = par 10. */
    private void stepper(GuiGraphics g, String label, String value, int x, int y, int w, int mx, int my, Step step) {
        label(g, label, x, y);
        inline(g, value, x, y + 10, w, mx, my, step);
    }

    private void inline(GuiGraphics g, String value, int x, int y, int w, int mx, int my, Step step) {
        int h = 16;
        Ui.smoothRound(g, x, y, w, h, 5, 0x16FFFFFF);
        // − et + : petits ronds, comme les boutons d'Apple
        boolean lh = SystemsScreen.in(mx, my, x, y, 16, h), rh = SystemsScreen.in(mx, my, x + w - 16, y, 16, h);
        Ui.smoothRound(g, x + 2, y + 2, 12, 12, 6, lh ? 0x40FFFFFF : 0x20FFFFFF);
        Ui.smoothRound(g, x + w - 14, y + 2, 12, 12, 6, rh ? 0x40FFFFFF : 0x20FFFFFF);
        g.fill(x + 5, y + 7, x + 11, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 11, y + 7, x + w - 5, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 9, y + 5, x + w - 7, y + 11, 0xFFE6E8EB);
        Component v = Ui.modern(SystemsScreen.fit(font, value, w - 34));
        g.drawString(font, v, x + (w - font.width(v)) / 2, ty(y, h), Ui.TEXT, false);
        hits.add(new Hit(x, y, 16, h, () -> {
            step.apply(hasShiftDown() ? -10 : -1);
            dirty = true;
        }));
        hits.add(new Hit(x + w - 16, y, 16, h, () -> {
            step.apply(hasShiftDown() ? 10 : 1);
            dirty = true;
        }));
    }

    /** Y du texte pour qu'il soit centré dans une boîte de hauteur {@code h} (police Inter). */
    /** 1 min jusqu'à 10, puis 5 min jusqu'à 1 h, puis 15 min. */
    private static int respawnStep(int min, int d) {
        int at = d > 0 ? min : min - 1;
        int step = at < 10 ? 1 : at < 60 ? 5 : 15;
        return Math.abs(d) >= 10 ? step * 2 : step;
    }

    private static String tenths(int t) {
        return (t % 10 == 0 ? String.valueOf(t / 10) : t / 10 + "," + t % 10) + " s";
    }

    static String duration(int min) {
        if (min < 60) return min + " min";
        int h = min / 60, m = min % 60;
        return m == 0 ? h + " h" : h + " h " + m;
    }

    private static int ty(int y, int h) {
        return y + (h - 8) / 2 - 1;
    }

    /** Bouton plein et arrondi, texte centré. */
    private void pill(GuiGraphics g, Component text, int x, int y, int w, int h, int bg, int color) {
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), bg);
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty(y, h), color, false);
    }

    private int button(GuiGraphics g, String text, int x, int y, int w, int mx, int my, Runnable action) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 18);
        pill(g, Ui.modernBold(text), x, y, w, 18, h ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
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
                if (picker.equals("carburant") && !fuelCandidate(block)) continue;
                // La version ouverte d'un coffre énigme suit toujours la version fermée.
                if (fr.pandoramc.content.Enigmes.est(block) && !fr.pandoramc.content.Enigmes.estFerme(block)) continue;
                ResourceLocation rl = BuiltInRegistries.BLOCK.getKey(block);
                if (!matches(rl, blockName(block), q)) continue;
                (rl.getNamespace().equals("pandoramc") ? mod : other).add(rl);
            }
        }
        mod.addAll(other);
        pickList = mod;
        return pickList;
    }

    /** Nom lisible du bloc : celui de son item (les blocs du mod n'ont leur nom que sur l'item). */
    static String blockName(Block block) {
        if (block.asItem() != Items.AIR) return new ItemStack(block.asItem()).getHoverName().getString();
        return block.getName().getString();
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
        boolean fuel = picker.equals("carburant");
        if (c == null && !fuel) {
            picker = "";
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(x0(), y0(), x0() + W(), y0() + H(), 0x80000000);
        int w = pw(), h = ph(), x = (width - w) / 2, y = (height - h) / 2;
        Ui.smoothRound(g, x, y, w, h, 8, 0xF61B1D22);
        String title = fuel ? "Blocs à carburant" : picker.equals("items") ? "Ajouter à « " + c.name + " »" : "Blocs à fouiller";
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, title, w - 170)), x + 8, ty(y + 5, 16), Ui.TEXT, false);
        int sw = 90, sx = x + w - sw - 60;
        Ui.smoothRound(g, sx, y + 5, sw, 16, 5, 0x1FFFFFFF);
        search.render(g, font, sx + 6, ty(y + 5, 16), sw - 12, Ui.TEXT, false);
        hits.add(new Hit(sx, y + 5, sw, 16, () -> search.focused = true));
        Component ok = Ui.modernBold("Terminé");
        int ow = font.width(ok) + 18, ox = x + w - ow - 6;
        pill(g, ok, ox, y + 5, ow, 16, 0xFFE6E6E6, 0xFF111111);
        hits.add(new Hit(ox, y + 5, ow, 16, () -> picker = ""));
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
            boolean on = fuel ? fuels.stream().anyMatch(r -> r.block.equals(key))
                    : picker.equals("items") ? c.items.contains(key) : c.blocks.contains(key);
            ItemStack stack = picker.equals("items") ? new ItemStack(BuiltInRegistries.ITEM.get(rl))
                    : new ItemStack(BuiltInRegistries.BLOCK.get(rl).asItem());
            boolean hv = SystemsScreen.in(mx, my, cx, cy, cell - 2, cell - 2) && my >= gy && my < gy + viewH;
            Ui.smoothRound(g, cx, cy, cell - 2, cell - 2, 4, on ? 0x40FFFFFF : hv ? 0x22FFFFFF : 0x0EFFFFFF);
            if (on) Ui.smoothRound(g, cx + cell - 8, cy + 1, 5, 5, 2, fuel ? 0xFFFF9F0A : 0xFF000000 | c.color);
            // Bloc déjà fouillable dans une autre catégorie : pastille à sa couleur.
            Cat other = picker.equals("items") || fuel ? null : owner(key, c);
            if (other != null) Ui.smoothRound(g, cx + cell - 8, cy + 1, 5, 5, 2, 0xFF000000 | other.color);
            g.renderItem(stack, cx + 2, cy + 2);
            if (hv) {
                hover = key;
                hoverStack = stack;
            }
            if (cy >= gy - 2 && cy + cell <= gy + viewH + 2)
                hits.add(new Hit(cx, cy, cell - 2, cell - 2, fuel ? () -> toggleFuel(key) : () -> toggle(c, key)));
        }
        g.disableScissor();
        int rows = (list.size() + cols - 1) / cols;
        pickMax = Math.max(0, rows * cell - viewH);
        if (list.isEmpty()) g.drawCenteredString(font, Ui.modern("Rien ne correspond"), x + w / 2, gy + 20, 0xFF8E9298);
        if (hover != null) {
            if (picker.equals("items")) g.renderTooltip(font, hoverStack, mx, my);
            else {
                Component name = hoverStack.isEmpty() ? BuiltInRegistries.BLOCK.get(ResourceLocation.parse(hover)).getName() : hoverStack.getHoverName();
                Cat other = fuel ? null : owner(hover, c);
                List<Component> lines = new ArrayList<>();
                lines.add(name);
                if (fuel) {
                    String hk = hover;
                    if (fuels.stream().anyMatch(r -> r.block.equals(hk))) lines.add(Component.literal("Donne du carburant").withColor(0xFF9F0A));
                } else if (other != null) lines.add(Component.literal("Déjà dans « " + other.name + " »").withColor(other.color));
                else if (c.blocks.contains(hover)) lines.add(Component.literal("Dans cette catégorie").withColor(c.color));
                g.renderComponentTooltip(font, lines, mx, my);
            }
        }
        g.pose().popPose();
    }

    private int pickMax = 0;

    /** Autre catégorie où ce bloc est déjà fouillable, ou null. */
    private Cat owner(String key, Cat current) {
        for (Cat o : cats) if (o != current && o.blocks.contains(key)) return o;
        return null;
    }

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
        if (picker.isEmpty() && my >= bodyTop() && my < y0() + H() - 4) {
            for (Slider sl : sliders) {
                if (SystemsScreen.in(mx, my, sl.x() - 3, sl.y(), sl.w() + 6, 16)) {
                    slider = sl.n();
                    sliderX = sl.x();
                    sliderW = sl.w();
                    dragSlider(mx);
                    return true;
                }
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

    private void dragSlider(double mx) {
        int v = (int) Math.round((mx - sliderX) * 100.0 / sliderW);
        // Aimanté de 5 en 5, sauf avec Maj (précis à 1 %).
        if (!hasShiftDown()) v = Math.round(v / 5F) * 5;
        v = clamp(v, 0, 100);
        if (v != slider[0]) {
            slider[0] = v;
            dirty = true;
        }
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (slider != null) {
            dragSlider(mx);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (slider != null) {
            slider = null;
            return true;
        }
        return super.mouseReleased(mx, my, button);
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

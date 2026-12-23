package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Fenêtre de choix d'un item, posée par-dessus un menu : recherche, grille (items du mod d'abord), un clic choisit et ferme. */
final class ItemPicker {
    private static final int CELL = 22;

    private final ModernField search = new ModernField(32, "Rechercher", c -> true);
    private Consumer<String> choose = null;
    private String query = null;
    private List<ItemStack> list = List.of();
    private int scroll = 0, max = 0;
    private int x, y, w, h, gx, gy, cols, closeX, closeW;

    boolean open() {
        return choose != null;
    }

    /** Ouvre la fenêtre ; {@code choose} reçoit l'identifiant de l'item cliqué. */
    void show(Consumer<String> choose) {
        this.choose = choose;
        query = null;
        scroll = 0;
        search.setValue("");
        search.focused = true;
    }

    static ItemStack stack(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }

    private void filter() {
        String q = search.value().toLowerCase(Locale.ROOT).strip();
        if (q.equals(query)) return;
        query = q;
        List<ItemStack> mod = new ArrayList<>(), other = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
            ItemStack stack = new ItemStack(item);
            if (!q.isEmpty() && !stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(q) && !rl.getPath().contains(q)) continue;
            (rl.getNamespace().equals(PandoraMC.MODID) ? mod : other).add(stack);
        }
        mod.addAll(other);
        list = mod;
    }

    void render(GuiGraphics g, Font font, int width, int height, int mx, int my, String title) {
        filter();
        w = Math.min(width - 40, 300);
        h = Math.min(height - 30, 220);
        x = (width - w) / 2;
        y = (height - h) / 2;
        cols = (w - 12) / CELL;
        gx = x + (w - cols * CELL) / 2;
        gy = y + 30;
        int view = y + h - 4 - gy;
        max = Math.max(0, (list.size() + cols - 1) / cols * CELL - view);
        scroll = Math.clamp(scroll, 0, max);

        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(0, 0, width, height, 0x80000000);
        Ui.smoothRound(g, x, y, w, h, 8, 0xF61B1D22);
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, title, w - 170)), x + 8, y + 8, Ui.TEXT, false);
        Component close = Ui.modernBold("Fermer");
        closeW = font.width(close) + 18;
        closeX = x + w - closeW - 6;
        Ui.smoothRound(g, closeX - 96, y + 5, 90, 16, 5, 0x1FFFFFFF);
        search.render(g, font, closeX - 90, y + 8, 78, Ui.TEXT, false);
        Ui.smoothRound(g, closeX, y + 5, closeW, 16, 6, 0xFFE6E6E6);
        g.drawString(font, close, closeX + 9, y + 8, 0xFF111111, false);
        g.fill(x, y + 25, x + w, y + 26, 0x18FFFFFF);

        int over = at(mx, my);
        g.enableScissor(x, gy, x + w, gy + view);
        for (int i = scroll / CELL * cols; i < list.size(); i++) {
            int cx = gx + i % cols * CELL, cy = gy + i / cols * CELL - scroll;
            if (cy > gy + view) break;
            Ui.smoothRound(g, cx, cy, CELL - 2, CELL - 2, 4, i == over ? 0x22FFFFFF : 0x0EFFFFFF);
            g.renderItem(list.get(i), cx + 2, cy + 2);
        }
        g.disableScissor();
        if (list.isEmpty()) g.drawCenteredString(font, Ui.modern("Rien ne correspond"), x + w / 2, gy + 20, 0xFF8E9298);
        if (over >= 0) g.renderTooltip(font, list.get(over), mx, my);
        g.pose().popPose();
    }

    /** Numéro de l'item sous la souris, -1 sinon. */
    private int at(double mx, double my) {
        if (my < gy || my >= y + h - 4 || mx < gx || mx >= gx + cols * CELL) return -1;
        int i = (int) (my - gy + scroll) / CELL * cols + (int) (mx - gx) / CELL;
        return i < list.size() ? i : -1;
    }

    /** Un clic à côté ferme ; renvoie vrai quand il a servi à quelque chose. */
    boolean click(double mx, double my) {
        int i = at(mx, my);
        if (i >= 0) {
            Consumer<String> c = choose;
            choose = null;
            c.accept(BuiltInRegistries.ITEM.getKey(list.get(i).getItem()).toString());
            return true;
        }
        if (SystemsScreen.in(mx, my, x, y, w, h) && !SystemsScreen.in(mx, my, closeX, y + 5, closeW, 16)) return false;
        choose = null;
        return true;
    }

    void scroll(double by) {
        scroll = Math.clamp(scroll - Math.round(by * 18), 0, max);
    }

    boolean key(int key) {
        if (key == 256) choose = null;
        else {
            search.focused = true;
            search.keyPressed(key);
        }
        return true;
    }

    boolean type(char c) {
        if (search.charTyped(c)) scroll = 0;
        return true;
    }
}

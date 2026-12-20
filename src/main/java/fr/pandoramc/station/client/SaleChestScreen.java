package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.money.Money;
import fr.pandoramc.station.MerchantNpc;
import fr.pandoramc.station.MerchantSettings;
import fr.pandoramc.station.SaleChestMenu;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Coffre de vente d'un PNJ de faction, dans le style épuré des menus PandoraMC : à gauche le double coffre (9×6)
 * puis l'inventaire RP du joueur ; à droite les bénéfices (retirer en poche ou en banque) et la liste des items
 * repérés dans le coffre, chacun avec son prix à l'unité (clic sur une ligne pour le changer).
 */
public class SaleChestScreen extends AbstractContainerScreen<SaleChestMenu> {
    private static final int PAD = 8;
    private static final int BOX = 18;
    private static final int PITCH = 20;
    private static final int LEFT_W = PAD * 2 + 9 * PITCH - 2;
    private static final int SIDE_W = 156;
    private static final int W = LEFT_W + SIDE_W;
    private static final int CHEST_Y = 36;
    /** Frigo : titre (état + bouton marche/arrêt) puis une rangée de 9 cases sous le coffre. */
    private static final int FRIDGE_HEAD_Y = CHEST_Y + 6 * PITCH + 8;
    private static final int FRIDGE_Y = FRIDGE_HEAD_Y + 15;
    private static final int LINE_Y = FRIDGE_Y + PITCH + 6;
    private static final int ICE = 0xFF7CC7FF;
    private static final int ROW_H = 24;
    private static final int OFF = -10000;
    private static final int SOFT = 0xFFB4B8BF;
    private static final int AMBER = 0xFFF5A524;

    private final Player player;
    private int places = -1;
    private int bagY, rowsY;
    private float listScroll = 0;
    /** Ligne choisie (prix en cours de saisie), sinon -1 ; l'item choisi reste le même si la liste bouge. */
    private ItemStack editing = ItemStack.EMPTY;
    /** Items demandés en troc pour l'item choisi (modifiés ici puis envoyés au serveur). */
    private final List<ItemStack> editTroc = new ArrayList<>();
    private final ModernField priceField = new ModernField(12, "Prix à l'unité ($)", c -> Character.isDigit(c) || c == ',' || c == '.');
    private long errorAt = 0;
    private final long openedAt = Util.getMillis();

    public SaleChestScreen(SaleChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.player = inventory.player;
        this.imageWidth = W;
        priceField.onEnter = this::applyPrice;
    }

    @Override
    protected void init() {
        layout();
        super.init();
        topPos = Math.max(2, (height - imageHeight) / 2);
    }

    /** Place des cases : coffre en 9×6, puis la rangée, le sac (s'il y en a un) et la barre rapide. */
    private void layout() {
        places = Equipment.bagPlaces(player);
        bagY = LINE_Y + 18;
        rowsY = places > 0 ? bagY + PITCH + 6 : LINE_Y + 8;
        imageHeight = Math.max(rowsY + PITCH + 4 + PITCH + PAD, 230);
        for (Slot slot : menu.slots) {
            int i = slot.index;
            int bx = OFF;
            int by = OFF;
            if (i < SaleChestMenu.SIZE) {
                bx = PAD + (i % 9) * PITCH;
                by = CHEST_Y + (i / 9) * PITCH;
            } else if (i < SaleChestMenu.PLAYER_START) {
                bx = PAD + (i - SaleChestMenu.SIZE) * PITCH;
                by = FRIDGE_Y;
            } else if (i < SaleChestMenu.PLAYER_START + 27) {
                int inv = i - SaleChestMenu.PLAYER_START + 9;
                if (inv <= 17) {
                    bx = PAD + (inv - 9) * PITCH;
                    by = rowsY;
                } else if (inv <= 25 && places > 0) {
                    bx = PAD + (inv - 18) * PITCH;
                    by = bagY;
                }
            } else {
                bx = PAD + (i - SaleChestMenu.PLAYER_START - 27) * PITCH;
                by = rowsY + PITCH + 4;
            }
            slot.x = bx == OFF ? OFF : bx + 1;
            slot.y = by == OFF ? OFF : by + 1;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (Equipment.bagPlaces(player) != places) {
            layout();
            topPos = Math.max(2, (height - imageHeight) / 2);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        int row = rowAt(mouseX, mouseY);
        if (row >= 0 && menu.getCarried().isEmpty()) {
            int ix = leftPos + LEFT_W + 8;
            if (mouseX < ix + 18) g.renderTooltip(font, menu.lots.get(row).item(), mouseX, mouseY);
        }
        int cell = trocCell(mouseX, mouseY);
        if (cell >= 0 && cell < editTroc.size() && menu.getCarried().isEmpty()) {
            g.renderTooltip(font, editTroc.get(cell), mouseX, mouseY);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x0 = leftPos;
        int y0 = topPos;
        Ui.smoothRound(g, x0 - 1, y0 - 1, imageWidth + 2, imageHeight + 2, 10, 0x30FFFFFF);
        Ui.smoothRound(g, x0, y0, imageWidth, imageHeight, 9, 0xB8121418);
        g.fill(x0 + LEFT_W, y0 + 8, x0 + LEFT_W + 1, y0 + imageHeight - 8, 0x16FFFFFF);

        // En-tête : nom du PNJ, puis « Coffre de vente · faction ».
        g.drawString(font, Ui.modernBold(title.getString()), x0 + PAD, y0 + 8, Ui.TEXT, false);
        String sub = "Coffre de vente" + (menu.faction.isEmpty() ? "" : " · " + menu.faction);
        g.drawString(font, fit(sub, LEFT_W - 2 * PAD), x0 + PAD, y0 + 20, SOFT, false);
        Ui.accent(g, x0 + PAD, y0 + 31, LEFT_W - 2 * PAD, openedAt);

        // Cadre enfoncé du coffre.
        Ui.smoothRound(g, x0 + PAD - 4, y0 + CHEST_Y - 4, 9 * PITCH + 6, 6 * PITCH + 6, 7, 0x59000000);
        g.fill(x0 + PAD, y0 + LINE_Y, x0 + LEFT_W - PAD, y0 + LINE_Y + 1, 0x1AFFFFFF);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + PAD, y0 + bagY - 10, Ui.MUTED, false);

        // Frigo : cadre bleuté, état et bouton marche/arrêt.
        boolean on = menu.fridgeOn(), power = menu.powered();
        Ui.smoothRound(g, x0 + PAD - 4, y0 + FRIDGE_Y - 4, 9 * PITCH + 6, PITCH + 6, 7, on ? 0x402A5A80 : 0x40000000);
        g.drawString(font, Ui.modernBold("Frigo"), x0 + PAD, y0 + FRIDGE_HEAD_Y, on ? ICE : SOFT, false);
        String state = !on ? "Éteint · rien ne peut y aller" : !power ? "Sans courant (générateur éteint)"
                : String.format(Locale.FRANCE, "En marche · %.1f L/h", MerchantSettings.chestLoad() / 10.0);
        int stateX = x0 + PAD + font.width(Ui.modernBold("Frigo")) + 6;
        int[] toggle = toggleBox();
        g.drawString(font, fit(state, toggle[0] - stateX - 4), stateX, y0 + FRIDGE_HEAD_Y, !on ? Ui.MUTED : !power ? 0xFFE57373 : Ui.GOOD, false);
        boolean overToggle = in(mouseX, mouseY, toggle[0], toggle[1], toggle[2], toggle[3]);
        Ui.smoothRound(g, toggle[0], toggle[1], toggle[2], toggle[3], 5, overToggle ? 0x40FFFFFF : on ? 0x2A7CC7FF : 0x1CFFFFFF);
        Component tl = Ui.modern(on ? "Éteindre" : "Allumer");
        g.drawString(font, tl, toggle[0] + (toggle[2] - font.width(tl)) / 2, toggle[1] + 2, Ui.TEXT, false);

        int selected = SaleChestMenu.PLAYER_START + 27 + player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive()) continue;
            boolean fridgeSlot = slot.index >= SaleChestMenu.SIZE && slot.index < SaleChestMenu.PLAYER_START;
            int color = slot.index == selected ? 0x30FFFFFF : fridgeSlot ? (on ? 0x267CC7FF : 0x08FFFFFF) : 0x12FFFFFF;
            Ui.smoothRound(g, x0 + slot.x - 1, y0 + slot.y - 1, BOX, BOX, 4, color);
        }
        drawSide(g, mouseX, mouseY);
    }

    // --- Panneau de droite : bénéfices et articles ------------------------------------------------

    /** Bouton « Allumer / Éteindre » du frigo : x, y, largeur, hauteur. */
    private int[] toggleBox() {
        int w = 52;
        return new int[] {leftPos + LEFT_W - PAD - w, topPos + FRIDGE_HEAD_Y - 2, w, 12};
    }

    private int sx() {
        return leftPos + LEFT_W + 8;
    }

    private int sw() {
        return SIDE_W - 16;
    }

    private int listTop() {
        return topPos + 86;
    }

    private int listBottom() {
        return topPos + imageHeight - (editing.isEmpty() ? 8 : 70);
    }

    private void drawSide(GuiGraphics g, int mx, int my) {
        int x = sx();
        int w = sw();
        int y = topPos + 8;
        g.drawString(font, Ui.modern("Bénéfices"), x, y, SOFT, false);
        g.drawString(font, Ui.modernBig(Money.format(menu.coffer)), x, y + 12, menu.coffer > 0 ? Ui.GOOD : Ui.TEXT, false);
        int half = (w - 4) / 2;
        pill(g, "En poche", x, y + 30, half, mx, my, menu.coffer > 0);
        pill(g, "En banque", x + half + 4, y + 30, w - half - 4, mx, my, menu.coffer > 0);
        g.fill(x, y + 52, x + w, y + 53, 0x16FFFFFF);
        g.drawString(font, Ui.modern("En vente"), x, y + 60, SOFT, false);
        Component hint = Ui.modern("clic = prix");
        g.drawString(font, hint, x + w - font.width(hint), y + 60, 0xFF6E727A, false);

        int top = listTop();
        int bottom = listBottom();
        int total = menu.lots.size() * ROW_H;
        listScroll = Math.clamp(listScroll, 0, Math.max(0, total - (bottom - top)));
        if (menu.lots.isEmpty()) {
            g.drawString(font, fit("Dépose des items dans le coffre :", w), x, top + 4, 0xFF6E727A, false);
            g.drawString(font, fit("chacun pourra être mis en vente.", w), x, top + 15, 0xFF6E727A, false);
        }
        g.enableScissor(x - 2, top, x + w + 2, bottom);
        for (int i = 0; i < menu.lots.size(); i++) {
            int ry = top + i * ROW_H - Math.round(listScroll);
            if (ry + ROW_H < top || ry > bottom) continue;
            MerchantNpc.Lot lot = menu.lots.get(i);
            long price = i < menu.prices.size() ? menu.prices.get(i) : 0;
            boolean hasTroc = i < menu.trocs.size() && !menu.trocs.get(i).isEmpty();
            boolean sold = price > 0 || hasTroc;
            boolean chosen = !editing.isEmpty() && StationRecipe.same(editing, lot.item());
            boolean hovered = mx >= x && mx < x + w && my >= Math.max(ry, top) && my < Math.min(ry + ROW_H - 2, bottom);
            Ui.smoothRound(g, x, ry, w, ROW_H - 2, 5, chosen ? 0x34FFFFFF : hovered ? 0x22FFFFFF : 0x0EFFFFFF);
            g.renderItem(lot.item(), x + 3, ry + 3);
            String label = price > 0 ? Money.format(price) + (hasTroc ? " / troc" : "") : hasTroc ? "Troc" : "Prix ?";
            Component p = Ui.modernBold(label);
            int pw = font.width(p) + 10;
            Ui.smoothRound(g, x + w - pw - 3, ry + 5, pw, 12, 4, sold ? 0x2A7BD88F : 0x2AF5A524);
            g.drawString(font, p, x + w - pw + 2, ry + 7, sold ? Ui.GOOD : AMBER, false);
            int tw = w - 26 - pw - 6;
            g.drawString(font, fit(lot.item().getHoverName().getString(), tw), x + 23, ry + 3, Ui.TEXT, false);
            g.drawString(font, Ui.modern("× " + lot.count() + (sold ? "" : " · pas en vente")), x + 23, ry + 12, Ui.MUTED, false);
        }
        g.disableScissor();

        // Saisie du prix de l'item choisi.
        if (!editing.isEmpty()) {
            // Troc : items demandés en échange (poser un item tenu sur « + », clic main vide = retirer, clic droit = −1).
            int ty = topPos + imageHeight - 64;
            g.drawString(font, Ui.modern("Troc · items demandés"), x, ty, SOFT, false);
            int cy = ty + 11;
            for (int k = 0; k <= editTroc.size() && k < MerchantNpc.MAX_TROC; k++) {
                int cx = x + k * 21;
                boolean over = in(mx, my, cx, cy, 19, 19);
                Ui.smoothRound(g, cx, cy, 19, 19, 4, over ? 0x34FFFFFF : 0x16FFFFFF);
                if (k < editTroc.size()) {
                    g.renderItem(editTroc.get(k), cx + 1, cy + 1);
                    g.renderItemDecorations(font, editTroc.get(k), cx + 1, cy + 1);
                } else {
                    Ui.dashed(g, cx + 2, cy + 2, 15, 15, over ? 0x70FFFFFF : 0x40FFFFFF);
                    // Croix dessinée au pixel près, centrée dans la case de 19 px.
                    g.fill(cx + 5, cy + 9, cx + 14, cy + 10, SOFT);
                    g.fill(cx + 9, cy + 5, cx + 10, cy + 14, SOFT);
                }
            }
            int fy = topPos + imageHeight - 28;
            boolean error = Util.getMillis() - errorAt < 1200;
            int fw = w - 40;
            Ui.smoothRound(g, x, fy, fw, 18, 6, error ? 0xC0FF6B6B : priceField.focused ? 0x60FFFFFF : 0x26FFFFFF);
            Ui.smoothRound(g, x + 1, fy + 1, fw - 2, 16, 5, 0xFF1B1D22);
            priceField.render(g, font, x + 7, fy + 5, fw - 14, Ui.TEXT, false);
            pill(g, "OK", x + fw + 4, fy + 1, 36, mx, my, true);
        }
    }

    private void pill(GuiGraphics g, String label, int x, int y, int w, int mx, int my, boolean active) {
        boolean over = active && mx >= x && mx < x + w && my >= y && my < y + 16;
        Ui.smoothRound(g, x, y, w, 16, 6, !active ? 0x0CFFFFFF : over ? 0x40FFFFFF : 0x1CFFFFFF);
        Component c = Ui.modern(label);
        g.drawString(font, c, x + (w - font.width(c)) / 2, y + 4, active ? Ui.TEXT : 0xFF6E727A, false);
    }

    private Component fit(String text, int width) {
        if (font.width(Ui.modern(text)) <= width) return Ui.modern(text);
        String cut = text;
        while (!cut.isEmpty() && font.width(Ui.modern(cut + "…")) > width) cut = cut.substring(0, cut.length() - 1);
        return Ui.modern(cut.stripTrailing() + "…");
    }

    /** Case de troc sous la souris (taille de la liste = case « + »), sinon -1. */
    private int trocCell(double mx, double my) {
        if (editing.isEmpty()) return -1;
        int cy = topPos + imageHeight - 53;
        if (my < cy || my >= cy + 19) return -1;
        int k = (int) Math.floor((mx - sx()) / 21);
        if (k < 0 || k > editTroc.size() || k >= MerchantNpc.MAX_TROC || mx - sx() - k * 21 >= 19) return -1;
        return k;
    }

    private int rowAt(double mx, double my) {
        int x = sx();
        int top = listTop();
        if (mx < x || mx >= x + sw() || my < top || my >= listBottom()) return -1;
        int i = (int) ((my - top + listScroll) / ROW_H);
        return i >= 0 && i < menu.lots.size() ? i : -1;
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {}

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (slot.isHighlightable()) Ui.smoothRound(g, slot.x - 1, slot.y - 1, BOX, BOX, 4, 0x1CFFFFFF);
    }

    // --- Souris et clavier -------------------------------------------------------------------------

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int[] toggle = toggleBox();
        if (button == 0 && in(mouseX, mouseY, toggle[0], toggle[1], toggle[2], toggle[3])) {
            send(SaleChestMenu.ACTION_FRIDGE);
            return true;
        }
        int x = sx();
        int w = sw();
        int y = topPos + 8;
        int half = (w - 4) / 2;
        if (button == 0 && menu.coffer > 0 && in(mouseX, mouseY, x, y + 30, half, 16)) {
            send(SaleChestMenu.ACTION_TAKE_CASH);
            return true;
        }
        if (button == 0 && menu.coffer > 0 && in(mouseX, mouseY, x + half + 4, y + 30, w - half - 4, 16)) {
            send(SaleChestMenu.ACTION_TAKE_BANK);
            return true;
        }
        if (!editing.isEmpty()) {
            int fy = topPos + imageHeight - 28;
            int fw = w - 40;
            if (in(mouseX, mouseY, x, fy, fw, 18)) {
                priceField.focused = true;
                return true;
            }
            if (in(mouseX, mouseY, x + fw + 4, fy + 1, 36, 16)) {
                applyPrice();
                return true;
            }
        }
        int cell = trocCell(mouseX, mouseY);
        if (cell >= 0) {
            clickTroc(cell, button);
            return true;
        }
        int row = rowAt(mouseX, mouseY);
        if (row >= 0 && menu.getCarried().isEmpty()) {
            ItemStack item = menu.lots.get(row).item();
            if (!editing.isEmpty() && StationRecipe.same(editing, item)) {
                editing = ItemStack.EMPTY;
                priceField.focused = false;
            } else {
                editing = item.copy();
                editTroc.clear();
                if (row < menu.trocs.size()) for (ItemStack t : menu.trocs.get(row)) editTroc.add(t.copy());
                long price = row < menu.prices.size() ? menu.prices.get(row) : 0;
                priceField.setValue(priceText(price));
                priceField.focused = true;
            }
            clickSound();
            return true;
        }
        priceField.focused = false;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (in(mouseX, mouseY, sx(), listTop(), sw(), listBottom() - listTop())) {
            listScroll -= (float) scrollY * ROW_H;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (priceField.charTyped(c)) return true;
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (priceField.focused && keyCode == 256) {
            priceField.focused = false;
            editing = ItemStack.EMPTY;
            return true;
        }
        if (priceField.keyPressed(keyCode)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Envoie le prix tapé (vide ou 0 = retiré de la vente). */
    private void applyPrice() {
        if (editing.isEmpty()) return;
        long cents = Money.parse(priceField.value());
        if (cents < 0 || cents > StationRecipe.MAX_PRICE) {
            errorAt = Util.getMillis();
            return;
        }
        PacketDistributor.sendToServer(new SaleChestMenu.PricePayload(menu.containerId, editing.copy(), cents, editTroc.stream().map(ItemStack::copy).toList()));
        clickSound();
        editing = ItemStack.EMPTY;
        priceField.focused = false;
    }

    /** Clic sur une case de troc : poser l'item tenu, en ajouter, en enlever un, ou le retirer. */
    private void clickTroc(int cell, int button) {
        ItemStack carried = menu.getCarried();
        if (cell == editTroc.size()) {
            if (carried.isEmpty()) return;
            int same = -1;
            for (int k = 0; k < editTroc.size(); k++) if (StationRecipe.same(editTroc.get(k), carried)) same = k;
            int add = button == 1 ? 1 : carried.getCount();
            if (same >= 0) editTroc.get(same).setCount(Math.min(99, editTroc.get(same).getCount() + add));
            else editTroc.add(carried.copyWithCount(Math.min(99, add)));
        } else {
            ItemStack t = editTroc.get(cell);
            if (!carried.isEmpty() && StationRecipe.same(t, carried)) {
                t.setCount(Math.min(99, t.getCount() + (button == 1 ? 1 : carried.getCount())));
            } else if (!carried.isEmpty() && button == 0) {
                editTroc.set(cell, carried.copyWithCount(Math.min(99, carried.getCount())));
            } else if (button == 1 && t.getCount() > 1) {
                t.shrink(1);
            } else {
                editTroc.remove(cell);
            }
        }
        clickSound();
        // Le troc s'applique tout de suite, avec le prix déjà enregistré pour cet item.
        long price = 0;
        for (int i = 0; i < menu.lots.size(); i++) {
            if (StationRecipe.same(menu.lots.get(i).item(), editing) && i < menu.prices.size()) price = menu.prices.get(i);
        }
        PacketDistributor.sendToServer(new SaleChestMenu.PricePayload(menu.containerId, editing.copy(), price, editTroc.stream().map(ItemStack::copy).toList()));
    }

    private void send(int action) {
        clickSound();
        PacketDistributor.sendToServer(new SaleChestMenu.ActionPayload(menu.containerId, action));
    }

    private static String priceText(long cents) {
        if (cents == 0) return "";
        return cents % 100 == 0 ? Long.toString(cents / 100)
                : String.format(Locale.FRANCE, "%d,%02d", cents / 100, cents % 100);
    }

    private void clickSound() {
        if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}

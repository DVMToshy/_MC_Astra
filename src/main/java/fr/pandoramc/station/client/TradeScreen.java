package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.money.ClientMoney;
import fr.pandoramc.money.Money;
import fr.pandoramc.station.StationNetwork;
import fr.pandoramc.station.StationRecipe;
import fr.pandoramc.station.TradeMenu;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Boutique d'un PNJ, façon catalogue : les articles en cartes à gauche, la liste de
 * courses du joueur à droite, le choix Espèces (argent en poche), Carte bancaire
 * (argent en banque) ou Troc (des items à la place de l'argent, si le marchand l'accepte),
 * le total, puis « Valider l'achat ». Écran épuré et transparent,
 * en police moderne, sans l'inventaire du joueur.
 */
public class TradeScreen extends AbstractContainerScreen<TradeMenu> {
    private static final int W = 380;
    private static final int H = 216;
    private static final int HEADER_H = 40;

    // Catalogue : cartes de 66×74 sur 3 colonnes.
    private static final int CAT_X = 14;
    private static final int CAT_Y = 50;
    private static final int CAT_W = 210;
    private static final int CAT_H = H - CAT_Y - 10;
    private static final int COLS = 3;
    private static final int CARD_W = 66;
    private static final int CARD_H = 74;
    private static final int GAP = 6;

    // Liste de courses (colonne de droite, fond un peu plus sombre).
    private static final int SIDE_X = 236;
    private static final int CART_X = 246;
    private static final int CART_W = W - CART_X - 12;
    private static final int LINES_Y = 66;
    private static final int LINE_H = 22;
    private static final int ITEMS_Y = 126;   // items demandés en plus (rare)
    private static final int PAY_Y = 143;     // Espèces | Carte bancaire
    private static final int TOTAL_Y = 163;
    private static final int LEFT_Y = 176;
    private static final int BUY_Y = 189;
    private static final int BUY_H = 17;

    private static final int GREEN = 0xFF34C759;
    private static final int RED = 0xFFFF6B6B;
    private static final int SOFT = 0xFFA0A4AB;

    /** Moyen de paiement choisi (StationRecipe.PAY_…), gardé d'une ouverture à l'autre. */
    private static int pay = StationRecipe.PAY_CASH;

    /** Liste de courses : index de l'offre → quantité, dans l'ordre d'ajout. */
    private final Map<Integer, Integer> cart = new LinkedHashMap<>();
    private final Map<Integer, Long> addedAt = new HashMap<>();
    private final Map<Integer, Float> hoverAnim = new HashMap<>();
    private float scroll = 0;
    private float shownScroll = 0;
    private float cartScroll = 0;
    private float paySlide = -1F;
    private long openedAt;
    private long boughtAt = -10_000;

    public TradeScreen(TradeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = W;
        imageHeight = H;
    }

    @Override
    protected void init() {
        super.init();
        if (openedAt == 0) openedAt = Util.getMillis();
    }

    // --- Données ---------------------------------------------------------------------

    private List<Integer> offers() {
        List<Integer> list = new ArrayList<>();
        var recipes = menu.config().recipes;
        for (int i = 0; i < recipes.size(); i++) if (recipes.get(i).isUsable()) list.add(i);
        return list;
    }

    private StationRecipe recipe(int index) {
        var recipes = menu.config().recipes;
        return index >= 0 && index < recipes.size() ? recipes.get(index) : null;
    }

    /** Retire de la liste les offres qui n'existent plus (l'admin a pu les modifier). */
    private void pruneCart() {
        cart.keySet().removeIf(index -> recipe(index) == null || !recipe(index).isUsable());
    }

    private void add(int index, int qty) {
        int now = cart.getOrDefault(index, 0);
        int next = Math.clamp(now + qty, 0, TradeMenu.MAX_QTY);
        // PNJ d'une faction : pas plus que son stock.
        StationRecipe r = recipe(index);
        if (r != null && !menu.config().base.isEmpty()) next = Math.min(next, r.stock);
        if (next <= 0) {
            cart.remove(index);
            addedAt.remove(index);
        } else {
            if (now == 0) addedAt.put(index, Util.getMillis());
            cart.put(index, next);
        }
        boughtAt = -10_000;
    }

    /** Le marchand accepte le troc pour au moins un article. */
    private boolean hasTroc() {
        for (StationRecipe recipe : menu.config().recipes) if (recipe.isUsable() && recipe.hasTroc()) return true;
        return false;
    }

    /** Moyen de paiement en cours (Troc retombe sur Espèces si le marchand ne troque rien). */
    private int mode() {
        return pay == StationRecipe.PAY_TROC && !hasTroc() ? StationRecipe.PAY_CASH : pay;
    }

    private long balance() {
        return switch (mode()) {
            case StationRecipe.PAY_BANK -> ClientMoney.bank;
            case StationRecipe.PAY_TROC -> Long.MAX_VALUE;
            default -> ClientMoney.cash;
        };
    }

    /** Un article de la liste ne se troque pas (en mode Troc). */
    private boolean cartHasNoTroc() {
        if (mode() != StationRecipe.PAY_TROC) return false;
        for (int index : cart.keySet()) {
            StationRecipe recipe = recipe(index);
            if (recipe != null && !recipe.payableBy(StationRecipe.PAY_TROC)) return true;
        }
        return false;
    }

    private long totalPrice() {
        long total = 0;
        for (var entry : cart.entrySet()) {
            StationRecipe recipe = recipe(entry.getKey());
            if (recipe != null && recipe.payableBy(mode())) total += recipe.priceFor(mode()) * entry.getValue();
        }
        return total;
    }

    /** Items demandés en plus de l'argent (rare) : l'item, la quantité et ce que le joueur a. */
    private record Cost(ItemStack item, int need, int have) {
        boolean missing() {
            return have < need;
        }
    }

    private List<Cost> itemCosts() {
        List<ItemStack> kinds = new ArrayList<>();
        List<Integer> needs = new ArrayList<>();
        for (var entry : cart.entrySet()) {
            StationRecipe recipe = recipe(entry.getKey());
            if (recipe == null) continue;
            if (!recipe.payableBy(mode())) continue;
            for (ItemStack input : recipe.itemsFor(mode())) {
                if (input.isEmpty()) continue;
                int found = -1;
                for (int k = 0; k < kinds.size(); k++) if (StationRecipe.same(kinds.get(k), input)) found = k;
                int amount = input.getCount() * entry.getValue();
                if (found < 0) {
                    kinds.add(input);
                    needs.add(amount);
                } else {
                    needs.set(found, needs.get(found) + amount);
                }
            }
        }
        List<Cost> costs = new ArrayList<>();
        for (int k = 0; k < kinds.size(); k++) {
            int have = 0;
            for (ItemStack stack : menu.playerInventory.items) {
                if (!stack.isEmpty() && StationRecipe.same(stack, kinds.get(k))) have += stack.getCount();
            }
            costs.add(new Cost(kinds.get(k), needs.get(k), have));
        }
        return costs;
    }

    private boolean canValidate(long total, List<Cost> costs) {
        if (cart.isEmpty() || total > balance() || cartHasNoTroc()) return false;
        for (Cost cost : costs) if (cost.missing()) return false;
        return menu.cartFits(cart, mode());
    }

    private void validate() {
        if (!canValidate(totalPrice(), itemCosts())) return;
        for (var entry : cart.entrySet()) {
            PacketDistributor.sendToServer(new StationNetwork.MenuActionPayload(menu.containerId,
                    TradeMenu.buttonId(entry.getKey(), entry.getValue(), mode())));
        }
        cart.clear();
        addedAt.clear();
        cartScroll = 0;
        boughtAt = Util.getMillis();
        clickSound();
    }

    // --- Disposition ----------------------------------------------------------------------

    private int rows(int count) {
        return (count + COLS - 1) / COLS;
    }

    private int maxScroll(int count) {
        return Math.max(0, rows(count) * (CARD_H + GAP) - GAP - CAT_H);
    }

    /** Carte sous la souris : position dans la liste des offres, ou -1. */
    private int hoveredCard(double mouseX, double mouseY, List<Integer> offers) {
        int x = (int) mouseX - leftPos - CAT_X;
        int y = (int) mouseY - topPos - CAT_Y;
        if (x < 0 || x >= CAT_W || y < 0 || y >= CAT_H) return -1;
        y += Math.round(shownScroll);
        int col = x / (CARD_W + GAP);
        int row = y / (CARD_H + GAP);
        if (x % (CARD_W + GAP) >= CARD_W || y % (CARD_H + GAP) >= CARD_H || col >= COLS) return -1;
        int i = row * COLS + col;
        return i < offers.size() ? i : -1;
    }

    private int linesBottom() {
        return itemCosts().isEmpty() ? PAY_Y - 6 : ITEMS_Y - 4;
    }

    /** Ligne de la liste de courses sous la souris, ou -1. */
    private int hoveredLine(double mouseX, double mouseY) {
        int x = (int) mouseX - leftPos - CART_X;
        int y = (int) mouseY - topPos - LINES_Y;
        if (x < 0 || x >= CART_W || y < 0 || y >= linesBottom() - LINES_Y) return -1;
        int i = (y + Math.round(cartScroll)) / (LINE_H + 2);
        return i < cart.size() ? i : -1;
    }

    private boolean isOver(double mouseX, double mouseY, int x, int y, int w, int h) {
        double rx = mouseX - leftPos - x;
        double ry = mouseY - topPos - y;
        return rx >= 0 && rx < w && ry >= 0 && ry < h;
    }

    // --- Dessin ---------------------------------------------------------------------------

    /**
     * Pas de voile noir ni de flou : on voit le monde derrière la boutique.
     * (Minecraft dessine le fond du menu, renderBg, depuis cette méthode : on le garde.)
     */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        pruneCart();
        int x0 = leftPos;
        int y0 = topPos;
        // Fond transparent aux coins arrondis, liseré très discret.
        Ui.smoothRound(g, x0 - 1, y0 - 1, W + 2, H + 2, 10, 0x30FFFFFF);
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xB0121418);
        g.fill(x0, y0 + HEADER_H, x0 + W, y0 + HEADER_H + 1, 0x16FFFFFF);
        // Colonne de la liste de courses, un peu plus sombre.
        g.fill(x0 + SIDE_X, y0 + HEADER_H + 1, x0 + W - 9, y0 + H, 0x30000000);
        g.fill(x0 + W - 9, y0 + HEADER_H + 1, x0 + W, y0 + H - 9, 0x30000000);
        g.fill(x0 + SIDE_X, y0 + HEADER_H + 1, x0 + SIDE_X + 1, y0 + H, 0x16FFFFFF);
        drawHeader(g);
        drawCatalogue(g, mouseX, mouseY);
        drawCart(g, mouseX, mouseY);
    }

    private void drawHeader(GuiGraphics g) {
        int x0 = leftPos;
        int y0 = topPos;
        g.drawString(font, Ui.modernTitle(title.getString()), x0 + 15, y0 + 9, Ui.TEXT, false);
        int count = offers().size();
        g.drawString(font, Ui.modern("Catalogue · " + count + (count > 1 ? " articles" : " article")),
                x0 + 15, y0 + 24, SOFT, false);
        // Soldes : en banque (à droite) puis en poche.
        int right = x0 + W - 12;
        right = drawBalance(g, right, y0 + 8, "En banque", ClientMoney.bank, Ui.ICON_BANK) - 5;
        right = drawBalance(g, right, y0 + 8, "En poche", ClientMoney.cash, Ui.ICON_WALLET) - 5;
        // PNJ de faction : bouton « Coffre » (coffre de vente : ses membres y déposent ce qu'il vend).
        reserveBox = null;
        if (!menu.config().base.isEmpty()) {
            Component r = Ui.modernBold("Coffre");
            int w = font.width(r) + 16;
            reserveBox = new int[] {right - w, y0 + 8, w, 25};
            boolean over = overAbs(lastMouseX, lastMouseY, reserveBox);
            Ui.smoothRound(g, right - w, y0 + 8, w, 25, 6, over ? 0x40FFFFFF : 0x1CFFFFFF);
            g.drawString(font, r, right - w + 8, y0 + 16, Ui.TEXT, false);
        }
    }

    /** Place du bouton « Réserve » (null si absent) et dernière position de la souris. */
    private int[] reserveBox;
    private double lastMouseX, lastMouseY;

    private static boolean overAbs(double mx, double my, int[] r) {
        return r != null && mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    /** Pastille de solde finissant en {@code right}. Renvoie son bord gauche. */
    private int drawBalance(GuiGraphics g, int right, int y, String label, long cents,
                            net.minecraft.resources.ResourceLocation icon) {
        Component name = Ui.modern(label);
        Component amount = Ui.modernBold(Money.format(cents));
        int w = 23 + Math.max(font.width(name), font.width(amount)) + 9;
        int x = right - w;
        Ui.smoothRound(g, x, y, w, 25, 6, 0x1CFFFFFF);
        Ui.icon(g, icon, x + 6, y + 6, 13);
        g.drawString(font, name, x + 23, y + 4, SOFT, false);
        g.drawString(font, amount, x + 23, y + 13, Ui.TEXT, false);
        return x;
    }

    /** Pièce verte avec un « $ ». */
    private static void drawCoin(GuiGraphics g, int x, int y, int size) {
        Ui.icon(g, Ui.ICON_COIN, x, y, size);
    }

    private void drawCatalogue(GuiGraphics g, int mouseX, int mouseY) {
        List<Integer> offers = offers();
        int max = maxScroll(offers.size());
        scroll = Math.clamp(scroll, 0, max);
        shownScroll += (scroll - shownScroll) * 0.4F;
        if (Math.abs(scroll - shownScroll) < 0.5F) shownScroll = scroll;

        int ax = leftPos + CAT_X;
        int ay = topPos + CAT_Y;
        if (offers.isEmpty()) {
            g.drawString(font, Ui.modern("Rien à vendre pour le moment."), ax + 2, ay + 1, SOFT, false);
            return;
        }
        int hovered = hoveredCard(mouseX, mouseY, offers);
        g.enableScissor(ax, ay - 3, ax + CAT_W, ay + CAT_H);
        for (int i = 0; i < offers.size(); i++) {
            int index = offers.get(i);
            // Petite apparition en cascade à l'ouverture, léger soulèvement au survol.
            float appear = Math.clamp((Util.getMillis() - openedAt - i * 35L) / 220F, 0F, 1F);
            float h = hoverAnim.getOrDefault(index, 0F);
            h += ((i == hovered ? 1F : 0F) - h) * 0.3F;
            hoverAnim.put(index, h);
            int lift = Math.round(h * 2 + (1F - appear) * 6);
            int cx = ax + (i % COLS) * (CARD_W + GAP);
            int cy = ay + (i / COLS) * (CARD_H + GAP) - Math.round(shownScroll) - lift;
            if (cy + CARD_H < ay - 4 || cy > ay + CAT_H) continue;
            drawCard(g, index, recipe(index), cx, cy, h, appear);
        }
        g.disableScissor();

        if (max > 0) {
            int total = rows(offers.size()) * (CARD_H + GAP) - GAP;
            int barH = Math.max(12, CAT_H * CAT_H / total);
            int barY = ay + Math.round((CAT_H - barH) * shownScroll / max);
            Ui.smoothRound(g, ax + CAT_W + 3, barY, 2, barH, 1, 0x70FFFFFF);
        }
    }

    private void drawCard(GuiGraphics g, int index, StationRecipe recipe, int x, int y, float hover, float appear) {
        Ui.smoothRound(g, x, y, CARD_W, CARD_H, 7, Ui.alpha(0xFFFFFF, (0.07F + 0.09F * hover) * appear));
        Integer inCart = cart.get(index);
        if (inCart != null) {
            Component badge = Ui.modernBold("×" + inCart);
            int bw = font.width(badge) + 8;
            Ui.smoothRound(g, x + CARD_W - bw - 4, y + 4, bw, 10, 5, GREEN);
            g.drawString(font, badge, x + CARD_W - bw, y + 4, 0xFFFFFFFF, false);
        }
        // PNJ d'une faction : stock restant, en petit dans le coin (l'article épuisé est grisé, voir plus bas).
        boolean soldOut = !menu.config().base.isEmpty() && recipe.stock <= 0;
        if (!menu.config().base.isEmpty() && !soldOut) {
            g.pose().pushPose();
            g.pose().translate(x + 6, y + 5, 0);
            g.pose().scale(0.6F, 0.6F, 1F);
            g.drawString(font, Ui.modern("Stock " + recipe.stock), 0, 0, SOFT, false);
            g.pose().popPose();
        }
        // Article vendu, agrandi (le premier, + indicateur s'il y en a plusieurs).
        ItemStack shown = recipe.outputs.get(0);
        int ix = x + (CARD_W - 24) / 2;
        g.pose().pushPose();
        g.pose().translate(ix, y + 9, 0);
        g.pose().scale(1.5F, 1.5F, 1.5F);
        g.renderItem(shown, 0, 0);
        g.renderItemDecorations(font, shown, 0, 0);
        g.pose().popPose();
        if (recipe.outputs.size() > 1) {
            g.drawString(font, Ui.modern("+" + (recipe.outputs.size() - 1)), ix + 27, y + 12, SOFT, false);
        }
        // Nom sur deux lignes au plus.
        List<FormattedCharSequence> lines = font.split(Ui.modern(shown.getHoverName().getString()), CARD_W - 8);
        for (int k = 0; k < Math.min(2, lines.size()); k++) {
            FormattedCharSequence line = lines.get(k);
            g.drawString(font, line, x + (CARD_W - font.width(line)) / 2, y + 37 + k * 8, Ui.TEXT, false);
        }
        // Épuisé : carte grisée, « Épuisé » à la place du prix.
        if (soldOut) {
            Ui.smoothRound(g, x, y, CARD_W, CARD_H, 7, 0x88000000);
            Component out = Ui.modernBold("Épuisé");
            g.drawString(font, out, x + (CARD_W - font.width(out)) / 2, y + CARD_H - 15, 0xFFFF6B5E, false);
            return;
        }
        // Troc accepté : petite pastille dans le coin.
        if (recipe.hasTroc()) {
            Component tag = Ui.modernBold("Troc");
            int tw = font.width(tag) + 8;
            int ty = menu.config().base.isEmpty() ? y + 4 : y + 13; // sous « Stock » pour un PNJ de faction
            Ui.smoothRound(g, x + 4, ty, tw, 10, 5, 0xC0C08A3E);
            g.drawString(font, tag, x + 8, ty + 1, 0xFFFFFFFF, false);
        }
        // Prix : pièce $ + montant, et les items demandés (en plus, ou « ou » en troc).
        int py = y + CARD_H - 15;
        boolean items = !recipe.inputs.isEmpty();
        Component price = recipe.price > 0 ? Ui.modernBold(Money.format(recipe.price))
                : items ? Component.empty() : Ui.modernBold("Gratuit");
        Component or = recipe.hasTroc() && recipe.price > 0 ? Ui.modern("ou") : null;
        int shownItems = Math.min(or != null ? 1 : 2, recipe.inputs.size());
        int pw = (recipe.price > 0 ? 11 : 0) + font.width(price) + (items ? 3 + shownItems * 11 : 0)
                + (or != null ? font.width(or) + 3 : 0);
        int px = x + (CARD_W - pw) / 2;
        if (recipe.price > 0) {
            drawCoin(g, px, py + 1, 9);
            px += 11;
        }
        g.drawString(font, price, px, py, recipe.price > 0 || items ? Ui.TEXT : GREEN, false);
        px += font.width(price) + (recipe.price > 0 ? 3 : 0);
        if (or != null) {
            g.drawString(font, or, px, py, SOFT, false);
            px += font.width(or) + 3;
        }
        for (int k = 0; k < shownItems; k++) {
            g.pose().pushPose();
            g.pose().translate(px + k * 11, py, 0);
            g.pose().scale(0.65F, 0.65F, 0.65F);
            g.renderItem(recipe.inputs.get(k), 0, 0);
            g.pose().popPose();
        }
    }

    private void drawCart(GuiGraphics g, int mouseX, int mouseY) {
        int x = leftPos + CART_X;
        int top = topPos + LINES_Y;
        int bottom = topPos + linesBottom();
        g.drawString(font, Ui.modernBig("Liste de courses"), x, topPos + 50, Ui.TEXT, false);
        if (!cart.isEmpty()) {
            Component clear = Ui.modern("Vider");
            boolean over = isOver(mouseX, mouseY, CART_X + CART_W - font.width(clear) - 2, 48, font.width(clear) + 4, 12);
            g.drawString(font, clear, x + CART_W - font.width(clear), topPos + 51, over ? Ui.TEXT : SOFT, false);
        }

        int maxCart = Math.max(0, cart.size() * (LINE_H + 2) - 2 - (bottom - top));
        cartScroll = Math.clamp(cartScroll, 0, maxCart);
        int hovered = hoveredLine(mouseX, mouseY);
        g.enableScissor(x, top, x + CART_W, bottom);
        int i = 0;
        for (var entry : cart.entrySet()) {
            int index = entry.getKey();
            StationRecipe recipe = recipe(index);
            int ly = top + i * (LINE_H + 2) - Math.round(cartScroll);
            float slide = Math.clamp((Util.getMillis() - addedAt.getOrDefault(index, 0L)) / 180F, 0F, 1F);
            int lx = x + Math.round((1F - slide) * 12);
            Ui.smoothRound(g, lx, ly, CART_W, LINE_H, 5, Ui.alpha(0xFFFFFF, (i == hovered ? 0.11F : 0.07F) * slide));
            ItemStack shown = recipe.outputs.get(0);
            g.renderItem(shown, lx + 3, ly + 3);
            Component qty = Ui.modernBold(Integer.toString(entry.getValue()));
            int plusX = lx + CART_W - 14;
            int qtyW = Math.max(10, font.width(qty) + 4);
            int minusX = plusX - qtyW - 11;
            int textW = minusX - lx - 26;
            g.drawString(font, fit(shown.getHoverName().getString(), textW), lx + 23, ly + 3, Ui.TEXT, false);
            String subText;
            int subColor = SOFT;
            if (!recipe.payableBy(mode())) {
                subText = "Pas de troc";
                subColor = RED;
            } else if (mode() == StationRecipe.PAY_TROC) {
                subText = "Troc";
            } else {
                long sub = recipe.priceFor(mode()) * entry.getValue();
                subText = sub > 0 ? Money.format(sub) : "Gratuit";
            }
            g.drawString(font, Ui.modern(subText), lx + 23, ly + 11, subColor, false);
            roundButton(g, minusX, ly + 5, "−", mouseX, mouseY);
            g.drawString(font, qty, minusX + 11 + (qtyW - font.width(qty)) / 2, ly + 6, Ui.TEXT, false);
            roundButton(g, plusX, ly + 5, "+", mouseX, mouseY);
            i++;
        }
        g.disableScissor();
        if (cart.isEmpty()) {
            List<FormattedCharSequence> lines = font.split(
                    Ui.modern("Ta liste est vide. Choisis des articles dans le catalogue."), CART_W - 2);
            for (int k = 0; k < lines.size(); k++) g.drawString(font, lines.get(k), x, top + 3 + k * 9, SOFT, false);
        }
        if (maxCart > 0) {
            int areaH = bottom - top;
            int barH = Math.max(10, areaH * areaH / (cart.size() * (LINE_H + 2)));
            int barY = top + Math.round((areaH - barH) * cartScroll / maxCart);
            Ui.smoothRound(g, x + CART_W + 3, barY, 2, barH, 1, 0x80FFFFFF);
        }

        // Items demandés en plus de l'argent (si une offre en demande).
        List<Cost> costs = itemCosts();
        if (!costs.isEmpty()) {
            g.drawString(font, Ui.modern("Items"), x, topPos + ITEMS_Y + 1, SOFT, false);
            int tx = x + CART_W;
            for (int k = costs.size() - 1; k >= 0; k--) {
                Cost cost = costs.get(k);
                Component label = Ui.modern(cost.need() + "/" + cost.have());
                int w = 14 + font.width(label) + 5;
                if (tx - w < x + 28) {
                    g.drawString(font, Ui.modern("…"), tx - 6, topPos + ITEMS_Y + 1, SOFT, false);
                    break;
                }
                tx -= w;
                g.pose().pushPose();
                g.pose().translate(tx, topPos + ITEMS_Y, 0);
                g.pose().scale(0.75F, 0.75F, 0.75F);
                g.renderItem(cost.item().copyWithCount(1), 0, 0);
                g.pose().popPose();
                g.drawString(font, label, tx + 14, topPos + ITEMS_Y + 1, cost.missing() ? RED : Ui.TEXT, false);
            }
        }

        // Moyen de paiement : Espèces | Carte (| Troc) (pastille qui glisse).
        int py = topPos + PAY_Y;
        int mode = mode();
        String[] labels = hasTroc() ? new String[] {"Espèces", "Carte", "Troc"} : new String[] {"Espèces", "Carte bancaire"};
        Ui.smoothRound(g, x, py, CART_W, 15, 6, 0x18FFFFFF);
        if (paySlide < 0) paySlide = mode;
        paySlide += (mode - paySlide) * 0.35F;
        int part = (CART_W - 4) / labels.length;
        Ui.smoothRound(g, x + 2 + Math.round(paySlide * part), py + 2, part, 11, 5, 0x3AFFFFFF);
        for (int k = 0; k < labels.length; k++) {
            Component c = Ui.modern(labels[k]);
            g.drawString(font, c, x + 2 + k * part + (part - font.width(c)) / 2, py + 3, k == mode ? Ui.TEXT : SOFT, false);
        }

        // Total et reste (en troc : rien à payer en argent, les items sont listés au-dessus).
        long total = totalPrice();
        long balance = balance();
        boolean troc = mode == StationRecipe.PAY_TROC;
        boolean short_ = total > balance;
        if (troc) {
            g.drawString(font, Ui.modern("Total"), x, topPos + TOTAL_Y + 1, SOFT, false);
            Component totalText = Ui.modernBig("Troc");
            g.drawString(font, totalText, x + CART_W - font.width(totalText), topPos + TOTAL_Y, Ui.TEXT, false);
            g.drawString(font, Ui.modern("Payé en items"), x, topPos + LEFT_Y, SOFT, false);
        } else {
            g.drawString(font, Ui.modern("Total"), x, topPos + TOTAL_Y + 1, SOFT, false);
            Component totalText = Ui.modernBig(Money.format(total));
            g.drawString(font, totalText, x + CART_W - font.width(totalText), topPos + TOTAL_Y, short_ ? RED : Ui.TEXT, false);
            boolean bank = mode == StationRecipe.PAY_BANK;
            g.drawString(font, Ui.modern(bank ? "Reste en banque" : "Reste en poche"), x, topPos + LEFT_Y, SOFT, false);
            Component left = Ui.modern(Money.format(balance - total));
            g.drawString(font, left, x + CART_W - font.width(left), topPos + LEFT_Y, short_ ? RED : SOFT, false);
        }

        // Bouton « Valider l'achat ».
        boolean ok = canValidate(total, costs);
        boolean justBought = Util.getMillis() - boughtAt < 1500;
        boolean over = isOver(mouseX, mouseY, CART_X, BUY_Y, CART_W, BUY_H);
        int color = justBought ? 0x6034C759 : ok ? (over ? 0xFF46D36A : GREEN) : 0x1CFFFFFF;
        int by = topPos + BUY_Y;
        Ui.smoothRound(g, x, by, CART_W, BUY_H, 6, color);
        String label;
        if (justBought) label = troc ? "Troc effectué" : "Achat effectué";
        else if (cartHasNoTroc()) label = "Article sans troc";
        else if (short_) label = mode == StationRecipe.PAY_BANK ? "Pas assez en banque" : "Pas assez en poche";
        else if (costs.stream().anyMatch(Cost::missing)) label = "Il manque des items";
        else if (!cart.isEmpty() && !menu.cartFits(cart, mode)) label = "Inventaire plein";
        else label = troc ? "Valider le troc" : "Valider l'achat";
        Component buy = Ui.modernBig(label);
        g.drawString(font, buy, x + (CART_W - font.width(buy)) / 2, by + 3,
                ok || justBought ? 0xFFFFFFFF : SOFT, false);
    }

    private void roundButton(GuiGraphics g, int x, int y, String text, int mouseX, int mouseY) {
        boolean over = mouseX >= x && mouseX < x + 11 && mouseY >= y && mouseY < y + 11;
        Ui.smoothRound(g, x, y, 11, 11, 6, over ? 0x48FFFFFF : 0x22FFFFFF);
        Component c = Ui.modernBold(text);
        g.drawString(font, c, x + (12 - font.width(c)) / 2, y + 1, Ui.TEXT, false);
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
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        super.render(g, mouseX, mouseY, partialTick);
        ItemStack tip = hoveredStack(mouseX, mouseY);
        if (tip != null) g.renderTooltip(font, tip, mouseX, mouseY);
    }

    /** Item sous la souris dans le catalogue ou la liste (pour l'infobulle). */
    private ItemStack hoveredStack(int mouseX, int mouseY) {
        List<Integer> offers = offers();
        int card = hoveredCard(mouseX, mouseY, offers);
        if (card >= 0) {
            int cy = topPos + CAT_Y + (card / COLS) * (CARD_H + GAP) - Math.round(shownScroll);
            if (mouseY < cy + 35) return recipe(offers.get(card)).outputs.get(0);
            return null;
        }
        int line = hoveredLine(mouseX, mouseY);
        if (line >= 0 && mouseX - leftPos - CART_X < 21) {
            StationRecipe recipe = recipe(new ArrayList<>(cart.keySet()).get(line));
            return recipe != null ? recipe.outputs.get(0) : null;
        }
        return null;
    }

    // --- Clics --------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && reserveBox != null && overAbs(mouseX, mouseY, reserveBox)) {
            clickSound();
            if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, TradeMenu.BUTTON_RESERVE);
            return true;
        }
        if (button == 0) {
            List<Integer> offers = offers();
            int card = hoveredCard(mouseX, mouseY, offers);
            if (card >= 0) {
                add(offers.get(card), Screen.hasShiftDown() ? 10 : 1);
                clickSound();
                return true;
            }
            int line = hoveredLine(mouseX, mouseY);
            if (line >= 0) {
                int index = new ArrayList<>(cart.keySet()).get(line);
                int rx = (int) mouseX - leftPos - CART_X;
                Component qty = Ui.modernBold(Integer.toString(cart.get(index)));
                int plusX = CART_W - 14;
                int minusX = plusX - Math.max(10, font.width(qty) + 4) - 11;
                int step = Screen.hasShiftDown() ? 10 : 1;
                if (rx >= plusX && rx < plusX + 11) {
                    add(index, step);
                    clickSound();
                    return true;
                }
                if (rx >= minusX && rx < minusX + 11) {
                    add(index, -step);
                    clickSound();
                    return true;
                }
            }
            if (!cart.isEmpty() && isOver(mouseX, mouseY, CART_X + CART_W - 30, 48, 32, 12)) {
                cart.clear();
                addedAt.clear();
                clickSound();
                return true;
            }
            if (isOver(mouseX, mouseY, CART_X, PAY_Y, CART_W, 15)) {
                int parts = hasTroc() ? 3 : 2;
                int chosen = Math.clamp((int) ((mouseX - leftPos - CART_X - 2) * parts / (CART_W - 4)), 0, parts - 1);
                if (chosen != mode()) {
                    pay = chosen;
                    boughtAt = -10_000;
                    clickSound();
                }
                return true;
            }
            if (isOver(mouseX, mouseY, CART_X, BUY_Y, CART_W, BUY_H)) {
                validate();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0 && isOver(mouseX, mouseY, CAT_X, CAT_Y, CAT_W + 6, CAT_H)) {
            scroll = Math.clamp(scroll - (float) scrollY * 20F, 0F, maxScroll(offers().size()));
            return true;
        }
        if (scrollY != 0 && isOver(mouseX, mouseY, CART_X, LINES_Y, CART_W, linesBottom() - LINES_Y)) {
            cartScroll = Math.max(0, cartScroll - (float) scrollY * (LINE_H + 2));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void clickSound() {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }
}

package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.MerchantSettings;
import fr.pandoramc.station.NpcDirectory;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu F6 › Systèmes › PNJ, en deux onglets.
 * <ul>
 *   <li>« Liste des PNJ » : tous les PNJ posés, groupés par faction (nom de la faction dans sa couleur), avec des
 *   filtres par type et par faction, et un bouton pour se téléporter à chacun.</li>
 *   <li>« Marchands » : de combien la péremption ralentit dans le coffre de vente des marchands de faction, et combien
 *   de courant ce coffre prend au générateur (en dixièmes de L/h, comme les frigos).</li>
 * </ul>
 */
public class MerchantSystemScreen extends Screen {
    private static final int W = 300, PAD = 12, ROW = 30, HEADER = 16, TOP = 70;
    private static final int[] STEPS = {-10, -1, 1, 10};
    private static final String[] PCT_LABELS = {"−10", "−1", "+1", "+10"};
    /** Consommation en dixièmes de L/h : les boutons affichent des litres. */
    private static final String[] LOAD_LABELS = {"−1", "−0,1", "+0,1", "+1"};
    private static final String[] TABS = {"Liste des PNJ", "Marchands"};
    private static final String ALL = null;
    private static int tab;
    /** Filtres (null = tous) ; faction "" = sans faction. Gardés tant que le jeu tourne. */
    private static String typeFilter, factionFilter;

    private final Screen parent;
    private final long openedAt = Util.getMillis();
    private double scroll;
    /** Menu de filtre ouvert : 0 aucun, 1 type, 2 faction. */
    private int menu;

    /** Une ligne affichée : en-tête de faction (row == null) ou PNJ. */
    private record Item(NpcDirectory.Row row, String header, int color, int count, int y, int h) {}
    /** Boutons des PNJ absents de la map. */
    private static final int RECREATE_W = 52, RETIRE_W = 48, MENU_W = 44;

    /** Un choix d'un menu de filtre. */
    private record Choice(String label, String value, int color) {}

    public MerchantSystemScreen(Screen parent) {
        super(Component.literal("PNJ"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        PacketDistributor.sendToServer(new NpcDirectory.RequestPayload());
    }

    private int h() {
        return Math.max(200, Math.min(250, height - 8));
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return Math.max(4, (height - h()) / 2);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x0 = x0(), y0 = y0(), h = h();
        float appear = Math.min(1F, (Util.getMillis() - openedAt) / 180F);
        g.pose().pushPose();
        g.pose().translate(0, (1F - appear) * 6F, 0);
        Ui.smoothRound(g, x0, y0, W, h, 9, 0xD8141619);
        g.drawString(font, Ui.modernTitle("PNJ"), x0 + PAD + 2, y0 + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(tab == 0 ? "Tous les PNJ posés sur le serveur" : "Réglages des marchands"),
                x0 + PAD + 2, y0 + 21, 0xFFA2A6AD, false);
        boolean closeHover = in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20);
        Ui.smoothRound(g, x0 + W - PAD - 20, y0 + 7, 20, 20, 5, closeHover ? 0x33FFFFFF : 0x18FFFFFF);
        Ui.icon(g, SystemsScreen.icon("fermer"), x0 + W - PAD - 15, y0 + 12, 10);
        g.fill(x0, y0 + 36, x0 + W, y0 + 37, 0x18FFFFFF);

        // Onglets
        int tx = x0 + PAD;
        for (int i = 0; i < TABS.length; i++) {
            int tw = tabWidth(i);
            boolean over = in(mouseX, mouseY, tx, y0 + 44, tw, 18);
            Ui.smoothRound(g, tx, y0 + 44, tw, 18, 6, tab == i ? 0x40FFFFFF : over ? 0x22FFFFFF : 0x10FFFFFF);
            g.drawCenteredString(font, tab == i ? Ui.modernBold(TABS[i]) : Ui.modern(TABS[i]), tx + tw / 2, y0 + 49,
                    tab == i ? Ui.TEXT : 0xFFA8ACB3);
            tx += tw + 6;
        }

        if (tab == 0) npcTab(g, mouseX, mouseY);
        else merchantTab(g, mouseX, mouseY);
        g.pose().popPose();
    }

    private int tabWidth(int i) {
        return font.width(Ui.modernBold(TABS[i])) + 20;
    }

    // --- Onglet « Marchands » ------------------------------------------------------------

    private void merchantTab(GuiGraphics g, int mouseX, int mouseY) {
        int cx = x0() + PAD, cw = W - 2 * PAD, y0 = y0();
        int pct = MerchantSettings.chestSlowPct();
        card(g, cx, y0 + TOP, cw, "Frigo du coffre de vente", "Les aliments dans le frigo allumé d'un marchand",
                "périment moins vite (100 % = plus du tout).",
                pct == 0 ? "Normale" : pct >= 100 ? "Arrêtée" : "Ralentie de " + pct + " %", pct > 0, PCT_LABELS, mouseX, mouseY);
        int load = MerchantSettings.chestLoad();
        card(g, cx, y0 + TOP + 80, cw, "Consommation sur le générateur", "Un frigo de coffre de vente allumé prend du courant",
                "au générateur de la faction.",
                load == 0 ? "Aucune" : String.format(java.util.Locale.FRANCE, "%.1f L/h", load / 10.0), load > 0, LOAD_LABELS, mouseX, mouseY);
    }

    /** Carte de réglage : titre, deux lignes d'explication, valeur et boutons −10 −1 +1 +10. */
    private void card(GuiGraphics g, int cx, int cy, int cw, String title, String l1, String l2, String value, boolean on,
                      String[] labels, int mouseX, int mouseY) {
        Ui.smoothRound(g, cx, cy, cw, 72, 7, 0x14FFFFFF);
        g.drawString(font, Ui.modernBold(title), cx + 10, cy + 9, Ui.TEXT, false);
        g.drawString(font, Ui.modern(l1), cx + 10, cy + 21, 0xFFA8ACB3, false);
        g.drawString(font, Ui.modern(l2), cx + 10, cy + 31, 0xFFA8ACB3, false);
        g.drawString(font, Ui.modernBig(value), cx + 10, cy + 50, on ? 0xFF7BD88F : Ui.TEXT, false);
        int bx = cx + cw - 10;
        for (int i = STEPS.length - 1; i >= 0; i--) {
            Component c = Ui.modern(labels[i]);
            int w = font.width(c) + 12;
            bx -= w;
            boolean over = in(mouseX, mouseY, bx, cy + 47, w, 16);
            Ui.smoothRound(g, bx, cy + 47, w, 16, 5, over ? 0x40FFFFFF : 0x20FFFFFF);
            g.drawString(font, c, bx + 6, cy + 51, Ui.TEXT, false);
            bx -= 4;
        }
    }

    /** Bouton −10 … +10 sous la souris dans la carte en {@code cy}, ou 0. */
    private int stepAt(double mouseX, double mouseY, int cx, int cy, int cw, String[] labels) {
        int bx = cx + cw - 10;
        for (int i = STEPS.length - 1; i >= 0; i--) {
            Component c = Ui.modern(labels[i]);
            int w = font.width(c) + 12;
            bx -= w;
            if (in(mouseX, mouseY, bx, cy + 47, w, 16)) return STEPS[i];
            bx -= 4;
        }
        return 0;
    }

    // --- Onglet « Liste des PNJ » --------------------------------------------------------

    private int listX() {
        return x0() + PAD;
    }

    private int listY() {
        return y0() + TOP + 24;
    }

    private int listW() {
        return W - 2 * PAD;
    }

    private int listH() {
        return h() - TOP - 24 - 10;
    }

    private static int argb(int rgb) {
        return 0xFF000000 | rgb;
    }

    private static boolean keep(NpcDirectory.Row r) {
        return (typeFilter == null || typeFilter.equals(r.type())) && (factionFilter == null || factionFilter.equals(r.faction()));
    }

    /** Lignes à afficher (filtrées), avec un en-tête par faction. Le serveur les envoie déjà rangées par faction. */
    private List<Item> items() {
        List<Item> out = new ArrayList<>();
        List<NpcDirectory.Row> rows = NpcDirectory.clientRows.stream().filter(MerchantSystemScreen::keep).toList();
        int y = 0;
        for (int i = 0; i < rows.size(); i++) {
            NpcDirectory.Row r = rows.get(i);
            if (i == 0 || !rows.get(i - 1).faction().equals(r.faction())) {
                int count = 0;
                for (int j = i; j < rows.size() && rows.get(j).faction().equals(r.faction()); j++) count++;
                out.add(new Item(null, r.faction().isEmpty() ? "Sans faction" : r.faction(),
                        r.faction().isEmpty() ? 0xFF8E8E8E : argb(r.color()), count, y, HEADER));
                y += HEADER;
            }
            out.add(new Item(r, null, 0, 0, y, ROW));
            y += ROW;
        }
        return out;
    }

    private int maxScroll(List<Item> items) {
        int total = items.isEmpty() ? 0 : items.getLast().y() + items.getLast().h();
        return Math.max(0, total - (listH() - 8));
    }

    private List<Choice> typeChoices() {
        List<Choice> out = new ArrayList<>();
        out.add(new Choice("Tous les types", ALL, Ui.TEXT));
        List<String> seen = new ArrayList<>();
        for (NpcDirectory.Row r : NpcDirectory.clientRows) {
            if (!seen.contains(r.type())) seen.add(r.type());
        }
        seen.sort(String.CASE_INSENSITIVE_ORDER);
        for (String t : seen) out.add(new Choice(t, t, Ui.TEXT));
        return out;
    }

    private List<Choice> factionChoices() {
        List<Choice> out = new ArrayList<>();
        out.add(new Choice("Toutes les factions", ALL, Ui.TEXT));
        List<String> seen = new ArrayList<>();
        boolean none = false;
        for (NpcDirectory.Row r : NpcDirectory.clientRows) {
            if (r.faction().isEmpty()) none = true;
            else if (!seen.contains(r.faction())) {
                seen.add(r.faction());
                out.add(new Choice(r.faction(), r.faction(), argb(r.color())));
            }
        }
        if (none) out.add(new Choice("Sans faction", "", 0xFF8E8E8E));
        return out;
    }

    private String typeLabel() {
        return "Type : " + (typeFilter == null ? "tous" : typeFilter);
    }

    private String factionLabel() {
        return "Faction : " + (factionFilter == null ? "toutes" : factionFilter.isEmpty() ? "sans" : fit(factionFilter, 70, false));
    }

    private int pillW(String label) {
        return font.width(Ui.modern(label)) + 22;
    }

    /** Positions x des deux filtres : type, faction. */
    private int[] pillX() {
        int a = listX(), b = a + pillW(typeLabel()) + 6;
        return new int[] {a, b};
    }

    private void npcTab(GuiGraphics g, int mouseX, int mouseY) {
        int fy = y0() + TOP;
        int[] px = pillX();
        pill(g, px[0], fy, typeLabel(), typeFilter != null, menu == 1, mouseX, mouseY);
        pill(g, px[1], fy, factionLabel(), factionFilter != null, menu == 2, mouseX, mouseY);
        long shown = NpcDirectory.clientRows.stream().filter(MerchantSystemScreen::keep).count();
        String count = shown + (shown == 1 ? " PNJ" : " PNJ");
        g.drawString(font, Ui.modern(count), listX() + listW() - font.width(Ui.modern(count)) - 4, fy + 5, 0xFFA8ACB3, false);

        int lx = listX(), ly = listY(), lw = listW(), lh = listH();
        Ui.smoothRound(g, lx, ly, lw, lh, 7, 0x14FFFFFF);
        List<Item> items = items();
        if (items.isEmpty()) {
            String msg = NpcDirectory.clientRows.isEmpty() ? "Aucun PNJ posé pour l'instant." : "Aucun PNJ pour ces filtres.";
            g.drawCenteredString(font, Ui.modern(msg), lx + lw / 2, ly + lh / 2 - 4, 0xFFA8ACB3);
        } else {
            boolean menuOpen = menu != 0;
            scroll = Math.clamp(scroll, 0, maxScroll(items));
            g.enableScissor(lx, ly + 4, lx + lw, ly + lh - 4);
            for (Item it : items) {
                int ry = ly + 4 + it.y() - (int) scroll;
                if (ry + it.h() < ly || ry > ly + lh) continue;
                if (it.row() == null) {
                    header(g, lx, ry, lw, it);
                    continue;
                }
                NpcDirectory.Row r = it.row();
                boolean rowOver = !menuOpen && in(mouseX, mouseY, lx + 4, ry, lw - 8, ROW - 2)
                        && in(mouseX, mouseY, lx, ly + 4, lw, lh - 8);
                if (rowOver) Ui.smoothRound(g, lx + 4, ry, lw - 8, ROW - 2, 5, 0x14FFFFFF);
                // Petite barre à gauche dans la couleur de la faction.
                if (!r.faction().isEmpty()) g.fill(lx + 6, ry + 4, lx + 8, ry + ROW - 6, argb(r.color()));
                String name = fit(r.name(), lw - (r.missing() ? 250 : r.dead() ? 140 : 188), true);
                g.drawString(font, Ui.modernBold(name), lx + 13, ry + 4, r.dead() ? 0xFF8E8E8E : Ui.TEXT, false);
                int tx = lx + 17 + font.width(Ui.modernBold(name));
                String tag = r.type() + (r.dead() ? " · mort" : r.missing() ? " · absent" : "");
                int tw = font.width(Ui.modern(tag)) + 8;
                boolean warn = r.dead() || r.missing();
                // Bandits (PNJ hostiles) en rouge.
                boolean hostile = r.type().equals("Bandit");
                Ui.smoothRound(g, tx, ry + 2, tw, 12, 4, hostile ? 0x66D0464B : warn ? 0x30FF6B6B : 0x305AC8FA);
                g.drawString(font, Ui.modern(tag), tx + 4, ry + 4, hostile ? 0xFFFF8A8A : warn ? 0xFFFF9A9A : 0xFF9FDCFB, false);
                String where = r.dim() + "  " + r.x() + "  " + r.y() + "  " + r.z();
                g.drawString(font, Ui.modern(fit(where, lw - 80, false)), lx + 13, ry + 16, 0xFFA8ACB3, false);
                int bx = lx + lw - 12 - 40, by = ry + 6;
                boolean over = rowOver && in(mouseX, mouseY, bx, by, 40, 16);
                Ui.smoothRound(g, bx, by, 40, 16, 5, over ? 0x557BD88F : 0x2A7BD88F);
                g.drawCenteredString(font, Ui.modern("TP"), bx + 20, by + 4, 0xFFBFF0C9);
                if (!r.missing() && !r.dead()) {
                    // Ouvre son menu de configuration, même s'il est loin.
                    int mxb = bx - 4 - MENU_W;
                    boolean overM = rowOver && in(mouseX, mouseY, mxb, by, MENU_W, 16);
                    Ui.smoothRound(g, mxb, by, MENU_W, 16, 5, overM ? 0x555AC8FA : 0x2A5AC8FA);
                    g.drawCenteredString(font, Ui.modern("Menu"), mxb + MENU_W / 2, by + 4, 0xFFBFE6FB);
                }
                if (r.missing()) {
                    // Absent de la map (sauvegarde perdue) : le recréer à sa place, ou le retirer de la liste.
                    int rx = bx - 4 - RETIRE_W;
                    boolean overR = rowOver && in(mouseX, mouseY, rx, by, RETIRE_W, 16);
                    Ui.smoothRound(g, rx, by, RETIRE_W, 16, 5, overR ? 0x55FF6B6B : 0x2AFF6B6B);
                    g.drawCenteredString(font, Ui.modern("Retirer"), rx + RETIRE_W / 2, by + 4, 0xFFFFB3B3);
                    int cx = rx - 4 - RECREATE_W;
                    boolean overC = rowOver && in(mouseX, mouseY, cx, by, RECREATE_W, 16);
                    Ui.smoothRound(g, cx, by, RECREATE_W, 16, 5, overC ? 0x557BD88F : 0x2A7BD88F);
                    g.drawCenteredString(font, Ui.modern("Recréer"), cx + RECREATE_W / 2, by + 4, 0xFFBFF0C9);
                }
            }
            g.disableScissor();
            int max = maxScroll(items);
            if (max > 0) {
                int total = items.getLast().y() + items.getLast().h();
                int track = lh - 8, bar = Math.max(16, track * track / total);
                int barY = ly + 4 + (int) ((track - bar) * (scroll / max));
                g.fill(lx + lw - 4, barY, lx + lw - 2, barY + bar, 0x55FFFFFF);
            }
        }
        if (menu != 0) dropdown(g, mouseX, mouseY);
    }

    /** En-tête d'un groupe : nom de la faction dans sa couleur et nombre de PNJ. */
    private void header(GuiGraphics g, int lx, int ry, int lw, Item it) {
        g.fill(lx + 8, ry + 6, lx + 12, ry + 10, it.color());
        Component c = Ui.modernBold(fit(it.header(), lw - 80, true));
        g.drawString(font, c, lx + 16, ry + 4, it.color(), false);
        String n = it.count() + " PNJ";
        g.drawString(font, Ui.modern(n), lx + 22 + font.width(c), ry + 4, 0xFF7A7E85, false);
        g.fill(lx + 30 + font.width(c) + font.width(Ui.modern(n)), ry + 8, lx + lw - 10, ry + 9, 0x14FFFFFF);
    }

    private void pill(GuiGraphics g, int x, int y, String label, boolean active, boolean open, int mouseX, int mouseY) {
        int w = pillW(label);
        boolean over = in(mouseX, mouseY, x, y, w, 18);
        Ui.smoothRound(g, x, y, w, 18, 6, open ? 0x40FFFFFF : active ? 0x305AC8FA : over ? 0x28FFFFFF : 0x18FFFFFF);
        g.drawString(font, Ui.modern(label), x + 8, y + 5, active ? 0xFF9FDCFB : Ui.TEXT, false);
        // Petit chevron vers le bas
        int cx = x + w - 11, cy = y + 8;
        g.fill(cx - 2, cy, cx + 3, cy + 1, 0xFFA8ACB3);
        g.fill(cx - 1, cy + 1, cx + 2, cy + 2, 0xFFA8ACB3);
        g.fill(cx, cy + 2, cx + 1, cy + 3, 0xFFA8ACB3);
    }

    private List<Choice> menuChoices() {
        return menu == 1 ? typeChoices() : factionChoices();
    }

    private int menuX() {
        return pillX()[menu == 1 ? 0 : 1];
    }

    private int menuY() {
        return y0() + TOP + 21;
    }

    private int menuW(List<Choice> choices) {
        int w = 90;
        for (Choice c : choices) w = Math.max(w, font.width(Ui.modern(c.label())) + 26);
        return Math.min(w, listX() + listW() - menuX());
    }

    private int menuVisible(List<Choice> choices) {
        return Math.min(choices.size(), Math.max(1, (listH() - 4) / 16));
    }

    /** Menu déroulant d'un filtre, dessiné par-dessus la liste. */
    private void dropdown(GuiGraphics g, int mouseX, int mouseY) {
        List<Choice> choices = menuChoices();
        int mx = menuX(), my = menuY(), mw = menuW(choices), n = menuVisible(choices);
        String current = menu == 1 ? typeFilter : factionFilter;
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        Ui.smoothRound(g, mx, my, mw, n * 16 + 6, 6, 0xFF24282E);
        for (int i = 0; i < n; i++) {
            Choice c = choices.get(i);
            int cy = my + 3 + i * 16;
            boolean sel = java.util.Objects.equals(current, c.value());
            if (in(mouseX, mouseY, mx, cy, mw, 16)) Ui.smoothRound(g, mx + 3, cy, mw - 6, 16, 4, 0x22FFFFFF);
            int tx = mx + 8;
            if (menu == 2 && c.value() != null) {
                g.fill(tx, cy + 6, tx + 4, cy + 10, c.color());
                tx += 8;
            }
            g.drawString(font, Ui.modern(fit(c.label(), mw - (tx - mx) - 14, false)), tx, cy + 4,
                    menu == 2 && c.value() != null ? c.color() : Ui.TEXT, false);
            if (sel) g.fill(mx + mw - 10, cy + 6, mx + mw - 6, cy + 10, 0xFF7BD88F);
        }
        g.pose().popPose();
    }

    // --- Souris et clavier ---------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x0 = x0(), y0 = y0();
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20)) {
            click();
            onClose();
            return true;
        }
        // Menu de filtre ouvert : un choix, ou un clic ailleurs le ferme.
        if (menu != 0) {
            List<Choice> choices = menuChoices();
            int mx = menuX(), my = menuY(), mw = menuW(choices), n = menuVisible(choices);
            if (in(mouseX, mouseY, mx, my, mw, n * 16 + 6)) {
                int i = (int) ((mouseY - my - 3) / 16);
                if (i >= 0 && i < n) {
                    click();
                    if (menu == 1) typeFilter = choices.get(i).value();
                    else factionFilter = choices.get(i).value();
                    scroll = 0;
                    menu = 0;
                }
                return true;
            }
            int was = menu;
            menu = 0;
            int[] px = pillX();
            if (was == 1 && in(mouseX, mouseY, px[0], y0 + TOP, pillW(typeLabel()), 18)) return true;
            if (was == 2 && in(mouseX, mouseY, px[1], y0 + TOP, pillW(factionLabel()), 18)) return true;
        }
        int tx = x0 + PAD;
        for (int i = 0; i < TABS.length; i++) {
            int tw = tabWidth(i);
            if (in(mouseX, mouseY, tx, y0 + 44, tw, 18)) {
                if (tab != i) click();
                tab = i;
                if (i == 0) PacketDistributor.sendToServer(new NpcDirectory.RequestPayload());
                return true;
            }
            tx += tw + 6;
        }
        if (tab == 0) return clickList(mouseX, mouseY) || super.mouseClicked(mouseX, mouseY, button);

        int cx = x0 + PAD, cw = W - 2 * PAD;
        int slow = MerchantSettings.chestSlowPct(), load = MerchantSettings.chestLoad();
        int d = stepAt(mouseX, mouseY, cx, y0 + TOP, cw, PCT_LABELS);
        if (d != 0) slow = Math.clamp(slow + d, 0, 100);
        else {
            d = stepAt(mouseX, mouseY, cx, y0 + TOP + 80, cw, LOAD_LABELS);
            if (d != 0) load = Math.clamp(load + d, 0, MerchantSettings.MAX_LOAD);
        }
        if (d != 0) {
            click();
            PacketDistributor.sendToServer(new MerchantSettings.SettingsPayload(slow, load));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean clickList(double mouseX, double mouseY) {
        int fy = y0() + TOP;
        int[] px = pillX();
        if (in(mouseX, mouseY, px[0], fy, pillW(typeLabel()), 18)) {
            click();
            menu = 1;
            return true;
        }
        if (in(mouseX, mouseY, px[1], fy, pillW(factionLabel()), 18)) {
            click();
            menu = 2;
            return true;
        }
        int lx = listX(), ly = listY(), lw = listW(), lh = listH();
        if (!in(mouseX, mouseY, lx, ly + 4, lw, lh - 8)) return false;
        for (Item it : items()) {
            if (it.row() == null) continue;
            int by = ly + 4 + it.y() - (int) scroll + 6;
            int bx = lx + lw - 12 - 40;
            if (it.row().missing()) {
                int rx = bx - 4 - RETIRE_W;
                int cx = rx - 4 - RECREATE_W;
                int action = in(mouseX, mouseY, rx, by, RETIRE_W, 16) ? NpcDirectory.ActionPayload.FORGET
                        : in(mouseX, mouseY, cx, by, RECREATE_W, 16) ? NpcDirectory.ActionPayload.RECREATE : -1;
                if (action >= 0) {
                    click();
                    PacketDistributor.sendToServer(new NpcDirectory.ActionPayload(it.row().id(), action));
                    return true;
                }
            }
            if (!it.row().missing() && !it.row().dead() && in(mouseX, mouseY, bx - 4 - MENU_W, by, MENU_W, 16)) {
                click();
                PacketDistributor.sendToServer(new NpcDirectory.OpenPayload(it.row().id()));
                return true;
            }
            if (in(mouseX, mouseY, bx, by, 40, 16)) {
                click();
                PacketDistributor.sendToServer(new NpcDirectory.TeleportPayload(it.row().id()));
                minecraft.setScreen(null);
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (tab == 0 && menu == 0 && scrollY != 0) {
            scroll = Math.clamp(scroll - scrollY * ROW, 0, maxScroll(items()));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (menu != 0 && keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            menu = 0;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Coupe le texte (avec « … ») pour qu'il tienne dans {@code max} pixels. */
    private String fit(String text, int max, boolean bold) {
        java.util.function.Function<String, Integer> w = t -> font.width(bold ? Ui.modernBold(t) : Ui.modern(t));
        if (w.apply(text) <= max) return text;
        while (!text.isEmpty() && w.apply(text + "…") > max) text = text.substring(0, text.length() - 1);
        return text + "…";
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}

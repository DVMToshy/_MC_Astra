package fr.pandoramc.generateur.client;

import fr.pandoramc.armes.Composants;
import fr.pandoramc.generateur.Carburant;
import fr.pandoramc.generateur.GeneratorMenu;
import fr.pandoramc.generateur.Modele;
import fr.pandoramc.generateur.Piece;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Interface du groupe électrogène (clic droit) : tôle jaune du pupitre KORVAN, case du jerrican, jauge du réservoir
 * (litres, %, autonomie, consommation), jauge d'usure (maintenance conseillée / urgente), boutons Démarrer / Arrêter
 * et Maintenance ; l'inventaire du joueur en dessous. Volet de droite : les pièces d'amélioration et la cuve reliée,
 * puis la taille au-dessus : son bouton ouvre une page (ce qui change, les pièces à donner, la place) à la place des jauges.
 */
public class GeneratorScreen extends AbstractContainerScreen<GeneratorMenu> {
    private static final int W = 240, X = 22, BOX = 20, PITCH = 22, OFF = -10000;
    private static final int YELLOW = 0xFFD9A41E, YELLOW_D = 0xFFA87A10, DARK = 0xFF1C1E22, INK = 0xFF231C08;
    private static final int GREEN = 0xFF4CC870, AMBER = 0xFFF2B33D, RED = 0xFFE5484D;
    private static final int SLOT_X = 18, SLOT_Y = 48, BTN_Y = 124, BTN_H = 18;
    /** Volet de droite. */
    private static final int VX = W + 4, VW = 112, VY = 20, VPAS = 26;

    /** Page d'amélioration : boutons Retour, Voir la place, Améliorer (x, largeur). */
    private static final int[][] PAGE = {{12, 54}, {70, 72}, {146, 82}};
    private static final int COUT_Y = 84;

    private final Player player;
    /** Taille proposée par la page ouverte, ou null. */
    private Modele page;
    private int places = -1, invY, invH, bagY, rowsY;

    public GeneratorScreen(GeneratorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.player = inventory.player;
        this.imageWidth = W;
    }

    @Override
    protected void init() {
        layout();
        super.init();
        leftPos = Math.max(2, (width - VX - VW) / 2);
        topPos = Math.max(2, (height - imageHeight) / 2);
    }

    private void layout() {
        places = Equipment.bagPlaces(player);
        invY = BTN_Y + BTN_H + 10;
        bagY = places > 0 ? invY + 18 : 0;
        rowsY = places > 0 ? bagY + BOX + 6 : invY + 8;
        invH = rowsY + BOX + 4 + BOX + 8 - invY;
        imageHeight = invY + invH + 4;
        for (Slot slot : menu.slots) {
            int i = slot.index, bx = OFF, by = OFF;
            if (i == 0) { if (page == null) { bx = SLOT_X; by = SLOT_Y; } }
            else if (i < GeneratorMenu.SIZE) { bx = VX + 6; by = VY + (i - 1) * VPAS; }
            else {
                int inv = i - GeneratorMenu.SIZE + 9;
                if (inv <= 17) { bx = X + (inv - 9) * PITCH; by = rowsY; }
                else if (inv <= 25) { if (places > 0) { bx = X + (inv - 18) * PITCH; by = bagY; } }
                else if (inv >= 36 && inv <= 44) { bx = X + (inv - 36) * PITCH; by = rowsY + BOX + 4; }
            }
            slot.x = bx == OFF ? OFF : bx + 2;
            slot.y = by == OFF ? OFF : by + 2;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (page != null && page != menu.modele().suivant()) ouvrir(null);
        if (Equipment.bagPlaces(player) != places) {
            layout();
            topPos = Math.max(2, (height - imageHeight) / 2);
        }
    }

    private void ouvrir(Modele m) {
        page = m;
        layout();
    }

    /** Ce qui empêche de l'améliorer, ou null. */
    private String bloque() {
        if (menu.get(GeneratorMenu.VERROU) != 0) return "Réservé à la faction de ce générateur";
        if (etat() == 2) return "En panne : répare-le d'abord";
        if (etat() == 1) return "Arrête d'abord le moteur";
        int n = menu.get(GeneratorMenu.GENE);
        if (n > 0) return "Pas la place : " + n + (n > 1 ? " blocs gênent" : " bloc gêne") + " (Voir la place)";
        if (!player.hasInfiniteMaterials() && Composants.manque(player, page.cout()) > 0) return "Il te manque des pièces";
        return null;
    }

    private int etat() {
        return menu.get(GeneratorMenu.ETAT);   // 0 éteint, 1 allumé, 2 panne
    }

    private boolean maintOk() {
        return etat() != 2 && menu.usure() >= Carburant.MAINT_MIN;
    }

    private boolean hasTool() {
        for (ItemStack s : player.getInventory().items) if (Carburant.isTool(s)) return true;
        return Carburant.isTool(player.getOffhandItem());
    }

    /** « 7 h 05 » ou « 42 min ». */
    public static String duration(double hours) {
        long min = Math.max(0, Math.round(hours * 60));
        if (min < 60) return min + " min";
        return (min / 60) + " h " + String.format("%02d", min % 60);
    }

    static String litres(double l) {
        return String.format(java.util.Locale.FRANCE, "%.1f", l);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        String tip = null;
        if (menu.getCarried().isEmpty() && hoveredSlot != null && hoveredSlot.index == 0 && !hoveredSlot.hasItem()) {
            tip = "Pose un jerrican : il est vidé dans le réservoir (" + Carburant.JERRICAN + " L)";
        } else if (menu.getCarried().isEmpty() && hoveredSlot != null && hoveredSlot.index > 0 && hoveredSlot.index < GeneratorMenu.SIZE && !hoveredSlot.hasItem()) {
            tip = menu.get(GeneratorMenu.VERROU) != 0 ? "Réservé à la faction de ce générateur" : "Pose ici : " + Piece.values()[hoveredSlot.index - 1].nom;
        } else if (page != null) {
            var l = page.cout().ingredients();
            for (int i = 0; i < l.size(); i++) {
                if (in(mouseX, mouseY, leftPos + coutX(i), COUT_Y, BOX, BOX)) tip = Composants.stack(l.get(i).item(), 1).getHoverName().getString();
            }
        } else if (in(mouseX, mouseY, btn(1), BTN_Y, 104, BTN_H)) {
            if (etat() == 2) tip = "En panne : répare-le avec le tournevis (clic droit dessus)";
            else if (!maintOk()) tip = "Pas encore utile : possible dès " + Carburant.MAINT_MIN + " % d'usure";
            else if (!hasTool()) tip = "Il te faut un tournevis dans l'inventaire";
            else tip = "Faire la maintenance (mini-jeu) : remet l'usure à zéro";
        }
        if (tip != null) g.renderTooltip(font, Component.literal(tip), mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    private int btn(int i) {
        return leftPos + 12 + i * 112;
    }

    private boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= topPos + y && my < topPos + y + h;
    }

    @Override
    protected boolean hasClickedOutside(double mx, double my, int left, int top, int button) {
        return super.hasClickedOutside(mx, my, left, top, button) && !in(mx, my, leftPos + VX, 0, VW, imageHeight);
    }

    private static int coutX(int i) {
        return 15 + i * 38;
    }

    /** Sous le volet de droite : la taille au-dessus. */
    private void taille(GuiGraphics g, int x, int y, int mx, int my) {
        Ui.smoothRound(g, x, y, VW, 58, 8, 0xEB121418);
        Modele m = menu.modele().suivant();
        g.drawString(font, Ui.modernBold(m == null ? "Taille maximale" : "Taille au-dessus"), x + 8, y + 8, 0xFFE6E8EB, false);
        petit(g, Ui.modern(m == null ? menu.modele().puissance + ", le plus gros" : m.puissance + ", " + m.longueur() + " blocs de long"), x + 8, y + 20, 0xFF9AA0A6);
        if (m != null) button(g, x + 6, y + 33, VW - 12, page == null ? "Améliorer" : "Retour", true, page == null ? 0xFF2E8A4E : 0xFF3A3D42, mx, my);
    }

    /** Page d'amélioration, à la place des jauges et des boutons. */
    private void page(GuiGraphics g, int x0, int y0, int mx, int my) {
        Modele de = menu.modele();
        g.drawString(font, Ui.modernBold("Passer à " + page.puissance), x0 + 14, y0 + 46, INK, false);
        Component lg = Ui.modern(page.longueur() + " blocs de long");
        g.drawString(font, lg, x0 + W - 14 - font.width(lg), y0 + 46, 0xFF5A4410, false);
        int portee = menu.get(GeneratorMenu.PORTEE), cap = menu.get(GeneratorMenu.CAP), moteur = menu.get(GeneratorMenu.MOTEUR);
        String[][] infos = {
                {"Portée", portee + " > " + page.porteeApres(portee) + " blocs"},
                {"Réservoir", cap + " > " + page.reservoirApres(cap) + " L"},
                {"Moteur", moteur + " > " + page.consoApres(de, moteur) + " L/h"},
                {"Usure", String.format(java.util.Locale.FRANCE, "%.1f× plus lente", page.endurance / de.endurance)}};
        for (int i = 0; i < infos.length; i++) {
            int x = x0 + 12 + i * 54;
            Ui.smoothRound(g, x, y0 + 58, 52, 22, 4, DARK);
            petit(g, Ui.modern(infos[i][0]), x + 4, y0 + 61, 0xFF9AA0A6);
            petit(g, Ui.modernBold(infos[i][1]), x + 4, y0 + 70, i == 2 ? AMBER : GREEN);
        }
        var l = page.cout().ingredients();
        boolean gratuit = player.hasInfiniteMaterials();
        for (int i = 0; i < l.size(); i++) {
            int x = x0 + coutX(i), y = y0 + COUT_Y, a = Composants.compte(player, l.get(i).item()), n = l.get(i).nombre();
            boolean ok = gratuit || a >= n;
            Ui.smoothRound(g, x, y, BOX, BOX, 4, ok ? 0xFF2E8A4E : 0xFF8A2A2A);
            Ui.smoothRound(g, x + 1, y + 1, BOX - 2, BOX - 2, 3, 0xFF2A2C30);
            g.renderFakeItem(Composants.stack(l.get(i).item(), 1), x + 2, y + 2);
            Component c = Ui.modernBold(gratuit ? "" + n : Math.min(a, 999) + "/" + n);
            petit(g, c, x + BOX / 2 - (int) (font.width(c) * .375), y + BOX + 2, ok ? 0xFF1D5E33 : 0xFF8A1E1E);
        }
        String non = bloque();
        petit(g, Ui.modernBold(non != null ? non : gratuit ? "Prêt (gratuit en créatif)" : "Prêt : les pièces seront utilisées"), x0 + 14, y0 + 115, non != null ? 0xFF8A1E1E : 0xFF1D5E33);
        String[] noms = {"Retour", "Voir la place", "Améliorer"};
        for (int i = 0; i < 3; i++) button(g, x0 + PAGE[i][0], y0 + BTN_Y, PAGE[i][1], noms[i], i < 2 || non == null, i == 2 ? 0xFF2E8A4E : 0xFF3A3D42, mx, my);
    }

    /** Volet de droite : une ligne par pièce d'amélioration, puis la cuve de gazole. */
    private void volet(GuiGraphics g, int x, int y) {
        Ui.smoothRound(g, x, y, VW, invY + 4, 8, YELLOW_D);
        Ui.smoothRound(g, x, y, VW, invY, 8, YELLOW);
        g.drawString(font, Ui.modernBold("Améliorations"), x + 8, y + 8, INK, false);
        for (Piece p : Piece.values()) {
            int py = y + VY + p.ordinal() * VPAS;
            boolean la = menu.getSlot(p.slot()).hasItem();
            Ui.smoothRound(g, x + 6, py, BOX, BOX, 4, la ? 0xFF2E8A4E : 0xFF4A4D52);
            Ui.smoothRound(g, x + 7, py + 1, BOX - 2, BOX - 2, 3, 0xFF2A2C30);
            if (!la) g.renderFakeItem(new ItemStack(p.item()), x + 8, py + 2);
            if (!la) g.fill(net.minecraft.client.renderer.RenderType.guiGhostRecipeOverlay(), x + 7, py + 1, x + 5 + BOX, py - 1 + BOX, 0xB02A2C30);
            petit(g, Ui.modernBold(p.nom), x + 30, py + 2, INK);
            petit(g, Ui.modern(p.effet), x + 30, py + 11, la ? 0xFF1D5E33 : 0xFF5A4410);
        }
        int cy = y + VY + Piece.values().length * VPAS + 2;
        g.fill(x + 8, cy - 2, x + VW - 8, cy - 1, 0x50231C08);
        int n = menu.get(GeneratorMenu.CUVES), max = Math.max(1, menu.get(GeneratorMenu.CUVE_MAX)), l = menu.get(GeneratorMenu.CUVE);
        g.drawString(font, Ui.modernBold(n > 1 ? n + " cuves reliées" : "Cuve de gazole"), x + 8, cy + 3, INK, false);
        if (n == 0) {
            petit(g, Ui.modern("Aucune : relie-la avec des"), x + 8, cy + 16, 0xFF5A4410);
            petit(g, Ui.modern("tuyaux de carburant"), x + 8, cy + 25, 0xFF5A4410);
            return;
        }
        double pct = Math.min(1, l / (double) max);
        Ui.smoothRound(g, x + 8, cy + 14, VW - 16, 12, 4, DARK);
        if (pct > 0) Ui.smoothRound(g, x + 10, cy + 16, Math.max(4, (int) ((VW - 20) * pct)), 8, 3, pct < 0.15 ? RED : pct < 0.35 ? AMBER : GREEN);
        g.drawString(font, Ui.modern(l + " / " + max + " L"), x + 8, cy + 29, INK, false);
    }

    /** Texte aux trois quarts de la taille, pour tenir dans le volet. */
    private void petit(GuiGraphics g, Component c, int x, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.drawString(font, c, 0, 0, color, false);
        g.pose().popPose();
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x0 = leftPos, y0 = topPos, w = imageWidth;
        long t = System.currentTimeMillis();
        int etat = etat();

        volet(g, x0 + VX, y0);
        taille(g, x0 + VX, y0 + invY + 8, mouseX, mouseY);
        // Tôle jaune du pupitre, bande noire et jaune en haut, rivets.
        Ui.smoothRound(g, x0, y0, w, invY + 4, 8, YELLOW_D);
        Ui.smoothRound(g, x0, y0, w, invY, 8, YELLOW);
        g.fillGradient(x0 + 4, y0 + 2, x0 + w - 4, y0 + 12, 0x40FFFFFF, 0x00FFFFFF);
        for (int[] r : new int[][] {{6, 6}, {w - 9, 6}, {6, invY - 9}, {w - 9, invY - 9}}) {
            Ui.smoothRound(g, x0 + r[0], y0 + r[1], 4, 4, 2, 0xFF8C6810);
        }
        g.drawString(font, Ui.modernBold("KORVAN"), x0 + 14, y0 + 8, INK, false);
        g.drawString(font, Ui.modern(menu.modele().puissance), x0 + 16 + font.width(Ui.modernBold("KORVAN")), y0 + 8, 0xFF5A4410, false);
        String name = title.getString();
        Component n = Ui.modern(font.plainSubstrByWidth(name, 100));
        g.drawString(font, n, x0 + w - 14 - font.width(n), y0 + 8, 0xFF5A4410, false);

        // État : voyant + texte sur un petit écran sombre.
        String[] labels = {"ÉTEINT", "EN MARCHE", "EN PANNE"};
        int[] colors = {AMBER, GREEN, RED};
        Ui.smoothRound(g, x0 + 12, y0 + 22, w - 24, 18, 4, DARK);
        boolean blink = etat != 1 && (t / 500) % 2 == 0;
        Ui.smoothRound(g, x0 + 18, y0 + 27, 8, 8, 4, blink ? 0xFF3A3D42 : colors[etat]);
        g.drawString(font, Ui.modernBold(labels[etat]), x0 + 32, y0 + 27, colors[etat], false);
        String sub = etat == 1 ? "alimente la faction" : etat == 2 ? "à réparer (tournevis)" : "prêt à démarrer";
        Component sc = Ui.modern(sub);
        g.drawString(font, sc, x0 + w - 18 - font.width(sc), y0 + 27, 0xFF9AA0A6, false);

        if (page != null) page(g, x0, y0, mouseX, mouseY);
        else jauges(g, x0, y0, w, etat, t, mouseX, mouseY);

        // Inventaire du joueur.
        Ui.smoothRound(g, x0 + 4, y0 + invY, w - 8, invH, 8, 0xEB121418);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + X, y0 + bagY - 10, 0xFF9A9EA5, false);
        int selected = GeneratorMenu.SIZE + 27 + player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive() || slot.index < GeneratorMenu.SIZE) continue;
            Ui.smoothRound(g, x0 + slot.x - 2, y0 + slot.y - 2, BOX, BOX, 5, slot.index == selected ? 0x36FFFFFF : 0x14FFFFFF);
        }
    }

    /** Jerrican, réservoir, usure et les deux boutons. */
    private void jauges(GuiGraphics g, int x0, int y0, int w, int etat, long t, int mouseX, int mouseY) {
        // Case du jerrican.
        int sx = x0 + SLOT_X, sy = y0 + SLOT_Y;
        Ui.smoothRound(g, sx - 11, sy - 6, BOX + 22, BOX + 28, 5, 0xFF8C6810);
        Ui.smoothRound(g, sx - 10, sy - 5, BOX + 20, BOX + 26, 4, DARK);
        Component jl = Ui.modern("Jerrican");
        g.drawString(font, jl, sx + BOX / 2 - font.width(jl) / 2, sy + BOX + 4, 0xFFD6D9DD, false);

        // Réservoir.
        double fuel = menu.fuel();
        int cap = Math.max(1, menu.get(GeneratorMenu.CAP)), conso10 = Math.max(1, menu.get(GeneratorMenu.CONSO));
        double conso = conso10 / 10.0;
        double pct = Math.min(1, fuel / cap);
        int gx = x0 + 58, gw = w - 58 - 14, gy = y0 + 48;
        g.drawString(font, Ui.modernBold("Réservoir"), gx, gy, INK, false);
        Component lp = Ui.modernBold(Math.round(pct * 100) + " %");
        g.drawString(font, lp, gx + gw - font.width(lp), gy, INK, false);
        int fc = pct < 0.15 ? RED : pct < 0.35 ? AMBER : GREEN;
        Ui.smoothRound(g, gx, gy + 11, gw, 12, 4, DARK);
        if (pct > 0) Ui.smoothRound(g, gx + 2, gy + 13, Math.max(4, (int) ((gw - 4) * pct)), 8, 3,
                pct < 0.15 && (t / 400) % 2 == 0 ? 0xFF7A2A2A : fc);
        for (int k = 1; k < 4; k++) g.fill(gx + gw * k / 4, gy + 12, gx + gw * k / 4 + 1, gy + 22, 0x40000000);
        String l1 = litres(fuel) + " / " + cap + " L";
        g.drawString(font, Ui.modern(l1), gx, gy + 26, INK, false);
        String auto = "Autonomie " + duration((fuel + menu.get(GeneratorMenu.CUVE)) / conso);
        Component ac = Ui.modern(auto);
        g.drawString(font, ac, gx + gw - font.width(ac), gy + 26, INK, false);
        g.drawString(font, Ui.modern("Consommation " + litres(conso) + " L/h"), gx, gy + 37, 0xFF5A4410, false);

        // Usure.
        double usure = menu.usure();
        int urgent = Piece.urgent(menu.pieces());
        int uy = y0 + 98;
        g.drawString(font, Ui.modernBold("Usure"), x0 + 14, uy + 2, INK, false);
        int ux = x0 + 58, uw = w - 58 - 14;
        Ui.smoothRound(g, ux, uy, uw, 10, 4, DARK);
        int uc = usure >= urgent ? RED : usure >= Carburant.MAINT_CONSEIL ? AMBER : GREEN;
        if (usure > 0.5) Ui.smoothRound(g, ux + 2, uy + 2, Math.max(3, (int) ((uw - 4) * usure / 100)), 6, 3, uc);
        int mark = ux + 2 + (int) ((uw - 4) * urgent / 100.0);
        g.fill(mark, uy - 1, mark + 1, uy + 11, 0x90FFFFFF);
        String us = (int) usure + " %  ·  " + (usure >= urgent ? "maintenance urgente : risque de panne"
                : usure >= Carburant.MAINT_CONSEIL ? "maintenance conseillée" : usure >= Carburant.MAINT_MIN ? "maintenance possible" : "bon état");
        g.drawString(font, Ui.modern(us), ux, uy + 12, usure >= urgent && (t / 500) % 2 == 0 ? 0xFF8A1E1E : INK, false);

        // Boutons.
        button(g, btn(0), y0 + BTN_Y, 104, etat == 1 ? "Arrêter" : "Démarrer", etat != 2, etat == 1 ? 0xFF3A3D42 : 0xFF2E8A4E, mouseX, mouseY);
        button(g, btn(1), y0 + BTN_Y, 104, "Maintenance", maintOk(), usure >= Carburant.MAINT_CONSEIL ? 0xFFB86A12 : 0xFF3A3D42, mouseX, mouseY);

        Slot fuelSlot = menu.getSlot(0);
        Ui.smoothRound(g, sx, sy, BOX, BOX, 4, 0xFF4A4D52);
        Ui.smoothRound(g, sx + 1, sy + 1, BOX - 2, BOX - 2, 3, 0xFF2A2C30);
        if (!fuelSlot.hasItem()) {        // silhouette de jerrican
            g.fill(sx + 6, sy + 5, sx + 15, sy + 16, 0x30E5484D);
            g.fill(sx + 7, sy + 3, sx + 10, sy + 5, 0x30E5484D);
        }
    }

    private void button(GuiGraphics g, int x, int y, int w, String label, boolean on, int color, int mx, int my) {
        boolean hov = on && mx >= x && mx < x + w && my >= y && my < y + BTN_H;
        Ui.smoothRound(g, x, y + 2, w, BTN_H, 5, 0x50000000);
        Ui.smoothRound(g, x, y, w, BTN_H, 5, on ? (hov ? brighter(color) : color) : 0xFF6B6F75);
        Component c = Ui.modernBold(label);
        g.drawString(font, c, x + w / 2 - font.width(c) / 2, y + 5, on ? 0xFFFFFFFF : 0xFFB0B4B9, false);
    }

    private static int brighter(int c) {
        int r = Math.min(255, ((c >> 16) & 255) + 25), gg = Math.min(255, ((c >> 8) & 255) + 25), b = Math.min(255, (c & 255) + 25);
        return 0xFF000000 | r << 16 | gg << 8 | b;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (menu.modele().suivant() != null && in(mx, my, leftPos + VX + 6, invY + 41, VW - 12, BTN_H)) {
            clic();
            ouvrir(page == null ? menu.modele().suivant() : null);
            return true;
        }
        if (page != null) {
            for (int i = 0; i < 3; i++) {
                if (!in(mx, my, leftPos + PAGE[i][0], BTN_Y, PAGE[i][1], BTN_H)) continue;
                if (i == 2 && bloque() != null) return true;
                clic();
                if (i == 0) ouvrir(null);
                else minecraft.gameMode.handleInventoryButtonClick(menu.containerId, i == 1 ? GeneratorMenu.PLACE : GeneratorMenu.AMELIORER + page.ordinal());
                return true;
            }
            return super.mouseClicked(mx, my, button);
        }
        for (int i = 0; i < 2; i++) {
            if (in(mx, my, btn(i), BTN_Y, 104, BTN_H)) {
                if (i == 0 && etat() == 2) return true;
                if (i == 1 && !maintOk()) return true;
                clic();
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, i);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    private void clic() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (!slot.isHighlightable()) return;
        Ui.smoothRound(g, slot.x - 2, slot.y - 2, BOX, BOX, 5, 0x24FFFFFF);
    }
}

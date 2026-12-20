package fr.pandoramc.station.client;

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
 * Menu F6 › Systèmes › PNJ : réglages des marchands. De combien la péremption des aliments ralentit dans le
 * coffre de vente des marchands de faction (0 % = normale, 100 % = ne périme plus), et combien de courant ce coffre
 * prend au générateur de la faction quand il contient des aliments (en dixièmes de L/h, comme les frigos).
 * En haut, une liste déroulante de tous les PNJ posés (nom, type, faction, coordonnées) avec un bouton pour s'y
 * téléporter.
 */
public class MerchantSystemScreen extends Screen {
    private static final int W = 300, H = 262, PAD = 12;
    /** Décalage des cartes de réglage sous la carte « PNJ posés ». */
    private static final int SHIFT = 50, ROW = 30;
    private static final int[] STEPS = {-10, -1, 1, 10};
    private static final String[] PCT_LABELS = {"−10", "−1", "+1", "+10"};
    /** Consommation en dixièmes de L/h : les boutons affichent des litres. */
    private static final String[] LOAD_LABELS = {"−1", "−0,1", "+0,1", "+1"};
    private final Screen parent;
    private final long openedAt = Util.getMillis();
    private boolean listOpen;
    private double scroll;

    public MerchantSystemScreen(Screen parent) {
        super(Component.literal("PNJ"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        PacketDistributor.sendToServer(new NpcDirectory.RequestPayload());
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return Math.max(4, (height - H) / 2 - 10);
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
        int x0 = x0(), y0 = y0();
        float appear = Math.min(1F, (Util.getMillis() - openedAt) / 180F);
        g.pose().pushPose();
        g.pose().translate(0, (1F - appear) * 6F, 0);
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xD8141619);
        g.drawString(font, Ui.modernTitle("PNJ"), x0 + PAD + 2, y0 + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Réglages des marchands"), x0 + PAD + 2, y0 + 21, 0xFFA2A6AD, false);
        boolean closeHover = in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20);
        Ui.smoothRound(g, x0 + W - PAD - 20, y0 + 7, 20, 20, 5, closeHover ? 0x33FFFFFF : 0x18FFFFFF);
        Ui.icon(g, SystemsScreen.icon("fermer"), x0 + W - PAD - 15, y0 + 12, 10);
        g.fill(x0, y0 + 36, x0 + W, y0 + 37, 0x18FFFFFF);

        int cx = x0 + PAD, cw = W - 2 * PAD;
        int pct = MerchantSettings.chestSlowPct();
        npcCard(g, cx, y0 + 48, cw, mouseX, mouseY);
        card(g, cx, y0 + 48 + SHIFT, cw, "Frigo du coffre de vente", "Les aliments dans le frigo allumé d'un marchand",
                "périment moins vite (100 % = plus du tout).",
                pct == 0 ? "Normale" : pct >= 100 ? "Arrêtée" : "Ralentie de " + pct + " %", pct > 0, PCT_LABELS, mouseX, mouseY);
        int load = MerchantSettings.chestLoad();
        card(g, cx, y0 + 128 + SHIFT, cw, "Consommation sur le générateur", "Un frigo de coffre de vente allumé prend du courant",
                "au générateur de la faction.",
                load == 0 ? "Aucune" : String.format(java.util.Locale.FRANCE, "%.1f L/h", load / 10.0), load > 0, LOAD_LABELS, mouseX, mouseY);
        if (listOpen) npcList(g, mouseX, mouseY);
        g.pose().popPose();
    }

    /** Carte « PNJ posés » : combien il y en a et le bouton qui ouvre la liste déroulante. */
    private void npcCard(GuiGraphics g, int cx, int cy, int cw, int mouseX, int mouseY) {
        Ui.smoothRound(g, cx, cy, cw, 40, 7, 0x14FFFFFF);
        g.drawString(font, Ui.modernBold("PNJ posés"), cx + 10, cy + 9, Ui.TEXT, false);
        int n = NpcDirectory.clientRows.size();
        g.drawString(font, Ui.modern(n == 0 ? "Aucun PNJ sur le serveur" : n + " PNJ sur le serveur"),
                cx + 10, cy + 22, 0xFFA8ACB3, false);
        int bw = 86, bx = cx + cw - 10 - bw, by = cy + 12;
        boolean over = in(mouseX, mouseY, bx, by, bw, 16);
        Ui.smoothRound(g, bx, by, bw, 16, 5, listOpen ? 0x40FFFFFF : over ? 0x33FFFFFF : 0x20FFFFFF);
        g.drawCenteredString(font, Ui.modern(listOpen ? "Masquer la liste" : "Voir la liste"), bx + bw / 2, by + 4, Ui.TEXT);
    }

    private int listX() {
        return x0() + PAD;
    }

    private int listY() {
        return y0() + 48 + 44;
    }

    private int listW() {
        return W - 2 * PAD;
    }

    private int listH() {
        return H - 48 - 44 - 8;
    }

    private int maxScroll() {
        return Math.max(0, NpcDirectory.clientRows.size() * ROW - (listH() - 8));
    }

    /** Liste déroulante des PNJ : nom, type, faction, dimension et coordonnées, bouton « TP ». */
    private void npcList(GuiGraphics g, int mouseX, int mouseY) {
        int lx = listX(), ly = listY(), lw = listW(), lh = listH();
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        Ui.smoothRound(g, lx, ly, lw, lh, 7, 0xF01C1F24);
        var rows = NpcDirectory.clientRows;
        if (rows.isEmpty()) {
            g.drawCenteredString(font, Ui.modern("Aucun PNJ posé pour l'instant."), lx + lw / 2, ly + lh / 2 - 4, 0xFFA8ACB3);
        } else {
            scroll = Math.clamp(scroll, 0, maxScroll());
            g.enableScissor(lx, ly + 4, lx + lw, ly + lh - 4);
            for (int i = 0; i < rows.size(); i++) {
                int ry = ly + 4 + i * ROW - (int) scroll;
                if (ry + ROW < ly || ry > ly + lh) continue;
                NpcDirectory.Row r = rows.get(i);
                boolean rowOver = in(mouseX, mouseY, lx + 4, ry, lw - 8, ROW - 2) && in(mouseX, mouseY, lx, ly + 4, lw, lh - 8);
                if (rowOver) Ui.smoothRound(g, lx + 4, ry, lw - 8, ROW - 2, 5, 0x14FFFFFF);
                String name = fit(r.name(), lw - 130, true);
                g.drawString(font, Ui.modernBold(name), lx + 10, ry + 4, r.dead() ? 0xFF8E8E8E : Ui.TEXT, false);
                int tx = lx + 14 + font.width(Ui.modernBold(name));
                String tag = r.type() + (r.dead() ? " · mort" : "");
                int tw = font.width(Ui.modern(tag)) + 8;
                Ui.smoothRound(g, tx, ry + 2, tw, 12, 4, r.dead() ? 0x30FF6B6B : 0x305AC8FA);
                g.drawString(font, Ui.modern(tag), tx + 4, ry + 4, r.dead() ? 0xFFFF9A9A : 0xFF9FDCFB, false);
                String line = (r.faction().isEmpty() ? "Sans faction" : r.faction()) + "  ·  " + r.dim() + " " + r.x() + " " + r.y() + " " + r.z();
                g.drawString(font, Ui.modern(fit(line, lw - 74, false)), lx + 10, ry + 16, 0xFFA8ACB3, false);
                int bx = lx + lw - 10 - 44, by = ry + 6;
                boolean over = rowOver && in(mouseX, mouseY, bx, by, 44, 16);
                Ui.smoothRound(g, bx, by, 44, 16, 5, over ? 0x557BD88F : 0x2A7BD88F);
                g.drawCenteredString(font, Ui.modern("TP"), bx + 22, by + 4, 0xFFBFF0C9);
            }
            g.disableScissor();
            if (maxScroll() > 0) {
                int track = lh - 8, bar = Math.max(16, track * (lh - 8) / (rows.size() * ROW));
                int barY = ly + 4 + (int) ((track - bar) * (scroll / maxScroll()));
                g.fill(lx + lw - 4, barY, lx + lw - 2, barY + bar, 0x55FFFFFF);
            }
        }
        g.pose().popPose();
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

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x0 = x0(), y0 = y0();
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20)) {
            click();
            onClose();
            return true;
        }
        int cx = x0 + PAD, cw = W - 2 * PAD;
        if (in(mouseX, mouseY, cx + cw - 10 - 86, y0 + 48 + 12, 86, 16)) {
            click();
            listOpen = !listOpen;
            scroll = 0;
            if (listOpen) PacketDistributor.sendToServer(new NpcDirectory.RequestPayload());
            return true;
        }
        if (listOpen) {
            int lx = listX(), ly = listY(), lw = listW(), lh = listH();
            if (in(mouseX, mouseY, lx, ly + 4, lw, lh - 8)) {
                var rows = NpcDirectory.clientRows;
                int i = (int) ((mouseY - ly - 4 + scroll) / ROW);
                if (i >= 0 && i < rows.size()) {
                    int by = ly + 4 + i * ROW - (int) scroll + 6;
                    if (in(mouseX, mouseY, lx + lw - 10 - 44, by, 44, 16)) {
                        click();
                        PacketDistributor.sendToServer(new NpcDirectory.TeleportPayload(rows.get(i).id()));
                        minecraft.setScreen(null);
                    }
                }
                return true;
            }
            if (!in(mouseX, mouseY, lx, ly, lw, lh)) listOpen = false;
            return true;
        }
        int slow = MerchantSettings.chestSlowPct(), load = MerchantSettings.chestLoad();
        int d = stepAt(mouseX, mouseY, cx, y0 + 48 + SHIFT, cw, PCT_LABELS);
        if (d != 0) slow = Math.clamp(slow + d, 0, 100);
        else {
            d = stepAt(mouseX, mouseY, cx, y0 + 128 + SHIFT, cw, LOAD_LABELS);
            if (d != 0) load = Math.clamp(load + d, 0, MerchantSettings.MAX_LOAD);
        }
        if (d != 0) {
            click();
            PacketDistributor.sendToServer(new MerchantSettings.SettingsPayload(slow, load));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (listOpen && scrollY != 0) {
            scroll = Math.clamp(scroll - scrollY * ROW, 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (listOpen && keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            listOpen = false;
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

package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Armurerie.Craft;
import fr.pandoramc.armes.Armurerie.Part;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Établi d'armurier : choix de l'arme (aperçu 3D, pièces, chances) puis montage sur le plan bleu. */
public class ArmurerieScreen extends Screen {
    private final BlockPos pos;
    private List<Craft> crafts = List.of();
    private Craft craft;
    private boolean planMode;
    private int listScroll, trayScroll;

    // aperçu
    private float yaw = 30, pitch = 12, zoom = 1;
    private boolean dragging, touched;
    private double lastX, lastY;

    // montage
    private int[] placed = new int[0];
    private int selected = -1;
    private int shake = -1;
    private long shakeAt;
    private boolean waiting;
    private long progStart = -1;
    private boolean sentFinish;
    private String error = "";
    private long errorAt;
    private Armurerie.ResultPayload result;

    private int x0, y0, w, h;

    public ArmurerieScreen(BlockPos pos) {
        super(Component.literal("Établi d'armurier"));
        this.pos = pos;
    }

    @Override
    protected void init() {
        w = Math.min(width - 16, 460);
        h = Math.min(height - 16, 270);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2;
        refresh();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Les crafts ou les plans connus ont changé (envoi du serveur). */
    public void refresh() {
        List<Craft> list = new ArrayList<>();
        for (Craft c : Armurerie.state().crafts()) if (Armurerie.knowsClient(c)) list.add(c);
        crafts = list;
        if (craft != null) {
            Craft now = Armurerie.craft(craft.id());
            if (now == null || !list.contains(now)) {
                craft = null;
                planMode = false;
            } else if (!now.equals(craft)) {
                craft = now;
                resetPlan();
            }
        }
        if (craft == null && !crafts.isEmpty()) craft = crafts.get(0);
    }

    private void resetPlan() {
        placed = new int[craft == null ? 0 : craft.parts().size()];
        Arrays.fill(placed, -1);
        selected = -1;
        waiting = false;
        progStart = -1;
        sentFinish = false;
    }

    /** Réponse du serveur à un assemblage. */
    public void result(Armurerie.ResultPayload p) {
        if (p.kind() == 1) {
            waiting = false;
            progStart = Util.getMillis();
            sentFinish = false;
            return;
        }
        waiting = false;
        progStart = -1;
        if (p.kind() == 0) {
            error = p.text();
            errorAt = Util.getMillis();
            return;
        }
        result = p;
        Arrays.fill(placed, -1);
        selected = -1;
    }

    // ---- inventaire ----

    private Inventory inv() {
        return minecraft.player.getInventory();
    }

    private int count(String item) {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv().getItem(i);
            if (!s.isEmpty() && Armurerie.itemId(s).equals(item)) n += s.getCount();
        }
        return n;
    }

    private int bestEtat(String item) {
        int best = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv().getItem(i);
            if (s.isEmpty() || !Armurerie.itemId(s).equals(item)) continue;
            int e = Armurerie.etat(s);
            if (best < 0 || Armurerie.mod(e) > Armurerie.mod(best)) best = e;
        }
        return best;
    }

    private Map<String, Integer> needs(Craft c) {
        Map<String, Integer> m = new HashMap<>();
        for (Part p : c.parts()) m.merge(p.item(), 1, Integer::sum);
        return m;
    }

    private boolean complete(Craft c) {
        for (Map.Entry<String, Integer> e : needs(c).entrySet()) if (count(e.getKey()) < e.getValue()) return false;
        return true;
    }

    private int estimate(Craft c) {
        int[] etats = new int[c.parts().size()];
        for (int i = 0; i < etats.length; i++) {
            int e = bestEtat(c.parts().get(i).item());
            etats[i] = e < 0 ? 1 : e;
        }
        return Armurerie.taux(c, etats);
    }

    /** Cases d'inventaire qui contiennent une pièce de ce plan. */
    private List<Integer> tray() {
        List<Integer> out = new ArrayList<>();
        if (craft == null) return out;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv().getItem(i);
            if (s.isEmpty()) continue;
            String id = Armurerie.itemId(s);
            for (Part p : craft.parts()) {
                if (p.item().equals(id)) {
                    out.add(i);
                    break;
                }
            }
        }
        return out;
    }

    private int used(int slot) {
        int n = 0;
        for (int p : placed) if (p == slot) n++;
        return n;
    }

    private int left(int slot) {
        return inv().getItem(slot).getCount() - used(slot);
    }

    private int liveTaux() {
        int[] etats = new int[placed.length];
        for (int i = 0; i < placed.length; i++) etats[i] = placed[i] < 0 ? 1 : Armurerie.etat(inv().getItem(placed[i]));
        int t = craft.base();
        for (int i = 0; i < placed.length; i++) if (placed[i] >= 0) t += Armurerie.mod(etats[i]);
        return Math.max(0, Math.min(100, t));
    }

    private int placedCount() {
        int n = 0;
        for (int p : placed) if (p >= 0) n++;
        return n;
    }

    private boolean busy() {
        return waiting || progStart >= 0 || result != null;
    }

    // ---- géométrie ----

    private int listX() {
        return x0 + 10;
    }

    private int listY() {
        return y0 + 34;
    }

    private static final int LIST_W = 124, ROW = 22;

    private int listRows() {
        return Math.max(1, (h - 44) / ROW);
    }

    private int[] previewBox() {
        int px = x0 + 10 + LIST_W + 8, right = x0 + w - 10 - 150 - 8;
        return new int[]{px, y0 + 34, right - px, h - 44};
    }

    private int[] planBox() {
        int px = x0 + 10 + LIST_W + 8;
        return new int[]{px, y0 + 34, x0 + w - 10 - px, h - 34 - 40};
    }

    private int[] openButton() {
        return new int[]{x0 + w - 10 - 150, y0 + h - 10 - 20, 150, 20};
    }

    private int[] backButton() {
        return new int[]{x0 + w - 10 - 70, y0 + 8, 70, 18};
    }

    private int[] assembleButton() {
        return new int[]{x0 + w - 10 - 110, y0 + h - 10 - 22, 110, 22};
    }

    // ---- dessin ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        if (minecraft.player == null) return;
        tickAssembly();
        Ui.smoothRound(g, x0, y0, w, h, 8, 0xE61B1E22);
        if (crafts.isEmpty()) {
            title(g, "Établi d'armurier", "");
            Component c = Ui.modern("Tu ne connais encore aucun plan d'arme.");
            g.drawString(font, c, x0 + (w - font.width(c)) / 2, y0 + h / 2 - 4, Ui.MUTED, false);
            return;
        }
        if (planMode) renderPlan(g, mx, my);
        else renderChoice(g, mx, my, pt);
        if (!error.isEmpty() && Util.getMillis() - errorAt < 4000) {
            Component c = Ui.modern(error);
            int tw = font.width(c) + 16;
            Ui.smoothRound(g, (width - tw) / 2, y0 - 26 < 2 ? y0 + 4 : y0 - 26, tw, 20, 6, 0xEE5A2A2A);
            g.drawString(font, c, (width - tw) / 2 + 8, (y0 - 26 < 2 ? y0 + 4 : y0 - 26) + 6, 0xFFFFD9D2, false);
        }
        if (result != null) renderResult(g, mx, my);
    }

    private void title(GuiGraphics g, String title, String sub) {
        g.drawString(font, Ui.modernTitle(title), x0 + 12, y0 + 10, Ui.TEXT, false);
        if (!sub.isEmpty()) {
            int tw = font.width(Ui.modernTitle(title));
            g.drawString(font, Ui.modern(sub), x0 + 12 + tw + 8, y0 + 12, Ui.MUTED, false);
        }
    }

    private void renderChoice(GuiGraphics g, int mx, int my, float pt) {
        title(g, "Établi d'armurier", "Plans connus");
        // liste des armes
        int lx = listX(), ly = listY(), rows = listRows();
        listScroll = Math.max(0, Math.min(listScroll, crafts.size() - rows));
        for (int i = 0; i < rows && i + listScroll < crafts.size(); i++) {
            Craft c = crafts.get(i + listScroll);
            int ry = ly + i * ROW;
            boolean sel = c == craft, hover = ArmurerieClient.in(mx, my, lx, ry, LIST_W, ROW - 2);
            Ui.smoothRound(g, lx, ry, LIST_W, ROW - 2, 5, sel ? 0x30FFFFFF : hover ? 0x18FFFFFF : 0x0CFFFFFF);
            int t = estimate(c);
            String pc = t + " %";
            int pw = font.width(Ui.modernBold(pc));
            g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, c.nom(), LIST_W - pw - 16)), lx + 6, ry + 6, Ui.TEXT, false);
            g.drawString(font, Ui.modernBold(pc), lx + LIST_W - pw - 6, ry + 6, complete(c) ? ArmurerieClient.tauxColor(t) : 0xFF6E727A, false);
        }
        if (craft == null) return;
        // aperçu 3D
        int[] b = previewBox();
        Ui.smoothRound(g, b[0], b[1], b[2], b[3], 6, 0x14FFFFFF);
        if (!touched && !dragging) yaw += pt * 0.6F;
        g.enableScissor(b[0], b[1], b[0] + b[2], b[1] + b[3]);
        ArmurerieClient.renderGun(g, ArmurerieClient.gun(craft.gun()), b[0] + b[2] / 2F, b[1] + b[3] / 2F + 4,
                Math.min(b[2], b[3] * 1.6F) * 0.55F * zoom, yaw, pitch);
        g.disableScissor();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, ArmurerieClient.gunName(craft.gun()), b[2] - 12)), b[0] + 7, b[1] + 7, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Montage : " + craft.temps() + " s"), b[0] + 7, b[1] + b[3] - 13, Ui.MUTED, false);
        g.pose().popPose();
        // pièces
        int rx = x0 + w - 10 - 150, ry = y0 + 34;
        g.drawString(font, Ui.modernBold("Pièces"), rx, ry, Ui.TEXT, false);
        Map<String, Integer> need = needs(craft);
        int maxRows = (openButton()[1] - 34 - (ry + 14)) / 16;
        int i = 0;
        for (Map.Entry<String, Integer> e : need.entrySet()) {
            if (i >= maxRows) break;
            int yy = ry + 14 + i * 16;
            ItemStack icon = icon(e.getKey());
            ArmurerieClient.item(g, icon, rx, yy, 12);
            int have = count(e.getKey());
            boolean ok = have >= e.getValue();
            String right = have + "/" + e.getValue();
            int rw = font.width(Ui.modern(right));
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, icon.getHoverName().getString(), 150 - 18 - rw - 6)), rx + 16, yy + 2,
                    ok ? Ui.TEXT : 0xFF8E8E8E, false);
            g.drawString(font, Ui.modern(right), rx + 150 - rw, yy + 2, ok ? 0xFF7FD18B : 0xFFF29A8B, false);
            i++;
        }
        boolean ok = complete(craft);
        int t = estimate(craft);
        int[] ob = openButton();
        g.drawString(font, Ui.modern("Chances estimées"), rx, ob[1] - 30, Ui.MUTED, false);
        g.drawString(font, Ui.modernBig(ok ? t + " %" : "—"), rx, ob[1] - 20, ok ? ArmurerieClient.tauxColor(t) : 0xFF6E727A, false);
        ArmurerieClient.button(g, font, ok ? "Ouvrir le plan" : "Pièces manquantes", ob[0], ob[1], ob[2], ob[3],
                ok && ArmurerieClient.in(mx, my, ob[0], ob[1], ob[2], ob[3]), true, ok);
    }

    private final Map<String, ItemStack> icons = new HashMap<>();

    private ItemStack icon(String id) {
        return icons.computeIfAbsent(id, k -> {
            var rl = net.minecraft.resources.ResourceLocation.tryParse(k);
            var item = rl == null ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
            return item == null ? new ItemStack(net.minecraft.world.item.Items.BARRIER) : new ItemStack(item);
        });
    }

    private void renderPlan(GuiGraphics g, int mx, int my) {
        title(g, craft.nom(), placedCount() + " / " + placed.length + " pièces");
        int[] bb = backButton();
        ArmurerieClient.button(g, font, "Retour", bb[0], bb[1], bb[2], bb[3], !busy() && ArmurerieClient.in(mx, my, bb[0], bb[1], bb[2], bb[3]), false, !busy());
        // plateau des pièces
        int lx = listX(), ly = listY();
        g.drawString(font, Ui.modernBold("Tes pièces"), lx, ly, Ui.TEXT, false);
        List<Integer> tray = tray();
        int rows = Math.max(1, (h - 34 - 16 - 10) / ROW);
        trayScroll = Math.max(0, Math.min(trayScroll, tray.size() - rows));
        for (int i = 0; i < rows && i + trayScroll < tray.size(); i++) {
            int slot = tray.get(i + trayScroll);
            ItemStack s = inv().getItem(slot);
            int ry = ly + 14 + i * ROW, left = left(slot);
            boolean sel = slot == selected, hover = ArmurerieClient.in(mx, my, lx, ry, LIST_W, ROW - 2);
            Ui.smoothRound(g, lx, ry, LIST_W, ROW - 2, 5, sel ? 0x38FFFFFF : hover && left > 0 ? 0x1CFFFFFF : 0x0CFFFFFF);
            ArmurerieClient.item(g, s, lx + 3, ry + 2, 16);
            int e = Armurerie.etat(s);
            String n = "×" + left;
            int nw = font.width(Ui.modern(n));
            int col = left > 0 ? Ui.TEXT : 0xFF6E727A;
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, s.getHoverName().getString(), LIST_W - 26 - nw - 6)), lx + 22, ry + 2, col, false);
            g.drawString(font, Ui.modern(Armurerie.ETAT_NOMS[e]), lx + 22, ry + 11, 0xFF000000 | Armurerie.ETAT_COULEURS[e], false);
            g.drawString(font, Ui.modern(n), lx + LIST_W - nw - 5, ry + 6, col, false);
        }
        if (tray.isEmpty()) g.drawString(font, Ui.modern("Aucune pièce sur toi."), lx, ly + 16, Ui.MUTED, false);
        // plan bleu
        int[] pb = planBox();
        g.enableScissor(pb[0], pb[1], pb[0] + pb[2], pb[1] + pb[3]);
        ArmurerieClient.blueprint(g, craft.gun(), pb[0], pb[1], pb[2], pb[3]);
        float[] f = ArmurerieClient.planFrame(pb[0], pb[1], pb[2], pb[3]);
        String selItem = selected >= 0 ? Armurerie.itemId(inv().getItem(selected)) : null;
        int hovered = -1;
        for (int i = 0; i < placed.length; i++) {
            Part p = craft.parts().get(i);
            boolean hover = ArmurerieClient.inSlot(f, p, mx, my);
            if (hover) hovered = i;
            float[] c = ArmurerieClient.slotCenter(f, p);
            g.pose().pushPose();
            if (i == shake && Util.getMillis() - shakeAt < 400) {
                float tt = (Util.getMillis() - shakeAt) / 400F;
                g.pose().translate((float) Math.sin(tt * 30) * 3 * (1 - tt), 0, 0);
            }
            boolean match = selItem != null && placed[i] < 0 && selItem.equals(p.item());
            int fill = placed[i] >= 0 ? 0x40FFFFFF : match ? 0x307FD18B : hover ? 0x26FFFFFF : 0x14FFFFFF;
            int border = i == shake && Util.getMillis() - shakeAt < 400 ? 0xFFF29A8B : match ? 0xFF9BE3A6 : 0xCCE6F0FF;
            ArmurerieClient.slot(g, f, p, fill, border);
            if (placed[i] >= 0) {
                int size = (int) Math.max(8, Math.min(16, Math.min(p.w(), p.h()) * f[2] - 2));
                ArmurerieClient.item(g, inv().getItem(placed[i]), Math.round(c[0] - size / 2F), Math.round(c[1] - size / 2F), size);
            }
            g.pose().popPose();
        }
        g.disableScissor();
        if (hovered >= 0) {
            Part p = craft.parts().get(hovered);
            String txt = placed[hovered] >= 0
                    ? p.nom() + " · " + Armurerie.ETAT_NOMS[Armurerie.etat(inv().getItem(placed[hovered]))]
                    : p.nom() + " · " + icon(p.item()).getHoverName().getString();
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            Component c = Ui.modern(txt);
            int tw = font.width(c) + 10;
            int tx = Math.min(mx + 8, x0 + w - tw - 4);
            Ui.smoothRound(g, tx, my - 18, tw, 14, 4, 0xEE0F1216);
            g.drawString(font, c, tx + 5, my - 15, Ui.TEXT, false);
            g.pose().popPose();
        }
        // barre du bas
        int by = y0 + h - 10 - 22;
        int[] ab = assembleButton();
        if (progStart >= 0 || waiting) {
            float k = progStart < 0 ? 0 : Math.min(1, (Util.getMillis() - progStart) / (craft.temps() * 1000F));
            int bx = pb[0], bw = ab[0] - 10 - pb[0];
            Ui.smoothRound(g, bx, by + 7, bw, 8, 4, 0x20FFFFFF);
            if (k > 0) Ui.smoothRound(g, bx, by + 7, Math.max(8, Math.round(bw * k)), 8, 4, 0xFFE9EDF1);
            int remain = progStart < 0 ? craft.temps() : (int) Math.ceil(craft.temps() * (1 - k));
            ArmurerieClient.button(g, font, "Montage… " + remain + " s", ab[0], ab[1], ab[2], ab[3], false, false, false);
        } else {
            int t = liveTaux();
            boolean full = placedCount() == placed.length;
            g.drawString(font, Ui.modern("Chances"), pb[0], by + 1, Ui.MUTED, false);
            g.drawString(font, Ui.modernBig(t + " %"), pb[0] + font.width(Ui.modern("Chances")) + 8, by + 2, ArmurerieClient.tauxColor(t), false);
            String hint = selected >= 0 ? "Pose la pièce à sa place sur le plan." : full ? "Tout est en place." : "Choisis une pièce dans ta liste.";
            g.drawString(font, Ui.modern(hint), pb[0], by + 14, Ui.MUTED, false);
            ArmurerieClient.button(g, font, "Assembler", ab[0], ab[1], ab[2], ab[3], full && ArmurerieClient.in(mx, my, ab[0], ab[1], ab[2], ab[3]), true, full);
        }
    }

    private void renderResult(GuiGraphics g, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        g.fill(x0, y0, x0 + w, y0 + h, 0x00000000);
        int cw = Math.min(260, w - 40), ch = 110;
        int cx = x0 + (w - cw) / 2, cy = y0 + (h - ch) / 2;
        Ui.smoothRound(g, cx, cy, cw, ch, 8, 0xF2262A30);
        boolean ok = result.kind() == 2;
        g.drawString(font, Ui.modernTitle(ok ? "Arme assemblée" : "Montage raté"), cx + 12, cy + 12, ok ? 0xFF7FD18B : 0xFFF29A8B, false);
        List<FormattedCharSequence> lines = font.split(Ui.modern(result.text()), cw - 24);
        for (int i = 0; i < Math.min(4, lines.size()); i++) g.drawString(font, lines.get(i), cx + 12, cy + 32 + i * 10, Ui.TEXT, false);
        int bw = (cw - 30) / 2;
        ArmurerieClient.button(g, font, "Nouvel essai", cx + 12, cy + ch - 30, bw, 20, ArmurerieClient.in(mx, my, cx + 12, cy + ch - 30, bw, 20), true, true);
        ArmurerieClient.button(g, font, "Retour aux armes", cx + 18 + bw, cy + ch - 30, bw, 20,
                ArmurerieClient.in(mx, my, cx + 18 + bw, cy + ch - 30, bw, 20), false, true);
        g.pose().popPose();
    }

    private void tickAssembly() {
        if (progStart < 0 || sentFinish || craft == null) return;
        if (Util.getMillis() - progStart >= craft.temps() * 1000L) {
            sentFinish = true;
            waiting = true;
            progStart = -1;
            PacketDistributor.sendToServer(new Armurerie.AssemblePayload(craft.id(), pos, 1, slots()));
        }
    }

    private List<Integer> slots() {
        List<Integer> l = new ArrayList<>();
        for (int p : placed) l.add(p);
        return l;
    }

    // ---- souris ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (crafts.isEmpty() || craft == null) return super.mouseClicked(mx, my, button);
        if (result != null) {
            int cw = Math.min(260, w - 40), ch = 110;
            int cx = x0 + (w - cw) / 2, cy = y0 + (h - ch) / 2, bw = (cw - 30) / 2;
            if (ArmurerieClient.in(mx, my, cx + 12, cy + ch - 30, bw, 20)) {
                result = null;
                resetPlan();
                if (!complete(craft)) planMode = false;
                click();
            } else if (ArmurerieClient.in(mx, my, cx + 18 + bw, cy + ch - 30, bw, 20)) {
                result = null;
                resetPlan();
                planMode = false;
                click();
            }
            return true;
        }
        if (!planMode) {
            int lx = listX(), ly = listY();
            for (int i = 0; i < listRows() && i + listScroll < crafts.size(); i++) {
                if (ArmurerieClient.in(mx, my, lx, ly + i * ROW, LIST_W, ROW - 2)) {
                    craft = crafts.get(i + listScroll);
                    touched = false;
                    zoom = 1;
                    click();
                    return true;
                }
            }
            int[] b = previewBox();
            if (ArmurerieClient.in(mx, my, b[0], b[1], b[2], b[3])) {
                dragging = true;
                touched = true;
                lastX = mx;
                lastY = my;
                return true;
            }
            int[] ob = openButton();
            if (ArmurerieClient.in(mx, my, ob[0], ob[1], ob[2], ob[3]) && complete(craft)) {
                planMode = true;
                resetPlan();
                click();
                return true;
            }
            return super.mouseClicked(mx, my, button);
        }
        if (busy()) return true;
        int[] bb = backButton();
        if (ArmurerieClient.in(mx, my, bb[0], bb[1], bb[2], bb[3])) {
            planMode = false;
            click();
            return true;
        }
        int lx = listX(), ly = listY();
        List<Integer> tray = tray();
        int rows = Math.max(1, (h - 34 - 16 - 10) / ROW);
        for (int i = 0; i < rows && i + trayScroll < tray.size(); i++) {
            if (ArmurerieClient.in(mx, my, lx, ly + 14 + i * ROW, LIST_W, ROW - 2)) {
                int slot = tray.get(i + trayScroll);
                selected = selected == slot || left(slot) <= 0 ? -1 : slot;
                click();
                return true;
            }
        }
        int[] pb = planBox();
        float[] f = ArmurerieClient.planFrame(pb[0], pb[1], pb[2], pb[3]);
        if (ArmurerieClient.in(mx, my, pb[0], pb[1], pb[2], pb[3])) {
            for (int i = placed.length - 1; i >= 0; i--) {
                Part p = craft.parts().get(i);
                if (!ArmurerieClient.inSlot(f, p, mx, my)) continue;
                if (selected >= 0) {
                    if (placed[i] < 0 && Armurerie.itemId(inv().getItem(selected)).equals(p.item()) && left(selected) > 0) {
                        placed[i] = selected;
                        if (left(selected) <= 0) selected = -1;
                        minecraft.player.playSound(net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_IRON.value(), 0.6F, 1.3F);
                    } else {
                        shake = i;
                        shakeAt = Util.getMillis();
                        minecraft.player.playSound(net.minecraft.sounds.SoundEvents.CHAIN_HIT, 0.6F, 0.7F);
                    }
                } else if (placed[i] >= 0) {
                    placed[i] = -1;
                    minecraft.player.playSound(net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_CHAIN.value(), 0.5F, 1.0F);
                }
                return true;
            }
            selected = -1;
            return true;
        }
        int[] ab = assembleButton();
        if (ArmurerieClient.in(mx, my, ab[0], ab[1], ab[2], ab[3]) && placedCount() == placed.length) {
            waiting = true;
            click();
            PacketDistributor.sendToServer(new Armurerie.AssemblePayload(craft.id(), pos, 0, slots()));
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private void click() {
        minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.6F));
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragging) {
            yaw += (float) (mx - lastX) * 1.2F;
            pitch = Math.max(-80, Math.min(80, pitch + (float) (my - lastY) * 1.2F));
            lastX = mx;
            lastY = my;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        dragging = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (!planMode) {
            int[] b = previewBox();
            if (ArmurerieClient.in(mx, my, b[0], b[1], b[2], b[3])) {
                zoom = Math.max(0.5F, Math.min(2.5F, zoom + (float) sy * 0.1F));
                return true;
            }
            listScroll -= (int) Math.signum(sy);
        } else {
            trayScroll -= (int) Math.signum(sy);
        }
        return true;
    }
}

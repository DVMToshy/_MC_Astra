package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Armurerie.Craft;
import fr.pandoramc.armes.Armurerie.Part;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/** F6 › Systèmes › Craft Arme : les admins ajoutent et règlent les crafts d'armes, puis « Actualiser » les envoie à tout le serveur. */
public class ArmurerieAdminScreen extends Screen {
    private static final class EPart {
        String nom, item;
        int x, y, w, h, rot;

        EPart(Part p) {
            nom = p.nom();
            item = p.item();
            x = p.x();
            y = p.y();
            w = p.w();
            h = p.h();
            rot = p.rot();
        }
    }

    private static final class ECraft {
        String id, nom, gun, source;
        int base, temps;
        List<EPart> parts = new ArrayList<>();

        ECraft(Craft c) {
            id = c.id();
            nom = c.nom();
            gun = c.gun();
            source = c.source();
            base = c.base();
            temps = c.temps();
            for (Part p : c.parts()) parts.add(new EPart(p));
        }
    }

    private final Screen parent;
    private final List<ECraft> crafts = new ArrayList<>();
    private int[] mods = {6, 0, -7, -15};
    private int sel, part = -1, listScroll, partScroll;
    private boolean dirty;
    private List<TaczGunList.Gun> guns;
    private final Field nameField = new Field(40), partField = new Field(40);
    private boolean draggingSlot;
    private double dragOffX, dragOffY;
    private long deleteArmed = -10000;
    private String toast = "";
    private long toastAt = -10000;

    private int x0, y0, w, h;

    public ArmurerieAdminScreen(Screen parent) {
        super(Component.literal("Craft Arme"));
        this.parent = parent;
        load();
        nameField.onChange = v -> {
            ECraft c = cur();
            if (c != null) {
                c.nom = v;
                dirty = true;
            }
        };
        partField.onChange = v -> {
            EPart p = curPart();
            if (p != null) {
                p.nom = v;
                dirty = true;
            }
        };
    }

    private void load() {
        crafts.clear();
        Armurerie.State s = Armurerie.state();
        for (Craft c : s.crafts()) crafts.add(new ECraft(c));
        mods = s.mods().clone();
        sel = Math.max(0, Math.min(sel, crafts.size() - 1));
        part = -1;
        dirty = false;
        sync();
    }

    /** Nouvel état reçu du serveur : on le reprend seulement s'il n'y a rien en cours de modification. */
    public void refresh() {
        if (!dirty) load();
    }

    private void sync() {
        ECraft c = cur();
        nameField.set(c == null ? "" : c.nom);
        EPart p = curPart();
        partField.set(p == null ? "" : p.nom);
    }

    private ECraft cur() {
        return sel >= 0 && sel < crafts.size() ? crafts.get(sel) : null;
    }

    private EPart curPart() {
        ECraft c = cur();
        return c != null && part >= 0 && part < c.parts.size() ? c.parts.get(part) : null;
    }

    private List<TaczGunList.Gun> guns() {
        if (guns == null) {
            try {
                guns = Tacz.loaded() ? TaczGunList.all() : List.of();
            } catch (RuntimeException | LinkageError e) {
                guns = List.of();
            }
        }
        return guns;
    }

    @Override
    protected void init() {
        w = Math.min(width - 16, 560);
        h = Math.min(height - 16, 290);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ---- géométrie ----

    private static final int LIST_W = 96, ROW = 20, MID_W = 130, PART_W = 90;

    private int midX() {
        return x0 + 10 + LIST_W + 10;
    }

    private int rightX() {
        return midX() + MID_W + 10;
    }

    private int rightW() {
        return x0 + w - 10 - rightX();
    }

    private int[] planBox() {
        return new int[]{rightX(), y0 + 34, rightW(), Math.round(rightW() * Armurerie.PLAN_H / (float) Armurerie.PLAN_W)};
    }

    private int listRows() {
        return Math.max(1, (h - 34 - 34) / ROW);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return ArmurerieClient.in(mx, my, x, y, w, h);
    }

    // ---- dessin ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        Ui.smoothRound(g, x0, y0, w, h, 8, 0xE61B1E22);
        g.drawString(font, Ui.modernTitle("Craft Arme"), x0 + 12, y0 + 10, Ui.TEXT, false);
        ArmurerieClient.button(g, font, "Retour", x0 + w - 10 - 60, y0 + 8, 60, 18, in(mx, my, x0 + w - 70, y0 + 8, 60, 18), false, true);
        ArmurerieClient.button(g, font, dirty ? "Actualiser" : "À jour", x0 + w - 10 - 60 - 8 - 80, y0 + 8, 80, 18,
                dirty && in(mx, my, x0 + w - 148, y0 + 8, 80, 18), true, dirty);
        renderList(g, mx, my);
        ECraft c = cur();
        if (c == null) {
            g.drawString(font, Ui.modern("Aucun craft. Crée le premier avec « Nouveau craft »."), midX(), y0 + 40, Ui.MUTED, false);
        } else {
            renderEditor(g, mx, my, c);
            renderPlan(g, mx, my, c);
        }
        if (!toast.isEmpty() && net.minecraft.Util.getMillis() - toastAt < 2500) {
            Component t = Ui.modern(toast);
            int tw = font.width(t) + 16;
            Ui.smoothRound(g, (width - tw) / 2, y0 + h - 26, tw, 18, 6, 0xEE2E3238);
            g.drawString(font, t, (width - tw) / 2 + 8, y0 + h - 21, Ui.TEXT, false);
        }
    }

    private void renderList(GuiGraphics g, int mx, int my) {
        int lx = x0 + 10, ly = y0 + 34, rows = listRows();
        listScroll = Math.max(0, Math.min(listScroll, crafts.size() - rows));
        for (int i = 0; i < rows && i + listScroll < crafts.size(); i++) {
            ECraft c = crafts.get(i + listScroll);
            int ry = ly + i * ROW;
            boolean s = i + listScroll == sel;
            Ui.smoothRound(g, lx, ry, LIST_W, ROW - 2, 5, s ? 0x30FFFFFF : in(mx, my, lx, ry, LIST_W, ROW - 2) ? 0x18FFFFFF : 0x0CFFFFFF);
            g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, c.nom.isEmpty() ? "Sans nom" : c.nom, LIST_W - 12)), lx + 6, ry + 5, Ui.TEXT, false);
        }
        int by = y0 + h - 10 - 18;
        ArmurerieClient.button(g, font, "+ Nouveau craft", lx, by, LIST_W, 18, in(mx, my, lx, by, LIST_W, 18), false,
                crafts.size() < Armurerie.MAX_CRAFTS);
    }

    // rangées de l'éditeur (milieu)
    private int rowY(int i) {
        return y0 + 34 + i * 24;
    }

    private void label(GuiGraphics g, String text, int y) {
        g.drawString(font, Ui.modern(text), midX(), y + 5, Ui.MUTED, false);
    }

    private void stepper(GuiGraphics g, int mx, int my, int y, String value) {
        int x = midX() + 62, bw = 18;
        ArmurerieClient.button(g, font, "−", x, y, bw, 18, in(mx, my, x, y, bw, 18), false, true);
        Component v = Ui.modernBold(value);
        g.drawString(font, v, x + bw + (MID_W - 62 - 2 * bw - font.width(v)) / 2, y + 5, Ui.TEXT, false);
        ArmurerieClient.button(g, font, "+", midX() + MID_W - bw, y, bw, 18, in(mx, my, midX() + MID_W - bw, y, bw, 18), false, true);
    }

    private void renderEditor(GuiGraphics g, int mx, int my, ECraft c) {
        int mx0 = midX();
        nameField.render(g, font, mx0, rowY(0), MID_W, 18, "Nom du craft");
        // arme
        label(g, "Arme", rowY(1));
        int ax = mx0 + 40, aw = MID_W - 40;
        Ui.smoothRound(g, ax, rowY(1), aw, 18, 5, in(mx, my, ax, rowY(1), aw, 18) ? 0x26FFFFFF : 0x14FFFFFF);
        String gn = ArmurerieClient.gunName(c.gun);
        g.drawString(font, Ui.modernBold("‹"), ax + 5, rowY(1) + 5, Ui.MUTED, false);
        g.drawString(font, Ui.modernBold("›"), ax + aw - 9, rowY(1) + 5, Ui.MUTED, false);
        Component gc = Ui.modern(ArmurerieClient.fit(font, gn, aw - 28));
        g.drawString(font, gc, ax + (aw - font.width(gc)) / 2, rowY(1) + 5, Ui.TEXT, false);
        label(g, "Taux de base", rowY(2));
        stepper(g, mx, my, rowY(2), c.base + " %");
        label(g, "Montage", rowY(3));
        stepper(g, mx, my, rowY(3), c.temps + " s");
        // source du plan
        label(g, "Plan", rowY(4));
        String[] short_ = {"Base", "Loot", "PNJ"};
        int cw = (MID_W - 30) / 3;
        for (int i = 0; i < 3; i++) {
            int cx = mx0 + 30 + i * cw;
            boolean on = c.source.equals(Armurerie.SOURCES[i]);
            Ui.smoothRound(g, cx + 1, rowY(4), cw - 2, 18, 5, on ? 0xFFE9EDF1 : in(mx, my, cx, rowY(4), cw, 18) ? 0x26FFFFFF : 0x14FFFFFF);
            Component t = Ui.modernBold(short_[i]);
            g.drawString(font, t, cx + (cw - font.width(t)) / 2, rowY(4) + 5, on ? 0xFF101214 : Ui.TEXT, false);
        }
        // états (pour tous les crafts)
        g.drawString(font, Ui.modern("Points par état"), mx0, rowY(5) + 4, Ui.MUTED, false);
        int ew = MID_W / 2;
        for (int i = 0; i < 4; i++) {
            int ex = mx0 + (i % 2) * ew, ey = rowY(6) + (i / 2) * 20;
            int bx = ex + ew - 44;
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, Armurerie.ETAT_NOMS[i], bx - ex - 2)), ex, ey + 5, 0xFF000000 | Armurerie.ETAT_COULEURS[i], false);
            ArmurerieClient.button(g, font, "−", bx, ey, 12, 16, in(mx, my, bx, ey, 12, 16), false, true);
            Component v = Ui.modernBold((mods[i] > 0 ? "+" : "") + mods[i]);
            g.drawString(font, v, bx + 12 + (18 - font.width(v)) / 2, ey + 4, Ui.TEXT, false);
            ArmurerieClient.button(g, font, "+", bx + 30, ey, 12, 16, in(mx, my, bx + 30, ey, 12, 16), false, true);
        }
        int by = y0 + h - 10 - 18;
        int hw = (MID_W - 6) / 2;
        ArmurerieClient.button(g, font, "Donner le plan", mx0, by, hw, 18, in(mx, my, mx0, by, hw, 18), false, true);
        boolean armed = net.minecraft.Util.getMillis() - deleteArmed < 3000;
        int dx = mx0 + hw + 6;
        Ui.smoothRound(g, dx, by, hw, 18, 5, armed ? 0xFFD9534F : in(mx, my, dx, by, hw, 18) ? 0x55D9534F : 0x30D9534F);
        Component dt = Ui.modernBold(armed ? "Confirmer" : "Supprimer");
        g.drawString(font, dt, dx + (hw - font.width(dt)) / 2, by + 5, armed ? 0xFFFFFFFF : 0xFFF2B8B5, false);
    }

    private Part toPart(EPart p) {
        return new Part(p.nom, p.item, p.x, p.y, p.w, p.h, p.rot);
    }

    private ItemStack itemOf(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        var it = rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
        return it == null ? new ItemStack(Items.BARRIER) : new ItemStack(it);
    }

    private void renderPlan(GuiGraphics g, int mx, int my, ECraft c) {
        int[] pb = planBox();
        ArmurerieClient.blueprint(g, c.gun, pb[0], pb[1], pb[2], pb[3]);
        float[] f = ArmurerieClient.planFrame(pb[0], pb[1], pb[2], pb[3]);
        g.enableScissor(pb[0], pb[1], pb[0] + pb[2], pb[1] + pb[3]);
        for (int i = 0; i < c.parts.size(); i++) {
            Part p = toPart(c.parts.get(i));
            boolean s = i == part;
            ArmurerieClient.slot(g, f, p, s ? 0x40FFFFFF : 0x18FFFFFF, s ? 0xFFFFFFFF : 0x99E6F0FF);
            float[] ct = ArmurerieClient.slotCenter(f, p);
            int size = (int) Math.max(8, Math.min(14, Math.min(p.w(), p.h()) * f[2] - 2));
            ArmurerieClient.item(g, itemOf(p.item()), Math.round(ct[0] - size / 2F), Math.round(ct[1] - size / 2F), size);
        }
        g.disableScissor();
        // liste des pièces + réglages de la pièce choisie
        int top = pb[1] + pb[3] + 8, rx = rightX(), lw = PART_W;
        int bottom = y0 + h - 10;
        int rows = Math.max(1, (bottom - 18 - 4 - top) / 18);
        partScroll = Math.max(0, Math.min(partScroll, c.parts.size() - rows));
        for (int i = 0; i < rows && i + partScroll < c.parts.size(); i++) {
            EPart p = c.parts.get(i + partScroll);
            int ry = top + i * 18;
            boolean s = i + partScroll == part;
            Ui.smoothRound(g, rx, ry, lw, 16, 4, s ? 0x30FFFFFF : in(mx, my, rx, ry, lw, 16) ? 0x18FFFFFF : 0x0CFFFFFF);
            ArmurerieClient.item(g, itemOf(p.item), rx + 2, ry + 2, 12);
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, p.nom.isEmpty() ? "Pièce" : p.nom, lw - 20)), rx + 17, ry + 4, Ui.TEXT, false);
        }
        ArmurerieClient.button(g, font, "+ Pièce", rx, bottom - 18, lw, 18, in(mx, my, rx, bottom - 18, lw, 18), false,
                c.parts.size() < Armurerie.MAX_PARTS);
        EPart p = curPart();
        int ex = rx + lw + 8, ew = x0 + w - 10 - ex;
        if (p == null) {
            List<net.minecraft.util.FormattedCharSequence> help = font.split(
                    Ui.modern("Choisis une pièce pour la régler. Fais glisser sa zone sur le plan pour la déplacer."), ew);
            for (int i = 0; i < help.size(); i++) g.drawString(font, help.get(i), ex, top + 4 + i * 10, Ui.MUTED, false);
            return;
        }
        partField.render(g, font, ex, top, ew, 16, "Nom de la pièce");
        int iy = top + 20;
        ItemStack held = itemOf(p.item);
        int hb = Math.min(66, ew - 20);
        ArmurerieClient.item(g, held, ex, iy + 1, 14);
        if (ew - 18 - hb - 4 > 20)
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, held.getHoverName().getString(), ew - 18 - hb - 4)), ex + 18, iy + 4, Ui.TEXT, false);
        ArmurerieClient.button(g, font, "Item en main", ex + ew - hb, iy, hb, 16, in(mx, my, ex + ew - hb, iy, hb, 16), false, true);
        int sy = iy + 20, bw = (ew - 12) / 4;
        String[] labels = {"L −", "L +", "H −", "H +"};
        for (int i = 0; i < 4; i++)
            ArmurerieClient.button(g, font, labels[i], ex + i * (bw + 4), sy, bw, 16, in(mx, my, ex + i * (bw + 4), sy, bw, 16), false, true);
        int ry = sy + 20;
        ArmurerieClient.button(g, font, "−15°", ex, ry, bw, 16, in(mx, my, ex, ry, bw, 16), false, true);
        ArmurerieClient.button(g, font, "+15°", ex + bw + 4, ry, bw, 16, in(mx, my, ex + bw + 4, ry, bw, 16), false, true);
        int rmx = ex + 2 * (bw + 4), rmw = ew - 2 * (bw + 4);
        Ui.smoothRound(g, rmx, ry, rmw, 16, 4, in(mx, my, rmx, ry, rmw, 16) ? 0x55D9534F : 0x30D9534F);
        Component rt = Ui.modernBold("Retirer");
        g.drawString(font, rt, rmx + (rmw - font.width(rt)) / 2, ry + 4, 0xFFF2B8B5, false);
        g.drawString(font, Ui.modern("Taille " + p.w + " × " + p.h + " · " + p.rot + "°"), ex, ry + 21, Ui.MUTED, false);
    }

    // ---- actions ----

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.6F));
    }

    private void say(String t) {
        toast = t;
        toastAt = net.minecraft.Util.getMillis();
    }

    private Armurerie.State build() {
        List<Craft> list = new ArrayList<>();
        for (ECraft c : crafts) {
            List<Part> parts = new ArrayList<>();
            for (EPart p : c.parts) parts.add(toPart(p));
            list.add(new Craft(c.id, c.nom.isBlank() ? "Arme" : c.nom.strip(), c.gun, c.base, c.temps, c.source, parts));
        }
        return new Armurerie.State(list, mods.clone());
    }

    private void send() {
        PacketDistributor.sendToServer(new Armurerie.EditPayload(Armurerie.write(build())));
        dirty = false;
    }

    private String newId() {
        Set<String> ids = new HashSet<>();
        for (ECraft c : crafts) ids.add(c.id);
        int n = crafts.size() + 1;
        while (ids.contains("arme_" + n)) n++;
        return "arme_" + n;
    }

    private void cycleGun(ECraft c, int dir) {
        List<TaczGunList.Gun> list = guns();
        if (list.isEmpty()) {
            say("TaCZ n'est pas chargé : aucune arme à choisir");
            return;
        }
        int idx = -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(c.gun)) idx = i;
        idx = Math.floorMod(idx + dir, list.size());
        c.gun = list.get(idx).id();
        dirty = true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        nameField.focused = false;
        partField.focused = false;
        if (in(mx, my, x0 + w - 70, y0 + 8, 60, 18)) {
            click();
            onClose();
            return true;
        }
        if (dirty && in(mx, my, x0 + w - 148, y0 + 8, 80, 18)) {
            click();
            send();
            return true;
        }
        // liste
        int lx = x0 + 10, ly = y0 + 34;
        for (int i = 0; i < listRows() && i + listScroll < crafts.size(); i++) {
            if (in(mx, my, lx, ly + i * ROW, LIST_W, ROW - 2)) {
                sel = i + listScroll;
                part = -1;
                sync();
                click();
                return true;
            }
        }
        if (in(mx, my, lx, y0 + h - 28, LIST_W, 18) && crafts.size() < Armurerie.MAX_CRAFTS) {
            List<TaczGunList.Gun> g = guns();
            String gun = g.isEmpty() ? "tacz:glock_17" : g.get(0).id();
            crafts.add(new ECraft(new Craft(newId(), "Nouvelle arme", gun, 50, 60, "base",
                    List.of(new Part("Canon", "pandoramc:canon_d_arme", 300, 160, 200, 40, 0)))));
            sel = crafts.size() - 1;
            part = 0;
            listScroll = Math.max(0, crafts.size() - listRows());
            dirty = true;
            sync();
            click();
            return true;
        }
        ECraft c = cur();
        if (c == null) return super.mouseClicked(mx, my, button);
        int mx0 = midX();
        if (in(mx, my, mx0, rowY(0), MID_W, 18)) {
            nameField.focused = true;
            return true;
        }
        int ax = mx0 + 40, aw = MID_W - 40;
        if (in(mx, my, ax, rowY(1), aw, 18)) {
            cycleGun(c, mx < ax + aw / 2.0 ? -1 : 1);
            click();
            return true;
        }
        int bw = 18, minus = mx0 + 62, plus = mx0 + MID_W - bw;
        int step = Screen.hasShiftDown() ? 10 : 1;
        if (in(mx, my, minus, rowY(2), bw, 18) || in(mx, my, plus, rowY(2), bw, 18)) {
            c.base = Math.max(0, Math.min(100, c.base + (mx >= plus ? step : -step)));
            dirty = true;
            click();
            return true;
        }
        if (in(mx, my, minus, rowY(3), bw, 18) || in(mx, my, plus, rowY(3), bw, 18)) {
            int st = Screen.hasShiftDown() ? 60 : 5;
            c.temps = Math.max(0, Math.min(3600, c.temps + (mx >= plus ? st : -st)));
            dirty = true;
            click();
            return true;
        }
        int cw = (MID_W - 30) / 3;
        for (int i = 0; i < 3; i++) {
            if (in(mx, my, mx0 + 30 + i * cw, rowY(4), cw, 18)) {
                c.source = Armurerie.SOURCES[i];
                dirty = true;
                click();
                return true;
            }
        }
        int ew = MID_W / 2;
        for (int i = 0; i < 4; i++) {
            int ex = mx0 + (i % 2) * ew, ey = rowY(6) + (i / 2) * 20, bx = ex + ew - 44;
            if (in(mx, my, bx, ey, 12, 16) || in(mx, my, bx + 30, ey, 12, 16)) {
                mods[i] = Math.max(-100, Math.min(100, mods[i] + (mx >= bx + 30 ? 1 : -1)));
                dirty = true;
                click();
                return true;
            }
        }
        int by = y0 + h - 28, hw = (MID_W - 6) / 2;
        if (in(mx, my, mx0, by, hw, 18)) {
            click();
            if (dirty) say("Actualise d'abord tes changements");
            else PacketDistributor.sendToServer(new Armurerie.ActionPayload("plan", c.id));
            return true;
        }
        if (in(mx, my, mx0 + hw + 6, by, hw, 18)) {
            click();
            if (net.minecraft.Util.getMillis() - deleteArmed < 3000) {
                crafts.remove(sel);
                sel = Math.max(0, sel - 1);
                part = -1;
                dirty = true;
                deleteArmed = -10000;
                sync();
            } else {
                deleteArmed = net.minecraft.Util.getMillis();
            }
            return true;
        }
        // plan : choisir / déplacer une zone
        int[] pb = planBox();
        float[] f = ArmurerieClient.planFrame(pb[0], pb[1], pb[2], pb[3]);
        if (in(mx, my, pb[0], pb[1], pb[2], pb[3])) {
            for (int i = c.parts.size() - 1; i >= 0; i--) {
                Part p = toPart(c.parts.get(i));
                if (!ArmurerieClient.inSlot(f, p, mx, my)) continue;
                part = i;
                sync();
                draggingSlot = true;
                dragOffX = (mx - f[0]) / f[2] - p.x();
                dragOffY = (my - f[1]) / f[2] - p.y();
                return true;
            }
            part = -1;
            sync();
            return true;
        }
        int top = pb[1] + pb[3] + 8, rx = rightX(), lw = PART_W, bottom = y0 + h - 10;
        int rows = Math.max(1, (bottom - 18 - 4 - top) / 18);
        for (int i = 0; i < rows && i + partScroll < c.parts.size(); i++) {
            if (in(mx, my, rx, top + i * 18, lw, 16)) {
                part = i + partScroll;
                sync();
                click();
                return true;
            }
        }
        if (in(mx, my, rx, bottom - 18, lw, 18) && c.parts.size() < Armurerie.MAX_PARTS) {
            c.parts.add(new EPart(new Part("Pièce " + (c.parts.size() + 1), "pandoramc:vis", 340, 180, 100, 40, 0)));
            part = c.parts.size() - 1;
            partScroll = Math.max(0, c.parts.size() - rows);
            dirty = true;
            sync();
            click();
            return true;
        }
        EPart p = curPart();
        if (p != null) {
            int ex = rx + lw + 8, ew2 = x0 + w - 10 - ex;
            if (in(mx, my, ex, top, ew2, 16)) {
                partField.focused = true;
                return true;
            }
            int iy = top + 20;
            int hb = Math.min(66, ew2 - 20);
            if (in(mx, my, ex + ew2 - hb, iy, hb, 16)) {
                ItemStack hand = minecraft.player.getMainHandItem();
                click();
                if (hand.isEmpty()) say("Prends la pièce en main d'abord");
                else {
                    p.item = Armurerie.itemId(hand);
                    dirty = true;
                }
                return true;
            }
            int sy = iy + 20, bw4 = (ew2 - 12) / 4, d = Screen.hasShiftDown() ? 40 : 10;
            for (int i = 0; i < 4; i++) {
                if (in(mx, my, ex + i * (bw4 + 4), sy, bw4, 16)) {
                    if (i == 0) p.w = Math.max(6, p.w - d);
                    if (i == 1) p.w = Math.min(Armurerie.PLAN_W, p.w + d);
                    if (i == 2) p.h = Math.max(6, p.h - d);
                    if (i == 3) p.h = Math.min(Armurerie.PLAN_H, p.h + d);
                    dirty = true;
                    click();
                    return true;
                }
            }
            int ry = sy + 20;
            if (in(mx, my, ex, ry, bw4, 16) || in(mx, my, ex + bw4 + 4, ry, bw4, 16)) {
                p.rot = Armurerie.angle(p.rot + (mx >= ex + bw4 + 4 ? 15 : -15));
                dirty = true;
                click();
                return true;
            }
            int rmx = ex + 2 * (bw4 + 4), rmw = ew2 - 2 * (bw4 + 4);
            if (in(mx, my, rmx, ry, rmw, 16)) {
                if (c.parts.size() <= 1) say("Un craft garde au moins une pièce");
                else {
                    c.parts.remove(part);
                    part = -1;
                    dirty = true;
                    sync();
                }
                click();
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        EPart p = curPart();
        if (draggingSlot && p != null) {
            int[] pb = planBox();
            float[] f = ArmurerieClient.planFrame(pb[0], pb[1], pb[2], pb[3]);
            int nx = (int) Math.round((mx - f[0]) / f[2] - dragOffX), ny = (int) Math.round((my - f[1]) / f[2] - dragOffY);
            p.x = Math.max(-p.w / 2, Math.min(Armurerie.PLAN_W - p.w / 2, nx));
            p.y = Math.max(-p.h / 2, Math.min(Armurerie.PLAN_H - p.h / 2, ny));
            dirty = true;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        draggingSlot = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (mx < midX()) listScroll -= (int) Math.signum(sy);
        else partScroll -= (int) Math.signum(sy);
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (nameField.charTyped(c) || partField.charTyped(c)) return true;
        return super.charTyped(c, mods);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (nameField.keyPressed(key) || partField.keyPressed(key)) return true;
        EPart p = curPart();
        if (p != null && key >= 262 && key <= 265) {
            int d = Screen.hasShiftDown() ? 10 : 2;
            if (key == 262) p.x += d;
            if (key == 263) p.x -= d;
            if (key == 264) p.y += d;
            if (key == 265) p.y -= d;
            dirty = true;
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}

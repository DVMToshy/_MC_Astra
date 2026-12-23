package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Armurerie.Craft;
import fr.pandoramc.armes.Armurerie.Part;
import fr.pandoramc.armes.ArmurierBlock;
import fr.pandoramc.armes.Epaves;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.client.Categories.Categorie;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * F6 › Systèmes › Craft › Craft Arme : les admins ajoutent et règlent les crafts d'armes (pièces = ingrédients, morceaux du
 * modèle 3D de chaque pièce, ordre de montage, serrages), puis « Actualiser » les envoie à tout le serveur.
 */
public class ArmurerieAdminScreen extends Screen {
    private static final class EPart {
        String nom, item;
        List<String> os;
        List<Integer> apres;
        boolean serrage;

        EPart(Part p) {
            nom = p.nom();
            item = p.item();
            os = new ArrayList<>(p.os());
            apres = new ArrayList<>(p.apres());
            serrage = p.serrage();
        }
    }

    private static final class ERar {
        String id, nom;
        int taux;

        ERar(String id, String nom, int taux) {
            this.id = id;
            this.nom = nom;
            this.taux = taux;
        }
    }

    private static final class ECraft {
        String id, nom, gun, source, rarete;
        int base, temps, epaves, ferraille;
        boolean difficile;
        List<EPart> parts = new ArrayList<>();
        /** Tables où l'arme se monte (vide = toutes). */
        List<String> tables;

        ECraft(Craft c) {
            id = c.id();
            nom = c.nom();
            gun = c.gun();
            source = c.source();
            rarete = c.rarete();
            difficile = c.difficile();
            tables = new ArrayList<>(c.tables());
            epaves = c.epaves();
            ferraille = c.ferraille();
            base = c.base();
            temps = c.temps();
            for (Part p : c.parts()) parts.add(new EPart(p));
        }
    }

    private static final String[] MOD_NOMS = {"Neuf", "Bon", "Usé", "Abîmé", "Bien serré", "Mal serré", "Mal posée"};
    private static final int[] MOD_COULEURS = {0x7FD18B, 0xCFD6DF, 0xE8B65C, 0xF29A8B, 0xBDF5C6, 0xF29A8B, 0xE8B65C};

    private final Screen parent;
    private final List<ECraft> crafts = new ArrayList<>();
    private int[] mods = {6, 0, -7, -15, 3, -12, -2};
    private int sel, part = -1, listScroll, partScroll, boneScroll;
    private boolean dirty;
    private List<TaczGunList.Gun> guns;
    /** Type TaCZ de chaque arme (rempli avec {@link #guns()}). */
    private final Map<String, String> types = new HashMap<>();
    /** Catégories repliées dans la liste, gardées d'une ouverture à l'autre. */
    private static final Set<Categorie> REPLIEES = new HashSet<>();
    private final Field nameField = new Field(40), partField = new Field(40), rarField = new Field(24);
    private final List<ERar> raretes = new ArrayList<>();
    /** Éditeur des raretés affiché à droite à la place des pièces. */
    private boolean rarMode;
    /** Choix des tables du craft, affiché au même endroit. */
    private boolean tabMode;
    /** Ce que laisse un montage raté, affiché au même endroit. */
    private boolean ratMode;
    private final List<String> toutes = ArmurierBlock.tables();
    private int rarSel = -1;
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
        rarField.onChange = v -> {
            if (rarSel >= 0 && rarSel < raretes.size()) {
                raretes.get(rarSel).nom = v;
                dirty = true;
            }
        };
    }

    private void load() {
        crafts.clear();
        Armurerie.State s = Armurerie.state();
        for (Craft c : s.crafts()) crafts.add(new ECraft(c));
        mods = s.mods().clone();
        raretes.clear();
        for (Armurerie.Rarete r : s.raretes()) raretes.add(new ERar(r.id(), r.nom(), r.taux()));
        rarSel = -1;
        rarField.set("");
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
        boneScroll = 0;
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
            for (TaczGunList.Gun gun : guns) types.put(gun.id(), gun.type());
        }
        return guns;
    }

    private Object model(ECraft c) {
        return Tacz.loaded() ? TaczParts.modelFor(c.gun) : null;
    }

    private List<String> modelBones(ECraft c) {
        Object m = model(c);
        return m == null ? List.of() : TaczParts.bonesOf(m);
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

    private static final int LIST_W = 96, ROW = 18, MID_W = 130, PART_W = 90;

    private int midX() {
        return x0 + 10 + LIST_W + 10;
    }

    private int rightX() {
        return midX() + MID_W + 10;
    }

    private int rightW() {
        return x0 + w - 10 - rightX();
    }

    private int[] preview() {
        return new int[]{rightX(), y0 + 34, rightW(), Math.max(50, (h - 34) / 3)};
    }

    private int listRows() {
        return Math.max(1, (h - 34 - 34) / ROW);
    }

    private int rowY(int i) {
        return y0 + 34 + i * 21;
    }

    /**
     * Points (Neuf, Bon, Usé, Abîmé, serrage parfait, serrage raté), communs à tous les crafts : affichés à droite
     * quand aucune pièce n'est choisie, une ligne chacun.
     */
    private int modY(int i) {
        int top = top2() + 14, row = Math.max(11, Math.min(15, (y0 + h - 10 - top) / 7));
        return top + i * row;
    }

    private int modX() {
        return edX() + edW() - 48;
    }

    private int top2() {
        int[] p = preview();
        return p[1] + p[3] + 6;
    }

    private int edX() {
        return rightX() + PART_W + 8;
    }

    private int edW() {
        return x0 + w - 10 - edX();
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
        ArmurerieClient.button(g, font, "Retour", x0 + w - 70, y0 + 8, 60, 18, in(mx, my, x0 + w - 70, y0 + 8, 60, 18), false, true);
        ArmurerieClient.button(g, font, dirty ? "Actualiser" : "À jour", x0 + w - 156, y0 + 8, 80, 18,
                dirty && in(mx, my, x0 + w - 156, y0 + 8, 80, 18), true, dirty);
        renderList(g, mx, my);
        ECraft c = cur();
        if (c == null) {
            g.drawString(font, Ui.modern("Aucun craft. Crée le premier avec « Nouveau craft »."), midX(), y0 + 40, Ui.MUTED, false);
        } else {
            renderEditor(g, mx, my, c);
            if (rarMode) renderRaretes(g, mx, my);
            else if (tabMode) renderTables(g, mx, my, c);
            else if (ratMode) renderRate(g, mx, my, c);
            else renderParts(g, mx, my, c);
        }
        if (!toast.isEmpty() && Util.getMillis() - toastAt < 2500) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 500);
            Component t = Ui.modern(toast);
            int tw = font.width(t) + 16;
            Ui.smoothRound(g, (width - tw) / 2, y0 + h - 26, tw, 18, 6, 0xEE2E3238);
            g.drawString(font, t, (width - tw) / 2 + 8, y0 + h - 21, Ui.TEXT, false);
            g.pose().popPose();
        }
    }

    /** Une ligne de la liste : le titre d'une catégorie ({@code craft} = -1) ou un craft. */
    private record Ligne(Categorie cat, int craft) {
    }

    /** Les crafts rangés par catégorie d'arme ; une catégorie repliée ne montre que son titre. */
    private List<Ligne> lignes() {
        List<Ligne> out = new ArrayList<>();
        for (Categorie cat : Categories.TOUTES) {
            boolean titre = false;
            for (int i = 0; i < crafts.size(); i++) {
                if (Categories.de(typeOf(crafts.get(i))) != cat) continue;
                if (!titre) out.add(new Ligne(cat, -1));
                titre = true;
                if (!REPLIEES.contains(cat)) out.add(new Ligne(cat, i));
            }
        }
        return out;
    }

    /** Déplie la catégorie du craft choisi et fait défiler la liste jusqu'à lui. */
    private void montreSel() {
        ECraft c = cur();
        if (c == null) return;
        REPLIEES.remove(Categories.de(typeOf(c)));
        List<Ligne> l = lignes();
        for (int i = 0; i < l.size(); i++) if (l.get(i).craft() == sel) listScroll = Math.max(i - listRows() + 1, Math.min(listScroll, Math.max(0, i - 1)));
    }

    private void renderList(GuiGraphics g, int mx, int my) {
        int lx = x0 + 10, ly = y0 + 34, rows = listRows();
        List<Ligne> lignes = lignes();
        listScroll = Math.max(0, Math.min(listScroll, lignes.size() - rows));
        for (int i = 0; i < rows && i + listScroll < lignes.size(); i++) {
            Ligne l = lignes.get(i + listScroll);
            int ry = ly + i * ROW;
            boolean hover = in(mx, my, lx, ry, LIST_W, ROW - 2);
            if (l.craft() < 0) {
                boolean ferme = REPLIEES.contains(l.cat());
                fleche(g, lx + 2, ry + 6, ferme, hover ? Ui.TEXT : Ui.MUTED);
                g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, l.cat().nom(), LIST_W - 28)), lx + 11, ry + 3, hover ? Ui.TEXT : Ui.MUTED, false);
                int n = 0;
                for (ECraft c : crafts) if (Categories.de(typeOf(c)) == l.cat()) n++;
                Component nb = Ui.modern(String.valueOf(n));
                g.drawString(font, nb, lx + LIST_W - 4 - font.width(nb), ry + 3, 0xFF6E727A, false);
                continue;
            }
            ECraft c = crafts.get(l.craft());
            Ui.smoothRound(g, lx, ry, LIST_W, ROW - 2, 5, l.craft() == sel ? 0x30FFFFFF : hover ? 0x18FFFFFF : 0x0CFFFFFF);
            // plan trouvé : une pastille de la couleur de sa rareté, juste après le nom
            boolean loot = c.source.equals("loot") && !raretes.isEmpty();
            Component nom = Ui.modernBold(ArmurerieClient.fit(font, c.nom.isEmpty() ? "Sans nom" : c.nom, LIST_W - (loot ? 24 : 12)));
            g.drawString(font, nom, lx + 6, ry + 3, Ui.TEXT, false);
            if (loot) {
                ERar r = rarOf(c);
                Ui.smoothRound(g, lx + 6 + font.width(nom) + 4, ry + 5, 6, 6, 3, rarColor(raretes.indexOf(r)));
                if (hover) g.renderTooltip(font, Component.literal(r.nom), mx, my);
            }
        }
        int by = y0 + h - 28;
        ArmurerieClient.button(g, font, "+ Nouveau craft", lx, by, LIST_W, 18, in(mx, my, lx, by, LIST_W, 18), false, crafts.size() < Armurerie.MAX_CRAFTS);
    }

    /** Petit triangle : vers la droite = replié, vers le bas = déplié. */
    private static void fleche(GuiGraphics g, int x, int y, boolean ferme, int color) {
        for (int k = 0; k < 3; k++) {
            if (ferme) g.fill(x + 1 + k, y + k, x + 2 + k, y + 5 - k, color);
            else g.fill(x + k, y + 1 + k, x + 5 - k, y + 2 + k, color);
        }
    }

    private void label(GuiGraphics g, String text, int y) {
        g.drawString(font, Ui.modern(text), midX(), y + 4, Ui.MUTED, false);
    }

    private void renderEditor(GuiGraphics g, int mx, int my, ECraft c) {
        int mx0 = midX();
        nameField.render(g, font, mx0, rowY(0), MID_W, 18, "Nom du craft");
        label(g, "Arme", rowY(1));
        int ax = mx0 + 34, aw = MID_W - 34;
        Ui.smoothRound(g, ax, rowY(1), aw, 18, 5, in(mx, my, ax, rowY(1), aw, 18) ? 0x26FFFFFF : 0x14FFFFFF);
        ArmurerieClient.item(g, ArmurerieClient.gun(c.gun), ax + 3, rowY(1) + 1, 16);
        g.drawString(font, Ui.modern(ArmurerieClient.fit(font, ArmurerieClient.gunName(c.gun), aw - 36)), ax + 22, rowY(1) + 4, Ui.TEXT, false);
        g.drawString(font, Ui.modernBold("›"), ax + aw - 9, rowY(1) + 4, Ui.MUTED, false);
        label(g, "Taux de base", rowY(2));
        int sx = mx0 + 62;
        ArmurerieClient.button(g, font, "−", sx, rowY(2), 18, 18, in(mx, my, sx, rowY(2), 18, 18), false, true);
        Component v = Ui.modernBold(c.base + " %");
        g.drawString(font, v, sx + 18 + (MID_W - 62 - 36 - font.width(v)) / 2, rowY(2) + 4, Ui.TEXT, false);
        ArmurerieClient.button(g, font, "+", mx0 + MID_W - 18, rowY(2), 18, 18, in(mx, my, mx0 + MID_W - 18, rowY(2), 18, 18), false, true);
        label(g, "Plan", rowY(3));
        String[] chips = {"Base", "Loot", "PNJ"};
        int cw = (MID_W - 30) / 3;
        for (int i = 0; i < 3; i++) {
            int cx = mx0 + 30 + i * cw;
            boolean on = c.source.equals(Armurerie.SOURCES[i]);
            Ui.smoothRound(g, cx + 1, rowY(3), cw - 2, 18, 5, on ? 0xFFE9EDF1 : in(mx, my, cx, rowY(3), cw, 18) ? 0x26FFFFFF : 0x14FFFFFF);
            Component t = Ui.modernBold(chips[i]);
            g.drawString(font, t, cx + (cw - font.width(t)) / 2, rowY(3) + 4, on ? 0xFF101214 : Ui.TEXT, false);
        }
        label(g, "Montage", rowY(4));
        String[] dif = {"Facile", "Difficile"};
        int dw = (MID_W - 44) / 2;
        for (int i = 0; i < 2; i++) {
            int cx = mx0 + 44 + i * dw;
            boolean on = c.difficile == (i == 1);
            Ui.smoothRound(g, cx + 1, rowY(4), dw - 2, 18, 5, on ? 0xFFE9EDF1 : in(mx, my, cx, rowY(4), dw, 18) ? 0x26FFFFFF : 0x14FFFFFF);
            Component t = Ui.modernBold(dif[i]);
            g.drawString(font, t, cx + (dw - font.width(t)) / 2, rowY(4) + 4, on ? 0xFF101214 : Ui.TEXT, false);
        }
        if (in(mx, my, mx0, rowY(4), MID_W, 18))
            g.renderTooltip(font, Component.literal(c.difficile ? "Pas de silhouette de l'arme pendant le montage" : "La silhouette de l'arme guide le montage"), mx, my);
        if (c.source.equals("loot")) {
            label(g, "Rareté", rowY(5));
            int rx = mx0 + 40, rw = MID_W - 40;
            ERar r = rarOf(c);
            Ui.smoothRound(g, rx, rowY(5), rw, 18, 5, in(mx, my, rx, rowY(5), rw, 18) ? 0x26FFFFFF : 0x14FFFFFF);
            g.drawString(font, Ui.modernBold("‹"), rx + 5, rowY(5) + 4, Ui.MUTED, false);
            g.drawString(font, Ui.modernBold("›"), rx + rw - 9, rowY(5) + 4, Ui.MUTED, false);
            Component rc = Ui.modernBold(ArmurerieClient.fit(font, r == null ? "?" : r.nom, rw - 28));
            g.drawString(font, rc, rx + (rw - font.width(rc)) / 2, rowY(5) + 4, rarColor(raretes.indexOf(r)), false);
        }
        int by = y0 + h - 28, hw = (MID_W - 6) / 2;
        ArmurerieClient.button(g, font, "Tables " + (c.tables.isEmpty() ? toutes.size() : c.tables.size()) + "/" + toutes.size(), mx0, rowY(6), hw, 18,
                in(mx, my, mx0, rowY(6), hw, 18), tabMode, true);
        ArmurerieClient.button(g, font, "Raretés", mx0 + hw + 6, rowY(6), hw, 18,
                in(mx, my, mx0 + hw + 6, rowY(6), hw, 18), rarMode, true);
        String reste = "Si raté : " + c.epaves + (c.epaves > 1 ? " armes + " : " arme + ") + ferraille(c) + " ferr.";
        ArmurerieClient.button(g, font, ArmurerieClient.fit(font, reste, MID_W - 10), mx0, rowY(7), MID_W, 18,
                in(mx, my, mx0, rowY(7), MID_W, 18), ratMode, true);
        ArmurerieClient.button(g, font, "Donner le plan", mx0, by, hw, 18, in(mx, my, mx0, by, hw, 18), false, true);
        boolean armed = Util.getMillis() - deleteArmed < 3000;
        int dx = mx0 + hw + 6;
        Ui.smoothRound(g, dx, by, hw, 18, 5, armed ? 0xFFD9534F : in(mx, my, dx, by, hw, 18) ? 0x55D9534F : 0x30D9534F);
        Component dt = Ui.modernBold(armed ? "Confirmer" : "Supprimer");
        g.drawString(font, dt, dx + (hw - font.width(dt)) / 2, by + 4, armed ? 0xFFFFFFFF : 0xFFF2B8B5, false);
    }

    /** Aperçu de profil : toute l'arme, ou l'arme en transparence et la pièce choisie en couleur. */
    private void renderPreview(GuiGraphics g, ECraft c) {
        int[] p = preview();
        Ui.smoothRound(g, p[0], p[1], p[2], p[3], 6, 0x14FFFFFF);
        Object m = model(c);
        if (m == null) {
            Component t = Ui.modern(Tacz.loaded() ? "Modèle de l'arme introuvable" : "TaCZ n'est pas chargé");
            g.drawString(font, t, p[0] + (p[2] - font.width(t)) / 2, p[1] + p[3] / 2 - 4, Ui.MUTED, false);
            return;
        }
        List<Set<String>> all = new ArrayList<>();
        Set<String> union = new HashSet<>();
        for (EPart e : c.parts) {
            all.add(new HashSet<>(e.os));
            union.addAll(e.os);
        }
        Set<String> whole = union.isEmpty() ? null : union;
        float[] b = TaczParts.boxOf(m, whole, Set.of());
        if (b[3] - b[0] <= 0 || b[4] - b[1] <= 0) return;
        float k = Math.min((p[2] - 16) / (b[3] - b[0]), (p[3] - 12) / (b[4] - b[1]));
        g.enableScissor(p[0], p[1], p[0] + p[2], p[1] + p[3]);
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(p[0] + p[2] / 2F, p[1] + p[3] / 2F, 120);
        ps.scale(k, k, k);
        ps.translate(-(b[0] + b[3]) / 2, -(b[1] + b[4]) / 2, -(b[2] + b[5]) / 2);
        g.flush();
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        EPart sp = curPart();
        if (sp == null) {
            TaczParts.draw(ps, g.bufferSource(), m, whole, Set.of(), 1, 1, 1, 1);
        } else {
            if (!sp.os.isEmpty()) TaczParts.draw(ps, g.bufferSource(), m, new HashSet<>(sp.os), TaczParts.others(all, part), 1, 1, 1, 1);
            g.flush();
            TaczParts.draw(ps, g.bufferSource(), m, whole, Set.of(), 0.7F, 0.8F, 0.95F, 0.18F);
        }
        g.flush();
        ps.popPose();
        g.disableScissor();
    }

    private void renderParts(GuiGraphics g, int mx, int my, ECraft c) {
        renderPreview(g, c);
        int top = top2(), rx = rightX(), bottom = y0 + h - 10;
        int rows = Math.max(1, (bottom - 40 - top) / 16);
        partScroll = Math.max(0, Math.min(partScroll, c.parts.size() - rows));
        for (int i = 0; i < rows && i + partScroll < c.parts.size(); i++) {
            EPart p = c.parts.get(i + partScroll);
            int ry = top + i * 16;
            boolean s = i + partScroll == part;
            Ui.smoothRound(g, rx, ry, PART_W, 14, 4, s ? 0x30FFFFFF : in(mx, my, rx, ry, PART_W, 14) ? 0x18FFFFFF : 0x0CFFFFFF);
            ArmurerieClient.item(g, Pages.icon(p.item), rx + 2, ry + 1, 12);
            String n = (i + partScroll + 1) + ". " + (p.nom.isEmpty() ? "Pièce" : p.nom);
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, n, PART_W - 18)), rx + 16, ry + 2, Ui.TEXT, false);
        }
        ArmurerieClient.button(g, font, "+ Pièce", rx, bottom - 38, PART_W, 16, in(mx, my, rx, bottom - 38, PART_W, 16), false,
                c.parts.size() < Armurerie.MAX_PARTS);
        ArmurerieClient.button(g, font, "Découper l'arme", rx, bottom - 18, PART_W, 16, in(mx, my, rx, bottom - 18, PART_W, 16), false, true);
        EPart p = curPart();
        int ex = edX(), ew = edW();
        if (p == null) {
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, "Points (tous les crafts)", ew)), ex, top + 2, Ui.MUTED, false);
            for (int i = 0; i < 7; i++) {
                int ey = modY(i), bx = modX();
                g.drawString(font, Ui.modern(MOD_NOMS[i]), ex, ey + 2, 0xFF000000 | MOD_COULEURS[i], false);
                ArmurerieClient.button(g, font, "−", bx, ey, 13, 13, in(mx, my, bx, ey, 13, 13), false, true);
                Component mv = Ui.modernBold((mods[i] > 0 ? "+" : "") + mods[i]);
                g.drawString(font, mv, bx + 13 + (22 - font.width(mv)) / 2, ey + 2, Ui.TEXT, false);
                ArmurerieClient.button(g, font, "+", bx + 35, ey, 13, 13, in(mx, my, bx + 35, ey, 13, 13), false, true);
            }
            return;
        }
        partField.render(g, font, ex, top, ew, 15, "Nom de la pièce");
        int iy = top + 19, hb = Math.min(70, ew / 2);
        ItemStack it = Pages.icon(p.item);
        ArmurerieClient.item(g, it, ex, iy + 1, 13);
        g.drawString(font, Ui.modern(ArmurerieClient.fit(font, it.getHoverName().getString(), ew - hb - 22)), ex + 16, iy + 3, Ui.TEXT, false);
        ArmurerieClient.button(g, font, "Item en main", ex + ew - hb, iy, hb, 15, in(mx, my, ex + ew - hb, iy, hb, 15), false, true);
        int ty = iy + 19, tw = (ew - 4) / 2;
        Ui.smoothRound(g, ex, ty, tw, 15, 4, p.serrage ? 0xFFE9EDF1 : in(mx, my, ex, ty, tw, 15) ? 0x26FFFFFF : 0x14FFFFFF);
        Component st = Ui.modernBold(p.serrage ? "Serrage : oui" : "Serrage : non");
        g.drawString(font, st, ex + (tw - font.width(st)) / 2, ty + 3, p.serrage ? 0xFF101214 : Ui.TEXT, false);
        int rmx = ex + tw + 4;
        Ui.smoothRound(g, rmx, ty, tw, 15, 4, in(mx, my, rmx, ty, tw, 15) ? 0x55D9534F : 0x30D9534F);
        Component rt = Ui.modernBold("Retirer");
        g.drawString(font, rt, rmx + (tw - font.width(rt)) / 2, ty + 3, 0xFFF2B8B5, false);
        int[] chipsEnd = afterChips(g, mx, my, c, p, ex, ty + 19, ew, true);
        int by = chipsEnd[1] + 16;
        g.drawString(font, Ui.modern("Morceaux du modèle"), ex, by, Ui.MUTED, false);
        List<String> bones = modelBones(c);
        int brows = Math.max(1, (bottom - (by + 11)) / 11);
        boneScroll = Math.max(0, Math.min(boneScroll, bones.size() - brows));
        for (int i = 0; i < brows && i + boneScroll < bones.size(); i++) {
            String bn = bones.get(i + boneScroll);
            int ry = by + 11 + i * 11;
            boolean on = p.os.contains(bn);
            String owner = "";
            for (int k = 0; k < c.parts.size(); k++) if (k != part && c.parts.get(k).os.contains(bn)) owner = "  (pièce " + (k + 1) + ")";
            Ui.smoothRound(g, ex, ry + 1, 8, 8, 2, on ? 0xFF7FD18B : 0x26FFFFFF);
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, bn + owner, ew - 12)), ex + 11, ry + 1, on ? Ui.TEXT : 0xFF8E8E8E, false);
        }
        if (bones.isEmpty()) g.drawString(font, Ui.modern("Aucun (modèle introuvable)"), ex, by + 11, 0xFF6E727A, false);
    }

    /**
     * Puces « Après : 1 2 3… » (les pièces qui doivent être posées avant celle-ci). Dessine si {@code draw}, sinon
     * renvoie la puce sous la souris dans [0] (-1 = aucune). [1] = y de la dernière ligne.
     */
    private int[] afterChips(GuiGraphics g, double mx, double my, ECraft c, EPart p, int ex, int ay, int ew, boolean draw) {
        Component lbl = Ui.modern("Après :");
        if (draw) g.drawString(font, lbl, ex, ay + 2, Ui.MUTED, false);
        int cx = ex + font.width(lbl) + 4, cy = ay, hit = -1;
        for (int i = 0; i < c.parts.size(); i++) {
            if (i == part) continue;
            Component t = Ui.modernBold(String.valueOf(i + 1));
            int cw = font.width(t) + 8;
            if (cx + cw > ex + ew) {
                cx = ex;
                cy += 13;
            }
            boolean hover = in(mx, my, cx, cy, cw, 12);
            if (hover) hit = i;
            if (draw) {
                boolean on = p.apres.contains(i);
                Ui.smoothRound(g, cx, cy, cw, 12, 3, on ? 0xFFE9EDF1 : hover ? 0x26FFFFFF : 0x14FFFFFF);
                g.drawString(font, t, cx + 4, cy + 2, on ? 0xFF101214 : Ui.TEXT, false);
            }
            cx += cw + 3;
        }
        return new int[]{hit, cy};
    }

    // ---- tables où l'arme se monte ----

    private static final int TAB_ROW = 21;

    private void renderTables(GuiGraphics g, int mx, int my, ECraft c) {
        int rx = rightX(), rw = rightW();
        g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, "Tables pour : " + (c.nom.isBlank() ? "Arme" : c.nom), rw)), rx, y0 + 36, Ui.TEXT, false);
        g.drawString(font, Ui.modern(ArmurerieClient.fit(font, "Coche les tables où cette arme peut être montée.", rw)), rx, y0 + 48, Ui.MUTED, false);
        for (int i = 0; i < toutes.size(); i++) {
            String t = toutes.get(i);
            int ry = rarTop() + i * TAB_ROW;
            boolean on = c.tables.isEmpty() || c.tables.contains(t);
            Ui.smoothRound(g, rx, ry, rw, TAB_ROW - 2, 5, in(mx, my, rx, ry, rw, TAB_ROW - 2) ? 0x26FFFFFF : on ? 0x1CFFFFFF : 0x0CFFFFFF);
            Ui.smoothRound(g, rx + 6, ry + 5, 9, 9, 2, on ? 0xFF7FD18B : 0x26FFFFFF);
            ArmurerieClient.item(g, Pages.icon(t), rx + 20, ry + 1, 17);
            g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, ArmurierBlock.nom(t), rw - 48)), rx + 42, ry + 6, on ? Ui.TEXT : 0xFF8E8E8E, false);
        }
        int by = rarTop() + toutes.size() * TAB_ROW + 2;
        boolean all = c.tables.isEmpty();
        ArmurerieClient.button(g, font, all ? "Toutes cochées" : "Tout cocher", rx, by, 90, 15, !all && in(mx, my, rx, by, 90, 15), false, !all);
    }

    private boolean clickTables(double mx, double my, ECraft c) {
        int rx = rightX(), rw = rightW();
        for (int i = 0; i < toutes.size(); i++) {
            if (!in(mx, my, rx, rarTop() + i * TAB_ROW, rw, TAB_ROW - 2)) continue;
            String t = toutes.get(i);
            List<String> now = new ArrayList<>(c.tables.isEmpty() ? toutes : c.tables);
            if (!now.remove(t)) now.add(t);
            click();
            if (now.isEmpty()) {
                say("Il faut au moins une table");
                return true;
            }
            c.tables = now.size() == toutes.size() ? new ArrayList<>() : now;
            dirty = true;
            return true;
        }
        if (!c.tables.isEmpty() && in(mx, my, rx, rarTop() + toutes.size() * TAB_ROW + 2, 90, 15)) {
            c.tables = new ArrayList<>();
            dirty = true;
            click();
            return true;
        }
        return false;
    }

    // ---- ce que laisse un montage raté ----

    private static final int RATE_ROW = 26;

    /** Type TaCZ de l'arme du craft (vide si inconnu). */
    private String typeOf(ECraft c) {
        guns();
        return types.getOrDefault(c.gun, "");
    }

    private int ferraille(ECraft c) {
        return c.ferraille == Epaves.AUTO ? Epaves.ferrailleAuto(typeOf(c)) : c.ferraille;
    }

    private void renderRate(GuiGraphics g, int mx, int my, ECraft c) {
        int rx = rightX(), rw = rightW(), minus = rx + rw - 76, plus = rx + rw - 20;
        g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, "Montage raté : " + (c.nom.isBlank() ? "Arme" : c.nom), rw)), rx, y0 + 36, Ui.TEXT, false);
        g.drawString(font, Ui.modern(ArmurerieClient.fit(font, "Ce que le joueur récupère quand il rate cette arme.", rw)), rx, y0 + 48, Ui.MUTED, false);
        String[] items = {Epaves.epave(typeOf(c)), Epaves.FERRAILLE};
        String[] vals = {String.valueOf(c.epaves), c.ferraille == Epaves.AUTO ? "Auto " + ferraille(c) : String.valueOf(c.ferraille)};
        for (int i = 0; i < 2; i++) {
            int ry = rarTop() + i * RATE_ROW;
            Ui.smoothRound(g, rx, ry, rw, RATE_ROW - 3, 5, 0x14FFFFFF);
            ItemStack it = Pages.icon(items[i]);
            ArmurerieClient.item(g, it, rx + 4, ry + 2, 19);
            g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, it.getHoverName().getString(), rw - 108)), rx + 28, ry + 7, Ui.TEXT, false);
            ArmurerieClient.button(g, font, "−", minus, ry + 4, 15, 15, in(mx, my, minus, ry + 4, 15, 15), false, true);
            Component v = Ui.modernBold(vals[i]);
            g.drawString(font, v, minus + 15 + (plus - minus - 15 - font.width(v)) / 2, ry + 7, Ui.TEXT, false);
            ArmurerieClient.button(g, font, "+", plus, ry + 4, 15, 15, in(mx, my, plus, ry + 4, 15, 15), false, true);
        }
        g.drawString(font, Ui.modern(ArmurerieClient.fit(font, "Auto : plus l'arme est grosse, plus il y a de ferraille.", rw)),
                rx, rarTop() + 2 * RATE_ROW + 4, Ui.MUTED, false);
    }

    private boolean clickRate(double mx, double my, ECraft c) {
        int rx = rightX(), rw = rightW(), minus = rx + rw - 76, plus = rx + rw - 20;
        for (int i = 0; i < 2; i++) {
            int ry = rarTop() + i * RATE_ROW + 4;
            boolean more = in(mx, my, plus, ry, 15, 15);
            if (!more && !in(mx, my, minus, ry, 15, 15)) continue;
            int step = (Screen.hasShiftDown() ? 10 : 1) * (more ? 1 : -1);
            if (i == 0) c.epaves = Math.max(0, Math.min(Epaves.MAX_EPAVES, c.epaves + step));
            // sous 0 : retour au nombre automatique
            else c.ferraille = Math.max(Epaves.AUTO, Math.min(Epaves.MAX_FERRAILLE, c.ferraille + step));
            dirty = true;
            click();
            return true;
        }
        return false;
    }

    // ---- raretés des plans trouvés ----

    private static final int RAR_ROW = 18;

    private ERar rarOf(ECraft c) {
        for (ERar r : raretes) if (r.id.equals(c.rarete)) return r;
        return raretes.isEmpty() ? null : raretes.get(0);
    }

    private static int rarColor(int i) {
        return 0xFF000000 | Armurerie.RARETE_COULEURS[Math.max(0, i) % Armurerie.RARETE_COULEURS.length];
    }

    private int rarTop() {
        return y0 + 62;
    }

    /** Nombre de plans « trouvés » de cette rareté. */
    private int rarCount(ERar r) {
        int n = 0;
        for (ECraft c : crafts) if (c.source.equals("loot") && rarOf(c) == r) n++;
        return n;
    }

    /** Colonnes d'une ligne : [nom, −, +, ×] (x de chacun). */
    private int[] rarCols() {
        int rx = rightX(), rw = rightW();
        int del = rx + rw - 16, plus = del - 22, minus = plus - 50;
        return new int[]{rx, minus, plus, del};
    }

    private void renderRaretes(GuiGraphics g, int mx, int my) {
        int rx = rightX(), rw = rightW();
        g.drawString(font, Ui.modernBold("Raretés des plans trouvés"), rx, y0 + 36, Ui.TEXT, false);
        g.drawString(font, Ui.modern(ArmurerieClient.fit(font, "Un plan vierge tire une rareté selon son taux, puis un plan de cette rareté.", rw)),
                rx, y0 + 48, Ui.MUTED, false);
        int total = 0;
        for (ERar r : raretes) if (rarCount(r) > 0) total += r.taux;
        int[] col = rarCols();
        int nameW = col[1] - 70 - rx;
        for (int i = 0; i < raretes.size(); i++) {
            ERar r = raretes.get(i);
            int ry = rarTop() + i * RAR_ROW;
            if (i == rarSel) rarField.render(g, font, rx, ry, nameW, 15, "Nom de la rareté");
            else {
                Ui.smoothRound(g, rx, ry, nameW, 15, 4, in(mx, my, rx, ry, nameW, 15) ? 0x22FFFFFF : 0x10FFFFFF);
                g.drawString(font, Ui.modernBold(ArmurerieClient.fit(font, r.nom, nameW - 8)), rx + 4, ry + 3, rarColor(i), false);
            }
            int n = rarCount(r);
            String info = n == 0 ? "aucun plan" : n + (n > 1 ? " plans · " : " plan · ") + Math.round(100F * r.taux / Math.max(1, total)) + " %";
            g.drawString(font, Ui.modern(ArmurerieClient.fit(font, info, 66)), rx + nameW + 4, ry + 3, n == 0 ? 0xFF6E727A : Ui.MUTED, false);
            ArmurerieClient.button(g, font, "−", col[1], ry, 15, 15, in(mx, my, col[1], ry, 15, 15), false, true);
            Component tv = Ui.modernBold("Taux " + r.taux);
            g.drawString(font, tv, col[1] + 15 + (col[2] - col[1] - 15 - font.width(tv)) / 2, ry + 3, Ui.TEXT, false);
            ArmurerieClient.button(g, font, "+", col[2], ry, 15, 15, in(mx, my, col[2], ry, 15, 15), false, true);
            boolean can = raretes.size() > 1;
            Ui.smoothRound(g, col[3], ry, 15, 15, 4, !can ? 0x10FFFFFF : in(mx, my, col[3], ry, 15, 15) ? 0x55D9534F : 0x30D9534F);
            g.drawString(font, Ui.modernBold("×"), col[3] + 5, ry + 3, can ? 0xFFF2B8B5 : 0xFF6E727A, false);
        }
        int by = rarTop() + raretes.size() * RAR_ROW + 2;
        if (raretes.size() < Armurerie.MAX_RARETES)
            ArmurerieClient.button(g, font, "+ Rareté", rx, by, 80, 15, in(mx, my, rx, by, 80, 15), false, true);
    }

    private boolean clickRaretes(double mx, double my) {
        int rx = rightX();
        int[] col = rarCols();
        int nameW = col[1] - 70 - rx;
        for (int i = 0; i < raretes.size(); i++) {
            ERar r = raretes.get(i);
            int ry = rarTop() + i * RAR_ROW;
            if (in(mx, my, rx, ry, nameW, 15)) {
                rarSel = i;
                rarField.set(r.nom);
                rarField.focused = true;
                return true;
            }
            if (in(mx, my, col[1], ry, 15, 15) || in(mx, my, col[2], ry, 15, 15)) {
                int step = Screen.hasShiftDown() ? 10 : 1;
                r.taux = Math.max(1, Math.min(100, r.taux + (mx >= col[2] ? step : -step)));
                dirty = true;
                click();
                return true;
            }
            if (in(mx, my, col[3], ry, 15, 15) && raretes.size() > 1) {
                raretes.remove(i);
                String first = raretes.get(0).id;
                for (ECraft c : crafts) if (c.rarete.equals(r.id)) c.rarete = first;
                rarSel = -1;
                dirty = true;
                click();
                return true;
            }
        }
        int by = rarTop() + raretes.size() * RAR_ROW + 2;
        if (raretes.size() < Armurerie.MAX_RARETES && in(mx, my, rx, by, 80, 15)) {
            Set<String> ids = new HashSet<>();
            for (ERar r : raretes) ids.add(r.id);
            int n = raretes.size() + 1;
            while (ids.contains("rarete_" + n)) n++;
            raretes.add(new ERar("rarete_" + n, "Nouvelle rareté", 5));
            rarSel = raretes.size() - 1;
            rarField.set(raretes.get(rarSel).nom);
            rarField.focused = true;
            dirty = true;
            click();
            return true;
        }
        return false;
    }

    // ---- actions ----

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.6F));
    }

    private void say(String t) {
        toast = t;
        toastAt = Util.getMillis();
    }

    private Armurerie.State build() {
        List<Craft> list = new ArrayList<>();
        for (ECraft c : crafts) {
            List<Part> parts = new ArrayList<>();
            for (EPart p : c.parts) parts.add(new Part(p.nom, p.item, List.copyOf(p.os), List.copyOf(p.apres), p.serrage));
            ERar r = rarOf(c);
            list.add(new Craft(c.id, c.nom.isBlank() ? "Arme" : c.nom.strip(), c.gun, c.base, c.temps, c.source, parts,
                    r == null ? "commune" : r.id, c.difficile, List.copyOf(c.tables), c.epaves, c.ferraille));
        }
        List<Armurerie.Rarete> rl = new ArrayList<>();
        for (ERar r : raretes) rl.add(new Armurerie.Rarete(r.id, r.nom.isBlank() ? "Rareté" : r.nom.strip(), r.taux));
        return new Armurerie.State(list, mods.clone(), rl);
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

    private void nouveau(String gun) {
        ECraft c = new ECraft(new Craft(newId(), "Nouvelle arme", gun, 50, 60, "base", List.of()));
        if (!guns().isEmpty()) c.nom = ArmurerieClient.gunName(gun);
        crafts.add(c);
        sel = crafts.size() - 1;
        part = -1;
        dirty = true;
        autoSplit(c);
        sync();
        montreSel();
    }

    private void changeArme(ECraft c, String gun) {
        if (gun.equals(c.gun)) return;
        // le nom suit l'arme tant que l'admin n'en a pas choisi un
        boolean auto = c.nom.isBlank() || c.nom.equals("Nouvelle arme") || c.nom.equals(ArmurerieClient.gunName(c.gun));
        c.gun = gun;
        if (auto) c.nom = ArmurerieClient.gunName(c.gun);
        c.parts.clear();
        dirty = true;
        autoSplit(c);
        sync();
        montreSel();
    }

    /** Découpe toute l'arme en grandes pièces (carcasse, canon, crosse…), avec leur nom, leur item et leur ordre. */
    private void autoSplit(ECraft c) {
        Object m = model(c);
        List<Decoupe.Piece> pieces = m == null ? List.of() : TaczParts.decouper(m, c.gun);
        if (pieces.isEmpty()) {
            say("Modèle de l'arme introuvable");
            return;
        }
        c.parts.clear();
        for (Decoupe.Piece p : pieces) c.parts.add(new EPart(new Part(p.nom(), p.item(), p.os(), p.apres(), p.serrage())));
        say("Arme découpée en " + pieces.size() + " pièces");
        part = -1;
        partScroll = 0;
        dirty = true;
        sync();
    }

    /** Retire la pièce {@code i} et recale les « après » des autres. */
    private void removePart(ECraft c, int i) {
        c.parts.remove(i);
        for (EPart p : c.parts) {
            List<Integer> a = new ArrayList<>();
            for (int x : p.apres) if (x != i) a.add(x > i ? x - 1 : x);
            p.apres = a;
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        nameField.focused = false;
        partField.focused = false;
        rarField.focused = false;
        if (in(mx, my, x0 + w - 70, y0 + 8, 60, 18)) {
            click();
            onClose();
            return true;
        }
        if (dirty && in(mx, my, x0 + w - 156, y0 + 8, 80, 18)) {
            click();
            send();
            return true;
        }
        int lx = x0 + 10, ly = y0 + 34;
        List<Ligne> lignes = lignes();
        for (int i = 0; i < listRows() && i + listScroll < lignes.size(); i++) {
            if (!in(mx, my, lx, ly + i * ROW, LIST_W, ROW - 2)) continue;
            Ligne l = lignes.get(i + listScroll);
            if (l.craft() < 0) {
                if (!REPLIEES.remove(l.cat())) REPLIEES.add(l.cat());
            } else {
                sel = l.craft();
                part = -1;
                partScroll = 0;
                sync();
            }
            click();
            return true;
        }
        if (in(mx, my, lx, y0 + h - 28, LIST_W, 18) && crafts.size() < Armurerie.MAX_CRAFTS) {
            click();
            // on choisit d'abord l'arme ; sans TaCZ, un craft de base
            if (guns().isEmpty()) nouveau("tacz:glock_17");
            else minecraft.setScreen(new ChoixArmeScreen(this, guns(), "", this::nouveau));
            return true;
        }
        ECraft c = cur();
        if (c == null) return super.mouseClicked(mx, my, button);
        int mx0 = midX();
        if (in(mx, my, mx0, rowY(0), MID_W, 18)) {
            nameField.focused = true;
            return true;
        }
        int ax = mx0 + 34, aw = MID_W - 34;
        if (in(mx, my, ax, rowY(1), aw, 18)) {
            click();
            if (guns().isEmpty()) say("TaCZ n'est pas chargé : aucune arme à choisir");
            else minecraft.setScreen(new ChoixArmeScreen(this, guns(), c.gun, id -> changeArme(c, id)));
            return true;
        }
        int sx = mx0 + 62, plus = mx0 + MID_W - 18;
        if (in(mx, my, sx, rowY(2), 18, 18) || in(mx, my, plus, rowY(2), 18, 18)) {
            int step = Screen.hasShiftDown() ? 10 : 1;
            c.base = Math.max(0, Math.min(100, c.base + (mx >= plus ? step : -step)));
            dirty = true;
            click();
            return true;
        }
        int cw = (MID_W - 30) / 3;
        for (int i = 0; i < 3; i++) {
            if (in(mx, my, mx0 + 30 + i * cw, rowY(3), cw, 18)) {
                c.source = Armurerie.SOURCES[i];
                dirty = true;
                click();
                return true;
            }
        }
        int dw = (MID_W - 44) / 2;
        for (int i = 0; i < 2; i++) {
            if (in(mx, my, mx0 + 44 + i * dw, rowY(4), dw, 18)) {
                c.difficile = i == 1;
                dirty = true;
                click();
                return true;
            }
        }
        if (c.source.equals("loot") && in(mx, my, mx0 + 40, rowY(5), MID_W - 40, 18) && !raretes.isEmpty()) {
            int idx = Math.max(0, raretes.indexOf(rarOf(c)));
            idx = Math.floorMod(idx + (mx < mx0 + 40 + (MID_W - 40) / 2.0 ? -1 : 1), raretes.size());
            c.rarete = raretes.get(idx).id;
            dirty = true;
            click();
            return true;
        }
        int by = y0 + h - 28, hw = (MID_W - 6) / 2;
        if (in(mx, my, mx0, rowY(6), hw, 18)) {
            tabMode = !tabMode;
            rarMode = false;
            ratMode = false;
            click();
            return true;
        }
        if (in(mx, my, mx0 + hw + 6, rowY(6), hw, 18)) {
            rarMode = !rarMode;
            tabMode = false;
            ratMode = false;
            rarSel = -1;
            click();
            return true;
        }
        if (in(mx, my, mx0, rowY(7), MID_W, 18)) {
            ratMode = !ratMode;
            tabMode = false;
            rarMode = false;
            click();
            return true;
        }
        if (in(mx, my, mx0, by, hw, 18)) {
            click();
            if (dirty) say("Actualise d'abord tes changements");
            else PacketDistributor.sendToServer(new Armurerie.ActionPayload("plan", c.id));
            return true;
        }
        if (in(mx, my, mx0 + hw + 6, by, hw, 18)) {
            click();
            if (Util.getMillis() - deleteArmed < 3000) {
                crafts.remove(sel);
                sel = Math.max(0, sel - 1);
                part = -1;
                dirty = true;
                deleteArmed = -10000;
                sync();
            } else deleteArmed = Util.getMillis();
            return true;
        }
        if (rarMode || tabMode || ratMode) {
            if (rarMode ? clickRaretes(mx, my) : tabMode ? clickTables(mx, my, c) : clickRate(mx, my, c)) return true;
            return super.mouseClicked(mx, my, button);
        }
        for (int i = 0; i < 7 && curPart() == null; i++) {
            int ey = modY(i), bx = modX();
            if (in(mx, my, bx, ey, 13, 13) || in(mx, my, bx + 35, ey, 13, 13)) {
                mods[i] = Math.max(-100, Math.min(100, mods[i] + (mx >= bx + 35 ? 1 : -1)));
                dirty = true;
                click();
                return true;
            }
        }
        int top = top2(), rx = rightX(), bottom = y0 + h - 10;
        int rows = Math.max(1, (bottom - 40 - top) / 16);
        for (int i = 0; i < rows && i + partScroll < c.parts.size(); i++) {
            if (in(mx, my, rx, top + i * 16, PART_W, 14)) {
                part = part == i + partScroll ? -1 : i + partScroll;
                sync();
                click();
                return true;
            }
        }
        if (in(mx, my, rx, bottom - 38, PART_W, 16) && c.parts.size() < Armurerie.MAX_PARTS) {
            List<Integer> apres = c.parts.isEmpty() ? List.of() : List.of(0);
            c.parts.add(new EPart(new Part("Pièce " + (c.parts.size() + 1), "pandoramc:vis", List.of(), apres, false)));
            part = c.parts.size() - 1;
            partScroll = Math.max(0, c.parts.size() - rows);
            dirty = true;
            sync();
            click();
            return true;
        }
        if (in(mx, my, rx, bottom - 18, PART_W, 16)) {
            click();
            autoSplit(c);
            return true;
        }
        EPart p = curPart();
        if (p == null) return super.mouseClicked(mx, my, button);
        int ex = edX(), ew2 = edW();
        if (in(mx, my, ex, top, ew2, 15)) {
            partField.focused = true;
            return true;
        }
        int iy = top + 19, hb = Math.min(70, ew2 / 2);
        if (in(mx, my, ex + ew2 - hb, iy, hb, 15)) {
            ItemStack hand = minecraft.player.getMainHandItem();
            click();
            if (hand.isEmpty()) say("Prends l'ingrédient en main d'abord");
            else {
                p.item = Armurerie.itemId(hand);
                dirty = true;
            }
            return true;
        }
        int ty = iy + 19, tw = (ew2 - 4) / 2;
        if (in(mx, my, ex, ty, tw, 15)) {
            p.serrage = !p.serrage;
            dirty = true;
            click();
            return true;
        }
        if (in(mx, my, ex + tw + 4, ty, tw, 15)) {
            removePart(c, part);
            part = -1;
            dirty = true;
            sync();
            click();
            return true;
        }
        int[] chips = afterChips(null, mx, my, c, p, ex, ty + 19, ew2, false);
        if (chips[0] >= 0) {
            Integer k = chips[0];
            if (p.apres.contains(k)) p.apres.remove(k);
            else p.apres.add(k);
            dirty = true;
            click();
            return true;
        }
        int bby = chips[1] + 16;
        List<String> bones = modelBones(c);
        int brows = Math.max(1, (bottom - (bby + 11)) / 11);
        for (int i = 0; i < brows && i + boneScroll < bones.size(); i++) {
            if (in(mx, my, ex, bby + 11 + i * 11, ew2, 11)) {
                String bn = bones.get(i + boneScroll);
                if (p.os.contains(bn)) p.os.remove(bn);
                else {
                    p.os.add(bn);
                    // un morceau n'appartient qu'à une seule pièce
                    for (int k = 0; k < c.parts.size(); k++) if (k != part) c.parts.get(k).os.remove(bn);
                }
                dirty = true;
                click();
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int d = (int) Math.signum(sy);
        if (mx < midX()) listScroll -= d;
        else if (mx >= edX() && my > top2()) boneScroll -= d;
        else if (mx >= rightX()) partScroll -= d;
        return true;
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        if (nameField.charTyped(ch) || partField.charTyped(ch) || rarField.charTyped(ch)) return true;
        return super.charTyped(ch, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (nameField.keyPressed(key) || partField.keyPressed(key) || rarField.keyPressed(key)) return true;
        return super.keyPressed(key, scan, modifiers);
    }
}

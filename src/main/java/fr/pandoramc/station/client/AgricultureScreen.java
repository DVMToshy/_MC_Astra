package fr.pandoramc.station.client;

import fr.pandoramc.guide.Guides;
import fr.pandoramc.guide.client.GuideScreen;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Page;
import fr.pandoramc.agriculture.AgriReglages.Param;
import fr.pandoramc.labo.Labo;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Agriculture. Se dessine tout seul à partir de {@link AgriReglages#PAGES} : pages à gauche, fiches en haut, nombres dessous.
 * On modifie une copie ; « Actualiser » l'applique à tout le serveur.
 */
public class AgricultureScreen extends Screen {
    private static final int LISTE = 88, HEAD = 34, TOAST_MS = 2600, GRIS = 0xFFB4B8BE, DOUX = 0xFF8A8E95, CHANGE = 0xFFB9A6FF;

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Page> pages;
    private final List<Hit> hits = new ArrayList<>();
    private Map<String, Integer> valeurs = AgriReglages.copie();
    private int page, fiche, defile, reste;
    private boolean dirty;
    /** Zone visible des réglages : ce qui en sort ne se clique pas. */
    private int haut = Integer.MIN_VALUE, bas = Integer.MAX_VALUE;
    private int mx, my;
    private long toastAt = -TOAST_MS;
    private String toast = "";

    /** L'agriculture, sans les pages de l'eau et des armes qui ont leur propre tuile. */
    public AgricultureScreen(Screen parent) {
        this(parent, "Agriculture", AgriReglages.PAGES.stream()
                .filter(p -> !p.id().equals(fr.pandoramc.eau.Machine.PAGE) && !p.id().equals(fr.pandoramc.armes.Impacts.PAGE) && !p.id().equals(fr.pandoramc.peche.Peche.PAGE)).toList());
    }

    /** Une seule page, sous son propre titre. */
    AgricultureScreen(Screen parent, String titre, String page) {
        this(parent, titre, AgriReglages.PAGES.stream().filter(p -> p.id().equals(page)).toList());
    }

    private AgricultureScreen(Screen parent, String titre, List<Page> pages) {
        super(Component.literal(titre));
        this.parent = parent;
        this.pages = pages;
        AgriReglages.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) valeurs = AgriReglages.copie();
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        AgriReglages.listener = () -> {};
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int sourisX, int sourisY, float partialTick) {
        super.render(g, sourisX, sourisY, partialTick);
        hits.clear();
        mx = sourisX;
        my = sourisY;
        int w = Math.min(width - 16, 440), h = Math.min(height - 12, 236), x0 = (width - w) / 2, y0 = (height - h) / 2;
        Ui.smoothRound(g, x0, y0, w, h, 9, 0xE0141619);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, sur(x0 + 8, y0 + 8, 18, 18) ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hit(x0 + 8, y0 + 8, 18, 18, this::onClose);
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle(title.getString()), x0 + 33, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser"), remet = Ui.modernBold("Valeurs de base");
        int bw = font.width(act) + 20, bx = x0 + w - bw - 10, vw = font.width(remet) + 20, vx = bx - vw - 6;
        bouton(g, act, bx, y0 + 9, bw, sur(bx, y0 + 9, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, () -> {
            PacketDistributor.sendToServer(new AgriReglages.Tout(AgriReglages.toJson(valeurs)));
            dirty = false;
            dire("Réglages appliqués à tout le serveur");
        });
        bouton(g, remet, vx, y0 + 9, vw, sur(vx, y0 + 9, vw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, this::remettre);
        g.fill(x0, y0 + HEAD, x0 + w, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LISTE, y0 + HEAD, x0 + LISTE + 1, y0 + h, 0x18FFFFFF);
        int ligne = Math.min(21, (h - HEAD - 8) / pages.size());
        for (int i = 0; i < pages.size(); i++) {
            int n = i, y = y0 + HEAD + 5 + i * ligne;
            boolean on = page == i, dessus = sur(x0 + 5, y, LISTE - 10, ligne - 1);
            if (on || dessus) Ui.smoothRound(g, x0 + 5, y, LISTE - 10, ligne - 1, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
            g.renderItem(new ItemStack(Labo.item(pages.get(i).icone())), x0 + 8, y + (ligne - 17) / 2);
            g.drawString(font, Ui.modern(pages.get(i).nom()), x0 + 28, y + (ligne - 9) / 2, on ? Ui.TEXT : GRIS, false);
            hit(x0 + 5, y, LISTE - 10, ligne - 1, () -> {
                page = n;
                fiche = 0;
                defile = 0;
            });
        }
        haut = y0 + HEAD + 1;
        bas = y0 + h - 5;
        g.enableScissor(x0 + LISTE + 1, haut, x0 + w, bas);
        int fin = contenu(g, x0 + LISTE + 12, haut + 8 - defile, w - LISTE - 24);
        g.disableScissor();
        reste = Math.max(0, fin + defile + 4 - bas);
        defile = Math.min(defile, reste);
        if (reste > 0) {
            int vue = bas - haut, taille = vue * vue / (vue + reste);
            Ui.smoothRound(g, x0 + w - 5, haut + (vue - taille) * defile / reste, 2, taille, 1, 0x50FFFFFF);
        }
        haut = Integer.MIN_VALUE;
        bas = Integer.MAX_VALUE;
        long age = Util.getMillis() - toastAt;
        if (age < TOAST_MS) {
            Component t = Ui.modernBold(toast);
            int tw = font.width(t) + 24;
            Ui.smoothRound(g, (width - tw) / 2, y0 + h - 26, tw, 18, 8, 0xF01E3326);
            g.drawString(font, t, (width - tw) / 2 + 12, y0 + h - 21, 0xFF9BE59B, false);
        }
    }

    private int contenu(GuiGraphics g, int x, int y, int w) {
        Page p = pages.get(page);
        Fiche f = p.fiches().get(fiche);
        if (p.fiches().size() > 1) {
            int cols = w / 24;
            for (int i = 0; i < p.fiches().size(); i++) {
                int n = i, cx = x + i % cols * 24, cy = y + i / cols * 24;
                Fiche c = p.fiches().get(i);
                Ui.smoothRound(g, cx, cy, 22, 22, 5, i == fiche ? 0x48FFFFFF : sur(cx, cy, 22, 22) ? 0x2CFFFFFF : 0x14FFFFFF);
                g.renderItem(new ItemStack(Labo.item(c.icone())), cx + 3, cy + 3);
                if (valeurs.getOrDefault(AgriReglages.cle(p.id(), c.id(), "actif"), 1) == 0) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 200);
                    Ui.smoothRound(g, cx, cy, 22, 22, 5, 0xA0141619);
                    g.pose().popPose();
                }
                hit(cx, cy, 22, 22, () -> fiche = n);
            }
            y += (p.fiches().size() + cols - 1) / cols * 24 + 5;
            g.drawString(font, Ui.modernTitle(f.nom()), x, y, Ui.TEXT, false);
            y += 15;
        }
        if (p.id().equals("general")) {
            Component lire = Ui.modernBold("Lire le guide du jardinier"), recevoir = Ui.modernBold("Recevoir le livre");
            int lw = font.width(lire) + 20, rw = font.width(recevoir) + 20;
            bouton(g, lire, x, y, lw, sur(x, y, lw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> minecraft.setScreen(new GuideScreen("agriculture").depuis(this)));
            bouton(g, recevoir, x + lw + 6, y, rw, sur(x + lw + 6, y, rw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> {
                PacketDistributor.sendToServer(new Guides.Donner("agriculture"));
                dire("Le livre est dans ton inventaire");
            });
            y += 23;
        }
        int col = (w - 12) / 2, i = 0;
        for (Param c : f.params()) {
            if (!c.interrupteur()) continue;
            String k = AgriReglages.cle(p.id(), f.id(), c.id());
            int v = valeurs.get(k);
            interrupteur(g, c.nom(), x + i % 2 * (col + 12), y + i / 2 * 20, col, v > 0, () -> valeurs.put(k, 1 - v));
            i++;
        }
        y += (i + 1) / 2 * 20 + 5;
        i = 0;
        for (Param c : f.params()) {
            if (c.interrupteur()) continue;
            String k = AgriReglages.cle(p.id(), f.id(), c.id());
            int v = valeurs.get(k);
            nombre(g, c.nom(), c.texte(v), x + i % 2 * (col + 12), y + i / 2 * 31, col, v, c.base(), c.min(), c.max(), c.pas(), n -> valeurs.put(k, n));
            i++;
        }
        return y + (i + 1) / 2 * 31;
    }

    // ---- éléments ----

    private boolean sur(int x, int y, int w, int h) {
        return my >= haut && my < bas && SystemsScreen.in(mx, my, x, y, w, h);
    }

    private void hit(int x, int y, int w, int h, Runnable action) {
        int a = Math.max(y, haut), b = Math.min(y + h, bas);
        if (b > a) hits.add(new Hit(x, a, w, b - a, action));
    }

    private void interrupteur(GuiGraphics g, String nom, int x, int y, int w, boolean on, Runnable change) {
        Ui.smoothRound(g, x, y, w, 16, 5, sur(x, y, w, 16) ? 0x26FFFFFF : 0x16FFFFFF);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, nom, w - 34)), x + 6, y + 4, on ? Ui.TEXT : DOUX, false);
        Ui.smoothRound(g, x + w - 24, y + 3, 19, 10, 5, on ? 0xFF30A55E : 0x40FFFFFF);
        Ui.smoothRound(g, x + w - (on ? 14 : 23), y + 4, 8, 8, 4, 0xFFFFFFFF);
        hit(x, y, w, 16, () -> {
            change.run();
            dirty = true;
        });
    }

    /** Un nombre avec ses boutons − et + (Maj : dix pas d'un coup) ; violet s'il n'est plus à sa valeur de départ. */
    private void nombre(GuiGraphics g, String nom, String texte, int x, int y, int w, int v, int depart, int min, int max, int pas, IntConsumer change) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, nom, w)), x, y, GRIS, false);
        y += 11;
        Ui.smoothRound(g, x, y, w, 16, 5, 0x16FFFFFF);
        Ui.smoothRound(g, x + 2, y + 2, 12, 12, 6, sur(x, y, 16, 16) ? 0x40FFFFFF : 0x20FFFFFF);
        Ui.smoothRound(g, x + w - 14, y + 2, 12, 12, 6, sur(x + w - 16, y, 16, 16) ? 0x40FFFFFF : 0x20FFFFFF);
        g.fill(x + 5, y + 7, x + 11, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 11, y + 7, x + w - 5, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 9, y + 5, x + w - 7, y + 11, 0xFFE6E8EB);
        Component t = Ui.modern(texte);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + 4, v == depart ? Ui.TEXT : CHANGE, false);
        for (int s = -1; s <= 1; s += 2) {
            int sens = s;
            hit(s < 0 ? x : x + w - 16, y, 16, 16, () -> {
                change.accept(Math.clamp(v + (long) sens * pas * (hasShiftDown() ? 10 : 1), min, max));
                dirty = true;
            });
        }
    }

    private void bouton(GuiGraphics g, Component t, int x, int y, int w, int fond, Runnable action) {
        Ui.smoothRound(g, x, y, w, 16, 6, fond);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + 3, 0xFFFFFFFF, false);
        hit(x, y, w, 16, action);
    }

    private void dire(String t) {
        toast = t;
        toastAt = Util.getMillis();
    }

    /** Remet la fiche ouverte comme au départ (il reste à actualiser). */
    private void remettre() {
        Page p = pages.get(page);
        Fiche f = p.fiches().get(fiche);
        for (Param c : f.params()) valeurs.put(AgriReglages.cle(p.id(), f.id(), c.id()), c.base());
        dirty = true;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) for (Hit h : List.copyOf(hits)) {
            if (!SystemsScreen.in(x, y, h.x, h.y, h.w, h.h)) continue;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
            h.action.run();
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        defile = Math.clamp(defile - Math.round(dy * 18), 0, reste);
        return true;
    }
}

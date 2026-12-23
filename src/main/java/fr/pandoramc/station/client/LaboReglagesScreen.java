package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import fr.pandoramc.labo.Labo;
import fr.pandoramc.labo.LaboReglages;
import fr.pandoramc.labo.LaboReglages.Cle;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Menu Systèmes › Labo : une page par machine, plus les effets. « Actualiser » applique les réglages à tout le serveur. */
public class LaboReglagesScreen extends Screen {
    private static final int LISTE = 100, LIGNE = 22, HEAD = 34, TOAST_MS = 2600;
    /** Item montré à côté de chaque page. */
    private static final String[] ICONES = {"sechoir_a_claies", Labo.SACHET_PLEIN, "broyeur_a_manivelle", "cuve_a_melange", "presse_a_pastilles", "alambic_electrique", Labo.FIOLE};

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private Map<Cle, Integer> valeurs = LaboReglages.copie();
    private int page = 0;
    private boolean dirty;
    private long toastAt = -TOAST_MS;
    private String toast = "";

    public LaboReglagesScreen(Screen parent) {
        super(Component.literal("Labo"));
        this.parent = parent;
        LaboReglages.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) valeurs = LaboReglages.copie();
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        LaboReglages.listener = () -> {};
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int w = Math.min(width - 16, 420), h = Math.min(height - 16, 216), x0 = (width - w) / 2, y0 = (height - h) / 2;
        Ui.smoothRound(g, x0, y0, w, h, 9, 0xE0141619);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18) ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Labo"), x0 + 33, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 20;
        bouton(g, act, x0 + w - bw - 10, y0 + 9, bw, SystemsScreen.in(mx, my, x0 + w - bw - 10, y0 + 9, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, () -> {
            PacketDistributor.sendToServer(new LaboReglages.Tout(LaboReglages.toJson(valeurs)));
            dirty = false;
            dire("Labo actualisé pour tout le serveur");
        });
        Component base = Ui.modernBold("Valeurs de base");
        int vw = font.width(base) + 20;
        bouton(g, base, x0 + w - bw - vw - 16, y0 + 9, vw, SystemsScreen.in(mx, my, x0 + w - bw - vw - 16, y0 + 9, vw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> {
            for (Cle c : Cle.values()) if (c.page == page) valeurs.put(c, c.base);
            dirty = true;
        });
        g.fill(x0, y0 + HEAD, x0 + w, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LISTE, y0 + HEAD, x0 + LISTE + 1, y0 + h, 0x18FFFFFF);
        for (int i = 0; i < LaboReglages.PAGES.length; i++) {
            int n = i, y = y0 + HEAD + 6 + i * LIGNE;
            boolean on = page == i, sur = SystemsScreen.in(mx, my, x0 + 6, y, LISTE - 12, LIGNE - 2);
            if (on || sur) Ui.smoothRound(g, x0 + 6, y, LISTE - 12, LIGNE - 2, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
            g.renderItem(new ItemStack(Labo.item(ICONES[i])), x0 + 9, y + 2);
            g.drawString(font, Ui.modern(LaboReglages.PAGES[i]), x0 + 30, y + 5, on ? Ui.TEXT : 0xFFB4B8BE, false);
            hits.add(new Hit(x0 + 6, y, LISTE - 12, LIGNE - 2, () -> page = n));
        }
        int x = x0 + LISTE + 12, large = (w - LISTE - 36) / 2, i = 0;
        for (Cle c : Cle.values()) {
            if (c.page != page) continue;
            reglage(g, c, x + i % 2 * (large + 12), y0 + HEAD + 10 + i / 2 * 34, large, mx, my);
            i++;
        }
        if (page == 6) {
            int y = y0 + HEAD + 14 + (i + 1) / 2 * 34;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Un exemplaire de chaque qualité, pour les prix d'un marchand :", w - LISTE - 24)), x, y, 0xFF8A8E95, false);
            String[] ids = {Labo.SACHET_PLEIN, Labo.PASTILLE, Labo.FIOLE}, noms = {"Sachets", "Pastilles", "Fioles"};
            for (int k = 0; k < 3; k++) {
                String id = ids[k];
                int bx = x + k * 74;
                bouton(g, Ui.modernBold(noms[k]), bx, y + 12, 68, SystemsScreen.in(mx, my, bx, y + 12, 68, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> {
                    PacketDistributor.sendToServer(new Labo.Echantillons(id));
                    dire("Quatre exemplaires ajoutés à ton inventaire");
                });
            }
        }
        long age = Util.getMillis() - toastAt;
        if (age < TOAST_MS) {
            Component t = Ui.modernBold(toast);
            int tw = font.width(t) + 24;
            Ui.smoothRound(g, (width - tw) / 2, y0 + h - 26, tw, 18, 8, 0xF01E3326);
            g.drawString(font, t, (width - tw) / 2 + 12, y0 + h - 21, 0xFF9BE59B, false);
        }
    }

    private void reglage(GuiGraphics g, Cle c, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, c.nom, w)), x, y, 0xFFB4B8BE, false);
        y += 11;
        int v = valeurs.getOrDefault(c, c.base);
        Ui.smoothRound(g, x, y, w, 16, 5, 0x16FFFFFF);
        Ui.smoothRound(g, x + 2, y + 2, 12, 12, 6, SystemsScreen.in(mx, my, x, y, 16, 16) ? 0x40FFFFFF : 0x20FFFFFF);
        Ui.smoothRound(g, x + w - 14, y + 2, 12, 12, 6, SystemsScreen.in(mx, my, x + w - 16, y, 16, 16) ? 0x40FFFFFF : 0x20FFFFFF);
        g.fill(x + 5, y + 7, x + 11, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 11, y + 7, x + w - 5, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 9, y + 5, x + w - 7, y + 11, 0xFFE6E8EB);
        // Consommation : gardée en dixièmes de litre, montrée en litres par heure.
        String texte = c.unite.contains("0,1") ? v / 10 + "," + v % 10 + " L/h" : v + c.unite;
        Component t = Ui.modern(texte);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + 3, v == c.base ? Ui.TEXT : 0xFFB9A6FF, false);
        hits.add(new Hit(x, y, 16, 16, () -> bouge(c, -1)));
        hits.add(new Hit(x + w - 16, y, 16, 16, () -> bouge(c, 1)));
    }

    /** Maj : dix pas d'un coup. */
    private void bouge(Cle c, int sens) {
        valeurs.put(c, Math.clamp(valeurs.getOrDefault(c, c.base) + (long) sens * c.pas * (hasShiftDown() ? 10 : 1), c.min, c.max));
        dirty = true;
    }

    private void bouton(GuiGraphics g, Component t, int x, int y, int w, int fond, Runnable action) {
        Ui.smoothRound(g, x, y, w, 16, 6, fond);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + 3, 0xFFFFFFFF, false);
        hits.add(new Hit(x, y, w, 16, action));
    }

    private void dire(String t) {
        toast = t;
        toastAt = Util.getMillis();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) for (Hit h : List.copyOf(hits)) {
            if (!SystemsScreen.in(mx, my, h.x, h.y, h.w, h.h)) continue;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
            h.action.run();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }
}

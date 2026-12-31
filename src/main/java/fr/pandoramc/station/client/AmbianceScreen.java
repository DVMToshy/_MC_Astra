package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

import fr.pandoramc.rendu.RenduReglages;
import fr.pandoramc.rendu.RenduReglages.Page;
import fr.pandoramc.rendu.RenduReglages.Param;
import fr.pandoramc.rendu.VueLointaine;
import fr.pandoramc.rendu.client.RenduClient;
import fr.pandoramc.rendu.client.RenduPack;
import fr.pandoramc.rendu.client.VueClient;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Ambiance : météo, brume, neige, ciel et lumière, dessiné à partir de {@link RenduReglages#PAGES}.
 * Rangé à gauche et sans flou derrière : on voit le monde changer pendant qu'on règle. « Actualiser » l'applique à tout le serveur.
 */
public class AmbianceScreen extends Screen {
    private static final int LISTE = 62, HEAD = 34, W = 252, TOAST_MS = 2600, GRIS = 0xFFB4B8BE, DOUX = 0xFF8A8E95, CHANGE = 0xFFB9A6FF;

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private record Glissiere(int x, int y, int w, Param p) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final List<Glissiere> glissieres = new ArrayList<>();
    private Param tenue;
    private Map<String, Integer> valeurs = RenduReglages.copie();
    private int page, defile, reste;
    private boolean dirty;
    private int haut = Integer.MIN_VALUE, bas = Integer.MAX_VALUE;
    private int mx, my;
    private long toastAt = -TOAST_MS;
    private String toast = "";

    public AmbianceScreen(Screen parent) {
        super(Component.literal("Ambiance"));
        this.parent = parent;
        RenduReglages.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) valeurs = RenduReglages.copie();
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Ni flou ni voile : le monde derrière est l'aperçu. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void removed() {
        RenduClient.essayer(null);
        RenduReglages.listener = () -> {};
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private void change(String id, int v) {
        if (valeurs.put(id, v) == v) return;
        dirty = true;
        // Le temps qu'il fait vient du serveur : il ne change qu'avec « Actualiser ».
        Map<String, Integer> essai = new java.util.HashMap<>(valeurs);
        essai.put("meteo", RenduReglages.copie().get("meteo"));
        RenduClient.essayer(essai);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int sourisX, int sourisY, float partialTick) {
        super.render(g, sourisX, sourisY, partialTick);
        hits.clear();
        glissieres.clear();
        mx = sourisX;
        my = sourisY;
        int w = Math.min(width - 12, W), h = Math.min(height - 12, 250), x0 = 8, y0 = (height - h) / 2;
        Ui.smoothRound(g, x0, y0, w, h, 9, 0xE0141619);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, sur(x0 + 8, y0 + 8, 18, 18) ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hit(x0 + 8, y0 + 8, 18, 18, this::onClose);
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Ambiance"), x0 + 33, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser"), remet = Ui.modernBold("Base");
        int bw = font.width(act) + 16, bx = x0 + w - bw - 8, vw = font.width(remet) + 14, vx = bx - vw - 5;
        bouton(g, act, bx, y0 + 9, bw, sur(bx, y0 + 9, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, () -> {
            PacketDistributor.sendToServer(new RenduReglages.Tout(RenduReglages.toJson(valeurs)));
            dirty = false;
            RenduClient.essayer(null);
            dire("Ambiance appliquée à tout le serveur");
        });
        if (page < RenduReglages.PAGES.size()) bouton(g, remet, vx, y0 + 9, vw, sur(vx, y0 + 9, vw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> {
            for (Param p : RenduReglages.PAGES.get(page).params()) change(p.id(), p.base());
        });
        g.fill(x0, y0 + HEAD, x0 + w, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LISTE, y0 + HEAD, x0 + LISTE + 1, y0 + h, 0x18FFFFFF);
        for (int i = 0; i <= RenduReglages.PAGES.size(); i++) {
            int n = i, y = y0 + HEAD + 6 + i * 20;
            boolean on = page == i, dessus = sur(x0 + 5, y, LISTE - 10, 18);
            if (on || dessus) Ui.smoothRound(g, x0 + 5, y, LISTE - 10, 18, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
            g.drawString(font, Ui.modern(i < RenduReglages.PAGES.size() ? RenduReglages.PAGES.get(i).nom() : "Mon écran"), x0 + 11, y + 5, on ? Ui.TEXT : GRIS, false);
            hit(x0 + 5, y, LISTE - 10, 18, () -> {
                page = n;
                defile = 0;
            });
        }
        haut = y0 + HEAD + 1;
        bas = y0 + h - 5;
        g.enableScissor(x0 + LISTE + 1, haut, x0 + w, bas);
        int x = x0 + LISTE + 11, cw = w - LISTE - 22, y = haut + 8 - defile;
        int fin = page < RenduReglages.PAGES.size() ? reglages(g, RenduReglages.PAGES.get(page), x, y, cw) : monEcran(g, x, y, cw);
        g.disableScissor();
        reste = Math.max(0, fin + defile + 4 - bas);
        defile = Math.min(defile, reste);
        if (reste > 0) {
            int vue = bas - haut, taille = vue * vue / (vue + reste);
            Ui.smoothRound(g, x0 + w - 5, haut + (vue - taille) * defile / reste, 2, taille, 1, 0x50FFFFFF);
        }
        haut = Integer.MIN_VALUE;
        bas = Integer.MAX_VALUE;
        if (Util.getMillis() - toastAt < TOAST_MS) {
            Component t = Ui.modernBold(toast);
            int tw = font.width(t) + 24, tx = x0 + (w - tw) / 2;
            Ui.smoothRound(g, tx, y0 + h - 26, tw, 18, 8, 0xF01E3326);
            g.drawString(font, t, tx + 12, y0 + h - 21, 0xFF9BE59B, false);
        }
    }

    private int reglages(GuiGraphics g, Page p, int x, int y, int w) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, p.aide(), w)), x, y, DOUX, false);
        y += 14;
        for (Param c : p.params()) {
            int v = valeurs.get(c.id());
            if (c.interrupteur()) {
                interrupteur(g, c.nom(), x, y, w, v > 0, () -> change(c.id(), 1 - v));
                y += 20;
            } else if (c.choix().length > 0) {
                y = choix(g, c.nom(), c.choix(), x, y, w, v, n -> change(c.id(), n));
            } else {
                glissiere(g, c, v, x, y, w);
                y += 24;
            }
        }
        return y;
    }

    /** Réglages de ce seul joueur : le rendu réaliste demande une bonne carte graphique. */
    private int monEcran(GuiGraphics g, int x, int y, int w) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Seulement pour toi, pas pour le serveur.", w)), x, y, DOUX, false);
        y += 14;
        if (VueLointaine.disponible()) y = choix(g, "Vue au loin", VueClient.CHOIX, x, y, w, VueClient.choix(), VueClient::choix);
        if (!RenduPack.disponible()) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Rendu réaliste pas encore installé :", w)), x, y, GRIS, false);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "relance le jeu pour l'avoir.", w)), x, y + 11, GRIS, false);
            return y + 24;
        }
        boolean actif = RenduPack.actif();
        interrupteur(g, "Rendu réaliste", x, y, w, actif, () -> RenduPack.activer(!actif));
        y += 22;
        return actif ? choix(g, "Qualité", RenduPack.QUALITES, x, y, w, RenduPack.qualite(), RenduPack::qualite) : y;
    }

    // ---- éléments ----

    private boolean sur(int x, int y, int w, int h) {
        return tenue == null && my >= haut && my < bas && SystemsScreen.in(mx, my, x, y, w, h);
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
        hit(x, y, w, 16, change);
    }

    /** Une valeur parmi des noms, sur deux colonnes. */
    private int choix(GuiGraphics g, String nom, String[] noms, int x, int y, int w, int v, IntConsumer change) {
        g.drawString(font, Ui.modern(nom), x, y, GRIS, false);
        y += 11;
        int col = (w - 4) / 2;
        for (int i = 0; i < noms.length; i++) {
            int n = i, cx = x + i % 2 * (col + 4), cy = y + i / 2 * 19;
            Component t = Ui.modernBold(SystemsScreen.fit(font, noms[i], col - 6));
            Ui.smoothRound(g, cx, cy, col, 16, 5, v == i ? 0xFFE6E6E6 : sur(cx, cy, col, 16) ? 0x30FFFFFF : 0x1CFFFFFF);
            g.drawString(font, t, cx + (col - font.width(t)) / 2, cy + 3, v == i ? 0xFF111111 : 0xFFD8DADE, false);
            hit(cx, cy, col, 16, () -> change.accept(n));
        }
        return y + (noms.length + 1) / 2 * 19 + 4;
    }

    /** Glissière ; la valeur est violette quand ce n'est plus celle de départ. */
    private void glissiere(GuiGraphics g, Param p, int v, int x, int y, int w) {
        Component t = Ui.modern(p.texte(v));
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, p.nom(), w - font.width(t) - 6)), x, y, GRIS, false);
        g.drawString(font, t, x + w - font.width(t), y, v == p.base() ? Ui.TEXT : CHANGE, false);
        int k = x + Math.round((w - 8) * (float) (v - p.min()) / (p.max() - p.min()));
        boolean pris = tenue == p || sur(x, y + 9, w, 12);
        Ui.smoothRound(g, x, y + 13, w, 4, 2, 0x26FFFFFF);
        Ui.smoothRound(g, x, y + 13, k - x + 4, 4, 2, 0xFFC7B3FF);
        Ui.smoothRound(g, k, y + 11, 8, 8, 4, pris ? 0xFFFFFFFF : 0xFFE6E8EB);
        if (y + 9 >= haut - 6 && y + 9 < bas) glissieres.add(new Glissiere(x, y + 9, w, p));
    }

    private void tirer(double x) {
        for (Glissiere s : glissieres) {
            if (s.p != tenue) continue;
            Param p = s.p;
            double part = Math.clamp((x - s.x - 4) / (s.w - 8), 0, 1);
            change(p.id(), Math.clamp(p.min() + Math.round(part * (p.max() - p.min()) / p.pas()) * p.pas(), p.min(), p.max()));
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

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            for (Glissiere s : glissieres) if (SystemsScreen.in(x, y, s.x, s.y, s.w, 12)) {
                tenue = s.p;
                tirer(x);
                return true;
            }
            for (Hit h : List.copyOf(hits)) {
                if (!SystemsScreen.in(x, y, h.x, h.y, h.w, h.h)) continue;
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
                h.action.run();
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (tenue == null) return super.mouseDragged(x, y, button, dx, dy);
        tirer(x);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        tenue = null;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        defile = (int) Math.clamp(defile - Math.round(dy * 18), 0, reste);
        return true;
    }
}

package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fr.pandoramc.depart.Departs;
import fr.pandoramc.depart.Departs.Depart;
import fr.pandoramc.depart.Departs.Lieu;
import fr.pandoramc.rendu.RenduReglages.Param;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Spawn : pour chaque départ proposé à la création du personnage, les lieux où l'on peut apparaître. Le staff
 * se place dans le monde puis ajoute l'endroit où il est. Chaque geste part aussitôt au serveur (voir {@link Departs}).
 */
public class SpawnScreen extends Screen {
    private static final int W = 350, LISTE = 78, HEAD = 34, CONFIRMER_MS = 2500;
    private static final int GRIS = 0xFFB4B8BE, DOUX = 0xFF8A8E95, VERT = 0xFF30A55E;
    private static final String[] PAGES = {"Sûr", "Compliqué", "Hardcore", "Après la mort"};
    private static final String[] AIDES = {"Sans lieu : le point d'apparition du monde.", "Un lieu est tiré au sort. Sans lieu, il n'est pas proposé.",
            "Un lieu est tiré au sort. Sans lieu, il n'est pas proposé.", "Vide ou /kill, sans lit (le coma ne change pas)."};

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private record Glissiere(int x, int y, int w, Param p) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final List<Glissiere> glissieres = new ArrayList<>();
    private final ModernField nom = new ModernField(Departs.MAX_NOM, "Nom du lieu", c -> c != '§');
    private final ModernField renomme = new ModernField(Departs.MAX_NOM, "Nom du lieu", c -> c != '§');
    /** Lieu en train d'être renommé, 0 = aucun ; lieu dont on a cliqué une fois « Supprimer ». */
    private int enRenommage, aSupprimer;
    private long supprimerDepuis;
    private Param tenue;
    private int valeurTenue;
    private int page, defile, reste;
    private int haut = Integer.MIN_VALUE, bas = Integer.MAX_VALUE;
    private int mx, my;

    public SpawnScreen(Screen parent) {
        super(Component.literal("Spawn"));
        this.parent = parent;
        nom.onEnter = this::ajouter;
        renomme.onEnter = this::renommer;
        envoyer(Departs.OUVRIR, 0, 0, "");
    }

    private static void envoyer(int geste, int cible, int valeur, String texte) {
        PacketDistributor.sendToServer(new Departs.Action(geste, cible, valeur, texte));
    }

    private void ajouter() {
        envoyer(Departs.AJOUTER, page, 0, nom.value());
        nom.setValue("");
        nom.focused = false;
    }

    private void renommer() {
        if (enRenommage != 0) envoyer(Departs.RENOMMER, enRenommage, 0, renomme.value());
        enRenommage = 0;
        renomme.focused = false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int sourisX, int sourisY, float partialTick) {
        super.render(g, sourisX, sourisY, partialTick);
        hits.clear();
        glissieres.clear();
        mx = sourisX;
        my = sourisY;
        int w = Math.min(width - 12, W), h = Math.min(height - 12, 240), x0 = (width - w) / 2, y0 = (height - h) / 2;
        Ui.smoothRound(g, x0, y0, w, h, 9, 0xE8141619);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, sur(x0 + 8, y0 + 8, 18, 18) ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hit(x0 + 8, y0 + 8, 18, 18, this::onClose);
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Spawn"), x0 + 33, y0 + 17, Ui.TEXT, false);
        if (page < 3) {
            int bw = font.width(Ui.modernBold("Essayer sur moi")) + 16;
            bouton(g, "Essayer sur moi", x0 + w - bw - 8, y0 + 9, bw, 0x1CFFFFFF, () -> {
                envoyer(Departs.ESSAYER, page, 0, "");
                minecraft.setScreen(null);
            });
        }
        g.fill(x0, y0 + HEAD, x0 + w, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LISTE, y0 + HEAD, x0 + LISTE + 1, y0 + h, 0x18FFFFFF);
        for (int i = 0; i < PAGES.length; i++) {
            int n = i, y = y0 + HEAD + 6 + i * 20;
            boolean on = page == i, dessus = sur(x0 + 5, y, LISTE - 10, 18);
            if (on || dessus) Ui.smoothRound(g, x0 + 5, y, LISTE - 10, 18, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
            g.drawString(font, Ui.modern(PAGES[i]), x0 + 11, y + 5, on ? Ui.TEXT : GRIS, false);
            hit(x0 + 5, y, LISTE - 10, 18, () -> {
                page = n;
                defile = 0;
                enRenommage = 0;
            });
        }
        haut = y0 + HEAD + 1;
        bas = y0 + h - 5;
        g.enableScissor(x0 + LISTE + 1, haut, x0 + w, bas);
        int x = x0 + LISTE + 11, cw = w - LISTE - 22, y = haut + 8 - defile;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, AIDES[page], cw)), x, y, DOUX, false);
        y += 14;
        int fin = page < 3 ? depart(g, Depart.values()[page], x, y, cw) : interrupteur(g, "Revenir à la zone de départ", Departs.MORT, x, y, cw);
        g.disableScissor();
        reste = Math.max(0, fin + defile + 4 - bas);
        defile = Math.min(defile, reste);
        if (reste > 0) {
            int vue = bas - haut, taille = vue * vue / (vue + reste);
            Ui.smoothRound(g, x0 + w - 5, haut + (vue - taille) * defile / reste, 2, taille, 1, 0x50FFFFFF);
        }
        haut = Integer.MIN_VALUE;
        bas = Integer.MAX_VALUE;
    }

    private int depart(GuiGraphics g, Depart d, int x, int y, int w) {
        y = interrupteur(g, "Proposé à la création du personnage", d.id, x, y, w) + 6;
        List<Lieu> lieux = Departs.client.lieux(d);
        y = titre(g, lieux.isEmpty() ? "Aucun lieu" : lieux.size() == 1 ? "1 lieu" : lieux.size() + " lieux", x, y);
        for (Lieu l : lieux) y = lieu(g, l, x, y, w);
        // Ajouter l'endroit où l'on se trouve.
        String ajouter = "Ajouter ici";
        int bw = font.width(Ui.modernBold(ajouter)) + 16;
        champ(g, nom, x, y, w - bw - 5);
        bouton(g, ajouter, x + w - bw, y, bw, VERT, this::ajouter);
        y += 26;
        if (d != Depart.HARDCORE) return y;
        y = titre(g, "État à l'arrivée", x, y);
        for (Param p : Departs.HARDCORE) {
            if (p.interrupteur()) y = interrupteur(g, p.nom(), p.id(), x, y, w);
            else {
                glissiere(g, p, x, y, w);
                y += 24;
            }
        }
        return y;
    }

    private int titre(GuiGraphics g, String t, int x, int y) {
        g.drawString(font, Ui.modernBold(t), x, y, Ui.TEXT, false);
        return y + 13;
    }

    /** Un lieu : son nom (clic = renommer), où il est, et ses boutons. */
    private int lieu(GuiGraphics g, Lieu l, int x, int y, int w) {
        Ui.smoothRound(g, x, y, w, 40, 6, 0x14FFFFFF);
        String dim = l.dim().equals("minecraft:overworld") ? "" : " · " + l.dim().substring(l.dim().indexOf(':') + 1);
        String ou = String.format(Locale.ROOT, "%d, %d, %d", (int) Math.floor(l.x()), (int) Math.floor(l.y()), (int) Math.floor(l.z())) + dim;
        int ow = font.width(Ui.modern(ou));
        g.drawString(font, Ui.modern(ou), x + w - ow - 7, y + 6, DOUX, false);
        int nw = w - ow - 22;
        if (enRenommage == l.id()) {
            renomme.render(g, font, x + 7, y + 6, nw, Ui.TEXT, false);
            g.fill(x + 7, y + 16, x + 7 + nw, y + 17, 0x60FFFFFF);
        } else {
            boolean dessus = sur(x + 4, y + 2, nw, 14);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l.nom(), nw)), x + 7, y + 6, dessus ? 0xFFFFFFFF : Ui.TEXT, false);
            if (dessus) g.fill(x + 7, y + 16, x + 7 + nw, y + 17, 0x30FFFFFF);
            hit(x + 4, y + 2, nw, 14, () -> {
                enRenommage = l.id();
                renomme.setValue(l.nom());
                renomme.focused = true;
            });
        }
        boolean sur = aSupprimer == l.id() && Util.getMillis() - supprimerDepuis < CONFIRMER_MS;
        int b = (w - 22) / 3, by = y + 20;
        bouton(g, "Y aller", x + 6, by, b, 0x1CFFFFFF, () -> {
            envoyer(Departs.ALLER, l.id(), 0, "");
            minecraft.setScreen(null);
        });
        bouton(g, "Mettre ici", x + 11 + b, by, b, 0x1CFFFFFF, () -> envoyer(Departs.DEPLACER, l.id(), 0, ""));
        bouton(g, sur ? "Vraiment ?" : "Supprimer", x + 16 + 2 * b, by, b, sur ? 0xFFC03A3A : 0x40E5484D, () -> {
            if (sur) envoyer(Departs.SUPPRIMER, l.id(), 0, "");
            aSupprimer = sur ? 0 : l.id();
            supprimerDepuis = Util.getMillis();
        });
        return y + 45;
    }

    // ---- éléments ----

    private boolean sur(int x, int y, int w, int h) {
        return tenue == null && my >= haut && my < bas && SystemsScreen.in(mx, my, x, y, w, h);
    }

    private void hit(int x, int y, int w, int h, Runnable action) {
        int a = Math.max(y, haut), b = Math.min(y + h, bas);
        if (b > a) hits.add(new Hit(x, a, w, b - a, action));
    }

    private void champ(GuiGraphics g, ModernField f, int x, int y, int w) {
        Ui.smoothRound(g, x, y, w, 16, 5, f.focused ? 0x34FFFFFF : 0x1CFFFFFF);
        f.render(g, font, x + 6, y + 4, w - 12, Ui.TEXT, false);
        hit(x, y, w, 16, () -> f.focused = true);
    }

    private int interrupteur(GuiGraphics g, String texte, String id, int x, int y, int w) {
        int v = Departs.client.valeur(id);
        boolean on = v > 0;
        Ui.smoothRound(g, x, y, w, 16, 5, sur(x, y, w, 16) ? 0x26FFFFFF : 0x16FFFFFF);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, texte, w - 34)), x + 6, y + 4, on ? Ui.TEXT : DOUX, false);
        Ui.smoothRound(g, x + w - 24, y + 3, 19, 10, 5, on ? VERT : 0x40FFFFFF);
        Ui.smoothRound(g, x + w - (on ? 14 : 23), y + 4, 8, 8, 4, 0xFFFFFFFF);
        hit(x, y, w, 16, () -> envoyer(Departs.REGLER, 0, 1 - v, id));
        return y + 20;
    }

    private void glissiere(GuiGraphics g, Param p, int x, int y, int w) {
        int v = tenue == p ? valeurTenue : Departs.client.valeur(p.id());
        Component t = Ui.modern(p.texte(v));
        g.drawString(font, Ui.modern(p.nom()), x, y, GRIS, false);
        g.drawString(font, t, x + w - font.width(t), y, Ui.TEXT, false);
        int k = x + Math.round((w - 8) * (float) (v - p.min()) / (p.max() - p.min()));
        boolean pris = tenue == p || sur(x, y + 9, w, 12);
        Ui.smoothRound(g, x, y + 13, w, 4, 2, 0x26FFFFFF);
        Ui.smoothRound(g, x, y + 13, k - x + 4, 4, 2, 0xFF7BD88F);
        Ui.smoothRound(g, k, y + 11, 8, 8, 4, pris ? 0xFFFFFFFF : 0xFFE6E8EB);
        if (y + 9 >= haut && y + 21 <= bas) glissieres.add(new Glissiere(x, y + 9, w, p));
    }

    private void tirer(double x) {
        for (Glissiere s : glissieres) {
            if (s.p != tenue) continue;
            Param p = s.p;
            double part = Math.clamp((x - s.x - 4) / (s.w - 8), 0, 1);
            valeurTenue = (int) Math.clamp(p.min() + Math.round(part * (p.max() - p.min()) / p.pas()) * p.pas(), p.min(), p.max());
        }
    }

    private void bouton(GuiGraphics g, String texte, int x, int y, int w, int fond, Runnable action) {
        Component t = Ui.modernBold(texte);
        Ui.smoothRound(g, x, y, w, 16, 5, fond);
        if (sur(x, y, w, 16)) Ui.smoothRound(g, x, y, w, 16, 5, 0x20FFFFFF);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + 3, 0xFFFFFFFF, false);
        hit(x, y, w, 16, action);
    }

    // ---- entrées ----

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        nom.focused = false;
        if (enRenommage != 0) renommer();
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
        if (tenue != null) envoyer(Departs.REGLER, 0, valeurTenue, tenue.id());
        tenue = null;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        defile = (int) Math.clamp(defile - Math.round(dy * 18), 0, reste);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (enRenommage != 0) {
            if (key == 256) enRenommage = 0;
            return renomme.keyPressed(key);
        }
        return nom.keyPressed(key) || super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean charTyped(char c, int mods) {
        return (enRenommage != 0 ? renomme : nom).charTyped(c) || super.charTyped(c, mods);
    }
}

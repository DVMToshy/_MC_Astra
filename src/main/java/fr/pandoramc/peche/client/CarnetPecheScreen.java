package fr.pandoramc.peche.client;

import fr.pandoramc.peche.Appat;
import fr.pandoramc.peche.Espece;
import fr.pandoramc.peche.Peche;
import fr.pandoramc.peche.Registre.Note;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** Deux pages : à gauche toutes les espèces, en ombre tant qu'on ne les a pas prises ; à droite celle qu'on regarde. */
public final class CarnetPecheScreen extends Screen {
    private static final int W = 348, H = 206, COL = 4, CW = 37, CH = 38;
    private static final int PAPIER = 0xFFE8DCBE, PAPIER2 = 0xFFDDCFAC, ENCRE = 0xFF3B2C1E, PALE = 0xFF8A765A, CUIR = 0xFF4A3322, OR = 0xFFB07A12, CASE = 0x22604020, CHOIX = 0x55A06A20;

    private final Peche.Pages pages;
    private int choix;

    public CarnetPecheScreen(Peche.Pages pages) {
        super(Component.literal("Carnet de pêche"));
        this.pages = pages;
        for (int i = pages.moi().size() - 1; i >= 0; i--) if (pages.moi().get(i).nombre() > 0) choix = i;
    }

    public static void ouvrir(Peche.Pages p) {
        Minecraft.getInstance().setScreen(new CarnetPecheScreen(p));
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return (height - H) / 2;
    }

    private int cellule(double mx, double my) {
        int x = (int) Math.floor((mx - x0() - 12) / (CW + 1)), y = (int) Math.floor((my - y0() - 30) / (CH + 1)), i = y * COL + x;
        return x < 0 || x >= COL || y < 0 || i >= Espece.values().length ? -1 : i;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int b) {
        int i = cellule(mx, my);
        if (i < 0 || b != 0) return super.mouseClicked(mx, my, b);
        tourner(i);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        tourner(Math.floorMod(choix - (int) Math.signum(dy), Espece.values().length));
        return true;
    }

    private void tourner(int i) {
        if (i == choix) return;
        choix = i;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.1F, 0.6F));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float part) {
        super.renderBackground(g, mx, my, part);
        int x = x0(), y = y0(), m = x + W / 2;
        Ui.round(g, x - 5, y - 5, W + 10, H + 10, 8, CUIR);
        Ui.round(g, x, y, W / 2 - 1, H, 4, PAPIER);
        Ui.round(g, m + 1, y, W / 2 - 1, H, 4, PAPIER);
        for (int i = 0; i < 7; i++) {   // l'ombre du pli
            int a = (7 - i) * 9 << 24;
            g.fill(m - 2 - i, y + 1, m - 1 - i, y + H - 1, a);
            g.fill(m + 1 + i, y + 1, m + 2 + i, y + H - 1, a);
        }
    }

    private void poisson(GuiGraphics g, Espece e, boolean connu, float cx, float cy, float taille) {
        g.pose().pushPose();
        g.pose().translate(cx - taille / 2, cy - taille / 2, 0);
        g.pose().scale(taille / 16, taille / 16, Math.min(4, taille / 16));
        if (!connu) g.setColor(0.16F, 0.12F, 0.08F, 1);
        g.renderFakeItem(new ItemStack(Peche.item(e.id())), 0, 0);
        g.setColor(1, 1, 1, 1);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float part) {
        super.render(g, mx, my, part);
        int x = x0(), y = y0(), dessus = cellule(mx, my), vus = 0;
        Espece[] l = Espece.values();
        for (int i = 0; i < l.length; i++) {
            int cx = x + 12 + i % COL * (CW + 1), cy = y + 30 + i / COL * (CH + 1);
            boolean connu = pages.moi().get(i).nombre() > 0;
            if (connu) vus++;
            Ui.round(g, cx, cy, CW, CH, 5, i == choix ? CHOIX : i == dessus ? 0x38604020 : CASE);
            poisson(g, l[i], connu, cx + CW / 2F, cy + CH / 2F, 30);
        }
        g.drawString(font, "Carnet de pêche", x + 13, y + 12, ENCRE, false);
        String n = vus + " / " + l.length;
        g.drawString(font, n, x + W / 2 - 12 - font.width(n), y + 12, vus == l.length ? OR : PALE, false);
        page(g, l[choix], pages.moi().get(choix), pages.tous().get(choix), x + W / 2 + 13, y, W / 2 - 24);
    }

    private void page(GuiGraphics g, Espece e, Note moi, Note tous, int x, int y, int w) {
        boolean connu = moi.nombre() > 0;
        String nom = connu ? e.nom : "Pas encore pris";
        g.drawString(font, nom, x, y + 12, connu ? ENCRE : PALE, false);
        if (connu) {
            String n = "× " + moi.nombre();
            g.drawString(font, n, x + w - font.width(n), y + 12, PALE, false);
        }
        poisson(g, e, connu, x + w / 2F, y + 57 + 1.5F * Mth.sin((net.minecraft.Util.getMillis() % 6283L) / 1000F), 76);
        int ly = y + 95;
        ly = ligne(g, "Mon record", connu ? Peche.poids(moi.grammes()) + " · " + Peche.longueur(moi.mm()) : "", x, ly, w, ENCRE);
        ly = ligne(g, "Serveur", tous.grammes() == 0 ? "" : Peche.poids(tous.grammes()) + (tous.nom().isEmpty() ? "" : " · " + tous.nom()), x, ly, w, OR);
        StringBuilder eaux = new StringBuilder();
        for (Espece.Eau a : e.eaux) eaux.append(eaux.isEmpty() ? "" : ", ").append(a.nom);
        ly = ligne(g, "Où", eaux.length() > 0 && e.eaux.size() == Espece.Eau.values().length - 1 ? "partout" : eaux.toString(), x, ly, w, ENCRE);
        ly = ligne(g, "Quand", !connu ? "" : e.nuit ? "la nuit" : e.aube ? "à l'aube et au soir" : "le jour", x, ly, w, ENCRE);
        // L'appât préféré, ou le casier pour l'écrevisse.
        g.drawString(font, "Appât", x, ly, PALE, false);
        Appat a = e.prefere();
        String id = a == Appat.NU ? "casier_a_ecrevisses" : a.item;
        if (connu) {
            ItemStack s = new ItemStack(Peche.item(id));
            String t = font.plainSubstrByWidth(s.getHoverName().getString(), w - 62);
            g.drawString(font, t, x + w - font.width(t), ly, ENCRE, false);
            g.renderFakeItem(s, x + w - font.width(t) - 19, ly - 5);
        } else g.drawString(font, "?", x + w - font.width("?"), ly, PALE, false);
    }

    /** Un nom à gauche, sa valeur à droite (« ? » si on ne sait pas), coupée en deux lignes si elle est longue. */
    private int ligne(GuiGraphics g, String nom, String valeur, int x, int y, int w, int couleur) {
        g.drawString(font, nom, x, y, PALE, false);
        if (valeur.isEmpty()) g.drawString(font, "?", x + w - font.width("?"), y, PALE, false);
        else for (var l : font.split(Component.literal(valeur), w - font.width(nom) - 8)) {
            g.drawString(font, l, x + w - font.width(l), y, couleur, false);
            y += 11;
        }
        if (valeur.isEmpty()) y += 11;
        g.fill(x, y, x + w, y + 1, PAPIER2);
        return y + 8;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}

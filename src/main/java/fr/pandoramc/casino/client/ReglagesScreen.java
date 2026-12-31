package fr.pandoramc.casino.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.casino.Casino;
import fr.pandoramc.casino.CasinoBlockEntity;
import fr.pandoramc.casino.Jeu;
import fr.pandoramc.casino.Jetons;
import fr.pandoramc.casino.Reglages;
import fr.pandoramc.casino.Reglages.Reglage;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/** Réglages d'une table, ouverts avec la clé de casino : ses règles, sa caisse et sa serrure. Dessiné pour 640 × 360. */
public class ReglagesScreen extends Screen {
    private record Bouton(int x, int y, int w, int h, boolean actif, Runnable action) {
        boolean sur(double mx, double my) {
            return mx >= x && my >= y && mx < x + w && my < y + h;
        }
    }

    private static final int L = 560;

    final BlockPos pos;
    private final CasinoBlockEntity be;
    private final Jeu jeu;
    private Reglages r;
    private CompoundTag donnees;
    private boolean change;
    private String avis = "";
    private long avisAt;
    private int somme = 100;
    private final List<Bouton> boutons = new ArrayList<>();
    private EditBox nom;
    private float ech = 1;
    private int w, h;

    ReglagesScreen(CasinoBlockEntity be, CompoundTag donnees) {
        super(Component.empty());
        this.be = be;
        this.pos = be.getBlockPos();
        this.jeu = be.jeu;
        this.donnees = donnees;
        this.r = new Reglages(jeu).lire(donnees.getCompound("regles"));
    }

    void recevoir(CompoundTag d) {
        donnees = d;
        if (change) return;
        r = new Reglages(jeu).lire(d.getCompound("regles"));
        if (nom != null) nom.setValue(r.nom);
        change = false;
    }

    void avis(String t) {
        avis = t;
        avisAt = Util.getMillis();
    }

    @Override
    protected void init() {
        ech = Math.min(width / 640F, height / 360F);
        nom = new EditBox(font, 0, 0, 170, 12, Component.empty());
        nom.setBordered(false);
        nom.setMaxLength(24);
        nom.setValue(r.nom);
        nom.setFormatter((s, i) -> Ui.modernBold(s).getVisualOrderText());
        nom.setHint(Ui.modern(jeu.nom));
        nom.setResponder(s -> {
            if (!s.equals(r.nom)) change = true;
            r.nom = s;
        });
        addWidget(nom);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (be.isRemoved() || !minecraft.player.isAlive() || minecraft.player.position().distanceTo(be.centre()) > 7) onClose();
    }

    private void envoyer(int quoi, int montant) {
        PacketDistributor.sendToServer(new Casino.Regler(pos, quoi, montant, quoi == 0 ? r.ecrire() : new CompoundTag()));
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        double mx = x / ech, my = y / ech;
        nom.setFocused(nom.isMouseOver(mx, my));
        if (nom.isFocused()) {
            setFocused(nom);
            return nom.mouseClicked(mx, my, button);
        }
        for (Bouton b : List.copyOf(boutons)) {
            if (!b.sur(mx, my) || !b.actif) continue;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1, 0.3F));
            b.action.run();
            return true;
        }
        return true;
    }

    private void texte(GuiGraphics g, Component t, int x, int y, int c) {
        g.drawString(font, t, x, y, c, false);
    }

    private int bouton(GuiGraphics g, int x, int y, int l, int haut, String t, int couleur, boolean actif, double mx, double my, Runnable action) {
        Component c = Ui.modernBold(t);
        if (l == 0) l = font.width(c) + 18;
        Bouton b = new Bouton(x, y, l, haut, actif, action);
        boutons.add(b);
        Ui.smoothRound(g, x, y, l, haut, 4, actif ? couleur : 0x10FFFFFF);
        if (actif && b.sur(mx, my)) Ui.smoothRound(g, x, y, l, haut, 4, 0x28FFFFFF);
        texte(g, c, x + (l - font.width(c)) / 2, y + haut / 2 - 5, !actif ? 0xFF85827B : couleur == CasinoScreen.OR ? CasinoScreen.SOMBRE : Ui.TEXT);
        return x + l + 4;
    }

    private void regler(Reglage q, int valeur) {
        r.set(q.id(), valeur);
        change = true;
    }

    private void ligne(GuiGraphics g, Reglage q, int x, int y, int l, int haut, double mx, double my) {
        boolean seul = q.id().equals("banque") && !donnees.getBoolean("admin");
        int m = y + haut / 2, v = r.get(q.id()), droite = x + l;
        texte(g, Ui.modernBold(q.nom()), x, q.detail().isEmpty() ? m - 4 : m - 9, Ui.TEXT);
        if (!q.detail().isEmpty()) texte(g, Ui.modern(q.detail()), x, m + 1, CasinoScreen.DOUX);
        g.fill(x, y + haut - 1, droite, y + haut, 0x14FFFFFF);
        if (q.oui()) bouton(g, droite - 42, m - 8, 42, 16, v != 0 ? "Oui" : "Non", v != 0 ? CasinoScreen.VERT : CasinoScreen.GRIS, !seul, mx, my, () -> regler(q, v != 0 ? 0 : 1));
        else if (q.noms() != null) {
            int bx = droite;
            for (int i = q.valeurs().length - 1; i >= 0; i--) {
                int k = q.valeurs()[i], bl = font.width(Ui.modernBold(q.noms()[i])) + 10;
                bx -= bl;
                bouton(g, bx, m - 8, bl, 16, q.noms()[i], k == v ? CasinoScreen.OR : CasinoScreen.GRIS, true, mx, my, () -> regler(q, k));
                bx -= 3;
            }
        } else {
            int i = q.rang(v);
            bouton(g, droite - 18, m - 8, 18, 16, "+", CasinoScreen.GRIS, i < q.valeurs().length - 1, mx, my, () -> regler(q, q.valeurs()[i + 1]));
            Component t = Ui.modernBold(q.texte(v));
            texte(g, t, droite - 18 - 26 - font.width(t) / 2, m - 4, Ui.TEXT);
            bouton(g, droite - 88, m - 8, 18, 16, "-", CasinoScreen.GRIS, i > 0, mx, my, () -> regler(q, q.valeurs()[i - 1]));
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x70000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float pt) {
        super.render(g, mouseX, mouseY, pt);
        ech = Math.min(width / 640F, height / 360F);
        w = Math.round(width / ech);
        h = Math.round(height / ech);
        double mx = mouseX / ech, my = mouseY / ech;
        boutons.clear();
        List<Reglage> table = new ArrayList<>(), jeuR = new ArrayList<>();
        for (Reglage q : Reglages.liste(jeu)) (q.regle() ? jeuR : table).add(q);
        // colonnes de même longueur
        while (table.size() > jeuR.size() + 1) jeuR.add(table.removeLast());
        int lignes = Math.max(table.size(), jeuR.size()), haut = Mth.clamp(190 / Math.max(1, lignes), 21, 26), H = 58 + lignes * haut + 66;
        int x = w / 2 - L / 2, y = h / 2 - H / 2;
        g.pose().pushPose();
        g.pose().scale(ech, ech, 1);
        Ui.smoothRound(g, x, y, L, H, 7, 0xF2141518);
        texte(g, Ui.modern("Réglages de cette table"), x + 16, y + 10, CasinoScreen.DOUX);
        Ui.smoothRound(g, x + 14, y + 21, 180, 17, 4, nom.isFocused() ? 0x30FFFFFF : 0x18FFFFFF);
        nom.setX(x + 20);
        nom.setY(y + 26);
        nom.render(g, (int) mx, (int) my, pt);
        int bx = x + L - 14 - font.width(Ui.modernBold("Réglages d'origine")) - font.width(Ui.modernBold("Enregistrer")) - 40;
        bx = bouton(g, bx, y + 14, 0, 22, "Réglages d'origine", CasinoScreen.GRIS, true, mx, my, () -> {
            int banque = r.get("banque");
            r = new Reglages(jeu);
            if (!donnees.getBoolean("admin")) r.set("banque", banque);
            nom.setValue("");
            change = true;
        });
        bouton(g, bx, y + 14, 0, 22, "Enregistrer", CasinoScreen.OR, change, mx, my, () -> {
            envoyer(0, 0);
            change = false;
            avis("Réglages enregistrés");
        });
        int col = (L - 28 - 24) / 2;
        for (int i = 0; i < table.size(); i++) ligne(g, table.get(i), x + 14, y + 46 + i * haut, col, haut, mx, my);
        for (int i = 0; i < jeuR.size(); i++) ligne(g, jeuR.get(i), x + 14 + col + 24, y + 46 + i * haut, col, haut, mx, my);

        // caisse et serrure
        int yy = y + H - 68;
        Ui.smoothRound(g, x + 14, yy, col, 56, 5, 0x10FFFFFF);
        texte(g, Ui.modern("Caisse de la table"), x + 22, yy + 7, CasinoScreen.DOUX);
        texte(g, Ui.modernTitle(Jetons.texte(donnees.getLong("caisse"))), x + 22, yy + 19, Ui.TEXT);
        texte(g, Ui.modern("Misé " + Jetons.texte(donnees.getLong("mises")) + ", payé " + Jetons.texte(donnees.getLong("payes")) + ", " + donnees.getInt("parties") + " parties"), x + 22, yy + 41, CasinoScreen.DOUX);
        int dx = x + 14 + col - 8 - 128;
        bouton(g, dx, yy + 5, 18, 14, "-", CasinoScreen.GRIS, somme > 1, mx, my, () -> somme = suivante(-1));
        Component s = Ui.modernBold(Jetons.texte(somme));
        texte(g, s, dx + 64 - font.width(s) / 2, yy + 8, Ui.TEXT);
        bouton(g, dx + 110, yy + 5, 18, 14, "+", CasinoScreen.GRIS, somme < 100000, mx, my, () -> somme = suivante(1));
        bouton(g, dx, yy + 22, 62, 16, "Déposer", CasinoScreen.GRIS, donnees.getInt("jetons") >= somme, mx, my, () -> envoyer(1, somme));
        bouton(g, dx + 66, yy + 22, 62, 16, "Retirer", CasinoScreen.GRIS, donnees.getLong("caisse") > 0, mx, my, () -> envoyer(1, -somme));

        int sx = x + 14 + col + 24;
        boolean verrou = donnees.getBoolean("verrou");
        Ui.smoothRound(g, sx, yy, col, 56, 5, 0x10FFFFFF);
        texte(g, Ui.modern("Serrure"), sx + 8, yy + 7, CasinoScreen.DOUX);
        texte(g, Ui.modernBold(verrou ? "Réservée à une seule clé" : "Ouverte par toutes les clés"), sx + 8, yy + 20, Ui.TEXT);
        texte(g, Ui.modern(verrou ? "Les autres clés ne l'ouvrent plus" : "La clé en main deviendra la seule"), sx + 8, yy + 41, CasinoScreen.DOUX);
        String v = verrou ? "Libérer" : "Réserver à ma clé";
        int vl = font.width(Ui.modernBold(v)) + 16;
        bouton(g, sx + col - 8 - vl, yy + 14, vl, 18, v, CasinoScreen.GRIS, true, mx, my, () -> envoyer(2, 0));

        if (!avis.isEmpty() && Util.getMillis() - avisAt < 3000) {
            Component t = Ui.modernBold(avis);
            int l = font.width(t) + 20, ty = Math.min(h - 20, y + H + 4);
            Ui.smoothRound(g, w / 2 - l / 2, ty, l, 17, 5, 0xF0141518);
            texte(g, t, w / 2 - font.width(t) / 2, ty + 5, CasinoScreen.OR);
        }
        g.pose().popPose();
    }

    private int suivante(int sens) {
        int[] v = {1, 5, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10000, 25000, 50000, 100000};
        int i = 0;
        while (i < v.length - 1 && v[i] < somme) i++;
        return v[Mth.clamp(i + sens, 0, v.length - 1)];
    }
}

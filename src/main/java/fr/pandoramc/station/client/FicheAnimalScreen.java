package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import fr.pandoramc.mob.Adoptable;
import fr.pandoramc.mob.Adoption;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Fiche d'un animal (Maj + clic droit, main vide). Sauvage : où en est son apprivoisement. Apprivoisé : nom, état,
 * qualités, reproduction et ordres ; les boutons ne sont montrés qu'à son maître (et aux administrateurs).
 * Élevage : pas de maître ni d'ordres, seulement sa faim et sa reproduction.
 */
public class FicheAnimalScreen extends Screen {
    private static final int W = 330, H = 214, GAUCHE = 112;

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final int animal;
    private CompoundTag t;
    private final List<Hit> hits = new ArrayList<>();
    private final ModernField nom = new ModernField(24, "Donne-lui un nom", c -> c != '§');
    private long relacherDemande = -10_000;
    private int ticks = 0;

    private FicheAnimalScreen(int animal, CompoundTag fiche) {
        super(Component.literal("Fiche de l'animal"));
        this.animal = animal;
        t = fiche;
        nom.setValue(t.getString("Nom"));
        nom.onEnter = this::nommer;
    }

    /** Fiche envoyée par le serveur : ouvre l'écran, ou met à jour celui qui est ouvert sur cet animal. */
    public static void recevoir(Adoption.FichePayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof FicheAnimalScreen s && s.animal == p.entity()) {
            s.t = p.fiche();
            if (!s.nom.focused) s.nom.setValue(s.t.getString("Nom"));
        } else if (p.ouvrir() && mc.screen == null) {
            mc.setScreen(new FicheAnimalScreen(p.entity(), p.fiche()));
        }
    }

    private void envoyer(String action, String arg) {
        PacketDistributor.sendToServer(new Adoption.ActionPayload(animal, action, arg));
    }

    private void nommer() {
        nom.focused = false;
        if (!nom.value().trim().equals(t.getString("Nom"))) envoyer("nom", nom.value());
    }

    private Adoptable entite() {
        return minecraft != null && minecraft.level != null && minecraft.level.getEntity(animal) instanceof Adoptable a ? a : null;
    }

    @Override
    public void tick() {
        Adoptable a = entite();
        if (a == null || !a.isAlive() || a.distanceToSqr(minecraft.player) > 20 * 20) onClose();
        else if (++ticks % 20 == 0) envoyer("voir", "");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (nom.focused) nommer();
        super.onClose();
    }

    // ---- dessin ----

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return (height - H) / 2;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int x = x0(), y = y0();
        boolean apprivoise = t.getBoolean("Apprivoise"), sien = t.getBoolean("Sien");
        Ui.smoothRound(g, x, y, W, H, 9, 0xE0141619);

        // À gauche : l'animal, son sexe, son âge, ses qualités.
        Ui.smoothRound(g, x + 8, y + 8, GAUCHE, 92, 8, 0x12FFFFFF);
        figure(g, x + 8, y + 8, GAUCHE, 92, mx, my);
        int ly = y + 107;
        ligne(g, "Sexe", t.getBoolean("Male") ? "Mâle" : "Femelle", x + 10, ly);
        ligne(g, "Âge", t.getString("Age"), x + 10, ly + 12);
        if (t.getBoolean("Elevage")) ligne(g, "Laisse", t.getString("Laisse"), x + 10, ly + 24);
        else ligne(g, "Maître", apprivoise ? t.getString("Maitre") : "Sauvage", x + 10, ly + 24);
        int qy = ly + 42;
        for (String q : new String[] {"Force", "Vitesse", "Robustesse"}) {
            g.drawString(font, Ui.modern(q), x + 10, qy, 0xFFB4B8BE, false);
            for (int i = 0; i < 5; i++) Ui.smoothRound(g, x + 8 + GAUCHE - 46 + i * 9, qy + 1, 7, 5, 2, i < t.getInt(q) ? 0xFFE0B25A : 0x28FFFFFF);
            qy += 13;
        }

        // À droite : le nom puis la suite.
        int rx = x + GAUCHE + 20, rw = W - GAUCHE - 30;
        if (sien) {
            boolean survol = SystemsScreen.in(mx, my, rx, y + 8, rw, 18);
            Ui.smoothRound(g, rx, y + 8, rw, 18, 6, nom.focused ? 0x30FFFFFF : survol ? 0x22FFFFFF : 0x14FFFFFF);
            nom.render(g, font, rx + 7, y + 12, rw - 14, Ui.TEXT, true);
            hits.add(new Hit(rx, y + 8, rw, 18, () -> nom.focused = true));
        } else {
            String titre = t.getString("Nom").isEmpty() ? t.getString("Espece") : t.getString("Nom");
            g.drawString(font, Ui.modernBig(SystemsScreen.fit(font, titre, rw - 10)), rx, y + 12, Ui.TEXT, false);
        }
        g.drawString(font, Ui.modern(t.getString("Espece")), rx, y + 31, 0xFF9DA1A8, false);
        int ry = y + 45;
        barre(g, "Vie", t.getFloat("Vie"), t.getFloat("VieMax"), Math.round(t.getFloat("Vie")) + " / " + Math.round(t.getFloat("VieMax")), 0xFFD0565B, rx, ry, rw);
        ry += 13;
        if (t.getBoolean("Elevage")) elevage(g, rx, ry, rw);
        else if (apprivoise) apprivoise(g, rx, ry, rw, sien, mx, my);
        else sauvage(g, rx, ry, rw);
    }

    private void elevage(GuiGraphics g, int rx, int ry, int rw) {
        float faim = t.getFloat("Faim");
        barre(g, "Faim", faim, 100, Math.round(faim) + " %", 0xFFD98B3F, rx, ry, rw);
        ry = texte(g, "Broute seul sur l'herbe. Mange aussi " + t.getString("Mange") + ".", rx, ry + 17, rw, 0xFF9DA1A8);
        g.drawString(font, Ui.modernBold("Reproduction"), rx, ry + 5, Ui.TEXT, false);
        ry = texte(g, t.getString("Portee"), rx, ry + 17, rw, 0xFF9FE3BF);
        ry = texte(g, t.getString("Methode"), rx, ry, rw, 0xFF9DA1A8);
        g.drawString(font, Ui.modernBold("L'emmener"), rx, ry + 5, Ui.TEXT, false);
        texte(g, "Clic droit avec une laisse pour l'attraper, puis sur une barrière pour l'attacher.", rx, ry + 17, rw, 0xFF9DA1A8);
    }

    private void apprivoise(GuiGraphics g, int rx, int ry, int rw, boolean sien, int mx, int my) {
        for (String[] b : new String[][] {{"Faim", "Faim"}, {"Confiance", "Confiance"}, {"Energie", "Énergie"}}) {
            float v = t.getFloat(b[0]);
            int couleur = b[0].equals("Faim") ? 0xFFD98B3F : b[0].equals("Confiance") ? 0xFFD673A0 : 0xFF5AA7D6;
            barre(g, b[1], v, 100, Math.round(v) + " %", couleur, rx, ry, rw);
            ry += 13;
        }
        ry += 4;
        ry = texte(g, "Mange " + t.getString("Mange") + ".", rx, ry, rw, 0xFF9DA1A8);
        g.drawString(font, Ui.modernBold("Reproduction"), rx, ry + 3, Ui.TEXT, false);
        ry = texte(g, t.getString("Portee"), rx, ry + 14, rw, 0xFF9FE3BF);
        if (sien) ry = texte(g, t.getString("Methode"), rx, ry, rw, 0xFF9DA1A8);
        if (!sien) return;

        // Ordres et boutons, en bas.
        int y = y0() + H - 42, n = t.getBoolean("Garde") ? 4 : 3, bw = (rw - (n - 1) * 3) / n;
        for (int i = 0; i < n; i++) {
            Adoptable.Ordre o = Adoptable.Ordre.values()[i];
            bouton(g, o.label, rx + i * (bw + 3), y, bw, t.getInt("Ordre") == i ? 0xFFE6E6E6 : 0, mx, my, () -> {
                t.putInt("Ordre", o.ordinal());
                envoyer("ordre", o.name());
            });
        }
        y += 19;
        boolean sur = Util.getMillis() - relacherDemande < 3000;
        String autre = t.getString("Autre");
        int half = (rw - 3) / 2;
        bouton(g, sur ? "Confirmer" : "Relâcher", rx, y, half, sur ? 0xFFB83A3F : 0, mx, my, () -> {
            if (sur) {
                relacherDemande = -10_000;
                envoyer("relacher", "");
            } else {
                relacherDemande = Util.getMillis();
            }
        });
        if (!autre.isEmpty()) bouton(g, "Confier à " + autre, rx + half + 3, y, half, 0, mx, my, () -> envoyer("confier", ""));
        else g.drawCenteredString(font, Ui.modern(SystemsScreen.fit(font, "Confier : approche un joueur", half)), rx + half + 3 + half / 2, y + 4, 0xFF6E727A);
    }

    private void sauvage(GuiGraphics g, int rx, int ry, int rw) {
        ry += 6;
        g.drawString(font, Ui.modernBold("Apprivoisement"), rx, ry, Ui.TEXT, false);
        ry += 13;
        if (!t.getBoolean("Adoptable")) {
            texte(g, "Cet animal ne se laisse pas apprivoiser.", rx, ry, rw, 0xFF9DA1A8);
            return;
        }
        if (t.getBoolean("Pris")) {
            texte(g, "Il commence à faire confiance à quelqu'un d'autre.", rx, ry, rw, 0xFFE0B25A);
            return;
        }
        int en = t.getInt("Etape"), total = t.getInt("Etapes");
        for (int i = 0; i < total; i++) {
            Ui.smoothRound(g, rx, ry, 10, 10, 5, i < en ? 0xFF30A55E : i == en ? 0xFFE6E6E6 : 0x28FFFFFF);
            if (i > en) {
                g.drawString(font, Ui.modern("…"), rx + 15, ry, 0xFF6E727A, false);
                ry += 14;
                continue;
            }
            int bas = texte(g, t.getString("Etape" + i), rx + 15, ry, rw - 15, i < en ? 0xFF7F848B : Ui.TEXT);
            if (i == en) {
                int fois = Math.max(1, t.getInt("Fois")), fait = Math.min(fois, t.getInt("Fait"));
                Ui.smoothRound(g, rx + 15, bas + 2, rw - 15, 4, 2, 0x28FFFFFF);
                if (fait > 0) Ui.smoothRound(g, rx + 15, bas + 2, Math.max(4, (rw - 15) * fait / fois), 4, 2, 0xFF30A55E);
                bas += 9;
            }
            ry = Math.max(ry + 14, bas + 3);
        }
    }

    private void ligne(GuiGraphics g, String cle, String valeur, int x, int y) {
        g.drawString(font, Ui.modern(cle), x, y, 0xFF8A8E95, false);
        Component v = Ui.modern(SystemsScreen.fit(font, valeur, GAUCHE - 44));
        g.drawString(font, v, x + GAUCHE - 4 - font.width(v), y, Ui.TEXT, false);
    }

    private void barre(GuiGraphics g, String nom, float valeur, float max, String texte, int couleur, int x, int y, int w) {
        g.drawString(font, Ui.modern(nom), x, y, 0xFFB4B8BE, false);
        int bx = x + 48, bw = w - 48 - 40;
        Ui.smoothRound(g, bx, y + 2, bw, 5, 2, 0x28FFFFFF);
        int plein = Math.round(bw * Math.min(1F, max <= 0 ? 0 : valeur / max));
        if (plein > 0) Ui.smoothRound(g, bx, y + 2, Math.max(4, plein), 5, 2, couleur);
        Component v = Ui.modern(texte);
        g.drawString(font, v, x + w - font.width(v), y, Ui.TEXT, false);
    }

    /** Texte sur plusieurs lignes ; renvoie le bas. */
    private int texte(GuiGraphics g, String s, int x, int y, int w, int couleur) {
        for (FormattedCharSequence l : font.split(Ui.modern(s), w)) {
            g.drawString(font, l, x, y, couleur, false);
            y += 10;
        }
        return y;
    }

    private void bouton(GuiGraphics g, String s, int x, int y, int w, int plein, int mx, int my, Runnable action) {
        boolean survol = SystemsScreen.in(mx, my, x, y, w, 16);
        Ui.smoothRound(g, x, y, w, 16, 6, plein != 0 ? plein : survol ? 0x30FFFFFF : 0x1CFFFFFF);
        Component c = Ui.modern(SystemsScreen.fit(font, s, w - 6));
        g.drawString(font, c, x + (w - font.width(c)) / 2, y + 3, plein == 0xFFE6E6E6 ? 0xFF111111 : Ui.TEXT, false);
        hits.add(new Hit(x, y, w, 16, action));
    }

    /** L'animal lui-même, tel qu'il est dans le monde (assis, petit…), tourné de trois quarts. */
    private void figure(GuiGraphics g, int x, int y, int w, int h, int mx, int my) {
        Adoptable a = entite();
        if (a == null) return;
        float corps = a.yBodyRot, corpsO = a.yBodyRotO, tete = a.yHeadRot, teteO = a.yHeadRotO, yr = a.getYRot(), xr = a.getXRot(), xo = a.xRotO, yo = a.yRotO;
        float angle = 215F, regard = angle + Math.clamp((mx - (x + w / 2F)) * -0.3F, -30F, 30F);
        a.yBodyRot = a.yBodyRotO = angle;
        a.yHeadRot = a.yHeadRotO = regard;
        a.setYRot(angle);
        a.yRotO = angle;
        a.setXRot(0F);
        a.xRotO = 0F;
        boolean nomVu = a.isCustomNameVisible();
        a.setCustomNameVisible(false);
        g.enableScissor(x, y, x + w, y + h);
        Quaternionf penche = new Quaternionf().rotateX(-0.2F);
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI).mul(penche);
        float scale = a.previewZoom() * Math.min(300F, 50F / Math.max(0.1F, Math.max(a.getBbHeight(), a.getBbWidth())));
        InventoryScreen.renderEntityInInventory(g, x + w / 2F, y + h / 2F, scale, new Vector3f(0F, a.getBbHeight() / 2F + 5F / scale, 0F), pose, penche, a);
        g.disableScissor();
        a.setCustomNameVisible(nomVu);
        a.yBodyRot = corps;
        a.yBodyRotO = corpsO;
        a.yHeadRot = tete;
        a.yHeadRotO = teteO;
        a.setYRot(yr);
        a.yRotO = yo;
        a.setXRot(xr);
        a.xRotO = xo;
    }

    // ---- souris, clavier ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        boolean avant = nom.focused;
        for (Hit h : List.copyOf(hits)) {
            if (!SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) continue;
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1F));
            h.action().run();
            return true;
        }
        if (avant) nommer();
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return nom.charTyped(c) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (nom.keyPressed(key)) return true;
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
}

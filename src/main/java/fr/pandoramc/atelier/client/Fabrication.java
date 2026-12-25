package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.atelier.Atelier;
import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu d'une table de craft : prendre chaque ingrédient dans la liste et le poser sur sa silhouette autour de l'objet, puis
 * réussir les gestes du métier ({@link Geste}). Chaque étape est envoyée au serveur, qui compte et décide (voir {@link Atelier}).
 */
final class Fabrication {
    private static final Map<Dossier, String> OUTILS = Map.of(Dossier.FORGE, "marteau", Dossier.MENUISIER, "scie", Dossier.COUTURE, "aiguille",
            Dossier.PHARMACIE, "seringue", Dossier.ELECTRONIQUE, "tournevis", Dossier.MECANICIEN, "tournevis", Dossier.FORTUNE, "corde");
    private static final float SLOT = 24;
    private static final int GLISSE_MS = 450;

    final float cx, cy;
    private final Dossier dossier;
    private final Recette recette;
    private final List<float[]> places = new ArrayList<>();
    private final boolean[] posees;
    private final Geste geste;
    private final ItemStack outil;
    private int main = -1, coups, erreurs;
    private long travailAt, erreurAt, posePourAt;
    private int dernierePosee = -1;
    private String erreur = "";
    private boolean bas;

    Fabrication(Dossier dossier, Recette recette, float cx, float cy) {
        this.dossier = dossier;
        this.recette = recette;
        this.cx = cx;
        this.cy = cy;
        int n = recette.ingredients().size();
        posees = new boolean[n];
        // les silhouettes sont mélangées : il faut les reconnaître
        List<Integer> ordre = new ArrayList<>();
        for (int i = 0; i < n; i++) ordre.add(i);
        Collections.shuffle(ordre);
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * ordre.get(i) / n - Math.PI / 2;
            places.add(new float[] {cx + 62 * (float) Math.cos(a), cy + 42 * (float) Math.sin(a)});
        }
        geste = Geste.pour(dossier, this);
        outil = outil(dossier);
        if (n == 0) travailAt = Util.getMillis();
    }

    /** L'outil du métier, vide si on travaille à mains nues. */
    static ItemStack outil(Dossier d) {
        String id = OUTILS.get(d);
        return id == null ? ItemStack.EMPTY : fr.pandoramc.armes.Composants.stack("pandoramc:" + id, 1);
    }

    boolean posee(int i) {
        return i < posees.length && posees[i];
    }

    boolean travail() {
        return travailAt != 0;
    }

    private boolean fini() {
        return coups >= dossier.coups();
    }

    /** Le travail du métal, qui prend tout l'écran, ou null (autre table, ou ingrédients pas encore posés). */
    Forgeage forgeage() {
        return travail() && geste instanceof Forgeage f && Util.getMillis() - travailAt > GLISSE_MS ? f : null;
    }

    /** L'écran s'assombrit avant de passer devant le foyer. */
    float noir() {
        return travail() && dossier == Dossier.FORGE ? Math.min(1, (Util.getMillis() - travailAt) / (float) GLISSE_MS) : 0;
    }

    int coups() {
        return coups;
    }

    /** L'objet apparaît peu à peu : pâle au début, entier au dernier geste. */
    float solidite() {
        return fini() ? 1 : (travail() ? 0.45F : 0.16F) + 0.13F * coups;
    }

    float avance() {
        int n = 0;
        for (boolean b : posees) if (b) n++;
        return (n + coups * 2F) / (posees.length + dossier.coups() * 2F);
    }

    boolean erreurRecente() {
        return Util.getMillis() - erreurAt < 1500;
    }

    String consigne() {
        if (erreurRecente()) return erreur;
        if (!travail()) return main >= 0 ? "Pose-le sur sa silhouette" : "Prends un ingrédient dans la liste";
        return fini() ? "Dernières finitions…" : geste.consigne();
    }

    // ---- étapes ----

    static void son(SoundEvent s, float ton, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(s, ton, volume));
    }

    private static void envoyer(int type, int piece) {
        PacketDistributor.sendToServer(new Atelier.GestePayload(type, piece));
    }

    /** Un geste réussi. */
    void reussi() {
        coups++;
        son(SoundEvents.NOTE_BLOCK_PLING.value(), 1.1F + coups * 0.6F / dossier.coups(), 0.35F);
        envoyer(Atelier.REUSSI, 0);
    }

    void rate(String pourquoi) {
        erreurs++;
        erreur = pourquoi;
        erreurAt = Util.getMillis();
        son(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7F, 0.6F);
        envoyer(Atelier.ERREUR, 0);
    }

    private boolean gesteActif() {
        return travail() && !fini() && Util.getMillis() - travailAt > GLISSE_MS;
    }

    // ---- souris (NaN = barre d'espace) ----

    void prendre(int i) {
        if (posees[i]) return;
        main = i;
        son(SoundEvents.ITEM_PICKUP, 1.4F, 0.3F);
    }

    void presser(float x, float y) {
        bas = true;
        if (gesteActif()) geste.presser(x, y);
        else if (main >= 0) poser(x, y);
    }

    void relacher(float x, float y) {
        bas = false;
        if (gesteActif()) geste.relacher();
        else if (main >= 0) poser(x, y);
    }

    /** Glisser puis lâcher, ou deux clics : lâché ailleurs que sur une silhouette, l'ingrédient reste dans la main. */
    private void poser(float x, float y) {
        for (int i = 0; i < places.size(); i++) {
            float[] p = places.get(i);
            if (posees[i] || Math.hypot(p[0] - x, p[1] - y) > SLOT * 0.62) continue;
            // deux fois le même objet dans la recette : les deux places se valent
            if (!recette.ingredients().get(i).item().equals(recette.ingredients().get(main).item())) {
                rate("Ce n'est pas sa place");
                main = -1;
                return;
            }
            posees[i] = true;
            dernierePosee = i;
            posePourAt = Util.getMillis();
            main = -1;
            son(SoundEvents.WOOD_PLACE, 1.2F, 0.6F);
            envoyer(Atelier.POSER, i);
            for (boolean b : posees) if (!b) return;
            travailAt = Util.getMillis();
            return;
        }
    }

    // ---- dessin ----

    void dessiner(GuiGraphics g, float mx, float my) {
        long now = Util.getMillis();
        // une fois tout posé, les ingrédients glissent vers le milieu et deviennent l'objet
        float glisse = travail() ? Math.min(1, (now - travailAt) / (float) GLISSE_MS) : 0;
        if (glisse < 1) for (int i = 0; i < places.size(); i++) {
            float[] p = places.get(i);
            ItemStack s = AtelierScreen.icone(recette.ingredients().get(i).item());
            if (posees[i]) {
                float t = i == dernierePosee ? Math.max(0, 1 - (now - posePourAt) / 160F) : 0, taille = SLOT * (1 + 0.35F * t) * (1 - glisse * 0.8F);
                AtelierScreen.item(g, s, p[0] + (cx - p[0]) * glisse - taille / 2, p[1] + (cy - p[1]) * glisse, taille);
            } else {
                boolean dessus = main >= 0 && Math.hypot(p[0] - mx, p[1] - my) < SLOT * 0.62;
                Dessin.disque(g, p[0], p[1], SLOT * 0.66F, 0x9C120E0A);
                Dessin.anneau(g, p[0], p[1], SLOT * 0.66F, 1, dessus ? 0xFFFFD890 : 0xB4E8DCC0, 12);
                g.flush();
                RenderSystem.setShaderColor(0.42F, 0.38F, 0.33F, 1);
                AtelierScreen.item(g, s, p[0] - SLOT * 0.42F, p[1], SLOT * 0.84F);
                g.flush();
                RenderSystem.setShaderColor(1, 1, 1, 1);
            }
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 40);
        if (gesteActif()) geste.dessiner(g, mx, my, bas, now);
        croix(g, cx, 175);
        g.pose().popPose();
    }

    /** Les erreurs : des croix, rouges quand elles sont perdues. */
    void croix(GuiGraphics g, float x, float y) {
        for (int i = 0; i < dossier.erreurs(); i++) croix(g, x + (i - (dossier.erreurs() - 1) / 2F) * 12, y, i < erreurs ? 0xFFFF5A40 : 0x70FFFFFF);
    }

    private static void croix(GuiGraphics g, float x, float y, int couleur) {
        Dessin.ligne(g, x - 2.6F, y - 2.6F, x + 2.6F, y + 2.6F, 3.2F, 0xC0100C08);
        Dessin.ligne(g, x - 2.6F, y + 2.6F, x + 2.6F, y - 2.6F, 3.2F, 0xC0100C08);
        Dessin.ligne(g, x - 2.4F, y - 2.4F, x + 2.4F, y + 2.4F, 1.5F, couleur);
        Dessin.ligne(g, x - 2.4F, y + 2.4F, x + 2.4F, y - 2.4F, 1.5F, couleur);
    }

    /** Ce que tient la souris : l'ingrédient, puis l'outil du métier. */
    void dessinerMain(GuiGraphics g, float mx, float my) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 60);
        if (main >= 0) AtelierScreen.item(g, AtelierScreen.icone(recette.ingredients().get(main).item()), mx - SLOT / 2, my, SLOT);
        else if (gesteActif() && !outil.isEmpty() && Math.abs(mx - cx) < 90 && Math.abs(my - cy) < 66) {
            // l'outil bouge avec le geste ; la pointe de la souris reste visible
            g.pose().translate(mx + 5, my - 5 + (bas ? 3 : 0), 0);
            g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(bas ? -18 : 0));
            AtelierScreen.item(g, outil, 0, -8, 20);
        }
        g.pose().popPose();
    }
}

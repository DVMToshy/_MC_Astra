package fr.pandoramc.eau.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.client.AgricultureClient;
import fr.pandoramc.eau.EauBlockEntity;
import fr.pandoramc.eau.EauBlockEntity.Etat;
import fr.pandoramc.eau.Machine;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** La fiche de la machine à eau regardée. */
public final class EauClient {
    private static final int VERT = 0xFF7BD88F, OCRE = 0xFFE0B060, ROUGE = 0xFFE57373, SALE = 0xFFB9C27A, PROPRE = 0xFF7CC4FF;

    private record Ligne(String nom, String valeur, int couleur) {}

    private EauClient() {}

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null || mc.player == null || !AgriReglages.oui("infos") || !(AgricultureClient.vise(mc) instanceof EauBlockEntity be)) return;
        Machine m = be.machine();
        List<Ligne> l = new ArrayList<>();
        Etat e = be.etat();
        if (m.cuve()) l.add(new Ligne("Toit", be.ouvert() ? "ouvert" : "fermé", be.ouvert() ? VERT : OCRE));
        if (e != Etat.FERME) l.add(new Ligne("État", e.texte, e == Etat.MARCHE || e == Etat.PLEIN ? VERT : OCRE));
        l.add(new Ligne(m.traite() ? "Eau brute" : "Eau non potable", litres(be.brute(), be), SALE));
        if (m.traite()) l.add(new Ligne("Eau potable", litres(be.potable(), be), PROPRE));
        if (be.filtre() >= 0) l.add(new Ligne("Filtre", Math.round(be.filtre() * 100) + " %", be.filtre() > 0.2F ? VERT : ROUGE));
        String avec = e == Etat.FILTRE ? m == Machine.FILTRE_A_EAU ? "Il faut un sac de charbon" : m == Machine.STATION_DE_TRAITEMENT ? "Il faut une cartouche filtrante" : "Cartouche ou sac de charbon"
                : m.cuve() ? be.ouvert() ? "Accroupi + clic droit : fermer" : "Accroupi + clic droit : ouvrir" : null;
        GuiGraphics g = event.getGuiGraphics();
        int w = AgricultureClient.W, x = Math.min(g.guiWidth() / 2 + 72, g.guiWidth() - w - 6), y = g.guiHeight() / 2 - 20;
        Ui.smoothRound(g, x, y, w, 22 + l.size() * 12 + (avec == null ? 0 : 12), 7, 0xC8141619);
        g.drawString(mc.font, Ui.modernBold(m.nom), x + 8, y + 6, Ui.TEXT, false);
        y += 19;
        for (Ligne i : l) {
            AgricultureClient.ligne(g, mc.font, i.nom, i.valeur, i.couleur, x, y);
            y += 12;
        }
        if (avec != null) g.drawString(mc.font, Ui.modern(avec), x + 8, y, 0xFF8A9097, false);
    }

    private static String litres(float v, EauBlockEntity be) {
        // Une petite cuve se lit au dixième.
        String s = be.capacite() < 100 && v < be.capacite() ? String.format(java.util.Locale.FRENCH, "%.1f", v) : "" + Math.round(v);
        return s + " / " + be.capacite() + " L";
    }
}

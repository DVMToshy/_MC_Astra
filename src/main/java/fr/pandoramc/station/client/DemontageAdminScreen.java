package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.armes.Composants;
import fr.pandoramc.atelier.Atelier;
import fr.pandoramc.atelier.Demontage;
import fr.pandoramc.atelier.Etapes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Craft › Désassemblage : les objets qui se démontent à la table de désassemblage, leurs chances de réussite et ce
 * qu'on en récupère. Les fiches sont celles de {@link ComposantsAdminScreen} : leurs « ingrédients » sont ici les pièces récupérées.
 */
final class DemontageAdminScreen extends ComposantsAdminScreen {
    private Demontage.Regles regles = Demontage.regles();

    DemontageAdminScreen(Screen parent) {
        super(parent, "Désassemblage");
    }

    private static Fiche fiche(Demontage.Fiche d) {
        Fiche q = new Fiche(new Composants.Recette(d.item(), 1, d.temps(), List.of()));
        q.reussite = d.reussite();
        q.niveau = d.niveau();
        d.gestes().forEach(e -> q.gestes.put(e.etape(), e.fois()));
        for (Demontage.Butin b : d.butins()) {
            Ing i = new Ing(b.item(), b.nombre());
            i.chance = b.chance();
            q.ingredients.add(i);
        }
        return q;
    }

    private static Demontage.Fiche ecrire(Fiche q) {
        return new Demontage.Fiche(q.item, q.reussite, q.temps, q.ingredients.stream().map(i -> new Demontage.Butin(i.item, i.nombre, i.chance)).toList(), gestes(q), q.niveau);
    }

    /** Le mini-jeu choisi, dans l'ordre où il se joue ; vide = automatique. */
    private static List<Demontage.Geste> gestes(Fiche q) {
        return Demontage.GESTES.stream().filter(e -> q.gestes.getOrDefault(e, 0) > 0).map(e -> new Demontage.Geste(e, q.gestes.get(e))).toList();
    }

    /** Le mini-jeu : combien de fois chaque geste. Tant qu'on n'y touche pas, il suit les pièces récupérées. */
    private int miniJeu(GuiGraphics g, Fiche q, int x, int y, int w, int mx, int my) {
        boolean auto = q.gestes.isEmpty();
        g.drawString(font, Ui.modernBig("Mini-jeu"), x, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, auto ? "automatique, d'après les pièces" : "choisi pour cet objet", w - 70)), x + 62, y + 1, 0xFF8A8E95, false);
        y += 15;
        Map<String, Integer> joues = new HashMap<>(q.gestes);
        if (auto) Etapes.gestes(ecrire(q).butins()).forEach(e -> joues.put(e.etape(), e.fois()));
        int half = (w - 8) / 2;
        for (int i = 0; i < Demontage.GESTES.size(); i++) {
            String e = Demontage.GESTES.get(i);
            int n = joues.getOrDefault(e, 0), cx = x + i % 2 * (half + 8), cy = y + i / 2 * 23;
            Ui.smoothRound(g, cx, cy, half, 20, 6, n > 0 ? 0x1CFFFFFF : 0x0AFFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, NOMS.get(i), half - 72)), cx + 7, ty(cy, 20), n > 0 ? Ui.TEXT : 0xFF7E8289, false);
            compteur(g, n == 0 ? "non" : n + " ×", cx + half - 64, cy + 2, 62, mx, my, d -> {
                int v = Math.clamp(n + Integer.signum(d), 0, Demontage.MAX_FOIS);
                if (v == 0 && joues.values().stream().mapToInt(k -> k).sum() == n) {
                    toast("Garde au moins un geste");
                    return;
                }
                joues.put(e, v);
                q.gestes.clear();
                q.gestes.putAll(joues);
            });
        }
        y += 46;
        if (!auto) {
            bouton(g, "Remettre en automatique", Ui.TEXT, x, y, mx, my, () -> change(q.gestes::clear));
            y += 22;
        }
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Puis le joueur récupère les pièces une à une.", w)), x, y, 0xFF8A8E95, false);
        return y + 17;
    }

    private static final List<String> NOMS = List.of("Dévisser", "Découdre", "Casser", "Forcer");

    @Override
    List<Runnable> listeners() {
        return Atelier.LISTENERS;
    }

    @Override
    List<Fiche> lire() {
        regles = Demontage.regles();
        return Demontage.fiches().stream().map(DemontageAdminScreen::fiche).toList();
    }

    @Override
    String envoyer() {
        PacketDistributor.sendToServer(new Atelier.EditPayload(Atelier.Dossier.DEMONTAGE.id(), Demontage.write(new ArrayList<>(fiches.stream().map(DemontageAdminScreen::ecrire).toList()), regles)));
        return "Désassemblage actualisé pour tout le serveur";
    }

    @Override
    String vide() {
        return "Aucun objet à démonter.";
    }

    @Override
    int liste() {
        return 168;
    }

    /** Des centaines d'objets : une recherche au-dessus, et seules les lignes visibles sont dessinées. */
    @Override
    void renderListe(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, w = liste() - 12, y = top() + 3, debut = top() + 41, h = bottom() - debut;
        champ(g, x, y, w, mx, my);
        bouton(g, x, y + 19, w, mx, my);
        String s = simplifier(recherche.value());
        List<Fiche> l = s.isEmpty() ? fiches : fiches.stream().filter(q -> simple(q.nom()).contains(s)).toList();
        int total = l.size() * LIGNE;
        listeScroll = Math.clamp(listeScroll, 0, Math.max(0, total - h));
        g.enableScissor(x0(), debut, x0() + liste(), bottom());
        for (int i = listeScroll / LIGNE; i < l.size() && debut - listeScroll + i * LIGNE < bottom(); i++) ligne(g, l.get(i), x, debut - listeScroll + i * LIGNE, w, debut, mx, my);
        if (l.isEmpty()) g.drawString(font, Ui.modern("Rien ne correspond"), x + 4, debut + 5, 0xFF8A8E95, false);
        g.disableScissor();
        if (total > h) {
            int b = Math.max(12, h * h / total), by = debut + (h - b) * listeScroll / (total - h);
            g.fill(x0() + liste() - 4, by, x0() + liste() - 2, by + b, 0x50FFFFFF);
        }
    }

    private void bouton(GuiGraphics g, int x, int y, int w, int mx, int my) {
        pill(g, Ui.modernBold(ajout()[0]), x, y, w, 16, SystemsScreen.in(mx, my, x, y, w, 16) ? 0x30FFFFFF : 0x1CFFFFFF, 0xFF9FE3BF);
        vis(x, y, w, 16, () -> {
            recherche.setValue("");
            ajouter();
        });
    }

    private void ligne(GuiGraphics g, Fiche q, int x, int y, int w, int debut, int mx, int my) {
        int haut = Math.max(y, debut), bas = Math.min(y + LIGNE - 1, bottom());
        if (bas <= haut) return;
        boolean on = f == q;
        if (on || SystemsScreen.in(mx, my, x, haut, w, bas - haut)) Ui.smoothRound(g, x, y, w, LIGNE - 1, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
        g.renderItem(q.icone, x + 2, y + 1);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, q.nom(), w - 24)), x + 21, ty(y, LIGNE - 1), on ? Ui.TEXT : 0xFFB4B8BE, false);
        vis(x, haut, w, bas - haut, () -> {
            f = q;
            scroll = 0;
            suppressionAt = -10000;
        });
    }

    @Override
    String[] ajout() {
        return new String[] {"+ Ajouter un objet", "Objet à démonter", "Cet objet se démonte déjà"};
    }

    @Override
    int renderFiche(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Fiche q = f;
        g.renderItem(q.icone, x, y - 2);
        g.drawString(font, Ui.modernBig(SystemsScreen.fit(font, q.nom(), w - 26)), x + 22, y + 1, Ui.TEXT, false);
        y += 20;
        int half = (w - 8) / 2;
        regle(g, "Chances de réussite", q.reussite + " %", x, y, half, mx, my, d -> q.reussite = pas(q.reussite, d));
        y = regle(g, "Temps de travail", q.temps < 60 ? q.temps + " s" : q.temps / 60 + " min " + q.temps % 60 + " s", x + half + 8, y, half, mx, my,
                d -> q.temps = Math.clamp(q.temps + d, Composants.MIN_TEMPS, Composants.MAX_TEMPS));
        y = regle(g, "Table", q.niveau == 1 ? "Niveaux 1 et 2" : "Niveau 2 seulement", x, y, half, mx, my, d -> q.niveau = Math.clamp(q.niveau + Integer.signum(d), 1, Demontage.NIVEAU_MAX));
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Raté : l'objet est perdu et rien n'est récupéré.", w)), x, y, 0xFF8A8E95, false);
        y += 15;
        g.drawString(font, Ui.modernBig("Pièces récupérées"), x, y, Ui.TEXT, false);
        if (!q.ingredients.isEmpty()) {
            g.drawString(font, Ui.modern("Nombre"), x + w - 137, y, 0xFF8A8E95, false);
            g.drawString(font, Ui.modern("Chance"), x + w - 74, y, 0xFF8A8E95, false);
        }
        y += 15;
        if (q.ingredients.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune : l'objet est détruit pour rien."), x, y, 0xFF8A8E95, false);
            y += 13;
        }
        for (Ing i : List.copyOf(q.ingredients)) {
            Ui.smoothRound(g, x, y, w, 20, 6, 0x10FFFFFF);
            g.renderItem(i.icone, x + 3, y + 2);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, nom(i.icone, i.item), w - 172)), x + 24, ty(y, 20), Ui.TEXT, false);
            compteur(g, String.valueOf(i.nombre), x + w - 144, y + 2, 56, mx, my, d -> i.nombre = Math.clamp(i.nombre + d, 1, Composants.MAX_NOMBRE));
            compteur(g, i.chance + " %", x + w - 85, y + 2, 64, mx, my, d -> i.chance = pas(i.chance, d));
            retirer(g, x + w - 17, y + 3, mx, my, () -> q.ingredients.remove(i));
            y += 23;
        }
        if (q.ingredients.size() < Demontage.MAX_BUTINS) {
            bouton(g, "+ Ajouter une pièce", 0xFF9FE3BF, x, y, mx, my, () -> {
                pickerTitre = "Pièce récupérée : " + q.nom();
                picker.show(id -> {
                    if (q.ingredients.stream().anyMatch(i -> i.item.equals(id))) toast("Déjà dans la liste");
                    else change(() -> q.ingredients.add(new Ing(id, 1)));
                });
            });
            y += 22;
        }
        y = miniJeu(g, q, x, y + 4, w, mx, my);
        int bx = x;
        Demontage.Fiche base = Demontage.base(q.item);
        if (base != null) bx += bouton(g, "Réglage de base", Ui.TEXT, bx, y, mx, my, () -> change(() -> {
            f = fiche(base);
            fiches.set(fiches.indexOf(q), f);
        })) + 6;
        supprimer(g, q, bx, y, mx, my);
        y += 26;
        g.drawString(font, Ui.modernBig("Pour tous les objets"), x, y, Ui.TEXT, false);
        y += 15;
        regle(g, "Chances perdues par erreur", regles.parErreur() + " %", x, y, half, mx, my, d -> regler(5 * d, 0, 0, 0, 0));
        y = regle(g, "Erreurs qui cassent l'objet", String.valueOf(regles.erreurs()), x + half + 8, y, half, mx, my, d -> regler(0, d, 0, 0, 0));
        regle(g, "Table niveau 1 : réussite", "− " + regles.malus() + " %", x, y, half, mx, my, d -> regler(0, 0, 5 * d, 0, 0));
        y = regle(g, "Table niveau 2 : réussite", "+ " + regles.bonus() + " %", x + half + 8, y, half, mx, my, d -> regler(0, 0, 0, 5 * d, 0));
        y = regle(g, "Niveau 2 : pièce en plus", regles.enPlus() + " %", x, y, half, mx, my, d -> regler(0, 0, 0, 0, 5 * d));
        return y;
    }

    /** Ajoute à chaque réglage commun ; les limites sont celles de {@link Demontage.Regles}. */
    private void regler(int parErreur, int erreurs, int malus, int bonus, int enPlus) {
        regles = new Demontage.Regles(regles.parErreur() + parErreur, regles.erreurs() + erreurs, regles.malus() + malus, regles.bonus() + bonus, regles.enPlus() + enPlus);
    }

    /** De 5 en 5 (25 avec Maj), entre 5 et 100 %. */
    private static int pas(int valeur, int d) {
        int n = Math.abs(d) > 1 ? 25 : 5;
        return Math.clamp((d > 0 ? valeur / 5 * 5 : (valeur + 4) / 5 * 5) + Integer.signum(d) * n, 5, 100);
    }
}

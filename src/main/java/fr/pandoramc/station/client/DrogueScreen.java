package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import fr.pandoramc.dependance.Dependance;
import fr.pandoramc.guide.Guides;
import fr.pandoramc.guide.client.GuideScreen;
import fr.pandoramc.labo.Effet;
import fr.pandoramc.labo.Labo;
import fr.pandoramc.labo.LaboReglages;
import fr.pandoramc.labo.LaboReglages.Cle;
import fr.pandoramc.labo.LaboReglages.Drogue;
import fr.pandoramc.labo.LaboReglages.Objet;
import fr.pandoramc.labo.LaboReglages.PourEffet;
import fr.pandoramc.labo.LaboReglages.PourQualite;
import fr.pandoramc.labo.LaboReglages.Regles;
import fr.pandoramc.labo.Qualite;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Drogue : réglages généraux, objets qui font halluciner, effets, qualités, puis une page par machine.
 * On modifie une copie ; « Actualiser » l'applique à tout le serveur.
 */
public class DrogueScreen extends Screen {
    private static final int LISTE = 88, HEAD = 34, TOAST_MS = 2600, GRIS = 0xFFB4B8BE, DOUX = 0xFF8A8E95, CHANGE = 0xFFB9A6FF;
    /** Item montré à côté de chaque page. */
    private static final String[] ICONES = {Labo.FRAIS, Labo.PASTILLE, Labo.FIOLE, Labo.POUDRE, "sechoir_a_claies", Labo.SACHET_PLEIN,
            "broyeur_a_manivelle", "cuve_a_melange", "presse_a_pastilles", "alambic_electrique"};
    private static final int[] COULEURS = {0x8E6BFF, 0x5A7BFF, 0x5FE8F0, 0x3DDC97, 0x57C24A, 0xC5E84A, 0xFFD84A, 0xFF8A2E, 0xFF4A4A, 0xFF6BD6, 0xE6A8FF, 0xF2F4F7, 0x9AA0A6, 0x8A5A3C};

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, ModernField> champs = new HashMap<>();
    private final ItemPicker choix = new ItemPicker();
    private final Regles base = new Regles();
    private Regles regles = LaboReglages.copie();
    private int page = 0, defile = 0, reste = 0;
    private Effet effet = Effet.LUEUR;
    private String drogue = "";
    private boolean dirty;
    /** Zone visible des réglages : ce qui en sort ne se clique pas. */
    private int haut = Integer.MIN_VALUE, bas = Integer.MAX_VALUE;
    private int mx, my;
    private long toastAt = -TOAST_MS;
    private String toast = "", titreChoix = "";
    private List<Component> infobulle = List.of();

    public DrogueScreen(Screen parent) {
        super(Component.literal("Drogue"));
        this.parent = parent;
        ecouter();
    }

    private void ecouter() {
        Runnable maj = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) regles = LaboReglages.copie();
        };
        LaboReglages.listener = maj;
        Dependance.listener = maj;   // les points de dépendance viennent de là
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        LaboReglages.listener = () -> {};
        Dependance.listener = () -> {};
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int sourisX, int sourisY, float partialTick) {
        super.render(g, sourisX, sourisY, partialTick);
        hits.clear();
        infobulle = List.of();
        // Fenêtre de choix ouverte : rien ne réagit derrière.
        mx = choix.open() ? -1 : sourisX;
        my = choix.open() ? -1 : sourisY;
        int w = Math.min(width - 16, 440), h = Math.min(height - 12, 236), x0 = (width - w) / 2, y0 = (height - h) / 2;
        Ui.smoothRound(g, x0, y0, w, h, 9, 0xE0141619);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, sur(x0 + 8, y0 + 8, 18, 18) ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hit(x0 + 8, y0 + 8, 18, 18, this::onClose);
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Drogue"), x0 + 33, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser"), remet = Ui.modernBold("Valeurs de base");
        int bw = font.width(act) + 20, bx = x0 + w - bw - 10, vw = font.width(remet) + 20, vx = bx - vw - 6;
        bouton(g, act, bx, y0 + 9, bw, sur(bx, y0 + 9, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, () -> {
            PacketDistributor.sendToServer(new LaboReglages.Tout(LaboReglages.toJson(regles, true)));
            dirty = false;
            dire("Réglages appliqués à tout le serveur");
        });
        bouton(g, remet, vx, y0 + 9, vw, sur(vx, y0 + 9, vw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, this::remettre);
        g.fill(x0, y0 + HEAD, x0 + w, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LISTE, y0 + HEAD, x0 + LISTE + 1, y0 + h, 0x18FFFFFF);
        int ligne = Math.min(21, (h - HEAD - 8) / LaboReglages.PAGES.length);
        for (int i = 0; i < LaboReglages.PAGES.length; i++) {
            int n = i, y = y0 + HEAD + 5 + i * ligne;
            boolean on = page == i, dessus = sur(x0 + 5, y, LISTE - 10, ligne - 1);
            if (on || dessus) Ui.smoothRound(g, x0 + 5, y, LISTE - 10, ligne - 1, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
            g.renderItem(new ItemStack(Labo.item(ICONES[i])), x0 + 8, y + (ligne - 17) / 2);
            g.drawString(font, Ui.modern(LaboReglages.PAGES[i]), x0 + 28, y + (ligne - 9) / 2, on ? Ui.TEXT : GRIS, false);
            hit(x0 + 5, y, LISTE - 10, ligne - 1, () -> {
                page = n;
                defile = 0;
            });
        }
        int x = x0 + LISTE + 12, large = w - LISTE - 24;
        haut = y0 + HEAD + 1;
        bas = y0 + h - 5;
        g.enableScissor(x0 + LISTE + 1, haut, x0 + w, bas);
        int y = haut + 8 - defile, fin = switch (page) {
            case 1 -> drogues(g, x, y, large);
            case 2 -> effets(g, x, y, large);
            case 3 -> qualites(g, x, y, large);
            default -> cles(g, x, y, large);
        };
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
        if (!infobulle.isEmpty()) g.renderComponentTooltip(font, infobulle, sourisX, sourisY);
        if (choix.open()) choix.render(g, font, width, height, sourisX, sourisY, titreChoix);
    }

    /** Les réglages simples de la page, sur deux colonnes : interrupteurs d'abord. */
    private int cles(GuiGraphics g, int x, int y, int w) {
        int col = (w - 12) / 2, i = 0;
        for (Cle c : Cle.values()) {
            if (c.page != page || !c.interrupteur()) continue;
            int v = regles.cles.get(c);
            interrupteur(g, c.nom, x + i % 2 * (col + 12), y + i / 2 * 20, col, v > 0, () -> regles.cles.put(c, 1 - v));
            i++;
        }
        y += (i + 1) / 2 * 20 + 5;
        if (page >= 4) y = objets(g, x, y, w);
        i = 0;
        for (Cle c : Cle.values()) {
            if (c.page != page || c.interrupteur()) continue;
            int v = regles.cles.get(c);
            // Consommation : gardée en dixièmes de litre, montrée en litres par heure.
            String t = c == Cle.DEGATS && v == 0 ? "aucun" : c.unite.contains("0,1") ? v / 10 + "," + v % 10 + " L/h" : v + c.unite + (c.unite.equals(" demi-cœur") && v > 1 ? "s" : "");
            nombre(g, c.nom, t, x + i % 2 * (col + 12), y + i / 2 * 31, col, v, c.base, c.min, c.max, c.pas, n -> regles.cles.put(c, n));
            i++;
        }
        y += (i + 1) / 2 * 31;
        if (page != 0) return y;
        Component lire = Ui.modernBold("Lire le guide du labo"), recevoir = Ui.modernBold("Recevoir le livre");
        int lw = font.width(lire) + 20, rw = font.width(recevoir) + 20;
        bouton(g, lire, x, y + 2, lw, sur(x, y + 2, lw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> minecraft.setScreen(new GuideScreen("drogue").depuis(this)));
        bouton(g, recevoir, x + lw + 6, y + 2, rw, sur(x + lw + 6, y + 2, rw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> {
            PacketDistributor.sendToServer(new Guides.Donner("drogue"));
            dire("Le livre est dans ton inventaire");
        });
        return y + 22;
    }

    /** Ce que la machine demande et ce qu'elle donne : un clic change l'objet, ou le retire quand il en reste d'autres. */
    private int objets(GuiGraphics g, int x, int y, int w) {
        int col = (w - 12) / 2, i = 0;
        for (Objet o : Objet.values()) {
            if (o.page != page) continue;
            List<String> l = regles.objets.get(o);
            int ox = x + i % 2 * (col + 12), oy = y + i / 2 * 38, n = 0;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, o.nom, col)), ox, oy, l.equals(o.base) ? GRIS : CHANGE, false);
            boolean retirer = l.size() > 1 || o.vide;
            for (String id : List.copyOf(l)) {
                int cx = ox + n++ * 24, cy = oy + 11;
                case_(g, cx, cy, false, () -> {
                    if (retirer) {
                        l.remove(id);
                        dirty = true;
                    } else choisir(o.nom, neuf -> remplacer(o, id, neuf));
                });
                ItemStack s = ItemPicker.stack(id);
                g.renderItem(s, cx + 3, cy + 3);
                if (sur(cx, cy, 22, 22)) infobulle = List.of(s.getHoverName(), Component.literal(retirer ? "Clique pour le retirer" : "Clique pour le changer").withStyle(net.minecraft.ChatFormatting.GRAY));
            }
            if (n < o.max && o.max > 1) plus(g, ox + n * 24, oy + 11, () -> choisir(o.nom, id -> {
                if (id.equals("minecraft:air") || l.contains(id)) return;
                l.add(id);
                dirty = true;
            }));
            i++;
        }
        y += (i + 1) / 2 * 38;
        if (page == 7) {
            Component t = Ui.modernBold("Choisir les ingrédients de chaque effet");
            int tw = font.width(t) + 20;
            bouton(g, t, x, y, tw, sur(x, y, tw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> {
                page = 2;
                defile = 0;
            });
            y += 22;
        }
        return y + 2;
    }

    /** Change un objet ; les machines suivantes l'acceptent, et un produit fini garde ses effets. */
    private void remplacer(Objet o, String avant, String neuf) {
        if (neuf.equals("minecraft:air") || neuf.equals(avant)) return;
        regles.objets.put(o, new ArrayList<>(List.of(neuf)));
        dirty = true;
        boolean suite = false;
        for (Objet s : o.suivants()) {
            List<String> l = regles.objets.get(s);
            int i = l.indexOf(avant);
            if (i < 0) continue;
            if (l.contains(neuf)) l.remove(i);
            else l.set(i, neuf);
            suite = true;
        }
        if (suite) dire("Les machines suivantes l'acceptent aussi");
        Drogue d = regles.drogues.get(avant);
        if (Objet.FINIS.contains(o) && d != null && !regles.drogues.containsKey(neuf) && regles.drogues.size() < LaboReglages.MAX_DROGUES) {
            Drogue n = new Drogue(neuf, d.minutes);
            n.force = d.force;
            n.points = d.points;
            n.message = d.message;
            n.effets.addAll(d.effets);
            regles.drogues.put(neuf, n);
            dire("Il est aussi ajouté à la page Drogues");
        }
    }

    private int drogues(GuiGraphics g, int x, int y, int w) {
        if (!regles.drogues.containsKey(drogue)) drogue = regles.drogues.isEmpty() ? "" : regles.drogues.keySet().iterator().next();
        g.drawString(font, Ui.modern("Objets qui font halluciner quand on les prend"), x, y, DOUX, false);
        y += 12;
        int cols = w / 24, i = 0;
        for (Drogue d : regles.drogues.values()) {
            int cx = x + i % cols * 24, cy = y + i / cols * 24;
            boolean on = d.item.equals(drogue);
            case_(g, cx, cy, on, () -> drogue = d.item);
            g.renderItem(ItemPicker.stack(d.item), cx + 3, cy + 3);
            if (!d.actif) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                Ui.smoothRound(g, cx, cy, 22, 22, 5, 0xA0141619);
                g.pose().popPose();
            }
            i++;
        }
        if (i < LaboReglages.MAX_DROGUES) {
            plus(g, x + i % cols * 24, y + i / cols * 24, () -> choisir("Choisis un objet à transformer en drogue", id -> {
                if (id.equals("minecraft:air")) return;
                regles.drogues.computeIfAbsent(id, k -> {
                    Drogue n = new Drogue(k, 3);
                    n.points = Dependance.get().pointsDrogue(k);
                    return n;
                });
                drogue = id;
                dirty = true;
            }));
            i++;
        }
        y += (i + cols - 1) / cols * 24 + 6;
        Drogue d = regles.drogues.get(drogue);
        if (d == null) return y;
        Component retirer = Ui.modernBold("Retirer");
        int rw = font.width(retirer) + 16;
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, ItemPicker.stack(d.item).getHoverName().getString(), w - rw - 106)), x, y + 4, Ui.TEXT, false);
        bouton(g, retirer, x + w - rw, y, rw, sur(x + w - rw, y, rw, 16) ? 0xFFB5484C : 0x60B5484C, () -> {
            regles.drogues.remove(d.item);
            dirty = true;
        });
        interrupteur(g, "Active", x + w - rw - 92, y, 84, d.actif, () -> d.actif = !d.actif);
        y += 23;
        int col = (w - 16) / 3;
        Drogue avant = base.drogues.getOrDefault(d.item, new Drogue(d.item, 3));
        nombre(g, "Durée", d.minutes + " min", x, y, col, d.minutes, avant.minutes, 1, 240, 1, n -> d.minutes = n);
        nombre(g, "Force", d.force + " %", x + col + 8, y, col, d.force, 100, 10, 200, 10, n -> d.force = n);
        nombre(g, "Dépendance", d.points == 0 ? "aucune" : "+" + d.points + " %", x + 2 * (col + 8), y, col, d.points, avant.points, 0, 100, 1, n -> d.points = n);
        y += 32;
        boolean labo = Objet.FINIS.stream().anyMatch(o -> regles.objets.get(o).contains(d.item));
        String sans = labo ? "Effets : ceux du mélange (clique pour en imposer)" : "Effets : " + regles.effets.get(Effet.LUEUR).nom + " (clique pour en choisir d'autres)";
        g.drawString(font, Ui.modern(d.effets.isEmpty() ? sans : "Effets choisis"), x, y, GRIS, false);
        y = pastilles(g, x, y + 11, w, e -> d.effets.contains(e.id()), e -> {
            if (!d.effets.remove(e.id())) d.effets.add(e.id());
            dirty = true;
        });
        g.drawString(font, Ui.modern("Message affiché"), x, y, GRIS, false);
        champ(g, "msg:" + d.item, x, y + 11, w, d.message, 60, "Tes yeux s'ouvrent autrement…", v -> d.message = v);
        y += 33;
        if (labo) {
            Component t = Ui.modernBold("Recevoir un exemplaire de chaque qualité");
            int tw = font.width(t) + 20;
            bouton(g, t, x, y, tw, sur(x, y, tw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, () -> {
                PacketDistributor.sendToServer(new Labo.Echantillons(d.item));
                dire("Quatre exemplaires ajoutés à ton inventaire");
            });
            y += 20;
        }
        return y;
    }

    private int effets(GuiGraphics g, int x, int y, int w) {
        y = pastilles(g, x, y, w, e -> e == effet, e -> effet = e);
        PourEffet p = regles.effets.get(effet), avant = base.effets.get(effet);
        g.drawString(font, Ui.modern("Nom"), x, y, GRIS, false);
        int col = (w - 12) / 2;
        champ(g, "effet:" + effet.id(), x, y + 11, col, p.nom, 20, avant.nom, v -> p.nom = v);
        interrupteur(g, "Effet actif", x + col + 12, y + 11, col, p.actif, () -> p.actif = !p.actif);
        y += 34;
        nombre(g, "Force", p.force + " %", x, y, col, p.force, 100, 0, 200, 10, n -> p.force = n);
        g.drawString(font, Ui.modern("Couleur"), x + col + 12, y, GRIS, false);
        palette(g, x + col + 12, y + 11, col, p.couleur, c -> p.couleur = c);
        y += 34;
        g.drawString(font, Ui.modern("Dans la cuve : s'arrêter sur cette couleur"), x, y, GRIS, false);
        y += 11;
        for (int i = 0; i < w; i++) g.fill(x + i, y, x + i + 1, y + 12, 0xFF000000 | Effet.tourbillon(i / (float) w));
        int px = x + w * p.place / 100;
        g.fill(px - 2, y - 2, px + 2, y + 14, 0xFF141619);
        g.fill(px - 1, y - 1, px + 1, y + 13, 0xFFFFFFFF);
        int gauche = x, large = w;
        hit(x, y, w, 12, () -> {
            p.place = Math.clamp(Math.round((clicX - gauche) * 100F / large), 10, 97);
            dirty = true;
        });
        y += 21;
        g.drawString(font, Ui.modern(effet == Effet.LUEUR ? "Ingrédients (sans ingrédient, c'est déjà cet effet)" : "Ingrédients qui le donnent (clique pour retirer)"), x, y, GRIS, false);
        y += 11;
        int i = 0;
        for (String id : List.copyOf(p.ingredients)) {
            int cx = x + i++ * 24;
            case_(g, cx, y, false, () -> {
                p.ingredients.remove(id);
                dirty = true;
            });
            g.renderItem(ItemPicker.stack(id), cx + 3, y + 3);
        }
        if (i < 8) plus(g, x + i * 24, y, () -> choisir("Choisis un ingrédient pour « " + p.nom + " »", id -> {
            // Un ingrédient ne donne qu'un seul effet.
            for (PourEffet autre : regles.effets.values()) autre.ingredients.remove(id);
            p.ingredients.add(id);
            dirty = true;
        }));
        return y + 26;
    }

    private int qualites(GuiGraphics g, int x, int y, int w) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Chaque étape est notée de 1 à 3 : la moyenne donne la qualité.", w)), x, y, DOUX, false);
        y += 14;
        int col = (w - 16) / 3;
        for (Qualite q : Qualite.values()) {
            PourQualite p = regles.qualites.get(q), avant = base.qualites.get(q);
            g.drawString(font, Ui.modern("Nom"), x, y, p.couleur | 0xFF000000, false);
            champ(g, "qualite:" + q.id(), x, y + 11, col, p.nom, 20, avant.nom, v -> p.nom = v);
            if (q.ordinal() > 0) {
                nombre(g, "Moyenne minimum", virgule(p.seuil), x + col + 8, y, col, p.seuil, avant.seuil, 100, 300, 5, n -> p.seuil = n);
            } else {
                g.drawString(font, Ui.modern("Tout le reste"), x + col + 8, y + 14, DOUX, false);
            }
            nombre(g, "Durée des effets", p.duree + " %", x + 2 * (col + 8), y, col, p.duree, avant.duree, 10, 500, 5, n -> p.duree = n);
            palette(g, x, y + 30, w, p.couleur, c -> p.couleur = c);
            y += 52;
        }
        return y;
    }

    private static String virgule(int centiemes) {
        return centiemes / 100 + "," + (centiemes % 100 < 10 ? "0" : "") + centiemes % 100;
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

    private void champ(GuiGraphics g, String cle, int x, int y, int w, String valeur, int max, String indice, Consumer<String> change) {
        ModernField f = champs.computeIfAbsent(cle, k -> new ModernField(max, indice, c -> c != '§'));
        f.onChange = v -> {
            change.accept(v);
            dirty = true;
        };
        f.onEnter = () -> f.focused = false;
        if (!f.focused) f.setValue(valeur);
        Ui.smoothRound(g, x, y, w, 16, 5, f.focused ? 0x30FFFFFF : sur(x, y, w, 16) ? 0x26FFFFFF : 0x16FFFFFF);
        f.render(g, font, x + 6, y + 4, w - 12, Ui.TEXT, false);
        hit(x, y, w, 16, () -> f.focused = true);
    }

    /** Les sept effets, chacun avec sa couleur ; renvoie où continuer en dessous. */
    private int pastilles(GuiGraphics g, int x, int y, int w, java.util.function.Predicate<Effet> choisi, Consumer<Effet> clic) {
        int cx = x;
        for (Effet e : Effet.values()) {
            PourEffet p = regles.effets.get(e);
            Component t = Ui.modern(p.nom);
            int cw = font.width(t) + 22;
            if (cx > x && cx + cw > x + w) {
                cx = x;
                y += 18;
            }
            boolean on = choisi.test(e);
            Ui.smoothRound(g, cx, y, cw, 15, 6, on ? 0x48FFFFFF : sur(cx, y, cw, 15) ? 0x26FFFFFF : 0x14FFFFFF);
            Ui.smoothRound(g, cx + 5, y + 4, 7, 7, 3, (p.actif ? 0xFF000000 : 0x50000000) | p.couleur);
            g.drawString(font, t, cx + 16, y + 3, !p.actif ? 0xFF6E727A : on ? Ui.TEXT : GRIS, false);
            hit(cx, y, cw, 15, () -> clic.accept(e));
            cx += cw + 4;
        }
        return y + 22;
    }

    private void palette(GuiGraphics g, int x, int y, int w, int couleur, IntConsumer change) {
        float pas = Math.min(16F, (float) w / COULEURS.length);
        int cote = Math.min(13, (int) pas - 1);
        for (int i = 0; i < COULEURS.length; i++) {
            int cx = x + Math.round(i * pas), c = COULEURS[i];
            if (c == couleur) Ui.smoothRound(g, cx - 1, y, cote + 2, cote + 2, 4, 0xFFFFFFFF);
            Ui.smoothRound(g, cx, y + 1, cote, cote, 3, 0xFF000000 | c);
            hit(cx, y, cote + 1, cote + 2, () -> {
                change.accept(c);
                dirty = true;
            });
        }
    }

    private void case_(GuiGraphics g, int x, int y, boolean on, Runnable clic) {
        Ui.smoothRound(g, x, y, 22, 22, 5, on ? 0x48FFFFFF : sur(x, y, 22, 22) ? 0x2CFFFFFF : 0x14FFFFFF);
        hit(x, y, 22, 22, clic);
    }

    private void plus(GuiGraphics g, int x, int y, Runnable clic) {
        case_(g, x, y, false, clic);
        g.fill(x + 7, y + 10, x + 15, y + 12, 0xFF9BE59B);
        g.fill(x + 10, y + 7, x + 12, y + 15, 0xFF9BE59B);
    }

    private void bouton(GuiGraphics g, Component t, int x, int y, int w, int fond, Runnable action) {
        Ui.smoothRound(g, x, y, w, 16, 6, fond);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + 3, 0xFFFFFFFF, false);
        hit(x, y, w, 16, action);
    }

    private void choisir(String titre, Consumer<String> suite) {
        titreChoix = titre;
        choix.show(suite);
    }

    /** Remet la page ouverte comme au départ (il reste à actualiser). */
    private void remettre() {
        Regles neuf = new Regles();
        for (Cle c : Cle.values()) if (c.page == page) regles.cles.put(c, c.base);
        for (Objet o : Objet.values()) if (o.page == page) regles.objets.put(o, new ArrayList<>(o.base));
        if (page == 1) {
            regles.drogues.clear();
            regles.drogues.putAll(neuf.drogues);
        } else if (page == 2) {
            regles.effets.putAll(neuf.effets);
        } else if (page == 3) {
            regles.qualites.putAll(neuf.qualites);
        }
        dirty = true;
    }

    private void dire(String t) {
        toast = t;
        toastAt = Util.getMillis();
    }

    // ---- souris et clavier ----

    private double clicX;

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (choix.open()) {
            choix.click(x, y);
            return true;
        }
        champs.values().forEach(f -> f.focused = false);
        clicX = x;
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
        if (choix.open()) choix.scroll(dy);
        else defile = Math.clamp(defile - Math.round(dy * 18), 0, reste);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (choix.open()) return choix.key(key);
        for (ModernField f : champs.values()) if (f.focused) return f.keyPressed(key);
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (choix.open()) return choix.type(c);
        for (ModernField f : champs.values()) if (f.focused) return f.charTyped(c);
        return super.charTyped(c, modifiers);
    }
}

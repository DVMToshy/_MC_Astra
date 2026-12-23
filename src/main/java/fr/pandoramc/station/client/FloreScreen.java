package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

import fr.pandoramc.flore.Cueillette;
import fr.pandoramc.flore.FloreBlock;
import fr.pandoramc.flore.FloreButin;
import fr.pandoramc.flore.FloreReglages;
import fr.pandoramc.mob.Butin;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Flore : pour chaque plante sa repousse, son mini-jeu de cueillette, son poison, son butin et ses dégâts au contact ; pour toutes, le couteau.
 * « Actualiser » applique les réglages à tout le serveur, aussi aux plantes qui poussent déjà.
 */
public class FloreScreen extends Screen {
    private static final int HEAD = 34;
    private static final int TOAST_MS = 2600;
    /** Difficultés toutes prêtes : zone, vitesse, résistance (%), craquements, temps (s). */
    private static final String[] NIVEAUX = {"Facile", "Normal", "Difficile"};
    private static final int[][] VALEURS = {{140, 75, 80, 5, 45}, {100, 100, 100, 3, 30}, {70, 130, 140, 2, 25}};

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    /** Un item du butin d'une plante, en cours de modification. */
    private static final class Gain {
        final String item;
        final ItemStack icone;
        int min, max, chance;

        Gain(Butin.Drop d) {
            item = d.item();
            icone = ItemPicker.stack(item);
            min = d.min();
            max = d.max();
            chance = d.chance();
        }

        Butin.Drop ecrire() {
            return new Butin.Drop(item, min, max, chance, true);
        }
    }

    /** Réglages d'une plante, en cours de modification. */
    private static final class Fiche {
        final FloreBlock block;
        final ItemStack icone;
        final String nom;
        boolean repousse, racines, jeu, poison, murs;
        int minutes, zone, vitesse, resistance, craquements, temps, rayon, force, poisonSec;
        final List<Gain> butin = new ArrayList<>();
        boolean blesse, coupures, immobile, accroupi, animaux;
        int degats, delai, ralentit;

        Fiche(FloreBlock block) {
            this.block = block;
            this.icone = new ItemStack(block);
            this.nom = icone.getHoverName().getString().replaceFirst("\\s*\\(.*\\)$", "");
        }

        void lire(FloreReglages.Plante s) {
            repousse = s.repousse();
            minutes = s.minutes();
            racines = s.racinesSiRate();
            jeu = s.miniJeu();
            zone = s.zone();
            vitesse = s.vitesse();
            resistance = s.resistance();
            craquements = s.craquements();
            temps = s.temps();
            poison = s.poison();
            rayon = s.rayon();
            force = s.force();
            poisonSec = s.poisonSec();
            murs = s.murs();
            butin(s.butin());
            FloreReglages.Contact c = s.contact();
            blesse = c.blesse();
            degats = c.degats();
            delai = c.delai();
            coupures = c.coupures();
            immobile = c.immobile();
            accroupi = c.accroupi();
            animaux = c.animaux();
            ralentit = c.ralentit();
        }

        FloreReglages.Plante ecrire() {
            return new FloreReglages.Plante(repousse, minutes, racines, jeu, zone, vitesse, resistance, craquements, temps, poison, rayon, force, poisonSec, murs,
                    butin.stream().map(Gain::ecrire).toList(),
                    new FloreReglages.Contact(blesse, degats, delai, coupures, immobile, accroupi, animaux, ralentit));
        }

        void butin(List<Butin.Drop> liste) {
            butin.clear();
            for (Butin.Drop d : liste) butin.add(new Gain(d));
        }

        /** Repousse et mini-jeu d'une autre plante ; le poison, le butin et les dégâts restent propres à chacune. */
        void copier(Fiche f) {
            repousse = f.repousse;
            minutes = f.minutes;
            racines = f.racines;
            jeu = f.jeu;
            zone = f.zone;
            vitesse = f.vitesse;
            resistance = f.resistance;
            craquements = f.craquements;
            temps = f.temps;
        }
    }

    private static final int LISTE = 112, LIGNE = 19;

    private final Map<String, Fiche> fiches = new LinkedHashMap<>();
    private final ItemStack couteau = new ItemStack(BuiltInRegistries.ITEM.get(Cueillette.COUTEAU));
    /** Plante affichée ; null = le couteau. */
    private Fiche f;
    private static final String[] ONGLETS = {"Réglages", "Butin", "Dégâts"};
    private static final int ONGLET_H = 24;
    private int onglet = 0;
    private final ItemPicker picker = new ItemPicker();
    private int listeScroll = 0;
    /** Haut de la partie visible en cours de dessin (sous les onglets pour une plante). */
    private int haut;
    private boolean coActif, coObligatoire, coAutres;
    private int coCoupes, coZone, coVitesse, coCraquements, coTemps, coUsure, coChance;
    private boolean dirty = false;
    private int scroll = 0, contentH = 0;
    private long toastAt = -TOAST_MS;
    private String toastText = "";

    public FloreScreen(Screen parent) {
        super(Component.literal("Flore"));
        this.parent = parent;
        FloreReglages.especes().forEach((id, block) -> fiches.put(id, new Fiche(block)));
        f = fiches.values().stream().findFirst().orElse(null);
        reload();
        FloreReglages.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reload();
        };
    }

    private void reload() {
        FloreReglages.Settings s = FloreReglages.get();
        fiches.values().forEach(x -> x.lire(s.plante(x.block.defaultBlockState())));
        FloreReglages.Couteau c = s.couteau();
        coActif = c.actif();
        coObligatoire = c.obligatoire();
        coAutres = c.autres();
        coCoupes = c.coupes();
        coZone = c.zone();
        coVitesse = c.vitesse();
        coCraquements = c.craquements();
        coTemps = c.temps();
        coUsure = c.usure();
        coChance = c.chance();
    }

    private void actualiser() {
        Map<String, FloreReglages.Plante> plantes = new LinkedHashMap<>();
        fiches.forEach((id, x) -> plantes.put(id, x.ecrire()));
        PacketDistributor.sendToServer(new FloreReglages.SavePayload(new FloreReglages.Settings(plantes,
                new FloreReglages.Couteau(coActif, coObligatoire, coAutres, coCoupes, coZone, coVitesse, coCraquements, coTemps, coUsure, coChance)).toJson().toString()));
        dirty = false;
        toast("Flore actualisée pour tout le serveur");
    }

    private void change(Runnable r) {
        r.run();
        dirty = true;
    }

    /** Un pas de plus : 1 min jusqu'à 10 min, 5 jusqu'à 1 h, 30 jusqu'à 1 jour, puis 6 h. */
    private static int minutes(int v, int d) {
        for (int i = 0; i < Math.abs(d); i++) {
            int at = d > 0 ? v : v - 1;
            int pas = at < 10 ? 1 : at < 60 ? 5 : at < 1440 ? 30 : 360;
            v = d > 0 ? (v / pas + 1) * pas : (v - 1) / pas * pas;
        }
        return Math.clamp(v, 1, FloreReglages.MINUTES_MAX);
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 446);
    }

    private int H() {
        return Math.min(height - 16, 262);
    }

    private int x0() {
        return (width - W()) / 2;
    }

    private int y0() {
        return (height - H()) / 2;
    }

    private int top() {
        return y0() + HEAD + 2;
    }

    /** Haut des réglages : sous les onglets quand une plante est affichée. */
    private int topFiche() {
        return f == null ? top() : top() + ONGLET_H;
    }

    private int bottom() {
        return y0() + H() - 4;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        FloreReglages.listener = () -> {};
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int realX, int realY, float partialTick) {
        super.render(g, realX, realY, partialTick);
        hits.clear();
        haut = top();
        int mx = picker.open() ? -1 : realX, my = picker.open() ? -1 : realY;
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, mx, my);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        renderListe(g, mx, my);
        g.fill(x0 + LISTE, y0 + HEAD, x0 + LISTE + 1, y0 + H, 0x18FFFFFF);
        if (f != null) renderOnglets(g, x0 + LISTE + 10, top() + 5, W - LISTE - 20, mx, my);
        haut = topFiche();
        // deux colonnes quand la place le permet
        int x = x0 + LISTE + 10, w = W - LISTE - 20, y = haut + 6 - scroll;
        boolean deux = w >= 250;
        int half = deux ? (w - 12) / 2 : w, rx = deux ? x + half + 12 : x;
        boolean inView = my >= haut && my < bottom();
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0 + LISTE + 1, haut, x0 + W, bottom());
        int end;
        if (f == null) {
            g.drawString(font, Ui.modernBig("Couteau de cueillette"), x, y, Ui.TEXT, false);
            int a = renderCouteau(g, x, y + 15, half, hx, hy);
            end = coActif ? Math.max(a, renderCouteauJeu(g, rx, deux ? y + 15 : a + 8, half, hx, hy)) : a;
        } else if (onglet == 1) {
            end = renderButin(g, x, y, w, hx, hy);
        } else if (onglet == 2) {
            int a = renderBlesse(g, x, y, half, hx, hy);
            end = Math.max(a, renderPassage(g, rx, deux ? y : a + 10, half, hx, hy));
        } else {
            int a = renderPoison(g, x, renderPousse(g, x, y, half, hx, hy) + 10, half, hx, hy);
            end = Math.max(a, renderJeu(g, rx, deux ? y : a + 10, half, hx, hy));
            boolean h = SystemsScreen.in(hx, hy, rx, end + 4, half, 16);
            pill(g, Ui.modernBold(SystemsScreen.fit(font, "Copier sur toutes", half - 8)), rx, end + 4, half, 16, h ? 0x40FFFFFF : 0x24FFFFFF, 0xFFE6E8EB);
            vis(rx, end + 4, half, 16, () -> {
                change(() -> fiches.values().forEach(o -> o.copier(f)));
                toast("Repousse et mini-jeu copiés sur toutes les plantes");
            });
            end = aide(g, rx, end + 25, half, "Repousse et mini-jeu", "seulement, rien d'autre.");
        }
        g.disableScissor();
        contentH = end + scroll - haut;
        int view = bottom() - haut;
        scroll = Math.max(0, Math.min(scroll, contentH - view));
        if (contentH > view) {
            int h = Math.max(12, view * view / contentH), by = haut + (view - h) * scroll / (contentH - view);
            g.fill(x0 + W - 5, by, x0 + W - 3, by + h, 0x50FFFFFF);
        }
        renderToast(g);
        if (picker.open()) picker.render(g, font, width, height, realX, realY, "Butin : " + f.nom);
    }

    private void renderOnglets(GuiGraphics g, int x, int y, int w, int mx, int my) {
        int q = (w - (ONGLETS.length - 1) * 4) / ONGLETS.length;
        for (int i = 0; i < ONGLETS.length; i++) {
            int n = i, bx = x + i * (q + 4);
            boolean on = onglet == i, h = SystemsScreen.in(mx, my, bx, y, q, 16);
            pill(g, Ui.modernBold(ONGLETS[i]), bx, y, q, 16, on ? 0xFFE6E6E6 : h ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : 0xFFB4B8BE);
            vis(bx, y, q, 16, () -> {
                onglet = n;
                scroll = 0;
            });
        }
    }

    /** Onglet Butin : ce qu'on récupère en cueillant la plante, chaque item avec sa quantité et sa chance. */
    private int renderButin(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Obtenu quand la cueillette est réussie.", w)), x, y, 0xFF8A8E95, false);
        y += 14;
        if (f.butin.isEmpty()) y = aide(g, x, y, w, "Aucun item : la cueillette ne donne rien.") + 3;
        for (Gain e : List.copyOf(f.butin)) {
            Ui.smoothRound(g, x, y, w, 49, 6, 0x10FFFFFF);
            g.renderItem(e.icone, x + 4, y + 2);
            String nom = e.icone.isEmpty() ? e.item + " (introuvable)" : e.icone.getHoverName().getString();
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, nom, w - 48)), x + 24, ty(y + 2, 16), Ui.TEXT, false);
            int bx = x + w - 18;
            Ui.smoothRound(g, bx, y + 3, 14, 14, 4, SystemsScreen.in(mx, my, bx, y + 3, 14, 14) ? 0xFFB83A3F : 0x22FFFFFF);
            g.drawString(font, Ui.modern("×"), bx + 4, ty(y + 3, 14), 0xFFFFFFFF, false);
            vis(bx, y + 3, 14, 14, () -> change(() -> f.butin.remove(e)));
            int q = (w - 16) / 3;
            regle(g, "Minimum", String.valueOf(e.min), x + 4, y + 20, q, mx, my, d -> {
                e.min = Math.clamp(e.min + d, 1, Butin.COUNT_MAX);
                e.max = Math.max(e.max, e.min);
            });
            regle(g, "Maximum", String.valueOf(e.max), x + 8 + q, y + 20, q, mx, my, d -> {
                e.max = Math.clamp(e.max + d, 1, Butin.COUNT_MAX);
                e.min = Math.min(e.min, e.max);
            });
            regle(g, "Chance", e.chance + " %", x + 12 + 2 * q, y + 20, q, mx, my,
                    d -> e.chance = Math.clamp((e.chance == 1 && d > 0 ? 0 : e.chance) + (Math.abs(d) >= 10 ? d : d * 5), 1, 100));
            y += 52;
        }
        int bx = x;
        if (f.butin.size() < Butin.MAX_DROPS) {
            bx += bouton(g, "+ Ajouter un item", 0xFF9FE3BF, bx, y, mx, my, () -> picker.show(id -> change(() -> {
                Gain e = new Gain(new Butin.Drop(id, 1, 1, 100, true));
                f.butin.add(e);
                toast(e.icone.getHoverName().getString() + " ajouté au butin");
            }))) + 6;
        }
        bouton(g, "Butin de base", Ui.TEXT, bx, y, mx, my, () -> change(() -> {
            f.butin(FloreButin.base(f.block.plante()));
            toast("Butin de base remis : clique sur Actualiser");
        }));
        return aide(g, x, y + 21, w, "La plante entière dans la liste : on peut la replanter.");
    }

    /** Onglet Dégâts : ce que subit celui qui passe dans la plante. */
    private int renderBlesse(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modernBig("Passer dedans"), x, y, Ui.TEXT, false);
        y += 15;
        y = ouiNon(g, mx, my, x, y, w, "Blesse", f.blesse, () -> f.blesse = !f.blesse) + 3;
        if (!f.blesse) return aide(g, x, y, w, "On passe dedans", "sans se faire mal.");
        y = regle(g, "Dégâts à chaque fois", coeurs(f.degats), x, y, w, mx, my, d -> f.degats = Math.clamp(f.degats + d, 1, 20));
        y = regle(g, "Temps entre deux dégâts", (f.delai / 10 + "," + f.delai % 10).replace(",0", "") + " s", x, y, w, mx, my, d -> f.delai = Math.clamp(f.delai + d * 5, 5, 100)) + 2;
        return ouiNon(g, mx, my, x, y, w, "Laisse des coupures", f.coupures, () -> f.coupures = !f.coupures);
    }

    private int renderPassage(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modernBig("Passage"), x, y, Ui.TEXT, false);
        y += 15;
        y = regle(g, "Ralentit de", f.ralentit == 0 ? "Pas du tout" : f.ralentit + " %", x, y, w, mx, my, d -> f.ralentit = Math.clamp(f.ralentit + d * 10, 0, 90)) + 2;
        if (f.blesse) {
            y = ouiNon(g, mx, my, x, y, w, "Même sans bouger", f.immobile, () -> f.immobile = !f.immobile);
            y = ouiNon(g, mx, my, x, y, w, "Accroupi protège", f.accroupi, () -> f.accroupi = !f.accroupi);
        }
        y = ouiNon(g, mx, my, x, y, w, "Animaux et monstres aussi", f.animaux, () -> f.animaux = !f.animaux) + 4;
        return aide(g, x, y, w, "Une plante cueillie", "ne fait plus rien.");
    }

    /** 1 → « 1/2 cœur », 3 → « 1 cœur 1/2 ». */
    private static String coeurs(int demis) {
        int n = demis / 2;
        if (n == 0) return "1/2 cœur";
        return n + (n > 1 ? " cœurs" : " cœur") + (demis % 2 == 1 ? " 1/2" : "");
    }

    private int bouton(GuiGraphics g, String texte, int couleur, int x, int y, int mx, int my, Runnable action) {
        Component c = Ui.modernBold(texte);
        int w = font.width(c) + 20;
        pill(g, c, x, y, w, 16, SystemsScreen.in(mx, my, x, y, w, 16) ? 0x30FFFFFF : 0x1CFFFFFF, couleur);
        vis(x, y, w, 16, action);
        return w;
    }

    /** À gauche : le couteau, puis chaque plante. */
    private void renderListe(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, w = LISTE - 12, h = bottom() - top();
        listeScroll = Math.clamp(listeScroll, 0, Math.max(0, (fiches.size() + 1) * LIGNE + 8 - h));
        int y = top() + 4 - listeScroll;
        g.enableScissor(x0(), top(), x0() + LISTE, bottom());
        y = ligne(g, x, y, w, mx, my, couteau, "Couteau", null) + 4;
        for (Fiche x2 : fiches.values()) y = ligne(g, x, y, w, mx, my, x2.icone, x2.nom, x2);
        g.disableScissor();
    }

    private int ligne(GuiGraphics g, int x, int y, int w, int mx, int my, ItemStack icone, String nom, Fiche fiche) {
        boolean on = f == fiche, h = my >= top() && my < bottom() && SystemsScreen.in(mx, my, x, y, w, LIGNE - 1);
        if (on || h) Ui.smoothRound(g, x, y, w, LIGNE - 1, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
        g.renderItem(icone, x + 2, y + 1);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, nom, w - 24)), x + 21, ty(y, LIGNE - 1), on ? Ui.TEXT : 0xFFB4B8BE, false);
        vis(x, y, w, LIGNE - 1, () -> {
            f = fiche;
            scroll = 0;
        });
        return y + LIGNE;
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Flore"), x0 + 33, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 20, bx = x0 + W() - bw - 10, by = y0 + 9;
        pill(g, act, bx, by, bw, 16, SystemsScreen.in(mx, my, bx, by, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        hits.add(new Hit(bx, by, bw, 16, this::actualiser));
    }

    /** Colonne de gauche : ce qui se passe après la cueillette. */
    private int renderPousse(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modernBig("Repousse"), x, y, Ui.TEXT, false);
        y += 15;
        y = ouiNon(g, mx, my, x, y, w, "Repousse des racines", f.repousse, () -> f.repousse = !f.repousse) + 3;
        if (!f.repousse) return aide(g, x, y, w, "Une fois cueillie, elle disparaît", "pour de bon.");
        y = regle(g, "Temps de pousse", FloreReglages.duree(f.minutes), x, y, w, mx, my, d -> f.minutes = minutes(f.minutes, d)) + 2;
        y = ouiNon(g, mx, my, x, y, w, "Aussi si la tige casse", f.racines, () -> f.racines = !f.racines) + 4;
        return aide(g, x, y, w, "Casser les racines enlève", "la plante pour de bon.");
    }

    /** Sous la repousse : le poison de cette plante. */
    private int renderPoison(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modernBig("Poison"), x, y, Ui.TEXT, false);
        y += 15;
        y = ouiNon(g, mx, my, x, y, w, "Empoisonne autour d'elle", f.poison, () -> f.poison = !f.poison) + 3;
        if (!f.poison) return y;
        y = regle(g, "Rayon du poison", f.rayon + (f.rayon > 1 ? " blocs" : " bloc"), x, y, w, mx, my, d -> f.rayon = Math.clamp(f.rayon + d, 1, 16));
        y = regle(g, "Force du poison", new String[]{"Faible", "Moyenne", "Forte"}[f.force - 1], x, y, w, mx, my, d -> f.force = Math.clamp(f.force + d, 1, 3));
        y = regle(g, "Durée une fois sorti", f.poisonSec + " s", x, y, w, mx, my, d -> f.poisonSec = Math.clamp(f.poisonSec + d, 2, 60)) + 2;
        y = ouiNon(g, mx, my, x, y, w, "Traverse les murs", f.murs, () -> f.murs = !f.murs) + 4;
        return aide(g, x, y, w, "Le poison s'arrête à un", "demi-cœur : il ne tue pas.");
    }

    /** Colonne de droite : le mini-jeu. */
    private int renderJeu(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modernBig("Mini-jeu"), x, y, Ui.TEXT, false);
        y += 15;
        y = ouiNon(g, mx, my, x, y, w, "Mini-jeu pour cueillir", f.jeu, () -> f.jeu = !f.jeu) + 3;
        if (!f.jeu) return aide(g, x, y, w, "Un clic droit suffit", "pour cueillir.");
        int tiers = (w - 6) / 3;
        int[] now = {f.zone, f.vitesse, f.resistance, f.craquements, f.temps};
        for (int i = 0; i < 3; i++) {
            int bx = x + i * (tiers + 3);
            int[] v = VALEURS[i];
            boolean on = java.util.Arrays.equals(now, v), h = SystemsScreen.in(mx, my, bx, y, tiers, 16);
            pill(g, Ui.modernBold(NIVEAUX[i]), bx, y, tiers, 16, on ? 0xFF5E8F2E : h ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFFFFFFFF : 0xFFB4B8BE);
            vis(bx, y, tiers, 16, () -> change(() -> {
                f.zone = v[0];
                f.vitesse = v[1];
                f.resistance = v[2];
                f.craquements = v[3];
                f.temps = v[4];
            }));
        }
        y += 21;
        y = regle(g, "Taille de la zone verte", f.zone + " %", x, y, w, mx, my, d -> f.zone = Math.clamp(f.zone + d * 10, 40, 200));
        y = regle(g, "Vitesse", f.vitesse + " %", x, y, w, mx, my, d -> f.vitesse = Math.clamp(f.vitesse + d * 10, 40, 200));
        y = regle(g, "Durée à tirer", f.resistance + " %", x, y, w, mx, my, d -> f.resistance = Math.clamp(f.resistance + d * 10, 30, 400));
        y = regle(g, "La tige casse au craquement n°", String.valueOf(f.craquements), x, y, w, mx, my, d -> f.craquements = Math.clamp(f.craquements + d, 1, 9));
        return regle(g, "Temps maximum", f.temps + " s", x, y, w, mx, my, d -> f.temps = Math.clamp(f.temps + d * 5, 10, 120));
    }

    /** Le couteau de cueillette tenu en main : le même pour toutes les plantes. */
    private int renderCouteau(GuiGraphics g, int x, int y, int w, int mx, int my) {
        y = ouiNon(g, mx, my, x, y, w, "Aide à cueillir", coActif, () -> coActif = !coActif);
        if (!coActif) return aide(g, x, y + 3, w, "Avec ou sans couteau,", "la cueillette est la même.");
        y = ouiNon(g, mx, my, x, y, w, "Obligatoire", coObligatoire, () -> coObligatoire = !coObligatoire);
        y = ouiNon(g, mx, my, x, y, w, "Cuisine et chasse aussi", coAutres, () -> coAutres = !coAutres) + 3;
        y = regle(g, "Usure par plante", coUsure == 0 ? "Aucune" : coUsure + (coUsure > 1 ? " points" : " point"), x, y, w, mx, my, d -> coUsure = Math.clamp(coUsure + d, 0, 50));
        y = regle(g, "Chance de butin double", coChance + " %", x, y, w, mx, my, d -> coChance = Math.clamp(coChance + d * 5, 0, 100));
        return aide(g, x, y, w, "Ces réglages valent pour", "toutes les plantes.");
    }

    /** Ce que le couteau change au mini-jeu de la plante coupée. */
    private int renderCouteauJeu(GuiGraphics g, int x, int y, int w, int mx, int my) {
        y = regle(g, "Lignes à couper sur la tige", String.valueOf(coCoupes), x, y, w, mx, my, d -> coCoupes = Math.clamp(coCoupes + d, 1, 8));
        y = regle(g, "Zone verte au couteau", coZone + " %", x, y, w, mx, my, d -> coZone = Math.clamp(coZone + d * 10, 100, 250));
        y = regle(g, "Vitesse de la lame", coVitesse + " %", x, y, w, mx, my, d -> coVitesse = Math.clamp(coVitesse + d * 5, 40, 100));
        y = regle(g, "Coupes ratées en plus", "+ " + coCraquements, x, y, w, mx, my, d -> coCraquements = Math.clamp(coCraquements + d, 0, 9));
        y = regle(g, "Temps en plus", "+ " + coTemps + " s", x, y, w, mx, my, d -> coTemps = Math.clamp(coTemps + d * 5, 0, 60));
        return aide(g, x, y, w, "Par rapport au mini-jeu", "de chaque plante.");
    }

    private int aide(GuiGraphics g, int x, int y, int w, String... lignes) {
        for (String l : lignes) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, w)), x, y, 0xFF8A8E95, false);
            y += 11;
        }
        return y;
    }

    // ---- petits éléments ----

    /** Ligne « nom … Oui / Non » ; renvoie le y suivant. */
    private int ouiNon(GuiGraphics g, int mx, int my, int x, int y, int w, String label, boolean oui, Runnable bascule) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 16);
        Ui.smoothRound(g, x, y, w, 16, 5, h ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w - 42)), x + 6, ty(y, 16), Ui.TEXT, false);
        pill(g, Ui.modernBold(oui ? "Oui" : "Non"), x + w - 33, y + 2, 30, 12, oui ? 0xFF30A55E : 0x30FFFFFF, 0xFFFFFFFF);
        vis(x, y, w, 16, () -> change(bascule));
        return y + 18;
    }

    /** Étiquette et « − valeur + » (Maj : par 10) ; renvoie le y suivant. */
    private int regle(GuiGraphics g, String label, String valeur, int x, int y, int w, int mx, int my, IntConsumer pas) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w)), x, y, 0xFFB4B8BE, false);
        y += 10;
        Ui.smoothRound(g, x, y, w, 16, 5, 0x16FFFFFF);
        Ui.smoothRound(g, x + 2, y + 2, 12, 12, 6, SystemsScreen.in(mx, my, x, y, 16, 16) ? 0x40FFFFFF : 0x20FFFFFF);
        Ui.smoothRound(g, x + w - 14, y + 2, 12, 12, 6, SystemsScreen.in(mx, my, x + w - 16, y, 16, 16) ? 0x40FFFFFF : 0x20FFFFFF);
        g.fill(x + 5, y + 7, x + 11, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 11, y + 7, x + w - 5, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 9, y + 5, x + w - 7, y + 11, 0xFFE6E8EB);
        Component v = Ui.modern(SystemsScreen.fit(font, valeur, w - 34));
        g.drawString(font, v, x + (w - font.width(v)) / 2, ty(y, 16), Ui.TEXT, false);
        vis(x, y, 16, 16, () -> change(() -> pas.accept(hasShiftDown() ? -10 : -1)));
        vis(x + w - 16, y, 16, 16, () -> change(() -> pas.accept(hasShiftDown() ? 10 : 1)));
        return y + 21;
    }

    /** Zone cliquable, coupée à la partie visible du menu. */
    private void vis(int x, int y, int w, int h, Runnable action) {
        int a = Math.max(y, haut), b = Math.min(y + h, bottom());
        if (b > a) hits.add(new Hit(x, a, w, b - a, action));
    }

    private static int ty(int y, int h) {
        return y + (h - 8) / 2 - 1;
    }

    private void pill(GuiGraphics g, Component text, int x, int y, int w, int h, int bg, int color) {
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), bg);
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty(y, h), color, false);
    }

    private void toast(String text) {
        toastText = text;
        toastAt = Util.getMillis();
    }

    private void renderToast(GuiGraphics g) {
        long age = Util.getMillis() - toastAt;
        if (age >= TOAST_MS) return;
        float a = age < 150 ? age / 150F : age > TOAST_MS - 300 ? (TOAST_MS - age) / 300F : 1F;
        if (a < 0.05F) return;
        Component c = Ui.modernBold(toastText);
        int w = font.width(c) + 20, x = (width - w) / 2, y = y0() + H() + 4;
        if (y + 16 > height) y = y0() + H() - 22;
        Ui.smoothRound(g, x, y, w, 16, 6, Ui.alpha(0x14301E, 0.95F * a));
        g.drawString(font, c, x + 10, y + 4, Ui.alpha(0x9FE3BF, Math.max(0.1F, a)), false);
    }

    // ---- souris ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        if (picker.open()) {
            if (picker.click(mx, my)) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            return true;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                h.action().run();
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (picker.open()) {
            picker.scroll(scrollY);
            return true;
        }
        if (mx < x0() + LISTE) {
            listeScroll -= (int) Math.round(scrollY * 18);
            return true;
        }
        scroll = Math.max(0, Math.min(Math.max(0, contentH - (bottom() - topFiche())), scroll - (int) Math.round(scrollY * 18)));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        return picker.open() ? picker.key(key) : super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return picker.open() ? picker.type(c) : super.charTyped(c, modifiers);
    }
}

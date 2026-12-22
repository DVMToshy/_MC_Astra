package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import fr.pandoramc.flore.FloreReglages;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Flore : temps de repousse des champignons et des plantes, difficulté du mini-jeu de cueillette, couteau et poison de la vesse.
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
    private boolean repousse, racines, jeu, poison, murs;
    private int champignons, plantes, zone, vitesse, resistance, craquements, temps, rayon, force, poisonSec;
    private boolean coActif, coObligatoire, coAutres;
    private int coDuree, coZone, coVitesse, coCraquements, coTemps, coUsure, coChance;
    private boolean dirty = false;
    private int scroll = 0, contentH = 0;
    private long toastAt = -TOAST_MS;
    private String toastText = "";

    public FloreScreen(Screen parent) {
        super(Component.literal("Flore"));
        this.parent = parent;
        reload();
        FloreReglages.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reload();
        };
    }

    private void reload() {
        FloreReglages.Settings s = FloreReglages.get();
        repousse = s.repousse();
        champignons = s.champignonsMin();
        plantes = s.plantesMin();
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
        FloreReglages.Couteau c = s.couteau();
        coActif = c.actif();
        coObligatoire = c.obligatoire();
        coAutres = c.autres();
        coDuree = c.duree();
        coZone = c.zone();
        coVitesse = c.vitesse();
        coCraquements = c.craquements();
        coTemps = c.temps();
        coUsure = c.usure();
        coChance = c.chance();
    }

    private void actualiser() {
        PacketDistributor.sendToServer(new FloreReglages.SavePayload(new FloreReglages.Settings(repousse, champignons, plantes, racines,
                jeu, zone, vitesse, resistance, craquements, temps, poison, rayon, force, poisonSec, murs,
                new FloreReglages.Couteau(coActif, coObligatoire, coAutres, coDuree, coZone, coVitesse, coCraquements, coTemps, coUsure, coChance)).toJson().toString()));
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
        return Math.min(width - 16, 340);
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
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, mx, my);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        int half = (W - 34) / 2, lx = x0 + 11, rx = lx + half + 12, y = top() + 6 - scroll;
        g.fill(lx + half + 5, y0 + HEAD + 8, lx + half + 6, bottom() - 4, 0x14FFFFFF);
        boolean inView = my >= top() && my < bottom();
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0, top(), x0 + W, bottom());
        int end = Math.max(renderPoison(g, lx, renderPousse(g, lx, y, half, hx, hy) + 10, half, hx, hy), renderCouteau(g, rx, renderJeu(g, rx, y, half, hx, hy) + 10, half, hx, hy));
        g.disableScissor();
        contentH = end + scroll - top();
        int view = bottom() - top();
        scroll = Math.max(0, Math.min(scroll, contentH - view));
        if (contentH > view) {
            int h = Math.max(12, view * view / contentH), by = top() + (view - h) * scroll / (contentH - view);
            g.fill(x0 + W - 5, by, x0 + W - 3, by + h, 0x50FFFFFF);
        }
        renderToast(g);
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
        y = ouiNon(g, mx, my, x, y, w, "Repousse des racines", repousse, () -> repousse = !repousse) + 3;
        if (!repousse) return aide(g, x, y, w, "Une plante cueillie disparaît", "pour de bon.");
        y = regle(g, "Pousse des champignons", FloreReglages.duree(champignons), x, y, w, mx, my, d -> champignons = minutes(champignons, d));
        y = regle(g, "Pousse des plantes", FloreReglages.duree(plantes), x, y, w, mx, my, d -> plantes = minutes(plantes, d)) + 2;
        y = ouiNon(g, mx, my, x, y, w, "Aussi si la tige casse", racines, () -> racines = !racines) + 4;
        return aide(g, x, y, w, "Casser les racines enlève", "la plante pour de bon.");
    }

    /** Sous la repousse : le poison de la vesse toxique. */
    private int renderPoison(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modernBig("Vesse toxique"), x, y, Ui.TEXT, false);
        y += 15;
        y = ouiNon(g, mx, my, x, y, w, "Empoisonne autour d'elle", poison, () -> poison = !poison) + 3;
        if (!poison) return y;
        y = regle(g, "Rayon du poison", rayon + (rayon > 1 ? " blocs" : " bloc"), x, y, w, mx, my, d -> rayon = Math.clamp(rayon + d, 1, 16));
        y = regle(g, "Force du poison", new String[]{"Faible", "Moyenne", "Forte"}[force - 1], x, y, w, mx, my, d -> force = Math.clamp(force + d, 1, 3));
        y = regle(g, "Durée une fois sorti", poisonSec + " s", x, y, w, mx, my, d -> poisonSec = Math.clamp(poisonSec + d, 2, 60)) + 2;
        y = ouiNon(g, mx, my, x, y, w, "Traverse les murs", murs, () -> murs = !murs) + 4;
        return aide(g, x, y, w, "Le poison s'arrête à un", "demi-cœur : il ne tue pas.");
    }

    /** Colonne de droite : le mini-jeu. */
    private int renderJeu(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modernBig("Mini-jeu"), x, y, Ui.TEXT, false);
        y += 15;
        y = ouiNon(g, mx, my, x, y, w, "Mini-jeu pour cueillir", jeu, () -> jeu = !jeu) + 3;
        if (!jeu) return aide(g, x, y, w, "Un clic droit suffit", "pour cueillir.");
        int tiers = (w - 6) / 3;
        int[] now = {zone, vitesse, resistance, craquements, temps};
        for (int i = 0; i < 3; i++) {
            int bx = x + i * (tiers + 3);
            int[] v = VALEURS[i];
            boolean on = java.util.Arrays.equals(now, v), h = SystemsScreen.in(mx, my, bx, y, tiers, 16);
            pill(g, Ui.modernBold(NIVEAUX[i]), bx, y, tiers, 16, on ? 0xFF5E8F2E : h ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFFFFFFFF : 0xFFB4B8BE);
            vis(bx, y, tiers, 16, () -> change(() -> {
                zone = v[0];
                vitesse = v[1];
                resistance = v[2];
                craquements = v[3];
                temps = v[4];
            }));
        }
        y += 21;
        y = regle(g, "Taille de la zone verte", zone + " %", x, y, w, mx, my, d -> zone = Math.clamp(zone + d * 10, 40, 200));
        y = regle(g, "Vitesse", vitesse + " %", x, y, w, mx, my, d -> vitesse = Math.clamp(vitesse + d * 10, 40, 200));
        y = regle(g, "Durée à tirer", resistance + " %", x, y, w, mx, my, d -> resistance = Math.clamp(resistance + d * 10, 30, 400));
        y = regle(g, "La tige casse au craquement n°", String.valueOf(craquements), x, y, w, mx, my, d -> craquements = Math.clamp(craquements + d, 1, 9));
        return regle(g, "Temps maximum", temps + " s", x, y, w, mx, my, d -> temps = Math.clamp(temps + d * 5, 10, 120));
    }

    /** Sous le mini-jeu : ce que change le couteau de cueillette tenu en main. */
    private int renderCouteau(GuiGraphics g, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modernBig("Couteau de cueillette"), x, y, Ui.TEXT, false);
        y += 15;
        y = ouiNon(g, mx, my, x, y, w, "Le couteau aide à cueillir", coActif, () -> coActif = !coActif);
        if (!coActif) return aide(g, x, y + 3, w, "Avec ou sans couteau,", "la cueillette est la même.");
        y = ouiNon(g, mx, my, x, y, w, "Obligatoire pour cueillir", coObligatoire, () -> coObligatoire = !coObligatoire);
        y = ouiNon(g, mx, my, x, y, w, "Cuisine et chasse aussi", coAutres, () -> coAutres = !coAutres) + 3;
        if (jeu) {
            y = regle(g, "Durée à couper", coDuree + " %", x, y, w, mx, my, d -> coDuree = Math.clamp(coDuree + d * 5, 10, 100));
            y = regle(g, "Zone verte au couteau", coZone + " %", x, y, w, mx, my, d -> coZone = Math.clamp(coZone + d * 10, 100, 250));
            y = regle(g, "Vitesse au couteau", coVitesse + " %", x, y, w, mx, my, d -> coVitesse = Math.clamp(coVitesse + d * 5, 40, 100));
            y = regle(g, "Craquements en plus", "+ " + coCraquements, x, y, w, mx, my, d -> coCraquements = Math.clamp(coCraquements + d, 0, 9));
            y = regle(g, "Temps en plus", "+ " + coTemps + " s", x, y, w, mx, my, d -> coTemps = Math.clamp(coTemps + d * 5, 0, 60));
        }
        y = regle(g, "Usure par plante", coUsure == 0 ? "Aucune" : coUsure + (coUsure > 1 ? " points" : " point"), x, y, w, mx, my, d -> coUsure = Math.clamp(coUsure + d, 0, 50));
        y = regle(g, "Chance d'en cueillir deux", coChance + " %", x, y, w, mx, my, d -> coChance = Math.clamp(coChance + d * 5, 0, 100));
        return jeu ? aide(g, x, y, w, "Les % se comptent par rapport", "à la cueillette à mains nues.") : y;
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
        int haut = Math.max(y, top()), bas = Math.min(y + h, bottom());
        if (bas > haut) hits.add(new Hit(x, haut, w, bas - haut, action));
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
        scroll = Math.max(0, Math.min(Math.max(0, contentH - (bottom() - top())), scroll - (int) Math.round(scrollY * 18)));
        return true;
    }
}

package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntConsumer;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.blessures.Soins;
import fr.pandoramc.blessures.client.BlessuresClient;
import fr.pandoramc.blessures.client.QteSoinClient;
import fr.pandoramc.content.ItemEdits;
import fr.pandoramc.content.Medical;
import fr.pandoramc.mob.Marques;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Médical : blessures visibles, saignement, étapes de soin, marque laissée par chaque mob, et effet de chaque objet de
 * soin. « Actualiser » applique les réglages à tout le serveur ; la marque des mobs est enregistrée à chaque clic.
 */
public class MedicalScreen extends Screen {
    /** Pages au-dessus de la liste des objets. */
    public static final int BLESSURES = 0, SAIGNEMENT = 1, MOBS = 2, ETAPES = 3, JEUX = 4, GRAVITE = 5, GARROT = 6, INFECTION = 7;
    private static final String[] PAGES = {"Marques", "Saignement", "Marque par mob", "Étapes de soin", "Mini-jeux de soin", "Gravité et fractures", "Garrot", "Infection"};
    private static final int[] PAGES_COULEUR = {0xFF6E5AC0, 0xFFD0303A, 0xFFB8652A, 0xFF30A55E, 0xFF2F7DB8, 0xFFC9A24B, 0xFF8A4A78, 0xFFA8A03C};

    private static final String[] TYPES = {"Bleus", "Coupures", "Balles", "Morsures", "Fractures"};
    private static final int[] TYPES_COULEUR = {0xFF5A4A9A, 0xFFB3261E, 0xFF7A2438, 0xFFB8652A, 0xFF8A7440};
    private static final String[] GRAVITES = {"Légère", "Moyenne", "Grave", "Très grave"};

    /** Seuils de gravité de la page « Étapes de soin ». */
    private static final String[] SEUL = {"Jamais", "Légère", "Moyenne", "Grave", "Toujours"};
    private static final String[] RECOUDRE = {"Toujours", "Moyenne", "Grave", "Très grave", "Jamais"};
    /** Ce qu'on voit sur la blessure après le soin, dans l'ordre de {@link Blessure#PANSEMENT}. */
    private static final String[] ASPECTS = {"Pansement", "Bandage", "Compresse", "Compressif", "Pommade", "Attelle", "Glace"};

    private static final int HEAD = 34;
    private static final int LEFT = 126;
    private static final int TOAST_MS = 2600;
    private static final int APERCU_W = 118, APERCU_H = 132;

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private int page;
    /** Objet ouvert, ou null si une page est ouverte. */
    private String objet = null;
    private List<String> objets = List.of();

    // Réglages en cours de modification.
    private boolean marques, saignement, autrui, gants, tiers, desinfecter, extraire, bouger, balle;
    private int guerison, intensite, duree, perte, gestes, soignee;
    private final int[] seul = new int[Blessure.TYPES], recoudre = new int[4];
    private Soins.Etats etats = Soins.Etats.DEFAULT;
    private Soins.Garrot garrot = Soins.Garrot.DEFAULT;
    private Soins.Infection infection = Soins.Infection.DEFAULT;
    /** Gravité des blessures d'essai, de 1 à 4. */
    private int essai = 3;
    private Soins.Qte qte = Soins.Qte.NORMAL;
    private final Map<String, Soins.Soin> soins = new LinkedHashMap<>();
    private boolean dirty = false;

    private int scroll = 0, contentH = 0, listScroll = 0, listH = 0;
    private float yaw = 0F;
    private boolean turning = false;
    private int apX, apY, apH = 0;
    private long toastAt = -TOAST_MS;
    private String toastText = "";

    public MedicalScreen(Screen parent, int page) {
        super(Component.literal("Médical"));
        this.parent = parent;
        this.page = page;
        reload();
        Soins.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reload();
        };
    }

    private void reload() {
        Soins.Settings s = Soins.get();
        marques = s.marques();
        guerison = s.guerison();
        saignement = s.saignement();
        intensite = s.intensite();
        duree = s.duree();
        perte = s.perte();
        autrui = s.autrui();
        gants = s.gants();
        tiers = s.tiers();
        desinfecter = s.desinfecter();
        extraire = s.extraire();
        bouger = s.bouger();
        balle = s.balle();
        gestes = s.gestes();
        soignee = s.soignee();
        qte = s.qte();
        etats = s.etats();
        garrot = s.garrot();
        infection = s.infection();
        for (int t = 0; t < seul.length; t++) seul[t] = s.seul().get(t);
        for (int t = 0; t < recoudre.length; t++) recoudre[t] = s.recoudre().get(t);
        soins.clear();
        soins.putAll(s.soins());
        objets = Soins.objets();
        if (objet != null && !objets.contains(objet)) objet = null;
    }

    private void actualiser() {
        // Un objet remis à son effet de base n'est pas gardé : il suivra les prochaines versions du mod.
        soins.entrySet().removeIf(e -> e.getValue().equals(Soins.base(e.getKey())));
        PacketDistributor.sendToServer(new Soins.SavePayload(new Soins.Settings(marques, guerison, saignement, intensite, duree,
                perte, autrui, gants, tiers, List.of(seul[0], seul[1], seul[2], seul[3], seul[4]), desinfecter, extraire,
                List.of(recoudre[0], recoudre[1], recoudre[2], recoudre[3]), bouger, gestes, soignee, balle, etats, garrot, infection, qte, Map.copyOf(soins)).toJson()));
        dirty = false;
        toast("Système médical actualisé pour tout le serveur");
    }

    private Soins.Soin soin(String id) {
        Soins.Soin s = soins.get(id);
        return s != null ? s : Soins.base(id);
    }

    private void change(Runnable r) {
        r.run();
        dirty = true;
    }

    private void poser(String id, Soins.Soin s) {
        soins.put(id, s);
        dirty = true;
    }

    private static ItemStack stack(String id) {
        Item item = ItemEdits.item(id);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 440);
    }

    private int H() {
        return Math.min(height - 16, 280);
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
        Soins.listener = () -> {};
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        apH = 0;
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, mx, my);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LEFT - 1, y0 + HEAD + 1, x0 + LEFT, bottom(), 0x14FFFFFF);
        boolean inView = my >= top() && my < bottom();
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        renderList(g, hx, hy);

        int ex = x0 + LEFT + 8, ew = W - LEFT - 18, y = top() + 6 - scroll;
        g.enableScissor(x0 + LEFT, top(), x0 + W, bottom());
        if (objet != null) y = renderObjet(g, ex, y, ew, hx, hy);
        else if (page == SAIGNEMENT) y = renderSaignement(g, ex, y, ew, hx, hy);
        else if (page == MOBS) y = renderMobs(g, ex, y, ew, hx, hy);
        else if (page == ETAPES) y = renderEtapes(g, ex, y, ew, hx, hy);
        else if (page == GRAVITE) y = renderGravite(g, ex, y, ew, hx, hy);
        else if (page == GARROT) y = renderGarrot(g, ex, y, ew, hx, hy);
        else if (page == INFECTION) y = renderInfection(g, ex, y, ew, hx, hy);
        else if (page == JEUX) y = renderJeux(g, ex, y, ew, hx, hy);
        else y = renderMarques(g, ex, y, ew, hx, hy);
        g.disableScissor();
        contentH = y + 8 + scroll - top();
        int view = bottom() - top();
        scroll = Math.max(0, Math.min(scroll, contentH - view));
        barre(g, x0 + W - 5, view, contentH, scroll);
        renderToast(g);
    }

    private void barre(GuiGraphics g, int x, int view, int total, int pos) {
        if (total <= view) return;
        int h = Math.max(12, view * view / total);
        int y = top() + (view - h) * pos / (total - view);
        g.fill(x, y, x + 2, y + h, 0x50FFFFFF);
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Médical"), x0 + 33, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 20, bx = x0 + W() - bw - 10, by = y0 + 9;
        pill(g, act, bx, by, bw, 16, SystemsScreen.in(mx, my, bx, by, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        hits.add(new Hit(bx, by, bw, 16, this::actualiser));
    }

    private void renderList(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, w = LEFT - 14, y = top() + 6 - listScroll;
        g.enableScissor(x0(), top(), x0() + LEFT - 1, bottom());
        g.drawString(font, Ui.modernBold("BLESSURES"), x + 4, y, 0xFF8A8E95, false);
        y += 12;
        for (int i = 0; i < PAGES.length; i++) {
            boolean on = objet == null && page == i;
            fond(g, mx, my, x, y, w, 16, on);
            Ui.smoothRound(g, x + 6, y + 5, 6, 6, 3, PAGES_COULEUR[i]);
            g.drawString(font, Ui.modern(PAGES[i]), x + 17, ty(y, 16), Ui.TEXT, false);
            int n = i;
            vis(x, y, w, 16, () -> ouvrir(n, null));
            y += 17;
        }
        y += 8;
        g.drawString(font, Ui.modernBold("OBJETS DE SOIN"), x + 4, y, 0xFF8A8E95, false);
        y += 12;
        for (String id : objets) {
            fond(g, mx, my, x, y, w, 18, id.equals(objet));
            ItemStack stack = stack(id);
            g.renderItem(stack, x + 2, y + 1);
            boolean vide = soin(id).vide();
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, stack.getHoverName().getString(), w - 26)), x + 21, ty(y, 18),
                    vide ? 0xFF7E828A : Ui.TEXT, false);
            vis(x, y, w, 18, () -> ouvrir(page, id));
            y += 19;
        }
        g.disableScissor();
        listH = y + 4 + listScroll - top();
        int view = bottom() - top();
        listScroll = Math.max(0, Math.min(listScroll, listH - view));
        barre(g, x0() + LEFT - 5, view, listH, listScroll);
    }

    private void ouvrir(int page, String objet) {
        this.page = page;
        this.objet = objet;
        scroll = 0;
    }

    private static void fond(GuiGraphics g, int mx, int my, int x, int y, int w, int h, boolean on) {
        boolean hover = SystemsScreen.in(mx, my, x, y, w, h);
        if (on || hover) Ui.smoothRound(g, x, y, w, h, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
    }

    private int titre(GuiGraphics g, String titre, int x, int y, int w, String... lignes) {
        g.drawString(font, Ui.modernBig(titre), x, y, Ui.TEXT, false);
        y += 13;
        for (String l : lignes) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, w)), x, y, 0xFF9DA1A8, false);
            y += 11;
        }
        return y + 5;
    }

    /** « Marques » : blessures sur le skin, guérison et règles des soins. */
    private int renderMarques(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        y = titre(g, "Marques sur le skin", ex, y, ew, "Chaque coup laisse une marque à l'endroit touché.");
        apercu(g, ex, y);
        int x = ex + APERCU_W + 8, w = ew - APERCU_W - 8, yy = y;
        yy = ouiNon(g, mx, my, x, yy, w, "Marques visibles", marques, () -> marques = !marques);
        yy = ouiNon(g, mx, my, x, yy, w, "Soigner les autres", autrui, () -> autrui = !autrui);
        yy = ouiNon(g, mx, my, x, yy, w, "Bonus des gants", gants, () -> gants = !gants) + 3;
        yy = regle(g, "Durée de guérison", guerison + " %", x, yy, w, mx, my, d -> guerison = Math.clamp(guerison + d * 10, 10, 500));
        y = Math.max(y + APERCU_H, yy) + 8;
        y = essais(g, ex, y, ew, mx, my);
        for (String l : List.of("100 % : un bleu part en 10 à 16 minutes, une balle en 30 à 45.",
                "Gants : tenus en main, ils soignent une blessure de plus.")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
        return y;
    }

    /** « Saignement » : l'animation du sang et ses effets. */
    private int renderSaignement(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        y = titre(g, "Saignement", ex, y, ew, "Le sang coule des plaies fraîches jusqu'à ce qu'on les soigne.");
        apercu(g, ex, y);
        int x = ex + APERCU_W + 8, w = ew - APERCU_W - 8, yy = y;
        yy = ouiNon(g, mx, my, x, yy, w, "Les plaies saignent", saignement, () -> saignement = !saignement) + 3;
        g.drawString(font, Ui.modern("Intensité"), x, yy, 0xFFB4B8BE, false);
        yy += 10;
        String[] noms = {"Léger", "Moyen", "Fort"};
        int tiers = (w - 6) / 3;
        for (int i = 0; i < 3; i++) {
            int bx = x + i * (tiers + 3), n = i + 1;
            choix(g, mx, my, bx, yy, tiers, noms[i], intensite == n, 0xFFB3261E, () -> intensite = n);
        }
        yy += 22;
        yy = regle(g, "Durée", duree + " min", x, yy, w, mx, my, d -> duree = Math.clamp(duree + d, 1, 60));
        yy = regle(g, "Perte de vie", perte == 0 ? "Aucune" : Medical.format(perte / 2D) + (perte > 2 ? " cœurs/min" : " cœur/min"),
                x, yy, w, mx, my, d -> perte = Math.clamp(perte + d, 0, 20));
        y = Math.max(y + APERCU_H, yy) + 8;
        y = essais(g, ex, y, ew, mx, my);
        for (String l : List.of("La perte de vie s'arrête à un demi-cœur : elle ne tue pas.",
                "Actualise d'abord pour voir un changement sur l'aperçu.")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
        return y;
    }

    /** « Étapes de soin » : ordre des soins, ce qu'on peut faire seul, durée des gestes. */
    private int renderEtapes(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        y = titre(g, "Étapes de soin", ex, y, ew, "Balle à extraire, plaie à désinfecter (au choix), à recoudre, puis à panser.",
                "Chaque étape demande le bon objet.");
        int half = (ew - 6) / 2, rx = ex + half + 6;
        ouiNon(g, mx, my, ex, y, half, "Désinfectant obligatoire", desinfecter, () -> desinfecter = !desinfecter);
        y = ouiNon(g, mx, my, rx, y, half, "Extraire la balle", extraire, () -> extraire = !extraire);
        ouiNon(g, mx, my, ex, y, half, "Bouger interrompt", bouger, () -> bouger = !bouger);
        y = ouiNon(g, mx, my, rx, y, half, "Aide obligatoire", tiers, () -> tiers = !tiers);
        y = ouiNon(g, mx, my, ex, y, half, "Garder la balle", balle, () -> balle = !balle) + 6;
        g.drawString(font, Ui.modernBold("Se soigner seul jusqu'à"), ex, y, tiers ? Ui.TEXT : 0xFF7E828A, false);
        g.drawString(font, Ui.modernBold("Recoudre à partir de"), rx, y, Ui.TEXT, false);
        y += 13;
        for (int t = 0; t < TYPES.length; t++) {
            int n = t;
            y = Math.max(regle(g, TYPES[t], tiers ? SEUL[seul[t]] : "Toujours", ex, y, half, mx, my, d -> seul[n] = Math.clamp(seul[n] + d, 0, 4)),
                    t == Blessure.BLEU || t == Blessure.FRACTURE ? 0 : regle(g, TYPES[t], RECOUDRE[recoudre[t] - 1], rx, y, half, mx, my,
                            d -> recoudre[n] = Math.clamp(recoudre[n] + d, 1, Soins.Settings.JAMAIS)));
        }
        y += 3;
        regle(g, "Durée des gestes", gestes + " %", ex, y, half, mx, my, d -> gestes = Math.clamp(gestes + d * 10, 20, 300));
        y = regle(g, "Guérison une fois soignée", soignee == 0 ? "Normale" : soignee + " min", rx, y, half, mx, my,
                d -> soignee = Math.clamp(soignee + d, 0, 60)) + 4;
        y = essais(g, ex, y, ew, mx, my);
        for (String l : List.of("Au-delà de la gravité choisie, il faut un autre joueur pour soigner.",
                "Sans « Aide obligatoire », chacun peut tout soigner seul.",
                "Garder la balle : celui qui la retire la reçoit dans son inventaire.")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
        return y;
    }

    /** « Gravité et fractures » : à partir de combien de cœurs perdus une blessure est grave, chutes et pansements à couper. */
    private int renderGravite(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        y = titre(g, "Gravité et fractures", ex, y, ew, "La gravité se voit sur le corps : taille de la plaie, sang autour, gouttes au sol.");
        int half = (ew - 6) / 2, rx = ex + half + 6;
        g.drawString(font, Ui.modernBold("Coups, coupures, morsures"), ex, y, Ui.TEXT, false);
        g.drawString(font, Ui.modernBold("Balles"), rx, y, Ui.TEXT, false);
        y += 13;
        for (int i = 0; i < 3; i++) {
            int a = i, b = i + 3;
            regle(g, GRAVITES[i + 1] + " dès", coeurs(etats.seuils().get(a)), ex, y, half, mx, my, d -> seuil(a, d));
            y = regle(g, GRAVITES[i + 1] + " dès", coeurs(etats.seuils().get(b)), rx, y, half, mx, my, d -> seuil(b, d));
        }
        y += 3;
        Soins.Etats e = etats;
        ouiNon(g, mx, my, ex, y, half, "Gouttes de sang au sol", e.gouttes(),
                () -> etats = new Soins.Etats(e.seuils(), !e.gouttes(), e.ciseaux(), e.fracture(), e.ouverte(), e.boite()));
        y = ouiNon(g, mx, my, rx, y, half, "Pansement à couper", e.ciseaux(),
                () -> etats = new Soins.Etats(e.seuils(), e.gouttes(), !e.ciseaux(), e.fracture(), e.ouverte(), e.boite())) + 6;
        g.drawString(font, Ui.modernBold("Jambe cassée en tombant"), ex, y, Ui.TEXT, false);
        y += 13;
        regle(g, "Fracture dès", e.fracture() == 0 ? "Jamais" : e.fracture() + " blocs", ex, y, half, mx, my, d -> {
            // En dessous de 4 blocs une chute ne blesse pas.
            int f = e.fracture() + d < 4 ? d > 0 ? 4 : 0 : Math.min(60, e.fracture() + d);
            etats = new Soins.Etats(e.seuils(), e.gouttes(), e.ciseaux(), f, Math.max(e.ouverte(), f + 1), e.boite());
        });
        y = regle(g, "Os qui perce dès", e.fracture() == 0 ? "Jamais" : e.ouverte() + " blocs", rx, y, half, mx, my,
                d -> etats = new Soins.Etats(e.seuils(), e.gouttes(), e.ciseaux(), e.fracture(), Math.clamp(e.ouverte() + d, Math.max(5, e.fracture() + 1), 80), e.boite()));
        y = regle(g, "Ralenti sans attelle", e.boite() == 0 ? "Non" : e.boite() + " %", ex, y, half, mx, my,
                d -> etats = new Soins.Etats(e.seuils(), e.gouttes(), e.ciseaux(), e.fracture(), e.ouverte(), Math.clamp(e.boite() + d * 5, 0, 80))) + 4;
        y = essais(g, ex, y, ew, mx, my);
        for (String l : List.of("Cœurs perdus en un coup, une fois l'armure déduite.",
                "Fracture simple : une attelle. Os visible : éclats, désinfecter, recoudre, attelle.",
                "Pansement à couper : guéri, il jaunit et reste jusqu'aux ciseaux.")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
        return y;
    }

    /** « Infection » : risque de chaque plaie non désinfectée, puis la maladie ; essai de chaque étape. */
    private int renderInfection(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        y = titre(g, "Infection", ex, y, ew, "Une plaie non désinfectée peut s'infecter, puis rendre malade.",
                "Seuls les antibiotiques soignent une plaie infectée.");
        apercu(g, ex, y);
        Soins.Infection o = infection;
        int x = ex + APERCU_W + 8, w = ew - APERCU_W - 8, yy = y;
        yy = ouiNon(g, mx, my, x, yy, w, "Les plaies s'infectent", o.actif(), () -> infection = o.avec("actif", !o.actif())) + 3;
        yy = regle(g, "S'infecte après", o.attente() + " min", x, yy, w, mx, my, d -> infection = o.avec("attente", o.attente() + d));
        yy = regle(g, "Puis malade après", o.maladie() + " min", x, yy, w, mx, my, d -> infection = o.avec("maladie", o.maladie() + d));
        yy = regle(g, "Vie perdue une fois malade", o.perte() == 0 ? "Aucune" : Medical.format(o.perte() / 2D) + (o.perte() > 2 ? " cœurs/min" : " cœur/min"),
                x, yy, w, mx, my, d -> infection = o.avec("perte", o.perte() + d));
        y = Math.max(y + APERCU_H, yy) + 6;
        int half = (ew - 6) / 2, rx = ex + half + 6;
        regle(g, "Malade, plus lent de", o.ralentit() + " %", ex, y, half, mx, my, d -> infection = o.avec("ralentit", o.ralentit() + d * 5));
        y = regle(g, "Risque en plus par gravité", "+ " + o.gravite() + " %", rx, y, half, mx, my, d -> infection = o.avec("gravite", o.gravite() + d * 5));
        ouiNon(g, mx, my, ex, y, half, "La maladie peut tuer", o.mortel(), () -> infection = o.avec("mortel", !o.mortel()));
        y = ouiNon(g, mx, my, rx, y, half, "Désinfectant obligatoire", desinfecter, () -> desinfecter = !desinfecter) + 6;
        g.drawString(font, Ui.modernBold("Risque d'une plaie légère"), ex, y, Ui.TEXT, false);
        y += 13;
        for (int t = 1; t < TYPES.length; t++) {
            int n = t;
            int bas = regle(g, t == Blessure.FRACTURE ? "Fractures ouvertes" : TYPES[t], o.risques().get(t) == 0 ? "Jamais" : o.risques().get(t) + " %",
                    t % 2 == 1 ? ex : rx, y, half, mx, my, d -> infection = o.avec("risque" + n, o.risques().get(n) + d * 5));
            if (t % 2 == 0) y = bas;
        }
        y += 6;
        g.drawString(font, Ui.modernBold("Essayer sur moi"), ex, y, Ui.TEXT, false);
        y += 12;
        String[] noms = {"Plaie infectée", "Malade", "Antibiotiques", "Enlever"};
        int bw = (ew - 9) / 4;
        for (int i = 0; i < noms.length; i++) {
            int bx = ex + i * (bw + 3), essai = i == 3 ? -1 : 72 + i;
            pill(g, Ui.modern(SystemsScreen.fit(font, noms[i], bw - 4)), bx, y, bw, 16, SystemsScreen.in(mx, my, bx, y, bw, 16) ? 0x38FFFFFF : 0x20FFFFFF, Ui.TEXT);
            vis(bx, y, bw, 16, () -> PacketDistributor.sendToServer(new Soins.EssaiPayload(essai)));
        }
        return y + 23;
    }

    /** « Garrot » : temps avant que le membre noircisse, puis empoisonne ; essai de chaque étape. */
    private int renderGarrot(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        y = titre(g, "Garrot", ex, y, ew, "Un garrot oublié fait noircir le bras ou la jambe.",
                "Seul le sérum anti-nécrose arrête le noir, même garrot retiré.");
        apercu(g, ex, y);
        Soins.Garrot o = garrot;
        int x = ex + APERCU_W + 8, w = ew - APERCU_W - 8, yy = y;
        yy = ouiNon(g, mx, my, x, yy, w, "Le membre noircit", o.actif(),
                () -> garrot = new Soins.Garrot(!o.actif(), o.attente(), o.noir(), o.poison(), o.mortel(), o.saigne())) + 3;
        yy = regle(g, "Commence à noircir après", o.attente() + " min", x, yy, w, mx, my,
                d -> garrot = new Soins.Garrot(o.actif(), Math.clamp(o.attente() + d, 1, 120), o.noir(), o.poison(), o.mortel(), o.saigne()));
        yy = regle(g, "Puis tout noir et poison après", o.noir() + " min", x, yy, w, mx, my,
                d -> garrot = new Soins.Garrot(o.actif(), o.attente(), Math.clamp(o.noir() + d, 1, 120), o.poison(), o.mortel(), o.saigne()));
        yy = regle(g, "Poison", o.poison() == 0 ? "Aucun" : Medical.format(o.poison() / 2D) + (o.poison() > 2 ? " cœurs/min" : " cœur/min"), x, yy, w, mx, my,
                d -> garrot = new Soins.Garrot(o.actif(), o.attente(), o.noir(), Math.clamp(o.poison() + d, 0, 60), o.mortel(), o.saigne()));
        y = Math.max(y + APERCU_H, yy) + 6;
        int half = (ew - 6) / 2;
        ouiNon(g, mx, my, ex, y, half, "Le poison peut tuer", o.mortel(),
                () -> garrot = new Soins.Garrot(o.actif(), o.attente(), o.noir(), o.poison(), !o.mortel(), o.saigne()));
        y = ouiNon(g, mx, my, ex + half + 6, y, half, "Resaigne une fois retiré", o.saigne(),
                () -> garrot = new Soins.Garrot(o.actif(), o.attente(), o.noir(), o.poison(), o.mortel(), !o.saigne())) + 6;
        g.drawString(font, Ui.modernBold("Essayer sur moi"), ex, y, Ui.TEXT, false);
        y += 12;
        String[] noms = {"Garrot posé", "Début", "À moitié", "Tout noir", "Enlever"};
        int bw = (ew - 12) / 5;
        for (int i = 0; i < noms.length; i++) {
            int bx = ex + i * (bw + 3), essai = i == 4 ? -1 : 64 + i;
            pill(g, Ui.modern(SystemsScreen.fit(font, noms[i], bw - 4)), bx, y, bw, 16, SystemsScreen.in(mx, my, bx, y, bw, 16) ? 0x38FFFFFF : 0x20FFFFFF, Ui.TEXT);
            vis(bx, y, bw, 16, () -> PacketDistributor.sendToServer(new Soins.EssaiPayload(essai)));
        }
        y += 23;
        for (String l : List.of("Retirer un garrot : accroupi, clic droit à main vide, sur soi ou sur le blessé.",
                "Le temps ne compte que quand le joueur est connecté.")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
        return y;
    }

    private static String coeurs(int quarts) {
        return Medical.format(quarts / 4D) + (quarts >= 8 ? " cœurs" : " cœur");
    }

    /** Change un seuil sans dépasser ses voisins : grave demande toujours plus que moyenne. */
    private void seuil(int i, int d) {
        List<Integer> s = new ArrayList<>(etats.seuils());
        int min = i % 3 == 0 ? 1 : s.get(i - 1) + 1, max = i % 3 == 2 ? 80 : s.get(i + 1) - 1;
        s.set(i, Math.clamp(s.get(i) + d, min, max));
        etats = new Soins.Etats(List.copyOf(s), etats.gouttes(), etats.ciseaux(), etats.fracture(), etats.ouverte(), etats.boite());
    }

    /** « Mini-jeux de soin » : difficulté, gestes concernés et essai de chaque mini-jeu. */
    private int renderJeux(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        y = titre(g, "Mini-jeux de soin", ex, y, ew, "Pour soigner un autre joueur, il faut réussir le geste à la souris.",
                "Une erreur fait mal au blessé.");
        int half = (ew - 6) / 2, rx = ex + half + 6, tiersW = (ew - 6) / 3;
        Soins.Qte q = qte, n = Soins.Qte.NORMAL;
        ouiNon(g, mx, my, ex, y, half, "Mini-jeux", q.actif(), () -> qte = qte(!q.actif(), q.seul(), q.actes(), q.perdu()));
        y = ouiNon(g, mx, my, rx, y, half, "Aussi sur soi-même", q.seul(), () -> qte = qte(q.actif(), !q.seul(), q.actes(), q.perdu()));
        y = ouiNon(g, mx, my, ex, y, half, "Objet perdu si raté", q.perdu(), () -> qte = qte(q.actif(), q.seul(), q.actes(), !q.perdu())) + 6;

        g.drawString(font, Ui.modernBold("Difficulté"), ex, y, Ui.TEXT, false);
        y += 12;
        String[] noms = {"Facile", "Normale", "Difficile"};
        int[][] valeurs = {{140, 75, 5, 60, 0}, {n.zone(), n.vitesse(), n.erreurs(), n.temps(), n.douleur()}, {70, 130, 2, 30, 2}};
        for (int i = 0; i < 3; i++) {
            int[] v = valeurs[i];
            boolean on = q.zone() == v[0] && q.vitesse() == v[1] && q.erreurs() == v[2] && q.temps() == v[3] && q.douleur() == v[4];
            choix(g, mx, my, ex + i * (tiersW + 3), y, tiersW, noms[i], on, 0xFF2F7DB8, () -> regler(v[0], v[1], v[2], v[3], v[4]));
        }
        y += 22;
        regle(g, "Taille des zones", q.zone() + " %", ex, y, half, mx, my, d -> regler(q.zone() + d * 5, q.vitesse(), q.erreurs(), q.temps(), q.douleur()));
        y = regle(g, "Vitesse", q.vitesse() + " %", rx, y, half, mx, my, d -> regler(q.zone(), q.vitesse() + d * 5, q.erreurs(), q.temps(), q.douleur()));
        regle(g, "Erreurs avant de rater", q.erreurs() == 0 ? "Illimité" : String.valueOf(q.erreurs()), ex, y, half, mx, my,
                d -> regler(q.zone(), q.vitesse(), q.erreurs() + d, q.temps(), q.douleur()));
        y = regle(g, "Temps", q.temps() + " s", rx, y, half, mx, my, d -> regler(q.zone(), q.vitesse(), q.erreurs(), q.temps() + d * 5, q.douleur()));
        y = regle(g, "Douleur par erreur", q.douleur() == 0 ? "Aucune" : Medical.format(q.douleur() / 2D) + (q.douleur() > 2 ? " cœurs" : " cœur"),
                ex, y, half, mx, my, d -> regler(q.zone(), q.vitesse(), q.erreurs(), q.temps(), q.douleur() + d)) + 5;

        g.drawString(font, Ui.modernBold("Gestes"), ex, y, Ui.TEXT, false);
        y += 12;
        for (int a = 0; a < Soins.ACTES; a++) {
            int acte = a, bit = 1 << a, bw = 46;
            boolean h = SystemsScreen.in(mx, my, ex + ew - bw, y, bw, 16);
            ouiNon(g, mx, my, ex, y, ew - bw - 3, BlessuresClient.GESTES[a], (q.actes() & bit) != 0,
                    () -> qte = qte(q.actif(), q.seul(), q.actes() ^ bit, q.perdu()));
            pill(g, Ui.modernBold("Essayer"), ex + ew - bw, y, bw, 16, h ? 0xFF3A8ECB : 0xFF2F7DB8, 0xFFFFFFFF);
            vis(ex + ew - bw, y, bw, 16, () -> essayer(acte));
            y += 18;
        }
        y += 4;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Non : le geste se fait tout seul, comme avant. Essayer ne soigne rien.", ew)), ex, y, 0xFF8A8E95, false);
        return y + 11;
    }

    private Soins.Qte qte(boolean actif, boolean seul, int actes, boolean perdu) {
        return new Soins.Qte(actif, seul, actes, qte.zone(), qte.vitesse(), qte.erreurs(), qte.temps(), qte.douleur(), perdu);
    }

    private void regler(int zone, int vitesse, int erreurs, int temps, int douleur) {
        qte = new Soins.Qte(qte.actif(), qte.seul(), qte.actes(), Math.clamp(zone, 50, 200), Math.clamp(vitesse, 50, 200),
                Math.clamp(erreurs, 0, 10), Math.clamp(temps, 15, 120), Math.clamp(douleur, 0, 6), qte.perdu());
    }

    /** Joue le mini-jeu d'un geste avec le premier objet qui le fait, puis revient ici. */
    private void essayer(int acte) {
        essayer(acte, objets.stream().filter(o -> soin(o).acte() == acte && !soin(o).vide()).findFirst().orElse(null));
    }

    private void essayer(int acte, String id) {
        QteSoinClient.essayer(acte, qte, id == null ? ItemStack.EMPTY : stack(id), id == null ? 0 : soin(id).aspect(), this);
    }

    /** Boutons pour se poser une blessure et voir le résultat. */
    private int essais(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        g.drawString(font, Ui.modernBold("Essayer sur moi"), ex, y, Ui.TEXT, false);
        y += 12;
        int quart = (ew - 9) / 4;
        for (int i = 0; i < 4; i++) {
            int n = i + 1;
            boolean on = essai == n;
            pill(g, on ? Ui.modernBold(GRAVITES[i]) : Ui.modern(GRAVITES[i]), ex + i * (quart + 3), y, quart, 16,
                    on ? 0xFFB3261E : SystemsScreen.in(mx, my, ex + i * (quart + 3), y, quart, 16) ? 0x38FFFFFF : 0x20FFFFFF, on ? 0xFFFFFFFF : Ui.TEXT);
            vis(ex + i * (quart + 3), y, quart, 16, () -> essai = n);
        }
        y += 19;
        String[] noms = {"Bleu", "Coupure", "Balle", "Morsure", "Fracture", "Enlever"};
        int w = (ew - 15) / 6;
        for (int i = 0; i < noms.length; i++) {
            int x = ex + i * (w + 3), marque = i < Blessure.TYPES ? i + 8 * essai : -1;
            boolean h = SystemsScreen.in(mx, my, x, y, w, 16);
            pill(g, Ui.modern(SystemsScreen.fit(font, noms[i], w - 4)), x, y, w, 16, h ? 0x38FFFFFF : 0x20FFFFFF, Ui.TEXT);
            vis(x, y, w, 16, () -> PacketDistributor.sendToServer(new Soins.EssaiPayload(marque)));
        }
        return y + 23;
    }

    /** « Marque par mob » : un clic passe à la suivante. */
    private int renderMobs(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        y = titre(g, "Marque par mob", ex, y, ew, "Marque laissée sur le joueur frappé par chaque mob.",
                "Clic : marque suivante, enregistrée tout de suite.", "Un mob qui tient une lame laisse toujours une coupure.");
        int half = (ew - 4) / 2, i = 0;
        for (Marques.Ligne ligne : Marques.LIGNES) {
            int sx = ex + i % 2 * (half + 4), sy = y + i / 2 * 18;
            i++;
            int marque = Marques.de(ligne);
            boolean h = SystemsScreen.in(mx, my, sx, sy, half, 16);
            Ui.smoothRound(g, sx, sy, half, 16, 5, h ? 0x26FFFFFF : 0x14FFFFFF);
            int pw = 44;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, ligne.titre().getString(), half - pw - 13)), sx + 6, ty(sy, 16), Ui.TEXT, false);
            String nom = switch (marque) {
                case Blessure.BLEU -> "Bleu";
                case Blessure.COUPURE -> "Coupure";
                case Blessure.MORSURE -> "Morsure";
                default -> "Aucune";
            };
            pill(g, Ui.modernBold(nom), sx + half - pw - 3, sy + 2, pw, 12, marque < TYPES_COULEUR.length ? TYPES_COULEUR[marque] : 0x30FFFFFF, 0xFFFFFFFF);
            vis(sx, sy, half, 16, () -> {
                int n = 0;
                while (n < Marques.CHOIX.length && Marques.CHOIX[n] != marque) n++;
                PacketDistributor.sendToServer(new Marques.ChoixPayload(ligne.cle(), Marques.CHOIX[(n + 1) % Marques.CHOIX.length]));
            });
        }
        return y + (i + 1) / 2 * 18;
    }

    /** Un objet de soin : ce qu'il soigne et comment. */
    private int renderObjet(GuiGraphics g, int ex, int y, int ew, int mx, int my) {
        String id = objet;
        Soins.Soin s = soin(id);
        ItemStack stack = stack(id);
        Ui.smoothRound(g, ex, y, 40, 40, 8, 0x12FFFFFF);
        g.pose().pushPose();
        g.pose().translate(ex + 4, y + 4, 0);
        g.pose().scale(2F, 2F, 1F);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
        g.drawString(font, Ui.modernBig(SystemsScreen.fit(font, stack.getHoverName().getString(), ew - 48)), ex + 48, y + 1, Ui.TEXT, false);
        List<String> resume = BlessuresClient.resume(s);
        if (resume.isEmpty()) resume = List.of("Aucun effet : choisis ce qu'il soigne.");
        int ry = y + 13;
        for (String l : resume) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, ew - 48)), ex + 48, ry, 0xFF9FE3BF, false);
            ry += 10;
        }
        y += 50;

        g.drawString(font, Ui.modernBold("Geste"), ex, y, Ui.TEXT, false);
        y += 12;
        int tiersW = (ew - 6) / 3;
        for (int a = 0; a < Soins.ACTES; a++) {
            int acte = a;
            choix(g, mx, my, ex + a % 3 * (tiersW + 3), y + a / 3 * 19, tiersW, BlessuresClient.GESTES[a], s.acte() == a, 0xFF2F7DB8, () -> {
                Soins.Soin n = s.avec("acte", acte);
                // Un geste sur une blessure a besoin d'au moins un type et d'une blessure par usage.
                if (!n.medicament() && n.types() == 0) n = n.avec("types", acte == Soins.APAISER ? 1 : acte == Soins.EXTRAIRE ? 20 : acte == Soins.IMMOBILISER ? 16 : 30);
                if (!n.medicament() && n.marques() == 0) n = n.avec("marques", 1);
                soins.put(id, n);
            });
        }
        y += (Soins.ACTES + 2) / 3 * 19 + 5;

        boolean blessures = !s.medicament() && s.acte() != Soins.GARROT;
        if (blessures) {
            g.drawString(font, Ui.modernBold("Sur les blessures"), ex, y, Ui.TEXT, false);
            y += 12;
            int quart = (ew - 12) / 5;
            for (int t = 0; t < TYPES.length; t++) {
                int bit = 1 << t;
                choix(g, mx, my, ex + t * (quart + 3), y, quart, TYPES[t], s.type(t), TYPES_COULEUR[t],
                        () -> soins.put(id, s.avec("types", s.types() ^ bit).avec("marques", Math.max(1, s.marques()))));
            }
            y += 23;
        }
        if (s.acte() == Soins.PANSER || s.acte() == Soins.APAISER || s.acte() == Soins.COMPLET) {
            g.drawString(font, Ui.modernBold("Visible ensuite sur la peau"), ex, y, Ui.TEXT, false);
            y += 12;
            int quart = (ew - 9) / 4;
            for (int a = 0; a < ASPECTS.length; a++) {
                int aspect = a + 1;
                choix(g, mx, my, ex + a % 4 * (quart + 3), y + a / 4 * 19, quart, ASPECTS[a], s.aspect() == aspect, 0xFF9A7B45,
                        () -> soins.put(id, s.avec("aspect", aspect)));
            }
            y += 42;
        }

        int half = (ew - 6) / 2, rx = ex + half + 6;
        if (blessures) {
            regle(g, "Blessures soignées par usage", s.marques() >= Soins.MARQUES_MAX ? "Toutes" : String.valueOf(s.marques()), ex, y, half, mx, my,
                    d -> poser(id, s.avec("marques", s.marques() + d)));
            y = regle(g, "Gravité la plus haute", GRAVITES[s.taille() - 1], rx, y, half, mx, my, d -> poser(id, s.avec("taille", s.taille() + d)));
        }
        regle(g, "Durée du geste", s.geste() + " s", ex, y, half, mx, my, d -> poser(id, s.avec("geste", s.geste() + d)));
        y = regle(g, "Délai avant de s'en resservir", s.secondes() + " s", rx, y, half, mx, my, d -> poser(id, s.avec("secondes", s.secondes() + d)));
        y = regle(g, "Cœurs rendus", Medical.format(s.pv() / 2D), ex, y, half, mx, my, d -> poser(id, s.avec("pv", s.pv() + d))) + 3;
        ouiNon(g, mx, my, ex, y, half, "Par un autre joueur", s.tiers(), () -> soins.put(id, s.avec("tiers", !s.tiers())));
        y = ouiNon(g, mx, my, rx, y, half, "Disparaît après usage", s.consomme(), () -> soins.put(id, s.avec("consomme", !s.consomme())));
        if (blessures) y = ouiNon(g, mx, my, ex, y, half, "Arrête le saignement", s.sang(), () -> soins.put(id, s.avec("sang", !s.sang())));
        y += 6;

        for (String l : List.of("Clic droit dans le vide : se soigner. Sur un joueur : le soigner.", "Maj + clic sur − ou + : par 10.")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
        y += 4;
        Component essai = Ui.modernBold("Essayer son mini-jeu");
        int bw = font.width(essai) + 20;
        pill(g, essai, ex, y, bw, 16, SystemsScreen.in(mx, my, ex, y, bw, 16) ? 0xFF3A8ECB : 0xFF2F7DB8, 0xFFFFFFFF);
        vis(ex, y, bw, 16, () -> essayer(s.acte(), id));
        if (!Objects.equals(s, Soins.base(id))) {
            Component reset = Ui.modernBold("Valeurs de base");
            int rw = font.width(reset) + 20, bx = ex + bw + 6;
            pill(g, reset, bx, y, rw, 16, SystemsScreen.in(mx, my, bx, y, rw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
            vis(bx, y, rw, 16, () -> change(() -> soins.remove(id)));
        }
        return y + 18;
    }

    /** Le joueur lui-même, avec ses blessures ; on le tourne en le faisant glisser. */
    private void apercu(GuiGraphics g, int x, int y) {
        Ui.smoothRound(g, x, y, APERCU_W, APERCU_H, 8, 0x12FFFFFF);
        LocalPlayer p = minecraft == null ? null : minecraft.player;
        apX = x;
        apY = Math.max(y, top());
        apH = Math.max(0, Math.min(y + APERCU_H, bottom()) - apY);
        if (p == null || apH <= 0) return;
        float corps = p.yBodyRot, corpsO = p.yBodyRotO, tourne = p.getYRot(), penche = p.getXRot(), tete = p.yHeadRot, teteO = p.yHeadRotO;
        float angle = 180F + yaw;
        p.yBodyRot = p.yBodyRotO = p.yHeadRot = p.yHeadRotO = angle;
        p.setYRot(angle);
        p.setXRot(0F);
        g.enableScissor(apX, apY, apX + APERCU_W, apY + apH);
        float scale = 58F / Math.max(0.5F, p.getScale());
        InventoryScreen.renderEntityInInventory(g, x + APERCU_W / 2F, y + APERCU_H / 2F, scale,
                new Vector3f(0F, p.getBbHeight() / 2F, 0F), new Quaternionf().rotateZ((float) Math.PI), null, p);
        g.disableScissor();
        p.yBodyRot = corps;
        p.yBodyRotO = corpsO;
        p.setYRot(tourne);
        p.setXRot(penche);
        p.yHeadRot = tete;
        p.yHeadRotO = teteO;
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

    /** Bouton de choix, coloré quand il est actif. */
    private void choix(GuiGraphics g, int mx, int my, int x, int y, int w, String nom, boolean on, int couleur, Runnable action) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 16);
        pill(g, Ui.modernBold(SystemsScreen.fit(font, nom, w - 4)), x, y, w, 16, on ? couleur : h ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFFFFFFFF : 0xFFB4B8BE);
        vis(x, y, w, 16, () -> change(action));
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
        if (apH > 0 && SystemsScreen.in(mx, my, apX, apY, APERCU_W, apH)) {
            turning = true;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!turning) return super.mouseDragged(mx, my, button, dx, dy);
        yaw = (float) ((yaw + dx * 1.5) % 360.0);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        turning = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int pas = (int) Math.round(scrollY * 18), view = bottom() - top();
        if (mx < x0() + LEFT) listScroll = Math.max(0, Math.min(Math.max(0, listH - view), listScroll - pas));
        else scroll = Math.max(0, Math.min(Math.max(0, contentH - view), scroll - pas));
        return true;
    }
}

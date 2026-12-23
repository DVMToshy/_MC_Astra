package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import fr.pandoramc.armes.client.Categories.Categorie;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** Choix d'une arme en images : tri par catégorie, recherche par nom. Clic = l'arme est choisie et on revient. */
class ChoixArmeScreen extends Screen {
    private static final int CARD_MIN = 52, GAP = 6;
    /** Dernière catégorie regardée (null = toutes), gardée d'une ouverture à l'autre. */
    private static Categorie filtre;

    private final Screen parent;
    private final List<TaczGunList.Gun> guns;
    private final String choisie;
    private final Consumer<String> onPick;
    private final Field search = new Field(30);
    private List<TaczGunList.Gun> shown = List.of();
    private int x0, y0, w, h, scroll;

    ChoixArmeScreen(Screen parent, List<TaczGunList.Gun> guns, String choisie, Consumer<String> onPick) {
        super(Component.literal("Choisir une arme"));
        this.parent = parent;
        this.guns = guns;
        this.choisie = choisie;
        this.onPick = onPick;
        search.focused = true;
        search.onChange = v -> filter();
        filter();
    }

    private void filter() {
        String q = search.value().strip().toLowerCase(Locale.ROOT);
        List<TaczGunList.Gun> out = new ArrayList<>();
        // rangées dans l'ordre des catégories
        for (Categorie c : Categories.TOUTES) {
            if (filtre != null && filtre != c) continue;
            for (TaczGunList.Gun gun : guns)
                if (Categories.de(gun.type()) == c && gun.name().toLowerCase(Locale.ROOT).contains(q)) out.add(gun);
        }
        shown = out;
        scroll = 0;
    }

    @Override
    protected void init() {
        w = Math.min(width - 16, 560);
        h = Math.min(height - 16, 290);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ---- géométrie ----

    private int cols() {
        return Math.max(3, (w - 20 + GAP) / (84 + GAP));
    }

    private int cardW() {
        return (w - 20 - (cols() - 1) * GAP) / cols();
    }

    private int gridTop() {
        return y0 + 56;
    }

    private int rows() {
        return Math.max(1, (y0 + h - 8 - gridTop() + GAP) / (CARD_MIN + GAP));
    }

    /** Les cartes prennent toute la hauteur disponible. */
    private int cardH() {
        return Math.min(70, (y0 + h - 8 - gridTop() + GAP) / rows() - GAP);
    }

    private int maxScroll() {
        return Math.max(0, (shown.size() + cols() - 1) / cols() - rows());
    }

    private int[] card(int i) {
        return new int[]{x0 + 10 + (i % cols()) * (cardW() + GAP), gridTop() + (i / cols()) * (cardH() + GAP), cardW(), cardH()};
    }

    private int[] backButton() {
        return new int[]{x0 + w - 70, y0 + 8, 60, 18};
    }

    private int[] searchBox() {
        return new int[]{x0 + w - 70 - 6 - 120, y0 + 8, 120, 18};
    }

    /** Puces « Toutes, Pistolets, … » (seulement les catégories qui ont des armes) : [catégorie, x, largeur]. */
    private record Puce(Categorie cat, String text, int x, int w) {
    }

    private List<Puce> puces() {
        List<Puce> out = new ArrayList<>();
        int x = x0 + 10;
        for (int i = -1; i < Categories.TOUTES.size(); i++) {
            Categorie c = i < 0 ? null : Categories.TOUTES.get(i);
            if (c != null && guns.stream().noneMatch(gun -> Categories.de(gun.type()) == c)) continue;
            String t = c == null ? "Toutes" : c.court();
            int pw = font.width(Ui.modernBold(t)) + 12;
            out.add(new Puce(c, t, x, pw));
            x += pw + 4;
        }
        return out;
    }

    private static boolean in(double mx, double my, int[] r) {
        return ArmurerieClient.in(mx, my, r[0], r[1], r[2], r[3]);
    }

    // ---- dessin ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        Ui.smoothRound(g, x0, y0, w, h, 8, 0xE61B1E22);
        g.drawString(font, Ui.modernTitle("Choisir une arme"), x0 + 12, y0 + 10, Ui.TEXT, false);
        int[] b = backButton(), s = searchBox();
        ArmurerieClient.button(g, font, "Retour", b[0], b[1], b[2], b[3], in(mx, my, b), false, true);
        search.render(g, font, s[0], s[1], s[2], s[3], "Rechercher");
        for (Puce p : puces()) {
            boolean on = p.cat() == filtre, hover = ArmurerieClient.in(mx, my, p.x(), y0 + 33, p.w(), 16);
            ArmurerieClient.button(g, font, p.text(), p.x(), y0 + 33, p.w(), 16, hover, on, true);
        }
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        int icon = cardH() - 18;
        for (int i = 0; i < rows() * cols() && i + scroll * cols() < shown.size(); i++) {
            TaczGunList.Gun gun = shown.get(i + scroll * cols());
            int[] c = card(i);
            boolean on = gun.id().equals(choisie);
            Ui.smoothRound(g, c[0], c[1], c[2], c[3], 6, on ? 0x40FFFFFF : in(mx, my, c) ? 0x2AFFFFFF : 0x12FFFFFF);
            ArmurerieClient.item(g, ArmurerieClient.gun(gun.id()), c[0] + (c[2] - icon) / 2, c[1] + 2, icon);
            Component n = Ui.modernBold(ArmurerieClient.fit(font, gun.name(), c[2] - 10));
            g.drawString(font, n, c[0] + (c[2] - font.width(n)) / 2, c[1] + c[3] - 13, Ui.TEXT, false);
        }
        if (shown.isEmpty()) g.drawString(font, Ui.modern("Aucune arme trouvée"), x0 + 12, gridTop() + 6, Ui.MUTED, false);
        if (maxScroll() > 0) {
            // petite barre de défilement à droite
            int top = gridTop(), len = y0 + h - 10 - top, bar = Math.max(16, len * rows() / (rows() + maxScroll()));
            g.fill(x0 + w - 6, top, x0 + w - 4, top + len, 0x14FFFFFF);
            int by = top + (len - bar) * scroll / maxScroll();
            g.fill(x0 + w - 6, by, x0 + w - 4, by + bar, 0x60FFFFFF);
        }
    }

    // ---- souris et clavier ----

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.6F));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        search.focused = in(mx, my, searchBox());
        if (search.focused) return true;
        if (in(mx, my, backButton())) {
            click();
            onClose();
            return true;
        }
        for (Puce p : puces()) {
            if (!ArmurerieClient.in(mx, my, p.x(), y0 + 33, p.w(), 16)) continue;
            filtre = p.cat();
            filter();
            click();
            return true;
        }
        for (int i = 0; i < rows() * cols() && i + scroll * cols() < shown.size(); i++) {
            if (!in(mx, my, card(i))) continue;
            click();
            onPick.accept(shown.get(i + scroll * cols()).id());
            onClose();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        scroll = Math.max(0, Math.min(scroll - (int) Math.signum(sy), maxScroll()));
        return true;
    }

    @Override
    public boolean charTyped(char ch, int modifiers) {
        return search.charTyped(ch) || super.charTyped(ch, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        // Échap ferme tout de suite, même pendant la recherche
        if (key != 256 && search.keyPressed(key)) return true;
        return super.keyPressed(key, scan, modifiers);
    }
}

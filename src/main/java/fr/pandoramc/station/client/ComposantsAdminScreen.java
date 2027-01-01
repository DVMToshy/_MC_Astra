package fr.pandoramc.station.client;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntConsumer;

import fr.pandoramc.armes.Composants;
import fr.pandoramc.atelier.Demontage;
import fr.pandoramc.atelier.Atelier;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Craft › Craft Composant : les pièces que fabrique la machine, leurs ingrédients, le temps de travail et la
 * quantité obtenue. « Actualiser » applique les recettes à tout le serveur. Sert aussi de base à {@link TablesAdminScreen}
 * et à {@link DemontageAdminScreen}.
 */
public class ComposantsAdminScreen extends Screen {
    static final int HEAD = 34, TOAST_MS = 2600, LIGNE = 19;

    record Hit(int x, int y, int w, int h, Runnable action) {}

    /** Un ingrédient en cours de modification. */
    static final class Ing {
        final String item;
        final ItemStack icone;
        int nombre;
        /** Au désassemblage : la chance de récupérer cette pièce, en %. */
        int chance = 100;

        Ing(String item, int nombre) {
            this.item = item;
            this.icone = ItemPicker.stack(item);
            this.nombre = nombre;
        }
    }

    /** Une recette en cours de modification. */
    static final class Fiche {
        final String item;
        final ItemStack icone;
        /** Table de craft qui a cette recette ; null pour la machine à composants. */
        final Atelier.Dossier table;
        int nombre, temps;
        /** Au désassemblage : les chances de réussite, en %. */
        int reussite = 80;
        /** Au désassemblage : la plus petite table qui le démonte. */
        int niveau = Demontage.NIVEAU_MAX;
        /** Au désassemblage : les gestes du mini-jeu et leur nombre ; vide = automatique. */
        final Map<String, Integer> gestes = new HashMap<>();
        final List<Ing> ingredients = new ArrayList<>();
        /** Pour un craft de forge : les seules forges qui le font ; vide = toutes. */
        final Set<String> forges = new TreeSet<>();

        Fiche(Composants.Recette r) {
            this(r, null);
        }

        Fiche(Composants.Recette r, Atelier.Dossier table) {
            this.table = table;
            item = r.item();
            icone = ItemPicker.stack(item);
            nombre = r.nombre();
            temps = r.temps();
            r.ingredients().forEach(i -> ingredients.add(new Ing(i.item(), i.nombre())));
        }

        String nom() {
            return ComposantsAdminScreen.nom(icone, item);
        }

        /** Même objet sur la même table. */
        boolean meme(Fiche o) {
            return item.equals(o.item) && table == o.table;
        }

        Composants.Recette ecrire() {
            return new Composants.Recette(item, nombre, temps, ingredients.stream().map(i -> new Composants.Ingredient(i.item, i.nombre)).toList());
        }
    }

    private final Screen parent;
    final List<Hit> hits = new ArrayList<>();
    final List<Fiche> fiches = new ArrayList<>();
    final ItemPicker picker = new ItemPicker();
    /** Pour les menus qui ont beaucoup d'objets ({@link #champ}). */
    final ModernField recherche = new ModernField(32, "Rechercher un objet", c -> true);
    String pickerTitre = "";
    Fiche f;
    boolean dirty;
    int scroll, listeScroll;
    private int contentH;
    long suppressionAt = -10000;
    private long toastAt = -TOAST_MS, quitterAt = -10000;
    private String toastText = "";
    private final Runnable listener = () -> {
        if (!dirty) reload();
    };

    public ComposantsAdminScreen(Screen parent) {
        this(parent, "Craft Composant");
    }

    ComposantsAdminScreen(Screen parent, String titre) {
        super(Component.literal(titre));
        this.parent = parent;
        recherche.onChange = v -> listeScroll = 0;
    }

    static String nom(ItemStack icone, String item) {
        return icone.isEmpty() ? item + " (introuvable)" : icone.getHoverName().getString();
    }

    // ---- ce que règle l'écran (redéfini par TablesAdminScreen) ----

    List<Runnable> listeners() {
        return Composants.LISTENERS;
    }

    List<Fiche> lire() {
        return Composants.recettes().stream().map(Fiche::new).toList();
    }

    String envoyer() {
        PacketDistributor.sendToServer(new Composants.EditPayload(Composants.write(fiches.stream().map(Fiche::ecrire).toList())));
        return "Composants actualisés pour tout le serveur";
    }

    String vide() {
        return "Aucune pièce à fabriquer.";
    }

    /** Largeur de la colonne de gauche. */
    int liste() {
        return 128;
    }

    /** Recette livrée avec le mod, ou null. */
    Composants.Recette base(Fiche q) {
        return Composants.defaults().stream().filter(r -> r.item().equals(q.item)).findFirst().orElse(null);
    }

    /** Dessiné entre le nom de l'objet et ses réglages ; renvoie le y suivant. */
    int sousLeNom(GuiGraphics g, Fiche q, int x, int y, int w, int mx, int my) {
        return y;
    }

    int maximum() {
        return Composants.MAX_RECETTES;
    }

    /** Le bouton d'ajout, le titre du choix de l'objet, et le refus s'il y est déjà. */
    String[] ajout() {
        return new String[] {"+ Ajouter une pièce", "Pièce à fabriquer", "Cette pièce a déjà une recette"};
    }

    /** Une fenêtre est posée par-dessus le menu : rien d'autre ne réagit. */
    boolean couvert() {
        return picker.open();
    }

    // ----

    @Override
    public void added() {
        super.added();
        if (!dirty) reload();
        if (!listeners().contains(listener)) listeners().add(listener);
    }

    private void reload() {
        Fiche garde = f;
        fiches.clear();
        fiches.addAll(lire());
        f = garde == null ? null : fiches.stream().filter(garde::meme).findFirst().orElse(null);
        if (f == null && !fiches.isEmpty()) f = fiches.get(0);
    }

    private void actualiser() {
        toast(envoyer());
        dirty = false;
    }

    void change(Runnable r) {
        r.run();
        dirty = true;
    }

    // ---- géométrie ----

    int W() {
        return Math.min(width - 16, liste() + 318);
    }

    int H() {
        return Math.min(height - 16, 282);
    }

    int x0() {
        return (width - W()) / 2;
    }

    int y0() {
        return (height - H()) / 2;
    }

    int top() {
        return y0() + HEAD + 2;
    }

    int bottom() {
        return y0() + H() - 4;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        // des changements pas encore envoyés : il faut confirmer
        if (dirty && Util.getMillis() - quitterAt > TOAST_MS) {
            quitterAt = Util.getMillis();
            toast("Pas encore actualisé : recommence pour quitter sans garder");
            return;
        }
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        super.removed();
        listeners().remove(listener);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int realX, int realY, float partialTick) {
        super.render(g, realX, realY, partialTick);
        hits.clear();
        int mx = couvert() ? -1 : realX, my = couvert() ? -1 : realY;
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, mx, my);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        renderListe(g, mx, my);
        g.fill(x0 + liste(), y0 + HEAD, x0 + liste() + 1, y0 + H, 0x18FFFFFF);
        if (f != null) {
            boolean inView = my >= top() && my < bottom();
            g.enableScissor(x0 + liste() + 1, top(), x0 + W, bottom());
            int end = renderFiche(g, x0 + liste() + 10, top() + 6 - scroll, W - liste() - 20, inView ? mx : -1, inView ? my : -1);
            g.disableScissor();
            contentH = end + scroll - top();
            int view = bottom() - top();
            scroll = Math.max(0, Math.min(scroll, contentH - view));
            if (contentH > view) {
                int h = Math.max(12, view * view / contentH), by = top() + (view - h) * scroll / (contentH - view);
                g.fill(x0 + W - 5, by, x0 + W - 3, by + h, 0x50FFFFFF);
            }
        }
        else g.drawString(font, Ui.modern(SystemsScreen.fit(font, vide(), W - liste() - 20)), x0 + liste() + 10, top() + 8, 0xFF8A8E95, false);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        renderToast(g);
        g.pose().popPose();
        if (picker.open()) picker.render(g, font, width, height, realX, realY, pickerTitre);
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Craft"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle(title.getString()), x0 + 33, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 20, bx = x0 + W() - bw - 10, by = y0 + 9;
        pill(g, act, bx, by, bw, 16, SystemsScreen.in(mx, my, bx, by, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        hits.add(new Hit(bx, by, bw, 16, this::actualiser));
    }

    /** Le champ de recherche, avec sa croix pour l'effacer. */
    void champ(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Ui.smoothRound(g, x, y, w, 16, 5, recherche.focused ? 0x30FFFFFF : 0x1AFFFFFF);
        recherche.render(g, font, x + 7, ty(y, 16) + 1, w - 26, Ui.TEXT, false);
        vis(x, y, w, 16, () -> recherche.focused = true);
        if (recherche.value().isEmpty()) return;
        g.drawString(font, Ui.modern("×"), x + w - 12, ty(y, 16), SystemsScreen.in(mx, my, x + w - 17, y, 17, 16) ? Ui.TEXT : 0xFF8E9298, false);
        vis(x + w - 17, y, 17, 16, () -> {
            recherche.setValue("");
            listeScroll = 0;
        });
    }

    private static final Map<String, String> SIMPLES = new HashMap<>();

    /** Sans majuscules ni accents, pour la recherche et l'ordre alphabétique. */
    static String simple(String t) {
        return SIMPLES.computeIfAbsent(t, ComposantsAdminScreen::simplifier);
    }

    static String simplifier(String t) {
        return Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace("œ", "oe").replace("Œ", "oe").toLowerCase(Locale.ROOT).strip();
    }

    void renderListe(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, w = liste() - 12, h = bottom() - top();
        listeScroll = Math.clamp(listeScroll, 0, Math.max(0, fiches.size() * LIGNE + 30 - h));
        int y = top() + 4 - listeScroll;
        g.enableScissor(x0(), top(), x0() + liste(), bottom());
        if (fiches.size() < maximum()) {
            boolean hov = my >= top() && SystemsScreen.in(mx, my, x, y, w, 16);
            pill(g, Ui.modernBold(ajout()[0]), x, y, w, 16, hov ? 0x30FFFFFF : 0x1CFFFFFF, 0xFF9FE3BF);
            vis(x, y, w, 16, this::ajouter);
            y += 20;
        }
        for (Fiche q : fiches) {
            boolean on = f == q, hov = my >= top() && my < bottom() && SystemsScreen.in(mx, my, x, y, w, LIGNE - 1);
            if (on || hov) Ui.smoothRound(g, x, y, w, LIGNE - 1, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
            g.renderItem(q.icone, x + 2, y + 1);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, q.nom(), w - 24)), x + 21, ty(y, LIGNE - 1), on ? Ui.TEXT : 0xFFB4B8BE, false);
            vis(x, y, w, LIGNE - 1, () -> {
                f = q;
                scroll = 0;
                suppressionAt = -10000;
            });
            y += LIGNE;
        }
        g.disableScissor();
    }

    void ajouter() {
        pickerTitre = ajout()[1];
        picker.show(id -> {
            Fiche deja = fiches.stream().filter(q -> q.item.equals(id)).findFirst().orElse(null);
            if (deja == null) {
                deja = new Fiche(new Composants.Recette(id, 1, 10, List.of()));
                fiches.add(0, deja);
                dirty = true;
            } else toast(ajout()[2]);
            f = deja;
            scroll = listeScroll = 0;
        });
    }

    int renderFiche(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Fiche q = f;
        g.renderItem(q.icone, x, y - 2);
        g.drawString(font, Ui.modernBig(SystemsScreen.fit(font, q.nom(), w - 26)), x + 22, y + 1, Ui.TEXT, false);
        y = sousLeNom(g, q, x, y + 20, w, mx, my);
        int half = (w - 8) / 2;
        regle(g, "Temps de travail", q.temps < 60 ? q.temps + " s" : q.temps / 60 + " min " + q.temps % 60 + " s", x, y, half, mx, my,
                d -> q.temps = Math.clamp(q.temps + d, Composants.MIN_TEMPS, Composants.MAX_TEMPS));
        y = regle(g, "Quantité obtenue", String.valueOf(q.nombre), x + half + 8, y, half, mx, my,
                d -> q.nombre = Math.clamp(q.nombre + d, 1, Composants.MAX_NOMBRE)) + 3;
        g.drawString(font, Ui.modernBig("Ingrédients"), x, y, Ui.TEXT, false);
        y += 15;
        if (q.ingredients.isEmpty()) {
            g.drawString(font, Ui.modern("Aucun : l'objet se fabrique gratuitement."), x, y, 0xFF8A8E95, false);
            y += 13;
        }
        for (Ing i : List.copyOf(q.ingredients)) {
            Ui.smoothRound(g, x, y, w, 20, 6, 0x10FFFFFF);
            g.renderItem(i.icone, x + 3, y + 2);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, nom(i.icone, i.item), w - 110)), x + 24, ty(y, 20), Ui.TEXT, false);
            retirer(g, x + w - 17, y + 3, mx, my, () -> q.ingredients.remove(i));
            compteur(g, String.valueOf(i.nombre), x + w - 82, y + 2, 60, mx, my, d -> i.nombre = Math.clamp(i.nombre + d, 1, Composants.MAX_NOMBRE));
            y += 23;
        }
        if (q.ingredients.size() < Composants.MAX_INGREDIENTS) {
            bouton(g, "+ Ajouter un ingrédient", 0xFF9FE3BF, x, y, mx, my, () -> {
                pickerTitre = "Ingrédient : " + q.nom();
                picker.show(id -> {
                    if (q.ingredients.stream().anyMatch(i -> i.item.equals(id))) toast("Déjà dans la recette");
                    else change(() -> q.ingredients.add(new Ing(id, 1)));
                });
            });
            y += 22;
        }
        Composants.Recette base = base(q);
        int bx = x;
        if (base != null) bx += bouton(g, "Recette de base", Ui.TEXT, bx, y, mx, my, () -> change(() -> {
            f = new Fiche(base, q.table);
            fiches.set(fiches.indexOf(q), f);
        })) + 6;
        supprimer(g, q, bx, y, mx, my);
        return y + 22;
    }

    // ---- petits éléments ----

    /** La petite croix rouge d'une ligne. */
    void retirer(GuiGraphics g, int x, int y, int mx, int my, Runnable action) {
        Ui.smoothRound(g, x, y, 14, 14, 4, SystemsScreen.in(mx, my, x, y, 14, 14) ? 0xFFB83A3F : 0x22FFFFFF);
        g.drawString(font, Ui.modern("×"), x + 4, ty(y, 14), 0xFFFFFFFF, false);
        vis(x, y, 14, 14, () -> change(action));
    }

    /** Il faut cliquer deux fois. */
    void supprimer(GuiGraphics g, Fiche q, int x, int y, int mx, int my) {
        boolean sur = Util.getMillis() - suppressionAt < 3000;
        bouton(g, sur ? "Cliquer encore" : "Supprimer", 0xFFF29A8B, x, y, mx, my, () -> {
            if (!sur) {
                suppressionAt = Util.getMillis();
                return;
            }
            suppressionAt = -10000;
            change(() -> fiches.remove(q));
            // reste sur le même objet s'il se fabrique encore ailleurs
            f = fiches.stream().filter(o -> o.item.equals(q.item)).findFirst().orElse(fiches.isEmpty() ? null : fiches.get(0));
        });
    }

    /** Étiquette et « − valeur + » (Maj : par 10) ; renvoie le y suivant. */
    int regle(GuiGraphics g, String label, String valeur, int x, int y, int w, int mx, int my, IntConsumer pas) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w)), x, y, 0xFFB4B8BE, false);
        compteur(g, valeur, x, y + 10, w, mx, my, pas);
        return y + 31;
    }

    void compteur(GuiGraphics g, String valeur, int x, int y, int w, int mx, int my, IntConsumer pas) {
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
    }

    int bouton(GuiGraphics g, String texte, int couleur, int x, int y, int mx, int my, Runnable action) {
        Component c = Ui.modernBold(texte);
        int w = font.width(c) + 20;
        pill(g, c, x, y, w, 16, SystemsScreen.in(mx, my, x, y, w, 16) ? 0x30FFFFFF : 0x1CFFFFFF, couleur);
        vis(x, y, w, 16, action);
        return w;
    }

    /** Zone cliquable, coupée à la partie visible du menu. */
    void vis(int x, int y, int w, int h, Runnable action) {
        int a = Math.max(y, top()), b = Math.min(y + h, bottom());
        if (b > a) hits.add(new Hit(x, a, w, b - a, action));
    }

    static int ty(int y, int h) {
        return y + (h - 8) / 2 - 1;
    }

    void pill(GuiGraphics g, Component text, int x, int y, int w, int h, int bg, int color) {
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), bg);
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty(y, h), color, false);
    }

    void toast(String text) {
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

    // ---- souris et clavier ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        recherche.focused = false;
        if (button != 0) return super.mouseClicked(mx, my, button);
        if (picker.open()) {
            if (picker.click(mx, my)) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            return true;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) continue;
            h.action().run();
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (picker.open()) picker.scroll(scrollY);
        else if (mx < x0() + liste()) listeScroll -= (int) Math.round(scrollY * 18);
        else scroll = Math.max(0, Math.min(Math.max(0, contentH - (bottom() - top())), scroll - (int) Math.round(scrollY * 18)));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        return picker.open() ? picker.key(key) : recherche.keyPressed(key) || super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return picker.open() ? picker.type(c) : recherche.charTyped(c) || super.charTyped(c, modifiers);
    }
}

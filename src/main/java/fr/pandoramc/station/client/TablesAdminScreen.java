package fr.pandoramc.station.client;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import fr.pandoramc.armes.Composants;
import fr.pandoramc.atelier.Atelier;
import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Craft › Tables de craft : les crafts de toutes les tables et des forges au même endroit, rangés par table ou
 * par objet, avec une recherche. Un objet peut se fabriquer sur plusieurs tables, avec une recette propre à chacune : ses tables
 * sont montrées dans la liste et en haut de sa fiche.
 */
final class TablesAdminScreen extends ComposantsAdminScreen {
    private static final int BARRE = 60, LIGNE2 = 28;

    /** Gardés d'une ouverture à l'autre. */
    private static boolean parObjet;
    private static final Set<Dossier> PLIES = EnumSet.noneOf(Dossier.class);

    private final ModernField recherche = new ModernField(32, "Rechercher un objet", c -> true);
    /** Fenêtre « sur quelle table ? » : ce qu'on fait de la table choisie (null = fermée) et celles qui ont déjà l'objet. */
    private Consumer<Dossier> choixTable;
    private Set<Dossier> dejaTables = Set.of();
    private final List<Hit> choix = new ArrayList<>();
    private final List<String> forges = Atelier.forges();
    private Map<String, List<Fiche>> parItem = Map.of();

    TablesAdminScreen(Screen parent) {
        super(parent, "Tables de craft");
        recherche.onChange = v -> listeScroll = 0;
    }

    // ---- recettes ----

    @Override
    List<Runnable> listeners() {
        return Atelier.LISTENERS;
    }

    @Override
    List<Fiche> lire() {
        List<Fiche> out = new ArrayList<>();
        for (Dossier d : Dossier.CRAFTS) for (Composants.Recette r : Atelier.recettes(d)) {
            Fiche q = new Fiche(r, d);
            if (d == Dossier.FORGE) q.forges.addAll(Atelier.reserve(r.item()));
            out.add(q);
        }
        return out;
    }

    /** N'envoie que les tables dont les crafts ont changé. */
    @Override
    String envoyer() {
        for (Dossier d : Dossier.CRAFTS) {
            List<Composants.Recette> l = de(d).stream().map(Fiche::ecrire).toList();
            if (d == Dossier.FORGE) {
                Map<String, Set<String>> reserves = new HashMap<>();
                de(d).forEach(q -> reserves.put(q.item, q.forges));
                if (!l.equals(Atelier.recettes(d)) || de(d).stream().anyMatch(q -> !q.forges.equals(Atelier.reserve(q.item))))
                    PacketDistributor.sendToServer(new Atelier.EditPayload(d.id(), Atelier.writeForge(l, reserves)));
            } else if (!l.equals(Atelier.recettes(d))) PacketDistributor.sendToServer(new Atelier.EditPayload(d.id(), Atelier.ecrire(d, l)));
        }
        return "Crafts actualisés pour tout le serveur";
    }

    @Override
    String vide() {
        return "Aucun craft : ajoute le premier avec « + Ajouter un craft ».";
    }

    @Override
    Composants.Recette base(Fiche q) {
        return Atelier.base(q.table, q.item);
    }

    @Override
    int liste() {
        return 168;
    }

    private List<Fiche> de(Dossier d) {
        return fiches.stream().filter(q -> q.table == d).toList();
    }

    /** Toutes les recettes de cet objet, une par table. */
    private List<Fiche> de(String item) {
        return parItem.getOrDefault(item, List.of());
    }

    /** Refait à chaque image et à chaque ajout : il y a des centaines de crafts, on ne les reparcourt pas pour chaque ligne. */
    private void ranger() {
        parItem = new HashMap<>();
        for (Fiche q : fiches) parItem.computeIfAbsent(q.item, i -> new ArrayList<>()).add(q);
    }

    private static ItemStack icone(Dossier d) {
        return ItemPicker.stack("pandoramc:" + d.bloc);
    }

    /** Sans majuscules ni accents, pour la recherche et l'ordre alphabétique. */
    private static String simple(String t) {
        return SIMPLES.computeIfAbsent(t, TablesAdminScreen::simplifier);
    }

    private static final Map<String, String> SIMPLES = new HashMap<>();

    private static String simplifier(String t) {
        return Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace("œ", "oe").replace("Œ", "oe").toLowerCase(Locale.ROOT).strip();
    }

    /** Trouvé par le nom de l'objet ou celui de sa table. */
    private boolean trouve(Fiche q) {
        if (recherche.value().isBlank()) return true;
        String s = simplifier(recherche.value());
        return simple(q.nom()).contains(s) || simple(q.table.nom).contains(s);
    }

    private void montrer(Fiche q) {
        f = q;
        scroll = 0;
        suppressionAt = -10000;
    }

    // ---- ajouter ----

    /** {@code table} null : on la demande après avoir choisi l'objet. */
    private void ajouter(Dossier table) {
        pickerTitre = table == null ? "Objet à fabriquer" : "Objet à fabriquer : " + table.nom;
        picker.show(id -> {
            if (table != null) ajouter(id, table, null);
            else demander(id, null);
        });
    }

    private void demander(String item, Fiche modele) {
        dejaTables = EnumSet.noneOf(Dossier.class);
        for (Fiche q : de(item)) dejaTables.add(q.table);
        choixTable = d -> ajouter(item, d, modele);
    }

    /** Nouvelle recette, copiée de {@code modele} s'il y en a un ; si la table a déjà l'objet, on montre la sienne. */
    private void ajouter(String item, Dossier d, Fiche modele) {
        Fiche q = de(item).stream().filter(o -> o.table == d).findFirst().orElse(null);
        if (q != null) toast("Cet objet a déjà un craft sur cette table");
        else if (Atelier.ajoutees(d, de(d).stream().map(Fiche::ecrire).toList()) >= Atelier.MAX_CHANGEES) {
            toast("Cette table est pleine : " + Atelier.MAX_CHANGEES + " crafts ajoutés ou changés");
            return;
        } else {
            q = new Fiche(modele == null ? new Composants.Recette(item, 1, 10, List.of()) : modele.ecrire(), d);
            fiches.add(q);
            ranger();
            dirty = true;
        }
        PLIES.remove(d);
        recherche.setValue("");
        montrer(q);
    }

    // ---- colonne de gauche ----

    private int listeTop() {
        return top() + BARRE;
    }

    @Override
    void renderListe(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, w = liste() - 12, y = top() + 3;
        // recherche
        Ui.smoothRound(g, x, y, w, 16, 5, recherche.focused ? 0x30FFFFFF : 0x1AFFFFFF);
        boolean vide = recherche.value().isEmpty();
        recherche.render(g, font, x + 7, ty(y, 16) + 1, w - 26, Ui.TEXT, false);
        vis(x, y, w, 16, () -> recherche.focused = true);
        if (!vide) {
            g.drawString(font, Ui.modern("×"), x + w - 12, ty(y, 16), SystemsScreen.in(mx, my, x + w - 17, y, 17, 16) ? Ui.TEXT : 0xFF8E9298, false);
            vis(x + w - 17, y, 17, 16, () -> {
                recherche.setValue("");
                listeScroll = 0;
            });
        }
        // rangement
        y += 19;
        int half = w / 2;
        Ui.smoothRound(g, x, y, w, 16, 5, 0x14FFFFFF);
        for (int i = 0; i < 2; i++) {
            boolean objet = i == 1, on = parObjet == objet;
            int bx = x + i * half;
            pill(g, Ui.modernBold(objet ? "Par objet" : "Par table"), bx, y, half, 16, on ? 0x38FFFFFF : SystemsScreen.in(mx, my, bx, y, half, 16) ? 0x14FFFFFF : 0, on ? Ui.TEXT : 0xFF9A9EA5);
            vis(bx, y, half, 16, () -> {
                parObjet = objet;
                listeScroll = 0;
            });
        }
        y += 19;
        pill(g, Ui.modernBold("+ Ajouter un craft"), x, y, w, 16, SystemsScreen.in(mx, my, x, y, w, 16) ? 0x30FFFFFF : 0x1CFFFFFF, 0xFF9FE3BF);
        vis(x, y, w, 16, () -> ajouter((Dossier) null));

        int debut = listeTop(), h = bottom() - debut;
        g.enableScissor(x0(), debut, x0() + liste(), bottom());
        boolean dedans = my >= debut && my < bottom();
        int fin = parObjet ? objets(g, x, debut - listeScroll, w, dedans ? mx : -1, my) : tables(g, x, debut - listeScroll, w, dedans ? mx : -1, my);
        g.disableScissor();
        int total = fin + listeScroll - debut;
        listeScroll = Math.clamp(listeScroll, 0, Math.max(0, total - h));
        if (total > h) {
            int b = Math.max(12, h * h / total), by = debut + (h - b) * listeScroll / (total - h);
            g.fill(x0() + liste() - 4, by, x0() + liste() - 2, by + b, 0x50FFFFFF);
        }
    }

    /** Zone cliquable de la liste, coupée sous la barre de recherche. */
    private void clic(int x, int y, int w, int h, Runnable action) {
        int a = Math.max(y, listeTop());
        if (y + h > a) vis(x, a, w, y + h - a, action);
    }

    private int tables(GuiGraphics g, int x, int y, int w, int mx, int my) {
        boolean cherche = !recherche.value().isBlank(), rien = true;
        for (Dossier d : Dossier.CRAFTS) {
            List<Fiche> l = de(d).stream().filter(this::trouve).toList();
            if (cherche && l.isEmpty()) continue;
            rien = false;
            boolean ouvert = cherche || !PLIES.contains(d), plus = SystemsScreen.in(mx, my, x + w - 17, y + 1, 15, 15);
            Ui.smoothRound(g, x, y, w, 17, 5, !plus && SystemsScreen.in(mx, my, x, y, w, 17) ? 0x26FFFFFF : 0x12FFFFFF);
            mini(g, icone(d), x + 4, y + 2, 13);
            String n = l.isEmpty() ? "" : " " + l.size();
            int nw = font.width(Ui.modern(n));
            Component nom = Ui.modernBold(SystemsScreen.fit(font, d.nom, w - 44 - nw));
            g.drawString(font, nom, x + 21, ty(y, 17), ouvert || l.isEmpty() ? Ui.TEXT : 0xFFB4B8BE, false);
            g.drawString(font, Ui.modern(n), x + 22 + font.width(nom), ty(y, 17), 0xFF8E9298, false);
            clic(x, y, w, 17, () -> {
                if (!PLIES.remove(d)) PLIES.add(d);
            });
            g.drawString(font, Ui.modernBold("+"), x + w - 12, ty(y, 17), plus ? 0xFFFFFFFF : 0xFF9FE3BF, false);
            clic(x + w - 17, y, 17, 17, () -> ajouter(d));
            y += 19;
            if (!ouvert) continue;
            for (Fiche q : l) {
                // les autres tables où l'objet se fabrique aussi
                List<Dossier> autres = de(q.item).stream().map(o -> o.table).filter(t -> t != d).toList();
                y = ligne(g, q, autres.isEmpty() ? seulement(q) : "aussi : " + noms(autres), autres, f == q, x + 6, y, w - 6, mx, my);
            }
            y += 3;
        }
        if (rien) rien(g, x, y, w);
        return y;
    }

    private int objets(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Map<String, Fiche> l = new LinkedHashMap<>();
        fiches.stream().filter(this::trouve).sorted(Comparator.comparing((Fiche q) -> simple(q.nom()))).forEach(q -> l.putIfAbsent(q.item, q));
        for (Fiche q : l.values()) {
            boolean on = f != null && f.item.equals(q.item);
            List<Dossier> tables = de(q.item).stream().map(o -> o.table).toList();
            y = ligne(g, on ? f : q, tables.size() == 1 ? seulement(q).isEmpty() ? tables.get(0).nom : seulement(q) : tables.size() + " tables : " + noms(tables), tables, on, x, y, w, mx, my);
        }
        if (l.isEmpty()) rien(g, x, y, w);
        return y;
    }

    private void rien(GuiGraphics g, int x, int y, int w) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, recherche.value().isBlank() ? "Aucun craft" : "Rien ne correspond", w - 8)), x + 4, y + 5, 0xFF8A8E95, false);
    }

    /** Les forges d'un craft réservé à certaines : « Forge en briques », « 2 forges sur 3 » ; vide s'il se fait partout. */
    private String seulement(Fiche q) {
        if (q.forges.isEmpty()) return "";
        return q.forges.size() == 1 ? ItemPicker.stack(q.forges.iterator().next()).getHoverName().getString() : q.forges.size() + " forges sur " + forges.size();
    }

    /** Noms courts, pour tenir sur une ligne : « Couture, Mécanicien ». */
    private static String noms(List<Dossier> l) {
        return String.join(", ", l.stream().map(d -> {
            String n = d.nom.replaceFirst("^(Table|Établi) (de |à |d')", "");
            return n.substring(0, 1).toUpperCase(Locale.ROOT) + n.substring(1);
        }).toList());
    }

    /** Une ligne : l'objet, et dessous {@code sous} s'il y a quelque chose à dire de ses tables (en vert s'il y en a plusieurs). Renvoie le y suivant. */
    private int ligne(GuiGraphics g, Fiche q, String sous, List<Dossier> tables, boolean on, int x, int y, int w, int mx, int my) {
        int h = sous.isEmpty() ? LIGNE : LIGNE2;
        // hors de la liste visible : rien à dessiner
        if (y + h < listeTop() || y > bottom()) return y + h;
        boolean hov = SystemsScreen.in(mx, my, x, y, w, h - 1);
        if (on || hov) Ui.smoothRound(g, x, y, w, h - 1, 5, on ? 0x34FFFFFF : 0x18FFFFFF);
        g.renderItem(q.icone, x + 2, y + (h - 17) / 2);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, q.nom(), w - 24)), x + 21, sous.isEmpty() ? ty(y, h - 1) : y + 4, on ? Ui.TEXT : 0xFFC8CBD0, false);
        if (!sous.isEmpty()) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, sous, w - 24)), x + 21, y + 15, de(q.item).size() > 1 ? 0xFF86CFA6 : 0xFF858A91, false);
            // trop long pour la ligne : la liste complète au survol
            if (hov && font.width(Ui.modern(sous)) > w - 24) bulle = tables;
        }
        clic(x, y, w, h - 1, () -> montrer(q));
        return y + h;
    }

    private List<Dossier> bulle = List.of();

    private static void mini(GuiGraphics g, ItemStack s, int x, int y, int taille) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(taille / 16F, taille / 16F, 1);
        g.renderItem(s, 0, 0);
        g.pose().popPose();
    }

    // ---- fiche ----

    /** « Se fabrique sur » : une pastille par table, un clic montre sa recette ; puis « + » pour une table de plus. */
    @Override
    int sousLeNom(GuiGraphics g, Fiche q, int x, int y, int w, int mx, int my) {
        List<Fiche> l = de(q.item);
        g.drawString(font, Ui.modern(l.size() > 1 ? "Se fabrique sur " + l.size() + " tables, chacune avec sa recette" : "Se fabrique sur"), x, y, 0xFFB4B8BE, false);
        y += 11;
        int cx = x;
        for (Fiche o : l) {
            Component c = Ui.modernBold(o.table.nom);
            int cw = font.width(c) + 26;
            if (cx > x && cx + cw > x + w) {
                cx = x;
                y += 19;
            }
            boolean on = o == q;
            Ui.smoothRound(g, cx, y, cw, 16, 5, on ? 0x805FA97C : SystemsScreen.in(mx, my, cx, y, cw, 16) ? 0x30FFFFFF : 0x18FFFFFF);
            mini(g, icone(o.table), cx + 4, y + 2, 12);
            g.drawString(font, c, cx + 19, ty(y, 16), on ? 0xFFFFFFFF : 0xFFB4B8BE, false);
            vis(cx, y, cw, 16, () -> montrer(o));
            cx += cw + 4;
        }
        if (l.size() < Dossier.CRAFTS.size()) {
            String t = "+ Autre table";
            int cw = font.width(Ui.modernBold(t)) + 20;
            if (cx > x && cx + cw > x + w) {
                cx = x;
                y += 19;
            }
            bouton(g, t, 0xFF9FE3BF, cx, y, mx, my, () -> demander(q.item, q));
        }
        y += 20;
        if (q.table == Dossier.FORGE && forges.size() > 1) y = forges(g, q, x, y + 2, w, mx, my);
        if (Composants.recettes().stream().anyMatch(r -> r.item().equals(q.item))) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Aussi fabriqué à la machine à composants.", w)), x, y, 0xFF8A8E95, false);
            y += 12;
        }
        return y + 3;
    }

    /** Les modèles de forge, chacun avec sa case : un clic autorise ou retire le craft sur celui-ci. */
    private int forges(GuiGraphics g, Fiche q, int x, int y, int w, int mx, int my) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, q.forges.isEmpty() ? "Possible sur toutes les forges" : "Possible seulement sur les forges cochées", w)), x, y, 0xFFB4B8BE, false);
        y += 11;
        for (String id : forges) {
            boolean on = q.forges.isEmpty() || q.forges.contains(id), hov = SystemsScreen.in(mx, my, x, y, w, 17);
            Ui.smoothRound(g, x, y, w, 17, 5, hov ? 0x26FFFFFF : 0x10FFFFFF);
            Ui.smoothRound(g, x + 4, y + 3, 11, 11, 3, on ? 0xFF5FA97C : 0x30FFFFFF);
            if (on) g.drawString(font, "✔", x + 6, y + 5, 0xFFFFFFFF, false);
            ItemStack s = ItemPicker.stack(id);
            mini(g, s, x + 20, y + 2, 13);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, s.getHoverName().getString(), w - 42)), x + 38, ty(y, 17), on ? Ui.TEXT : 0xFF8E9298, false);
            vis(x, y, w, 17, () -> cocher(q, id, on));
            y += 19;
        }
        return y + 3;
    }

    private void cocher(Fiche q, String id, boolean on) {
        if (on && q.forges.size() == 1) {
            toast("Garde au moins une forge");
            return;
        }
        change(() -> {
            if (q.forges.isEmpty()) q.forges.addAll(forges);
            if (on) q.forges.remove(id);
            else q.forges.add(id);
            // toutes cochées : plus de réserve, une forge ajoutée au jeu plus tard l'aura aussi
            if (q.forges.size() == forges.size()) q.forges.clear();
        });
    }

    // ---- fenêtre « sur quelle table ? » ----

    @Override
    boolean couvert() {
        return super.couvert() || choixTable != null;
    }

    @Override
    public void render(GuiGraphics g, int realX, int realY, float partialTick) {
        bulle = List.of();
        ranger();
        super.render(g, realX, realY, partialTick);
        if (!bulle.isEmpty() && !couvert())
            g.renderComponentTooltip(font, bulle.stream().map(d -> Ui.modern(d.nom)).toList(), realX, realY);
        choix.clear();
        if (choixTable == null) return;
        int n = Dossier.CRAFTS.size(), w = Math.min(width - 24, 300), cw = (w - 22) / 2, h = 34 + (n + 1) / 2 * 25, x = (width - w) / 2, y = (height - h) / 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(0, 0, width, height, 0x80000000);
        Ui.smoothRound(g, x, y, w, h, 8, 0xF61B1D22);
        g.drawString(font, Ui.modernBig("Sur quelle table ?"), x + 9, y + 9, Ui.TEXT, false);
        for (Dossier d : Dossier.CRAFTS) {
            int i = d.ordinal(), cx = x + 8 + i % 2 * (cw + 6), cy = y + 28 + i / 2 * 25;
            boolean deja = dejaTables.contains(d);
            Ui.smoothRound(g, cx, cy, cw, 22, 6, !deja && SystemsScreen.in(realX, realY, cx, cy, cw, 22) ? 0x34FFFFFF : deja ? 0x0AFFFFFF : 0x18FFFFFF);
            g.renderItem(icone(d), cx + 4, cy + 3);
            Component c = Ui.modern(deja ? "déjà" : "");
            g.drawString(font, c, cx + cw - 6 - font.width(c), ty(cy, 22), 0xFF7E8289, false);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, d.nom, cw - 34 - font.width(c))), cx + 25, ty(cy, 22), deja ? 0xFF7E8289 : Ui.TEXT, false);
            Consumer<Dossier> suite = choixTable;
            choix.add(new Hit(cx, cy, cw, 22, () -> {
                choixTable = null;
                suite.accept(d);
            }));
        }
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (choixTable == null || button != 0) {
            recherche.focused = false;
            return super.mouseClicked(mx, my, button);
        }
        Hit h = choix.stream().filter(c -> SystemsScreen.in(mx, my, c.x(), c.y(), c.w(), c.h())).findFirst().orElse(null);
        if (h == null) choixTable = null;
        else h.action().run();
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        return choixTable != null || super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (choixTable != null) {
            if (key == 256) choixTable = null;
            return true;
        }
        return !picker.open() && recherche.keyPressed(key) || super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return !couvert() && recherche.charTyped(c) || super.charTyped(c, modifiers);
    }
}

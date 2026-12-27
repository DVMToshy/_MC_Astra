package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.mob.Marques;
import fr.pandoramc.outfit.Degat;
import fr.pandoramc.outfit.Outfits;
import fr.pandoramc.outfit.Protection;
import fr.pandoramc.outfit.Tenues;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Menu Systèmes › Vêtements : dossiers des pièces et protection par type de dégâts, type de dégâts des armes et des monstres.
 * Rien ne change pour les joueurs avant « Actualiser », qui n'envoie que les valeurs modifiées.
 */
public class VetementsScreen extends Screen {
    private static final int HEAD = 34, GAUCHE = 118, FICHE = 178, CASE = 24, LIGNE = 17, TOAST_MS = 2600;
    private static final String[] ONGLETS = {"Équipement", "Armes", "Monstres", "Général"};
    private static final int EQUIPEMENT = 0, ARMES = 1, MONSTRES = 2, GENERAL = 3;
    /** Dossier « tout », et dossier d'information des armes à feu. */
    private static final String TOUT = "", FEU = "#feu";

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, ItemStack> icones = new HashMap<>();
    private final List<String> armes = new ArrayList<>();
    private final ItemPicker picker = new ItemPicker();
    private final ModernField recherche = new ModernField(32, "Rechercher", c -> true);
    private final ModernField nomDossier = new ModernField(30, "Nom du dossier", c -> true);

    // Changements pas encore envoyés.
    private final Map<String, Tenues.Stats> stats = new LinkedHashMap<>();
    private final Map<String, String> rangees = new LinkedHashMap<>(), dossiers = new LinkedHashMap<>();
    private final Map<String, Degat> typesArmes = new LinkedHashMap<>(), typesMonstres = new LinkedHashMap<>();
    private @Nullable Boolean actif;
    private @Nullable Integer force;

    private int onglet = EQUIPEMENT;
    private String dossier = "gilets_balles";
    /** Pièces choisies : les réglages de la fiche valent pour toutes. */
    private final Set<String> choix = new LinkedHashSet<>();
    private int gaucheScroll, scroll, ficheScroll, gaucheMax, scrollMax, ficheMax;
    private boolean listeDossiers;
    /** Hauteur d'un réglage : serrée quand la fenêtre est petite. */
    private int pas = 23;
    /** Barre en train d'être tirée. */
    private @Nullable Hit barre;
    private java.util.function.IntConsumer tirer = v -> {};
    /** Pièce prise à la souris, pour la glisser dans un dossier. */
    private String prise = "";
    private double priseX, priseY;
    private boolean glisse;
    private long toastAt = -TOAST_MS;
    private String toastText = "";

    public VetementsScreen(Screen parent) {
        super(Component.literal("Vêtements"));
        this.parent = parent;
        recherche.onChange = v -> scroll = 0;
        nomDossier.onChange = v -> {
            if (!v.isBlank()) dossiers.put(dossier, v.strip());
        };
        nomDossier.onEnter = () -> nomDossier.focused = false;
        listerArmes();
        ouvrir(dossier);
    }

    @Override
    public void added() {
        Tenues.listener = this::listerArmes;
    }

    @Override
    public void removed() {
        Tenues.listener = () -> {};
    }

    /** Armes du mod d'abord, puis celles de Minecraft et des autres mods. */
    private void listerArmes() {
        List<String> mod = new ArrayList<>(), autres = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack stack = new ItemStack(item);
            ResourceLocation cle = BuiltInRegistries.ITEM.getKey(item);
            if (Tacz.loaded() && TaczGuns.isGun(stack)) continue;
            if (Degat.deBase(stack) == null && !Tenues.armes().containsKey(cle.toString()) && typesArmes.get(cle.toString()) == null) continue;
            (cle.getNamespace().equals(PandoraMC.MODID) ? mod : autres).add(cle.toString());
        }
        armes.clear();
        armes.addAll(mod);
        armes.addAll(autres);
    }

    // ---- valeurs affichées : changements en cours, sinon celles du serveur ----

    private Tenues.Stats stats(String id) {
        Tenues.Stats s = stats.get(id);
        return s != null ? s : Tenues.stats(Tenues.pieces().get(id));
    }

    private Map<String, String> tousDossiers() {
        Map<String, String> out = Tenues.dossiers();
        dossiers.forEach((id, nom) -> {
            if (nom.isEmpty() && !Tenues.deDepart(id)) out.remove(id);
            else out.put(id, nom);
        });
        return out;
    }

    private String rangee(String id, Map<String, String> tous) {
        String d = rangees.getOrDefault(id, Tenues.dossier(id));
        return tous.containsKey(d) ? d : Tenues.pieces().get(id).dossier();
    }

    private Degat typeArme(String id) {
        Degat d = typesArmes.get(id);
        if (d == null) d = Tenues.armes().get(id);
        if (d == null) d = Degat.deBase(icone(id));
        return d == null ? Degat.CONTONDANT : d;
    }

    private Degat typeMonstre(Marques.Ligne l) {
        Degat d = typesMonstres.get(l.cle());
        return d != null ? d : Tenues.monstre(l);
    }

    private ItemStack icone(String id) {
        return icones.computeIfAbsent(id, k -> ItemPicker.stack(k.indexOf(':') < 0 ? PandoraMC.MODID + ":" + k : k));
    }

    private boolean trouve(String nom) {
        return nom.toLowerCase(Locale.ROOT).contains(recherche.value().toLowerCase(Locale.ROOT).strip());
    }

    private List<String> visibles(Map<String, String> tous) {
        List<String> out = new ArrayList<>();
        for (String id : Tenues.pieces().keySet()) {
            if ((dossier.equals(TOUT) || dossier.equals(rangee(id, tous))) && trouve(icone(id).getHoverName().getString())) out.add(id);
        }
        return out;
    }

    private int changements() {
        Set<String> pieces = new LinkedHashSet<>(stats.keySet());
        pieces.addAll(rangees.keySet());
        return pieces.size() + dossiers.size() + typesArmes.size() + typesMonstres.size() + (actif != null ? 1 : 0) + (force != null ? 1 : 0);
    }

    private void actualiser() {
        int n = changements();
        if (n == 0) {
            toast("Rien à actualiser");
            return;
        }
        JsonObject o = new JsonObject(), s = new JsonObject(), r = new JsonObject(), d = new JsonObject(), a = new JsonObject(), m = new JsonObject();
        stats.forEach((id, v) -> {
            JsonObject x = new JsonObject();
            x.addProperty("armure", v.armure());
            for (Degat t : Degat.values()) x.addProperty(t.cle(), v.arrete(t));
            s.add(id, v.equals(Tenues.pieces().get(id).base()) ? JsonNull.INSTANCE : x);
        });
        dossiers.forEach(d::addProperty);
        rangees.forEach(r::addProperty);
        typesArmes.forEach((id, t) -> a.addProperty(id, t.cle()));
        typesMonstres.forEach((id, t) -> m.addProperty(id, t.cle()));
        // Les dossiers avant ce qu'on y range.
        o.add("dossiers", d);
        o.add("armes", a);
        o.add("monstres", m);
        if (actif != null) o.addProperty("actif", actif);
        if (force != null) o.addProperty("force", force);
        Tenues.envoyer(o);
        JsonObject suite = new JsonObject();
        suite.add("stats", s);
        suite.add("rangees", r);
        Tenues.envoyer(suite);
        stats.clear();
        rangees.clear();
        dossiers.clear();
        typesArmes.clear();
        typesMonstres.clear();
        actif = null;
        force = null;
        toast(n + (n > 1 ? " changements appliqués" : " changement appliqué") + " à tout le serveur");
    }

    // ---- actions ----

    private void ouvrir(String id) {
        dossier = id;
        scroll = 0;
        nomDossier.focused = false;
        nomDossier.setValue(tousDossiers().getOrDefault(id, ""));
        if (onglet == EQUIPEMENT && choix.isEmpty()) visibles(tousDossiers()).stream().findFirst().ifPresent(choix::add);
    }

    private void onglet(int n) {
        onglet = n;
        gaucheScroll = scroll = 0;
        recherche.setValue("");
        ouvrir(n == EQUIPEMENT ? "gilets_balles" : TOUT);
    }

    private void nouveauDossier() {
        Map<String, String> tous = tousDossiers();
        int n = 1;
        while (tous.containsKey("jeu_" + n) || dossiers.containsKey("jeu_" + n) || Tenues.dossiers().containsKey("jeu_" + n)) n++;
        dossiers.put("jeu_" + n, "Nouveau dossier");
        ouvrir("jeu_" + n);
        nomDossier.setValue("");
        nomDossier.focused = true;
        gaucheScroll = Integer.MAX_VALUE;
    }

    private void supprimerDossier() {
        String nom = tousDossiers().get(dossier);
        rangees.values().removeIf(dossier::equals);
        if (Tenues.dossiers().containsKey(dossier)) dossiers.put(dossier, "");
        else dossiers.remove(dossier);
        toast("« " + nom + " » supprimé : ses pièces retournent à leur place");
        ouvrir(TOUT);
    }

    private void ranger(Set<String> pieces, String vers) {
        for (String id : pieces) {
            if (vers.equals(Tenues.dossier(id))) rangees.remove(id);
            else rangees.put(id, vers);
        }
        toast((pieces.size() > 1 ? pieces.size() + " pièces rangées" : "Pièce rangée") + " dans « " + tousDossiers().get(vers) + " »");
    }

    private void changer(Function<Tenues.Stats, Tenues.Stats> f) {
        for (String id : choix) {
            Tenues.Stats s = f.apply(stats(id));
            if (s.equals(Tenues.stats(Tenues.pieces().get(id)))) stats.remove(id);
            else stats.put(id, s);
        }
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 12, 600);
    }

    private int H() {
        return Math.min(height - 12, 310);
    }

    private int x0() {
        return (width - W()) / 2;
    }

    private int y0() {
        return (height - H()) / 2;
    }

    private int top() {
        return y0() + HEAD + 1;
    }

    private int bottom() {
        return y0() + H() - 4;
    }

    /** Haut de la liste du milieu, sous le nom du dossier et la recherche. */
    private int topListe() {
        return top() + 24;
    }

    private int xFiche() {
        return x0() + W() - FICHE;
    }

    /** Droite de la liste du milieu. */
    private int finListe() {
        return onglet == EQUIPEMENT ? xFiche() : x0() + W();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int realX, int realY, float partialTick) {
        super.render(g, realX, realY, partialTick);
        hits.clear();
        int mx = picker.open() ? -1 : realX, my = picker.open() ? -1 : realY;
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE8141619);
        entete(g, mx, my);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        if (onglet == GENERAL) {
            general(g, x0 + 14, top() + 10, Math.min(300, W - 28), mx, my);
        } else {
            g.fill(x0 + GAUCHE, y0 + HEAD, x0 + GAUCHE + 1, y0 + H, 0x18FFFFFF);
            gauche(g, mx, my);
            barreListe(g, mx, my);
            if (onglet == EQUIPEMENT) {
                g.fill(xFiche(), y0 + HEAD, xFiche() + 1, y0 + H, 0x18FFFFFF);
                String survol = grille(g, mx, my);
                fiche(g, mx, my);
                if (listeDossiers) choisirDossier(g, mx, my);
                if (glisse) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 300);
                    g.renderItem(icone(prise), realX - 8, realY - 8);
                    g.pose().popPose();
                } else if (survol != null && !listeDossiers) {
                    g.renderTooltip(font, icone(survol).getHoverName(), realX, realY);
                }
            } else {
                lignes(g, mx, my);
            }
        }
        renderToast(g);
        if (picker.open()) picker.render(g, font, width, height, realX, realY, "Ajouter une arme");
    }

    private void entete(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Vêtements"), x0 + 33, y0 + 17, Ui.TEXT, false);
        int n = changements();
        Component act = Ui.modernBold(n == 0 ? "Actualiser" : "Actualiser (" + n + ")");
        int bw = font.width(act) + 20, bx = x0 + W() - bw - 10, by = y0 + 9;
        pill(g, act, bx, by, bw, 16, n == 0 ? 0x24FFFFFF : SystemsScreen.in(mx, my, bx, by, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, n == 0 ? 0xFFB4B8BE : 0xFFFFFFFF);
        hits.add(new Hit(bx, by, bw, 16, this::actualiser));
        int x = x0 + GAUCHE + 8;
        for (int i = 0; i < ONGLETS.length; i++) {
            int k = i;
            Component c = Ui.modernBold(ONGLETS[i]);
            int w = font.width(c) + 14;
            boolean on = onglet == i, h = SystemsScreen.in(mx, my, x, by, w, 16);
            pill(g, c, x, by, w, 16, on ? 0xFFE6E6E6 : h ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : 0xFFB4B8BE);
            hits.add(new Hit(x, by, w, 16, () -> onglet(k)));
            x += w + 4;
        }
    }

    /** À gauche : les dossiers avec leur nombre de pièces, ou les types de dégâts pour les armes et les monstres. */
    private void gauche(GuiGraphics g, int mx, int my) {
        Map<String, String> lignes = new LinkedHashMap<>();
        Map<String, Integer> nombres = new HashMap<>();
        lignes.put(TOUT, onglet == EQUIPEMENT ? "Tout" : onglet == ARMES ? "Toutes les armes" : "Tous les monstres");
        if (onglet == EQUIPEMENT) {
            Map<String, String> tous = tousDossiers();
            lignes.putAll(tous);
            for (String id : Tenues.pieces().keySet()) nombres.merge(rangee(id, tous), 1, Integer::sum);
            nombres.put(TOUT, Tenues.pieces().size());
        } else {
            for (Degat d : Degat.COUPS) lignes.put(d.cle(), d.attaque);
            if (onglet == ARMES) {
                lignes.put(FEU, "Armes à feu");
                for (String id : armes) nombres.merge(typeArme(id).cle(), 1, Integer::sum);
                nombres.put(TOUT, armes.size());
            } else {
                for (Marques.Ligne l : Marques.LIGNES) nombres.merge(typeMonstre(l).cle(), 1, Integer::sum);
                nombres.put(TOUT, Marques.LIGNES.size());
            }
        }
        boolean ajout = onglet != MONSTRES;
        int x = x0() + 6, w = GAUCHE - 12, bas = bottom() - (ajout ? 21 : 0), h = bas - top();
        gaucheMax = Math.max(0, lignes.size() * LIGNE + 6 - h);
        gaucheScroll = Math.clamp(gaucheScroll, 0, gaucheMax);
        int y = top() + 4 - gaucheScroll;
        g.enableScissor(x0(), top(), x0() + GAUCHE, bas);
        for (Map.Entry<String, String> e : lignes.entrySet()) {
            String id = e.getKey();
            boolean on = dossier.equals(id), dedans = my >= top() && my < bas && SystemsScreen.in(mx, my, x, y, w, LIGNE - 1);
            boolean depot = glisse && dedans && !id.equals(TOUT);
            if (on || dedans) Ui.smoothRound(g, x, y, w, LIGNE - 1, 5, depot ? 0xFF30A55E : on ? 0x34FFFFFF : 0x18FFFFFF);
            String n = id.equals(FEU) ? "" : String.valueOf(nombres.getOrDefault(id, 0));
            int nw = font.width(Ui.modern(n));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, e.getValue(), w - nw - 14)), x + 6, ty(y, LIGNE - 1), on || depot ? Ui.TEXT : 0xFFB4B8BE, false);
            g.drawString(font, Ui.modern(n), x + w - nw - 5, ty(y, LIGNE - 1), 0xFF7E828A, false);
            zone(x, y, w, LIGNE - 1, top(), bas, () -> {
                choix.clear();
                ouvrir(id);
            });
            y += LIGNE;
        }
        g.disableScissor();
        if (ajout) {
            boolean dedans = SystemsScreen.in(mx, my, x, bas + 3, w, 16);
            pill(g, Ui.modernBold(onglet == EQUIPEMENT ? "+ Dossier" : "+ Arme"), x, bas + 3, w, 16, dedans ? 0x30FFFFFF : 0x1CFFFFFF, 0xFF9FE3BF);
            hits.add(new Hit(x, bas + 3, w, 16, onglet == EQUIPEMENT ? this::nouveauDossier : () -> picker.show(id -> {
                typesArmes.put(id, typeArme(id));
                listerArmes();
                ouvrir(TOUT);
                recherche.setValue(icone(id).getHoverName().getString());
            })));
        }
    }

    /** Au-dessus de la liste : nom du dossier (cliquer pour le changer) et recherche. */
    private void barreListe(GuiGraphics g, int mx, int my) {
        int x = x0() + GAUCHE + 8, y = top() + 4, fin = finListe() - 8, rw = Math.min(100, (fin - x) / 2);
        boolean nomme = onglet == EQUIPEMENT && !dossier.equals(TOUT);
        int nw = fin - x - rw - 6;
        if (nomme) {
            boolean creee = !Tenues.deDepart(dossier);
            if (creee) {
                int bx = x + nw - 16;
                Ui.smoothRound(g, bx, y, 16, 16, 5, SystemsScreen.in(mx, my, bx, y, 16, 16) ? 0xFFB83A3F : 0x22FFFFFF);
                g.drawString(font, Ui.modern("×"), bx + 5, ty(y, 16), 0xFFFFFFFF, false);
                hits.add(new Hit(bx, y, 16, 16, this::supprimerDossier));
                nw -= 20;
            }
            boolean h = SystemsScreen.in(mx, my, x, y, nw, 16);
            if (h || nomDossier.focused) Ui.smoothRound(g, x, y, nw, 16, 5, nomDossier.focused ? 0x2AFFFFFF : 0x16FFFFFF);
            nomDossier.render(g, font, x + 5, ty(y, 16) - 1, nw - 10, Ui.TEXT, true);
            hits.add(new Hit(x, y, nw, 16, () -> {
                nomDossier.focused = true;
                recherche.focused = false;
            }));
        } else {
            String t = dossier.equals(TOUT) ? onglet == EQUIPEMENT ? "Tout" : onglet == ARMES ? "Toutes les armes" : "Tous les monstres"
                    : dossier.equals(FEU) ? "Armes à feu" : Degat.par(dossier).attaque;
            g.drawString(font, Ui.modernBig(t), x, ty(y, 16) - 1, Ui.TEXT, false);
        }
        int rx = fin - rw;
        Ui.smoothRound(g, rx, y, rw, 16, 5, recherche.focused ? 0x2AFFFFFF : 0x16FFFFFF);
        recherche.render(g, font, rx + 6, ty(y, 16), rw - 12, Ui.TEXT, false);
        hits.add(new Hit(rx, y, rw, 16, () -> {
            recherche.focused = true;
            nomDossier.focused = false;
        }));
    }

    /** Pièces du dossier ; renvoie celle sous la souris. */
    private @Nullable String grille(GuiGraphics g, int mx, int my) {
        List<String> liste = visibles(tousDossiers());
        int x = x0() + GAUCHE + 8, haut = topListe(), bas = bottom() - 21, w = xFiche() - 8 - x, cols = Math.max(1, w / CASE);
        x += (w - cols * CASE) / 2;
        scrollMax = Math.max(0, (liste.size() + cols - 1) / cols * CASE - (bas - haut));
        scroll = Math.clamp(scroll, 0, scrollMax);
        String survol = null;
        g.enableScissor(x0() + GAUCHE + 1, haut, xFiche(), bas);
        for (int i = scroll / CASE * cols; i < liste.size(); i++) {
            int cx = x + i % cols * CASE, cy = haut + i / cols * CASE - scroll;
            if (cy > bas) break;
            String id = liste.get(i);
            boolean on = choix.contains(id), h = my >= haut && my < bas && SystemsScreen.in(mx, my, cx, cy, CASE, CASE);
            if (h) survol = id;
            Ui.smoothRound(g, cx + 1, cy + 1, CASE - 2, CASE - 2, 5, on ? 0x665AC8FA : h ? 0x26FFFFFF : 0x10FFFFFF);
            g.renderItem(icone(id), cx + 4, cy + 4);
            if (stats.containsKey(id) || rangees.containsKey(id)) Ui.smoothRound(g, cx + CASE - 7, cy + 3, 4, 4, 2, 0xFF7BD88F);
        }
        g.disableScissor();
        if (liste.isEmpty()) g.drawString(font, Ui.modern("Dossier vide : glisse des pièces dessus."), x, haut + 6, 0xFF8A8E95, false);
        ascenseur(g, xFiche() - 4, haut, bas, scroll, scrollMax);
        int bx = x0() + GAUCHE + 8;
        bx += bouton(g, "Tout choisir", bx, bas + 3, mx, my, () -> choix.addAll(liste)) + 6;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Ctrl + clic : plusieurs pièces", xFiche() - bx - 6)), bx, ty(bas + 3, 16), 0xFF7E828A, false);
        return survol;
    }

    /** À droite : dossier et protection des pièces choisies. */
    private void fiche(GuiGraphics g, int mx, int my) {
        int x = xFiche() + 10, w = FICHE - 20, y = top() + 6;
        if (choix.isEmpty()) {
            g.drawString(font, Ui.modern("Clique sur une pièce."), x, y + 4, 0xFF8A8E95, false);
            return;
        }
        String premier = choix.iterator().next();
        Tenues.Stats s = stats(premier);
        Outfits.Piece piece = Tenues.pieces().get(premier);
        g.renderItem(icone(premier), x, y);
        boolean seul = choix.size() == 1;
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, seul ? icone(premier).getHoverName().getString() : choix.size() + " pièces", w - 22)), x + 21, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern(seul ? "Protège : " + Protection.ou(piece) : "Réglées ensemble"), x + 21, y + 10, 0xFF8A8E95, false);
        y += 23;
        // Dossier
        boolean hd = SystemsScreen.in(mx, my, x, y, w, 16);
        Ui.smoothRound(g, x, y, w, 16, 5, hd || listeDossiers ? 0x2AFFFFFF : 0x16FFFFFF);
        Map<String, String> tous = tousDossiers();
        Ui.icon(g, SystemsScreen.icon("dossier"), x + 4, y + 3, 10);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, tous.get(rangee(premier, tous)), w - 34)), x + 18, ty(y, 16), Ui.TEXT, false);
        g.drawString(font, Ui.modern("Changer").copy(), x + w - font.width(Ui.modern("Changer")) - 5, ty(y, 16), 0xFF5AC8FA, false);
        hits.add(new Hit(x, y, w, 16, () -> listeDossiers = !listeDossiers));
        y += 21;
        pas = Math.clamp((bottom() - 18 - y) / 7, 17, 23);
        for (Degat d : Degat.values()) {
            y = reglage(g, d.nom, s.arrete(d) + " %", 0xFF000000 | d.couleur, s.arrete(d) / (float) Tenues.MAX, x, y, w, mx, my,
                    v -> changer(o -> o.avec(d, v)), s.arrete(d), Tenues.MAX);
        }
        int quarts = (int) Math.round(s.armure() * 4);
        y = reglage(g, "Explosions", String.valueOf(quarts / 4D).replace(".0", "").replace('.', ',') + " pts", 0xFFB4B8BE, quarts / 80F, x, y, w, mx, my,
                v -> changer(o -> new Tenues.Stats(v / 4D, o.arrete())), quarts, 80);
        int bw = bouton(g, "Valeurs de base", x, y, mx, my, () -> {
            for (String id : choix) {
                Tenues.Stats base = Tenues.pieces().get(id).base();
                if (base.equals(Tenues.stats(Tenues.pieces().get(id)))) stats.remove(id);
                else stats.put(id, base);
            }
        });
        String niveau = SystemsScreen.fit(font, Protection.niveau(s), w - bw - 4);
        g.drawString(font, Ui.modern(niveau), x + w - font.width(Ui.modern(niveau)), ty(y, 16), 0xFF8A8E95, false);
    }

    /** « Nom   valeur », une barre à tirer, et − / + ; renvoie le y suivant. */
    private int reglage(GuiGraphics g, String nom, String valeur, int couleur, float part, int x, int y, int w, int mx, int my,
                        java.util.function.IntConsumer choisir, int now, int max) {
        g.drawString(font, Ui.modern(nom), x, y, 0xFFD5D8DC, false);
        Component v = Ui.modernBold(valeur);
        g.drawString(font, v, x + w - font.width(v), y, couleur, false);
        int by = y + Math.min(11, pas - 8), bx = x + 16, bw = w - 32;
        for (int c = 0; c < 2; c++) {
            int cx = c == 0 ? x : x + w - 11;
            boolean h = SystemsScreen.in(mx, my, cx - 2, by - 3, 15, 13);
            Ui.smoothRound(g, cx, by - 2, 11, 11, 5, h ? 0x44FFFFFF : 0x22FFFFFF);
            g.fill(cx + 3, by + 3, cx + 8, by + 4, 0xFFE6E8EB);
            if (c == 1) g.fill(cx + 5, by + 1, cx + 6, by + 6, 0xFFE6E8EB);
            int sens = c == 0 ? -1 : 1;
            hits.add(new Hit(cx - 2, by - 3, 15, 13, () -> choisir.accept(Math.clamp(now + sens * (hasShiftDown() ? 10 : 1), 0, max))));
        }
        Ui.smoothRound(g, bx, by + 1, bw, 5, 2, 0x26FFFFFF);
        int plein = Math.round(bw * Math.min(1, part));
        if (plein > 3) Ui.smoothRound(g, bx, by + 1, plein, 5, 2, couleur);
        Ui.smoothRound(g, bx + Math.clamp(plein - 3, 0, bw - 7), by, 7, 7, 3, 0xFFFFFFFF);
        Hit zone = new Hit(bx, by - 3, bw, 13, () -> {});
        hits.add(new Hit(zone.x, zone.y, zone.w, zone.h, () -> {
            barre = zone;
            tirer = p -> choisir.accept(Math.round(p * max / 1000F));
        }));
        return y + pas;
    }

    /** Liste posée sur la fiche : où ranger les pièces choisies. */
    private void choisirDossier(GuiGraphics g, int mx, int my) {
        Map<String, String> tous = tousDossiers();
        int x = xFiche() + 10, w = FICHE - 20, y = top() + 47, h = bottom() - y;
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        Ui.smoothRound(g, x, y, w, h, 6, 0xFF24272D);
        hits.add(new Hit(0, 0, width, height, () -> listeDossiers = false));
        ficheMax = Math.max(0, tous.size() * 15 + 6 - h);
        ficheScroll = Math.clamp(ficheScroll, 0, ficheMax);
        int ly = y + 3 - ficheScroll;
        g.enableScissor(x, y, x + w, y + h);
        for (Map.Entry<String, String> e : tous.entrySet()) {
            boolean dedans = my >= y && my < y + h && SystemsScreen.in(mx, my, x + 3, ly, w - 6, 15);
            if (dedans) Ui.smoothRound(g, x + 3, ly, w - 6, 15, 4, 0x30FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, e.getValue(), w - 18)), x + 9, ty(ly, 15), Ui.TEXT, false);
            zone(x + 3, ly, w - 6, 15, y, y + h, () -> {
                listeDossiers = false;
                ranger(choix, e.getKey());
            });
            ly += 15;
        }
        g.disableScissor();
        g.pose().popPose();
    }

    /** Armes ou monstres : une ligne chacun, avec son type de dégâts. */
    private void lignes(GuiGraphics g, int mx, int my) {
        int x = x0() + GAUCHE + 8, haut = topListe(), bas = bottom(), w = finListe() - 14 - x;
        if (dossier.equals(FEU)) {
            int y = haut + 2;
            for (String l : new String[] {"Tous les tirs des armes à feu comptent comme « Balles ».", "Un coup donné avec l'arme en main compte comme contondant.",
                    "", "La résistance aux balles se règle pièce par pièce", "dans l'onglet Équipement."}) {
                g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, w)), x, y, 0xFFB4B8BE, false);
                y += 12;
            }
            scrollMax = 0;
            return;
        }
        List<Runnable> suite = new ArrayList<>();
        int[] y = {haut - scroll};
        if (onglet == ARMES) {
            for (String id : armes) {
                String nom = icone(id).getHoverName().getString();
                if (!dossier.equals(TOUT) && !dossier.equals(typeArme(id).cle()) || !trouve(nom)) continue;
                suite.add(() -> ligne(g, icone(id), nom, typeArme(id), typesArmes.containsKey(id), x, y[0], w, haut, bas, mx, my, d -> typesArmes.put(id, d)));
            }
        } else {
            for (Marques.Ligne l : Marques.LIGNES) {
                String nom = l.titre().getString().replace(" : morsure", " (gueule)").replace(" : griffe", " (griffes)");
                if (!dossier.equals(TOUT) && !dossier.equals(typeMonstre(l).cle()) || !trouve(nom)) continue;
                suite.add(() -> ligne(g, ItemStack.EMPTY, nom, typeMonstre(l), typesMonstres.containsKey(l.cle()), x, y[0], w, haut, bas, mx, my, d -> typesMonstres.put(l.cle(), d)));
            }
        }
        scrollMax = Math.max(0, suite.size() * 21 + 14 - (bas - haut));
        scroll = Math.clamp(scroll, 0, scrollMax);
        y[0] = haut - scroll;
        g.enableScissor(x0() + GAUCHE + 1, haut, x0() + W(), bas);
        for (Runnable r : suite) {
            if (y[0] > haut - 21 && y[0] < bas) r.run();
            y[0] += 21;
        }
        if (onglet == MONSTRES) g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Un monstre qui tient une arme fait les dégâts de son arme.", w)), x, y[0] + 3, 0xFF7E828A, false);
        g.disableScissor();
        ascenseur(g, x0() + W() - 5, haut, bas, scroll, scrollMax);
    }

    private void ligne(GuiGraphics g, ItemStack icone, String nom, Degat type, boolean change, int x, int y, int w, int haut, int bas, int mx, int my,
                       java.util.function.Consumer<Degat> choisir) {
        Ui.smoothRound(g, x, y, w, 19, 5, 0x10FFFFFF);
        int tx = x + 6;
        if (!icone.isEmpty()) {
            g.renderItem(icone, x + 3, y + 1);
            tx = x + 23;
        }
        int bw = Math.clamp((w - 110) / Degat.COUPS.length - 3, 40, 62), bx = x + w - Degat.COUPS.length * (bw + 3);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, nom, bx - tx - 8)), tx, ty(y, 19), change ? 0xFF9FE3BF : Ui.TEXT, false);
        for (Degat d : Degat.COUPS) {
            boolean on = d == type, h = my >= haut && my < bas && SystemsScreen.in(mx, my, bx, y + 3, bw, 13);
            Component c = (on ? Ui.modernBold(d.attaque) : Ui.modern(d.attaque));
            pill(g, c, bx, y + 3, bw, 13, on ? 0xFF000000 | d.couleur : h ? 0x30FFFFFF : 0x16FFFFFF, on ? 0xFF111111 : 0xFF9A9EA6);
            zone(bx, y + 3, bw, 13, haut, bas, () -> choisir.accept(d));
            bx += bw + 3;
        }
    }

    private void general(GuiGraphics g, int x, int y, int w, int mx, int my) {
        boolean oui = actif != null ? actif : Tenues.actif();
        int f = force != null ? force : Tenues.force();
        g.drawString(font, Ui.modernBig("Protection des vêtements"), x, y, Ui.TEXT, false);
        y += 17;
        Ui.smoothRound(g, x, y, w, 16, 5, SystemsScreen.in(mx, my, x, y, w, 16) ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modern("Les vêtements protègent"), x + 6, ty(y, 16), Ui.TEXT, false);
        pill(g, Ui.modernBold(oui ? "Oui" : "Non"), x + w - 33, y + 2, 30, 12, oui ? 0xFF30A55E : 0x30FFFFFF, 0xFFFFFFFF);
        hits.add(new Hit(x, y, w, 16, () -> actif = !oui));
        y += 24;
        pas = 23;
        y = reglage(g, "Efficacité de tous les vêtements", f + " %", 0xFF5AC8FA, f / 200F, x, y, w, mx, my, v -> force = v, f, 200) + 6;
        for (String l : new String[] {"100 % : les valeurs de chaque pièce telles quelles.", "50 % : tout protège deux fois moins.", "",
                "Une pièce protège seulement la partie du corps qu'elle couvre.", "Deux pièces au même endroit : leurs protections se combinent.",
                "Les balles, coups, morsures, griffures et chutes suivent les", "pourcentages. Les explosions suivent les points."}) {
            g.drawString(font, Ui.modern(l), x, y, 0xFF8A8E95, false);
            y += 11;
        }
    }

    // ---- petits éléments ----

    /** Zone cliquable coupée à la partie visible d'une liste. */
    private void zone(int x, int y, int w, int h, int haut, int bas, Runnable action) {
        int a = Math.max(y, haut), b = Math.min(y + h, bas);
        if (b > a) hits.add(new Hit(x, a, w, b - a, action));
    }

    private void ascenseur(GuiGraphics g, int x, int haut, int bas, int at, int max) {
        if (max <= 0) return;
        int view = bas - haut, h = Math.max(12, view * view / (view + max)), y = haut + (view - h) * at / max;
        g.fill(x, y, x + 2, y + h, 0x50FFFFFF);
    }

    private int bouton(GuiGraphics g, String texte, int x, int y, int mx, int my, Runnable action) {
        Component c = Ui.modernBold(texte);
        int w = font.width(c) + 16;
        pill(g, c, x, y, w, 16, SystemsScreen.in(mx, my, x, y, w, 16) ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
        hits.add(new Hit(x, y, w, 16, action));
        return w;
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
        int w = font.width(c) + 20, x = (width - w) / 2, y = y0() + H() - 26;
        g.pose().pushPose();
        g.pose().translate(0, 0, 350);
        Ui.smoothRound(g, x, y, w, 16, 6, Ui.alpha(0x14301E, 0.97F * a));
        g.drawString(font, c, x + 10, y + 4, Ui.alpha(0x9FE3BF, Math.max(0.1F, a)), false);
        g.pose().popPose();
    }

    // ---- souris et clavier ----

    private @Nullable String pieceSous(double mx, double my) {
        int x = x0() + GAUCHE + 8, haut = topListe(), bas = bottom() - 21, w = xFiche() - 8 - x, cols = Math.max(1, w / CASE);
        x += (w - cols * CASE) / 2;
        if (onglet != EQUIPEMENT || my < haut || my >= bas || mx < x || mx >= x + cols * CASE) return null;
        List<String> liste = visibles(tousDossiers());
        int i = (int) (my - haut + scroll) / CASE * cols + (int) (mx - x) / CASE;
        return i < liste.size() ? liste.get(i) : null;
    }

    private void clic() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        if (picker.open()) {
            if (picker.click(mx, my)) clic();
            return true;
        }
        recherche.focused = nomDossier.focused = false;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) continue;
            h.action().run();
            if (barre != null) glisserBarre(mx);
            else clic();
            return true;
        }
        String id = pieceSous(mx, my);
        if (id == null) return super.mouseClicked(mx, my, button);
        if (hasControlDown()) {
            if (!choix.remove(id)) choix.add(id);
        } else {
            // Une pièce déjà choisie : on garde le groupe, pour pouvoir le glisser ; il se réduit au relâchement.
            if (!choix.contains(id)) {
                choix.clear();
                choix.add(id);
            }
            prise = id;
            priseX = mx;
            priseY = my;
        }
        clic();
        return true;
    }

    private void glisserBarre(double mx) {
        tirer.accept((int) Math.round(Math.clamp((mx - barre.x()) / barre.w(), 0, 1) * 1000));
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (barre != null) {
            glisserBarre(mx);
            return true;
        }
        if (!prise.isEmpty() && Math.abs(mx - priseX) + Math.abs(my - priseY) > 5) glisse = true;
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        barre = null;
        if (glisse && mx < x0() + GAUCHE && my >= top() && my < bottom() - 21) {
            int i = (int) (my - top() - 4 + gaucheScroll) / LIGNE;
            List<String> ids = new ArrayList<>(tousDossiers().keySet());
            if (i >= 1 && i <= ids.size()) ranger(choix, ids.get(i - 1));
        } else if (!glisse && !prise.isEmpty() && choix.size() > 1) {
            choix.clear();
            choix.add(prise);
        }
        prise = "";
        glisse = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int cran = (int) Math.round(scrollY * 20);
        if (picker.open()) picker.scroll(scrollY);
        else if (listeDossiers) ficheScroll = Math.clamp(ficheScroll - cran, 0, ficheMax);
        else if (mx < x0() + GAUCHE) gaucheScroll = Math.clamp(gaucheScroll - cran, 0, gaucheMax);
        else scroll = Math.clamp(scroll - cran, 0, scrollMax);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (picker.open()) return picker.key(key);
        if (recherche.keyPressed(key) || nomDossier.keyPressed(key)) return true;
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (picker.open()) return picker.type(c);
        return recherche.charTyped(c) || nomDossier.charTyped(c) || super.charTyped(c, modifiers);
    }
}

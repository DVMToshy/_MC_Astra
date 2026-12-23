package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntConsumer;

import fr.pandoramc.catalogue.Catalogues.Lot;
import fr.pandoramc.immobilier.Immobilier;
import fr.pandoramc.immobilier.Immobilier.Agent;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Categorie;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.immobilier.Immobilier.Reglages;
import fr.pandoramc.immobilier.ImmobilierNetwork;
import fr.pandoramc.immobilier.client.ClientImmo;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

/**
 * Réglages d'une agence immobilière : ses biens, ses catégories, ses agents et leurs droits, ses photos. Un membre dont le grade gère
 * l'agence de sa faction l'ouvre depuis le livre ; le staff, depuis Systèmes › Immobilier, avec en plus la liste de toutes les agences.
 * Chaque changement s'applique tout de suite.
 */
public class ImmobilierAdminScreen extends Screen implements ClientImmo.Vue {
    private static final int HEAD = 34, GAUCHE = 122, LIGNE = 20;
    private static final String[] ONGLETS = {"Biens", "Catégories", "Agents", "Photos"};
    private static final int[] COULEURS = {0xB24A2C, 0xD9A441, 0x4F7A45, 0x5B6070, 0x2F5D7A, 0x7A4F86, 0x8A6A45, 0xC77B8B, 0x3E8E86, 0x2C2F36};
    private static final int VERT = 0xFF30A55E, ROUGE = 0xFFB23A2E, GRIS = 0x30FFFFFF, DOUX = 0xFFB4B8BE, PALE = 0xFF8A8E95;
    private static final int[] ETATS = {0xFF30A55E, 0xFFC98A1E, 0xFFB23A2E};

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private int onglet, scrollG, scrollD, hautG, hautD;
    private int bien, categorie, photo;
    private UUID agent;
    private boolean ajoutAgent;
    /** Suppression qui attend un deuxième clic. */
    private String confirme = "";
    private ModernField champ;
    private String champDe = "";
    private Runnable champFin = () -> {};
    private Hit champHit;

    /** Ouvert depuis le F6 (staff) plutôt que depuis le livre. */
    private final boolean staff;
    /** La liste des agences est affichée ; {@code confier} : clé de celle qu'on est en train de confier à une faction. */
    private boolean liste;
    private String confier;

    public ImmobilierAdminScreen(Screen parent, boolean staff) {
        super(Component.literal("Immobilier"));
        this.parent = parent;
        this.staff = staff;
        if (staff) ClientImmo.lireSienne();
        else ClientImmo.lire();
    }

    /** Son grade a changé : il ne gère plus l'agence. */
    @Override
    public void rafraichir() {
        if (!staff && !etat().admin) onClose();
    }

    private static Etat etat() {
        return ClientImmo.etat;
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 420);
    }

    private int H() {
        return Math.min(height - 16, 272);
    }

    private int x0() {
        return (width - W()) / 2;
    }

    private int y0() {
        return (height - H()) / 2;
    }

    private int top() {
        return y0() + HEAD + 24;
    }

    private int bottom() {
        return y0() + H() - 6;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        finChamp();
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        champHit = null;
        int x0 = x0(), y0 = y0(), W = W();
        Ui.smoothRound(g, x0, y0, W, H(), 9, 0xE0141619);
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern(staff ? "Systèmes" : SystemsScreen.fit(font, etat().faction, W - 150)), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle(staff ? "Immobilier" : "Agence immobilière"), x0 + 33, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold("Actualiser");
        int bw = font.width(act) + 20;
        pill(g, act, x0 + W - bw - 10, y0 + 9, bw, 16, SystemsScreen.in(mx, my, x0 + W - bw - 10, y0 + 9, bw, 16) ? 0xFF3DBA6F : VERT, 0xFFFFFFFF);
        hits.add(new Hit(x0 + W - bw - 10, y0 + 9, bw, 16, () -> {
            finChamp();
            ClientImmo.lire();
        }));
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        if (staff && etat().serveur) {
            // Quelle agence on règle : un clic montre la liste.
            int ax = x0 + 118, aw = W - bw - 10 - 118 - 6;
            boolean h = SystemsScreen.in(mx, my, ax, y0 + 9, aw, 16);
            pill(g, Ui.modernBold(liste ? "Fermer la liste" : SystemsScreen.fit(font, "Agence : " + nomAgence(), aw - 12)), ax, y0 + 9, aw, 16, h || liste ? 0x40FFFFFF : 0x24FFFFFF, 0xFFFFFFFF);
            hits.add(new Hit(ax, y0 + 9, aw, 16, () -> {
                finChamp();
                liste = !liste;
                confier = null;
                scrollG = scrollD = 0;
            }));
        }
        if (liste) {
            agences(g, x0, W, mx, my);
            return;
        }
        int tw = (W - 22 - 12) / 4;
        for (int i = 0; i < 4; i++) {
            int o = i, tx = x0 + 11 + i * (tw + 4);
            boolean h = SystemsScreen.in(mx, my, tx, y0 + HEAD + 5, tw, 16);
            pill(g, Ui.modernBold(ONGLETS[i]), tx, y0 + HEAD + 5, tw, 16, onglet == i ? 0xFFE9ECF1 : h ? 0x30FFFFFF : 0x1CFFFFFF, onglet == i ? 0xFF14161A : DOUX);
            hits.add(new Hit(tx, y0 + HEAD + 5, tw, 16, () -> {
                finChamp();
                onglet = o;
                scrollG = scrollD = 0;
            }));
        }
        boolean dedans = my >= top() && my < bottom();
        int hx = dedans ? mx : -1, hy = dedans ? my : -1;
        g.enableScissor(x0, top(), x0 + W, bottom());
        int xd = x0 + 11 + GAUCHE + 12, wd = W - GAUCHE - 34, y = top() + 4;
        if (onglet < 3) {
            g.fill(xd - 6, top() + 4, xd - 5, bottom() - 2, 0x14FFFFFF);
            hautG = (onglet == 0 ? listeBiens(g, x0 + 11, y - scrollG, hx, hy) : onglet == 1 ? listeCategories(g, x0 + 11, y - scrollG, hx, hy)
                    : listeAgents(g, x0 + 11, y - scrollG, hx, hy)) + scrollG - top();
            hautD = (onglet == 0 ? unBien(g, xd, y - scrollD, wd, hx, hy) : onglet == 1 ? uneCategorie(g, xd, y - scrollD, wd, hx, hy)
                    : unAgent(g, xd, y - scrollD, wd, hx, hy)) + scrollD - top();
        } else {
            hautG = 0;
            hautD = photos(g, x0 + 11, y - scrollD, W - 26, hx, hy) + scrollD - top();
        }
        g.disableScissor();
        int vue = bottom() - top();
        scrollG = Math.clamp(scrollG, 0, Math.max(0, hautG - vue));
        scrollD = Math.clamp(scrollD, 0, Math.max(0, hautD - vue));
        barre(g, xd - 9, hautG, scrollG);
        barre(g, x0 + W - 5, hautD, scrollD);
    }

    private void barre(GuiGraphics g, int x, int haut, int scroll) {
        int vue = bottom() - top();
        if (haut <= vue) return;
        int h = Math.max(12, vue * vue / haut);
        g.fill(x, top() + (vue - h) * scroll / (haut - vue), x + 2, top() + (vue - h) * scroll / (haut - vue) + h, 0x50FFFFFF);
    }

    // ---- agences (staff) ----

    private static String nomAgence() {
        return etat().cle.isEmpty() ? "sans faction" : etat().faction + (etat().fermee ? " (dissoute)" : "");
    }

    /** Toutes les agences ; celles que personne ne tient peuvent être confiées à une faction. */
    private void agences(GuiGraphics g, int x0, int W, int mx, int my) {
        int haut = y0() + HEAD + 5, x = x0 + 11, w = W - 26;
        boolean dedans = my >= haut && my < bottom();
        mx = dedans ? mx : -1;
        g.enableScissor(x0, haut, x0 + W, bottom());
        int y = haut + 4 - scrollD, debut = y;
        Immobilier.Choix source = etat().agences.stream().filter(a -> a.cle().equals(confier)).findFirst().orElse(null);
        y = aide(g, x, y, w, source == null ? "Chaque faction tient sa propre agence. Clique sur une agence pour la régler."
                : "À quelle faction confier les " + source.nombre() + " biens de « " + source.nom() + " » ?") + 3;
        for (Immobilier.Choix a : etat().agences) {
            if (source != null && !a.faction()) continue;
            boolean ici = source == null && a.cle().equals(etat().cle);
            boolean donne = source == null && !a.faction() && a.nombre() > 0;
            int lw = donne ? w - 112 : w;
            Ui.smoothRound(g, x, y, lw, 22, 5, ici ? 0x3CFFFFFF : SystemsScreen.in(mx, my, x, y, lw, 22) ? 0x24FFFFFF : 0x12FFFFFF);
            Ui.smoothRound(g, x + 4, y + 5, 4, 12, 2, a.faction() ? 0xFF3A6EA5 : 0xFF6E727A);
            g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, a.nom(), lw - 18)), x + 12, y + 2, Ui.TEXT, false);
            String sous = (a.nombre() == 0 ? "Aucun bien" : a.nombre() + (a.nombre() > 1 ? " biens" : " bien")) + (a.faction() ? "" : a.cle().isEmpty() ? ", tenue par le staff" : ", faction dissoute");
            g.drawString(font, Ui.modern(sous), x + 12, y + 11, PALE, false);
            visDans(x, y, lw, 22, haut, () -> {
                scrollG = scrollD = 0;
                if (source == null) {
                    liste = false;
                    ClientImmo.lire(a.cle());
                    return;
                }
                CompoundTag t = new CompoundTag();
                t.putString("Agence", source.cle());
                t.putString("Vers", a.cle());
                confier = null;
                liste = false;
                ClientImmo.action(ImmobilierNetwork.CONFIER, 0, t);
            });
            if (donne) {
                pill(g, Ui.modernBold("Confier…"), x + lw + 4, y + 3, 108, 16, SystemsScreen.in(mx, my, x + lw + 4, y + 3, 108, 16) ? 0xFF3DBA6F : VERT, 0xFFFFFFFF);
                visDans(x + lw + 4, y + 3, 108, 16, haut, () -> {
                    confier = a.cle();
                    scrollD = 0;
                });
            }
            y += 25;
        }
        if (source != null && etat().agences.stream().noneMatch(Immobilier.Choix::faction)) y = aide(g, x, y, w, "Aucune faction n'a encore été créée.");
        g.disableScissor();
        scrollD = Math.clamp(scrollD, 0, Math.max(0, y - debut + 6 - (bottom() - haut)));
    }

    // ---- biens ----

    private Bien leBien() {
        Bien b = etat().bien(bien);
        if (b == null && !etat().biens.isEmpty()) {
            List<Bien> l = etat().ordre();
            b = l.isEmpty() ? etat().biens.get(0) : l.get(0);
            bien = b.id;
        }
        return b;
    }

    private int listeBiens(GuiGraphics g, int x, int y, int mx, int my) {
        y = ajouter(g, "+ Ajouter un bien", x, y, mx, my, () -> ClientImmo.action(ImmobilierNetwork.AJOUTER, 0));
        List<Bien> l = new ArrayList<>(etat().ordre());
        for (Bien b : etat().biens) if (b.supprime > 0) l.add(b);
        Bien ici = leBien();
        for (Bien b : l) {
            y = ligne(g, nom(b), b.supprime > 0 ? "Supprimé" : !b.montre ? "Caché" : Immobilier.ETATS[b.etat], b.supprime > 0 || !b.montre ? 0xFF6E727A : ETATS[b.etat],
                    b == ici, x, y, mx, my, () -> {
                        bien = b.id;
                        photo = 0;
                    });
        }
        return y;
    }

    private static String nom(Bien b) {
        return b.nom.isEmpty() ? "Bien sans nom" : b.nom;
    }

    private void ecrire(Bien b, java.util.function.Consumer<Bien> r, boolean agent) {
        r.accept(b);
        CompoundTag t = b.save(minecraft.level.registryAccess());
        if (agent) t.putBoolean("ChangeAgent", true);
        ClientImmo.action(ImmobilierNetwork.ECRIRE, b.id, t);
    }

    private int unBien(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Bien b = leBien();
        if (b == null) return aide(g, x, y, w, "Aucun bien pour l'instant.", "Ajoute le premier, ou nomme un agent qui s'en charge.");
        Categorie c = etat().categorie(b.categorie);
        g.drawString(font, Ui.modernBig(SystemsScreen.fit(font, nom(b), w - 10)), x, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, (c == null ? "" : c.nom()) + (b.lieu.isEmpty() ? "" : "  ·  " + b.lieu), w)), x, y + 13, PALE, false);
        y += 27;
        int pw = Math.min(128, w / 2), ph = pw * 9 / 16;
        photo = Math.clamp(photo, 0, Math.max(0, b.photos.size() - 1));
        ResourceLocation t = b.photos.isEmpty() ? null : ClientImmo.image(b.photos.get(photo).id(), true);
        Ui.smoothRound(g, x, y, pw, ph, 4, 0x18FFFFFF);
        if (t != null) g.blit(t, x + 1, y + 1, pw - 2, ph - 2, 0, 0, 1, 1, 1, 1);
        else {
            Component non = Ui.modern(b.photos.isEmpty() ? "Pas de photo" : "…");
            g.drawString(font, non, x + (pw - font.width(non)) / 2, y + ph / 2 - 5, PALE, false);
        }
        int n = b.photos.size();
        if (n > 1) vis(x, y, pw, ph, () -> photo = (photo + 1) % n);
        int ix = x + pw + 8, iw = w - pw - 8;
        String[][] infos = {{"Photos", n == 0 ? "Aucune" : n > 1 ? (photo + 1) + " sur " + n : "1"},
                {"Terrain", b.terrain == null ? "À mesurer au mètre" : b.terrain.surface() + " m²"}, {"Loyer", lots(b.loyer, c == null ? "" : c.rythme())}, {"Cession", lots(b.cession, "")}};
        for (int i = 0; i < infos.length; i++) {
            g.drawString(font, Ui.modern(infos[i][0]), ix, y + 1 + i * 17, PALE, false);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, infos[i][1], iw)), ix, y + 9 + i * 17, Ui.TEXT, false);
        }
        y += Math.max(ph, 70) + 6;
        int d = (w - 4) / 2;
        if (b.supprime > 0) {
            long reste = Math.max(0, b.supprime + etat().reglages.garde() * 86_400_000L - System.currentTimeMillis());
            y = aide(g, x, y, w, "Supprimé : effacé pour de bon dans " + Math.max(1, (reste + 86_399_999L) / 86_400_000L) + " j.") + 3;
            bouton(g, "Restaurer", x, y, d, VERT, mx, my, () -> ClientImmo.action(ImmobilierNetwork.RESTAURER, b.id));
            supprimer(g, "bien" + b.id, "Effacer", x + d + 4, y, w - d - 4, mx, my, () -> ClientImmo.action(ImmobilierNetwork.SUPPRIMER, b.id));
            return y + 22;
        }
        for (int i = 0; i < 3; i++) {
            int e = i, sw = (w - 8) / 3;
            pastille(g, Immobilier.ETATS[i], x + i * (sw + 4), y, sw, b.etat == i ? ETATS[i] : 0, mx, my, () -> ecrire(b, v -> v.etat = e, false));
        }
        y += 20;
        y = ouiNon(g, mx, my, x, y, w, "Montré dans le catalogue", b.montre, () -> ecrire(b, v -> v.montre = !v.montre, false));
        y = regle(g, "Agent", b.agentNom.isEmpty() ? "Personne" : b.agentNom, x, y + 3, w, mx, my, s -> {
            List<Agent> l = etat().agents;
            int i = 0;
            for (int j = 0; j < l.size(); j++) if (l.get(j).id().equals(b.agent)) i = j + 1;
            int v = Math.floorMod(i + Integer.signum(s), l.size() + 1);
            ecrire(b, z -> {
                z.agent = v == 0 ? null : l.get(v - 1).id();
                z.agentNom = v == 0 ? "" : l.get(v - 1).nom();
            }, true);
        });
        bouton(g, "Ouvrir la fiche", x, y, d, 0xFF3A6EA5, mx, my, () -> ClientImmo.action(ImmobilierNetwork.OUVRIR, b.id));
        bouton(g, "Sonnette", x + d + 4, y, w - d - 4, GRIS, mx, my, () -> {
            minecraft.setScreen(null);
            ClientImmo.action(ImmobilierNetwork.SONNETTE, b.id);
        });
        y += 20;
        if (etat().serveur) bouton(g, "M'y téléporter", x, y, d, b.terrain == null ? 0x14FFFFFF : GRIS, mx, my, () -> {
            if (b.terrain == null) return;
            minecraft.setScreen(null);
            ClientImmo.action(ImmobilierNetwork.ALLER, b.id);
        });
        supprimer(g, "bien" + b.id, "Supprimer", etat().serveur ? x + d + 4 : x, y, etat().serveur ? w - d - 4 : w, mx, my, () -> ClientImmo.action(ImmobilierNetwork.SUPPRIMER, b.id));
        return y + 22;
    }

    private static String lots(List<Lot> l, String rythme) {
        if (l.isEmpty()) return "À discuter";
        StringBuilder s = new StringBuilder();
        for (Lot x : l) s.append(s.isEmpty() ? "" : " + ").append(x.qte()).append(' ').append(x.item().getHoverName().getString());
        return s + (rythme.isEmpty() ? "" : ", " + rythme);
    }

    // ---- catégories ----

    private Categorie laCategorie() {
        Categorie c = etat().categorie(categorie);
        if (c == null && !etat().categories.isEmpty()) categorie = (c = etat().categories.get(0)).id();
        return c;
    }

    private void ecrire(Categorie c) {
        int i = etat().categories.indexOf(etat().categorie(c.id()));
        // Affiché tout de suite ; la réponse du serveur fait foi.
        if (i >= 0) etat().categories.set(i, c);
        ClientImmo.action(ImmobilierNetwork.CATEGORIE, c.id(), c.save());
    }

    private int listeCategories(GuiGraphics g, int x, int y, int mx, int my) {
        if (etat().categories.size() < Immobilier.MAX_CATEGORIES) {
            y = ajouter(g, "+ Ajouter une catégorie", x, y, mx, my, () -> ClientImmo.action(ImmobilierNetwork.CATEGORIE, 0,
                    new Categorie(0, "Nouvelle", COULEURS[etat().categories.size() % COULEURS.length], true, false, 7, 5, 0xFF).save()));
        }
        Categorie ici = laCategorie();
        for (Categorie c : etat().categories) {
            long n = etat().biens.stream().filter(b -> b.supprime == 0 && b.categorie == c.id()).count();
            y = ligne(g, c.nom(), n + (n > 1 ? " biens" : " bien"), 0xFF000000 | c.couleur(), c == ici, x, y, mx, my, () -> {
                finChamp();
                categorie = c.id();
            });
        }
        return y;
    }

    private int uneCategorie(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Categorie c = laCategorie();
        if (c == null) return y;
        y = texte(g, "cat" + c.id(), "Nom", c.nom(), Immobilier.NOM_CAT, x, y, w, mx, my, v -> {
            Categorie a = etat().categorie(c.id());
            if (a != null && !v.isBlank()) ecrire(new Categorie(a.id(), v, a.couleur(), a.louer(), a.ceder(), a.periode(), a.photos(), a.infos()));
        });
        g.drawString(font, Ui.modern("Couleur de l'onglet"), x, y, DOUX, false);
        y += 11;
        int cw = (w - 9 * 3) / 10;
        for (int i = 0; i < COULEURS.length; i++) {
            int col = COULEURS[i], cx = x + i * (cw + 3);
            if (c.couleur() == col) Ui.smoothRound(g, cx - 1, y - 1, cw + 2, 16, 5, 0xFFFFFFFF);
            Ui.smoothRound(g, cx, y, cw, 14, 4, 0xFF000000 | col);
            vis(cx, y, cw, 14, () -> ecrire(new Categorie(c.id(), c.nom(), col, c.louer(), c.ceder(), c.periode(), c.photos(), c.infos())));
        }
        y += 20;
        y = ouiNon(g, mx, my, x, y, w, "Peut se louer", c.louer(), () -> ecrire(new Categorie(c.id(), c.nom(), c.couleur(), !c.louer(), c.ceder(), c.periode(), c.photos(), c.infos())));
        y = ouiNon(g, mx, my, x, y, w, "Peut se céder", c.ceder(), () -> ecrire(new Categorie(c.id(), c.nom(), c.couleur(), c.louer(), !c.ceder(), c.periode(), c.photos(), c.infos()))) + 3;
        int d = (w - 6) / 2;
        int yy = y;
        if (c.louer()) {
            regle(g, "Le loyer se paie", c.rythme(), x, yy, d, mx, my, s -> ecrire(new Categorie(c.id(), c.nom(), c.couleur(), c.louer(), c.ceder(), Math.clamp(c.periode() + s, 1, 90), c.photos(), c.infos())));
        }
        y = regle(g, "Photos par bien", String.valueOf(c.photos()), c.louer() ? x + d + 6 : x, yy, c.louer() ? w - d - 6 : w, mx, my,
                s -> ecrire(new Categorie(c.id(), c.nom(), c.couleur(), c.louer(), c.ceder(), c.periode(), Math.clamp(c.photos() + s, 1, Immobilier.MAX_PHOTOS), c.infos())));
        g.drawString(font, Ui.modern("Infos montrées sur les fiches"), x, y, DOUX, false);
        y += 11;
        int iw = (w - 9) / 4;
        for (int i = 0; i < Immobilier.INFOS.length; i++) {
            int bit = 1 << i;
            pastille(g, Immobilier.INFOS[i], x + i % 4 * (iw + 3), y + i / 4 * 18, iw, (c.infos() & bit) != 0 ? VERT : 0, mx, my,
                    () -> ecrire(new Categorie(c.id(), c.nom(), c.couleur(), c.louer(), c.ceder(), c.periode(), c.photos(), c.infos() ^ bit)));
        }
        y += 41;
        boolean vide = etat().biens.stream().noneMatch(b -> b.supprime == 0 && b.categorie == c.id());
        if (!vide || etat().categories.size() < 2) return y;
        supprimer(g, "cat" + c.id(), "Supprimer la catégorie", x, y, w, mx, my, () -> ClientImmo.action(ImmobilierNetwork.SANS_CATEGORIE, c.id()));
        return y + 22;
    }

    // ---- agents ----

    private Agent lAgent() {
        Agent a = agent == null ? null : etat().agent(agent);
        if (a == null && !etat().agents.isEmpty()) agent = (a = etat().agents.get(0)).id();
        return a;
    }

    private void ecrire(Agent a) {
        Agent avant = etat().agent(a.id());
        if (avant != null) etat().agents.set(etat().agents.indexOf(avant), a);
        ClientImmo.action(ImmobilierNetwork.AGENT, 0, a.save());
    }

    private int listeAgents(GuiGraphics g, int x, int y, int mx, int my) {
        y = ajouter(g, "+ Nommer un agent", x, y, mx, my, () -> ajoutAgent = true);
        Agent ici = ajoutAgent ? null : lAgent();
        for (Agent a : etat().agents) {
            long n = etat().biens.stream().filter(b -> b.supprime == 0 && a.id().equals(b.agent)).count();
            y = ligne(g, a.nom(), n + (n > 1 ? " biens" : " bien"), 0xFF3A6EA5, a == ici, x, y, mx, my, () -> {
                agent = a.id();
                ajoutAgent = false;
            });
        }
        return y;
    }

    private int unAgent(GuiGraphics g, int x, int y, int w, int mx, int my) {
        if (ajoutAgent || etat().agents.isEmpty()) {
            g.drawString(font, Ui.modernBig("Nommer un agent"), x, y, Ui.TEXT, false);
            y = aide(g, x, y + 14, w, "Il présente des biens et prend leurs photos.", etat().faction.isEmpty() || etat().fermee ? "Choisis un joueur connecté :" : "Choisis un membre de la faction :") + 3;
            boolean aucun = true;
            for (Immobilier.Choix p : etat().candidats) {
                UUID id = UUID.fromString(p.cle());
                if (etat().agent(id) != null) continue;
                aucun = false;
                bouton(g, p.nom(), x, y, w, GRIS, mx, my, () -> {
                    ecrire(new Agent(id, p.nom(), Immobilier.TOUS & ~Immobilier.SUPPRIMER, List.of(), 10));
                    agent = id;
                    ajoutAgent = false;
                });
                y += 19;
            }
            return aucun ? aide(g, x, y, w, etat().faction.isEmpty() || etat().fermee ? "Tous les joueurs connectés sont déjà agents." : "Tous les membres sont déjà agents.") : y;
        }
        Agent a = lAgent();
        if (a == null) return y;
        g.drawString(font, Ui.modernBig(SystemsScreen.fit(font, a.nom(), w)), x, y, Ui.TEXT, false);
        y += 16;
        for (int i = 0; i < Immobilier.DROITS.length; i++) {
            int bit = 1 << i;
            y = ouiNon(g, mx, my, x, y, w, Immobilier.DROITS[i], (a.droits() & bit) != 0, () -> ecrire(new Agent(a.id(), a.nom(), a.droits() ^ bit, a.categories(), a.max())));
        }
        y += 3;
        g.drawString(font, Ui.modern("Catégories qu'il gère"), x, y, DOUX, false);
        y += 11;
        List<Categorie> l = etat().categories;
        int cw = (w - 6) / 3;
        for (int i = 0; i < l.size(); i++) {
            int id = l.get(i).id();
            pastille(g, l.get(i).nom(), x + i % 3 * (cw + 3), y + i / 3 * 18, cw, a.gere(id) ? VERT : 0, mx, my, () -> {
                List<Integer> n = new ArrayList<>(a.categories().isEmpty() ? l.stream().map(Categorie::id).toList() : a.categories());
                if (!n.remove((Integer) id)) n.add(id);
                // Vide voudrait dire « toutes » : la dernière reste.
                if (n.isEmpty()) return;
                ecrire(new Agent(a.id(), a.nom(), a.droits(), n.size() == l.size() ? List.of() : List.copyOf(n), a.max()));
            });
        }
        y += (l.size() + 2) / 3 * 18 + 3;
        y = regle(g, "Biens qu'il peut tenir", String.valueOf(a.max()), x, y, w, mx, my,
                s -> ecrire(new Agent(a.id(), a.nom(), a.droits(), a.categories(), Math.clamp(a.max() + s, 1, Immobilier.MAX_BIENS))));
        supprimer(g, "agent" + a.id(), "Retirer ce rôle", x, y, w, mx, my, () -> ClientImmo.action(ImmobilierNetwork.SANS_AGENT, 0, a.save()));
        return y + 22;
    }

    // ---- photos ----

    private void ecrire(Reglages r) {
        etat().reglages = r;
        ClientImmo.action(ImmobilierNetwork.REGLAGES, 0, r.save());
    }

    private int photos(GuiGraphics g, int x, int y, int w, int mx, int my) {
        Reglages r = etat().reglages;
        int d = (w - 12) / 2, x2 = x + d + 12, y2 = y;
        y = texte(g, "agence", "Nom de l'agence, sur la première page", r.agence(), Immobilier.AGENCE, x, y, d, mx, my, v -> {
            Reglages n = etat().reglages;
            ecrire(new Reglages(v, n.appareil(), n.taille(), n.surTerrain(), n.marge(), n.cacher(), n.main(), n.garde(), n.sale()));
        });
        ItemStack appareil = new ItemStack(ImmobilierNetwork.appareil(r));
        g.drawString(font, Ui.modern("Objet qui sert d'appareil photo"), x, y, DOUX, false);
        y += 10;
        Ui.smoothRound(g, x, y, d, 20, 5, 0x16FFFFFF);
        g.renderItem(appareil, x + 3, y + 2);
        ItemStack tenu = minecraft.player.getMainHandItem();
        boolean change = !tenu.isEmpty() && !tenu.is(appareil.getItem());
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, appareil.getHoverName().getString(), d - 26 - (change ? 84 : 0))), x + 23, y + 5, Ui.TEXT, false);
        if (change) {
            bouton(g, "Celui en main", x + d - 81, y + 2, 78, GRIS, mx, my, () -> ecrire(new Reglages(r.agence(), BuiltInRegistries.ITEM.getKey(tenu.getItem()).toString(),
                    r.taille(), r.surTerrain(), r.marge(), r.cacher(), r.main(), r.garde(), r.sale())));
        }
        y += 25;
        y = segment(g, "Netteté des photos", new String[]{"Légère", "Normale", "Fine"}, r.taille(), x, y, d, mx, my,
                i -> ecrire(new Reglages(r.agence(), r.appareil(), i, r.surTerrain(), r.marge(), r.cacher(), r.main(), r.garde(), r.sale())));
        y = segment(g, "Saleté des photos", new String[]{"Propres", "Un peu", "Très sales"}, r.sale(), x, y, d, mx, my,
                i -> ecrire(new Reglages(r.agence(), r.appareil(), r.taille(), r.surTerrain(), r.marge(), r.cacher(), r.main(), r.garde(), i)));
        ResourceLocation t = null;
        for (Bien b : etat().biens) if (t == null && !b.photos.isEmpty()) t = ClientImmo.image(b.photos.get(0).id(), true);
        if (t != null) {
            g.blit(t, x, y, d, d * 9 / 16, 0, 0, 1, 1, 1, 1);
            y += d * 9 / 16 + 4;
        }
        y2 = ouiNon(g, mx, my, x2, y2, d, "Seulement près du bien", r.surTerrain(),
                () -> ecrire(new Reglages(r.agence(), r.appareil(), r.taille(), !r.surTerrain(), r.marge(), r.cacher(), r.main(), r.garde(), r.sale())));
        y2 = ouiNon(g, mx, my, x2, y2, d, "Cacher joueurs et monstres", r.cacher(),
                () -> ecrire(new Reglages(r.agence(), r.appareil(), r.taille(), r.surTerrain(), r.marge(), !r.cacher(), r.main(), r.garde(), r.sale())));
        y2 = ouiNon(g, mx, my, x2, y2, d, "Cacher la main", r.main(),
                () -> ecrire(new Reglages(r.agence(), r.appareil(), r.taille(), r.surTerrain(), r.marge(), r.cacher(), !r.main(), r.garde(), r.sale()))) + 3;
        if (r.surTerrain()) {
            y2 = regle(g, "Distance permise autour du terrain", r.marge() + (r.marge() > 1 ? " blocs" : " bloc"), x2, y2, d, mx, my,
                    s -> ecrire(new Reglages(r.agence(), r.appareil(), r.taille(), r.surTerrain(), Math.clamp(r.marge() + s, 0, 64), r.cacher(), r.main(), r.garde(), r.sale())));
        }
        if (etat().serveur) y2 = regle(g, "Garder un bien supprimé", r.garde() == 0 ? "Non" : r.garde() + (r.garde() > 1 ? " jours" : " jour"), x2, y2, d, mx, my,
                s -> ecrire(new Reglages(r.agence(), r.appareil(), r.taille(), r.surTerrain(), r.marge(), r.cacher(), r.main(), Math.clamp(r.garde() + s, 0, 60), r.sale())));
        y2 = aide(g, x2, y2, d, "Les photos restent sur le serveur.", "Un joueur ne les reçoit que", "lorsqu'il ouvre la page du bien.");
        return Math.max(y, y2);
    }

    // ---- petits éléments ----

    private int ajouter(GuiGraphics g, String s, int x, int y, int mx, int my, Runnable action) {
        boutonLibre(g, s, x, y, GAUCHE - 6, 16, VERT, mx, my, action);
        return y + 20;
    }

    private int ligne(GuiGraphics g, String s, String sous, int couleur, boolean ici, int x, int y, int mx, int my, Runnable action) {
        int w = GAUCHE - 6;
        Ui.smoothRound(g, x, y, w, LIGNE + 2, 5, ici ? 0x3CFFFFFF : SystemsScreen.in(mx, my, x, y, w, LIGNE + 2) ? 0x24FFFFFF : 0x12FFFFFF);
        Ui.smoothRound(g, x + 4, y + 5, 4, 12, 2, couleur);
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, s, w - 18)), x + 12, y + 2, Ui.TEXT, false);
        g.drawString(font, Ui.modern(sous), x + 12, y + 11, PALE, false);
        vis(x, y, w, LIGNE + 2, () -> {
            scrollD = 0;
            action.run();
        });
        return y + LIGNE + 5;
    }

    private void bouton(GuiGraphics g, String s, int x, int y, int w, int fond, int mx, int my, Runnable action) {
        boutonLibre(g, s, x, y, w, 16, fond, mx, my, action);
    }

    private void boutonLibre(GuiGraphics g, String s, int x, int y, int w, int h, int fond, int mx, int my, Runnable action) {
        boolean over = SystemsScreen.in(mx, my, x, y, w, h);
        pill(g, Ui.modernBold(SystemsScreen.fit(font, s, w - 6)), x, y, w, h, fond, 0xFFFFFFFF);
        if (over) Ui.smoothRound(g, x, y, w, h, 6, 0x20FFFFFF);
        vis(x, y, w, h, action);
    }

    private void supprimer(GuiGraphics g, String cle, String s, int x, int y, int w, int mx, int my, Runnable action) {
        boolean arme = confirme.equals(cle);
        bouton(g, arme ? "Confirmer ?" : s, x, y, w, arme ? ROUGE : 0x50B23A2E, mx, my, () -> {
            if (arme) {
                confirme = "";
                action.run();
            } else confirme = cle;
        });
    }

    private void pastille(GuiGraphics g, String s, int x, int y, int w, int fond, int mx, int my, Runnable action) {
        pill(g, Ui.modernBold(SystemsScreen.fit(font, s, w - 4)), x, y, w, 15, fond != 0 ? fond : SystemsScreen.in(mx, my, x, y, w, 15) ? 0x30FFFFFF : 0x1CFFFFFF,
                fond != 0 ? 0xFFFFFFFF : DOUX);
        vis(x, y, w, 15, action);
    }

    private int segment(GuiGraphics g, String label, String[] noms, int ici, int x, int y, int w, int mx, int my, IntConsumer action) {
        g.drawString(font, Ui.modern(label), x, y, DOUX, false);
        int sw = (w - 3 * (noms.length - 1)) / noms.length;
        for (int i = 0; i < noms.length; i++) {
            int v = i;
            pastille(g, noms[i], x + i * (sw + 3), y + 10, sw, i == ici ? VERT : 0, mx, my, () -> action.accept(v));
        }
        return y + 30;
    }

    private int ouiNon(GuiGraphics g, int mx, int my, int x, int y, int w, String label, boolean oui, Runnable bascule) {
        Ui.smoothRound(g, x, y, w, 16, 5, SystemsScreen.in(mx, my, x, y, w, 16) ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w - 42)), x + 6, ty(y, 16), Ui.TEXT, false);
        pill(g, Ui.modernBold(oui ? "Oui" : "Non"), x + w - 33, y + 2, 30, 12, oui ? VERT : 0x30FFFFFF, 0xFFFFFFFF);
        vis(x, y, w, 16, bascule);
        return y + 18;
    }

    /** Étiquette et « − valeur + » (Maj : par 10) ; renvoie le y suivant. */
    private int regle(GuiGraphics g, String label, String valeur, int x, int y, int w, int mx, int my, IntConsumer pas) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w)), x, y, DOUX, false);
        y += 10;
        Ui.smoothRound(g, x, y, w, 16, 5, 0x16FFFFFF);
        Ui.smoothRound(g, x + 2, y + 2, 12, 12, 6, SystemsScreen.in(mx, my, x, y, 16, 16) ? 0x40FFFFFF : 0x20FFFFFF);
        Ui.smoothRound(g, x + w - 14, y + 2, 12, 12, 6, SystemsScreen.in(mx, my, x + w - 16, y, 16, 16) ? 0x40FFFFFF : 0x20FFFFFF);
        g.fill(x + 5, y + 7, x + 11, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 11, y + 7, x + w - 5, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 9, y + 5, x + w - 7, y + 11, 0xFFE6E8EB);
        Component v = Ui.modern(SystemsScreen.fit(font, valeur, w - 34));
        g.drawString(font, v, x + (w - font.width(v)) / 2, ty(y, 16), Ui.TEXT, false);
        vis(x, y, 16, 16, () -> pas.accept(hasShiftDown() ? -10 : -1));
        vis(x + w - 16, y, 16, 16, () -> pas.accept(hasShiftDown() ? 10 : 1));
        return y + 21;
    }

    /** Champ de texte ; {@code fin} reçoit la valeur quand on en sort (Entrée, clic ailleurs, fermeture). */
    private int texte(GuiGraphics g, String cle, String label, String valeur, int max, int x, int y, int w, int mx, int my, java.util.function.Consumer<String> fin) {
        g.drawString(font, Ui.modern(label), x, y, DOUX, false);
        y += 10;
        boolean ici = champDe.equals(cle);
        Ui.smoothRound(g, x, y, w, 18, 5, ici ? 0x30FFFFFF : SystemsScreen.in(mx, my, x, y, w, 18) ? 0x24FFFFFF : 0x16FFFFFF);
        if (ici) champ.render(g, font, x + 6, ty(y, 18), w - 12, Ui.TEXT, false);
        else g.drawString(font, Ui.modern(SystemsScreen.fit(font, valeur, w - 12)), x + 6, ty(y, 18), Ui.TEXT, false);
        vis(x, y, w, 18, () -> {
            if (champDe.equals(cle)) return;
            finChamp();
            ModernField f = new ModernField(max, "", c -> c != '§');
            f.setValue(valeur);
            f.focused = true;
            f.onEnter = this::finChamp;
            champ = f;
            champDe = cle;
            champFin = () -> fin.accept(f.value().strip());
        });
        if (ici) champHit = hits.get(hits.size() - 1);
        return y + 23;
    }

    private void finChamp() {
        if (champ == null) return;
        Runnable fin = champFin;
        champ = null;
        champDe = "";
        champFin = () -> {};
        fin.run();
    }

    private int aide(GuiGraphics g, int x, int y, int w, String... lignes) {
        for (String l : lignes) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, l, w)), x, y, PALE, false);
            y += 11;
        }
        return y;
    }

    /** Zone cliquable, coupée à la partie visible du menu. */
    private void vis(int x, int y, int w, int h, Runnable action) {
        visDans(x, y, w, h, top(), action);
    }

    private void visDans(int x, int y, int w, int h, int debut, Runnable action) {
        int haut = Math.max(y, debut), bas = Math.min(y + h, bottom());
        if (bas > haut) hits.add(new Hit(x, haut, w, bas - haut, action));
    }

    private static int ty(int y, int h) {
        return y + (h - 8) / 2 - 1;
    }

    private void pill(GuiGraphics g, Component text, int x, int y, int w, int h, int bg, int color) {
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), bg);
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty(y, h), color, false);
    }

    // ---- souris et clavier ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        String arme = confirme;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) continue;
            // On clique ailleurs que dans le champ ouvert : il est enregistré d'abord.
            if (h != champHit) finChamp();
            h.action().run();
            if (confirme.equals(arme)) confirme = "";
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            return true;
        }
        finChamp();
        confirme = "";
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int d = (int) Math.round(scrollY * 18);
        if (!liste && onglet < 3 && mx < x0() + 11 + GAUCHE) scrollG = Math.max(0, scrollG - d);
        else scrollD = Math.max(0, scrollD - d);
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return champ != null && champ.charTyped(c) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (champ != null) {
            if (key == 256) finChamp();
            else champ.keyPressed(key);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
}

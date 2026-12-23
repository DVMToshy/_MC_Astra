package fr.pandoramc.immobilier.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.catalogue.Catalogues;
import fr.pandoramc.catalogue.Catalogues.Lot;
import fr.pandoramc.catalogue.client.Champ;
import fr.pandoramc.catalogue.client.LivreScreen;
import fr.pandoramc.immobilier.Immobilier;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Categorie;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.immobilier.Immobilier.Photo;
import fr.pandoramc.immobilier.ImmobilierNetwork;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Le catalogue immobilier ouvert : page de titre et sommaire, puis un bien par double page (photos à gauche, renseignements à
 * droite), avec un onglet par catégorie sur la tranche. C'est une vitrine : rien ne se signe ici. L'agent d'un bien (ou un
 * administrateur) voit en plus « Modifier » : il remplit la fiche à même les pages ; tout est enregistré quand il en sort.
 */
public class ImmobilierScreen extends LivreScreen implements ClientImmo.Vue {
    private static final int PW = 185, PH = 205, M = 11, CW = PW - 2 * M;
    private static final int KAKI = 0xFF4C4C32, ROUILLE = 0xFF80301C;
    private static final int[] COULEUR_ETAT = {0xFF4A6338, 0xFF96691F, 0xFF84301E};
    private static final ResourceLocation T_LEFT = tex("page_g"), T_RIGHT = tex("page_d"), T_COVER = tex("couverture"), T_BAND = tex("bandeau"),
            T_PRICE = tex("prix"), T_PLATE = tex("plaque"), T_TITLE = tex("titre"), T_BACK = tex("support"), T_SHEET = tex("feuille"), T_CELL = tex("case"),
            T_FRAME = tex("cadre"), T_FRAME_MINI = tex("cadre_mini"), T_FRAME_BIG = tex("cadre_grand"), T_STAMP = tex("tampon");
    private static final ResourceLocation[] T_ROW = {tex("ligne_0"), tex("ligne_1"), tex("ligne_2")}, T_TAPE = {tex("ruban_0"), tex("ruban_1")},
            T_TAB = {tex("languette_0"), tex("languette_1")};
    private static final int LIGNES = 5;
    private static final long TURN_MS = 280;

    private Etat etat;
    private List<Bien> biens;
    private int spread, photo;
    private boolean zoom;
    private long turnAt;
    private int turnDir;

    // ---- fiche en cours de modification ----
    private Bien e;
    private final List<Integer> connues = new ArrayList<>();
    private int volet, cible;
    private boolean effacer;
    private Champ nom, lieu, desc, note, legende, habitant;
    private final Champ[] infos = new Champ[Immobilier.INFOS.length];
    private final ItemStack[] objets = new ItemStack[2 * Catalogues.MAX_PRIX];
    private final int[] quantites = new int[2 * Catalogues.MAX_PRIX];

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/immobilier/" + name + ".png");
    }

    /** {@code modifier} : le bien dont on ouvre la fiche à modifier, 0 = le livre à la première page. */
    ImmobilierScreen(int modifier) {
        super(Component.literal("Catalogue immobilier"), KAKI, ROUILLE);
        charger();
        Bien b = etat.bien(modifier);
        if (b != null) {
            spread = Math.max(0, doublePage(b));
            modifier(b);
        }
    }

    private void charger() {
        etat = ClientImmo.etat;
        biens = etat.ordre();
        spread = Math.min(spread, sommaires() + biens.size() - 1);
    }

    @Override
    public void rafraichir() {
        Bien vu = bien();
        charger();
        if (vu != null && e == null) {
            // Le bien qu'on lisait a pu changer de page.
            Bien b = etat.bien(vu.id);
            if (b != null) spread = Math.max(0, doublePage(b));
        }
        if (e == null) return;
        Bien b = etat.bien(e.id);
        if (b == null || b.supprime > 0 || !etat.peut(b, 0)) {
            e = null;
            return;
        }
        // On garde ce qu'il est en train d'écrire ; seuls le terrain et les nouvelles photos viennent du serveur.
        e.terrain = b.terrain;
        for (Photo p : b.photos) {
            if (connues.contains(p.id())) continue;
            connues.add(p.id());
            e.photos.add(p);
        }
    }

    // ---------------------------------------------------------------- pages

    /** Doubles pages du sommaire : la première n'a qu'une page de liste. */
    private int sommaires() {
        return 1 + Math.max(0, biens.size() - LIGNES + 2 * LIGNES - 1) / (2 * LIGNES);
    }

    private int doublePage(Bien b) {
        for (int i = 0; i < biens.size(); i++) if (biens.get(i).id == b.id) return sommaires() + i;
        return -1;
    }

    private Bien bien() {
        int i = spread - sommaires();
        return i >= 0 && i < biens.size() ? biens.get(i) : null;
    }

    private int derniere() {
        return sommaires() + biens.size() - 1;
    }

    private void aller(int to) {
        int next = Math.clamp(to, 0, derniere());
        if (next == spread) return;
        turnDir = next > spread ? 1 : -1;
        turnAt = Util.getMillis();
        spread = next;
        photo = 0;
        pageSound();
    }

    @Override
    protected void init() {
        k = Math.min(2.8F, Math.min((height - 6) / (PH + 20F), (width - 12) / (2F * PW + 56)));
        bx = Math.round(width / 2F - (PW + 17) * k);
        by = Math.round(height / 2F - PH * k / 2);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        enregistrer();
        super.removed();
    }

    // ---------------------------------------------------------------- dessin

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA0000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        zones.clear();
        hovered = ItemStack.EMPTY;
        tip = null;
        mx = (mouseX - bx) / k;
        my = (mouseY - by) / k;
        g.pose().pushPose();
        g.pose().translate(bx, by, 0);
        g.pose().scale(k, k, 1);
        if (e == null && !(etat.fermee && !etat.serveur)) onglets(g);
        image(g, T_COVER, -10, -10, 2 * PW + 20, PH + 20, 0);
        image(g, e == null && spread == 0 ? T_TITLE : T_LEFT, 0, 0, PW, PH, 0);
        image(g, T_RIGHT, PW, 0, PW, PH, 0);
        if (e != null) {
            photosAgent(g);
            ficheAgent(g);
        } else {
            Bien b = bien();
            if (b != null) {
                photos(g, b);
                fiche(g, b);
            } else if (spread == 0) {
                titre(g);
                liste(g, PW, 0);
            } else {
                liste(g, 0, LIGNES * (2 * spread - 1));
                liste(g, PW, LIGNES * 2 * spread);
            }
            feuille(g);
            navigation(g);
            if (zoom && b != null) grande(g, b);
        }
        g.pose().popPose();
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
        else if (tip != null) g.renderTooltip(font, Component.literal(tip), mouseX, mouseY);
    }

    /** Bande de toile en haut d'une page : titre au pochoir à gauche, petit texte à droite. */
    private void bandeau(GuiGraphics g, int x0, String gauche, String droite) {
        image(g, T_BAND, x0 + M, 9, CW, 15, 0);
        float w = width(droite, TEXTE, 1.1F), room = CW - 18 - w, t = Math.clamp(room / Math.max(1, width(gauche, TITRE, 1F)), 0.7F, 0.95F);
        text(g, fit(gauche, TITRE, t, room), TITRE, t, x0 + M + 6, 19.8F, PALE);
        text(g, droite, TEXTE, 1.1F, x0 + M + CW - 6 - w, 19.6F, PALE);
    }

    /** Image blanche peinte de cette couleur (bout de tissu, tampon). */
    private static void teinte(GuiGraphics g, ResourceLocation t, float x, float y, int w, int h, int c, float clair) {
        g.setColor((c >> 16 & 255) / 255F * clair, (c >> 8 & 255) / 255F * clair, (c & 255) / 255F * clair, 1F);
        image(g, t, x, y, w, h, 0);
        g.setColor(1F, 1F, 1F, 1F);
    }

    /** La couleur d'une catégorie, passée par le temps. */
    private static int fanee(int c) {
        int r = c >> 16 & 255, v = c >> 8 & 255, b = c & 255, gris = (3 * r + 6 * v + b) / 10;
        return (gris * 45 + r * 55) / 100 * 82 / 100 + 26 << 16 | (gris * 45 + v * 55) / 100 * 80 / 100 + 20 << 8 | (gris * 45 + b * 55) / 100 * 72 / 100 + 10;
    }

    private void onglets(GuiGraphics g) {
        Bien b = bien();
        onglet(g, 0, "Sommaire", biens.size(), 0xBCA878, b == null, 0);
        int y = 1;
        for (Categorie c : etat.categories) {
            int premier = -1, n = 0;
            for (int i = 0; i < biens.size(); i++) {
                if (biens.get(i).categorie != c.id()) continue;
                if (n++ == 0) premier = i;
            }
            onglet(g, y++, c.nom(), n, fanee(c.couleur()), b != null && b.categorie == c.id(), n == 0 ? -1 : sommaires() + premier);
        }
    }

    private void onglet(GuiGraphics g, int rang, String s, int n, int fond, boolean ici, int vers) {
        int x = 2 * PW + 3, y = 12 + rang * 21, w = ici ? 47 : 43;
        boolean over = vers >= 0 && in(x, y, w, 18);
        teinte(g, T_TAB[rang % 2], x, y, w, 18, fond, ici ? 1.15F : over ? 1.25F : 1F);
        int encre = (fond >> 16 & 255) * 3 + (fond >> 8 & 255) * 6 + (fond & 255) > 1150 ? INK : PALE;
        float room = w - 12, s1 = Math.clamp(room / Math.max(1, width(s, TEXTE, 1F)), 0.6F, 1.1F);
        text(g, fit(s, TEXTE, s1, room), TEXTE, s1, x + 9, y + 8.4F, encre);
        text(g, n == 0 ? "Aucun bien" : n == 1 ? "1 bien" : n + " biens", PETIT, 0.5F, x + 9, y + 15F, encre);
        if (vers >= 0) zone(x, y, w, 18, () -> aller(vers));
    }

    private void titre(GuiGraphics g) {
        centered(g, etat.reglages.agence(), TEXTE, 1.8F, PW / 2F, 71, CW, INK);
        String rayons = etat.categories.stream().map(c -> c.nom().toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.joining(", "));
        centered(g, etat.fermee && !etat.serveur ? "Cette agence a fermé" : etat.faction.isEmpty() || etat.faction.equals(etat.reglages.agence()) ? rayons : "Tenue par " + etat.faction, PETIT, 0.75F, PW / 2F, 81, CW, FAINT);
        int libres = (int) biens.stream().filter(b -> b.montre && b.etat == Immobilier.LIBRE).count(), n = (int) biens.stream().filter(b -> b.montre).count();
        centered(g, n == 0 ? "AUCUN BIEN POUR L'INSTANT" : (n == 1 ? "1 BIEN" : n + " BIENS") + ", DONT " + libres + (libres > 1 ? " LIBRES" : " LIBRE"),
                TITRE, 0.9F, PW / 2F, 170, CW, ROUILLE);
        centered(g, "Rien ne se signe dans ces pages.", TEXTE, 1.2F, PW / 2F, 181, CW, INK);
        centered(g, "Pour visiter, va trouver l'agent du bien.", TEXTE, 1.2F, PW / 2F, 190, CW, INK);
    }

    private void liste(GuiGraphics g, int x0, int de) {
        bandeau(g, x0, de == 0 ? "SOMMAIRE" : "SOMMAIRE (SUITE)", "");
        int x = x0 + M;
        for (int r = 0; r < LIGNES && de + r < biens.size(); r++) {
            Bien b = biens.get(de + r);
            int y = 28 + r * 31, to = sommaires() + de + r;
            boolean over = in(x, y, CW, 30);
            if (over) g.setColor(1.12F, 1.1F, 1.02F, 1F);
            image(g, T_ROW[(de + r) % 3], x, y, CW, 30, 0);
            g.setColor(1F, 1F, 1F, 1F);
            photo(g, b.photos.isEmpty() ? null : b.photos.get(0), true, x + 3, y + 2, 45, 26);
            image(g, T_TAPE[r % 2], x + 14, y - 2, 22, 6, r % 2 == 0 ? -4 : 5);
            String page = String.valueOf(2 * to + 1);
            float pw = width(page, TITRE, 0.75F), room = CW - 60 - pw;
            tampon(g, b.montre ? Immobilier.ETATS[b.etat] : "Caché", b.montre ? COULEUR_ETAT[b.etat] : 0xFF5C5140, x + CW - 25, y + 21.5F, 40, 11, 0.65F, r % 2 == 0 ? -2 : 2);
            text(g, page, TITRE, 0.75F, x + CW - 5 - pw, y + 11, ROUILLE);
            float s1 = Math.clamp(room / width(nom(b), TEXTE, 1F), 0.9F, 1.35F);
            text(g, fit(nom(b), TEXTE, s1, room), TEXTE, s1, x + 52, y + 12.5F, INK);
            Categorie c = etat.categorie(b.categorie);
            String sous = (c == null ? "" : c.nom()) + (b.terrain == null ? "" : ", " + b.terrain.surface() + " m²");
            float s2 = Math.clamp((CW - 98) / Math.max(1, width(sous, TEXTE, 1F)), 0.8F, 1F);
            text(g, fit(sous, TEXTE, s2, CW - 98), TEXTE, s2, x + 52, y + 23.5F, 0xFF4A3A26);
            zone(x, y, CW, 30, () -> aller(to));
        }
        if (de == 0 && biens.isEmpty()) centered(g, "Ces pages sont encore vierges.", TEXTE, 1.2F, x0 + PW / 2F, 80, CW, FAINT);
        if (de == 0 && (etat.admin || etat.moi != null && (etat.moi.droits() & Immobilier.AJOUTER) != 0)) {
            button(g, x, 187, 66, 12, "Ajouter un bien", ROUILLE, true, () -> ClientImmo.action(ImmobilierNetwork.AJOUTER, 0));
        }
        if (de == 0 && etat.admin) {
            button(g, x + 69, 187, 62, 12, "Gérer l'agence", 0, true, () -> minecraft.setScreen(new fr.pandoramc.station.client.ImmobilierAdminScreen(this, false)));
        }
    }

    private static String nom(Bien b) {
        return b.nom.isEmpty() ? "Bien sans nom" : b.nom;
    }

    /** Tampon à l'encre usée, un peu de travers, autour de (cx, cy). */
    private void tampon(GuiGraphics g, String s, int color, float cx, float cy, int w, int h, float size, float angle) {
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(angle));
        teinte(g, T_STAMP, -w / 2F, -h / 2F, w, h, color, 1F);
        centered(g, s.toUpperCase(Locale.ROOT), TITRE, size, 0, 3.4F * size, w - 6, PALE);
        g.pose().popPose();
    }

    /** Un tirage : la photo sur son papier déchiré ; un mot à la place tant qu'elle n'est pas là. */
    private void photo(GuiGraphics g, Photo p, boolean mini, int x, int y, int w, int h) {
        int bord = mini ? 2 : 4;
        g.fill(x + 1, y + 2, x + w + 1, y + h + 1, 0x50321E0A);
        image(g, mini ? T_FRAME_MINI : T_FRAME, x, y, w, h, 0);
        ResourceLocation t = p == null ? null : ClientImmo.image(p.id(), mini);
        // En attendant la grande, la petite agrandie.
        if (t == null && p != null && !mini) t = ClientImmo.image(p.id(), true);
        if (t != null) blit(g, t, x + bord, y + bord, w - 2 * bord, h - 2 * bord);
        else {
            g.fill(x + bord, y + bord, x + w - bord, y + h - bord, 0x70443826);
            centered(g, p == null ? "Pas de photo" : "…", TEXTE, w > 80 ? 1.5F : 0.8F, x + w / 2F, y + h / 2F + 2, w - 6, p == null && w > 80 ? PALE : INK);
        }
    }

    private void photos(GuiGraphics g, Bien b) {
        Categorie c = etat.categorie(b.categorie);
        bandeau(g, 0, c == null ? "BIEN" : c.nom().toUpperCase(Locale.ROOT), "N° " + b.id);
        photo = Math.clamp(photo, 0, Math.max(0, b.photos.size() - 1));
        Photo p = b.photos.isEmpty() ? null : b.photos.get(photo);
        image(g, T_BACK, 6, 25, 173, 106, 0);
        g.pose().pushPose();
        g.pose().translate(PW / 2F, 76, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(-0.7F));
        photo(g, p, false, -80, -46, 160, 91);
        image(g, T_TAPE[0], -90, -47, 26, 8, -32);
        image(g, T_TAPE[1], 63, -47, 28, 8, 34);
        g.pose().popPose();
        if (p != null) {
            zone(PW / 2F - 82, 29, 164, 94, () -> zoom = true);
            centered(g, p.legende(), CRAYON, 1.2F, PW / 2F, 141, CW, PENCIL);
        }
        int n = b.photos.size();
        if (n > 1) vignettes(g, b.photos, n, 147);
        if (!b.agentNom.isEmpty()) centered(g, "Présenté par " + b.agentNom, TEXTE, 1.2F, PW / 2F, 182, CW, INK);
    }

    /** Les photos en petit, sur une ligne ; {@code places} au-delà des photos = cases vides. */
    private void vignettes(GuiGraphics g, List<Photo> list, int places, int y) {
        int par = Math.max(4, places), w = Math.min(38, (CW - 3 * (par - 1)) / par), h = Math.round(w * 9 / 16F) + 1;
        float x0 = PW / 2F - (places * w + 3 * (places - 1)) / 2F;
        for (int i = 0; i < places; i++) {
            int x = Math.round(x0 + i * (w + 3)), n = i;
            if (i < list.size()) {
                if (i == photo) g.fill(x - 1, y - 1, x + w + 1, y + h + 1, ROUILLE);
                photo(g, list.get(i), true, x, y, w, h);
                zone(x, y, w, h, () -> choisir(n));
            } else {
                boolean over = in(x, y, w, h);
                g.fill(x, y, x + w, y + h, over ? 0x60D9A441 : 0x30604E38);
                centered(g, "+", TITRE, 1.2F, x + w / 2F, y + h / 2F + 4, w, FAINT);
                zone(x, y, w, h, this::viser);
            }
        }
    }

    private void choisir(int i) {
        garderLegende();
        photo = i;
        legende = null;
    }

    private void grande(GuiGraphics g, Bien b) {
        zones.clear();
        Photo p = b.photos.isEmpty() ? null : b.photos.get(photo);
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        g.fill(-2000, -2000, 4000, 4000, 0xDC0C0D10);
        g.pose().translate(PW + 17, PH / 2F, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(-0.6F));
        image(g, T_FRAME_BIG, -164, -104, 328, 206, 0);
        ResourceLocation t = p == null ? null : ClientImmo.image(p.id(), false);
        if (t == null && p != null) t = ClientImmo.image(p.id(), true);
        if (t != null) blit(g, t, -158, -98, 316, 178);
        if (p != null) centered(g, p.legende(), CRAYON, 1.5F, 0, 94, 300, PENCIL);
        g.pose().popPose();
        zone(-2000, -2000, 6000, 6000, () -> zoom = false);
    }

    private void fiche(GuiGraphics g, Bien b) {
        int x = PW + M;
        Categorie c = etat.categorie(b.categorie);
        bandeau(g, PW, etat.reglages.agence().toUpperCase(Locale.ROOT), "");
        image(g, T_SHEET, PW + 6, 26, 173, 158, 0);
        image(g, T_TAPE[1], PW + 20, 22, 28, 8, -5);
        int tw = 56;
        tampon(g, Immobilier.ETATS[b.etat], COULEUR_ETAT[b.etat], x + CW - tw / 2F, 41, tw, 16, 0.95F, 5);
        float room = CW - tw - 5, s = Math.clamp(room / width(nom(b), TEXTE, 1F), 1.1F, 2F);
        text(g, fit(nom(b), TEXTE, s, room), TEXTE, s, x + 1, 43, INK);
        text(g, fit(b.lieu, TEXTE, 1.05F, room), TEXTE, 1.05F, x + 1, 52, FAINT);
        g.fill(x, 56, x + CW, 57, 0x9980301C);
        int y = 59, n = 0;
        for (int i = 0; i < Immobilier.INFOS.length; i++) {
            if (c == null || (c.infos() >> i & 1) == 0 || b.info(i).isEmpty()) continue;
            int cx = x + n % 3 * (CW / 3);
            text(g, Immobilier.INFOS[i], PETIT, 0.58F, cx + 1, y + 6F, FAINT);
            text(g, fit(b.info(i), TEXTE, 1.15F, CW / 3F - 4), TEXTE, 1.15F, cx + 1, y + 14.8F, INK);
            if (++n % 3 == 0) {
                g.fill(x, y + 17, x + CW, y + 18, LINE);
                y += 18;
            }
        }
        if (n % 3 != 0) {
            g.fill(x, y + 17, x + CW, y + 18, LINE);
            y += 18;
        }
        boolean loyer = c != null && c.louer() && !b.loyer.isEmpty(), cession = c != null && c.ceder() && !b.cession.isEmpty();
        int fin = 183 - (b.note.isEmpty() ? 0 : 14) - (loyer ? 21 : 0) - (cession ? 21 : 0), max = Math.max(1, (fin - y - 3) / 8);
        List<Champ.Ligne> lignes = Champ.lignes(b.desc, CW, t -> width(t, TEXTE, 1.05F));
        for (int l = 0; l < lignes.size() && l < max; l++) {
            String t = b.desc.substring(lignes.get(l).from(), lignes.get(l).to()).stripTrailing();
            if (l == max - 1 && lignes.size() > max) t = fit(t + " …", TEXTE, 1.05F, CW);
            text(g, t, TEXTE, 1.05F, x + 1, y + 9 + l * 8, INK);
        }
        y += 6 + Math.min(max, lignes.size()) * 8;
        if (loyer) y = echange(g, "LOYER", b.loyer, c.rythme(), x, y);
        if (cession) y = echange(g, "CESSION", b.cession, "une seule fois", x, y);
        if (!loyer && !cession) {
            text(g, "Conditions à discuter avec l'agent", TEXTE, 1.3F, x + 1, y + 8, INK);
            y += 12;
        }
        if (!b.note.isEmpty()) {
            float ns = Math.clamp(CW / width(b.note, CRAYON, 1F), 0.7F, 1.25F);
            g.pose().pushPose();
            g.pose().translate(x, y + 11, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(-0.6F));
            text(g, fit(b.note, CRAYON, ns, CW), CRAYON, ns, 0, 0, 0xFF7A2216);
            g.pose().popPose();
        }
        if (!etat.peut(b, 0)) return;
        button(g, x, 187, 46, 12, "Modifier", ROUILLE, true, () -> modifier(b));
        sonnette(g, b.id, x + 49, 187, 46, 12);
    }

    /** L'agent du bien reprend sa sonnette ; le livre se ferme pour qu'il aille la poser. */
    private void sonnette(GuiGraphics g, int id, int x, int y, int w, int h) {
        if (in(x, y, w, h)) tip = "Reprendre la sonnette de ce bien";
        button(g, x, y, w, h, "Sonnette", 0, true, () -> {
            onClose();
            ClientImmo.action(ImmobilierNetwork.SONNETTE, id);
        });
    }

    /** Bandeau « LOYER : 6 conserves + 4 bouteilles, par semaine » ; renvoie le y suivant. */
    private int echange(GuiGraphics g, String mot, List<Lot> lots, String rythme, int x, int y) {
        image(g, T_PRICE, x, y, CW, 20, 0);
        image(g, T_PLATE, x + 2, y + 2, 34, 16, 0);
        centered(g, mot, TITRE, 0.75F, x + 19, y + 12.8F, 30, PALE);
        float rw = width(rythme, TEXTE, 0.9F), room = (CW - 46 - rw) / lots.size();
        for (int j = 0; j < lots.size(); j++) {
            Lot l = lots.get(j);
            float ix = x + 39 + j * room;
            item(g, l.item(), ix, y + 1.5F, 16);
            String q = String.valueOf(l.qte());
            text(g, q, TEXTE, 1.4F, ix + 18, y + 13.4F, INK);
            float apres = ix + 20 + width(q, TEXTE, 1.4F), reste = ix + room - 3 - apres;
            if (reste > 18) text(g, fit(name(l.item()), TEXTE, 0.9F, reste), TEXTE, 0.9F, apres + 1.5F, y + 12.4F, INK);
            if (in(ix, y, room - 2, 19)) hovered = l.item();
        }
        text(g, rythme, TEXTE, 0.9F, x + CW - 4 - rw, y + 12.4F, INK);
        return y + 21;
    }

    private void navigation(GuiGraphics g) {
        for (int p = 0; p < 2; p++) {
            if (spread == 0 && p == 0) continue;
            String s = String.valueOf(2 * spread + p + 1);
            text(g, s, TITRE, 0.75F, p == 0 ? M + 16 : 2 * PW - M - 16 - width(s, TITRE, 0.75F), 196.5F, FAINT);
        }
        if (spread > 0) {
            fleche(g, M, I_LEFT, () -> aller(spread - 1));
            boolean over = in(PW - M - 34, 187, 34, 13);
            text(g, "Sommaire", PETIT, 0.7F, PW - M - width("Sommaire", PETIT, 0.7F), 196.5F, over ? ROUILLE : FAINT);
            zone(PW - M - 34, 187, 34, 13, () -> aller(0));
        }
        if (spread < derniere()) fleche(g, 2 * PW - M - 12, I_RIGHT, () -> aller(spread + 1));
    }

    private void fleche(GuiGraphics g, int x, String[] dessin, Runnable action) {
        button(g, x, 187, 12, 12, "", ROUILLE, true, action);
        icon(g, dessin, x + 6, 193, PALE);
    }

    /** La feuille qui tourne : elle se replie vers le pli puis se déplie de l'autre côté. */
    private void feuille(GuiGraphics g) {
        float t = (Util.getMillis() - turnAt) / (float) TURN_MS;
        if (turnDir == 0 || t >= 1) return;
        boolean right = (turnDir > 0) == (t < 0.5F);
        int w = Math.round(PW * Math.abs(1 - 2 * t)), x = right ? PW : PW - w;
        if (w < 1) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        image(g, right ? T_RIGHT : T_LEFT, x, 0, w, PH, 0);
        g.fill(x + 1, 2, x + w - 1, PH - 2, (int) (0x50 * (1 - Math.abs(1 - 2 * t))) << 24);
        g.pose().popPose();
    }

    // ---------------------------------------------------------------- la fiche, remplie par l'agent

    private void modifier(Bien b) {
        // Une copie : la liste reçue du serveur ne bouge pas pendant qu'il écrit.
        e = Bien.load(b.save(registres()), registres());
        connues.clear();
        for (Photo p : e.photos) connues.add(p.id());
        nom = new Champ(e.nom, Immobilier.NOM);
        lieu = new Champ(e.lieu, Immobilier.LIEU);
        desc = new Champ(e.desc, Immobilier.DESC);
        note = new Champ(e.note, Immobilier.NOTE);
        habitant = new Champ(e.habitantNom, Immobilier.PSEUDO);
        for (int i = 1; i < infos.length; i++) infos[i] = new Champ(e.infos[i], Immobilier.INFO);
        legende = null;
        for (int i = 0; i < objets.length; i++) {
            List<Lot> l = i < Catalogues.MAX_PRIX ? e.loyer : e.cession;
            int j = i % Catalogues.MAX_PRIX;
            objets[i] = j < l.size() ? l.get(j).item() : ItemStack.EMPTY;
            quantites[i] = j < l.size() ? l.get(j).qte() : 1;
        }
        photo = volet = cible = 0;
        effacer = zoom = false;
        focus = null;
        openPicker();
        pageSound();
    }

    private static net.minecraft.core.HolderLookup.Provider registres() {
        return Minecraft.getInstance().level.registryAccess();
    }

    private void garderLegende() {
        if (e == null || legende == null || photo >= e.photos.size()) return;
        e.photos.set(photo, new Photo(e.photos.get(photo).id(), legende.value()));
    }

    /** Envoie la fiche au serveur, qui ne garde que ce que ce joueur a le droit de changer. */
    private void enregistrer() {
        if (e == null || Minecraft.getInstance().level == null || Minecraft.getInstance().getConnection() == null) return;
        garderLegende();
        e.nom = nom.value();
        e.lieu = lieu.value();
        e.desc = desc.value();
        e.note = note.value();
        e.habitantNom = habitant.value().strip();
        for (int i = 1; i < infos.length; i++) e.infos[i] = infos[i].value();
        e.loyer.clear();
        e.cession.clear();
        for (int i = 0; i < objets.length; i++) {
            if (!objets[i].isEmpty()) (i < Catalogues.MAX_PRIX ? e.loyer : e.cession).add(ImmobilierNetwork.image(new Lot(objets[i], quantites[i]), registres()));
        }
        CompoundTag t = e.save(registres());
        t.putIntArray("Connues", connues);
        ClientImmo.action(ImmobilierNetwork.ECRIRE, e.id, t);
    }

    private void finir() {
        enregistrer();
        e = null;
        focus = null;
        photo = 0;
        pageSound();
    }

    private void viser() {
        enregistrer();
        ClientImmo.action(ImmobilierNetwork.VISER, e.id);
    }

    private boolean droit(int d) {
        return etat.peut(e, d);
    }

    private void photosAgent(GuiGraphics g) {
        Categorie c = etat.categorie(e.categorie);
        int max = c == null ? 1 : c.photos(), n = e.photos.size();
        bandeau(g, 0, "PHOTOS DU BIEN", n + " sur " + max);
        photo = Math.clamp(photo, 0, Math.max(0, n - 1));
        Photo p = n == 0 ? null : e.photos.get(photo);
        image(g, T_BACK, 6, 25, 173, 99, 0);
        photo(g, p, false, M + 1, 29, CW - 2, 90);
        boolean peut = droit(Immobilier.PHOTOS);
        vignettes(g, e.photos, peut ? Math.max(max, n) : n, 127);
        if (p != null) {
            if (legende == null) legende = new Champ(p.legende(), Immobilier.LEGENDE);
            label(g, "Légende de la photo", legende, M, 157, CW);
            field(g, legende, CRAYON, 0.95F, PENCIL, M, 158, CW, 12, 9, "Le salon et le coin nuit…");
            button(g, M, 172, 80, 11, "Mettre en couverture", 0, photo > 0, this::couverture);
            if (peut) button(g, M + 83, 172, 80, 11, "Retirer la photo", 0, true, this::retirer);
        } else centered(g, "Prends jusqu'à " + max + " photos, sur place.", TEXTE, 1.2F, PW / 2F, 164, CW, FAINT);
        if (!peut) return;
        ItemStack appareil = new ItemStack(ImmobilierNetwork.appareil(etat.reglages));
        button(g, M, 186, CW, 14, "Prendre des photos", ROUILLE, n < max, this::viser);
        item(g, appareil, M + 26, 186.5F, 13);
    }

    private void couverture() {
        garderLegende();
        e.photos.add(0, e.photos.remove(photo));
        photo = 0;
        legende = null;
    }

    private void retirer() {
        e.photos.remove(photo);
        photo = Math.max(0, photo - 1);
        legende = null;
        if (focus != null && focus != nom && focus != lieu && focus != desc && focus != note) focus = null;
    }

    private void ficheAgent(GuiGraphics g) {
        int x = PW + M;
        image(g, T_BAND, x, 9, CW, 15, 0);
        if (volet != 2) image(g, T_SHEET, PW + 6, 26, 173, 158, 0);
        String[] volets = {"LA FICHE", "LES DÉTAILS", "L'ÉCHANGE"};
        for (int i = 0; i < 3; i++) {
            int v = i;
            tab(g, x + 1 + i * 54, 10, 53, volets[i], volet == i, () -> {
                volet = v;
                focus = null;
            });
        }
        if (volet == 0) textes(g, x);
        else if (volet == 1) details(g, x);
        else prix(g, x);
        if (volet == 2) return;
        button(g, x, 186, 78, 14, e.montre ? "Retirer du livre" : "Publier la fiche", 0, true, () -> e.montre = !e.montre);
        button(g, x + 82, 186, CW - 82, 14, "Voir la fiche", ROUILLE, true, this::finir);
    }

    /** Onglet sur une bande de toile : une plaque rouillée sous celui qui est ouvert. */
    @Override
    protected void tab(GuiGraphics g, float x, float y, float w, String s, boolean on, Runnable action) {
        if (on) image(g, T_PLATE, x, y, Math.round(w), 12, 0);
        centered(g, s, TITRE, 0.8F, x + w / 2, y + 8.8F, w - 5, on || in(x, y, w, 12) ? 0xFFFFF6DC : PALE);
        zone(x, y, w, 12, action);
    }

    private void textes(GuiGraphics g, int x) {
        label(g, "Nom", nom, x, 33, CW);
        field(g, nom, TEXTE, 1.25F, INK, x, 35, CW, 13, 9, "Le deuxième sur rue…");
        label(g, "Où c'est", lieu, x, 57, CW);
        field(g, lieu, TEXTE, 1F, INK, x, 59, CW, 12, 8, "Immeuble gris, 2e étage, porte de droite…");
        label(g, "Description", desc, x, 80, CW);
        field(g, desc, TEXTE, 1F, INK, x, 82, CW, 52, 8, "L'état, ce qu'il y a dedans, les bons et les mauvais côtés…");
        label(g, "Annotation au crayon", note, x, 143, CW);
        field(g, note, CRAYON, 0.95F, PENCIL, x, 145, CW, 13, 9, "Le voisin du dessous ronfle…");
        centered(g, e.montre ? "Tous les joueurs voient cette fiche." : "Cette fiche est cachée : toi seul la vois, avec les administrateurs.", TEXTE, 1.05F,
                x + CW / 2F, 175, CW, e.montre ? 0xFF2F6B3A : FAINT);
    }

    private void choix(GuiGraphics g, int x, int y, int w, String s, boolean on, boolean actif, Runnable action) {
        button(g, x, y, w, 12, s, on ? ROUILLE : 0, on || actif, actif ? action : () -> {});
    }

    private void details(GuiGraphics g, int x) {
        text(g, "Catégorie", PETIT, 0.62F, x, 33, FAINT);
        int n = etat.categories.size(), w = (CW - 2 * (Math.min(4, n) - 1)) / Math.min(4, n), y = 35;
        for (int i = 0; i < n; i++) {
            Categorie c = etat.categories.get(i);
            choix(g, x + i % 4 * (w + 2), y + i / 4 * 14, w, c.nom(), e.categorie == c.id(), etat.admin || etat.moi != null && etat.moi.gere(c.id()),
                    () -> e.categorie = c.id());
        }
        y += (n + 3) / 4 * 14 + 8;
        text(g, "État", PETIT, 0.62F, x, y, FAINT);
        for (int i = 0; i < 3; i++) {
            int v = i;
            choix(g, x + i * 33, y + 2, 32, Immobilier.ETATS[i], e.etat == i, droit(Immobilier.ETAT), () -> {
                e.etat = v;
                if (v == Immobilier.LIBRE) habitant = new Champ("", Immobilier.PSEUDO);
            });
        }
        text(g, "Habitant", PETIT, 0.62F, x + 101, y, FAINT);
        if (droit(Immobilier.ETAT)) field(g, habitant, TEXTE, 0.95F, INK, x + 101, y + 2, 62, 12, 7, "Son pseudo…");
        else text(g, fit(e.habitantNom.isEmpty() ? "Personne" : e.habitantNom, TEXTE, 0.95F, 62), TEXTE, 0.95F, x + 101, y + 10, INK);
        y += 22;
        Categorie c = etat.categorie(e.categorie);
        int r = 0;
        for (int i = 1; i < infos.length; i++) {
            if (c == null || (c.infos() >> i & 1) == 0) continue;
            int cx = x + r % 3 * 55, cy = y + r / 3 * 21;
            text(g, Immobilier.INFOS[i], PETIT, 0.62F, cx, cy, FAINT);
            field(g, infos[i], TEXTE, 0.95F, INK, cx, cy + 2, 53, 11, 7, "…");
            r++;
        }
        y += (r + 2) / 3 * 21 + 4;
        text(g, "Terrain", PETIT, 0.62F, x, y, FAINT);
        String t = e.terrain == null ? "Pas encore mesuré :" : e.terrain.largeur() + " × " + e.terrain.longueur() + " blocs, soit " + e.terrain.surface() + " m²";
        text(g, t, TEXTE, 0.95F, x, y + 10, INK);
        text(g, e.terrain == null ? "il faut le mètre ruban." : "Pour changer : le mètre ruban.", TEXTE, 0.95F, x, y + 20, ROUILLE);
        sonnette(g, e.id, x + 93, y - 1, 70, 13);
        if (!droit(Immobilier.SUPPRIMER)) return;
        button(g, x + 93, y + 15, 70, 11, effacer ? "Confirmer ?" : "Supprimer le bien", effacer ? ROUILLE : 0, true, () -> {
            if (!effacer) {
                effacer = true;
                return;
            }
            int id = e.id;
            e = null;
            ClientImmo.action(ImmobilierNetwork.SUPPRIMER, id);
        });
    }

    private void prix(GuiGraphics g, int x) {
        Categorie c = etat.categorie(e.categorie);
        boolean louer = c != null && c.louer(), ceder = c != null && c.ceder(), peut = droit(Immobilier.PRIX);
        if (louer && !ceder) cible %= Catalogues.MAX_PRIX;
        else if (ceder && !louer) cible = cible % Catalogues.MAX_PRIX + Catalogues.MAX_PRIX;
        if (!louer && !ceder || !peut) {
            centered(g, peut ? "Cette catégorie ne se loue pas et ne se cède pas." : "Tu n'as pas le droit de changer l'échange.", TEXTE, 1F, x + CW / 2F, 90, CW, FAINT);
        } else {
            int y = 27;
            for (int m = 0; m < 2; m++) {
                if (m == 0 ? !louer : !ceder) continue;
                text(g, m == 0 ? "LOYER" : "CESSION", TITRE, 0.65F, x, y + 9, ROUILLE);
                text(g, m == 0 ? c.rythme() : "une fois", TEXTE, 0.85F, x, y + 16.5F, FAINT);
                for (int j = 0; j < Catalogues.MAX_PRIX; j++) caseObjet(g, m * Catalogues.MAX_PRIX + j, x + 34 + j * 44, y);
                y += 21;
            }
            image(g, T_BAND, x, y + 2, CW, 14, 0);
            picker(g, x, y - 7, CW, (180 - y - 37) / 19, this::prendre);
        }
        button(g, x, 186, CW, 14, "Voir la fiche", ROUILLE, true, this::finir);
    }

    private void prendre(ItemStack stack) {
        objets[cible] = stack.copyWithCount(1);
        int de = cible / Catalogues.MAX_PRIX * Catalogues.MAX_PRIX;
        for (int s = cible + 1; s < de + Catalogues.MAX_PRIX; s++) {
            if (!objets[s].isEmpty()) continue;
            cible = s;
            break;
        }
    }

    /** Un objet demandé : clic = la grille le remplit ; − et + pour la quantité (Maj : de 10 en 10), × pour le vider. */
    private void caseObjet(GuiGraphics g, int s, int x, int y) {
        if (cible == s) g.fill(x - 1, y - 1, x + 43, y + 20, MUSTARD);
        image(g, T_CELL, x, y, 42, 19, 0);
        zone(x, y, 42, 19, () -> cible = s);
        if (objets[s].isEmpty()) {
            centered(g, "+ Objet", PETIT, 0.7F, x + 21, y + 12, 38, PALE);
            return;
        }
        item(g, objets[s], x + 1, y + 1.5F, 16);
        if (in(x, y, 18, 19)) hovered = objets[s];
        centered(g, String.valueOf(quantites[s]), TEXTE, 1.1F, x + 30, y + 8, 16, PALE);
        button(g, x + 19, y + 10, 7, 7, "−", 0, quantites[s] > 1, () -> compter(s, -1));
        button(g, x + 27, y + 10, 7, 7, "+", 0, quantites[s] < Catalogues.MAX_QTE, () -> compter(s, 1));
        button(g, x + 35, y + 10, 6, 7, "×", 0, true, () -> {
            objets[s] = ItemStack.EMPTY;
            quantites[s] = 1;
            cible = s;
        });
    }

    private void compter(int s, int by) {
        int pas = hasShiftDown() ? 10 : 1;
        quantites[s] = Math.clamp(by > 0 && pas == 10 && quantites[s] == 1 ? 10 : quantites[s] + by * pas, 1, Catalogues.MAX_QTE);
    }

    // ---------------------------------------------------------------- souris et clavier

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        mx = (float) ((x - bx) / k);
        my = (float) ((y - by) / k);
        boolean arme = effacer;
        for (int i = zones.size() - 1; i >= 0; i--) {
            Zone z = zones.get(i);
            if (!in(z.x(), z.y(), z.w(), z.h())) continue;
            if (volet != 2) focus = null;
            z.action().run();
            if (arme) effacer = false;
            return true;
        }
        focus = null;
        effacer = false;
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0 || zoom) return true;
        int sens = dy > 0 ? -1 : 1;
        if (e == null) aller(spread + sens);
        else if (volet == 2) scrollPicker(sens);
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        return focus != null && focus.typed(c);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (zoom) zoom = false;
            else if (e != null) finir();
            else return super.keyPressed(key, scan, mods);
            return true;
        }
        if (focus != null) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) focus = null;
            else if (key == GLFW.GLFW_KEY_TAB && volet == 0) focus = focus == nom ? lieu : focus == lieu ? desc : focus == desc ? note : nom;
            else focus.key(key);
            return true;
        }
        if (e == null) {
            boolean gauche = key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_A || key == GLFW.GLFW_KEY_Q;
            if (gauche || key == GLFW.GLFW_KEY_RIGHT || key == GLFW.GLFW_KEY_D) {
                Bien b = bien();
                if (zoom && b != null && !b.photos.isEmpty()) photo = Math.floorMod(photo + (gauche ? -1 : 1), b.photos.size());
                else aller(spread + (gauche ? -1 : 1));
                return true;
            }
            if (Minecraft.getInstance().options.keyInventory.matches(key, scan)) {
                onClose();
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }
}

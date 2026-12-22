package fr.pandoramc.profil.client;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import fr.pandoramc.catalogue.Catalogues.Lot;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Categorie;
import fr.pandoramc.immobilier.ImmobilierNetwork;
import fr.pandoramc.immobilier.client.ClientImmo;
import fr.pandoramc.personnage.client.PlayerSkins;
import fr.pandoramc.profil.Joueurs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * F6 › Profils des joueurs (staff) : tous les joueurs déjà venus, à gauche, avec recherche, tri et choix de la faction ;
 * le personnage choisi au milieu et, à droite, sa fiche, son logement ou ses dépendances.
 */
public class JoueursScreen extends FeuilleScreen {
    private record Joueur(UUID id, String pseudo, String nom, boolean enLigne, String faction, int couleur) {
        String titre() {
            return !nom.isEmpty() ? nom : pseudo.isEmpty() ? "Joueur inconnu" : pseudo;
        }
    }

    /** Une ligne de la liste : un joueur, ou le titre d'un groupe. */
    private record Ligne(Joueur joueur, String groupe, long nombre, int couleur) {
        float hauteur() {
            return joueur == null ? 40 : 62;
        }
    }

    private static final String[] TRIS = {"De A à Z", "Par faction", "En ligne d’abord"};
    private static final String TOUTES = "Toutes les factions", SANS = "Sans faction";
    private static final String[] ONGLETS = {"Fiche", "Logement", "Dépendances"};
    private static final float LX = 24, LW = 392, LY = 186, LH = 690;
    private static final EquipmentSlot[] VETEMENTS = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};

    /** Le tri choisi reste le même d'une ouverture à l'autre. */
    private static int tri;

    private final Screen parent;
    private List<Joueur> joueurs;
    private List<Ligne> lignes = List.of();
    private String recherche = "", faction = TOUTES;
    /** Feuille montrée à droite (voir {@link #ONGLETS}) : elle reste la même d'un joueur à l'autre. */
    private int onglet;
    private int logement;
    private List<Bien> logements = List.of();
    private List<Categorie> categories = List.of();
    /** Le bien qu'on propose de retirer : il faut cliquer deux fois. */
    private int retirer;
    /** Liste déroulante ouverte : 0 aucune, 1 tri, 2 factions, 3 biens à attribuer. */
    private int menu;
    private float defile, menuDefile;
    private boolean barre, tire;
    private float angle = -22, vise = -22;
    private UUID choisi;
    private CompoundTag profil;
    private RemotePlayer modele;

    public JoueursScreen(Screen parent) {
        super("Profils des joueurs", "fond_profil");
        this.parent = parent;
        PacketDistributor.sendToServer(new Joueurs.DemandePayload(""));
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // --- Données -------------------------------------------------------------------------------

    public static void recevoir(CompoundTag data) {
        if (!(Minecraft.getInstance().screen instanceof JoueursScreen s)) return;
        if (data.contains("joueurs")) s.liste(data.getList("joueurs", Tag.TAG_COMPOUND));
        else if (data.hasUUID("id") && data.getUUID("id").equals(s.choisi)) s.profil(data);
    }

    private void liste(ListTag tous) {
        joueurs = new ArrayList<>();
        for (int i = 0; i < tous.size(); i++) {
            CompoundTag o = tous.getCompound(i);
            joueurs.add(new Joueur(o.getUUID("id"), o.getString("pseudo"), o.getString("nom"), o.getBoolean("enligne"),
                    o.getString("faction"), 0xFF000000 | o.getInt("couleur")));
        }
        trier();
        for (Ligne l : lignes) {
            if (l.joueur == null) continue;
            choisir(l.joueur);
            break;
        }
    }

    private void profil(CompoundTag data) {
        profil = data;
        modele = null;
        retirer = 0;
        if (minecraft.level == null) return;
        List<Bien> biens = new ArrayList<>();
        List<Categorie> cats = new ArrayList<>();
        for (Tag t : data.getList("logements", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            biens.add(Bien.load(c, minecraft.level.registryAccess()));
            cats.add(c.contains("Categorie") ? Categorie.load(c.getCompound("Categorie")) : null);
        }
        logements = biens;
        categories = cats;
        logement = Mth.clamp(logement, 0, Math.max(0, biens.size() - 1));
        UUID id = data.getUUID("id");
        String pseudo = data.getString("pseudo");
        PlayerSkins.set(id, data.getString("skin"), data.getBoolean("slim"));
        modele = new RemotePlayer(minecraft.level, new GameProfile(id, pseudo.isEmpty() ? "?" : pseudo));
        // très loin sous le monde : le jeu n'écrit pas le pseudo au-dessus de sa tête
        modele.setPos(0, -4000, 0);
        CompoundTag v = data.getCompound("vetements");
        for (int i = 0; i < VETEMENTS.length; i++) {
            if (v.contains(String.valueOf(i))) {
                modele.setItemSlot(VETEMENTS[i], ItemStack.parseOptional(minecraft.level.registryAccess(), v.getCompound(String.valueOf(i))));
            }
        }
    }

    private void choisir(Joueur j) {
        if (j.id.equals(choisi)) return;
        choisi = j.id;
        logement = 0;
        if (menu == 3) menu = 0;
        profil = null;
        modele = null;
        angle = vise = -22;
        PacketDistributor.sendToServer(new Joueurs.DemandePayload(j.id.toString()));
    }

    /** Sans accents ni majuscules, pour chercher et trier. */
    private static String simple(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private void trier() {
        List<Joueur> l = new ArrayList<>();
        String q = simple(recherche.strip());
        for (Joueur j : joueurs == null ? List.<Joueur>of() : joueurs) {
            if (!faction.equals(TOUTES) && !(faction.equals(SANS) ? j.faction.isEmpty() : j.faction.equals(faction))) continue;
            if (simple(j.pseudo).contains(q) || simple(j.nom).contains(q)) l.add(j);
        }
        Comparator<Joueur> ordre = Comparator.comparing((Joueur j) -> simple(j.titre())).thenComparing(j -> simple(j.pseudo));
        if (tri == 1) ordre = Comparator.comparing((Joueur j) -> j.faction.isEmpty()).thenComparing(j -> simple(j.faction)).thenComparing(ordre);
        if (tri == 2) ordre = Comparator.comparing((Joueur j) -> !j.enLigne).thenComparing(ordre);
        l.sort(ordre);
        List<Ligne> out = new ArrayList<>();
        String groupe = null;
        for (Joueur j : l) {
            String g = tri == 1 ? (j.faction.isEmpty() ? SANS : j.faction) : tri == 2 ? (j.enLigne ? "En ligne" : "Hors ligne") : null;
            if (g != null && !g.equals(groupe)) {
                long n = tri == 1 ? l.stream().filter(o -> o.faction.equals(j.faction)).count() : l.stream().filter(o -> o.enLigne == j.enLigne).count();
                out.add(new Ligne(null, g, n, tri == 1 ? (j.faction.isEmpty() ? 0xFF8C867A : j.couleur) : j.enLigne ? 0xFF8FC45A : 0xFF8C867A));
                groupe = g;
            }
            out.add(new Ligne(j, null, 0, 0));
        }
        lignes = out;
        defile = 0;
    }

    // --- Dessin --------------------------------------------------------------------------------

    @Override
    void page(GuiGraphics g) {
        bandeau(g, "Menu", "Profils des joueurs");
        champ(g);
        dessinerListe(g);
        dessinerProfil(g);
        float moitie = (LW - 8) / 2;
        deroulant(g, 1, LX, 130, moitie, TRIS[tri]);
        deroulant(g, 2, LX + moitie + 8, 130, moitie, faction);
        if (menu == 3) ouvert(g, vw - 392 + 34, 230, 276);
        else if (menu != 0) ouvert(g, menu == 1 ? LX : LX + moitie + 8, 178, menu == 1 ? moitie : 280);
    }

    private void champ(GuiGraphics g) {
        rect(g, LX, 76, LW, 46, 0xFF0F0E0C);
        rect(g, LX + 3, 79, LW - 6, 40, 0xFF2B2924);
        icone(g, "search", LX + 24, 99, 22, 0xFFB8AE94);
        boolean vide = recherche.isEmpty();
        texte(g, vide ? "Cherche un pseudo ou un nom" : recherche, TEXTE, 15, LX + 44, 99, vide ? 0xFFB8AE94 : CREME, false);
        if (net.minecraft.Util.getMillis() / 500 % 2 == 0) rect(g, LX + 44 + (vide ? -3 : largeur(recherche, TEXTE, 15) + 2), 89, 2, 20, CREME);
        if (!vide) {
            texteCentre(g, "×", TEXTE, 22, LX + LW - 24, 98, CREME, false);
            zone(LX + LW - 46, 76, 46, 46, () -> {
                recherche = "";
                trier();
            });
        }
    }

    private void deroulant(GuiGraphics g, int quel, float x, float y, float w, String valeur) {
        teinte(g, "bouton_gris", x, y, w, 46, false, dessus(x, y, w, 46) || menu == quel ? 0xFFFFFFFF : 0xFFE0E0E0);
        texte(g, tenir(valeur, 15, w - 52), TEXTE, 15, x + 16, y + 23, CREME, true);
        tourner(g, x + w - 22, y + 23, menu == quel ? 90 : -90, () -> icone(g, "ui_gauche", x + w - 22, y + 23, 18, CREME));
        zone(x, y, w, 46, () -> {
            clic();
            menu = menu == quel ? 0 : quel;
            menuDefile = 0;
        });
    }

    private List<String> choix() {
        if (menu == 1) return List.of(TRIS);
        if (menu == 3) {
            List<String> biens = new ArrayList<>();
            for (Tag t : vides()) {
                String nom = ((CompoundTag) t).getString("Nom"), lieu = ((CompoundTag) t).getString("Lieu");
                biens.add((nom.isEmpty() ? "Bien sans nom" : nom) + (lieu.isEmpty() ? "" : ", " + lieu));
            }
            return biens;
        }
        TreeSet<String> noms = new TreeSet<>(Comparator.comparing(JoueursScreen::simple).thenComparing(s -> s));
        for (Joueur j : joueurs == null ? List.<Joueur>of() : joueurs) if (!j.faction.isEmpty()) noms.add(j.faction);
        List<String> out = new ArrayList<>(noms);
        out.add(0, TOUTES);
        out.add(SANS);
        return out;
    }

    private void ouvert(GuiGraphics g, float x, float y, float w) {
        // cliquer ailleurs referme
        zone(0, -oy, vw, 900 + 2 * oy, () -> menu = 0);
        List<String> choix = choix();
        int visibles = Math.min(10, choix.size());
        menuDefile = Mth.clamp(menuDefile, 0, choix.size() - visibles);
        int debut = Math.round(menuDefile);
        g.pose().pushPose();
        g.pose().translate(0, 0, 800);
        rect(g, x, y, w, visibles * 40 + 8, 0xFF0F0E0C);
        rect(g, x + 2, y + 2, w - 4, visibles * 40 + 4, 0xFF35332D);
        for (int i = 0; i < visibles; i++) {
            int n = debut + i;
            String s = choix.get(n);
            float cy = y + 4 + i * 40;
            boolean on = menu == 1 ? n == tri : menu == 2 && s.equals(faction);
            if (dessus(x + 4, cy, w - 8, 40)) rect(g, x + 4, cy, w - 8, 40, 0x26FFFFFF);
            if (on) icone(g, "ui_coche", x + 20, cy + 20, 18, 0xFFB9DC8C);
            texte(g, tenir(s, 15, w - 50), TEXTE, 15, x + 36, cy + 20, CREME, false);
            int quel = menu;
            zone(x + 4, cy, w - 8, 40, () -> {
                clic();
                if (quel == 3) {
                    menu = 0;
                    CompoundTag qui = new CompoundTag();
                    qui.putUUID("Joueur", choisi);
                    loger(((CompoundTag) vides().get(n)).getInt("Id"), qui);
                    return;
                }
                if (quel == 1) tri = n;
                else faction = s;
                menu = 0;
                trier();
            });
        }
        if (choix.size() > visibles) {
            float h = visibles * 40, b = h * visibles / choix.size();
            rect(g, x + w - 7, y + 4 + (h - b) * debut / (choix.size() - visibles), 3, b, 0x90F1E8CF);
        }
        g.pose().popPose();
    }

    /** Coupe un texte trop long avec « … ». */
    private String tenir(String s, float taille, float w) {
        return tenir(s, TEXTE, taille, w);
    }

    private String tenir(String s, ResourceLocation police, float taille, float w) {
        if (largeur(s, police, taille) <= w) return s;
        while (s.length() > 1 && largeur(s + "…", police, taille) > w) s = s.substring(0, s.length() - 1);
        return s.strip() + "…";
    }

    private float total() {
        float h = 0;
        for (Ligne l : lignes) h += l.hauteur();
        return h;
    }

    private void dessinerListe(GuiGraphics g) {
        rect(g, LX, LY, LW, LH, 0xFF0F0E0C);
        rect(g, LX + 3, LY + 3, LW - 6, LH - 6, 0xF0242320);
        if (joueurs == null || lignes.isEmpty()) {
            texteCentre(g, joueurs == null ? "Chargement…" : "Personne ne correspond.", MAIN, 28, LX + LW / 2, LY + 60, CREME, false);
            return;
        }
        float haut = LY + 6, vue = LH - 12, total = total();
        defile = Mth.clamp(defile, 0, Math.max(0, total - vue));
        g.enableScissor(Math.round(LX * k), Math.round((haut + oy) * k), Math.round((LX + LW) * k), Math.round((haut + vue + oy) * k));
        float y = haut - defile;
        for (Ligne l : lignes) {
            float h = l.hauteur();
            if (y + h > haut && y < haut + vue) {
                if (l.joueur == null) {
                    rect(g, LX + 18, y + 13, 5, 18, l.couleur);
                    String n = " (" + l.nombre + ")";
                    texte(g, tenir(l.groupe, POCHOIR, 18, LW - 66 - largeur(n, POCHOIR, 18)) + n, POCHOIR, 18, LX + 32, y + 22, CREME, false);
                } else {
                    ligne(g, l.joueur, LX + 8, y, LW - 28, h - 4);
                    // la zone cliquable ne dépasse pas de la liste
                    float z0 = Math.max(y, haut), z1 = Math.min(y + h - 4, haut + vue);
                    zone(LX + 8, z0, LW - 28, z1 - z0, () -> {
                        papier();
                        choisir(l.joueur);
                    });
                }
            }
            y += h;
        }
        g.disableScissor();
        if (total > vue) {
            float b = Math.max(40, vue * vue / total), by = haut + (vue - b) * defile / (total - vue);
            rect(g, LX + LW - 14, haut, 6, vue, 0x30FFFFFF);
            rect(g, LX + LW - 14, by, 6, b, barre ? CREME : 0xFFB8AE94);
            zone(LX + LW - 20, haut, 18, vue, () -> {
                barre = true;
                glisserBarre();
            });
        }
    }

    private void glisserBarre() {
        float haut = LY + 6, vue = LH - 12, total = total(), b = Math.max(40, vue * vue / total);
        defile = Mth.clamp((my - haut - b / 2) / (vue - b), 0, 1) * (total - vue);
    }

    private void ligne(GuiGraphics g, Joueur j, float x, float y, float w, float h) {
        boolean on = j.id.equals(choisi);
        if (on) image(g, "bout1", x, y, w, h, false);
        else rect(g, x, y, w, h, dessus(x, y, w, h) && menu == 0 ? 0x26FFFFFF : 0x10FFFFFF);
        disque(g, x + 20, y + h / 2, 6, j.enLigne ? (on ? 0xFF4C7A22 : 0xFF8FC45A) : on ? 0xFF8A7850 : 0xFF5C574C);
        float tx = x + 38;
        texte(g, tenir(j.titre(), MAIN, 26, w - 60), MAIN, 26, tx, y + 19, on ? ENCRE : CREME, false);
        String pseudo = j.pseudo.isEmpty() ? "Pseudo inconnu" : j.pseudo;
        texte(g, tenir(pseudo, 13, 150), TEXTE, 13, tx, y + 43, on ? ENCRE2 : 0xFFB8AE94, false);
        if (j.faction.isEmpty()) return;
        String f = tenir(j.faction, 13, w - 60 - 150 - 24);
        float fx = x + w - 18 - largeur(f, TEXTE, 13);
        texte(g, f, TEXTE, 13, fx, y + 43, on ? ENCRE2 : CREME, false);
        rect(g, fx - 14, y + 38, 9, 9, j.couleur);
    }

    private void dessinerProfil(GuiGraphics g) {
        float fx = vw - 392, cx = (LX + LW + fx) / 2;
        if (profil == null) {
            if (choisi != null) texteCentre(g, "Chargement…", MAIN, 34, cx, 440, CREME, true);
            return;
        }
        if (!tire) angle += (vise - angle) * 0.2F;
        image(g, "ombre_sol", cx - 200, 760, 400, 62, true);
        if (modele != null) personnage(g, modele, cx, 790, 345, angle, 300);
        zone(cx - 190, 100, 380, 710, () -> tire = true);
        bouton(g, "", "ui_gauche", cx - 180, 830, 56, 48, 15, false, () -> vise -= 45);
        texteCentre(g, "Glisse pour le tourner", TEXTE, 15, cx, 854, CREME, true);
        bouton(g, "", "ui_droite", cx + 124, 830, 56, 48, 15, false, () -> vise += 45);

        CompoundTag f = profil.getCompound("fiche");
        String pseudo = profil.getString("pseudo");
        String prenom = f.getString("prenom").isEmpty() ? pseudo.isEmpty() ? "ce joueur" : pseudo : f.getString("prenom");
        onglets(g, prenom);
        if (onglet == 0) fiche(g, f, pseudo.isEmpty() ? "Joueur inconnu" : pseudo, fx, 84, "Ce joueur n’a pas encore créé son personnage.");
        else {
            pose(g, "fiche", fx, 84, 344, 600);
            image(g, "ruban", fx + 124, 76, 96, 24, false);
            texte(g, ONGLETS[onglet], MAIN_GRAND, 46, fx + 34, 146, ENCRE, false);
            if (onglet == 1) logement(g, fx + 34, 180, 276);
            else dependances(g, fx + 34, 180, 276);
        }
        // étiquette du staff, sous la feuille
        float y = 706, w = 344;
        boolean enLigne = profil.getBoolean("enligne");
        rect(g, fx, y + 6, w, 132, 0x70000000);
        rect(g, fx, y, w, 132, 0xFF0F0E0C);
        rect(g, fx + 3, y + 3, w - 6, 126, 0xFF2B2924);
        info(g, "Pseudo", pseudo.isEmpty() ? "Inconnu" : pseudo, fx + 20, y + 26, w - 40, CREME);
        String grade = f.getString("grade");
        info(g, "Grade de faction", grade.isEmpty() ? "Aucun" : grade, fx + 20, y + 66, w - 40, CREME);
        info(g, "Dernière visite", enLigne ? "En ligne" : ilYA(profil.getLong("absent")), fx + 20, y + 106, w - 40, enLigne ? 0xFFB9DC8C : CREME);
    }

    /** En haut à droite : les feuilles du joueur, puis ses compétences et ses quêtes, qui s'ouvrent en grand. */
    private void onglets(GuiGraphics g, String prenom) {
        int accros = 0;
        for (Tag t : profil.getList("dependances", Tag.TAG_COMPOUND)) if (((CompoundTag) t).getBoolean("dependant")) accros++;
        int[] nombre = {0, logements.size(), accros};
        String[] noms = {ONGLETS[0], ONGLETS[1], ONGLETS[2], "Compétences", "Quêtes"};
        float[] larg = {84, 136, 166, 138, 100};
        float x = vw - 24;
        for (float l : larg) x -= l + 6;
        x += 6;
        for (int i = 0; i < noms.length; i++) {
            int o = i;
            String s = noms[i] + (i < 3 && nombre[i] > 0 ? " (" + nombre[i] + ")" : "");
            bouton(g, s, null, x, 14, larg[i], 44, 15, i == onglet, () -> {
                if (o < 3) {
                    onglet = o;
                    retirer = 0;
                    return;
                }
                Exemples.charger();
                minecraft.setScreen(o == 3 ? new CompetencesScreen(this, modele, prenom) : new QuetesScreen(this, prenom));
            });
            x += larg[i] + 6;
        }
    }

    // --- Logement ------------------------------------------------------------------------------

    private ListTag vides() {
        return profil == null ? new ListTag() : profil.getList("vides", Tag.TAG_COMPOUND);
    }

    /** Attribue ou retire un bien, puis redemande le profil. */
    private void loger(int bien, CompoundTag qui) {
        ClientImmo.action(ImmobilierNetwork.HABITER, bien, qui);
        PacketDistributor.sendToServer(new Joueurs.DemandePayload(choisi.toString()));
    }

    private void logement(GuiGraphics g, float x, float y, float w) {
        boolean admin = profil.getBoolean("attribuer");
        if (admin) {
            boolean aucun = vides().isEmpty();
            bouton(g, aucun ? "Aucun bien à attribuer" : "Attribuer un logement", null, x, y, w, 44, 15, false, () -> {
                menu = aucun ? 0 : 3;
                menuDefile = 0;
            });
            y += 58;
        }
        if (logements.isEmpty()) {
            paragraphe(g, "Aucun logement à son nom dans le catalogue immobilier.", MAIN, 28, 33, x, y, w, ENCRE);
            return;
        }
        Bien b = logements.get(logement);
        Categorie c = categories.get(logement);
        float ph = w * 9 / 16;
        rect(g, x, y, w, ph, 0xFF47443C);
        ResourceLocation photo = b.photos.isEmpty() ? null : ClientImmo.image(b.photos.get(0).id(), true);
        if (photo != null) {
            g.pose().pushPose();
            g.pose().translate(x + 4, y + 4, 0);
            g.pose().scale(w - 8, ph - 8, 1);
            g.blit(photo, 0, 0, 0, 0, 1, 1, 1, 1);
            g.pose().popPose();
        } else texteCentre(g, b.photos.isEmpty() ? "Pas de photo" : "…", TEXTE, 15, x + w / 2, y + ph / 2, CREME, false);
        int n = logements.size();
        if (n > 1) {
            bouton(g, "", "ui_gauche", x + 8, y + ph - 46, 44, 38, 15, false, () -> changer(-1));
            bouton(g, "", "ui_droite", x + w - 52, y + ph - 46, 44, 38, 15, false, () -> changer(1));
            texteCentre(g, (logement + 1) + " sur " + n, TEXTE, 15, x + w / 2, y + ph - 26, CREME, true);
        }
        y += ph + 24;
        String nom = b.nom.isEmpty() ? "Bien sans nom" : b.nom;
        texte(g, nom, MAIN, Math.min(32, 32 * w / Math.max(1, largeur(nom, MAIN, 32))), x, y, ENCRE, false);
        y += 22;
        y = ligne(g, "Où", b.lieu.isEmpty() ? "Non précisé" : b.lieu, x, y, w);
        y = ligne(g, "Type", c == null ? "Inconnu" : c.nom(), x, y, w);
        y = ligne(g, "Surface", b.terrain == null ? "Non délimité" : b.info(0), x, y, w);
        if (!b.loyer.isEmpty()) {
            StringBuilder s = new StringBuilder();
            for (Lot l : b.loyer) s.append(s.isEmpty() ? "" : " + ").append(l.qte()).append(' ').append(l.item().getHoverName().getString());
            y = ligne(g, "Loyer", s + (c == null ? "" : " " + c.rythme()), x, y, w);
        }
        if (!b.agentNom.isEmpty()) ligne(g, "Agent", b.agentNom, x, y, w);
        if (!admin) return;
        float by = 634, bw = (w - 8) / 2;
        if (b.terrain != null) {
            bouton(g, "M’y téléporter", null, x, by, bw, 44, 14, true, () -> {
                minecraft.setScreen(null);
                ClientImmo.action(ImmobilierNetwork.ALLER, b.id);
            });
        }
        bouton(g, retirer == b.id ? "Confirmer ?" : "Retirer", null, x + bw + 8, by, bw, 44, 14, retirer == b.id, () -> {
            if (retirer == b.id) loger(b.id, new CompoundTag());
            else retirer = b.id;
        });
    }

    private void changer(int sens) {
        logement = Math.floorMod(logement + sens, logements.size());
        retirer = 0;
    }

    // --- Dépendances ---------------------------------------------------------------------------

    private void dependances(GuiGraphics g, float x, float y, float w) {
        ListTag tous = profil.getList("dependances", Tag.TAG_COMPOUND);
        if (tous.isEmpty()) {
            paragraphe(g, "Aucune dépendance.", MAIN, 28, 33, x, y, w, ENCRE);
            return;
        }
        // jusqu'à 12 types : ils se resserrent pour tenir sur la feuille
        float pas = Math.min(92, 480F / tous.size());
        boolean serre = pas < 70;
        for (Tag t : tous) {
            CompoundTag d = (CompoundTag) t;
            boolean accro = d.getBoolean("dependant"), manque = d.getBoolean("manque");
            int niveau = d.getInt("niveau"), couleur = manque ? ROUGE : accro ? 0xFF96500F : ENCRE2;
            trait(g, x, y, w);
            String etat = manque ? "En manque" : accro ? "Dépendant" : "Pas encore dépendant";
            float ew = largeur(etat, TEXTE, 14);
            texteDroite(g, etat, TEXTE, 14, x + w, y + 20, couleur, false);
            texte(g, tenir(d.getString("nom"), MAIN, 26, w - ew - 12), MAIN, 26, x, y + 19, ENCRE, false);
            // niveau sur 100, avec un repère là où la dépendance commence
            rect(g, x, y + 34, w, 8, 0x403C2C14);
            rect(g, x, y + 34, w * niveau / 100, 8, couleur);
            rect(g, x + w * d.getInt("seuil") / 100 - 1, y + 31, 2, 14, ENCRE);
            if (!serre) {
                String s = d.getInt("prises") > 0 ? "En cure : dose " + d.getInt("prises") + " sur " + d.getInt("doses")
                        : "Dernière prise : " + duree(d.getInt("depuis"));
                texte(g, s, TEXTE, 14, x, y + 61, ENCRE2, false);
            }
            y += pas;
        }
    }

    /** Minutes de jeu (le temps ne passe pas quand le joueur est absent). */
    private static String duree(int min) {
        return min < 1 ? "à l’instant" : min < 60 ? min + " min de jeu" : min / 60 + " h de jeu";
    }

    private void info(GuiGraphics g, String nom, String valeur, float x, float cy, float w, int couleur) {
        texte(g, nom, TEXTE, 15, x, cy, 0xFFB8AE94, false);
        texteDroite(g, tenir(valeur, 15, w - largeur(nom, TEXTE, 15) - 16), TEXTE, 15, x + w, cy, couleur, false);
    }

    private static String ilYA(long ms) {
        long min = ms / 60000;
        if (min < 1) return "À l’instant";
        if (min < 60) return "Il y a " + min + " min";
        if (min < 24 * 60) return "Il y a " + min / 60 + " h";
        long jours = min / (24 * 60);
        return jours == 1 ? "Hier" : "Il y a " + jours + " jours";
    }

    // --- Souris et clavier ---------------------------------------------------------------------

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (barre) {
            my = (float) mouseY / k - oy;
            glisserBarre();
            return true;
        }
        if (tire) {
            angle += (float) dragX / k * 0.9F;
            vise = angle;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        tire = false;
        barre = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (menu != 0) menuDefile -= (float) scrollY;
        else if (dessus(LX, LY, LW, LH)) defile -= (float) scrollY * 62;
        else return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (c < ' ' || c == 127 || c == '§' || recherche.length() >= 30) return false;
        recherche += c;
        trier();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256 && menu != 0) { // Échap referme d'abord la liste déroulante
            menu = 0;
            return true;
        }
        if (keyCode == 259) { // retour arrière
            if (!recherche.isEmpty()) {
                recherche = hasControlDown() ? "" : recherche.substring(0, recherche.length() - 1);
                trier();
            }
            return true;
        }
        if (keyCode == 264 || keyCode == 265) { // flèches : joueur suivant ou précédent
            deplacer(keyCode == 264 ? 1 : -1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void deplacer(int sens) {
        int i = 0;
        while (i < lignes.size() && (lignes.get(i).joueur == null || !lignes.get(i).joueur.id.equals(choisi))) i++;
        if (i == lignes.size()) i = sens > 0 ? -1 : lignes.size();
        do i += sens; while (i >= 0 && i < lignes.size() && lignes.get(i).joueur == null);
        if (i < 0 || i >= lignes.size()) return;
        choisir(lignes.get(i).joueur);
        float y = 0;
        for (int n = 0; n < i; n++) y += lignes.get(n).hauteur();
        defile = Mth.clamp(defile, y + 62 - (LH - 12), y);
    }
}

package fr.pandoramc.personnage.client;

import static fr.pandoramc.personnage.client.PersonnageScreen.*;

import java.util.Arrays;
import java.util.List;

import fr.pandoramc.depart.Departs.Depart;
import fr.pandoramc.personnage.Questions;
import fr.pandoramc.station.CharacterLook;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

/**
 * Étape « Départ » de la création : une image par départ ouvert (voir {@link fr.pandoramc.depart.Departs}), où l'on voit
 * son propre personnage dans la situation qui l'attend.
 */
final class DepartEtape {
    private record Fiche(String titre, String niveau, int couleur, String texte, List<String> points) {}

    private static final List<Fiche> FICHES = List.of(
            new Fiche("Zone de départ", "Sûr", 0xFF7BD88F, "Tu arrives à l'abri, là où commencent la plupart des survivants.",
                    List.of("Un endroit sûr", "En bonne santé", "Idéal pour découvrir")),
            new Fiche("Compliqué", "Difficile", 0xFFFFB340, "Tu te réveilles quelque part dehors, sans savoir où.",
                    List.of("Un lieu tiré au sort", "Personne pour te protéger", "En bonne santé")),
            new Fiche("Hardcore", "Très difficile", 0xFFFF6B6B, "Tu te réveilles affaibli, au pire endroit possible.",
                    List.of("Un lieu dangereux tiré au sort", "Tu commences blessé", "Soigne-toi vite, ou trouve de l'aide")));

    private static final float W = DepartImage.W, H = DepartImage.H, GAP = 24, RAYON = 24;

    private final PersonnageScreen ecran;
    private final List<Depart> departs;
    /** Départs auxquels il manque un lieu : seul un admin les voit. */
    private final List<Depart> vides;
    private final List<DepartImage> images;
    private @Nullable Depart choix;

    DepartEtape(PersonnageScreen ecran, int[] departs, int[] vides) {
        this.ecran = ecran;
        this.departs = Arrays.stream(departs).mapToObj(i -> Depart.values()[i]).toList();
        this.vides = Arrays.stream(vides).mapToObj(i -> Depart.values()[i]).toList();
        images = this.departs.stream().map(d -> new DepartImage(d.ordinal())).toList();
    }

    /** Le joueur arrive sur cette étape : son personnage et sa voie ont pu changer. */
    void entrer(CharacterLook look, Questions.@Nullable Voie voie) {
        for (DepartImage image : images) image.prendre(look, voie);
    }

    void fermer() {
        images.forEach(DepartImage::fermer);
    }

    @Nullable Depart choix() {
        return choix;
    }

    void render(GuiGraphics g, float vh) {
        ecran.textCentered(g, "Où commence ton histoire ?", HUGE, 34, 720, 160, WHITE);
        ecran.textCentered(g, "Ce choix ne se fait qu'une fois.", MEDIUM, 15, 720, 200, MUTED);
        float h = Math.min(H, vh - 236 - 36), y = 236 + (vh - 236 - 36 - h) / 2;
        float x = 720 - (departs.size() * (W + GAP) - GAP) / 2;
        for (int i = 0; i < departs.size(); i++) {
            carte(g, departs.get(i), images.get(i), x, y, h);
            x += W + GAP;
        }
    }

    private void carte(GuiGraphics g, Depart d, DepartImage image, float x, float y, float h) {
        Fiche f = FICHES.get(d.ordinal());
        boolean vide = vides.contains(d), pris = choix == d, dessus = !vide && ecran.hover(x, y, W, h);
        float e = pris ? 3 : 2;
        rect(g, x - e, y - e, W + 2 * e, h + 2 * e, RAYON + e, pris ? f.couleur : dessus ? 0xFF8A8A92 : CARD_EDGE);
        image.dessiner(g, x, y, h, RAYON, ecran.modele(), dessus || pris);
        float bas = y + h;
        ecran.text(g, f.titre, HUGE, 30, x + 28, bas - 158, WHITE);
        float ty = bas - 124;
        for (String ligne : ecran.couper(f.texte, MEDIUM, 15, W - 56)) {
            ecran.text(g, ligne, MEDIUM, 15, x + 28, ty, CHIP_TEXT);
            ty += 22;
        }
        ty = bas - 72;
        for (String point : f.points) {
            rect(g, x + 28, ty - 2, 5, 5, 2, f.couleur);
            ecran.text(g, point, MEDIUM, 13, x + 42, ty, MUTED);
            ty += 20;
        }
        // Une image qu'on ne peut pas prendre, ou à laquelle on en a préféré une autre, passe dans l'ombre.
        if (vide || choix != null && !pris && !dessus) rect(g, x, y, W, h, RAYON, vide ? 0xB8101012 : 0x73101012);
        float nw = ecran.width(f.niveau, SEMI, 13) + 28;
        rect(g, x + 20, y + 20, nw, 32, 16, 0xC0101012);
        ecran.textCentered(g, f.niveau, SEMI, 13, x + 20 + nw / 2, y + 36, vide ? DIM : f.couleur);
        if (vide) {
            ecran.textCentered(g, "Aucun lieu posé", SEMI, 17, x + W / 2, y + h / 2 - 12, WHITE);
            ecran.textCentered(g, "F6 › Systèmes › Spawn", MEDIUM, 14, x + W / 2, y + h / 2 + 14, MUTED);
            return;
        }
        if (pris) {
            rect(g, x + W - 20 - 78, y + 20, 78, 32, 16, f.couleur);
            ecran.textCentered(g, "Choisi", SEMI, 13, x + W - 20 - 39, y + 36, INK);
        }
        ecran.hit(x, y, W, h, () -> choix = d);
    }
}

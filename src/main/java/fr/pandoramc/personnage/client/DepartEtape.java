package fr.pandoramc.personnage.client;

import static fr.pandoramc.personnage.client.PersonnageScreen.*;

import java.util.Arrays;
import java.util.List;

import fr.pandoramc.depart.Departs.Depart;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

/** Étape « Départ » de la création : une grande case par départ ouvert (voir {@link fr.pandoramc.depart.Departs}). */
final class DepartEtape {
    private record Fiche(String titre, String niveau, String icone, int couleur, String texte, List<String> points) {}

    private static final List<Fiche> FICHES = List.of(
            new Fiche("Zone de départ", "Sûr", "shield_check", 0xFF7BD88F, "Tu arrives à l'abri, là où commencent la plupart des survivants.",
                    List.of("Un endroit sûr", "En bonne santé", "Idéal pour découvrir")),
            new Fiche("Compliqué", "Difficile", "footprints", 0xFFFFB340, "Tu te réveilles quelque part dehors, sans savoir où.",
                    List.of("Un lieu tiré au sort", "Personne pour te protéger", "En bonne santé")),
            new Fiche("Hardcore", "Très difficile", "heart_crack", 0xFFFF6B6B, "Tu te réveilles affaibli, au pire endroit possible.",
                    List.of("Un lieu dangereux tiré au sort", "Tu commences blessé", "Soigne-toi vite, ou trouve de l'aide")));

    private static final float W = 400, H = 470, GAP = 24;

    private final PersonnageScreen ecran;
    private final List<Depart> departs;
    /** Départs auxquels il manque un lieu : seul un admin les voit. */
    private final List<Depart> vides;
    private @Nullable Depart choix;

    DepartEtape(PersonnageScreen ecran, int[] departs, int[] vides) {
        this.ecran = ecran;
        this.departs = Arrays.stream(departs).mapToObj(i -> Depart.values()[i]).toList();
        this.vides = Arrays.stream(vides).mapToObj(i -> Depart.values()[i]).toList();
    }

    @Nullable Depart choix() {
        return choix;
    }

    void render(GuiGraphics g, float vh) {
        ecran.textCentered(g, "Où commence ton histoire ?", HUGE, 34, 720, 160, WHITE);
        ecran.textCentered(g, "Ce choix ne se fait qu'une fois.", MEDIUM, 15, 720, 200, MUTED);
        float h = Math.min(H, vh - 236 - 36), y = 236 + (vh - 236 - 36 - h) / 2;
        float x = 720 - (departs.size() * (W + GAP) - GAP) / 2;
        for (Depart d : departs) {
            carte(g, d, x, y, h);
            x += W + GAP;
        }
    }

    private void carte(GuiGraphics g, Depart d, float x, float y, float h) {
        Fiche f = FICHES.get(d.ordinal());
        boolean vide = vides.contains(d), pris = choix == d, dessus = !vide && ecran.hover(x, y, W, h);
        int bord = pris ? f.couleur : dessus ? 0xFF3A3A42 : CARD_EDGE;
        float e = pris ? 2 : 1;
        rect(g, x, y, W, h, 24, bord);
        rect(g, x + e, y + e, W - 2 * e, h - 2 * e, 24 - e, dessus || pris ? 0xFF19191D : CARD);
        int fort = vide ? DIM : WHITE, doux = vide ? DIM : MUTED, teinte = vide ? DIM : f.couleur;
        rect(g, x + 32, y + 32, 64, 64, 20, teinte & 0xFFFFFF | 0x26000000);
        QuestionsEtape.icone(g, f.icone, x + 64, y + 64, 34, teinte);
        float nw = ecran.width(f.niveau, SEMI, 13) + 28;
        rect(g, x + W - 32 - nw, y + 48, nw, 32, 16, teinte & 0xFFFFFF | 0x26000000);
        ecran.textCentered(g, f.niveau, SEMI, 13, x + W - 32 - nw / 2, y + 64, teinte);
        ecran.text(g, f.titre, HUGE, 30, x + 32, y + 136, fort);
        float ty = y + 176;
        for (String ligne : ecran.couper(f.texte, MEDIUM, 16, W - 64)) {
            ecran.text(g, ligne, MEDIUM, 16, x + 32, ty, doux);
            ty += 25;
        }
        ty += 14;
        rect(g, x + 32, ty, W - 64, 1, 0, CARD_EDGE);
        ty += 28;
        for (String point : f.points) {
            rect(g, x + 32, ty - 3, 6, 6, 3, teinte);
            ecran.text(g, point, MEDIUM, 15, x + 50, ty, vide ? DIM : CHIP_TEXT);
            ty += 30;
        }
        float by = y + h - 32 - 48;
        if (vide) {
            ecran.textCentered(g, "Aucun lieu posé : F6 › Systèmes › Spawn", MEDIUM, 14, x + W / 2, by + 24, MUTED);
            return;
        }
        rect(g, x + 32, by, W - 64, 48, 24, pris ? f.couleur : dessus ? CHIP_HOVER : CHIP);
        ecran.textCentered(g, pris ? "Choisi" : "Choisir", SEMI, 15, x + W / 2, by + 24, pris ? INK : WHITE);
        ecran.hit(x, y, W, h, () -> choix = d);
    }
}

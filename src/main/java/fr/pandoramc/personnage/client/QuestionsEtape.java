package fr.pandoramc.personnage.client;

import static fr.pandoramc.personnage.client.PersonnageScreen.*;

import java.util.Arrays;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.personnage.Questions;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/**
 * Dernière étape de la création : une question à la fois à droite, et à gauche le personnage à l'âge dont on parle
 * (enfant avec ses parents, adolescent, adulte). Les questions viennent de {@link Questions}, tirées au sort par le serveur.
 */
final class QuestionsEtape {
    /** Teinte du décor de chaque chapitre : souvenir chaud, soir, alerte, puis neutre. */
    private static final float[][] LUMIERES = {{1.5F, 1.12F, 0.78F}, {0.85F, 1.02F, 1.4F}, {1.45F, 0.6F, 0.55F}, {1, 1, 1}};
    private static final float TOP = 112, GX = 40, GW = 700, DX = 760, DW = 640, MARGE = 32;

    private final PersonnageScreen ecran;
    private final Famille famille;
    private final int[] tirage;
    /** Une réponse par question, -1 tant qu'elle n'est pas donnée ; la voie choisie est après le tirage. */
    private final int[] reponses;
    private List<Questions.Etape> etapes;
    private int numero;
    private int vise = -1;
    private long suivante;
    private long entree, scene;
    private boolean femme;
    private String prenom = "";

    QuestionsEtape(PersonnageScreen ecran, int[] tirage, PlayerModel<LivingEntity> large, PlayerModel<LivingEntity> fin) {
        this.ecran = ecran;
        this.tirage = tirage;
        famille = new Famille(large, fin);
        reponses = new int[tirage.length + 1 + Questions.voies().getFirst().questions().size()];
        Arrays.fill(reponses, -1);
        etapes = Questions.etapes(tirage, -1);
    }

    void fermer() {
        famille.fermer();
    }

    /** Le joueur arrive sur les questions, avec un personnage qui a pu changer. */
    void entrer(fr.pandoramc.station.CharacterLook look, boolean femme, String prenom) {
        this.femme = femme;
        this.prenom = prenom;
        famille.prendre(look, femme);
        aller(numero);
        scene = Util.getMillis();
    }

    private void aller(int n) {
        long t = Util.getMillis();
        if (etapes.get(n).chapitre() != etapes.get(numero).chapitre()) scene = t;
        numero = n;
        entree = t;
        suivante = 0;
        vise = -1;
    }

    int manquantes() {
        return (int) Arrays.stream(reponses).filter(r -> r < 0).count();
    }

    /** Va à la première question sans réponse. */
    void allerAuManque() {
        for (int i = 0; i < reponses.length; i++) if (reponses[i] < 0) {
            aller(i);
            return;
        }
    }

    int[] reponses() {
        return reponses.clone();
    }

    private void choisir(int i) {
        if (suivante != 0) return;
        if (numero == tirage.length && reponses[numero] != i) { // autre voie : ses questions ne sont plus les mêmes
            Arrays.fill(reponses, numero + 1, reponses.length, -1);
            etapes = Questions.etapes(tirage, i);
        }
        reponses[numero] = i;
        if (numero < reponses.length - 1) suivante = Util.getMillis() + 260;
    }

    boolean touche(int code) {
        int choix = code >= GLFW.GLFW_KEY_1 && code <= GLFW.GLFW_KEY_8 ? code - GLFW.GLFW_KEY_1
                : code >= GLFW.GLFW_KEY_KP_1 && code <= GLFW.GLFW_KEY_KP_8 ? code - GLFW.GLFW_KEY_KP_1 : -1;
        Questions.Question q = etapes.get(numero).question();
        if (choix >= 0 && choix < (q == null ? Questions.voies().size() : q.reponses().size())) {
            choisir(choix);
            return true;
        }
        if (code == GLFW.GLFW_KEY_BACKSPACE && numero > 0) {
            aller(numero - 1);
            return true;
        }
        return false;
    }

    // --- Dessin ---------------------------------------------------------------------------------

    void render(GuiGraphics g, float vh, float angle) {
        long t = Util.getMillis();
        if (suivante != 0 && t >= suivante) aller(numero + 1);
        Questions.Etape e = etapes.get(numero);
        Questions.Chapitre chapitre = Questions.CHAPITRES.get(e.chapitre());
        float h = vh - 28 - TOP;
        scene(g, chapitre, e.chapitre(), h, angle, t);

        rect(g, DX, TOP, DW, h, 24, CARD_EDGE);
        rect(g, DX + 1, TOP + 1, DW - 2, h - 2, 23, CARD);
        float x = DX + MARGE, w = DW - 2 * MARGE;
        avancement(g, x, TOP + 28, w);
        ecran.text(g, chapitre.nom(), SEMI, 14, x, TOP + 58, WHITE);
        String place = "Question " + (numero + 1) + " sur " + reponses.length;
        ecran.text(g, place, MEDIUM, 13, x + w - ecran.width(place, MEDIUM, 13), TOP + 58, MUTED);

        String question = Questions.accorder(e.question() == null ? chapitre.choix() : e.question().question(), femme);
        float y = TOP + 106;
        for (String ligne : ecran.couper(question, HUGE, 30, w)) {
            ecran.text(g, ligne, HUGE, 30, x, y, WHITE);
            y += 38;
        }
        y += 4;
        float bas = TOP + h - 84;
        if (e.question() == null) voies(g, x, y, w, bas - y);
        else reponses(g, e.question(), x, y, w, bas - y);
        pied(g, x, TOP + h - 28 - 40, w);

        // La question suivante apparaît en fondu.
        float voile = 1 - Mth.clamp((t - entree) / 220F, 0, 1);
        if (voile > 0.02F) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 1);
            rect(g, DX + 1, TOP + 74, DW - 2, h - 100, 0, Math.round(voile * 255) << 24 | CARD & 0xFFFFFF);
            g.pose().popPose();
        }
    }

    private void scene(GuiGraphics g, Questions.Chapitre chapitre, int c, float h, float angle, long t) {
        float jour = Mth.clamp((t - scene) / 700F, 0, 1);
        float[] l = LUMIERES[Math.min(c, LUMIERES.length - 1)];
        RenderSystem.setShaderColor(l[0] * jour, l[1] * jour, l[2] * jour, 1);
        image(g, SCENE, GX, TOP, GW, h, 600, 780);
        g.flush();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        ecran.textCentered(g, Questions.accorder(chapitre.scene(), femme).replace("{prenom}", prenom), HUGE, 26, GX + GW / 2, TOP + 48, WHITE);
        float pieds = TOP + h - 96;
        float taille = Math.min(430, pieds - TOP - 110);
        float plateau = c <= 1 ? 1.55F : 1;
        float p = taille / 440F * plateau;
        image(g, PLATEAU, GX + GW / 2 - 220 * p, pieds - 56 * p, 440 * p, 180 * p, 880, 360);
        // Sur le choix de la voie, le personnage essaie les habits de celle qu'on regarde.
        int voie = vise >= 0 ? vise : c == Questions.CHAPITRES.size() - 1 ? reponses[tirage.length] : -1;
        famille.montrer(c, voie);
        RenderSystem.setShaderColor(jour, jour, jour, 1);
        // En famille, tout le monde fait face ; seul, le personnage est un peu de profil comme aux autres étapes.
        boolean groupe = c < Questions.CHAPITRES.size() - 1;
        famille.dessiner(g, GX + GW / 2, pieds, taille / 32F, groupe ? angle + 18 : angle);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        ecran.saisir(GX, TOP, GW, h);
    }

    /** Une barre par question, groupées par chapitre ; on peut cliquer sur celles déjà passées pour y revenir. */
    private void avancement(GuiGraphics g, float x, float y, float w) {
        int n = reponses.length, chapitres = Questions.CHAPITRES.size();
        float un = (w - (n - 1) * 5 - (chapitres - 1) * 9) / n;
        for (int i = 0; i < n; i++) {
            int c = etapes.get(Math.min(i, tirage.length)).chapitre();
            float bx = x + i * (un + 5) + c * 9;
            boolean la = i == numero, faite = reponses[i] >= 0;
            rect(g, bx, y, un, 5, 2, la ? WHITE : faite ? 0xFF7D7D86 : 0xFF2C2C32);
            if (!la && (faite || i > 0 && reponses[i - 1] >= 0)) {
                int cible = i;
                ecran.hit(bx, y - 8, un, 21, () -> aller(cible));
            }
        }
    }

    private void reponses(GuiGraphics g, Questions.Question q, float x, float y, float w, float place) {
        int n = q.reponses().size();
        float h = Math.min(74, (place - (n - 1) * 10) / n);
        for (int i = 0; i < n; i++) {
            float ry = y + i * (h + 10);
            boolean choisie = reponses[numero] == i;
            rect(g, x, ry, w, h, 16, choisie ? WHITE : ecran.hover(x, ry, w, h) ? INPUT_HOVER : INPUT);
            rect(g, x + 16, ry + h / 2 - 13, 26, 26, 13, choisie ? INK : 0xFF34343B);
            ecran.textCentered(g, String.valueOf(i + 1), SEMI, 12, x + 29, ry + h / 2, choisie ? WHITE : CHIP_TEXT);
            String texte = Questions.accorder(q.reponses().get(i).texte(), femme);
            ResourceLocation police = choisie ? SEMI : MEDIUM;
            float taille = Math.min(16, 16 * (w - 76) / ecran.width(texte, police, 16));
            ecran.text(g, texte, police, taille, x + 56, ry + h / 2, choisie ? INK : WHITE);
            int choix = i;
            ecran.hit(x, ry, w, h, () -> choisir(choix));
        }
    }

    private void voies(GuiGraphics g, float x, float y, float w, float place) {
        List<Questions.Voie> voies = Questions.voies();
        int lignes = (voies.size() + 1) / 2;
        float mw = (w - 10) / 2, h = Math.min(92, (place - (lignes - 1) * 10) / lignes);
        vise = -1;
        for (int i = 0; i < voies.size(); i++) {
            Questions.Voie m = voies.get(i);
            float mx = x + i % 2 * (mw + 10), my = y + i / 2 * (h + 10);
            boolean choisie = reponses[numero] == i, dessus = ecran.hover(mx, my, mw, h);
            if (dessus) vise = i;
            rect(g, mx, my, mw, h, 16, choisie ? WHITE : dessus ? INPUT_HOVER : INPUT);
            icone(g, m.icone(), mx + 34, my + h / 2, 30, choisie ? INK : WHITE);
            ecran.text(g, m.nom(), SEMI, 16, mx + 64, my + h / 2 - 11, choisie ? INK : WHITE);
            float taille = Math.min(12.5F, 12.5F * (mw - 76) / ecran.width(m.devise(), MEDIUM, 12.5F));
            ecran.text(g, m.devise(), MEDIUM, taille, mx + 64, my + h / 2 + 11, choisie ? DIM : MUTED);
            int choix = i;
            ecran.hit(mx, my, mw, h, () -> choisir(choix));
        }
    }

    private void pied(GuiGraphics g, float x, float y, float w) {
        if (numero > 0) {
            String retour = "Question précédente";
            float rw = ecran.width(retour, MEDIUM, 13) + 40;
            rect(g, x, y, rw, 40, 20, ecran.hover(x, y, rw, 40) ? CHIP_HOVER : CHIP);
            ecran.textCentered(g, retour, MEDIUM, 13, x + rw / 2, y + 20, WHITE);
            ecran.hit(x, y, rw, 40, () -> aller(numero - 1));
        }
        if (manquantes() == 0) {
            String fin = "Terminer";
            float fw = ecran.width(fin, SEMI, 14) + 52;
            rect(g, x + w - fw, y, fw, 40, 20, WHITE);
            ecran.textCentered(g, fin, SEMI, 14, x + w - fw / 2, y + 20, INK);
            ecran.hit(x + w - fw, y, fw, 40, ecran::finish);
        }
    }

    /** Icône blanche du profil, teintée. */
    static void icone(GuiGraphics g, String nom, float cx, float cy, float taille, int argb) {
        ResourceLocation image = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/profil/icones/" + nom + ".png");
        g.flush();
        RenderSystem.setShaderColor((argb >> 16 & 0xFF) / 255F, (argb >> 8 & 0xFF) / 255F, (argb & 0xFF) / 255F, 1);
        image(g, image, cx - taille / 2, cy - taille / 2, taille, taille, 64, 64);
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    /** Écran de fin : la voie choisie et l'histoire écrite avec les réponses. */
    void resultat(GuiGraphics g, float x, float cy, float w) {
        Questions.Voie v = Questions.voies().get(reponses[tirage.length]);
        List<String> lignes = ecran.couper(Questions.histoire(tirage, reponses, femme), MEDIUM, 17, w - 64);
        float h = 168 + lignes.size() * 30 + 22;
        float y = cy - h / 2;
        rect(g, x, y, w, h, 24, CARD_EDGE);
        rect(g, x + 1, y + 1, w - 2, h - 2, 23, CARD);
        rect(g, x + 32, y + 30, 60, 60, 30, WHITE);
        icone(g, v.icone(), x + 62, y + 60, 34, INK);
        ecran.text(g, v.nom(), HUGE, 28, x + 110, y + 48, WHITE);
        ecran.text(g, v.devise(), MEDIUM, 14, x + 110, y + 78, MUTED);
        ecran.text(g, "Ton histoire", SEMI, 14, x + 32, y + 128, MUTED);
        for (int i = 0; i < lignes.size(); i++) ecran.text(g, lignes.get(i), MEDIUM, 17, x + 32, y + 162 + i * 30, WHITE);
    }
}

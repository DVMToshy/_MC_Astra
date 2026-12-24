package fr.pandoramc.personnage;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;

import fr.pandoramc.PandoraMC;

/**
 * Questions posées à la création du personnage, lues dans assets/pandoramc/personnage/questions.json. C'est un arbre :
 * chaque réponse ouvre sa propre question. Le passé d'abord (enfance, adolescence, le jour où tout a basculé), puis le choix
 * de ce qu'il a envie de faire en jeu (sa « voie »), et les questions de cette voie, elles aussi en arbre.
 *
 * <p>Tous les chemins ont la même longueur : un joueur répond toujours à {@link #NOMBRE} questions. Ses réponses sont la
 * suite des branches prises. Elles ne donnent encore rien en jeu : elles écrivent son histoire.
 */
public final class Questions {
    /**
     * {@code suite} : la question que cette réponse ouvre, null au bout d'une branche. {@code histoire} : la phrase à écrire
     * dans l'histoire quand la réponse ne se comprend pas sans sa question (null sinon).
     */
    public record Reponse(String texte, String histoire, Question suite) {}

    public record Question(String question, List<Reponse> reponses) {}

    /** {@code haut}, {@code bas} : couleurs des habits montrés à l'écran. */
    public record Voie(String id, String nom, String devise, String icone, String haut, String bas,
            boolean tablier, Question question) {}

    /** {@code questions} : nombre de questions posées dans ce chapitre ; dans le dernier, le choix de la voie compte pour une. */
    public record Chapitre(String nom, String scene, int questions) {}

    private record Fichier(List<Chapitre> chapitres, Question passe, String choix, List<Voie> voies) {}

    /** Une question posée ; {@code question} est null pour le choix de la voie. */
    public record Etape(int chapitre, Question question) {}

    private static final Fichier FICHIER = lire();
    public static final List<Chapitre> CHAPITRES = FICHIER.chapitres();
    /** Nombre de questions posées à un joueur. */
    public static final int NOMBRE = CHAPITRES.stream().mapToInt(Chapitre::questions).sum();
    /** Place du choix de la voie : juste après le passé. */
    public static final int CHOIX = CHAPITRES.isEmpty() ? 0 : NOMBRE - CHAPITRES.getLast().questions();

    private Questions() {}

    private static Fichier lire() {
        try (Reader r = new InputStreamReader(
                Questions.class.getResourceAsStream("/assets/pandoramc/personnage/questions.json"), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(r, Fichier.class);
        } catch (Exception e) {
            PandoraMC.LOGGER.error("PandoraMC : questions illisibles", e);
            return new Fichier(List.of(), null, "", List.of());
        }
    }

    /** La question du choix de la voie. */
    public static String choix() {
        return FICHIER.choix();
    }

    public static List<Voie> voies() {
        return FICHIER.voies();
    }

    public static Voie voie(String id) {
        for (Voie m : voies()) if (m.id().equals(id)) return m;
        return null;
    }

    /** Le chapitre de la question numéro {@code n}. */
    public static int chapitre(int n) {
        int c = 0;
        while (c < CHAPITRES.size() - 1 && n >= CHAPITRES.get(c).questions()) n -= CHAPITRES.get(c++).questions();
        return c;
    }

    /** Les questions du chemin pris, jusqu'à la première qui n'a pas (ou pas correctement) de réponse, comprise. */
    public static List<Etape> chemin(int[] reponses) {
        List<Etape> chemin = new ArrayList<>();
        Question q = FICHIER.passe();
        for (int n = 0; n < NOMBRE; n++) {
            boolean choix = n == CHOIX;
            chemin.add(new Etape(chapitre(n), choix ? null : q));
            int r = n < reponses.length ? reponses[n] : -1;
            if (r < 0 || r >= (choix ? voies().size() : q.reponses().size())) break;
            q = choix ? voies().get(r).question() : q.reponses().get(r).suite();
            if (q == null && n + 1 != CHOIX) break; // bout de la branche
        }
        return chemin;
    }

    public static boolean completes(int[] reponses) {
        List<Etape> chemin = chemin(reponses);
        if (NOMBRE == 0 || reponses.length != NOMBRE || chemin.size() != NOMBRE) return false;
        int derniere = reponses[NOMBRE - 1];
        return derniere >= 0 && derniere < chemin.getLast().question().reponses().size();
    }

    /** L'histoire du personnage, écrite avec ses réponses ; vide si elles ne sont pas complètes. */
    public static String histoire(int[] reponses, boolean femme) {
        if (!completes(reponses)) return "";
        List<Etape> chemin = chemin(reponses);
        List<String> phrases = new ArrayList<>();
        for (int n = 0; n <= CHOIX + 1; n++) {
            // La fin de l'adolescence raconte un détail qui ne se lit qu'avec sa question ; la voie s'affiche à part.
            if (n == CHOIX - 2 || n == CHOIX) continue;
            Reponse r = chemin.get(n).question().reponses().get(reponses[n]);
            phrases.add(accorder(r.histoire() != null ? r.histoire() : r.texte(), femme));
        }
        return String.join(" ", phrases);
    }

    /** « Petit[e] » devient « Petite » ou « Petit ». */
    public static String accorder(String texte, boolean femme) {
        return texte.replaceAll("\\[([^]]*)]", femme ? "$1" : "");
    }
}

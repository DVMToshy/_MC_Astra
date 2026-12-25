package fr.pandoramc.personnage;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import com.google.gson.Gson;

import fr.pandoramc.PandoraMC;
import net.minecraft.util.RandomSource;

/**
 * Questions posées à la création du personnage, lues dans assets/pandoramc/personnage/questions.json. Elles portent sur son
 * caractère, avec de petites anecdotes sans conséquence : elles ne doivent jamais lui imposer un passé (famille, métier,
 * drame…), que le joueur invente lui-même. Chaque âge (enfance, adolescence, aujourd'hui) a une dizaine de petits arbres : une question de départ, puis chaque réponse ouvre
 * sa propre question. Le serveur tire au sort un arbre par âge (le « tirage »), et le joueur y répond {@link #PAR_AGE} fois.
 *
 * <p>Chaque réponse penche vers une « voie », ce que le personnage fait aujourd'hui. On ne la demande jamais : c'est celle
 * qui revient le plus souvent dans ses réponses. Elle ne donne encore rien en jeu.
 */
public final class Questions {
    /** {@code suite} : la question que cette réponse ouvre, null au bout d'une branche. */
    public record Reponse(String texte, String voie, Question suite) {}

    public record Question(String question, List<Reponse> reponses) {}

    /**
     * {@code haut}, {@code bas} : couleurs des habits montrés à l'écran. {@code traits} : phrases de caractère,
     * la principale, une plus discrète, puis une petite manie (voir {@link #caractere}).
     * {@code avantages} : annoncés dans le chat après la création.
     */
    public record Voie(String id, String nom, String devise, String icone, String haut, String bas, boolean tablier, List<String> traits,
            List<Avantage> avantages) {}

    /** Du texte seulement : aucun lien avec les compétences du profil (F7). */
    public record Avantage(String competence, String domaine, String effet) {}

    /** {@code scene} : titre de l'image, avec {prenom}. */
    public record Chapitre(String nom, String scene, List<Question> arbres) {}

    private record Fichier(List<Chapitre> chapitres, List<Voie> voies) {}

    private static final Fichier FICHIER = lire();
    public static final List<Chapitre> CHAPITRES = FICHIER.chapitres();
    /** Questions posées à chaque âge : celle de départ, puis ses suites. */
    public static final int PAR_AGE = 3;
    /** Nombre de questions posées à un joueur. */
    public static final int NOMBRE = CHAPITRES.size() * PAR_AGE;

    private Questions() {}

    private static Fichier lire() {
        try (Reader r = new InputStreamReader(
                Questions.class.getResourceAsStream("/assets/pandoramc/personnage/questions.json"), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(r, Fichier.class);
        } catch (Exception e) {
            PandoraMC.LOGGER.error("PandoraMC : questions illisibles", e);
            return new Fichier(List.of(), List.of());
        }
    }

    public static List<Voie> voies() {
        return FICHIER.voies();
    }

    public static Voie voie(String id) {
        for (Voie m : voies()) if (m.id().equals(id)) return m;
        return null;
    }

    /** Tire au sort la question de départ de chaque âge. */
    public static int[] tirer(RandomSource random) {
        return CHAPITRES.stream().mapToInt(c -> random.nextInt(c.arbres().size())).toArray();
    }

    /** Ce tirage va-t-il avec le fichier des questions (qui a pu changer depuis) ? */
    public static boolean valide(int[] tirage) {
        if (tirage.length != CHAPITRES.size()) return false;
        for (int c = 0; c < tirage.length; c++) if (tirage[c] < 0 || tirage[c] >= CHAPITRES.get(c).arbres().size()) return false;
        return true;
    }

    /**
     * Les {@link #NOMBRE} questions du chemin pris. À chaque âge, celles qui suivent une question sans réponse (ou sans
     * réponse correcte) sont null : on ne les connaît pas encore.
     */
    public static List<Question> chemin(int[] tirage, int[] reponses) {
        List<Question> chemin = new ArrayList<>();
        Question q = null;
        for (int n = 0; n < NOMBRE; n++) {
            if (n % PAR_AGE == 0) q = CHAPITRES.get(n / PAR_AGE).arbres().get(tirage[n / PAR_AGE]);
            chemin.add(q);
            Reponse r = donnee(q, reponses, n);
            q = r == null ? null : r.suite();
        }
        return chemin;
    }

    /** La réponse donnée à la question {@code n} ; null s'il n'y en a pas (ou pas une correcte). */
    private static Reponse donnee(Question q, int[] reponses, int n) {
        if (q == null || n >= reponses.length || reponses[n] < 0 || reponses[n] >= q.reponses().size()) return null;
        return q.reponses().get(reponses[n]);
    }

    /** Les réponses données, dans l'ordre. */
    private static List<Reponse> donnees(int[] tirage, int[] reponses) {
        List<Question> chemin = chemin(tirage, reponses);
        List<Reponse> donnees = new ArrayList<>();
        for (int n = 0; n < chemin.size(); n++) {
            Reponse r = donnee(chemin.get(n), reponses, n);
            if (r != null) donnees.add(r);
        }
        return donnees;
    }

    public static boolean completes(int[] tirage, int[] reponses) {
        return NOMBRE > 0 && valide(tirage) && reponses.length == NOMBRE && donnees(tirage, reponses).size() == NOMBRE;
    }

    /** Les voies présentes dans les réponses déjà données, de la plus fréquente à la moins fréquente (à égalité, la plus récente d'abord). */
    private static List<Voie> voies(int[] tirage, int[] reponses) {
        List<String> donnees = donnees(tirage, reponses).reversed().stream().map(Reponse::voie).toList();
        return donnees.stream().distinct()
                .sorted(Comparator.comparingInt(v -> -Collections.frequency(donnees, v)))
                .map(Questions::voie).toList();
    }

    /** La voie qui revient le plus dans les réponses déjà données ; null sans réponse. */
    public static Voie voie(int[] tirage, int[] reponses) {
        List<Voie> voies = voies(tirage, reponses);
        return voies.isEmpty() ? null : voies.getFirst();
    }

    /** Quelques phrases sur le caractère du personnage, d'après ses trois premières voies ; vide si les réponses sont incomplètes. */
    public static String caractere(int[] tirage, int[] reponses) {
        if (!completes(tirage, reponses)) return "";
        List<Voie> voies = voies(tirage, reponses);
        List<String> phrases = new ArrayList<>();
        for (int i = 0; i < Math.min(3, voies.size()); i++) phrases.add((i == 2 ? "Petite manie : " : "") + voies.get(i).traits().get(i));
        return String.join(" ", phrases);
    }

    /** « Petit[e] » devient « Petite » ou « Petit ». */
    public static String accorder(String texte, boolean femme) {
        return texte.replaceAll("\\[([^]]*)]", femme ? "$1" : "");
    }
}

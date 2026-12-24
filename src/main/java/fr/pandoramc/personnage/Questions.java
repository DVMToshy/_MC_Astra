package fr.pandoramc.personnage;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;

import fr.pandoramc.PandoraMC;
import net.minecraft.util.RandomSource;

/**
 * Questions posées à la création du personnage, lues dans assets/pandoramc/personnage/questions.json : son enfance, son
 * adolescence, le jour où tout a basculé, puis ce qu'il a envie de faire en jeu (sa « voie »). Chaque réponse porte aussi l'identifiant
 * d'une compétence de l'arbre F7, qui n'est pas encore donnée : les réponses sont seulement enregistrées.
 *
 * <p>Chaque joueur n'en voit qu'une partie : quelques questions de chaque chapitre sont tirées au sort par le serveur (le
 * « tirage »), puis viennent le choix de la voie et les questions de cette voie. Les réponses sont dans le même ordre.
 */
public final class Questions {
    public record Reponse(String texte, String competence) {}

    public record Question(String question, List<Reponse> reponses) {}

    /** {@code haut}, {@code bas} : couleurs des habits montrés à l'écran. */
    public record Voie(String id, String nom, String devise, String icone, String haut, String bas,
            boolean tablier, List<Question> questions) {}

    /** {@code tirage} : nombre de questions posées. Le dernier chapitre a des voies à la place des questions. */
    public record Chapitre(String nom, String scene, int tirage, List<Question> questions, String choix, List<Voie> voies) {}

    private record Fichier(List<Chapitre> chapitres) {}

    /** Une question posée ; {@code question} est null pour le choix de la voie. */
    public record Etape(int chapitre, Question question) {}

    public static final List<Chapitre> CHAPITRES = lire();
    /** Toutes les questions qu'on peut tirer au sort, chapitre après chapitre. */
    private static final List<Etape> TIRABLES = new ArrayList<>();

    static {
        for (int c = 0; c < CHAPITRES.size(); c++) {
            if (CHAPITRES.get(c).questions() == null) continue;
            for (Question q : CHAPITRES.get(c).questions()) TIRABLES.add(new Etape(c, q));
        }
    }

    private Questions() {}

    private static List<Chapitre> lire() {
        try (Reader r = new InputStreamReader(
                Questions.class.getResourceAsStream("/assets/pandoramc/personnage/questions.json"), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(r, Fichier.class).chapitres();
        } catch (Exception e) {
            PandoraMC.LOGGER.error("PandoraMC : questions illisibles", e);
            return List.of();
        }
    }

    public static List<Voie> voies() {
        return CHAPITRES.getLast().voies();
    }

    public static Voie voie(String id) {
        for (Voie m : voies()) if (m.id().equals(id)) return m;
        return null;
    }

    /** Tire au sort les questions d'un joueur. */
    public static int[] tirer(RandomSource random) {
        List<Integer> tirage = new ArrayList<>();
        for (int c = 0; c < CHAPITRES.size(); c++) {
            List<Integer> choix = new ArrayList<>();
            for (int i = 0; i < TIRABLES.size(); i++) if (TIRABLES.get(i).chapitre() == c) choix.add(i);
            for (int n = 0; n < CHAPITRES.get(c).tirage() && !choix.isEmpty(); n++) tirage.add(choix.remove(random.nextInt(choix.size())));
        }
        return tirage.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Ce tirage va-t-il toujours avec le fichier des questions (qui a pu changer depuis) ? */
    public static boolean valide(int[] tirage) {
        int[] nombre = new int[CHAPITRES.size()];
        for (int i : tirage) {
            if (i < 0 || i >= TIRABLES.size()) return false;
            nombre[TIRABLES.get(i).chapitre()]++;
        }
        for (int c = 0; c < nombre.length; c++) if (nombre[c] != Math.min(CHAPITRES.get(c).tirage(), nombreDe(c))) return false;
        return java.util.Arrays.stream(tirage).distinct().count() == tirage.length;
    }

    private static int nombreDe(int chapitre) {
        List<Question> q = CHAPITRES.get(chapitre).questions();
        return q == null ? 0 : q.size();
    }

    /** Les questions dans l'ordre ; {@code voie} : numéro de la voie choisie, ou -1 si elle ne l'est pas encore. */
    public static List<Etape> etapes(int[] tirage, int voie) {
        List<Etape> etapes = new ArrayList<>();
        for (int i : tirage) etapes.add(TIRABLES.get(i));
        int dernier = CHAPITRES.size() - 1;
        etapes.add(new Etape(dernier, null));
        if (voie >= 0) for (Question q : voies().get(voie).questions()) etapes.add(new Etape(dernier, q));
        return etapes;
    }

    /** Les réponses choisies, ou null si la liste n'est pas complète et correcte. */
    private static List<Reponse> choisies(int[] tirage, int[] reponses) {
        if (!valide(tirage) || reponses.length <= tirage.length) return null;
        int voie = reponses[tirage.length];
        if (voie < 0 || voie >= voies().size()) return null;
        List<Etape> etapes = etapes(tirage, voie);
        if (reponses.length != etapes.size()) return null;
        List<Reponse> choisies = new ArrayList<>();
        for (int i = 0; i < reponses.length; i++) {
            Question q = etapes.get(i).question();
            if (q == null) continue;
            if (reponses[i] < 0 || reponses[i] >= q.reponses().size()) return null;
            choisies.add(q.reponses().get(reponses[i]));
        }
        return choisies;
    }

    public static boolean completes(int[] tirage, int[] reponses) {
        return choisies(tirage, reponses) != null;
    }

    /** L'histoire du personnage : une réponse de chaque chapitre, mises bout à bout. */
    public static String histoire(int[] tirage, int[] reponses, boolean femme) {
        List<Reponse> choisies = choisies(tirage, reponses);
        if (choisies == null) return "";
        StringBuilder histoire = new StringBuilder();
        for (int i = 0; i < choisies.size(); i++) {
            boolean premiere = i == tirage.length || i < tirage.length
                    && (i == 0 || TIRABLES.get(tirage[i]).chapitre() != TIRABLES.get(tirage[i - 1]).chapitre());
            if (premiere) histoire.append(histoire.isEmpty() ? "" : " ").append(accorder(choisies.get(i).texte(), femme));
        }
        return histoire.toString();
    }

    /** « Petit[e] » devient « Petite » ou « Petit ». */
    public static String accorder(String texte, boolean femme) {
        return texte.replaceAll("\\[([^]]*)]", femme ? "$1" : "");
    }
}

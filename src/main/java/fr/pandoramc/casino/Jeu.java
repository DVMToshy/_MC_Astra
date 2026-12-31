package fr.pandoramc.casino;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Les six jeux du casino et la fiche de leur table (tapis, cases, places, caméra), rangée dans les ressources. */
public enum Jeu {
    ROULETTE("roulette", "Roulette", false), BLACKJACK("blackjack", "Blackjack", true), POKER("poker", "Texas Hold'em", true),
    BACCARA("baccarat", "Baccara", false), CRAPS("craps", "Craps", false), GRANDE_ROUE("grande_roue", "Grande roue", false);

    public final String id, nom;
    /** Vrai : la table ne tourne qu'avec un joueur croupier. */
    public final boolean croupier;
    public final Fiche fiche;

    Jeu(String id, String nom, boolean croupier) {
        this.id = id;
        this.nom = nom;
        this.croupier = croupier;
        this.fiche = new Fiche(id);
    }

    public static Jeu de(String id) {
        for (Jeu j : values()) if (j.id.equals(id)) return j;
        throw new IllegalArgumentException("Jeu de casino inconnu : " + id);
    }

    /** Une case où miser. {@code u} de gauche à droite pour le joueur, {@code v} de l'avant vers l'arrière, en pixels. */
    public record Case(String id, String nom, float[] r, float u, float v, int x, int[] n, boolean pres) {
        boolean contient(float a, float b) {
            return a >= r[0] && a < r[2] && b >= r[1] && b < r[3];
        }

        public boolean a(int numero) {
            for (int k : n) if (k == numero) return true;
            return false;
        }
    }

    public static final class Fiche {
        public final int largeur, profondeur;
        /** Hauteur du tapis. */
        public final float dessus;
        public final List<Case> cases = new ArrayList<>();
        public final JsonObject json;

        Fiche(String id) {
            try (InputStream in = Jeu.class.getResourceAsStream(id + ".json")) {
                json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (IOException e) {
                throw new IllegalStateException("Fiche de casino illisible : " + id, e);
            }
            largeur = json.get("largeur").getAsInt();
            profondeur = json.get("profondeur").getAsInt();
            dessus = json.get("dessus").getAsFloat();
            for (JsonElement e : json.getAsJsonArray("cases")) {
                JsonObject c = e.getAsJsonObject();
                int[] n = c.has("n") ? java.util.stream.StreamSupport.stream(c.getAsJsonArray("n").spliterator(), false).mapToInt(JsonElement::getAsInt).toArray() : new int[0];
                cases.add(new Case(c.get("id").getAsString(), c.get("nom").getAsString(), points(c.getAsJsonArray("r")), c.get("u").getAsFloat(), c.get("v").getAsFloat(),
                        c.get("x").getAsInt(), n, c.has("pres")));
            }
        }

        private static float[] points(JsonArray a) {
            float[] f = new float[a.size()];
            for (int i = 0; i < f.length; i++) f[i] = a.get(i).getAsFloat();
            return f;
        }

        /** Un point de la fiche : {@code points("rack")}. */
        public float[] point(String nom) {
            return points(json.getAsJsonArray(nom));
        }

        /** Le i-ème point d'une liste. */
        public float[] point(String nom, int i) {
            return points(json.getAsJsonArray(nom).get(i).getAsJsonArray());
        }

        public int nombre(String liste) {
            return json.getAsJsonArray(liste).size();
        }

        /** Un point de la place i (blackjack, poker). */
        public float[] place(int i, String nom) {
            return points(json.getAsJsonArray("places").get(i).getAsJsonObject().getAsJsonArray(nom));
        }

        public float angle(int i) {
            return json.getAsJsonArray("places").get(i).getAsJsonObject().get("angle").getAsFloat();
        }

        public Case trouver(String id) {
            for (Case c : cases) if (c.id.equals(id)) return c;
            return null;
        }

        /** La case sous ce point du tapis : les petites (chevaux, carrés) passent devant. */
        public Case sous(float u, float v) {
            for (Case c : cases) if (c.pres && c.contient(u, v)) return c;
            for (Case c : cases) if (!c.pres && c.contient(u, v)) return c;
            return null;
        }
    }
}

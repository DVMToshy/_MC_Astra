package fr.pandoramc.laptop;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;

/**
 * Les offres d'emploi de l'appli Embauche (entreprises et lieux inventés), lues dans
 * {@code assets/pandoramc/embauche/offres.json} : le client les affiche, le serveur vérifie les numéros.
 */
public final class EmbaucheOffres {
    public record Offre(String id, String titre, String entreprise, String lieu, String adresse, String salaire, String contrat,
                        String horaires, boolean simple, boolean nouveau, String description, List<String> profil,
                        List<String> avantages, int tuile) {}

    private static Map<String, Offre> offres;

    private EmbaucheOffres() {}

    public static synchronized List<Offre> all() {
        return new ArrayList<>(map().values());
    }

    public static Offre get(String id) {
        return map().get(id);
    }

    private static synchronized Map<String, Offre> map() {
        if (offres != null) return offres;
        offres = new LinkedHashMap<>();
        try (InputStream in = EmbaucheOffres.class.getResourceAsStream("/assets/pandoramc/embauche/offres.json")) {
            if (in == null) return offres;
            JsonArray arr = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
            for (JsonElement el : arr) {
                JsonObject o = el.getAsJsonObject();
                Offre off = new Offre(s(o, "id"), s(o, "titre"), s(o, "entreprise"), s(o, "lieu"), s(o, "adresse"), s(o, "salaire"),
                        s(o, "contrat"), s(o, "horaires"), o.get("simple").getAsBoolean(), o.get("nouveau").getAsBoolean(),
                        s(o, "description"), list(o, "profil"), list(o, "avantages"),
                        0xFF000000 | Integer.parseInt(s(o, "tuile").substring(1), 16));
                offres.put(off.id(), off);
            }
        } catch (Exception e) {
            PandoraMC.LOGGER.error("Embauche : offres illisibles", e);
        }
        return offres;
    }

    private static String s(JsonObject o, String k) {
        return o.get(k).getAsString();
    }

    private static List<String> list(JsonObject o, String k) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray(k)) out.add(e.getAsString());
        return out;
    }
}

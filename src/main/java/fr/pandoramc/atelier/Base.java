package fr.pandoramc.atelier;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.armes.Composants.Ingredient;
import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.atelier.Atelier.Dossier;

/**
 * Les recettes livrées avec le mod (tenues, matériaux), les mêmes sur le serveur et chez les joueurs : data/pandoramc/recettes_de_base.txt.
 * Une ligne par recette sous le nom de sa table : objet, nombre obtenu, secondes, puis les ingrédients « item*nombre ». Une
 * sauvegarde ne garde que ce qu'un admin a changé.
 */
final class Base {
    private static final Map<Dossier, List<Recette>> RECETTES = charger();

    private Base() {
    }

    static List<Recette> de(Dossier d) {
        return RECETTES.getOrDefault(d, List.of());
    }

    private static Map<Dossier, List<Recette>> charger() {
        Map<Dossier, List<Recette>> out = new EnumMap<>(Dossier.class);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(Base.class.getResourceAsStream("/data/pandoramc/recettes_de_base.txt"), StandardCharsets.UTF_8))) {
            List<Recette> l = List.of();
            for (String s = r.readLine(); s != null; s = r.readLine()) {
                if (s.isBlank() || s.startsWith("#")) continue;
                if (s.startsWith("[")) l = out.computeIfAbsent(Dossier.de(s.substring(1, s.indexOf(']'))), d -> new ArrayList<>());
                else l.add(recette(s.split(" ")));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    private static Recette recette(String[] m) {
        List<Ingredient> l = new ArrayList<>();
        for (int i = 3; i < m.length; i++) {
            String[] q = m[i].split("\\*");
            l.add(new Ingredient("pandoramc:" + q[0], Integer.parseInt(q[1])));
        }
        return new Recette("pandoramc:" + m[0], Integer.parseInt(m[1]), Integer.parseInt(m[2]), List.copyOf(l));
    }
}

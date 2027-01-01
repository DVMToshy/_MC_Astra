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
 * Les recettes livrées avec le mod, les mêmes sur le serveur et chez les joueurs : les fichiers {@link #FICHIERS} de data/pandoramc.
 * Une ligne par recette sous le nom de sa table : objet, nombre obtenu, secondes, puis les ingrédients « item*nombre » (un item de
 * Minecraft porte son « minecraft: »). Une sauvegarde ne garde que ce qu'un admin a changé.
 */
final class Base {
    /** Dans l'ordre des listes : les matériaux d'abord, les tenues à la fin. */
    private static final List<String> FICHIERS = List.of("recettes_des_materiaux", "recettes_des_objets", "recettes_des_aliments", "recettes_de_base");
    private static final Map<Dossier, List<Recette>> RECETTES = charger();

    private Base() {
    }

    static List<Recette> de(Dossier d) {
        return RECETTES.getOrDefault(d, List.of());
    }

    private static Map<Dossier, List<Recette>> charger() {
        Map<Dossier, List<Recette>> out = new EnumMap<>(Dossier.class);
        for (String f : FICHIERS) {
            List<Recette> l = List.of();
            for (String s : lignes(f)) {
                if (s.startsWith("[")) l = out.computeIfAbsent(Dossier.de(s.substring(1, s.indexOf(']'))), d -> new ArrayList<>());
                else l.add(recette(s.split(" ")));
            }
        }
        return out;
    }

    /** Les lignes utiles d'un fichier de data/pandoramc. */
    static List<String> lignes(String fichier) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(Base.class.getResourceAsStream("/data/pandoramc/" + fichier + ".txt"), StandardCharsets.UTF_8))) {
            return r.lines().filter(s -> !s.isBlank() && !s.startsWith("#")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String id(String nom) {
        return nom.contains(":") ? nom : "pandoramc:" + nom;
    }

    private static Recette recette(String[] m) {
        List<Ingredient> l = new ArrayList<>();
        for (int i = 3; i < m.length; i++) {
            String[] q = m[i].split("\\*");
            l.add(new Ingredient(id(q[0]), Integer.parseInt(q[1])));
        }
        return new Recette(id(m[0]), Integer.parseInt(m[1]), Integer.parseInt(m[2]), List.copyOf(l));
    }
}

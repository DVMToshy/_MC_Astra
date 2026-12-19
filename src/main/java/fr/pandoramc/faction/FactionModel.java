package fr.pandoramc.faction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * Les données du système de factions, telles qu'elles sont sauvegardées (en JSON) et envoyées aux menus.
 * Le serveur garde la seule copie qui compte ({@link Factions}) ; le menu admin et les terminaux en reçoivent une vue.
 */
public final class FactionModel {
    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /** Ce qu'on peut faire dans le monde : clé, libellé, précision. */
    public static final String[][] CATS = {
            {"poser", "Poser des blocs", "Construire"},
            {"casser", "Casser des blocs", "Détruire"},
            {"coffres", "Ouvrir les coffres", "Coffres, tonneaux, boîtes de Shulker…"},
            {"fours", "Utiliser les fours", "Fours, fumoirs, hauts fourneaux"},
            {"etablis", "Utiliser les établis", "Établis, enclumes, tailleurs de pierre…"},
            {"portes", "Portes et trappes", "Portes, trappes, portillons"},
            {"leviers", "Leviers et boutons", "Leviers, boutons"},
            {"mecanismes", "Mécanismes", "Répéteurs, comparateurs, distributeurs, entonnoirs…"},
            {"fonctionnels", "Autres blocs utiles", "Lits, chaudrons, lutrins, blocs du serveur…"},
    };

    /** Droits de gestion que donne un titre : clé, libellé. */
    public static final String[][] PERMS = {
            {"membres.voir", "Voir la liste des membres"},
            {"membres.ajouter", "Recruter des membres"},
            {"membres.retirer", "Exclure des membres"},
            {"membres.titres", "Changer le titre des membres"},
            {"infos", "Modifier la description"},
            {"sous_factions", "Gérer les sous-factions"},
            {"documents", "Gérer les documents (quêtes, annonces)"},
            {"ressources.voir", "Voir les ressources (ventes, stock des PNJ)"},
            {"ressources", "Retirer l'argent de la caisse"},
    };

    /** Emblèmes proposés (symboles). */
    public static final String[] EMBLEMS = {"⚑", "★", "✚", "☠", "⚒", "♛", "⚡", "◆", "☀", "☾", "♠", "⚔"};

    /** Couleurs proposées. */
    public static final int[] COLORS = {0xE5484D, 0xF5A524, 0xF2D14B, 0x3DB46D, 0x2EC4C4, 0x3E8EF7, 0xA66EF0, 0xF06BAA,
            0xB7BDC6, 0x8A6A4A, 0x6B8E23, 0x4A5568};

    private FactionModel() {}

    public static final class State {
        public int nextId = 1;
        public List<Faction> factions = new ArrayList<>();
        public List<Territory> territories = new ArrayList<>();
        public Settings settings = new Settings();

        public Faction faction(int id) {
            for (Faction f : factions) if (f.id == id) return f;
            return null;
        }

        /** Factions principales, puis chacune suivie de ses sous-factions (ordre de l'arbre). */
        public List<Faction> tree() {
            List<Faction> out = new ArrayList<>();
            for (Faction f : factions) {
                if (f.parent != 0) continue;
                out.add(f);
                out.addAll(children(f.id));
            }
            return out;
        }

        public List<Faction> children(int id) {
            List<Faction> out = new ArrayList<>();
            for (Faction f : factions) if (f.parent == id && id != 0) out.add(f);
            return out;
        }

        /** La faction principale dont ce joueur est membre (une seule), sinon null. */
        public Faction mainOf(String uuid) {
            for (Faction f : factions) if (f.parent == 0 && f.members.containsKey(uuid)) return f;
            return null;
        }

        public List<Territory> territoriesOf(int faction) {
            List<Territory> out = new ArrayList<>();
            for (Territory t : territories) if (t.faction == faction) out.add(t);
            return out;
        }
    }

    public static final class Faction {
        public int id;
        public String name = "";
        public int color = 0xE5484D;
        public String emblem = "⚑";
        public String description = "";
        public boolean active = true;
        /** 0 = faction principale ; sinon la faction à laquelle cette sous-faction est rattachée. */
        public int parent;
        /** Titres dans l'ordre de la hiérarchie : le premier est le plus haut. */
        public List<Title> titles = new ArrayList<>();
        /** Membres : UUID → nom et titre. */
        public Map<String, Member> members = new LinkedHashMap<>();
        /** Règles du territoire pour ses membres, pour les membres de la faction principale (sous-faction) et pour les autres. */
        public Map<String, Boolean> membres = new LinkedHashMap<>();
        public Map<String, Boolean> faction = new LinkedHashMap<>();
        public Map<String, Boolean> visiteurs = new LinkedHashMap<>();
        /** Droits propres à un joueur dans ce territoire : UUID → règle → oui / non. */
        public Map<String, Map<String, Boolean>> joueurs = new LinkedHashMap<>();
        /** Noms des joueurs qui ont des droits individuels (pour l'affichage). */
        public Map<String, String> noms = new LinkedHashMap<>();

        public Title title(int id) {
            for (Title t : titles) if (t.id == id) return t;
            return null;
        }

        /** Rang d'un titre : 0 = le plus haut. */
        public int rank(int titleId) {
            for (int i = 0; i < titles.size(); i++) if (titles.get(i).id == titleId) return i;
            return titles.size();
        }

        public Map<String, Boolean> rules(String group) {
            return switch (group) {
                case "faction" -> faction;
                case "visiteurs" -> visiteurs;
                default -> membres;
            };
        }
    }

    public static final class Title {
        public int id;
        public String name = "";
        public int color = 0xB7BDC6;
        public List<String> perms = new ArrayList<>();
        /** Règles du monde propres à ce titre (absentes = celles des membres). */
        public Map<String, Boolean> monde = new LinkedHashMap<>();
    }

    public static final class Member {
        public String name = "";
        public int title;

        public Member() {}

        public Member(String name, int title) {
            this.name = name;
            this.title = title;
        }
    }

    /** Un territoire : un rectangle de colonnes (toute la hauteur) dans une dimension. */
    public static final class Territory {
        public int id;
        public int faction;
        public String name = "";
        public String dim = "minecraft:overworld";
        public int x1, z1, x2, z2;

        public boolean contains(double x, double z) {
            return x >= x1 && x < x2 + 1 && z >= z1 && z < z2 + 1;
        }

        public long area() {
            return (long) (x2 - x1 + 1) * (z2 - z1 + 1);
        }
    }

    public static final class Settings {
        /** Règles hors de tout territoire (par défaut : tout est permis). */
        public Map<String, Boolean> sauvage = new LinkedHashMap<>();
        public boolean adminsLibres = true;
        public boolean creatifLibre = true;
        /** Joueurs autorisés à ouvrir le menu admin des factions : UUID → nom. */
        public Map<String, String> gestionnaires = new LinkedHashMap<>();
    }
}

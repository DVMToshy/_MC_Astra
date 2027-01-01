package fr.pandoramc.atelier;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ce qu'est un ingrédient, deviné d'après les mots de son identifiant : c'est ce qui choisit les outils et les étapes ({@link Etapes}). Un
 * objet ajouté plus tard est reconnu s'il porte un de ces mots (« planche_de_chene » : du bois) ; sinon c'est une {@link #PIECE} à monter.
 */
enum Matiere {
    // l'ordre compte : le premier qui reconnaît un mot gagne
    CLOUS("clou*", "nail*"),
    VIS("vis", "screw*"),
    BOULONS("ecrou*", "boulon*", "rivet*", "bolt*"),
    COLLE("colle", "resine", "goudron", "glue", "slime*", "resin*"),
    ADHESIF("adhesif", "scotch", "chatterton", "sparadrap", "tape"),
    AIGUILLE("aiguille", "suture", "needle"),
    POUDRE_NOIRE("canon&poudre", "amorce", "gunpowder"),
    DOUILLE("balle&usagee", "douille*", "casing*"),
    CABLE("fil&electrique", "cable*", "wire*"),
    CIRCUIT("circuit*", "fusible", "interrupteur", "antenne", "ecran", "camera", "telecommande", "parleur", "aimant", "composants", "condensateur", "clavier", "resistance", "disque", "redstone", "repeater", "comparator"),
    PILE("pile", "batterie", "battery"),
    LUMIERE("ampoule", "lampe", "phare", "neon", "led", "glowstone", "lantern"),
    ROUAGE("alternateur", "engrenage", "roulement", "ressort", "courroie", "poulie", "mecanisme", "moteur", "ventilateur", "piston", "pompe", "gear*", "spring"),
    CAOUTCHOUC("caoutchouc", "pneu", "semelle*", "rubber"),
    TUYAU("tuyau*", "tube*", "pipe*", "canon"),
    LAME("lame", "couteau*", "croc*", "griffe*", "corne*", "incisives", "epines", "silex", "flint", "scalpel", "pointe"),
    VERRE("eclats", "verre", "vitre", "plexiglas", "glass*", "bocal", "fiole"),
    CORDE("bobine&fer", "corde", "ficelle", "lacet*", "liane", "tendons", "sangle*", "elastique*", "rope*", "lead"),
    FIL("bobine", "fil", "soie", "string", "thread*"),
    FERRAILLE("ferraille", "rouille*", "conserve", "canette*", "scrap*"),
    TOLE("tole", "plaque", "acier", "fer", "cuivre", "metal", "or", "lingot*", "iron", "copper", "steel", "ingot"),
    BRANCHE("buche*", "branche*", "baton*", "manche*", "tige", "stick", "log", "logs"),
    BOIS("planche*", "panneau", "bois", "palette*", "contreplaque", "plank*", "wood*", "ecorce"),
    CUIR("cuir*", "peau*", "fourrure*", "leather", "hide"),
    TISSU("tissu*", "bache*", "toile*", "drap*", "laine", "coton", "fibre", "fibres", "feutre", "feather", "vetement*", "bandage*", "compresse*", "wool", "carpet", "cloth"),
    LIQUIDE("eau", "teinture*", "encre", "javel", "burette", "graisse", "desinfectant", "alcool", "extrait", "gnole", "bourbon", "biere", "serum", "vaccin", "morphine", "huile", "miel", "bouteille*", "sang", "lait", "water", "potion", "goutte"),
    PLANTE("feuille", "fleur", "petale", "racine*", "brins", "champignon*", "chapeau", "marguerite", "trefle", "fougere", "mousse", "bulbe", "clochette", "spores", "mures", "morille",
            "cepe*", "coulemelle*", "girolle*", "pleurote*", "shiitake*", "polypore", "quenouille", "graines", "mycelium", "ail", "ble", "epi", "raisin", "pomme", "noisettes", "glands", "cane", "beans", "flower", "leaves", "seeds"),
    SEC("poudre*", "sel", "sucre", "cendre*", "charbon", "engrais", "platre", "ciment", "doliprane", "antibiotiques", "vitamines", "medicaments", "pastille*", "farine", "tanin", "granules", "penicilline", "sand", "gravel", "dirt", "clay", "coal", "sugar", "dust"),
    PIECE;

    /** Tous ces mots ({@code &}), ou un mot qui commence ainsi ({@code *}). */
    private final String[][] mots;

    private static final Map<String, Matiere> MEMOIRE = new ConcurrentHashMap<>();
    private static final List<String> LAMES = List.of("couteau", "hache", "scie", "scalpel", "ciseaux", "machette", "epee", "rasoir", "pioche", "sword", "axe", "pickaxe", "shears");

    private static final List<String> MACHINES = List.of("moteur", "ventilateur", "pompe", "generateur", "tronconneuse", "perceuse", "compresseur", "treuil", "engine", "motor", "fan");

    Matiere(String... mots) {
        this.mots = Arrays.stream(mots).map(m -> m.split("&")).toArray(String[][]::new);
    }

    static Matiere de(String id) {
        return MEMOIRE.computeIfAbsent(id, i -> {
            List<String> l = mots(i);
            // une plaque de mousse n'est ni du métal, ni une plante
            if (l.contains("plaque") && l.contains("mousse")) return TISSU;
            for (Matiere m : values()) for (String[] tous : m.mots) if (Arrays.stream(tous).allMatch(mot -> l.stream().anyMatch(x -> reconnait(mot, x)))) return m;
            return PIECE;
        });
    }

    private static List<String> mots(String id) {
        return List.of(id.substring(id.indexOf(':') + 1).toLowerCase(Locale.ROOT).split("[_/.-]+"));
    }

    private static boolean reconnait(String mot, String x) {
        return mot.endsWith("*") ? x.startsWith(mot.substring(0, mot.length() - 1)) : x.equals(mot);
    }

    /** Une matière qu'on découpe ou qu'on taille à la forme de l'objet. */
    boolean forme() {
        return this == BOIS || this == BRANCHE || this == TISSU || this == CUIR || this == CAOUTCHOUC || this == TOLE;
    }

    /** L'objet fabriqué coupe : il faudra l'affûter. */
    static boolean lame(String id) {
        List<String> l = mots(id);
        return l.stream().anyMatch(LAMES::contains) || l.contains("lance") && !l.contains("arrosage") && !l.contains("roquettes");
    }

    /** Une roue à monter sur un axe (engrenage, roulement). */
    static boolean dents(String id) {
        return mots(id).stream().anyMatch(m -> m.startsWith("engrenage") || m.equals("roulement") || m.startsWith("gear") || m.equals("poulie"));
    }

    /** Une carte électronique, sur laquelle on soude des pièces. */
    static boolean carte(String id) {
        return mots(id).stream().anyMatch(m -> m.startsWith("circuit") || m.equals("redstone") || m.equals("repeater") || m.equals("comparator"));
    }

    static boolean teinture(String id) {
        return mots(id).stream().anyMatch(m -> m.startsWith("teinture"));
    }

    static boolean huile(String id) {
        return mots(id).stream().anyMatch(m -> m.equals("huile") || m.equals("graisse") || m.equals("oil") || m.equals("burette"));
    }

    /** L'objet fabriqué tourne : on le lance à la fin. */
    static boolean machine(String id) {
        return mots(id).stream().anyMatch(m -> MACHINES.stream().anyMatch(m::startsWith));
    }

    private static boolean un(String id, String... mots) {
        return mots(id).stream().anyMatch(m -> Arrays.stream(mots).anyMatch(m::startsWith));
    }

    /** L'objet fabriqué est fait de balles ou de cartouches. */
    static boolean munition(String id) {
        return un(id, "balle", "munition", "cartouche", "bullet", "ammo", "round") && !un(id, "cigarette");
    }

    /** 0 pistolet, 1 fusil, 2 chasse. */
    static int calibre(String id) {
        if (un(id, "cartouche", "chasse", "pompe", "plomb", "shell", "shotgun")) return 2;
        return un(id, "fusil", "ak", "sniper", "mitrailleuse", "rifle", "long", "lourd", "762", "556") ? 1 : 0;
    }

    /** Au démontage, ce qui se découd avec le tissu sans forcer. */
    static boolean souple(String id) {
        return switch (de(id)) {
            case TISSU, CUIR, CAOUTCHOUC, FIL, CORDE -> true;
            default -> un(id, "ouate", "bouton", "fermeture", "bande", "elastique");
        };
    }

    /** L'objet fabriqué est fait de cachets. */
    static boolean cachets(String id) {
        return un(id, "doliprane", "antibiotique", "vitamine", "medicament", "pastille", "comprime", "cachet", "pilule", "gelule", "pill");
    }
}

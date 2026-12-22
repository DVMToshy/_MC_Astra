package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import fr.pandoramc.armes.PiecesArmes;

/**
 * Découpe automatique d'une arme en grandes pièces (carcasse, canon, crosse, chargeur…). Les modèles TaCZ sont faits de
 * dizaines de petits os aux noms variés (« octagon4 », « group7 », « mag_standard »…) : chaque os rejoint la pièce que son
 * nom désigne, sinon celle de l'os qui le porte, sinon celle qui correspond à sa place sur l'arme. Aucun os n'est oublié.
 */
final class Decoupe {
    /** Un os qui a de la matière : son nom, ceux qui le portent (du plus proche au plus lointain) et sa boîte de profil. */
    record Os(String nom, List<String> parents, float[] box) {
    }

    /** Une pièce proposée. {@code apres} = numéros des pièces à poser avant elle. */
    record Piece(String nom, String item, List<String> os, List<Integer> apres, boolean serrage) {
    }

    private enum Genre {
        CARCASSE("Carcasse", "carcasse_d_arme", false),
        DETENTE("Mécanisme de détente", "mecanisme_de_detente", false),
        POIGNEE("Poignée", "poignee_d_arme", false),
        CROSSE("Crosse", "crosse_d_arme", false),
        CANON("Canon", "canon_d_arme", true),
        TUBE_GAZ("Tube à gaz", "tuyau_en_metal", false),
        GARDE("Garde-main", "garde_main", false),
        BIPIED("Bipied", "tuyau_en_metal", false),
        CULASSE("Culasse", "glissiere", true),
        BARILLET("Barillet", "barillet", false),
        CHARGEUR("Chargeur", "chargeur_vide", false),
        VISEE("Organes de visée", "organes_de_visee", false);

        final String nom, item;
        final boolean serrage;

        Genre(String nom, String item, boolean serrage) {
            this.nom = nom;
            this.item = item;
            this.serrage = serrage;
        }
    }

    private record Regle(Pattern motif, Genre genre) {
    }

    private static Regle r(String motif, Genre g) {
        return new Regle(Pattern.compile(motif, Pattern.CASE_INSENSITIVE), g);
    }

    /** Dans l'ordre : la première règle qui reconnaît le nom gagne. */
    private static final List<Regle> REGLES = List.of(
            r("bipod|basepod", Genre.BIPIED),
            r("sight|^iron$|carry", Genre.VISEE),
            r("mag_?release|magazine_?catch|bolt_?(release|catch)|slide_(release|lock)|hold_?release|cylinder_release|cap_release|release"
                    + "|trigger|hammer|safety|select|^switch|lever|^button", Genre.DETENTE),
            r("mag_?well", Genre.CARCASSE),
            r("cylinder", Genre.BARILLET),
            r("^(d_)?mag(_|\\d|$)|magazine|^box|belt|basket|feeder|^cell", Genre.CHARGEUR),
            r("hand_?guard|^hg|_hg|^guard|fore_?grip|mlok|^pump", Genre.GARDE),
            r("stock|butt|cheek|buffer", Genre.CROSSE),
            r("grip", Genre.POIGNEE),
            r("barrel|muzzle|gas|bayonet|stable_?ring|^rpg_?tube", Genre.CANON),
            r("bolt|slide|upper|cover|charge|^pull|carrier|chamber|breach|ejector|trapdoor|door", Genre.CULASSE),
            r("receiver|reciever|^lower|body|frame|^gun|^base|^main|motor", Genre.CARCASSE));

    private static final Pattern GAZ = Pattern.compile("gas", Pattern.CASE_INSENSITIVE);
    private static final Pattern SLIDE = Pattern.compile("slide", Pattern.CASE_INSENSITIVE);

    private Decoupe() {
    }

    private static Genre parNom(String nom) {
        for (Regle r : REGLES) if (r.motif().matcher(nom).find()) return r.genre();
        return null;
    }

    /** {@code gun} et {@code type} (type TaCZ) choisissent les pièces propres à la famille de l'arme. */
    static List<Piece> decouper(List<Os> os, String gun, String type) {
        if (os.isEmpty()) return List.of();
        Map<Genre, List<Os>> groupes = new EnumMap<>(Genre.class);
        List<Os> perdus = new ArrayList<>();
        for (Os o : os) {
            Genre g = parNom(o.nom());
            for (int i = 0; g == null && i < o.parents().size(); i++) g = parNom(o.parents().get(i));
            if (g == null) perdus.add(o);
            else groupes.computeIfAbsent(g, k -> new ArrayList<>()).add(o);
        }
        float[] tout = boite(os);
        for (Os o : perdus) groupes.computeIfAbsent(parPlace(o, tout, groupes), k -> new ArrayList<>()).add(o);

        // fusil à pompe : la partie qui coulisse sous le canon est la pompe, pas la culasse
        List<Os> culasse = groupes.get(Genre.CULASSE);
        boolean pompe = culasse != null && groupes.containsKey(Genre.CROSSE) && !groupes.containsKey(Genre.GARDE);
        if (pompe) {
            List<Os> glisse = culasse.stream().filter(o -> SLIDE.matcher(o.nom()).find()).toList();
            pompe = !glisse.isEmpty();
            if (pompe) {
                culasse.removeAll(glisse);
                if (culasse.isEmpty()) groupes.remove(Genre.CULASSE);
                groupes.put(Genre.GARDE, new ArrayList<>(glisse));
            }
        }

        // AK : le tube à gaz se monte à part du canon
        List<Os> canon = groupes.get(Genre.CANON);
        if (canon != null && PiecesArmes.estAk(gun)) {
            List<Os> gaz = canon.stream().filter(o -> GAZ.matcher(o.nom()).find()).toList();
            if (!gaz.isEmpty() && gaz.size() < canon.size()) {
                canon.removeAll(gaz);
                groupes.put(Genre.TUBE_GAZ, new ArrayList<>(gaz));
            }
        }

        // il faut une base sur laquelle monter le reste : à défaut de carcasse, la plus grosse pièce
        Genre base = Genre.CARCASSE;
        if (!groupes.containsKey(base)) for (Genre g : groupes.keySet())
            if (base == Genre.CARCASSE || aire(groupes.get(g)) > aire(groupes.get(base))) base = g;
        List<Genre> ordre = new ArrayList<>(groupes.keySet());
        ordre.remove(base);
        ordre.add(0, base);

        boolean pistolet = !groupes.containsKey(Genre.CROSSE) && groupes.containsKey(Genre.CULASSE)
                && groupes.get(Genre.CULASSE).stream().anyMatch(o -> SLIDE.matcher(o.nom()).find());
        List<Piece> out = new ArrayList<>();
        for (Genre g : ordre) {
            List<Integer> apres = new ArrayList<>();
            if (g != base) {
                apres.add(0);
                Genre avant = switch (g) {
                    case GARDE, BIPIED, CULASSE, TUBE_GAZ -> Genre.CANON;
                    case CHARGEUR, VISEE -> Genre.CULASSE;
                    default -> null;
                };
                int i = avant == null ? -1 : ordre.indexOf(avant);
                if (i > 0) apres.add(i);
            }
            String nom = g == Genre.CULASSE && pistolet ? "Glissière" : g == Genre.GARDE && pompe ? "Pompe"
                    : g == Genre.CHARGEUR && pompe ? "Tube magasin" : g.nom;
            out.add(new Piece(nom, PiecesArmes.precise(gun, type, nom, "pandoramc:" + g.item), groupes.get(g).stream().map(Os::nom).distinct().toList(), apres, g.serrage && g != base));
        }
        return out;
    }

    /** Os sans nom parlant : la pièce selon leur place sur l'arme. */
    private static Genre parPlace(Os o, float[] tout, Map<Genre, List<Os>> groupes) {
        float x = ((o.box()[0] + o.box()[3]) / 2 - tout[0]) / Math.max(1e-4F, tout[3] - tout[0]);
        if (x > 0.72F) return Genre.CANON;
        if (x < 0.22F && groupes.containsKey(Genre.CROSSE)) return Genre.CROSSE;
        return Genre.CARCASSE;
    }

    private static float[] boite(List<Os> os) {
        float[] b = os.get(0).box().clone();
        for (Os o : os) for (int i = 0; i < 3; i++) {
            b[i] = Math.min(b[i], o.box()[i]);
            b[i + 3] = Math.max(b[i + 3], o.box()[i + 3]);
        }
        return b;
    }

    private static float aire(List<Os> os) {
        float a = 0;
        for (Os o : os) a += (o.box()[3] - o.box()[0]) * (o.box()[4] - o.box()[1]);
        return a;
    }
}

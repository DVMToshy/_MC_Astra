package fr.pandoramc.armes;

import java.util.Locale;
import java.util.regex.Pattern;

import fr.pandoramc.PandoraMC;

/** Pièces propres à une famille d'armes (AK, fusils à pompe, pistolets, snipers, armes lourdes). */
public final class PiecesArmes {
    private static final String NS = PandoraMC.MODID + ":";
    /** Famille AK, d'après l'identifiant de l'arme (« tacz:ak47 », « tacz:rpk », « tacz:type_81 »…). */
    private static final Pattern AK = Pattern.compile("(^|[:_])(ak[ms]?|aks|rpk)(\\d|_|$)|type_?(56|81)");

    private PiecesArmes() {
    }

    public static boolean estAk(String gun) {
        return AK.matcher(gun.toLowerCase(Locale.ROOT)).find();
    }

    /**
     * L'item précis d'une pièce : une pièce générale (« canon_d_arme », « chargeur_vide »…) devient celle de la famille de
     * l'arme. {@code type} = type TaCZ (« pistol », « rifle », « sniper », « shotgun », « mg », « rpg »…), vide si inconnu.
     * Tout autre item est rendu tel quel.
     */
    public static String precise(String gun, String type, String piece, String item) {
        if (!item.startsWith(NS)) return item;
        String nom = piece.toLowerCase(Locale.ROOT);
        boolean ak = estAk(gun);
        String r = switch (item.substring(NS.length())) {
            case "crosse_d_arme" -> ak ? "crosse_ak" : type.equals("shotgun") ? "crosse_en_bois" : null;
            case "garde_main" -> nom.contains("pompe") ? "pompe_de_fusil" : ak ? "garde_main_ak" : null;
            case "glissiere" -> ak ? "couvre_culasse_ak" : type.equals("sniper") ? "culasse_a_verrou" : null;
            case "canon_d_arme" -> switch (type) {
                case "pistol" -> "canon_de_pistolet";
                case "sniper", "mg" -> "canon_long";
                case "rpg" -> "tube_lance_roquettes";
                default -> null;
            };
            case "chargeur_vide" -> nom.contains("tube magasin") ? "tube_magasin" : ak ? "chargeur_ak"
                    : type.equals("pistol") ? "chargeur_de_pistolet" : type.equals("mg") ? "boite_chargeur" : null;
            case "tuyau_en_metal" -> nom.contains("tube à gaz") ? "tube_a_gaz" : nom.contains("tube magasin") ? "tube_magasin"
                    : nom.contains("bipied") ? "bipied" : null;
            case "ressort" -> nom.contains("chien") ? "chien_d_arme" : null;
            case "vis" -> nom.contains("arrêtoir") || nom.contains("sûreté") ? "arretoir_et_surete" : null;
            default -> null;
        };
        return r == null ? item : NS + r;
    }
}

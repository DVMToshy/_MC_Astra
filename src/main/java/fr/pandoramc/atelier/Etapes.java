package fr.pandoramc.atelier;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/** Les étapes du travail à chaque table, dans l'ordre (la forge a les siennes, {@link Forge}). Les règles de chaque étape sont dans client.Etabli. */
public final class Etapes {
    /** {@code icone} : nom de l'étape et de son dessin ; {@code coups} : gestes réussis pour passer à la suivante ; le son s'entend autour de la table. */
    public record Etape(String icone, String nom, int coups, SoundEvent son, float volume, float ton) {
    }

    private static final Map<Dossier, List<Etape>> TOUTES = new EnumMap<>(Dossier.class);

    static {
        TOUTES.put(Dossier.MENUISIER, List.of(
                new Etape("tracer", "Tracer la pièce", 2, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.6F, 1.3F),
                new Etape("scier", "Scier les bouts", 2, SoundEvents.WOOD_BREAK, 0.8F, 0.9F),
                new Etape("raboter", "Raboter", 3, SoundEvents.AXE_STRIP, 0.8F, 0.9F),
                new Etape("clouer", "Clouer l'assemblage", 3, SoundEvents.WOOD_HIT, 1, 0.8F),
                new Etape("vernir", "Vernir", 1, SoundEvents.HONEY_BLOCK_SLIDE, 0.7F, 1.2F)));
        TOUTES.put(Dossier.COUTURE, List.of(
                new Etape("couper", "Couper le tissu", 2, SoundEvents.SHEEP_SHEAR, 0.7F, 1),
                new Etape("epingler", "Épingler", 3, SoundEvents.WOOL_PLACE, 0.7F, 1.5F),
                new Etape("piquer", "Piquer à la machine", 2, SoundEvents.WOOL_HIT, 0.8F, 1.2F),
                new Etape("coudre", "Finir à la main", 3, SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.7F, 1.4F),
                new Etape("repasser", "Repasser", 1, SoundEvents.FIRE_EXTINGUISH, 0.4F, 1.4F)));
        TOUTES.put(Dossier.PHARMACIE, List.of(
                new Etape("peser", "Peser les poudres", 2, SoundEvents.SAND_PLACE, 0.6F, 1.4F),
                new Etape("broyer", "Broyer", 2, SoundEvents.GRINDSTONE_USE, 0.4F, 1.5F),
                new Etape("verser", "Verser les solutions", 3, SoundEvents.BOTTLE_FILL, 0.8F, 1),
                new Etape("chauffer", "Chauffer le mélange", 1, SoundEvents.BREWING_STAND_BREW, 0.8F, 1),
                new Etape("filtrer", "Filtrer", 2, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, 1, 1.2F)));
        TOUTES.put(Dossier.MUNITIONS, List.of(
                new Etape("ecouvillonner", "Nettoyer les douilles", 2, SoundEvents.BRUSH_GENERIC, 0.8F, 1.2F),
                new Etape("amorcer", "Placer les amorces", 3, SoundEvents.LEVER_CLICK, 0.7F, 1.6F),
                new Etape("doser", "Doser la poudre", 3, SoundEvents.SAND_PLACE, 0.6F, 1.2F),
                new Etape("poser", "Poser les ogives", 3, SoundEvents.CHAIN_PLACE, 0.7F, 1.5F),
                new Etape("sertir", "Sertir à la presse", 2, SoundEvents.PISTON_EXTEND, 0.4F, 1.3F)));
        TOUTES.put(Dossier.ELECTRONIQUE, List.of(
                new Etape("denuder", "Dénuder les fils", 3, SoundEvents.WOOL_BREAK, 0.6F, 1.6F),
                new Etape("composants", "Placer les pièces", 3, SoundEvents.LEVER_CLICK, 0.6F, 1.8F),
                new Etape("souder", "Souder", 3, SoundEvents.LAVA_EXTINGUISH, 0.25F, 1.8F),
                new Etape("cabler", "Brancher les fils", 3, SoundEvents.COMPARATOR_CLICK, 0.8F, 1.3F),
                new Etape("tester", "Régler le signal", 2, SoundEvents.NOTE_BLOCK_BIT.value(), 0.6F, 1.4F)));
        TOUTES.put(Dossier.MECANICIEN, List.of(
                new Etape("degripper", "Enlever la rouille", 1, SoundEvents.BRUSH_GRAVEL, 0.9F, 1.2F),
                new Etape("engrenages", "Monter les engrenages", 3, SoundEvents.CHAIN_PLACE, 0.8F, 0.8F),
                new Etape("visser", "Visser le couvercle", 3, SoundEvents.CHAIN_STEP, 0.9F, 1.4F),
                new Etape("serrer", "Serrer les boulons", 3, SoundEvents.ANVIL_PLACE, 0.2F, 1.8F),
                new Etape("demarrer", "Lancer le moteur", 2, SoundEvents.MINECART_RIDING, 0.6F, 1.2F)));
        TOUTES.put(Dossier.FORTUNE, List.of(
                new Etape("trier", "Trier la ferraille", 3, SoundEvents.CHAIN_HIT, 0.7F, 1.2F),
                new Etape("redresser", "Redresser la tôle", 3, SoundEvents.ANVIL_LAND, 0.2F, 1.6F),
                new Etape("percer", "Percer", 2, SoundEvents.GRINDSTONE_USE, 0.4F, 1.3F),
                new Etape("enrouler", "Bander le montage", 2, SoundEvents.WOOL_PLACE, 0.8F, 1.3F),
                new Etape("nouer", "Attacher", 2, SoundEvents.LEASH_KNOT_PLACE, 0.9F, 1)));
    }

    private Etapes() {
    }

    /** Les étapes de cette table (vide pour la forge). */
    public static List<Etape> de(Dossier d) {
        return TOUTES.getOrDefault(d, List.of());
    }

    static int coups(Dossier d) {
        return de(d).stream().mapToInt(Etape::coups).sum();
    }

    /** Le rang de l'étape en cours après {@code faits} gestes réussis (la dernière quand tout est fini). */
    public static int rang(Dossier d, int faits) {
        List<Etape> l = de(d);
        for (int i = 0; i < l.size(); i++) if ((faits -= l.get(i).coups()) < 0) return i;
        return l.size() - 1;
    }

    /** Gestes réussis avant le début de cette étape. */
    public static int debut(Dossier d, int rang) {
        return de(d).subList(0, rang).stream().mapToInt(Etape::coups).sum();
    }
}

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
    }

    private Etapes() {
    }

    /** Les étapes de cette table, ou une liste vide si elle garde ses quatre gestes d'origine. */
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

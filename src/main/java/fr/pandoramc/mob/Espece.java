package fr.pandoramc.mob;

import java.util.List;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

/**
 * Ce qui rend une espèce adoptable : ses noms, ce qu'elle mange, comment on l'apprivoise (des étapes à faire
 * dans l'ordre) et comment elle se reproduit. Une espèce = une constante dans la classe de l'animal.
 *
 * @param nourriture    ce qu'elle mange tous les jours (tag d'items dans data/pandoramc/tags/item/animaux)
 * @param nomNourriture ce tag en toutes lettres, pour les textes (« de la viande »)
 * @param garde         vrai si elle sait monter la garde et défendre son maître
 */
public record Espece(String male, String femelle, String petit, TagKey<Item> nourriture, String nomNourriture,
                     List<Etape> etapes, Accouplement accouplement, boolean garde) {

    /** Un animal d'élevage : on ne l'apprivoise pas, on l'attrape à la laisse, et tout le monde peut s'en occuper. */
    public Espece(String male, String femelle, String petit, TagKey<Item> nourriture, String nomNourriture, Accouplement accouplement) {
        this(male, femelle, petit, nourriture, nomNourriture, List.of(), accouplement, false);
    }

    /** Sans étape d'apprivoisement, c'est un animal d'élevage : ni maître, ni ordres. */
    public boolean elevage() {
        return etapes.isEmpty();
    }

    /** Tag d'items « pandoramc:animaux/&lt;nom&gt; ». */
    public static TagKey<Item> aliments(String nom) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "animaux/" + nom));
    }

    /** Ce que le joueur doit faire à une étape. */
    public enum Action {
        /** Clic droit sur l'animal avec l'item. */
        DONNER,
        /** Item jeté au sol près de lui : il vient le manger. */
        JETER,
        /** Clic droit, main vide. */
        CARESSER,
        /** Rien : le temps passe tant que la condition est vraie, à moins de {@link Adoptable#PROCHE} blocs. {@code fois} = secondes. */
        PATIENTER,
        /** Autre chose : le code de l'espèce appelle {@link Adoptable#avancer}. */
        SPECIAL
    }

    /** Une condition sur l'animal et le joueur ; se combine avec {@link #et}. */
    @FunctionalInterface
    public interface Condition {
        boolean ok(Adoptable animal, ServerPlayer joueur);

        default Condition et(Condition autre) {
            return (a, j) -> ok(a, j) && autre.ok(a, j);
        }
    }

    public static final Condition TOUJOURS = (a, j) -> true;
    public static final Condition ACCROUPI = (a, j) -> j.isShiftKeyDown();
    /** Accroupi et sans bouger (tourner la tête est permis). */
    public static final Condition ACCROUPI_IMMOBILE = (a, j) -> j.isShiftKeyDown() && Adoption.immobile(j);
    public static final Condition NUIT = (a, j) -> a.level().isNight();
    public static final Condition JOUR = (a, j) -> a.level().isDay();
    /** Pas de lumière de torche ni de lampe là où il est. */
    public static final Condition DANS_LE_NOIR = (a, j) -> a.level().getMaxLocalRawBrightness(a.blockPosition()) <= 7;
    public static final Condition PRES_DE_L_EAU = (a, j) -> {
        for (BlockPos p : BlockPos.betweenClosed(a.blockPosition().offset(-5, -2, -5), a.blockPosition().offset(5, 1, 5))) {
            if (a.level().getFluidState(p).is(FluidTags.WATER)) return true;
        }
        return false;
    };

    /**
     * Une étape de l'apprivoisement.
     *
     * @param fois   combien de fois (secondes pour {@link Action#PATIENTER})
     * @param delai  secondes à laisser passer entre deux fois
     * @param objet  l'item demandé (DONNER, JETER), sinon null
     * @param texte  la consigne, montrée dans la fiche et quand on s'y prend mal
     * @param refus  ce qu'on dit quand la condition n'est pas remplie
     */
    public record Etape(Action action, int fois, int delai, @Nullable TagKey<Item> objet, Condition condition, String texte, String refus) {
        public static Etape donner(TagKey<Item> objet, int fois, int delai, Condition condition, String texte, String refus) {
            return new Etape(Action.DONNER, fois, delai, objet, condition, texte, refus);
        }

        public static Etape jeter(TagKey<Item> objet, int fois, String texte) {
            return new Etape(Action.JETER, fois, 0, objet, TOUJOURS, texte, "");
        }

        public static Etape caresser(int fois, int delai, Condition condition, String texte, String refus) {
            return new Etape(Action.CARESSER, fois, delai, null, condition, texte, refus);
        }

        public static Etape patienter(int secondes, Condition condition, String texte) {
            return new Etape(Action.PATIENTER, secondes, 0, null, condition, texte, "");
        }

        public static Etape special(int fois, String texte) {
            return new Etape(Action.SPECIAL, fois, 0, null, TOUJOURS, texte, "");
        }
    }

    /**
     * La reproduction : un mâle et une femelle du même type, adultes, pas affamés, et en confiance s'ils ont un maître ;
     * on donne à chacun la nourriture demandée quand la condition est remplie. Les durées se règlent dans Systèmes › Mob.
     *
     * @param couvee    faux = la mère porte ses petits ; vrai = elle reste assise à couver, un coup la fait se lever
     * @param porteeMin petits par portée (le maximum est un réglage)
     * @param texte     la méthode en toutes lettres, montrée dans la fiche
     */
    public record Accouplement(TagKey<Item> nourriture, Condition condition, String refus, boolean couvee, int porteeMin, String texte) {}
}

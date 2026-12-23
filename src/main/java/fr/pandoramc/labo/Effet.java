package fr.pandoramc.labo;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import net.minecraft.core.registries.BuiltInRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * Hallucinations possibles. Chacune vient d'un ingrédient ajouté dans la cuve ; sans ingrédient, c'est la Lueur.
 * Les valeurs d'ici sont celles de départ : tout se règle dans F6 › Systèmes › Drogue › Effets.
 */
public enum Effet {
    LUEUR("Lueur", "", 0x8E6BFF, 0.20F),
    ARC("Arc-en-ciel", "bulbe_lumineux", 0xFF6BD6, 0.35F),
    GEANT("Géant", "chapeau_d_amanite", 0xFF4A4A, 0.45F),
    BRAISE("Braise", "petale_de_braise", 0xFF8A2E, 0.53F),
    FLOTTEMENT("Flottement", "goutte_de_parasol", 0xFFD84A, 0.61F),
    MAUVAIS("Mauvais trip", "spores_toxiques", 0x57C24A, 0.78F),
    FANTOMES("Fantômes", "clochette_fantome", 0x5FE8F0, 0.92F);

    /** Teinte du tourbillon au départ (bleu), en tours de roue chromatique. */
    private static final float DEPART = 0.58F;

    final String baseNom, baseIngredient;
    final int baseCouleur;
    final float basePlace;

    Effet(String nom, String ingredient, int couleur, float place) {
        this.baseNom = nom;
        this.baseIngredient = ingredient;
        this.baseCouleur = couleur;
        this.basePlace = place;
    }

    public String nom() {
        return LaboReglages.effet(this).nom;
    }

    public int couleur() {
        return LaboReglages.effet(this).couleur;
    }

    /** Où tombe sa couleur dans le tourbillon de la cuve (0 = départ, 1 = fin du passage des couleurs). */
    public float place() {
        return LaboReglages.effet(this).place / 100F;
    }

    /** Désactivé : ni ingrédient, ni hallucination. */
    public boolean actif() {
        return LaboReglages.effet(this).actif;
    }

    public float force() {
        return LaboReglages.effet(this).force / 100F;
    }

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    @Nullable
    public static Effet parId(String id) {
        for (Effet e : values()) if (e.id().equals(id)) return e;
        return null;
    }

    /** L'effet que donne cet ingrédient, ou null si ce n'en est pas un. */
    @Nullable
    public static Effet de(ItemStack stack) {
        if (stack.isEmpty()) return null;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        for (Effet e : values()) if (e.actif() && LaboReglages.effet(e).ingredients.contains(id)) return e;
        return null;
    }

    public static List<Effet> liste(List<String> ids) {
        List<Effet> out = new ArrayList<>();
        for (String id : ids) {
            Effet e = parId(id);
            if (e != null && !out.contains(e)) out.add(e);
        }
        if (out.isEmpty()) out.add(LUEUR);
        return out;
    }

    /** « Braise + Géant ». */
    public static String noms(List<String> ids) {
        return String.join(" + ", liste(ids).stream().map(Effet::nom).toList());
    }

    /** Couleur d'un mélange : la moyenne de ses effets. */
    public static int couleur(List<String> ids) {
        int r = 0, g = 0, b = 0;
        List<Effet> all = liste(ids);
        for (Effet e : all) {
            r += e.couleur() >> 16 & 255;
            g += e.couleur() >> 8 & 255;
            b += e.couleur() & 255;
        }
        int n = all.size();
        return r / n << 16 | g / n << 8 | b / n;
    }

    /** Où arrêter la cuve pour ce mélange (0 à 1). */
    public static float place(List<String> ids) {
        List<Effet> all = liste(ids);
        float t = 0;
        for (Effet e : all) t += e.place();
        return t / all.size();
    }

    /** Couleur du tourbillon quand il en est à {@code t} (0 à 1) : un tour complet des couleurs. */
    public static int tourbillon(float t) {
        return Mth.hsvToRgb(Mth.frac(DEPART + t), 0.68F, 1F) & 0xFFFFFF;
    }
}

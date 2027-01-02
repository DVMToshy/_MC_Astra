package fr.pandoramc.outfit;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.blessures.Blessures;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;

/** Types de dégâts que les vêtements arrêtent, chacun à sa façon (voir {@link Protection}). */
public enum Degat {
    BALLE("Balles", "Balle", 0xFFB340),
    TRANCHANT("Tranchant", "Tranchant", 0x5AC8FA),
    CONTONDANT("Contondant", "Contondant", 0xC9A06A),
    MORSURE("Morsure", "Morsure", 0xFF6B6B),
    GRIFFURE("Griffure", "Griffure", 0xFF8A65),
    CHUTE("Chute", "Chute", 0xA0B4CD);

    /** Types qu'une arme ou un monstre peut faire (les balles et les chutes ont leur propre source). */
    public static final Degat[] COUPS = {TRANCHANT, CONTONDANT, MORSURE, GRIFFURE};

    /** Nom sur une pièce (« Balles 50 % »), et nom d'une attaque. */
    public final String nom, attaque;
    public final int couleur;

    Degat(String nom, String attaque, int couleur) {
        this.nom = nom;
        this.attaque = attaque;
        this.couleur = couleur;
    }

    /** Clé dans les fichiers : « balle », « tranchant »... */
    public String cle() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    @Nullable
    public static Degat par(String cle) {
        for (Degat d : values()) if (d.cle().equals(cle)) return d;
        return null;
    }

    /** Marque laissée sur la peau. */
    public int marque() {
        return switch (this) {
            case BALLE -> Blessure.BALLE;
            case TRANCHANT, GRIFFURE -> Blessure.COUPURE;
            case MORSURE -> Blessure.MORSURE;
            default -> Blessure.BLEU;
        };
    }

    /** Type de dégâts d'une arme tenue en main : celui réglé en jeu, sinon {@link #deBase} ; null si ce n'est pas une arme. */
    @Nullable
    public static Degat arme(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Degat choisi = Tenues.arme(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        return choisi != null ? choisi : deBase(stack);
    }

    @Nullable
    public static Degat deBase(ItemStack stack) {
        fr.pandoramc.armes.Melee melee = fr.pandoramc.armes.Melee.de(stack);
        if (melee != null) return melee.contondant ? CONTONDANT : TRANCHANT;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (id.equals("marteau") || id.equals("matraque") || stack.getItem() instanceof MaceItem) return CONTONDANT;
        if (stack.getItem() instanceof SwordItem || stack.getItem() instanceof AxeItem || stack.getItem() instanceof TridentItem
                || stack.getItem() instanceof ShearsItem || id.equals("tournevis")) return TRANCHANT;
        // Pioche, pelle, houe, ou coup de crosse.
        if (stack.getItem() instanceof DiggerItem || Tacz.loaded() && TaczGuns.isGun(stack)) return CONTONDANT;
        return null;
    }

    /** Type de dégâts de ce coup, ou null s'il n'est pas dans la liste (feu, faim, explosion, poison...). */
    @Nullable
    public static Degat de(DamageSource source) {
        if (source.is(Blessures.BALLES)) return BALLE;
        if (source.is(DamageTypeTags.IS_EXPLOSION) || source.is(DamageTypeTags.IS_FIRE)) return null;
        if (source.is(DamageTypeTags.IS_FALL)) return CHUTE;
        if (source.is(DamageTypeTags.IS_PROJECTILE)) return source.getDirectEntity() instanceof AbstractArrow ? TRANCHANT : CONTONDANT;
        if (source.is(DamageTypes.CACTUS) || source.is(DamageTypes.SWEET_BERRY_BUSH) || source.is(DamageTypes.THORNS)) return GRIFFURE;
        if (source.is(DamageTypes.FLY_INTO_WALL) || source.is(DamageTypeTags.DAMAGES_HELMET)) return CONTONDANT;
        if (fr.pandoramc.armes.Javelot.talon(source)) return CONTONDANT;
        if (coup(source)) return de((LivingEntity) source.getDirectEntity());
        return null;
    }

    /** Un coup donné de près par un joueur ou un monstre. */
    public static boolean coup(DamageSource source) {
        return source.getDirectEntity() instanceof LivingEntity && source.getDirectEntity() == source.getEntity()
                && (source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.STING));
    }

    private static Degat de(LivingEntity attaquant) {
        Degat arme = arme(attaquant.getMainHandItem());
        return arme != null ? arme : Tenues.monstre(attaquant);
    }
}

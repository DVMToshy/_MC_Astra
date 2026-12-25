package fr.pandoramc.atelier;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/** Les étapes du travail à la forge, dans l'ordre ; {@code coups} : gestes réussis pour passer à la suivante. */
public enum Forge {
    SOUFFLER("Attiser le feu", 1, SoundEvents.FIRE_AMBIENT, 0.9F, 0.8F),
    CHAUFFER("Chauffer le métal", 1, SoundEvents.FIRECHARGE_USE, 0.3F, 0.7F),
    DEGROSSIR("Dégrossir", 3, SoundEvents.ANVIL_PLACE, 0.35F, 0.9F),
    RECHAUFFER("Remettre au feu", 1, SoundEvents.FIRECHARGE_USE, 0.3F, 0.8F),
    AFFINER("Affiner", 3, SoundEvents.ANVIL_PLACE, 0.3F, 1.2F),
    TREMPER("Tremper", 1, SoundEvents.FIRE_EXTINGUISH, 0.6F, 0.9F),
    BROSSER("Brosser", 1, SoundEvents.GRINDSTONE_USE, 0.4F, 1.3F);

    /** Gestes de tout le travail, et erreurs qui le ratent : une de plus qu'aux tables, il y a plus d'étapes. */
    public static final int COUPS, ERREURS = 4;

    static {
        int n = 0;
        for (Forge f : values()) n += f.coups;
        COUPS = n;
    }

    public final String nom;
    public final int coups;
    final SoundEvent son;
    final float volume, ton;

    Forge(String nom, int coups, SoundEvent son, float volume, float ton) {
        this.nom = nom;
        this.coups = coups;
        this.son = son;
        this.volume = volume;
        this.ton = ton;
    }

    /** L'étape en cours après {@code faits} gestes réussis (la dernière quand tout est fini). */
    public static Forge etape(int faits) {
        for (Forge f : values()) {
            if (faits < f.coups) return f;
            faits -= f.coups;
        }
        return BROSSER;
    }

    /** Gestes réussis avant le début de cette étape. */
    public int debut() {
        int n = 0;
        for (int i = 0; i < ordinal(); i++) n += values()[i].coups;
        return n;
    }

    public boolean marteau() {
        return this == DEGROSSIR || this == AFFINER;
    }

    public boolean feu() {
        return this == CHAUFFER || this == RECHAUFFER;
    }
}

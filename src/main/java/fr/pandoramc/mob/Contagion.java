package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.coma.Coma;
import fr.pandoramc.labo.Trip;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Maladie ou effet qu'un monstre transmet en frappant, choisi pour chacune de ses couleurs dans Systèmes › Mob :
 * sorte, chance à chaque coup, durée et force.
 */
public enum Contagion {
    // L'ordre est enregistré : n'ajouter qu'à la fin.
    AUCUNE("Rien", null),
    INFECTION("Infection", null),
    POISON("Poison", MobEffects.POISON),
    NECROSE("Nécrose", MobEffects.WITHER),
    LENTEUR("Lenteur", MobEffects.MOVEMENT_SLOWDOWN),
    FAIBLESSE("Faiblesse", MobEffects.WEAKNESS),
    NAUSEE("Nausée", MobEffects.CONFUSION),
    CECITE("Cécité", MobEffects.BLINDNESS),
    FAIM("Faim", MobEffects.HUNGER),
    HALLUCINATIONS("Hallucinations", null);

    /** Début des clés de ces réglages ; suivi du numéro de la couleur. */
    public static final String CLE = "effet_";
    public static final String SORTE = CLE + "sorte_", CHANCE = CLE + "chance_", DUREE = CLE + "duree_", FORCE = CLE + "force_";

    public final String nom;
    @Nullable
    private final Holder<MobEffect> effet;

    Contagion(String nom, @Nullable Holder<MobEffect> effet) {
        this.nom = nom;
        this.effet = effet;
    }

    public static Contagion of(int i) {
        return values()[Math.max(0, Math.min(values().length - 1, i))];
    }

    /** Une infection dure jusqu'aux antibiotiques : pas de durée à régler. */
    public boolean dure() {
        return this != AUCUNE && this != INFECTION;
    }

    /** La force dite en mots ou en chiffres, pour le menu. */
    public String force(int force) {
        return this == INFECTION ? force <= 1 ? "Début" : force == 2 ? "Avancée" : "Malade" : String.valueOf(force);
    }

    /** Valeurs de départ d'une couleur. */
    record Base(Contagion sorte, int chance, int duree, int force) {}

    static List<Mobs.Stat> reglages(Base... couleurs) {
        List<Mobs.Stat> l = new ArrayList<>();
        for (int i = 0; i < couleurs.length; i++) {
            Base b = couleurs[i];
            l.add(new Mobs.Stat(SORTE + i, "Transmet", "", 0, values().length - 1, b.sorte.ordinal(), 1));
            l.add(new Mobs.Stat(CHANCE + i, "Chance par coup", "%", 1, 100, b.chance, 1));
            l.add(new Mobs.Stat(DUREE + i, "Durée", "s", 1, 1200, b.duree, 1));
            l.add(new Mobs.Stat(FORCE + i, "Force", "", 1, 5, b.force, 1));
        }
        return l;
    }

    /** Après un coup qui a vraiment blessé : la couleur du monstre transmet peut-être son effet. */
    static void transmettre(LivingEntity mob, String id, int couleur, LivingEntity cible) {
        Contagion c = of(Mobs.get(id, SORTE + couleur));
        if (c == AUCUNE || !cible.isAlive() || mob.getRandom().nextInt(100) >= Mobs.get(id, CHANCE + couleur)) return;
        if (cible instanceof Player p && (p.isCreative() || p.isSpectator() || Coma.actif(p))) return;
        int ticks = Mobs.get(id, DUREE + couleur) * 20, force = Mobs.get(id, FORCE + couleur);
        if (c.effet != null) {
            // Sans les bulles de potion autour du corps ; l'icône reste affichée.
            cible.addEffect(new MobEffectInstance(c.effet, ticks, force - 1, false, false, true), mob);
        } else if (cible instanceof ServerPlayer p) {
            if (c == INFECTION) Blessures.contaminer(p, force);
            else Trip.commencer(p, List.of("mauvais"), ticks, 60 + 40 * force, "Quelque chose dans cette morsure te monte à la tête…");
        }
    }
}

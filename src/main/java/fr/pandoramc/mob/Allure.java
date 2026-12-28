package fr.pandoramc.mob;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/**
 * Ce que le client retient du mouvement d'un animal pour l'animer sans à-coups : la distance vraiment parcourue, sa vitesse,
 * la façon dont il tourne et son regard, tous adoucis. La marche avance avec la distance : les pieds ne glissent pas.
 */
public final class Allure {
    private boolean pret = false;
    private double x, z;
    private float corps;
    /** Distance parcourue depuis le début (elle recule s'il recule), vitesse en blocs par tick, virage en degrés par tick. */
    private double distance, distanceO;
    private float vitesse, vitesseO, tour, tourO, traine, traineO, lacet, lacetO, tangage, tangageO;

    /** Place dans le cycle des pattes (0 à 1), avancée à chaque image par le modèle. */
    private float phase;
    private double vue;

    void tick(LivingEntity e) {
        if (!pret) {
            x = e.getX();
            z = e.getZ();
            corps = e.yBodyRot;
            pret = true;
        }
        double dx = e.getX() - x, dz = e.getZ() - z;
        x = e.getX();
        z = e.getZ();
        double pas = Math.sqrt(dx * dx + dz * dz);
        if (pas > 3) pas = 0; // téléporté
        float cap = e.yBodyRot * Mth.DEG_TO_RAD;
        boolean recule = -Mth.sin(cap) * dx + Mth.cos(cap) * dz < -0.3 * pas;
        float virage = Mth.clamp(Mth.wrapDegrees(e.yBodyRot - corps), -30F, 30F);
        corps = e.yBodyRot;

        tourO = tour;
        tour += (virage - tour) * 0.3F;
        traineO = traine;
        traine += (tour - traine) * 0.22F;
        // Tourner sur place demande aussi des petits pas.
        double pivot = Math.abs(tour) * Mth.DEG_TO_RAD * 0.35 * e.getBbHeight();
        distanceO = distance;
        distance += recule ? -pas : Math.max(pas, pivot);
        vitesseO = vitesse;
        vitesse += ((float) Math.max(pas, pivot) - vitesse) * 0.35F;
        if (vitesse < 0.0005F) vitesse = 0F;

        lacetO = lacet;
        lacet += (Mth.clamp(Mth.wrapDegrees(e.yHeadRot - e.yBodyRot), -65F, 65F) - lacet) * 0.35F;
        tangageO = tangage;
        tangage += (Mth.clamp(e.getXRot(), -35F, 35F) - tangage) * 0.3F;
    }

    /** Avance les pattes de la distance faite depuis la dernière image ; {@code cycle} = blocs par cycle, {@code maxi} = cycles par tick au plus. */
    public float phase(float partiel, float cycle, float maxi) {
        double d = Mth.lerp(partiel, distanceO, distance);
        double fait = d - vue;
        vue = d;
        if (Math.abs(fait) > 4) fait = 0;
        // Au-delà de la cadence maximale, l'animal fait de plus grands bonds plutôt que de mouliner.
        float ralenti = vitesse > maxi * cycle ? maxi * cycle / vitesse : 1F;
        phase = Mth.positiveModulo(phase + (float) fait / cycle * ralenti, 1F);
        return phase;
    }

    public float vitesse(float partiel) {
        return Mth.lerp(partiel, vitesseO, vitesse);
    }

    /** Virage du corps (degrés par tick, positif vers la droite). */
    public float tour(float partiel) {
        return Mth.lerp(partiel, tourO, tour);
    }

    /** Le même, en retard : pour la queue. */
    public float traine(float partiel) {
        return Mth.lerp(partiel, traineO, traine);
    }

    public float lacet(float partiel) {
        return Mth.lerp(partiel, lacetO, lacet);
    }

    public float tangage(float partiel) {
        return Mth.lerp(partiel, tangageO, tangage);
    }
}

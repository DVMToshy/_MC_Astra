package fr.pandoramc.mob;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/**
 * Mulot (souris) : comme le rat, en deux fois plus petit. Animal d'ambiance inoffensif, 4 pelages,
 * mêmes comportements (il trottine, renifle, détale) et réglages à part dans le système Mob.
 */
public class Mulot extends Rat {
    public static final String ID = "mulot";
    public static final String[] COLORS = {"sauvage", "gris", "noir", "albinos"};

    public Mulot(EntityType<? extends Mulot> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 2.0)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String[] colors() {
        return COLORS;
    }

    @Override
    public float stride() {
        return 0.5F;
    }

    /** À 100 %, le mulot fait la taille qu'avait le rat. */
    @Override
    public float grandeur() {
        return 2.1F;
    }

    @Override
    public float getVoicePitch() {
        return 1.8F + (random.nextFloat() - 0.5F) * 0.2F;
    }
}

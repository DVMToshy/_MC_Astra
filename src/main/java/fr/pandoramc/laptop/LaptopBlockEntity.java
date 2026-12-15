package fr.pandoramc.laptop;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Bloc-entité du PC portable : sert seulement au dessin de l'écran et à son animation (côté client). */
public class LaptopBlockEntity extends BlockEntity {
    /** Angle de l'écran autour de la charnière : rabattu à plat, ou ouvert (un peu penché vers l'arrière). */
    public static final float CLOSED = -90f, OPEN = 22.5f;
    /** Durée de l'ouverture / fermeture, en ticks (20 ticks = 1 seconde). */
    private static final float ANIMATION_TICKS = 14f;

    private int lastEtat = -1;
    private double animStart;
    private float animFrom, animTo;
    private boolean animating;

    public LaptopBlockEntity(BlockPos pos, BlockState state) {
        super(Laptop.BLOCK_ENTITY.get(), pos, state);
    }

    /** Angle actuel de l'écran ; lance l'animation quand le PC vient d'être ouvert ou fermé. */
    public float lidAngle(float partialTick) {
        int etat = getBlockState().getValue(LaptopBlock.ETAT);
        float target = etat == LaptopBlock.FERME ? CLOSED : OPEN;
        double now = level == null ? 0 : level.getGameTime() + partialTick;
        if (lastEtat < 0) {
            lastEtat = etat;   // posé ou chargé avec le monde : déjà à sa place
            return target;
        }
        if ((lastEtat == LaptopBlock.FERME) != (etat == LaptopBlock.FERME)) {
            animFrom = current(now, lastEtat == LaptopBlock.FERME ? CLOSED : OPEN);
            animTo = target;
            animStart = now;
            animating = true;
        }
        lastEtat = etat;
        return current(now, target);
    }

    private float current(double now, float target) {
        if (!animating) return target;
        float t = (float) ((now - animStart) / ANIMATION_TICKS);
        if (t >= 1f) {
            animating = false;
            return animTo;
        }
        if (t <= 0f) return animFrom;
        float smooth = t * t * (3f - 2f * t);
        return animFrom + (animTo - animFrom) * smooth;
    }
}

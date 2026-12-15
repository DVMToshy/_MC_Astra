package fr.pandoramc.computer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Bloc-entité des ordinateurs : sert seulement au dessin (écran, néons) et à l'animation de l'écran rabattable. */
public class ComputerBlockEntity extends BlockEntity {
    /** Angle de l'écran rabattable autour de la charnière : à plat, ou ouvert (un peu penché vers l'arrière). */
    public static final float CLOSED = -90f, OPEN = 22.5f;
    private static final float ANIMATION_TICKS = 14f;

    private int lastEtat = -1;
    private double animStart;
    private float animFrom, animTo;
    private boolean animating;

    public ComputerBlockEntity(BlockPos pos, BlockState state) {
        super(Computers.BLOCK_ENTITY.get(), pos, state);
    }

    /** Angle actuel de l'écran ; lance l'animation quand l'ordinateur vient d'être ouvert ou fermé. */
    public float lidAngle(float partialTick) {
        int etat = getBlockState().getValue(ComputerBlock.ETAT);
        float target = etat == ComputerBlock.FERME ? CLOSED : OPEN;
        double now = level == null ? 0 : level.getGameTime() + partialTick;
        if (lastEtat < 0) {
            lastEtat = etat;
            return target;
        }
        if ((lastEtat == ComputerBlock.FERME) != (etat == ComputerBlock.FERME)) {
            animFrom = current(now, lastEtat == ComputerBlock.FERME ? CLOSED : OPEN);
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

package fr.pandoramc.mob;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

/**
 * Déplacement au sol avec un garde-fou contre les tours en rond.
 * Sur les blocs du mod à plusieurs boîtes (bureau, PC portable…), le calcul de chemin vise parfois
 * le centre d'un bloc que l'animal ne peut pas atteindre (un bout du modèle est dans le passage) :
 * il tournait alors autour en boucle. Ici, s'il ne se rapproche plus de son prochain point
 * pendant un moment, il abandonne ce trajet et ses comportements en choisissent un autre.
 */
public class Navigation extends GroundPathNavigation {
    /** Ticks sans se rapprocher du prochain point avant d'abandonner (1,5 s), sauf pour un animal très lent. */
    private static final int PATIENCE = 30;
    /** Il doit gagner au moins ça (en blocs) pour que ça compte comme un progrès. */
    private static final double PROGRESS = 0.15;

    private final int patience;
    private int watchedNode = -1;
    private double best;
    private int stalled;

    public Navigation(Mob mob, Level level) {
        this(mob, level, PATIENCE);
    }

    public Navigation(Mob mob, Level level, int patience) {
        super(mob, level);
        this.patience = patience;
    }

    @Override
    public void tick() {
        super.tick();
        Path path = getPath();
        if (path == null || path.isDone()) {
            watchedNode = -1;
            return;
        }
        BlockPos next = path.getNextNodePos();
        double dx = mob.getX() - (next.getX() + 0.5);
        double dz = mob.getZ() - (next.getZ() + 0.5);
        double d = Math.sqrt(dx * dx + dz * dz);
        if (path.getNextNodeIndex() != watchedNode) {
            watchedNode = path.getNextNodeIndex();
            best = d;
            stalled = 0;
        } else if (d < best - PROGRESS) {
            best = d;
            stalled = 0;
        } else if (++stalled > patience) {
            stop();
            watchedNode = -1;
        }
    }
}

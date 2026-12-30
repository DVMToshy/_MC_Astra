package fr.pandoramc.content;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Côté client : où en est le battant de la porte blindée. Rien à enregistrer. */
public class PorteBlindeeEntity extends BlockEntity {
    /** Durée du mouvement, en ticks : une porte lourde. */
    private static final float DUREE = 16;
    private boolean vu, ouverte;
    private long debut;
    private float de;

    public PorteBlindeeEntity(BlockPos pos, BlockState state) {
        super(Digicodes.PORTE.get(), pos, state);
    }

    /** 0 fermée, 1 ouverte. */
    public float ouverture(float partialTick) {
        boolean o = getBlockState().getValue(DoorBlock.OPEN);
        if (level == null) return o ? 1 : 0;
        if (!vu) {   // première image : déjà à sa place
            vu = true;
            ouverte = o;
            de = o ? 1 : 0;
            debut = level.getGameTime() - (long) DUREE;
        } else if (o != ouverte) {   // repart de là où elle est
            de = valeur(partialTick);
            ouverte = o;
            debut = level.getGameTime();
        }
        return valeur(partialTick);
    }

    private float valeur(float partialTick) {
        float t = Mth.clamp((level.getGameTime() - debut + partialTick) / DUREE, 0, 1);
        return Mth.lerp(t * t * (3 - 2 * t), de, ouverte ? 1 : 0);
    }
}

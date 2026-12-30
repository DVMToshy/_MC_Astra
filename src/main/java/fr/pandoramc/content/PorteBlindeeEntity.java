package fr.pandoramc.content;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Porte blindée : son digicode intégré et, côté client, où en est le battant et si l'écran affiche un refus. */
public class PorteBlindeeEntity extends DigicodeBlockEntity {
    /** Durée du mouvement, en ticks : une porte lourde. */
    private static final float DUREE = 16;
    private boolean vu, ouverte;
    private long debut;
    private float de;
    /** Durée du voyant rouge, en ticks, et sa fin (client). */
    private static final int ROUGE = 25;
    private long refusFin = Long.MIN_VALUE;

    public PorteBlindeeEntity(BlockPos pos, BlockState state) {
        super(Digicodes.PORTE.get(), pos, state);
    }

    /** Elle se commande elle-même. */
    @Override
    BlockPos porte() {
        return worldPosition;
    }

    @Override
    int etat() {
        return getBlockState().getValue(DoorBlock.OPEN) ? DigicodeBlock.OUVERT : DigicodeBlock.ATTENTE;
    }

    /** Ouverte ou fermée, l'écran suit la porte. Seul le refus est à annoncer. */
    @Override
    void setEtat(ServerLevel level, int etat) {
        if (etat == DigicodeBlock.REFUS) level.blockEvent(worldPosition, getBlockState().getBlock(), DigicodeBlock.REFUS, 0);
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id != DigicodeBlock.REFUS) return super.triggerEvent(id, param);
        if (level != null) refusFin = level.getGameTime() + ROUGE;
        return true;
    }

    /** Client : ce que montrent l'écran et les voyants. */
    public int affiche() {
        int etat = etat();
        return etat == DigicodeBlock.ATTENTE && level != null && level.getGameTime() < refusFin ? DigicodeBlock.REFUS : etat;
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

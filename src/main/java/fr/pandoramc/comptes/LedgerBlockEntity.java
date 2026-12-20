package fr.pandoramc.comptes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ce qui est écrit dans un livre de comptes : le nombre de lignes de la double page ouverte (0 à 24 ; les 12 premières
 * sur la page de gauche), quand la dernière ligne a commencé à s'écrire et quand la page a commencé à tourner (temps du monde).
 */
public class LedgerBlockEntity extends BlockEntity {
    private int lines = -1;
    private long writeStart = -1000, flipStart = -1000;

    public LedgerBlockEntity(BlockPos pos, BlockState state) {
        super(Ledgers.LEDGER.get(), pos, state);
    }

    /** Lignes écrites sur la double page (un livre tout neuf posé en a déjà quelques-unes, pour faire vrai). */
    public int lines() {
        return lines < 0 ? 14 : lines;
    }

    public long writeStart() {
        return writeStart;
    }

    public long flipStart() {
        return flipStart;
    }

    public boolean full() {
        return lines() >= 2 * Ledgers.LINES;
    }

    void setInitialLines(int n) {
        lines = n;
        changed();
    }

    /** Tourne la page : la double page suivante est vierge. */
    public void flip(long now) {
        lines = 0;
        flipStart = now;
        changed();
    }

    /** Commence une nouvelle ligne (elle apparaît peu à peu, au rythme du crayon). */
    public void write(long now) {
        if (full()) flip(now);
        lines = lines() + 1;
        writeStart = now;
        changed();
    }

    private void changed() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Lignes", lines);
        tag.putLong("Ecriture", writeStart);
        tag.putLong("Page", flipStart);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        lines = tag.contains("Lignes") ? tag.getInt("Lignes") : -1;
        writeStart = tag.contains("Ecriture") ? tag.getLong("Ecriture") : -1000;
        flipStart = tag.contains("Page") ? tag.getLong("Page") : -1000;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

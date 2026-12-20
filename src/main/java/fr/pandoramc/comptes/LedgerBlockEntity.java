package fr.pandoramc.comptes;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ce qui est écrit dans un livre de comptes : les lignes de la double page ouverte (0 à 24 ; les 12 premières sur la page
 * de gauche), la double page d'avant (pour la dessiner pendant que la page tourne), quand la dernière ligne a commencé à
 * s'écrire et quand la page a commencé à tourner (temps du monde).
 */
public class LedgerBlockEntity extends BlockEntity {
    private final List<Ledgers.Entry> entries = new ArrayList<>();
    private final List<Ledgers.Entry> previous = new ArrayList<>();
    /** Toutes les doubles pages déjà remplies, de la plus ancienne à la plus récente (au plus {@link #MAX_ARCHIVE}). */
    private final List<List<Ledgers.Entry>> archive = new ArrayList<>();
    public static final int MAX_ARCHIVE = 50;
    private long writeStart = -1000, flipStart = -1000;

    public LedgerBlockEntity(BlockPos pos, BlockState state) {
        super(Ledgers.LEDGER.get(), pos, state);
    }

    public List<Ledgers.Entry> entries() {
        return entries;
    }

    public List<Ledgers.Entry> previous() {
        return previous;
    }

    public int lines() {
        return entries.size();
    }

    public long writeStart() {
        return writeStart;
    }

    public long flipStart() {
        return flipStart;
    }

    public boolean full() {
        return entries.size() >= 2 * Ledgers.LINES;
    }

    /** Tourne la page : la double page suivante est vierge. */
    public void flip(long now) {
        previous.clear();
        previous.addAll(entries);
        archive.add(new ArrayList<>(entries));
        while (archive.size() > MAX_ARCHIVE) archive.remove(0);
        entries.clear();
        flipStart = now;
        changed();
    }

    /** Écrit une nouvelle ligne (elle apparaît peu à peu, au rythme du crayon). */
    public void write(long now, Ledgers.Entry entry) {
        if (full()) flip(now);
        entries.add(entry);
        writeStart = now;
        changed();
    }

    private void changed() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private static ListTag save(List<Ledgers.Entry> list) {
        ListTag out = new ListTag();
        for (Ledgers.Entry e : list) out.add(e.save());
        return out;
    }

    private static void load(ListTag tags, List<Ledgers.Entry> into) {
        into.clear();
        for (int i = 0; i < tags.size() && i < 2 * Ledgers.LINES; i++) into.add(Ledgers.Entry.load(tags.getCompound(i)));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Lignes", save(entries));
        tag.put("Avant", save(previous));
        tag.put("Archives", saveArchive(archive));
        tag.putLong("Ecriture", writeStart);
        tag.putLong("Page", flipStart);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        load(tag.getList("Lignes", Tag.TAG_COMPOUND), entries);
        load(tag.getList("Avant", Tag.TAG_COMPOUND), previous);
        archive.clear();
        if (tag.contains("Archives")) archive.addAll(loadArchive(tag.getList("Archives", Tag.TAG_LIST)));
        else if (!previous.isEmpty()) archive.add(new ArrayList<>(previous));   // livre d'avant les archives
        writeStart = tag.contains("Ecriture") ? tag.getLong("Ecriture") : -1000;
        flipStart = tag.contains("Page") ? tag.getLong("Page") : -1000;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        // Les archives ne partent pas à chaque ligne écrite : elles sont envoyées quand on ouvre le livre.
        CompoundTag tag = saveCustomOnly(registries);
        tag.remove("Archives");
        return tag;
    }

    public List<List<Ledgers.Entry>> archive() {
        return archive;
    }

    public static ListTag saveArchive(List<List<Ledgers.Entry>> spreads) {
        ListTag out = new ListTag();
        for (List<Ledgers.Entry> spread : spreads) out.add(save(spread));
        return out;
    }

    public static List<List<Ledgers.Entry>> loadArchive(ListTag tags) {
        List<List<Ledgers.Entry>> out = new ArrayList<>();
        for (int i = 0; i < tags.size(); i++) {
            List<Ledgers.Entry> spread = new ArrayList<>();
            load(tags.getList(i), spread);
            out.add(spread);
        }
        return out;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}

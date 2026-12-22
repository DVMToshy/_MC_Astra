package fr.pandoramc.flore;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Repousse après la cueillette : il ne reste que les racines (âge 0), puis la plante grandit jusqu'à l'âge {@link FloreBlock#MUR}.
 * L'heure de la cueillette est gardée : une plante loin des joueurs rattrape son retard quand on revient,
 * et un nouveau temps de pousse vaut aussi pour celles qui poussent déjà.
 */
public final class Repousse extends SavedData {
    /** Temps entre deux vérifications (10 s), plus court si la pousse est très rapide. */
    private static final int CHECK = 200;
    private static final long NONE = Long.MIN_VALUE;

    /** Position → heure de jeu du début de la pousse. */
    private final Long2LongOpenHashMap starts = new Long2LongOpenHashMap();

    private Repousse() {
        starts.defaultReturnValue(NONE);
    }

    private static Repousse data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Repousse::new, Repousse::load, null), "pandoramc_repousse");
    }

    private static Repousse load(CompoundTag tag, HolderLookup.Provider registries) {
        Repousse data = new Repousse();
        long[] list = tag.getLongArray("Racines");
        for (int i = 0; i + 1 < list.length; i += 2) data.starts.put(list[i], list[i + 1]);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        long[] list = new long[starts.size() * 2];
        int i = 0;
        for (Long2LongMap.Entry e : starts.long2LongEntrySet()) {
            list[i++] = e.getLongKey();
            list[i++] = e.getLongValue();
        }
        tag.putLongArray("Racines", list);
        return tag;
    }

    /** Il ne reste que les racines : la pousse commence. */
    static void start(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state.setValue(FloreBlock.CUEILLIE, false).setValue(FloreBlock.AGE, 0), Block.UPDATE_ALL);
        Repousse d = data(level);
        d.starts.put(pos.asLong(), level.getGameTime());
        d.setDirty();
        level.scheduleTick(pos, state.getBlock(), delay(duration(state)));
    }

    static void forget(ServerLevel level, BlockPos pos) {
        Repousse d = data(level);
        if (d.starts.remove(pos.asLong()) != NONE) d.setDirty();
    }

    private static long duration(BlockState state) {
        FloreReglages.Settings s = FloreReglages.get();
        return (((FloreBlock) state.getBlock()).mushroom() ? s.champignonsMin() : s.plantesMin()) * 1200L;
    }

    private static int delay(long duration) {
        return (int) Math.clamp(duration / FloreBlock.MUR, 20, CHECK);
    }

    /** Heure de début ; inconnue (bloc copié ou déplacé), on la déduit de l'âge actuel. */
    private static long since(ServerLevel level, BlockPos pos, BlockState state) {
        Repousse d = data(level);
        long start = d.starts.get(pos.asLong());
        if (start == NONE) {
            start = level.getGameTime() - state.getValue(FloreBlock.AGE) * duration(state) / FloreBlock.MUR;
            d.starts.put(pos.asLong(), start);
            d.setDirty();
        }
        return start;
    }

    static void tick(ServerLevel level, BlockPos pos, BlockState state) {
        long duration = duration(state);
        int age = state.getValue(FloreBlock.AGE);
        if (FloreReglages.get().repousse()) {
            long done = level.getGameTime() - since(level, pos, state);
            int now = (int) Math.clamp(done * FloreBlock.MUR / duration, age, FloreBlock.MUR);
            if (now > age) level.setBlock(pos, state.setValue(FloreBlock.AGE, now), Block.UPDATE_CLIENTS);
            if (now >= FloreBlock.MUR) {
                forget(level, pos);
                return;
            }
        }
        level.scheduleTick(pos, state.getBlock(), delay(duration));
    }

    /** « Ça repousse… » pour un clic droit sur une plante pas encore mûre. */
    static String describe(ServerLevel level, BlockPos pos, BlockState state) {
        if (!FloreReglages.get().repousse()) return "Il ne reste que les racines.";
        long duration = duration(state), done = Math.clamp(level.getGameTime() - since(level, pos, state), 0, duration);
        long minutes = (duration - done + 1199) / 1200;
        return "Ça repousse : " + done * 100 / duration + " %, prêt dans " + (minutes <= 1 ? "moins d'une minute" : FloreReglages.duree((int) minutes));
    }
}

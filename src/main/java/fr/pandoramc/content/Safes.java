package fr.pandoramc.content;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Liste de tous les coffres-forts à code et digicodes posés sur le serveur (enregistrée avec le monde),
 * pour le menu staff F6. Le code lui-même reste dans le bloc : ici, seulement « défini ou non ».
 * Un coffre posé avant cette liste y entre dès que sa zone est chargée.
 */
public class Safes extends SavedData {
    private static final String NAME = "pandoramc_coffres";

    /** Propriétaire (null : personne), code défini ou non, digicode ou coffre. */
    record Safe(@Nullable UUID owner, boolean code, boolean digicode) {}

    private final Map<GlobalPos, Safe> safes = new LinkedHashMap<>();

    static Safes get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(Safes::new, Safes::load, null), NAME);
    }

    static void update(ServerLevel level, BlockPos pos, @Nullable UUID owner, boolean code, boolean digicode) {
        Safes data = get(level.getServer());
        GlobalPos key = GlobalPos.of(level.dimension(), pos.immutable());
        Safe safe = new Safe(owner, code, digicode);
        if (!safe.equals(data.safes.get(key))) {
            data.safes.put(key, safe);
            data.setDirty();
        }
    }

    static void remove(ServerLevel level, BlockPos pos) {
        Safes data = get(level.getServer());
        if (data.safes.remove(GlobalPos.of(level.dimension(), pos.immutable())) != null) data.setDirty();
    }

    Map<GlobalPos, Safe> all() {
        return safes;
    }

    private static Safes load(CompoundTag tag, HolderLookup.Provider registries) {
        Safes data = new Safes();
        ListTag list = tag.getList("Coffres", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            ResourceLocation dimension = ResourceLocation.tryParse(t.getString("Dimension"));
            if (dimension == null) continue;
            GlobalPos key = GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension), BlockPos.of(t.getLong("Pos")));
            data.safes.put(key, new Safe(t.hasUUID("Proprietaire") ? t.getUUID("Proprietaire") : null, t.getBoolean("Code"), t.getBoolean("Digicode")));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        safes.forEach((key, safe) -> {
            CompoundTag t = new CompoundTag();
            t.putString("Dimension", key.dimension().location().toString());
            t.putLong("Pos", key.pos().asLong());
            if (safe.owner() != null) t.putUUID("Proprietaire", safe.owner());
            t.putBoolean("Code", safe.code());
            if (safe.digicode()) t.putBoolean("Digicode", true);
            list.add(t);
        });
        tag.put("Coffres", list);
        return tag;
    }
}

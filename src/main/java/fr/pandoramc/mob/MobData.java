package fr.pandoramc.mob;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Réglages des monstres faits en jeu, gardés dans la sauvegarde du monde (en JSON). */
public class MobData extends SavedData {
    private static final String NAME = "pandoramc_mobs";
    private String json = "";
    private String zones = "";
    private String marques = "";

    static MobData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(MobData::new, MobData::load, null), NAME);
    }

    String state() {
        return json;
    }

    void store(String state) {
        json = state;
        setDirty();
    }

    String zones() {
        return zones;
    }

    void storeZones(String state) {
        zones = state;
        setDirty();
    }

    String marques() {
        return marques;
    }

    void storeMarques(String state) {
        marques = state;
        setDirty();
    }

    private static MobData load(CompoundTag tag, HolderLookup.Provider registries) {
        MobData data = new MobData();
        data.json = tag.getString("Reglages");
        data.zones = tag.getString("Zones");
        data.marques = tag.getString("Marques");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("Reglages", json);
        tag.putString("Zones", zones);
        tag.putString("Marques", marques);
        return tag;
    }
}

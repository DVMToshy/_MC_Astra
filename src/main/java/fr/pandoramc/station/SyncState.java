package fr.pandoramc.station;

import java.util.UUID;

import net.minecraft.nbt.CompoundTag;

/** Identité d'une station ou d'un PNJ pour la synchronisation avec la plateforme. */
public class SyncState {
    /** Nom du fichier sur GitHub (sans .json). Vide = pas encore attribué. */
    public String id = "";
    /** Version (sha GitHub) du fichier déjà appliquée ou envoyée. */
    public String sha = "";

    public String ensureId(String prefix) {
        if (id.isEmpty()) regenerate(prefix);
        return id;
    }

    public void regenerate(String prefix) {
        id = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        sha = "";
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", id);
        tag.putString("Sha", sha);
        return tag;
    }

    public void load(CompoundTag tag) {
        id = tag.getString("Id");
        sha = tag.getString("Sha");
    }
}

package fr.pandoramc.immobilier;

import java.util.List;

import fr.pandoramc.immobilier.Immobilier.Categorie;
import fr.pandoramc.immobilier.Immobilier.Etat;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Le catalogue immobilier du monde, gardé avec la sauvegarde. */
final class ImmobilierData extends SavedData {
    Etat etat = new Etat();
    private int prochain = 1;

    static ImmobilierData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(ImmobilierData::vierge, ImmobilierData::load, null), "pandoramc_immobilier");
    }

    /** Numéro unique d'un bien, d'une catégorie ou d'une photo. */
    int numero() {
        setDirty();
        return prochain++;
    }

    /** Premier lancement : quatre rayons tout prêts. */
    private static ImmobilierData vierge() {
        ImmobilierData d = new ImmobilierData();
        int tout = 0b11111111, box = 0b00011001;
        d.etat.categories.addAll(List.of(
                new Categorie(d.numero(), "Appartements", 0xB24A2C, true, false, 7, 5, tout & ~(1 << 6)),
                new Categorie(d.numero(), "Stockages", 0xD9A441, true, true, 7, 4, box),
                new Categorie(d.numero(), "Maisons", 0x4F7A45, true, true, 7, 5, tout & ~(1 << 2)),
                new Categorie(d.numero(), "Abris", 0x5B6070, true, false, 7, 5, 0b01111011)));
        return d;
    }

    private static ImmobilierData load(CompoundTag tag, HolderLookup.Provider registries) {
        ImmobilierData d = new ImmobilierData();
        d.etat = Etat.load(tag.getCompound("Etat"), registries);
        d.prochain = Math.max(1, tag.getInt("Prochain"));
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("Etat", etat.save(registries));
        tag.putInt("Prochain", prochain);
        return tag;
    }
}

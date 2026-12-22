package fr.pandoramc.station;

import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Skins dessinés dans le jeu (images PNG 64×64, ou jusqu'à 256×256 en HD), gardés par le serveur avec le monde.
 * Chaque skin a un identifiant « custom:&lt;16 hex&gt; » tiré de son contenu ; les joueurs le
 * demandent au serveur la première fois qu'ils voient un PNJ qui le porte.
 */
public class SkinLibrary extends SavedData {
    private static final String NAME = "pandoramc_skins";
    /** Un PNG de skin pèse quelques Ko (une vingtaine en HD) ; la limite reste sous la taille maximale d'un paquet client. */
    public static final int MAX_BYTES = 30000;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private final Map<String, byte[]> skins = new HashMap<>();

    public static SkinLibrary get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(SkinLibrary::new, SkinLibrary::load, null), NAME);
    }

    /** Identifiant d'un skin d'après ses octets (le même côté client et serveur). */
    public static String idOf(byte[] png) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(png);
            return "custom:" + HexFormat.of().formatHex(hash, 0, 8);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean looksLikePng(byte[] data) {
        if (data.length < PNG.length || data.length > MAX_BYTES) return false;
        for (int i = 0; i < PNG.length; i++) if (data[i] != PNG[i]) return false;
        return true;
    }

    /** Ajoute un skin et renvoie son identifiant. */
    public String add(byte[] png) {
        String id = idOf(png);
        if (!skins.containsKey(id)) {
            skins.put(id, png.clone());
            setDirty();
        }
        return id;
    }

    public byte[] get(String id) {
        return skins.get(id);
    }

    private static SkinLibrary load(CompoundTag tag, HolderLookup.Provider registries) {
        SkinLibrary library = new SkinLibrary();
        for (String key : tag.getAllKeys()) library.skins.put("custom:" + key, tag.getByteArray(key));
        return library;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        skins.forEach((id, png) -> tag.putByteArray(id.substring(7), png));
        return tag;
    }
}

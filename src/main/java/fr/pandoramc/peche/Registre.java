package fr.pandoramc.peche;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;

/** Ce qui a été pêché : records de chacun, records du serveur, et coins trop pêchés. */
public final class Registre extends SavedData {
    /** Plus gros poids, longueur, nombre de prises ; le nom pour un record du serveur. */
    public record Note(int grammes, int mm, int nombre, String nom) {}

    /** Espèce par espèce, pour chaque joueur ; la clé {@link #SERVEUR} garde les records de tous. */
    private static final UUID SERVEUR = new UUID(0, 0);
    private final Map<UUID, Map<Espece, Note>> notes = new HashMap<>();
    /** Prises récentes par carré de 32 blocs, pas enregistrées. */
    private static final Map<Long, float[]> COINS = new HashMap<>();

    static Registre get(MinecraftServer s) {
        return s.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Registre::new, Registre::load, null), "pandoramc_peche");
    }

    public static Map<Espece, Note> de(ServerPlayer p) {
        return Map.copyOf(get(p.server).notes.getOrDefault(p.getUUID(), Map.of()));
    }

    public static Map<Espece, Note> serveur(MinecraftServer s) {
        return Map.copyOf(get(s).notes.getOrDefault(SERVEUR, Map.of()));
    }

    static void pris(ServerPlayer p, Espece e, int grammes, int mm, BlockPos la) {
        Registre r = get(p.server);
        Note avant = r.noter(p.getUUID(), e, grammes, mm, ""), tous = r.noter(SERVEUR, e, grammes, mm, p.getGameProfile().getName());
        r.setDirty();
        float[] c = COINS.computeIfAbsent(coin(p.serverLevel(), la), k -> new float[2]);
        c[0] = reste(c, p.level().getGameTime()) + 1;
        c[1] = p.level().getGameTime();
        int record = avant == null ? 1 : tous == null || tous.grammes < grammes ? 3 : avant.grammes < grammes ? 2 : 0;
        PacketDistributor.sendToPlayer(p, new Peche.Pris(e.ordinal(), grammes, mm, record));
    }

    /** Ajoute la prise et renvoie ce qu'il y avait avant. */
    private Note noter(UUID qui, Espece e, int g, int mm, String nom) {
        Map<Espece, Note> m = notes.computeIfAbsent(qui, k -> new HashMap<>());
        Note a = m.get(e);
        m.put(e, a == null ? new Note(g, mm, 1, nom) : g > a.grammes ? new Note(g, mm, a.nombre + 1, nom) : new Note(a.grammes, a.mm, a.nombre + 1, a.nom));
        return a;
    }

    private static long coin(ServerLevel l, BlockPos p) {
        return ChunkPos.asLong(p.getX() >> 5, p.getZ() >> 5) * 31 + l.dimension().location().hashCode();
    }

    private static float reste(float[] c, long t) {
        return Math.max(0, c[0] - (t - c[1]) / (1200F * Math.max(1, Peche.v(Peche.GENERAL, "repos"))));
    }

    /** Un coin où l'on vient de prendre beaucoup de poissons en donne de moins en moins. */
    static float fatigue(ServerLevel l, BlockPos p) {
        float[] c = COINS.get(coin(l, p));
        if (c == null || Peche.v(Peche.GENERAL, "vider") == 0) return 1;
        return 1 + Math.max(0, reste(c, l.getGameTime()) - 3) * 0.3F;
    }

    static void oublier() {
        COINS.clear();
    }

    private static Registre load(CompoundTag tag, HolderLookup.Provider r) {
        Registre d = new Registre();
        for (String q : tag.getAllKeys()) {
            CompoundTag t = tag.getCompound(q);
            Map<Espece, Note> m = new HashMap<>();
            for (Espece e : Espece.values()) if (t.contains(e.id())) {
                CompoundTag n = t.getCompound(e.id());
                m.put(e, new Note(n.getInt("g"), n.getInt("mm"), n.getInt("n"), n.getString("nom")));
            }
            try {
                d.notes.put(UUID.fromString(q), m);
            } catch (IllegalArgumentException ignore) {
                // entrée illisible : on l'oublie
            }
        }
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider r) {
        notes.forEach((q, m) -> {
            CompoundTag t = new CompoundTag();
            m.forEach((e, n) -> {
                CompoundTag c = new CompoundTag();
                c.putInt("g", n.grammes);
                c.putInt("mm", n.mm);
                c.putInt("n", n.nombre);
                c.putString("nom", n.nom);
                t.put(e.id(), c);
            });
            tag.put(q.toString(), t);
        });
        return tag;
    }
}

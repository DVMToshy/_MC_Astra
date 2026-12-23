package fr.pandoramc.labo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import fr.pandoramc.generateur.Bases;
import fr.pandoramc.labo.LaboReglages.Cle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Machines du labo en marche : ce qu'elles ajoutent à la consommation du générateur le plus proche. */
public final class Courant {
    private record Marche(String generateur, Machine machine, long heure) {}

    private static final Map<GlobalPos, Marche> EN_MARCHE = new ConcurrentHashMap<>();

    private Courant() {}

    static void marque(ServerLevel level, BlockPos pos, Machine machine, long heure) {
        String gen = Bases.baseOf(level, pos);
        if (!gen.isEmpty()) EN_MARCHE.put(GlobalPos.of(level.dimension(), pos.immutable()), new Marche(gen, machine, level.getServer().overworld().getGameTime()));
    }

    private static double lh(Machine m) {
        return (m == Machine.CUVE ? Cle.CONSO_CUVE : m == Machine.ALAMBIC ? Cle.CONSO_ALAMBIC : Cle.CONSO_VENTILATEUR).val() / 10.0;
    }

    /** Litres par heure ajoutés à ce générateur. Une machine sans nouvelles depuis 3 secondes ne compte plus. */
    public static double load(MinecraftServer server, String genKey) {
        long now = server.overworld().getGameTime();
        EN_MARCHE.values().removeIf(m -> Math.abs(now - m.heure()) > 60);
        double total = 0;
        for (Marche m : EN_MARCHE.values()) if (m.generateur().equals(genKey)) total += lh(m.machine());
        return total;
    }

    /** Détail pour l'appli Générateur. */
    public static void consumers(MinecraftServer server, String genKey, BlockPos genPos, JsonArray out) {
        EN_MARCHE.forEach((pos, m) -> {
            if (!m.generateur().equals(genKey)) return;
            JsonObject o = new JsonObject();
            o.addProperty("type", "labo");
            o.addProperty("nom", m.machine().nom);
            BlockPos p = pos.pos();
            o.addProperty("pos", p.getX() + " " + p.getY() + " " + p.getZ());
            o.addProperty("distance", (int) Math.round(Math.sqrt(p.distSqr(genPos))));
            o.addProperty("lh", lh(m.machine()));
            out.add(o);
        });
    }

    static void vider() {
        EN_MARCHE.clear();
    }
}

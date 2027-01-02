package fr.pandoramc.peche;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;

/** Regarde l'eau autour d'un point : sa profondeur, sa taille et son genre. */
final class Eau {
    /** Blocs d'eau sous la surface (12 au plus), et étendue : cases d'eau sur 81, une tous les deux blocs. */
    record Lieu(Espece.Eau eau, int fond, int taille) {}

    private Eau() {}

    static Lieu regarder(ServerLevel monde, BlockPos p) {
        int fond = 0;
        BlockPos.MutableBlockPos q = p.mutable();
        while (fond < 12 && monde.getFluidState(q).is(FluidTags.WATER)) {
            fond++;
            q.move(0, -1, 0);
        }
        int taille = 0;
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
            q.set(p.getX() + x * 2, p.getY(), p.getZ() + z * 2);
            if (monde.isLoaded(q) && monde.getFluidState(q).is(FluidTags.WATER)) taille++;
        }
        Holder<Biome> b = monde.getBiome(p);
        String nom = b.unwrapKey().map(k -> k.location().getPath()).orElse("");
        boolean dessous = p.getY() < monde.getSeaLevel() - 6 && monde.getBrightness(LightLayer.SKY, p.above()) == 0;
        Espece.Eau e = dessous ? Espece.Eau.GROTTE : nom.contains("swamp") || nom.contains("marsh") || nom.contains("bog") ? Espece.Eau.MARAIS
                : b.is(BiomeTags.IS_RIVER) ? Espece.Eau.RIVIERE : taille < 20 ? Espece.Eau.MARE : Espece.Eau.LAC;
        return new Lieu(e, fond, taille);
    }
}

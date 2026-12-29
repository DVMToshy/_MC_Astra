package fr.pandoramc.generateur;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;

/**
 * Les trois tailles de groupe électrogène. Une plus grosse machine alimente plus loin et s'use moins vite, mais boit plus.
 * Portée, réservoir et consommation sont les valeurs de départ d'un générateur posé : l'admin peut ensuite les changer.
 * Les points (fumée, bornes, batterie, pupitre) sont en pixels du monde, bloc tourné vers le nord.
 */
public enum Modele {
    PETIT("generateur", "40 kVA", Bases.RANGE, Carburant.RESERVOIR, Carburant.CONSO, 1, 2,
            new double[][] {{6.8, 30.8, 12}}, new double[] {16.7, 15.3, 4.4}, new double[] {20.55, 9.3, 10}, 12.8, 16, 1),
    MOYEN("generateur_moyen", "150 kVA", 64, 200, 14, 1.5, 3,
            new double[][] {{3.8, 38.4, 13.7}}, new double[] {16, 16.8, -4.6}, new double[] {8, 11.8, -3.2}, 17.1, 18.6, 1),
    GROS("generateur_gros", "600 kVA", 96, 500, 30, 2, 4,
            new double[][] {{35, 53.6, 4.6}, {35, 53.6, 11.4}}, new double[] {25, 34, .2}, new double[] {44, 14.8, -2.2}, 31.74, 24, 1.4);

    /** Identifiant du bloc éteint ; ses pièces d'amélioration s'appellent {@code <id>_plus_<pièce>}. */
    public final String id, puissance;
    final int portee, reservoir, conso;
    /** Combien de fois il s'use moins vite que le petit. */
    final double endurance;
    /** Hauteur en blocs, pour poser un joueur dessus. */
    final int haut;
    final double[][] fumees;
    final double[] bornes, batterie;
    /** Coin bas du pupitre (x, y) et son agrandissement par rapport à celui du petit : pour le mini-jeu de réparation. */
    public final double pupitreX, pupitreY, pupitreTaille;

    Modele(String id, String puissance, int portee, int reservoir, int conso, double endurance, int haut,
           double[][] fumees, double[] bornes, double[] batterie, double pupitreX, double pupitreY, double pupitreTaille) {
        this.id = id;
        this.puissance = puissance;
        this.portee = portee;
        this.reservoir = reservoir;
        this.conso = conso;
        this.endurance = endurance;
        this.haut = haut;
        this.fumees = fumees;
        this.bornes = bornes;
        this.batterie = batterie;
        this.pupitreX = pupitreX;
        this.pupitreY = pupitreY;
        this.pupitreTaille = pupitreTaille;
    }

    static Modele parId(String eteint) {
        for (Modele m : values()) if (m.id.equals(eteint)) return m;
        return PETIT;
    }

    static Modele en(BlockGetter level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof GeneratorBlock g ? g.modele() : PETIT;
    }
}

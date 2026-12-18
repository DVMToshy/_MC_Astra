package fr.pandoramc.mob;

/**
 * Portes et trous du Veilleur : de combien il a avance, tick par tick, quand il passe une porte accroupi (PASSAGE)
 * ou qu'il glisse le bras par un trou d'un bloc dans un mur (BRAS ; une valeur negative = il recule). Sorti des
 * animations Blender. Fichier ecrit par build.py : ne pas modifier a la main. Distances en blocs, depuis sa position
 * de depart (2 blocs devant le milieu de la porte ou du mur).
 */
public final class VeilleurPorte {
    /** Duree des deux manoeuvres, en ticks. */
    public static final int PASSAGE_TICKS = 93, BRAS_TICKS = 133;
    /** Tick ou sa main pousse la porte. */
    public static final int OUVRE = 9;
    /** Ticks ou ses griffes ratissent derriere le mur (manoeuvre du bras) : d'abord de cote, puis au sol. */
    public static final int[] COUPS = {73, 92};
    public static final float[] PASSAGE = {
            0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F,
            0.0000F, 0.0005F, 0.0018F, 0.0066F, 0.0199F, 0.0384F, 0.0619F, 0.0905F, 0.1214F, 0.1550F,
            0.1903F, 0.2254F, 0.2626F, 0.3055F, 0.3553F, 0.4102F, 0.4715F, 0.5378F, 0.6070F, 0.6792F,
            0.7530F, 0.8272F, 0.9020F, 0.9760F, 1.0494F, 1.1242F, 1.2024F, 1.2826F, 1.3645F, 1.4481F,
            1.5326F, 1.6180F, 1.7039F, 1.7898F, 1.8754F, 1.9606F, 2.0441F, 2.1276F, 2.2129F, 2.3001F,
            2.3883F, 2.4776F, 2.5672F, 2.6558F, 2.7435F, 2.8289F, 2.9113F, 2.9906F, 3.0646F, 3.1340F,
            3.2000F, 3.2625F, 3.3227F, 3.3825F, 3.4418F, 3.4991F, 3.5542F, 3.6069F, 3.6564F, 3.7028F,
            3.7448F, 3.7816F, 3.8144F, 3.8420F, 3.8654F, 3.8870F, 3.9085F, 3.9287F, 3.9471F, 3.9640F,
            3.9777F, 3.9885F, 3.9962F, 3.9990F, 3.9997F, 4.0000F, 4.0000F, 4.0000F, 4.0000F, 4.0000F,
            4.0000F, 4.0000F, 4.0000F, 4.0000F,
    };
    public static final float[] BRAS = {
            0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F,
            0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0062F, 0.0343F, 0.0843F,
            0.1500F, 0.2157F, 0.2651F, 0.2933F, 0.3027F, 0.3062F, 0.3145F, 0.3247F, 0.3353F, 0.3455F,
            0.3538F, 0.3584F, 0.3592F, 0.3555F, 0.3485F, 0.3389F, 0.3282F, 0.3178F, 0.3088F, 0.3040F,
            0.3000F, 0.2627F, 0.1907F, 0.0876F, -0.0252F, -0.1219F, -0.1795F, -0.1939F, -0.1658F, -0.1141F,
            -0.0416F, 0.0383F, 0.1167F, 0.1836F, 0.2226F, 0.2500F, 0.2917F, 0.3606F, 0.4722F, 0.6028F,
            0.7360F, 0.8569F, 0.9431F, 0.9899F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F,
            1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F,
            1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 0.9885F,
            0.9563F, 0.9021F, 0.8390F, 0.7812F, 0.7403F, 0.7200F, 0.7200F, 0.7200F, 0.7200F, 0.7074F,
            0.6711F, 0.6070F, 0.5268F, 0.4432F, 0.3630F, 0.2989F, 0.2674F, 0.2416F, 0.2135F, 0.1641F,
            0.0916F, 0.0117F, -0.0667F, -0.1336F, -0.1785F, -0.2000F, -0.1950F, -0.1841F, -0.1669F, -0.1455F,
            -0.1213F, -0.0957F, -0.0705F, -0.0471F, -0.0265F, -0.0111F, -0.0028F, 0.0000F, 0.0000F, 0.0000F,
            0.0000F, 0.0000F, 0.0000F, 0.0000F,
    };

    private VeilleurPorte() {}
}

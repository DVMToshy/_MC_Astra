package fr.pandoramc.mob;

/**
 * Portes du Veilleur : de combien il a avance, tick par tick, quand il passe une porte accroupi (PASSAGE) ou qu'il
 * s'y glisse a moitie pour passer le bras (BRAS). Sorti des animations Blender. Fichier ecrit par build.py :
 * ne pas modifier a la main. Distances en blocs, depuis sa position de depart (2 blocs devant le milieu de la porte).
 */
public final class VeilleurPorte {
    /** Duree des deux manoeuvres, en ticks. */
    public static final int PASSAGE_TICKS = 93, BRAS_TICKS = 125;
    /** Tick ou sa main pousse la porte. */
    public static final int OUVRE = 9;
    /** Ticks ou ses griffes ratissent derriere la porte (manoeuvre du bras). */
    public static final int[] COUPS = {68, 87};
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
            0.0000F, 0.0000F, 0.0000F, 0.0019F, 0.0097F, 0.0225F, 0.0518F, 0.0956F, 0.1421F, 0.1923F,
            0.2476F, 0.3098F, 0.3781F, 0.4528F, 0.5345F, 0.6158F, 0.6933F, 0.7661F, 0.8303F, 0.8871F,
            0.9319F, 0.9652F, 0.9888F, 0.9970F, 0.9992F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F,
            1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F,
            1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F,
            1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F,
            1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0000F, 1.0031F, 1.0110F, 1.0383F, 1.1045F,
            1.1672F, 1.2007F, 1.2230F, 1.2287F, 1.2287F, 1.2287F, 1.2287F, 1.2287F, 1.2230F, 1.2007F,
            1.1672F, 1.1075F, 1.0414F, 1.0068F, 0.9924F, 0.9756F, 0.9380F, 0.8845F, 0.8198F, 0.7406F,
            0.6533F, 0.5593F, 0.4637F, 0.3778F, 0.3006F, 0.2309F, 0.1678F, 0.1125F, 0.0663F, 0.0265F,
            0.0051F, 0.0020F, 0.0004F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F,
            0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F, 0.0000F,
    };

    private VeilleurPorte() {}
}

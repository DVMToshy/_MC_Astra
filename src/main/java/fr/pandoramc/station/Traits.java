package fr.pandoramc.station;

/**
 * Traits du visage dessinés finement (4 pixels par pixel de skin classique, visage de 32 × 32).
 *
 * <p>Yeux et sourcils : dessin du côté gauche de l'image, le nez à droite ; l'autre côté est le miroir. Bouches :
 * dessin complet, car certaines ne sont pas symétriques. L'ordre suit les listes de {@link CharacterLook}.
 */
final class Traits {
    private Traits() {
    }

    // --- Yeux : 12 × 10, posés en (2, 9) -------------------------------------------------------------

    /**
     * Un œil. Lettres : {@code #} cils, {@code =} pli de la paupière, {@code o} œil ouvert, {@code -} paupière du
     * bas, {@code ,} cil fin, {@code v} cerne. L'iris (centre, largeur, hauteur) est dessiné dans la partie ouverte.
     */
    record Eye(float ix, float iy, float iw, float ih, String... art) {}

    private static final Eye CLASSIC = new Eye(6, 5, 4, 4.6F,
            "............",
            "..========..",
            "..########..",
            ".#oooooooo#.",
            "..oooooooo..",
            "..oooooooo..",
            "...oooooo...",
            "....----....");

    static final Eye[] EYES = {
            CLASSIC,
            new Eye(6, 4.6F, 4, 5, // expressifs
                    "..=======...",
                    "..########..",
                    ".#oooooooo#.",
                    ".#oooooooo..",
                    "..oooooooo..",
                    "..oooooooo..",
                    "...oooooo...",
                    "....----...."),
            new Eye(6, 4.7F, 5, 5.6F, // grands
                    "..########..",
                    ".#oooooooo#.",
                    ".#oooooooo#.",
                    ".#oooooooo..",
                    "..oooooooo..",
                    "..oooooooo..",
                    "..oooooooo..",
                    "...------..."),
            new Eye(6.2F, 4.6F, 4, 4, // en amande
                    "............",
                    ",.=======...",
                    ".#########..",
                    "..#ooooooo#.",
                    "...ooooooo..",
                    "....ooooo-..",
                    ".....---...."),
            new Eye(6, 4.4F, 4, 3, // plissés
                    "............",
                    "..========..",
                    "............",
                    "..########..",
                    ".#oooooooo#.",
                    "..--------..",
                    "...======..."),
            new Eye(6, 5.2F, 4, 3.4F, // fatigués
                    "............",
                    "..========..",
                    "..========..",
                    ".##########.",
                    "..oooooooo..",
                    "..oooooooo..",
                    "...------...",
                    "...vvvvvv..."),
            new Eye(-9, 0, 1, 1, // rieurs
                    "............",
                    "............",
                    "....####....",
                    "..########..",
                    ".###....###.",
                    ".#........#.",
                    "............",
                    "...======..."),
            new Eye(6.6F, 4.4F, 3.4F, 3.6F, // perçants
                    "............",
                    ".=======....",
                    ".########...",
                    "..o########.",
                    "..oooooooo#.",
                    "...ooooooo..",
                    "....-----..."),
            new Eye(-9, 0, 1, 1, // fermés
                    "............",
                    "............",
                    "..========..",
                    "............",
                    ".#........#.",
                    ".##########.",
                    "..,.####.,.."),
            new Eye(6, 5, 4, 4, // tombants
                    "............",
                    "....======..",
                    "...########.",
                    "..##ooooooo.",
                    ".#oooooooo..",
                    ".#oooooooo..",
                    "...------..."),
            CLASSIC, // vairons : l'autre œil prend une autre couleur
            new Eye(6, 4.5F, 4, 4.6F, // ronds
                    "....====....",
                    "...######...",
                    "..#oooooo#..",
                    ".#oooooooo#.",
                    "..oooooooo..",
                    "..oooooooo..",
                    "...oooooo...",
                    "....----...."),
            new Eye(6, 4.5F, 3.6F, 3, // bridés
                    "............",
                    "............",
                    ",..#######..",
                    ".##oooooo##.",
                    "..oooooooo#.",
                    "...------..."),
            new Eye(6.2F, 4.6F, 4, 4.2F, // maquillés
                    ",...........",
                    ".#=======...",
                    ".##########.",
                    ".##ooooooo#.",
                    "..oooooooo..",
                    "...ooooooo..",
                    "...######..."),
            new Eye(6, 5, 4, 4, // doux
                    "............",
                    "...======...",
                    "...######...",
                    "..#oooooo#..",
                    "..oooooooo..",
                    "..oooooooo..",
                    "...------..."),
            new Eye(6, 4.4F, 3.6F, 2.8F, // étroits
                    "............",
                    "..========..",
                    "............",
                    ".##########.",
                    "..oooooooo..",
                    "..--------.."),
            new Eye(6, 4.4F, 3, 3.6F, // écarquillés
                    "...######...",
                    "..#oooooo#..",
                    ".#oooooooo#.",
                    "..oooooooo..",
                    "..oooooooo..",
                    "..oooooooo..",
                    "..oooooooo..",
                    "...------..."),
            CLASSIC, // clin d'œil : l'autre œil est fermé
            new Eye(6.2F, 4.8F, 4, 4.2F, // cils longs
                    ",..,.,......",
                    ".#.#=#====..",
                    "..#########.",
                    ".##ooooooo#.",
                    "..oooooooo..",
                    "..oooooooo..",
                    "..,.----...."),
            CLASSIC, // regard de côté : l'iris est décalé
            new Eye(6, 5, 4, 4, // inquiets
                    ".......==...",
                    ".....=#####.",
                    "..#####ooo#.",
                    ".#oooooooo..",
                    "..oooooooo..",
                    "..oooooooo..",
                    "...------..."),
            new Eye(6, 5.2F, 4, 3.6F, // mi-clos
                    "............",
                    "...======...",
                    "............",
                    "..========..",
                    ".##########.",
                    "..oooooooo..",
                    "...------..."),
            CLASSIC, // fardés : ombre à paupières
            new Eye(6, 4.7F, 5, 5, // pétillants
                    "............",
                    "..########..",
                    ".#oooooooo#.",
                    "..oooooooo..",
                    "..oooooooo..",
                    "..oooooooo..",
                    "...------..."),
            new Eye(6, 5, 4, 4, // cernés
                    "............",
                    "..========..",
                    "..########..",
                    ".#oooooooo#.",
                    "..oooooooo..",
                    "..oooooooo..",
                    "..--------..",
                    "..vvvvvvvv..",
                    "...vvvvvv..."),
            new Eye(6, 4.7F, 6, 5, // yeux de chat
                    ",...........",
                    ".#.=======..",
                    ".##########.",
                    "..#oooooooo#",
                    "..oooooooo..",
                    "...ooooooo..",
                    ".....---....")};

    // --- Sourcils : 13 × 6, posés en (2, 4) ; chiffres = force ---------------------------------------

    static final String[][] BROWS = {
            {"", "....5677....", "..678888876.", ".56....56665"},
            {"", "", "...4566654..", "..54......4."},
            {"", "...788888876", "..8999999998", ".789998888877"},
            {"", "...67887....", ".6788..8876.", ".5........66"},
            {"", ".566........", "..7888776...", ".....788998.", "........7898"},
            {"", ".......6776.", "....7788877.", ".67887......", ".55........."},
            {"", "", "..788888888776", "..67888888877665"},
            {"", "", "...3444443..", "..33....3332"},
            {"", "....5677....", "..68.8888876", ".56..5.56665"},
            {"", "", ".77888888877", "..6777777766"},
            {"...788888...", "..899999987.", ".8998889998.", ".68......888"},
            {"", "...678876...", "..78....877.", ".67.......76"},
            {"", "..3..5.6.3..", "..5.64.75.4.", "...3..4..3.."},
            {"", "", ".....888887.", ".....778877."},
            {"..6.8.76.8..", ".78989989887", ".68999999998", "..7898998987", "...5.6..7.5."},
            {"", "....5665....", "..556..5554.", ".44.......4."},
            {"", ".88899999998", ".89999999998", ".78888888887"},
            {"", ".......6777.", "....788887..", "..7887......", ".77........."},
            {"...678877...", "..788..8876.", ".66.........", ""},
            {"", "", "..678888876.", ".56....56665"},
            {"", "", "..77.88.8887", "..66.77.7776"},
            {"...3.4.5....", "..4.56.655..", ".45.66.66654", ".3.5..5..45."},
            {"", "", ".88899999999", ".88899999999"},
            {"", "", "..334444433.", "..33444443.."}};

    // --- Bouches : 16 colonnes, posées en (8, 20) ----------------------------------------------------

    /**
     * Lettres : {@code l} trait entre les lèvres, {@code c} trait léger, {@code u} lèvre du haut, {@code d} lèvre du
     * bas, {@code h} reflet, {@code t} dents, {@code x} séparation des dents, {@code k} intérieur, {@code g} langue,
     * {@code s} ombre sur la peau.
     */
    static final String[][] MOUTHS = {
            {"", "", "....uuuuuuuu....", "...cllllllllc...", ".....ddhhdd.....", "......ssss......"}, // neutre
            {"", ".c............c.", "..l.uuuuuuuu.l..", "...llllllllll...", "....ddddhhdd....", "......dddd......", "......ssss......"},
            {"", ".c............c.", ".lluuuuuuuuuull.", "..ltttxtttxttl..", "...ltttxtttxl...", "....dddhhddd....", "......ssss......"},
            {"", "....uuu..uuu....", "...uuuuuuuuuu...", "..cllllllllllc..", "...dddhhhhddd...", "....dddddddd....", "......ssss......"},
            {"", "", ".....uuuuuu.....", "....llllllll....", "...l.ddddhd.l...", "..c...ssss...c.."},
            {"", "", "", "..cllllllllllc..", "....dddddddd....", ""},
            {"", "............c...", "....uuuuuuul....", "...clllllll.....", "....ddhhdd......", ".....ssss......."},
            {"......uuuu......", ".....ukkkku.....", ".....ukkkku.....", ".....ukkkku.....", ".....dggggd.....", "......dddd......", "......ssss......"},
            {"", "", "", "....clllllllc...", "......dddd......", ""},
            {"", "......uuuu......", "....uuuuuuuu....", "...cllllllllc...", ".....dhhhhd.....", ".....dddddd.....", "....ssssssss...."},
            {"", "", ".....uuuuuu.....", "....llllllll....", "...l.dddddd.l...", "..l..........l..", ".......ss......."},
            {"", "...uuuuuuuuuu...", "..lttxttxttxtl..", "..lxxxxxxxxxxl..", "..lttxttxttxtl..", "...dddddddddd..."},
            {"", "............l...", "....uuuuuuult...", "...clllllltt....", "....dddddd......", "......sss......."},
            {"", "", "", ".....llllll.....", "....s.dddd.s....", ""},
            {"", "....uuuuuuuu....", "...uuuuuuuuuu...", "...llllllllll...", "...ddddhhhddd...", "...dddddddddd...", ".....ssssss....."},
            {"", "", "...c........c...", "....clllllllc...", ".....dddhdd.....", "......ssss......"},
            {"", "....uuuuuuuu....", "...ukttttttku...", "...ukkkkkkkku...", "....dkggggkd....", ".....dddddd.....", "......ssss......"},
            {"", "", "...uuuuuuuuuu...", "...llllllllll...", ".....dgggggd....", "......ggkgg.....", "......ggggg.....", ".......ggg......"},
            {"", "", "...l..l..l..l...", "..l.ll.ll.ll.l..", ".....dddddd.....", ""},
            {"", "", "....uuuuuuuu....", "...clllltttlc...", ".....ddddtd.....", "......dddd......", "......ssss......"},
            {"", "..c.............", "...l.uuuuuuu....", "....lllllllllc..", ".....ddhhdd.....", "......ssss......"},
            {"", "......uuuu......", "......ukku......", "......dkkd......", "......dddd......", ".......ss......."},
            {"", "", "..c..........c..", "...cllllllllc...", "......dddd......", ""},
            {"", "", "...uuuuuuuuuu...", ".cllllllllllllc.", "...dddhhhhddd...", ".....ssssss....."}};

    // --- Nez --------------------------------------------------------------------------------------------

    /**
     * Un nez : haut de l'arête, bas du bout, demi-largeur des narines, force de l'arête, lumière du bout,
     * décalage de l'arête au milieu, ombre d'un côté (nez busqué), hauteur des narines.
     */
    record Nose(float top, float tip, float half, float bridge, float light, float bend, float side, float nostril) {}

    static final Nose[] NOSES = {
            new Nose(11, 19.5F, 2.8F, 0.5F, 0.55F, 0, 0.35F, 1),      // droit
            new Nose(14, 18.8F, 2F, 0.3F, 0.5F, 0, 0.2F, 0.8F),       // petit
            new Nose(11, 19.5F, 4F, 0.5F, 0.5F, 0, 0.3F, 1.1F),       // large
            new Nose(12, 18.6F, 2.6F, 0.4F, 0.8F, 0, 0.2F, 1.5F),     // retroussé
            new Nose(10, 20, 2.6F, 0.75F, 0.45F, 0, 0.7F, 0.9F),      // aquilin
            new Nose(13, 19.3F, 3.2F, 0.3F, 0.9F, 0, 0.2F, 1),        // rond
            new Nose(10, 19.6F, 2F, 0.6F, 0.5F, 0, 0.55F, 0.8F),      // fin
            new Nose(14, 18.6F, 2.6F, 0.4F, 0.5F, 0, 0.25F, 1),       // court
            new Nose(9, 21, 2.8F, 0.55F, 0.55F, 0, 0.4F, 1),          // long
            new Nose(10, 20.6F, 1.8F, 0.6F, 0.9F, 0, 0.45F, 0.8F),    // pointu
            new Nose(12, 19.6F, 4.6F, 0.35F, 0.45F, 0, 0.25F, 1.2F),  // épaté
            new Nose(10, 19.6F, 3F, 0.6F, 0.5F, 1.1F, 0.5F, 1),       // cassé
            new Nose(6, 19.8F, 2.6F, 0.55F, 0.5F, 0, 0.45F, 0.9F),    // grec
            new Nose(10, 20, 2.8F, 0.55F, 0.45F, 0, 0.75F, 1),        // bossu
            new Nose(14, 18.4F, 2.1F, 0.3F, 0.9F, 0, 0.15F, 1.3F),    // mutin
            new Nose(13, 19.2F, 4.2F, 0.2F, 0.3F, 0, 0.15F, 1.1F),    // large et plat
            new Nose(8, 20.8F, 2F, 0.6F, 0.5F, 0, 0.5F, 0.8F),        // fin et long
            new Nose(12, 19.4F, 2.8F, 0.35F, 0.7F, 0, 0.2F, 0.9F),    // arrondi
            new Nose(10, 21.2F, 2.4F, 0.7F, 0.7F, 0, 0.6F, 0.5F),     // crochu
            new Nose(15, 18.4F, 2.2F, 0.3F, 0.8F, 0, 0.15F, 1.4F),    // petit retroussé
            new Nose(12, 19.4F, 3.9F, 0.35F, 0.4F, -1, 0.35F, 1),     // boxeur
            new Nose(8, 20, 3F, 0.8F, 0.5F, 0, 0.6F, 1)};             // romain
}

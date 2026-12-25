package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.atelier.Atelier.Dossier;
import fr.pandoramc.atelier.Etapes;
import fr.pandoramc.atelier.Etapes.Etape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Le travail à une table, dans une vraie scène en 3D ({@link Scene3D}) : une {@link Tache} par étape, choisies d'après l'objet et ses
 * ingrédients ({@link Etapes}). La pièce part de la matière brute, prend la forme de l'objet puis ses couleurs.
 */
final class Chantier extends Metier {
    private static final float SORTIE = 0.85F, NOIR = 0.22F;
    /** La pièce : plaque entière, plaque découpée, puis l'objet en matière brute. */
    static final int PLAQUE = 0, DECOUPE = 1, FORME = 2;

    /** Un seul chantier à la fois : le suivant libère la mémoire du précédent. */
    private static Chantier dernier;

    final Dossier dossier;
    final Recette recette;
    private final List<Etape> etapes;
    private final String[] icones;
    private int rang;
    private Tache tache;
    private float sortie, montre;
    private boolean fini;
    private float[] onde = {ForgeScene.W / 2F, ForgeScene.H / 2F};

    final Scene3D scene = new Scene3D();
    private final float[] camera = {0, 0, 0, 1.12F};
    /** La souris : à l'écran (448×252), puis sur l'établi à la hauteur de la tâche. */
    float px = 224, py = 126, x, z;

    /** L'objet à fabriquer, et où en est la pièce. */
    Piece3D piece;
    int etat;
    /** Matière de la plaque (image, brillance, épaisseur) et de ce qui n'est pas fini. */
    String matiere = "bois";
    float epaisseur = 1.1F, brillance = 0.05F;
    private Maille plaque, bloc;
    private final Maille tranche = new Maille(0, false, false);
    /** Clous, vis, liens… posés par les étapes déjà faites. */
    final List<Reste> restes = new ArrayList<>();
    private final List<Piece3D> objets = new ArrayList<>();

    record Reste(Maille m, Matrix4f ou, float brillance) {
    }

    Chantier(Fabrication f, Dossier dossier, Recette recette) {
        super(f, 224, 126);
        this.dossier = dossier;
        this.recette = recette;
        etapes = Etapes.pour(dossier, recette);
        icones = etapes.stream().map(e -> "metiers/icone_" + e.icone()).toArray(String[]::new);
        if (dernier != null) dernier.liberer();
        dernier = this;
        String m = Etapes.matiere(dossier, recette);
        matiere = m;
        switch (m) {
            case "toile" -> epaisseur = 0.16F;
            case "cuir" -> {
                epaisseur = 0.3F;
                brillance = 0.25F;
            }
            case "tole" -> {
                epaisseur = 0.2F;
                brillance = 0.6F;
            }
            default -> {
            }
        }
        etat = etapes.stream().anyMatch(e -> Etapes.decoupe(e.icone())) ? PLAQUE : FORME;
    }

    private void liberer() {
        if (piece != null) piece.liberer();
        objets.forEach(Piece3D::liberer);
        for (Maille m : new Maille[] {plaque, bloc, tranche}) if (m != null) m.close();
        for (Reste r : restes) if (r.m.image == image("blanc")) r.m.close();
        objets.clear();
        restes.clear();
    }

    static int image(String nom) {
        return Maille.image(nom);
    }

    private Tache tache() {
        if (piece == null) piece = new Piece3D(AtelierScreen.icone(recette.item()));
        if (tache == null) tache = Taches.creer(this, etapes.get(rang));
        return tache;
    }

    Etape etape() {
        return etapes.get(rang);
    }

    String icone() {
        return icones[rang];
    }

    /** Gestes déjà réussis dans l'étape en cours, et le nombre à faire. */
    int faits() {
        int n = f.coups();
        for (int i = 0; i < rang; i++) n -= etapes.get(i).coups();
        return n;
    }

    int coups() {
        return etapes.get(rang).coups();
    }

    /** Un geste réussi, montré en ce lieu. */
    void reussi(float x, float y, float z) {
        onde = scene.ecran(x, y, z);
        f.reussi();
        bravo = 1;
        if (faits() >= coups()) {
            sortie = SORTIE;
            tache.tient = false;
            tache.finir();
        } else tache.suivant();
    }

    @Override
    boolean fini() {
        return fini;
    }

    @Override
    String consigne() {
        return sortie > 0 ? "Bien joué" : tache().consigne();
    }

    private boolean libre() {
        return entree <= 0 && sortie <= 0 && !fini;
    }

    @Override
    void presser(float x, float y) {
        if (libre() && piece != null) tache().presser();
    }

    @Override
    void relacher() {
        if (libre() && piece != null) tache().relacher();
    }

    @Override
    void avancer(float dt, float mx, float my) {
        px = Mth.clamp(mx, 4, ForgeScene.W - 4);
        py = Mth.clamp(my, 40, 226);
        if (piece == null) return;
        if (fini) {
            entree = Math.max(0, entree - dt);
            montre += dt;
        }
        cadrer(dt);
        if (fini) return;
        Vector3f p = scene.sol(px, py, tache().hauteur());
        x = Mth.clamp(p.x, -21, 21);
        z = Mth.clamp(p.z, -11, 12);
        retrait = Mth.lerp(Math.min(1, dt * 6), retrait, Mth.clamp((piece.plaque[0] + 11 - x) / 4, 0, 1));
        tache().animer(dt);
        if (sortie > 0) {
            if ((sortie -= dt) > 0) return;
            entree = ENTREE;
            if (rang + 1 < etapes.size()) {
                rang++;
                tache = null;
            } else fini = true;
        } else if (entree > 0) entree -= dt;
        else tache.avancer(dt);
    }

    /** La caméra glisse vers ce que regarde l'étape, et suit un peu la souris. */
    private void cadrer(float dt) {
        float[] v = fini ? new float[] {0, piece.debout ? 4.5F : 1.5F, 0, 0.86F} : tache().vue();
        float k = 1 - (float) Math.exp(-dt * 3.2F);
        if (dt == 0 && age < 0.05F) k = 0;
        for (int i = 0; i < 4; i++) camera[i] = Mth.lerp(k, camera[i], v[i]);
        float dx = (px - 224) / 224 * 1.1F, dy = (py - 126) / 126 * 0.7F;
        scene.cible.set(camera[0], camera[1] - 2.4F * camera[3], camera[2] - 1.2F * camera[3]);
        scene.oeil.set(scene.cible.x + dx, scene.cible.y + (37 + dy) * camera[3], scene.cible.z + (34 + dy) * camera[3]);
        scene.cadrer();
    }

    @Override
    float voile() {
        return Math.max(super.voile(), sortie > 0 ? 1 - sortie / NOIR : 0);
    }

    // ---- scène ----

    @Override
    void tableau(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, double temps) {
        if (piece == null) {
            tache();
            cadrer(0);
        }
        float t = (float) temps;
        scene.pose(dossier.id().equals("forge") ? "forge" : dossier.id(), new Matrix4f());
        if (fini) {
            float k = Mth.clamp(montre * 1.4F, 0, 1), haut = 0.6F + 1.6F * k + 0.25F * Mth.sin(t * 2);
            piece.fini(scene, new Matrix4f().translate(0, haut, 0).rotateY(0.12F * Mth.sin(t * 0.8F) - (piece.debout ? 0.35F : 0)).rotateX(piece.debout ? 0 : 0.32F * k));
        } else tache().scene(scene, t);
        scene.rendre(g);
    }

    @Override
    void reperes(GuiGraphics g, double t) {
        if (piece == null) return;
        if (!fini && sortie <= 0) tache().reperes(g, (float) t);
        g.flush();
        if (!fini) onde(g, onde[0], onde[1]);
    }

    @Override
    void bandeau(GuiGraphics g, float neuf, double t) {
        ForgeScene.etapes(g, icones, nom(etapes.get(rang)), rang, fini, neuf, t);
    }

    /** « Monter : Engrenage » quand l'étape concerne un ingrédient. */
    static String nom(Etape e) {
        if (e.sujet().isEmpty() || !e.nom().endsWith(":")) return e.nom();
        return e.nom() + " " + AtelierScreen.icone(e.sujet()).getHoverName().getString();
    }

    // ---- la pièce ----

    /** Un ingrédient en 3D, à la taille voulue. */
    Piece3D objet(String id, float longueur) {
        Piece3D p = new Piece3D(AtelierScreen.icone(id), longueur);
        objets.add(p);
        return p;
    }

    /** Le rang de l'ingrédient monté dans cette étape, et combien il y en a en tout. */
    int[] montage() {
        int r = 0, n = 0;
        for (int i = 0; i < etapes.size(); i++) if (etapes.get(i).icone().equals("monter")) {
            if (i < rang) r++;
            n++;
        }
        return new int[] {r, n};
    }

    Maille plaque() {
        if (plaque == null) {
            plaque = new Maille(image(matiere), false, false);
            // plusieurs morceaux : la découpe se fait point par point sur le dessus et le dessous
            float[] r = piece.plaque;
            plaque.pave(r[0], 0, r[1], r[2], epaisseur, r[3], 1 / 16F);
        }
        return plaque;
    }

    /** La pièce telle qu'elle est maintenant. */
    void dessinerPiece(Matrix4f ou) {
        if (etat == PLAQUE) scene.pose(plaque(), ou).matiere(brillance, matiere.equals("tole") ? 0.7F : 0);
        else if (etat == DECOUPE) {
            tranche.image = image(matiere);
            if (tranche.vide()) piece.tranche(tranche, 0, epaisseur, 0, 1, 1 / 16F);
            piece.coupee(scene, plaque(), tranche, ou, true, brillance);
        } else piece.objet(scene, ou, matiere);
        for (Reste r : restes) scene.pose(r.m, new Matrix4f(ou).mul(r.ou)).matiere(r.brillance, 0);
    }

    void dessinerPiece() {
        dessinerPiece(new Matrix4f());
    }

    /** La plaque découpée, encore rugueuse là où elle n'est pas poncée. */
    void dessinerRugueux(String rugueux) {
        tranche.image = image(matiere);
        if (tranche.vide()) piece.tranche(tranche, 0, epaisseur, 0, 1, 1 / 16F);
        piece.coupee(scene, plaque(), tranche, new Matrix4f(), true, brillance).brut(rugueux);
    }

    /** Les chutes de la découpe, écartées de {@code k} (0 à 1). */
    void chutes(float k) {
        if (k >= 1) return;
        tranche.image = image(matiere);
        if (tranche.vide()) piece.tranche(tranche, 0, epaisseur, 0, 1, 1 / 16F);
        piece.coupee(scene, plaque(), tranche, new Matrix4f().translate(-46 * k * k, 0.02F, 10 * k * k).rotateY(-0.5F * k), false, brillance);
    }

    /** Hauteur du dessus de la pièce à cet endroit. */
    float dessus(float x, float z) {
        return etat == FORME ? piece.hauteur(x, z) : epaisseur;
    }

    // ---- mains et outils ----

    private static final Maille[] BRAS = new Maille[2];
    private static Object peau;

    /** Un bras du joueur : la main au point {@code m}, le coude vers {@code c} ; {@code tourne} : roulis en degrés. */
    void main(boolean droite, Vector3f m, Vector3f c, float tourne) {
        PlayerSkin skin = Minecraft.getInstance().player.getSkin();
        if (peau != skin) {
            peau = skin;
            for (int i = 0; i < 2; i++) {
                if (BRAS[i] != null) BRAS[i].close();
                BRAS[i] = bras(skin, i == 0);
            }
        }
        BRAS[droite ? 0 : 1].image = Minecraft.getInstance().getTextureManager().getTexture(skin.texture()).getId();
        Vector3f d = new Vector3f(c).sub(m).normalize();
        scene.pose(BRAS[droite ? 0 : 1], new Matrix4f().translate(m).rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), d)).rotateY((float) Math.toRadians(tourne))).matiere(0.1F, 0).relief(0.15F);
    }

    /** La main droite ou gauche au point voulu, le coude hors de l'image, en bas. */
    void main(boolean droite, float x, float y, float z) {
        float s = droite ? 1 : -1;
        main(droite, new Vector3f(x, y, z), new Vector3f(x * 0.55F + s * 9, y + 5.5F, z + 21), droite ? -12 : 12);
    }

    private float retrait;

    /** La main gauche tient la pièce par son bord, à cette hauteur ; elle se retire sur l'établi quand l'outil approche. */
    void tenir(float bord, float y, float z) {
        float k = Gestes.doux(retrait);
        main(false, Mth.lerp(k, bord, -16.5F), Mth.lerp(k, y, 1.2F), Mth.lerp(k, z, 7.5F));
    }

    /** Un bras de la peau du joueur, avec sa manche, la main en bas ; les angles sont cassés. */
    private static Maille bras(PlayerSkin skin, boolean droite) {
        boolean fin = skin.model() == PlayerSkin.Model.SLIM;
        Maille m = new Maille(0, false, false);
        float k = 0.6F;
        couche(m, droite ? 40 : 32, droite ? 16 : 48, fin ? 3 : 4, k, 0);
        couche(m, droite ? 40 : 48, droite ? 32 : 48, fin ? 3 : 4, k, 0.16F);
        return m;
    }

    private static void couche(Maille m, int u, int v, int w, float k, float plus) {
        float a = w * k / 2 + plus, d = 2 * k + plus, y0 = -1.7F * k - plus, l = 27, c = 0.3F;
        // les quatre faces : dehors, devant, dedans, derrière ; largeur de peau, début
        float[][] coins = {{-a, -d}, {-a, d}, {a, d}, {a, -d}};
        int[][] peau = {{u, 4}, {u + 4, w}, {u + 4 + w, 4}, {u + 8 + w, w}};
        for (int i = 0; i < 4; i++) {
            float[] p = coins[i], q = coins[(i + 1) % 4];
            float dx = Math.signum(q[0] - p[0]), dz = Math.signum(q[1] - p[1]), nx = -dz * 1F, nz = dx * 1F;
            if (nx * (p[0] + q[0]) + nz * (p[1] + q[1]) < 0) {
                nx = -nx;
                nz = -nz;
            }
            Vector3f n = new Vector3f(nx, 0, nz);
            float u0 = peau[i][0] / 64F, u1 = (peau[i][0] + peau[i][1]) / 64F, ha = (v + 4) / 64F, ba = (v + 16) / 64F, e = 1.2F / 64;
            Vector3f b0 = new Vector3f(p[0] + dx * c, y0 + c, p[1] + dz * c), b1 = new Vector3f(q[0] - dx * c, y0 + c, q[1] - dz * c), t0 = new Vector3f(b0).setComponent(1, y0 + l), t1 = new Vector3f(b1).setComponent(1, y0 + l);
            m.face(t0, t1, b1, b0, n, new float[] {u0, ha, u1, ba - e * 0.3F});
            // l'angle cassé vers la face suivante, puis vers le bout de la main
            float[] r = coins[(i + 2) % 4];
            float ex = Math.signum(r[0] - q[0]), ez = Math.signum(r[1] - q[1]);
            Vector3f s0 = new Vector3f(q[0] + ex * c, y0 + c, q[1] + ez * c), s1 = new Vector3f(s0).setComponent(1, y0 + l);
            float un = peau[(i + 1) % 4][0] / 64F;
            m.face(t1, s1, s0, b1, new Vector3f(n.x + dx, 0, n.z + dz).normalize(), new float[] {u1 - e * 0.5F, ha, u1 - e * 0.1F, ba - e * 0.3F});
            Vector3f f0 = new Vector3f(b0.x - nx * c, y0, b0.z - nz * c), f1 = new Vector3f(b1.x - nx * c, y0, b1.z - nz * c);
            m.face(b0, b1, f1, f0, new Vector3f(nx, -1, nz).normalize(), new float[] {u0, ba - e, u1, ba - e * 0.2F});
        }
        float a2 = a - c, d2 = d - c;
        m.face(new Vector3f(-a2, y0, -d2), new Vector3f(a2, y0, -d2), new Vector3f(a2, y0, d2), new Vector3f(-a2, y0, d2), new Vector3f(0, -1, 0), new float[] {(u + 4 + w) / 64F, v / 64F, (u + 4 + 2 * w) / 64F, (v + 4) / 64F});
    }

    /**
     * Un outil dont le point de travail est à l'origine et le manche vers +y : la pointe au lieu (x, y, z), le manche penché vers le joueur de
     * {@code penche} degrés et tourné de {@code cap} autour de la verticale ; {@code roule} autour du manche.
     */
    static Matrix4f outil(float x, float y, float z, float cap, float penche, float roule, float taille) {
        return new Matrix4f().translate(x, y, z).rotateY((float) Math.toRadians(cap)).rotateX((float) Math.toRadians(penche)).rotateY((float) Math.toRadians(roule)).scale(taille);
    }

    /** Un point du repère d'un outil dans la scène. */
    static Vector3f lieu(Matrix4f ou, float x, float y, float z) {
        return ou.transformPosition(x, y, z, new Vector3f());
    }

    // ---- effets ----

    void son(SoundEvent s, float ton, float volume) {
        Fabrication.son(s, ton * (0.92F + hasard.nextFloat() * 0.16F), volume);
    }

    /** Des copeaux, de la poussière ou des étincelles qui jaillissent de ce lieu. */
    void eclats(float x, float y, float z, int nombre, int couleur, float force) {
        float[] p = scene.ecran(x, y, z);
        for (int i = 0; i < nombre; i++) grain(p[0] - 3 + hasard.nextInt(7), p[1] - 2 + hasard.nextInt(5), (hasard.nextFloat() - 0.5F) * 150 * force, -20 - hasard.nextInt(70) * force, 0.4F + hasard.nextFloat() * 0.5F, couleur, 0.8F + hasard.nextFloat() * 1.3F, 210);
    }

    /** Une bouffée : poussière, vapeur ou fumée. */
    void bouffee(float x, float y, float z, int couleur, float taille) {
        float[] p = scene.ecran(x, y, z);
        grain(p[0], p[1], hasard.nextInt(17) - 8, -10 - hasard.nextInt(12), 0.9F + hasard.nextFloat() * 0.6F, couleur, taille, -8);
    }

    /** Un cercle couché sur l'établi, à cet endroit. */
    void cercle(GuiGraphics g, float x, float y, float z, float r, float trait, int rgb, float force) {
        float[] p = scene.ecran(x, y, z);
        ForgeScene.cercle(g, p[0], p[1], r * p[2], trait, rgb, force);
    }

    void halo(GuiGraphics g, float x, float y, float z, float r, int rgb, float force) {
        float[] p = scene.ecran(x, y, z);
        ForgeScene.halo(g, p[0], p[1], r * 2 * p[2], r * 1.6F * p[2], rgb, force);
    }
}

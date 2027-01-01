package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.atelier.Atelier.Dossier;
import fr.pandoramc.atelier.Demontage;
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
    final int niveau;
    final Recette recette;
    private final List<Etape> etapes;
    private final String[] icones;
    private int rang;
    private Tache tache;
    private float sortie, montre;
    private boolean fini;
    private String dernierDecor;
    /** À la forge : la force du feu, la chaleur du métal, et s'il est trempé. */
    float feu, chaleur;
    boolean froid;
    private Metal metal;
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
    /** Au démontage : ce qui reste de la hauteur de l'objet après le marteau, le temps depuis qu'il a cédé (0 : intact), et ce qu'on a obtenu. */
    float ecrase = 1;
    private float brise;
    private String obtenu = "";
    private List<Piece3D> butins;
    private final Maille tranche = new Maille(0, false, false);
    /** Clous, vis, liens… posés par les étapes déjà faites. */
    final List<Reste> restes = new ArrayList<>();
    private final List<Piece3D> objets = new ArrayList<>();

    record Reste(Maille m, Matrix4f ou, float brillance, float[] teinte) {
        Reste(Maille m, Matrix4f ou, float brillance) {
            this(m, ou, brillance, null);
        }

        void poser(Scene3D s, Matrix4f piece) {
            Scene3D.Pose p = s.pose(m, new Matrix4f(piece).mul(ou)).matiere(brillance, 0);
            if (teinte != null) p.teinte(teinte[0], teinte[1], teinte[2]).relief(0);
        }
    }

    Chantier(Fabrication f, Dossier dossier, Recette recette) {
        super(f, 224, 126);
        this.dossier = dossier;
        niveau = f.niveau;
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
        if (metal != null) metal.liberer();
        objets.forEach(Piece3D::liberer);
        for (Maille m : new Maille[] {plaque, bloc, tranche}) if (m != null) m.close();
        for (Reste r : restes) if (r.m.image == image("blanc")) r.m.close();
        objets.clear();
        restes.clear();
    }

    /** Le métal qu'on forge. */
    Metal metal() {
        if (metal == null) metal = new Metal(piece);
        return metal;
    }

    static int image(String nom) {
        return Maille.image(nom);
    }

    private Tache tache() {
        if (piece == null) {
            piece = new Piece3D(AtelierScreen.icone(recette.item()));
            // un appareil ou une machine : on travaille sur l'objet lui-même
            if (etat == FORME && Etapes.appareil(dossier, recette)) piece.toutFait();
        }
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

    /** Les gestes d'une autre étape de cet objet, 0 si elle n'existe pas. */
    int coups(String icone) {
        return etapes.stream().filter(x -> x.icone().equals(icone)).mapToInt(Etape::coups).findFirst().orElse(0);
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

    /** L'objet a cédé : il tombe en morceaux, et le travail s'arrête là. */
    void briser() {
        brise = 0.001F;
        choc = 1;
        if (tache != null) tache.tient = false;
        for (int i = -1; i <= 1; i++) {
            eclats(3 * i, 1.5F, 0, 14, 0xFFB8A888, 1.3F);
            bouffee(3 * i, 1, 1, 0x70A89878, 11);
        }
    }

    /** Le nom de ce que le serveur a donné : seules ces pièces sont montrées à la fin. */
    void obtenir(String noms) {
        obtenu = noms;
        butins = null;
    }

    private boolean libre() {
        return brise == 0 && entree <= 0 && sortie <= 0 && !fini;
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
        if (brise > 0) brise += dt;
        if (fini || brise > 0) return;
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

    /** À quelle distance regarder la pièce pour qu'elle remplisse l'image. */
    float pres() {
        float[] p = piece.plaque;
        return Mth.clamp(0.45F + 0.55F * Math.max((p[2] - p[0]) / 22, (p[3] - p[1]) / 12), 0.7F, 1);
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
        return Math.max(brise > 0 ? 0 : super.voile(), brise > 0 ? 0 : sortie > 0 ? 1 - sortie / NOIR : 0);
    }

    // ---- scène ----

    @Override
    void tableau(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, double temps) {
        if (piece == null) {
            tache();
            cadrer(0);
        }
        float t = (float) temps;
        if (!fini) dernierDecor = tache().decor();
        // le dessus du tapis est à la hauteur zéro, pas celui de la table
        float tapis = switch (dossier) {
            case COUTURE, ELECTRONIQUE -> 0.31F;
            case MUNITIONS -> 0.36F;
            default -> 0;
        };
        scene.pose(fini ? dernierDecor : tache().decor(), new Matrix4f().translate(0, -tapis, 0));
        if (brise > 0) morceaux();
        else if (fini && dossier == Dossier.DEMONTAGE) butins(t);
        else if (fini) {
            float k = Mth.clamp(montre * 1.4F, 0, 1), haut = 0.6F + 1.6F * k + 0.25F * Mth.sin(t * 2);
            piece.fini(scene, new Matrix4f().translate(0, haut, 0).rotateY(0.12F * Mth.sin(t * 0.8F) - (piece.debout ? 0.35F : 0)).rotateX(piece.debout ? 0 : 0.32F * k));
        } else tache().scene(scene, t);
        scene.rendre(g);
    }

    /** L'objet cassé en deux, les moitiés écartées. */
    private void morceaux() {
        float k = Gestes.doux(brise * 2.6F);
        piece.moitie(scene, new Matrix4f().translate(-1.6F * k, 0, 0.8F * k).rotateY(0.28F * k).rotateZ(0.05F * k), 0, true);
        piece.moitie(scene, new Matrix4f().translate(1.8F * k, 0, -0.5F * k).rotateY(-0.22F * k).rotateZ(-0.07F * k), 0, false);
    }

    /** À la fin du démontage : la caisse et, au-dessus, tout ce qu'on en a tiré. */
    private void butins(float t) {
        if (butins == null) {
            butins = new ArrayList<>();
            Demontage.Fiche f = Demontage.fiche(recette.item());
            if (f != null) for (Demontage.Butin b : f.butins()) if (obtenu.contains(AtelierScreen.icone(b.item()).getHoverName().getString())) butins.add(objet(b.item(), 7));
        }
        int n = butins.size();
        float k = Gestes.doux(montre * 1.4F), pas = Math.min(8.5F, 26F / Math.max(1, n));
        for (int i = 0; i < n; i++) butins.get(i).fini(scene, new Matrix4f().translate((i - (n - 1) / 2F) * pas, 0.4F + 1.8F * k + 0.25F * Mth.sin(t * 2 + i), 0.6F * (i % 2)).scale(Math.min(1, pas / 7.5F)).rotateY(0.3F * Mth.sin(t * 0.8F + i)).rotateX(0.3F * k));
    }

    @Override
    void reperes(GuiGraphics g, double t) {
        if (piece == null) return;
        if (!fini && sortie <= 0 && brise == 0) tache().reperes(g, (float) t);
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
        for (Reste r : restes) r.poser(scene, ou);
    }

    void dessinerPiece() {
        dessinerPiece(new Matrix4f());
    }

    /** La pièce plate devient l'objet, avec ses couleurs ; les coutures sont maintenant dans son modèle. */
    void former() {
        if (etat != FORME) {
            for (Reste r : restes) if (r.m.image == image("blanc")) r.m.close();
            restes.clear();
        }
        etat = FORME;
        piece.toutFait();
    }

    /** La plaque découpée, encore rugueuse là où elle n'est pas poncée. */
    void dessinerRugueux(String rugueux) {
        dessinerRugueux(rugueux, new Matrix4f());
    }

    void dessinerRugueux(String rugueux, Matrix4f ou) {
        tranche.image = image(matiere);
        if (tranche.vide()) piece.tranche(tranche, 0, epaisseur, 0, 1, 1 / 16F);
        piece.coupee(scene, plaque(), tranche, ou, true, brillance).brut(rugueux);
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
        scene.pose(BRAS[droite ? 0 : 1], new Matrix4f().translate(m).rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), d)).rotateY((float) Math.toRadians(tourne))).matiere(0, 0).relief(0);
    }

    /** La main droite ou gauche au point voulu, le coude hors de l'image, en bas. */
    void main(boolean droite, float x, float y, float z) {
        float s = droite ? 1 : -1;
        main(droite, new Vector3f(x, y, z), new Vector3f(x * 0.55F + s * 9, y * 0.55F + 4.5F, z + 21), droite ? -12 : 12);
    }

    private float retrait;

    /** La main gauche tient la pièce par son bord, à cette hauteur ; elle se retire sur l'établi quand l'outil approche. */
    void tenir(float bord, float y, float z) {
        float k = Gestes.doux(retrait);
        main(false, Mth.lerp(k, bord, -16.5F), Mth.lerp(k, y, 1.2F), Mth.lerp(k, z, 7.5F));
    }

    /** Un pixel de la peau du joueur, en unités de la scène. */
    private static final float PIXEL = 0.8F;

    /** Le bras de Minecraft : 4 × 12 × 4 pixels et sa manche, la main en bas ; plus haut, la manche continue hors de l'image. */
    private static Maille bras(PlayerSkin skin, boolean droite) {
        int w = skin.model() == PlayerSkin.Model.SLIM ? 3 : 4;
        Maille m = new Maille(0, false, false);
        couche(m, droite ? 40 : 32, droite ? 16 : 48, w, 0);
        couche(m, droite ? 40 : 48, droite ? 32 : 48, w, 0.25F);
        return m;
    }

    private static void couche(Maille m, int u, int v, int w, float plus) {
        float a = (w / 2F + plus) * PIXEL, d = (2 + plus) * PIXEL, y0 = -(2 + plus) * PIXEL;
        // les quatre faces : dehors, devant, dedans, derrière ; début et largeur sur la peau
        float[][] coins = {{-a, -d}, {-a, d}, {a, d}, {a, -d}};
        int[][] peau = {{u, 4}, {u + 4, w}, {u + 4 + w, 4}, {u + 8 + w, w}};
        for (int i = 0; i < 4; i++) {
            float[] p = coins[i], q = coins[(i + 1) % 4];
            Vector3f n = new Vector3f(p[0] + q[0], 0, p[1] + q[1]).normalize();
            float u0 = (peau[i][0] + 0.03F) / 64F, u1 = (peau[i][0] + peau[i][1] - 0.03F) / 64F;
            // le haut de la manche se répète
            for (int j = 0; j < 7; j++) {
                float b0 = j == 0 ? y0 : (10 + 3 * (j - 1)) * PIXEL, b1 = (10 + 3 * j) * PIXEL;
                float[] k = {b0, b1, j == 0 ? v + 15.97F : j % 2 == 0 ? v + 6.97F : v + 4.03F, j % 2 == 0 ? v + 4.03F : v + 6.97F};
                m.face(new Vector3f(p[0], k[1], p[1]), new Vector3f(q[0], k[1], q[1]), new Vector3f(q[0], k[0], q[1]), new Vector3f(p[0], k[0], p[1]), n, new float[] {u0, k[3] / 64F, u1, k[2] / 64F});
            }
        }
        m.face(new Vector3f(-a, y0, -d), new Vector3f(a, y0, -d), new Vector3f(a, y0, d), new Vector3f(-a, y0, d), new Vector3f(0, -1, 0), new float[] {(u + 4 + w) / 64F, v / 64F, (u + 4 + 2 * w) / 64F, (v + 4) / 64F});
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

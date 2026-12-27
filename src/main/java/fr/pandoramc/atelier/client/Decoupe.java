package fr.pandoramc.atelier.client;

import java.util.List;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Donner sa forme à la matière : tracer le contour de l'objet, le découper, tailler un bâton, couper un tuyau, limer les bords. */
final class Decoupe {
    static final int SCIE = 0, CISEAUX = 1, CHALUMEAU = 2;
    private static final int SCIURE = 0xF0E2BE84, LIMAILLE = 0xFFFFD080;

    private Decoupe() {
    }

    /** Le contour de l'objet au crayon, à la craie ou à la pointe. */
    static final class Tracer extends Gestes.Guider {
        private final boolean bois, tole;
        private final Maille trait = new Maille(Chantier.image("blanc"), false, true);

        Tracer(Chantier e) {
            super(e, 0.8F, 14, 0);
            bois = e.matiere.equals("bois");
            tole = e.matiere.equals("tole");
        }

        @Override
        List<float[]> trace(int i) {
            return Gestes.contour(e, i, e.coups());
        }

        @Override
        float hauteur() {
            return e.epaisseur;
        }

        @Override
        String consigne() {
            return tient ? "Suis les pointillés sans te presser" : "Pose la pointe sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "Le trait a dévié";
        }

        @Override
        String tropVite() {
            return bois ? "Trop vite, la mine casse" : "Trop vite, le trait saute";
        }

        @Override
        void mord(float x, float z) {
            if (e.hasard.nextInt(2) == 0) e.son(tole ? SoundEvents.CHAIN_STEP : SoundEvents.BRUSH_GENERIC, 1.8F, 0.16F);
            if (!bois) e.eclats(x, e.epaisseur, z, 1, tole ? 0xFFD8D8D0 : 0xC0F0ECE0, 0.3F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            float[] encre = bois ? new float[] {0.16F, 0.13F, 0.12F} : new float[] {0.93F, 0.90F, 0.80F};
            trait.vider();
            passage(trait, e.epaisseur + 0.03F, 0.2F, 0, Float.MAX_VALUE);
            s.pose(trait, new Matrix4f()).teinte(encre[0], encre[1], encre[2]).relief(0).sansOmbre();
            ligne(s, e.epaisseur + 0.02F, 0.2F, bois ? new float[] {0.98F, 0.94F, 0.82F} : new float[] {0.80F, 0.82F, 0.84F}, null);
            float x = tient ? ox : e.x, z = tient ? oz : e.z, leve = tient ? 0 : 1.6F;
            Matrix4f m = Chantier.outil(x, e.epaisseur + leve, z, 62, 60, 0, 0.7F);
            s.pose(bois ? "crayon" : tole ? "pointe" : "craie", m);
            Vector3f main = Chantier.lieu(m, 0, tole || bois ? 6.6F : 4F, 0);
            e.main(true, main.x, main.y, main.z);
            e.tenir(e.piece.plaque[0] + 2.6F, e.epaisseur + 1.2F, e.piece.plaque[3] - 0.8F);
        }
    }

    /** Découper en suivant le trait : les chutes tombent et la pièce a la forme de l'objet. */
    static final class Couper extends Gestes.Guider {
        private final int outil;
        private final Maille trait = new Maille(Chantier.image("blanc"), false, true);
        /** Au chalumeau, la coupe encore chaude : jaune, orange puis rouge. */
        private final Maille[] chauds = {new Maille(Chantier.image("blanc"), false, true), new Maille(Chantier.image("blanc"), false, true), new Maille(Chantier.image("blanc"), false, true)};
        private static final float[][] CHAUDS = {{0, 0.35F, 2.6F, 1.7F, 0.7F}, {0.35F, 1, 1.9F, 0.7F, 0.10F}, {1, 2.4F, 0.8F, 0.12F, 0.02F}};
        private float tombe, va;

        Couper(Chantier e, int outil) {
            super(e, outil == CHALUMEAU ? 0.68F : 0.78F, outil == CISEAUX ? 11 : outil == SCIE ? 9 : 8, outil == CHALUMEAU ? 0.3F : 0);
            this.outil = outil;
            e.etat = Chantier.PLAQUE;
        }

        @Override
        List<float[]> trace(int i) {
            return Gestes.contour(e, i, e.coups());
        }

        @Override
        float hauteur() {
            return e.epaisseur;
        }

        @Override
        String consigne() {
            if (tient) return lent > 0.5F ? "Avance, le métal fond !" : outil == SCIE ? "Suis le trait, laisse la lame travailler" : outil == CISEAUX ? "Avance le long du trait" : "Suis le trait d'un geste régulier, l'allure dans le vert";
            return outil == SCIE ? "Pose la scie sur le cercle et garde le clic" : outil == CISEAUX ? "Place les lames sur le cercle et garde le clic" : "Mets la flamme sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "La coupe a dévié";
        }

        @Override
        String tropVite() {
            return outil == SCIE ? "Trop vite, la lame se tord" : outil == CISEAUX ? "Trop vite, le tissu se plisse" : "Trop vite, la flamme ne perce pas";
        }

        @Override
        String tropLent() {
            return "Trop lent, le métal a fondu";
        }

        @Override
        void mord(float x, float z) {
            switch (outil) {
                case SCIE -> {
                    e.son(SoundEvents.AXE_STRIP, 1.5F, 0.25F);
                    e.eclats(x, e.epaisseur, z, 4, SCIURE, 0.6F);
                }
                case CISEAUX -> e.son(SoundEvents.SHEEP_SHEAR, 1.5F, 0.22F);
                default -> {
                    e.son(SoundEvents.FIRE_AMBIENT, 1.7F, 0.5F);
                    if (e.hasard.nextInt(3) == 0) e.son(SoundEvents.LAVA_POP, 1.5F, 0.3F);
                    e.eclats(x, e.epaisseur, z, 6, LIMAILLE, 1);
                    if (e.hasard.nextInt(3) == 0) e.bouffee(x, e.epaisseur + 1, z, 0x50A8A8A8, 5);
                }
            }
        }

        @Override
        void finir() {
            e.etat = Chantier.DECOUPE;
        }

        @Override
        void animer(float dt) {
            if (e.etat == Chantier.DECOUPE) tombe += dt * 1.6F;
            if (tient) va += dt * (6 + 14 * Math.min(1, allure));
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            if (e.etat == Chantier.DECOUPE) e.chutes(tombe);
            else {
                trait.vider();
                passage(trait, e.epaisseur + 0.02F, 0.3F, 0, Float.MAX_VALUE);
                s.pose(trait, new Matrix4f()).teinte(0.05F, 0.035F, 0.03F).relief(0).sansOmbre();
                if (outil == CHALUMEAU) for (int i = 0; i < chauds.length; i++) {
                    float[] c = CHAUDS[i];
                    chauds[i].vider();
                    passage(chauds[i], e.epaisseur + 0.03F, 0.34F, c[0], c[1]);
                    s.pose(chauds[i], new Matrix4f()).teinte(0, 0, 0).lueur(c[2], c[3], c[4], 1).relief(0).sansOmbre();
                }
                ligne(s, e.epaisseur + 0.03F, 0.16F, e.matiere.equals("bois") ? new float[] {0.16F, 0.13F, 0.12F} : new float[] {0.93F, 0.90F, 0.80F}, null);
            }
            boolean pose = tient || e.etat == Chantier.DECOUPE;
            float x = pose ? ox : e.x, z = pose ? oz : e.z, leve = pose ? 0 : 1.8F;
            // l'outil reste tourné vers le fond ; il se penche du côté où va le trait
            float cap = 58 + 12 * Mth.cos(point(fait)[2]);
            if (e.etat == Chantier.DECOUPE) {
                x += 6 * Gestes.doux(tombe);
                z += 9 * Gestes.doux(tombe);
                leve = 4 * Gestes.doux(tombe);
            }
            if (outil == SCIE) {
                float c = tient ? 1.5F * Mth.sin(va * 2.2F) : 0;
                Matrix4f m = Chantier.outil(x, e.epaisseur - 0.4F + leve, z, cap, 64, 0, 0.78F).translate(0, c - 3.4F, 0);
                s.pose("scie_guichet", m);
                Vector3f main = Chantier.lieu(m, 0, 14.6F, 0);
                e.main(true, main.x, main.y, main.z);
            } else if (outil == CHALUMEAU) {
                boolean coupe = tient && e.etat != Chantier.DECOUPE;
                float y = e.epaisseur + leve + 0.55F, force = (coupe ? 1.35F : 0.75F) * (1 + 0.12F * Mth.sin(t * 31) + 0.08F * Mth.sin(t * 47));
                Matrix4f m = Chantier.outil(x, y, z, cap, 62, 0, 0.72F);
                s.pose("chalumeau", m);
                s.pose("dard", new Matrix4f().translate(x, y + 0.3F, z).scale(0.9F, force, 0.9F)).relief(0).sansOmbre();
                s.feu.set(x, y + 1.2F, z, (coupe ? 1.3F : 0.35F) * force);
                Vector3f main = Chantier.lieu(m, 0, 15, -2.4F);
                e.main(true, main.x, main.y, main.z);
            } else {
                float ouvre = tient ? 7 + 9 * (0.5F + 0.5F * Mth.sin(va * 1.6F)) : 13;
                Matrix4f m = Chantier.outil(x, e.epaisseur + leve + 0.1F, z, cap, 76, 0, 0.74F).translate(0, 5.4F, 0);
                s.pose("ciseaux_a", new Matrix4f(m).rotateZ((float) Math.toRadians(ouvre)));
                s.pose("ciseaux_b", new Matrix4f(m).rotateZ((float) Math.toRadians(-ouvre)));
                Vector3f main = Chantier.lieu(m, 0.4F, 7.4F, 0);
                e.main(true, main.x, main.y + 0.3F, main.z);
            }
            float[] r = e.piece.plaque;
            e.tenir(r[0] + 2.6F, e.epaisseur + 1.2F, r[3] - 0.8F);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            super.reperes(g, t);
            if (outil == CHALUMEAU && tient) e.halo(g, ox, e.epaisseur, oz, 5.5F, 0xFFFFA850, 0.75F);
        }
    }

    /** Une branche ou une bûche : enlever l'écorce au couteau, sur toute la longueur. */
    static final class Tailler extends Gestes.Frotter {
        private final Maille ecorce = new Maille(0, false, false);
        private float recul;

        Tailler(Chantier e) {
            super(e, e.piece, 1.9F, 7);
            e.etat = Chantier.FORME;
            e.piece.effacer();
        }

        @Override
        String consigne() {
            return tient ? "Fais glisser la lame partout sur le bois" : "Garde le clic et passe la lame sur l'écorce";
        }

        @Override
        void frotte(float x, float z) {
            e.son(SoundEvents.AXE_STRIP, 1.4F, 0.35F);
            e.eclats(x, 2.4F, z, 3, SCIURE, 0.8F);
            recul = 1;
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            recul = Math.max(0, recul - dt * 5);
        }

        @Override
        void finir() {
            e.piece.effacer();
        }

        @Override
        void scene(Scene3D s, float t) {
            // l'objet est encore dans le bois rond : on montre sa forme sous l'écorce
            e.piece.objetBrut(s, new Matrix4f(), "bois", "ecorce");
            float y = Math.max(0.4F, e.piece.hauteur(e.x, e.z)) + (1 - posee) * 1.5F;
            Matrix4f m = Chantier.outil(e.x, y, e.z, 66, 74, -90, 0.8F).translate(0, -2.5F - recul, 0);
            s.pose("couteau", m);
            Vector3f main = Chantier.lieu(m, 0, 11.5F, 0);
            e.main(true, main.x, main.y, main.z);
            e.tenir(e.piece.plaque[0] + 2, 1.7F, 1.4F);
        }
    }

    /** Un tuyau serré dans l'étau, coupé à la scie à métaux. */
    static final class Tronconner extends Gestes.VaEtVient {
        private final Piece3D tuyau;
        private float tombe;

        Tronconner(Chantier e, String sujet) {
            super(e, 4.6F, 11);
            tuyau = e.objet(sujet, 20);
        }

        @Override
        String consigne() {
            return "Garde le clic et scie d'avant en arrière, sans t'emballer";
        }

        @Override
        String tropChaud() {
            return "Trop vite, la lame chauffe";
        }

        @Override
        float souris() {
            return e.z - 1;
        }

        @Override
        Vector3f milieu() {
            return new Vector3f(5.5F, 5.4F, 0);
        }

        @Override
        void mord(float force) {
            if (force < 0.3F) return;
            e.son(SoundEvents.GRINDSTONE_USE, 1.9F, 0.10F * force);
            e.eclats(5.5F, 5 - fait * 1.6F, 0.6F, 3, LIMAILLE, 0.7F);
        }

        @Override
        void animer(float dt) {
            if (fait >= 1) tombe = Math.min(1, tombe + dt * 2.4F);
        }

        @Override
        void scene(Scene3D s, float t) {
            float haut = 4.6F, r = tuyau.maille.max.y / 2, coupe = 5.5F;
            s.pose("etau", new Matrix4f().translate(-2, 0, 0));
            // deux fois le même tuyau, chacun gardé d'un côté du trait de scie
            tuyau.moitie(s, new Matrix4f().translate(0, haut, 0), coupe, true);
            tuyau.moitie(s, new Matrix4f().translate(2.4F * tombe, haut - haut * tombe * tombe, 0).rotateZ(-0.5F * tombe), coupe, false);
            Matrix4f m = new Matrix4f().translate(coupe + 0.05F, haut + 2 * r - 2 * r * fait + (tient ? 0 : 0.5F) + 5 * tombe, 1 + place * course).rotateX((float) Math.toRadians(90)).scale(0.8F);
            s.pose("scie_metaux", m);
            Vector3f main = Chantier.lieu(m, 0, 11.6F, 0.6F);
            e.main(true, main.x, main.y, main.z);
            e.main(false, -9, haut + 2 * r + 0.3F, 1.2F);
        }
    }

    /** Une lime sur les bords coupants de la tôle. */
    static final class Limer extends Gestes.VaEtVient {
        Limer(Chantier e) {
            super(e, 5, 9);
        }

        @Override
        String consigne() {
            return "Garde le clic et lime le bord d'un côté à l'autre";
        }

        @Override
        String tropChaud() {
            return "Trop vite, le métal chauffe";
        }

        @Override
        float souris() {
            return e.x;
        }

        private float bord() {
            float z = 0;
            for (float[] p : e.piece.contour) if (Math.abs(p[0]) < 4) z = Math.max(z, p[1]);
            return z;
        }

        @Override
        Vector3f milieu() {
            return new Vector3f(0, e.epaisseur + 1, bord());
        }

        @Override
        void mord(float force) {
            if (force < 0.3F) return;
            e.son(SoundEvents.GRINDSTONE_USE, 1.7F, 0.10F * force);
            e.eclats(place * course, 1.4F, bord(), 3, LIMAILLE, 0.8F);
        }

        @Override
        void scene(Scene3D s, float t) {
            Matrix4f ou = new Matrix4f().translate(0, 0.9F, 0);
            s.pose("cale_bois", new Matrix4f());
            e.dessinerPiece(ou);
            Matrix4f m = new Matrix4f().translate(place * course, 0.9F + e.epaisseur + (tient ? 0.1F : 0.9F), bord() + 0.2F).rotateY((float) Math.toRadians(62)).rotateX((float) Math.toRadians(68)).scale(0.7F).translate(0, -4, 0);
            s.pose("lime", m);
            Vector3f main = Chantier.lieu(m, 0, 12.4F, 0);
            e.main(true, main.x, main.y, main.z);
            e.main(false, e.piece.plaque[0] + 2.6F, 0.9F + e.epaisseur + 1.2F, 1);
        }
    }
}

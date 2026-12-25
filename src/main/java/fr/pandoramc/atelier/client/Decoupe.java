package fr.pandoramc.atelier.client;

import java.util.List;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Donner sa forme à la matière : tracer le contour de l'objet, le découper, tailler un bâton, couper un tuyau, limer les bords. */
final class Decoupe {
    static final int SCIE = 0, CISEAUX = 1, CISAILLE = 2;
    private static final int SCIURE = 0xF0E2BE84, LIMAILLE = 0xFFFFD080;

    private Decoupe() {
    }

    /** Le contour de l'objet au crayon, à la craie ou à la pointe. */
    static final class Tracer extends Gestes.Suivre {
        private final boolean bois, tole;

        Tracer(Chantier e) {
            super(e, 0.85F, 28);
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
            float[] blanc = {0.93F, 0.90F, 0.80F}, trait = bois ? new float[] {0.16F, 0.13F, 0.12F} : blanc;
            // les parts déjà tracées restent sur la pièce
            if (e.faits() > 0) {
                Maille m = new Maille(Chantier.image("blanc"), false, true);
                for (int i = 0; i < Math.min(e.faits(), e.coups() - 1); i++) m.ruban(Gestes.contour(e, i, e.coups()).stream().map(p -> new Vector3f(p[0], e.epaisseur + 0.02F, p[1])).toList(), 0.2F);
                s.pose(m, new Matrix4f()).teinte(trait[0], trait[1], trait[2]).relief(0).sansOmbre();
                jeter.add(m);
            }
            ligne(s, e.epaisseur + 0.02F, 0.2F, bois ? new float[] {0.98F, 0.94F, 0.82F} : new float[] {0.80F, 0.82F, 0.84F}, trait);
            float[] p = point(fait);
            float x = tient ? p[0] : e.x, z = tient ? p[1] : e.z, leve = tient ? 0 : 1.6F;
            Matrix4f m = Chantier.outil(x, e.epaisseur + leve, z, 62, 60, 0, 0.7F);
            s.pose(bois ? "crayon" : tole ? "pointe" : "craie", m);
            Vector3f main = Chantier.lieu(m, 0, tole || bois ? 6.6F : 4F, 0);
            e.main(true, main.x, main.y, main.z);
            e.tenir(e.piece.plaque[0] + 2.6F, e.epaisseur + 1.2F, e.piece.plaque[3] - 0.8F);
            vider();
        }

        /** Les petits modèles d'une image, libérés à la suivante. */
        private final java.util.ArrayDeque<Maille> jeter = new java.util.ArrayDeque<>();

        private void vider() {
            while (jeter.size() > 2) jeter.poll().close();
        }
    }

    /** Découper en suivant le trait : les chutes tombent et la pièce a la forme de l'objet. */
    static final class Couper extends Gestes.Suivre {
        private final int outil;
        private final Maille trait = new Maille(Chantier.image("blanc"), false, true);
        private float tombe, va;

        Couper(Chantier e, int outil) {
            super(e, outil == CISEAUX ? 0.95F : 0.85F, outil == CISEAUX ? 20 : 16);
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
            if (tient) return outil == SCIE ? "Suis le trait, laisse la lame travailler" : "Avance le long du trait";
            return outil == SCIE ? "Pose la scie sur le cercle et garde le clic" : "Place les lames sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "La coupe a dévié";
        }

        @Override
        String tropVite() {
            return outil == SCIE ? "Trop vite, la lame se tord" : outil == CISEAUX ? "Trop vite, le tissu se plisse" : "Trop vite, la tôle se plie";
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
                    e.son(SoundEvents.CHAIN_BREAK, 1.6F, 0.25F);
                    e.eclats(x, e.epaisseur, z, 2, LIMAILLE, 0.7F);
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
                for (int i = 0; i < e.faits(); i++) trait.ruban(Gestes.contour(e, i, e.coups()).stream().map(p -> new Vector3f(p[0], e.epaisseur + 0.02F, p[1])).toList(), 0.3F);
                List<Vector3f> l = new java.util.ArrayList<>();
                for (float d = 0; d <= fait; d += 0.25F) l.add(new Vector3f(point(d)[0], e.epaisseur + 0.02F, point(d)[1]));
                trait.ruban(l, 0.3F);
                s.pose(trait, new Matrix4f()).teinte(0.05F, 0.035F, 0.03F).relief(0).sansOmbre();
                ligne(s, e.epaisseur + 0.03F, 0.16F, e.matiere.equals("bois") ? new float[] {0.16F, 0.13F, 0.12F} : new float[] {0.93F, 0.90F, 0.80F}, null);
            }
            float[] p = point(fait);
            boolean pose = tient || e.etat == Chantier.DECOUPE;
            float x = pose ? p[0] : e.x, z = pose ? p[1] : e.z, leve = pose ? 0 : 1.8F;
            // l'outil reste tourné vers le fond ; il se penche du côté où va le trait
            float cap = 58 + 12 * Mth.cos(p[2]);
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
            } else {
                float ouvre = tient ? 7 + 9 * (0.5F + 0.5F * Mth.sin(va * 1.6F)) : 13, k = outil == CISEAUX ? 0.74F : 0.7F;
                String nom = outil == CISEAUX ? "ciseaux" : "cisaille";
                Matrix4f m = Chantier.outil(x, e.epaisseur + leve + 0.1F, z, cap, 76, 0, k).translate(0, 5.4F, 0);
                s.pose(nom + "_a", new Matrix4f(m).rotateZ((float) Math.toRadians(ouvre)));
                s.pose(nom + "_b", new Matrix4f(m).rotateZ((float) Math.toRadians(-ouvre)));
                Vector3f main = Chantier.lieu(m, 0.4F, outil == CISEAUX ? 7.4F : 9.5F, 0);
                e.main(true, main.x, main.y + 0.3F, main.z);
            }
            float[] r = e.piece.plaque;
            e.tenir(r[0] + 2.6F, e.epaisseur + 1.2F, r[3] - 0.8F);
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

package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.atelier.Demontage;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Les étapes du démontage : dévisser, découdre, forcer ou casser l'objet, puis ranger dans la caisse ce qu'on en sort. */
final class Demonter {
    private static final int POUSSIERE = 0xFFB8A888, ECLAT = 0xFFFFD27A;

    private Demonter() {
    }

    /** Desserrer les vis : le tournevis tourne à l'envers et la vis remonte. */
    static final class Devisser extends Gestes.Tourner {
        Devisser(Chantier e) {
            super(e, 2.4F, 2.2F);
        }

        @Override
        int sens() {
            return -1;
        }

        @Override
        Vector3f centre(int i) {
            return Assemblage.place(e, i, e.coups());
        }

        @Override
        float[] vue() {
            return Assemblage.vers(centre(), 0.6F, 1, 0.74F);
        }

        @Override
        String consigne() {
            return tient ? "Tourne vers la gauche, sans forcer" : "Garde le clic et tourne vers la gauche";
        }

        @Override
        String tropVite() {
            return "Trop vite, tu abîmes la vis";
        }

        @Override
        void mord(float force) {
            e.son(SoundEvents.CHAIN_STEP, 1.3F, 0.35F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            for (int i = 0; i < e.coups(); i++) {
                // les vis sorties attendent sur le tapis
                if (i < e.faits()) s.pose("vis", new Matrix4f().translate(-13.5F + 1.4F * i, 0.35F, 6.6F + 0.5F * (i % 2)).rotateY(0.7F * i).rotateZ(1.5F).scale(0.55F));
                else if (i > e.faits()) s.pose("vis", new Matrix4f().translate(centre(i).add(0, -0.25F, 0)).rotateY(i).scale(0.55F));
            }
            if (e.faits() >= e.coups()) return;
            Vector3f c = centre();
            Matrix4f v = new Matrix4f().translate(c.x, c.y - 0.25F + 1.9F * fait, c.z).rotateX(0.14F * fait).rotateY(cumul);
            s.pose("vis", new Matrix4f(v).scale(0.55F));
            Matrix4f m = new Matrix4f(v).translate(0, 0.55F + (tient ? 0 : 0.5F), 0).scale(0.5F);
            s.pose("tournevis", m);
            Vector3f h = Chantier.lieu(m, 0, 15, 0);
            e.main(true, new Vector3f(h), new Vector3f(h.x + 14, h.y + 1, h.z + 12), (float) Math.toDegrees(0.5F * Mth.sin(cumul)));
            e.main(false, c.x - 6.5F, c.y + 1.2F, c.z + 2);
        }
    }

    /** Suivre la couture au découd-vite : les points sautent sous la lame. */
    static final class Decoudre extends Gestes.Guider {
        private final Maille points = new Maille(Chantier.image("blanc"), false, true), fente = new Maille(Chantier.image("blanc"), false, true);
        private float recul;

        Decoudre(Chantier e) {
            super(e, 0.95F, 9, 0);
        }

        /** La couture fait le tour de l'objet, un peu en dedans du bord. */
        @Override
        List<float[]> trace(int i) {
            List<float[]> l = new ArrayList<>();
            for (float[] p : Gestes.contour(e, i, e.coups())) l.add(new float[] {p[0] * 0.8F, p[1] * 0.8F});
            return l;
        }

        private float haut(float x, float z) {
            return Math.max(0.15F, e.dessus(x, z)) + 0.05F;
        }

        @Override
        float hauteur() {
            float[] p = point(fait);
            return haut(p[0], p[1]);
        }

        @Override
        String consigne() {
            return tient ? "Suis la couture, doucement" : "Pose la lame sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "Aïe, tu as déchiré l'étoffe";
        }

        @Override
        String tropVite() {
            return "Trop vite, la lame accroche";
        }

        @Override
        void mord(float x, float z) {
            e.son(SoundEvents.WOOL_BREAK, 1.8F, 0.3F);
            e.eclats(x, haut(x, z), z, 2, 0xFFEDE4D0, 0.5F);
            recul = 1;
        }

        @Override
        void animer(float dt) {
            recul = Math.max(0, recul - dt * 6);
        }

        /** Un point de fil en travers de la couture, à cette distance de son début. */
        private void point(float d, float ouvre) {
            float[] p = point(d);
            float dx = -Mth.sin(p[2]) * 0.5F, dz = Mth.cos(p[2]) * 0.5F, y = haut(p[0], p[1]) + 0.05F + ouvre;
            points.ruban(List.of(new Vector3f(p[0] - dx, y, p[1] - dz), new Vector3f(p[0] + dx + 0.15F, y, p[1] + dz)), 0.24F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            points.vider();
            fente.vider();
            for (float d = 0.4F; d < total(); d += 0.95F) if (d > fait) point(d, 0);
            List<Vector3f> l = new ArrayList<>();
            for (float d = 0; d < fait; d += 0.4F) {
                float[] p = point(d);
                l.add(new Vector3f(p[0], haut(p[0], p[1]) + 0.03F, p[1]));
            }
            if (l.size() > 1) fente.ruban(l, 0.42F);
            s.pose(points, new Matrix4f()).teinte(0.93F, 0.88F, 0.72F).relief(0).sansOmbre();
            s.pose(fente, new Matrix4f()).teinte(0.05F, 0.035F, 0.03F).relief(0).sansOmbre();
            float x = tient ? ox : e.x, z = tient ? oz : e.z, y = haut(x, z) + (tient ? 0.35F * recul : 1.6F);
            Matrix4f m = Chantier.outil(x, y, z, 58, 58, 0, 0.8F);
            s.pose("decoud_vite", m);
            Vector3f main = Chantier.lieu(m, 0, 8.6F, 0);
            e.main(true, main.x, main.y, main.z);
            e.tenir(e.piece.plaque[0] + 2.6F, 1.6F, e.piece.plaque[3] - 0.8F);
        }
    }

    /** Glisser le pied-de-biche sous le bord et peser dessus, juste assez. */
    static final class Forcer extends Gestes.Levier {
        private static final float[][] ZONES = {{0.56F, 0.80F}, {0.66F, 0.86F}, {0.50F, 0.70F}};
        private float cede, bruit;

        Forcer(Chantier e) {
            super(e);
        }

        @Override
        float[] zone(int i) {
            return ZONES[i % ZONES.length];
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand l'aiguille est dans le vert" : "Garde le clic et tire vers le bas pour peser sur la barre";
        }

        @Override
        String tropFort() {
            return "Trop fort, ça se fend";
        }

        /** Sous le bord droit de l'objet, un peu plus près du joueur à chaque fois. */
        @Override
        Vector3f centre() {
            float k = 0.5F * Math.min(e.faits(), e.coups() - 1);
            float[] mieux = e.piece.contour.get(0);
            for (float[] p : e.piece.contour) if (p[0] + k * p[1] > mieux[0] + k * mieux[1]) mieux = p;
            return new Vector3f(mieux[0], 0.35F, mieux[1]);
        }

        @Override
        void avancer(float dt) {
            super.avancer(dt);
            bruit += tient ? dt * force : 0;
            if (bruit > 0.22F) {
                bruit = 0;
                e.son(SoundEvents.CHEST_LOCKED, 0.6F + 0.4F * force, 0.12F + 0.25F * force);
            }
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            cede = Math.max(0, cede - dt * 3);
        }

        @Override
        void suivant() {
            craque();
        }

        @Override
        void finir() {
            craque();
        }

        private void craque() {
            cede = 1;
            e.choc = 0.8F;
            Vector3f c = centre();
            e.eclats(c.x, 1, c.z, 12, POUSSIERE, 1);
            e.bouffee(c.x, 1, c.z, 0x60B8A888, 8);
        }

        @Override
        void scene(Scene3D s, float t) {
            // l'objet se soulève du côté de la barre, et tremble
            float bord = e.piece.plaque[0] + 1, leve = 0.16F * Math.min(1, force) + 0.10F * cede, tremble = tient ? 0.004F * force * Mth.sin(t * 53) : 0;
            e.dessinerPiece(new Matrix4f().translate(bord, 0, 0).rotateZ(leve + tremble).translate(-bord, 0, 0));
            Vector3f c = centre();
            // le manche part vers la droite, dressé au repos, presque couché à fond
            Matrix4f m = new Matrix4f().translate(c.x - 0.7F, c.y + 0.5F * Math.min(1, force), c.z).rotateY(-0.35F).rotateZ(-(0.62F + 0.72F * Math.min(1.05F, force))).rotateY(Mth.HALF_PI).scale(0.66F);
            s.pose("pied_de_biche", m);
            Vector3f h = Chantier.lieu(m, 0, 11.5F, 0.5F);
            e.main(true, new Vector3f(h.x, h.y + 0.6F, h.z), new Vector3f(h.x + 7, h.y + 7, h.z + 18), -10);
            e.main(false, e.piece.plaque[0] + 2.5F, 1.8F, 2);
        }
    }

    /** Le marteau : l'objet s'aplatit un peu plus à chaque coup. */
    static final class Casser extends Gestes.Frapper {
        private float secousse;

        Casser(Chantier e) {
            super(e, 1);
        }

        private float plat() {
            return 1 - 0.13F * e.faits();
        }

        @Override
        Vector3f cible(int i) {
            Vector3f c = Assemblage.place(e, i * 2 % Math.max(1, e.coups() | 1), e.coups() | 1);
            c.y *= plat();
            return c;
        }

        @Override
        String consigne() {
            return tient ? "Lâche pour frapper, dans le vert" : "Vise le cercle, garde le clic pour lever le marteau";
        }

        @Override
        String aCote() {
            return "À côté, tu tapes sur la table";
        }

        @Override
        String tropFort() {
            return "Trop fort, tu écrases les pièces";
        }

        @Override
        void touche(Vector3f c, float force) {
            secousse = 1;
            e.son(SoundEvents.ANVIL_LAND, 1.5F, 0.25F * force);
            e.son(SoundEvents.ITEM_BREAK, 0.9F, 0.35F * force);
            e.eclats(c.x, c.y, c.z, 14, ECLAT, 1.1F);
            e.eclats(c.x, c.y, c.z, 8, POUSSIERE, 0.9F);
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            secousse = Math.max(0, secousse - dt * 4);
        }

        @Override
        void finir() {
            e.ecrase = plat();
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece(new Matrix4f().translate(0, 0.25F * secousse * Mth.abs(Mth.sin(t * 34)), 0).rotateY(0.03F * secousse * Mth.sin(t * 41)).scale(1, plat(), 1));
            if (e.faits() < e.coups()) Assemblage.marteau(e, s, this);
            e.tenir(e.piece.plaque[0] + 2.4F, 1.4F, 2.5F);
        }
    }

    /** Sortir une à une les pièces de l'objet ouvert et les ranger chacune dans sa case. */
    static final class Extraire extends Gestes.Poser {
        private static final float CX = -7, CAISSE = 12;
        private final List<Piece3D> pieces = new ArrayList<>();
        private final List<Integer> nombres = new ArrayList<>();
        private final float taille;

        Extraire(Chantier e) {
            super(e, CX, 0, 4.6F, 1.7F);
            Demontage.Fiche f = Demontage.fiche(e.recette.item());
            if (f != null) for (Demontage.Butin b : f.visibles()) {
                pieces.add(e.objet(b.item(), 5.2F));
                nombres.add(b.nombre());
            }
            taille = Math.min(0.8F, 13 / (e.piece.plaque[2] - e.piece.plaque[0]));
        }

        @Override
        Vector3f cible(int i) {
            return new Vector3f(CAISSE, 0.45F, e.coups() == 1 ? 0 : -4.5F + 4.5F * i);
        }

        @Override
        String consigne() {
            return porte ? "Pose-la dans la case, au centre du cercle" : "Attrape la pièce dans l'objet ouvert";
        }

        @Override
        String aCote() {
            return "La pièce tombe à côté";
        }

        @Override
        void pose(Vector3f c) {
            e.son(SoundEvents.WOOD_PLACE, 1.3F, 0.6F);
        }

        private void piece(Scene3D s, int i, Matrix4f ou) {
            if (i >= pieces.size()) return;
            pieces.get(i).objet(s, ou, null);
            // deux exemplaires ou plus : un autre à côté
            if (nombres.get(i) > 1) pieces.get(i).objet(s, new Matrix4f(ou).translate(0.9F, 0.5F, -0.8F).rotateY(0.9F), null);
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("caisse_tri", new Matrix4f().translate(CAISSE, 0, 0));
            int n = Math.min(e.faits(), e.coups());
            // l'objet se vide : il s'affaisse à chaque pièce sortie
            float k = taille * (1 - 0.1F * n), plat = e.ecrase * (1 - 0.2F * n);
            e.dessinerPiece(new Matrix4f().translate(CX, 0, 0).rotateY(0.2F).scale(k, k * plat, k));
            for (int i = 0; i < n; i++) piece(s, i, new Matrix4f().translate(cible(i)).scale(0.72F));
            if (n >= e.coups()) return;
            float dessus = e.piece.maille.max.y * k * plat;
            if (porte || descend > 0) {
                float pose = descend > 0 ? 1 - descend : 0, y = leve();
                piece(s, n, new Matrix4f().translate(vx, y, vz).scale(1 - 0.28F * pose));
                e.main(true, vx + 1.2F, y + 2.4F, vz + 1.6F);
            } else {
                piece(s, n, new Matrix4f().translate(vx, dessus * 0.75F + 0.12F * Mth.sin(t * 3), vz).rotateZ(0.25F).rotateY(0.5F));
                e.main(true, e.x + 1, dessus + 3, e.z + 1.5F);
            }
            e.main(false, CX - taille * 9, 1.4F, 3);
        }
    }
}

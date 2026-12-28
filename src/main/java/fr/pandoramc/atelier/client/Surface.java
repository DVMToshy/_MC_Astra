package fr.pandoramc.atelier.client;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Travailler toute la surface : dérouiller un ingrédient, poncer, vernir, astiquer, affûter. */
final class Surface {
    private Surface() {
    }

    /** Un bloc à poncer sur la pièce découpée. */
    static final class Poncer extends Gestes.Frotter {
        private float va;

        Poncer(Chantier e) {
            super(e, e.piece, 2.2F, 5);
            e.etat = Chantier.DECOUPE;
            e.piece.effacer();
        }

        @Override
        float hauteur() {
            return e.epaisseur;
        }

        @Override
        String consigne() {
            return tient ? "Frotte partout, jusqu'à ce que le bois soit lisse" : "Garde le clic et ponce toute la pièce";
        }

        @Override
        void frotte(float x, float z) {
            e.son(SoundEvents.BRUSH_SAND, 1.5F, 0.35F);
            if (e.hasard.nextInt(2) == 0) e.bouffee(x, e.epaisseur, z, 0x70E8CFA0, 6);
            e.eclats(x, e.epaisseur, z, 2, 0xC0E8CFA0, 0.4F);
        }

        @Override
        void use(float d) {
            va += d;
        }

        @Override
        void finir() {
            // la plaque devient l'objet, encore en bois nu
            e.piece.effacer();
            e.etat = Chantier.FORME;
        }

        @Override
        void scene(Scene3D s, float t) {
            if (e.etat == Chantier.DECOUPE) e.dessinerRugueux("rugueux");
            else e.dessinerPiece();
            float y = e.epaisseur + (1 - posee) * 1.6F;
            s.pose("ponceuse", new Matrix4f().translate(e.x, y, e.z).rotateY(0.2F * Mth.sin(va * 0.3F) - 0.3F));
            e.main(true, e.x + 0.2F, y + 2.4F, e.z + 0.3F);
            e.tenir(e.piece.plaque[0] + 2, e.epaisseur + 1.2F, 2);
        }
    }

    /** Le vernis révèle les vraies couleurs de l'objet. */
    static final class Vernir extends Gestes.Frotter {
        private float encre = 0.15F;

        Vernir(Chantier e) {
            super(e, e.piece, 2.1F, 2.4F);
            // un objet déjà monté est marqué fini : il reste à le couvrir
            e.piece.effacer();
            e.etat = Chantier.FORME;
        }

        @Override
        float[] vue() {
            return new float[] {0, 0, 0, 1};
        }

        private boolean surLePot() {
            return Math.hypot(e.x + 15.5F, e.z + 1) < 3.4F;
        }

        @Override
        boolean pret() {
            return encre > 0.02F;
        }

        @Override
        void use(float d) {
            encre -= d * 0.011F;
        }

        @Override
        String consigne() {
            return encre <= 0.05F ? "Trempe le pinceau dans le pot" : tient ? "Couvre tout l'objet" : "Garde le clic pour vernir";
        }

        @Override
        void avancer(float dt) {
            if (surLePot() && encre < 0.8F) {
                encre = 1;
                e.son(SoundEvents.HONEY_BLOCK_SLIDE, 1.4F, 0.4F);
            }
            super.avancer(dt);
        }

        @Override
        void frotte(float x, float z) {
            e.son(SoundEvents.BRUSH_GENERIC, 1.2F, 0.25F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            s.pose("pot_vernis", new Matrix4f().translate(-15.5F, 0, -1));
            float y = surLePot() ? 2.4F : e.piece.hauteur(e.x, e.z) + (1 - posee) * 1.8F;
            Matrix4f m = Chantier.outil(e.x, y, e.z, 58 + 6 * Mth.sin(e.x * 0.5F), 60, 0, 0.82F);
            s.pose("pinceau", m).teinte(1, 1 - 0.12F * encre, 1 - 0.3F * encre);
            Vector3f main = Chantier.lieu(m, 0, 9, 0);
            e.main(true, main.x, main.y, main.z);
        }

        @Override
        void reperes(net.minecraft.client.gui.GuiGraphics g, float t) {
            super.reperes(g, t);
            if (encre <= 0.05F) e.cercle(g, -15.5F, 3.4F, -1, 2.6F + 0.3F * Gestes.bat(t), 2, Geste.CRAIE, 1);
        }
    }

    /** La brosse métallique enlève la rouille d'un ingrédient. */
    static final class Derouiller extends Gestes.Frotter {
        private float va;

        Derouiller(Chantier e, String sujet) {
            super(e, e.objet(sujet, 17), 2.2F, 7);
        }

        @Override
        float[] vue() {
            return new float[] {0, 0, 0, 1};
        }

        @Override
        String consigne() {
            return tient ? "Frotte partout, la rouille s'en va" : "Garde le clic et brosse la rouille";
        }

        @Override
        void use(float d) {
            va += d;
        }

        @Override
        void frotte(float x, float z) {
            e.son(SoundEvents.BRUSH_GRAVEL, 1.3F, 0.5F);
            e.eclats(x, hauteur(), z, 4, 0xF0A0522A, 0.7F);
            if (e.hasard.nextInt(3) == 0) e.bouffee(x, hauteur(), z, 0x60A86038, 6);
        }

        @Override
        void scene(Scene3D s, float t) {
            p.objet(s, new Matrix4f(), "rouille").matiere(0.3F, 0.35F);
            Matrix4f m = Chantier.outil(e.x, p.hauteur(e.x, e.z) + 1.7F + (1 - posee) * 1.6F, e.z, 58 + 4 * Mth.sin(va), 82, 0, 0.75F).translate(0, -4, 0);
            s.pose("brosse", m);
            Vector3f main = Chantier.lieu(m, 0, 13.4F, 0);
            e.main(true, main.x, main.y, main.z);
            e.tenir(-9.5F, 2, 2.4F);
        }
    }

    /** Un chiffon et de l'huile : l'objet prend ses couleurs. */
    static final class Polir extends Gestes.Frotter {
        private float va;

        Polir(Chantier e) {
            super(e, e.piece, 2.6F, 4);
            e.piece.effacer();
            e.etat = Chantier.FORME;
        }

        @Override
        String consigne() {
            return tient ? "Frotte partout, l'objet brille" : "Garde le clic et passe le chiffon partout";
        }

        @Override
        void use(float d) {
            va += d;
        }

        @Override
        void frotte(float x, float z) {
            e.son(SoundEvents.WOOL_STEP, 1.5F, 0.5F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            float y = e.piece.hauteur(e.x, e.z) + (1 - posee) * 1.6F;
            s.pose("chiffon", new Matrix4f().translate(e.x, y, e.z).rotateY(va * 0.12F).scale(1, 1 - 0.25F * posee, 1));
            e.main(true, e.x, y + 1.5F, e.z);
        }
    }

    /** La lame sur la pierre : aller et venir, bien à plat. */
    static final class Affuter extends Gestes.VaEtVient {
        Affuter(Chantier e) {
            super(e, 5, 9);
            e.etat = Chantier.FORME;
        }

        @Override
        float[] vue() {
            return new float[] {0, 0, 0, 1};
        }

        @Override
        String consigne() {
            return "Garde le clic et fais glisser la lame sur la pierre";
        }

        @Override
        String tropChaud() {
            return "Trop vite, la lame chauffe et perd sa trempe";
        }

        @Override
        float souris() {
            return e.x;
        }

        @Override
        Vector3f milieu() {
            return new Vector3f(0, 2.4F, 0);
        }

        @Override
        void mord(float force) {
            if (force < 0.3F) return;
            e.son(SoundEvents.GRINDSTONE_USE, 1.6F, 0.14F * force);
            e.eclats(place * 2, 2.4F, 0.6F, 4, 0xFFFFD890, 1);
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("pierre", new Matrix4f());
            float y = 2.1F + (tient ? 0 : 0.7F);
            Matrix4f ou = new Matrix4f().translate(place * course, y, 0.4F).rotateY(0.35F).rotateX(0.16F).scale(0.9F);
            // le fil brille de plus en plus
            e.piece.objet(s, ou, null).matiere(0.25F + 0.4F * fait, 0.2F * fait);
            Vector3f a = Chantier.lieu(ou, e.piece.plaque[0] * 0.72F, 1.6F, 0.6F), b = Chantier.lieu(ou, e.piece.plaque[2] * 0.72F, 1.6F, 0.6F);
            e.main(false, a.x, a.y, a.z);
            e.main(true, b.x, b.y, b.z);
        }
    }
}

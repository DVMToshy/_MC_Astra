package fr.pandoramc.atelier.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** La forge : attiser le feu, chauffer le métal, le battre sur l'enclume jusqu'à la forme de l'objet, le tremper et le brosser. */
final class Forgeron {
    private Forgeron() {
    }

    /** Bouts de tenailles fermés sur le bord droit du métal ; la main droite au bout des branches. */
    private static void tenailles(Chantier e, Scene3D s, Matrix4f ou, float x, float y, float z) {
        Vector3f p = Chantier.lieu(ou, x, y, z);
        Matrix4f m = Chantier.outil(p.x - 0.7F, p.y, p.z, 66, 80, 0, 0.72F);
        for (int i = -1; i <= 1; i += 2) s.pose(i < 0 ? "tenaille_a" : "tenaille_b", new Matrix4f(m).translate(0, 5, 0).rotateZ(0.07F * i).translate(0, -5, 0));
        Vector3f h = Chantier.lieu(m, 0, 19, 0);
        e.main(true, h.x, h.y + 0.3F, h.z);
    }

    /** Le lit de braises et ses flammes ; {@code feu} de 0 (il couve) à 1. */
    private static void brasier(Scene3D s, float feu, float t) {
        float k = 0.10F + 0.62F * feu + 0.03F * Mth.sin(t * 9) + 0.02F * Mth.sin(t * 23);
        s.pose("braises", new Matrix4f()).teinte(k * 1.05F, k * (0.62F + 0.3F * feu), k * (0.4F + 0.4F * feu)).relief(0.2F).sansOmbre();
        s.pose("charbons", new Matrix4f());
        s.feu.set(0, 3.2F, 0.5F, 0.35F + 2.6F * feu * (1 + 0.06F * Mth.sin(t * 13)));
        s.lampeCouleur.w = 1.5F;
        int n = (int) (22 * feu);
        for (int i = 0; i < n; i++) {
            // chaque flamme naît, monte et s'éteint à son tour
            float vie = (t * (1.3F + 0.23F * (i % 5)) + i * 0.37F) % 1, a = i * 2.39996F, r = 0.95F * Mth.sqrt((i + 0.5F) / 22);
            float x = 10.5F * r * Mth.cos(a), z = 5.6F * r * Mth.sin(a), g = Mth.sin(vie * Mth.PI);
            s.pose("langue", new Matrix4f().translate(x, -0.6F + 1.8F * vie, z).rotateY(i).rotateZ(0.16F * Mth.sin(t * 5 + i)).scale(0.9F + 0.8F * g, (1.8F + 5.2F * feu) * g + 0.05F, 0.9F + 0.8F * g)).verre(0.62F).relief(0);
        }
    }

    /** Le soufflet : chaque pression envoie l'air qu'il a eu le temps d'aspirer. */
    static final class Souffler extends Tache {
        private static final float DUREE = 3, BAS = 0.60F, HAUT = 0.88F;
        /** Ouverture du soufflet, chaleur du foyer, temps passé dans le vert. */
        float ouvert = 1, valeur = 0.12F, fait;

        Souffler(Chantier e) {
            super(e);
        }

        @Override
        String decor() {
            return "forge_foyer";
        }

        @Override
        String consigne() {
            return valeur < BAS ? "Appuie pour souffler, lâche pour reprendre de l'air" : "Garde le feu dans le vert";
        }

        @Override
        float[] vue() {
            return new float[] {2.5F, 0, 0.5F, 1};
        }

        @Override
        void animer(float dt) {
            if (!tient) ouvert = Math.min(1, ouvert + dt * 1.7F);
        }

        @Override
        void presser() {
            tient = true;
            if (ouvert > 0.3F) e.son(SoundEvents.FIRECHARGE_USE, 0.7F, 0.10F + 0.12F * ouvert);
        }

        @Override
        void avancer(float dt) {
            valeur = Math.max(0.05F, valeur - dt * 0.085F);
            if (tient && ouvert > 0) {
                float d = Math.min(ouvert, dt * 3.4F);
                ouvert -= d;
                valeur += d * 0.21F;
                for (int i = 0; i < 2; i++) e.eclats(e.hasard.nextInt(17) - 8, 0.4F, e.hasard.nextInt(9) - 4, 1, 0xFFFFB040, 1.2F);
            }
            if (valeur >= BAS && valeur <= HAUT) fait += dt / DUREE;
            if (valeur > 1) {
                valeur = 0.66F;
                rate("Trop d'air, le charbon s'envole");
            } else if (fait >= 1) {
                fait = 1;
                tient = false;
                e.reussi(0, 0, 0);
            }
        }

        @Override
        void finir() {
            e.feu = valeur;
        }

        @Override
        void scene(Scene3D s, float t) {
            brasier(s, valeur, t);
            Matrix4f ou = new Matrix4f().translate(11.4F, 0.35F, 4.6F).rotateY(-0.42F).scale(0.78F);
            float a = 0.10F + 0.42F * Gestes.doux(ouvert);
            s.pose("soufflet_bas", ou);
            s.pose("soufflet_peau", new Matrix4f(ou).translate(0, 0.7F, 0).scale(1, (float) Math.tan(a), 1));
            Matrix4f haut = new Matrix4f(ou).translate(0, 0.8F, 0).rotateZ(a);
            s.pose("soufflet_haut", haut);
            Vector3f h = Chantier.lieu(haut, 15.4F, 1.9F, 0), b = Chantier.lieu(ou, 6.5F, 1.2F, 5.6F);
            e.main(true, h.x, h.y, h.z);
            e.main(false, b.x - 1, b.y, b.z);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            e.halo(g, 0, 0, 0, 13, 0xFF8020, 0.22F + 0.4F * valeur);
            ForgeScene.jauge(g, valeur, BAS, HAUT, true, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), fait, 0xFFE8DCC0);
        }
    }

    /** Le métal dans les braises : le garder au cœur du feu, le sortir à la bonne couleur. */
    static final class Rougir extends Gestes.Viser {
        private final float depart;

        Rougir(Chantier e, float depart) {
            super(e, 0.2F, 3);
            this.depart = depart;
            dose = depart;
        }

        @Override
        String decor() {
            return "forge_foyer";
        }

        @Override
        float[] zone(int i) {
            return new float[] {0.70F, 0.86F};
        }

        @Override
        Vector3f cible(int i) {
            return new Vector3f(0, 0.9F, 0);
        }

        @Override
        float[] vue() {
            return new float[] {1, 0, 0, 0.88F};
        }

        @Override
        String consigne() {
            return tient ? dose < zone()[0] ? "Attends que le métal devienne jaune" : "Lâche pour le sortir du feu" : "Mets le métal au milieu des braises et garde le clic";
        }

        @Override
        String aCote() {
            return "Il fait trop froid ici, vise le milieu du feu";
        }

        @Override
        String tropPlein() {
            return "Trop chaud, le métal brûle";
        }

        @Override
        void avancer(float dt) {
            super.avancer(dt);
            if (!tient && coule == 0) dose = Math.max(depart * 0.6F, dose - dt * 0.02F);
        }

        @Override
        void tombe(float force) {
            if (e.hasard.nextInt(5) == 0) e.eclats(e.x + e.hasard.nextInt(9) - 4, 1, e.z, 1, 0xFFFFC060, 1.1F);
            if (e.hasard.nextInt(16) == 0) e.son(SoundEvents.CAMPFIRE_CRACKLE, 1, 0.5F);
        }

        @Override
        void finir() {
            e.chaleur = dose;
        }

        @Override
        void scene(Scene3D s, float t) {
            brasier(s, 0.62F + 0.2F * coule, t);
            float k = Gestes.doux(coule), y = Mth.lerp(k, 3.4F, 0.1F);
            Matrix4f ou = new Matrix4f().translate(Mth.clamp(e.x, -7, 9), y, Mth.clamp(e.z, -5, 6)).rotateZ(0.03F * Mth.sin(t * 2)).rotateY(-0.12F);
            e.metal().poser(s, ou, dose);
            float[] b = e.metal().bout();
            tenailles(e, s, ou, b[0], 0.7F, b[1]);
            e.main(false, -17, 2, 8);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            super.reperes(g, t);
            e.halo(g, 0, 0, 0, 13, 0xFF8020, 0.5F);
            float[] c = Metal.couleur(dose);
            if (dose > 0.4F) e.halo(g, e.x, 1, e.z, 7, 0xFF000000 | (int) (255 * Math.min(1, c[0])) << 16 | (int) (200 * Math.min(1, c[1])) << 8 | 40, 0.5F * dose);
        }
    }

    /** Sur l'enclume : de gros coups qui étirent le lingot, puis des coups précis qui l'aplanissent. */
    static final class Battre extends Gestes.Frapper {
        private final boolean fin;
        private float secousse;

        Battre(Chantier e, boolean fin) {
            super(e, 1);
            this.fin = fin;
            e.metal().frapper(0, 0, fin ? 1 : 0);
        }

        @Override
        String decor() {
            return "forge_enclume";
        }

        private float avancee(int faits) {
            return (fin ? 1 : 0) + faits / (float) e.coups();
        }

        @Override
        Vector3f cible(int i) {
            // d'un bout à l'autre, en alternant les côtés
            float w = fin ? e.piece.plaque[2] - 2.2F : 4.4F + 3F * i / e.coups(), k = e.coups() < 2 ? 0 : i / (e.coups() - 1F) * 2 - 1;
            float[] p = fin ? e.piece.point(i, e.coups()) : new float[] {i % 2 == 0 ? -w * Math.abs(k) : w * Math.abs(k), 0};
            p = e.metal().sur(p[0], p[1]);
            return new Vector3f(p[0], e.metal().hauteur(p[0], p[1]), p[1]);
        }

        @Override
        float[] vue() {
            return new float[] {1, 0, 0, 0.9F};
        }

        @Override
        float rayon() {
            return fin ? 1.3F : 1.8F;
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand l'élan est dans le vert" : fin ? "Vise bien, la forme se finit coup par coup" : "Vise le cercle et garde le clic pour lever le marteau";
        }

        @Override
        String aCote() {
            return "Le marteau tombe à côté";
        }

        @Override
        String tropFort() {
            return "Trop fort, le métal se fend";
        }

        @Override
        void touche(Vector3f c, float force) {
            e.son(SoundEvents.ANVIL_LAND, fin ? 1.5F : 1.1F, 0.35F);
            e.eclats(c.x, c.y, c.z, 26, 0xFFFFD070, 1.5F);
            e.eclats(c.x, c.y, c.z, 8, 0xFFFF7A20, 1);
            secousse = 1;
            if (force >= 0.45F) e.metal().frapper(c.x, c.z, avancee(e.faits() + 1));
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            secousse = Math.max(0, secousse - dt * 5);
            e.chaleur = Math.max(0.52F, e.chaleur - dt * 0.006F);
        }

        @Override
        void scene(Scene3D s, float t) {
            Matrix4f ou = new Matrix4f().translate(0, 0.02F + 0.25F * secousse * Math.abs(Mth.sin(secousse * 9)), 0);
            float c = e.chaleur + 0.08F * secousse;
            e.metal().poser(s, ou, c);
            s.feu.set(0, 2.4F, 0.4F, 0.9F + 1.6F * secousse);
            s.lampeCouleur.w = 2;
            float y = chute > 0 || elan > 0 ? 0 : 1.6F, a = 72 * Math.min(1.05F, elan);
            Matrix4f m = new Matrix4f().translate(tx, cible().y + y + 0.05F, tz).rotateY(0.45F).translate(0, 0, 10).rotateX((float) Math.toRadians(a)).translate(0, 3 * Math.min(1, elan), -10);
            s.pose("masse_forge", new Matrix4f(m).scale(0.78F));
            Vector3f h = Chantier.lieu(m, 0, 2.8F, 11.4F);
            e.main(true, new Vector3f(h), new Vector3f(h.x + 5, h.y + 2 + 6 * elan, h.z + 20), -10);
            // les tenailles dans la main gauche
            float[] b = e.metal().bout();
            Vector3f p = new Vector3f(-b[0] + 0.8F, 0.5F, -b[1]);
            Matrix4f q = Chantier.outil(p.x, p.y + 0.02F, p.z, -66, 82, 0, 0.72F);
            for (int i = -1; i <= 1; i += 2) s.pose(i < 0 ? "tenaille_a" : "tenaille_b", new Matrix4f(q).translate(0, 5, 0).rotateZ(0.07F * i).translate(0, -5, 0));
            Vector3f g = Chantier.lieu(q, 0, 17, 0);
            e.main(false, g.x, g.y + 0.3F, g.z);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            e.halo(g, 0, 0.6F, 0, 9, 0xFF7A20, 0.35F * e.chaleur + 0.3F * secousse);
            super.reperes(g, t);
        }
    }

    /** La cuve : descendre doucement, puis remuer jusqu'à ce que le métal soit froid. */
    static final class Tremper extends Tache {
        private static final int N = 26, M = 14;
        private static final float EAU = -1.6F, FOND = -4.6F, HAUT = 5.4F, LX = 16, LZ = 8.6F;
        private final Maille eau = new Maille(Chantier.image("blanc"), false, true);
        private final float[] vague = new float[N * M], elan = new float[N * M];
        /** Enfoncement (0 à 1), vapeur (1 : ça fend), place et vitesse sous l'eau. */
        float plonge, vapeur;
        private float x, z, vite, bruit;

        Tremper(Chantier e) {
            super(e);
            e.chaleur = Math.max(e.chaleur, 0.62F);
        }

        @Override
        String decor() {
            return "forge_cuve";
        }

        @Override
        float[] vue() {
            return new float[] {0, -1, 0, 0.94F};
        }

        @Override
        String consigne() {
            return plonge < 1 ? tient ? "Doucement : lâche si la vapeur monte" : "Garde le clic pour plonger le métal" : "Remue la souris pour refroidir le métal";
        }

        private void pousser(float px, float pz, float force) {
            int i = Mth.clamp((int) ((px / LX + 1) / 2 * N), 1, N - 2), j = Mth.clamp((int) ((pz / LZ + 1) / 2 * M), 1, M - 2);
            elan[j * N + i] += force;
        }

        @Override
        void animer(float dt) {
            float ax = x, az = z;
            x = Mth.lerp(Math.min(1, dt * 7), x, Mth.clamp(e.x, -5, 5));
            z = Mth.lerp(Math.min(1, dt * 7), z, Mth.clamp(e.z, -3, 3));
            float v = dt > 0 ? (float) Math.hypot(x - ax, z - az) / dt : 0;
            vite = Mth.lerp(Math.min(1, dt * 6), vite, v);
            if (plonge > 0.3F) for (int k = -2; k <= 2; k++) pousser(x + k * 3, z, (vite * 0.10F + vapeur * 1.4F * (e.hasard.nextFloat() - 0.5F)) * dt * 60 * 0.3F);
            for (int pas = 0; pas < 2; pas++) {
                for (int j = 0; j < M; j++) for (int i = 0; i < N; i++) {
                    int k = j * N + i;
                    float m = vague[j * N + Math.max(0, i - 1)] + vague[j * N + Math.min(N - 1, i + 1)] + vague[Math.max(0, j - 1) * N + i] + vague[Math.min(M - 1, j + 1) * N + i] - 4 * vague[k];
                    elan[k] = (elan[k] + m * dt * 34 - vague[k] * dt * 3) * (1 - Math.min(0.5F, dt * 1.1F));
                }
                for (int k = 0; k < N * M; k++) vague[k] = Mth.clamp(vague[k] + elan[k] * dt * 1.5F, -0.8F, 0.8F);
            }
        }

        @Override
        void avancer(float dt) {
            float chaud = e.chaleur;
            if (plonge < 1) {
                boolean touche = Mth.lerp(plonge, HAUT, FOND) < EAU + 1;
                if (tient) {
                    plonge = Math.min(1, plonge + dt * (touche ? 0.36F : 0.75F));
                    if (touche) vapeur += dt * 0.72F;
                } else vapeur = Math.max(0, vapeur - dt * 0.75F);
                if (touche) e.chaleur = Math.max(0.3F, chaud - dt * 0.10F);
                if (plonge >= 1) tient = false;
            } else {
                vapeur = Math.max(0, vapeur - dt * 0.4F);
                e.chaleur = Math.max(0, chaud - dt * (0.03F + 0.022F * Math.min(12, vite)));
            }
            boolean dedans = Mth.lerp(plonge, HAUT, FOND) < EAU + 0.6F;
            if (dedans && chaud > 0.05F) {
                if ((bruit += dt * (3 + 9 * vapeur)) > 1) {
                    bruit = 0;
                    e.son(SoundEvents.FIRE_EXTINGUISH, 1.4F, 0.10F + 0.14F * vapeur);
                }
                int n = e.hasard.nextFloat() < dt * (14 + 60 * vapeur + 20 * chaud) ? 2 : 0;
                for (int i = 0; i < n; i++) e.bouffee(x + (e.hasard.nextFloat() - 0.5F) * 16, EAU + 0.5F, z + (e.hasard.nextFloat() - 0.5F) * 6, 0x74E8F0F2, 12 + 12 * e.hasard.nextFloat());
            }
            if (vapeur >= 1) {
                vapeur = 0.4F;
                plonge = Math.max(0.35F, plonge - 0.3F);
                rate("Trop vite, le métal se fend");
            } else if (plonge >= 1 && e.chaleur <= 0.02F) {
                e.chaleur = 0;
                e.reussi(x, EAU, z);
            }
        }

        @Override
        void finir() {
            e.etat = Chantier.FORME;
            e.froid = true;
        }

        @Override
        void scene(Scene3D s, float t) {
            float y = Mth.lerp(Gestes.doux(plonge), HAUT, FOND);
            if (e.faits() >= e.coups()) y = HAUT - 1;
            Matrix4f ou = new Matrix4f().translate(x, y, z).rotateZ(-0.05F).rotateY(-0.1F);
            e.metal().poser(s, ou, e.chaleur);
            float[] b = e.metal().bout();
            tenailles(e, s, ou, b[0], 0.5F, b[1]);
            e.main(false, -18, 2.4F, 8.5F);
            s.feu.set(x, y + 2, z, 1.3F * e.chaleur);
            surface();
            s.pose(eau, new Matrix4f()).verre(0.52F).teinte(0.13F, 0.30F, 0.33F).matiere(0.95F, 0).relief(0);
        }

        /** L'eau en carreaux, un par vaguelette. */
        private void surface() {
            eau.vider();
            float a = 2 * LX / N, b = 2 * LZ / M;
            for (int j = 0; j < M; j++) for (int i = 0; i < N; i++) {
                float h = EAU + vague[j * N + i], px = -LX + i * a, pz = -LZ + j * b;
                float dx = vague[j * N + Math.min(N - 1, i + 1)] - vague[j * N + Math.max(0, i - 1)], dz = vague[Math.min(M - 1, j + 1) * N + i] - vague[Math.max(0, j - 1) * N + i];
                float d = EAU + vague[j * N + Math.min(N - 1, i + 1)], c = EAU + vague[Math.min(M - 1, j + 1) * N + i], f = EAU + vague[Math.min(M - 1, j + 1) * N + Math.min(N - 1, i + 1)];
                eau.face(new Vector3f(px, h, pz), new Vector3f(px + a, d, pz), new Vector3f(px + a, f, pz + b), new Vector3f(px, c, pz + b), new Vector3f(-dx * 1.5F, 1, -dz * 1.5F).normalize(), new float[] {0, 0, 1, 1});
            }
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            if (plonge < 1) ForgeScene.jauge(g, vapeur, 0, 0.8F, false, t);
            else ForgeScene.cadran(g, 376, 62, e.icone(), 1 - Math.min(1, e.chaleur / 0.4F), 0xFFE8DCC0);
        }
    }

    /** La brosse enlève la calamine noire : l'objet apparaît. */
    static final class Brosser extends Gestes.Frotter {
        private float va;

        Brosser(Chantier e) {
            super(e, e.piece, 2.3F, 6);
            e.etat = Chantier.FORME;
        }

        @Override
        String decor() {
            return "forge_enclume";
        }

        @Override
        String consigne() {
            return tient ? "Frotte partout, la croûte noire s'en va" : "Garde le clic et brosse le métal";
        }

        @Override
        void use(float d) {
            va += d;
        }

        @Override
        void frotte(float x, float z) {
            e.son(SoundEvents.BRUSH_GRAVEL, 1.4F, 0.5F);
            e.eclats(x, hauteur(), z, 4, 0xF02A2E34, 0.7F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            Matrix4f m = Chantier.outil(e.x, p.hauteur(e.x, e.z) + 1.7F + (1 - posee) * 1.6F, e.z, 58 + 4 * Mth.sin(va), 82, 180, 0.75F).translate(0, -4, 0);
            s.pose("brosse", m);
            Vector3f main = Chantier.lieu(m, 0, 13.4F, 0);
            e.main(true, main.x, main.y, main.z);
            e.tenir(e.piece.plaque[0] + 1.6F, 1.8F, 2);
        }
    }
}

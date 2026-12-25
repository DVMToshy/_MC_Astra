package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.atelier.Etapes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** La table de pharmacie : peser, broyer, verser les vraies bouteilles, chauffer, filtrer, puis mettre en cachets ou en flacon. */
final class Preparation {
    private Preparation() {
    }

    // ---- ce qu'il y a dans le mélange ----

    /** La couleur moyenne de ces ingrédients, un peu ravivée. */
    private static float[] melange(List<String> ids, float[] vide) {
        if (ids.isEmpty()) return vide;
        float[] c = new float[3];
        for (String id : ids) for (int i = 0; i < 3; i++) c[i] += Piece3D.couleur(AtelierScreen.icone(id))[i] / ids.size();
        return c;
    }

    private static float[] mele(float[] a, float[] b, float k) {
        return new float[] {Mth.lerp(k, a[0], b[0]), Mth.lerp(k, a[1], b[1]), Mth.lerp(k, a[2], b[2])};
    }

    private static final float[] EAU = {0.62F, 0.78F, 0.80F};

    /** La couleur de la préparation finie. */
    private static float[] teinte(Chantier e) {
        List<String> l = new ArrayList<>(Etapes.liquides(e.recette));
        l.addAll(Etapes.plantes(e.recette));
        return melange(l, mele(melange(Etapes.poudres(e.recette), EAU), EAU, 0.4F));
    }

    /** Un bécher rempli à {@code niveau} (0 à 1), posé ici. */
    private static void becher(Scene3D s, Matrix4f ou, float niveau, float[] c) {
        if (niveau > 0.01F) s.pose("liquide", new Matrix4f(ou).translate(0, 0.26F, 0).scale(2.8F, 5.9F * niveau, 2.8F)).verre(0.82F).teinte(c[0], c[1], c[2]).matiere(0.8F, 0).relief(0);
        s.pose("becher", ou).verre(0.13F).matiere(0.95F, 0).relief(0);
        s.pose("becher_traits", ou).sansOmbre();
    }

    private static float surface(float niveau) {
        return 0.26F + 5.9F * niveau;
    }

    /** Un filet de liquide qui tombe tout droit, plus fin vers le bas. */
    private static void filet(Scene3D s, Maille m, Vector3f de, float bas, float force, float[] c, float t) {
        if (force < 0.03F) return;
        List<Vector3f> l = new ArrayList<>();
        int n = 10;
        float h = de.y - bas;
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            l.add(new Vector3f(de.x - 0.5F * (1 - (1 - u) * (1 - u)) * Math.signum(de.x) + 0.04F * Mth.sin(t * 30 + i), de.y - h * u * u, de.z));
        }
        s.pose(m.tube(l, 0.10F + 0.16F * force, 1), new Matrix4f()).verre(0.85F).teinte(c[0], c[1], c[2]).matiere(0.9F, 0).relief(0);
    }

    private static Maille jet() {
        return new Maille(Chantier.image("blanc"), false, true);
    }

    // ---- étapes ----

    /** La poudre tombe sur le plateau jusqu'à l'équilibre avec le poids. */
    static final class Peser extends Gestes.Viser {
        private static final float BRAS = 6.2F, PIVOT = 5.6F;
        private final float[] c;
        private float penche = -9;

        Peser(Chantier e, String sujet) {
            super(e, 0.34F, 2.3F);
            c = Piece3D.couleur(AtelierScreen.icone(sujet));
        }

        @Override
        Vector3f cible(int i) {
            return new Vector3f(BRAS, PIVOT + 1.6F, 0);
        }

        @Override
        float[] zone(int i) {
            return i % 2 == 0 ? new float[] {0.56F, 0.74F} : new float[] {0.68F, 0.84F};
        }

        @Override
        float[] vue() {
            return new float[] {1, 3, 0, 0.92F};
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand la balance est à l'équilibre" : "Au-dessus du plateau de droite, garde le clic pour verser";
        }

        @Override
        String aCote() {
            return "La poudre tombe à côté";
        }

        @Override
        String tropPlein() {
            return "Trop de poudre, on recommence";
        }

        @Override
        void tombe(float force) {
            if (e.hasard.nextInt(5) == 0) e.son(SoundEvents.SAND_STEP, 1.8F, 0.25F * force);
        }

        @Override
        void animer(float dt) {
            float[] z = zone();
            float but = e.faits() >= e.coups() ? 0 : Mth.clamp((dose - (z[0] + z[1]) / 2) * 24, -9, 6);
            penche = Mth.lerp(Math.min(1, dt * 5), penche, but);
        }

        private Vector3f plateau(float x) {
            float a = (float) Math.toRadians(-penche);
            return new Vector3f(x * Mth.cos(a), PIVOT + 0.7F + x * Mth.sin(a), 0);
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("balance", new Matrix4f());
            s.pose("fleau", new Matrix4f().translate(0, PIVOT, 0).rotateZ((float) Math.toRadians(-penche)));
            Vector3f g = plateau(-BRAS), d = plateau(BRAS);
            s.pose("coupelle", new Matrix4f().translate(g));
            s.pose("coupelle", new Matrix4f().translate(d));
            s.pose("poids", new Matrix4f().translate(g.x, g.y + 0.18F, g.z).scale(e.faits() % 2 == 0 ? 0.9F : 1.15F));
            float q = e.faits() >= e.coups() ? 0.8F : dose;
            if (q > 0.01F) s.pose("tas", new Matrix4f().translate(d.x, d.y + 0.16F, d.z).scale(0.7F + 1.3F * (float) Math.sqrt(q), 0.2F + 1.3F * q, 0.7F + 1.3F * (float) Math.sqrt(q))).teinte(c[0], c[1], c[2]);
            // la réserve de poudre, à droite
            s.pose("mortier", new Matrix4f().translate(15.5F, 0, 1).scale(0.55F));
            s.pose("tas", new Matrix4f().translate(15.5F, 1.3F, 1).scale(2.1F, 1.2F, 2.1F)).teinte(c[0], c[1], c[2]);
            if (e.faits() >= e.coups()) return;
            float y = d.y + 2.6F;
            Matrix4f m = Chantier.outil(e.x, y, e.z, 74, 80 - 12 * coule + 2 * Mth.sin(t * 40) * coule, 0, 0.9F);
            s.pose("spatule", m);
            s.pose("tas", new Matrix4f(m).translate(0, 1.5F, 0.08F).rotateX(-1.45F).scale(0.6F, 0.5F * (1 - 0.7F * coule), 1.1F)).teinte(c[0], c[1], c[2]);
            if (coule > 0.05F) for (int i = 0; i < 9; i++) {
                float k = (t * 2.4F + i / 9F) % 1;
                s.pose("tas", new Matrix4f().translate(e.x + 0.35F * Mth.sin(i * 5 + t * 9), Mth.lerp(k * k, y, d.y + 0.3F), e.z + 0.35F * Mth.cos(i * 3)).scale(0.13F, 0.18F, 0.13F)).teinte(c[0], c[1], c[2]).sansOmbre();
            }
            Vector3f h = Chantier.lieu(m, 0, 9.5F, 0);
            e.main(true, h.x, h.y, h.z);
            e.main(false, -10.5F, 1.6F, 4);
        }
    }

    /** Écraser les morceaux de l'ingrédient au fond du mortier jusqu'à une poudre fine. */
    static final class Broyer extends Gestes.Tourner {
        private final Piece3D morceau;
        private final float[] c;

        Broyer(Chantier e, String sujet) {
            super(e, 8, 2.3F);
            morceau = e.objet(sujet, 6);
            c = Piece3D.couleur(AtelierScreen.icone(sujet));
        }

        @Override
        Vector3f centre(int i) {
            return new Vector3f(0, 4.6F, 0);
        }

        @Override
        float[] vue() {
            return new float[] {0, 3.4F, 0, 0.72F};
        }

        @Override
        String consigne() {
            return tient ? "Tourne en rond, sans faire sauter les morceaux" : "Garde le clic et écrase en tournant";
        }

        @Override
        String tropVite() {
            return "Trop vite, ça saute du mortier";
        }

        @Override
        void mord(float force) {
            e.son(SoundEvents.GRINDSTONE_USE, 1.7F, 0.07F);
            e.son(SoundEvents.GRAVEL_STEP, 1.5F, 0.25F * (1 - fait));
            if (e.hasard.nextInt(3) == 0) e.bouffee(0, 3, 0, 0x50000000 | (int) (c[0] * 255) << 16 | (int) (c[1] * 255) << 8 | (int) (c[2] * 255), 6);
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("mortier", new Matrix4f());
            // les morceaux rapetissent, la poudre monte
            for (int i = 0; i < 5; i++) {
                float a = i * 2.4F + 0.35F * cumul * (0.4F + 0.12F * i), r = 1.1F + 0.42F * i % 1.7F, k = Mth.clamp(1.1F - fait * (1 + 0.12F * i), 0, 1);
                if (k > 0.05F) morceau.objet(s, new Matrix4f().translate(r * Mth.cos(a), 1.5F + 0.35F * (i % 2) + 0.25F * fait, r * Mth.sin(a)).rotateY(a * 2).rotateX(0.4F * i).scale(0.30F + 0.5F * k), null);
            }
            if (fait > 0.02F) s.pose("tas", new Matrix4f().translate(0, 1.15F, 0).rotateY(cumul * 0.2F).scale(1.6F + 1.5F * fait, 0.4F + 1.0F * fait, 1.6F + 1.5F * fait)).teinte(c[0], c[1], c[2]);
            float x = 1.7F * Mth.cos(angle), z = 1.7F * Mth.sin(angle);
            Vector3f bas = new Vector3f(x, 1.6F + 0.5F * fait + (tient ? 0 : 1.2F), z), haut = new Vector3f(x * 0.4F + 3.6F, 12, z * 0.4F + 4.2F), d = new Vector3f(haut).sub(bas).normalize();
            Matrix4f m = new Matrix4f().translate(bas).rotate(new org.joml.Quaternionf().rotationTo(new Vector3f(0, 1, 0), d)).scale(0.95F);
            s.pose("pilon3", m);
            Vector3f h = Chantier.lieu(m, 0, 8.6F, 0);
            e.main(true, h.x, h.y, h.z);
            e.main(false, -5.6F, 3.4F, 1.6F);
        }
    }

    /** Chaque bouteille de la recette se penche au-dessus du bécher ; on s'arrête au trait. */
    static final class Verser extends Gestes.Doser {
        private final List<String> liquides;
        private final Piece3D[] bouteilles;
        private final float[][] couleurs;
        private final Maille jet = jet();
        private final int n;
        private float penche, avant;

        Verser(Chantier e) {
            super(e, 0.36F);
            liquides = Etapes.liquides(e.recette);
            n = e.coups();
            bouteilles = new Piece3D[n];
            couleurs = new float[n][];
            for (int i = 0; i < n; i++) {
                String id = liquides.isEmpty() ? "minecraft:potion" : liquides.get(i % liquides.size());
                bouteilles[i] = e.objet(id, 17);
                couleurs[i] = Piece3D.couleur(AtelierScreen.icone(id));
            }
        }

        private int rang() {
            return Math.min(e.faits(), n - 1);
        }

        /** Hauteur du bon trait, dans le bécher. */
        private float trait(int i) {
            return (i + 1) * 0.84F / n;
        }

        @Override
        float[] zone(int i) {
            return new float[] {0.68F, 0.86F};
        }

        private float niveau() {
            if (e.faits() >= n) return trait(n - 1);
            float bas = e.faits() == 0 ? 0 : trait(e.faits() - 1);
            return bas + (trait(e.faits()) - bas) * dose / 0.77F;
        }

        @Override
        void suivant() {
            super.suivant();
            avant = 1;
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand le liquide arrive au trait" : "Garde le clic pour pencher la bouteille";
        }

        @Override
        String tropPlein() {
            return "Trop versé, le mélange est raté";
        }

        @Override
        Vector3f centre() {
            return new Vector3f(0, surface(niveau()), 0);
        }

        @Override
        float[] vue() {
            return new float[] {0.8F, 4, 0, 0.88F};
        }

        @Override
        void tombe(float force) {
            if (e.hasard.nextInt(6) == 0) e.son(SoundEvents.BOTTLE_FILL, 0.8F + 0.8F * dose, 0.3F * force);
        }

        @Override
        void animer(float dt) {
            penche = Mth.lerp(Math.min(1, dt * 9), penche, tient || coule > 0.05F ? 1 : 0);
            avant = Math.max(0, avant - dt * 2);
        }

        private float[] melange() {
            float[] c = couleurs[0];
            for (int i = 1; i <= rang(); i++) c = mele(c, couleurs[i], (i < e.faits() ? 1 : Math.min(1, dose)) / (i + 1F));
            return c;
        }

        @Override
        void scene(Scene3D s, float t) {
            // les bouteilles qui attendent
            for (int i = rang() + 1; i < n; i++) bouteilles[i].objet(s, new Matrix4f().translate(10 + 5 * (i - rang()), 0, -4), null);
            for (int i = 0; i < e.faits() && i < n; i++) bouteilles[i].objet(s, new Matrix4f().translate(-10 - 5 * i, 0, -4), null);
            float niveau = niveau();
            if (e.faits() < n) {
                Piece3D b = bouteilles[rang()];
                float k = Gestes.doux(1 - avant), a = Mth.lerp(penche, 0.35F, 1.62F + 0.35F * dose), h = b.maille.max.y;
                Vector3f bec = new Vector3f(Mth.lerp(k, 12, 2.3F), Mth.lerp(k, 8, 9.2F), 0.3F);
                Matrix4f m = new Matrix4f().translate(bec).rotateZ(a).translate(0, -h, 0);
                filet(s, jet, new Vector3f(bec.x - 0.3F, bec.y, bec.z), surface(niveau), coule * penche, couleurs[rang()], t);
                b.objet(s, m, null);
                Vector3f p = Chantier.lieu(m, 0.6F, h * 0.42F, 1);
                e.main(true, new Vector3f(p.x, p.y, p.z + 0.8F), new Vector3f(p.x + 9, p.y - 1, p.z + 20), 0);
            }
            becher(s, new Matrix4f(), niveau, melange());
            // le trait à atteindre
            if (e.faits() < n) s.pose("liquide", new Matrix4f().translate(0, surface(trait(e.faits())) - 0.05F, 0).scale(3.06F, 0.1F, 3.06F)).verre(0.5F).teinte(0.35F, 0.95F, 0.45F).lueur(0.3F, 0.9F, 0.4F, 0.25F).relief(0);
            e.main(false, -4.1F, 3, 1.4F);
        }
    }

    /** Le réchaud : ouvrir et fermer le gaz pour garder la bonne température. */
    static final class Chauffer extends Gestes.Tenir {
        private static final float HAUT = 5.25F;
        private final float[] c0, c1;

        Chauffer(Chantier e) {
            super(e, 4, 0.8F, 0.62F, 0.26F);
            c1 = teinte(e);
            c0 = melange(Etapes.liquides(e.recette), EAU);
        }

        @Override
        Vector3f centre() {
            return new Vector3f(0, HAUT + 3, 0);
        }

        @Override
        float[] vue() {
            return new float[] {0.6F, 5.4F, 0, 0.98F};
        }

        @Override
        String consigne() {
            return tient ? "Ferme le gaz avant que ça déborde" : "Garde le clic pour ouvrir le gaz";
        }

        @Override
        String tropHaut() {
            return "Trop chaud, le mélange déborde";
        }

        @Override
        void animer(float dt) {
            if (valeur > 0.3F && e.hasard.nextFloat() < valeur * dt * 14) e.bouffee(e.hasard.nextInt(3) - 1, HAUT + 6.5F, 0, 0x50E8F0F0, 12);
        }

        @Override
        void avancer(float dt) {
            super.avancer(dt);
            if (e.hasard.nextInt(10) == 0) e.son(SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, 1.2F, 0.35F * valeur);
            if (tient && e.hasard.nextInt(9) == 0) e.son(SoundEvents.FIRE_AMBIENT, 1.8F, 0.2F);
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("rechaud", new Matrix4f());
            float g = 0.35F + 0.9F * (tient ? 1 : 0.12F) + 0.08F * Mth.sin(t * 31);
            s.pose("flamme", new Matrix4f().translate(0, 3.75F, 0).scale(1, g, 1).rotateY(0.1F * Mth.sin(t * 17))).sansOmbre();
            float[] c = mele(c0, c1, fait);
            float niv = 0.62F + 0.02F * Mth.sin(t * 9) * valeur;
            Matrix4f b = new Matrix4f().translate(0, HAUT, 0);
            // les bulles montent et crèvent à la surface
            int n = (int) (22 * Mth.clamp(valeur * 1.5F - 0.15F, 0, 1));
            for (int i = 0; i < n; i++) {
                float k = (t * (0.8F + 0.13F * (i % 5)) + i * 0.37F) % 1, a = i * 2.4F, r = 2.3F * Mth.sqrt((i * 0.618F) % 1);
                s.pose("goutte", new Matrix4f(b).translate(r * Mth.cos(a), 0.5F + (surface(niv) - 0.6F) * k, r * Mth.sin(a)).scale(0.25F + 0.5F * k)).verre(0.45F).teinte(1.4F, 1.4F, 1.3F).matiere(0.9F, 0);
            }
            becher(s, b, niv, c);
            Vector3f rob = new Vector3f(4.5F, 1.2F, 0.4F);
            e.main(true, new Vector3f(rob), new Vector3f(rob.x + 12, 6, 19), tient ? 40 : 0);
        }
    }

    /** Verser à travers le papier : l'entonnoir ne doit ni déborder ni se vider. */
    static final class Filtrer extends Gestes.Tenir {
        private static final float EY = 9.8F;
        private final float[] trouble, clair;
        private final Maille haut = jet(), bas = jet();

        Filtrer(Chantier e) {
            super(e, 4, 0.75F, 0.5F, 0.28F);
            clair = teinte(e);
            trouble = mele(clair, new float[] {0.32F, 0.27F, 0.16F}, 0.55F);
        }

        @Override
        Vector3f centre() {
            return new Vector3f(0, EY + 2, 0);
        }

        @Override
        float[] vue() {
            return new float[] {1, 6, 0, 1.02F};
        }

        @Override
        String consigne() {
            return tient ? "Doucement, laisse le temps au papier" : "Garde le clic pour verser dans l'entonnoir";
        }

        @Override
        String tropHaut() {
            return "L'entonnoir déborde";
        }

        @Override
        void avancer(float dt) {
            super.avancer(dt);
            if (valeur > 0.1F && e.hasard.nextInt(9) == 0) e.son(SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, 1.3F, 0.5F);
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("support_labo", new Matrix4f());
            s.pose("filtre", new Matrix4f().translate(0, EY - 0.1F, 0));
            // le liquide monte dans le cône de papier, le dépôt reste
            if (valeur > 0.03F) s.pose("liquide", new Matrix4f().translate(0, EY - 0.1F + 2.9F * valeur, 0).scale(0.2F + 2.75F * valeur, 0.06F, 0.2F + 2.75F * valeur)).verre(0.9F).teinte(trouble[0], trouble[1], trouble[2]).matiere(0.8F, 0).relief(0);
            float vide = 1 - fait;
            float a = tient ? 1.32F + 0.35F * fait : 0.75F;
            if (e.faits() < e.coups()) {
                Vector3f bec = new Vector3f(1.5F, EY + 5.2F, 0.2F);
                filet(s, haut, bec, EY + 2.9F * valeur, tient ? 0.9F : 0, trouble, t);
                Matrix4f m = new Matrix4f().translate(bec).rotateZ(a).translate(3.2F, -7, 0);
                becher(s, m, 0.12F + 0.45F * vide, trouble);
                Vector3f h = Chantier.lieu(m, 1.5F, 2.6F, 3);
                e.main(true, new Vector3f(h.x, h.y, h.z + 0.6F), new Vector3f(h.x + 8, h.y - 3, h.z + 20), 0);
            }
            filet(s, bas, new Vector3f(0.01F, EY - 3.4F, 0), surface(0.75F * fait), Mth.clamp(valeur * 1.2F, 0, 0.5F), clair, t);
            becher(s, new Matrix4f().scale(1, 0.9F, 1), 0.75F * fait, clair);
            s.pose("entonnoir", new Matrix4f().translate(0, EY, 0)).verre(0.16F).matiere(0.95F, 0).relief(0);
            e.main(false, -4.1F, 2.6F, 1.6F);
        }
    }

    /** La presse à cachets : un coup de levier pour chacun. */
    static final class Presser extends Gestes.Levier {
        private final float[] c;
        private float sort;

        Presser(Chantier e) {
            super(e);
            List<String> l = new ArrayList<>(Etapes.poudres(e.recette));
            c = mele(melange(l.isEmpty() ? Etapes.plantes(e.recette) : l, new float[] {0.95F, 0.95F, 0.92F}), new float[] {1, 1, 1}, 0.25F);
        }

        @Override
        float[] zone(int i) {
            return new float[] {0.70F, 0.97F};
        }

        @Override
        String tropFort() {
            return "Trop fort, le cachet s'effrite";
        }

        @Override
        Vector3f centre() {
            return new Vector3f(0, 2.4F, 0);
        }

        @Override
        float[] vue() {
            return new float[] {1, 3.6F, 0.6F, 0.86F};
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand la presse est dans le vert" : "Garde le clic et tire le levier vers le bas";
        }

        @Override
        void suivant() {
            sort = 1;
            e.son(SoundEvents.PISTON_EXTEND, 1.6F, 0.4F);
        }

        @Override
        void finir() {
            suivant();
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            sort = Math.max(0, sort - dt * 2.5F);
        }

        private Matrix4f range(int i) {
            float a = i * 2.4F;
            return new Matrix4f().translate(8 + 1.5F * Mth.cos(a) * (i % 3 == 0 ? 0.3F : 1), 0.05F, 3.4F + 1.4F * Mth.sin(a)).rotateY(a).scale(1.5F);
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("presse_cachets", new Matrix4f());
            float f = Mth.clamp(force, 0, 1);
            s.pose("presse_piston", new Matrix4f().translate(0, 5.6F - 3.4F * f, 0));
            Matrix4f b = new Matrix4f().translate(2.6F, 11.6F, -1.4F).rotateX(-0.35F + 1.0F * f);
            s.pose("presse_bras", b);
            s.pose("coupelle", new Matrix4f().translate(8, 0, 3.4F).scale(1.25F, 0.8F, 1.25F));
            for (int i = 0; i < e.faits(); i++) {
                Matrix4f m = range(i);
                if (i == e.faits() - 1 && sort > 0) m = new Matrix4f().translate(Mth.lerp(sort, 8, 0), 2 + 3 * Mth.sin(sort * Mth.PI), Mth.lerp(sort, 3.4F, 0)).rotateX(sort * 6).scale(1.5F);
                s.pose("cachet", m).teinte(c[0], c[1], c[2]);
            }
            // la poudre dans le trou, de plus en plus tassée
            if (e.faits() < e.coups()) s.pose("tas", new Matrix4f().translate(0, 1.92F, 0).scale(1.3F, 1.3F * (1 - 0.75F * f), 1.3F)).teinte(c[0], c[1], c[2]);
            Vector3f h = Chantier.lieu(b, 0, 4.9F, 9.6F);
            e.main(true, new Vector3f(h.x, h.y + 0.4F, h.z), new Vector3f(h.x + 7, h.y + 5, h.z + 20), 0);
            e.main(false, -6.2F, 1.8F, 3);
        }
    }

    /** La préparation finie va dans l'objet : flacon, seringue, pot… */
    static final class Remplir extends Gestes.Doser {
        private final float[] c;
        private final Maille jet = jet();
        private float penche;

        Remplir(Chantier e) {
            super(e, 0.33F);
            c = teinte(e);
        }

        @Override
        float[] zone(int i) {
            return new float[] {0.76F, 0.92F};
        }

        @Override
        String tropPlein() {
            return "Ça déborde du goulot";
        }

        @Override
        Vector3f centre() {
            return new Vector3f(0, e.piece.haut(), 0);
        }

        @Override
        float[] vue() {
            return new float[] {0.8F, 4.4F, 0, 0.9F};
        }

        @Override
        String consigne() {
            return tient ? "Lâche juste avant le bord" : "Garde le clic pour remplir";
        }

        @Override
        void tombe(float force) {
            if (e.hasard.nextInt(6) == 0) e.son(SoundEvents.BOTTLE_FILL, 1 + 0.8F * dose, 0.3F * force);
        }

        @Override
        void animer(float dt) {
            penche = Mth.lerp(Math.min(1, dt * 9), penche, tient || coule > 0.05F ? 1 : 0);
        }

        @Override
        void finir() {
            e.former();
        }

        @Override
        void scene(Scene3D s, float t) {
            float h = e.piece.haut();
            e.piece.fini(s, new Matrix4f());
            if (e.faits() >= e.coups()) return;
            Vector3f bec = new Vector3f(1.1F, h + 4.6F, 0.2F);
            boolean goulot = e.piece.debout;
            if (goulot) {
                filet(s, jet, bec, h + 1.4F, coule * penche, c, t);
                s.pose("liquide", new Matrix4f().translate(0, h + 1.2F, 0).scale(0.3F + 1.1F * dose, 0.05F, 0.3F + 1.1F * dose)).verre(0.9F).teinte(c[0], c[1], c[2]).relief(0);
            } else filet(s, jet, bec, h, coule * penche, c, t);
            float a = Mth.lerp(penche, 0.6F, 1.3F + 0.3F * dose);
            Matrix4f m = new Matrix4f().translate(bec).rotateZ(a).scale(0.8F).translate(3.2F, -7, 0);
            becher(s, m, 0.6F - 0.45F * dose, c);
            if (goulot) s.pose("entonnoir", new Matrix4f().translate(0, h + 1.3F, 0).scale(0.62F)).verre(0.16F).matiere(0.95F, 0).relief(0);
            Vector3f p = Chantier.lieu(m, 1.5F, 2.6F, 3);
            e.main(true, new Vector3f(p.x, p.y, p.z + 0.6F), new Vector3f(p.x + 8, p.y - 3, p.z + 20), 0);
            e.main(false, Math.min(-3.2F, e.piece.plaque[0] * 0.5F), h * 0.45F + 0.6F, 2);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            super.reperes(g, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), Math.min(1, dose), 0xFFE8DCC0);
        }
    }

    /** Le produit versé sur le tissu : il s'étend et l'objet prend ses couleurs. */
    static final class Imbiber extends Gestes.Frotter {
        private final Piece3D bouteille;
        private final float[] c;
        private final Maille jet = jet();

        Imbiber(Chantier e) {
            super(e, e.piece, 2.5F, 3);
            List<String> l = Etapes.liquides(e.recette);
            String id = l.isEmpty() ? "minecraft:potion" : l.get(0);
            bouteille = e.objet(id, 15);
            c = Piece3D.couleur(AtelierScreen.icone(id));
            if (e.etat == Chantier.DECOUPE) e.piece.effacer();
            e.etat = Chantier.FORME;
        }

        @Override
        String consigne() {
            return tient ? "Mouille tout le tissu" : "Garde le clic pour verser goutte à goutte";
        }

        @Override
        void frotte(float x, float z) {
            e.son(SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, 1.5F, 0.5F);
            e.eclats(x, 0.6F, z, 2, 0xC0000000 | (int) (c[0] * 255) << 16 | (int) (c[1] * 255) << 8 | (int) (c[2] * 255), 0.35F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            float y = e.piece.hauteur(e.x, e.z), h = bouteille.maille.max.y;
            Vector3f bec = new Vector3f(e.x, y + 3.4F, e.z);
            filet(s, jet, bec, y, 0.6F * posee, c, t);
            Matrix4f m = new Matrix4f().translate(bec).rotateY(-0.5F).rotateZ(-0.5F - 1.35F * posee).translate(0, -h, 0);
            bouteille.objet(s, m, null);
            Vector3f p = Chantier.lieu(m, 0, h * 0.4F, 0);
            e.main(true, p.x + 0.4F, p.y + 0.4F, p.z + 1.6F);
            e.tenir(e.piece.plaque[0] + 2, 1.5F, 3);
        }
    }
}

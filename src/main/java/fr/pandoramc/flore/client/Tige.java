package fr.pandoramc.flore.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.flore.FloreBlock;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * La tige qu'on cueille : où elle est, comment elle plie sous la main, et où elle s'ouvre sous la lame.
 * Tout est mesuré sur le modèle de la plante, donc une nouvelle plante marche sans réglage. Les points sont comptés depuis son pied.
 */
final class Tige {
    /** De combien ce qui est au-dessus d'une entaille se penche, et en combien de temps. */
    private static final float PENCHE = 0.26F, OUVRE_MS = 260;

    final Vec3 pied;
    /** Le long de la tige depuis son pied, vers le joueur, et vers sa droite. */
    final Vector3f dir, vers = new Vector3f(), droite = new Vector3f();
    final float haut, large;
    final boolean souche, sol;
    /** Lignes de coupe : hauteur sur la tige (en blocs) et inclinaison. */
    final float[] lignes, pentes;

    /** Ce que la main lui fait en ce moment. */
    float tension, progres, craque;
    int faites;
    final long[] coupeA;
    long now;

    /** Cueillie : elle suit la main. */
    float part;
    final Vector3f emporte = new Vector3f();

    Tige(ClientLevel level, BlockPos pos, BlockState state, int coupes) {
        FloreBlock bloc = (FloreBlock) state.getBlock();
        Direction out = FloreBlock.outward(state);
        AABB b = state.getShape(level, pos).bounds();
        // Des lianes contre un mur : elles pendent, accrochées en haut.
        boolean pend = bloc.hangs() && state.getValue(FloreBlock.FACE) == AttachFace.WALL;
        Vec3 bas = Vec3.atCenterOf(pos).relative(out, -0.5);
        pied = pend ? bas.add(0, 0.45, 0).relative(out, 0.12) : bas;
        Direction d = pend ? Direction.DOWN : out;
        dir = d.step();
        double loin = b.max(d.getAxis()), pres = b.min(d.getAxis());
        haut = (float) Mth.clamp(d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? loin : 1 - pres, 0.15, 1.8);
        // La boîte des buissons est réduite à leur milieu.
        double l = d.getAxis().isVertical() ? Math.max(b.getXsize(), b.getZsize()) : b.getYsize();
        large = (float) (bloc.outlined() ? l : 0.8);
        souche = bloc.stump();
        sol = d == Direction.UP;
        coupeA = new long[coupes];
        lignes = new float[coupes];
        pentes = new float[coupes];
        RandomSource r = RandomSource.create(pos.asLong());
        for (int i = 0; i < coupes; i++) {   // de haut en bas : la dernière détache la tige au pied
            lignes[i] = Math.min(haut, 1.1F) * (coupes == 1 ? 0.2F : 0.5F - 0.4F * i / (coupes - 1));
            pentes[i] = (r.nextFloat() - 0.5F) * 0.4F;
        }
    }

    /** Le joueur est là : la plante plie vers lui. */
    void regarde(Vec3 joueur) {
        Vector3f v = joueur.subtract(pied).toVector3f();
        v.y = 0;
        if (Math.abs(dir.y) < 0.5F) v.set(0, -1, 0);   // sur un mur, elle plie vers le bas
        if (v.lengthSquared() < 1.0E-4F) v.set(0, 0, 1);
        vers.set(v.normalize());
        if (Math.abs(dir.y) < 0.5F) droite.set(new Vector3f(dir).negate().cross(0, 1, 0)).normalize();
        else droite.set(new Vector3f(vers).negate().cross(0, 1, 0)).normalize();
    }

    /** Vers le joueur, même au mur. */
    Vector3f devant() {
        return Math.abs(dir.y) < 0.5F ? dir : vers;
    }

    /** Hauteur où la main la tient. */
    float prise() {
        return lignes.length > 0 ? Math.min(haut * 0.88F, Math.min(haut, 1.1F) * 0.5F + 0.2F) : souche ? haut * 0.7F : Math.min(0.7F, haut * 0.42F);
    }

    /** La main fermée sur la tige, telle qu'elle est pliée. */
    Vector3f main(float cote, float monte) {
        float h = prise();
        Vector3f p = new Vector3f(dir).mul(h + monte).add(new Vector3f(droite).mul(cote)).add(new Vector3f(devant()).mul(souche ? 0.25F : 0.03F));
        return plie(p);
    }

    float ligneLarge() {
        return Mth.clamp(large * 0.8F, 0.3F, 0.5F);
    }

    /** Ce qu'il regarde : la main qui tire, ou le milieu des lignes à couper. */
    Vector3f regard() {
        float h = 0;
        for (float l : lignes) h += l / lignes.length;
        return new Vector3f(dir).mul(lignes.length > 0 ? h : prise());
    }

    /** Un point de la ligne de coupe {@code i}, {@code x} de 0 (à gauche du joueur) à 1. */
    Vector3f ligne(int i, float x) {
        float c = (x - 0.5F) * ligneLarge();
        return new Vector3f(dir).mul(lignes[i] + c * pentes[i]).add(new Vector3f(droite).mul(c)).add(new Vector3f(devant()).mul(Math.min(0.12F, large * 0.2F)));
    }

    private float dessus(int i, float x, float y, float z) {
        return x * dir.x + y * dir.y + z * dir.z - lignes[i] - (x * droite.x + y * droite.y + z * droite.z) * pentes[i];
    }

    private static float onde(long now, double vite, double phase) {
        return (float) Math.sin(now / 1000.0 * vite + phase);
    }

    static float doux(float k) {
        k = Mth.clamp(k, 0, 1);
        return k * k * (3 - 2 * k);
    }

    Vector3f plie(Vector3f p) {
        return plie(p, new Vector3f(p));
    }

    /** Où va ce point de la plante droite ; {@code milieu} dit de quel côté des entailles il est. */
    private Vector3f plie(Vector3f p, Vector3f milieu) {
        p = new Vector3f(p);
        float t = Mth.clamp(p.dot(dir) / haut, 0, 1.2F);
        Vector3f axe = new Vector3f(vers).cross(dir);
        for (int j = 0; j < faites; j++) {
            if (dessus(j, milieu.x, milieu.y, milieu.z) <= 0) continue;
            // La charnière est derrière : l'entaille s'ouvre du côté de la lame.
            Vector3f charniere = new Vector3f(dir).mul(lignes[j]).sub(new Vector3f(vers).mul(0.05F));
            float k = doux((now - coupeA[j]) / OUVRE_MS);
            p.sub(charniere).rotateAxis(PENCHE * k, axe.x, axe.y, axe.z).add(charniere).add(new Vector3f(dir).mul(0.012F * k));
        }
        float f = Math.min(1, haut * 1.3F) * (souche ? 0.3F : 1);
        if (lignes.length == 0) {
            // Elle s'étire depuis son pied, puis vient vers lui ; à la fin, le pied lâche.
            p.add(new Vector3f(dir).mul(f * ((0.05F * tension + 0.16F * progres) * doux(t * 1.6F) + 0.06F * doux((progres - 0.75F) * 4))));
            p.add(new Vector3f(vers).mul(f * (0.06F * tension + 0.14F * progres + 0.05F * craque) * t * Mth.sqrt(t)));
        }
        float a = t * f * (0.004F + 0.011F * tension + 0.035F * craque);
        p.add(new Vector3f(droite).mul(a * onde(now, 23, 0))).add(new Vector3f(devant()).mul(0.6F * a * onde(now, 17.3, 1)));
        return p;
    }

    /** Dans la main, elle remonte vers lui en se couchant et entre dans son sac. */
    private Vector3f emporte(Vector3f p, Vector3f main) {
        if (part <= 0) return p;
        float taille = 1 - 0.78F * doux((part - 0.1F) / 0.8F);
        p.sub(main).mul(taille).rotateAxis(-0.9F * doux(part), droite.x, droite.y, droite.z).add(main).add(emporte);
        return p;
    }

    // ---- dessin ----

    private record Sommet(float x, float y, float z, int couleur, float u, float v, int lumiere, float nx, float ny, float nz) {
        Sommet vers(Sommet o, float k) {
            return new Sommet(Mth.lerp(k, x, o.x), Mth.lerp(k, y, o.y), Mth.lerp(k, z, o.z), couleur, Mth.lerp(k, u, o.u), Mth.lerp(k, v, o.v), k < 0.5F ? lumiere : o.lumiere, nx, ny, nz);
        }
    }

    /** Reçoit les faces de la plante, posée sur son pied, et les redessine pliées et coupées. {@link #fin} après la dernière. */
    final class Plieur implements VertexConsumer {
        private final PoseStack.Pose pose;
        private final VertexConsumer vc;
        private final Vector3f lieu, main;
        private final List<Sommet> face = new ArrayList<>(4);
        private float x, y, z, u, v, nx, ny, nz;
        private int couleur, lumiere;
        private boolean ouvert = false;

        /** {@code lieu} : le pied de la plante, par rapport à la caméra. */
        Plieur(PoseStack.Pose pose, VertexConsumer vc, Vector3f lieu) {
            this.pose = pose;
            this.vc = vc;
            this.lieu = lieu;
            this.main = main(0, 0);
        }

        private void range() {
            if (!ouvert) return;
            ouvert = false;
            face.add(new Sommet(x, y, z, couleur, u, v, lumiere, nx, ny, nz));
            if (face.size() < 4) return;
            coupe(new ArrayList<>(face), 0, false);
            face.clear();
        }

        void fin() {
            range();
            face.clear();
        }

        /** D'abord les entailles, puis des tranches pour que la tige se courbe au lieu de casser. */
        private void coupe(List<Sommet> f, int plan, boolean entame) {
            int n = plan;
            while (n < faites + 3) {
                List<Sommet> a = new ArrayList<>(), b = new ArrayList<>();
                for (int i = 0; i < f.size(); i++) {
                    Sommet p = f.get(i), q = f.get((i + 1) % f.size());
                    float dp = cote(n, p), dq = cote(n, q);
                    if (dp >= 0) a.add(p);
                    if (dp <= 0) b.add(p);
                    if (dp > 0 && dq < 0 || dp < 0 && dq > 0) {
                        Sommet m = p.vers(q, dp / (dp - dq));
                        a.add(m);
                        b.add(m);
                    }
                }
                boolean deux = a.size() > 2 && b.size() > 2;
                if (deux) {
                    coupe(a, n + 1, entame || n < faites);
                    coupe(b, n + 1, entame || n < faites);
                    return;
                }
                n++;
            }
            pose(f, entame);
        }

        private float cote(int n, Sommet s) {
            if (n < faites) return dessus(n, s.x, s.y, s.z);
            float h = s.x * dir.x + s.y * dir.y + s.z * dir.z;
            return h - haut * (n - faites + 1) * 0.22F;
        }

        private void pose(List<Sommet> f, boolean entame) {
            Vector3f milieu = new Vector3f();
            for (Sommet s : f) milieu.add(s.x, s.y, s.z);
            milieu.div(f.size());
            // Coupée au pied, il n'emporte que ce qui est au-dessus.
            if (part > 0 && lignes.length > 0 && faites == lignes.length && dessus(faites - 1, milieu.x, milieu.y, milieu.z) < 0) return;
            int n = f.size();
            Vector3f[] p = new Vector3f[n];
            for (int i = 0; i < n; i++) p[i] = emporte(plie(new Vector3f(f.get(i).x, f.get(i).y, f.get(i).z), milieu), main).add(lieu);
            // Une face ouverte par la lame se voit aussi de l'intérieur.
            for (int sens = 0; sens < (entame ? 2 : 1); sens++) for (int i = 1; i + 1 < n; i += 2) {
                int[] quad = {0, i, i + 1, Math.min(i + 2, n - 1)};
                for (int k = 0; k < 4; k++) {
                    int j = quad[sens == 0 ? k : 3 - k];
                    Sommet s = f.get(j);
                    vc.addVertex(pose, p[j].x, p[j].y, p[j].z).setColor(s.couleur).setUv(s.u, s.v).setLight(s.lumiere).setNormal(pose, s.nx, s.ny, s.nz);
                }
            }
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            range();
            this.x = x;
            this.y = y;
            this.z = z;
            ouvert = true;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            couleur = a << 24 | r << 16 | g << 8 | b;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            this.u = u;
            this.v = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            lumiere = v << 16 | u;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            nx = x;
            ny = y;
            nz = z;
            return this;
        }
    }

    /** Où est la main par rapport au pied, plante emportée comprise. */
    Vector3f tenue(float cote, float monte) {
        Vector3f m = main(cote, monte);
        return part > 0 ? m.add(emporte) : m;
    }
}

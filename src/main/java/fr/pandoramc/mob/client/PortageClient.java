package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.mob.Corps;
import fr.pandoramc.mob.Portage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Le corps porté sur les épaules ({@link Portage}), vu par tous : en travers derrière la nuque, les pattes par-dessus
 * les épaules, qui descendent sur la poitrine ; le porteur se penche et les tient à deux mains. Une petite
 * bête pend au bout d'une main, la tête en bas. Tout ballotte avec ses mouvements. Le corps est dessiné tel qu'il était au sol,
 * dépecé ou entamé, et plié sur les épaules point par point : cela marche pour n'importe quel mob.
 */
public final class PortageClient {
    /** Il se penche sous la charge. */
    private static final float PENCHE = 0.3F;
    /** La pente du dos, et celle des pattes devant. */
    private static final float DOS = 0.55F, DEVANT = 1.3F;
    /** De l'épaule du porteur à sa main. */
    /** À la 1re personne, la main droite : sur les pattes, ou au bout du bras qui tient une petite bête. */
    private static final Vector3f MAIN = new Vector3f(0.31F, -0.34F, -0.9F), MAIN_PENDU = new Vector3f(0.42F, -0.16F, -0.88F);
    private static final float PRISE = 0.52F, CARREAU = 0.11F;
    private static final float ECHELLE = 0.9375F;

    private static final class Charge {
        final ClientLevel level;
        final CompoundTag corps;
        /** Le corps plié, dans le repère du buste (x à gauche, y vers le bas, z vers l'arrière), en blocs. Null tant qu'il n'est pas prêt. */
        @Nullable List<Souple> forme;
        /** À la 1re personne : seulement les pattes, devant lui. */
        List<Souple> bouts = List.of();
        /** Ce que tiennent la main droite et la gauche, dans le même repère. */
        final Vector3f[] mains = {new Vector3f(-0.22F, 0.42F, -0.42F), new Vector3f(0.22F, 0.42F, -0.42F)};
        /** Une petite bête pend au bout d'une main, la tête en bas. */
        boolean pendu = false;
        /** Sa taille à la 1re personne, pour la voir en entier. */
        float taille = 1;
        /** De combien le corps s'enroule autour du cou, la hauteur de son milieu, celle de ses pattes de dessous et de
         *  dessus, et de combien on étire des pattes trop courtes. */
        float tour = 1, entre = 0, dessous = 0, dessus = 0, etire = 1;
        /** Ce qui ballotte : de haut en bas, vers l'arrière, sur le côté et en tournant ; maintenant, au tick d'avant, et la vitesse. */
        final float[] mou = new float[4], mouAvant = new float[4], vite = new float[4];
        final double[] allure = new double[3];
        float cap;
        boolean suivi = false;
        int essais = 0;
        int main;

        Charge(ClientLevel level, CompoundTag corps, int main) {
            this.level = level;
            this.corps = corps;
            this.main = main;
        }
    }

    private static final Map<Integer, Charge> CHARGES = new HashMap<>();

    private PortageClient() {}

    public static void recevoir(Portage.Vue v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (v.corps().isEmpty()) CHARGES.remove(v.joueur());
        else CHARGES.put(v.joueur(), new Charge(mc.level, v.corps(), mc.player == null ? 0 : mc.player.getInventory().selected));
    }

    public static boolean porte(@Nullable LivingEntity e) {
        return e instanceof Player && !CHARGES.isEmpty() && CHARGES.containsKey(e.getId());
    }

    // ---- la forme ----

    private static @Nullable List<Souple> forme(Charge charge, Player porteur) {
        if (charge.forme != null || charge.essais > 3) return charge.forme;
        charge.essais++;
        if (!(EntityType.create(charge.corps, charge.level).orElse(null) instanceof LivingEntity corps)) return null;
        // Un numéro à part, pour ne pas le confondre avec un vrai corps.
        corps.setId(-1000 - porteur.getId());
        corps.setPos(porteur.position());
        corps.setYRot(0);
        corps.setYBodyRot(0);
        corps.setYHeadRot(0);
        corps.setXRot(0);
        corps.yBodyRotO = corps.yHeadRotO = corps.yRotO = corps.xRotO = 0;
        corps.setHealth(corps.getMaxHealth());
        float[] v = debout(corps);
        PeauClient.Charge p;
        try {
            if (v != null) Silhouette.flanc = v[2];
            p = PeauClient.charge(corps, Corps.etat(corps));
        } finally {
            Silhouette.flanc = Float.NaN;
        }
        if (p == null) return null;
        PeauClient.Tronc t = p.tronc();
        // Debout ou à deux pattes : tel qu'il est tombé, les jambes d'un côté et la tête de l'autre.
        if (v == null) v = new float[]{t.v0(), t.v1()};
        float milieu = (t.u0() + t.u1()) / 2, travers = (v[1] - v[0]) / 2, vc = (v[0] + v[1]) / 2;
        List<CarcasseClient.Morceau> forme = new ArrayList<>();
        List<Souple> bouts = new ArrayList<>();
        for (CarcasseClient.Morceau m : p.faces()) {
            float[] f = m.f().clone();
            for (int i = 0; i < f.length; i += 8) {
                float x = f[i], z = f[i + 2], nx = f[i + 3], nz = f[i + 5];
                f[i + 3] = t.u(nx, nz);
                f[i + 5] = -t.v(nx, nz);
                f[i] = t.u(x, z) - milieu;
                f[i + 2] = vc - t.v(x, z) - travers;
            }
            forme.add(new CarcasseClient.Morceau(m.type(), f, m.i()));
        }
        float grand = t.u1() - t.u0();
        charge.tour = Mth.clamp(1.25F - (grand - 0.9F) * 0.6F, 0.75F, 1.25F);
        charge.pendu = grand < 0.75F && v[1] - v[0] < 0.4F;
        List<Souple> plies = new ArrayList<>();
        if (charge.pendu) {
            Forme pend = pend(charge, forme);
            for (CarcasseClient.Morceau m : forme) plies.add(plie(m, (s, h, w) -> true, pend, (s, h, w) -> {
                float d = Math.max(0, pend.place(s, h, w).y);
                return new Vector3f(d * 0.3F, d + d * d, 0);
            }, false));
            float bas = 0.1F;
            for (Souple d : plies) for (int i = 1; i < d.m().f().length; i += 8) bas = Math.max(bas, d.m().f()[i]);
            charge.taille = Math.min(1, 0.46F / bas);
            charge.bouts = plies;
            return charge.forme = plies;
        }
        float bout = grand / 2 + 0.05F;
        charge.entre = v.length > 2 ? v[2] : 100;
        // Les pattes : jusqu'où elles vont, et à quelle hauteur sont celles de dessous et de dessus.
        float loin = Math.min(loin(forme, 1, bout), loin(forme, -1, bout));
        if (v.length > 2 && loin > 0.12F) {
            charge.dessous = moyenne(forme, 1, loin * 0.6F, h -> h < charge.entre) - 0.07F;
            charge.dessus = moyenne(forme, 1, loin * 0.6F, h -> h >= charge.entre) - 0.07F;
            charge.etire = Mth.clamp(0.62F / loin, 1, 1.7F);
        }
        for (CarcasseClient.Morceau m : forme) plies.add(plie(m, (s, h, w) -> true, (s, h, w) -> place(charge, s, h, w, DEVANT), PortageClient::poids, false));
        // Où chaque main attrape les pattes ; à la 1re personne, elles sont tirées vers l'avant, jusque dans les mains.
        float fin = Mth.clamp(0.8F / grand, 0.5F, 1);
        boolean pattes = false;
        for (int c = 0; c < 2 && v.length > 2; c++) {
            float cote = c == 0 ? 1 : -1, l = loin(forme, cote, bout);
            if (l < 0.12F) continue;
            attrape(charge, cote * 0.3F, l, c);
            Forme tenue = tenue(charge, forme, cote, l, bout, fin);
            for (CarcasseClient.Morceau m : forme) {
                Souple d = plie(m, (s, h, w) -> s * cote > 0 && Math.abs(s) < bout && w > Math.max(0.04F, l * 0.16F), tenue, (s, h, w) -> new Vector3f(0.1F, 0.12F, 0), false);
                if (d.m().f().length > 0) bouts.add(d);
            }
            pattes = true;
        }
        // Et ses deux bouts, de chaque côté du regard : la tête d'un côté, la croupe de l'autre.
        boolean tenu = pattes;
        float ventre = v.length > 2 ? Math.max(0.12F, loin * 0.2F) : 100, ecarte = pattes ? 0.16F : 0.02F;
        for (CarcasseClient.Morceau m : forme) {
            Souple d = plie(m, (s, h, w) -> Math.abs(s) > 0.3F && (w < ventre || Math.abs(s) > bout), (s, h, w) -> {
                Vector3f q = place(charge, s, h, w, DEVANT);
                float x = Math.abs(q.x);
                // Toujours derrière et à côté des poings, jamais dessus.
                float z = q.z - 0.62F;
                if (tenu && z < -0.6F) z = -0.6F + (z + 0.6F) * 0.25F;
                return new Vector3f(Math.signum(q.x) * (ecarte + Math.min(x, 0.35F) + Math.max(0, x - 0.35F) * 0.6F), Math.max(0.12F, q.y * (q.y > 0 ? 0.35F : 0.6F) + 0.4F), z);
            }, PortageClient::poids, true);
            if (d.m().f().length > 0) bouts.add(d);
        }
        charge.bouts = bouts;
        return charge.forme = plies;
    }

    /** À la 1re personne : les pattes arrivent de derrière l'épaule, bien droites, passent dans la main et dépassent un peu. */
    private static Forme tenue(Charge charge, List<CarcasseClient.Morceau> forme, float cote, float loin, float bout, float fin) {
        float[] s0 = new float[2], h0 = {charge.dessous + 0.07F, charge.dessus + 0.07F};
        int[] n = new int[2];
        for (CarcasseClient.Morceau m : forme) for (int i = 0; i < m.f().length; i += 8) {
            if (m.f()[i] * cote <= 0 || Math.abs(m.f()[i]) > bout || m.f()[i + 2] < loin * 0.6F) continue;
            int c = m.f()[i + 1] > charge.entre ? 1 : 0;
            s0[c] += m.f()[i];
            n[c]++;
        }
        for (int c = 0; c < 2; c++) s0[c] /= Math.max(1, n[c]);
        // Dans le repère du regard retourné : x à gauche, y vers le bas, z vers l'arrière.
        Vector3f main = new Vector3f(-MAIN.x * cote, -MAIN.y, MAIN.z), epaule = new Vector3f(-0.66F * cote, 0.16F, -0.3F);
        Vector3f d = new Vector3f(main).sub(epaule);
        float l = d.length() + 0.13F;
        d.normalize();
        Vector3f x = new Vector3f(0, -1, 0).cross(d).normalize(), y = new Vector3f(d).cross(x);
        return (s, h, w) -> {
            int c = h > charge.entre ? 1 : 0;
            float k = w / loin;
            return new Vector3f(epaule).add(new Vector3f(d).mul(k * l)).add(new Vector3f(x).mul((s - s0[c]) * fin + (c == 0 ? -0.055F : 0.055F) * cote))
                    .add(new Vector3f(y).mul((h - h0[c]) * fin)).add(0, 0.05F * Mth.sin(k * Mth.PI), 0);
        };
    }

    private interface Hauteur {
        boolean garde(float h);
    }

    /** Jusqu'où vont les pattes de ce côté du corps. */
    private static float loin(List<CarcasseClient.Morceau> forme, float cote, float bout) {
        float loin = 0;
        for (CarcasseClient.Morceau m : forme) for (int i = 0; i < m.f().length; i += 8) if (m.f()[i] * cote > 0 && Math.abs(m.f()[i]) < bout) loin = Math.max(loin, m.f()[i + 2]);
        return loin;
    }

    /** La moyenne, plus loin que {@code depuis} vers le bout des pattes : en long (axe 0) ou en hauteur (axe 1). */
    private static float moyenne(List<CarcasseClient.Morceau> forme, int axe, float depuis, Hauteur garde) {
        float s = 0;
        int n = 0;
        for (CarcasseClient.Morceau m : forme) for (int i = 0; i < m.f().length; i += 8) if (m.f()[i + 2] > depuis && garde.garde(m.f()[i + axe])) {
            s += m.f()[i + axe];
            n++;
        }
        return n == 0 ? 0 : s / n;
    }

    /** Tenue par les pattes de derrière (ou la queue si elle dépasse), les pattes qui suivent le corps, la tête en bas. */
    private static Forme pend(Charge charge, List<CarcasseClient.Morceau> forme) {
        float loin = Math.max(0.02F, Math.max(loin(forme, 1, 100), loin(forme, -1, 100)));
        float avant = moyenne(forme, 0, loin * 0.5F, s -> s > 0), arriere = moyenne(forme, 0, loin * 0.5F, s -> s <= 0);
        Forme long1 = (s, h, w) -> {
            // Le ventre, lui, ne bouge pas.
            float ventre = loin * 0.35F;
            if (w <= ventre) return new Vector3f(s, h, w);
            w -= ventre;
            float cote = s > 0 ? 1 : -1, pied = s > 0 ? avant : arriere, a = Math.min(1, w / (loin * 0.25F)) * 1.25F;
            return new Vector3f(pied + (s - pied) * Mth.cos(a) + cote * w * Mth.sin(a), h, ventre + w * Mth.cos(a) - cote * (s - pied) * Mth.sin(a));
        };
        float haut = Float.MAX_VALUE;
        List<Vector3f> points = new ArrayList<>();
        for (CarcasseClient.Morceau m : forme) for (int i = 0; i < m.f().length; i += 8) {
            Vector3f p = long1.place(m.f()[i], m.f()[i + 1], m.f()[i + 2]);
            haut = Math.min(haut, p.x);
            points.add(p);
        }
        Vector3f prise = new Vector3f();
        int n = 0;
        for (Vector3f p : points) if (p.x < haut + 0.05F) {
            prise.add(p);
            n++;
        }
        prise.div(Math.max(1, n));
        float h0 = prise.y, w0 = prise.z, s0 = haut + 0.07F;
        charge.mains[0].set(-0.42F, 0.62F, -0.24F);
        return (s, h, w) -> {
            Vector3f p = long1.place(s, h, w);
            return new Vector3f(p.z - w0, p.x - s0, h0 - p.y);
        };
    }

    private interface Forme {
        Vector3f place(float s, float h, float w);
    }

    private interface Garde {
        boolean garde(float s, float h, float w);
    }

    /** Couché en travers des deux avant-bras, les pattes qui pendent devant. */
    private static Vector3f berce(float s, float h, float w) {
        float bord = Math.max(0, w - 0.14F), bout = Math.max(0, Math.abs(s) - 0.28F);
        return new Vector3f(-s, 0.02F - h + bord * 0.8F + bout * 0.5F, -0.44F - w + bord * 0.4F);
    }

    /** Pour une bête à quatre pattes : la hauteur de son ventre, celle de son dos, et sa demi-largeur. Null pour les autres. */
    private static float @Nullable [] debout(LivingEntity corps) {
        Silhouette.Faces f;
        int mort = corps.deathTime;
        corps.deathTime = 0;
        try {
            f = Silhouette.faces(corps, Vec3.ZERO, 1F);
        } catch (RuntimeException e) {
            return null;
        } finally {
            corps.deathTime = mort;
        }
        float[] p = f.points;
        float haut = 0, large = 0, z0 = Float.MAX_VALUE, z1 = -z0;
        for (int i = 0; i < f.n; i += 3) {
            large = Math.max(large, -p[i]);
            haut = Math.max(haut, p[i + 1]);
            z0 = Math.min(z0, p[i + 2]);
            z1 = Math.max(z1, p[i + 2]);
        }
        if (haut < 0.05F || z1 - z0 < 0.05F) return null;
        // En partant du sol, le ventre commence là où le corps est plein sur une bonne longueur.
        int nz = 60, ny = 60;
        boolean[][] plein = new boolean[ny][nz];
        for (int q = 0; q + 12 <= f.n; q += 12) {
            float a0 = Float.MAX_VALUE, a1 = -a0, b0 = a0, b1 = -a0;
            for (int i = q; i < q + 12; i += 3) {
                float a = (p[i + 2] - z0) / (z1 - z0) * nz, b = p[i + 1] / haut * ny;
                a0 = Math.min(a0, a);
                a1 = Math.max(a1, a);
                b0 = Math.min(b0, b);
                b1 = Math.max(b1, b);
            }
            for (int i = Math.max(0, Math.round(b0)); i < Math.min(ny, Math.round(b1)); i++) for (int j = Math.max(0, Math.round(a0)); j < Math.min(nz, Math.round(a1)); j++) plein[i][j] = true;
        }
        int[] n = new int[ny];
        int max = 0;
        for (int i = 0; i < ny; i++) {
            int suite = 0;
            for (boolean x : plein[i]) n[i] = Math.max(n[i], suite = x ? suite + 1 : 0);
            max = Math.max(max, n[i]);
        }
        int d = 0, g = ny;
        while (d < ny - 1 && n[d] < max * 0.6F) d++;
        while (g > d + 1 && n[g - 1] < max * 0.6F) g--;
        float ventre = d * haut / ny, dos = g * haut / ny;
        return max * (z1 - z0) / nz < dos - ventre ? null : new float[]{ventre, dos, large};
    }

    /** La main de ce côté : au bout des pattes, sans dépasser la longueur du bras. */
    private static void attrape(Charge charge, float s, float loin, int c) {
        Vector3f epaule = new Vector3f(c == 0 ? -0.3125F : 0.3125F, 0.125F, 0), mieux = null;
        for (float w = loin - 0.06F; w > 0.05F; w -= 0.03F) {
            Vector3f q = place(charge, s, charge.dessous + 0.07F, w, DEVANT);
            if (mieux == null || Math.abs(q.distance(epaule) - PRISE) < Math.abs(mieux.distance(epaule) - PRISE)) mieux = q;
        }
        if (mieux != null && mieux.distance(epaule) > 0.25F && mieux.y > 0.1F) charge.mains[c] = mieux;
    }

    /** Les faces recoupées en petits carreaux, pour bien suivre les épaules ; seulement ce que {@code garde} accepte, et si {@code devant}
     *  ce que l'œil du porteur voit du dehors. */
    private static Souple plie(CarcasseClient.Morceau m, Garde garde, Forme forme, Forme poids, boolean devant) {
        float[] f = m.f();
        List<float[]> out = new ArrayList<>();
        List<int[]> teintes = new ArrayList<>();
        List<float[]> molles = new ArrayList<>();
        for (int q = 0; q + 32 <= f.length; q += 32) {
            int a = Mth.clamp(Mth.ceil(Math.max(cote(f, q, 0, 1), cote(f, q, 3, 2)) / CARREAU), 1, 12), b = Mth.clamp(Mth.ceil(Math.max(cote(f, q, 0, 3), cote(f, q, 1, 2)) / CARREAU), 1, 12);
            float[][][] g = new float[a + 1][b + 1][];
            Vector3f[][] pl = new Vector3f[a + 1][b + 1], mous = new Vector3f[a + 1][b + 1];
            for (int i = 0; i <= a; i++) for (int j = 0; j <= b; j++) {
                float[] v = g[i][j] = new float[8];
                float x = i / (float) a, y = j / (float) b;
                for (int k = 0; k < 8; k++) v[k] = Mth.lerp(y, Mth.lerp(x, f[q + k], f[q + 8 + k]), Mth.lerp(x, f[q + 24 + k], f[q + 16 + k]));
                pl[i][j] = forme.place(v[0], v[1], v[2]);
                mous[i][j] = poids.place(v[0], v[1], v[2]);
            }
            for (int i = 0; i < a; i++) for (int j = 0; j < b; j++) {
                float[] v0 = g[i][j], v1 = g[i + 1][j + 1];
                if (!garde.garde((v0[0] + v1[0]) / 2, (v0[1] + v1[1]) / 2, (v0[2] + v1[2]) / 2)) continue;
                Vector3f[] c = {pl[i][j], pl[i + 1][j], pl[i + 1][j + 1], pl[i][j + 1]};
                float[][] v = {g[i][j], g[i + 1][j], g[i + 1][j + 1], g[i][j + 1]};
                Vector3f n = new Vector3f(c[2]).sub(c[0]).cross(new Vector3f(c[3]).sub(c[1]));
                if (n.lengthSquared() < 1.0E-12F) n.set(0, -1, 0);
                n.normalize();
                // Vers le dehors du corps, même une fois plié.
                Vector3f ici = forme.place(v0[0], v0[1], v0[2]);
                if (forme.place(v0[0] + v0[3] * 0.01F, v0[1] + v0[4] * 0.01F, v0[2] + v0[5] * 0.01F).sub(ici).dot(n) < 0) n.negate();
                if (devant && n.dot(ici) > 0) continue;
                Vector3f[] w = {mous[i][j], mous[i + 1][j], mous[i + 1][j + 1], mous[i][j + 1]};
                float[] r = new float[32], p = new float[12];
                int[] t = new int[12];
                for (int k = 0; k < 4; k++) {
                    r[k * 8] = c[k].x / ECHELLE;
                    r[k * 8 + 1] = c[k].y / ECHELLE;
                    r[k * 8 + 2] = c[k].z / ECHELLE;
                    r[k * 8 + 3] = n.x;
                    r[k * 8 + 4] = n.y;
                    r[k * 8 + 5] = n.z;
                    r[k * 8 + 6] = v[k][6];
                    r[k * 8 + 7] = v[k][7];
                    p[k * 3] = w[k].x;
                    p[k * 3 + 1] = w[k].y;
                    p[k * 3 + 2] = w[k].z;
                    System.arraycopy(m.i(), q / 8 * 3, t, k * 3, 3);
                }
                out.add(r);
                teintes.add(t);
                molles.add(p);
            }
        }
        float[] r = new float[out.size() * 32], p = new float[out.size() * 12];
        int[] t = new int[out.size() * 12];
        for (int k = 0; k < out.size(); k++) {
            System.arraycopy(out.get(k), 0, r, k * 32, 32);
            System.arraycopy(teintes.get(k), 0, t, k * 12, 12);
            System.arraycopy(molles.get(k), 0, p, k * 12, 12);
        }
        return new Souple(new CarcasseClient.Morceau(m.type(), r, t), p);
    }

    private static float cote(float[] f, int q, int a, int b) {
        float x = f[q + a * 8] - f[q + b * 8], y = f[q + a * 8 + 1] - f[q + b * 8 + 1], z = f[q + a * 8 + 2] - f[q + b * 8 + 2];
        return Mth.sqrt(x * x + y * y + z * z);
    }

    /**
     * Un point du corps couché, une fois sur la nuque : {@code s} en long, {@code h} en épaisseur, {@code w} vers l'avant depuis le
     * ventre. Le dos repose en haut du dos du porteur, le corps s'enroule autour de son cou, et les pattes passent par-dessus ses
     * épaules puis descendent sur sa poitrine. Dans le repère du buste : x à gauche, y vers le bas, z vers l'arrière.
     */
    private static Vector3f place(Charge charge, float s, float h, float w, float devant) {
        // En long : droit derrière la nuque, puis les deux côtés tournent vers l'avant.
        float loin = Math.max(0, Math.abs(s) - 0.04F), courbe = Math.min(loin, 0.45F), tour = courbe * charge.tour / 0.45F, rayon = 0.45F / charge.tour;
        float x = Math.min(Math.abs(s), 0.04F) + rayon * Mth.sin(tour) + (loin - courbe) * Mth.cos(tour);
        float avant = rayon * (1 - Mth.cos(tour)) + (loin - courbe) * Mth.sin(tour);
        float bas = Math.max(0, loin - 0.3F);
        bas = bas * bas * 0.9F / (1 + bas);
        // Vers l'avant : le long du dos, par-dessus l'épaule, puis vers le bas.
        float epaule = Math.max(0.06F, 0.4F - avant), f, haut, pente, dessus = 0;
        if (w > 0) {
            // Les pattes de dessus rejoignent celles de dessous, posées sur l'épaule.
            float k = Math.min(1, w / 0.2F);
            dessus = k * (h > charge.entre ? 1 : -1);
            h -= k * (h > charge.entre ? charge.dessus : charge.dessous);
            w *= charge.etire;
        }
        if (w <= 0) {
            pente = -DOS;
            f = w * Mth.cos(DOS);
            haut = w * Mth.sin(DOS);
        } else if (w <= epaule) {
            pente = -DOS * (1 - Math.min(1, w / 0.06F));
            f = w;
            haut = 0;
        } else {
            float d = w - epaule, arc = Math.min(d, 0.16F), r = 0.16F / devant;
            pente = arc / r;
            f = epaule + r * Mth.sin(pente) + (d - arc) * Mth.cos(devant);
            haut = -r * (1 - Mth.cos(pente)) - (d - arc) * Mth.sin(devant);
        }
        f += h * Mth.sin(pente);
        haut += h * Mth.cos(pente);
        float droit = w > 0 ? Math.min(1, w / 0.2F) : 0;
        x -= f * Mth.sin(tour) * (1 - droit);
        avant += f * Mth.lerp(droit, Mth.cos(tour), 1);
        // Les pattes passent à côté de la tête, puis se rejoignent dans les mains.
        if (w > 0) {
            float patte = Math.min(1, w / 0.12F), serre = Mth.clamp((w - epaule) / 0.4F, 0, 1);
            x = Mth.lerp(patte * Math.min(1, Math.abs(s) / 0.08F), x, Math.max(x, Mth.lerp(serre, 0.33F, 0.22F)) - dessus * 0.05F);
        }
        return new Vector3f(-Math.signum(s) * x, bas - haut + 0.01F, 0.24F - avant);
    }

    /** Une partie du corps, et par point : combien il ballotte de haut en bas, d'avant en arrière et de côté, et en tournant. */
    private record Souple(CarcasseClient.Morceau m, float[] p) {}

    /** Sur les épaules : les deux bouts battent, les pattes se balancent, le milieu tient presque en place. */
    private static Vector3f poids(float s, float h, float w) {
        float bout = Math.max(0, Math.abs(s) - 0.22F), patte = Math.max(0, w - 0.2F);
        bout = bout * bout * 2.2F / (1 + bout);
        return new Vector3f(0.12F + bout, 0.05F + 0.25F * bout + 0.35F * patte, -Math.signum(s) * bout);
    }

    private static void dessine(PoseStack ps, MultiBufferSource buffers, Charge c, List<Souple> forme, float partiel, float pas, int lum) {
        float haut = Mth.lerp(partiel, c.mouAvant[0], c.mou[0]) + pas * 0.12F, long1 = Mth.lerp(partiel, c.mouAvant[1], c.mou[1]);
        float cote = Mth.lerp(partiel, c.mouAvant[2], c.mou[2]), tour = Mth.lerp(partiel, c.mouAvant[3], c.mou[3]);
        List<CarcasseClient.Morceau> out = new ArrayList<>(forme.size());
        for (Souple d : forme) {
            float[] f = d.m.f().clone();
            for (int i = 0, k = 0; i < f.length; i += 8, k += 3) {
                f[i] += cote * d.p[k + 1];
                f[i + 1] += haut * d.p[k];
                f[i + 2] += long1 * d.p[k + 1] + tour * d.p[k + 2];
            }
            out.add(new CarcasseClient.Morceau(d.m.type(), f, d.m.i()));
        }
        CarcasseClient.dessine(ps, buffers, out, new Vector3f(), lum);
    }

    /** Le poids du corps suit en retard les mouvements du porteur : sauts, chutes, départs, arrêts et virages. */
    private static void ballotte(Charge c, LivingEntity p) {
        double[] v = {p.getX() - p.xo, p.getY() - p.yo, p.getZ() - p.zo};
        float cap = p.yBodyRot * Mth.DEG_TO_RAD, vire = c.suivi ? Mth.wrapDegrees(p.yBodyRot - c.cap) * Mth.DEG_TO_RAD : 0;
        double ax = c.suivi ? Mth.clamp(v[0] - c.allure[0], -0.5, 0.5) : 0, ay = c.suivi ? Mth.clamp(v[1] - c.allure[1], -0.7, 0.7) : 0, az = c.suivi ? Mth.clamp(v[2] - c.allure[2], -0.5, 0.5) : 0;
        System.arraycopy(v, 0, c.allure, 0, 3);
        c.cap = p.yBodyRot;
        c.suivi = true;
        // Dans le repère du buste : x à gauche, y vers le bas, z vers l'arrière.
        double avant = -Math.sin(cap) * ax + Math.cos(cap) * az, gauche = Math.cos(cap) * ax + Math.sin(cap) * az;
        float vif = (float) Math.hypot(v[0], v[2]);
        float mou = c.pendu ? 1.4F : 1;
        pousse(c, 0, (float) ay * 1.2F, 1);
        pousse(c, 1, (float) (avant * 1.6 + ay * (c.pendu ? 0.35 : 0.15)) * mou, 0.75F);
        pousse(c, 2, (float) (-gauche * 1.6 + vire * vif * 0.8) * mou, 0.75F);
        pousse(c, 3, Mth.clamp(vire, -0.5F, 0.5F) * 0.35F, 0.7F);
    }

    /** Un ressort amorti. */
    private static void pousse(Charge c, int i, float force, float max) {
        c.mouAvant[i] = c.mou[i];
        c.vite[i] += force - c.mou[i] * 0.2F - c.vite[i] * 0.16F;
        c.mou[i] = Mth.clamp(c.mou[i] + c.vite[i], -max, max);
        if (Math.abs(c.mou[i]) >= max) c.vite[i] *= -0.3F;
    }

    // ---- vu de l'extérieur ----

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (!porte(entity) || entity.isPassenger()) return;
        Charge c = CHARGES.get(entity.getId());
        if (c.pendu) {
            // Un seul bras, un peu écarté ; il marche normalement.
            model.rightArm.xRot = model.rightArm.xRot * 0.25F - 0.42F;
            model.rightArm.yRot = 0;
            model.rightArm.zRot = 0.2F;
            if (model instanceof PlayerModel<?> pm) pm.rightSleeve.copyFrom(model.rightArm);
            return;
        }
        float a = Math.max(PENCHE, model.body.xRot), haut = 12 - 12 * Mth.cos(a), avant = -12 * Mth.sin(a) + (entity.isCrouching() ? 4 : 0);
        float bas = entity.isCrouching() ? 3.2F : 0;
        model.body.xRot = a;
        model.body.y = haut + bas;
        model.body.z = avant;
        model.head.y = haut + bas;
        model.head.z = avant;
        // Chaque main tient les pattes qui passent de son côté.
        for (int i = 0; i < 2; i++) {
            var bras = i == 0 ? model.rightArm : model.leftArm;
            float cote = i == 0 ? -1 : 1;
            bras.x = 5 * cote;
            bras.y = haut + bas + 2 * Mth.cos(a);
            bras.z = avant + 2 * Mth.sin(a);
            float[] r = fr.pandoramc.defibrillateur.client.DefibrillateurClient.angles(new Vector3f(c.mains[i]).sub(0.3125F * cote, 0.125F, 0).rotateX(a).normalize());
            bras.setRotation(r[0], 0, r[1]);
        }
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            pm.jacket.copyFrom(model.body);
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
        }
    }

    public static final class CorpsLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public CorpsLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Charge c = CHARGES.get(player.getId());
            List<Souple> forme = c == null || player.isInvisible() ? null : forme(c, player);
            if (forme == null) return;
            pose.pushPose();
            if (c.pendu) {
                getParentModel().rightArm.translateAndRotate(pose);
                pose.translate(-0.0625F, 0.56F, 0);
                // Elle pend toujours droit, et se balance avec les pas.
                var bras = getParentModel().rightArm;
                pose.mulPose(new Matrix4f().rotateZYX(bras.zRot, bras.yRot, bras.xRot).invert());
                pose.mulPose(com.mojang.math.Axis.XP.rotation(Mth.sin(limbSwing * 0.6662F - 0.6F) * 0.3F * Math.min(1, limbSwingAmount)));
            } else getParentModel().body.translateAndRotate(pose);
            dessine(pose, buffers, c, forme, partialTick, Mth.cos(limbSwing * 1.3324F) * Math.min(1, limbSwingAmount), light);
            pose.popPose();
        }
    }

    // ---- 1re personne ----

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (porte(Minecraft.getInstance().player)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || CHARGES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !porte(p) || event.getCamera().isDetached() || mc.getCameraEntity() != p) return;
        float partiel = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = event.getPoseStack();
        int lum = LevelRenderer.getLightColor(p.level(), BlockPos.containing(p.getEyePosition()));
        // La marche balance un peu la charge.
        float pas = Mth.lerp(partiel, p.walkDistO, p.walkDist), balance = Mth.sin(pas * Mth.PI) * Mth.lerp(partiel, p.oBob, p.bob);
        Charge charge = CHARGES.get(p.getId());
        List<Souple> forme = forme(charge, p);
        Vector3f main = new Vector3f(charge.pendu ? MAIN_PENDU : MAIN);
        float saute = Mth.lerp(partiel, charge.mouAvant[0], charge.mou[0]) * 0.08F + Math.abs(balance) * 0.1F;
        // Les bras suivent presque le regard : en baissant les yeux, on voit un peu mieux ce qu'on porte.
        Matrix4f vue = new Matrix4f().rotateY((180 - p.getViewYRot(partiel)) * Mth.DEG_TO_RAD).rotateX(-p.getViewXRot(partiel) * 0.8F * Mth.DEG_TO_RAD);
        if (forme != null) {
            ps.pushPose();
            ps.mulPose(vue);
            ps.translate(balance * 0.1F, -saute, 0);
            if (charge.pendu) {
                // Ses pattes sortent du bas du poing.
                ps.translate(main.x + 0.07F, main.y - 0.03F, main.z + 0.02F);
                ps.mulPose(com.mojang.math.Axis.ZP.rotation(balance * 1.5F));
                ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-35));
                ps.scale(charge.taille, charge.taille, charge.taille);
            }
            ps.scale(-ECHELLE, -ECHELLE, ECHELLE);
            dessine(ps, buffers, charge, charge.bouts, partiel, 0, lum);
            ps.popPose();
        }
        DepeceurClient.brasLeves(ps, buffers, p, vue, main.add(0, -saute, 0), balance * 0.1F, charge.pendu, lum);
        buffers.endBatch();
    }

    /** Le jeu resserre la vue de quelqu'un de ralenti : pas ici. */
    @SubscribeEvent
    public static void onVue(net.neoforged.neoforge.client.event.ComputeFovModifierEvent event) {
        if (porte(event.getPlayer())) event.setNewFovModifier(1);
    }

    // ---- les mains prises ----

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!porte(mc.player)) return;
        if (event.isUseItem() && mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK && Portage.passage(mc.level.getBlockState(b.getBlockPos()))) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isUseItem()) PacketDistributor.sendToServer(new Portage.Poser());
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (CHARGES.isEmpty() || mc.level == null) return;
        CHARGES.entrySet().removeIf(e -> e.getValue().level != mc.level);
        if (!mc.isPaused()) CHARGES.forEach((id, c) -> {
            if (mc.level.getEntity(id) instanceof LivingEntity p) ballotte(c, p);
        });
        if (!porte(mc.player)) return;
        mc.options.keySprint.setDown(false);
        mc.player.setSprinting(false);
        // Les deux mains tiennent le corps : on ne change pas d'objet.
        mc.player.getInventory().selected = CHARGES.get(mc.player.getId()).main;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        CHARGES.clear();
    }
}

package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.defibrillateur.client.DefibrillateurClient;
import fr.pandoramc.mob.Corps;
import fr.pandoramc.mob.Portage;
import net.minecraft.Util;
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
    /** La pente du dos. */
    private static final float DOS = 0.55F;
    /** À la 1re personne, la main droite : sur les pattes, ou au bout du bras qui tient une petite bête. */
    private static final Vector3f MAIN = new Vector3f(0.31F, -0.42F, -0.88F), MAIN_PENDU = new Vector3f(0.36F, -0.1F, -0.95F);
    /** De l'épaule du porteur à sa main. */
    private static final float PRISE = 0.52F, CARREAU = 0.11F;
    private static final float ECHELLE = 0.9375F;

    private static final class Charge {
        final ClientLevel level;
        final CompoundTag corps;
        /** Le corps plié, dans le repère du buste (x à gauche, y vers le bas, z vers l'arrière), en blocs. Null tant qu'il n'est pas prêt. */
        @Nullable Ensemble forme;
        /** À la 1re personne : seulement les pattes, devant lui. */
        Ensemble bouts = new Ensemble();
        /** S'il le tient par les pattes : le corps entier sur ses bras, le temps de le soulever, et sa taille. */
        Ensemble souleve = new Ensemble();
        float tailleSouleve = 1;
        /** Le milieu du corps couché, à partir de l'endroit où il se tenait, et sa demi-largeur, tourné vers le sud. */
        final Vector3f milieu = new Vector3f();
        float large = 0.4F;
        /** Sa tête est du côté gauche du porteur : du même côté qu'au sol quand il l'a pris. */
        boolean gauche;
        /** Le geste en cours ({@link Portage#LEVE}, {@link Portage#POSE}), depuis quand, et où est le corps au sol. */
        int geste = Portage.RIEN;
        long debut;
        int porteur;
        Vec3 lieu = Vec3.ZERO;
        float cap0;
        /** La case choisie pendant qu'il a les mains prises ; -1 : aucune. */
        int voulu = -1;
        /** Ce que tiennent la main droite et la gauche, dans le même repère. */
        final Vector3f[] mains = {new Vector3f(-0.22F, 0.42F, -0.42F), new Vector3f(0.22F, 0.42F, -0.42F)};
        /** Une petite bête pend au bout d'une main, la tête en bas. */
        boolean pendu = false;
        /** Sa taille à la 1re personne, pour la voir en entier. */
        float taille = 1;
        /** À la 1re personne, il la porte couchée sur ses deux bras. */
        boolean bras;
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
        Charge c = CHARGES.get(v.joueur());
        if (v.geste() != Portage.POSE) {
            if (v.corps().isEmpty()) {
                CHARGES.remove(v.joueur());
                if (c != null && c.voulu >= 0 && mc.player != null && mc.player.getId() == v.joueur()) mc.player.getInventory().selected = c.voulu;
                return;
            }
            CHARGES.put(v.joueur(), c = new Charge(mc.level, v.corps(), mc.player == null ? 0 : mc.player.getInventory().selected));
        }
        if (c == null) return;
        c.geste = v.geste();
        if (c.forme != null) c.forme.roule = Float.NaN;
        c.bouts.roule = c.souleve.roule = Float.NaN;
        c.debut = Util.getMillis();
        c.lieu = v.lieu();
        c.porteur = v.joueur();
        c.cap0 = v.cap();
    }

    // ---- charger et poser ----

    /** Où en est le geste, dans le sens où il charge le corps : 0 au sol, 1 sur les épaules. */
    private static float temps(Charge c) {
        if (c.geste == Portage.RIEN) return 1;
        float t = Mth.clamp((Util.getMillis() - c.debut) / (Portage.DUREE * 50F), 0, 1);
        if (c.geste == Portage.POSE) return 1 - t;
        if (t >= 1) c.geste = Portage.RIEN;
        return t;
    }

    private static float doux(float x) {
        x = Mth.clamp(x, 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** De combien il est à genoux. */
    private static float genoux(float t) {
        return t < 0.45F ? doux(t / 0.22F) : 1 - doux((t - 0.45F) / 0.5F);
    }

    /** De combien le corps est monté sur ses épaules. */
    private static float monte(float t) {
        return Mth.clamp((t - 0.3F) / 0.62F, 0, 1);
    }

    /** Les yeux descendent avec lui. */
    @Nullable
    public static Vec3 oeil(net.minecraft.world.entity.Entity entity, boolean dehors, Vec3 position, float partiel) {
        Charge c = dehors || CHARGES.isEmpty() || entity != Minecraft.getInstance().player ? null : CHARGES.get(entity.getId());
        if (c == null || c.geste == Portage.RIEN || entity.isPassenger()) return null;
        return position.add(0, -0.55 * genoux(temps(c)), 0);
    }

    @SubscribeEvent
    public static void onRegard(net.neoforged.neoforge.client.event.ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        Charge c = p == null || event.getCamera().isDetached() ? null : CHARGES.get(p.getId());
        if (c == null || c.geste == Portage.RIEN) return;
        // Il regarde ce qu'il fait.
        event.setPitch(Mth.lerp(genoux(temps(c)), event.getPitch(), Math.max(event.getPitch(), 42)));
    }

    /** Il ne marche pas pendant ce temps. */
    @SubscribeEvent
    public static void onBouge(net.neoforged.neoforge.client.event.MovementInputUpdateEvent event) {
        Charge c = CHARGES.get(event.getEntity().getId());
        if (c == null || c.geste == Portage.RIEN) return;
        event.getInput().leftImpulse = event.getInput().forwardImpulse = 0;
        event.getInput().jumping = false;
    }

    /** Le milieu du corps au sol : en tombant, il s'écarte de l'endroit où il se tenait. */
    private static Vec3 milieu(Charge c) {
        Vector3f o = new Vector3f(c.milieu).rotateY(-c.cap0 * Mth.DEG_TO_RAD);
        return c.lieu.add(o.x, 0, o.z);
    }

    /** Du repère du corps couché au sol, tourné vers le sud, à celui de {@code ps}. */
    private static Matrix4f sol(Charge c, PoseStack ps) {
        Vec3 o = c.lieu.subtract(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        return new Matrix4f(ps.last().pose()).invert().translate((float) o.x, (float) o.y, (float) o.z).rotateY(-c.cap0 * Mth.DEG_TO_RAD);
    }

    public static boolean porte(@Nullable LivingEntity e) {
        return e instanceof Player && !CHARGES.isEmpty() && CHARGES.containsKey(e.getId());
    }

    // ---- la forme ----

    /** Un corps rien qu'à nous, tourné vers le sud, d'après ce qu'on en a gardé. */
    static @Nullable LivingEntity copie(CompoundTag tag, net.minecraft.world.level.Level level, int id, Vec3 place) {
        if (!(EntityType.create(tag, level).orElse(null) instanceof LivingEntity corps)) return null;
        // Un numéro à part, pour ne pas le confondre avec un vrai corps.
        corps.setId(id);
        corps.setPos(place);
        corps.setYRot(0);
        corps.setYBodyRot(0);
        corps.setYHeadRot(0);
        corps.setXRot(0);
        corps.yBodyRotO = corps.yHeadRotO = corps.yRotO = corps.xRotO = 0;
        // Le client ne les relit pas tout seul, et sa taille en fait partie.
        if (tag.contains("attributes", 9)) corps.getAttributes().load(tag.getList("attributes", 10));
        corps.setHealth(corps.getMaxHealth());
        return corps;
    }

    private static @Nullable Ensemble forme(Charge charge, Player porteur) {
        if (charge.forme != null || charge.essais > 3) return charge.forme;
        charge.essais++;
        LivingEntity corps = copie(charge.corps, charge.level, -1000 - porteur.getId(), porteur.position());
        PeauClient.Porte p = corps == null ? null : PeauClient.porte(corps, Corps.etat(corps));
        if (p == null) return null;
        Cubes cubes = new Cubes(p);
        PeauClient.Tronc t = p.modele().tronc();
        float[] v = p.modele().v();
        etendue(charge, p.tombe());
        float milieu = (t.u0() + t.u1()) / 2;
        Forme sens;
        if (v != null) sens = (x, y, z) -> new Vector3f(t.u(x, z), y, -t.v(x, z));
        // À deux pattes : allongé bien droit sur le ventre, la tête du même côté que les autres.
        else sens = (x, y, z) -> new Vector3f(-x, -z, y);
        Vector3f decale = new Vector3f(-milieu, 0, v == null ? 0 : v[0]);
        float centre = 0;
        if (v == null) {
            Vector3f bas = new Vector3f(99), haut = new Vector3f(-99);
            for (int i = 0; i < t.n(); i += 3) {
                Vector3f q = sens.place(t.faces()[i], t.faces()[i + 1], t.faces()[i + 2]);
                bas.min(q);
                haut.max(q);
            }
            decale.set(-(bas.x + haut.x) / 2, -bas.y, -haut.z);
            centre = -(bas.z + haut.z) / 2;
        }
        Pose forme = cubes.pose(sens, decale);
        float grand = v != null ? t.u1() - t.u0() : 0;
        if (v == null) {
            float s0 = 99, s1 = -99;
            for (int i = 0; i < forme.tout.length; i += 3) {
                s0 = Math.min(s0, forme.tout[i]);
                s1 = Math.max(s1, forme.tout[i]);
            }
            grand = s1 - s0;
        }
        charge.gauche = teteAGauche(charge, porteur, forme, p.tombe());
        charge.pendu = grand < 0.75F && (v == null || v[1] - v[0] < 0.4F);
        if (charge.pendu) {
            Ensemble plies = new Ensemble();
            pend(charge, forme, plies);
            float bas = 0.1F;
            for (Souple d : plies.l) for (int i = 1; i < d.m().f().length; i += 8) bas = Math.max(bas, d.m().f()[i]);
            charge.taille = Math.min(1, 0.46F / bas);
            charge.bouts = plies;
            return charge.forme = plies;
        }
        float bout = grand / 2 + 0.05F;
        Ensemble plies = new Ensemble();
        boolean humain = v == null && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(corps) instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> l && l.getModel() instanceof HumanoidModel<?>;
        List<Bloc> blocs = blocs(forme);
        Epaules e = v == null ? null : Epaules.de(blocs, p.modele().region().u0() - milieu, p.modele().region().u1() - milieu, v[2], Math.min(loin(forme, 1, bout), loin(forme, -1, bout)), v[1] - v[0]);
        // Un cou dressé se couche dans l'axe du corps, puis retombe.
        Forme cou = v == null ? null : cou(blocs, e, v[1] - v[0], 0, 1.7F);
        for (Bloc b : blocs) plies.ajoute(plie(b, null, cote(charge, b.pose, v == null ? allonge(b, grand / 2, humain) : e.baisse(e.tete(b) ? apres(cou, penche(e.s1, 0.5F)) : e.place(b, charge.gauche))), poids(b).mul(1, 1, charge.gauche ? -1 : 1)));
        // Où chaque main attrape les pattes, ou le corps s'il n'en a pas d'assez longues.
        for (int c = 0; c < 2; c++) {
            charge.mains[c].set(c == 0 ? -0.6F : 0.6F, -0.08F, 0.28F);
            if (v != null && e.loin > 0.3F) attrape(charge, e, c);
        }
        if (charge.gauche) {
            Vector3f m = new Vector3f(charge.mains[0]);
            charge.mains[0].set(charge.mains[1]).mul(-1, 1, 1);
            charge.mains[1].set(m).mul(-1, 1, 1);
        }
        if (v != null) profil(charge, blocs, e, v[1] - v[0]);
        else {
            boolean immense = grand > 2.1F;
            if (!immense) jambes(charge, cubes.pose(sens, new Vector3f(decale.x, decale.y, centre)), -1);
            // Sur ses bras, il est couché sur le dos.
            Pose dos = cubes.pose((x, y, z) -> sens.place(x, y, z).mul(1, -1, -1), new Vector3f(decale.x, 0, 0));
            if (immense) surLesBras(charge, blocs(dos));
            else souleve(charge, blocs(dos));
        }
        return charge.forme = plies;
    }

    /** Au sol, sa tête est-elle à gauche de celui qui le prend ? */
    private static boolean teteAGauche(Charge charge, Player porteur, Pose forme, PeauClient.Tronc tombe) {
        if (charge.geste != Portage.LEVE) return false;
        double n = 0, s = 0, x = 0, z = 0, sx = 0, sz = 0;
        for (int i = 0; i < forme.tout.length; i += 3) {
            float a = forme.tout[i], b = tombe.faces()[i], c = tombe.faces()[i + 2];
            n++;
            s += a;
            x += b;
            z += c;
            sx += a * b;
            sz += a * c;
        }
        Vector3f tete = new Vector3f((float) (sx - s * x / n), 0, (float) (sz - s * z / n)).rotateY(-charge.cap0 * Mth.DEG_TO_RAD);
        Vec3 droite = Vec3.directionFromRotation(0, porteur.getYRot() + 90);
        return tete.x * droite.x + tete.z * droite.z < 0;
    }

    /** La tête à gauche : le corps est couché sur l'autre flanc, tourné d'un demi-tour. */
    private static Forme cote(Charge charge, Pose pose, Forme f) {
        if (!charge.gauche) return f;
        float bas = 99, haut = -99;
        for (int i = 1; i < pose.tout.length; i += 3) {
            bas = Math.min(bas, pose.tout[i]);
            haut = Math.max(haut, pose.tout[i]);
        }
        float h2 = bas + haut;
        return (s, h, w) -> f.place(s, h2 - h, w).mul(-1, 1, 1);
    }

    /** Où est le corps au sol, et de quelle largeur. */
    private static void etendue(Charge charge, PeauClient.Tronc tombe) {
        Vector3f bas = new Vector3f(99), haut = new Vector3f(-99), q = new Vector3f();
        for (int i = 0; i < tombe.n(); i += 3) {
            q.set(tombe.faces()[i], tombe.faces()[i + 1], tombe.faces()[i + 2]);
            bas.min(q);
            haut.max(q);
        }
        charge.milieu.set((bas.x + haut.x) / 2, 0, (bas.z + haut.z) / 2);
        charge.large = (haut.x - bas.x) / 2;
    }

    /** Les cubes d'un corps : les faces qui se touchent par un coin vont ensemble, et rien d'autre ne les déforme jamais. */
    private static final class Cubes {
        final PeauClient.Porte p;
        /** Le cube de chaque face, ses points, et le plus gros : lui porte la viande et les os. */
        final int[] cube;
        final Map<Integer, int[]> points = new HashMap<>();
        int tronc;

        Cubes(PeauClient.Porte p) {
            this.p = p;
            float[] f = p.modele().tronc().faces();
            int n = p.modele().tronc().n() / 12;
            cube = new int[n];
            // Un cube : des faces dessinées à la suite, qui partagent les mêmes 8 coins.
            java.util.Set<org.joml.Vector3i> coins = new java.util.HashSet<>();
            for (int q = 0, debut = 0; q < n; q++) {
                List<org.joml.Vector3i> face = new ArrayList<>();
                for (int i = q * 12; i < q * 12 + 12; i += 3) face.add(new org.joml.Vector3i(Math.round(f[i] * 2000), Math.round(f[i + 1] * 2000), Math.round(f[i + 2] * 2000)));
                long communs = face.stream().filter(coins::contains).count(), neufs = face.stream().filter(x -> !coins.contains(x)).distinct().count();
                if (q - debut >= 6 || communs < 2 && q > debut && !(q - debut == 1 && neufs == 4 && parallele(f, q - 1, q)) || coins.size() + neufs > 8) {
                    debut = q;
                    coins.clear();
                }
                coins.addAll(face);
                cube[q] = debut;
            }
            Map<Integer, List<Integer>> l = new HashMap<>();
            for (int q = 0; q < n; q++) for (int k = 0; k < 4; k++) l.computeIfAbsent(cube[q], x -> new ArrayList<>()).add(q * 4 + k);
            float gros = -1;
            for (var e : l.entrySet()) {
                points.put(e.getKey(), e.getValue().stream().mapToInt(x -> x).toArray());
                // Son vrai volume : un cou penché tient dans une grande boîte sans être gros.
                int o = e.getKey() * 12;
                Vector3f a = new Vector3f(f[o + 3] - f[o], f[o + 4] - f[o + 1], f[o + 5] - f[o + 2]), b = new Vector3f(f[o + 9] - f[o], f[o + 10] - f[o + 1], f[o + 11] - f[o + 2]);
                float volume = 0;
                a.cross(b);
                for (int k : e.getValue()) volume = Math.max(volume, Math.abs(b.set(f[k * 3] - f[o], f[k * 3 + 1] - f[o + 1], f[k * 3 + 2] - f[o + 2]).dot(a)));
                if (volume <= gros) continue;
                gros = volume;
                tronc = e.getKey();
            }
        }

        /** Deux faces opposées d'un même cube, dessinées à la suite. */
        private static boolean parallele(float[] f, int a, int b) {
            Vector3f[] n = new Vector3f[2];
            Vector3f[] c = {new Vector3f(), new Vector3f()};
            float grand = 0;
            for (int k = 0; k < 2; k++) {
                int i = (k == 0 ? a : b) * 12;
                Vector3f o = new Vector3f(f[i], f[i + 1], f[i + 2]), x = new Vector3f(f[i + 3], f[i + 4], f[i + 5]).sub(o), y = new Vector3f(f[i + 9], f[i + 10], f[i + 11]).sub(o);
                grand = x.lengthSquared() + y.lengthSquared();
                n[k] = x.cross(y);
                if (n[k].lengthSquared() < 1.0E-12F) return false;
                n[k].normalize();
                c[k].set(o).add(f[i + 6], f[i + 7], f[i + 8]).div(2);
            }
            Vector3f d = c[1].sub(c[0]);
            float l = d.length();
            return Math.abs(n[0].dot(n[1])) > 0.999F && l > 1.0E-4F && Math.abs(d.dot(n[0])) > 0.999F * l && l * l < 100 * grand;
        }

        /** Le corps debout, retourné par {@code sens} et décalé. */
        Pose pose(Forme sens, Vector3f decale) {
            float[] f = p.modele().tronc().faces(), tout = new float[p.modele().tronc().n()];
            for (int i = 0; i < tout.length; i += 3) pose(sens.place(f[i], f[i + 1], f[i + 2]).add(decale), tout, i);
            Rigide viande = Rigide.entre(p.tombe().faces(), 3, f, 3, points.get(tronc));
            List<CarcasseClient.Double> l = new ArrayList<>();
            for (CarcasseClient.Double d : p.faces()) {
                float[] g = d.debout().clone();
                for (int i = 0; i < g.length; i += 8) {
                    Vector3f a = new Vector3f(g[i], g[i + 1], g[i + 2]), n = new Vector3f(g[i + 3], g[i + 4], g[i + 5]);
                    if (d.face()[i / 32] < 0 && viande != null) {
                        viande.place(a);
                        viande.tour().transform(n);
                    }
                    pose(sens.place(a.x, a.y, a.z).add(decale), g, i);
                    pose(sens.place(n.x, n.y, n.z), g, i + 3);
                }
                l.add(new CarcasseClient.Double(new CarcasseClient.Morceau(d.m().type(), g, d.m().i()), g, d.face()));
            }
            return new Pose(this, l, tout);
        }

        private static void pose(Vector3f v, float[] f, int i) {
            f[i] = v.x;
            f[i + 1] = v.y;
            f[i + 2] = v.z;
        }
    }

    /** Le corps en long, en épaisseur et du ventre vers les pattes ; et tous les points de ses cubes entiers, même entamés. */
    private record Pose(Cubes cubes, List<CarcasseClient.Double> l, float[] tout) {}

    /** Un cube du corps, ou ce qu'on en voit ; ses limites sont celles du cube entier. */
    private record Bloc(Pose pose, int cube, CarcasseClient.Morceau m, float s0, float s1, float h0, float h1, float w0, float w1) {
        float s() {
            return (s0 + s1) / 2;
        }

        float h() {
            return (h0 + h1) / 2;
        }

        float w() {
            return (w0 + w1) / 2;
        }
    }

    private static List<Bloc> blocs(Pose pose) {
        List<Bloc> out = new ArrayList<>();
        for (CarcasseClient.Double d : pose.l) {
            Map<Integer, List<Integer>> groupes = new java.util.LinkedHashMap<>();
            for (int q = 0; q < d.face().length; q++) groupes.computeIfAbsent(d.face()[q] < 0 ? pose.cubes.tronc : pose.cubes.cube[d.face()[q]], x -> new ArrayList<>()).add(q);
            groupes.forEach((cube, g) -> {
                float[] r = new float[g.size() * 32], b = {99, -99, 99, -99, 99, -99};
                int[] t = new int[g.size() * 12];
                for (int k = 0; k < g.size(); k++) {
                    System.arraycopy(d.m().f(), g.get(k) * 32, r, k * 32, 32);
                    System.arraycopy(d.m().i(), g.get(k) * 12, t, k * 12, 12);
                }
                for (int k : pose.cubes.points.get(cube)) for (int a = 0; a < 3; a++) {
                    b[a * 2] = Math.min(b[a * 2], pose.tout[k * 3 + a]);
                    b[a * 2 + 1] = Math.max(b[a * 2 + 1], pose.tout[k * 3 + a]);
                }
                out.add(new Bloc(pose, cube, new CarcasseClient.Morceau(d.m().type(), r, t), b[0], b[1], b[2], b[3], b[4], b[5]));
            });
        }
        return out;
    }

    /** Quelqu'un à deux jambes : le tronc en travers des épaules, la tête et les jambes pendent de chaque côté, sans se plier ailleurs. */
    private static Forme allonge(Bloc b, float demi, boolean humain) {
        float cote = Math.signum(b.s()), pli = demi * (cote > 0 ? 0.45F : 0.25F);
        return humain && Math.abs(b.s()) > pli ? penche(cote * pli, cote * 0.5F) : PortageClient::droit;
    }

    private static Forme apres(Forme a, Forme b) {
        return (s, h, w) -> {
            Vector3f p = a.place(s, h, w);
            return b.place(p.x, p.y, p.z);
        };
    }

    /** Tout droit en travers des épaules, le dos posé sur celui du porteur. */
    private static Vector3f droit(float s, float h, float w) {
        return new Vector3f(-s, h * -Mth.cos(DOS) - w * Mth.sin(DOS) + 0.01F, 0.24F - w * Mth.cos(DOS) + h * Mth.sin(DOS));
    }

    /** Ce qui dépasse à partir de là retombe de cet angle. */
    private static Forme penche(float pli, float a) {
        Vector3f axe = droit(pli, 0.12F, 0);
        return (s, h, w) -> {
            Vector3f p = droit(s, h, w).sub(axe);
            return new Vector3f(p.x * Mth.cos(a) + p.y * Mth.sin(a), p.y * Mth.cos(a) - p.x * Mth.sin(a), p.z).add(axe);
        };
    }

    /**
     * Une bête à quatre pattes sur les épaules : le tronc droit derrière la nuque (de {@code s0} à {@code s1}), la tête et la queue qui
     * retombent, et chaque patte d'un bloc par-dessus l'épaule, pliée au genou, vers les mains. {@code entre} : entre les pattes de
     * dessous et de dessus ; {@code loin} : leur longueur.
     */
    private record Epaules(float s0, float s1, float entre, float loin, float arriere, float avant, float bas) {
        private static final float GENOU = 0.36F;

        static Epaules de(List<Bloc> blocs, float s0, float s1, float entre, float loin, float dos) {
            // Un gros corps s'appuie plus bas dans le dos.
            Epaules e = new Epaules(s0, s1, entre, loin, s0, s1, Mth.clamp((dos - 0.35F) * 0.45F, 0, 0.26F));
            float[] s = new float[2], n = new float[2];
            for (Bloc b : blocs) if (e.estPatte(b)) {
                int k = b.s() > (s0 + s1) / 2 ? 1 : 0;
                s[k] += b.s() * (b.w1 - b.w0);
                n[k] += b.w1 - b.w0;
            }
            return new Epaules(s0, s1, entre, loin, n[0] > 0 ? s[0] / n[0] : s0, n[1] > 0 ? s[1] / n[1] : s1, e.bas);
        }

        boolean estPatte(Bloc b) {
            return b.w() > 0.02F && b.s() > s0 - 0.2F && b.s() < s1 + 0.2F && b.w1 > loin * 0.2F && b.h1 - b.h0 < entre * 1.2F;
        }

        Forme baisse(Forme f) {
            return (s, h, w) -> f.place(s, h, w).add(0, bas, 0);
        }

        boolean tete(Bloc b) {
            return b.s() > s1 && !estPatte(b);
        }

        Forme place(Bloc b, boolean retourne) {
            if (estPatte(b)) return patte(b.s() > (s0 + s1) / 2 ? 1 : -1, b.h() > entre != retourne ? entre * 1.5F : entre * 0.5F, b.w() > GENOU);
            return b.s() < s0 ? penche(s0, -0.5F) : PortageClient::droit;
        }

        Forme patte(int cote, float hm, boolean pied) {
            float hanche = cote > 0 ? avant : arriere, x = Math.abs(hanche), serre = Mth.clamp((x - 0.36F) / Math.max(0.3F, loin), -0.4F, 0.6F) * cote;
            Vector3f o = droit(hanche, hm, 0);
            return (s, h, w) -> {
                float y = h - hm, a = 0.12F, devant, haut;
                if (pied) {
                    // Sous le genou, elle retombe devant lui.
                    float b = 1.05F, l = w - GENOU;
                    devant = GENOU * Mth.cos(a) + l * Mth.cos(b) + y * Mth.sin(b);
                    haut = -GENOU * Mth.sin(a) - l * Mth.sin(b) + y * Mth.cos(b);
                } else {
                    devant = w * Mth.cos(a) + y * Mth.sin(a);
                    haut = -w * Mth.sin(a) + y * Mth.cos(a);
                }
                float d = hanche - s;
                return new Vector3f(d * Mth.cos(serre) + devant * Mth.sin(serre), -haut, d * Mth.sin(serre) - devant * Mth.cos(serre)).add(o);
            };
        }
    }

    /** Le creux de cette main, dans le repère du corps : un peu en deçà du bout du poing. */
    private static Vector3f tenu(Charge charge, float cote) {
        return new Vector3f(MAIN.x * cote, -MAIN.y - 0.02F, MAIN.z + 0.03F).div(ECHELLE * charge.taille);
    }

    private static final Vector3f RAIDE = new Vector3f(0.1F, 0.12F, 0);

    /** À la 1re personne, une bête à quatre pattes : entière, de profil, le ventre posé sur ses deux mains et les pattes qui pendent. */
    private static void profil(Charge charge, List<Bloc> blocs, Epaules e, float dos) {
        charge.bras = true;
        float s0 = 99, s1 = -99, h0 = 99, h1 = -99;
        for (Bloc b : blocs) {
            s0 = Math.min(s0, b.s0);
            s1 = Math.max(s1, b.s1);
            h0 = Math.min(h0, b.h0);
            h1 = Math.max(h1, b.h1);
        }
        float k = Math.min(1, Math.min(1.5F / (s1 - s0), 0.46F / dos)), sm = (s0 + s1) / 2, hm = (h0 + h1) / 2;
        // Le dos un peu plus loin que le ventre : il repose contre ses avant-bras.
        Matrix4f tourne = new Matrix4f().rotateX(0.35F);
        Vector3f main = new Vector3f(0, -MAIN.y + 0.03F, MAIN.z - 0.1F).div(ECHELLE * k);
        Forme f = (s, h, w) -> tourne.transformPosition(new Vector3f(sm - s, w, hm - h)).add(main);
        // La tête, sans vie, retombe devant lui.
        Forme tete = apres(cou(blocs, e, dos, 0.4F, 1.1F), f);
        for (Bloc b : blocs) charge.bouts.ajoute(plie(b, null, cote(charge, b.pose, e.tete(b) ? tete : f), RAIDE));
        charge.taille = k;
    }

    /** La tête et le cou, tournés d'un bloc à leur base pour pencher de cet angle sous la ligne du dos. */
    private static Forme cou(List<Bloc> blocs, Epaules e, float dos, float angle, float max) {
        float ps = e.s1 - 0.04F, pw = -dos * 0.6F, vs = 0, vw = 0;
        for (Bloc b : blocs) if (e.tete(b)) {
            float gros = (b.s1 - b.s0) * (b.w1 - b.w0) * (b.h1 - b.h0);
            vs += gros * (b.s() - ps);
            vw += gros * (b.w() - pw);
        }
        float a = Mth.clamp(angle - (float) Mth.atan2(vw, vs), 0, max), cos = Mth.cos(a), sin = Mth.sin(a);
        return (s, h, w) -> new Vector3f(ps + (s - ps) * cos - (w - pw) * sin, h, pw + (s - ps) * sin + (w - pw) * cos);
    }

    /** À la 1re personne, un géant : couché en travers sur ses deux mains. */
    private static void surLesBras(Charge charge, List<Bloc> blocs) {
        charge.bras = true;
        charge.taille = travers(charge, charge.bouts, blocs);
    }

    private static void souleve(Charge charge, List<Bloc> blocs) {
        charge.tailleSouleve = travers(charge, charge.souleve, blocs);
    }

    /** Rend sa taille. */
    private static float travers(Charge charge, Ensemble out, List<Bloc> blocs) {
        // Le flanc qui est en haut au sol reste en haut dans ses bras : il ne se retourne pas en montant.
        Pose pose = blocs.getFirst().pose;
        float[] tombe = pose.cubes.p.tombe().faces();
        double n = 0, haut = 0, y = 0, hy = 0;
        for (int i = 0; i < tombe.length && i < pose.tout.length; i += 3) {
            n++;
            haut += pose.tout[i + 1];
            y += tombe[i + 1];
            hy += pose.tout[i + 1] * tombe[i + 1];
        }
        final int sens = hy * n < haut * y ? -1 : 1;
        float s0 = 99, s1 = -99, h0 = 99, h1 = -99, w0 = 99;
        for (Bloc b : blocs) {
            s0 = Math.min(s0, b.s0);
            s1 = Math.max(s1, b.s1);
            h0 = Math.min(h0, sens > 0 ? b.h0 : -b.h1);
            h1 = Math.max(h1, sens > 0 ? b.h1 : -b.h0);
            w0 = Math.min(w0, sens > 0 ? b.w0 : -b.w1);
        }
        float k = Math.min(1, Math.min(1.5F / (s1 - s0), 0.6F / (h1 - h0))), sm = (s0 + s1) / 2, bas = h0, dos = w0;
        Matrix4f tourne = new Matrix4f().rotateX(0.25F);
        Vector3f main = new Vector3f(0, -MAIN.y + 0.06F, MAIN.z + 0.24F).div(ECHELLE * k);
        Forme f = (s, h, w) -> tourne.transformPosition(new Vector3f(sm - s, bas - h * sens, dos - w * sens)).add(main);
        for (Bloc b : blocs) out.ajoute(plie(b, null, cote(charge, b.pose, f), RAIDE));
        return k;
    }

    /** À la 1re personne, quelqu'un à deux jambes : elles passent par-dessus les épaules, une dans chaque main ; le reste est dans le dos. */
    private static void jambes(Charge charge, Pose forme, int cote) {
        float fin = 0;
        for (CarcasseClient.Double m : forme.l) for (int i = 0; i < m.debout().length; i += 8) fin = Math.max(fin, m.debout()[i] * cote);
        final float demi = fin, prise = fin - 0.22F, wm = 0;
        charge.taille = Math.min(1, 1F / fin);
        for (int c = -1; c <= 1; c += 2) {
            final int g = c;
            float h0 = 0, w0 = 0;
            int n = 0;
            for (CarcasseClient.Double m : forme.l) for (int i = 0; i < m.debout().length; i += 8) if (m.debout()[i] * cote > fin * 0.6F && (m.debout()[i + 2] - wm) * g > 0) {
                h0 += m.debout()[i + 1];
                w0 += m.debout()[i + 2];
                n++;
            }
            if (n == 0) continue;
            // Les bras qui pendent ne sont pas des jambes.
            final float pied = h0 / n;
            // De quel côté de l'écran arrive cette jambe.
            float x = cote * g;
            Matrix4f tourne = new Matrix4f().rotateY(x * 0.25F).rotateX(0.5F).rotateY(-cote * Mth.HALF_PI);
            Vector3f main = tenu(charge, x), ancre = tourne.transformPosition(new Vector3f(-prise * cote, -h0 / n, -w0 / n));
            Forme f = (s, h, w) -> tourne.transformPosition(new Vector3f(-s, -h, -w)).sub(ancre).add(main);
            for (Bloc b : blocs(forme)) {
                Garde ici = (s, h, w) -> (b.w1 - b.w0 > 0.3F ? w - wm : b.w() - wm) * g > 0 && Math.abs(b.h() - pied) < 0.25F;
                Garde vu = (s, h, w) -> s * cote > demi * 0.22F;
                charge.bouts.ajoute(plie(b, (s, h, w) -> ici.garde(s, h, w) && vu.garde(s, h, w), f, RAIDE));
            }
        }
    }

    private interface Hauteur {
        boolean garde(float h);
    }

    /** Jusqu'où vont les pattes de ce côté du corps. */
    private static float loin(Pose forme, float cote, float bout) {
        float loin = 0;
        for (CarcasseClient.Double m : forme.l) for (int i = 0; i < m.debout().length; i += 8) if (m.debout()[i] * cote > 0 && Math.abs(m.debout()[i]) < bout) loin = Math.max(loin, m.debout()[i + 2]);
        return loin;
    }

    /** La moyenne, plus loin que {@code depuis} vers le bout des pattes : en long (axe 0) ou en hauteur (axe 1). */
    private static float moyenne(Pose forme, int axe, float depuis, Hauteur garde) {
        float s = 0;
        int n = 0;
        for (CarcasseClient.Double m : forme.l) for (int i = 0; i < m.debout().length; i += 8) if (m.debout()[i + 2] > depuis && garde.garde(m.debout()[i + axe])) {
            s += m.debout()[i + axe];
            n++;
        }
        return n == 0 ? 0 : s / n;
    }

    /** Tenue par les pattes de derrière (ou la queue si elle dépasse), les pattes couchées le long du corps, la tête en bas. Rien ne s'étire. */
    private static void pend(Charge charge, Pose forme, Ensemble out) {
        float loin = Math.max(0.02F, Math.max(loin(forme, 1, 100), loin(forme, -1, 100)));
        float avant = moyenne(forme, 0, loin * 0.5F, s -> s > 0), arriere = moyenne(forme, 0, loin * 0.5F, s -> s <= 0);
        List<Bloc> blocs = blocs(forme);
        List<Forme> formes = new ArrayList<>();
        List<Vector3f> points = new ArrayList<>();
        float haut = Float.MAX_VALUE;
        for (Bloc b : blocs) {
            Forme f = Vector3f::new;
            if (b.w() > loin * 0.12F && b.w1 > loin * 0.3F && b.s1 - b.s0 < 0.2F) {
                // La patte tourne à la hanche, d'un bloc.
                float cote = b.s() > 0 ? 1 : -1, pied = b.s() > 0 ? avant : arriere, cos = Mth.cos(1.2F), sin = Mth.sin(1.2F);
                f = (s, h, w) -> new Vector3f(pied + (s - pied) * cos + cote * w * sin, h, w * cos - cote * (s - pied) * sin);
            }
            formes.add(f);
            for (int k : b.pose.cubes.points.get(b.cube)) {
                Vector3f p = f.place(b.pose.tout[k * 3], b.pose.tout[k * 3 + 1], b.pose.tout[k * 3 + 2]);
                haut = Math.min(haut, p.x);
                points.add(p);
            }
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
        for (int i = 0; i < blocs.size(); i++) {
            Forme f = formes.get(i);
            out.ajoute(plie(blocs.get(i), null, (s, h, w) -> {
                Vector3f p = f.place(s, h, w);
                return new Vector3f(p.z - w0, p.x - s0, h0 - p.y);
            }, new Vector3f()));
        }
    }

    private interface Forme {
        Vector3f place(float s, float h, float w);
    }

    private interface Garde {
        boolean garde(float s, float h, float w);
    }

    /** Pour une bête à quatre pattes : la hauteur de son ventre, celle de son dos, et sa demi-largeur. Null pour les autres. */
    static float @Nullable [] debout(LivingEntity corps) {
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

    /** La main de ce côté : sur les pattes, sans dépasser la longueur du bras. */
    private static void attrape(Charge charge, Epaules e, int c) {
        Vector3f epaule = new Vector3f(c == 0 ? -0.3125F : 0.3125F, 0.125F, 0), mieux = null;
        int cote = c == 0 ? 1 : -1;
        for (float w = 0.1F; w < e.loin - 0.04F; w += 0.03F) {
            Vector3f q = e.patte(cote, e.entre * 0.5F, w > Epaules.GENOU).place(cote > 0 ? e.avant : e.arriere, e.entre * 0.5F, w).add(0, e.bas, 0);
            if (q.distance(epaule) < PRISE + 0.1F) mieux = q;
        }
        if (mieux != null && mieux.distance(epaule) > 0.25F) charge.mains[c].set(mieux);
    }

    /** Un cube mis à sa place, d'un bloc ; seulement ce que {@code garde} accepte (null : tout), par petits carreaux. */
    private static @Nullable Souple plie(Bloc bloc, @Nullable Garde garde, Forme forme, Vector3f poids) {
        float[] f = bloc.m.f();
        List<float[]> out = new ArrayList<>();
        List<int[]> teintes = new ArrayList<>();
        for (int q = 0; q + 32 <= f.length; q += 32) {
            int a = garde == null ? 1 : Mth.clamp(Mth.ceil(Math.max(cote(f, q, 0, 1), cote(f, q, 3, 2)) / CARREAU), 1, 12), b = garde == null ? 1 : Mth.clamp(Mth.ceil(Math.max(cote(f, q, 0, 3), cote(f, q, 1, 2)) / CARREAU), 1, 12);
            for (int i = 0; i < a; i++) for (int j = 0; j < b; j++) {
                float[][] v = new float[4][8];
                for (int k = 0; k < 4; k++) {
                    float x = (i + (k == 1 || k == 2 ? 1 : 0)) / (float) a, y = (j + (k > 1 ? 1 : 0)) / (float) b;
                    for (int l = 0; l < 8; l++) v[k][l] = Mth.lerp(y, Mth.lerp(x, f[q + l], f[q + 8 + l]), Mth.lerp(x, f[q + 24 + l], f[q + 16 + l]));
                }
                if (garde != null && !garde.garde((v[0][0] + v[2][0]) / 2, (v[0][1] + v[2][1]) / 2, (v[0][2] + v[2][2]) / 2)) continue;
                float[] r = new float[32];
                int[] t = new int[12];
                for (int k = 0; k < 4; k++) {
                    Vector3f p = forme.place(v[k][0], v[k][1], v[k][2]), n = forme.place(v[k][0] + v[k][3], v[k][1] + v[k][4], v[k][2] + v[k][5]).sub(p);
                    if (n.lengthSquared() < 1.0E-6F) n.set(0, -1, 0);
                    n.normalize();
                    float[] w = {p.x / ECHELLE, p.y / ECHELLE, p.z / ECHELLE, n.x, n.y, n.z, v[k][6], v[k][7]};
                    System.arraycopy(w, 0, r, k * 8, 8);
                    System.arraycopy(bloc.m.i(), q / 8 * 3, t, k * 3, 3);
                }
                out.add(r);
                teintes.add(t);
            }
        }
        if (out.isEmpty()) return null;
        float[] r = new float[out.size() * 32];
        int[] t = new int[out.size() * 12];
        for (int k = 0; k < out.size(); k++) {
            System.arraycopy(out.get(k), 0, r, k * 32, 32);
            System.arraycopy(teintes.get(k), 0, t, k * 12, 12);
        }
        // Où est ce cube au sol.
        int[] points = bloc.pose.cubes.points.get(bloc.cube);
        float[] ici = new float[bloc.pose.tout.length];
        for (int k : points) {
            Vector3f p = forme.place(bloc.pose.tout[k * 3], bloc.pose.tout[k * 3 + 1], bloc.pose.tout[k * 3 + 2]).div(ECHELLE);
            ici[k * 3] = p.x;
            ici[k * 3 + 1] = p.y;
            ici[k * 3 + 2] = p.z;
        }
        return new Souple(new CarcasseClient.Morceau(bloc.m.type(), r, t), poids, Rigide.entre(ici, 3, bloc.pose.cubes.p.tombe().faces(), 3, points), bloc.cube == bloc.pose.cubes.tronc, forme.place(1, 0, 0).sub(forme.place(0, 0, 0)).normalize());
    }

    private static float cote(float[] f, int q, int a, int b) {
        float x = f[q + a * 8] - f[q + b * 8], y = f[q + a * 8 + 1] - f[q + b * 8 + 1], z = f[q + a * 8 + 2] - f[q + b * 8 + 2];
        return Mth.sqrt(x * x + y * y + z * z);
    }

    /** Un cube du corps ; combien il ballotte de haut en bas, d'avant en arrière et de côté, et en tournant ; et où il est au sol (null : une simple ligne). */
    private record Souple(CarcasseClient.Morceau m, Vector3f poids, @Nullable Rigide sol, boolean tronc, Vector3f axe) {}

    /** Tous les cubes d'un corps, et le plus gros : au sol, les autres sont placés par rapport à lui. */
    private static final class Ensemble {
        final List<Souple> l = new ArrayList<>();
        @Nullable Rigide tronc;
        /** Sa longueur, une fois porté. */
        Vector3f axe = new Vector3f(1, 0, 0);
        /** De combien il pivotait et roulait à l'image d'avant : il ne change pas de sens en route. */
        float lacet = Float.NaN, roule = Float.NaN;

        void ajoute(@Nullable Souple d) {
            if (d == null) return;
            l.add(d);
            if (d.sol != null && (d.tronc || tronc == null)) {
                tronc = d.sol;
                axe = d.axe;
            }
        }
    }

    /** Sur les épaules : les deux bouts battent, les pattes se balancent, le milieu tient presque en place. */
    private static Vector3f poids(Bloc b) {
        float s = b.s(), bout = Math.max(0, Math.abs(s) - 0.22F), patte = Math.max(0, b.w() - 0.2F);
        bout = bout * bout * 2.2F / (1 + bout);
        return new Vector3f(0.12F + bout, 0.05F + 0.25F * bout + 0.35F * patte, -Math.signum(s) * bout);
    }

    /** Le même angle, au plus près de celui d'avant. */
    private static float suite(float avant, float angle) {
        float d = Mth.wrapDegrees((Float.isNaN(avant) ? angle : angle - avant) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD;
        return Float.isNaN(avant) ? d : avant + d;
    }

    /** {@code arc} : de combien il passe au-dessus de l'épaule quand on le charge. */
    private static void dessine(PoseStack ps, MultiBufferSource buffers, Charge c, Ensemble forme, float partiel, float pas, float arc, float monte, int lum) {
        float haut = Mth.lerp(partiel, c.mouAvant[0], c.mou[0]) + pas * 0.12F, long1 = Mth.lerp(partiel, c.mouAvant[1], c.mou[1]);
        float cote = Mth.lerp(partiel, c.mouAvant[2], c.mou[2]), tour = Mth.lerp(partiel, c.mouAvant[3], c.mou[3]);
        Rigide tronc = monte < 1 ? forme.tronc : null;
        float q = tronc == null ? 1 : doux(monte), taille = 1;
        Quaternionf tourne = new Quaternionf(), retour = new Quaternionf();
        Vector3f la = new Vector3f();
        if (tronc != null) {
            // Tout le corps tourne et monte d'un bloc, puis chaque cube prend sa place par rapport au tronc.
            Matrix4f sol = sol(c, ps);
            Quaternionf entier = sol.getNormalizedRotation(new Quaternionf()).mul(tronc.tour());
            // Il pivote à plat pour s'orienter comme le porteur, en roulant sur lui-même : il reste couché en montant.
            Vector3f ciel = sol.transformDirection(new Vector3f(0, 1, 0)).normalize(), but = entier.transform(new Vector3f(forme.axe));
            float lacet = suite(forme.lacet, (float) Math.atan2(new Vector3f(forme.axe).cross(but).dot(ciel), forme.axe.dot(but) - forme.axe.dot(ciel) * but.dot(ciel)));
            Quaternionf plat = new Quaternionf().rotationAxis(lacet, ciel), penche = new Quaternionf().rotationTo(plat.transform(new Vector3f(forme.axe)), but);
            Quaternionf reste = new Quaternionf(penche).mul(plat).conjugate().mul(entier);
            float roule = suite(forme.roule, 2 * (float) Math.atan2(reste.x * forme.axe.x + reste.y * forme.axe.y + reste.z * forme.axe.z, reste.w));
            forme.lacet = lacet;
            forme.roule = roule;
            tourne = Rigide.part(penche, 1 - q).rotateAxis(lacet * (1 - q), ciel).rotateAxis(roule * (1 - q), forme.axe);
            retour = new Quaternionf(tronc.tour()).conjugate();
            taille = Mth.lerp(q, ECHELLE * sol.getScale(new Vector3f()).x, 1);
            sol.transformPosition(la.set(tronc.vers())).lerp(tronc.de(), q).sub(0, arc * Mth.sin(q * Mth.PI), 0);
        }
        List<CarcasseClient.Morceau> out = new ArrayList<>(forme.l.size());
        Vector3f p = new Vector3f(), n = new Vector3f();
        for (Souple d : forme.l) {
            float[] f = d.m.f().clone();
            Quaternionf ici = null;
            Vector3f ecart = null;
            if (tronc != null && d.sol != null) {
                ici = new Quaternionf(retour).mul(d.sol.tour());
                if (ici.w < 0) ici.mul(-1);
                ici = Rigide.part(ici, 1 - q);
                ecart = retour.transform(new Vector3f(d.sol.vers()).sub(tronc.vers())).div(ECHELLE).add(tronc.de()).lerp(d.sol.de(), q);
            }
            float dx = cote * d.poids.y * q, dy = haut * d.poids.x * q, dz = (long1 * d.poids.y + tour * d.poids.z) * q;
            for (int i = 0; i < f.length; i += 8) {
                p.set(f[i], f[i + 1], f[i + 2]);
                if (ici != null) ici.transform(p.sub(d.sol.de())).add(ecart);
                p.add(dx, dy, dz);
                if (tronc != null) {
                    tourne.transform(p.sub(tronc.de())).mul(taille).add(la);
                    n.set(f[i + 3], f[i + 4], f[i + 5]);
                    if (ici != null) ici.transform(n);
                    tourne.transform(n);
                    f[i + 3] = n.x;
                    f[i + 4] = n.y;
                    f[i + 5] = n.z;
                }
                f[i] = p.x;
                f[i + 1] = p.y;
                f[i + 2] = p.z;
            }
            out.add(new CarcasseClient.Morceau(d.m.type(), f, d.m.i()));
        }
        CarcasseClient.dessine(ps, buffers, out, new Vector3f(), lum);
    }

    /** Une petite bête se balance d'un bloc au bout de la main. */
    private static void balance(PoseStack ps, Charge c, float partiel) {
        ps.mulPose(com.mojang.math.Axis.XP.rotation(Mth.clamp(Mth.lerp(partiel, c.mouAvant[1], c.mou[1]), -1, 1) * 0.9F));
        ps.mulPose(com.mojang.math.Axis.ZP.rotation(-Mth.clamp(Mth.lerp(partiel, c.mouAvant[2], c.mou[2]), -1, 1) * 0.9F));
        ps.translate(0, Mth.lerp(partiel, c.mouAvant[0], c.mou[0]) * 0.06F, 0);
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

    /** Vrai pendant qu'on dessine ses bras à la 1re personne. */
    private static boolean brasSeuls;

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (brasSeuls || !porte(entity) || entity.isPassenger()) return;
        Charge c = CHARGES.get(entity.getId());
        float t = temps(c), g = c.geste == Portage.RIEN ? 0 : genoux(t);
        Vector3f[] vise = new Vector3f[2];
        if (c.pendu) {
            // Un seul bras, un peu écarté ; il marche normalement.
            model.rightArm.xRot = model.rightArm.xRot * 0.25F - 0.42F;
            model.rightArm.yRot = 0;
            model.rightArm.zRot = 0.2F;
            vise[0] = new Matrix4f().rotateZYX(model.rightArm.zRot, 0, model.rightArm.xRot).transformPosition(new Vector3f(-1, 10, 0)).add(model.rightArm.x, model.rightArm.y, model.rightArm.z);
        } else {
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
                Vector3f d = new Vector3f(c.mains[i]).sub(0.3125F * cote, 0.125F, 0).rotateX(a);
                vise[i] = new Vector3f(d).mul(16).add(bras.x, bras.y, bras.z);
                float[] r = DefibrillateurClient.angles(d.normalize());
                bras.setRotation(r[0], 0, r[1]);
            }
        }
        if (g > 0.001F || c.geste != Portage.RIEN) agenouille(model, (Player) entity, c, vise, g, doux(monte(t)));
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            pm.jacket.copyFrom(model.body);
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
            pm.rightPants.copyFrom(model.rightLeg);
            pm.leftPants.copyFrom(model.leftLeg);
        }
    }

    /** Il met les genoux à terre, passe les mains sous le corps et se relève avec, ou l'inverse. */
    private static void agenouille(HumanoidModel<?> model, Player p, Charge c, Vector3f[] vise, float g, float monte) {
        float partiel = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true), penche = 0.95F, cuisse = -DefibrillateurClient.cuisse(penche);
        Vector3f bassin = DefibrillateurClient.bassin(penche);
        float haut = bassin.y - DefibrillateurClient.DOS * Mth.cos(penche), avant = bassin.z - DefibrillateurClient.DOS * Mth.sin(penche);
        model.body.xRot = Mth.lerp(g, model.body.xRot, penche);
        model.body.y = Mth.lerp(g, model.body.y, haut);
        model.body.z = Mth.lerp(g, model.body.z, avant);
        model.head.y = Mth.lerp(g, model.head.y, haut);
        model.head.z = Mth.lerp(g, model.head.z, avant);
        model.head.xRot = Mth.lerp(g, model.head.xRot, 0.75F);
        for (int i = 0; i < 2; i++) {
            var jambe = i == 0 ? model.rightLeg : model.leftLeg;
            var bras = i == 0 ? model.rightArm : model.leftArm;
            jambe.y = Mth.lerp(g, jambe.y, bassin.y);
            jambe.z = Mth.lerp(g, jambe.z, bassin.z);
            jambe.setRotation(Mth.lerp(g, jambe.xRot, cuisse), Mth.lerp(g, jambe.yRot, i == 0 ? 0.12F : -0.12F), Mth.lerp(g, jambe.zRot, i == 0 ? 0.04F : -0.04F));
            if (g > 0.001F) Genou.plier(jambe, g * (Mth.HALF_PI - cuisse));
            Vector3f epaule = DefibrillateurClient.epaule(i, penche, 0);
            bras.x = Mth.lerp(g, bras.x, epaule.x);
            bras.y = Mth.lerp(g, bras.y, epaule.y);
            bras.z = Mth.lerp(g, bras.z, epaule.z);
            // La main suit le corps, du sol jusqu'à l'épaule.
            Vec3 d = milieu(c).subtract(p.getPosition(partiel));
            Vector3f sol = DepeceurClient.repere(p, partiel).invert().transformPosition(d.toVector3f().add(0, 0.12F, 0)).add(i == 0 ? -4 : 4, 0, 0);
            if (vise[i] == null) {
                // L'autre main l'aide au sol, puis revient.
                float r = g * (1 - monte);
                float[] a = DefibrillateurClient.angles(sol.sub(bras.x, bras.y, bras.z).normalize());
                bras.setRotation(Mth.lerp(r, bras.xRot, a[0]), bras.yRot, Mth.lerp(r, bras.zRot, a[1]));
                continue;
            }
            Vector3f but = sol.lerp(vise[i], Math.max(monte, 1 - g)).sub(bras.x, bras.y, bras.z);
            if (but.lengthSquared() < 1) continue;
            float[] a = DefibrillateurClient.angles(but.normalize());
            bras.setRotation(a[0], 0, a[1]);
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
            Ensemble forme = c == null || player.isInvisible() ? null : forme(c, player);
            if (forme == null) return;
            pose.pushPose();
            if (c.pendu) {
                getParentModel().rightArm.translateAndRotate(pose);
                pose.translate(-0.0625F, 0.56F, 0);
                // Elle pend toujours droit, et se balance avec les pas.
                var bras = getParentModel().rightArm;
                pose.mulPose(new Matrix4f().rotateZYX(bras.zRot, bras.yRot, bras.xRot).invert());
                pose.mulPose(com.mojang.math.Axis.XP.rotation(Mth.sin(limbSwing * 0.6662F - 0.6F) * 0.3F * Math.min(1, limbSwingAmount)));
                balance(pose, c, partialTick);
            } else getParentModel().body.translateAndRotate(pose);
            dessine(pose, buffers, c, forme, partialTick, Mth.cos(limbSwing * 1.3324F) * Math.min(1, limbSwingAmount), c.pendu ? 0 : 0.7F, c.geste == Portage.RIEN ? 1 : monte(temps(c)), light);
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
        Ensemble forme = forme(charge, p);
        Vector3f main = new Vector3f(charge.pendu ? MAIN_PENDU : MAIN);
        float saute = Mth.lerp(partiel, charge.mouAvant[0], charge.mou[0]) * 0.08F + Math.abs(balance) * 0.1F, monte = charge.geste == Portage.RIEN ? 1 : monte(temps(charge));
        // Les bras suivent presque le regard : en baissant les yeux, on voit un peu mieux ce qu'on porte.
        float bas = charge.geste == Portage.RIEN ? p.getViewXRot(partiel) : Mth.lerp(monte, event.getCamera().getXRot(), p.getViewXRot(partiel));
        Matrix4f vue = new Matrix4f().rotateY((180 - p.getViewYRot(partiel)) * Mth.DEG_TO_RAD).rotateX(-bas * 0.8F * Mth.DEG_TO_RAD);
        if (forme != null) {
            ps.pushPose();
            ps.mulPose(vue);
            ps.translate(balance * 0.1F, -saute, 0);
            if (charge.pendu) {
                // Ses pattes sortent du bas du poing.
                ps.translate(main.x - 0.06F, main.y - 0.03F, main.z - 0.02F);
                ps.mulPose(com.mojang.math.Axis.ZP.rotation(balance * 1.5F));
                // Elle pend droit vers le sol, même quand il baisse les yeux.
                ps.mulPose(com.mojang.math.Axis.XP.rotationDegrees(bas * 0.5F));
                ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-35));
            }
            boolean pattes = !charge.souleve.l.isEmpty();
            if (pattes && monte < 0.8F) {
                // Il le soulève entier dans ses bras, puis le passe par-dessus sa tête.
                ps.pushPose();
                float passe = doux((monte - 0.45F) / 0.35F);
                ps.translate(0, passe * 1.3F, passe * 0.5F);
                ps.scale(-ECHELLE * charge.tailleSouleve, -ECHELLE * charge.tailleSouleve, ECHELLE * charge.tailleSouleve);
                dessine(ps, buffers, charge, charge.souleve, partiel, 0, 0.1F, Math.min(1, monte / 0.55F), lum);
                ps.popPose();
            }
            if (!pattes || monte > 0.65F) {
                // Ses pattes retombent de chaque côté de sa tête, dans ses mains.
                if (pattes) ps.translate(0, 0.9F * (1 - doux((monte - 0.65F) / 0.3F)), 0);
                ps.scale(charge.taille, charge.taille, charge.taille);
                ps.scale(-ECHELLE, -ECHELLE, ECHELLE);
                if (charge.pendu) balance(ps, charge, partiel);
                dessine(ps, buffers, charge, charge.bouts, partiel, 0, charge.pendu ? 0 : 0.1F, pattes ? 1 : monte, lum);
            }
            ps.popPose();
        }
        if (charge.bras) main.add(-0.04F, -0.1F, -0.02F);
        main.add(balance * 0.1F, -saute, 0);
        Vector3f gauche = charge.pendu ? null : new Vector3f(balance * 0.2F - main.x, main.y, main.z);
        if (monte < 1) {
            // Du sol à leur place, avec le corps.
            Vector3f sol = new Matrix4f(vue).invert().transformPosition(milieu(charge).subtract(event.getCamera().getPosition()).toVector3f().add(0, 0.2F, 0));
            float q = doux(monte);
            if (!charge.souleve.l.isEmpty()) {
                // Les mains montent avec lui au-dessus de la tête, puis redescendent.
                q = doux(monte / 0.55F);
                main.y += 0.45F * Mth.sin(Mth.PI * Mth.clamp((monte - 0.45F) / 0.5F, 0, 1));
                gauche.y = main.y;
            }
            main = atteint(sol, 1).lerp(main, q);
            if (gauche != null) gauche = atteint(sol, -1).lerp(gauche, q);
        }
        // Ses bras sont posés ici un par un : pas de pose du corps par-dessus.
        brasSeuls = true;
        try {
            DepeceurClient.brasLeves(ps, buffers, p, vue, main, gauche, lum);
        } finally {
            brasSeuls = false;
        }
        buffers.endBatch();
    }

    /** Sa main tendue vers le corps au sol, sans allonger le bras. */
    private static Vector3f atteint(Vector3f sol, float cote) {
        Vector3f epaule = new Vector3f(0.5F * cote, -0.8F, 0), d = new Vector3f(sol).add(0.22F * cote, 0, 0).sub(epaule);
        return d.mul(Math.min(1, 1 / d.length())).add(epaule);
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
        if (!porte(mc.player)) {
            tropLoin(mc, event);
            return;
        }
        boolean baisse = mc.player.isShiftKeyDown();
        if (!baisse && event.isUseItem() && mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK && Portage.passage(mc.level.getBlockState(b.getBlockPos()))) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if ((event.isUseItem() || baisse && event.isAttack()) && CHARGES.get(mc.player.getId()).geste == Portage.RIEN) demande(CHARGES.get(mc.player.getId()));
    }

    /** Il demande à le poser : assez près pour que ses mains l'accompagnent jusqu'au sol. */
    private static void demande(Charge c) {
        PacketDistributor.sendToServer(new Portage.Poser(c.milieu.x, c.milieu.z, c.large + 0.5F, c.gauche));
    }

    /** Le vide entre lui et le corps qu'il va porter : il se penche et avance d'un pas, le corps ne glisse pas. */
    private static double reste;

    /** Pour le prendre, il faut être à 1 bloc de sa vraie peau. */
    private static void tropLoin(Minecraft mc, InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || mc.player == null || !mc.player.getMainHandItem().isEmpty() || !(mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult h)
                || !(h.getEntity() instanceof LivingEntity corps) || corps.deathTime <= 0) return;
        Silhouette.Place place = Silhouette.place(corps, mc.player);
        double ecart = place == null ? Corps.ecart(mc.player, corps) : place.ecart();
        reste = ecart - 0.25;
        if (ecart <= Corps.PORTEE) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(Corps.TROP_LOIN), true);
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
        // Prendre un objet, c'est poser le corps : l'objet arrive en main une fois le corps au sol.
        Charge c = CHARGES.get(mc.player.getId());
        var sac = mc.player.getInventory();
        if (c.geste == Portage.LEVE && reste > 0 && temps(c) < 0.35F) {
            double pas = Math.min(0.1, reste);
            reste -= pas;
            mc.player.move(net.minecraft.world.entity.MoverType.SELF, milieu(c).subtract(mc.player.position()).multiply(1, 0, 1).normalize().scale(pas));
        }
        if (c.geste == Portage.POSE) {
            if (sac.selected != c.main) c.voulu = sac.selected;
        } else if (sac.selected != c.main) {
            if (sac.getItem(sac.selected).isEmpty()) {
                c.main = sac.selected;
                return;
            }
            if (c.geste == Portage.RIEN) {
                c.voulu = sac.selected;
                demande(c);
            }
        }
        sac.selected = c.main;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        CHARGES.clear();
    }
}

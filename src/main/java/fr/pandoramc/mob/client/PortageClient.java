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
    /** La pente du dos, et celle des pattes devant. */
    private static final float DOS = 0.55F, DEVANT = 1.3F;
    /** À la 1re personne, la main droite : sur les pattes, ou au bout du bras qui tient une petite bête. */
    private static final Vector3f MAIN = new Vector3f(0.31F, -0.42F, -0.88F), MAIN_PENDU = new Vector3f(0.36F, -0.1F, -0.95F);
    /** De l'épaule du porteur à sa main. */
    private static final float PRISE = 0.52F, CARREAU = 0.11F;
    private static final float ECHELLE = 0.9375F;

    private static final class Charge {
        final ClientLevel level;
        final CompoundTag corps;
        /** Le corps plié, dans le repère du buste (x à gauche, y vers le bas, z vers l'arrière), en blocs. Null tant qu'il n'est pas prêt. */
        @Nullable List<Souple> forme;
        /** À la 1re personne : seulement les pattes, devant lui. */
        List<Souple> bouts = List.of();
        /** S'il le tient par les pattes : le corps entier sur ses bras, le temps de le soulever, et sa taille. */
        List<Souple> souleve = List.of();
        float tailleSouleve = 1;
        /** Le milieu du corps couché, à partir de l'endroit où il se tenait. */
        final Vector3f milieu = new Vector3f();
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
        return ici(c).add(o.x, 0, o.z);
    }

    /** L'endroit où il est au sol : une fois à genoux, il le tire à lui avant de le soulever (ou le repousse après l'avoir posé). */
    private static Vec3 ici(Charge c) {
        var porteur = c.level.getEntity(c.porteur);
        if (porteur == null) return c.lieu;
        Vector3f o = new Vector3f(c.milieu).rotateY(-c.cap0 * Mth.DEG_TO_RAD);
        Vec3 d = porteur.position().subtract(c.lieu).subtract(o.x, 0, o.z).multiply(1, 0, 1);
        double loin = d.length();
        return loin < 1.1 ? c.lieu : c.lieu.add(d.scale((loin - 1.1) / loin * doux((temps(c) - 0.12F) / 0.24F)));
    }

    /** Du repère du corps couché au sol, tourné vers le sud, à celui de {@code ps}. */
    private static Matrix4f sol(Charge c, PoseStack ps) {
        Vec3 o = ici(c).subtract(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        return new Matrix4f(ps.last().pose()).invert().translate((float) o.x, (float) o.y, (float) o.z).rotateY(-c.cap0 * Mth.DEG_TO_RAD);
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
        // Là où il est vraiment tombé : il ne saute pas quand on le prend ou qu'on le lâche.
        PeauClient.Charge tombe = PeauClient.charge(corps, Corps.etat(corps));
        SOLS.clear();
        charge.milieu.set(couche(forme, tombe));
        float grand = t.u1() - t.u0();
        charge.tour = Mth.clamp(1.25F - (grand - 0.9F) * 0.6F, 0.75F, 1.25F);
        charge.pendu = grand < 0.75F && v[1] - v[0] < 0.4F;
        List<Souple> plies = new ArrayList<>();
        if (charge.pendu) {
            pend(charge, forme, plies);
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
        // Où chaque main attrape les pattes.
        for (int c = 0; c < 2 && v.length > 2; c++) {
            float cote = c == 0 ? 1 : -1, l = loin(forme, cote, bout);
            if (l >= 0.12F) attrape(charge, cote * 0.3F, l, c);
        }
        charge.bouts = new ArrayList<>();
        if (v.length > 2) devant(charge, forme, bout);
        else {
            // Droit comme un i, puis allongé : ses deux jambes se tiennent bien, comment qu'il soit tombé.
            float pieds = -milieu;
            int cote = (Math.abs(pieds) > grand * 0.17F ? pieds > 0 : epais(forme, 1, grand) <= epais(forme, -1, grand)) ? 1 : -1;
            List<CarcasseClient.Morceau> droit = allonge(corps, cote);
            float haut = 0;
            if (droit != null) for (CarcasseClient.Morceau m : droit) for (int i = 0; i < m.f().length; i += 8) haut = Math.max(haut, Math.abs(m.f()[i]));
            if (droit != null) couche(droit, tombe);
            if (droit != null) {
                boolean immense = haut > 1.05F;
                if (!immense) jambes(charge, droit, cote);
                // Sur ses bras, il est couché sur le dos.
                for (CarcasseClient.Morceau m : droit) for (int i = 0; i < m.f().length; i += 8) for (int a : new int[]{1, 2, 4, 5}) m.f()[i + a] *= -1;
                if (immense) surLesBras(charge, blocs(droit));
                else souleve(charge, blocs(droit));
            }
        }
        return charge.forme = plies;
    }

    /** Un morceau qui ne se déforme pas : un cube du corps, ou une face isolée. */
    private record Bloc(CarcasseClient.Morceau m, float s0, float s1, float h0, float h1, float w0, float w1) {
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

    /** Les cubes du corps : les faces qui se touchent par un coin vont ensemble. */
    private static List<Bloc> blocs(List<CarcasseClient.Morceau> forme) {
        List<Bloc> out = new ArrayList<>();
        for (CarcasseClient.Morceau m : forme) {
            float[] f = m.f();
            int n = f.length / 32;
            int[] chef = new int[n];
            Map<Vector3f, Integer> coins = new HashMap<>();
            for (int q = 0; q < n; q++) {
                chef[q] = q;
                for (int k = 0; k < 4; k++) {
                    int i = q * 32 + k * 8;
                    Integer autre = coins.putIfAbsent(new Vector3f(Math.round(f[i] * 2000), Math.round(f[i + 1] * 2000), Math.round(f[i + 2] * 2000)), q);
                    if (autre != null) chef[chef(chef, q)] = chef(chef, autre);
                }
            }
            Map<Integer, List<Integer>> groupes = new java.util.LinkedHashMap<>();
            for (int q = 0; q < n; q++) groupes.computeIfAbsent(chef(chef, q), x -> new ArrayList<>()).add(q);
            for (List<Integer> g : groupes.values()) {
                float[] ici = SOLS.get(f), sol = ici == null ? null : new float[g.size() * 32];
                float[] r = new float[g.size() * 32], b = {99, -99, 99, -99, 99, -99};
                int[] t = new int[g.size() * 12];
                for (int k = 0; k < g.size(); k++) {
                    System.arraycopy(f, g.get(k) * 32, r, k * 32, 32);
                    if (sol != null) System.arraycopy(ici, g.get(k) * 32, sol, k * 32, 32);
                    System.arraycopy(m.i(), g.get(k) * 12, t, k * 12, 12);
                }
                for (int i = 0; i < r.length; i += 8) for (int a = 0; a < 3; a++) {
                    b[a * 2] = Math.min(b[a * 2], r[i + a]);
                    b[a * 2 + 1] = Math.max(b[a * 2 + 1], r[i + a]);
                }
                if (sol != null) SOLS.put(r, sol);
                out.add(new Bloc(new CarcasseClient.Morceau(m.type(), r, t), b[0], b[1], b[2], b[3], b[4], b[5]));
            }
        }
        return out;
    }

    private static int chef(int[] chef, int q) {
        while (chef[q] != q) q = chef[q] = chef[chef[q]];
        return q;
    }

    /** Le creux de cette main, dans le repère du corps : un peu en deçà du bout du poing. */
    private static Vector3f tenu(Charge charge, float cote) {
        return new Vector3f(MAIN.x * cote, -MAIN.y - 0.02F, MAIN.z + 0.03F).div(ECHELLE * charge.taille);
    }

    private static final Forme RAIDE = (s, h, w) -> new Vector3f(0.1F, 0.12F, 0);

    private static void ajoute(List<Souple> out, Souple d) {
        if (d.m().f().length > 0) out.add(d);
    }

    /**
     * À la 1re personne, une bête à quatre pattes : son vrai corps, sans rien étirer. Il n'est plié qu'au milieu, derrière la nuque ;
     * chaque moitié vient d'un côté, et ses deux pattes, serrées l'une contre l'autre, passent dans la main.
     */
    private static void devant(Charge charge, List<CarcasseClient.Morceau> forme, float bout) {
        List<Bloc> blocs = blocs(forme);
        float pattes = Math.min(loin(forme, 1, bout), loin(forme, -1, bout));
        if (pattes < 0.65F) {
            surLesBras(charge, blocs);
            return;
        }
        souleve(charge, blocs);
        // Les très gros, un peu plus petits : ils ne doivent pas lui boucher la vue.
        charge.taille = Math.min(1, 0.6F / pattes);
        for (int c = -1; c <= 1; c += 2) {
            final int cote = c;
            // Il les serre assez près du corps : le reste dépasse de ses mains.
            float l = Math.max(0.06F, loin(forme, cote, bout)), prise = l * 0.68F;
            // Le bout de ses deux pattes, celle de dessous et celle de dessus.
            float[] s0 = new float[2], h0 = new float[2];
            int[] n = new int[2];
            for (CarcasseClient.Morceau m : forme) for (int i = 0; i < m.f().length; i += 8) {
                if (m.f()[i] * cote <= 0 || Math.abs(m.f()[i]) > bout || m.f()[i + 2] < l * 0.6F) continue;
                int k = m.f()[i + 1] > charge.entre ? 1 : 0;
                s0[k] += m.f()[i];
                h0[k] += m.f()[i + 1];
                n[k]++;
            }
            for (int k = 0; k < 2; k++) {
                s0[k] = n[k] == 0 ? cote * 0.3F : s0[k] / n[k];
                h0[k] = n[k] == 0 ? charge.entre : h0[k] / n[k];
            }
            float hm = (h0[0] + h0[1]) / 2, sm = (s0[0] + s0[1]) / 2;
            Matrix4f tourne = new Matrix4f().rotateY(-cote * 0.95F).rotateX(0.4F);
            Vector3f main = tenu(charge, -cote), ancre = tourne.transformPosition(new Vector3f(-sm, -hm, -prise));
            Forme corps = (s, h, w) -> tourne.transformPosition(new Vector3f(-s, -h, -w)).sub(ancre).add(main);
            for (Bloc b : blocs) {
                boolean patte = b.w() > 0.02F && Math.abs(b.s()) < bout && b.w1 > l * 0.2F && b.h1 - b.h0 < charge.entre;
                if (patte && b.s() * cote <= 0) continue;
                Forme f = corps;
                if (patte) {
                    // Elle tourne à la hanche, d'un bloc, pour rejoindre l'autre dans la main.
                    int k = b.h() > charge.entre ? 1 : 0;
                    float a = (float) Math.atan2(h0[k] - hm - (k == 1 ? 0.035F : -0.035F), prise), hanche = h0[k];
                    f = (s, h, w) -> corps.place(s, hanche + (h - hanche) * Mth.cos(a) - w * Mth.sin(a), w * Mth.cos(a) + (h - hanche) * Mth.sin(a));
                }
                Forme g = f;
                // Le milieu du corps est derrière sa tête : on ne le voit pas.
                Garde vu = (s, h, w) -> patte || Math.abs(g.place(s, h, w).x) > 0.34F || g.place(s, h, w).z < -0.62F;
                Garde moitie = (s, h, w) -> patte || s * cote > 0;
                ajoute(charge.bouts, plie(b.m, (s, h, w) -> moitie.garde(s, h, w) && vu.garde(s, h, w), g, RAIDE, false));
            }
        }
    }

    /** Pour chaque morceau en cours de découpe : les mêmes points, sur le corps couché au sol. */
    private static final Map<float[], float[]> SOLS = new java.util.IdentityHashMap<>();

    /** Retient où sont au sol les points de cette forme, dessinés dans le même ordre ; rend le milieu du corps. */
    private static Vector3f couche(List<CarcasseClient.Morceau> forme, @Nullable PeauClient.Charge tombe) {
        Vector3f bas = new Vector3f(99), haut = new Vector3f(-99);
        if (tombe == null || tombe.faces().size() != forme.size()) return new Vector3f();
        for (int m = 0; m < forme.size(); m++) {
            float[] g = tombe.faces().get(m).f();
            if (g.length != forme.get(m).f().length) return new Vector3f();
            SOLS.put(forme.get(m).f(), g);
            for (int i = 0; i < g.length; i += 8) {
                Vector3f p = new Vector3f(g[i], g[i + 1], g[i + 2]);
                bas.min(p);
                haut.max(p);
            }
        }
        return bas.add(haut).div(2).mul(1, 0, 1);
    }

    /** L'épaisseur de ce bout du corps. */
    private static float epais(List<CarcasseClient.Morceau> forme, int cote, float grand) {
        float h = 0;
        for (CarcasseClient.Morceau m : forme) for (int i = 0; i < m.f().length; i += 8) if (m.f()[i] * cote > grand * 0.37F) h = Math.max(h, m.f()[i + 1]);
        return h;
    }

    /** Quelqu'un à deux jambes, allongé bien droit sur le ventre, les pieds de ce côté. */
    @Nullable
    private static List<CarcasseClient.Morceau> allonge(LivingEntity corps, int cote) {
        PeauClient.Charge p;
        try {
            Silhouette.flanc = 0.5F;
            p = PeauClient.charge(corps, Corps.etat(corps));
        } finally {
            Silhouette.flanc = Float.NaN;
        }
        if (p == null) return null;
        float tete = 0;
        for (CarcasseClient.Morceau m : p.faces()) for (int i = 0; i < m.f().length; i += 8) tete = Math.min(tete, m.f()[i]);
        List<CarcasseClient.Morceau> out = new ArrayList<>();
        for (CarcasseClient.Morceau m : p.faces()) {
            float[] f = m.f().clone();
            for (int i = 0; i < f.length; i += 8) {
                float x = f[i], y = f[i + 1] - 0.5F, z = f[i + 2], nx = f[i + 3], ny = f[i + 4], nz = f[i + 5];
                f[i] = cote * (x - tete / 2);
                f[i + 1] = 0.2F - z;
                f[i + 2] = -cote * y;
                f[i + 3] = cote * nx;
                f[i + 4] = -nz;
                f[i + 5] = -cote * ny;
            }
            out.add(new CarcasseClient.Morceau(m.type(), f, m.i()));
        }
        return out;
    }

    /** À la 1re personne, une bête aux pattes trop courtes pour être bien tenues : entière, couchée en travers sur ses deux mains. */
    private static void surLesBras(Charge charge, List<Bloc> blocs) {
        charge.bras = true;
        charge.taille = travers(charge.bouts, blocs);
    }

    private static void souleve(Charge charge, List<Bloc> blocs) {
        charge.tailleSouleve = travers(charge.souleve = new ArrayList<>(), blocs);
    }

    /** Rend sa taille. */
    private static float travers(List<Souple> out, List<Bloc> blocs) {
        // Le flanc qui est en haut au sol reste en haut dans ses bras : il ne se retourne pas en montant.
        double n = 0, haut = 0, y = 0, hy = 0;
        for (Bloc b : blocs) {
            float[] f = b.m.f(), g = SOLS.get(f);
            for (int i = 0; g != null && i < f.length; i += 8) {
                n++;
                haut += f[i + 1];
                y += g[i + 1];
                hy += f[i + 1] * g[i + 1];
            }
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
        for (Bloc b : blocs) ajoute(out, plie(b.m, (s, h, w) -> true, f, RAIDE, false));
        return k;
    }

    /** À la 1re personne, quelqu'un à deux jambes : elles passent par-dessus les épaules, une dans chaque main ; le reste est dans le dos. */
    private static void jambes(Charge charge, List<CarcasseClient.Morceau> forme, int cote) {
        float fin = 0;
        for (CarcasseClient.Morceau m : forme) for (int i = 0; i < m.f().length; i += 8) fin = Math.max(fin, m.f()[i] * cote);
        final float demi = fin, prise = fin - 0.22F, wm = 0;
        charge.taille = Math.min(1, 1F / fin);
        for (int c = -1; c <= 1; c += 2) {
            final int g = c;
            float h0 = 0, w0 = 0;
            int n = 0;
            for (CarcasseClient.Morceau m : forme) for (int i = 0; i < m.f().length; i += 8) if (m.f()[i] * cote > fin * 0.6F && (m.f()[i + 2] - wm) * g > 0) {
                h0 += m.f()[i + 1];
                w0 += m.f()[i + 2];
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
                ajoute(charge.bouts, plie(b.m, (s, h, w) -> ici.garde(s, h, w) && vu.garde(s, h, w), f, RAIDE, false));
            }
        }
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

    /** Tenue par les pattes de derrière (ou la queue si elle dépasse), les pattes couchées le long du corps, la tête en bas. Rien ne s'étire. */
    private static void pend(Charge charge, List<CarcasseClient.Morceau> forme, List<Souple> out) {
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
            for (int i = 0; i < b.m.f().length; i += 8) {
                Vector3f p = f.place(b.m.f()[i], b.m.f()[i + 1], b.m.f()[i + 2]);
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
            ajoute(out, plie(blocs.get(i).m, (s, h, w) -> true, (s, h, w) -> {
                Vector3f p = f.place(s, h, w);
                return new Vector3f(p.z - w0, p.x - s0, h0 - p.y);
            }, (s, h, w) -> new Vector3f(), false));
        }
    }

    private interface Forme {
        Vector3f place(float s, float h, float w);
    }

    private interface Garde {
        boolean garde(float s, float h, float w);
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
        float[] f = m.f(), couche = SOLS.getOrDefault(f, f);
        List<float[]> out = new ArrayList<>();
        List<int[]> teintes = new ArrayList<>();
        List<float[]> molles = new ArrayList<>(), sols = new ArrayList<>();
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
                float[] sol = new float[28];
                for (int k = 0; k < 4; k++) {
                    float x = (i + (k == 1 || k == 2 ? 1 : 0)) / (float) a, y = (j + (k > 1 ? 1 : 0)) / (float) b;
                    for (int l = 0; l < 6; l++) sol[k * 7 + l] = Mth.lerp(y, Mth.lerp(x, couche[q + l], couche[q + 8 + l]), Mth.lerp(x, couche[q + 24 + l], couche[q + 16 + l]));
                    sol[k * 7 + 6] = Math.abs(v[k][0]);
                }
                sols.add(sol);
            }
        }
        float[] r = new float[out.size() * 32], p = new float[out.size() * 12];
        float[] sol = new float[out.size() * 28];
        int[] t = new int[out.size() * 12];
        for (int k = 0; k < out.size(); k++) {
            System.arraycopy(sols.get(k), 0, sol, k * 28, 28);
            System.arraycopy(out.get(k), 0, r, k * 32, 32);
            System.arraycopy(teintes.get(k), 0, t, k * 12, 12);
            System.arraycopy(molles.get(k), 0, p, k * 12, 12);
        }
        return new Souple(new CarcasseClient.Morceau(m.type(), r, t), p, sol);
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

    /** Une partie du corps, et par point : combien il ballotte de haut en bas, d'avant en arrière et de côté, et en tournant ; et sa place et sa normale sur le corps au sol, et sa distance au milieu. */
    private record Souple(CarcasseClient.Morceau m, float[] p, float[] sol) {}

    /** Sur les épaules : les deux bouts battent, les pattes se balancent, le milieu tient presque en place. */
    private static Vector3f poids(float s, float h, float w) {
        float bout = Math.max(0, Math.abs(s) - 0.22F), patte = Math.max(0, w - 0.2F);
        bout = bout * bout * 2.2F / (1 + bout);
        return new Vector3f(0.12F + bout, 0.05F + 0.25F * bout + 0.35F * patte, -Math.signum(s) * bout);
    }

    /** {@code arc} : de combien il passe au-dessus de l'épaule quand on le charge. */
    private static void dessine(PoseStack ps, MultiBufferSource buffers, Charge c, List<Souple> forme, float partiel, float pas, float arc, float monte, int lum) {
        float haut = Mth.lerp(partiel, c.mouAvant[0], c.mou[0]) + pas * 0.12F, long1 = Mth.lerp(partiel, c.mouAvant[1], c.mou[1]);
        float cote = Mth.lerp(partiel, c.mouAvant[2], c.mou[2]), tour = Mth.lerp(partiel, c.mouAvant[3], c.mou[3]);
        Matrix4f sol = monte < 1 ? sol(c, ps) : null;
        Vector3f o = new Vector3f(), n = new Vector3f();
        List<CarcasseClient.Morceau> out = new ArrayList<>(forme.size());
        for (Souple d : forme) {
            float[] f = d.m.f().clone();
            for (int i = 0, k = 0; i < f.length; i += 8, k += 3) {
                int j = k / 3 * 7;
                f[i] += cote * d.p[k + 1];
                f[i + 1] += haut * d.p[k];
                f[i + 2] += long1 * d.p[k + 1] + tour * d.p[k + 2];
                if (sol == null) continue;
                // Le milieu monte d'abord, les bouts suivent : un corps mou.
                float q = doux(monte * 1.35F - 0.35F * Math.min(1, d.sol[j + 6] / 0.8F));
                sol.transformPosition(o.set(d.sol[j], d.sol[j + 1], d.sol[j + 2]));
                sol.transformDirection(n.set(d.sol[j + 3], d.sol[j + 4], d.sol[j + 5])).normalize();
                f[i] = Mth.lerp(q, o.x, f[i]);
                f[i + 1] = Mth.lerp(q, o.y, f[i + 1]) - arc * Mth.sin(q * Mth.PI);
                f[i + 2] = Mth.lerp(q, o.z, f[i + 2]);
                n.lerp(new Vector3f(f[i + 3], f[i + 4], f[i + 5]), q);
                if (n.lengthSquared() < 1.0E-4F) n.set(0, -1, 0);
                n.normalize();
                f[i + 3] = n.x;
                f[i + 4] = n.y;
                f[i + 5] = n.z;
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
        List<Souple> forme = forme(charge, p);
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
            boolean pattes = !charge.souleve.isEmpty();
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
            if (!charge.souleve.isEmpty()) {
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
        if (!porte(mc.player)) return;
        boolean baisse = mc.player.isShiftKeyDown();
        if (!baisse && event.isUseItem() && mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK && Portage.passage(mc.level.getBlockState(b.getBlockPos()))) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if ((event.isUseItem() || baisse && event.isAttack()) && CHARGES.get(mc.player.getId()).geste == Portage.RIEN) PacketDistributor.sendToServer(new Portage.Poser());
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
        if (c.geste == Portage.POSE) {
            if (sac.selected != c.main) c.voulu = sac.selected;
        } else if (sac.selected != c.main) {
            if (sac.getItem(sac.selected).isEmpty()) {
                c.main = sac.selected;
                return;
            }
            if (c.geste == Portage.RIEN) {
                c.voulu = sac.selected;
                PacketDistributor.sendToServer(new Portage.Poser());
            }
        }
        sac.selected = c.main;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        CHARGES.clear();
    }
}

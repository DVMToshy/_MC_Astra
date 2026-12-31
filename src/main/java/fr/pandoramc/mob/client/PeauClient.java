package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Intersectionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.mob.Corps;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * La peau qui part : sur le tronc du mort, du côté déjà dépecé on voit la chair, et la peau décollée est repliée par-dessus le bord.
 * Tout est tiré des vraies faces du corps ({@link Silhouette.Faces}), donc marche pour n'importe quel mob sans réglage.
 * Repère du tronc : u le long du corps, y en hauteur, v en travers.
 */
public final class PeauClient {
    private static final RenderType CHAIR = rendu("chair"), DESSOUS = rendu("dessous"), SANG = rendu("sang");
    /** Texture répétée tous les tant de blocs. */
    private static final float MOTIF = 1.4F;
    private static final int TOUR = 21, FIN = 41, LONG = 8, COUPES = 40, POILS = 32;
    /** Le tour du corps que couvre la peau décollée : elle descend jusqu'en bas des deux flancs. */
    private static final float BAS = -0.12F, ENTIER = 1.24F;
    /** Un carré de sang au sol, en blocs. */
    private static final float GOUTTE = 1 / 16F;

    private static final class Mort {
        final ClientLevel level;
        /** Part enlevée : celle qu'on montre, et celle vers où elle va. */
        float peau, but;
        int sens, bilan;
        long image = Util.getMillis(), tireA = -10_000;
        @Nullable Tronc tronc;
        /** Le même corps debout : là, on sait bien ce qui est le tronc, comment qu'il soit tombé. */
        @Nullable Modele modele;
        /** Faces de chair : 8 nombres par point (place, normale, texture), et pour quelle part elles ont été faites. */
        float[] chair = new float[0];
        float chairPour = -1;
        int sangPour = -1, chairTranches = 0;
        /** Tranches de viande enlevées, sur combien. */
        int tranches = 0, parts = 0;
        /** La part des os déjà ramassés. */
        float os = 0;
        /** La tranche en cours : jusqu'où la hache est entrée (0 à 1), de combien le haut s'écarte, et ses faces, coupées à cette profondeur. */
        float entaille = 0, ecarte = 0, plieA = -1;
        /** De combien elle était ouverte, et jusqu'où, juste avant de se détacher : elle tombe à partir de là. */
        float ouverte = 0, ouverteY = 0;
        int plie = -1;
        List<CarcasseClient.Morceau> bout = List.of(), boutPlie = List.of();
        final CarcasseClient.Reste reste = new CarcasseClient.Reste();
        float[] sang = new float[0];
        @Nullable float[][] profil;
        /** Jusqu'où vont ses deux flancs, sans les pattes. */
        float @Nullable [] flancs;
        /** De 0 à 1, sans à-coups : on tire. Et de quel côté du corps (-1 ou 1). */
        float tire = 0;
        int cote = 0;
        /** La main qu'on voit tenir la peau, dans le repère du corps, et quand on l'a vue. */
        @Nullable Vector3f main;
        long mainA = -10_000;
        /** Le pelage au dos de la peau : sa texture, et le point de celle-ci pour chaque carré du corps. */
        @Nullable RenderType poil;
        float[] @Nullable [][] poils;
        /** Les tranches déjà vues tomber (-1 : on vient d'arriver), celles qui tombent, et depuis quand il ne reste que les os. */
        int vues = -1;
        final List<Chute> chutes = new ArrayList<>();
        long vide = -1;
        boolean craque = false;

        Mort(ClientLevel level) {
            this.level = level;
        }

        /** Le bord entre la chair et la peau, dans le repère du tronc. */
        float bord() {
            return sens > 0 ? Mth.lerp(peau, tronc.u0, tronc.u1) : Mth.lerp(peau, tronc.u1, tronc.u0);
        }

        /** Jusqu'où la viande est partie après {@code k} tranches. */
        float limite(int k) {
            float f = parts <= 0 ? 0 : Math.min(1, k / (float) parts);
            return sens > 0 ? Mth.lerp(f, tronc.u0, tronc.u1) : Mth.lerp(f, tronc.u1, tronc.u0);
        }

        /** Les tranches qui ne tiennent plus au corps, avec celle qu'on est en train de couper. */
        int parties() {
            return tranches + (entaille > 0 && tranches < parts ? 1 : 0);
        }

        float tension() {
            return tire;
        }

        /** Les autres joueurs n'ont de nouvelles que toutes les 2 ou 3 images du serveur : la peau ne doit pas trembler entre deux. */
        void avance(long now) {
            float dt = now - image;
            if (entaille > 0 && tronc != null) {
                ouverte = ecarte;
                ouverteY = charniere(this);
            }
            image = now;
            peau += (but - peau) * (1 - (float) Math.exp(-dt / 130F));
            if (but - peau < 5.0E-4F) peau = but;
            tire += ((now - tireA < 350 ? 1 : 0) - tire) * (1 - (float) Math.exp(-dt / 130F));
            if (tire < 0.004F) tire = 0;
            float loin = tronc == null || entaille <= 0 ? 0 : Math.min(0.24F, tronc.haut * entaille * (0.14F + 0.26F * entaille));
            ecarte = loin == 0 ? 0 : ecarte + (loin - ecarte) * (1 - (float) Math.exp(-dt / 70F));
        }
    }

    /** La partie du corps qu'on dépèce : sans la tête, la queue ni le bout des pattes. */
    record Tronc(float ax, float az, float u0, float u1, float v0, float v1, float haut, float[] faces, float[] normales, int n) {
        float u(float x, float z) {
            return x * ax + z * az;
        }

        float v(float x, float z) {
            return z * ax - x * az;
        }

        Vector3f place(float u, float y, float v) {
            return new Vector3f(u * ax - v * az, y, u * az + v * ax);
        }

        /** La peau à cet endroit : {@code tour} de 0 (au ras du sol, d'un côté) à 1 (de l'autre), en passant par le dessus. Null si rien. */
        @Nullable Vector3f peau(float u, float tour, float dehors) {
            float loin = loin(u, tour);
            return loin < 0 ? null : a(u, tour, loin + dehors);
        }

        /** À cette distance du milieu du corps. */
        Vector3f a(float u, float tour, float loin) {
            Vector3f p = vers(tour).mul(loin).add(place(u, haut * 0.3F, (v0 + v1) / 2));
            p.y = Math.max(p.y, 0.015F);
            return p;
        }

        private Vector3f vers(float tour) {
            float a = Mth.PI * tour;
            return place(0, Mth.sin(a) * haut, -Mth.cos(a) * (v1 - v0) / 2 * 1.2F).normalize();
        }

        /** La part de cette direction qui va sur le côté. */
        float travers(float tour) {
            Vector3f d = vers(tour);
            return Math.abs(v(d.x, d.z));
        }

        /** Du milieu du corps à sa peau ; -1 si rien. */
        float loin(float u, float tour) {
            Vector3f o = place(u, haut * 0.3F, (v0 + v1) / 2), d = vers(tour);
            float loin = -1, large = (v1 - v0) / 2;
            for (int q = 0; q + 12 <= n; q += 12) for (int t = 1; t < 3; t++) {
                int b = q + t * 3, c = b + 3;
                float r = Intersectionf.intersectRayTriangle(o.x, o.y, o.z, d.x, d.y, d.z, faces[q], faces[q + 1], faces[q + 2],
                        faces[b], faces[b + 1], faces[b + 2], faces[c], faces[c + 1], faces[c + 2], 1.0E-7F);
                loin = Math.max(loin, r);
            }
            if (loin < 0) return -1;
            // Pas le long d'une patte.
            float travers = Math.abs(v(d.x, d.z));
            return travers * loin > large ? large / travers : loin;
        }
    }

    private static final Map<Integer, Mort> MORTS = new HashMap<>();

    private PeauClient() {}

    static RenderType rendu(String nom) {
        return RenderType.entityCutoutNoCull(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/entity/depecage/" + nom + ".png"));
    }

    static void clear() {
        MORTS.clear();
    }

    static void menage(ClientLevel level) {
        MORTS.entrySet().removeIf(e -> e.getValue().level != level || level.getEntity(e.getKey()) == null);
    }

    private static @Nullable Mort mort(int corps) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return null;
        Mort m = MORTS.get(corps);
        if (m == null || m.level != level) MORTS.put(corps, m = new Mort(level));
        return m;
    }

    /** Du serveur : où en est ce corps. */
    public static void recevoir(Corps.Etat e) {
        // Un corps qu'on n'a pas vu tomber est déjà couché.
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(e.entity()) instanceof LivingEntity corps && corps.deathTime + 5 < e.mort()) corps.deathTime = e.mort();
        if (e.peau() <= 0 && e.bilan() == 0 && !MORTS.containsKey(e.entity())) return;
        boolean nouveau = !MORTS.containsKey(e.entity());
        Mort m = mort(e.entity());
        if (m == null) return;
        if (e.sens() != 0) m.sens = e.sens();
        if (e.peau() > m.but + 1.0E-4F && !nouveau) m.tireA = Util.getMillis();
        m.but = Math.max(m.but, e.peau());
        if (nouveau) m.peau = m.but;
        m.bilan = e.bilan();
        m.parts = e.parts();
        if (e.tranches() > m.tranches) m.entaille = e.entaille() / 1000F;
        else if (e.tranches() == m.tranches) m.entaille = Math.max(m.entaille, e.entaille() / 1000F);
        m.tranches = Math.max(m.tranches, e.tranches());
        m.os = e.os() / 1000F;
    }

    // ---- pour la découpe à la hache ----

    /** Il manque déjà un morceau à ce corps. */
    static boolean entame(int corps) {
        Mort m = MORTS.get(corps);
        return m != null && m.parties() > 0 && m.parts > 0 && m.tronc != null;
    }

    static void tranche(int corps, int faites) {
        Mort m = MORTS.get(corps);
        if (m == null || faites <= m.tranches) return;
        m.tranches = faites;
        m.entaille = 0;
    }

    /** Combien de tranches sont déjà parties. */
    static int tranches(int corps) {
        Mort m = MORTS.get(corps);
        return m == null ? 0 : m.tranches;
    }

    /** Jusqu'où la hache est entrée dans la tranche en cours, de 0 à 1. */
    static float entaille(int corps) {
        Mort m = MORTS.get(corps);
        return m == null ? 0 : m.entaille;
    }

    static void entaille(int corps, float profondeur) {
        Mort m = MORTS.get(corps);
        if (m != null) m.entaille = Math.max(m.entaille, profondeur);
    }

    /** Un gros corps a un os à casser dans chaque tranche. */
    static boolean gros(int corps) {
        Mort m = MORTS.get(corps);
        return m != null && m.tronc != null && m.tronc.haut > 0.42F;
    }

    /** De combien la hache peut être à côté du trait, en blocs. */
    static float jeu(int corps) {
        Mort m = MORTS.get(corps);
        return m == null || m.tronc == null ? 0.1F : Mth.clamp((m.tronc.u1 - m.tronc.u0) * 0.1F, 0.045F, 0.15F);
    }

    /** Ce point du corps a bougé avec la tranche qui s'ouvre ; null s'il est parti avec elle. */
    static @Nullable Vector3f suit(int corps, Vector3f p) {
        Mort m = MORTS.get(corps);
        if (m == null || m.tronc == null || m.parts <= 0) return p;
        float sens = m.sens > 0 ? 1 : -1, u = m.tronc.u(p.x, p.z);
        if ((u - m.limite(m.tranches)) * sens < 0) return null;
        if (m.entaille <= 0 || (u - m.limite(m.tranches + 1)) * sens > 0) return p;
        float y = charniere(m);
        return m.tronc.place(-sens * m.ecarte * Math.max(0, p.y - y) / Math.max(0.02F, m.tronc.haut - y), 0, 0).add(p);
    }

    /** La direction de la longueur du corps. */
    static Vector3f enLong(int corps) {
        Mort m = MORTS.get(corps);
        return m == null || m.tronc == null ? new Vector3f(1, 0, 0) : m.tronc.place(1, 0, 0);
    }

    /** La hauteur du fond de l'entaille. */
    private static float charniere(Mort m) {
        return m.tronc.haut * (1 - Math.min(0.97F, m.entaille));
    }

    /** Une tranche avec ses deux faces de viande ; un bout de croupe trop court vient avec. */
    private static List<CarcasseClient.Morceau> bout(Mort m, LivingEntity corps, int k) {
        if (m.plie == k) return m.bout;
        Tronc t = m.tronc;
        float x = m.limite(k), y = m.limite(k + 1);
        float[] l = CarcasseClient.avecBouts(t, Math.min(x, y), Math.max(x, y));
        List<CarcasseClient.Morceau> faces = CarcasseClient.morceau(corps, m.reste, t, l[0], l[1]);
        if (m.peau > 0) faces.add(chair(t, m.modele, l[0], l[1]).m());
        m.plie = k;
        m.plieA = -1;
        return m.bout = faces;
    }

    /** Un corps debout, basculé sur le flanc, et la partie qu'on dépèce (null s'il n'a pas quatre pattes) ; {@code v} : voir {@link PortageClient#debout}. */
    record Modele(Silhouette.Faces faces, Tronc tronc, @Nullable Tronc region, float @Nullable [] v) {}

    /** Un corps porté : ses faces, dépecé et entamé comme il était, tombé et debout. */
    record Porte(List<CarcasseClient.Double> faces, Tronc tombe, Modele modele) {}

    static @Nullable Porte porte(LivingEntity corps, Corps.Etat e) {
        Mort m = new Mort(Minecraft.getInstance().level);
        m.peau = m.but = e.peau();
        m.sens = e.sens();
        m.bilan = e.bilan();
        m.tranches = e.tranches();
        m.parts = e.parts();
        Tronc t = tronc(m, corps);
        if (t == null || m.modele == null) return null;
        List<CarcasseClient.Double> faces = CarcasseClient.faces(corps, m.reste, t, m.modele.faces, m.limite(0), m.limite(m.tranches), m.parts > 0 ? m.tranches : 0);
        if (m.peau > 0) faces.add(chair(m));
        return new Porte(faces, t, m.modele);
    }

    /** Les faces de {@code debout} qui existent aussi une fois tombé, dans le même ordre : mort, ses yeux ne brillent plus, par exemple. */
    private static Silhouette.@Nullable Faces memes(Tronc debout, Tronc tombe) {
        Silhouette.Faces f = new Silhouette.Faces();
        f.n = tombe.n;
        if (debout.n == tombe.n) {
            f.points = debout.faces;
            f.normales = debout.normales;
            return f;
        }
        f.points = new float[tombe.n];
        f.normales = new float[tombe.n];
        int d = 0;
        for (int q = 0; q + 12 <= tombe.n; q += 12, d += 12) {
            while (d + 12 <= debout.n && (Math.abs(bord(debout.faces, d, 3) - bord(tombe.faces, q, 3)) > 2.0E-3F || Math.abs(bord(debout.faces, d, 9) - bord(tombe.faces, q, 9)) > 2.0E-3F)) d += 12;
            if (d + 12 > debout.n) return null;
            System.arraycopy(debout.faces, d, f.points, q, 12);
            System.arraycopy(debout.normales, d, f.normales, q, 12);
        }
        return f;
    }

    private static float bord(float[] f, int q, int k) {
        return (float) Math.sqrt((f[q + k] - f[q]) * (f[q + k] - f[q]) + (f[q + k + 1] - f[q + 1]) * (f[q + k + 1] - f[q + 1]) + (f[q + k + 2] - f[q + 2]) * (f[q + k + 2] - f[q + 2]));
    }

    /** Le même corps, debout. Null si ses faces ne sont pas les mêmes une fois tombé. */
    private static @Nullable Modele modele(LivingEntity corps, Tronc tombe) {
        CompoundTag tag = new CompoundTag();
        corps.saveWithoutId(tag);
        tag.putString("id", net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(corps.getType()).toString());
        LivingEntity c = PortageClient.copie(tag, corps.level(), -1_000_000 - corps.getId(), corps.position());
        if (c == null) return null;
        float[] v = PortageClient.debout(c);
        Mort m = new Mort(Minecraft.getInstance().level);
        Tronc t;
        try {
            Silhouette.flanc = v == null ? 0.5F : v[2];
            t = tronc(m, c);
        } finally {
            Silhouette.flanc = Float.NaN;
        }
        if (t == null) return null;
        Silhouette.Faces f = memes(t, tombe);
        if (f == null) return null;
        t = new Tronc(t.ax, t.az, t.u0, t.u1, t.v0, t.v1, t.haut, f.points, f.normales, f.n);
        if (v == null) return new Modele(f, t, null, null);
        // Des pattes de derrière aux pattes de devant : ni la tête, ni la queue.
        float a = 99, b = -99;
        for (int i = 0; i < t.n; i += 3) if (t.v(t.faces[i], t.faces[i + 2]) < v[0] * 0.5F) {
            float u = t.u(t.faces[i], t.faces[i + 2]);
            if (u < t.u0 - 0.2F * (t.u1 - t.u0) || u > t.u1) continue;
            a = Math.min(a, u);
            b = Math.max(b, u);
        }
        float long1 = t.u1 - t.u0, u0 = Math.max(t.u0, a - 0.06F * long1), u1 = Math.min(t.u1, b + 0.06F * long1);
        if (u1 - u0 < long1 * 0.4F) {
            u0 = t.u0;
            u1 = t.u1;
        }
        return new Modele(f, t, new Tronc(t.ax, t.az, u0, u1, v[0] - 0.25F * (v[1] - v[0]), v[1] + 1, t.haut, t.faces, t.normales, t.n), v);
    }

    /** La prochaine coupe : où la hache touche, vers où pointe sa lame, la ligne sur la viande, et où l'autre main s'appuie. */
    record Trait(Vector3f point, Vector3f dir, List<Vector3f> ligne, @Nullable Vector3f appui) {}

    /** {@code decale} : de combien on est à côté du trait, le long du corps ; {@code vers} : le joueur, par rapport au corps ; {@code cote} : 1 si son autre main est la gauche, -1 si c'est la droite. */
    static @Nullable Trait trait(int corps, Vector3f vers, float cote, float decale) {
        return trait(corps, vers, cote, decale, tranches(corps));
    }

    /** Le même, pour la tranche numéro {@code tranche}. */
    static @Nullable Trait trait(int corps, Vector3f vers, float cote, float decale, int tranche) {
        Mort m = MORTS.get(corps);
        if (m == null || m.tronc == null || m.parts <= 0) return null;
        Tronc t = m.tronc;
        float sens = m.sens > 0 ? 1 : -1, marge = (t.u1 - t.u0) * 0.02F;
        float u = Mth.clamp(m.limite(Math.min(tranche + 1, m.parts)) + decale, t.u0 + marge, t.u1 - marge);
        List<Vector3f> ligne = new ArrayList<>();
        Vector3f haut = null;
        for (int i = 0; i <= 20; i++) {
            Vector3f p = t.peau(u, 0.04F + 0.92F * i / 20, 0.02F);
            if (p == null) continue;
            ligne.add(p);
            if (haut == null || p.y > haut.y + 0.01F) haut = p;
        }
        if (haut == null) return null;
        boolean ici = t.v(vers.x, vers.z) < (t.v0 + t.v1) / 2;
        // L'autre main se tient loin de la lame, de son côté : sur la viande, sur l'échine si elle est partie, ou à côté du corps.
        float la = u + 0.36F * (t.u(-vers.z, vers.x) > 0 ? cote : -cote), reste = (la - m.limite(m.tranches)) * sens;
        Vector3f appui = la > t.u0 && la < t.u1 && reste > 0 ? t.peau(la, ici ? 0.34F : 0.66F, 0.02F) : null;
        if (appui == null) appui = t.place(la, t.haut * 0.5F + 0.02F, (t.v0 + t.v1) / 2 + (ici ? -0.1F : 0.1F));
        return new Trait(haut, t.place(0, 0, ici ? 1 : -1), ligne, appui);
    }

    /** Le chemin du couteau à désosser : du dessus du corps jusqu'en bas, du côté du joueur ; {@code detour} : de combien il contourne l'os. */
    static List<Vector3f> passe(int corps, Vector3f vers, float decale, float detour) {
        Mort m = MORTS.get(corps);
        if (m == null || m.tronc == null || m.parts <= 0) return List.of();
        Tronc t = m.tronc;
        float marge = (t.u1 - t.u0) * 0.02F, u = m.limite(Math.min(m.tranches + 1, m.parts)) + decale;
        boolean ici = t.v(vers.x, vers.z) < (t.v0 + t.v1) / 2;
        List<Vector3f> l = new ArrayList<>();
        for (int i = 0; i <= 20; i++) {
            float tour = 0.56F - 0.44F * i / 20;
            Vector3f p = t.peau(Mth.clamp(u + detour * Mth.sin(i / 20F * Mth.PI), t.u0 + marge, t.u1 - marge), ici ? tour : 1 - tour, 0.012F);
            if (p != null) l.add(p);
        }
        return l;
    }

    static List<Vector3f> ligne(int corps) {
        Trait t = trait(corps, new Vector3f(), 1, 0);
        return t == null ? List.of() : t.ligne();
    }

    // ---- pour le mini-jeu ----

    /** Prépare le tronc ; faux si ce corps ne se dépèce pas (humain, ou forme inconnue). */
    static boolean prepare(LivingEntity corps) {
        if (!Corps.ecorchable(corps)) return false;
        Mort m = mort(corps.getId());
        return m != null && tronc(m, corps) != null;
    }

    /** Avec quelle force on tire, de 0 à 1. */
    static float tension(int corps) {
        Mort m = MORTS.get(corps);
        return m == null ? 0 : m.tension();
    }

    static float part(int corps) {
        Mort m = MORTS.get(corps);
        return m == null ? 0 : m.but;
    }

    /** +1 ou -1 : de quel bout on part ; {@code gauche} = la gauche de l'écran, vers où avancent les coupes. */
    static int sens(int corps, Vector3f gauche) {
        Mort m = MORTS.get(corps);
        if (m == null || m.tronc == null) return 1;
        if (m.sens == 0) m.sens = m.tronc.u(gauche.x, gauche.z) >= 0 ? 1 : -1;
        return m.sens;
    }

    /** Les coupes avancent-elles vers la gauche de l'écran ? */
    static boolean versGauche(int corps, Vector3f gauche) {
        Mort m = MORTS.get(corps);
        return m == null || m.tronc == null || m.tronc.u(gauche.x, gauche.z) * sens(corps, gauche) >= 0;
    }

    /** La part qui serait enlevée si on dépeçait jusqu'à ce point du corps. */
    static float part(int corps, Vector3f point) {
        Mort m = MORTS.get(corps);
        if (m == null || m.tronc == null) return 0;
        float f = (m.tronc.u(point.x, point.z) - m.tronc.u0) / (m.tronc.u1 - m.tronc.u0);
        return Mth.clamp(m.sens >= 0 ? f : 1 - f, 0, 1);
    }

    static void tire(int corps, float part) {
        Mort m = MORTS.get(corps);
        if (m == null) return;
        m.but = Math.max(m.but, part);
        m.tireA = Util.getMillis();
    }

    /** La peau est déjà partie à cet endroit (l'entaille avec). */
    static boolean partie(int corps, Vector3f point) {
        Mort m = MORTS.get(corps);
        return m != null && m.tronc != null && m.peau > 0 && part(corps, point) <= m.peau;
    }

    /** Un point du bord où la lame détache la peau ; {@code vers} : le joueur, par rapport au corps. */
    static @Nullable Vector3f lame(int corps, Vector3f vers) {
        Mort m = MORTS.get(corps);
        if (m == null || m.tronc == null) return null;
        float t = 0.32F + 0.14F * Mth.sin(Util.getMillis() / 110F);
        return m.tronc.peau(m.bord(), m.tronc.v(vers.x, vers.z) < 0 ? t : 1 - t, 0.02F);
    }

    /** Où la main tient la peau décollée ; null si on ne tire pas. */
    static @Nullable Vector3f main(int corps, Vector3f vers) {
        Mort m = MORTS.get(corps);
        if (m == null || m.tronc == null) return null;
        m.cote = m.tronc.v(vers.x, vers.z) < 0 ? -1 : 1;
        if (m.tension() <= 0 || m.peau <= 0 || m.peau >= 1) return null;
        return rabat(m, 1, prise(m), null);
    }

    /** Vu de l'extérieur : la main est vraiment là, la peau va jusqu'à elle. */
    static void tenue(int corps, Vector3f main) {
        Mort m = MORTS.get(corps);
        if (m == null) return;
        m.main = main;
        m.mainA = Util.getMillis();
    }

    // ---- la forme ----

    /** Les faces du corps, une fois couché, et les limites de son tronc. */
    private static @Nullable Tronc tronc(Mort m, LivingEntity corps) {
        if (m.tronc != null) return m.tronc;
        Silhouette.Faces f;
        // S'il tombe encore, on le prend déjà couché.
        int depuis = corps.deathTime;
        corps.deathTime = Math.max(depuis, 100);
        try {
            f = Silhouette.faces(corps, Vec3.ZERO, 1F);
        } catch (RuntimeException e) {
            return null;
        } finally {
            corps.deathTime = depuis;
        }
        if (f.n < 48) return null;
        float[] p = f.points;
        // Sa longueur : là où il s'étale le plus au sol.
        double sx = 0, sz = 0, xx = 0, xz = 0, zz = 0, total = 0;
        for (int q = 0; q + 12 <= f.n; q += 12) {
            double x = (p[q] + p[q + 3] + p[q + 6] + p[q + 9]) / 4, z = (p[q + 2] + p[q + 5] + p[q + 8] + p[q + 11]) / 4;
            Vector3f a = new Vector3f(p[q + 6] - p[q], p[q + 7] - p[q + 1], p[q + 8] - p[q + 2]), b = new Vector3f(p[q + 9] - p[q + 3], p[q + 10] - p[q + 4], p[q + 11] - p[q + 5]);
            double s = a.cross(b).length() / 2;
            total += s;
            sx += s * x;
            sz += s * z;
            xx += s * x * x;
            xz += s * x * z;
            zz += s * z * z;
        }
        if (total < 1.0E-5) return null;
        sx /= total;
        sz /= total;
        double angle = Math.atan2(2 * (xz / total - sx * sz), xx / total - sx * sx - zz / total + sz * sz) / 2;
        // Debout puis basculé : bien dans l'axe, même avec le cou levé.
        if (!Float.isNaN(Silhouette.flanc)) angle = Math.PI / 2;
        float ax = (float) Math.cos(angle), az = (float) Math.sin(angle), r = corps.yBodyRot * Mth.DEG_TO_RAD;
        // Toujours la tête du même côté, pour que tout le monde voie pareil.
        if (ax * -Mth.sin(r) + az * Mth.cos(r) < 0) {
            ax = -ax;
            az = -az;
        }
        Tronc t = new Tronc(ax, az, 0, 0, 0, 0, 0, p, f.normales, f.n);
        float[] u = etendue(t, true, -100, 100, 0.72F);
        float[] v = etendue(t, false, u[0], u[1], 0.6F);
        float haut = 0;
        for (int i = 0; i < f.n; i += 3) if (t.u(p[i], p[i + 2]) > u[0] && t.u(p[i], p[i + 2]) < u[1]) haut = Math.max(haut, p[i + 1]);
        m.tronc = new Tronc(ax, az, u[0], u[1], v[0], v[1], haut, p, f.normales, f.n);
        if (Float.isNaN(Silhouette.flanc)) m.modele = modele(corps, m.tronc);
        return m.tronc;
    }

    /** Le plus long morceau épais du corps, en long ou en travers. */
    private static float[] etendue(Tronc t, boolean enLong, float u0, float u1, float seuil) {
        float a = Float.MAX_VALUE, b = -a;
        for (int i = 0; i < t.n; i += 3) {
            float k = enLong ? t.u(t.faces[i], t.faces[i + 2]) : t.v(t.faces[i], t.faces[i + 2]);
            a = Math.min(a, k);
            b = Math.max(b, k);
        }
        int n = 40;
        float pas = (b - a) / n;
        float[] h = new float[n];
        for (int q = 0; q + 12 <= t.n; q += 12) {
            float k0 = Float.MAX_VALUE, k1 = -k0, l0 = k0, l1 = -k0, y = 0;
            for (int i = q; i < q + 12; i += 3) {
                float u = t.u(t.faces[i], t.faces[i + 2]), v = t.v(t.faces[i], t.faces[i + 2]);
                k0 = Math.min(k0, enLong ? u : v);
                k1 = Math.max(k1, enLong ? u : v);
                l0 = Math.min(l0, u);
                l1 = Math.max(l1, u);
                y += t.faces[i + 1] / 4;
            }
            if (l1 < u0 || l0 > u1) continue;
            for (int c = Math.max(0, (int) ((k0 - a) / pas)); c <= Math.min(n - 1, (int) ((k1 - a) / pas)); c++) h[c] = Math.max(h[c], y);
        }
        float[] range = h.clone();
        Arrays.sort(range);
        // Les bois ou une oreille dressée ne comptent pas.
        float mini = range[n * 4 / 5] * seuil;
        int d = 0, f = n - 1, long1 = 0;
        for (int c = 0, debut = -1; c <= n; c++) {
            boolean dedans = c < n && h[c] >= mini;
            if (dedans && debut < 0) debut = c;
            if (!dedans && debut >= 0) {
                if (c - debut > long1) {
                    long1 = c - debut;
                    d = debut;
                    f = c - 1;
                }
                debut = -1;
            }
        }
        float marge = enLong ? 0.05F * (f - d + 1) : 0;
        return new float[]{a + (d + marge) * pas, a + (f + 1 - marge) * pas};
    }

    /** Les faces du corps, coupées au bord et un peu gonflées. */
    private static CarcasseClient.@Nullable Double chair(Mort m) {
        if (Math.abs(m.chairPour - m.peau) < 1.0E-4F && m.chairTranches == m.parties()) return null;
        m.chairPour = m.peau;
        m.chairTranches = m.parties();
        float debut = m.limite(m.parties()), bord = m.bord();
        // Un corps mal tombé n'est pas bien droit : au départ et à la fin, on prend tout ce qui reste de son tronc.
        if (m.modele != null && m.modele.region != null) {
            if (m.parties() <= 0) debut = -99 * m.sens;
            if (m.peau >= 1) bord = 99 * m.sens;
        }
        CarcasseClient.Double d = chair(m.tronc, m.modele, m.sens > 0 ? debut : bord, m.sens > 0 ? bord : debut);
        m.chair = d.m().f();
        return d;
    }

    private static CarcasseClient.Double chair(Tronc t, @Nullable Modele modele, float a, float b) {
        Tronc r = modele == null ? null : modele.region;
        float[] autres = modele == null ? t.faces : modele.faces.points, normales = modele == null ? t.normales : modele.faces.normales;
        float[] out = new float[4096], debout = new float[4096];
        int[] face = new int[128];
        int n = 0;
        for (int q = 0; q + 12 <= t.n; q += 12) {
            Vector3f nor = new Vector3f(t.normales[q], t.normales[q + 1], t.normales[q + 2]), nor2 = new Vector3f(normales[q], normales[q + 1], normales[q + 2]);
            if (nor.lengthSquared() < 0.01F || nor2.lengthSquared() < 0.01F) continue;
            nor.normalize();
            nor2.normalize();
            // Le point sur le corps tombé (en long, en haut, en travers), puis le même debout.
            List<float[]> poly = new ArrayList<>();
            Tronc s2 = r == null ? t : r;
            float[] base = r == null ? t.faces : r.faces;
            for (int i = q; i < q + 12; i += 3) poly.add(new float[]{t.u(t.faces[i], t.faces[i + 2]), t.faces[i + 1], t.v(t.faces[i], t.faces[i + 2]),
                    s2.u(base[i], base[i + 2]), base[i + 1], s2.v(base[i], base[i + 2]), autres[i], autres[i + 1], autres[i + 2]});
            poly = coupe(poly, 0, a, 1);
            poly = coupe(poly, 0, b, -1);
            if (r != null) {
                poly = coupe(poly, 3, r.u0, 1);
                poly = coupe(poly, 3, r.u1, -1);
            }
            poly = coupe(poly, 5, s2.v0, 1);
            poly = coupe(poly, 5, s2.v1, -1);
            if (poly.size() < 3) continue;
            float[] c0 = new float[9];
            for (float[] p : poly) for (int k = 0; k < 9; k++) c0[k] += p[k] / poly.size();
            Vector3f nt = r == null ? nor : nor2;
            float nv = Math.abs(s2.v(nt.x, nt.z)), nu = Math.abs(s2.u(nt.x, nt.z)), ny = Math.abs(nt.y);
            for (int k = 1; k + 1 < poly.size(); k += 2) {
                if (n + 32 > out.length) {
                    out = Arrays.copyOf(out, out.length * 2);
                    debout = Arrays.copyOf(debout, out.length);
                    face = Arrays.copyOf(face, out.length / 32);
                }
                face[n / 32] = q / 12;
                for (int c = 0; c < 4; c++) {
                    float[] p = poly.get(c == 0 ? 0 : Math.min(k + c - 1, poly.size() - 1));
                    float s = nu > nv && nu > ny ? p[5] : p[3], w = ny >= nv && ny >= nu ? p[5] : p[4];
                    // Un peu plus grande aussi, pour rejoindre ses voisines aux arêtes.
                    float d = 0.014F / Math.max(0.02F, (float) Math.sqrt((p[0] - c0[0]) * (p[0] - c0[0]) + (p[1] - c0[1]) * (p[1] - c0[1]) + (p[2] - c0[2]) * (p[2] - c0[2])));
                    float[] g = new float[9];
                    for (int l = 0; l < 9; l++) g[l] = p[l] + (p[l] - c0[l]) * d;
                    Vector3f x = t.place(g[0], g[1], g[2]).add(nor.x * 0.008F, nor.y * 0.008F, nor.z * 0.008F);
                    float[] v = {x.x, x.y, x.z, nor.x, nor.y, nor.z, s / MOTIF, w / MOTIF};
                    System.arraycopy(v, 0, out, n, 8);
                    float[] v2 = {g[6] + nor2.x * 0.008F, g[7] + nor2.y * 0.008F, g[8] + nor2.z * 0.008F, nor2.x, nor2.y, nor2.z, v[6], v[7]};
                    System.arraycopy(v2, 0, debout, n, 8);
                    n += 8;
                }
            }
        }
        return new CarcasseClient.Double(CarcasseClient.simple(CHAIR, Arrays.copyOf(out, n)), Arrays.copyOf(debout, n), Arrays.copyOf(face, n / 32));
    }

    /** Garde la partie d'une face où {@code signe} × (coordonnée − limite) est positif. */
    private static List<float[]> coupe(List<float[]> poly, int axe, float limite, int signe) {
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < poly.size(); i++) {
            float[] p = poly.get(i), q = poly.get((i + 1) % poly.size());
            float a = (p[axe] - limite) * signe, b = (q[axe] - limite) * signe;
            if (a >= 0) out.add(p);
            if (a >= 0 != b >= 0) {
                float k = a / (a - b);
                float[] m = new float[p.length];
                for (int l = 0; l < m.length; l++) m[l] = Mth.lerp(k, p[l], q[l]);
                out.add(m);
            }
        }
        return out;
    }

    /**
     * Le tour du corps sur toute sa longueur, lissé : la peau décollée est souple, elle passe par-dessus les creux et les bosses
     * (épaule, crinière, oreille) au lieu de les suivre d'un coup, ce qui déchirait sa texture.
     */
    private static float[][] profil(Mort m) {
        if (m.profil != null) return m.profil;
        Tronc t = m.tronc;
        float[][] brut = new float[COUPES][TOUR];
        for (int j = 0; j < TOUR; j++) {
            float[] col = new float[COUPES];
            int n = 0;
            for (int i = 0; i < COUPES; i++) {
                brut[i][j] = loin(m, Mth.lerp(i / (COUPES - 1F), t.u0 + 0.01F, t.u1 - 0.01F), tour(j));
                if (brut[i][j] > 0) col[n++] = brut[i][j];
            }
            Arrays.sort(col, 0, n);
            float milieu = n == 0 ? t.haut * 0.5F : col[n / 2];
            for (int i = 0; i < COUPES; i++) brut[i][j] = brut[i][j] <= 0 ? milieu : Math.min(brut[i][j], milieu * 1.35F);
        }
        // D'abord le plus haut des voisins, pour rester au-dessus du corps, puis leur moyenne.
        float[][] p = new float[COUPES][TOUR];
        for (int i = 0; i < COUPES; i++) for (int j = 0; j < TOUR; j++)
            for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) p[i][j] = Math.max(p[i][j], brut[Mth.clamp(i + a, 0, COUPES - 1)][Mth.clamp(j + b, 0, TOUR - 1)]);
        for (int passe = 0; passe < 3; passe++) {
            float[][] q = new float[COUPES][TOUR];
            for (int i = 0; i < COUPES; i++) for (int j = 0; j < TOUR; j++) {
                float somme = 0;
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) somme += p[Mth.clamp(i + a, 0, COUPES - 1)][Mth.clamp(j + b, 0, TOUR - 1)];
                q[i][j] = somme / 9;
            }
            p = q;
        }
        return m.profil = p;
    }

    /** La peau du tronc à cet endroit, sans suivre les pattes couchées à côté de lui ; -1 si rien. */
    private static float loin(Mort m, float u, float tour) {
        Tronc t = m.tronc;
        if (m.flancs == null) {
            // Une patte n'est large que par endroits : le flanc, lui, est là presque partout.
            m.flancs = new float[2];
            for (int c = 0; c < 2; c++) {
                float a = c == 0 ? 0.04F : 0.96F;
                float[] col = new float[COUPES];
                int n = 0;
                for (int i = 0; i < COUPES; i++) {
                    float l = t.loin(Mth.lerp(i / (COUPES - 1F), t.u0 + 0.01F, t.u1 - 0.01F), a);
                    if (l > 0) col[n++] = l * t.travers(a);
                }
                Arrays.sort(col, 0, n);
                m.flancs[c] = n == 0 ? (t.v1 - t.v0) / 2 : col[n * 2 / 5] * 1.2F;
            }
        }
        float l = t.loin(u, tour), large = m.flancs[tour < 0.5F ? 0 : 1], travers = t.travers(tour);
        return travers * l > large ? large / travers : l;
    }

    private static float tour(float j) {
        return BAS + ENTIER * j / (TOUR - 1F);
    }

    /** La longueur de peau qui pend au bord. */
    private static float pan(Mort m) {
        float corps = m.tronc.u1 - m.tronc.u0;
        return Math.min(m.peau * corps * 0.8F, Math.min(0.2F * corps, 0.4F));
    }

    /** Où la main tient la peau, sur le tour du corps : du côté de celui qui tire. */
    private static float prise(Mort m) {
        return m.cote > 0 ? 0.62F : 0.38F;
    }

    /**
     * La peau décollée, repliée de l'autre côté du bord : {@code s} de 0 (au bord) à 1 (sa fin). Quand on tire, elle se tend vers la
     * main comme un drap pris par un coin : au-dessus tout droit, et sur les deux flancs elle se décolle, s'allonge et remonte vers la main.
     */
    private static Vector3f rabat(Mort m, float s, float tour, @Nullable Vector3f main) {
        Vector3f p = pose(m, s, tour);
        if (m.tension() < 0.01F) return p;
        float ecart = (tour - prise(m)) / 0.17F, k = m.tension() * (float) Math.exp(-ecart * ecart);
        p = flanc(m, s, tour, p);
        if (k < 0.01F) return p;
        Tronc t = m.tronc;
        // De son propre bord, tout droit vers la main, un peu resserrée.
        Vector3f bord = pose(m, 0, tour), milieu = pose(m, 0, prise(m)), dir = t.vers(prise(m)).mul(0.85F).add(t.place(m.sens * 0.4F, 0, m.cote * 0.5F)).normalize().mul(pan(m) * 1.05F);
        if (main != null) {
            // Elle s'étire un peu, pas plus.
            dir.set(main).sub(milieu);
            float loin = dir.length(), max = Math.max(pan(m) * 1.9F, Math.min(0.25F, m.peau));
            if (loin > max) dir.mul(max / loin);
        }
        Vector3f tendue = new Vector3f(milieu).sub(bord).mul(0.45F * s * s).add(bord).add(dir.mul(s));
        return p.lerp(tendue, k);
    }

    /** La peau d'un flanc pendant qu'on tire : elle reste tenue à son bord, s'étire en remontant le long du corps, et fait des plis vers la main. */
    private static Vector3f flanc(Mort m, float s, float tour, Vector3f couchee) {
        float loin = Math.abs(tour - prise(m)), k = m.tension() * (1 - 0.35F * Mth.clamp((loin - 0.2F) / 0.4F, 0, 1)), l = pan(m);
        // Elle glisse autour du corps sans jamais le traverser.
        float vers = Mth.lerp(0.42F * k * s * Math.min(1, loin / 0.15F), tour, prise(m)), plis = Mth.sin(tour * 46) * 0.014F;
        Vector3f p = pose(m, s * (1 + 0.55F * k), vers);
        // Juste sous la main, elle reste contre le corps : elle ne passe pas à travers le bras.
        p.add(m.tronc.vers(vers).mul((l * 0.5F * s + plis * Math.min(1, s * 3)) * k * Mth.clamp((loin - 0.08F) / 0.3F, 0, 1)));
        p.y = Math.max(p.y, 0.015F);
        return s <= 0 ? couchee : p;
    }

    /** La peau décollée quand personne ne tire : couchée sur le corps. */
    private static Vector3f pose(Mort m, float s, float tour) {
        Tronc t = m.tronc;
        float grand = pan(m);
        // Son bord libre n'est pas droit.
        float l = grand * s * (0.9F + 0.1F * Mth.sin(tour * 17 + 1)), u = m.bord() + m.sens * l;
        float ourlet = Math.min(0.05F, grand * 0.3F);
        float dehors = 0.018F + 0.02F * t.haut + ourlet * Mth.sin(Math.min(1, s * 3) * Mth.HALF_PI) * (1 - 0.6F * s);
        float[][] p = profil(m);
        float i = Mth.clamp((u - t.u0) / (t.u1 - t.u0), 0, 1) * (COUPES - 1.001F), j = Mth.clamp((tour - BAS) / ENTIER, 0, 1) * (TOUR - 1.001F);
        int i0 = (int) i, j0 = (int) j;
        float loin = Mth.lerp(i - i0, Mth.lerp(j - j0, p[i0][j0], p[i0][j0 + 1]), Mth.lerp(j - j0, p[i0 + 1][j0], p[i0 + 1][j0 + 1]));
        if (s < 0.14F) {
            // Elle part du corps lui-même, sinon on verrait du poil entre la chair et elle.
            float vrai = loin(m, m.bord(), tour);
            if (vrai > 0) return t.a(u, tour, Mth.lerp(s / 0.14F, Math.min(vrai, loin) + 0.016F, loin + dehors));
        }
        return t.a(u, tour, loin + dehors);
    }

    /** Le poil du corps, carré par carré : un seul point de sa texture chacun, comme un pixel. */
    private static void poils(Mort m, LivingEntity corps) {
        if (m.poils != null) return;
        Tronc t = m.tronc;
        m.poils = new float[POILS][FIN - 1][];
        // Le rendu qui couvre le plus de faces : le corps, pas les yeux ni les bois.
        List<CarcasseClient.Morceau> tout = CarcasseClient.entier(corps, m.reste);
        CarcasseClient.Morceau peau = null;
        for (CarcasseClient.Morceau k : tout) if (peau == null || k.f().length > peau.f().length) peau = k;
        if (peau == null) return;
        m.poil = peau.type();
        float[] f = peau.f(), moyen = null;
        for (int i = 0; i < POILS; i++) for (int j = 0; j < FIN - 1; j++) {
            float tour = tour((j + 0.5F) * (TOUR - 1) / (FIN - 1));
            Vector3f o = t.place(Mth.lerp((i + 0.5F) / POILS, t.u0, t.u1), t.haut * 0.3F, (t.v0 + t.v1) / 2), d = t.vers(tour);
            float loin = -1;
            for (int q = 0; q + 32 <= f.length; q += 32) for (int k = 1; k < 3; k++) {
                int b = q + k * 8, c = b + 8;
                float r = Intersectionf.intersectRayTriangle(o.x, o.y, o.z, d.x, d.y, d.z, f[q], f[q + 1], f[q + 2], f[b], f[b + 1], f[b + 2], f[c], f[c + 1], f[c + 2], 1.0E-7F);
                if (r <= loin) continue;
                loin = r;
                Vector3f x = new Vector3f(d).mul(r).add(o), a = new Vector3f(f[q], f[q + 1], f[q + 2]), ab = new Vector3f(f[b], f[b + 1], f[b + 2]).sub(a), ac = new Vector3f(f[c], f[c + 1], f[c + 2]).sub(a), ax = x.sub(a);
                float bb = ab.dot(ab), bc = ab.dot(ac), cc = ac.dot(ac), xb = ax.dot(ab), xc = ax.dot(ac), det = bb * cc - bc * bc;
                float v = (cc * xb - bc * xc) / det, w = (bb * xc - bc * xb) / det;
                m.poils[i][j] = new float[]{f[q + 6] + (f[b + 6] - f[q + 6]) * v + (f[c + 6] - f[q + 6]) * w, f[q + 7] + (f[b + 7] - f[q + 7]) * v + (f[c + 7] - f[q + 7]) * w};
            }
            if (m.poils[i][j] == null) m.poils[i][j] = moyen;
            else moyen = m.poils[i][j];
        }
    }

    // ---- la tranche qui tombe ----

    /** Une tranche détachée : ses faces autour de son milieu, son épaisseur, de quel côté du corps elle tombe, et de combien elle était déjà ouverte au-dessus de {@code y}. */
    private record Chute(List<CarcasseClient.Morceau> faces, Vector3f milieu, float epais, float cote, long debut, float y, float pente) {}

    private static final long TOMBE = 560, RAMASSE = 950, PARTIE = 1450, AFFAISSE = 600;

    private static float doux(float k) {
        k = Mth.clamp(k, 0, 1);
        return k * k * (3 - 2 * k);
    }

    /** Les nouvelles tranches coupées se détachent, du côté du joueur le plus proche. */
    private static void detache(Mort m, LivingEntity corps, long now) {
        if (m.vues < 0) {
            m.vues = m.tranches;
            m.vide = m.parts > 0 && m.tranches >= m.parts ? 0 : -1;
            m.craque = m.vide == 0;
        }
        while (m.vues < m.tranches && m.parts > 0) {
            Tronc t = m.tronc;
            List<CarcasseClient.Morceau> faces = bout(m, corps, m.vues++);
            float a = Float.MAX_VALUE, b = -a, vm = (t.v0 + t.v1) / 2;
            for (CarcasseClient.Morceau f : faces) for (int i = 0; i < f.f().length; i += 8) {
                a = Math.min(a, t.u(f.f()[i], f.f()[i + 2]));
                b = Math.max(b, t.u(f.f()[i], f.f()[i + 2]));
            }
            Vector3f c = t.place((a + b) / 2, t.haut / 2, vm);
            m.bout = m.boutPlie = List.of();
            m.plie = -1;
            for (CarcasseClient.Morceau f : faces) for (int i = 0; i < f.f().length; i += 8) {
                f.f()[i] -= c.x;
                f.f()[i + 1] -= c.y;
                f.f()[i + 2] -= c.z;
            }
            var p = m.level.getNearestPlayer(corps, 8);
            float cote = p == null || t.v((float) (p.getX() - corps.getX()), (float) (p.getZ() - corps.getZ())) >= vm ? 1 : -1;
            float y = m.ouverteY, pente = (m.sens > 0 ? -1 : 1) * m.ouverte / Math.max(0.02F, t.haut - y);
            m.chutes.add(new Chute(m.ouverte > 0 ? CarcasseClient.plie(faces, y - c.y) : faces, c, b - a, cote, now, y - c.y, pente));
            m.ouverte = 0;
            if (m.vues >= m.parts) m.vide = now;
        }
        m.chutes.removeIf(c -> now - c.debut > PARTIE);
    }

    /** Où est le milieu d'une tranche qui tombe : elle bascule à plat, à côté du corps. */
    private static Vector3f chute(Mort m, Chute c, long now) {
        float age = now - c.debut, k = Mth.clamp(age / TOMBE, 0, 1), s = emporte(c, now), saut = (age - TOMBE) / 140F;
        float loin = (m.tronc.v1 - m.tronc.v0) / 2 + 0.16F, bas = c.epais / 2 + 0.02F;
        // Elle se décolle, bascule, tombe de plus en plus vite et rebondit à peine ; puis il la ramène contre lui.
        float y = Mth.lerp(k * k * k, c.milieu.y, bas) + 0.1F * Mth.sin(doux(k) * Mth.PI) + (saut > 0 && saut < 1 ? 0.018F * Mth.sin(saut * Mth.PI) : 0) + 0.22F * s;
        return new Vector3f(c.milieu).add(m.tronc.place(0, 0, c.cote * (loin * doux(k) + 0.5F * s))).setComponent(1, y);
    }

    /** De 0 à 1 : l'autre main l'a prise et l'emporte. */
    private static float emporte(Chute c, long now) {
        float k = Mth.clamp((now - c.debut - RAMASSE) / (float) (PARTIE - RAMASSE), 0, 1);
        return k * k * (2 - k);
    }

    private static void chutes(PoseStack ps, MultiBufferSource buffers, Mort m, Vector3f o, long now, int lum) {
        for (Chute c : m.chutes) {
            long age = now - c.debut;
            float k = Mth.clamp(age / (float) TOMBE, 0, 1), s = emporte(c, now), reste = 1 - 0.7F * s * s, ferme = 1 - doux(k * 1.4F);
            Vector3f p = chute(m, c, now), axe = m.tronc.place(0, 0, 1);
            ps.pushPose();
            ps.translate(o.x + p.x, o.y + p.y, o.z + p.z);
            ps.mulPose(new org.joml.Quaternionf().rotateAxis(doux(k * k * 0.4F + k * 0.6F) * Mth.HALF_PI * (m.sens > 0 ? 1 : -1), axe.x, axe.y, axe.z));
            ps.scale(reste, reste, reste);
            if (ferme > 0 && c.pente != 0) CarcasseClient.ecarte(ps, buffers, c.faces, new Vector3f(), m.tronc, c.y, c.pente * ferme, lum);
            else CarcasseClient.dessine(ps, buffers, c.faces, new Vector3f(), lum);
            ps.popPose();
        }
    }

    /** Il ne reste que les os de ce corps. */
    static boolean vide(int corps) {
        Mort m = MORTS.get(corps);
        return m != null && m.parts > 0 && m.tranches >= m.parts;
    }

    /** Le prochain os à ramasser ; un peu d'un côté, puis de l'autre. */
    static Vector3f prochainOs(int corps, boolean cote) {
        Mort m = MORTS.get(corps);
        if (m == null || m.tronc == null) return new Vector3f(0, 0.1F, 0);
        float a = Math.min(m.limite(0), m.limite(m.parts)), b = Math.max(m.limite(0), m.limite(m.parts)), large = (m.tronc.v1 - m.tronc.v0) / 2;
        return m.tronc.place(Mth.lerp(Math.min(0.97F, m.os + 0.07F), a, b), 0.06F, (m.tronc.v0 + m.tronc.v1) / 2 + (cote ? 0.45F : -0.45F) * large);
    }

    /** La tranche à ramasser, pour l'autre main du boucher ; null s'il n'y en a pas au sol. */
    static @Nullable Vector3f aRamasser(int corps) {
        Mort m = MORTS.get(corps);
        long now = Util.getMillis();
        if (m == null || m.tronc == null) return null;
        for (Chute c : m.chutes) if (now - c.debut > TOMBE * 0.7F) return chute(m, c, now).add(0, c.epais / 2 * (1 - emporte(c, now)), 0);
        return null;
    }

    /** De 0 (la carcasse tient) à 1 (elle est à plat), avec un petit rebond. */
    private static float affaisse(Mort m, long now) {
        if (m.vide < 0) return 0;
        if (m.vide == 0) return 1;
        float t = (now - m.vide - AFFAISSE) / 330F;
        return t <= 0 ? 0 : t < 1 ? t * t : t < 1.6F ? 1 - 0.14F * Mth.sin((t - 1) / 0.6F * Mth.PI) : 1;
    }

    // ---- le dessin ----

    static void dessine(PoseStack ps, MultiBufferSource buffers, Vec3 camera, float partiel) {
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        for (var e : MORTS.entrySet()) {
            Mort m = e.getValue();
            if (m.level != mc.level || !(m.level.getEntity(e.getKey()) instanceof LivingEntity corps) || corps.isInvisible()) continue;
            m.avance(now);
            Vec3 lieu = corps.getPosition(partiel);
            if (m.peau <= 0 && m.bilan == 0 || lieu.distanceToSqr(camera) > 64 * 64 || tronc(m, corps) == null) continue;
            Vector3f o = lieu.subtract(camera).toVector3f();
            int lum = LevelRenderer.getLightColor(m.level, BlockPos.containing(corps.getX(), corps.getY() + 0.5, corps.getZ()));
            sang(ps, buffers.getBuffer(SANG), m, corps, o, lum);
            detache(m, corps, now);
            if (m.vide >= 0) {
                float chute = affaisse(m, now);
                CarcasseClient.affaisse(m.reste, m.tronc, m.limite(0), m.limite(m.tranches), chute, m.os);
                if (chute >= 0.95F && !m.craque) {
                    m.craque = true;
                    m.level.playLocalSound(corps.getX(), corps.getY(), corps.getZ(), net.minecraft.sounds.SoundEvents.SKELETON_HURT, net.minecraft.sounds.SoundSource.PLAYERS, 0.6F, 0.6F, false);
                    m.level.playLocalSound(corps.getX(), corps.getY(), corps.getZ(), net.minecraft.sounds.SoundEvents.BONE_BLOCK_FALL, net.minecraft.sounds.SoundSource.PLAYERS, 1F, 0.8F, false);
                }
            }
            chutes(ps, buffers, m, o, now, lum);
            int parties = m.parties();
            float x = m.limite(m.tranches), y0 = m.limite(m.tranches + 1);
            m.reste.tient0 = parties > m.tranches ? Math.min(x, y0) : Float.NaN;
            m.reste.tient1 = parties > m.tranches ? Math.max(x, y0) : Float.NaN;
            if (parties > 0 && m.parts > 0) CarcasseClient.dessine(ps, buffers, corps, m.reste, m.tronc, m.limite(0), m.limite(parties), parties, o, lum);
            if (parties > m.tranches) {
                // La tranche en cours tient encore par le bas : son haut s'écarte.
                float y = charniere(m);
                bout(m, corps, m.tranches);
                if (m.plieA != y) {
                    m.boutPlie = CarcasseClient.plie(m.bout, y);
                    m.plieA = y;
                }
                CarcasseClient.ecarte(ps, buffers, m.boutPlie, o, m.tronc, y, (m.sens > 0 ? -1 : 1) * m.ecarte / Math.max(0.02F, m.tronc.haut - y), lum);
            }
            if (m.peau <= 0) continue;
            chair(m);
            VertexConsumer vc = buffers.getBuffer(CHAIR);
            float[] c = m.chair;
            for (int i = 0; i + 8 <= c.length; i += 8) point(ps, vc, o.x + c[i], o.y + c[i + 1], o.z + c[i + 2], c[i + 6], c[i + 7], c[i + 3], c[i + 4], c[i + 5], lum, 0xFFFFFFFF);
            if (m.peau < 1 && (m.bord() - m.limite(parties)) * (m.sens > 0 ? 1 : -1) > 0) {
                poils(m, corps);
                rabat(ps, buffers, m, o, lum);
            }
        }
    }

    private static void rabat(PoseStack ps, MultiBufferSource buffers, Mort m, Vector3f o, int lum) {
        Vector3f main = Util.getMillis() - m.mainA < 100 ? m.main : null;
        Vector3f[][] g = new Vector3f[LONG][FIN], normales = new Vector3f[LONG][FIN];
        for (int i = 0; i < LONG; i++) for (int j = 0; j < FIN; j++) g[i][j] = rabat(m, i / (LONG - 1F), tour(j * (TOUR - 1F) / (FIN - 1)), main);
        // La texture suit la vraie longueur de peau, depuis son bord libre : elle ne s'étire pas et ne glisse pas quand on tire.
        float l = pan(m) / (LONG - 1) / MOTIF, fait = 0;
        float[] w = new float[FIN];
        for (int j = 1; j < FIN; j++) {
            fait += pose(m, 0.5F, tour(j * (TOUR - 1F) / (FIN - 1))).distance(pose(m, 0.5F, tour((j - 1) * (TOUR - 1F) / (FIN - 1)))) / MOTIF;
            w[j] = fait;
        }
        // Vers le dehors quand elle est couchée : de ce côté on voit le dessous de la peau, de l'autre le poil.
        for (int i = 0; i < LONG; i++) for (int j = 0; j < FIN; j++) {
            Vector3f n = new Vector3f(g[Math.min(i + 1, LONG - 1)][j]).sub(g[Math.max(i - 1, 0)][j]).cross(new Vector3f(g[i][Math.min(j + 1, FIN - 1)]).sub(g[i][Math.max(j - 1, 0)])).mul(-m.sens);
            normales[i][j] = n.lengthSquared() < 1.0E-12F ? new Vector3f(0, 1, 0) : n.normalize();
        }
        VertexConsumer vc = buffers.getBuffer(DESSOUS);
        for (int i = 0; i + 1 < LONG; i++) for (int j = 0; j + 1 < FIN; j++) for (int c = 0; c < 4; c++) {
            int a = i + (c >> 1), b = j + (c == 1 || c == 2 ? 1 : 0);
            Vector3f p = g[a][b], n = normales[a][b];
            // Plus sombre et humide près du bord.
            point(ps, vc, o.x + p.x, o.y + p.y, o.z + p.z, (LONG - 1 - a) * l, w[b], n.x, n.y, n.z, lum, a == 0 ? 0xFFC98F8A : 0xFFFFFFFF);
        }
        if (m.poil == null) return;
        vc = buffers.getBuffer(m.poil);
        Tronc t = m.tronc;
        for (int i = 0; i + 1 < LONG; i++) for (int j = 0; j + 1 < FIN; j++) {
            // Ce morceau de peau était de l'autre côté du bord, à la même distance.
            float u = m.bord() - m.sens * pan(m) * (i + 0.5F) / (LONG - 1);
            float[] poil = m.poils[Mth.clamp((int) ((u - t.u0) / (t.u1 - t.u0) * POILS), 0, POILS - 1)][j];
            if (poil == null) continue;
            for (int c = 0; c < 4; c++) {
                int a = i + (c >> 1), b = j + (c == 1 || c == 2 ? 1 : 0);
                Vector3f p = g[a][b], n = normales[a][b];
                float e = 0.012F;
                point(ps, vc, o.x + p.x - n.x * e, o.y + p.y - n.y * e, o.z + p.z - n.z * e, poil[0], poil[1], -n.x, -n.y, -n.z, lum, 0xFFFFFFFF);
            }
        }
    }

    /** Le sang coule sous le corps, en petits carrés, et seulement là où il y a un sol. */
    private static void sang(PoseStack ps, VertexConsumer vc, Mort m, LivingEntity corps, Vector3f o, int lum) {
        int pour = (int) (Math.max(m.peau, m.bilan == 1 ? 0.6F : 0) * 24);
        Tronc t = m.tronc;
        if (pour != m.sangPour) {
            m.sangPour = pour;
            float f = Mth.sqrt(pour / 24F), uc = (t.u0 + t.u1) / 2, vc0 = (t.v0 + t.v1) / 2;
            float ru = (t.u1 - t.u0) / 2 * f * 1.15F, rv = ((t.v1 - t.v0) / 2 + Math.min(0.45F, t.haut * 0.8F)) * f;
            float r = Math.max(ru, rv) * 1.3F, y = (float) corps.getY();
            Vector3f c = t.place(uc, 0, vc0);
            float[] out = new float[1024];
            int n = 0, graine = corps.getId() * 31;
            int x0 = Mth.floor((corps.getX() + c.x - r) / GOUTTE), x1 = Mth.ceil((corps.getX() + c.x + r) / GOUTTE);
            int z0 = Mth.floor((corps.getZ() + c.z - r) / GOUTTE), z1 = Mth.ceil((corps.getZ() + c.z + r) / GOUTTE);
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
                float px = (float) ((x + 0.5) * GOUTTE - corps.getX()), pz = (float) ((z + 0.5) * GOUTTE - corps.getZ());
                float du = (t.u(px, pz) - uc) / ru, dv = (t.v(px, pz) - vc0) / rv, angle = (float) Mth.atan2(dv, du);
                float bosse = 1 + 0.13F * Mth.sin(angle * 3 + graine) + 0.1F * Mth.sin(angle * 7 + graine * 2) + 0.05F * Mth.sin(angle * 13);
                if (du * du + dv * dv > bosse * bosse) continue;
                BlockPos sol = BlockPos.containing((x + 0.5) * GOUTTE, y - 0.01, (z + 0.5) * GOUTTE);
                if (!m.level.getBlockState(sol).isFaceSturdy(m.level, sol, Direction.UP)) continue;
                if (n + 2 > out.length) out = Arrays.copyOf(out, out.length * 2);
                out[n++] = (float) (x * GOUTTE - corps.getX());
                out[n++] = (float) (z * GOUTTE - corps.getZ());
            }
            m.sang = Arrays.copyOf(out, n);
        }
        float y = o.y + 0.006F, g = GOUTTE;
        for (int i = 0; i + 2 <= m.sang.length; i += 2) {
            float x = o.x + m.sang[i], z = o.z + m.sang[i + 1], a = (m.sang[i] + 8) / 2, b = (m.sang[i + 1] + 8) / 2, k = g / 2;
            point(ps, vc, x, y, z, a, b, 0, 1, 0, lum, 0xFFFFFFFF);
            point(ps, vc, x, y, z + g, a, b + k, 0, 1, 0, lum, 0xFFFFFFFF);
            point(ps, vc, x + g, y, z + g, a + k, b + k, 0, 1, 0, lum, 0xFFFFFFFF);
            point(ps, vc, x + g, y, z, a + k, b, 0, 1, 0, lum, 0xFFFFFFFF);
        }
    }

    private static void point(PoseStack ps, VertexConsumer vc, float x, float y, float z, float u, float v, float nx, float ny, float nz, int lum, int couleur) {
        vc.addVertex(ps.last(), x, y, z).setColor(couleur).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(lum).setNormal(ps.last(), nx, ny, nz);
    }
}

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
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Le geste de celui qui dépèce, vu par tous : à genoux contre le corps, une main posée sur la peau, l'autre qui passe le couteau.
 * La pointe est exactement là où elle est dans son mini-jeu ({@link DepecageClient}), qui l'envoie aux autres joueurs.
 * Les entailles restent sur le corps. À la 1re personne, on voit ses deux bras et le couteau dans le monde.
 */
public final class DepeceurClient {
    /** Hauteur des yeux à genoux. */
    public static final double OEIL = 1.1;
    private static final float TOMBE_MS = 130, PLANTEE_MS = 220, GENOUX_MS = 450, COUPE_MS = 280, DERAPE_MS = 350;
    /** Sans nouvelles de lui, il a fini. */
    private static final long SILENCE_MS = 2500;
    /** Longueur du bras, et de la prise à la pointe du couteau, en pixels du modèle. */
    private static final float BRAS = 10, LAME = 10.4F, REPOS = 0.3F;
    /** Longueur de la hache de boucher dans le monde, du poing au bout. */
    private static final float HACHE = 0.88F, DESOSSER = 0.7F;
    /** Dans le modèle des couteaux : hauteur de la prise et de la pointe. */
    private static final float PRISE = 3, POINTE = 25;
    /** De combien il penche la tête de côté pour voir la lame du couteau à désosser ou de la scie. */
    static final float COTE = 0.34F;
    /** La hache se tient par le milieu du manche : il dépasse des deux côtés du poing. */
    private static final float MANCHE = 3.4F;
    /** Le manche traverse le poing, à cette distance du bout du bras, en pixels. */
    private static final float POING = 2;
    /** À la 1re personne : longueur du couteau, et taille des bras. */
    private static final float LAME_VUE = 0.56F, FIN = 1.15F, PIXEL = 0.9375F / 16;
    private static final Matrix4f MODELE = new Matrix4f().scale(-0.9375F, -0.9375F, 0.9375F).translate(0, -1.501F, 0).scale(1 / 16F);
    private static final ResourceLocation BLANC = ResourceLocation.withDefaultNamespace("block/white_concrete");
    private static final DustParticleOptions SANG = new DustParticleOptions(new Vector3f(0.45F, 0.03F, 0.03F), 0.6F);

    private static final net.minecraft.core.particles.ParticleOptions BOUTS = new net.minecraft.core.particles.ItemParticleOption(
            net.minecraft.core.particles.ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.BEEF));

    private static final net.minecraft.core.particles.ParticleOptions MORCEAU_OS = new net.minecraft.core.particles.ItemParticleOption(
            net.minecraft.core.particles.ParticleTypes.ITEM, new ItemStack(net.minecraft.world.item.Items.BONE_MEAL)), ECLATS_OS = new DustParticleOptions(new Vector3f(0.9F, 0.85F, 0.72F), 0.5F);

    private static final RenderType TACHES = PeauClient.rendu("taches");

    private static final class Geste {
        final ClientLevel level;
        final int corps;
        final boolean moi;
        final long debut = Util.getMillis();
        long fin = Long.MAX_VALUE, image = debut, nouvelles = debut, coupeA = -10_000, derapeA = -10_000;
        /** Pointe du couteau et main posée, par rapport au corps : où elles vont, et où elles sont. */
        @Nullable Vector3f but, pointe, appui, main;
        List<Vector3f> trace = List.of();
        int coupes = 0;
        /** À la hache : vers où pointe la lame (null : au couteau), et de combien elle est levée, de 0 à 1. */
        @Nullable Vector3f dir;
        float leve = 0.3F, leveBut = 0.3F, leveDe;
        long frappeA = -10_000;
        /** La tranche visée par le coup qui tombe : arrivé trop tard, il n'entame pas la suivante. */
        int tranche = 0;
        /** Vitesses de la lame, de la main et du bras : ils partent et s'arrêtent en douceur. */
        final Vector3f vPointe = new Vector3f(), vMain = new Vector3f();
        float vLeve = 0, penche = -1, avance = 0, dt = 0;
        /** L'outil de la découpe ({@link Corps#A_LA_HACHE}…), et où en est le va-et-vient de la lame, de -1 (vers lui) à 1. */
        int outil = 0;
        float va = 0, vaBut = 0, cote = 0;
        /** Au couteau à désosser, {@code va} dit où il en est sur ce chemin, de 0 à 1 ; le côté d'où sort le manche, et celui du tranchant. */
        List<Vector3f> chemin = List.of();
        @Nullable Vector3f axe, fil;
        /** Ce que fait la lame qui va et vient : son écart, la profondeur, et ce qu'elle coupe ; null si elle est levée. */
        @Nullable Vector3f scie;
        /** Ce que va faire le coup qui tombe : son écart, la profondeur après, et ce qu'il touche. */
        @Nullable Vector3f coup;
        /** À main nue, il ramasse les os : quand il a pris le dernier (0 : pas encore), et lequel il vise. */
        boolean ramasse = false;
        long prisA = 0;
        int pris = 0;
        /** De 0 à 1 : il tire sur la peau. */
        float effort = 0;

        Geste(ClientLevel level, int corps, boolean moi) {
            this.level = level;
            this.corps = corps;
            this.moi = moi;
        }

        /** Il s'agenouille puis se relève en douceur, 0 à 1. */
        float force() {
            long now = Util.getMillis();
            float k = Mth.clamp(Math.min((now - debut) / GENOUX_MS, fin == Long.MAX_VALUE ? 1 : 1 - (now - fin) / GENOUX_MS), 0, 1);
            return k * k * (3 - 2 * k);
        }

        void avance() {
            long now = Util.getMillis();
            dt = Math.min(now - image, 200);
            image = now;
            effort += (PeauClient.tension(corps) - effort) * (1 - (float) Math.exp(-dt / 140));
            float f = (now - frappeA) / TOMBE_MS;
            boolean frappe = now - frappeA < TOMBE_MS + PLANTEE_MS;
            if (frappe) {
                leve = f < 1 ? leveDe * (1 - f * f) : 0;
                vLeve = 0;
            } else {
                float w = moi ? 0.02F : 0.014F, e = (float) Math.exp(-w * dt), x = leve - leveBut, d = (vLeve + w * x) * dt;
                vLeve = (vLeve - w * d) * e;
                leve = Mth.clamp(leveBut + (x + d) * e, 0, 1);
            }
            va = moi ? vaBut : va + (vaBut - va) * (1 - (float) Math.exp(-dt / 55));
            Vector3f vers = but;
            float c = (now - coupeA) / COUPE_MS;
            // Une coupe : la lame descend d'un trait le long de l'entaille.
            if (c < 1 && trace.size() > 1) {
                float p = c * c * (3 - 2 * c) * (trace.size() - 1);
                int i = Math.min(trace.size() - 2, (int) p);
                vers = new Vector3f(trace.get(i)).lerp(trace.get(i + 1), p - i);
            }
            if (vers != null) pointe = dir == null ? glisse(pointe, vers, dt / (moi ? 35 : 80)) : ressort(pointe, vPointe, vers, frappe ? 0.045F : moi ? 0.018F : 0.013F, dt);
            if (appui != null) main = dir == null ? glisse(main, appui, dt / 160) : ressort(main, vMain, appui, 0.012F, dt);
        }

        private static Vector3f glisse(@Nullable Vector3f de, Vector3f vers, float k) {
            return de == null ? new Vector3f(vers) : de.lerp(vers, 1 - (float) Math.exp(-k));
        }

        /** Va vers ce point comme tiré par un ressort bien amorti : pas de départ ni d'arrêt brusque. */
        private static Vector3f ressort(@Nullable Vector3f de, Vector3f vitesse, Vector3f vers, float w, float dt) {
            if (de == null) return new Vector3f(vers);
            float e = (float) Math.exp(-w * dt);
            Vector3f x = new Vector3f(de).sub(vers), d = new Vector3f(x).mul(w).add(vitesse).mul(dt);
            vitesse.sub(new Vector3f(d).mul(w)).mul(e);
            return x.add(d).mul(e).add(vers);
        }

        void frappe() {
            tranche = PeauClient.tranches(corps);
            frappeA = Util.getMillis();
            leveDe = leve;
            coupes++;
        }

        /** Longueur de l'outil dans le monde, du poing au bout. */
        float taille() {
            return outil == Corps.AU_COUTEAU ? DESOSSER : HACHE;
        }

        /** Le couteau à désosser : la pointe dans la viande, le tranchant vers là où il va, le manche vers le haut et vers lui. */
        private Vector3f[] desosse(float leve, float biais) {
            Vector3f p = pointe == null ? but : pointe, sort = new Vector3f(0, 1, 0), va = new Vector3f(dir).negate();
            if (chemin.size() > 7) {
                int i = Mth.clamp(Math.round(Mth.clamp(this.va, 0, 1) * (chemin.size() - 1)), 3, chemin.size() - 4);
                va = new Vector3f(chemin.get(i + 3)).sub(chemin.get(i - 3)).normalize();
                sort = new Vector3f(va).cross(PeauClient.enLong(corps));
                if (sort.dot(dir) - sort.y > 0) sort.negate();
            }
            float k = 1 - (float) Math.exp(-dt / 90);
            axe = axe == null ? sort : axe.lerp(sort, k);
            fil = fil == null ? va : fil.lerp(va, k);
            // Vu des autres, le couteau est plus couché vers lui : son bras arrive jusqu'à la viande.
            Vector3f manche = biais == 0 ? new Vector3f(axe).mul(0.35F).add(new Vector3f(dir).mul(-0.8F)).add(0, 0.45F, 0).normalize()
                    : new Vector3f(axe).mul(0.6F).add(new Vector3f(fil).mul(0.2F)).add(0, 0.5F, 0).add(new Vector3f(dir).cross(0, 1, 0).mul(biais * 0.7F)).normalize();
            Vector3f f = new Vector3f(fil).sub(new Vector3f(manche).mul(fil.dot(manche))).normalize();
            Vector3f main = new Vector3f(manche).mul(taille() * 0.8F).add(new Vector3f(f).mul(-taille() * 0.05F)).add(p).add(new Vector3f(axe).mul(0.12F * leve));
            return new Vector3f[]{main, new Vector3f(manche).mul(-taille()).add(main), f};
        }

        /** La scie : la lame va et vient dans l'entaille, un peu inclinée. */
        private Vector3f[] lame(float leve, float biais) {
            float taille = taille(), a = -0.12F + 0.1F * va + 0.35F * leve;
            Vector3f dir = new Vector3f(this.dir).rotateY(biais);
            Vector3f y = new Vector3f(dir).mul(Mth.cos(a)).add(0, Mth.sin(a), 0), fil = new Vector3f(dir).mul(Mth.sin(a)).add(0, -Mth.cos(a), 0);
            // Le point du tranchant qui touche la viande glisse le long de la lame.
            Vector3f main = new Vector3f(y).mul(-taille * 0.6F).add(new Vector3f(dir).mul(va * 0.2F))
                    .add(new Vector3f(fil).mul(-taille * 0.23F)).add(pointe == null ? but : pointe).add(0, 0.16F * leve, 0);
            return new Vector3f[]{main, new Vector3f(y).mul(taille).add(main), fil};
        }

        /** Le manche, le bout de la hache et le côté de son tranchant, par rapport au corps ; {@code biais} : lame tournée de côté. */
        Vector3f[] hache(float leve, float biais) {
            if (outil == Corps.AU_COUTEAU) return desosse(leve, biais);
            if (outil > Corps.A_LA_HACHE) return lame(leve, biais * 0.9F);
            float taille = HACHE;
            float a = leve * 1.2F;
            Vector3f dir = new Vector3f(this.dir).rotateY(biais);
            Vector3f y = new Vector3f(dir).mul(Mth.cos(a)).add(0, Mth.sin(a), 0), fil = new Vector3f(dir).mul(Mth.sin(a)).add(0, -Mth.cos(a), 0);
            Vector3f main = new Vector3f(dir).mul(-taille * 0.62F - 0.06F * leve).add(pointe == null ? but : pointe).add(0, taille * 0.25F + 0.3F * leve, 0);
            return new Vector3f[]{main, new Vector3f(y).mul(taille).add(main), fil};
        }

        /** Le coup résonne jusque dans la tête : les yeux descendent un instant. */
        double choc() {
            float d = (Util.getMillis() - frappeA - TOMBE_MS) / 160F;
            return dir == null || d <= 0 || d >= 1 ? 0 : 0.035 * Mth.sin(d * Mth.PI) * (1 - d);
        }

        /** Le couteau a dérapé : il tremble un instant. */
        float secousse() {
            float d = (Util.getMillis() - derapeA) / DERAPE_MS;
            return d >= 1 ? 0 : (1 - d) * Mth.sin(d * 28);
        }
    }

    /** Une entaille : ses points, par rapport au corps, et la direction de sa largeur. */
    private record Entaille(List<Vector3f> points, Vector3f large, boolean hache) {}

    /** Par joueur. */
    private static final Map<Integer, Geste> GESTES = new HashMap<>();
    /** Par corps. */
    private static final Map<Integer, List<Entaille>> ENTAILLES = new HashMap<>();
    /** La caméra par rapport au corps, pour passer de l'une à l'autre. */
    private static Vec3 versCorps = Vec3.ZERO;

    private DepeceurClient() {}

    // ---- son propre geste, raconté par le mini-jeu ----

    @Nullable
    private static Geste mien() {
        LocalPlayer p = Minecraft.getInstance().player;
        Geste g = p == null ? null : GESTES.get(p.getId());
        return g == null || g.fin != Long.MAX_VALUE ? null : g;
    }

    static void commence(int corps) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        GESTES.put(mc.player.getId(), new Geste(mc.level, corps, true));
        envoie(corps, Corps.DEBUT, List.of(new Vector3f(0, 0.4F, 0)));
    }

    static void repere(Vec3 camera, LivingEntity corps, float partiel) {
        versCorps = camera.subtract(corps.getPosition(partiel));
    }

    private static Vector3f corps(Vector3f p) {
        return new Vector3f(p).add(versCorps.toVector3f());
    }

    /** Points de la peau sous le couteau et sous l'autre main, par rapport à la caméra. */
    static void vise(Vector3f pointe, @Nullable Vector3f appui) {
        Geste g = mien();
        if (g == null) return;
        g.but = corps(pointe);
        // À côté du corps s'il est trop petit pour y poser la main.
        if (appui == null) appui = new Vector3f(Minecraft.getInstance().gameRenderer.getMainCamera().getLeftVector()).mul(0.24F).add(pointe);
        g.appui = corps(appui);
    }

    /** Il détache la peau : la lame et la main sont au bord, déjà dans le repère du corps. */
    static void visePeau(Vector3f pointe, @Nullable Vector3f main) {
        Geste g = mien();
        if (g == null) return;
        g.but = pointe;
        if (main != null) g.appui = main;
    }

    /** À la hache : où elle va frapper, vers où pointe sa lame, de combien elle est levée, et où l'autre main s'appuie. */
    static void viseHache(Vector3f point, Vector3f dir, float leve, @Nullable Vector3f appui) {
        Geste g = mien();
        if (g == null) return;
        g.but = point;
        g.dir = dir;
        g.leveBut = leve;
        if (appui != null) g.appui = appui;
    }

    /** Le couteau à désosser ou la scie : où est la lame, où en est son va-et-vient, et ce qu'elle fait (null : levée). */
    static void viseLame(Vector3f point, Vector3f dir, float va, @Nullable Vector3f fait, @Nullable Vector3f appui) {
        Geste g = mien();
        if (g == null) return;
        viseHache(point, dir, fait == null ? 0.6F : 0, appui);
        g.vaBut = va;
        g.scie = fait;
        if (fait != null) PeauClient.entaille(g.corps, fait.y);
    }

    /** La lame est sortie du trait : elle entaille la viande à côté. */
    static void glisse(float ecart) {
        Geste g = mien();
        if (g == null || g.but == null || g.dir == null) return;
        scie(g);
        g.scie = new Vector3f(ecart, PeauClient.entaille(g.corps), Corps.A_COTE);
        scie(g);
        glisse(g, ecart);
        g.scie = null;
    }

    private static void glisse(Geste g, float ecart) {
        g.derapeA = Util.getMillis();
        PeauClient.Trait t = PeauClient.trait(g.corps, new Vector3f(), 1, ecart);
        if (t == null) return;
        eclats(g, t.ligne(), 7);
        marque(g, t.ligne());
    }

    private static void scie(Geste g) {
        if (g.scie != null && g.but != null && g.dir != null) envoie(g.corps, Corps.SCIE_VA, List.of(g.but, new Vector3f(g.dir.x, g.vaBut, g.dir.z), g.scie));
    }

    /** La dernière position de la lame part tout de suite : la tranche ne se détache pas avant. */
    static void scie() {
        Geste g = mien();
        if (g != null) scie(g);
    }

    /** Ce qui saute sous la lame : des petits bouts de viande, ou de la poussière d'os. */
    static void sciure(boolean os) {
        Geste g = mien();
        if (g != null) sciure(g, os);
    }

    private static void sciure(Geste g, boolean os) {
        Entity corps = g.level.getEntity(g.corps);
        if (g.but == null || corps == null) return;
        if (!os) {
            eclats(g, List.of(g.but), 2);
            return;
        }
        var r = g.level.random;
        Vector3f p = g.but;
        for (int i = 0; i < 3; i++) eclat(ECLATS_OS, 0.7F, corps.getX() + p.x, corps.getY() + p.y, corps.getZ() + p.z, (r.nextFloat() - 0.5) * 0.1, 0.03 + r.nextFloat() * 0.06, (r.nextFloat() - 0.5) * 0.1);
    }

    /** La hache tombe : à {@code ecart} blocs du trait, l'entaille ira jusqu'à {@code profondeur}, et elle touche {@code quoi} ({@link Corps#VIANDE}…). */
    static void frappe(float ecart, float profondeur, int quoi) {
        Geste g = mien();
        if (g == null || g.but == null || g.dir == null) return;
        g.frappe();
        g.coup = new Vector3f(ecart, profondeur, quoi);
        envoie(g.corps, Corps.FRAPPE, List.of(g.but, new Vector3f(g.dir.x, g.leveBut, g.dir.z), g.coup));
    }

    /** La hache qui tombait touche le corps. */
    static void touche() {
        Geste g = mien();
        if (g != null) touche(g);
    }

    private static void touche(Geste g) {
        Vector3f c = g.coup;
        g.coup = null;
        Entity corps = g.level.getEntity(g.corps);
        if (c == null || corps == null) return;
        int quoi = Math.round(c.z);
        PeauClient.Trait t = PeauClient.trait(g.corps, new Vector3f(), 1, c.x, g.tranche);
        List<Vector3f> ligne = t == null ? List.of() : t.ligne();
        if (PeauClient.tranches(g.corps) == g.tranche) PeauClient.entaille(g.corps, c.y);
        eclats(g, ligne, quoi == Corps.VIANDE ? 14 : 7);
        if (quoi >= Corps.OS && !ligne.isEmpty()) {
            // Des éclats d'os sautent du fond de l'entaille.
            var r = g.level.random;
            Vector3f p = t.point();
            for (int i = 0; i < (quoi == Corps.OS ? 12 : 4); i++) eclat(i % 3 == 0 ? MORCEAU_OS : ECLATS_OS, i % 3 == 0 ? 0.35F : 1, corps.getX() + p.x, corps.getY() + p.y, corps.getZ() + p.z,
                    (r.nextFloat() - 0.5) * 0.2, 0.1 + r.nextFloat() * 0.12, (r.nextFloat() - 0.5) * 0.2);
        }
        if (quoi == Corps.VIANDE || quoi == Corps.OS) return;
        g.derapeA = Util.getMillis();
        if (quoi == Corps.A_COTE) marque(g, ligne);
    }

    /** Un coup à côté laisse sa marque dans la viande. */
    private static void marque(Geste g, List<Vector3f> ligne) {
        if (ligne.size() < 6) return;
        List<Vector3f> marque = new ArrayList<>();
        for (Vector3f p : ligne.subList(ligne.size() / 4, ligne.size() * 3 / 4 + 1)) marque.add(new Vector3f(p).add(0, 0.006F, 0));
        ENTAILLES.computeIfAbsent(g.corps, k -> new ArrayList<>()).add(new Entaille(marque, PeauClient.enLong(g.corps), true));
    }

    static void tremble() {
        Geste g = mien();
        if (g != null) g.derapeA = Util.getMillis();
    }

    /** Sang et petits bouts de viande le long d'une ligne du corps. */
    static void eclats(List<Vector3f> ligne, int nombre) {
        Geste g = mien();
        if (g != null) eclats(g, ligne, nombre);
    }

    /** Un éclat, plus petit que ceux du jeu : de près, ils cachaient la viande. */
    private static void eclat(net.minecraft.core.particles.ParticleOptions type, float taille, double x, double y, double z, double dx, double dy, double dz) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.particles().get() == net.minecraft.client.ParticleStatus.MINIMAL) return;
        var p = mc.particleEngine.createParticle(type, x, y, z, dx, dy, dz);
        if (p != null && taille != 1) p.scale(taille);
    }

    private static void eclats(Geste g, List<Vector3f> ligne, int nombre) {
        Entity corps = g.level.getEntity(g.corps);
        if (corps == null || ligne.isEmpty()) return;
        var r = g.level.random;
        for (int i = 0; i < nombre; i++) {
            Vector3f p = ligne.get(r.nextInt(ligne.size()));
            eclat(i % 3 == 0 ? BOUTS : SANG, i % 3 == 0 ? 0.35F : 1, corps.getX() + p.x, corps.getY() + p.y + 0.03, corps.getZ() + p.z,
                    (r.nextFloat() - 0.5) * 0.12, 0.05 + r.nextFloat() * 0.08, (r.nextFloat() - 0.5) * 0.12);
        }
    }

    static void tire(int corps, float part, int sens, int faits) {
        PacketDistributor.sendToServer(new Corps.Geste(corps, Corps.TIRE, List.of(part, (float) sens, (float) faits)));
    }

    /** Un point de l'écran, dans le repère du corps. */
    static Vector3f versCorps(Vector3f p) {
        return corps(p);
    }

    static void coupe(List<Vector3f> points) {
        Geste g = mien();
        if (g == null) return;
        List<Vector3f> t = new ArrayList<>();
        for (Vector3f p : points) t.add(corps(p));
        coupe(g, t);
        if (!t.isEmpty()) envoie(g.corps, Corps.COUPE, t);
    }

    static void derape() {
        Geste g = mien();
        if (g == null) return;
        g.derapeA = Util.getMillis();
        if (g.but != null) envoie(g.corps, Corps.DERAPE, List.of(g.but));
    }

    /** Sa main va à l'os, puis le ramène contre lui. */
    private static void vaOs(Geste g, Player p, Entity corps) {
        Vector3f os = PeauClient.prochainOs(g.corps, g.pris % 2 == 0);
        boolean ramene = ramene(g);
        if (ramene) {
            Vec3 moi = p.position().add(Vec3.directionFromRotation(0, p.yBodyRot).scale(0.45)).subtract(corps.position());
            os = new Vector3f((float) moi.x, (float) moi.y + 0.55F, (float) moi.z);
        }
        g.but = os;
    }

    /** Il vient d'en prendre un, il l'a encore dans la main. */
    private static boolean ramene(Geste g) {
        return g.prisA > 0 && Util.getMillis() - g.prisA < 230;
    }

    static void finit() {
        Geste g = mien();
        if (g != null) g.fin = Util.getMillis();
    }

    private static void envoie(int corps, int etat, List<Vector3f> points) {
        List<Float> f = new ArrayList<>();
        for (Vector3f p : points) {
            f.add(p.x);
            f.add(p.y);
            f.add(p.z);
        }
        PacketDistributor.sendToServer(new Corps.Geste(corps, etat, f));
    }

    // ---- celui des autres ----

    public static void recevoir(Corps.Vue v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || v.joueur() == mc.player.getId() && v.etat() != Corps.RAMASSE && v.etat() != Corps.FIN) return;
        Geste g = GESTES.get(v.joueur());
        // Le serveur ne nous parle de nous que pour les os.
        if (v.joueur() == mc.player.getId() && v.etat() == Corps.FIN && g != null && !g.ramasse) return;
        if (v.etat() == Corps.FIN) {
            if (g != null) g.fin = Math.min(g.fin, Util.getMillis());
            return;
        }
        if (v.etat() == Corps.RAMASSE) {
            boolean moi = v.joueur() == mc.player.getId();
            if (g == null || g.corps != v.entity() || g.fin != Long.MAX_VALUE) GESTES.put(v.joueur(), g = new Geste(mc.level, v.entity(), moi));
            g.ramasse = true;
            g.nouvelles = Util.getMillis();
            if (v.points().getFirst() > 0.5F) {
                g.prisA = Util.getMillis();
                g.pris++;
                Entity corps = mc.level.getEntity(g.corps);
                if (corps != null && g.pointe != null) for (int i = 0; i < 3; i++)
                    eclat(MORCEAU_OS, 0.5F, corps.getX() + g.pointe.x, corps.getY() + g.pointe.y, corps.getZ() + g.pointe.z, 0, 0.05, 0);
            }
            return;
        }
        List<Vector3f> points = new ArrayList<>();
        for (int i = 0; i + 2 < v.points().size(); i += 3) points.add(new Vector3f(v.points().get(i), v.points().get(i + 1), v.points().get(i + 2)));
        if (points.isEmpty()) return;
        if (g == null || g.corps != v.entity() || g.fin != Long.MAX_VALUE || v.etat() == Corps.DEBUT) {
            GESTES.put(v.joueur(), g = new Geste(mc.level, v.entity(), false));
        }
        g.nouvelles = Util.getMillis();
        if (v.etat() == Corps.COUPE) coupe(g, points);
        else g.but = points.getFirst();
        if ((v.etat() == Corps.LEVE || v.etat() == Corps.FRAPPE) && points.size() > 1) {
            Vector3f d = points.get(1);
            g.dir = new Vector3f(d.x, 0, d.z);
            g.leveBut = Mth.clamp(d.y, 0, 1);
            if (v.etat() == Corps.FRAPPE) {
                g.frappe();
                g.coup = points.size() > 2 ? points.get(2) : null;
            }
        }
        g.scie = null;
        if (v.etat() == Corps.SCIE_VA && points.size() > 2) {
            Vector3f d = points.get(1), fait = points.get(2);
            g.dir = new Vector3f(d.x, 0, d.z);
            g.vaBut = Mth.clamp(d.y, -1, 1);
            g.leveBut = 0;
            if (Math.round(fait.z) == Corps.A_COTE) glisse(g, fait.x);
            else {
                g.scie = fait;
                PeauClient.entaille(g.corps, fait.y);
                if (mc.level.random.nextInt(3) == 0) sciure(g, Math.round(fait.z) == Corps.OS);
            }
        }
        if (v.etat() == Corps.DERAPE) g.derapeA = Util.getMillis();
    }

    private static void coupe(Geste g, List<Vector3f> points) {
        g.coupeA = Util.getMillis();
        g.trace = points;
        g.coupes++;
        if (points.size() < 2) return;
        Entity corps = g.level.getEntity(g.corps);
        if (corps == null) return;
        Vector3f milieu = points.get(points.size() / 2);
        Vec3 lieu = corps.position().add(milieu.x, milieu.y, milieu.z);
        Vec3 oeil = lieu;
        for (var e : GESTES.entrySet()) if (e.getValue() == g && g.level.getEntity(e.getKey()) instanceof Player p) oeil = p.position().add(0, OEIL, 0);
        Vector3f vers = oeil.subtract(lieu).toVector3f();
        if (vers.lengthSquared() < 1.0E-4F) vers.set(0, 0, 1);
        vers.normalize();
        Vector3f large = new Vector3f(0, 1, 0).cross(vers);
        if (large.lengthSquared() < 1.0E-4F) large.set(1, 0, 0);
        // Juste au-dessus de la peau, pour qu'on la voie.
        List<Vector3f> t = new ArrayList<>();
        for (Vector3f p : points) t.add(new Vector3f(vers).mul(0.012F).add(p));
        ENTAILLES.computeIfAbsent(g.corps, c -> new ArrayList<>()).add(new Entaille(t, large.normalize(), false));
        for (int i = 0; i < 7; i++) {
            Vector3f p = t.get(g.level.random.nextInt(t.size()));
            g.level.addParticle(SANG, corps.getX() + p.x + vers.x * 0.04, corps.getY() + p.y, corps.getZ() + p.z + vers.z * 0.04, 0, 0, 0);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        GESTES.clear();
        ENTAILLES.clear();
        PeauClient.clear();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (!ENTAILLES.isEmpty() && mc.level.getGameTime() % 20 == 0) ENTAILLES.keySet().removeIf(id -> mc.level.getEntity(id) == null);
        if (mc.level.getGameTime() % 20 == 0) PeauClient.menage(mc.level);
        if (GESTES.isEmpty()) return;
        long now = Util.getMillis();
        GESTES.entrySet().removeIf(e -> {
            Geste g = e.getValue();
            if (!g.moi && g.fin == Long.MAX_VALUE && now - g.nouvelles > SILENCE_MS) g.fin = now;
            return g.level != mc.level || g.fin != Long.MAX_VALUE && now - g.fin > GENOUX_MS || !(mc.level.getEntity(e.getKey()) instanceof Player);
        });
        for (var e : GESTES.entrySet()) {
            Geste g = e.getValue();
            if (g.fin != Long.MAX_VALUE || !(mc.level.getEntity(e.getKey()) instanceof Player p) || !(mc.level.getEntity(g.corps) instanceof LivingEntity c)) continue;
            if (g.ramasse) {
                vaOs(g, p, c);
                if (g.moi) DepecageClient.approche(mc.player, null, c.position().add(new Vec3(PeauClient.prochainOs(g.corps, true).add(PeauClient.prochainOs(g.corps, false)).mul(0.5F))), 0.2F);
                double ox = c.getX() - p.getX(), oz = c.getZ() - p.getZ();
                if (ox * ox + oz * oz > 0.01) p.yBodyRot = Mth.approachDegrees(p.yBodyRot, (float) (Mth.atan2(oz, ox) * Mth.RAD_TO_DEG) - 90F, 12F);
                continue;
            }
            // Le corps du joueur reste tourné vers ce qu'il coupe.
            double dx = c.getX() + (g.but == null ? 0 : g.but.x) - p.getX(), dz = c.getZ() + (g.but == null ? 0 : g.but.z) - p.getZ();
            if (dx * dx + dz * dz > 0.01) p.yBodyRot = Mth.approachDegrees(p.yBodyRot, (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90F, 12F);
            if (g.moi && g.but != null && mc.level.getGameTime() % 2 == 0) {
                if (g.dir == null) envoie(g.corps, Corps.BOUGE, List.of(g.but));
                else if (g.scie != null) scie(g);
                else envoie(g.corps, Corps.LEVE, List.of(g.but, new Vector3f(g.dir.x, g.leveBut, g.dir.z)));
            }
        }
    }

    private static void outil(Geste g, Player p, @Nullable Entity corps) {
        g.outil = Corps.boucherie(p);
        g.chemin = g.outil == Corps.AU_COUTEAU && corps != null ? PeauClient.passe(g.corps, p.position().subtract(corps.position()).toVector3f(), 0, 0) : List.of();
    }

    // ---- vu de l'extérieur ----

    public static boolean active(LivingEntity entity) {
        return !GESTES.isEmpty() && entity instanceof Player && GESTES.containsKey(entity.getId());
    }

    /** Un point du corps, dans le modèle du joueur, en pixels. */
    private static Vector3f modele(Player p, Entity corps, Vector3f point, float partiel) {
        Vec3 d = corps.getPosition(partiel).subtract(p.getPosition(partiel));
        return repere(p, partiel).invert().transformPosition(new Vector3f(point).add(d.toVector3f()));
    }

    public static Matrix4f repere(Player p, float partiel) {
        return new Matrix4f().rotateY((180 - Mth.rotLerp(partiel, p.yBodyRotO, p.yBodyRot)) * Mth.DEG_TO_RAD).mul(MODELE);
    }

    /** La main qui tient le couteau : au bout du bras et au bout de la lame à la fois, plutôt haute et du côté de l'épaule. */
    private static Vector3f prise(Vector3f epaule, Vector3f pointe, float cote) {
        Vector3f u = new Vector3f(pointe).sub(epaule);
        float d = Mth.clamp(u.length(), 1.5F, BRAS + LAME - 0.1F);
        u.normalize();
        float a = (BRAS * BRAS - LAME * LAME + d * d) / (2 * d), h = Mth.sqrt(Math.max(0, BRAS * BRAS - a * a));
        Vector3f haut = new Vector3f(0.55F * cote, -1, 0.25F);
        haut.sub(new Vector3f(u).mul(haut.dot(u)));
        return new Vector3f(epaule).add(u.mul(a)).add(haut.normalize().mul(h));
    }

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (GESTES.isEmpty() || !(entity instanceof Player player)) return;
        Geste g = GESTES.get(player.getId());
        if (g == null || player.isPassenger()) return;
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player && mc.options.getCameraType().isFirstPerson() && mc.screen == null) return;
        Entity corps = g.level.getEntity(g.corps);
        float partiel = mc.getTimer().getGameTimeDeltaPartialTick(true), k = g.force();
        boolean droitier = droitier(player);
        if (g.dir != null && !g.moi && corps != null) {
            // L'autre main tient la viande, puis ramasse la tranche.
            Vector3f prise = PeauClient.aRamasser(g.corps);
            PeauClient.Trait t = prise != null ? null : PeauClient.trait(g.corps, player.position().subtract(corps.position()).toVector3f(), droitier ? 1 : -1, 0);
            if (prise != null) g.appui = prise;
            else if (t != null) g.appui = t.appui();
        }
        if (g.dir != null) outil(g, player, corps);
        g.avance();
        int tient = droitier ? 0 : 1;
        float cote = droitier ? -1 : 1;
        Vector3f pointe = g.pointe != null && corps != null ? modele(player, corps, g.pointe, partiel) : new Vector3f(2 * cote, 19, -12);
        pointe.x += g.secousse() * 1.6F;
        // À la hache, c'est le manche qu'il va chercher ; à main nue, sa main va droit à l'os.
        Vector3f manche = null, posee = null;
        float penche = REPOS;
        if (g.ramasse && corps != null) {
            manche = new Vector3f(pointe);
            posee = modele(player, corps, PeauClient.prochainOs(g.corps, true).add(PeauClient.prochainOs(g.corps, false)).mul(0.5F), partiel);
            while (penche < 1.15F && DefibrillateurClient.epaule(tient, penche, 0).distance(posee) > BRAS + 0.5F) penche += 0.03F;
        }
        if (g.dir != null && g.but != null && corps != null) {
            manche = modele(player, corps, g.hache(g.leve, 0)[0], partiel);
            manche.x += g.secousse() * 1.2F;
            posee = modele(player, corps, g.hache(0, 0)[0], partiel);
            while (penche < 1.15F && DefibrillateurClient.epaule(tient, penche, 0).distance(posee) > BRAS - POING + 1) penche += 0.03F;
        }
        // Il se penche juste assez pour que la lame touche la peau.
        while (manche == null && penche < 1.15F && DefibrillateurClient.epaule(tient, penche, 0).distance(pointe) > BRAS + LAME - 2.5F) penche += 0.03F;
        // Et assez pour attraper la peau qu'il décolle.
        Vector3f peau = corps == null ? null : PeauClient.main(g.corps, player.position().subtract(corps.position()).toVector3f());
        float tire = Math.min(1, PeauClient.tension(g.corps) * 1.3F), avance = 0;
        if (peau != null) {
            peau = modele(player, corps, peau, partiel);
            float bas = penche;
            while (bas < 1.15F && DefibrillateurClient.epaule(1 - tient, bas, 0).distance(peau) > BRAS + 1.5F) bas += 0.03F;
            penche = Mth.lerp(tire, penche, bas);
            // Encore trop loin, à cause des pattes : il s'avance sur les genoux.
            avance = tire * Mth.clamp(DefibrillateurClient.epaule(1 - tient, bas, 0).distance(peau) - BRAS - 1.5F, 0, 7);
            peau.z += avance;
            pointe.z += avance;
        }
        // Il se penche et se redresse sans à-coups.
        g.penche = penche = g.penche < 0 ? penche : Mth.lerp(1 - (float) Math.exp(-g.dt / 110), g.penche, penche);
        if (posee != null) {
            // Trop loin de la viande : il s'avance sur les genoux, et la hache tombe bien sur le trait.
            float reste = Mth.clamp(DefibrillateurClient.epaule(tient, penche, 0).distance(posee) - BRAS + POING, 0, g.ramasse || g.outil == Corps.AU_COUTEAU ? 13 : 9);
            g.avance = avance = Mth.lerp(1 - (float) Math.exp(-g.dt / 110), g.avance, reste);
            manche.z += avance;
            pointe.z += avance;
        }
        float cuisse = -DefibrillateurClient.cuisse(penche), dos = DefibrillateurClient.DOS;
        Vector3f bassin = DefibrillateurClient.bassin(penche);
        float haut = bassin.y - dos * Mth.cos(penche), avant = bassin.z - dos * Mth.sin(penche);
        model.body.setRotation(Mth.lerp(k, model.body.xRot, penche), model.body.yRot * (1 - k), 0);
        model.body.y = Mth.lerp(k, model.body.y, haut);
        model.body.z = Mth.lerp(k, model.body.z, avant);
        model.head.y = Mth.lerp(k, model.head.y, haut);
        model.head.z = Mth.lerp(k, model.head.z, avant);
        // Il regarde sa lame.
        float baisse = (float) Mth.atan2(pointe.y - haut + 4, Math.max(2, avant - pointe.z)), tourne = (float) Mth.atan2(-pointe.x, Math.max(4, avant - pointe.z));
        model.head.setRotation(Mth.lerp(k, model.head.xRot, Mth.clamp(baisse, 0, 1.1F)), Mth.lerp(k, model.head.yRot, Mth.clamp(tourne, -0.7F, 0.7F)), 0);
        Vector3f appui = new Vector3f(pointe).add(-6.5F * cote, -0.5F, 0.5F);
        if (manche != null && g.main != null) appui = modele(player, corps, g.main, partiel).add(0, 0, avance);
        // Il tient la peau qu'il décolle.
        if (peau != null) appui.lerp(peau, tire);
        for (int i = 0; i < 2; i++) {
            ModelPart jambe = i == 0 ? model.rightLeg : model.leftLeg, bras = i == 0 ? model.rightArm : model.leftArm;
            jambe.y = Mth.lerp(k, jambe.y, bassin.y);
            jambe.z = Mth.lerp(k, jambe.z, bassin.z);
            jambe.setRotation(Mth.lerp(k, jambe.xRot, cuisse), Mth.lerp(k, jambe.yRot, i == 0 ? 0.12F : -0.12F), Mth.lerp(k, jambe.zRot, i == 0 ? 0.04F : -0.04F));
            Genou.plier(jambe, k * (Mth.HALF_PI - cuisse));
            Vector3f epaule = DefibrillateurClient.epaule(i, penche, 0);
            if (i != tient && peau != null) {
                // Il tend le bras jusqu'à la peau, et la peau va jusqu'à sa main.
                Vector3f vers = new Vector3f(appui).sub(epaule);
                float loin = vers.length();
                vers.normalize();
                epaule.add(new Vector3f(vers).mul(Mth.clamp(loin - BRAS, 0, 2.5F)));
                PeauClient.tenue(g.corps, repere(player, partiel).transformPosition(new Vector3f(vers).mul(BRAS - 0.5F).add(epaule).sub(0, 0, avance)).add(player.getPosition(partiel).subtract(corps.getPosition(partiel)).toVector3f()));
            }
            float[] a = DefibrillateurClient.angles((i == tient ? manche != null ? new Vector3f(manche) : prise(epaule, pointe, cote) : new Vector3f(appui)).sub(epaule).normalize());
            bras.x = Mth.lerp(k, bras.x, epaule.x);
            bras.y = Mth.lerp(k, bras.y, epaule.y);
            bras.z = Mth.lerp(k, bras.z, epaule.z);
            bras.setRotation(Mth.lerp(k, bras.xRot, a[0]), bras.yRot * (1 - k), Mth.lerp(k, bras.zRot, a[1]));
        }
        for (ModelPart m : List.of(model.body, model.head, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg)) m.z -= avance * k;
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            pm.jacket.copyFrom(model.body);
            pm.rightPants.copyFrom(model.rightLeg);
            pm.leftPants.copyFrom(model.leftLeg);
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
        }
    }

    /** Vrai si le couteau est dans sa main droite. */
    static boolean droitier(Player p) {
        if (couteau(p).isEmpty()) return p.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT;
        return outil(p.getMainHandItem()) == (p.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT);
    }

    private static boolean outil(ItemStack s) {
        return Corps.isKnife(s) || Corps.boucherie(s) >= 0;
    }

    private static ItemStack couteau(Player p) {
        return outil(p.getMainHandItem()) ? p.getMainHandItem() : outil(p.getOffhandItem()) ? p.getOffhandItem() : ItemStack.EMPTY;
    }

    /** Le couteau, de la main à la pointe ; {@code taille} : ce que vaut un bloc du modèle de l'objet. */
    private static void couteau(PoseStack ps, MultiBufferSource buffers, int lum, Player p, Vector3f prise, Vector3f pointe, Vector3f fil, float taille, float sang) {
        ItemStack stack = couteau(p);
        if (stack.isEmpty()) return;
        Vector3f y = new Vector3f(pointe).sub(prise).normalize();
        // Le tranchant (vers -z dans le modèle) du côté où la lame avance.
        Vector3f z = new Vector3f(fil).negate();
        z.sub(new Vector3f(y).mul(z.dot(y)));
        if (z.lengthSquared() < 1.0E-4F) z.set(y.z, y.x, y.y).sub(new Vector3f(y).mul(z.dot(y)));
        z.normalize();
        Vector3f x = new Vector3f(y).cross(z);
        ps.pushPose();
        ps.mulPose(new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, prise.x, prise.y, prise.z, 1)
                .scale(taille).translate(0, (8 - (Corps.boucherie(stack) >= 0 ? MANCHE : PRISE)) / 16, 0.5F / 16));
        Minecraft.getInstance().getItemRenderer().renderStatic(p, stack, ItemDisplayContext.NONE, false, ps, buffers, p.level(), lum, OverlayTexture.NO_OVERLAY, 0);
        if (sang > 0.02F) {
            // Du sang des deux côtés de la lame, de plus en plus haut.
            VertexConsumer vc = buffers.getBuffer(TACHES);
            float bas = 13.5F - 11 * sang;
            if (Corps.isCleaver(stack)) for (int i = -1; i <= 1; i += 2)
                face(ps, vc, 0.3F * i, 2.5F, -6.2F + 5.5F * sang, 0.3F * i, 16, -6.2F + 5.5F * sang, 0.3F * i, 16, -6, 0.3F * i, 2.5F, -6, 0.4F + 0.2F * i, lum);
            else if (Corps.boucherie(stack) == Corps.A_LA_SCIE) for (int i = -1; i <= 1; i += 2)
                face(ps, vc, 0.15F * i, 1, -5.1F + 1.2F * sang, 0.15F * i, 16, -5.1F + 1.2F * sang, 0.15F * i, 16, -5.1F, 0.15F * i, 1, -5.1F, 0.4F + 0.2F * i, lum);
            else if (Corps.boucherie(stack) == Corps.AU_COUTEAU) for (int i = -1; i <= 1; i += 2)
                face(ps, vc, 0.3F * i, bas, -1.1F, 0.3F * i, bas, 0.2F, 0.3F * i, 14, -0.3F, 0.3F * i, 14, -1.2F, 0.4F + 0.2F * i, lum);
            else for (int i = -1; i <= 1; i += 2) face(ps, vc, 0.3F * i, bas, -1.9F, 0.3F * i, bas, 0.7F, 0.3F * i, 14.3F, 0.4F, 0.3F * i, 14.3F, -1.3F, 0.4F + 0.2F * i, lum);
        }
        ps.popPose();
    }

    /** Le couteau dans la main de celui qui dépèce (à la place de l'objet tenu). */
    public static final class CouteauLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public CouteauLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Geste g = GESTES.get(player.getId());
            if (g == null || player.isInvisible()) return;
            Entity corps = g.level.getEntity(g.corps);
            boolean droitier = droitier(player);
            ModelPart bras = droitier ? getParentModel().rightArm : getParentModel().leftArm;
            Matrix4f m = new Matrix4f().translate(bras.x, bras.y, bras.z).rotateZYX(bras.zRot, bras.yRot, bras.xRot);
            Vector3f prise = m.transformPosition(new Vector3f(droitier ? -1 : 1, BRAS - POING, 0));
            // Debout, la lame prolonge la main vers l'avant ; à genoux, elle va à la peau.
            Vector3f pointe = m.transformPosition(new Vector3f(droitier ? -1 : 1, BRAS - POING, -LAME));
            if (g.pointe != null && corps != null) pointe.lerp(modele(player, corps, g.pointe, partialTick), g.force());
            Vector3f fil = new Vector3f(0, 1, -0.2F);
            if (g.dir != null && g.but != null && corps != null) {
                Vector3f[] h = g.hache(g.leve, 0);
                Vector3f a = modele(player, corps, h[0], partialTick);
                fil = modele(player, corps, h[2].add(h[0]), partialTick).sub(a);
                pointe = modele(player, corps, h[1], partialTick).sub(a).add(prise);
            }
            pose.pushPose();
            pose.scale(1 / 16F, 1 / 16F, 1 / 16F);
            couteau(pose, buffers, light, player, prise, pointe, fil, (g.dir == null ? LAME : g.taille() / PIXEL) * 16 / (POINTE - PRISE), sang(g));
            pose.popPose();
        }
    }

    // ---- 1re personne ----

    /** À genoux, les yeux descendent vers le corps. */
    @Nullable
    public static Vec3 oeil(Entity entity, boolean dehors, Vec3 position, float partiel) {
        Geste g = dehors || GESTES.isEmpty() ? null : GESTES.get(entity.getId());
        if (g == null || entity != Minecraft.getInstance().player || entity.isPassenger()) return null;
        // Il se penche sur le corps, et part un peu en arrière quand il tire la peau.
        Vec3 devant = Vec3.directionFromRotation(0, entity.getViewYRot(partiel)).scale(0.2 - 0.1 * g.effort);
        // Au couteau à désosser et à la scie, il penche la tête de côté pour voir sa lame derrière sa main.
        g.cote += ((g.outil > Corps.A_LA_HACHE ? COTE : 0) - g.cote) * (1 - (float) Math.exp(-g.dt / 200));
        if (g.cote > 0.001F) devant = devant.add(Vec3.directionFromRotation(0, entity.getViewYRot(partiel) + (droitier((Player) entity) ? -90 : 90)).scale(g.cote));
        return position.lerp(entity.getPosition(partiel).add(devant).add(0, OEIL + 0.45F * g.cote - g.choc(), 0), g.force());
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && active(p)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        // La viande s'ouvre à l'image même où la hache des autres la touche.
        for (Geste g : GESTES.values()) if (!g.moi && g.coup != null && g.level == mc.level && Util.getMillis() - g.frappeA >= TOMBE_MS) touche(g);
        PeauClient.dessine(event.getPoseStack(), mc.renderBuffers().bufferSource(), event.getCamera().getPosition(), event.getPartialTick().getGameTimeDeltaPartialTick(true));
        mc.renderBuffers().bufferSource().endBatch();
        for (Geste g : GESTES.values()) if (g.ramasse && ramene(g) && g.pointe != null && g.level == mc.level && mc.level.getEntity(g.corps) instanceof LivingEntity c) {
            Vector3f la = c.getPosition(event.getPartialTick().getGameTimeDeltaPartialTick(true)).subtract(event.getCamera().getPosition()).toVector3f().add(g.pointe);
            CarcasseClient.baton(event.getPoseStack(), mc.renderBuffers().bufferSource(), la, new Vector3f(g.pris % 2 == 0 ? 0.6F : -0.5F, 0.35F, 0.6F).normalize(), Mth.clamp(c.getBbWidth() * 0.4F, 0.14F, 0.42F),
                    LevelRenderer.getLightColor(mc.level, BlockPos.containing(c.getX(), c.getY() + 0.5, c.getZ())));
        }
        if (GESTES.isEmpty() && ENTAILLES.isEmpty()) return;
        float partiel = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = event.getPoseStack();
        TextureAtlasSprite s = mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(BLANC);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        for (var e : ENTAILLES.entrySet()) {
            Entity corps = mc.level.getEntity(e.getKey());
            if (corps == null) continue;
            Vector3f o = corps.getPosition(partiel).subtract(camera).toVector3f();
            int lum = LevelRenderer.getLightColor(mc.level, BlockPos.containing(corps.getX(), corps.getY() + 0.5, corps.getZ()));
            Geste fait = null;
            for (Geste g : GESTES.values()) if (g.corps == e.getKey()) fait = g;
            List<Entaille> liste = e.getValue();
            for (int i = 0; i < liste.size(); i++) {
                Entaille t = liste.get(i);
                if (t.hache()) {
                    // Elle bouge avec la tranche, et part avec elle.
                    List<Vector3f> points = new ArrayList<>();
                    for (Vector3f p : t.points()) if ((p = PeauClient.suit(e.getKey(), p)) != null) points.add(p);
                    if (points.size() < 2) continue;
                    t = new Entaille(points, t.large(), true);
                } else if (PeauClient.partie(e.getKey(), t.points().get(t.points().size() / 2))) continue;
                // La dernière s'ouvre derrière la lame.
                float ouvert = fait != null && !t.hache() && i == liste.size() - 1 ? Mth.clamp((Util.getMillis() - fait.coupeA) / COUPE_MS, 0, 1) : 1;
                ruban(ps, vc, s, o, t, 0.03F, 0, 0xFF4A0A0C, lum, ouvert);
                ruban(ps, vc, s, o, t, 0.014F, 0.004F, 0xFFA3201F, lum, ouvert);
            }
        }
        buffers.endBatch(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        Geste g = GESTES.get(mc.player.getId());
        if (g != null && !event.getCamera().isDetached() && mc.getCameraEntity() == mc.player) mesBras(ps, buffers, mc.player, g, camera, partiel);
        buffers.endBatch();
    }

    /** Une bande qui suit la peau, pointue aux deux bouts. */
    private static void ruban(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vector3f o, Entaille e, float demi, float devant, int couleur, int lum, float ouvert) {
        int n = e.points().size();
        Vector3f dehors = new Vector3f(e.large()).cross(0, 1, 0);
        for (int i = 0; i + 1 < n; i++) {
            float a = i / (float) (n - 1), b = Math.min((i + 1) / (float) (n - 1), ouvert);
            if (b <= a) return;
            Vector3f p = e.points().get(i), q = new Vector3f(p).lerp(e.points().get(i + 1), (b - a) * (n - 1));
            float la = demi * Mth.sqrt(Math.max(0.02F, Mth.sin(a * Mth.PI))), lb = demi * Mth.sqrt(Math.max(0.02F, Mth.sin(b * Mth.PI)));
            coin(ps, vc, s, o, p, e.large(), -la, dehors, devant, couleur, lum);
            coin(ps, vc, s, o, p, e.large(), la, dehors, devant, couleur, lum);
            coin(ps, vc, s, o, q, e.large(), lb, dehors, devant, couleur, lum);
            coin(ps, vc, s, o, q, e.large(), -lb, dehors, devant, couleur, lum);
        }
    }

    private static void coin(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vector3f o, Vector3f p, Vector3f large, float l, Vector3f dehors, float d, int couleur, int lum) {
        vc.addVertex(ps.last(), o.x + p.x + large.x * l - dehors.x * d, o.y + p.y + large.y * l - dehors.y * d, o.z + p.z + large.z * l - dehors.z * d)
                .setColor(couleur).setUv(s.getU(0.5F), s.getV(0.5F)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(lum).setNormal(ps.last(), 0, 1, 0);
    }

    /** Nos deux bras montent du bas de l'écran, coudes pliés : l'un tient le couteau, l'autre tend la peau. */
    private static void mesBras(PoseStack ps, MultiBufferSource buffers, LocalPlayer p, Geste g, Vec3 camera, float partiel) {
        Entity corps = g.level.getEntity(g.corps);
        if (g.dir != null) outil(g, p, corps);
        g.avance();
        float k = g.force(), bas = 0.6F * (1 - k);
        int lum = LevelRenderer.getLightColor(p.level(), BlockPos.containing(p.getX(), p.getY() + 0.8, p.getZ()));
        Matrix4f vue = new Matrix4f().rotation(Minecraft.getInstance().gameRenderer.getMainCamera().rotation()), retour = new Matrix4f(vue).invert();
        float cote = droitier(p) ? 1 : -1, sang = sang(g);
        // Tout est posé dans le repère de la vue : x à droite, y en haut, z vers nous.
        Vector3f o = corps == null ? null : corps.getPosition(partiel).subtract(camera).toVector3f();
        Vector3f pointe = new Vector3f(0.1F * cote, -0.25F, -0.8F);
        if (g.pointe != null && o != null) pointe.lerp(retour.transformPosition(new Vector3f(g.pointe).add(o)), k);
        pointe.x += g.secousse() * 0.05F;
        // Le manche part de côté et vers nous : la main reste à droite de la ligne de coupe, sous le regard.
        Vector3f manche = new Vector3f(0.82F * cote, -0.12F - 0.35F * pointe.y, 0.5F).normalize();
        Vector3f prise = new Vector3f(manche).mul(LAME_VUE).add(pointe);
        Vector3f fil = vue.transformDirection(new Vector3f(0, -1, 0));
        if (g.dir != null && g.but != null && o != null) {
            // De biais, pour voir la lame derrière la main.
            Vector3f[] h = g.hache(g.leve * 0.8F, 0.75F * cote);
            fil = h[2];
            prise = retour.transformPosition(h[0].add(o));
            prise.x += g.secousse() * 0.03F;
            prise.y -= bas;
            pointe = retour.transformPosition(h[1].add(o));
            pointe.y -= bas;
        }
        if (g.ramasse) {
            prise = new Vector3f(pointe);
            prise.y -= bas;
        }
        PlayerRenderer rendu = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p);
        // Le poing se referme autour du manche : le bras va un peu plus loin que lui.
        Vector3f poing = new Vector3f(prise), epaule = new Vector3f(0.46F * cote, -0.75F - bas, 0.08F);
        for (int i = 0; i < 3; i++) poing = new Vector3f(poing).sub(coude(poing, epaule, cote)).normalize().mul(POING * PIXEL * FIN).add(prise);
        bras(ps, buffers, p, rendu, vue, poing, cote, bas, lum);
        couteau(ps, buffers, lum, p, vue.transformPosition(new Vector3f(prise)), vue.transformPosition(new Vector3f(pointe)), fil, (g.dir == null ? LAME_VUE : g.taille()) * 16 / (POINTE - PRISE), sang);
        Vector3f main = new Vector3f(-0.3F * cote, -0.35F - bas, -0.7F);
        if (g.main != null && o != null) main.lerp(retour.transformPosition(new Vector3f(g.main).add(o)), k);
        // Quand la peau résiste, le bras tremble un peu.
        main.y += g.effort * 0.006F * Mth.sin(Util.getMillis() / 23F);
        bras(ps, buffers, p, rendu, vue, main, -cote, bas, lum);
    }

    /** Les deux mains qui tiennent ce qu'il porte ; {@code main} : la droite, {@code seule} si l'autre est libre. */
    static void brasLeves(PoseStack ps, MultiBufferSource buffers, LocalPlayer p, Matrix4f vue, Vector3f droite, @Nullable Vector3f gauche, int lum) {
        PlayerRenderer rendu = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p);
        // Seul, le bras vient du côté : ce qui pend de sa main ne le touche pas.
        bras(ps, buffers, p, rendu, vue, droite, gauche == null ? new Vector3f(1.2F, -0.5F, -0.45F) : new Vector3f(0.5F, -0.8F, 0), 1, lum);
        if (gauche != null) bras(ps, buffers, p, rendu, vue, gauche, new Vector3f(-0.5F, -0.8F, 0), -1, lum);
    }

    /** Un bras qui va de {@code epaule} jusqu'à {@code main} (dans le repère de la vue) ; {@code cote} : 1 à droite, -1 à gauche. */
    public static void bras(PoseStack ps, MultiBufferSource buffers, LocalPlayer p, Matrix4f vue, Vector3f main, Vector3f epaule, float cote, int lum) {
        bras(ps, buffers, p, (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p), vue, main, epaule, cote, lum);
    }

    /** Un bras, de l'épaule sous l'écran au coude, puis à la main. */
    private static void bras(PoseStack ps, MultiBufferSource buffers, LocalPlayer p, PlayerRenderer rendu, Matrix4f vue, Vector3f main, float cote, float bas, int lum) {
        bras(ps, buffers, p, rendu, vue, main, new Vector3f(0.46F * cote, -0.75F - bas, 0.08F), cote, lum);
    }

    private static void bras(PoseStack ps, MultiBufferSource buffers, LocalPlayer p, PlayerRenderer rendu, Matrix4f vue, Vector3f main, Vector3f epaule, float cote, int lum) {
        Vector3f coude = coude(main, epaule, cote);
        vue.transformPosition(coude);
        vue.transformPosition(epaule);
        Vector3f bout = vue.transformPosition(new Vector3f(main));
        // Le haut du bras est retourné : au coude, c'est la manche qu'on voit.
        os(ps, buffers, p, rendu, vue, coude, epaule, cote, lum);
        os(ps, buffers, p, rendu, vue, coude, bout, cote, lum);
    }

    private static Vector3f coude(Vector3f main, Vector3f epaule, float cote) {
        Vector3f u = new Vector3f(main).sub(epaule);
        float d = u.length(), l = Math.max(12 * PIXEL * FIN, d * 0.54F);
        u.normalize();
        // Le coude sort vers le bas et le dehors.
        Vector3f coude = new Vector3f(0.55F * cote, -1, 0);
        coude.sub(new Vector3f(u).mul(coude.dot(u))).normalize().mul(Mth.sqrt(Math.max(0, l * l - d * d / 4)));
        coude.add(new Vector3f(u).mul(d / 2)).add(epaule);
        return coude;
    }

    /** Un bras de Minecraft posé d'un point à un autre, la main au bout. */
    private static void os(PoseStack ps, MultiBufferSource buffers, LocalPlayer p, PlayerRenderer rendu, Matrix4f vue, Vector3f de, Vector3f vers, float cote, int lum) {
        Vector3f y = new Vector3f(vers).sub(de);
        float taille = PIXEL * FIN, longueur = Math.max(1, y.length() / (11 * taille));
        y.normalize();
        Vector3f z = vue.transformDirection(new Vector3f(0, -1, -1));
        z.sub(new Vector3f(y).mul(z.dot(y))).normalize();
        Vector3f x = new Vector3f(y).cross(z), o = new Vector3f(vers).sub(new Vector3f(y).mul(BRAS * taille * longueur));
        ps.pushPose();
        // Le jeu dessine le bras autour de sa propre épaule.
        ps.mulPose(new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, o.x, o.y, o.z, 1)
                .scale(16 * taille, 16 * taille * longueur, 16 * taille));
        ps.pushPose();
        // Bien centré : le bras du modèle est décalé d'un pixel par rapport à son épaule.
        ps.translate(0.375F * cote, -0.125F, 0);
        if (cote > 0) rendu.renderRightHand(ps, buffers, lum, p);
        else rendu.renderLeftHand(ps, buffers, lum, p);
        ps.popPose();
        ps.popPose();
    }

    /** Une face tachée de sang, en pixels de modèle ; les deux derniers points sont du côté le plus taché. */
    private static void face(PoseStack ps, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3, float u, int lum) {
        Vector3f n = new Vector3f(x1 - x0, y1 - y0, z1 - z0).cross(x3 - x0, y3 - y0, z3 - z0).normalize();
        float[][] p = {{x0, y0, z0, 0, 0}, {x1, y1, z1, 0.25F, 0}, {x2, y2, z2, 0.25F, 1}, {x3, y3, z3, 0, 1}};
        for (float[] q : p) vc.addVertex(ps.last(), q[0] / 16, q[1] / 16, q[2] / 16).setColor(0xFFFFFFFF).setUv(u + q[3], q[4]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(lum).setNormal(ps.last(), n.x, n.y, n.z);
    }

    /** Combien de sang il a sur la lame, de 0 à 1. */
    private static float sang(Geste g) {
        if (g.dir != null) return Math.min(1, 0.3F * g.coupes);
        return Math.max(PeauClient.part(g.corps), Math.min(1, 0.25F * g.coupes));
    }
}

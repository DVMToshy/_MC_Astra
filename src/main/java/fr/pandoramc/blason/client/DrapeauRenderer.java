package fr.pandoramc.blason.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blason.DrapeauBlock;
import fr.pandoramc.blason.DrapeauBlockEntity;
import fr.pandoramc.blason.client.BlasonImages.Forme;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Vector3f;

/** Le mât ou la barre, et la toile qui bouge au vent. */
public class DrapeauRenderer implements BlockEntityRenderer<DrapeauBlockEntity> {
    private static final ModelResourceLocation PIED = modele("drapeau_faction"), MILIEU = modele("drapeau_faction_milieu"),
            HAUT = modele("drapeau_faction_haut"), ANNEAU = modele("drapeau_faction_anneau"), BARRE = modele("drapeau_faction_mur");
    /** Toile sur le mât en taille moyenne, en pixels : longueur, hauteur, du haut du mât au haut de la toile, départ à côté du mât. */
    private static final float L = 30, H = 20, BORD = 3.5F, DEPART = 0.9F;
    /** Bas des attaches, depuis le haut de la toile. */
    private static final float[] ANNEAUX = {1.1F, 10.3F, 19.7F};
    /** Toile au mur : largeur, hauteur, et distance du haut du bloc et du mur. */
    private static final float ML = 20, MH = 32.5F, MY = 1.6F, MZ = 2.6F;

    /** Rafales : force, vitesse (rad/s) et décalage de chaque onde. Les vitesses n'ont pas de multiple commun : ça ne se répète pas. */
    private static final double[][] RAFALES = {{0.2, 0.23, 0}, {0.15, 0.41, 1.3}, {0.1, 0.77, 4.1}, {0.05, 1.63, 2.2}};

    public DrapeauRenderer(BlockEntityRendererProvider.Context context) {}

    private static ModelResourceLocation modele(String nom) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/" + nom));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(PIED);
        event.register(MILIEU);
        event.register(HAUT);
        event.register(ANNEAU);
        event.register(BARRE);
    }

    private static void bois(PoseStack ps, MultiBufferSource buffers, ModelResourceLocation quoi, int light) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel m = mc.getModelManager().getModel(quoi);
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), null, m, 1, 1, 1,
                light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
    }

    /** Un modèle posé à cet endroit (en blocs) avec cette échelle. */
    private static void morceau(PoseStack ps, MultiBufferSource buffers, ModelResourceLocation quoi, float x, float y, float z, float ex, float ey, float ez, int light) {
        ps.pushPose();
        ps.translate(x, y, z);
        ps.scale(ex, ey, ez);
        bois(ps, buffers, quoi, light);
        ps.popPose();
    }

    private static int lumiere(DrapeauBlockEntity be, float y) {
        return LevelRenderer.getLightColor(be.getLevel(), be.getBlockPos().above((int) y));
    }

    @Override
    public void render(DrapeauBlockEntity be, float partial, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!(state.getBlock() instanceof DrapeauBlock) || be.getLevel() == null) return;
        BlockPos pos = be.getBlockPos();
        boolean mur = state.getValue(DrapeauBlock.MUR);
        ps.pushPose();
        ps.translate(0.5F, 0, 0.5F);
        ps.mulPose(Axis.YP.rotationDegrees(-DrapeauBlock.angle(state)));
        ps.translate(-0.5F, 0, -0.5F);
        DrapeauBlock.Taille taille = DrapeauBlock.taille(state);
        float e = taille.bois(), s = mur ? taille.tenture() : taille.toile();
        if (mur) {
            // La barre s'allonge avec la toile et reste collée au mur, en haut du bloc.
            morceau(ps, buffers, BARRE, 0.5F - s / 2, 1 - e, 1 - e, s, e, e, light);
        } else {
            morceau(ps, buffers, PIED, 0.5F - e / 2, 0, 0.5F - e / 2, e, e, e, light);
            float bas = 2 * e, haut = taille.mat() - e;
            int n = Math.round((haut - bas) / e);
            for (int i = 0; i < n; i++) {
                float h = (haut - bas) / n, y = bas + i * h;
                morceau(ps, buffers, MILIEU, 0.5F - e / 2, y, 0.5F - e / 2, e, h, e, lumiere(be, y));
            }
            light = lumiere(be, haut);
            morceau(ps, buffers, HAUT, 0.5F - e / 2, haut, 0.5F - e / 2, e, e, e, light);
            for (float a : ANNEAUX) morceau(ps, buffers, ANNEAU, 0.5F - e / 2, taille.mat() - (BORD * e + a * s) / 16, 0.5F - e / 2, e, e, e, light);
        }
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(BlasonImages.de(be.faction(), be.fiche(), mur ? Forme.MUR : Forme.DRAPEAU)));
        Vector3f[][] p = toile(be, taille, mur, partial);
        int colonnes = p.length - 1, lignes = p[0].length - 1;
        Vector3f[][] n = normales(p);
        for (int face = 0; face < 2; face++) for (int i = 0; i < colonnes; i++) for (int j = 0; j < lignes; j++) {
            boolean dos = face == 1;
            int a = dos ? i + 1 : i, b = dos ? i : i + 1;
            // Face tournée vers le nord (celui qui a posé le drapeau), puis l'envers.
            sommet(vc, ps, p, n, a, j, mur, dos, light);
            sommet(vc, ps, p, n, a, j + 1, mur, dos, light);
            sommet(vc, ps, p, n, b, j + 1, mur, dos, light);
            sommet(vc, ps, p, n, b, j, mur, dos, light);
        }
        ps.popPose();
    }

    // ---------------------------------------------------------------- vent

    /** Bruit lisse, de -1 à 1. */
    private static double bruit(double x, double y) {
        int i = Mth.floor(x), j = Mth.floor(y);
        double u = Mth.smoothstep(x - i), v = Mth.smoothstep(y - j);
        return Mth.lerp2(u, v, hasard(i, j), hasard(i + 1, j), hasard(i, j + 1), hasard(i + 1, j + 1));
    }

    private static double hasard(int i, int j) {
        int h = i * 374761393 + j * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFF) / 32767.5 - 1;
    }

    /**
     * Les points de la toile, en pixels : [colonne depuis le mât (ou la gauche), ligne depuis le haut]. On avance le long du tissu
     * en tournant peu à peu, donc il se plie sans jamais s'étirer.
     */
    private static Vector3f[][] toile(DrapeauBlockEntity be, DrapeauBlock.Taille taille, boolean mur, float partial) {
        BlockPos pos = be.getBlockPos();
        float s = mur ? taille.tenture() : taille.toile(), e = taille.bois();
        // L'horloge de l'ordinateur : celle du monde est recalée par le serveur chaque seconde, la toile sauterait.
        double t = Util.getMillis() / 1000.0;
        // Les rafales traversent le monde d'ouest en est ; « avance » est le chemin parcouru par le vent, il accélère avec elles.
        double ici = t - pos.getX() * 0.09 - pos.getZ() * 0.03, vent = 0.5, avance = 0.75 * ici;
        for (double[] o : RAFALES) {
            vent += o[0] * Math.sin(ici * o[1] + o[2]);
            avance -= 0.5 * o[0] / o[1] * Math.cos(ici * o[1] + o[2]);
        }
        // Il reste toujours un peu d'air : une toile qui retombe tout à fait se déforme.
        vent = 0.62 + 0.65 * (vent - 0.5) + 0.3 * be.getLevel().getRainLevel(partial) + 0.2 * be.getLevel().getThunderLevel(partial);
        // Chaque drapeau a ses propres plis, et une grande toile bouge plus lentement.
        double graine = (pos.getX() * 31 + pos.getY() * 17 + pos.getZ() * 57 & 1023) * 1.37;
        avance = avance / Math.pow(s, 0.35) + graine;
        return mur ? pendue(s, e, vent, avance) : auMat(taille, s, e, vent, avance);
    }

    private static Vector3f[][] auMat(DrapeauBlock.Taille taille, float s, float e, double vent, double avance) {
        int colonnes = s > 2 ? 40 : 24, lignes = 6;
        Vector3f[][] p = new Vector3f[colonnes + 1][lignes + 1];
        double pas = s * L / colonnes, mou = Math.max(0, 0.8 - vent);
        // Une grande toile fait plus de plis, pas les mêmes en plus gros.
        double plis = Math.pow(s, 0.45);
        // Toute la toile vire lentement d'un côté puis de l'autre.
        double virage = 0.35 * bruit(avance * 0.35, 7.5) / plis;
        for (int j = 0; j <= lignes; j++) {
            double v = j / (double) lignes, x = 8 - DEPART * e, y = taille.mat() * 16 - BORD * e, z = 8;
            for (int i = 0; i <= colonnes; i++) {
                double u = (i + 0.5) / colonnes, libre = Math.min(1, u * 2.2);
                // Sans vent, le bout descend un peu ; les fils verticaux penchent avec lui, sinon la toile devient un losange.
                double chute = 0.04 + mou * (0.12 + 0.55 * u) + 0.06 * u * bruit(avance * 0.9 - u, 90.5), penche = chute * 0.75 * libre;
                p[i][j] = new Vector3f((float) (x + v * H * s * Math.sin(penche)), (float) (y - v * H * s * Math.cos(penche)), (float) z);
                // Une onde qui part du mât, dont la longueur et la force changent sans arrêt ; le bas suit avec un peu de retard.
                double onde = u * 5.6 * plis - avance * 4.6 + v * 0.8 + 1.5 * bruit(u * 1.3 * plis - avance * 0.8, v * 0.7 + avance * 0.23);
                double force = (0.3 + 0.45 * vent) * (0.8 + 0.45 * bruit(u * plis - avance * 0.7, 31.5 + avance * 0.3));
                double cap = libre * (virage + force * Math.sin(onde) + u * 0.22 * bruit(u * 4 * plis - avance * 3.1, v * 1.6 + 60));
                x -= pas * Math.cos(cap) * Math.cos(chute);
                z += pas * Math.sin(cap) * Math.cos(chute);
                y -= pas * Math.sin(chute);
            }
        }
        return p;
    }

    private static Vector3f[][] pendue(float s, float e, double vent, double avance) {
        int colonnes = 8, lignes = 14;
        Vector3f[][] p = new Vector3f[colonnes + 1][lignes + 1];
        double pas = s * MH / lignes;
        for (int i = 0; i <= colonnes; i++) {
            double u = i / (double) colonnes, y = 16 - MY * e, ecart = 0;
            for (int j = 0; j <= lignes; j++) {
                double v = (j + 0.5) / lignes;
                // Le bas se décolle du mur, jamais dedans.
                p[i][j] = new Vector3f((float) (8 + s * ML * (0.5 - u)), (float) y, (float) (16 - MZ * e - 0.25 - Math.max(0, ecart)));
                double souleve = 0.03 + vent * (0.13 + 0.1 * bruit(avance * 0.6 + u * 0.5, 12.5));
                double onde = v * 4.5 - avance * 3 + 1.6 * bruit(u * 1.4 + avance * 0.3, v - avance * 0.5);
                double angle = souleve + Math.min(1, v * 2) * vent * 0.2 * Math.sin(onde);
                ecart += pas * Math.sin(angle);
                y -= pas * Math.cos(angle);
            }
        }
        return p;
    }

    private static Vector3f[][] normales(Vector3f[][] p) {
        int c = p.length - 1, l = p[0].length - 1;
        Vector3f[][] n = new Vector3f[c + 1][l + 1];
        for (int i = 0; i <= c; i++) for (int j = 0; j <= l; j++) {
            Vector3f du = new Vector3f(p[Math.min(c, i + 1)][j]).sub(p[Math.max(0, i - 1)][j]), dv = new Vector3f(p[i][Math.min(l, j + 1)]).sub(p[i][Math.max(0, j - 1)]);
            n[i][j] = dv.cross(du).normalize();
        }
        return n;
    }

    private static void sommet(VertexConsumer vc, PoseStack ps, Vector3f[][] points, Vector3f[][] normales, int i, int j, boolean mur, boolean dos, int light) {
        Vector3f p = points[i][j], n = normales[i][j];
        float u = i / (float) (points.length - 1), v = j / (float) (points[0].length - 1), sens = dos ? -1 : 1;
        float tu = mur ? u : dos ? 1 - u / 2 : u / 2;
        vc.addVertex(ps.last(), p.x / 16, p.y / 16, p.z / 16).setColor(-1).setUv(tu, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(ps.last(), n.x * sens, n.y * sens, n.z * sens);
    }

    @Override
    public AABB getRenderBoundingBox(DrapeauBlockEntity be) {
        AABB bloc = new AABB(be.getBlockPos());
        DrapeauBlock.Taille t = DrapeauBlock.taille(be.getBlockState());
        boolean mur = be.getBlockState().getValue(DrapeauBlock.MUR);
        float s = mur ? t.tenture() : t.toile();
        return mur ? bloc.inflate(0.7 * s, 0, 0.7 * s).expandTowards(0, -2.2 * s, 0)
                : bloc.inflate(2 * s, 0, 2 * s).expandTowards(0, t.mat(), 0);
    }

    @Override
    public int getViewDistance() {
        return 192;
    }
}

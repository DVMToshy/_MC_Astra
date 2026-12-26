package fr.pandoramc.blason.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blason.DrapeauBlock;
import fr.pandoramc.blason.DrapeauBlockEntity;
import fr.pandoramc.blason.client.BlasonImages.Forme;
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
    private static final int COLONNES = 20, LIGNES = 4;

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

    /** Force du vent ici : 0,3 (presque rien) à 1 (rafale), plus sous la pluie. Les rafales traversent le monde d'ouest en est. */
    private static float vent(DrapeauBlockEntity be, BlockPos pos, float partial) {
        float t = (be.getLevel().getGameTime() % 240000 + partial) / 20 - pos.getX() * 0.06F - pos.getZ() * 0.02F;
        float rafale = 0.5F + 0.28F * Mth.sin(t * 0.55F) + 0.22F * Mth.sin(t * 1.27F + 1);
        return 0.3F + 0.7F * rafale + 0.35F * be.getLevel().getRainLevel(partial) + 0.25F * be.getLevel().getThunderLevel(partial);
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
        // Chaque drapeau a son rythme.
        float t = (be.getLevel().getGameTime() % 240000 + partial) / 20 + (pos.getX() * 7 + pos.getZ() * 13 & 63) * 0.4F;
        float vent = vent(be, pos, partial);
        // Une grande toile bouge plus lentement.
        t /= Mth.sqrt(DrapeauBlock.taille(state).toile());
        ps.pushPose();
        ps.translate(0.5F, 0, 0.5F);
        ps.mulPose(Axis.YP.rotationDegrees(-DrapeauBlock.angle(state)));
        ps.translate(-0.5F, 0, -0.5F);
        DrapeauBlock.Taille taille = DrapeauBlock.taille(state);
        float e = taille.bois(), s = taille.toile();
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
        int colonnes = mur ? 4 : COLONNES, lignes = mur ? 10 : LIGNES;
        for (int face = 0; face < 2; face++) for (int i = 0; i < colonnes; i++) for (int j = 0; j < lignes; j++) {
            float a = i / (float) colonnes, b = (i + 1) / (float) colonnes, c = j / (float) lignes, d = (j + 1) / (float) lignes;
            boolean dos = face == 1;
            // Face tournée vers le nord (celui qui a posé le drapeau), puis l'envers.
            sommet(vc, ps, dos ? b : a, c, t, vent, taille, mur, dos, light);
            sommet(vc, ps, dos ? b : a, d, t, vent, taille, mur, dos, light);
            sommet(vc, ps, dos ? a : b, d, t, vent, taille, mur, dos, light);
            sommet(vc, ps, dos ? a : b, c, t, vent, taille, mur, dos, light);
        }
        ps.popPose();
    }

    /** Point de la toile, en pixels ; {@code u} va vers la droite de celui qui regarde (x négatif), {@code v} vers le bas. */
    private static Vector3f point(float u, float v, float t, float vent, DrapeauBlock.Taille taille, boolean mur) {
        float s = taille.toile(), e = taille.bois();
        if (mur) {
            // Le bas se décolle du mur, jamais dedans.
            float z = 16 - MZ * e - 0.25F - s * v * v * (0.7F + vent * (2.6F + 2.2F * Mth.sin(t * 1.9F + u * 1.5F)))
                    - s * v * vent * 0.8F * (1 + Mth.sin(u * 7 - t * 3.1F + v * 3));
            return new Vector3f(8 + s * ML * (0.5F - u), 16 - MY * e - v * MH * s, z);
        }
        // Sans vent, le bout de la toile retombe le long du mât ; dans une rafale, elle se tend et claque.
        float force = (float) Math.pow(u, 0.75) * (0.35F + 0.75F * vent), mou = Math.max(0, 1 - vent);
        float z = 8 + s * force * (3.4F * Mth.sin(u * 7.5F - t * 5.2F + v * 0.7F) + 0.9F * Mth.sin(u * 15 - t * 8.7F - v * 2));
        float y = taille.mat() * 16 - BORD * e + s * (-v * H - (2 + 13 * mou) * u * u + (0.4F + 0.9F * vent) * u * Mth.sin(t * 2.9F + u * 2));
        return new Vector3f(8 - DEPART * e - s * u * L * (0.95F - 0.22F * mou * u), y, z);
    }

    private static void sommet(VertexConsumer vc, PoseStack ps, float u, float v, float t, float vent, DrapeauBlock.Taille taille, boolean mur, boolean dos, int light) {
        Vector3f p = point(u, v, t, vent, taille, mur);
        float e = 0.02F;
        Vector3f du = point(u + e, v, t, vent, taille, mur).sub(point(Math.max(0, u - e), v, t, vent, taille, mur)), dv = point(u, v + e, t, vent, taille, mur).sub(point(u, v - e, t, vent, taille, mur));
        Vector3f n = dv.cross(du).normalize();
        if (dos) n.negate();
        float tu = mur ? u : dos ? 1 - u / 2 : u / 2;
        vc.addVertex(ps.last(), p.x / 16, p.y / 16, p.z / 16).setColor(-1).setUv(tu, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(ps.last(), n.x, n.y, n.z);
    }

    @Override
    public AABB getRenderBoundingBox(DrapeauBlockEntity be) {
        AABB bloc = new AABB(be.getBlockPos());
        DrapeauBlock.Taille t = DrapeauBlock.taille(be.getBlockState());
        float s = t.toile();
        return be.getBlockState().getValue(DrapeauBlock.MUR) ? bloc.inflate(0.7 * s, 0, 0.7 * s).expandTowards(0, -2.2 * s, 0)
                : bloc.inflate(2 * s, 0, 2 * s).expandTowards(0, t.mat(), 0);
    }

    @Override
    public int getViewDistance() {
        return 192;
    }
}

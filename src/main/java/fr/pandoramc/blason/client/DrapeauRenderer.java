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
    private static final ModelResourceLocation PIED = modele("drapeau_faction"), HAUT = modele("drapeau_faction_haut"), BARRE = modele("drapeau_faction_mur");
    /** Toile sur le mât, en pixels : longueur, hauteur, haut de la toile, départ à côté du mât. */
    private static final float L = 30, H = 20, Y = 44.5F, DEPART = 0.9F;
    /** Toile au mur : largeur, hauteur, haut de la toile, profondeur. */
    private static final float ML = 20, MH = 32.5F, MY = 14.4F, MZ = 13.4F;
    private static final int COLONNES = 20, LIGNES = 4;

    public DrapeauRenderer(BlockEntityRendererProvider.Context context) {}

    private static ModelResourceLocation modele(String nom) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/" + nom));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(PIED);
        event.register(HAUT);
        event.register(BARRE);
    }

    private static void bois(PoseStack ps, MultiBufferSource buffers, ModelResourceLocation quoi, int light) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel m = mc.getModelManager().getModel(quoi);
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), null, m, 1, 1, 1,
                light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
    }

    @Override
    public void render(DrapeauBlockEntity be, float partial, PoseStack ps, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!(state.getBlock() instanceof DrapeauBlock) || be.getLevel() == null) return;
        BlockPos pos = be.getBlockPos();
        boolean mur = state.getValue(DrapeauBlock.MUR);
        // Chaque drapeau a son rythme.
        float t = (be.getLevel().getGameTime() % 240000 + partial) / 20 + (pos.getX() * 7 + pos.getZ() * 13 & 63) * 0.4F;
        ps.pushPose();
        ps.translate(0.5F, 0, 0.5F);
        ps.mulPose(Axis.YP.rotationDegrees(-DrapeauBlock.angle(state)));
        ps.translate(-0.5F, 0, -0.5F);
        if (mur) {
            bois(ps, buffers, BARRE, light);
        } else {
            bois(ps, buffers, PIED, light);
            light = LevelRenderer.getLightColor(be.getLevel(), pos.above(2));
            ps.pushPose();
            ps.translate(0, 2, 0);
            bois(ps, buffers, HAUT, light);
            ps.popPose();
        }
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(BlasonImages.de(be.faction(), be.fiche(), mur ? Forme.MUR : Forme.DRAPEAU)));
        int colonnes = mur ? 4 : COLONNES, lignes = mur ? 10 : LIGNES;
        for (int face = 0; face < 2; face++) for (int i = 0; i < colonnes; i++) for (int j = 0; j < lignes; j++) {
            float a = i / (float) colonnes, b = (i + 1) / (float) colonnes, c = j / (float) lignes, d = (j + 1) / (float) lignes;
            boolean dos = face == 1;
            // Face tournée vers le nord (celui qui a posé le drapeau), puis l'envers.
            sommet(vc, ps, dos ? b : a, c, t, mur, dos, light);
            sommet(vc, ps, dos ? b : a, d, t, mur, dos, light);
            sommet(vc, ps, dos ? a : b, d, t, mur, dos, light);
            sommet(vc, ps, dos ? a : b, c, t, mur, dos, light);
        }
        ps.popPose();
    }

    /** Point de la toile, en pixels ; {@code u} va vers la droite de celui qui regarde (x négatif), {@code v} vers le bas. */
    private static Vector3f point(float u, float v, float t, boolean mur) {
        if (mur) {
            float z = MZ - 0.25F - v * v * (0.7F + 0.6F * Mth.sin(t * 1.3F + u * 2)) - 0.25F * v * Mth.sin(u * 9 + 1);
            return new Vector3f(8 + ML / 2 - u * ML, MY - v * MH, z);
        }
        float force = (float) Math.pow(u, 0.75);
        float z = 8 + force * (2.6F * Mth.sin(u * 7.5F - t * 4.2F + v * 0.7F) + 0.7F * Mth.sin(u * 15 - t * 7.1F - v * 2));
        float y = Y - v * H - 2.2F * u * u + 0.5F * u * Mth.sin(t * 2.3F);
        return new Vector3f(8 - DEPART - u * L * 0.95F, y, z);
    }

    private static void sommet(VertexConsumer vc, PoseStack ps, float u, float v, float t, boolean mur, boolean dos, int light) {
        Vector3f p = point(u, v, t, mur);
        float e = 0.02F;
        Vector3f du = point(u + e, v, t, mur).sub(point(Math.max(0, u - e), v, t, mur)), dv = point(u, v + e, t, mur).sub(point(u, v - e, t, mur));
        Vector3f n = dv.cross(du).normalize();
        if (dos) n.negate();
        float tu = mur ? u : dos ? 1 - u / 2 : u / 2;
        vc.addVertex(ps.last(), p.x / 16, p.y / 16, p.z / 16).setColor(-1).setUv(tu, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(ps.last(), n.x, n.y, n.z);
    }

    @Override
    public AABB getRenderBoundingBox(DrapeauBlockEntity be) {
        BlockPos p = be.getBlockPos();
        return be.getBlockState().getValue(DrapeauBlock.MUR) ? new AABB(p).inflate(0.5, 0, 0.5).expandTowards(0, -1.3, 0) : new AABB(p).inflate(2, 0, 2).expandTowards(0, 2, 0);
    }

    @Override
    public int getViewDistance() {
        return 128;
    }
}

package fr.pandoramc.cadre.client;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.cadre.CadreBlock;
import fr.pandoramc.cadre.CadreBlockEntity;
import fr.pandoramc.cadre.Cadres.Tirage;
import fr.pandoramc.polaroid.Polaroid;
import fr.pandoramc.polaroid.client.PolaroidRendu;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** La photo instantanée mise dans un cadre vide : dessinée à la place de la photo du modèle (le cadre, lui, fait partie du monde). */
public class CadrePhotoRenderer implements BlockEntityRenderer<CadreBlockEntity> {
    @Override
    public void render(CadreBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Polaroid.Photo photo = be.instantanee().get(Polaroid.PHOTO.get());
        BlockState state = be.getBlockState();
        if (photo == null || !(state.getBlock() instanceof CadreBlock)) return;
        Tirage t = be.tirage();
        float[][] modele = CadreModel.coins(t.modele(state.getValue(CadreBlock.MUR)));
        if (modele == null) return;
        // L'image est carrée : dans un cadre en largeur ou en hauteur on n'en montre que le milieu.
        float w = t.format().equals("portrait") ? 60 / 76F : 1, h = t.format().equals("paysage") ? 60 / 76F : 1;
        float[][] coins = new float[4][];
        for (int i = 0; i < 4; i++) {
            float[] c = modele[i];
            coins[i] = new float[]{c[0], c[1], c[2], 0.5F + (c[3] - 0.5F) * w, 0.5F + (c[4] - 0.5F) * h};
        }
        pose.pushPose();
        pose.mulPose(CadreModel.place(state, t));
        PolaroidRendu.image(photo, coins, 1, pose, buffers, light, overlay);
        pose.popPose();
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    @Override
    public AABB getRenderBoundingBox(CadreBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(0.4);
    }
}

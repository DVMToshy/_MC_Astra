package fr.pandoramc.armes.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.renderer.item.GunItemTransforms;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.pojo.TransformScale;

import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Comment TaCZ place le modèle d'une arme, pour {@link PortClient}. À n'appeler que si TaCZ est chargé. */
final class TaczPort {
    private TaczPort() {}

    /**
     * @param modele le modèle 3D de l'arme
     * @param taille sa taille quand un joueur la tient
     * @param tenue  du modèle brut (affichage NONE) au modèle tenu en main
     * @param fixe   du modèle brut au modèle affiché en FIXED
     */
    record Pose(Object modele, float taille, Matrix4f tenue, Matrix4f fixe) {}

    static Pose pose(ItemStack stack) {
        GunDisplayInstance display = TimelessAPI.getGunDisplay(stack).orElse(null);
        if (display == null || display.getGunModel() == null || display.getTransform() == null) return null;
        TransformScale echelle = display.getTransform().getScale();
        Vector3f taille = echelle == null ? null : echelle.getThirdPerson();
        Matrix4f brut = matrice(ItemDisplayContext.NONE, display, echelle).invert();
        return new Pose(display.getGunModel(), taille == null ? 1 : taille.x(),
                matrice(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, display, echelle).mul(brut),
                matrice(ItemDisplayContext.FIXED, display, echelle).mul(brut));
    }

    /** Avec le décalage d'un demi-bloc que Minecraft ajoute à tout objet. */
    private static Matrix4f matrice(ItemDisplayContext contexte, GunDisplayInstance display, TransformScale echelle) {
        PoseStack pose = new PoseStack();
        pose.translate(-0.5F, -0.5F, -0.5F);
        GunItemTransforms.apply(contexte, echelle, display.getGunModel(), pose);
        return pose.last().pose();
    }
}

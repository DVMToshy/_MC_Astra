package fr.pandoramc.mob.client;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.mob.Rat;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Dessine le rat, le mulot et le raton laveur : une texture par pelage, et une mort animée (pas de bascule). */
public class RatRenderer extends MobRenderer<Rat, RatModel> {
    private final ResourceLocation[] textures;

    /** {@code id} : dossier des textures et fichier du modèle ; {@code colors} : les pelages, dans l'ordre. */
    public RatRenderer(EntityRendererProvider.Context context, String id, String[] colors, float shadow) {
        super(context, new RatModel(id), shadow);
        textures = new ResourceLocation[colors.length];
        for (int i = 0; i < colors.length; i++) {
            textures[i] = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/entity/" + id + "/" + colors[i] + ".png");
        }
    }

    @Override
    public ResourceLocation getTextureLocation(Rat entity) {
        return textures[entity.getVariant() % textures.length];
    }

    /** Les animaux de Minecraft basculent sur le côté en mourant ; lui a sa propre animation. */
    @Override
    protected float getFlipDegrees(Rat entity) {
        return 0F;
    }
}

package fr.pandoramc.mob.client;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.mob.Rat;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Dessine le rat : une texture par pelage, et une mort animée (pas de bascule). */
public class RatRenderer extends MobRenderer<Rat, RatModel> {
    private static final ResourceLocation[] TEXTURES = {
            texture("classique"), texture("urbain"), texture("albinos")};

    public RatRenderer(EntityRendererProvider.Context context) {
        super(context, new RatModel(), 0.15F);
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/entity/rat/" + name + ".png");
    }

    @Override
    public ResourceLocation getTextureLocation(Rat entity) {
        return TEXTURES[entity.getVariant() % TEXTURES.length];
    }

    /** Les animaux de Minecraft basculent sur le côté en mourant ; lui a sa propre animation. */
    @Override
    protected float getFlipDegrees(Rat entity) {
        return 0F;
    }
}

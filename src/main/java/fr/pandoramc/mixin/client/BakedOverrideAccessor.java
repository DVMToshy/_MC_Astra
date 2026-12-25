package fr.pandoramc.mixin.client;

import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Donne accès au modèle « allumé » d'un item, rangé par Minecraft derrière son modèle éteint. */
@Mixin(ItemOverrides.BakedOverride.class)
public interface BakedOverrideAccessor {
    @Accessor("model")
    BakedModel pandoramc$modele();
}

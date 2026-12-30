package fr.pandoramc.mixin.client;

import java.util.List;
import java.util.Map;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.articulation.client.Genou;
import net.minecraft.client.model.geom.ModelPart;

/** Des jambes qui peuvent plier au genou (voir {@link Genou}). Avant Sodium, qui remplace aussi ce dessin. */
@Mixin(value = ModelPart.class, priority = 500)
public abstract class ModelPartMixin implements Genou.Articule {
    @Shadow @Final private List<ModelPart.Cube> cubes;
    @Shadow @Final private Map<String, ModelPart> children;
    @Shadow public boolean visible;
    @Shadow public boolean skipDraw;
    @Unique private float pandoramc$genou;
    @Unique private float pandoramc$haut = Genou.HAUT;

    @Shadow
    public abstract void translateAndRotate(PoseStack stack);

    @Override
    public float pandoramc$genou() {
        return pandoramc$genou;
    }

    @Override
    public void pandoramc$genou(float angle) {
        pandoramc$genou = angle;
    }

    @Override
    public float pandoramc$haut() {
        return pandoramc$haut;
    }

    @Override
    public void pandoramc$haut(float haut) {
        pandoramc$haut = haut;
    }

    @Inject(method = "copyFrom", at = @At("TAIL"))
    private void pandoramc$copier(ModelPart autre, CallbackInfo ci) {
        pandoramc$genou = Genou.angle(autre);
        pandoramc$haut = Genou.haut(autre);
    }

    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V", at = @At("HEAD"), cancellable = true)
    private void pandoramc$plier(PoseStack stack, VertexConsumer vc, int lumiere, int overlay, int couleur, CallbackInfo ci) {
        if (pandoramc$genou == 0 || !visible) return;
        ci.cancel();
        stack.pushPose();
        translateAndRotate(stack);
        if (!skipDraw) {
            Genou.Plieur p = new Genou.Plieur(stack.last(), vc, pandoramc$haut, pandoramc$genou);
            PoseStack.Pose neutre = new PoseStack().last();
            for (ModelPart.Cube c : cubes) c.compile(neutre, p, lumiere, overlay, couleur);
        }
        for (ModelPart e : children.values()) e.render(stack, vc, lumiere, overlay, couleur);
        stack.popPose();
    }
}

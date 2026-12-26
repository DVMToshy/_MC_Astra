package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import fr.pandoramc.rendu.client.RenduClient;
import net.irisshaders.iris.gl.uniform.UniformHolder;
import net.irisshaders.iris.gl.uniform.UniformUpdateFrequency;
import net.irisshaders.iris.uniforms.IrisExclusiveUniforms;

/** Donne au rendu réaliste les réglages de l'ambiance et les lumières proches. Sans Iris, ce fichier ne sert pas. */
@Pseudo
@Mixin(value = IrisExclusiveUniforms.class, remap = false)
public abstract class IrisUniformsMixin {
    @Inject(method = "addIrisExclusiveUniforms", at = @At("TAIL"), remap = false)
    private static void pandoramc$reglages(UniformHolder uniforms, CallbackInfo ci) {
        String[] groupes = {"pBrume", "pBrumeHeures", "pBrumeTeinte", "pNeige", "pCiel", "pLumiere"};
        for (int i = 0; i < groupes.length; i++) {
            int n = i;
            uniforms.uniform4f(UniformUpdateFrequency.PER_FRAME, groupes[i], () -> RenduClient.groupe(n));
        }
        for (int i = 0; i < 4; i++) {
            int n = i;
            uniforms.uniformMatrix(UniformUpdateFrequency.PER_FRAME, "pSol" + i, () -> RenduClient.sols(n));
        }
        uniforms.uniform4f(UniformUpdateFrequency.PER_FRAME, "pSolCoin", RenduClient::coin);
        for (int i = 0; i < RenduClient.LUMIERES; i++) {
            int n = i;
            uniforms.uniform4f(UniformUpdateFrequency.PER_FRAME, "pLampe" + i, () -> RenduClient.lumiere(n));
        }
        for (int i = 0; i < RenduClient.FAISCEAUX; i++) {
            int n = i;
            uniforms.uniform4f(UniformUpdateFrequency.PER_FRAME, "pFaisceau" + i, () -> RenduClient.faisceau(n));
            uniforms.uniform4f(UniformUpdateFrequency.PER_FRAME, "pVers" + i, () -> RenduClient.direction(n));
        }
    }
}

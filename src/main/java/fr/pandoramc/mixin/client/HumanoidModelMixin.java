package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import fr.pandoramc.armes.client.DeuxMainsClient;
import fr.pandoramc.armes.client.MontageClient;
import fr.pandoramc.armes.client.UsinageClient;
import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.blessures.client.SoinsAnimations;
import fr.pandoramc.flore.client.CueilleurClient;
import fr.pandoramc.loot.client.SearchAnimations;
import fr.pandoramc.mob.client.MortsClient;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;

/** Armes longues tenues à deux mains, bras qui fouillent, qui cueillent ou qui soignent, vus par les autres (et en vue 3e personne). */
@Mixin(value = HumanoidModel.class, priority = 1500)   // après TaCZ, qui bouge aussi les bras
public abstract class HumanoidModelMixin {
    /** Le jeu ne remet jamais la tête droite : sans cela, une tête penchée par un geste le resterait, chez tous les joueurs. */
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void pandoramc$teteDroite(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                      float netHeadYaw, float headPitch, CallbackInfo ci) {
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        model.head.zRot = model.head.getInitialPose().zRot;
        model.hat.zRot = model.hat.getInitialPose().zRot;
        // Ni le buste avancé ou les genoux pliés de celui qui s'agenouille.
        model.head.z = model.hat.z = model.body.z = 0;
        Genou.plier(model.rightLeg, 0);
        Genou.plier(model.leftLeg, 0);
        // Ni les coudes pliés et la position de profil de l'archer.
        Genou.coude(model.rightArm, 0);
        Genou.coude(model.leftArm, 0);
        model.body.x = model.body.zRot = 0;
        model.rightLeg.x = model.rightLeg.getInitialPose().x;
        model.leftLeg.x = model.leftLeg.getInitialPose().x;
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void pandoramc$search(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                  float netHeadYaw, float headPitch, CallbackInfo ci) {
        DeuxMainsClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.armes.client.ArcRendu.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.armes.client.ArbaleteRendu.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.armes.client.JavelotRendu.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.peche.client.PecheRendu.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.peche.client.NasseRendu.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.armes.client.MeleeRendu.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.armes.client.PortClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.lumiere.client.LumiereClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.polaroid.client.PolaroidRendu.pose((HumanoidModel<?>) (Object) this, entity);
        SearchAnimations.pose((HumanoidModel<?>) (Object) this, entity);
        MontageClient.pose((HumanoidModel<?>) (Object) this, entity);
        UsinageClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.atelier.client.AtelierClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.agriculture.client.GestesAnimations.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.plateau.client.PlateauVue.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.casino.client.CasinoVue.pose((HumanoidModel<?>) (Object) this, entity);
        CueilleurClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.trappe.client.TrappeGeste.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.defibrillateur.client.DefibrillateurClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.mob.client.PortageClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.mob.client.DepeceurClient.pose((HumanoidModel<?>) (Object) this, entity);
        SoinsAnimations.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.mob.client.TraineClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.mob.client.MareeClient.pose((HumanoidModel<?>) (Object) this, entity);
        MortsClient.pose((HumanoidModel<?>) (Object) this, entity);
        fr.pandoramc.defibrillateur.client.DefibrillateurClient.degager((HumanoidModel<?>) (Object) this, entity);
    }
}

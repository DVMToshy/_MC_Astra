package fr.pandoramc.station.client;

import fr.pandoramc.station.CashRoutine;
import fr.pandoramc.station.MerchantNpc;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/** Modèle du marchand : celui d'un joueur, avec les gestes des bras quand il encaisse (voir {@link CashRoutine}). */
public class MerchantModel extends PlayerModel<MerchantNpc> {
    public MerchantModel(ModelPart root, boolean slim) {
        super(root, slim);
    }

    @Override
    public void setupAnim(MerchantNpc npc, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        super.setupAnim(npc, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        float t = npc.cashTicks(ageInTicks - Mth.floor(ageInTicks));
        if (t < 0) return;
        float[] a = CashRoutine.arms(t);
        // Les bras partent de la pose de repos (on efface le balancement normal), le droit tient le billet.
        rightArm.xRot = a[0];
        rightArm.yRot = -a[1];
        rightArm.zRot = 0F;
        leftArm.xRot = a[2];
        leftArm.yRot = a[3];
        leftArm.zRot = 0F;
        rightSleeve.copyFrom(rightArm);
        leftSleeve.copyFrom(leftArm);
    }
}

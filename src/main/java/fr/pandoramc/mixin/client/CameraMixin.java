package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import fr.pandoramc.agriculture.client.SerrageClient;
import fr.pandoramc.coma.client.ComaClient;
import fr.pandoramc.plateau.client.PlateauVue;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/** La caméra s'approche de la vis qu'on resserre, se penche au-dessus de l'échiquier, ou regarde le ciel par les yeux du joueur dans le coma. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private Vec3 position;
    @Shadow
    private float xRot;
    @Shadow
    private float yRot;

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "setup", at = @At("TAIL"))
    private void pandoramc$approche(BlockGetter level, Entity entity, boolean detached, boolean reverse, float partial, CallbackInfo ci) {
        ComaClient.Vue c = ComaClient.camera(entity, position, yRot, xRot, partial);
        if (c != null) {
            setPosition(c.oeil());
            setRotation(c.yaw(), c.pitch());
            return;
        }
        Vec3 traine = fr.pandoramc.mob.client.TraineClient.oeil(entity, detached, position, partial);
        if (traine != null) {
            setPosition(traine);
            return;
        }
        ComaClient.Vue d = fr.pandoramc.defibrillateur.client.DefibrillateurClient.camera(entity, detached, position, yRot, xRot, partial);
        if (d != null) {
            setPosition(d.oeil());
            return;
        }
        Vec3 depece = fr.pandoramc.mob.client.DepeceurClient.oeil(entity, detached, position, partial);
        if (depece != null) {
            setPosition(depece);
            return;
        }
        Vec3 cueille = fr.pandoramc.flore.client.CueilleurClient.oeil(entity, detached, position, partial);
        if (cueille != null) {
            setPosition(cueille);
            return;
        }
        Vec3 trappe = fr.pandoramc.trappe.client.TrappeGeste.oeil(entity, detached, position, partial);
        if (trappe != null) {
            setPosition(trappe);
            return;
        }
        Vec3 porte = fr.pandoramc.mob.client.PortageClient.oeil(entity, detached, position, partial);
        if (porte != null) {
            setPosition(porte);
            return;
        }
        SerrageClient.Vue v = SerrageClient.camera(position, yRot, xRot);
        if (v != null) {
            setPosition(v.oeil());
            setRotation(v.yaw(), v.pitch());
            return;
        }
        fr.pandoramc.casino.client.CasinoVue.Camera k = fr.pandoramc.casino.client.CasinoVue.camera(position, yRot, xRot);
        if (k != null) {
            setPosition(k.oeil());
            setRotation(k.yaw(), k.pitch());
            return;
        }
        PlateauVue.Camera p = PlateauVue.camera(position, yRot, xRot);
        if (p == null) return;
        setPosition(p.oeil());
        setRotation(p.yaw(), p.pitch());
    }
}

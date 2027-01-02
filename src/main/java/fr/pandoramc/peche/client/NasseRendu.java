package fr.pandoramc.peche.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.armes.client.ArcRendu;
import fr.pandoramc.armes.client.DeuxMainsClient;
import fr.pandoramc.peche.Nasse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/** La bouée, la corde et la nasse ; et les deux bras qui hissent, une main après l'autre, vus par tous et en 1re personne. */
public final class NasseRendu extends EntityRenderer<Nasse> {
    private static final float PX = 1 / 16F;

    public NasseRendu(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(Nasse n, float lacet, float part, PoseStack pose, MultiBufferSource buffers, int light) {
        float t = n.tickCount + part, h = n.haut(part), plein = Math.min(1, n.dedans() / 4F);
        Player p = n.leveur();
        int clair = LightTexture.pack(Math.max(LightTexture.block(light), 1), LightTexture.sky(light));
        // La nasse monte du fond jusqu'au-dessus de l'eau.
        float y = Mth.lerp(h, -n.fond() + 0.5F, 0.55F), balance = h > 0 && h < 1 || p != null ? 0.12F * Mth.sin(t * 0.3F) * h : 0;
        pose.pushPose();
        pose.translate(0, y, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-n.getYRot()));
        pose.mulPose(Axis.ZP.rotation(balance));
        pose.scale(PX, PX, PX);
        ArcRendu.piece(n.sorte() == Nasse.Sorte.NASSE ? "peche_nasse" : "peche_casier", new Matrix4f(), pose, buffers, clair, OverlayTexture.NO_OVERLAY);
        pose.popPose();
        // La bouée : elle s'enfonce et tressaute quand il y a du monde en bas.
        Vector3f bouee = new Vector3f(0, 0.02F - 0.09F * plein + 0.02F * Mth.sin(t * 0.09F), 0);
        float coup = plein > 0 ? Math.max(0, Mth.sin(t * 0.045F) - 0.86F) * 7 * Mth.sin(t * 1.1F) : 0;
        bouee.y -= 0.035F * coup;
        if (h > 0) bouee.add(0.75F * Mth.cos(n.getYRot() * Mth.DEG_TO_RAD) * Math.min(1, h * 2), 0, 0.75F * Mth.sin(n.getYRot() * Mth.DEG_TO_RAD) * Math.min(1, h * 2));
        pose.pushPose();
        pose.translate(bouee.x, bouee.y, bouee.z);
        pose.mulPose(Axis.YP.rotationDegrees(-n.getYRot() + 20 * Mth.sin(t * 0.021F)));
        pose.mulPose(Axis.ZP.rotation(0.1F * Mth.sin(t * 0.07F)));
        pose.mulPose(Axis.XP.rotation(0.08F * Mth.sin(t * 0.11F) + 0.12F * coup));
        pose.scale(PX, PX, PX);
        ArcRendu.piece("peche_bouee", new Matrix4f(), pose, buffers, clair, OverlayTexture.NO_OVERLAY);
        pose.popPose();
        Vector3f anneau = new Vector3f(0, y + (n.sorte() == Nasse.Sorte.NASSE ? 0.22F : 0.08F), 0);
        corde(pose, buffers, anneau, bouee, 0.3F * h, clair);
        if (p != null) {
            Vec3 m = main(p, part).subtract(n.getPosition(part));
            corde(pose, buffers, anneau, m.toVector3f(), 0.05F, clair);
        }
        super.render(n, lacet, part, pose, buffers, light);
    }

    /** Là où ses mains tiennent la corde. */
    private static Vec3 main(Player p, float part) {
        Minecraft mc = Minecraft.getInstance();
        if (p == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson())
            return p.getEyePosition(part).add(Vec3.directionFromRotation(p.getViewXRot(part) + 22, p.getViewYRot(part)).scale(0.9));
        return p.getPosition(part).add(Vec3.directionFromRotation(0, Mth.rotLerp(part, p.yBodyRotO, p.yBodyRot)).scale(0.5)).add(0, p.isCrouching() ? 0.8 : 1.05, 0);
    }

    private static void corde(PoseStack pose, MultiBufferSource buffers, Vector3f a, Vector3f b, float creux, int light) {
        VertexConsumer c = buffers.getBuffer(RenderType.leash());
        Matrix4f m = pose.last().pose();
        Vector3f d = new Vector3f(b).sub(a), cote = Math.abs(d.x) + Math.abs(d.z) < 1e-3F ? new Vector3f(1, 0, 0) : new Vector3f(-d.z, 0, d.x).normalize(), autre = new Vector3f(d).cross(cote).normalize();
        for (Vector3f u : new Vector3f[] {cote, autre}) {
            for (int i = 0; i <= 16; i++) {
                int k = u == cote ? i : 16 - i;
                float t = k / 16F, x = a.x + d.x * t, y = a.y + d.y * t - 4 * creux * t * (1 - t), z = a.z + d.z * t, v = k % 2 == 0 ? 1 : 0.74F;
                c.addVertex(m, x - u.x * 0.014F, y - u.y * 0.014F, z - u.z * 0.014F).setColor(0.62F * v, 0.5F * v, 0.33F * v, 1).setLight(light);
                c.addVertex(m, x + u.x * 0.014F, y + u.y * 0.014F, z + u.z * 0.014F).setColor(0.62F * v, 0.5F * v, 0.33F * v, 1).setLight(light);
            }
        }
    }

    @Override
    public ResourceLocation getTextureLocation(Nasse n) {
        return TextureAtlas.LOCATION_BLOCKS;
    }

    // ---------------------------------------------------------------- les bras

    public static boolean hisse(LivingEntity e) {
        return Nasse.hisse(e) != null;
    }

    /** Une main va chercher la corde loin devant (0), la ramène au ventre (1), puis repart. */
    private static float tire(Nasse n, float part, int main) {
        float t = ((n.depuis + part) / 18F + main * 0.5F) % 1;
        if (n.depuis > Nasse.HISSE) return main == 0 ? 0.9F : 0.55F;
        float k = t < 0.62F ? t / 0.62F : 1 - (t - 0.62F) / 0.38F;
        return k * k * (3 - 2 * k);
    }

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity e) {
        Nasse n = DeuxMainsClient.dessineBras() ? null : Nasse.hisse(e);
        if (n == null) return;
        float part = ArcRendu.partiel(), paume = e instanceof AbstractClientPlayer a && a.getSkin().model() == PlayerSkin.Model.SLIM ? 0.5F : 1, d = tire(n, part, 0), g = tire(n, part, 1);
        float ep = model.rightArm.y, leve = 1 - Math.min(1, (n.depuis + part) / 5F);
        model.body.yRot = (d - g) * 0.22F;
        float sin = Mth.sin(model.body.yRot) * 5, cos = Mth.cos(model.body.yRot) * 5;
        for (int i = 0; i < 2; i++) {
            float s = i == 0 ? -1 : 1, k = i == 0 ? d : g;
            Vector3f la = new Vector3f(s * Mth.lerp(k, 0.9F, 2.2F), ep + Mth.lerp(k, 5.5F, 7.5F) + 3 * leve, Mth.lerp(k, -10.5F, -4.5F));
            ArcRendu.bras(i == 0 ? model.rightArm : model.leftArm, i == 1, new Vector3f(s * cos, ep, i == 0 ? sin : -sin), la, new Vector3f(s, 1, 0.8F), paume, 1);
        }
    }

    /** La bouée s'attrape d'aussi loin qu'un bloc : de la berge, elle est souvent à plus de 3 blocs. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null || !event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND || p.isSpectator()) return;
        Vec3 a = p.getEyePosition(), b = a.add(p.getViewVector(1).scale(5.5));
        b = mc.level.clip(new ClipContext(a, b, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p)).getLocation();
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(p, a, b, new AABB(a, b).inflate(1), e -> e instanceof Nasse, a.distanceToSqr(b));
        if (hit == null) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (mc.gameMode.interact(p, hit.getEntity(), InteractionHand.MAIN_HAND).consumesAction()) p.swing(InteractionHand.MAIN_HAND);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMain(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        Nasse n = p == null ? null : Nasse.hisse(p);
        if (n == null) return;
        event.setCanceled(true);
        if (event.getHand() == InteractionHand.OFF_HAND || p.isInvisible()) return;
        float part = event.getPartialTick(), entre = 1 - Math.min(1, (n.depuis + part) / 6F);
        for (int i = 0; i < 2; i++) {
            float s = i == 0 ? 1 : -1, k = tire(n, part, i);
            DeuxMainsClient.bras(event, p, i == 0, new Vector3f(s * Mth.lerp(k, 0.03F, 0.16F), Mth.lerp(k, -0.3F, -0.52F) - 0.6F * entre, Mth.lerp(k, -1.05F, -0.62F)),
                    new Vector3f(s * 0.7F, -1.3F - 0.4F * entre, -0.1F));
        }
    }
}

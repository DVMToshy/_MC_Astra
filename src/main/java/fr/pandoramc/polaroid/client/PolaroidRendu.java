package fr.pandoramc.polaroid.client;

import java.util.Map;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.cadre.Cadres;
import fr.pandoramc.cadre.client.CadrePhotoRenderer;
import fr.pandoramc.polaroid.PhotoItem;
import fr.pandoramc.polaroid.Polaroid;
import fr.pandoramc.polaroid.PolaroidItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;

/** Dessine l'appareil instantané (avec la photo qui en sort) et les photos : le modèle Blockbench, puis l'image prise en jeu par-dessus. */
public final class PolaroidRendu {
    private static final float DEG = Mth.DEG_TO_RAD, PX = 1 / 16F;
    /** L'image sur le modèle de la photo (pixels), juste devant le cube « image ». */
    private static final float X1 = 5.6F, X2 = 10.4F, Y1 = 6.2F, Y2 = 11F, Z = 7.87F;
    @Nullable
    private static BakedModel appareil, photo;

    private PolaroidRendu() {}

    /** Le même modèle, mais dessiné par {@link Dessin}. */
    private static final class Modele extends BakedModelWrapper<BakedModel> {
        private Modele(BakedModel base) {
            super(base);
        }

        @Override
        public boolean isCustomRenderer() {
            return true;
        }

        @Override
        public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean gauche) {
            super.applyTransform(context, pose, gauche);
            return this;
        }
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener((ModelEvent.ModifyBakingResult event) -> {
            appareil = habiller(event.getModels(), "polaroid");
            photo = habiller(event.getModels(), "photo_polaroid");
        });
        modEventBus.addListener((RegisterClientExtensionsEvent event) -> {
            Item[] items = BuiltInRegistries.ITEM.stream().filter(i -> i instanceof PolaroidItem || i instanceof PhotoItem).toArray(Item[]::new);
            if (items.length > 0) event.registerItem(new IClientItemExtensions() {
                private Dessin dessin;

                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (dessin == null) dessin = new Dessin();
                    return dessin;
                }
            }, items);
        });
        modEventBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(Cadres.TYPE.get(), c -> new CadrePhotoRenderer()));
    }

    @Nullable
    private static BakedModel habiller(Map<ModelResourceLocation, BakedModel> models, String id) {
        ModelResourceLocation cle = ModelResourceLocation.inventory(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id));
        BakedModel m = models.get(cle);
        if (m == null) return null;
        models.put(cle, new Modele(m));
        return m;
    }

    private static final class Dessin extends BlockEntityWithoutLevelRenderer {
        private Dessin() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            if (stack.getItem() instanceof PolaroidItem) appareil(stack, context, pose, buffers, light, overlay);
            else photo(stack, stack.get(Polaroid.PHOTO.get()), pose, buffers, light, overlay);
        }
    }

    private static void modele(@Nullable BakedModel m, ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (m == null) return;
        for (BakedModel passe : m.getRenderPasses(stack, true)) for (RenderType type : passe.getRenderTypes(stack, true)) {
            Minecraft.getInstance().getItemRenderer().renderModelLists(passe, stack, light, overlay, pose, ItemRenderer.getFoilBufferDirect(buffers, type, true, false));
        }
    }

    private static float partiel() {
        return Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
    }

    /** L'appareil ; pendant qu'une photo sort, elle glisse hors de la fente. En 1re personne il se redresse alors pour qu'on la voie. */
    private static void appareil(ItemStack stack, @Nullable ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Long debut = stack.get(Polaroid.SORTIE.get());
        Minecraft mc = Minecraft.getInstance();
        float age = debut == null || mc.level == null ? -1 : mc.level.getGameTime() - debut + partiel();
        if (age < 0 || age > Polaroid.SORTIE_TICKS + 40) {
            modele(appareil, stack, pose, buffers, light, overlay);
            return;
        }
        pose.pushPose();
        if (context != null && context.firstPerson()) {
            float k = doux(age / 8) * (1 - doux((age - Polaroid.SORTIE_TICKS + 5) / 5));
            float cote = context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND ? 1 : -1;
            pose.translate(cote * 0.35F * k, 0.1F * k, 0);
            pose.translate(0.5F, 0.3F, 0.5F);
            pose.mulPose(Axis.XP.rotationDegrees(62 * k));
            // Le moteur de l'appareil le fait trembler un peu pendant que la photo sort.
            if (age > 10 && age < 34) pose.mulPose(Axis.ZP.rotationDegrees(0.5F * Mth.sin(age * 4)));
            pose.translate(-0.5F, -0.3F, -0.5F);
        }
        modele(appareil, stack, pose, buffers, light, overlay);
        // La photo à plat dans la fente, image vers le haut, son haut en premier : redressé, l'appareil la montre à l'endroit.
        float sortie = Mth.clamp((age - 10) / 24, 0, 1);
        pose.translate(0.5F, 1.93F * PX, (6.75F - 5.9F * sortie) * PX);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.mulPose(Axis.XP.rotationDegrees(90));
        pose.translate(-0.5F, -0.5F, -7.93F * PX);
        photo(stack, stack.get(Polaroid.PHOTO.get()), pose, buffers, light, overlay);
        pose.popPose();
    }

    private static float doux(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static void photo(ItemStack stack, @Nullable Polaroid.Photo p, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        modele(photo, stack, pose, buffers, light, overlay);
        // Vue du nord, la gauche de l'image est du côté des x les plus grands.
        if (p != null) image(p, new float[][]{{X2, Y2, Z, 0, 0}, {X2, Y1, Z, 0, 1}, {X1, Y1, Z, 1, 1}, {X1, Y2, Z, 1, 0}}, PX, pose, buffers, light, overlay);
    }

    /** L'image d'une photo sur 4 coins { x, y, z, u, v } tournés vers le nord : sombre au début, elle apparaît peu à peu. */
    public static void image(Polaroid.Photo p, float[][] coins, float echelle, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Minecraft mc = Minecraft.getInstance();
        float k = mc.level == null ? 1 : p.revelee(mc.level.getGameTime(), partiel());
        ResourceLocation texture = k <= 0 ? null : Images.texture(p.image());
        if (texture == null) return;
        VertexConsumer v = buffers.getBuffer(RenderType.entitySolid(texture));
        PoseStack.Pose m = pose.last();
        int c = 0xFF000000 | (int) (40 + 215 * k) << 16 | (int) (32 + 223 * k) << 8 | (int) (26 + 229 * k);
        for (float[] q : coins) {
            v.addVertex(m, q[0] * echelle, q[1] * echelle, q[2] * echelle).setColor(c).setUv(q[3], q[4]).setOverlay(overlay).setLight(light).setNormal(m, 0, 0, -1);
        }
    }

    // ---------------------------------------------------------------- l'appareil à l'œil, vu par les autres

    /** Ce joueur regarde dans son appareil. */
    public static boolean vise(LivingEntity entity) {
        if (!(entity instanceof Player)) return false;
        ItemStack a = Polaroid.appareil(entity);
        return !a.isEmpty() && a.has(Polaroid.VISE.get());
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : les deux mains tiennent l'appareil devant le visage. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (!vise(entity) || model.swimAmount > 0 || entity.isSleeping()) return;
        float x = -Mth.HALF_PI - 12 * DEG + model.head.xRot;
        model.rightArm.xRot = model.leftArm.xRot = x;
        model.rightArm.yRot = -3 * DEG + model.head.yRot;
        model.leftArm.yRot = 3 * DEG + model.head.yRot;
        model.rightArm.zRot = model.leftArm.zRot = 0;
        if (model instanceof PlayerModel<?> pm) {
            pm.leftSleeve.copyFrom(model.leftArm);
            pm.rightSleeve.copyFrom(model.rightArm);
        }
    }

    public static final class VisageLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public VisageLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!vise(player) || player.isInvisible()) return;
            pose.pushPose();
            getParentModel().head.translateAndRotate(pose);
            // L'œilleton (10,9 / 8,55 / 12,1 sur le modèle) contre l'œil droit.
            pose.translate(0, -3.5F * PX, -4.6F * PX);
            pose.mulPose(Axis.ZP.rotationDegrees(180));
            pose.scale(0.62F, 0.62F, 0.62F);
            pose.translate(-0.5F, -8.55F * PX, -12.1F * PX);
            appareil(Polaroid.appareil(player), null, pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
    }
}

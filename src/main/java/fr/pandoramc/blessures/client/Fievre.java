package fr.pandoramc.blessures.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.blessures.Blessures;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Infection avancée : le malade frissonne, et les bords de sa vue s'assombrissent par vagues. */
@EventBusSubscriber(modid = fr.pandoramc.PandoraMC.MODID, value = Dist.CLIENT)
public final class Fievre {
    private static final ResourceLocation VOILE = ResourceLocation.withDefaultNamespace("textures/misc/vignette.png");
    /** Un frisson de 1,5 seconde toutes les 8 secondes. */
    private static final int CYCLE = 160, FRISSON = 30;

    private Fievre() {}

    public static boolean frissonne(LivingEntity entity) {
        return entity instanceof Player player && (player.tickCount + player.getId() * 37) % CYCLE < FRISSON && Blessures.malade(player);
    }

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.options.getCameraType().isFirstPerson() || mc.player.isSpectator() || !Blessures.malade(mc.player)) return;
        float vague = 0.5F + 0.5F * (float) Math.sin(Util.getMillis() % 6000 / 6000D * Math.PI * 2), force = 0.45F + 0.4F * vague;
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        event.getGuiGraphics().setColor(0.55F * force, 0.85F * force, 0.95F * force, 1F);
        int w = event.getGuiGraphics().guiWidth(), h = event.getGuiGraphics().guiHeight();
        event.getGuiGraphics().blit(VOILE, 0, 0, -90, 0F, 0F, w, h, w, h);
        event.getGuiGraphics().setColor(1F, 1F, 1F, 1F);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }
}

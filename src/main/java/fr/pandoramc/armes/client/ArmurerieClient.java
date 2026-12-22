package fr.pandoramc.armes.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** Côté client de l'atelier d'armurier : ouverture des écrans, infobulle « État », dessin des armes et du plan bleu. */
public final class ArmurerieClient {
    private static final Map<String, ItemStack> GUNS = new HashMap<>();

    private ArmurerieClient() {
    }

    public static void init() {
        Armurerie.opener = pos -> Minecraft.getInstance().setScreen(new ArmurerieScreen(pos));
        Armurerie.listener = () -> {
            GUNS.clear();
            MontageClient.clear();
            if (Tacz.loaded()) TaczParts.clear();
            if (Minecraft.getInstance().screen instanceof ArmurerieScreen s) s.refresh();
            if (Minecraft.getInstance().screen instanceof ArmurerieAdminScreen s) s.refresh();
        };
        Armurerie.openPlan = hand -> Minecraft.getInstance().setScreen(new PlanScreen(hand));
        Armurerie.onResult = p -> {
            if (Minecraft.getInstance().screen instanceof ArmurerieScreen s) s.result(p);
        };
    }

    /** Infobulle des pièces : leur état (une pièce sans état compte comme « Bon »). */
    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!stack.has(Armurerie.ETAT.get()) && !Armurerie.isPart(stack)) return;
        int e = Armurerie.etat(stack);
        List<Component> lines = event.getToolTip();
        Component line = Component.literal("État : ").withStyle(s -> s.withColor(0xA0A4AA))
                .append(Component.literal(Armurerie.ETAT_NOMS[e]).withStyle(s -> s.withColor(TextColor.fromRgb(Armurerie.ETAT_COULEURS[e]))));
        lines.add(Math.min(1, lines.size()), line);
    }

    // ---- armes ----

    /** L'arme TaCZ d'un craft (une barrière si TaCZ est absent ou l'arme inconnue). */
    static ItemStack gun(String id) {
        return GUNS.computeIfAbsent(id, k -> {
            Minecraft mc = Minecraft.getInstance();
            if (!Tacz.loaded() || mc.level == null) return new ItemStack(Items.BARRIER);
            try {
                ItemStack s = TaczGuns.build(k, mc.level.registryAccess());
                return s.isEmpty() ? new ItemStack(Items.BARRIER) : s;
            } catch (RuntimeException e) {
                return new ItemStack(Items.BARRIER);
            }
        });
    }

    /** Nom affiché de l'arme (celui du pack d'armes). */
    static String gunName(String id) {
        ItemStack s = gun(id);
        return s.is(Items.BARRIER) ? id : s.getHoverName().getString();
    }

    /** Dessine une arme en 3D, tournée (degrés), centrée en (cx, cy) ; {@code size} ≈ sa longueur à l'écran. */
    static void renderGun(GuiGraphics g, ItemStack stack, float cx, float cy, float size, float yaw, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 150);
        ps.scale(size, -size, size);
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        g.flush();
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), mc.level, 0);
        g.flush();
        Lighting.setupFor3DItems();
        ps.popPose();
    }

    // ---- petits outils d'interface ----

    static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    static String fit(Font font, String text, int max) {
        if (font.width(Ui.modern(text)) <= max) return text;
        String s = text;
        while (!s.isEmpty() && font.width(Ui.modern(s + "…")) > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    /** Bouton plat arrondi, texte centré. */
    static void button(GuiGraphics g, Font font, String text, int x, int y, int w, int h, boolean hover, boolean primary, boolean enabled) {
        int bg = !enabled ? 0x14FFFFFF : primary ? (hover ? 0xFFFFFFFF : 0xFFE9EDF1) : (hover ? 0x33FFFFFF : 0x1EFFFFFF);
        int fg = !enabled ? 0xFF7D858E : primary ? 0xFF101214 : Ui.TEXT;
        Ui.smoothRound(g, x, y, w, h, Math.min(5, h / 2), bg);
        Component c = Ui.modernBold(text);
        g.drawString(font, c, x + (w - font.width(c)) / 2, y + (h - 8) / 2 - 1 + 1, fg, false);
    }

    static int tauxColor(int t) {
        return t >= 60 ? 0xFF7FD18B : t >= 35 ? 0xFFE8B65C : 0xFFF29A8B;
    }

    /** Petite icône d'item (taille en pixels). */
    static void item(GuiGraphics g, ItemStack stack, int x, int y, int size) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, 0);
        ps.scale(size / 16F, size / 16F, 1);
        g.renderItem(stack, 0, 0);
        ps.popPose();
    }
}

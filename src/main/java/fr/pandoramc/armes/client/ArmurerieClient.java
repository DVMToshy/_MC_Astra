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
    private static final Map<String, Boolean> PLANS = new HashMap<>();

    private ArmurerieClient() {
    }

    public static void init() {
        Armurerie.opener = pos -> Minecraft.getInstance().setScreen(new ArmurerieScreen(pos));
        Armurerie.listener = () -> {
            GUNS.clear();
            if (Minecraft.getInstance().screen instanceof ArmurerieScreen s) s.refresh();
            if (Minecraft.getInstance().screen instanceof ArmurerieAdminScreen s) s.refresh();
        };
        Armurerie.clientCreative = () -> Minecraft.getInstance().player != null && Minecraft.getInstance().player.isCreative();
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

    // ---- plan bleu ----

    static final int BLUE = 0xFF1F5596;
    static final int LINE = 0xE6F0FF;

    private static ResourceLocation planTexture(String gun) {
        ResourceLocation id = ResourceLocation.tryParse(gun);
        String path = id == null ? "x" : id.getPath().replaceAll("[^a-z0-9_]", "_");
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/armes/plan_" + path + ".png");
    }

    /** Fond bleu quadrillé + dessin de l'arme (image du plan si elle existe, sinon l'arme vue de profil, en pâle). */
    static void blueprint(GuiGraphics g, String gun, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BLUE);
        int step = Math.max(6, w / 24);
        for (int i = x + step; i < x + w; i += step) g.fill(i, y, i + 1, y + h, Ui.alpha(LINE, 0.07F));
        for (int j = y + step; j < y + h; j += step) g.fill(x, j, x + w, j + 1, Ui.alpha(LINE, 0.07F));
        ResourceLocation tex = planTexture(gun);
        boolean has = PLANS.computeIfAbsent(tex.toString(), k -> Minecraft.getInstance().getResourceManager().getResource(tex).isPresent());
        float k = Math.min(w / (float) Armurerie.PLAN_W, h / (float) Armurerie.PLAN_H);
        int pw = Math.round(Armurerie.PLAN_W * k), ph = Math.round(Armurerie.PLAN_H * k);
        int px = x + (w - pw) / 2, py = y + (h - ph) / 2;
        if (has) {
            Minecraft.getInstance().getTextureManager().getTexture(tex).setFilter(true, false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.blit(tex, px, py, pw, ph, 0, 0, Armurerie.PLAN_W, Armurerie.PLAN_H, Armurerie.PLAN_W, Armurerie.PLAN_H);
            RenderSystem.disableBlend();
        } else {
            g.enableScissor(x, y, x + w, y + h);
            RenderSystem.setShaderColor(0.85F, 0.92F, 1F, 0.55F);
            renderGun(g, gun(gun), px + pw / 2F, py + ph / 2F, ph * 0.9F, 90, 0);
            RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
            g.disableScissor();
        }
    }

    /** Coin haut-gauche et échelle du plan (espace 780×420) dans un cadre. */
    static float[] planFrame(int x, int y, int w, int h) {
        float k = Math.min(w / (float) Armurerie.PLAN_W, h / (float) Armurerie.PLAN_H);
        return new float[]{x + (w - Armurerie.PLAN_W * k) / 2F, y + (h - Armurerie.PLAN_H * k) / 2F, k};
    }

    /** Dessine un emplacement (rectangle tourné) : fond + contour. */
    static void slot(GuiGraphics g, float[] f, Armurerie.Part p, int fill, int border) {
        float k = f[2];
        float cx = f[0] + (p.x() + p.w() / 2F) * k, cy = f[1] + (p.y() + p.h() / 2F) * k;
        int hw = Math.max(1, Math.round(p.w() * k / 2F)), hh = Math.max(1, Math.round(p.h() * k / 2F));
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 0);
        ps.mulPose(Axis.ZP.rotationDegrees(p.rot()));
        g.fill(-hw, -hh, hw, hh, fill);
        g.fill(-hw, -hh, hw, -hh + 1, border);
        g.fill(-hw, hh - 1, hw, hh, border);
        g.fill(-hw, -hh, -hw + 1, hh, border);
        g.fill(hw - 1, -hh, hw, hh, border);
        ps.popPose();
    }

    /** Le point (mx, my) est-il dans l'emplacement ? */
    static boolean inSlot(float[] f, Armurerie.Part p, double mx, double my) {
        float k = f[2];
        double cx = f[0] + (p.x() + p.w() / 2.0) * k, cy = f[1] + (p.y() + p.h() / 2.0) * k;
        double a = Math.toRadians(-p.rot()), dx = mx - cx, dy = my - cy;
        double lx = dx * Math.cos(a) - dy * Math.sin(a), ly = dx * Math.sin(a) + dy * Math.cos(a);
        return Math.abs(lx) <= Math.max(3, p.w() * k / 2) && Math.abs(ly) <= Math.max(3, p.h() * k / 2);
    }

    static float[] slotCenter(float[] f, Armurerie.Part p) {
        return new float[]{f[0] + (p.x() + p.w() / 2F) * f[2], f[1] + (p.y() + p.h() / 2F) * f[2]};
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

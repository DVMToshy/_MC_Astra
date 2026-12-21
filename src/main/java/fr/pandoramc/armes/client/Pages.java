package fr.pandoramc.armes.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Armurerie.Craft;
import fr.pandoramc.armes.Armurerie.Part;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Pages des plans d'armes (livre de l'établi et plan ouvert en main) : papier, ingrédients, arme en 3D. */
final class Pages {
    static final int INK = 0xFF33281D, MUTED = 0xFF76664E, OK = 0xFF4A6A2A, BAD = 0xFF9B3A24, PAPER = 0xFFD8CAA4;
    /** Écriture claire sur la bâche ou le métal. */
    static final int CHALK = 0xFFEFE2C0, CHALK_BAD = 0xFFE8A07A, CHALK_OK = 0xFFB9D98A;

    private static final ResourceLocation PAPIER = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/armes/papier.png");
    private static final ResourceLocation F_HAND = ResourceLocation.fromNamespaceAndPath("pandoramc", "crayon"),
            F_HAND_BIG = ResourceLocation.fromNamespaceAndPath("pandoramc", "crayon_grand");

    /** Écrit à la main (crayon), pour le carnet, les plans et les notes. */
    static Component hand(String text) {
        return Component.literal(text).withStyle(st -> st.withFont(F_HAND));
    }

    static Component handBig(String text) {
        return Component.literal(text).withStyle(st -> st.withFont(F_HAND_BIG));
    }

    /** Coupe un texte écrit à la main pour qu'il tienne dans {@code max}. */
    static String fitHand(Font font, String text, int max) {
        if (font.width(hand(text)) <= max) return text;
        String t = text;
        while (t.length() > 1 && font.width(hand(t + "…")) > max) t = t.substring(0, t.length() - 1);
        return t + "…";
    }

    /** Morceau de ruban adhésif (gris, un peu transparent). */
    static void tape(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xC8A9A595);
        for (int i = x + 2; i < x + w; i += 4) g.fill(i, y, i + 1, y + h, 0x18000000);
        g.fill(x, y, x + w, y + 1, 0x30FFFFFF);
    }

    /** Petite note de papier scotchée (cartes du montage). */
    static void note(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 2, y + 3, x + w + 2, y + h + 3, 0x50000000);
        paper(g, x, y, w, h, 0);
        tape(g, x + 6, y - 4, 22, 8);
        tape(g, x + w - 28, y - 4, 22, 8);
    }

    /** Bouton en plaque de métal rouillée, texte peint. */
    static void plate(GuiGraphics g, Font font, String text, int x, int y, int w, int h, boolean hover, boolean primary, boolean enabled) {
        int bg = !enabled ? 0xFF3A3530 : primary ? (hover ? 0xFF8A5230 : 0xFF77442A) : (hover ? 0xFF54504A : 0xFF46423D);
        g.fill(x, y, x + w, y + h, 0xFF1E1B18);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, enabled ? 0x40FFFFFF : 0x14FFFFFF);
        g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, 0x40000000);
        // rivets
        int rv = enabled ? 0xFFB08A60 : 0xFF6A6258;
        g.fill(x + 3, y + 3, x + 4, y + 4, rv);
        g.fill(x + w - 4, y + 3, x + w - 3, y + 4, rv);
        g.fill(x + 3, y + h - 4, x + 4, y + h - 3, rv);
        g.fill(x + w - 4, y + h - 4, x + w - 3, y + h - 3, rv);
        Component c = Ui.modernBold(text);
        g.drawString(font, c, x + (w - font.width(c)) / 2, y + (h - 8) / 2, enabled ? CHALK : 0xFF7A7268, enabled);
    }

    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private Pages() {
    }

    static ItemStack icon(String id) {
        return ICONS.computeIfAbsent(id, k -> {
            ResourceLocation rl = ResourceLocation.tryParse(k);
            var item = rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
            return item == null ? new ItemStack(Items.BARRIER) : new ItemStack(item);
        });
    }

    /** Une feuille de papier jaunie et tachée (légèrement ombrée côté reliure si {@code spine} = -1 gauche / 1 droite). */
    static void paper(GuiGraphics g, int x, int y, int w, int h, int spine) {
        g.blit(PAPIER, x, y, w, h, 0, 0, 96, 128, 96, 128);
        for (int j = y + 18; j < y + h - 8; j += 12) g.fill(x + 8, j, x + w - 8, j + 1, 0x10000000);
        if (spine != 0) {
            int sx = spine < 0 ? x : x + w - 10;
            for (int k = 0; k < 10; k++) {
                int a = (int) (0x38 * (1 - k / 10F));
                int xx = spine < 0 ? sx + k : sx + 9 - k;
                g.fill(xx, y + 2, xx + 1, y + h - 2, a << 24);
            }
        }
    }

    static int count(Player player, String item) {
        int n = 0;
        var inv = player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && Armurerie.itemId(s).equals(item)) n += s.getCount();
        }
        return n;
    }

    /** Il manque combien de pièces (ingrédients) au joueur pour ce craft ? */
    static int missing(Player player, Craft c) {
        Map<String, Integer> need = new HashMap<>();
        for (Part p : c.parts()) need.merge(p.item(), 1, Integer::sum);
        int miss = 0;
        for (Map.Entry<String, Integer> e : need.entrySet()) miss += Math.max(0, e.getValue() - count(player, e.getKey()));
        return miss;
    }

    /**
     * Liste des ingrédients : une ligne par pièce de l'arme (nom de la pièce, item demandé, ✓ si on l'a).
     * Renvoie la hauteur utilisée. {@code player} null = pas de coche.
     */
    static int ingredients(GuiGraphics g, Font font, Craft c, Player player, int x, int y, int w, int maxRows, int scroll) {
        Map<String, Integer> left = new HashMap<>();
        if (player != null) for (Part p : c.parts()) left.putIfAbsent(p.item(), count(player, p.item()));
        int row = 0;
        for (int i = 0; i < c.parts().size(); i++) {
            Part p = c.parts().get(i);
            boolean ok = player == null || left.merge(p.item(), -1, Integer::sum) >= 0;
            if (i < scroll || row >= maxRows) continue;
            int yy = y + row * 15;
            ItemStack ic = icon(p.item());
            ArmurerieClient.item(g, ic, x, yy, 12);
            String line = p.nom() + " · " + ic.getHoverName().getString();
            g.drawString(font, hand(fitHand(font, line, w - 26)), x + 15, yy + 2, ok ? INK : BAD, false);
            if (player != null) g.drawString(font, hand(ok ? "✓" : "✗"), x + w - 8, yy + 2, ok ? OK : BAD, false);
            row++;
        }
        return row * 15;
    }

    /**
     * L'arme montée, en 3D (tournée de {@code yaw}/{@code pitch} autour de sa vue de profil). {@code alpha} &lt; 1 :
     * transparente (arme pas encore faite). Sans modèle TaCZ : l'item de l'arme.
     */
    static void gun(GuiGraphics g, Craft c, float cx, float cy, float maxW, float maxH, float yaw, float pitch, float alpha) {
        Object model = Tacz.loaded() ? TaczParts.modelFor(c.gun()) : null;
        Set<String> all = new HashSet<>();
        for (Part p : c.parts()) all.addAll(p.os());
        float[] b = model == null || all.isEmpty() ? null : TaczParts.boxOf(model, all, Set.of());
        if (b == null || b[3] - b[0] <= 0) {
            ArmurerieClient.renderGun(g, ArmurerieClient.gun(c.gun()), cx, cy, Math.min(maxW, maxH * 1.6F) * 0.9F, yaw + 90, pitch);
            return;
        }
        float k = Math.min(maxW / (b[3] - b[0]), maxH / (b[4] - b[1]));
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 150);
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        ps.scale(k, k, k);
        ps.translate(-(b[0] + b[3]) / 2, -(b[1] + b[4]) / 2, -(b[2] + b[5]) / 2);
        g.flush();
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        if (alpha < 1) TaczParts.draw(ps, g.bufferSource(), model, all, Set.of(), 0.55F, 0.6F, 0.68F, alpha);
        else TaczParts.draw(ps, g.bufferSource(), model, all, Set.of(), 1, 1, 1, 1);
        g.flush();
        ps.popPose();
    }

    static Player player() {
        return Minecraft.getInstance().player;
    }

    static String source(Craft c) {
        return switch (c.source()) {
            case "loot" -> "Plan trouvé";
            case "pnj" -> "Plan acheté";
            default -> "Plan de base";
        };
    }
}

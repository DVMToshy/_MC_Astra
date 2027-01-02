package fr.pandoramc.peche.client;

import java.util.List;

import fr.pandoramc.peche.Appat;
import fr.pandoramc.peche.Canne;
import fr.pandoramc.peche.CanneItem;
import fr.pandoramc.peche.Espece;
import fr.pandoramc.peche.Ligne;
import fr.pandoramc.peche.Peche;
import fr.pandoramc.station.client.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** À l'écran : élan du lancer, tension du fil et côté où tirer, puis la prise avec son poids. */
public final class PecheHud {
    private static final long DUREE = 5000;
    private static Peche.Pris prise;
    private static long quand = -DUREE;

    private PecheHud() {}

    public static void pris(Peche.Pris p) {
        prise = p;
        quand = Util.getMillis();
        if (p.record() > 0) Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(Peche.SON_RECORD.get(), p.record() == 3 ? 1.1F : 1, 0.5F));
    }

    @SubscribeEvent
    public static void onDessin(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.options.hideGui) return;
        GuiGraphics g = event.getGuiGraphics();
        float part = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        if (Util.getMillis() - quand < DUREE && prise != null) carte(mc, g, cx);
        if (Canne.de(p.getMainHandItem()) == null || mc.screen != null) return;
        Ligne l = Ligne.de(p);
        if (l == null) {
            if (!Ligne.mouline(p)) return;
            float e = CanneItem.elan(p.getTicksUsingItem());
            int w = 70, x = cx - w / 2, y = cy + 22;
            Ui.round(g, x - 2, y - 2, w + 4, 9, 4, 0x90101214);
            Ui.round(g, x, y, Math.max(4, (int) (w * e)), 5, 2, e >= 1 ? 0xFF7BD88F : 0xFFE4ECEA);
            Appat a = Appat.choisi(p);
            ItemStack s = new ItemStack(Peche.item(a == Appat.NU ? "hamecon" : a.item));
            g.renderFakeItem(s, x - 22, y - 6);
            return;
        }
        if (l.etat() != Ligne.Etat.COMBAT) return;
        // La tension : vert, on mouline ; jaune, attention ; rouge, le fil va casser.
        float t = l.tension();
        int w = 92, x = cx - w / 2, y = cy + 24;
        int c = t > 0.95F ? 0xFFFF4A3A : t > 0.75F ? 0xFFFFC83A : t < 0.08F ? 0xFF8FA0A8 : 0xFF7BD88F;
        if (t > 0.95F && (Util.getMillis() / 90) % 2 == 0) c = 0xFFFFFFFF;
        Ui.round(g, x - 3, y - 3, w + 6, 16, 5, 0x90101214);
        g.fill(x + (int) (w * 0.75F), y, x + w, y + 6, 0x30FFC83A);
        g.fill(x + (int) (w * 0.92F), y, x + w, y + 6, 0x50FF4A3A);
        Ui.round(g, x, y, Mth.clamp((int) (w * t / 1.05F), 3, w), 6, 2, c);
        // Ce qui reste de force au poisson.
        Ui.round(g, x, y + 8, w, 2, 1, 0x40FFFFFF);
        if (l.espece() != null) Ui.round(g, x, y + 8, Math.max(2, (int) (w * l.energie())), 2, 1, 0xFF6FB7E8);
        // Tourner la canne du côté opposé à sa fuite.
        if (l.fuite() != 0) {
            int s = -l.fuite(), bout = s < 0 ? x - 8 : x + w + 8;
            PecheRendu.Vue v = PecheRendu.vue(p);
            boolean bien = v != null && v.penche * s > 0.35F;
            int k = bien ? 0xFF7BD88F : 0xFFFFC83A, pulse = bien ? 0 : (int) (2 * Math.abs(Mth.sin((p.tickCount + part) * 0.35F)));
            for (int i = 0; i < 6; i++) g.fill(bout + s * (i + pulse), y + 5 - (6 - i), bout + s * (i + pulse) + 1, y + 5 + (6 - i), k);
        }
    }

    private static void carte(Minecraft mc, GuiGraphics g, int cx) {
        Espece e = Espece.de(prise.espece());
        if (e == null) return;
        float t = Util.getMillis() - quand, k = Math.min(1, t / 250F) * Math.min(1, (DUREE - t) / 400F);
        String mesure = Peche.poids(prise.grammes()) + " · " + Peche.longueur(prise.mm());
        String note = switch (prise.record()) {
            case 1 -> "Première prise";
            case 2 -> "Ton record";
            case 3 -> "Record du serveur";
            default -> "";
        };
        int w = Math.max(mc.font.width(e.nom), Math.max(mc.font.width(mesure), mc.font.width(note))) + 50, h = note.isEmpty() ? 34 : 45, x = cx - w / 2, y = (int) (12 - 60 * (1 - k) * (1 - k));
        Ui.round(g, x, y, w, h, 7, 0xC8181A1D);
        g.pose().pushPose();
        g.pose().translate(x + 7, y + h / 2F - 14, 0);
        g.pose().scale(1.75F, 1.75F, 1);
        g.renderFakeItem(new ItemStack(Peche.item(e.id())), 0, 0);
        g.pose().popPose();
        g.drawString(mc.font, e.nom, x + 42, y + 8, 0xFFFFFFFF, false);
        g.drawString(mc.font, mesure, x + 42, y + 19, 0xFFB8C4C2, false);
        if (!note.isEmpty()) g.drawString(mc.font, note, x + 42, y + 31, prise.record() == 3 ? 0xFFFFD23A : 0xFF7BD88F, false);
    }

    /** Poids, longueur et nom du pêcheur sous le nom du poisson. */
    @SubscribeEvent
    public static void onInfo(ItemTooltipEvent event) {
        Peche.Prise p = event.getItemStack().get(Peche.PRISE.get());
        if (p == null) return;
        List<Component> l = event.getToolTip();
        l.add(Math.min(1, l.size()), Component.literal(Peche.poids(p.grammes()) + " · " + Peche.longueur(p.mm())).withStyle(ChatFormatting.AQUA));
        if (!p.pecheur().isEmpty()) l.add(Math.min(2, l.size()), Component.literal("Pêché par " + p.pecheur()).withStyle(ChatFormatting.GRAY));
    }
}

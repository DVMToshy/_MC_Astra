package fr.pandoramc.carnet.client;

import java.util.List;

import fr.pandoramc.carnet.Carnet;
import fr.pandoramc.carnet.Recipes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** Petite notification en haut à droite (« Recette apprise ! … »), visible même dans l'inventaire. */
public class CarnetToast implements Toast {
    private static final int W = 190;
    private final Component title;
    private final List<FormattedCharSequence> lines;
    private final ItemStack icon;
    private final int color;

    public CarnetToast(Carnet.ToastPayload p) {
        Font font = Minecraft.getInstance().font;
        this.title = Component.literal(p.title());
        this.lines = font.split(Component.literal(p.text()), W - 38);
        ItemStack s = Recipes.stack(p.icon());
        this.icon = s.isEmpty() ? Recipes.stack("pandoramc:livre_de_recettes") : s;
        this.color = 0xFF000000 | p.color();
    }

    public static void show(Carnet.ToastPayload p) {
        Minecraft.getInstance().getToasts().addToast(new CarnetToast(p));
    }

    @Override
    public int width() {
        return W;
    }

    @Override
    public int height() {
        return 22 + 10 * Math.min(2, lines.size());
    }

    @Override
    public Visibility render(GuiGraphics g, ToastComponent toasts, long time) {
        Font font = toasts.getMinecraft().font;
        int h = height();
        g.fill(0, 0, W, h, 0xFF6B5A3A);
        g.fill(1, 1, W - 1, h - 1, 0xF2120E0A);
        if (!icon.isEmpty()) g.renderItem(icon, 8, (h - 16) / 2);
        g.drawString(font, title, 32, 6, color, false);
        for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), 32, 17 + i * 10, 0xFFE8E0CC, false);
        return time >= 4500L * toasts.getNotificationDisplayTimeMultiplier() ? Visibility.HIDE : Visibility.SHOW;
    }
}

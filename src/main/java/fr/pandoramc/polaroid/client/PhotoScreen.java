package fr.pandoramc.polaroid.client;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.polaroid.Polaroid;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;

/** Une photo instantanée tenue tout près : la carte et son image en grand. Un clic la baisse. */
public class PhotoScreen extends Screen {
    private final Polaroid.Photo photo;
    private final long ouverte = Util.getMillis();

    private PhotoScreen(Polaroid.Photo photo) {
        super(Component.literal("Photo instantanée"));
        this.photo = photo;
    }

    public static void ouvrir(Polaroid.Photo photo) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new PhotoScreen(photo));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.2F));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Pas de flou : on voit le monde derrière, un peu assombri. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x90000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        float t = Math.min(1, (Util.getMillis() - ouverte) / 180F);
        t = 1 - (1 - t) * (1 - t);
        // Mêmes proportions que le modèle : carte 5,6 x 6,8, image de 4,8 à 0,4 du haut et des côtés.
        int h = Math.min(height - 24, (width - 24) * 68 / 56), w = h * 56 / 68, x = (width - w) / 2, y = (height - h) / 2;
        g.pose().pushPose();
        g.pose().translate(width / 2F, height / 2F + (1 - t) * 40, 0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-1.5F - (1 - t) * 6));
        g.pose().translate(-width / 2F, -height / 2F, 0);
        g.fill(x + 2, y + 3, x + w + 2, y + h + 3, 0x60000000);
        g.fill(x, y, x + w, y + h, 0xFFE6DDC6);
        g.fill(x, y, x + w, y + 1, 0xFFF4EDDA);
        g.fill(x, y + h - 1, x + w, y + h, 0xFFB9AD90);
        int b = Math.round(w * 0.4F / 5.6F), c = w - 2 * b;
        // Papier vieilli : quelques taches, toujours les mêmes pour une même photo.
        java.util.Random r = new java.util.Random(photo.image().hashCode());
        for (int i = 0; i < 26; i++) {
            int s = 1 + r.nextInt(3), px = x + r.nextInt(w - 8), py = r.nextInt(4) == 0 ? y + r.nextInt(Math.max(1, b - 3)) : y + b + c + 2 + r.nextInt(Math.max(1, h - b - c - 8));
            g.fill(px, py, px + s * 2, py + s, 0x30A07C48);
        }
        g.fill(x + b - 1, y + b - 1, x + b + c + 1, y + b + c + 1, 0xFF9C9073);
        ResourceLocation image = Images.texture(photo.image());
        float k = image == null || minecraft.level == null ? 0 : photo.revelee(minecraft.level.getGameTime(), partialTick);
        g.fill(x + b, y + b, x + b + c, y + b + c, 0xFF2E2721);
        if (k > 0) {
            RenderSystem.enableBlend();
            g.setColor(0.35F + 0.65F * k, 0.3F + 0.7F * k, 0.25F + 0.75F * k, k);
            g.blit(image, x + b, y + b, c, c, 0, 0, 1, 1, 1, 1);
            g.setColor(1, 1, 1, 1);
        }
        if (!photo.auteur().isEmpty()) {
            Component nom = Ui.modern(photo.auteur());
            float k2 = Math.min(1.6F, (c - 8F) / Math.max(1, font.width(nom)));
            g.pose().pushPose();
            g.pose().translate(x + b + 4, y + b + c + (h - b - c) / 2F - 5 * k2, 0);
            g.pose().scale(k2, k2, 1);
            g.drawString(font, nom, 0, 0, 0xFF4A4034, false);
            g.pose().popPose();
        }
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double x, double y, int bouton) {
        onClose();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}

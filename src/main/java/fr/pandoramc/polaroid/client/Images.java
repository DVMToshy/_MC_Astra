package fr.pandoramc.polaroid.client;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.NativeImage;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.polaroid.Polaroid;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Les images des photos instantanées déjà reçues. Une image n'est demandée au serveur que quand on doit la dessiner. */
public final class Images {
    private static final int MAX = 200;
    private static final long REDEMANDER_MS = 1000;

    private static final class Image {
        @Nullable
        ResourceLocation texture;
        long demandee = -REDEMANDER_MS, vue;
        int essais;
    }

    /** De la moins récemment vue à la plus récente. */
    private static final Map<String, Image> IMAGES = new LinkedHashMap<>(16, 0.75F, true);

    private Images() {}

    /** La texture de cette image, ou null tant qu'elle n'est pas arrivée. */
    @Nullable
    public static ResourceLocation texture(String id) {
        if (id.isEmpty()) return null;
        Image i = IMAGES.computeIfAbsent(id, k -> new Image());
        long now = Util.getMillis();
        i.vue = now;
        // Au début le serveur est peut-être encore en train de l'enregistrer : on redemande, de moins en moins souvent.
        if (i.texture == null && now - i.demandee > REDEMANDER_MS * Math.max(1, i.essais) && Minecraft.getInstance().getConnection() != null) {
            i.demandee = now;
            i.essais = Math.min(i.essais + 1, 40);
            PacketDistributor.sendToServer(new Polaroid.DemandePayload(id));
        }
        return i.texture;
    }

    public static void recue(Polaroid.ImagePayload p) {
        if (p.jpeg().length == 0 || !IMAGES.containsKey(p.image())) return;
        Util.backgroundExecutor().execute(() -> {
            NativeImage image = null;
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(p.jpeg()));
                if (img != null && img.getWidth() == Polaroid.COTE && img.getHeight() == Polaroid.COTE) {
                    image = new NativeImage(Polaroid.COTE, Polaroid.COTE, false);
                    for (int y = 0; y < Polaroid.COTE; y++) for (int x = 0; x < Polaroid.COTE; x++) {
                        int c = img.getRGB(x, y);
                        image.setPixelRGBA(x, y, 0xFF000000 | (c & 255) << 16 | c & 0xFF00 | c >> 16 & 255);
                    }
                }
            } catch (Exception e) {
                PandoraMC.LOGGER.warn("PandoraMC : photo instantanée {} illisible", p.image(), e);
            }
            if (image == null) return;
            NativeImage prete = image;
            Minecraft.getInstance().execute(() -> {
                Image i = IMAGES.get(p.image());
                if (i == null || i.texture != null) {
                    prete.close();
                    return;
                }
                DynamicTexture t = new DynamicTexture(prete);
                t.setFilter(true, false);
                i.texture = Minecraft.getInstance().getTextureManager().register("pandoramc_polaroid", t);
                trier();
            });
        });
    }

    /** Oublie les images qu'on ne voit plus. */
    private static void trier() {
        long now = Util.getMillis();
        Iterator<Image> it = IMAGES.values().iterator();
        while (IMAGES.size() > MAX && it.hasNext()) {
            Image i = it.next();
            if (now - i.vue < 5000) return;
            if (i.texture != null) Minecraft.getInstance().getTextureManager().release(i.texture);
            it.remove();
        }
    }

    @SubscribeEvent
    public static void depart(ClientPlayerNetworkEvent.LoggingOut event) {
        for (Image i : IMAGES.values()) if (i.texture != null) Minecraft.getInstance().getTextureManager().release(i.texture);
        IMAGES.clear();
    }
}

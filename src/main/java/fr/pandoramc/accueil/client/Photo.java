package fr.pandoramc.accueil.client;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

import org.lwjgl.opengl.GL11;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/** Grande image JPEG envoyée à la carte graphique (Minecraft ne lit que le PNG, dix fois plus lourd ici). */
public final class Photo extends AbstractTexture {
    final int largeur, hauteur;

    /** Image décodée, hors de la mémoire de Java : à fermer. */
    public record Pixels(ByteBuffer octets, int largeur, int hauteur) implements AutoCloseable {
        /** Copie un morceau (depuis {@code u}, {@code v}) dans la texture active, en ({@code x}, {@code y}). */
        void envoyer(int x, int y, int u, int v, int w, int h) {
            GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, largeur);
            GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, u);
            GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, v);
            GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
            GlStateManager._texSubImage2D(GL11.GL_TEXTURE_2D, 0, x, y, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, MemoryUtil.memAddress(octets));
        }

        @Override
        public void close() {
            STBImage.stbi_image_free(octets);
        }
    }

    public Photo(Pixels image) {
        largeur = image.largeur;
        hauteur = image.hauteur;
        TextureUtil.prepareImage(getId(), largeur, hauteur);
        setFilter(true, false);
        image.envoyer(0, 0, 0, 0, largeur, hauteur);
    }

    public static Photo lire(ResourceLocation fichier) throws IOException {
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(fichier); Pixels image = decoder(in.readAllBytes())) {
            return new Photo(image);
        }
    }

    /** Peut être appelé depuis n'importe quel fil. */
    public static Pixels decoder(byte[] jpeg) throws IOException {
        ByteBuffer source = MemoryUtil.memAlloc(jpeg.length);
        try (MemoryStack pile = MemoryStack.stackPush()) {
            source.put(jpeg).flip();
            var w = pile.mallocInt(1);
            var h = pile.mallocInt(1);
            ByteBuffer pixels = STBImage.stbi_load_from_memory(source, w, h, pile.mallocInt(1), 4);
            if (pixels == null) throw new IOException("Image illisible : " + STBImage.stbi_failure_reason());
            return new Pixels(pixels, w.get(0), h.get(0));
        } finally {
            MemoryUtil.memFree(source);
        }
    }

    @Override
    public void load(ResourceManager manager) {
        // Déjà envoyée par le constructeur.
    }
}

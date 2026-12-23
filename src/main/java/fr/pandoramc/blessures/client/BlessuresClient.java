package fr.pandoramc.blessures.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.blessures.Garrots;
import fr.pandoramc.blessures.Soins;
import fr.pandoramc.content.Medical;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.lwjgl.opengl.GL11;

/**
 * Skins marqués : une copie du skin de chaque joueur blessé, avec ses marques peintes dessus. Elle sert partout où
 * le jeu dessine le joueur (corps, bras à la 1re personne, inventaire), et n'est refaite que si une marque change ;
 * le sang des plaies fraîches y coule.
 */
public final class BlessuresClient {
    /** Finesse minimum de l'image marquée : un skin classique (64) est agrandi pour des marques nettes. */
    private static final int RES = 256;

    /** Durée d'une image de l'animation du sang. */
    private static final long IMAGE_MS = 100;

    private static final class Entry {
        final ResourceLocation original;
        final List<Blessure> marques;
        final List<Garrots.Membre> membres;
        ResourceLocation texture;
        /** Pour animer le sang (null si rien ne saigne) : l'image à l'écran, les marques fixes et l'état affiché. */
        DynamicTexture image;
        int[] fixe, affiche;
        long instant;

        Entry(ResourceLocation original, List<Blessure> marques, List<Garrots.Membre> membres) {
            this.original = original;
            this.marques = marques;
            this.membres = membres;
        }
    }

    private static final Map<UUID, Entry> CACHE = new HashMap<>();
    private static final List<ResourceLocation> A_LIBERER = new ArrayList<>();
    private static int compteur = 0;

    private BlessuresClient() {}

    /** Le skin avec les blessures du joueur, ou null s'il n'en a pas. */
    public static PlayerSkin apply(UUID player, PlayerSkin skin) {
        if (skin == null || !RenderSystem.isOnRenderThread()) return null;
        List<Blessure> marques = Blessures.CLIENT.getOrDefault(player, List.of());
        List<Garrots.Membre> membres = Garrots.CLIENT.getOrDefault(player, List.of());
        Entry entry = CACHE.get(player);
        if (marques.isEmpty() && membres.isEmpty()) {
            if (entry != null) release(CACHE.remove(player));
            return null;
        }
        if (entry == null || entry.marques != marques || entry.membres != membres || !entry.original.equals(skin.texture())) {
            release(entry);
            entry = new Entry(skin.texture(), marques, membres);
            paint(entry, skin);
            CACHE.put(player, entry);
        }
        if (entry.texture == null) return null;
        saigner(entry, skin.model() == PlayerSkin.Model.SLIM);
        return new PlayerSkin(entry.texture, skin.textureUrl(), skin.capeTexture(), skin.elytraTexture(), skin.model(), skin.secure());
    }

    private static void release(Entry entry) {
        if (entry != null && entry.texture != null) A_LIBERER.add(entry.texture);
    }

    /** Les anciennes images partent entre deux images à l'écran : celle en cours peut encore les dessiner. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Goutte.tomber();
        if (A_LIBERER.isEmpty()) return;
        A_LIBERER.forEach(Minecraft.getInstance().getTextureManager()::release);
        A_LIBERER.clear();
    }

    /** Fait couler le sang : seuls les pixels qui changent sont réécrits, 10 fois par seconde au plus. */
    private static void saigner(Entry entry, boolean fin) {
        long instant = Util.getMillis() / IMAGE_MS;
        if (entry.image == null || entry.instant == instant) return;
        NativeImage pixels = entry.image.getPixels();
        if (pixels == null) return;
        entry.instant = instant;
        int res = pixels.getWidth();
        int[] argb = entry.fixe.clone();
        BlessurePeinture.saigner(argb, res, fin, entry.marques, instant % 36_000 * IMAGE_MS / 1000F, Soins.get().intensite());
        boolean change = false;
        for (int i = 0; i < argb.length; i++) {
            if (argb[i] == entry.affiche[i]) continue;
            pixels.setPixelRGBA(i % res, i / res, FastColor.ABGR32.fromArgb32(argb[i]));
            change = true;
        }
        entry.affiche = argb;
        if (change) entry.image.upload();
    }

    private static void paint(Entry entry, PlayerSkin skin) {
        try (NativeImage source = read(skin.texture())) {
            if (source == null) return;
            int size = source.getWidth();
            int res = Math.max(RES, size), k = res / size;
            int[] argb = new int[res * res];
            for (int y = 0; y < res; y++) {
                for (int x = 0; x < res; x++) argb[y * res + x] = FastColor.ABGR32.fromArgb32(source.getPixelRGBA(x / k, y / k));
            }
            BlessurePeinture.peindre(argb, res, skin.model() == PlayerSkin.Model.SLIM, entry.marques, entry.membres);
            NativeImage image = new NativeImage(res, res, false);
            for (int y = 0; y < res; y++) {
                for (int x = 0; x < res; x++) image.setPixelRGBA(x, y, FastColor.ABGR32.fromArgb32(argb[y * res + x]));
            }
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "blessures/" + compteur++);
            DynamicTexture texture = new DynamicTexture(image);
            Minecraft.getInstance().getTextureManager().register(id, texture);
            entry.texture = id;
            if (BlessurePeinture.saigne(entry.marques)) {
                entry.image = texture;
                entry.fixe = argb;
                entry.affiche = argb;
            }
        } catch (RuntimeException e) {
            PandoraMC.LOGGER.warn("PandoraMC : blessures impossibles à dessiner sur {} : {}", skin.texture(), e.toString());
        }
    }

    /** Copie de l'image d'un skin, relue depuis la carte graphique (Minecraft ne garde pas les skins des comptes). */
    private static NativeImage read(ResourceLocation id) {
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(id);
        texture.bind();
        int w = GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int h = GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        if (w != h || w < 64 || w % 64 != 0 || (w < RES && RES % w != 0)) return null;
        NativeImage image = new NativeImage(w, h, false);
        image.downloadTexture(0, false);
        return image;
    }

    /** Sous le nom d'un objet de soin : ce qu'il soigne. */
    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        Soins.Soin soin = Soins.de(event.getItemStack());
        if (soin != null) resume(soin).forEach(l -> event.getToolTip().add(Component.literal(l).withStyle(ChatFormatting.GREEN)));
    }

    /** Nom de chaque geste ({@link Soins#DESINFECTER}…), pour l'infobulle et le menu Médical. */
    public static final String[] GESTES = {"Désinfecte", "Extrait", "Recoud", "Panse", "Apaise", "Garrot", "Avaler", "Injecter", "Retire le pansement", "Soigne tout", "Pose l'attelle", "Injecte le sérum", "Antibiotique"};

    /** Effet d'un soin en quelques lignes, pour l'infobulle et le menu Médical. */
    public static List<String> resume(Soins.Soin soin) {
        List<String> lignes = new ArrayList<>();
        boolean blessures = !soin.medicament() && soin.types() != 0 && soin.marques() > 0;
        if (soin.acte() == Soins.GARROT) {
            lignes.add("Serre un bras ou une jambe : le sang s'arrête");
            Soins.Garrot g = Soins.get().garrot();
            if (g.actif()) lignes.add("À retirer avant " + g.attente() + " min, sinon le membre noircit");
            lignes.add("Retirer : accroupi, clic droit à main vide");
        } else if (soin.acte() == Soins.SERUM) {
            lignes.add("Soigne un bras ou une jambe noircis par un garrot");
        } else if (soin.acte() == Soins.ANTIBIOTIQUE) {
            lignes.add("Soigne les plaies infectées");
        } else if (blessures) {
            List<String> noms = new ArrayList<>();
            String[] tous = {"bleus", "coupures", "balles", "morsures", "fractures"};
            for (int t = 0; t < tous.length; t++) if (soin.type(t)) noms.add(tous[t]);
            String limite = soin.taille() == 1 ? " (légères)" : soin.taille() == 2 ? " (moyennes au plus)" : soin.taille() == 3 ? " (graves au plus)" : "";
            lignes.add(GESTES[soin.acte()] + " : " + String.join(", ", noms) + limite);
            if (soin.acte() == Soins.DESINFECTER && Soins.get().infection().actif()) lignes.add("Empêche la plaie de s'infecter");
        }
        if (soin.sang() && blessures && soin.acte() != Soins.GARROT) lignes.add("Arrête le saignement");
        if (soin.pv() > 0) lignes.add("Rend " + Medical.format(soin.pv() / 2D) + (soin.pv() > 2 ? " cœurs" : " cœur"));
        if (soin.tiers() && Soins.get().tiers() && !lignes.isEmpty()) lignes.add("Un autre joueur doit s'en servir");
        return lignes;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Blessures.CLIENT.clear();
        Garrots.CLIENT.clear();
        CACHE.values().forEach(BlessuresClient::release);
        CACHE.clear();
    }
}

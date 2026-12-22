package fr.pandoramc.station.client;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.station.CharacterLook;
import fr.pandoramc.station.MerchantSkins;
import fr.pandoramc.station.SkinBase;
import fr.pandoramc.station.SkinLibrary;
import fr.pandoramc.station.SkinPng;
import fr.pandoramc.station.StationNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Télécharge et garde en mémoire les skins des PNJ :
 * le skin d'un joueur Minecraft (via l'API de Mojang), une image 64×64 (ou HD) trouvée sur internet,
 * ou un skin dessiné dans le jeu (demandé au serveur).
 * Pendant le téléchargement (ou en cas d'erreur), le PNJ garde le skin de Steve.
 */
public final class SkinCache {
    private static final int MAX_BYTES = 1 << 20;

    private record Entry(ResourceLocation texture, Boolean slim, boolean failed) {}

    private static final Map<String, Entry> CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "PandoraMC skins");
        thread.setDaemon(true);
        return thread;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static int counter = 0;
    /** Choix du créateur de personnage retrouvés dans les skins « custom:… ». */
    private static final Map<String, CharacterLook> LOOKS = new ConcurrentHashMap<>();

    private SkinCache() {}

    /** Texture à utiliser pour cette source de skin (Steve tant qu'elle n'est pas prête). */
    public static ResourceLocation texture(String source, boolean slim) {
        if (MerchantSkins.kind(source) == MerchantSkins.Kind.PRESET) return MerchantSkins.presetTexture(source, slim);
        Entry entry = load(source);
        if (entry.texture() == null) return MerchantSkins.presetTexture("default:steve", false);
        return entry.texture();
    }

    /** Bras fins ? Pour un joueur, Minecraft le sait ; sinon c'est le réglage de l'admin. */
    public static boolean slim(String source, boolean slim) {
        if (MerchantSkins.kind(source) != MerchantSkins.Kind.PLAYER) return slim;
        Entry entry = load(source);
        if (entry.texture() == null) return false;
        return entry.slim() != null ? entry.slim() : slim;
    }

    /** « chargement », « erreur » ou null si prêt. */
    public static String status(String source) {
        if (MerchantSkins.kind(source) == MerchantSkins.Kind.PRESET) return null;
        Entry entry = load(source);
        if (entry.failed()) return "introuvable";
        return entry.texture() == null ? "chargement…" : null;
    }

    /** Oublie un skin raté, pour réessayer de le télécharger. */
    public static void retry(String source) {
        String key = key(source);
        Entry entry = CACHE.get(key);
        if (entry != null && entry.failed()) CACHE.remove(key);
    }

    private static String key(String source) {
        return MerchantSkins.kind(source) == MerchantSkins.Kind.PLAYER ? source.toLowerCase(Locale.ROOT) : source;
    }

    /** Entrée du cache ; lance le téléchargement la première fois (texture null = en cours). */
    private static Entry load(String source) {
        String key = key(source);
        Entry loading = new Entry(null, null, false);
        Entry entry = CACHE.putIfAbsent(key, loading);
        if (entry != null) return entry;
        if (MerchantSkins.kind(source) == MerchantSkins.Kind.CUSTOM) {
            // Skin dessiné dans le jeu : c'est le serveur qui le garde.
            if (Minecraft.getInstance().getConnection() != null) {
                PacketDistributor.sendToServer(new StationNetwork.SkinRequestPayload(source));
            } else {
                CACHE.put(key, new Entry(null, null, true));
            }
        } else {
            DOWNLOADS.execute(() -> download(key, source));
        }
        return loading;
    }

    /** Réponse du serveur : l'image d'un skin dessiné dans le jeu. */
    public static void receive(String id, byte[] png) {
        try {
            register(id, toModern(NativeImage.read(new ByteArrayInputStream(png))), null);
            rememberLook(id, png);
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : skin « {} » illisible : {}", id, e.toString());
            CACHE.put(id, new Entry(null, null, true));
        }
    }

    /** Le skin qu'on vient de dessiner : affiché tout de suite, sans attendre le serveur. */
    public static void put(String id, NativeImage image) {
        register(id, image, null);
    }

    /** Un skin fait dans le jeu, avec les choix du créateur s'il en contient. */
    public static void put(byte[] png, NativeImage image) {
        String id = SkinLibrary.idOf(png);
        register(id, image, null);
        rememberLook(id, png);
    }

    private static void rememberLook(String id, byte[] png) {
        CharacterLook look = SkinPng.look(png);
        if (look != null) LOOKS.put(id, look);
    }

    /** Copie des choix du créateur qui ont fait ce skin, ou null (autre skin, retouche à la main, ancien skin). */
    public static CharacterLook look(String source) {
        CharacterLook look = LOOKS.get(source);
        return look != null ? look.copy() : null;
    }

    /** Le skin du compte Minecraft du joueur (pas celui de son personnage), pour partir de lui dans le créateur. */
    public static CompletableFuture<SkinBase> accountSkin() {
        Minecraft mc = Minecraft.getInstance();
        return mc.getSkinManager().getOrLoad(mc.getGameProfile()).thenApplyAsync(skin -> {
            try (InputStream in = skin.textureUrl() != null ? new ByteArrayInputStream(bytes(skin.textureUrl()))
                    : mc.getResourceManager().open(skin.texture());
                    NativeImage image = toModern(NativeImage.read(in))) {
                int size = image.getWidth();
                int[] argb = new int[size * size];
                for (int i = 0; i < argb.length; i++) {
                    int c = image.getPixelRGBA(i % size, i / size);
                    argb[i] = (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF);
                }
                return SkinBase.of(argb, size, skin.model() == PlayerSkin.Model.SLIM);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, DOWNLOADS);
    }

    private static void register(String key, NativeImage image, Boolean slim) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "merchant_skin/" + counter++);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
        CACHE.put(key, new Entry(id, slim, false));
    }

    /** Copie modifiable du skin actuel (pour l'éditeur) ; null si l'image n'est pas disponible. */
    public static NativeImage copyPixels(String source, boolean slim) {
        try {
            ResourceLocation texture = texture(source, slim);
            if (Minecraft.getInstance().getTextureManager().getTexture(texture) instanceof DynamicTexture dynamic
                    && dynamic.getPixels() != null) {
                NativeImage pixels = dynamic.getPixels();
                NativeImage copy = new NativeImage(pixels.getWidth(), pixels.getHeight(), true);
                copy.copyFrom(pixels);
                return copy;
            }
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(texture)) {
                return toModern(NativeImage.read(in));
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static void download(String key, String source) {
        try {
            String url = source;
            Boolean slim = null;
            if (MerchantSkins.kind(source) == MerchantSkins.Kind.PLAYER) {
                JsonObject profile = json("https://api.mojang.com/users/profiles/minecraft/" + source);
                String id = profile.get("id").getAsString();
                JsonObject session = json("https://sessionserver.mojang.com/session/minecraft/profile/" + id);
                String encoded = session.getAsJsonArray("properties").get(0).getAsJsonObject().get("value").getAsString();
                JsonObject textures = JsonParser.parseString(new String(Base64.getDecoder().decode(encoded),
                        StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("textures");
                JsonObject skin = textures.getAsJsonObject("SKIN");
                url = skin.get("url").getAsString();
                slim = skin.has("metadata") && "slim".equals(
                        skin.getAsJsonObject("metadata").get("model").getAsString());
            }
            byte[] bytes = bytes(url);
            NativeImage image = toModern(NativeImage.read(new ByteArrayInputStream(bytes)));
            Boolean finalSlim = slim;
            Minecraft.getInstance().execute(() -> register(key, image, finalSlim));
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : skin « {} » impossible à charger : {}", source, e.toString());
            CACHE.put(key, new Entry(null, null, true));
        }
    }

    private static JsonObject json(String url) throws Exception {
        return JsonParser.parseString(new String(bytes(url), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static byte[] bytes(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "PandoraMC")
                .GET().build();
        HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) throw new IllegalStateException("HTTP " + response.statusCode());
        try (InputStream in = response.body()) {
            byte[] data = in.readNBytes(MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new IllegalStateException("image trop lourde");
            return data;
        }
    }

    /** Accepte les skins 64×64 et HD (128×128, 256×256…) et convertit les anciens skins 64×32. */
    private static NativeImage toModern(NativeImage image) {
        int size = image.getWidth();
        if (size == image.getHeight() && size % 64 == 0 && size <= 512) return image;
        if (image.getWidth() != 64 || image.getHeight() != 32) {
            int w = image.getWidth();
            int h = image.getHeight();
            image.close();
            throw new IllegalStateException("taille " + w + "×" + h + " (attendu : 64×64 ou 128×128)");
        }
        NativeImage modern = new NativeImage(64, 64, true);
        for (int x = 0; x < 64; x++) {
            for (int y = 0; y < 32; y++) modern.setPixelRGBA(x, y, image.getPixelRGBA(x, y));
        }
        // Jambe et bras gauches = copies de la jambe et du bras droits.
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                modern.setPixelRGBA(16 + x, 48 + y, image.getPixelRGBA(x, 16 + y));
                modern.setPixelRGBA(32 + x, 48 + y, image.getPixelRGBA(40 + x, 16 + y));
            }
        }
        image.close();
        return modern;
    }
}

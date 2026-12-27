package fr.pandoramc.cadre;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Cadres photo : les photos et les cadres disponibles (content/photos, content/cadres), et le tirage au hasard à la pose. */
public final class Cadres {
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CadreBlockEntity>> TYPE = BLOCK_ENTITIES.register("cadre",
            () -> BlockEntityType.Builder.of(CadreBlockEntity::new, BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    /** Tailles possibles : la plus grande remplit presque le bloc. */
    private static final float[] TAILLES = {0.62F, 0.72F, 0.82F, 0.91F, 1};

    /** Style des modèles qui portent un code sans être un cadre (post-it, note...) : le format est alors le support. */
    public static final String INDICE = "indice";
    private static final float[] TAILLES_INDICE = {0.84F, 0.92F, 1};

    /** Boîte d'un cadre en pixels, penchée de {@code angle} degrés autour de l'axe x qui passe par ({@code py}, {@code pz}). */
    public record Boite(double x1, double y1, double z1, double x2, double y2, double z2, double angle, double py, double pz) {}

    /** Ce qui est affiché. {@code photo} : « format/nom », ex. paysage/famille ; « format/ » : cadre vide. */
    public record Tirage(String photo, String style, float taille) {
        public String format() {
            return photo.substring(0, photo.indexOf('/'));
        }

        /** Le modèle de cadre à dessiner (content/cadres). */
        public String modele(boolean mur) {
            return style + "_" + format() + (mur ? "_mur" : "_pose");
        }

        public boolean vide() {
            return photo.endsWith("/");
        }

        /** Un post-it ou une note est posé un peu de travers (degrés) ; le même angle chez tous les joueurs. */
        public float penche() {
            return style.equals(INDICE) ? Math.floorMod(photo.hashCode() * 31 + Math.round(taille * 100) * 7, 13) - 6 : 0;
        }

        boolean existe() {
            return (vide() || PHOTOS.contains(photo)) && MODELES.containsKey(modele(true)) && MODELES.containsKey(modele(false));
        }
    }

    public static final List<String> PHOTOS = new ArrayList<>();
    public static final Map<String, List<Boite>> MODELES = new LinkedHashMap<>();
    /** Cadre posé avant le tirage au hasard, ou dont la photo a été retirée du mod. */
    public static final Tirage DEFAUT = new Tirage("paysage/famille", "recup", 1);

    static {
        try (InputStream in = ContentItems.class.getResourceAsStream("cadres.json")) {
            if (in != null) lire(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : cadres photo illisibles", e);
        }
    }

    /** Dernières photos et derniers cadres tirés sur ce serveur : on évite de les reprendre tout de suite. */
    private static final Deque<String> PHOTOS_RECENTES = new ArrayDeque<>(), STYLES_RECENTS = new ArrayDeque<>();
    private static final Map<String, Deque<String>> INDICES_RECENTS = new HashMap<>();

    private Cadres() {}

    private static void lire(JsonObject json) {
        for (Map.Entry<String, JsonElement> f : json.getAsJsonObject("photos").entrySet()) {
            for (JsonElement p : f.getValue().getAsJsonArray()) PHOTOS.add(f.getKey() + "/" + p.getAsString());
        }
        for (Map.Entry<String, JsonElement> m : json.getAsJsonObject("modeles").entrySet()) {
            List<Boite> boites = new ArrayList<>();
            for (JsonElement e : m.getValue().getAsJsonArray()) {
                JsonArray b = e.getAsJsonArray();
                boites.add(new Boite(b.get(0).getAsDouble(), b.get(1).getAsDouble(), b.get(2).getAsDouble(), b.get(3).getAsDouble(), b.get(4).getAsDouble(),
                        b.get(5).getAsDouble(), b.get(6).getAsDouble(), b.get(7).getAsDouble(), b.get(8).getAsDouble()));
            }
            MODELES.put(m.getKey(), boites);
        }
    }

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    public static void register(IEventBus modEventBus) {
        BLOCK_ENTITIES.register(modEventBus);
    }

    /** Ce que montre un cadre qui n'a rien de noté : le cadre d'origine, ou un cadre vide carré. */
    public static Tirage defaut(BlockState state) {
        if (!(state.getBlock() instanceof CadreBlock c)) return DEFAUT;
        if (c.vide() != null) return new Tirage("carre/", c.vide(), 1);
        if (c.indice() != null) for (String p : PHOTOS) if (p.startsWith(c.indice() + "/")) return new Tirage(p, INDICE, 1);
        return DEFAUT;
    }

    /** Cadre vide : la taille suivante, ou la forme suivante. */
    static Tirage suivant(Tirage t, boolean taille) {
        if (taille) {
            int i = 0;
            while (i < TAILLES.length && TAILLES[i] < t.taille() - 0.01F) i++;
            return new Tirage(t.photo(), t.style(), TAILLES[(i + 1) % TAILLES.length]);
        }
        return new Tirage(switch (t.format()) {
            case "carre" -> "paysage/";
            case "paysage" -> "portrait/";
            default -> "carre/";
        }, t.style(), t.taille());
    }

    /** Une photo, un cadre du même format et une taille, au hasard ; pour un indice (post-it...), une image de ce support et une taille. */
    static Tirage tirer(RandomSource hasard, @Nullable String indice) {
        if (PHOTOS.isEmpty() || MODELES.isEmpty()) return DEFAUT;
        if (indice != null) {
            List<String> images = PHOTOS.stream().filter(p -> p.startsWith(indice + "/")).toList();
            if (images.isEmpty()) return DEFAUT;
            String image = choisir(images, INDICES_RECENTS.computeIfAbsent(indice, i -> new ArrayDeque<>()), images.size() / 2, hasard);
            return new Tirage(image, INDICE, TAILLES_INDICE[hasard.nextInt(TAILLES_INDICE.length)]);
        }
        List<String> photos = PHOTOS.stream().filter(p -> !MODELES.containsKey(INDICE + "_" + p.substring(0, p.indexOf('/')) + "_mur")).toList();
        String photo = choisir(photos, PHOTOS_RECENTES, photos.size() / 2, hasard);
        String fin = "_" + photo.substring(0, photo.indexOf('/')) + "_mur";
        Set<String> styles = new HashSet<>();
        for (String m : MODELES.keySet()) if (m.endsWith(fin)) styles.add(m.substring(0, m.length() - fin.length()));
        if (styles.isEmpty()) return DEFAUT;
        return new Tirage(photo, choisir(styles.stream().sorted().toList(), STYLES_RECENTS, 2, hasard), TAILLES[hasard.nextInt(TAILLES.length)]);
    }

    private static String choisir(List<String> tous, Deque<String> recents, int memoire, RandomSource hasard) {
        List<String> libres = new ArrayList<>(tous);
        libres.removeAll(recents);
        if (libres.isEmpty()) libres = tous;
        String choix = libres.get(hasard.nextInt(libres.size()));
        recents.addLast(choix);
        while (recents.size() > memoire) recents.removeFirst();
        return choix;
    }
}

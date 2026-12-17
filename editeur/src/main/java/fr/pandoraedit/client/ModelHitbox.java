package fr.pandoraedit.client;

import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Calcule une hitbox à partir du modèle du bloc (fichiers du jeu, côté joueur) :
 *  1. le fichier "blockstates" dit quel modèle sert pour le bloc tourné vers le nord (et sa rotation) ;
 *  2. le modèle (ou son parent) liste des cubes ;
 *  3. on remplit une grille 16 x 16 x 16 avec ces cubes, puis on regroupe les pixels pleins en boîtes.
 * Résultat : boîtes en pixels (x1, y1, z1, x2, y2, z2), bloc tourné vers le nord.
 */
final class ModelHitbox {
    private ModelHitbox() {
    }

    /** Erreur lisible par le joueur. */
    static final class Failure extends Exception {
        Failure(String message) {
            super(message);
        }
    }

    static double[][] compute(BlockState state) throws Failure {
        if (state.hasProperty(BlockStateProperties.FACING)) {
            throw new Failure("Ce bloc peut se tourner vers le haut ou le bas : pas encore pris en charge.");
        }
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        JsonObject blockstate = read(ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "blockstates/" + id.getPath() + ".json"));
        if (blockstate == null || !blockstate.has("variants")) {
            throw new Failure("Modèle introuvable pour ce bloc (pas de fichier blockstates simple).");
        }
        JsonObject variant = null;
        for (Map.Entry<String, JsonElement> e : blockstate.getAsJsonObject("variants").entrySet()) {
            if (matches(state, e.getKey())) {
                JsonElement v = e.getValue();
                variant = v.isJsonArray() ? v.getAsJsonArray().get(0).getAsJsonObject() : v.getAsJsonObject();
                break;
            }
        }
        if (variant == null || !variant.has("model")) throw new Failure("Aucun modèle ne correspond à ce bloc.");
        if (variant.has("x") && variant.get("x").getAsInt() % 360 != 0) throw new Failure("Modèle tourné vers le haut ou le bas : pas encore pris en charge.");
        int turns = Math.floorMod(variant.has("y") ? variant.get("y").getAsInt() : 0, 360) / 90;

        JsonArray elements = null;
        // Blocs PandoraMC qui s'ouvrent (coffre-fort) : le modèle du bloc n'a pas la porte, celui de l'item a tout.
        if (id.getNamespace().equals("pandoramc") && turns == 0) {
            elements = elements(ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "item/" + id.getPath()));
        }
        if (elements == null || elements.isEmpty()) elements = elements(ResourceLocation.parse(variant.get("model").getAsString()));
        if (elements == null || elements.isEmpty()) throw new Failure("Le modèle de ce bloc n'a pas de cubes (modèle spécial) : impossible de calculer sa hitbox.");

        double[][] boxes = voxelize(elements);
        if (boxes.length == 0) throw new Failure("Le modèle ne touche pas le bloc : rien à calculer.");
        for (int t = 0; t < turns; t++) boxes = turn(boxes);
        return boxes;
    }

    /** "facing=north,open=false" : toutes les propriétés citées doivent correspondre. "" correspond à tout. */
    private static boolean matches(BlockState state, String key) {
        if (key.isEmpty() || key.equals("normal")) return true;
        for (String part : key.split(",")) {
            String[] kv = part.split("=", 2);
            if (kv.length != 2) return false;
            Property<?> prop = state.getBlock().getStateDefinition().getProperty(kv[0]);
            if (prop == null || !value(state, prop).equals(kv[1])) return false;
        }
        return true;
    }

    private static <T extends Comparable<T>> String value(BlockState state, Property<T> prop) {
        return prop.getName(state.getValue(prop));
    }

    /** Les cubes du modèle, en suivant les parents si besoin. */
    private static JsonArray elements(ResourceLocation model) throws Failure {
        for (int depth = 0; depth < 16 && model != null; depth++) {
            JsonObject json = read(ResourceLocation.fromNamespaceAndPath(model.getNamespace(), "models/" + model.getPath() + ".json"));
            if (json == null) return null;
            if (json.has("elements")) return json.getAsJsonArray("elements");
            model = json.has("parent") ? ResourceLocation.parse(json.get("parent").getAsString()) : null;
        }
        return null;
    }

    private static JsonObject read(ResourceLocation file) throws Failure {
        Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(file);
        if (res.isEmpty()) return null;
        try (Reader r = res.get().openAsReader()) {
            return JsonParser.parseReader(r).getAsJsonObject();
        } catch (Exception e) {
            throw new Failure("Fichier illisible : " + file);
        }
    }

    private static double[] vec(JsonArray a) {
        return new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    }

    static double[][] voxelize(JsonArray elements) {
        List<JsonObject> all = new ArrayList<>(), solid = new ArrayList<>();
        for (JsonElement e : elements) {
            JsonObject o = e.getAsJsonObject();
            all.add(o);
            // Les cubes sans ombrage (flammes, lueurs) sont décoratifs : on ne s'y cogne pas.
            if (!o.has("shade") || o.get("shade").getAsBoolean()) solid.add(o);
        }
        // x et z : de -16 à 32 px (ce qui dépasse sur les blocs voisins compte aussi), y : de 0 à 32 px.
        final int O = 16, N = 48, H = 32;
        boolean[][][] full = new boolean[N][H][N];
        for (JsonObject el : solid.isEmpty() ? all : solid) {
            double[] from = vec(el.getAsJsonArray("from")), to = vec(el.getAsJsonArray("to"));
            double[][] corners = new double[8][];
            for (int c = 0; c < 8; c++) {
                corners[c] = new double[] {(c & 1) != 0 ? to[0] : from[0], (c & 2) != 0 ? to[1] : from[1], (c & 4) != 0 ? to[2] : from[2]};
            }
            if (el.has("rotation")) {
                JsonObject rot = el.getAsJsonObject("rotation");
                int axis = switch (rot.get("axis").getAsString()) {
                    case "x" -> 0;
                    case "y" -> 1;
                    default -> 2;
                };
                double a = Math.toRadians(rot.get("angle").getAsDouble());
                double[] o = rot.has("origin") ? vec(rot.getAsJsonArray("origin")) : new double[] {8, 8, 8};
                int u = (axis + 1) % 3, v = (axis + 2) % 3;
                for (double[] p : corners) {
                    double du = p[u] - o[u], dv = p[v] - o[v];
                    p[u] = o[u] + du * Math.cos(a) - dv * Math.sin(a);
                    p[v] = o[v] + du * Math.sin(a) + dv * Math.cos(a);
                }
            }
            int[] lo = new int[3], hi = new int[3];
            boolean outside = false;
            for (int i = 0; i < 3; i++) {
                int off = i == 1 ? 0 : O, size = i == 1 ? H : N;
                double mn = Double.MAX_VALUE, mx = -Double.MAX_VALUE;
                for (double[] p : corners) {
                    mn = Math.min(mn, p[i] + off);
                    mx = Math.max(mx, p[i] + off);
                }
                if (mx <= 0 || mn >= size) outside = true;
                lo[i] = Math.max(0, (int) Math.floor(mn + 0.01));
                hi[i] = Math.min(size - 1, (int) Math.ceil(mx - 0.01) - 1);
                if (hi[i] < lo[i]) hi[i] = lo[i] = Math.max(0, Math.min(size - 1, (int) Math.floor(mn)));   // cube plat
            }
            if (outside) continue;
            // Pixel plein si un de ses 27 points de test est dans le cube (cube tourné : testé dans son propre repère,
            // pas sa boîte englobante qui déborde beaucoup à 45°). Un cube plat compte comme épais d'un demi-pixel.
            double[] f = new double[3], t = new double[3];
            for (int i = 0; i < 3; i++) {
                f[i] = Math.min(from[i], to[i]);
                t[i] = Math.max(from[i], to[i]);
                if (t[i] - f[i] < 0.5) {
                    double m = (f[i] + t[i]) / 2;
                    f[i] = m - 0.25;
                    t[i] = m + 0.25;
                }
            }
            int ax = -1;
            double ca = 1, sa = 0;
            double[] org = {0, 0, 0};
            if (el.has("rotation")) {
                JsonObject rot = el.getAsJsonObject("rotation");
                ax = switch (rot.get("axis").getAsString()) {
                    case "x" -> 0;
                    case "y" -> 1;
                    default -> 2;
                };
                double a = Math.toRadians(rot.get("angle").getAsDouble());
                ca = Math.cos(a);
                sa = Math.sin(a);
                org = rot.has("origin") ? vec(rot.getAsJsonArray("origin")) : new double[] {8, 8, 8};
            }
            double[] sample = {1 / 6d, 0.5, 5 / 6d};
            double[] p = new double[3];
            for (int x = lo[0]; x <= hi[0]; x++) for (int y = lo[1]; y <= hi[1]; y++) for (int z = lo[2]; z <= hi[2]; z++) {
                boolean hit = false;
                for (int i = 0; i < 27 && !hit; i++) {
                    p[0] = x - O + sample[i % 3];
                    p[1] = y + sample[(i / 3) % 3];
                    p[2] = z - O + sample[i / 9];
                    if (ax >= 0) {   // rotation inverse autour de l'origine du cube
                        int u = (ax + 1) % 3, v = (ax + 2) % 3;
                        double du = p[u] - org[u], dv = p[v] - org[v];
                        p[u] = org[u] + du * ca + dv * sa;
                        p[v] = org[v] - du * sa + dv * ca;
                    }
                    hit = p[0] >= f[0] - 0.01 && p[0] <= t[0] + 0.01 && p[1] >= f[1] - 0.01 && p[1] <= t[1] + 0.01
                            && p[2] >= f[2] - 0.01 && p[2] <= t[2] + 0.01;
                }
                if (hit) full[x][y][z] = true;
            }
        }
        // Regroupement : on étire chaque boîte en x, puis en z, puis en y.
        List<double[]> boxes = new ArrayList<>();
        for (int y = 0; y < H; y++) for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
            if (!full[x][y][z]) continue;
            int x2 = x;
            while (x2 + 1 < N && full[x2 + 1][y][z]) x2++;
            int z2 = z;
            while (z2 + 1 < N && row(full, x, x2, y, z2 + 1)) z2++;
            int y2 = y;
            while (y2 + 1 < H && layer(full, x, x2, y2 + 1, z, z2)) y2++;
            for (int a = x; a <= x2; a++) for (int b = y; b <= y2; b++) for (int c = z; c <= z2; c++) full[a][b][c] = false;
            boxes.add(new double[] {x - O, y, z - O, x2 + 1 - O, y2 + 1, z2 + 1 - O});
        }
        return boxes.toArray(new double[0][]);
    }

    private static boolean row(boolean[][][] f, int x1, int x2, int y, int z) {
        for (int x = x1; x <= x2; x++) if (!f[x][y][z]) return false;
        return true;
    }

    private static boolean layer(boolean[][][] f, int x1, int x2, int y, int z1, int z2) {
        for (int z = z1; z <= z2; z++) if (!row(f, x1, x2, y, z)) return false;
        return true;
    }

    /** Rotation du modèle de 90° (comme "y": 90 dans blockstates) : le nord devient l'est. */
    private static double[][] turn(double[][] boxes) {
        double[][] out = new double[boxes.length][];
        for (int i = 0; i < boxes.length; i++) {
            double[] b = boxes[i];
            out[i] = new double[] {16 - b[5], b[1], b[0], 16 - b[2], b[4], b[3]};
        }
        return out;
    }
}

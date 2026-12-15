package fr.pandoraedit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Hitbox personnalisée par TYPE de bloc (toutes les caisses en bois, par exemple), choisie dans l'éditeur K
 * à partir du modèle du bloc. Enregistrée avec le monde et envoyée à tous les joueurs.
 *
 * Les boîtes sont en pixels (0 à 16), bloc tourné vers le nord ; pour un bloc qui se tourne (facing),
 * la forme est tournée comme le bloc.
 */
public final class Hitboxes {
    private Hitboxes() {
    }

    /** Formes prêtes : [0] nord, [1] est, [2] sud, [3] ouest (identiques si le bloc ne se tourne pas). */
    record Entry(double[][] boxes, VoxelShape[] shapes) {
    }

    private static final Map<Block, Entry> MAP = new ConcurrentHashMap<>();
    private static volatile boolean any;

    /** Forme personnalisée de ce bloc (déjà tournée), ou null. */
    public static VoxelShape get(BlockState state) {
        if (!any) return null;
        Entry e = MAP.get(state.getBlock());
        if (e == null) return null;
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return e.shapes()[index(state.getValue(BlockStateProperties.HORIZONTAL_FACING))];
        }
        return e.shapes()[0];
    }

    public static boolean has(Block block) {
        return any && MAP.containsKey(block);
    }

    private static int index(Direction d) {
        return switch (d) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    /** Construit les 4 formes tournées à partir des boîtes vers le nord (en pixels). */
    public static VoxelShape[] shapes(double[][] boxes) {
        VoxelShape[] s = {Shapes.empty(), Shapes.empty(), Shapes.empty(), Shapes.empty()};
        for (double[] b : boxes) {
            double x1 = b[0], y1 = b[1], z1 = b[2], x2 = b[3], y2 = b[4], z2 = b[5];
            s[0] = Shapes.or(s[0], Block.box(x1, y1, z1, x2, y2, z2));
            s[1] = Shapes.or(s[1], Block.box(16 - z2, y1, x1, 16 - z1, y2, x2));
            s[2] = Shapes.or(s[2], Block.box(16 - x2, y1, 16 - z2, 16 - x1, y2, 16 - z1));
            s[3] = Shapes.or(s[3], Block.box(z1, y1, 16 - x2, z2, y2, 16 - x1));
        }
        for (int i = 0; i < 4; i++) s[i] = s[i].optimize();
        return s;
    }

    /** Forme pour cet état précis (aperçu dans l'éditeur). */
    public static VoxelShape preview(BlockState state, double[][] boxes) {
        VoxelShape[] s = shapes(boxes);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return s[index(state.getValue(BlockStateProperties.HORIZONTAL_FACING))];
        return s[0];
    }

    /** Applique (boxes non vide) ou retire (boxes vide) la hitbox d'un type de bloc, d'un côté (client ou serveur). */
    public static void put(Block block, double[][] boxes) {
        if (boxes == null || boxes.length == 0) {
            MAP.remove(block);
        } else {
            MAP.put(block, new Entry(boxes, shapes(boxes)));
            any = true;
        }
    }

    public static void clear() {
        MAP.clear();
    }

    public static Map<Block, double[][]> all() {
        Map<Block, double[][]> out = new java.util.HashMap<>();
        MAP.forEach((b, e) -> out.put(b, e.boxes()));
        return out;
    }

    // ---- Serveur : enregistrement avec le monde ----

    /** Copie enregistrée avec le monde (indépendante de MAP, que le client peut vider en se déconnectant). */
    static final class Data extends SavedData {
        static final String NAME = "pandoraedit_hitboxes";
        final Map<Block, double[][]> saved = new ConcurrentHashMap<>();

        static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            ListTag list = tag.getList("blocs", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                ResourceLocation id = ResourceLocation.tryParse(t.getString("bloc"));
                if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) continue;
                ListTag boxes = t.getList("boites", Tag.TAG_LIST);
                double[][] b = new double[boxes.size()][6];
                for (int j = 0; j < boxes.size(); j++) {
                    ListTag one = boxes.getList(j);
                    for (int k = 0; k < 6; k++) b[j][k] = one.getDouble(k);
                }
                if (b.length > 0) d.saved.put(BuiltInRegistries.BLOCK.get(id), b);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            saved.forEach((block, boxes) -> {
                CompoundTag t = new CompoundTag();
                t.putString("bloc", BuiltInRegistries.BLOCK.getKey(block).toString());
                ListTag bl = new ListTag();
                for (double[] b : boxes) {
                    ListTag one = new ListTag();
                    for (double v : b) one.add(net.minecraft.nbt.DoubleTag.valueOf(v));
                    bl.add(one);
                }
                t.put("boites", bl);
                list.add(t);
            });
            tag.put("blocs", list);
            return tag;
        }
    }

    private static SavedData.Factory<Data> factory() {
        return new SavedData.Factory<>(Data::new, Data::load, null);
    }

    private static Data data(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), Data.NAME);
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        clear();
        data(event.getServer()).saved.forEach(Hitboxes::put);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            EditNetwork.sendHitboxes(player, true, new java.util.HashMap<>(data(player.server).saved));
        }
    }

    /** Côté serveur : l'éditeur a validé une hitbox pour ce type de bloc (vide = revenir à l'ancienne). */
    static void apply(MinecraftServer server, Block block, double[][] boxes) {
        put(block, boxes);
        Data data = data(server);
        if (boxes == null || boxes.length == 0) data.saved.remove(block);
        else data.saved.put(block, boxes);
        data.setDirty();
        Map<Block, double[][]> one = new java.util.HashMap<>();
        one.put(block, boxes == null ? new double[0][] : boxes);
        for (net.minecraft.server.level.ServerPlayer p : server.getPlayerList().getPlayers()) {
            EditNetwork.sendHitboxes(p, false, one);
        }
    }

}

package fr.pandoraedit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Les décalages des blocs déplacés avec l'éditeur.
 *
 * Chaque chunk garde les siens (enregistrés avec le chunk). Pour que le jeu les retrouve très vite
 * (la hitbox est demandée des milliers de fois par seconde), les chunks chargés sont aussi rangés ici :
 * un "magasin" par dimension côté serveur, un seul côté client.
 * Un décalage retient le bloc concerné : si le bloc est remplacé, le décalage est ignoré puis effacé.
 */
public final class Offsets {
    private Offsets() {
    }

    /** Décalage d'un bloc, en blocs (1/16 = un pixel). */
    public record Offset(Block block, float x, float y, float z) {
        public Vec3 vec() {
            return new Vec3(x, y, z);
        }
    }

    /** Ce qui est enregistré dans le chunk : position du bloc + décalage. */
    private record Saved(long pos, Block block, float x, float y, float z) {
        static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Saved::pos),
                BuiltInRegistries.BLOCK.byNameCodec().fieldOf("block").forGetter(Saved::block),
                Codec.FLOAT.fieldOf("x").forGetter(Saved::x),
                Codec.FLOAT.fieldOf("y").forGetter(Saved::y),
                Codec.FLOAT.fieldOf("z").forGetter(Saved::z)).apply(i, Saved::new));
    }

    /** Les décalages d'un chunk (donnée attachée au chunk, enregistrée avec lui). */
    public static final class ChunkOffsets {
        final Map<Long, Offset> map = new ConcurrentHashMap<>();

        static final Codec<ChunkOffsets> CODEC = Saved.CODEC.listOf().xmap(list -> {
            ChunkOffsets c = new ChunkOffsets();
            for (Saved s : list) c.map.put(s.pos(), new Offset(s.block(), s.x(), s.y(), s.z()));
            return c;
        }, c -> {
            List<Saved> list = new ArrayList<>();
            c.map.forEach((pos, o) -> list.add(new Saved(pos, o.block(), o.x(), o.y(), o.z())));
            return list;
        });
    }

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, PandoraEdit.MODID);
    public static final java.util.function.Supplier<AttachmentType<ChunkOffsets>> DATA = ATTACHMENTS.register("decalages",
            () -> AttachmentType.builder(ChunkOffsets::new).serialize(ChunkOffsets.CODEC).build());

    /** Décalages des chunks chargés : clé = ChunkPos.toLong, puis BlockPos.asLong. */
    public static final class Store {
        final Map<Long, Map<Long, Offset>> chunks = new ConcurrentHashMap<>();

        public Offset get(BlockPos pos) {
            Map<Long, Offset> chunk = chunks.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
            return chunk == null ? null : chunk.get(pos.asLong());
        }

        public Map<Long, Offset> chunk(long chunkPos) {
            return chunks.get(chunkPos);
        }

        public void putChunk(long chunkPos, Map<Long, Offset> map) {
            chunks.put(chunkPos, map);
            any = true;
        }

        public void removeChunk(long chunkPos) {
            chunks.remove(chunkPos);
        }

        public void clear() {
            chunks.clear();
        }
    }

    /** Faux tant qu'aucun bloc n'a jamais été décalé : le jeu ne fait alors aucune recherche. */
    static volatile boolean any;
    private static final Map<ResourceKey<Level>, Store> SERVER = new ConcurrentHashMap<>();
    public static final Store CLIENT = new Store();
    /** Reconnaît la zone de chunk que le client prépare pour l'affichage (classe client uniquement). */
    public static volatile Predicate<BlockGetter> clientRegion = g -> false;

    /** Vrai dès qu'un bloc a été décalé (dans ce monde ou un autre depuis le lancement). */
    public static boolean anyMoved() {
        return any;
    }

    public static void markUsed() {
        any = true;
    }

    public static Store server(Level level) {
        return SERVER.computeIfAbsent(level.dimension(), k -> new Store());
    }

    /** Le magasin à utiliser pour ce "lecteur de blocs" (monde serveur, monde client, zone d'affichage). */
    private static Store storeFor(BlockGetter getter) {
        if (getter instanceof Level level) return level.isClientSide ? CLIENT : SERVER.get(level.dimension());
        if (clientRegion.test(getter)) return CLIENT;
        return null;
    }

    /** Décalage du bloc à cette position (null si aucun). */
    public static Vec3 offset(BlockGetter getter, BlockPos pos, BlockState state) {
        if (!any || getter == null || pos == null) return null;
        Store store = storeFor(getter);
        if (store == null) return null;
        Offset o = store.get(pos);
        if (o == null || o.block() != state.getBlock()) return null;
        return o.vec();
    }

    /** Vrai si le bloc à cette position est décalé. */
    public static boolean isMoved(BlockGetter getter, BlockPos pos) {
        if (!any || getter == null) return false;
        Store store = storeFor(getter);
        if (store == null) return false;
        Offset o = store.get(pos);
        return o != null && o.block() == getter.getBlockState(pos).getBlock();
    }

    // ---- Serveur : chargement des chunks, envoi aux joueurs, nettoyage ----

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk) || !chunk.hasData(DATA.get())) return;
        ChunkOffsets data = chunk.getData(DATA.get());
        if (!data.map.isEmpty()) server(level).putChunk(chunk.getPos().toLong(), data.map);
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        long key = event.getChunk().getPos().toLong();
        if (event.getLevel().isClientSide()) {
            CLIENT.removeChunk(key);
        } else if (event.getLevel() instanceof ServerLevel level) {
            Store store = SERVER.get(level.dimension());
            if (store != null) store.removeChunk(key);
        }
    }

    /** Quand un joueur reçoit un chunk, on lui envoie aussi ses décalages. */
    @SubscribeEvent
    public static void onChunkSent(ChunkWatchEvent.Sent event) {
        Store store = SERVER.get(event.getLevel().dimension());
        if (store == null) return;
        Map<Long, Offset> map = store.chunk(event.getPos().toLong());
        if (map == null || map.isEmpty()) return;
        EditNetwork.sendChunk(event.getPlayer(), event.getPos().toLong(), map);
    }

    /** Un bloc cassé perd son décalage (le prochain bloc posé là sera à sa place normale). */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Offset o = server(level).get(event.getPos());
            if (o != null) set(level, event.getPos(), null, 0, 0, 0);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SERVER.clear();
    }

    /** Change (ou efface si block == null ou décalage nul) le décalage d'un bloc, l'enregistre et prévient les joueurs. */
    public static void set(ServerLevel level, BlockPos pos, Block block, float x, float y, float z) {
        LevelChunk chunk = level.getChunkAt(pos);
        ChunkOffsets data = chunk.getData(DATA.get());
        long key = chunk.getPos().toLong();
        boolean remove = block == null || (x == 0 && y == 0 && z == 0);
        if (remove) {
            data.map.remove(pos.asLong());
        } else {
            data.map.put(pos.asLong(), new Offset(block, x, y, z));
        }
        Store store = server(level);
        if (store.chunk(key) != data.map) store.putChunk(key, data.map);
        chunk.setUnsaved(true);
        EditNetwork.sendUpdate(level, pos, remove ? null : new Offset(block, x, y, z));
    }
}

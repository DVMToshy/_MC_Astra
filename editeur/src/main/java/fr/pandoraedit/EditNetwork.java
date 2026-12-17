package fr.pandoraedit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Messages réseau de l'éditeur.
 * Facultatifs : un joueur sans PandoraEdit peut quand même se connecter (il voit les blocs à leur place normale).
 */
public final class EditNetwork {
    private EditNetwork() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraEdit.MODID, path);
    }

    /** Un bloc décalé (ou remis en place si remove). */
    public record Entry(long pos, Block block, float x, float y, float z) {
        static void write(FriendlyByteBuf buf, Entry e) {
            buf.writeLong(e.pos);
            buf.writeResourceLocation(BuiltInRegistries.BLOCK.getKey(e.block));
            buf.writeFloat(e.x);
            buf.writeFloat(e.y);
            buf.writeFloat(e.z);
        }

        static Entry read(FriendlyByteBuf buf) {
            return new Entry(buf.readLong(), BuiltInRegistries.BLOCK.get(buf.readResourceLocation()),
                    buf.readFloat(), buf.readFloat(), buf.readFloat());
        }
    }

    /** Serveur -> client : tous les décalages d'un chunk (envoyé avec le chunk). */
    public record ChunkPayload(long chunk, List<Entry> entries) implements CustomPacketPayload {
        public static final Type<ChunkPayload> TYPE = new Type<>(id("chunk"));
        public static final StreamCodec<FriendlyByteBuf, ChunkPayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeLong(p.chunk);
            buf.writeVarInt(p.entries.size());
            for (Entry e : p.entries) Entry.write(buf, e);
        }, buf -> {
            long chunk = buf.readLong();
            int n = buf.readVarInt();
            List<Entry> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(Entry.read(buf));
            return new ChunkPayload(chunk, list);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur -> client : un bloc vient d'être décalé ou remis en place. */
    public record UpdatePayload(boolean remove, Entry entry) implements CustomPacketPayload {
        public static final Type<UpdatePayload> TYPE = new Type<>(id("update"));
        public static final StreamCodec<FriendlyByteBuf, UpdatePayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeBoolean(p.remove);
            Entry.write(buf, p.entry);
        }, buf -> new UpdatePayload(buf.readBoolean(), Entry.read(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> serveur : l'éditeur demande ce décalage pour ce bloc (0, 0, 0 = remettre en place). */
    public record MovePayload(BlockPos pos, float x, float y, float z) implements CustomPacketPayload {
        public static final Type<MovePayload> TYPE = new Type<>(id("move"));
        public static final StreamCodec<FriendlyByteBuf, MovePayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeBlockPos(p.pos);
            buf.writeFloat(p.x);
            buf.writeFloat(p.y);
            buf.writeFloat(p.z);
        }, buf -> new MovePayload(buf.readBlockPos(), buf.readFloat(), buf.readFloat(), buf.readFloat()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur -> client : hitbox personnalisées par type de bloc (full = la liste complète, à la connexion). */
    public record HitboxesPayload(boolean full, Map<Block, double[][]> blocks) implements CustomPacketPayload {
        public static final Type<HitboxesPayload> TYPE = new Type<>(id("hitboxes"));
        public static final StreamCodec<FriendlyByteBuf, HitboxesPayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeBoolean(p.full);
            buf.writeVarInt(p.blocks.size());
            p.blocks.forEach((block, boxes) -> {
                buf.writeResourceLocation(BuiltInRegistries.BLOCK.getKey(block));
                writeBoxes(buf, boxes);
            });
        }, buf -> {
            boolean full = buf.readBoolean();
            int n = buf.readVarInt();
            Map<Block, double[][]> map = new java.util.HashMap<>();
            for (int i = 0; i < n; i++) {
                Block block = BuiltInRegistries.BLOCK.get(buf.readResourceLocation());
                map.put(block, readBoxes(buf));
            }
            return new HitboxesPayload(full, map);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> serveur : appliquer cette hitbox à tous les blocs de ce type (aucune boîte = revenir à l'ancienne). */
    public record SetHitboxPayload(Block block, double[][] boxes) implements CustomPacketPayload {
        public static final Type<SetHitboxPayload> TYPE = new Type<>(id("set_hitbox"));
        public static final StreamCodec<FriendlyByteBuf, SetHitboxPayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeResourceLocation(BuiltInRegistries.BLOCK.getKey(p.block));
            writeBoxes(buf, p.boxes);
        }, buf -> new SetHitboxPayload(BuiltInRegistries.BLOCK.get(buf.readResourceLocation()), readBoxes(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void writeBoxes(FriendlyByteBuf buf, double[][] boxes) {
        buf.writeVarInt(boxes.length);
        for (double[] b : boxes) for (int i = 0; i < 6; i++) buf.writeFloat((float) b[i]);
    }

    static double[][] readBoxes(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 512);
        double[][] boxes = new double[n][6];
        for (int j = 0; j < n; j++) for (int i = 0; i < 6; i++) boxes[j][i] = Math.max(-16, Math.min(32, buf.readFloat()));
        return boxes;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToClient(ChunkPayload.TYPE, ChunkPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientHooks.onChunk(p)));
        registrar.playToClient(UpdatePayload.TYPE, UpdatePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ClientHooks.onUpdate(p)));
        registrar.playToServer(MovePayload.TYPE, MovePayload.STREAM_CODEC, EditNetwork::handleMove);
        registrar.playToClient(HitboxesPayload.TYPE, HitboxesPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (p.full()) Hitboxes.clear();
            p.blocks().forEach(Hitboxes::put);
        }));
        registrar.playToServer(SetHitboxPayload.TYPE, SetHitboxPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player) || !canEdit(player)) return;
            if (p.block() == net.minecraft.world.level.block.Blocks.AIR) return;
            Hitboxes.apply(player.server, p.block(), p.boxes());
        }));
    }

    /**
     * Qui peut déplacer des blocs : les OP (niveau 2) sur un serveur, et toujours le joueur d'une partie solo
     * (même sans les triches). Côté client, on vérifie la même chose avec ce que le client sait.
     */
    public static boolean canEdit(net.minecraft.world.entity.player.Player player) {
        if (player.hasPermissions(2)) return true;
        if (player instanceof ServerPlayer sp) return sp.server.isSingleplayerOwner(sp.getGameProfile());
        return soloClient.getAsBoolean();
    }

    /** Vrai si le client joue en solo (branché par le client). */
    public static volatile java.util.function.BooleanSupplier soloClient = () -> false;

    private static void handleMove(MovePayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !canEdit(player)) return;
            ServerLevel level = player.serverLevel();
            BlockPos pos = p.pos();
            if (!level.isLoaded(pos) || player.distanceToSqr(Vec3.atCenterOf(pos)) > 64 * 64) return;
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) return;
            Offsets.set(level, pos, state.getBlock(), clamp(p.x()), clamp(p.y()), clamp(p.z()));
        });
    }

    private static float clamp(float v) {
        if (Float.isNaN(v)) return 0;
        // Arrondi au 1/256 de bloc pour éviter les petites erreurs de calcul.
        float r = Math.round(v * 256f) / 256f;
        return Math.max(-PandoraEdit.MAX_OFFSET, Math.min(PandoraEdit.MAX_OFFSET, r));
    }

    static void sendHitboxes(ServerPlayer player, boolean full, Map<Block, double[][]> blocks) {
        if (!player.connection.hasChannel(HitboxesPayload.TYPE)) return;
        if (!full && blocks.isEmpty()) return;
        player.connection.send(new HitboxesPayload(full, blocks));
    }

    static void sendChunk(ServerPlayer player, long chunk, Map<Long, Offsets.Offset> map) {
        if (!player.connection.hasChannel(ChunkPayload.TYPE)) return;
        List<Entry> list = new ArrayList<>();
        map.forEach((pos, o) -> list.add(new Entry(pos, o.block(), o.x(), o.y(), o.z())));
        player.connection.send(new ChunkPayload(chunk, list));
    }

    static void sendUpdate(ServerLevel level, BlockPos pos, Offsets.Offset offset) {
        Entry e = offset == null ? new Entry(pos.asLong(), level.getBlockState(pos).getBlock(), 0, 0, 0)
                : new Entry(pos.asLong(), offset.block(), offset.x(), offset.y(), offset.z());
        UpdatePayload payload = new UpdatePayload(offset == null, e);
        for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(new ChunkPos(pos), false)) {
            if (player.connection.hasChannel(UpdatePayload.TYPE)) player.connection.send(payload);
        }
    }

    /** Côté client : appelé seulement quand le message arrive chez un joueur (jamais sur un serveur dédié). */
    static final class ClientHooks {
        static void onChunk(ChunkPayload p) {
            java.util.Map<Long, Offsets.Offset> map = new java.util.concurrent.ConcurrentHashMap<>();
            for (Entry e : p.entries()) map.put(e.pos(), new Offsets.Offset(e.block(), e.x(), e.y(), e.z()));
            Offsets.CLIENT.putChunk(p.chunk(), map);
            for (Entry e : p.entries()) refresh.accept(BlockPos.of(e.pos()));
        }

        static void onUpdate(UpdatePayload p) {
            Entry e = p.entry();
            BlockPos pos = BlockPos.of(e.pos());
            long key = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
            Map<Long, Offsets.Offset> map = Offsets.CLIENT.chunk(key);
            if (p.remove()) {
                if (map != null) map.remove(e.pos());
            } else {
                if (map == null) {
                    map = new java.util.concurrent.ConcurrentHashMap<>();
                    Offsets.CLIENT.putChunk(key, map);
                }
                map.put(e.pos(), new Offsets.Offset(e.block(), e.x(), e.y(), e.z()));
            }
            refresh.accept(pos);
        }
    }

    /** Redessine un bloc et ses voisins (branché par le client). */
    public static volatile java.util.function.Consumer<BlockPos> refresh = pos -> {
    };
}

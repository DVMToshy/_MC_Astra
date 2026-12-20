package fr.pandoramc.carburant;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Remplir un jerrican vide à une source de carburant (draisine, cuve du dépôt) : le serveur ouvre le mini-jeu
 * chez le joueur (pompe à main ou vanne), le joueur renvoie s'il a réussi ; réussi = un jerrican vide de
 * son inventaire devient un jerrican plein et la réserve du bloc baisse de 20 L.
 * Réserves : SavedData "pandoramc_reserves", clé "dimension|position" -> litres + heure du jeu de la dernière mise à jour ;
 * elles remontent toutes seules (litres par heure réelle, "recharge" du bloc), sans tick.
 */
public final class Pompage {
    /** Litres dans un jerrican plein (même valeur que le générateur). */
    public static final int JERRICAN = fr.pandoramc.generateur.Carburant.JERRICAN;
    /** Mini-jeu : 0 = pompe à main (draisine), 1 = vanne (cuve). */
    public static final int POMPE = 0, VANNE = 1;
    private static final long TICKS_PER_HOUR = 72000;
    private static final long MAX_TICKS = 20 * 70;

    /** Côté client : ouvre l'écran du mini-jeu (branché par le client). */
    public static Consumer<Start> opener = p -> {};

    private record Pending(UUID player, long until) {}
    private static final Map<GlobalPos, Pending> PENDING = new HashMap<>();

    private Pompage() {}

    public record Start(BlockPos pos, int mode, int liters, int max) implements CustomPacketPayload {
        public static final Type<Start> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "carburant_pomper"));
        public static final StreamCodec<ByteBuf, Start> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Start::pos, ByteBufCodecs.VAR_INT, Start::mode, ByteBufCodecs.VAR_INT, Start::liters,
                ByteBufCodecs.VAR_INT, Start::max, Start::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Result(BlockPos pos, boolean ok) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "carburant_pomper_fin"));
        public static final StreamCodec<ByteBuf, Result> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Result::pos, ByteBufCodecs.BOOL, Result::ok, Result::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(Start.TYPE, Start.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p)));
        registrar.playToServer(Result.TYPE, Result.STREAM_CODEC, Pompage::handleResult);
    }

    private static ResourceLocation rl(String id) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id);
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(rl(id));
    }

    /** Case de l'inventaire qui contient un jerrican vide, ou -1. */
    private static int emptyCan(Inventory inv) {
        Item vide = item("jerrican_vide");
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(vide)) return i;
        return -1;
    }

    // ---- réserves ----

    static final class Reserves extends SavedData {
        private final Map<String, double[]> map = new HashMap<>();   // clé -> {litres, heure du jeu}

        static Reserves get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Reserves::new, Reserves::load, null), "pandoramc_reserves");
        }

        private static Reserves load(CompoundTag tag, HolderLookup.Provider registries) {
            Reserves r = new Reserves();
            for (String k : tag.getAllKeys()) {
                CompoundTag t = tag.getCompound(k);
                r.map.put(k, new double[] {t.getDouble("l"), t.getLong("t")});
            }
            return r;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            map.forEach((k, v) -> {
                CompoundTag t = new CompoundTag();
                t.putDouble("l", v[0]);
                t.putLong("t", (long) v[1]);
                tag.put(k, t);
            });
            return tag;
        }
    }

    private static String key(ServerLevel level, BlockPos pos) {
        return level.dimension().location() + "|" + pos.asLong();
    }

    /** Litres disponibles maintenant (la réserve remonte avec le temps ; un bloc jamais utilisé est plein). */
    static double level(ServerLevel level, BlockPos pos, FuelSourceBlock block) {
        Reserves r = Reserves.get(level.getServer());
        double[] v = r.map.get(key(level, pos));
        if (v == null) return block.reserveMax();
        long now = level.getGameTime();
        double l = v[0] + Math.max(0, now - (long) v[1]) * block.recharge() / TICKS_PER_HOUR;
        return Math.min(block.reserveMax(), l);
    }

    public static int liters(ServerLevel level, BlockPos pos, FuelSourceBlock block) {
        return (int) Math.floor(level(level, pos, block));
    }

    private static void set(ServerLevel level, BlockPos pos, double liters) {
        Reserves r = Reserves.get(level.getServer());
        r.map.put(key(level, pos), new double[] {liters, level.getGameTime()});
        r.setDirty();
    }

    static void forget(ServerLevel level, BlockPos pos) {
        Reserves r = Reserves.get(level.getServer());
        if (r.map.remove(key(level, pos)) != null) r.setDirty();
    }

    // ---- mini-jeu ----

    /** Vérifie le jerrican vide et la réserve, puis ouvre le mini-jeu chez le joueur. */
    static void start(ServerPlayer player, ServerLevel level, BlockPos pos, FuelSourceBlock block) {
        if (emptyCan(player.getInventory()) < 0) {
            player.displayClientMessage(Component.literal("Il te faut un jerrican vide dans ton inventaire."), true);
            return;
        }
        int l = liters(level, pos, block);
        if (l < JERRICAN) {
            int need = JERRICAN - l;
            int minutes = block.recharge() <= 0 ? -1 : (int) Math.ceil(need * 60 / block.recharge());
            player.displayClientMessage(Component.literal("Presque à sec : " + l + " L. "
                    + (minutes < 0 ? "Plus rien à tirer ici." : "Reviens dans " + (minutes >= 60 ? (minutes / 60) + " h " + (minutes % 60) + " min" : minutes + " min") + ".")), true);
            level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.5F, 1.6F);
            return;
        }
        GlobalPos k = GlobalPos.of(level.dimension(), pos.immutable());
        long now = level.getGameTime();
        Pending p = PENDING.get(k);
        if (p != null && now < p.until() && !p.player().equals(player.getUUID())) {
            player.displayClientMessage(Component.literal("Quelqu'un est déjà en train de remplir un jerrican ici."), true);
            return;
        }
        PENDING.put(k, new Pending(player.getUUID(), now + MAX_TICKS));
        PacketDistributor.sendToPlayer(player, new Start(pos.immutable(), block.hasHatch() ? POMPE : VANNE, l, block.reserveMax()));
    }

    private static void handleResult(Result payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ServerLevel level = player.serverLevel();
            BlockPos pos = payload.pos();
            Pending p = PENDING.remove(GlobalPos.of(level.dimension(), pos));
            if (p == null || !p.player().equals(player.getUUID()) || level.getGameTime() > p.until()) return;
            if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 100) return;
            if (!(level.getBlockState(pos).getBlock() instanceof FuelSourceBlock block)) return;
            if (!payload.ok()) {
                player.displayClientMessage(Component.literal("Raté : du gazole par terre, le jerrican est toujours vide."), true);
                // Un peu de gazole perdu.
                set(level, pos, Math.max(0, level(level, pos, block) - 3));
                return;
            }
            double l = level(level, pos, block);
            int slot = emptyCan(player.getInventory());
            if (l < JERRICAN || slot < 0) return;
            player.getInventory().getItem(slot).shrink(1);
            ItemStack full = new ItemStack(item("jerrican"));
            if (!player.getInventory().add(full)) player.drop(full, false);
            set(level, pos, l - JERRICAN);
            level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 0.8F, 0.7F);
            player.displayClientMessage(Component.literal("Jerrican rempli (" + JERRICAN + " L) · il reste " + (int) Math.floor(l - JERRICAN)
                    + " L ici."), true);
        });
    }
}

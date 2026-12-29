package fr.pandoramc.carburant;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.GiantPartBlock;
import fr.pandoramc.loot.Loot;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

/**
 * Remplir un jerrican vide à une source de carburant : les blocs, la quantité, l'outil, le temps de recharge
 * et le mini-jeu se règlent dans F6 › Systèmes › Loot › Carburant (Loot.Fuel ; par défaut la draisine et la cuve).
 * Le serveur ouvre le mini-jeu chez le joueur (pompe à main ou vanne, ou rien), le joueur renvoie s'il a réussi ;
 * réussi = un jerrican vide de son inventaire devient plein (même couleur) et la réserve du bloc baisse de 20 L.
 * Réserves : SavedData "pandoramc_reserves", clé "dimension|position" -> litres + heure du jeu de la dernière mise à jour ;
 * elles remontent toutes seules (une réserve vide est pleine au bout de "minutes"), sans tick.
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
        Loot.fuelDefaults = Pompage::defaults;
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

    /** Jerrican vide (rouge ou militaire) ? */
    public static boolean isEmptyCan(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return PandoraMC.MODID.equals(id.getNamespace()) && fr.pandoramc.generateur.Carburant.CANS.containsValue(id.getPath());
    }

    /** Le jerrican plein qui correspond à ce jerrican vide. */
    static ItemStack filled(ItemStack empty) {
        String path = BuiltInRegistries.ITEM.getKey(empty.getItem()).getPath();
        for (Map.Entry<String, String> e : fr.pandoramc.generateur.Carburant.CANS.entrySet())
            if (e.getValue().equals(path)) return new ItemStack(item(e.getKey()));
        return new ItemStack(item("jerrican"));
    }

    /** Case de l'inventaire qui contient un jerrican vide (celui en main d'abord), ou -1. */
    private static int emptyCan(Inventory inv) {
        if (isEmptyCan(inv.getSelected())) return inv.selected;
        for (int i = 0; i < inv.getContainerSize(); i++) if (isEmptyCan(inv.getItem(i))) return i;
        return -1;
    }

    // ---- règles (F6 › Loot › Carburant) ----

    /** Identifiant qui sert de clé au réglage : la draisine ouverte ou fermée partage celui de la fermée. */
    public static String ruleKey(Block block) {
        if (block instanceof FuelSourceBlock f && f.closedId() != null) return f.closedId().toString();
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    public static @Nullable Loot.Fuel rule(Block block) {
        return Loot.fuelFor(ruleKey(block));
    }

    /** Jerrican plein en main sur un stockage : on le verse dedans. */
    public static boolean canPour(ItemStack stack, Loot.Fuel rule) {
        return rule.stockage() && fr.pandoramc.generateur.Carburant.isFuel(stack);
    }

    /** Verse le jerrican plein tenu en main dans le stockage (+20 L), le jerrican ressort vide. */
    static void pour(ServerPlayer player, ServerLevel level, BlockPos pos, Loot.Fuel rule) {
        ItemStack hand = player.getMainHandItem();
        if (!canPour(hand, rule)) return;
        double l = level(level, pos, rule);
        if (l + JERRICAN > rule.litres()) {
            player.displayClientMessage(Component.literal("Plein : " + (int) Math.floor(l) + "/" + rule.litres() + " L"), true);
            return;
        }
        ItemStack empty = fr.pandoramc.generateur.Carburant.emptied(hand);
        hand.shrink(1);
        if (hand.isEmpty()) player.setItemInHand(InteractionHand.MAIN_HAND, empty);
        else if (!empty.isEmpty() && !player.getInventory().add(empty)) player.drop(empty, false);
        set(level, pos, l + JERRICAN);
        level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.8F, 0.7F);
        player.displayClientMessage(Component.literal("Versé · " + (int) Math.floor(l + JERRICAN) + "/" + rule.litres() + " L"), true);
    }

    /** Le bon objet en main pour ce réglage : la pompe à main, ou un jerrican vide. */
    public static boolean holdsTool(ItemStack stack, Loot.Fuel rule) {
        if ("pompe".equals(rule.outil())) return stack.is(item("pompe_main"));
        return isEmptyCan(stack);
    }

    private static double perHour(Loot.Fuel rule) {
        return rule.litres() * 60.0 / Math.max(1, rule.minutes());
    }

    /**
     * Clic droit avec l'outil sur un bloc à carburant qui n'est pas une draisine / cuve du mod (ceux-là gèrent
     * leur clic eux-mêmes) : un bloc du jeu ajouté dans F6. Passe avant la fouille (LootNetwork).
     */
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof GiantPartBlock) {
            pos = GiantPartBlock.main(state, pos);
            state = level.getBlockState(pos);
        }
        if (state.getBlock() instanceof FuelSourceBlock) return;
        Loot.Fuel rule = rule(state.getBlock());
        if (rule == null) return;
        boolean pour = canPour(event.getItemStack(), rule);
        if (!pour && !holdsTool(event.getItemStack(), rule)) {
            // Sans l'outil : on montre quand même ce qu'il y a dedans (et ce qu'il faut pour le prendre).
            // Pas en posant un bloc contre, pour ne pas gêner la construction.
            if (!(event.getItemStack().getItem() instanceof net.minecraft.world.item.BlockItem)
                    && event.getEntity() instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
                int l = liters(sl, pos, rule);
                String need = "pompe".equals(rule.outil()) ? "pompe à main + jerrican vide" : "jerrican vide en main";
                sp.displayClientMessage(Component.literal("Carburant : " + l + "/" + rule.litres() + " L"
                        + (l >= JERRICAN ? " · " + need : rule.stockage() ? " · verse-y un jerrican plein" : "")), true);
            }
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getEntity() instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
            if (pour) pour(sp, sl, pos.immutable(), rule);
            else start(sp, sl, pos.immutable(), rule);
        }
    }

    /** Ce clic sert à prendre du carburant (la fouille doit le laisser passer) ? */
    public static boolean isFuelClick(Player player, Level level, BlockPos pos, ItemStack stack) {
        Loot.Fuel rule = rule(level.getBlockState(pos).getBlock());
        return rule != null && (holdsTool(stack, rule) || canPour(stack, rule));
    }

    /** Réglages de base (avant tout enregistrement dans F6) : les draisines / cuves du mod avec les valeurs de leur JSON. */
    public static List<Loot.Fuel> defaults() {
        List<Loot.Fuel> list = new ArrayList<>();
        for (Block b : BuiltInRegistries.BLOCK) {
            if (!(b instanceof FuelSourceBlock f) || f.pickup() || f.isOpen()) continue;
            int minutes = f.recharge() <= 0 ? Loot.MAX_MINUTES : (int) Math.min(Loot.MAX_MINUTES, Math.round(f.reserveMax() * 60 / f.recharge()));
            list.add(new Loot.Fuel(ruleKey(b), Math.max(20, f.reserveMax()), Math.max(1, minutes), f.pumpTool() ? "pompe" : "jerrican",
                    f.hasHatch() ? "pompe" : "vanne", !f.hasHatch()));
        }
        return list;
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
    static double level(ServerLevel level, BlockPos pos, Loot.Fuel rule) {
        Reserves r = Reserves.get(level.getServer());
        double[] v = r.map.get(key(level, pos));
        // Jamais utilisé : une source est pleine, un stockage est vide.
        if (v == null) return rule.stockage() ? 0 : rule.litres();
        if (rule.stockage()) return Math.min(rule.litres(), v[0]);
        long now = level.getGameTime();
        double l = v[0] + Math.max(0, now - (long) v[1]) * perHour(rule) / TICKS_PER_HOUR;
        return Math.min(rule.litres(), l);
    }

    public static int liters(ServerLevel level, BlockPos pos, Loot.Fuel rule) {
        return (int) Math.floor(level(level, pos, rule));
    }

    private static void set(ServerLevel level, BlockPos pos, double liters) {
        Reserves r = Reserves.get(level.getServer());
        r.map.put(key(level, pos), new double[] {liters, level.getGameTime()});
        r.setDirty();
    }

    // ---- cuve reliée à un générateur par des tuyaux (voir generateur.Carburant) ----

    private static @Nullable Loot.Fuel ruleAt(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) ? rule(level.getBlockState(pos).getBlock()) : null;
    }

    /** Litres dans cette cuve (0 si elle n'est pas chargée ou retirée des réglages). */
    public static double contenu(ServerLevel level, BlockPos pos) {
        Loot.Fuel rule = ruleAt(level, pos);
        return rule == null ? 0 : level(level, pos, rule);
    }

    /** Ce que cette cuve peut contenir, en litres. */
    public static int capacite(ServerLevel level, BlockPos pos) {
        Loot.Fuel rule = ruleAt(level, pos);
        return rule == null ? 0 : rule.litres();
    }

    /** Prend au plus {@code litres} dans la cuve ; rend ce qui a été pris. */
    public static double puiser(ServerLevel level, BlockPos pos, double litres) {
        double l = contenu(level, pos), pris = Math.min(l, litres);
        if (pris > 0) set(level, pos, l - pris);
        return Math.max(0, pris);
    }

    /** Verse ces litres dans la cuve ; faux s'il n'y a pas la place. */
    public static boolean verser(ServerLevel level, BlockPos pos, double litres) {
        double l = contenu(level, pos);
        if (l + litres > capacite(level, pos)) return false;
        set(level, pos, l + litres);
        return true;
    }

    static void forget(ServerLevel level, BlockPos pos) {
        Reserves r = Reserves.get(level.getServer());
        if (r.map.remove(key(level, pos)) != null) r.setDirty();
    }

    // ---- mini-jeu ----

    /** Vérifie le jerrican vide et la réserve, puis ouvre le mini-jeu chez le joueur (ou remplit tout de suite). */
    static void start(ServerPlayer player, ServerLevel level, BlockPos pos, Loot.Fuel rule) {
        if (emptyCan(player.getInventory()) < 0) {
            player.displayClientMessage(Component.literal("Il te faut un jerrican vide"), true);
            return;
        }
        int l = liters(level, pos, rule);
        if (l < JERRICAN && rule.stockage()) {
            player.displayClientMessage(Component.literal("Vide : " + l + " L · verse-y des jerricans pleins"), true);
            level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.5F, 1.6F);
            return;
        }
        if (l < JERRICAN) {
            int need = JERRICAN - l;
            int minutes = (int) Math.ceil(need * 60 / perHour(rule));
            player.displayClientMessage(Component.literal("À sec : " + l + " L · reviens dans "
                    + (minutes >= 60 ? (minutes / 60) + " h " + (minutes % 60) : minutes + " min")), true);
            level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.5F, 1.6F);
            return;
        }
        GlobalPos k = GlobalPos.of(level.dimension(), pos.immutable());
        long now = level.getGameTime();
        Pending p = PENDING.get(k);
        if (p != null && now < p.until() && !p.player().equals(player.getUUID())) {
            player.displayClientMessage(Component.literal("Quelqu'un l'utilise déjà"), true);
            return;
        }
        if ("aucun".equals(rule.qte())) {
            fill(player, level, pos, rule);
            return;
        }
        PENDING.put(k, new Pending(player.getUUID(), now + MAX_TICKS));
        PacketDistributor.sendToPlayer(player, new Start(pos.immutable(), "pompe".equals(rule.qte()) ? POMPE : VANNE, l, rule.litres()));
    }

    private static void handleResult(Result payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ServerLevel level = player.serverLevel();
            BlockPos pos = payload.pos();
            Pending p = PENDING.remove(GlobalPos.of(level.dimension(), pos));
            if (p == null || !p.player().equals(player.getUUID()) || level.getGameTime() > p.until()) return;
            if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 100) return;
            Loot.Fuel rule = rule(level.getBlockState(pos).getBlock());
            if (rule == null) return;
            if (!payload.ok()) {
                player.displayClientMessage(Component.literal("Raté : gazole renversé"), true);
                // Un peu de gazole perdu.
                set(level, pos, Math.max(0, level(level, pos, rule) - 3));
                return;
            }
            fill(player, level, pos, rule);
        });
    }

    /** Un jerrican vide devient plein (même couleur), la réserve baisse de 20 L. */
    private static void fill(ServerPlayer player, ServerLevel level, BlockPos pos, Loot.Fuel rule) {
        double l = level(level, pos, rule);
        int slot = emptyCan(player.getInventory());
        if (l < JERRICAN || slot < 0) return;
        ItemStack can = player.getInventory().getItem(slot);
        ItemStack full = filled(can);
        // Déjà entamé avec un siphon : il ne prend que ce qui lui manque.
        double reste = l - (JERRICAN - JerricanItem.litres(can));
        can.shrink(1);
        if (!player.getInventory().add(full)) player.drop(full, false);
        set(level, pos, reste);
        level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 0.8F, 0.7F);
        player.displayClientMessage(Component.literal("Jerrican plein · reste " + (int) Math.floor(reste) + " L"), true);
    }
}

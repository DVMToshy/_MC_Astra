package fr.pandoramc.inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import fr.pandoramc.PandoraMC;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Envoie les cases d'équipement (gilet, collier...) de chaque joueur aux joueurs qui le voient,
 * pour dessiner ses accessoires de tenue chez tout le monde.
 */
public final class EquipSync {
    /** Côté client : id d'entité -> contenu de ses cases d'équipement. */
    public static final Map<Integer, List<ItemStack>> CLIENT = new ConcurrentHashMap<>();
    private static final Map<Player, List<ItemStack>> SENT = new WeakHashMap<>();

    public record Payload(int entity, List<ItemStack> stacks) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "equipement"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Payload::entity,
                ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list()), Payload::stacks,
                Payload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private EquipSync() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, EquipSync::handle);
    }

    private static void handle(Payload payload, IPayloadContext context) {
        context.enqueueWork(() -> CLIENT.put(payload.entity(), payload.stacks()));
    }

    private static List<ItemStack> snapshot(Player player) {
        ItemStackHandler handler = Equipment.handler(player);
        List<ItemStack> list = new ArrayList<>();
        for (int i = 0; i < handler.getSlots(); i++) list.add(handler.getStackInSlot(i).copy());
        return list;
    }

    private static boolean same(List<ItemStack> a, List<ItemStack> b) {
        if (a == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!ItemStack.matches(a.get(i), b.get(i))) return false;
        return true;
    }

    /** Toutes les demi-secondes : si l'équipement a changé, on prévient le joueur et ceux qui le voient. */
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 10 != 5) return;
        List<ItemStack> now = snapshot(player);
        if (same(SENT.get(player), now)) return;
        SENT.put(player, now);
        fr.pandoramc.outfit.Protection.actualiser(player);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Payload(player.getId(), now));
    }

    /** Le joueur qui réapparaît garde son numéro : sans ça, il passerait pour déjà à jour, sans l'armure de ses accessoires. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        SENT.remove(event.getEntity());
    }

    /** Un joueur en voit un autre : il reçoit son équipement. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof Player target && event.getEntity() instanceof ServerPlayer viewer) {
            PacketDistributor.sendToPlayer(viewer, new Payload(target.getId(), snapshot(target)));
        }
    }
}

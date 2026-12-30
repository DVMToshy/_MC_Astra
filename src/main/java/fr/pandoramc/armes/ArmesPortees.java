package fr.pandoramc.armes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.inventory.Equipment;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Les armes qu'un joueur a sur lui (barre rapide, rangée du dessous, seconde main), envoyées à ceux qui le voient :
 * Minecraft ne leur montre que l'objet en main. Celles rangées dans le sac restent cachées.
 * L'affichage (dos, ceinture, gestes) est fait par armes.client.PortClient.
 */
public final class ArmesPortees {
    /** Numéro de la seconde main dans {@link Arme#place()} ; les autres sont des cases de l'inventaire. */
    public static final int SECONDE_MAIN = Inventory.SLOT_OFFHAND;

    /** Une arme et la case où elle est. */
    public record Arme(int place, ItemStack stack) {
        static final StreamCodec<RegistryFriendlyByteBuf, Arme> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Arme::place, ItemStack.STREAM_CODEC, Arme::stack, Arme::new);
    }

    /** Les armes d'un joueur ; {@code main} = case de l'arme tenue dans la main principale, -1 s'il n'en tient pas. */
    public record Portees(List<Arme> armes, int main) {
        public static final Portees RIEN = new Portees(List.of(), -1);
    }

    /** Côté client : id d'entité -> armes des autres joueurs. */
    public static final Map<Integer, Portees> CLIENT = new ConcurrentHashMap<>();
    private static final Map<Player, Portees> ENVOYE = new WeakHashMap<>();

    public record Payload(int entity, List<Arme> armes, int main) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armes_portees"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Payload::entity,
                Arme.CODEC.apply(ByteBufCodecs.list()), Payload::armes,
                ByteBufCodecs.VAR_INT, Payload::main,
                Payload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private ArmesPortees() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, ArmesPortees::handle);
    }

    private static void handle(Payload payload, IPayloadContext context) {
        context.enqueueWork(() -> CLIENT.put(payload.entity(), new Portees(payload.armes(), payload.main())));
    }

    public static boolean estFeu(ItemStack stack) {
        return Tacz.loaded() && TaczGuns.isGun(stack);
    }

    public static boolean estArme(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Item item = stack.getItem();
        return item instanceof SwordItem || item instanceof AxeItem || item instanceof TridentItem || item instanceof MaceItem
                || item instanceof BowItem || item instanceof ArcItem || item instanceof ArbaleteItem || item instanceof CrossbowItem || estFeu(stack);
    }

    public static Portees lire(Player player) {
        Inventory inv = player.getInventory();
        List<Arme> armes = new ArrayList<>();
        int main = -1;
        for (int i = 0; i < Equipment.OPEN; i++) {
            ItemStack stack = inv.getItem(i);
            if (!estArme(stack)) continue;
            armes.add(new Arme(i, stack));
            if (i == inv.selected) main = i;
        }
        if (estArme(player.getOffhandItem())) armes.add(new Arme(SECONDE_MAIN, player.getOffhandItem()));
        return armes.isEmpty() ? Portees.RIEN : new Portees(armes, main);
    }

    /** Même arme à l'œil : une arme en main qui se vide de ses balles ou qui s'use ne change pas d'allure. */
    public static boolean pareille(ItemStack a, ItemStack b) {
        if (!ItemStack.isSameItem(a, b)) return false;
        return ItemStack.isSameItemSameComponents(a, b) || !estFeu(a) || TaczGuns.apparence(a).equals(TaczGuns.apparence(b));
    }

    private static boolean pareil(Portees a, Portees b) {
        if (a == null || a.main != b.main || a.armes.size() != b.armes.size()) return false;
        for (int i = 0; i < a.armes.size(); i++) {
            Arme x = a.armes.get(i), y = b.armes.get(i);
            if (x.place != y.place || !pareille(x.stack, y.stack)) return false;
        }
        return true;
    }

    private static boolean identique(Portees a, Portees b) {
        for (int i = 0; i < a.armes.size(); i++) if (!ItemStack.isSameItemSameComponents(a.armes.get(i).stack, b.armes.get(i).stack)) return false;
        return true;
    }

    private static Payload payload(Player player, Portees p) {
        return new Payload(player.getId(), p.armes, p.main);
    }

    /** Dès que ses armes changent, on prévient ceux qui voient le joueur ; lui-même lit son propre inventaire. */
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Portees p = lire(player);
        Portees avant = ENVOYE.get(player);
        boolean pareil = pareil(avant, p);
        if (pareil && identique(avant, p)) return;
        // Copies : les objets de l'inventaire changent sur place.
        p = new Portees(p.armes.stream().map(a -> new Arme(a.place, a.stack.copy())).toList(), p.main);
        ENVOYE.put(player, p);
        if (!pareil) PacketDistributor.sendToPlayersTrackingEntity(player, payload(player, p));
    }

    /** Un joueur en voit un autre : il reçoit ses armes. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof Player target && event.getEntity() instanceof ServerPlayer viewer) {
            PacketDistributor.sendToPlayer(viewer, payload(target, lire(target)));
        }
    }
}

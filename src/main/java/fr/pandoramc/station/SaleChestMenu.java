package fr.pandoramc.station;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.money.Money;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Coffre de vente d'un PNJ marchand de faction (Maj + clic droit, droit « coffre des PNJ » donné depuis le PC) :
 * un double coffre (54 cases). Tout ce qu'on y dépose est repéré comme vendable : la faction fixe un prix à l'unité
 * pour chaque type d'item et le PNJ le vend dans sa boutique. Les bénéfices des ventes arrivent dans ce coffre ;
 * on les retire en poche ou en banque.
 * Les cases du joueur ont les mêmes numéros que dans son inventaire RP, décalés de 45 (54-80 rangées et sac,
 * 81-89 barre rapide), comme le coffre-fort.
 */
public class SaleChestMenu extends BaseMenu {
    public static final int SIZE = 54;
    /** Frigo : 9 cases après le coffre (54-62) ; les cases du joueur commencent ensuite. */
    public static final int FRIDGE = MerchantNpc.FRIDGE_SIZE, PLAYER_START = SIZE + FRIDGE;
    public static final int ACTION_TAKE_CASH = 1, ACTION_TAKE_BANK = 2, ACTION_FRIDGE = 3;

    private final Container chest;
    private final Container fridge;
    /** Frigo allumé (0/1) et courant du générateur (0/1), synchronisés avec l'écran. */
    private final net.minecraft.world.inventory.ContainerData fridgeData;
    private final MerchantNpc npc; // null côté client

    // Côté client : état reçu du serveur.
    public long coffer = 0;
    public String faction = "";
    public final List<MerchantNpc.Lot> lots = new ArrayList<>();
    public final List<Long> prices = new ArrayList<>();
    /** Items demandés en troc pour chaque item repéré (liste vide = pas de troc). */
    public final List<List<ItemStack>> trocs = new ArrayList<>();
    /** Côté serveur : dernier état envoyé (pour ne renvoyer que les changements). */
    private String sent = "";

    /** Côté client : le contenu arrive du serveur. */
    public SaleChestMenu(int id, Inventory inventory) {
        this(id, inventory, new SimpleContainer(SIZE), new SimpleContainer(FRIDGE), null);
    }

    public SaleChestMenu(int id, Inventory inventory, MerchantNpc npc) {
        this(id, inventory, npc.reserve(), npc.fridge(), npc);
    }

    private SaleChestMenu(int id, Inventory inventory, Container chest, Container fridge, MerchantNpc npc) {
        super(StationRegistry.SALE_CHEST_MENU.get(), id);
        checkContainerSize(chest, SIZE);
        this.chest = chest;
        this.fridge = fridge;
        this.npc = npc;
        this.fridgeData = npc == null ? new net.minecraft.world.inventory.SimpleContainerData(2)
                : new net.minecraft.world.inventory.ContainerData() {
                    @Override
                    public int get(int index) {
                        return index == 0 ? (npc.fridgeOn() ? 1 : 0) : (npc.powered() ? 1 : 0);
                    }

                    @Override
                    public void set(int index, int value) {}

                    @Override
                    public int getCount() {
                        return 2;
                    }
                };
        this.viewer = npc != null && inventory.player instanceof ServerPlayer sp ? sp : null;
        chest.startOpen(inventory.player);
        for (int i = 0; i < SIZE; i++) addSlot(new Slot(chest, i, 0, 0));
        // Frigo : seulement des aliments, et seulement s'il est allumé (on peut toujours reprendre ce qu'il contient).
        for (int i = 0; i < FRIDGE; i++) addSlot(new Slot(fridge, i, 0, 0) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return fridgeOn() && MerchantNpc.isFood(stack);
            }
        });
        addDataSlots(fridgeData);
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
    }

    /** Maj + clic : du coffre vers l'inventaire, ou de l'inventaire vers le coffre. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < PLAYER_START) {
            if (!moveItemStackTo(stack, PLAYER_START, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            // Un aliment va d'abord au frigo s'il est allumé, le reste dans le coffre.
            boolean moved = fridgeOn() && MerchantNpc.isFood(stack) && moveItemStackTo(stack, SIZE, PLAYER_START, false);
            if (!stack.isEmpty() && !moveItemStackTo(stack, 0, SIZE, false) && !moved) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    /** Le frigo est allumé (côté client : valeur synchronisée). */
    public boolean fridgeOn() {
        return fridgeData.get(0) != 0;
    }

    /** Le générateur de la faction est allumé. */
    public boolean powered() {
        return fridgeData.get(1) != 0;
    }

    @Override
    public boolean stillValid(Player player) {
        return chest.stillValid(player) && (npc == null || !npc.config().base.isEmpty());
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        chest.stopOpen(player);
    }

    /** Côté serveur, à chaque tick : renvoie les articles repérés, leurs prix et les bénéfices s'ils ont changé. */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (npc != null) sendState(false);
    }

    private void sendState(boolean force) {
        ServerPlayer viewer = viewer();
        if (viewer == null) return;
        List<MerchantNpc.Lot> now = npc.lots();
        List<Long> nowPrices = new ArrayList<>();
        List<List<ItemStack>> nowTrocs = new ArrayList<>();
        StringBuilder sig = new StringBuilder().append(npc.coffer()).append('|').append(npc.config().baseName);
        for (MerchantNpc.Lot lot : now) {
            long p = npc.priceOf(lot.item());
            List<ItemStack> troc = npc.trocOf(lot.item());
            nowPrices.add(p);
            nowTrocs.add(troc);
            sig.append('|').append(lot.item().getItem()).append(lot.item().getComponents().hashCode())
                    .append('x').append(lot.count()).append('@').append(p);
            for (ItemStack t : troc) sig.append('+').append(t.getItem()).append(t.getComponents().hashCode()).append('x').append(t.getCount());
        }
        String signature = sig.toString();
        if (!force && signature.equals(sent)) return;
        sent = signature;
        PacketDistributor.sendToPlayer(viewer, new StatePayload(containerId, npc.coffer(), npc.config().baseName, now, nowPrices, nowTrocs));
    }

    /** Côté serveur : le joueur qui a ouvert ce coffre (pour lui envoyer l'état). */
    private final ServerPlayer viewer;

    private ServerPlayer viewer() {
        return viewer;
    }

    // --- Actions du joueur ---------------------------------------------------------------------

    void setOffer(ServerPlayer player, ItemStack item, long cents, List<ItemStack> troc) {
        if (npc == null || item.isEmpty() || cents < 0) return;
        npc.setOffer(item, cents, troc);
        MerchantNpc.Offer o = npc.offerOf(item);
        String name = item.getHoverName().getString();
        String what = o == null ? "retiré de la vente"
                : (o.price() > 0 ? Money.format(o.price()) + " l'unité" : "")
                + (o.price() > 0 && !o.troc().isEmpty() ? " ou " : "")
                + (o.troc().isEmpty() ? "" : "troc (" + o.troc().size() + (o.troc().size() > 1 ? " items)" : " item)"));
        player.displayClientMessage(Component.literal(name + " : " + what + "."), true);
        sendState(true);
    }

    void action(ServerPlayer player, int action) {
        if (npc == null) return;
        if (action == ACTION_TAKE_CASH || action == ACTION_TAKE_BANK) {
            boolean bank = action == ACTION_TAKE_BANK;
            long have = Money.get(player, bank);
            long taken = npc.takeCoffer(Money.MAX - have);
            if (taken <= 0) {
                player.displayClientMessage(Component.literal("Aucun bénéfice à retirer."), true);
                return;
            }
            Money.set(player, bank, have + taken);
            player.displayClientMessage(Component.literal(Money.format(taken) + (bank ? " versés sur ton compte en banque." : " mis en poche.")), true);
            sendState(true);
        } else if (action == ACTION_FRIDGE) {
            npc.toggleFridge();
            player.displayClientMessage(Component.literal(npc.fridgeOn()
                    ? (npc.powered() ? "Frigo allumé." : "Frigo allumé, mais le générateur de la faction est éteint.")
                    : "Frigo éteint."), true);
        }
    }

    // --- Réseau ----------------------------------------------------------------------------------

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    /** Serveur → client : bénéfices, faction, items repérés (avec quantité) et leur prix. */
    public record StatePayload(int containerId, long coffer, String faction, List<MerchantNpc.Lot> lots, List<Long> prices,
                               List<List<ItemStack>> trocs)
            implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(rl("coffre_vente_etat"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StatePayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.containerId());
                    buf.writeVarLong(p.coffer());
                    buf.writeUtf(p.faction(), 256);
                    buf.writeVarInt(p.lots().size());
                    for (int i = 0; i < p.lots().size(); i++) {
                        ItemStack.STREAM_CODEC.encode(buf, p.lots().get(i).item());
                        buf.writeVarInt(p.lots().get(i).count());
                        buf.writeVarLong(p.prices().get(i));
                        writeItems(buf, p.trocs().get(i));
                    }
                },
                buf -> {
                    int id = buf.readVarInt();
                    long coffer = buf.readVarLong();
                    String faction = buf.readUtf(256);
                    int n = buf.readVarInt();
                    List<MerchantNpc.Lot> lots = new ArrayList<>();
                    List<Long> prices = new ArrayList<>();
                    List<List<ItemStack>> trocs = new ArrayList<>();
                    for (int i = 0; i < n; i++) {
                        ItemStack item = ItemStack.STREAM_CODEC.decode(buf);
                        int count = buf.readVarInt();
                        lots.add(new MerchantNpc.Lot(item, count));
                        prices.add(buf.readVarLong());
                        trocs.add(readItems(buf));
                    }
                    return new StatePayload(id, coffer, faction, lots, prices, trocs);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : prix à l'unité et troc d'un type d'item (ni l'un ni l'autre = retiré de la vente). */
    public record PricePayload(int containerId, ItemStack item, long price, List<ItemStack> troc) implements CustomPacketPayload {
        public static final Type<PricePayload> TYPE = new Type<>(rl("coffre_vente_prix"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PricePayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.containerId());
                    ItemStack.STREAM_CODEC.encode(buf, p.item());
                    buf.writeVarLong(p.price());
                    writeItems(buf, p.troc());
                },
                buf -> new PricePayload(buf.readVarInt(), ItemStack.STREAM_CODEC.decode(buf), buf.readVarLong(), readItems(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : bouton (retirer les bénéfices en poche ou en banque). */
    public record ActionPayload(int containerId, int action) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(rl("coffre_vente_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.containerId());
                    buf.writeVarInt(p.action());
                },
                buf -> new ActionPayload(buf.readVarInt(), buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void writeItems(RegistryFriendlyByteBuf buf, List<ItemStack> items) {
        int n = Math.min(items.size(), MerchantNpc.MAX_TROC);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) ItemStack.STREAM_CODEC.encode(buf, items.get(i));
    }

    private static List<ItemStack> readItems(RegistryFriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), MerchantNpc.MAX_TROC);
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < n; i++) items.add(ItemStack.STREAM_CODEC.decode(buf));
        return items;
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC, SaleChestMenu::handleState);
        registrar.playToServer(PricePayload.TYPE, PricePayload.STREAM_CODEC, SaleChestMenu::handlePrice);
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, SaleChestMenu::handleAction);
    }

    private static void handleState(StatePayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof SaleChestMenu menu && menu.containerId == p.containerId()) {
                menu.coffer = p.coffer();
                menu.faction = p.faction();
                menu.lots.clear();
                menu.lots.addAll(p.lots());
                menu.prices.clear();
                menu.prices.addAll(p.prices());
                menu.trocs.clear();
                menu.trocs.addAll(p.trocs());
            }
        });
    }

    private static void handlePrice(PricePayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof SaleChestMenu menu
                    && menu.containerId == p.containerId() && menu.stillValid(player)) {
                menu.setOffer(player, p.item(), p.price(), p.troc());
            }
        });
    }

    private static void handleAction(ActionPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof SaleChestMenu menu
                    && menu.containerId == p.containerId() && menu.stillValid(player)) {
                menu.action(player, p.action());
            }
        });
    }
}

package fr.pandoramc.inventory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Inventaire RP du joueur.
 *
 * - Il ne garde que 2 rangées : la barre rapide (cases 0 à 8) et une rangée (9 à 17).
 * - Le sac équipé débloque des places en plus (cases 18 à 25 de l'inventaire Minecraft, 8 au maximum).
 *   Quand on retire le sac, ce qu'il y a dans ces places part avec lui, gardé dans l'item : il le garde dans
 *   un coffre, par terre ou sur un autre joueur, et le rend à celui qui le porte.
 * - Certains équipements ouvrent aussi 1 ou 2 emplacements réservés à une sorte d'items (voir {@link Reserve}) :
 *   cases 26-27 pour le sac, 28-29 pour le collier, 30-31 pour le gilet. Leur contenu part aussi avec l'équipement.
 *   Les autres cases (32 à 35, et tout ce que rien n'ouvre) restent fermées : rien ne peut y aller (voir les mixins).
 * - 5 cases d'équipement en plus de l'armure : cagoule, collier, gilet pare-balles, sac et montre.
 *   Elles sont gardées sur le joueur (attachement) et ajoutées au menu d'inventaire.
 *
 * Un item va dans une de ces cases si son fichier content/items/<id>.json a "equipement"
 * (et "places" pour un sac).
 */
public final class Equipment {
    /** Les 5 nouvelles cases, dans l'ordre de l'écran (colonne de droite). */
    public enum Kind {
        CAGOULE("cagoule", "Cagoule"),
        COLLIER("collier", "Collier"),
        GILET("gilet", "Gilet pare-balles"),
        SAC("sac", "Sac"),
        MONTRE("montre", "Montre");

        public final String id;
        public final String label;

        Kind(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public static Kind byId(String id) {
            for (Kind kind : values()) if (kind.id.equals(id)) return kind;
            return null;
        }
    }

    /** Cases toujours ouvertes : barre rapide + 1 rangée. */
    public static final int OPEN = 18;
    /** Première case débloquée par un sac, et nombre maximal de places d'un sac. */
    public static final int BAG_START = 18;
    public static final int BAG_MAX = 8;
    /** Première case des emplacements réservés : 2 pour chacun de ces équipements, dans cet ordre. */
    public static final int RESERVE_START = BAG_START + BAG_MAX;
    private static final List<Kind> RESERVE_KINDS = List.of(Kind.SAC, Kind.COLLIER, Kind.GILET);
    public static final int RESERVE_END = RESERVE_START + RESERVE_KINDS.size() * Reserve.MAX;
    /** Un sac donne au moins 2 places ; 0 pour un objet porté dans le dos sans rangement (bouclier...). */
    public static final int BAG_MIN = 2;
    /** Taille de la partie « sac » de l'inventaire Minecraft (36 cases). */
    private static final int MAIN = 36;

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    public static final Supplier<AttachmentType<ItemStackHandler>> EQUIPMENT = ATTACHMENTS.register("equipement",
            () -> AttachmentType.serializable(() -> new ItemStackHandler(Kind.values().length)).copyOnDeath().build());

    private static final Map<String, Kind> KINDS = new HashMap<>();
    private static final Map<String, Integer> PLACES = new HashMap<>();
    private static final Map<String, Reserve> RESERVES = new HashMap<>();

    private Equipment() {}

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
    }

    /** Appelé par ContentItems pour chaque item qui a "equipement" dans son fichier. */
    public static void declare(String itemId, String kind, int places) {
        Kind k = Kind.byId(kind);
        if (k == null) return;
        KINDS.put(itemId, k);
        if (k == Kind.SAC) PLACES.put(itemId, clampPlaces(places));
    }

    /** Donne à un équipement (sac, collier ou gilet) des emplacements réservés. */
    public static void declareReserve(String itemId, String type, int places) {
        Reserve.Type t = Reserve.Type.byId(type);
        if (t != null && places > 0) RESERVES.put(itemId, new Reserve(t, Math.min(places, Reserve.MAX)));
    }

    /** Nombre de places permis pour un sac : 0, ou de 2 à 8. */
    public static int clampPlaces(int places) {
        return places <= 0 ? 0 : Math.clamp(places, BAG_MIN, BAG_MAX);
    }

    /** Change (ou retire, avec un type inconnu ou vide) la case d'un item pendant la partie. */
    public static void set(String itemId, String kind, int places) {
        KINDS.remove(itemId);
        PLACES.remove(itemId);
        declare(itemId, kind, places);
    }

    /** Case d'équipement où va cet item, ou null. */
    public static Kind kindOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!PandoraMC.MODID.equals(key.getNamespace())) return null;
        return KINDS.get(key.getPath());
    }

    /** Places données par ce sac (0 si ce n'est pas un sac). */
    public static int places(ItemStack stack) {
        if (kindOf(stack) != Kind.SAC) return 0;
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return PLACES.getOrDefault(key.getPath(), 0);
    }

    /** Emplacements réservés de cet équipement, ou null. */
    public static Reserve reserve(ItemStack stack) {
        Kind kind = kindOf(stack);
        if (kind == null || !RESERVE_KINDS.contains(kind)) return null;
        return RESERVES.get(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
    }

    /** La case {@code index} fait-elle partie des emplacements réservés (ouverts ou non) ? */
    public static boolean isReserve(int index) {
        return index >= RESERVE_START && index < RESERVE_END;
    }

    /** Ce qui peut aller dans la case réservée {@code index}, ou null si elle est fermée. */
    public static Reserve.Type reserveType(Player player, int index) {
        if (!isReserve(index)) return null;
        Kind kind = RESERVE_KINDS.get((index - RESERVE_START) / Reserve.MAX);
        Reserve reserve = reserve(handler(player).getStackInSlot(kind.ordinal()));
        return reserve != null && (index - RESERVE_START) % Reserve.MAX < reserve.places() ? reserve.type() : null;
    }

    /** Cases de l'inventaire ouvertes par cet équipement quand on le porte : places du sac, puis emplacements réservés. */
    static List<Integer> slots(ItemStack gear) {
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < places(gear); i++) slots.add(BAG_START + i);
        Reserve reserve = reserve(gear);
        if (reserve != null) {
            int first = RESERVE_START + RESERVE_KINDS.indexOf(kindOf(gear)) * Reserve.MAX;
            for (int i = 0; i < reserve.places(); i++) slots.add(first + i);
        }
        return slots;
    }

    /** Cet équipement peut-il contenir des objets ? */
    public static boolean storage(ItemStack gear) {
        return places(gear) > 0 || reserve(gear) != null;
    }

    public static ItemStackHandler handler(Player player) {
        return player.getData(EQUIPMENT);
    }

    /** Places débloquées par le sac porté. */
    public static int bagPlaces(Player player) {
        return places(handler(player).getStackInSlot(Kind.SAC.ordinal()));
    }

    /** La case {@code index} de l'inventaire Minecraft est-elle fermée pour ce joueur ? */
    public static boolean locked(Player player, int index) {
        if (index < OPEN || index >= MAIN) return false;
        if (index >= RESERVE_START) return reserveType(player, index) == null;
        return index >= BAG_START + bagPlaces(player);
    }

    /** Refus de poser {@code stack} dans la case {@code index} : case fermée ou réservée à autre chose, sac rempli, ou sac (ou boîte) dans un sac. */
    public static boolean refuses(Player player, int index, ItemStack stack) {
        if (locked(player, index) || FullGear.refuses(index, stack)) return true;
        if (isReserve(index)) return !reserveType(player, index).accepts(stack);
        return index >= BAG_START && index < BAG_START + BAG_MAX && !fitsInBag(stack);
    }

    /** Un sac garde son contenu : pas de sac, ni de gilet rempli, ni de boîte de Shulker, dans un sac. */
    public static boolean fitsInBag(ItemStack stack) {
        return kindOf(stack) != Kind.SAC && !FullGear.full(stack) && stack.canFitInsideContainerItems();
    }

    // ----- Contenu gardé dans l'équipement (sac, cartouchière, gilet) -----

    /** Avant de retirer {@code gear} (porté) : ce qu'il y a dans ses places passe dans l'item. */
    public static void pack(Player player, ItemStack gear) {
        List<Integer> slots = slots(gear);
        if (slots.isEmpty()) return;
        Inventory inv = player.getInventory();
        List<ItemStack> content = new ArrayList<>();
        for (int slot : slots) {
            ItemStack stack = inv.items.get(slot);
            boolean keep = !stack.isEmpty() && fits(gear, slot, stack);
            content.add(keep ? stack : ItemStack.EMPTY);
            if (keep) inv.items.set(slot, ItemStack.EMPTY);
        }
        // Ce qui n'avait pas tenu dans les places reste au fond.
        for (ItemStack stack : content(gear).nonEmptyItemsCopy()) content.add(stack);
        setContent(gear, content);
        inv.setChanged();
    }

    /** Après avoir équipé {@code gear} : son contenu revient dans ses places. */
    public static void unpack(Player player, ItemStack gear) {
        List<Integer> slots = slots(gear);
        if (slots.isEmpty() || !gear.has(DataComponents.CONTAINER)) return;
        Inventory inv = player.getInventory();
        ItemContainerContents saved = content(gear);
        List<ItemStack> waiting = new ArrayList<>();
        for (int i = 0; i < saved.getSlots(); i++) {
            ItemStack stack = saved.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            if (i < slots.size() && inv.items.get(slots.get(i)).isEmpty() && fits(gear, slots.get(i), stack)) {
                inv.items.set(slots.get(i), stack);
            } else {
                waiting.add(stack);
            }
        }
        for (int slot : slots) {
            if (!inv.items.get(slot).isEmpty()) continue;
            for (ItemStack stack : waiting) {
                if (!fits(gear, slot, stack)) continue;
                inv.items.set(slot, stack);
                waiting.remove(stack);
                break;
            }
        }
        setContent(gear, waiting);
        inv.setChanged();
    }

    /** {@code stack} a-t-il sa place dans la case {@code slot} ouverte par {@code gear} ? */
    private static boolean fits(ItemStack gear, int slot, ItemStack stack) {
        return isReserve(slot) ? reserve(gear).type().accepts(stack) : fitsInBag(stack);
    }

    public static ItemContainerContents content(ItemStack bag) {
        return bag.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
    }

    private static void setContent(ItemStack bag, List<ItemStack> content) {
        if (content.stream().allMatch(ItemStack::isEmpty)) bag.remove(DataComponents.CONTAINER);
        else bag.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(content));
    }

    /** Première case libre hors du sac (pour un sac qu'on ramasse ou qu'on retire), ou -1. */
    public static int freeOpenSlot(Inventory inv) {
        for (int i = 0; i < OPEN; i++) if (inv.items.get(i).isEmpty()) return i;
        return -1;
    }

    // ----- Remplacements de Inventory.getFreeSlot / getSlotWithRemainingSpace (mixin) -----

    public static int freeSlot(Inventory inv) {
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i).isEmpty() && !locked(inv.player, i) && !isReserve(i)) return i;
        }
        return -1;
    }

    /** Un item ramassé va d'abord dans les emplacements qui lui sont réservés. {@code stack} garde ce qui n'y tient pas. */
    public static void fillReserve(Inventory inv, ItemStack stack) {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = RESERVE_START; i < RESERVE_END && !stack.isEmpty(); i++) {
                if (refuses(inv.player, i, stack)) continue;
                ItemStack dest = inv.items.get(i);
                if (pass == 0 && hasRoom(inv, dest, stack)) {
                    int move = Math.min(stack.getCount(), inv.getMaxStackSize(dest) - dest.getCount());
                    dest.grow(move);
                    dest.setPopTime(5);
                    stack.shrink(move);
                } else if (pass == 1 && dest.isEmpty()) {
                    inv.items.set(i, stack.split(inv.getMaxStackSize(stack)));
                    inv.items.get(i).setPopTime(5);
                }
            }
        }
    }

    public static int slotWithSpace(Inventory inv, ItemStack stack) {
        if (hasRoom(inv, inv.getItem(inv.selected), stack)) return inv.selected;
        if (hasRoom(inv, inv.getItem(40), stack)) return 40;
        for (int i = 0; i < inv.items.size(); i++) {
            if (!locked(inv.player, i) && hasRoom(inv, inv.items.get(i), stack)) return i;
        }
        return -1;
    }

    private static boolean hasRoom(Inventory inv, ItemStack dest, ItemStack stack) {
        return !dest.isEmpty() && ItemStack.isSameItemSameComponents(dest, stack) && dest.isStackable()
                && dest.getCount() < inv.getMaxStackSize(dest);
    }

    // ----- Événements -----

    /**
     * Toutes les demi-secondes : un item resté dans une case fermée (vieille sauvegarde, sac retiré...)
     * est rangé dans une case ouverte, ou lâché par terre s'il n'y a plus de place.
     */
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide || player.tickCount % 10 != 0) return;
        Inventory inv = player.getInventory();
        boolean changed = FullGear.sweep(player);
        for (int i = OPEN; i < MAIN; i++) {
            ItemStack stack = inv.items.get(i);
            if (stack.isEmpty() || !refuses(player, i, stack)) continue;
            inv.items.set(i, ItemStack.EMPTY);
            store(inv, stack);
            if (!stack.isEmpty()) player.drop(stack, false);
            changed = true;
        }
        if (changed) inv.setChanged();
    }

    /** Range {@code stack} dans les cases ouvertes (en complétant d'abord les piles). */
    private static void store(Inventory inv, ItemStack stack) {
        for (int i = 0; i < MAIN && !stack.isEmpty(); i++) {
            if (locked(inv.player, i)) continue;
            ItemStack dest = inv.items.get(i);
            if (hasRoom(inv, dest, stack)) {
                int move = Math.min(stack.getCount(), inv.getMaxStackSize(dest) - dest.getCount());
                dest.grow(move);
                stack.shrink(move);
            }
        }
        for (int i = 0; i < MAIN && !stack.isEmpty(); i++) {
            if (!inv.items.get(i).isEmpty() || refuses(inv.player, i, stack)) continue;
            inv.items.set(i, stack.split(stack.getCount()));
        }
    }

    /** À la mort (sans keepInventory), l'équipement tombe par terre comme le reste, avec son contenu. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY) || player.isSpectator()) return;
        ItemStackHandler handler = handler(player);
        for (int k = 0; k < handler.getSlots(); k++) {
            ItemStack stack = handler.getStackInSlot(k);
            if (stack.isEmpty()) continue;
            pack(player, stack);
            handler.setStackInSlot(k, ItemStack.EMPTY);
            player.drop(stack, true, false);
        }
    }
}

package fr.pandoramc.inventory;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
 *   Les autres cases (26 à 35) restent fermées : rien ne peut y aller (voir les mixins).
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
    /** Taille de la partie « sac » de l'inventaire Minecraft (36 cases). */
    private static final int MAIN = 36;

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    public static final Supplier<AttachmentType<ItemStackHandler>> EQUIPMENT = ATTACHMENTS.register("equipement",
            () -> AttachmentType.serializable(() -> new ItemStackHandler(Kind.values().length)).copyOnDeath().build());

    private static final Map<String, Kind> KINDS = new HashMap<>();
    private static final Map<String, Integer> PLACES = new HashMap<>();

    private Equipment() {}

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
    }

    /** Appelé par ContentItems pour chaque item qui a "equipement" dans son fichier. */
    public static void declare(String itemId, String kind, int places) {
        Kind k = Kind.byId(kind);
        if (k == null) return;
        KINDS.put(itemId, k);
        if (k == Kind.SAC) PLACES.put(itemId, Math.clamp(places, 1, BAG_MAX));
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
        return index >= BAG_START + bagPlaces(player);
    }

    /** Refus de poser {@code stack} dans la case {@code index} : case fermée, ou sac dans un sac. */
    public static boolean refuses(Player player, int index, ItemStack stack) {
        if (locked(player, index)) return true;
        return index >= BAG_START && index < BAG_START + BAG_MAX && kindOf(stack) == Kind.SAC;
    }

    /** Nombre de places de sac occupées, en comptant jusqu'à la dernière case non vide. */
    public static int bagNeeded(Player player) {
        Inventory inv = player.getInventory();
        for (int i = BAG_START + BAG_MAX - 1; i >= BAG_START; i--) {
            if (!inv.items.get(i).isEmpty()) return i - BAG_START + 1;
        }
        return 0;
    }

    // ----- Remplacements de Inventory.getFreeSlot / getSlotWithRemainingSpace (mixin) -----

    public static int freeSlot(Inventory inv) {
        for (int i = 0; i < inv.items.size(); i++) {
            if (inv.items.get(i).isEmpty() && !locked(inv.player, i)) return i;
        }
        return -1;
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
        boolean changed = false;
        for (int i = OPEN; i < MAIN; i++) {
            if (!locked(player, i) || inv.items.get(i).isEmpty()) continue;
            ItemStack stack = inv.items.get(i);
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
            if (locked(inv.player, i) || !inv.items.get(i).isEmpty()) continue;
            if (i >= BAG_START && kindOf(stack) == Kind.SAC) continue;
            inv.items.set(i, stack.split(stack.getCount()));
        }
    }

    /** À la mort (sans keepInventory), l'équipement tombe par terre comme le reste. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY) || player.isSpectator()) return;
        ItemStackHandler handler = handler(player);
        for (int k = 0; k < handler.getSlots(); k++) {
            ItemStack stack = handler.getStackInSlot(k);
            if (stack.isEmpty()) continue;
            handler.setStackInSlot(k, ItemStack.EMPTY);
            player.drop(stack, true, false);
        }
    }
}

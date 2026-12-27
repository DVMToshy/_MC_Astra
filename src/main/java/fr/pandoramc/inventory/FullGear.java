package fr.pandoramc.inventory;

import java.util.List;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Un sac rempli (ou un gilet, une cartouchière qui contient quelque chose) ne va jamais dans l'inventaire :
 * il se porte, se tient dans la seconde main (un seul à la fois), se met dans un coffre ou se pose par terre.
 * Sans ça, on doublerait son inventaire en gardant plusieurs sacs pleins sur soi.
 */
public final class FullGear {
    /** Case de la seconde main dans l'inventaire Minecraft. */
    public static final int OFFHAND = 40;
    /** Cases ordinaires de l'inventaire Minecraft : barre rapide et rangées. */
    private static final int MAIN = 36;

    private FullGear() {}

    /** Cet équipement, qui n'est pas porté, contient-il quelque chose ? */
    public static boolean full(ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.CONTAINER) || Equipment.kindOf(stack) == null) return false;
        ItemContainerContents content = Equipment.content(stack);
        return content.nonEmptyStream().findAny().isPresent();
    }

    /** Cet équipement porté sera-t-il plein une fois retiré ? */
    public static boolean fullOnceRemoved(Player player, ItemStack worn) {
        if (full(worn)) return true;
        for (int slot : Equipment.slots(worn)) if (!player.getInventory().items.get(slot).isEmpty()) return true;
        return false;
    }

    /** Un équipement rempli ne peut pas aller dans cette case de l'inventaire. */
    public static boolean refuses(int index, ItemStack stack) {
        return index < MAIN && full(stack);
    }

    /**
     * Un équipement rempli arrive chez le joueur (ramassé, reçu, lâché en fermant l'écran) : il se met à sa place
     * sur lui si elle est libre, sinon dans sa seconde main. Faux (et {@code stack} intact) s'il n'y a pas de place.
     */
    public static boolean keep(Player player, ItemStack stack) {
        Equipment.Kind kind = Equipment.kindOf(stack);
        ItemStackHandler worn = Equipment.handler(player);
        if (worn.getStackInSlot(kind.ordinal()).isEmpty()) {
            ItemStack put = stack.copyAndClear();
            worn.setStackInSlot(kind.ordinal(), put);
            Equipment.unpack(player, put);
            return true;
        }
        Inventory inv = player.getInventory();
        if (inv.getItem(OFFHAND).isEmpty()) {
            inv.setItem(OFFHAND, stack.copyAndClear());
            return true;
        }
        warn(player);
        return false;
    }

    /** Explique le refus au-dessus de la barre rapide. */
    public static void warn(Player player) {
        if (player instanceof ServerPlayer) {
            player.displayClientMessage(Component.literal("Un sac ou un gilet rempli se porte ou se tient dans la seconde main."), true);
        }
    }

    /** Équipements remplis restés dans l'inventaire (ancienne sauvegarde, commande...) : portés, tenus, ou posés aux pieds du joueur. */
    static boolean sweep(Player player) {
        List<ItemStack> items = player.getInventory().items;
        boolean changed = false;
        for (int i = 0; i < MAIN; i++) {
            ItemStack stack = items.get(i);
            if (!full(stack)) continue;
            items.set(i, ItemStack.EMPTY);
            changed = true;
            if (keep(player, stack)) continue;
            ItemEntity dropped = player.drop(stack, false);
            // Le joueur ne l'a pas jeté lui-même : il ne disparaît pas au bout de 5 minutes.
            if (dropped != null) dropped.setUnlimitedLifetime();
            player.sendSystemMessage(Component.literal("Tu ne peux garder sur toi qu'un sac rempli en plus de celui que tu portes : le reste est posé à tes pieds."));
        }
        return changed;
    }

    /** La touche d'échange des mains mettrait le sac rempli dans la barre rapide. */
    @SubscribeEvent
    public static void onSwapHands(LivingSwapItemsEvent.Hands event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (full(event.getItemSwappedToMainHand())) {
            event.setCanceled(true);
            warn(player);
        }
    }
}

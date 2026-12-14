package fr.pandoramc.station;

import fr.pandoramc.money.Money;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Menu d'échange d'un PNJ marchand : catalogue d'offres, le joueur valide sa liste de courses. */
public class TradeMenu extends BaseMenu implements ConfigMenu {
    private static final int PLAYER_END = 36;

    // Cases d'inventaire (invisibles côté client).
    private static final int INV_X = 0;
    private static final int INV_Y = 0;
    /** Quantité maximale achetée en une fois pour une ligne de la liste de courses. */
    public static final int MAX_QTY = 999;

    private StationConfig config;
    public final Inventory playerInventory;
    private final MerchantNpc merchant; // null côté client

    /** Côté client : les offres arrivent ensuite par paquet. */
    public TradeMenu(int id, Inventory inventory) {
        this(id, inventory, null);
    }

    /** Côté serveur. */
    public TradeMenu(int id, Inventory inventory, MerchantNpc merchant) {
        super(StationRegistry.TRADE_MENU.get(), id);
        this.merchant = merchant;
        this.config = merchant != null ? merchant.config() : new StationConfig("Marchand");
        this.playerInventory = inventory;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new HiddenSlot(inventory, col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new HiddenSlot(inventory, col, INV_X + col * 18, INV_Y + 58));
        }
    }

    /**
     * Case d'inventaire invisible dans la boutique (écran épuré). Elle reste dans le menu
     * pour que l'inventaire du joueur soit bien synchronisé après un achat.
     */
    private class HiddenSlot extends Slot {
        HiddenSlot(Inventory inventory, int index, int x, int y) {
            super(inventory, index, x, y);
        }

        @Override
        public boolean isActive() {
            return merchant != null;
        }
    }

    @Override
    public StationConfig config() {
        return config;
    }

    @Override
    public void receiveConfig(StationConfig config) {
        this.config = config;
    }

    public boolean canAfford(StationRecipe recipe) {
        return StationRecipe.canAfford(recipe.inputs, playerInventory.items);
    }

    /**
     * Identifiant de bouton envoyé au serveur : offre n achetée {@code qty} fois,
     * payée avec l'argent en poche ou en banque.
     */
    public static int buttonId(int recipeIndex, int qty, boolean bank) {
        return (recipeIndex * (MAX_QTY + 1) + Math.clamp(qty, 1, MAX_QTY)) * 2 + (bank ? 1 : 0);
    }

    /** Appelé pour chaque ligne de la liste de courses validée. Exécuté côté serveur. */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id < 0 || !(player instanceof ServerPlayer serverPlayer)) return false;
        boolean bank = id % 2 == 1;
        int rest = id / 2;
        int index = rest / (MAX_QTY + 1);
        int times = rest % (MAX_QTY + 1);
        if (times <= 0 || index >= config.recipes.size()) return false;
        StationRecipe recipe = config.recipes.get(index);
        if (!recipe.isUsable()) return false;
        long balance = Money.get(player, bank);
        int bought = 0;
        while (bought < times && canAfford(recipe) && balance >= recipe.price) {
            balance -= recipe.price;
            StationRecipe.consume(recipe.inputs, playerInventory.items);
            for (ItemStack output : recipe.outputs) {
                if (output.isEmpty()) continue;
                ItemStack reward = output.copy();
                if (!playerInventory.add(reward)) player.drop(reward, false);
            }
            bought++;
        }
        if (bought > 0 && recipe.price > 0) Money.set(serverPlayer, bank, balance);
        if (bought == 0) {
            String why = balance < recipe.price
                    ? (bank ? "Pas assez d'argent en banque." : "Pas assez d'argent en poche.")
                    : "Il te manque des items pour cet achat.";
            player.displayClientMessage(Component.literal(why), true);
            return false;
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 1.0F);
        if (bought < times) {
            player.displayClientMessage(Component.literal("Pas assez pour tout : acheté " + bought + " sur " + times + "."), true);
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        // Maj + clic : passe de l'inventaire à la barre rapide et inversement.
        if (index < 0 || index >= PLAYER_END) return ItemStack.EMPTY;
        var slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        boolean moved = index < 27 ? moveItemStackTo(stack, 27, 36, false) : moveItemStackTo(stack, 0, 27, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return merchant == null || merchant.stillValid(player);
    }
}

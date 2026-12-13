package fr.pandoramc.station;

import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Menu d'échange d'un PNJ marchand : liste d'offres, un clic = un échange. */
public class TradeMenu extends BaseMenu implements ConfigMenu {
    private static final int PLAYER_END = 36;

    // Positions dans l'écran (partagées avec TradeScreen).
    public static final int INV_X = 34;
    public static final int INV_Y = 146;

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
        addPlayerInventory(inventory, INV_X, INV_Y);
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
        return StationRecipe.canAfford(recipe.inputList(), playerInventory.items);
    }

    /** Appelé quand le joueur clique une offre. Exécuté côté serveur. */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id < 0 || id >= config.recipes.size()) return false;
        StationRecipe recipe = config.recipes.get(id);
        if (!recipe.isUsable()) return false;
        if (!canAfford(recipe)) {
            player.displayClientMessage(Component.literal("Il te manque des items pour cet échange."), true);
            return false;
        }
        StationRecipe.consume(recipe.inputList(), playerInventory.items);
        for (ItemStack output : recipe.outputs) {
            if (output.isEmpty()) continue;
            ItemStack reward = output.copy();
            if (!playerInventory.add(reward)) player.drop(reward, false);
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 1.0F);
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

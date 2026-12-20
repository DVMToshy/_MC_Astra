package fr.pandoramc.station;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
    /** Côté serveur : premier article tiré du coffre de vente (les précédents sont ceux de l'admin). */
    private final int autoStart;

    /** Côté client : les offres arrivent ensuite par paquet. */
    public TradeMenu(int id, Inventory inventory) {
        this(id, inventory, null);
    }

    /** Côté serveur. */
    public TradeMenu(int id, Inventory inventory, MerchantNpc merchant) {
        super(StationRegistry.TRADE_MENU.get(), id);
        this.merchant = merchant;
        // Boutique : articles de l'admin + items du coffre de vente qui ont un prix (PNJ de faction).
        this.config = merchant != null ? merchant.shopConfig() : new StationConfig("Marchand");
        this.autoStart = merchant != null ? merchant.config().recipes.size() : 0;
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

    public boolean canAfford(StationRecipe recipe, int pay) {
        return StationRecipe.canAfford(recipe.itemsFor(pay), playerInventory.items);
    }

    /** Copie de l'inventaire principal (36 cases) pour simuler un achat. */
    private List<ItemStack> inventoryCopy() {
        List<ItemStack> copy = new ArrayList<>();
        for (ItemStack stack : playerInventory.items) copy.add(stack.copy());
        return copy;
    }

    /** Simule un achat dans {@code slots} : retire les items demandés, range les items reçus. */
    private static boolean buyInto(StationRecipe recipe, int pay, List<ItemStack> slots) {
        StationRecipe.consume(recipe.itemsFor(pay), slots);
        return StationRecipe.insertAll(recipe.outputs, slots, false);
    }

    /** Vrai si l'inventaire a la place pour les items reçus d'un achat de plus. */
    public boolean fits(StationRecipe recipe, int pay) {
        return buyInto(recipe, pay, inventoryCopy());
    }

    /**
     * Vrai si toute la liste de courses (offre → quantité) rentre dans l'inventaire,
     * en comptant les items demandés qui partent. Utilisé par l'écran pour bloquer « Valider ».
     */
    public boolean cartFits(Map<Integer, Integer> cart, int pay) {
        if (config == null) return true;
        List<ItemStack> slots = inventoryCopy();
        for (var entry : cart.entrySet()) {
            if (entry.getKey() < 0 || entry.getKey() >= config.recipes.size()) continue;
            StationRecipe recipe = config.recipes.get(entry.getKey());
            for (int i = 0; i < entry.getValue(); i++) {
                if (!buyInto(recipe, pay, slots)) return false;
            }
        }
        return true;
    }

    /** Bouton « Réserve » (PNJ de faction). */
    public static final int BUTTON_RESERVE = Integer.MAX_VALUE;

    /**
     * Identifiant de bouton envoyé au serveur : offre n achetée {@code qty} fois, payée
     * en espèces, par carte (banque) ou en troc ({@link StationRecipe#PAY_CASH} etc.).
     */
    public static int buttonId(int recipeIndex, int qty, int pay) {
        return (recipeIndex * (MAX_QTY + 1) + Math.clamp(qty, 1, MAX_QTY)) * 3 + Math.clamp(pay, 0, 2);
    }

    /** Appelé pour chaque ligne de la liste de courses validée. Exécuté côté serveur. */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id < 0 || !(player instanceof ServerPlayer serverPlayer)) return false;
        if (id == BUTTON_RESERVE) {
            if (merchant != null) merchant.openReserve(serverPlayer);
            return false;
        }
        int pay = id % 3;
        boolean bank = pay == StationRecipe.PAY_BANK;
        boolean troc = pay == StationRecipe.PAY_TROC;
        int rest = id / 3;
        int index = rest / (MAX_QTY + 1);
        int times = rest % (MAX_QTY + 1);
        if (times <= 0 || index >= config.recipes.size()) return false;
        StationRecipe recipe = config.recipes.get(index);
        if (!recipe.isUsable() || !recipe.payableBy(pay)) return false;
        long price = recipe.priceFor(pay);
        List<ItemStack> items = recipe.itemsFor(pay);
        long balance = troc ? Long.MAX_VALUE : Money.get(player, bank);
        // Troc pour les statistiques : payé en mode « Troc », ou un article sans prix payé uniquement en items
        // (article du coffre de vente réglé en troc seul : la boutique le paie en mode argent à 0 $).
        boolean paidInItems = troc || (price == 0 && !items.isEmpty());
        int bought = 0;
        boolean full = false;
        // PNJ d'une faction : il ne vend que ce qu'il a en stock.
        boolean limited = !config.base.isEmpty() && merchant != null;
        while (bought < times && canAfford(recipe, pay) && balance >= price && (!limited || merchant.hasStock(recipe))) {
            if (!fits(recipe, pay)) { // pas de place : on refuse la vente
                full = true;
                break;
            }
            balance -= price;
            if (limited && !merchant.takeFromReserve(recipe)) break;
            List<ItemStack> given = StationRecipe.take(items, playerInventory.items);
            // PNJ de faction : les items donnés par l'acheteur (troc, ou items demandés en plus du prix)
            // vont dans son coffre de vente, tels quels.
            if (limited) for (ItemStack stack : given) if (!stack.isEmpty()) merchant.storeInReserve(stack);
            for (ItemStack output : recipe.outputs) {
                if (output.isEmpty()) continue;
                ItemStack reward = output.copy();
                if (!playerInventory.add(reward)) player.drop(reward, false);
            }
            bought++;
        }
        if (bought > 0 && price > 0) Money.set(serverPlayer, bank, balance);
        // PNJ d'une faction : la vente compte dans ses statistiques et l'argent va dans son coffre de vente.
        if (limited) merchant.refreshShop(config, autoStart);
        if (bought > 0 && limited) {
            merchant.addCoffer(price * bought);
            fr.pandoramc.generateur.Ressources.sold(merchant, recipe, bought, price * bought, serverPlayer, paidInItems);
            StationNetwork.sendRecipes(serverPlayer, containerId, config);
        }
        if (bought == 0) {
            String why = full ? "Inventaire plein : fais de la place pour acheter."
                    : limited && recipe.stock <= 0 ? "Rupture de stock : la faction doit réapprovisionner ce PNJ."
                    : balance < price
                    ? (bank ? "Pas assez d'argent en banque." : "Pas assez d'argent en poche.")
                    : troc ? "Il te manque des items pour ce troc." : "Il te manque des items pour cet achat.";
            player.displayClientMessage(Component.literal(why), true);
            return false;
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 1.0F);
        // Le marchand encaisse (caisse enregistreuse à côté de lui : il l'ouvre et range l'argent).
        // Et il note la vente dans son livre de comptes, s'il en a un à portée de main.
        if (merchant != null) merchant.encaisser(player,
                LedgerRoutine.entry(serverPlayer.serverLevel(), recipe, bought, paidInItems, price * bought, paidInItems ? items : java.util.List.of()));
        if (bought < times) {
            String why = full ? "Inventaire plein" : limited && recipe.stock <= 0 ? "Stock épuisé" : "Pas assez pour tout";
            player.displayClientMessage(Component.literal(why + " : acheté " + bought + " sur " + times + "."), true);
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

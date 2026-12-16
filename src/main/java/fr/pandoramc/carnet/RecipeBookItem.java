package fr.pandoramc.carnet;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Carnet de recettes : clic droit pour l'ouvrir ; dans l'inventaire, on lâche une page dessus pour l'ajouter. */
public class RecipeBookItem extends Item {
    public RecipeBookItem(Properties properties) {
        super(properties);
    }

    /** Recettes ajoutées au carnet (ids). */
    public static List<String> learned(ItemStack book) {
        List<String> list = book.get(Carnet.BOOK_RECIPES.get());
        return list == null ? List.of() : list;
    }

    /** Recettes que montre ce carnet : celles de base, puis celles trouvées (dans l'ordre). */
    public static List<Recipes.Recipe> known(ItemStack book) {
        List<Recipes.Recipe> out = new ArrayList<>();
        for (Recipes.Recipe r : Recipes.all()) if (r.learn().equals("base")) out.add(r);
        for (String id : learned(book)) {
            Recipes.Recipe r = Recipes.get(id);
            if (r != null && !out.contains(r)) out.add(r);
        }
        return out;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) Carnet.openBook.accept(stack);
        else Carnet.pageSound(player);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        int n = known(stack).size();
        lines.add(Component.literal(n == 0 ? "Aucune recette pour l'instant" : n == 1 ? "1 recette" : n + " recettes").withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal("Clic droit pour l'ouvrir").withStyle(ChatFormatting.DARK_GRAY));
    }

    /**
     * Page tenue à la souris, lâchée sur le carnet : sa recette s'ajoute au carnet.
     * Fait des deux côtés (comme le sac de Minecraft) : en créatif, l'inventaire est géré par le client.
     */
    @Override
    public boolean overrideOtherStackedOnMe(ItemStack book, ItemStack other, Slot slot, ClickAction action, Player player, SlotAccess access) {
        if (action != ClickAction.PRIMARY || !(other.getItem() instanceof RecipePageItem) || !slot.allowModification(player)) return false;
        Recipes.Recipe r = Recipes.get(other.get(Carnet.PAGE_RECIPE.get()));
        if (r == null) {
            String text = Recipes.pageRecipes().isEmpty() ? Carnet.NO_RECIPE : "Cette page est encore vierge.";
            Carnet.notify(player, "Page vierge", text, "pandoramc:page_de_recette", Carnet.RED, false);
            return true;
        }
        String name = Recipes.displayName(r);
        if (known(book).contains(r)) {
            Carnet.notify(player, "Déjà dans ton carnet", "Tu connais déjà « " + name + " »", r.result(), Carnet.RED, false);
            return true;
        }
        List<String> list = new ArrayList<>(learned(book));
        list.add(r.id());
        book.set(Carnet.BOOK_RECIPES.get(), List.copyOf(list));
        other.shrink(1);
        slot.setChanged();
        Carnet.notify(player, "Recette apprise !", name + " a été ajoutée à ton carnet", r.result(), Carnet.GOLD, true);
        return true;
    }
}

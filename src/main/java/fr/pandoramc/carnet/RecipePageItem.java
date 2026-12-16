package fr.pandoramc.carnet;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Page de recette : vierge au départ, sa recette est tirée quand elle arrive dans l'inventaire. */
public class RecipePageItem extends Item {
    public RecipePageItem(Properties properties) {
        super(properties);
    }

    private static Recipes.Recipe recipe(ItemStack stack) {
        return Recipes.get(stack.get(Carnet.PAGE_RECIPE.get()));
    }

    @Override
    public Component getName(ItemStack stack) {
        Recipes.Recipe r = recipe(stack);
        Component base = super.getName(stack);
        return r == null ? base : base.copy().append(" : " + Recipes.displayName(r));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Recipes.Recipe r = recipe(stack);
        if (r != null) {
            lines.add(Component.literal(Recipes.methodName(r.method()) + (r.seconds() > 0 && !r.method().equals("main") ? " · " + r.seconds() + " s" : ""))
                    .withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal("Glisse-la sur ton carnet de recettes").withStyle(ChatFormatting.GOLD));
        } else if (Recipes.pageRecipes().isEmpty()) {
            lines.add(Component.literal(Carnet.NO_RECIPE).withStyle(ChatFormatting.RED));
        } else {
            lines.add(Component.literal("Page vierge : une recette s'y écrit").withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal("quand elle arrive dans ton inventaire.").withStyle(ChatFormatting.GRAY));
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && recipe(stack) == null && Recipes.pageRecipes().isEmpty()) {
            player.displayClientMessage(Component.literal(Carnet.NO_RECIPE).withStyle(ChatFormatting.RED), true);
        } else if (!level.isClientSide && recipe(stack) != null) {
            player.displayClientMessage(Component.literal("Ouvre ton inventaire et lâche la page sur ton carnet.").withStyle(ChatFormatting.GOLD), true);
        }
        return InteractionResultHolder.pass(stack);
    }
}

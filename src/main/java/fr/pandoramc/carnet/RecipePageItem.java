package fr.pandoramc.carnet;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Page de recette : pliée (vierge) au départ, sa recette est tirée la première fois qu'on la déplie (clic droit). */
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
        return r == null ? super.getName(stack) : Component.literal("Recette de " + lowerFirst(Recipes.displayName(r)));
    }

    /** « Salade de poulet » → « salade de poulet » (un nom tout en majuscules passe en minuscules). */
    private static String lowerFirst(String name) {
        if (name.isEmpty()) return name;
        if (name.equals(name.toUpperCase(java.util.Locale.ROOT)) && !name.equals(name.toLowerCase(java.util.Locale.ROOT))) {
            return name.toLowerCase(java.util.Locale.ROOT);
        }
        if (name.length() > 1 && Character.isUpperCase(name.charAt(1))) return name;
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Recipes.Recipe r = recipe(stack);
        if (r != null) {
            // Page lue : sa rareté (Ethan), le nom de la recette est dans le titre (« Recette de … »).
            if (r.learn().equals("page")) {
                Recipes.Rarity ra = Recipes.rarity(r.rarity());
                lines.add(Component.literal("Rareté : ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(ra.name()).withStyle(st -> st.withColor(TextColor.fromRgb(Recipes.rarityColor(ra.id()))))));
            }
            lines.add(Component.literal("Glisse-la sur ton carnet de recettes").withStyle(ChatFormatting.GOLD));
        } else if (Recipes.pageRecipes().isEmpty()) {
            lines.add(Component.literal(Carnet.NO_RECIPE).withStyle(ChatFormatting.RED));
        } else {
            // Texte RP uniquement (Ethan : pas de « clic droit »).
            lines.add(Component.literal("Une vieille page pliée en quatre.").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            lines.add(Component.literal("Déplie-la pour la lire.").withStyle(ChatFormatting.GOLD));
        }
    }

    /**
     * Le nom fixe de l'item (« Page de recette », composant ITEM_NAME des items de contenu) passe avant {@link #getName} :
     * une fois la page lue, on l'enlève de la page pour qu'elle s'appelle « Recette de … ». Rattrape les pages déjà lues.
     */
    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!level.isClientSide && stack.has(DataComponents.ITEM_NAME) && recipe(stack) != null) stack.remove(DataComponents.ITEM_NAME);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        Recipes.Recipe r = recipe(stack);
        if (r != null) {
            // Clic droit : on lit la page (la même image que celle collée dans le carnet).
            if (level.isClientSide) Carnet.openPage.accept(r);
            else Carnet.pageSound(player);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        // Page pliée : on la déplie, la recette est tirée maintenant (selon la rareté), puis la page s'ouvre.
        if (Recipes.pageRecipes().isEmpty()) {
            if (!level.isClientSide) player.displayClientMessage(Component.literal(Carnet.NO_RECIPE).withStyle(ChatFormatting.RED), true);
            return InteractionResultHolder.pass(stack);
        }
        if (player instanceof ServerPlayer sp) Carnet.unfold(sp, stack);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}

package fr.pandoramc.content;

import fr.pandoramc.thirst.Thirst;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;

/** Nourriture de la plateforme : se mange, ou se boit si "drink" est coché. */
public class ContentFoodItem extends Item {
    private final boolean drink;

    public ContentFoodItem(Properties properties, boolean drink) {
        super(properties);
        this.drink = drink;
    }

    /** Une belle viande nourrit mieux qu'une viande abîmée. */
    @Override
    public FoodProperties getFoodProperties(ItemStack stack, @org.jetbrains.annotations.Nullable net.minecraft.world.entity.LivingEntity entity) {
        FoodProperties food = super.getFoodProperties(stack, entity);
        Integer q = fr.pandoramc.mob.Qualite.de(stack);
        return food == null || q == null ? food : fr.pandoramc.mob.Qualite.nourrit(food, q);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        // Le type peut changer en jeu (Systèmes › Items) : Eau se boit, Nourriture se mange.
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(this).getPath();
        String type = ItemEdits.isContent(id) ? ItemEdits.typeOf(id) : (drink ? "drink" : "food");
        if (type.equals("drink")) return UseAnim.DRINK;
        return type.equals("food") ? UseAnim.EAT : super.getUseAnimation(stack);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(net.minecraft.world.level.Level level, Player player, InteractionHand hand) {
        // Un item qui rend de la soif se boit dès que la barre de soif n'est pas pleine,
        // même si la faim est pleine (avant, Minecraft refusait : "on ne peut pas boire").
        ItemStack stack = player.getItemInHand(hand);
        FoodProperties food = stack.getFoodProperties(player);
        if (food != null && !food.canAlwaysEat() && !player.isCreative() && Thirst.pointsFor(stack) > 0) {
            int thirst = level.isClientSide ? Thirst.clientLevel : Thirst.get(player);
            if (thirst < Thirst.MAX) {
                player.startUsingItem(hand);
                return InteractionResultHolder.consume(stack);
            }
        }
        return super.use(level, player, hand);
    }
}

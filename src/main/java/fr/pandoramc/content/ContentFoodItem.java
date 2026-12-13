package fr.pandoramc.content;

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

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return drink ? UseAnim.DRINK : super.getUseAnimation(stack);
    }
}

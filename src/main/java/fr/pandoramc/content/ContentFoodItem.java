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
        // Le type peut changer en jeu (Systèmes › Items) : Eau se boit, Nourriture se mange.
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(this).getPath();
        String type = ItemEdits.isContent(id) ? ItemEdits.typeOf(id) : (drink ? "drink" : "food");
        if (type.equals("drink")) return UseAnim.DRINK;
        return type.equals("food") ? UseAnim.EAT : super.getUseAnimation(stack);
    }
}

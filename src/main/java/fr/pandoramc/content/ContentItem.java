package fr.pandoramc.content;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * Un objet créé depuis la plateforme (content/items/). Son nom et sa description
 * viennent directement du fichier JSON, sans fichier de traduction.
 */
public class ContentItem extends Item {
    private final Component displayName;
    private final List<Component> descriptionLines;

    public ContentItem(Properties properties, String name, String description) {
        super(properties);
        this.displayName = Component.literal(name);
        this.descriptionLines = description.isBlank()
                ? List.of()
                : description.lines()
                        .map(line -> (Component) Component.literal(line).withStyle(ChatFormatting.GRAY))
                        .toList();
    }

    @Override
    public Component getName(ItemStack stack) {
        return displayName;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.addAll(descriptionLines);
        super.appendHoverText(stack, context, tooltip, flag);
    }
}

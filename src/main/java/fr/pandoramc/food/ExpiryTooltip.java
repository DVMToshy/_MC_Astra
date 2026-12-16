package fr.pandoramc.food;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** Côté client : affiche la date de péremption sous le nom des aliments. */
public final class ExpiryTooltip {
    private ExpiryTooltip() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        if (!FoodSettings.get().tooltip()) return;
        ItemStack stack = event.getItemStack();
        Long expires = stack.get(Expiry.EXPIRES_AT.get());
        if (expires == null) {
            double days = Expiry.daysFor(stack);
            if (days > 0) {
                event.getToolTip().add(Component.literal("Se conserve " + duration((long) (days * Expiry.TICKS_PER_DAY)))
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        long left = expires - minecraft.level.getGameTime();
        if (left <= 0) {
            event.getToolTip().add(Component.literal("Périmé").withStyle(ChatFormatting.RED));
            return;
        }
        ChatFormatting color = left < Expiry.TICKS_PER_DAY / 2 ? ChatFormatting.RED
                : left < Expiry.TICKS_PER_DAY ? ChatFormatting.GOLD : ChatFormatting.GREEN;
        event.getToolTip().add(Component.literal("Se périme dans " + duration(left)).withStyle(color));
    }

    /** « 2 j 5 h » en temps de jeu (1 jour = 24 000 ticks, 1 heure = 1 000 ticks). */
    private static String duration(long ticks) {
        long hours = Math.max(1, (ticks + 999) / 1000);
        long days = hours / 24;
        long rest = hours % 24;
        if (days == 0) return rest + " h";
        return rest == 0 ? days + " j" : days + " j " + rest + " h";
    }
}

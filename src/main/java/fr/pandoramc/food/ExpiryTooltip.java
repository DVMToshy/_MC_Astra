package fr.pandoramc.food;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** Côté client : affiche la date de péremption sous le nom des aliments. */
public final class ExpiryTooltip {
    private ExpiryTooltip() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        Integer qualite = fr.pandoramc.mob.Qualite.de(stack);
        if (qualite != null) event.getToolTip().add(Component.literal("Qualité : " + fr.pandoramc.mob.Qualite.nom(qualite) + " " + fr.pandoramc.mob.Qualite.etoiles(qualite))
                .withStyle(fr.pandoramc.mob.Qualite.couleur(qualite)));
        float frozen = Frozen.amount(stack, Minecraft.getInstance().level);
        FridgeMenu inBox = coldMenu(stack);
        if (frozen > 0F && inBox != null && inBox.size <= Fridges.FREEZER_SIZE && inBox.powered()) {
            // Dans un congélateur allumé : il reste gelé, pas de compte à rebours (qui tressautait).
            event.getToolTip().add(Component.literal("Congelé").withStyle(ChatFormatting.AQUA));
        } else if (frozen > 0F) {
            Long until = stack.get(Frozen.UNTIL.get());
            long left = until == null || Minecraft.getInstance().level == null ? 0 : (until - Minecraft.getInstance().level.getGameTime()) / 20;
            event.getToolTip().add(Component.literal("Congelé · dégelé dans " + (left < 60 ? left + " s" : left / 60 + " min"))
                    .withStyle(ChatFormatting.AQUA));
        }
        if (!FoodSettings.get().tooltip()) return;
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
        // Rangé dans le frigo ouvert : on montre le temps réel au frais, et ce qu'il resterait dehors.
        FridgeMenu cold = coldMenu(stack);
        FoodSettings.Settings s = FoodSettings.get();
        if (cold != null) {
            boolean freezer = cold.size <= Fridges.FREEZER_SIZE;
            String where = freezer ? "Au congélateur" : "Au frigo";
            if (!cold.powered()) {
                event.getToolTip().add(Component.literal("Se périme dans " + duration(left)).withStyle(color));
                event.getToolTip().add(Component.literal(where + " sans courant : se périme normalement").withStyle(ChatFormatting.RED));
                return;
            }
            int pct = freezer ? (s.freezer() ? 100 : 0) : (s.fridge() ? s.fridgePct() : 0);
            if (pct >= 100) {
                event.getToolTip().add(Component.literal(where + " : ne se périme pas").withStyle(ChatFormatting.AQUA));
                event.getToolTip().add(Component.literal("Dehors : se périme dans " + duration(left)).withStyle(ChatFormatting.DARK_GRAY));
                return;
            }
            if (pct > 0) {
                long slow = (long) (left / (1 - pct / 100.0));
                event.getToolTip().add(Component.literal(where + " : se périme dans " + duration(slow)).withStyle(ChatFormatting.AQUA));
                event.getToolTip().add(Component.literal("Dehors : " + duration(left) + " · ici " + speed(pct)).withStyle(ChatFormatting.DARK_GRAY));
                return;
            }
        }
        // Frigo du coffre de vente d'un marchand (rangée de 9 cases) : même affichage qu'un vrai frigo.
        fr.pandoramc.station.SaleChestMenu sale = saleFridge(stack);
        if (sale != null) {
            if (!sale.fridgeOn() || !sale.powered()) {
                event.getToolTip().add(Component.literal("Se périme dans " + duration(left)).withStyle(color));
                event.getToolTip().add(Component.literal(!sale.fridgeOn() ? "Frigo éteint : se périme normalement"
                        : "Frigo sans courant : se périme normalement").withStyle(ChatFormatting.RED));
                return;
            }
            int pct = Math.clamp(fr.pandoramc.station.MerchantSettings.chestSlowPct(), 0, 100);
            if (pct >= 100) {
                event.getToolTip().add(Component.literal("Au frigo : ne se périme pas").withStyle(ChatFormatting.AQUA));
                event.getToolTip().add(Component.literal("Dehors : se périme dans " + duration(left)).withStyle(ChatFormatting.DARK_GRAY));
                return;
            }
            if (pct > 0) {
                long slow = (long) (left / (1 - pct / 100.0));
                event.getToolTip().add(Component.literal("Au frigo : se périme dans " + duration(slow)).withStyle(ChatFormatting.AQUA));
                event.getToolTip().add(Component.literal("Dehors : " + duration(left) + " · ici " + speed(pct)).withStyle(ChatFormatting.DARK_GRAY));
                return;
            }
        }
        event.getToolTip().add(Component.literal("Se périme dans " + duration(left)).withStyle(color));
    }

    /** Le coffre de vente ouvert, si l'aliment survolé est dans sa rangée frigo. */
    private static fr.pandoramc.station.SaleChestMenu saleFridge(ItemStack stack) {
        if (!(Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen)) return null;
        if (!(screen.getMenu() instanceof fr.pandoramc.station.SaleChestMenu menu)) return null;
        Slot slot = screen.getSlotUnderMouse();
        if (slot == null || slot.index < fr.pandoramc.station.SaleChestMenu.SIZE
                || slot.index >= fr.pandoramc.station.SaleChestMenu.PLAYER_START || slot.getItem() != stack) return null;
        return menu;
    }

    /** « 2× moins vite » ou « −30 % plus lent ». */
    private static String speed(int pct) {
        double factor = 1 / (1 - pct / 100.0);
        if (Math.abs(factor - Math.round(factor)) < 0.05) return Math.round(factor) + "× moins vite";
        return pct + " % moins vite";
    }

    /** Le menu du frigo / congélateur ouvert, si l'aliment survolé est rangé dedans. */
    private static FridgeMenu coldMenu(ItemStack stack) {
        if (!(Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen)) return null;
        if (!(screen.getMenu() instanceof FridgeMenu menu)) return null;
        Slot slot = screen.getSlotUnderMouse();
        if (slot == null || slot.index >= menu.size || slot.getItem() != stack) return null;
        return menu;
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

package fr.pandoramc.inventory.client;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.DispenserScreen;
import net.minecraft.client.gui.screens.inventory.HopperScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import fr.pandoramc.inventory.EquipSlot;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.inventory.Reserve;

/**
 * Remplace l'inventaire de Minecraft (touche E, aussi en créatif) par l'inventaire RP,
 * et ses coffres et autres rangements par {@link StorageScreen}.
 * En créatif, un bouton de l'inventaire RP ouvre les onglets d'items de Minecraft.
 */
public final class InventoryClient {
    private InventoryClient() {}

    public static void init() {
        EquipSlot.creativeScreenOpen = () -> Minecraft.getInstance().screen instanceof CreativeModeInventoryScreen;
    }

    @SubscribeEvent
    public static void onOpen(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        Minecraft mc = Minecraft.getInstance();
        if (next == null || mc.player == null) return;
        if (next.getClass() == InventoryScreen.class) {
            event.setNewScreen(new PandoraInventoryScreen(mc.player));
            return;
        }
        int columns = storageColumns(next.getClass());
        if (columns > 0) {
            event.setNewScreen(new StorageScreen(((AbstractContainerScreen<?>) next).getMenu(), mc.player.getInventory(),
                    next.getTitle(), columns));
        }
    }

    /** Places données par un sac, emplacements réservés, et ce qu'il y a dedans quand il n'est pas porté. */
    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack gear = event.getItemStack();
        if (!Equipment.storage(gear)) return;
        List<Component> lines = event.getToolTip();
        int at = Math.min(1, lines.size());
        int places = Equipment.places(gear);
        if (places > 0) {
            lines.add(at++, Component.literal("+" + places + " places dans l'inventaire").withStyle(ChatFormatting.GRAY));
        }
        Reserve reserve = Equipment.reserve(gear);
        if (reserve != null) lines.add(at, Component.literal(reserve.describe()).withStyle(ChatFormatting.GRAY));
        List<ItemStack> content = Equipment.content(gear).nonEmptyStream().toList();
        if (content.isEmpty()) return;
        lines.add(Component.literal(places > 0 ? "Dans le sac :" : "Dedans :").withStyle(ChatFormatting.GRAY));
        for (ItemStack stack : content) {
            lines.add(Component.literal("  " + stack.getCount() + " × ").append(stack.getHoverName())
                    .withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.literal("Rempli : se porte ou se tient dans la seconde main,").withStyle(ChatFormatting.GOLD));
        lines.add(Component.literal("mais ne va pas dans l'inventaire.").withStyle(ChatFormatting.GOLD));
    }

    /** Cases par rangée des rangements de Minecraft qu'on redessine, 0 pour les autres écrans. */
    private static int storageColumns(Class<?> screen) {
        if (screen == ContainerScreen.class || screen == ShulkerBoxScreen.class) return 9;
        if (screen == HopperScreen.class) return 5;
        if (screen == DispenserScreen.class) return 3;
        return 0;
    }

    /**
     * Autres écrans de Minecraft (four, établi, enclume...) : leur image de fond montre les 27 cases du joueur.
     * On repeint en gris celles qui sont fermées.
     */
    @SubscribeEvent
    public static void onBackground(ContainerScreenEvent.Render.Background event) {
        AbstractContainerScreen<?> screen = event.getContainerScreen();
        if (!screen.getClass().getName().startsWith("net.minecraft.")) return;
        for (Slot slot : screen.getMenu().slots) {
            if (!(slot.container instanceof Inventory inv) || !Equipment.locked(inv.player, slot.getContainerSlot())) continue;
            int x = screen.getGuiLeft() + slot.x - 1;
            int y = screen.getGuiTop() + slot.y - 1;
            event.getGuiGraphics().fill(x, y, x + 18, y + 18, 0xFFC6C6C6);
        }
    }

    /**
     * Inventaire ouvert : on cache le HUD (barre rapide, cœurs, nourriture…). Notre inventaire montre déjà
     * la barre rapide, et celle du HUD passait sous le bas du panneau.
     */
    @SubscribeEvent
    public static void onGuiLayer(RenderGuiLayerEvent.Pre event) {
        Screen screen = Minecraft.getInstance().screen;
        if (screen instanceof PandoraInventoryScreen || screen instanceof StorageScreen
                || screen instanceof fr.pandoramc.content.client.SafeScreen) event.setCanceled(true);
    }
}

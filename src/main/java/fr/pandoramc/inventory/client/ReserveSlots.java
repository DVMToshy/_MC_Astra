package fr.pandoramc.inventory.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.inventory.HandSlot;
import fr.pandoramc.inventory.Reserve;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * Emplacements réservés (soins, munitions, chargeurs) dans tous les écrans qui montrent l'inventaire du joueur :
 * une petite colonne à droite du panneau, chaque case vide avec l'icône de ce qui peut y aller.
 * Dans les rangements, la colonne montre aussi le sac rempli tenu dans la seconde main.
 * Dans les écrans de Minecraft (four, établi...), les cases restent à leur place habituelle, avec la même icône.
 */
public final class ReserveSlots {
    private static final int OFF = -10000;
    private static final int BOX = 20;
    private static final int PITCH = 22;
    private static final int PAD = 4;
    private static final int GAP = 4;

    private ReserveSlots() {}

    /** Avant le dessin (et donc avant les clics suivants) : on place les cases ouvertes, on cache les autres. */
    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || !ours(screen)) return;
        boolean shown = false;
        List<Slot> open = new ArrayList<>();
        for (Slot slot : screen.getMenu().slots) {
            if (!(slot.container instanceof Inventory inv)) continue;
            int i = slot.getContainerSlot();
            if (i == 0) shown = slot.x > OFF && slot.isActive();
            boolean hand = slot instanceof HandSlot;
            if (!hand && !Equipment.isReserve(i)) continue;
            slot.x = OFF;
            slot.y = OFF;
            if (hand ? slot.isActive() : Equipment.reserveType(inv.player, i) != null) open.add(slot);
        }
        if (!shown || open.isEmpty()) return;
        int width = BOX + 2 * PAD;
        int height = open.size() * PITCH - (PITCH - BOX) + 2 * PAD;
        int x = screen.getGuiLeft() + screen.getXSize() + GAP;
        // Pas la place à droite : de l'autre côté, ou au bord de l'écran.
        if (x + width > screen.width) x = screen.getGuiLeft() - GAP - width;
        if (x < 0) x = screen.width - width;
        int y = Math.max(2, screen.getGuiTop() + screen.getYSize() - height);
        GuiGraphics g = event.getGuiGraphics();
        Ui.smoothRound(g, x - 1, y - 1, width + 2, height + 2, 10, 0x30FFFFFF);
        Ui.smoothRound(g, x, y, width, height, 9, 0xB0121418);
        for (int k = 0; k < open.size(); k++) {
            open.get(k).x = x + PAD + 2 - screen.getGuiLeft();
            open.get(k).y = y + PAD + 2 + k * PITCH - screen.getGuiTop();
        }
    }

    /** L'icône de ce qui peut aller dans chaque emplacement vide. */
    @SubscribeEvent
    public static void onBackground(ContainerScreenEvent.Render.Background event) {
        AbstractContainerScreen<?> screen = event.getContainerScreen();
        if (screen instanceof CreativeModeInventoryScreen) return;
        for (Slot slot : screen.getMenu().slots) {
            String name = slot.hasItem() || slot.x <= OFF ? null : iconOf(slot);
            if (name == null) continue;
            ResourceLocation icon = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/inventory/" + name + ".png");
            RenderSystem.setShaderColor(1F, 1F, 1F, ours(screen) ? 0.4F : 0.75F);
            Ui.icon(event.getGuiGraphics(), icon, screen.getGuiLeft() + slot.x + 1, screen.getGuiTop() + slot.y + 1, 14);
            RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        }
    }

    /** « Réservé aux soins » en passant la souris sur un emplacement vide. */
    @SubscribeEvent
    public static void onRendered(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || screen instanceof CreativeModeInventoryScreen) return;
        Slot slot = screen.getSlotUnderMouse();
        Reserve.Type type = slot == null || slot.hasItem() || !screen.getMenu().getCarried().isEmpty() ? null : typeOf(slot);
        if (type == null) return;
        event.getGuiGraphics().renderTooltip(Minecraft.getInstance().font, Component.literal("Réservé " + type.label),
                event.getMouseX(), event.getMouseY());
    }

    private static String iconOf(Slot slot) {
        if (slot instanceof HandSlot) return "main";
        Reserve.Type type = typeOf(slot);
        return type == null ? null : type.id;
    }

    private static Reserve.Type typeOf(Slot slot) {
        return slot.container instanceof Inventory inv ? Equipment.reserveType(inv.player, slot.getContainerSlot()) : null;
    }

    /** Un de nos écrans, qui place ses cases lui-même. */
    private static boolean ours(Screen screen) {
        return screen.getClass().getName().startsWith("fr.pandoramc.");
    }
}

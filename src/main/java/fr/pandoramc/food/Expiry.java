package fr.pandoramc.food;

import java.util.HashMap;
import java.util.Map;

import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Péremption des aliments. Chaque aliment reçoit une date limite (en temps de jeu) dès qu'il
 * arrive dans l'inventaire d'un joueur ; passé cette date, il devient de la « Nourriture avariée ».
 * La durée vient de la plateforme (champ « Péremption » des items) ou, pour les aliments de
 * Minecraft, du réglage {@code food.defaultExpiryDays} de la config.
 */
public final class Expiry {
    /** Un jour de jeu = 20 minutes = 24 000 ticks. */
    public static final long TICKS_PER_DAY = 24000L;
    /** Les dates sont arrondies à l'heure de jeu, pour que les aliments pris ensemble s'empilent. */
    private static final long ROUNDING = 1000L;

    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);

    /** Date limite (temps de jeu total, en ticks). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Long>> EXPIRES_AT =
            COMPONENTS.registerComponentType("expires_at",
                    builder -> builder.persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG));

    public static final DeferredItem<Item> ROTTEN_FOOD =
            PandoraMC.ITEMS.registerSimpleItem("rotten_food", new Item.Properties());

    /** Durée de chaque aliment de la plateforme, en jours de jeu (id de l'item → jours). */
    private static final Map<String, Double> CONTENT_DAYS = new HashMap<>();

    private Expiry() {}

    public static void register(IEventBus modEventBus) {
        Frozen.init();
        COMPONENTS.register(modEventBus);
    }

    /** Appelé par ContentItems pour chaque aliment de la plateforme. */
    public static void setContentDays(String itemId, double days) {
        CONTENT_DAYS.put(itemId, days);
    }

    public static void removeContentDays(String itemId) {
        CONTENT_DAYS.remove(itemId);
    }

    /** Durée de vie de cet aliment en jours de jeu (0 = ne se périme pas). */
    public static double daysFor(ItemStack stack) {
        // Un OGM rapide pourrit deux fois plus vite.
        return fr.pandoramc.agriculture.Genes.rapide(stack) ? daysOf(stack) / 2 : daysOf(stack);
    }

    private static double daysOf(ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.FOOD) || stack.is(ROTTEN_FOOD.get())) return 0;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (PandoraMC.MODID.equals(id.getNamespace()) && CONTENT_DAYS.containsKey(id.getPath())) {
            return CONTENT_DAYS.get(id.getPath());
        }
        return FoodSettings.defaultDays();
    }

    /** Même item et mêmes données, sans tenir compte de la date de péremption. */
    public static boolean sameIgnoringExpiry(ItemStack a, ItemStack b) {
        if (!ItemStack.isSameItem(a, b)) return false;
        if (!a.has(EXPIRES_AT.get()) && !b.has(EXPIRES_AT.get())) return ItemStack.isSameItemSameComponents(a, b);
        ItemStack x = a.copyWithCount(1);
        ItemStack y = b.copyWithCount(1);
        x.remove(EXPIRES_AT.get());
        y.remove(EXPIRES_AT.get());
        return ItemStack.isSameItemSameComponents(x, y);
    }

    /** Copie sans date de péremption (pour les items posés dans une recette). */
    public static ItemStack withoutExpiry(ItemStack stack) {
        ItemStack copy = stack.copy();
        copy.remove(EXPIRES_AT.get());
        return copy;
    }

    /** Chaque seconde : date les aliments neufs et remplace ceux qui sont périmés. */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0) return;
        long now = player.level().getGameTime();
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            ItemStack updated = update(stack, now);
            if (updated != stack) inventory.setItem(i, updated);
        }
        ItemStack carried = player.containerMenu.getCarried();
        ItemStack updatedCarried = update(carried, now);
        if (updatedCarried != carried) player.containerMenu.setCarried(updatedCarried);
    }

    /** L'aliment daté comme s'il était neuf à ce moment-là : des morceaux pris au même endroit s'empilent. */
    public static ItemStack neuf(ItemStack stack, long quand) {
        return stack.has(EXPIRES_AT.get()) ? stack : update(stack, quand);
    }

    /** Renvoie la pile à mettre à la place (la même si rien ne change). */
    private static ItemStack update(ItemStack stack, long now) {
        if (stack.isEmpty()) return stack;
        Long expires = stack.get(EXPIRES_AT.get());
        if (expires == null) {
            double days = daysFor(stack);
            if (days <= 0) return stack;
            long at = now + (long) (days * TICKS_PER_DAY);
            at = (at + ROUNDING - 1) / ROUNDING * ROUNDING;
            ItemStack dated = stack.copy();
            dated.set(EXPIRES_AT.get(), at);
            return dated;
        }
        if (now >= expires) {
            return new ItemStack(ROTTEN_FOOD.get(), stack.getCount());
        }
        return stack;
    }
}

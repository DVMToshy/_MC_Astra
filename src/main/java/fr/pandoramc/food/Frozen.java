package fr.pandoramc.food;

import com.mojang.serialization.Codec;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * Aliments congelés : rangés dans un congélateur, ils deviennent bleus. Une fois sortis, ils dégèlent peu à peu
 * (durée réglée dans Systèmes › Nourriture › Péremption) et perdent leur bleu. Manger un aliment encore gelé :
 * le joueur est figé une dizaine de secondes et perd un cœur.
 */
public final class Frozen {
    /** Heure de jeu (ticks) où l'aliment aura fini de dégeler. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Long>> UNTIL =
            Expiry.COMPONENTS.registerComponentType("gele_jusqua",
                    builder -> builder.persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG));
    /** Durée totale du dégel (ticks), pour savoir où on en est. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> TOTAL =
            Expiry.COMPONENTS.registerComponentType("gele_duree",
                    builder -> builder.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));

    private Frozen() {}

    /** Charge la classe (et ses composants) avant leur enregistrement. */
    static void init() {}

    /** Seuls les aliments gèlent. */
    public static boolean canFreeze(ItemStack stack) {
        return !stack.isEmpty() && stack.has(DataComponents.FOOD);
    }

    /** Dans le congélateur : l'aliment est (re)gelé à fond ; il dégèlera une fois sorti. */
    static boolean freeze(ItemStack stack, long now) {
        if (!canFreeze(stack)) return false;
        int total = Math.max(20, FoodSettings.get().thawSec() * 20);
        Long until = stack.get(UNTIL.get());
        Integer was = stack.get(TOTAL.get());
        long next = now + total;
        if (until != null && until == next && was != null && was == total) return false;
        stack.set(UNTIL.get(), next);
        stack.set(TOTAL.get(), total);
        return true;
    }

    /** Combien l'aliment est encore gelé : 1 = tout juste sorti, 0 = dégelé. */
    public static float amount(ItemStack stack, Level level) {
        if (level == null || stack.isEmpty()) return 0F;
        Long until = stack.get(UNTIL.get());
        if (until == null) return 0F;
        Integer total = stack.get(TOTAL.get());
        long left = until - level.getGameTime();
        if (left <= 0) return 0F;
        return Math.min(1F, left / (float) Math.max(1, total == null ? 200 : total));
    }

    /** Chaque seconde : on retire la marque des aliments dégelés (pour qu'ils s'empilent à nouveau). */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 7) return;
        long now = player.level().getGameTime();
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) thawDone(inventory.getItem(i), now);
        thawDone(player.containerMenu.getCarried(), now);
    }

    private static void thawDone(ItemStack stack, long now) {
        Long until = stack.isEmpty() ? null : stack.get(UNTIL.get());
        if (until == null || until > now) return;
        stack.remove(UNTIL.get());
        stack.remove(TOTAL.get());
    }

    /** Manger un aliment encore gelé : figé sur place une dizaine de secondes, et un cœur de dégâts. */
    @SubscribeEvent
    public static void onEaten(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (amount(event.getItem(), player.level()) <= 0F) return;
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 6, false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 200, 2, false, false, true));
        player.setTicksFrozen(player.getTicksRequiredToFreeze() + 120);
        player.hurt(player.damageSources().freeze(), 2.0F);
        player.displayClientMessage(Component.literal("Brr… c'était encore congelé !"), true);
    }
}

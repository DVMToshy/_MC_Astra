package fr.pandoramc.labo;

import java.util.List;

import fr.pandoramc.dependance.Dependance;
import fr.pandoramc.dependance.ProduitItem;
import fr.pandoramc.labo.LaboReglages.Drogue;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Prendre une drogue : n'importe quel objet choisi dans F6 › Systèmes › Drogue, du labo, de la nourriture ou autre. */
public final class Drogues {
    private static final int PAUSE = 20;

    private Drogues() {}

    /** Effets choisis pour cet objet, sinon ceux de son mélange. */
    static List<String> effets(ItemStack stack, Drogue d) {
        return d.effets.isEmpty() ? Lot.de(stack).effets() : d.effets;
    }

    /** Durée en ticks : la qualité compte pour ce qui sort du labo. */
    static int ticks(ItemStack stack, Drogue d) {
        if (!(stack.getItem() instanceof LaboItem) && !stack.has(Lot.TYPE.get())) return d.minutes * 1200;
        Lot l = Lot.de(stack);
        return Math.round(d.minutes * 1200 * l.duree() * l.qualite().duree());
    }

    private static void prendre(ServerPlayer p, ItemStack stack, Drogue d) {
        Trip.commencer(p, effets(stack, d), ticks(stack, d), d.force, d.message);
    }

    /** Un objet d'ailleurs choisi comme produit du labo s'abîme comme les autres. */
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 40 != 0) return;
        for (ItemStack s : p.getInventory().items) if (!(s.getItem() instanceof LaboItem) && s.has(Lot.TYPE.get())) LaboItem.vieillir(s, p.level(), p);
    }

    /** Mangé, bu ou fumé jusqu'au bout. */
    @SubscribeEvent
    public static void onFini(LivingEntityUseItemEvent.Finish event) {
        Drogue d = LaboReglages.drogue(event.getItem().getItem());
        if (d != null && event.getEntity() instanceof ServerPlayer p) prendre(p, event.getItem(), d);
    }

    /** Objets qui ne se prennent pas tout seuls : la nourriture se mange même sans faim, le reste s'avale d'un clic. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onClic(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        Player player = event.getEntity();
        if (stack.getItem() instanceof ProduitItem || player.isSpectator()) return;
        Drogue d = LaboReglages.drogue(stack.getItem());
        if (d == null) return;
        if (Lot.de(stack).malFerme()) {   // le premier clic referme
            if (player instanceof ServerPlayer p) LaboItem.refermer(stack, p);
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
            return;
        }
        if (stack.has(DataComponents.FOOD)) {
            player.startUsingItem(event.getHand());
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
            return;
        }
        if (stack.getUseDuration(player) > 0) return;   // potion… : pris à la fin du geste
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (!(player instanceof ServerPlayer p) || p.getCooldowns().isOnCooldown(stack.getItem())) return;
        p.getCooldowns().addCooldown(stack.getItem(), PAUSE);
        p.level().playSound(null, p.blockPosition(), SoundEvents.GENERIC_EAT, SoundSource.PLAYERS, 0.7F, 1.1F);
        prendre(p, stack, d);
        String dit = Dependance.take(p, stack.getItem());
        if (dit != null) p.displayClientMessage(Component.literal(dit), true);
        stack.consume(1, p);
    }
}

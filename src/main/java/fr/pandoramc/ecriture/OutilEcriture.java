package fr.pandoramc.ecriture;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Crayon ou stylo : clic droit avec une feuille dans l'autre main = on écrit dessus. */
public class OutilEcriture extends Item {
    public OutilEcriture(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        InteractionHand other = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (!Ecriture.is(player.getItemInHand(other), Ecriture.FEUILLE)) return InteractionResultHolder.pass(stack);
        if (level.isClientSide) Ecriture.open.accept(other);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}

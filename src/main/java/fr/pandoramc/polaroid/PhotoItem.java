package fr.pandoramc.polaroid;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Une photo sortie de l'appareil : clic droit pour la regarder en grand, ou à mettre dans un cadre vide. */
public class PhotoItem extends Item {
    public PhotoItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        Polaroid.Photo photo = stack.get(Polaroid.PHOTO.get());
        if (photo == null) return InteractionResultHolder.pass(stack);
        if (level.isClientSide && player.isLocalPlayer()) fr.pandoramc.polaroid.client.PhotoScreen.ouvrir(photo);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lignes, TooltipFlag flag) {
        Polaroid.Photo photo = stack.get(Polaroid.PHOTO.get());
        if (photo == null) lignes.add(Component.literal("Vierge : il faut la prendre avec l'appareil.").withStyle(ChatFormatting.DARK_GRAY));
        else if (!photo.auteur().isEmpty()) lignes.add(Component.literal("Prise par " + photo.auteur()).withStyle(ChatFormatting.GRAY));
        super.appendHoverText(stack, context, lignes, flag);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack avant, ItemStack apres, boolean autreCase) {
        return autreCase || !ItemStack.isSameItemSameComponents(avant, apres);
    }
}

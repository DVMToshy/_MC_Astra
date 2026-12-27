package fr.pandoramc.outfit;

import fr.pandoramc.inventory.Equipment;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Accessoire de tenue (gilet pare-balles, grade, médaille...) : il va dans une case d'équipement
 * de l'inventaire (gilet, collier...) et se dessine sur le joueur par-dessus ses vêtements.
 * Clic droit : l'équipe (en échangeant avec celui déjà porté).
 */
public class OutfitAccessoryItem extends OutfitPieceItem {
    public OutfitAccessoryItem(Properties properties, Outfits.Piece piece) {
        super(properties, piece);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        Equipment.Kind kind = Equipment.kindOf(held);
        if (kind == null) return InteractionResultHolder.pass(held);
        if (!level.isClientSide) {
            ItemStackHandler handler = Equipment.handler(player);
            ItemStack worn = handler.getStackInSlot(kind.ordinal());
            ItemStack put = held.copyWithCount(1);
            if (kind == Equipment.Kind.SAC) Equipment.pack(player, worn);
            handler.setStackInSlot(kind.ordinal(), put);
            if (kind == Equipment.Kind.SAC) Equipment.unpack(player, put);
            held.shrink(1);
            if (!worn.isEmpty()) {
                if (held.isEmpty()) player.setItemInHand(hand, worn);
                else if (!player.getInventory().add(worn)) player.drop(worn, false);
            }
        }
        player.playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1f, 1f);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }
}
